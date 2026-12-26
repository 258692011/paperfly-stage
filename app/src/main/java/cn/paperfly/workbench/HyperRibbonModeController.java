package cn.paperfly.workbench;

import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import cn.paperfly.workbench.model.WorkspaceMode;

/** Owns the ribbon gesture stream, including pending resize and inertial frames. */
final class HyperRibbonModeController implements StageModeController, HyperRibbonDividers.Listener {
    interface Host {
        void beginInteraction();

        void syncWindows();

        void tick();

        void preview(HyperRibbonSession.LayoutSnapshot snapshot);

        void setResizeOcclusion(boolean covered);

        void finishResize(String targetId, String fillId, boolean changed);

        void settle();
    }

    private final View scene;
    private final StagePresentation presentation;
    private final HyperRibbonSession hyperSession;
    private final Host host;
    private boolean active;
    private float densityOverride;
    private final Runnable wheelSettle = this::settleWheel;

    private void settleWheel() {
        if (active) host.settle();
    }

    HyperRibbonModeController(
            View scene, StagePresentation presentation, HyperRibbonSession session, Host host) {
        this.scene = scene;
        this.presentation = presentation;
        this.hyperSession = session;
        this.host = host;
    }

    void setDisplayDensity(float density) {
        densityOverride = density > 0f ? density : 0f;
    }

    private float effectiveDensity() {
        return densityOverride > 0f ? densityOverride : scene.getResources().getDisplayMetrics().density;
    }

    /** Pans the ribbon on wheel/trackpad scroll (vertical wheel in vertical mode, horizontal or Shift+vertical otherwise). */
    boolean scrollWheel(MotionEvent event) {
        if (!active || event.getActionMasked() != MotionEvent.ACTION_SCROLL || dragging() || scene.getWidth() <= 0) {
            return false;
        }
        HyperRibbonSession.LayoutSnapshot snap = layout(false);
        if (!snap.scrollable) return false;
        float h = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
        float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
        boolean shift = (event.getMetaState() & KeyEvent.META_SHIFT_ON) != 0;
        float delta;
        if (snap.vertical) {
            delta = Math.abs(v) > 0.01f ? -v : (Math.abs(h) > 0.01f ? h : 0f);
        } else {
            delta = Math.abs(h) > 0.01f ? h : (shift && Math.abs(v) > 0.01f ? -v : 0f);
        }
        if (delta == 0f) return false;
        stopHyperFling();
        float d = effectiveDensity();
        if (hyperSession.scrollBy(delta * 72f * d, scene.getWidth(), scene.getHeight(), d,
                presentation.workspaceFullscreen())) {
            host.preview(layout(false));
            scene.removeCallbacks(wheelSettle);
            scene.postDelayed(wheelSettle, 120L);
            return true;
        }
        return false;
    }

    @Override
    public WorkspaceMode mode() {
        return WorkspaceMode.WORKBENCH_WINDOWS;
    }

    @Override
    public void syncWindows() {
        host.syncWindows();
    }

    @Override
    public void onEnter() {
        active = true;
    }

    @Override
    public void onExit() {
        active = false;
        cancel();
        restoreLayout();
    }

    boolean restoreLayout() {
        return hyperSession.restore(scene.getWidth(), scene.getHeight(),
                effectiveDensity(), presentation.workspaceFullscreen());
    }

    boolean dragging() {
        return hyperResizeWindowIndex >= 0 || hyperPanning;
    }

    boolean moving() {
        return hyperDragStartSnap != null || hyperPanning || hyperFlingScheduled;
    }

    String resizingWindow() {
        return hyperDragStartSnap == null ? null : hyperDragStartSnap.order.get(hyperResizeWindowIndex);
    }

    private int hyperResizeWindowIndex = -1;
    private int hyperDragLeftIndex = -1, hyperDragRightIndex = -1;
    private boolean hyperDragFromLeftEdge;
    private HyperRibbonSession.LayoutSnapshot hyperDragStartSnap;
    private HyperRibbonSession.DragResolution hyperDragResolution, hyperPendingResolution;
    private HyperRibbonSession.WidthTier hyperSnapTier;
    private boolean hyperResizeFramePending;
    private final Choreographer.FrameCallback hyperResizeFrame = this::resizeFrame;

    private void resizeFrame(long time) {
        hyperResizeFramePending = false;
        if (hyperDragStartSnap != null && active && hyperPendingResolution != null) {
            hyperDragResolution = hyperPendingResolution;
            host.preview(layout(true));
        }
    }

    private boolean hyperPanning;
    private float hyperFlingVelX;
    private long hyperFlingLastNanos;
    private boolean hyperFlingScheduled;
    private final Choreographer.FrameCallback hyperFlingFrame = this::flingFrame;

    private void flingFrame(long timeNanos) {
        if (!active
                || hyperDragStartSnap != null
                || hyperPanning
                || Math.abs(hyperFlingVelX) < 40f) {
            hyperFlingScheduled = false;
            hyperFlingVelX = 0f;
            return;
        }
        float dt =
                hyperFlingLastNanos > 0L
                        ? Math.min(
                                0.032f, Math.max(0.004f, (timeNanos - hyperFlingLastNanos) * 1e-9f))
                        : 0.016f;
        hyperFlingLastNanos = timeNanos;
        float dx = -hyperFlingVelX * dt;
        boolean moved =
                hyperSession.scrollBy(
                        dx,
                        scene.getWidth(),
                        scene.getHeight(),
                        effectiveDensity(),
                        presentation.workspaceFullscreen());
        if (moved) {
            host.preview(layout(false));
            hyperFlingVelX *= (float) Math.pow(0.06, dt);
            if (Math.abs(hyperFlingVelX) >= 40f) {
                Choreographer.getInstance().postFrameCallback(this.hyperFlingFrame);
                return;
            }
        }
        hyperFlingScheduled = false;
        hyperFlingVelX = 0f;
        host.settle();
    }

    HyperRibbonSession.LayoutSnapshot layout(boolean preview) {
        int w = Math.max(1, scene.getWidth()), h = Math.max(1, scene.getHeight());
        float d = effectiveDensity();
        if (preview && hyperDragResolution != null) {
            return hyperSession.layoutWithPreview(
                    w,
                    h,
                    d,
                    presentation.workspaceFullscreen(),
                    hyperDragResolution);
        }
        return hyperSession.layout(w, h, d, presentation.workspaceFullscreen());
    }

    @Override
    public void onResizeStart(int left, int right, float deltaX) {
        if (!active || hyperSession.enlarged()) return;
        host.syncWindows();
        stopHyperResizeFrame();
        stopHyperFling();
        HyperRibbonSession.LayoutSnapshot start = layout(false);
        HyperRibbonSession.DragResolution first = hyperSession.resolveDividerDrag(
                left, right, deltaX, start, scene.getWidth() >= scene.getHeight());
        if (first == null) return;
        hyperDragStartSnap = start;
        hyperDragLeftIndex = left;
        hyperDragRightIndex = right;
        hyperResizeWindowIndex = first.windowIndex;
        hyperDragFromLeftEdge = first.fromLeftEdge;
        hyperDragResolution = hyperPendingResolution = first;
        hyperSnapTier = first.snappedTier;
        host.beginInteraction();
        host.tick();
        host.preview(layout(true));
        host.setResizeOcclusion(true);
    }

    @Override
    public void onResizePreview(int left, int right, float deltaX) {
        if (!active || hyperDragStartSnap == null || hyperDragLeftIndex != left
                || hyperDragRightIndex != right || scene.getWidth() <= 0) return;
        HyperRibbonSession.DragResolution next = resolve(deltaX, 0f);
        if (next == null || (next.snappedTier == hyperSnapTier
                && Math.abs(next.previewWidthFrac - hyperPendingResolution.previewWidthFrac)
                        * hyperDragStartSnap.axisExtent() < 0.5f
                && Math.abs(next.previewScrollX - hyperPendingResolution.previewScrollX) < 0.5f)) return;
        if (next.snappedTier != hyperSnapTier) {
            hyperSnapTier = next.snappedTier;
            host.tick();
        }
        hyperPendingResolution = next;
        if (hyperResizeFramePending) return;
        hyperResizeFramePending = true;
        Choreographer.getInstance().postFrameCallback(hyperResizeFrame);
    }

    private HyperRibbonSession.DragResolution resolve(float deltaX, float velocityX) {
        return hyperSession.resolveEdgeDrag(hyperResizeWindowIndex, hyperDragFromLeftEdge, deltaX,
                velocityX, hyperDragStartSnap, scene.getWidth() >= scene.getHeight(), hyperSnapTier);
    }

    private void stopHyperResizeFrame() {
        if (!hyperResizeFramePending) return;
        Choreographer.getInstance().removeFrameCallback(hyperResizeFrame);
        hyperResizeFramePending = false;
    }

    void stopHyperFling() {
        hyperFlingVelX = 0f;
        if (!hyperFlingScheduled) return;
        Choreographer.getInstance().removeFrameCallback(hyperFlingFrame);
        hyperFlingScheduled = false;
    }

    @Override
    public void onResizeEnd(
            int leftWindowIndex,
            int rightWindowIndex,
            float deltaX,
            float velocityX,
            boolean commit) {
        if (hyperDragStartSnap == null
                || hyperDragLeftIndex != leftWindowIndex
                || hyperDragRightIndex != rightWindowIndex) return;
        stopHyperResizeFrame();
        HyperRibbonSession.LayoutSnapshot startSnap = hyperDragStartSnap;
        HyperRibbonSession.DragResolution result = commit ? resolve(deltaX, velocityX) : null;
        if (result != null && (result.snappedTier != hyperDragResolution.snappedTier
                || result.previewWidthFrac != hyperDragResolution.previewWidthFrac
                || result.previewScrollX != hyperDragResolution.previewScrollX)) {
            // UP can arrive between the last MOVE and the next scheduled vsync.
            hyperDragResolution = result;
            hyperSnapTier = result.snappedTier;
            host.preview(layout(true));
        }
        String targetId = startSnap.order.get(hyperResizeWindowIndex);
        resetResize();
        // A flick or a non-preset starting width can land on a different
        // side of the starting width than the last rubber-banded preview.
        boolean snap = result != null && result.snappedTier != null;
        int fill = snap ? hyperSession.fillIndex(result.windowIndex, result.fromLeftEdge,
                result.snappedTier.fraction, startSnap) : -1;
        boolean changed = snap && hyperSession.commitResizedWidth(
                result.windowIndex, result.fromLeftEdge, result.snappedTier.fraction, startSnap,
                scene.getWidth(), scene.getHeight(), effectiveDensity(),
                presentation.workspaceFullscreen());
        String fillId = changed && fill >= 0 ? startSnap.order.get(fill) : null;
        host.finishResize(targetId, fillId, changed);
    }

    @Override
    public void onScrollStart() {
        if (!active || !layout(false).scrollable) return;
        stopHyperFling();
        hyperPanning = true;
        host.beginInteraction();
    }

    @Override
    public void onScrollBy(float deltaScrollX) {
        if (!active || scene.getWidth() <= 0) return;
        if (hyperSession.scrollBy(
                deltaScrollX,
                scene.getWidth(),
                scene.getHeight(),
                effectiveDensity(),
                presentation.workspaceFullscreen())) {
            host.preview(layout(false));
        }
    }

    @Override
    public void onScrollEnd(float velocityX) {
        if (!hyperPanning) return;
        hyperPanning = false;
        if (Math.abs(velocityX) >= 220f && active && scene.getWidth() > 0) {
            hyperFlingVelX = velocityX;
            hyperFlingLastNanos = 0L;
            if (!hyperFlingScheduled) {
                hyperFlingScheduled = true;
                Choreographer.getInstance().postFrameCallback(hyperFlingFrame);
            }
            return;
        }
        host.settle();
    }

    private float hyperScrubStartScrollX;

    boolean onScrubStart() {
        if (!active || scene.getWidth() <= 0 || !layout(false).scrollable) return false;
        stopHyperFling();
        stopHyperResizeFrame();
        resetResize();
        hyperScrubStartScrollX = hyperSession.scrollX();
        hyperPanning = true;
        host.beginInteraction();
        return true;
    }

    float onScrubTo(float targetScrollX) {
        if (!active || !hyperPanning || scene.getWidth() <= 0) return hyperSession.scrollX();
        if (hyperSession.setScrollX(
                targetScrollX,
                scene.getWidth(),
                scene.getHeight(),
                effectiveDensity(),
                presentation.workspaceFullscreen())) {
            host.preview(layout(false));
        }
        return hyperSession.scrollX();
    }

    void onScrubEnd(boolean commit) {
        if (!hyperPanning) return;
        hyperPanning = false;
        if (!commit && active && scene.getWidth() > 0) {
            if (hyperSession.setScrollX(
                    hyperScrubStartScrollX,
                    scene.getWidth(),
                    scene.getHeight(),
                    effectiveDensity(),
                    presentation.workspaceFullscreen())) {
                host.preview(layout(false));
            }
        }
        host.settle();
    }

    void cancel() {
        scene.removeCallbacks(wheelSettle);
        stopHyperResizeFrame();
        stopHyperFling();
        resetResize();
        hyperPanning = false;
    }

    private void resetResize() {
        if (hyperDragStartSnap != null) host.setResizeOcclusion(false);
        hyperDragStartSnap = null;
        hyperDragResolution = null;
        hyperPendingResolution = null;
        hyperResizeWindowIndex = -1;
        hyperDragLeftIndex = -1;
        hyperDragRightIndex = -1;
        hyperDragFromLeftEdge = false;
        hyperSnapTier = null;
    }
}
