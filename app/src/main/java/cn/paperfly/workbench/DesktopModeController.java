package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import cn.paperfly.workbench.DesktopSession.Window;
import cn.paperfly.workbench.DesktopTrayPolicy.BluetoothState;
import cn.paperfly.workbench.DesktopTrayPolicy.MemoryBrief;
import cn.paperfly.workbench.DesktopTrayPolicy.PowerBrief;
import cn.paperfly.workbench.external.ExternalPointerTarget;
import cn.paperfly.workbench.external.ExternalPointerTarget.Shape;
import cn.paperfly.workbench.model.DesktopTrayPreferences;
import cn.paperfly.workbench.model.WindowPreferences;
import cn.paperfly.workbench.model.WorkspaceMode;

/** Each frame sits immediately above its own live surface, below the next app in the stack. */
final class DesktopModeController implements StageModeController {
    private static final float VEIL_FADE_IN_MS = 55f;
    private static final float VEIL_FADE_OUT_MS = 130f;

    enum SystemPanel {
        NOTIFICATIONS("系统通知栏"), QUICK_SETTINGS("系统控制中心");

        final String label;
        SystemPanel(String label) { this.label = label; }
    }

    static final class PanelRequest {
        final SystemPanel panel;
        private final AtomicBoolean queued = new AtomicBoolean(true);
        private boolean covered;

        private PanelRequest(SystemPanel panel) { this.panel = panel; }

        // Either the worker dispatches the request or the UI cancels it before dispatch.
        boolean claim() { return queued.getAndSet(false); }
    }

    interface Host {
        void sync();
        void select(String id);
        void preview(String id);
        void changed(String id, boolean sizeChanged);
        void close(String id);
        void arrange();
        void add();
        default void desktopMenu(Window window, View anchor) {}
        default void rememberRatio(Window window) {}
        default void startMenu() {}
        default void workspaceMenu() {}
        default void taskbarSelect(String id) { select(id); }
        default void taskMenu(String id, StageDock.Item shortcut, View anchor) {}
        default void taskbarMenu(View anchor) {}
        default void openShortcut(StageDock.Item shortcut) {}
        default void showDesktop() {}
        void openSystemPanel(PanelRequest request);
        default void onTrayToggle(View anchor) {}
        default void onTrayBluetooth() {}
        default void onTrayScreenshot() {}
        default void onTrayCustomize() {}
        default void onTrayCollapseChanged(boolean collapsed) {}
        default void onTrayVisibilityChanged(boolean visible) {}
        default void onVeilSettled() {}
    }

    private final FrameLayout scene;
    private final Host host;
    private final DesktopSession desktop;
    private final DesktopMaxTitleBar maxTitleBar = new DesktopMaxTitleBar();
    private final DesktopAutoHideTaskbar autoHideTaskbar = new DesktopAutoHideTaskbar();
    private final Map<String, Frame> frames = new HashMap<>();
    private final ArrayList<Frame> frameList = new ArrayList<>();
    private final int[] sceneOrigin = new int[2];
    private DesktopTaskbar bar;
    private WindowPreferences.TaskbarHeight taskbarHeight = WindowPreferences.DEFAULT.taskbarHeight;
    private DesktopTrayPreferences trayPreferences = WindowPreferences.DEFAULT.desktopTray;
    private PanelRequest panelRequest;
    private DesktopShortcutLayer shortcuts;
    private Frame pressed;
    private float dp;
    private boolean hasActiveVeil;
    private boolean veilAnimScheduled;
    private long veilLastTickMs;
    private final Choreographer.FrameCallback veilAnimCallback = frameTimeNanos -> {
        veilAnimScheduled = false;
        stepVeils();
    };
    private boolean maxTitleAnimScheduled;
    private long maxTitleLastTickMs;
    private long scheduledTimerDeadlineMs = -1L;
    private int maxTitleCutoutTop;
    private int maxTitleStatusTop;
    private int taskbarBottomInset;
    private boolean taskbarExternalLock;
    private final Choreographer.FrameCallback maxTitleAnimCallback = frameTimeNanos -> {
        maxTitleAnimScheduled = false;
        stepMaxTitleAnim();
    };
    private final Runnable maxTitleTimerCallback = this::onMaxTitleTimer;
    private boolean taskbarAnimScheduled;
    private long taskbarLastTickMs;
    private long scheduledTaskbarTimerDeadlineMs = -1L;
    private boolean lastNotifiedTrayVisible;
    private boolean pendingTrayVisibilityDispatch;
    private final Choreographer.FrameCallback taskbarAnimCallback = frameTimeNanos -> {
        taskbarAnimScheduled = false;
        stepAutoHideTaskbarAnim();
    };
    private final Runnable taskbarTimerCallback = this::onAutoHideTaskbarTimer;
    private final Runnable trayVisibilityDispatch = this::dispatchPendingTrayVisibility;
    private float densityOverride;
    private boolean entered;

    DesktopModeController(FrameLayout scene, DesktopSession desktop, Host host) {
        this.scene = scene;
        this.desktop = desktop;
        this.host = host;
    }

    void setShortcutLayer(DesktopShortcutLayer layer) {
        shortcuts = layer;
        if (bar != null) layer.setDensity(dp);
        scene.addView(layer, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    void configureAppearance(WindowPreferences preferences) {
        if (shortcuts != null) shortcuts.configure(preferences);
        trayPreferences = preferences.desktopTray;
        if (bar != null) bar.setTrayPreferences(trayPreferences);
        if (taskbarHeight == preferences.taskbarHeight) return;
        taskbarHeight = preferences.taskbarHeight;
        if (bar != null) {
            bar.setTaskbarHeight(taskbarHeight);
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bar.getLayoutParams();
            params.height = taskbarHeightPx();
            bar.setLayoutParams(params);
            applyTaskbarPresentation();
        }
    }

    void addShortcuts() {
        if (shortcuts != null) shortcuts.showPicker();
    }

    void setDisplayDensity(float density) {
        densityOverride = density > 0f ? density : 0f;
        if (bar != null && dp != effectiveDensity()) createTaskbar();
    }

    private float effectiveDensity() {
        return densityOverride > 0f ? densityOverride : scene.getResources().getDisplayMetrics().density;
    }

    @Override public WorkspaceMode mode() { return WorkspaceMode.PC_DESKTOP; }
    @Override public View menuAnchor() { return bar == null ? null : bar.workspaceAnchor(); }
    View startAnchor() { return bar == null ? null : bar.startAnchor(); }
    // The scene is reparented on projection. Its Activity resources still use the
    // phone's density, even when the desktop and its work-area inset do not.
    private void createTaskbar() {
        dp = effectiveDensity();
        if (shortcuts != null) shortcuts.setDensity(dp);
        Configuration override = new Configuration();
        override.densityDpi = Math.round(160 * dp);
        Context context = scene.getContext().createConfigurationContext(override);
        DesktopTaskbar previous = bar;
        final DesktopTaskbar[] created = new DesktopTaskbar[1];
        bar = new DesktopTaskbar(context, taskbarHeight, new DesktopTaskbar.Actions() {
            @Override public void onStart() { host.startMenu(); }
            @Override public void onWorkspaceMenu() { host.workspaceMenu(); }
            @Override public void onAdd() { host.add(); }
            @Override public void onArrange() { host.arrange(); }
            @Override public void onSelectTask(String id) { host.taskbarSelect(id); }
            @Override public void onTaskMenu(String id, StageDock.Item shortcut, View anchor) {
                host.taskMenu(id, shortcut, anchor);
            }
            @Override public void onTaskbarMenu(View anchor) { host.taskbarMenu(anchor); }
            @Override public void onShortcut(StageDock.Item shortcut) { host.openShortcut(shortcut); }
            @Override public void onShowDesktop() { host.showDesktop(); }
            @Override public void onSystemPanel(SystemPanel panel) { requestSystemPanel(panel); }
            @Override public void onTrayToggle(View anchor) { host.onTrayToggle(anchor); }
            @Override public void onTrayBluetooth() { host.onTrayBluetooth(); }
            @Override public void onTrayScreenshot() { host.onTrayScreenshot(); }
            @Override public void onTrayCustomize() { host.onTrayCustomize(); }
            @Override public void onTrayCollapseChanged(boolean collapsed) {
                if (bar == created[0]) host.onTrayCollapseChanged(collapsed);
            }
        });
        created[0] = bar;
        bar.setTrayPreferences(trayPreferences);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1,
                Math.round(dp * taskbarHeight.dp), Gravity.BOTTOM);
        if (previous != null) {
            params.bottomMargin = ((FrameLayout.LayoutParams) previous.getLayoutParams()).bottomMargin;
            bar.restoreFrom(previous);
            scene.removeView(previous);
        }
        bar.setTranslationZ(23 * dp);
        scene.addView(bar, params);
        applyTaskbarPresentation();
    }

    @Override public void onEnter() {
        entered = true;
        if (bar == null || dp != effectiveDensity()) createTaskbar();
        if (shortcuts != null) shortcuts.activate(true);
        syncWindows();
        syncTaskbar();
        bar.setTrayActive(true);
    }
    @Override public void onExit() {
        entered = false;
        releasePanelFocus();
        cancel();
        clearMaxTitleState();
        clearAutoHideTaskbarState();
        if (shortcuts != null) shortcuts.activate(false);
        clearVeilsImmediate();
        if (bar != null) {
            bar.setTrayActive(false);
            bar.setTranslationY(0f);
            bar.setVisibility(View.GONE);
        }
        for (int i = 0, n = frameList.size(); i < n; i++) frameList.get(i).setVisibility(View.GONE);
    }
    @Override public void syncWindows() {
        if (dp != effectiveDensity()) createTaskbar();
        host.sync();
    }

    void setBottomInset(int bottom) {
        taskbarBottomInset = Math.max(0, bottom);
        if (bar == null) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bar.getLayoutParams();
        if (params.bottomMargin != taskbarBottomInset) {
            params.bottomMargin = taskbarBottomInset;
            bar.setLayoutParams(params);
        }
    }
    void shortcuts(java.util.List<StageDock.Item> items, java.util.function.IntFunction<String> windowId) {
        if (bar != null) bar.shortcuts(items, windowId);
    }

    private int taskbarHeightPx() {
        return Math.max(1, Math.round(dp * taskbarHeight.dp));
    }

    private float taskbarSceneBottom() {
        return scene == null ? 0f : Math.max(0f, scene.getHeight() - taskbarBottomInset);
    }

    boolean isTaskbarVisible() {
        if (desktop.showsTaskbar()) return true;
        return desktop.allowsAutoHideTaskbar() && autoHideTaskbar.isInteractive(taskbarHeightPx());
    }

    boolean syncTaskbar() {
        syncMaxTitleTarget();
        syncAutoHideTaskbarTarget();
        applyTaskbarPresentation();
        return isTaskbarVisible();
    }
    void setTrayActive(boolean active) {
        if (!active) releasePanelFocus();
        if (bar != null) bar.setTrayActive(active);
    }
    void updateStatus(int totalWindows, int visibleWindows, String powerSummary) {
        if (bar != null) bar.updateStatus(totalWindows, visibleWindows, powerSummary);
    }

    View trayAnchor() { return bar == null ? null : bar.trayAnchor(); }
    boolean isTrayBarCollapsed() { return bar == null || bar.isExtendedBarCollapsed(); }
    void setTrayPopupOpen(boolean open) { if (bar != null) bar.setTrayPopupOpen(open); }
    void setTrayExternalActive(boolean active) { if (bar != null) bar.setExternalActive(active); }
    void updateTrayBluetooth(BluetoothState state) { if (bar != null) bar.updateBluetooth(state); }
    void updateTrayVolume(int percent, boolean muted) { if (bar != null) bar.updateVolume(percent, muted); }
    void updateTrayPower(PowerBrief brief) { if (bar != null) bar.updatePowerBrief(brief); }
    void updateTrayMemory(MemoryBrief brief) { if (bar != null) bar.updateMemoryBrief(brief); }

    DesktopMaxTitleBar maxTitleBarForTest() { return maxTitleBar; }
    DesktopAutoHideTaskbar autoHideTaskbarForTest() { return autoHideTaskbar; }
    boolean gripPressed() { return pressed != null && pressed.hit == Hit.RESIZE; }
    boolean taskbarFocused() { return (bar != null && bar.hasFocus()) || (shortcuts != null && shortcuts.hasFocus()); }
    boolean handleTaskbarMenuKey(KeyEvent event) { return bar != null && bar.handleMenuKey(event); }
    boolean hasActiveVeil() { return hasActiveVeil; }

    void remove(String id) {
        Frame frame = frames.remove(id);
        if (frame != null) {
            if (pressed == frame) cancel();
            frame.clearVeil();
            frameList.remove(frame);
            scene.removeView(frame);
            bar.remove(id);
            refreshActiveVeilFlag();
            if (!anyVeilAnimating()) stopVeilAnim();
        }
        desktop.remove(id);
        syncMaxTitleTarget();
        syncAutoHideTaskbarTarget();
        applyTaskbarPresentation();
    }
    void reset() {
        releasePanelFocus();
        cancel();
        clearMaxTitleState();
        clearAutoHideTaskbarState();
        clearVeilsImmediate();
        desktop.reset();
        if (bar != null) bar.reset();
        for (int i = 0, n = frameList.size(); i < n; i++) scene.removeView(frameList.get(i));
        frameList.clear();
        frames.clear();
    }
    void requestSystemPanel(SystemPanel panel) {
        releasePanelFocus();
        panelRequest = new PanelRequest(panel);
        syncTaskbarOverlayLock();
        host.openSystemPanel(panelRequest);
    }

    // Loading, resuming and rotating can all request focus while the panel is opening.
    boolean preservePanelFocus() { return panelRequest != null; }

    void onHostFocusChanged(boolean focused) {
        if (panelRequest == null || panelRequest.queued.get()) return;
        // The helper first brings focus back from a virtual display. That initial gain
        // must not be mistaken for the user dismissing SystemUI.
        if (!focused) panelRequest.covered = true;
        else if (panelRequest.covered) releasePanelFocus();
    }

    void releasePanelFocus() {
        if (panelRequest == null) return;
        panelRequest.queued.set(false);
        panelRequest = null;
        syncTaskbarOverlayLock();
    }

    boolean onPanelFailure(PanelRequest request) {
        if (panelRequest != request) return false;
        releasePanelFocus();
        return true;
    }

    void cancel() {
        cancelWindowGesture();
        maxTitleBar.cancelAll();
        autoHideTaskbar.cancelAll();
        if (scene != null) {
            long now = SystemClock.uptimeMillis();
            syncMaxTitleSchedule(now);
            invalidateMaxTitleFrame();
            syncAutoHideTaskbarSchedule(now);
            applyTaskbarPresentation();
        }
    }

    void cancelWindowGesture() {
        // Rotation invalidates queued work, but cannot dismiss a panel already sent to SystemUI.
        if (panelRequest != null && panelRequest.claim()) {
            panelRequest = null;
            syncTaskbarOverlayLock();
        }
        if (shortcuts != null) shortcuts.cancelDrag();
        if (bar != null) bar.cancelRightClick();
        Window restored = desktop.cancel();
        if (pressed != null) {
            pressed.clear();
            pressed = null;
        }
        // onPause can precede ACTION_CANCEL. Restore the live view together with its frame.
        if (restored != null) host.preview(restored.id);
    }

    void setMaxTitleTopInsets(int cutoutTop, int statusBarTop) {
        int nextCutout = Math.max(0, cutoutTop);
        int nextStatus = Math.max(0, statusBarTop);
        if (maxTitleCutoutTop == nextCutout && maxTitleStatusTop == nextStatus) return;
        maxTitleCutoutTop = nextCutout;
        maxTitleStatusTop = nextStatus;
        invalidateMaxTitleFrame();
    }

    private float maxTitleTopInset() {
        return maxTitleBar.openedByTouch()
                ? Math.max(maxTitleCutoutTop, maxTitleStatusTop)
                : maxTitleCutoutTop;
    }

    void onPointerHover(float sceneX, float sceneY, boolean active, boolean dragging) {
        onPointerHover(sceneX, sceneY, active, dragging, false);
    }

    void onPointerHover(float sceneX, float sceneY, boolean active, boolean dragging, boolean suppressReveal) {
        if (scene == null) return;
        syncMaxTitleTarget();
        syncAutoHideTaskbarTarget();
        long now = SystemClock.uptimeMillis();
        if (maxTitleBar.windowId() != null) {
            float prevProgress = maxTitleBar.progress();
            float prevTarget = maxTitleBar.target();
            maxTitleBar.onPointerHover(sceneX, sceneY, active, dragging, suppressReveal,
                    scene.getWidth(), desktop.titleHeight(), maxTitleTopInset(), dp, now);
            syncMaxTitleSchedule(now);
            if (prevProgress != maxTitleBar.progress() || prevTarget != maxTitleBar.target()) {
                invalidateMaxTitleFrame();
            }
        }
        if (autoHideTaskbar.isActive()) {
            float prevProgress = autoHideTaskbar.progress();
            float prevTarget = autoHideTaskbar.target();
            autoHideTaskbar.onPointerHover(sceneX, sceneY, active, dragging, suppressReveal,
                    scene.getWidth(), taskbarSceneBottom(), taskbarHeightPx(), dp, now);
            syncAutoHideTaskbarSchedule(now);
            if (prevProgress != autoHideTaskbar.progress() || prevTarget != autoHideTaskbar.target()) {
                applyTaskbarPresentation();
            }
        }
    }

    void setTaskbarOverlayLocked(boolean locked) {
        if (taskbarExternalLock == locked && !autoHideTaskbar.isActive()) return;
        taskbarExternalLock = locked;
        syncTaskbarOverlayLock();
    }

    private void syncTaskbarOverlayLock() {
        if (scene == null) return;
        syncAutoHideTaskbarTarget();
        if (!autoHideTaskbar.isActive()) return;
        long now = SystemClock.uptimeMillis();
        boolean locked = taskbarExternalLock || panelRequest != null || (bar != null && bar.hasFocus());
        autoHideTaskbar.setMenuLocked(locked, now);
        syncAutoHideTaskbarSchedule(now);
        applyTaskbarPresentation();
    }

    void setWindowMenuOpen(boolean open) {
        if (scene == null) return;
        syncMaxTitleTarget();
        long now = SystemClock.uptimeMillis();
        maxTitleBar.setMenuLocked(open, now);
        syncMaxTitleSchedule(now);
        invalidateMaxTitleFrame();
    }

    void hideMaximizedTitleBar() {
        maxTitleBar.hideNow();
        if (scene != null) {
            syncMaxTitleSchedule(SystemClock.uptimeMillis());
            invalidateMaxTitleFrame();
        }
    }

    boolean dispatchEdgeTouch(MotionEvent event, boolean external, boolean allowReveal,
                              Predicate<MotionEvent> downstream) {
        if (scene == null) return downstream.test(event);
        syncMaxTitleTarget();
        syncAutoHideTaskbarTarget();
        boolean hasTop = maxTitleBar.windowId() != null;
        boolean hasBottom = autoHideTaskbar.isActive();
        if (!hasTop && !hasBottom) return downstream.test(event);
        float sx, sy;
        if (external) {
            sx = event.getX() - scene.getLeft();
            sy = event.getY() - scene.getTop();
        } else {
            scene.getLocationOnScreen(sceneOrigin);
            sx = event.getRawX() - sceneOrigin[0];
            sy = event.getRawY() - sceneOrigin[1];
        }
        int action = event.getActionMasked();
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!allowReveal) {
                if (ExternalPointerTarget.isMouse(event)) {
                    onPointerHover(sx, sy, true, false, true);
                }
                if (maxTitleBar.isTrackingOrConsuming()) {
                    maxTitleBar.onTouchEnd(sx, sy, true, now);
                    syncMaxTitleSchedule(now);
                    invalidateMaxTitleFrame();
                }
                if (autoHideTaskbar.isTrackingOrConsuming()) {
                    autoHideTaskbar.onTouchEnd(sx, sy, true, now);
                    syncAutoHideTaskbarSchedule(now);
                    applyTaskbarPresentation();
                }
                return downstream.test(event);
            }
            boolean bypassSwipe = ExternalPointerTarget.isMouse(event)
                    || (event.getPointerCount() > 0
                    && StylusInputPolicy.shouldBypassEdgeGesture(event.getToolType(0), event.getSource(), false));
            float slop = ViewConfiguration.get(scene.getContext()).getScaledTouchSlop();
            if (hasTop) {
                float prevTarget = maxTitleBar.target();
                maxTitleBar.onTouchDown(sx, sy, bypassSwipe, scene.getWidth(), scene.getHeight(),
                        desktop.titleHeight(), maxTitleTopInset(), maxTitleStatusTop, dp, slop, now);
                syncMaxTitleSchedule(now);
                if (prevTarget != maxTitleBar.target()) invalidateMaxTitleFrame();
            }
            if (hasBottom) {
                float prevTarget = autoHideTaskbar.target();
                autoHideTaskbar.onTouchDown(sx, sy, bypassSwipe, scene.getWidth(), taskbarSceneBottom(),
                        taskbarHeightPx(), dp, slop, now);
                syncAutoHideTaskbarSchedule(now);
                if (prevTarget != autoHideTaskbar.target()) applyTaskbarPresentation();
            }
            boolean handled = downstream.test(event);
            if (hasBottom && gripPressed()) {
                autoHideTaskbar.cancelTouchTracking();
            }
            return handled;
        }
        if (maxTitleBar.isTrackingOrConsuming()) {
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                boolean owned = maxTitleBar.onPointerDown();
                syncMaxTitleSchedule(now);
                invalidateMaxTitleFrame();
                return owned || downstream.test(event);
            }
            if (action == MotionEvent.ACTION_MOVE) {
                DesktopMaxTitleBar.TouchDecision decision = maxTitleBar.onTouchMove(sx, sy);
                if (decision == DesktopMaxTitleBar.TouchDecision.CLAIM_NOW) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    try {
                        downstream.test(cancel);
                    } finally {
                        cancel.recycle();
                    }
                    syncMaxTitleSchedule(now);
                    invalidateMaxTitleFrame();
                    return true;
                }
                if (decision == DesktopMaxTitleBar.TouchDecision.CONSUME) {
                    invalidateMaxTitleFrame();
                    return true;
                }
                return downstream.test(event);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean consumed = maxTitleBar.onTouchEnd(sx, sy, action == MotionEvent.ACTION_CANCEL, now);
                syncMaxTitleSchedule(now);
                invalidateMaxTitleFrame();
                if (hasBottom) {
                    autoHideTaskbar.onTouchEnd(sx, sy, action == MotionEvent.ACTION_CANCEL, now);
                    syncAutoHideTaskbarSchedule(now);
                    applyTaskbarPresentation();
                }
                return consumed || downstream.test(event);
            }
            if (maxTitleBar.isTouchConsuming()) return true;
            return downstream.test(event);
        }
        if (autoHideTaskbar.isTrackingOrConsuming()) {
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                boolean owned = autoHideTaskbar.onPointerDown();
                syncAutoHideTaskbarSchedule(now);
                applyTaskbarPresentation();
                return owned || downstream.test(event);
            }
            if (action == MotionEvent.ACTION_MOVE) {
                DesktopAutoHideTaskbar.TouchDecision decision = autoHideTaskbar.onTouchMove(sx, sy);
                if (decision == DesktopAutoHideTaskbar.TouchDecision.CLAIM_NOW) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    try {
                        downstream.test(cancel);
                    } finally {
                        cancel.recycle();
                    }
                    syncAutoHideTaskbarSchedule(now);
                    applyTaskbarPresentation();
                    return true;
                }
                if (decision == DesktopAutoHideTaskbar.TouchDecision.CONSUME) {
                    applyTaskbarPresentation();
                    return true;
                }
                return downstream.test(event);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean consumed = autoHideTaskbar.onTouchEnd(sx, sy, action == MotionEvent.ACTION_CANCEL, now);
                syncAutoHideTaskbarSchedule(now);
                applyTaskbarPresentation();
                if (hasTop) {
                    maxTitleBar.onTouchEnd(sx, sy, action == MotionEvent.ACTION_CANCEL, now);
                    syncMaxTitleSchedule(now);
                }
                return consumed || downstream.test(event);
            }
            if (autoHideTaskbar.isTouchConsuming()) return true;
            return downstream.test(event);
        }
        boolean handled = downstream.test(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (hasTop) {
                maxTitleBar.onTouchEnd(sx, sy, action == MotionEvent.ACTION_CANCEL, now);
                syncMaxTitleSchedule(now);
            }
            if (hasBottom) {
                autoHideTaskbar.onTouchEnd(sx, sy, action == MotionEvent.ACTION_CANCEL, now);
                syncAutoHideTaskbarSchedule(now);
                applyTaskbarPresentation();
            }
        }
        return handled;
    }

    private void syncAutoHideTaskbarTarget() {
        boolean shouldAutoHide = desktop.allowsAutoHideTaskbar();
        if (autoHideTaskbar.syncActive(shouldAutoHide)) {
            if (scene != null) {
                cancelAutoHideTaskbarTimer();
                stopAutoHideTaskbarAnim();
            }
            if (shouldAutoHide && (taskbarExternalLock || panelRequest != null)) {
                autoHideTaskbar.setMenuLocked(true, SystemClock.uptimeMillis());
            }
        }
    }

    private void clearAutoHideTaskbarState() {
        taskbarExternalLock = false;
        autoHideTaskbar.syncActive(false);
        if (scene != null) {
            cancelAutoHideTaskbarTimer();
            stopAutoHideTaskbarAnim();
            if (pendingTrayVisibilityDispatch) {
                scene.removeCallbacks(trayVisibilityDispatch);
                pendingTrayVisibilityDispatch = false;
            }
        }
        lastNotifiedTrayVisible = false;
    }

    private void cancelAutoHideTaskbarTimer() {
        if (scheduledTaskbarTimerDeadlineMs >= 0L && scene != null) {
            scene.removeCallbacks(taskbarTimerCallback);
        }
        scheduledTaskbarTimerDeadlineMs = -1L;
    }

    private void syncAutoHideTaskbarSchedule(long nowMs) {
        if (scene == null) return;
        long deadline = autoHideTaskbar.pendingDeadlineMs();
        if (deadline != scheduledTaskbarTimerDeadlineMs) {
            if (scheduledTaskbarTimerDeadlineMs >= 0L) scene.removeCallbacks(taskbarTimerCallback);
            scheduledTaskbarTimerDeadlineMs = deadline;
            if (deadline >= 0L) {
                scene.postDelayed(taskbarTimerCallback, Math.max(0L, deadline - nowMs));
            }
        }
        if (autoHideTaskbar.needsAnimation()) ensureAutoHideTaskbarAnim();
        else stopAutoHideTaskbarAnim();
    }

    private void onAutoHideTaskbarTimer() {
        scheduledTaskbarTimerDeadlineMs = -1L;
        if (scene == null) return;
        long now = SystemClock.uptimeMillis();
        float prevTarget = autoHideTaskbar.target();
        autoHideTaskbar.onTimerFired(now);
        syncAutoHideTaskbarSchedule(now);
        if (prevTarget != autoHideTaskbar.target() || autoHideTaskbar.needsAnimation()) {
            applyTaskbarPresentation();
        }
    }

    private void ensureAutoHideTaskbarAnim() {
        if (taskbarAnimScheduled || scene == null) return;
        taskbarAnimScheduled = true;
        taskbarLastTickMs = SystemClock.uptimeMillis();
        Choreographer.getInstance().postFrameCallback(taskbarAnimCallback);
    }

    private void stopAutoHideTaskbarAnim() {
        if (!taskbarAnimScheduled) return;
        Choreographer.getInstance().removeFrameCallback(taskbarAnimCallback);
        taskbarAnimScheduled = false;
    }

    private void stepAutoHideTaskbarAnim() {
        long now = SystemClock.uptimeMillis();
        float dt = Math.max(1f, Math.min(48f, now - taskbarLastTickMs));
        taskbarLastTickMs = now;
        boolean more = autoHideTaskbar.stepAnimation(dt);
        applyTaskbarPresentation();
        if (more) ensureAutoHideTaskbarAnim();
    }

    private void applyTaskbarPresentation() {
        if (bar == null) return;
        // Rotation and delayed animation callbacks can still cancel gestures after leaving PC.
        if (!entered) {
            bar.setVisibility(View.GONE);
            return;
        }
        if (desktop.showsTaskbar()) {
            bar.setTranslationY(0f);
            if (bar.getVisibility() != View.VISIBLE) {
                bar.setVisibility(View.VISIBLE);
                scheduleTrayVisibilityDispatch();
            }
            return;
        }
        if (desktop.allowsAutoHideTaskbar()) {
            float barH = taskbarHeightPx();
            float visibleH = autoHideTaskbar.visibleHeight(barH);
            boolean show = visibleH > DesktopAutoHideTaskbar.VISIBLE_EPSILON_PX;
            bar.setTranslationY(show ? barH - visibleH : barH);
            int target = show ? View.VISIBLE : View.INVISIBLE;
            if (bar.getVisibility() != target) {
                bar.setVisibility(target);
                scheduleTrayVisibilityDispatch();
            }
            return;
        }
        bar.setTranslationY(0f);
        if (bar.getVisibility() != View.INVISIBLE) {
            bar.setVisibility(View.INVISIBLE);
            scheduleTrayVisibilityDispatch();
        }
    }

    private void scheduleTrayVisibilityDispatch() {
        if (scene == null || pendingTrayVisibilityDispatch) return;
        pendingTrayVisibilityDispatch = true;
        scene.post(trayVisibilityDispatch);
    }

    private void dispatchPendingTrayVisibility() {
        pendingTrayVisibilityDispatch = false;
        boolean visible = bar != null && bar.getVisibility() == View.VISIBLE;
        if (visible == lastNotifiedTrayVisible) return;
        lastNotifiedTrayVisible = visible;
        host.onTrayVisibilityChanged(visible);
    }

    private void syncMaxTitleTarget() {
        Window topMax = desktop.topMaximized();
        String targetId = topMax == null || desktop.unsnapping(topMax.id) ? null : topMax.id;
        String previousId = maxTitleBar.windowId();
        if (maxTitleBar.syncTarget(targetId)) {
            if (scene != null) {
                cancelMaxTitleTimer();
                stopMaxTitleAnim();
            }
            if (previousId != null) {
                Frame prev = frames.get(previousId);
                if (prev != null) prev.invalidate();
            }
            if (targetId != null) {
                Frame next = frames.get(targetId);
                if (next != null) next.invalidate();
            }
        }
    }

    private void clearMaxTitleState() {
        String previousId = maxTitleBar.windowId();
        maxTitleBar.syncTarget(null);
        if (scene != null) {
            cancelMaxTitleTimer();
            stopMaxTitleAnim();
        }
        if (previousId != null) {
            Frame prev = frames.get(previousId);
            if (prev != null) prev.invalidate();
        }
    }

    private void cancelMaxTitleTimer() {
        if (scheduledTimerDeadlineMs >= 0L && scene != null) {
            scene.removeCallbacks(maxTitleTimerCallback);
        }
        scheduledTimerDeadlineMs = -1L;
    }

    private void syncMaxTitleSchedule(long nowMs) {
        if (scene == null) return;
        long deadline = maxTitleBar.pendingDeadlineMs();
        if (deadline != scheduledTimerDeadlineMs) {
            if (scheduledTimerDeadlineMs >= 0L) scene.removeCallbacks(maxTitleTimerCallback);
            scheduledTimerDeadlineMs = deadline;
            if (deadline >= 0L) {
                scene.postDelayed(maxTitleTimerCallback, Math.max(0L, deadline - nowMs));
            }
        }
        if (maxTitleBar.needsAnimation()) ensureMaxTitleAnim();
        else stopMaxTitleAnim();
    }

    private void onMaxTitleTimer() {
        scheduledTimerDeadlineMs = -1L;
        if (scene == null) return;
        long now = SystemClock.uptimeMillis();
        float prevTarget = maxTitleBar.target();
        maxTitleBar.onTimerFired(now);
        syncMaxTitleSchedule(now);
        if (prevTarget != maxTitleBar.target() || maxTitleBar.needsAnimation()) {
            invalidateMaxTitleFrame();
        }
    }

    private void ensureMaxTitleAnim() {
        if (maxTitleAnimScheduled || scene == null) return;
        maxTitleAnimScheduled = true;
        maxTitleLastTickMs = SystemClock.uptimeMillis();
        Choreographer.getInstance().postFrameCallback(maxTitleAnimCallback);
    }

    private void stopMaxTitleAnim() {
        if (!maxTitleAnimScheduled) return;
        Choreographer.getInstance().removeFrameCallback(maxTitleAnimCallback);
        maxTitleAnimScheduled = false;
    }

    private void stepMaxTitleAnim() {
        long now = SystemClock.uptimeMillis();
        float dt = Math.max(1f, Math.min(48f, now - maxTitleLastTickMs));
        maxTitleLastTickMs = now;
        boolean more = maxTitleBar.stepAnimation(dt);
        invalidateMaxTitleFrame();
        if (more) ensureMaxTitleAnim();
    }

    private void invalidateMaxTitleFrame() {
        String id = maxTitleBar.windowId();
        if (id == null) return;
        Frame frame = frames.get(id);
        if (frame != null) frame.invalidate();
    }

    void beginVeilSync() {
        for (int i = 0, n = frameList.size(); i < n; i++) frameList.get(i).veilTouched = false;
    }

    void setVeil(String id, boolean visible, boolean instant) {
        Frame frame = frames.get(id);
        if (frame == null) return;
        frame.veilTouched = true;
        if (frame.window.minimized) {
            frame.clearVeil();
            return;
        }
        frame.setVeilTarget(visible, instant);
    }

    void endVeilSync() {
        boolean needsAnim = false;
        boolean anyActive = false;
        for (int i = 0, n = frameList.size(); i < n; i++) {
            Frame frame = frameList.get(i);
            if (!frame.veilTouched) frame.setVeilTarget(false, false);
            if (frame.veilNeedsAnim()) needsAnim = true;
            if (frame.hasVeil()) anyActive = true;
        }
        hasActiveVeil = anyActive;
        if (needsAnim) ensureVeilAnim();
        else stopVeilAnim();
    }

    void clearVeilsImmediate() {
        if (!hasActiveVeil && !veilAnimScheduled) return;
        stopVeilAnim();
        for (int i = 0, n = frameList.size(); i < n; i++) frameList.get(i).clearVeil();
        hasActiveVeil = false;
    }

    private void refreshActiveVeilFlag() {
        for (int i = 0, n = frameList.size(); i < n; i++) {
            if (frameList.get(i).hasVeil()) {
                hasActiveVeil = true;
                return;
            }
        }
        hasActiveVeil = false;
    }

    private boolean anyVeilAnimating() {
        for (int i = 0, n = frameList.size(); i < n; i++) {
            if (frameList.get(i).veilNeedsAnim()) return true;
        }
        return false;
    }

    private void ensureVeilAnim() {
        if (veilAnimScheduled) return;
        veilAnimScheduled = true;
        veilLastTickMs = SystemClock.uptimeMillis();
        Choreographer.getInstance().postFrameCallback(veilAnimCallback);
    }

    private void stopVeilAnim() {
        if (!veilAnimScheduled) return;
        Choreographer.getInstance().removeFrameCallback(veilAnimCallback);
        veilAnimScheduled = false;
    }

    private void stepVeils() {
        long now = SystemClock.uptimeMillis();
        float dt = Math.max(1f, Math.min(48f, now - veilLastTickMs));
        veilLastTickMs = now;
        boolean wasActive = hasActiveVeil;
        boolean more = false;
        boolean anyActive = false;
        for (int i = 0, n = frameList.size(); i < n; i++) {
            Frame frame = frameList.get(i);
            if (frame.stepVeil(dt)) more = true;
            if (frame.hasVeil()) anyActive = true;
        }
        hasActiveVeil = anyActive;
        if (more) ensureVeilAnim();
        else if (wasActive && !hasActiveVeil) host.onVeilSettled();
    }

    void update(Window window, String label, Drawable icon, boolean focused, float z, float bottomRadiusPx) {
        Frame frame = frames.get(window.id);
        if (frame == null) {
            frame = new Frame(scene.getContext(), window);
            frames.put(window.id, frame);
            frameList.add(frame);
            scene.addView(frame, new FrameLayout.LayoutParams(-1, -1));
        }
        if (window.minimized) {
            frame.clearVeil();
            if (hasActiveVeil) refreshActiveVeilFlag();
        }
        frame.setVisibility(window.minimized ? View.GONE : View.VISIBLE);
        frame.setTranslationZ(z);
        frame.bind(label, icon, focused, bottomRadiusPx);
        bar.update(window.id, label, icon, focused, window.minimized);
        syncMaxTitleTarget();
    }

    static int resizeMaskFor(float left, float contentTop, float width, float height,
            float titleHeight, float buttonWidth, float dp, boolean maximized, float x, float y) {
        if (maximized) return DesktopSession.EDGE_NONE;
        float right = left + width;
        float bottom = contentTop + height;
        float titleTop = contentTop - titleHeight;
        if (x < left || x >= right || y < titleTop || y >= bottom) return DesktopSession.EDGE_NONE;
        if (y >= contentTop) {
            if (x >= right - 28 * dp && y >= bottom - 28 * dp) {
                return DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_BOTTOM;
            }
            if (x <= left + 20 * dp && y >= bottom - 20 * dp) {
                return DesktopSession.EDGE_LEFT | DesktopSession.EDGE_BOTTOM;
            }
            float edge = 8 * dp;
            int mask = DesktopSession.EDGE_NONE;
            if (x <= left + edge) mask |= DesktopSession.EDGE_LEFT;
            else if (x >= right - edge) mask |= DesktopSession.EDGE_RIGHT;
            if (y >= bottom - edge) mask |= DesktopSession.EDGE_BOTTOM;
            return mask;
        }
        // Title bar outer rim: 6dp top edge and 14dp/6dp top corners resize without blocking window buttons.
        float topRim = Math.min(6 * dp, titleHeight * 0.25f);
        float sideRim = 6 * dp;
        float buttonsStart = right - buttonWidth * 3f;
        if (y <= titleTop + topRim) {
            int mask = DesktopSession.EDGE_TOP;
            if (x <= left + 14 * dp) mask |= DesktopSession.EDGE_LEFT;
            else if (x >= right - sideRim) mask |= DesktopSession.EDGE_RIGHT;
            else if (x >= buttonsStart && x < right - sideRim) return DesktopSession.EDGE_NONE;
            return mask;
        }
        if (x <= left + sideRim) return DesktopSession.EDGE_LEFT;
        return DesktopSession.EDGE_NONE;
    }

    static Shape resizePointer(int edges) {
        switch (edges) {
            case DesktopSession.EDGE_LEFT:
            case DesktopSession.EDGE_RIGHT: return Shape.HORIZONTAL;
            case DesktopSession.EDGE_TOP:
            case DesktopSession.EDGE_BOTTOM: return Shape.VERTICAL;
            case DesktopSession.EDGE_LEFT | DesktopSession.EDGE_TOP:
            case DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_BOTTOM: return Shape.DIAGONAL_DOWN;
            case DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_TOP:
            case DesktopSession.EDGE_LEFT | DesktopSession.EDGE_BOTTOM: return Shape.DIAGONAL_UP;
            default: return Shape.ARROW;
        }
    }

    static final float HANDLE_HALF_DP = 24f;

    // Use the same center for rendering, hit testing and the popup, even when partly offscreen.
    static float handleCenter(float left, float width, float buttonWidth, float sceneWidth, float dp) {
        float start = Math.max(0, left + 6 * dp);
        float end = Math.min(sceneWidth, left + width - 3 * buttonWidth);
        float half = Math.min(HANDLE_HALF_DP * dp, (end - start) * .5f);
        return start + half;
    }

    enum Hit {
        NONE, MARGIN, MOVE, MENU, RESIZE, MINIMIZE, MAXIMIZE, CLOSE;

        int dragSlop(int touchSlop, float density, boolean mouse, int deviceId, int buttons) {
            // Frame's Context may still use the phone density. Keep a small
            // double-click tolerance in desktop pixels for primary mouse drags.
            if ((this != MOVE && this != RESIZE) || !mouse || deviceId == 0
                    || buttons != MotionEvent.BUTTON_PRIMARY) return touchSlop;
            return Math.min(touchSlop, Math.max(1, Math.round(2 * density)));
        }

        Shape pointer(int resizeMask) {
            return switch (this) {
                case NONE -> null;
                // Null would let a lower window receive a pinch through this opaque area.
                case MARGIN -> Shape.ARROW;
                case MOVE -> Shape.GRAB;
                case RESIZE -> resizePointer(resizeMask);
                default -> Shape.HAND;
            };
        }
    }

    @SuppressLint("ViewConstructor")
    private final class Frame extends View implements ExternalPointerTarget, HostModalSurface.MenuAnchor {
        private final WindowHandleRenderer handle = new WindowHandleRenderer();
        private final Window window;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final LinearGradient focusedSheen = new LinearGradient(
                0f, 0f, 0f, 1f, 0xff262c36, 0xff1e222b, Shader.TileMode.CLAMP);
        private final LinearGradient overlayShadow = new LinearGradient(
                0f, 0f, 0f, 1f, 0x66000000, 0x00000000, Shader.TileMode.CLAMP);
        private final Matrix sheenMatrix = new Matrix();
        private final Path framePath = new Path();
        private final RectF frameRect = new RectF();
        private final float[] frameRadii = new float[8];
        private Drawable icon, source;
        private String label = "";
        private CharSequence ellipsizedLabel = "";
        private float ellipsizedWidth = -1f, ellipsizedTextSize = -1f, fullTitleWidth = -1f;
        private float bottomRadiusPx = -1f;
        private boolean focused;
        private Hit hit = Hit.NONE;
        private int resizeEdges = DesktopSession.EDGE_NONE;
        private float startX, startY, tapX, tapY, startWidth, startHeight;
        private long lastTap;
        private int slop;
        private float veilAlpha;
        private boolean veilTarget;
        private boolean veilTouched;

        Frame(Context context, Window window) {
            super(context);
            this.window = window;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        void bind(String label, Drawable image, boolean focused, float bottomRadiusPx) {
            String safeLabel = label == null ? "" : label;
            this.focused = focused;
            this.bottomRadiusPx = bottomRadiusPx;
            if (!safeLabel.equals(this.label)) {
                this.label = safeLabel;
                ellipsizedWidth = -1f;
                fullTitleWidth = -1f;
                setContentDescription(safeLabel + " 窗口标题栏");
            }
            if (image != source) {
                source = image;
                Drawable.ConstantState state = image == null ? null : image.getConstantState();
                icon = state == null ? null : state.newDrawable(getResources()).mutate();
            }
            invalidate();
        }

        @Override public Shape pointerShape(float x, float y) {
            Hit target = hit(x, y);
            return target.pointer(target == Hit.RESIZE ? resizeMaskAt(x, y) : DesktopSession.EDGE_NONE);
        }

        @Override public PointerIcon onResolvePointerIcon(MotionEvent event, int pointerIndex) {
            return HostPointerIcons.forShape(getContext(),
                    pointerShape(event.getX(pointerIndex), event.getY(pointerIndex)));
        }

        private boolean isOverlayMaximized() {
            return window.maximized() && !desktop.unsnapping(window.id);
        }

        private Hit hit(float x, float y) {
            float right = window.left + window.width, bottom = window.top + window.height;
            if (isOverlayMaximized()) {
                if (window.minimized || x < window.left || x >= right || y < 0 || y >= bottom) return Hit.NONE;
                float titleH = desktop.titleHeight();
                float visibleBottom = maxTitleBar.visibleBottom(window.id, titleH, maxTitleTopInset());
                if (visibleBottom > DesktopMaxTitleBar.VISIBLE_EPSILON_PX && y < visibleBottom) {
                    if (y < visibleBottom - titleH) return Hit.MOVE;
                    float unit = buttonWidth();
                    if (x >= right - unit) return Hit.CLOSE;
                    if (x >= right - unit * 2) return Hit.MAXIMIZE;
                    if (x >= right - unit * 3) return Hit.MINIMIZE;
                    return Math.abs(x - handleX()) <= HANDLE_HALF_DP * dp ? Hit.MENU : Hit.MOVE;
                }
                return window.inMargin(x, y) ? Hit.MARGIN : Hit.NONE;
            }
            float titleTop = window.top - desktop.titleHeight();
            if (window.minimized || x < window.left || x >= right || y >= bottom || y < titleTop) return Hit.NONE;
            int mask = resizeMaskAt(x, y);
            if (mask != DesktopSession.EDGE_NONE) return Hit.RESIZE;
            if (y >= window.top) return window.inMargin(x, y) ? Hit.MARGIN : Hit.NONE;
            float unit = buttonWidth();
            if (x >= right - unit) return Hit.CLOSE;
            if (x >= right - unit * 2) return Hit.MAXIMIZE;
            if (x >= right - unit * 3) return Hit.MINIMIZE;
            return Math.abs(x - handleX()) <= HANDLE_HALF_DP * dp ? Hit.MENU : Hit.MOVE;
        }

        private int resizeMaskAt(float x, float y) {
            return resizeMaskFor(window.left, window.top, window.width, window.height,
                    desktop.titleHeight(), buttonWidth(), dp, !desktop.canResize(window), x, y);
        }

        private float buttonWidth() { return Math.min(40 * dp, window.width / 5); }

        private float handleX() {
            return handleCenter(window.left, window.width, buttonWidth(), getWidth(), dp);
        }

        @Override public void menuBounds(Rect local) {
            int cx = Math.round(handleX());
            float titleH = desktop.titleHeight();
            float barTop = isOverlayMaximized() ? maxTitleTopInset() : window.top - titleH;
            local.set(cx - 1, Math.round(barTop), cx + 1, Math.round(barTop + titleH));
        }

        void clear() {
            hit = Hit.NONE;
            resizeEdges = DesktopSession.EDGE_NONE;
            lastTap = 0;
            invalidate();
        }

        void setVeilTarget(boolean visible, boolean instant) {
            boolean changed = veilTarget != visible;
            veilTarget = visible;
            if (visible && instant && veilAlpha < 1f) {
                veilAlpha = 1f;
                changed = true;
            }
            if (changed) invalidate();
        }

        void clearVeil() {
            boolean hadVeil = veilAlpha > 0f || veilTarget;
            veilAlpha = 0f;
            veilTarget = false;
            veilTouched = false;
            if (hadVeil) invalidate();
        }

        boolean hasVeil() {
            return veilTarget || veilAlpha > 0.001f;
        }

        boolean veilNeedsAnim() {
            return (veilTarget && veilAlpha < 0.999f) || (!veilTarget && veilAlpha > 0.001f);
        }

        boolean stepVeil(float dt) {
            if (window.minimized) {
                clearVeil();
                return false;
            }
            float prev = veilAlpha;
            if (veilTarget) {
                veilAlpha = Math.min(1f, veilAlpha + dt / VEIL_FADE_IN_MS);
            } else {
                veilAlpha = Math.max(0f, veilAlpha - dt / VEIL_FADE_OUT_MS);
            }
            if (veilAlpha != prev) invalidate();
            return veilNeedsAnim();
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            veilAlpha = 0f;
            veilTarget = false;
            veilTouched = false;
            refreshActiveVeilFlag();
            if (!anyVeilAnimating()) stopVeilAnim();
            if (maxTitleBar.isOverlayFor(window.id)) clearMaxTitleState();
        }

        private boolean contextPress;

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            float x = event.getX(), y = event.getY();
            if (action == MotionEvent.ACTION_DOWN) {
                Hit target = hit(x, y);
                if (target == Hit.NONE) return false;
                if (pressed != null) return true;
                pressed = this;
                contextPress = DesktopTaskbarRightClick.isSecondaryDown(
                        event.isButtonPressed(MotionEvent.BUTTON_SECONDARY),
                        event.isButtonPressed(MotionEvent.BUTTON_PRIMARY));
                hit = target;
                resizeEdges = target == Hit.RESIZE
                        ? resizeMaskAt(x, y)
                        : DesktopSession.EDGE_NONE;
                startWidth = window.width;
                startHeight = window.height;
                startX = x;
                startY = y;
                slop = target.dragSlop(ViewConfiguration.get(getContext()).getScaledTouchSlop(), dp,
                        ExternalPointerTarget.isMouse(event), event.getDeviceId(), event.getButtonState());
                if (!focused && (hit == Hit.MOVE || hit == Hit.MENU || hit == Hit.RESIZE || hit == Hit.MARGIN)) host.select(window.id);
                invalidate();
                return true;
            }
            if (pressed != this) return false;
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                cancelWindowGesture();
                return true;
            }
            float dx = x - startX, dy = y - startY;
            boolean dragged = dx * dx + dy * dy > slop * slop;
            if (contextPress) {
                // A secondary click on a caption button must never close or resize the window.
                if (dragged) hit = Hit.NONE;
                if (action == MotionEvent.ACTION_UP) {
                    boolean menu = (hit == Hit.MOVE || hit == Hit.MENU) && hit == hit(x, y);
                    pressed = null;
                    hit = Hit.NONE;
                    invalidate();
                    if (menu) activate(Hit.MENU);
                }
                return true;
            }
            if (dragged && !desktop.moving()) {
                lastTap = 0;
                if (isOverlayMaximized() && hit != Hit.NONE && hit != Hit.MARGIN && hit != Hit.RESIZE
                        && dy < 0f && -dy > Math.abs(dx)) {
                    // Swiping up from anywhere on the revealed maximized title bar dismisses it without unsnapping.
                    hit = Hit.NONE;
                    pressed = null;
                    hideMaximizedTitleBar();
                    invalidate();
                    return true;
                }
                if (hit == Hit.MOVE || hit == Hit.MENU) {
                    hit = Hit.MOVE;
                    desktop.begin(window, DesktopSession.EDGE_NONE, startX, startY);
                    if (desktop.unsnapping(window.id)) syncMaxTitleTarget();
                } else if (hit == Hit.RESIZE)
                    desktop.begin(window, resizeEdges, startX, startY);
                else hit = Hit.NONE;
            }
            if (action == MotionEvent.ACTION_MOVE && desktop.moving()) {
                desktop.drag(x, y);
                host.preview(window.id);
                invalidate();
            } else if (action == MotionEvent.ACTION_UP) {
                Hit target = hit;
                hit = Hit.NONE;
                pressed = null;
                invalidate();
                if (desktop.moving()) {
                    if (desktop.commit(x, y)) host.rememberRatio(window);
                    host.changed(window.id, startWidth != window.width || startHeight != window.height);
                } else if (target == hit(x, y)) {
                    if (target == Hit.MOVE) {
                        if (lastTap != 0 && event.getEventTime() - lastTap <= ViewConfiguration.getDoubleTapTimeout()
                                && Math.abs(x - tapX) < 24 * dp && Math.abs(y - tapY) < 24 * dp) {
                            lastTap = 0;
                            activate(Hit.MAXIMIZE);
                        } else {
                            performClick();
                            lastTap = event.getEventTime();
                            tapX = x;
                            tapY = y;
                        }
                    } else activate(target);
                }
            }
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            activate(Hit.MOVE);
            return true;
        }

        @Override public boolean onHoverEvent(MotionEvent event) {
            // The frame spans the scene, but only caption and resize handles own the pointer.
            return hit(event.getX(), event.getY()) != Hit.NONE;
        }

        @Override public boolean onGenericMotionEvent(MotionEvent event) {
            return hit(event.getX(), event.getY()) != Hit.NONE;
        }

        private void activate(Hit action) {
            if (window.minimized || desktop.get(window.id) != window || !isShown()) return;
            switch (action) {
                case MINIMIZE:
                    desktop.minimize(window);
                    host.changed(window.id, false);
                    break;
                case MAXIMIZE:
                    desktop.toggleMax(window);
                    host.rememberRatio(window);
                    host.changed(window.id, true);
                    break;
                case MENU:
                    lastTap = 0;
                    host.desktopMenu(window, this);
                    break;
                case CLOSE: host.close(window.id); break;
                case MOVE: host.select(window.id); break;
                default: break;
            }
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.desktop_window_menu,
                    desktop.pinned(window) ? "窗口菜单，已置顶" : "窗口菜单"));
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button1, "最小化"));
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button2,
                    window.maximized() ? "还原" : "最大化"));
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button3, "关闭"));
        }

        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            if (action == R.id.desktop_window_menu) activate(Hit.MENU);
            else if (action == android.R.id.button1) activate(Hit.MINIMIZE);
            else if (action == android.R.id.button2) activate(Hit.MAXIMIZE);
            else if (action == android.R.id.button3) activate(Hit.CLOSE);
            else return super.performAccessibilityAction(action, args);
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float titleH = desktop.titleHeight();
            float l = window.left;
            float r = l + window.width, b = window.top + window.height;
            boolean overlayMax = isOverlayMaximized();
            boolean flushEdge = desktop.fillsWorkArea(window);
            float topR = flushEdge ? 0f : Math.min(DesktopSession.CORNER_DP * dp, Math.min(window.width * .5f, titleH * .5f));
            float botR = flushEdge ? 0f
                    : bottomRadiusPx >= 0f
                    ? Math.min(bottomRadiusPx, Math.min(window.width * .5f, window.height))
                    : Math.min(DesktopSession.CORNER_DP * dp, Math.min(window.width * .5f, window.height));
            int ink = focused ? 0xfff2f5f9 : 0x99d8dee8;

            if (window.insetX > 0 || window.insetY > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(null);
                paint.setColor(0xff14171e);
                if (botR > 0f) {
                    // Opposite contours leave the fitted app exposed, including its own rounded base.
                    framePath.rewind();
                    addContentOutline(l, window.top, r, b, botR, Path.Direction.CW);
                    addContentOutline(l + window.insetX, window.top + window.insetY,
                            r - window.insetX, b - window.insetY, botR, Path.Direction.CCW);
                    c.drawPath(framePath, paint);
                } else if (window.insetX > 0) {
                    c.drawRect(l, window.top, l + window.insetX, b, paint);
                    c.drawRect(r - window.insetX, window.top, r, b, paint);
                } else {
                    c.drawRect(l, window.top, r, window.top + window.insetY, paint);
                    c.drawRect(l, b - window.insetY, r, b, paint);
                }
            }

            if (veilAlpha > 0.005f && window.width > 2f && window.height > 2f) {
                drawVeil(c, l, window.top, r, b, botR);
            }

            float overlayTopInset = overlayMax ? maxTitleTopInset() : 0f;
            float visibleBottom = overlayMax ? maxTitleBar.visibleBottom(window.id, titleH, overlayTopInset) : 0f;
            boolean drawTitle = !overlayMax || visibleBottom > DesktopMaxTitleBar.VISIBLE_EPSILON_PX;
            float barBottom = overlayMax ? visibleBottom : window.top;
            float t = barBottom - titleH;

            if (drawTitle) {
                float mid = (t + barBottom) * .5f;
                if (overlayMax) {
                    if (t > 0f) {
                        // Seamless dark backdrop behind transient status bar / display cutout.
                        paint.setStyle(Paint.Style.FILL);
                        paint.setShader(null);
                        paint.setColor(focused ? 0xff222731 : 0xff171a21);
                        c.drawRect(l, 0f, r, t + 1f, paint);
                    }
                    float shadowH = 8f * dp;
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xffffffff);
                    sheenMatrix.setScale(1f, Math.max(1f, shadowH));
                    sheenMatrix.postTranslate(0f, barBottom);
                    overlayShadow.setLocalMatrix(sheenMatrix);
                    paint.setShader(overlayShadow);
                    c.drawRect(l, barBottom, r, barBottom + shadowH, paint);
                    paint.setShader(null);
                }

                // Title bar surface: opaque subtle top sheen on focused window, sealed 0.5px into the app edge.
                paint.setStyle(Paint.Style.FILL);
                if (focused) {
                    paint.setColor(0xffffffff);
                    sheenMatrix.setScale(1f, Math.max(1f, titleH + .5f));
                    sheenMatrix.postTranslate(0f, t);
                    focusedSheen.setLocalMatrix(sheenMatrix);
                    paint.setShader(focusedSheen);
                } else {
                    paint.setShader(null);
                    paint.setColor(0xff171a21);
                }
                frameRadii[0] = frameRadii[1] = frameRadii[2] = frameRadii[3] = topR;
                frameRadii[4] = frameRadii[5] = frameRadii[6] = frameRadii[7] = 0f;
                frameRect.set(l, t, r, barBottom + .5f);
                framePath.rewind();
                framePath.addRoundRect(frameRect, frameRadii, Path.Direction.CW);
                c.drawPath(framePath, paint);
                paint.setShader(null);

                // Crisp micro-bevel seam between title bar and app content (works on both light and dark apps).
                float hair = Math.max(1f, .5f * dp);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(hair);
                paint.setColor(focused ? 0x1affffff : 0x10ffffff);
                c.drawLine(l + dp, barBottom - hair * .5f, r - dp, barBottom - hair * .5f, paint);
                paint.setColor(focused ? 0x45000000 : 0x33000000);
                c.drawLine(l + dp, barBottom + hair * .5f, r - dp, barBottom + hair * .5f, paint);

                float unit = buttonWidth();
                float centerX = handleX();
                float textEnd = r - 3 * unit - 6 * dp;
                float textStart = centerX + HANDLE_HALF_DP * dp;
                if (icon != null && textEnd - textStart >= 18 * dp) {
                    int side = Math.round(Math.min(18 * dp, titleH * .54f));
                    int save = c.save();
                    c.translate(textStart, mid - side * .5f);
                    icon.setAlpha(focused ? 255 : 175);
                    icon.setBounds(0, 0, side, side);
                    icon.draw(c);
                    c.restoreToCount(save);
                    textStart += side + 8 * dp;
                }
                float textSize = Math.min(13 * dp, titleH * .5f);
                textPaint.setTextSize(textSize);
                textPaint.setColor(ink);
                float availTextW = Math.max(0f, textEnd - textStart);
                if (!desktop.compactTitle() && availTextW > 4 * dp && !label.isEmpty()) {
                    boolean sizeChanged = Math.abs(textSize - ellipsizedTextSize) > .25f;
                    if (sizeChanged || fullTitleWidth < 0f) {
                        fullTitleWidth = textPaint.measureText(label);
                        ellipsizedTextSize = textSize;
                        ellipsizedWidth = -1f;
                    }
                    if (fullTitleWidth <= availTextW) {
                        ellipsizedLabel = label;
                        ellipsizedWidth = availTextW;
                    } else if (Math.abs(availTextW - ellipsizedWidth) > .5f) {
                        ellipsizedLabel = TextUtils.ellipsize(label, textPaint, availTextW, TextUtils.TruncateAt.END);
                        ellipsizedWidth = availTextW;
                    }
                    c.drawText(ellipsizedLabel, 0, ellipsizedLabel.length(),
                            textStart, mid - (textPaint.ascent() + textPaint.descent()) * .5f, textPaint);
                }

                handle.draw(c, centerX, mid, dp, focused, hit == Hit.MENU, desktop.pinned(window), 0);

                float close = r - .5f * unit, max = close - unit, min = max - unit;
                float s = Math.min(4.6f * dp, unit * .16f);
                if (hit == Hit.CLOSE || hit == Hit.MAXIMIZE || hit == Hit.MINIMIZE) {
                    float cx = hit == Hit.CLOSE ? close : hit == Hit.MAXIMIZE ? max : min;
                    float pw = Math.min(15 * dp, unit * .40f), ph = Math.min(12 * dp, titleH * .36f);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(hit == Hit.CLOSE ? 0xd9e04f5f : 0x28ffffff);
                    c.drawRoundRect(cx - pw, mid - ph, cx + pw, mid + ph, 7 * dp, 7 * dp, paint);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * dp);
                paint.setColor(ink);
                c.drawLine(min - s, mid, min + s, mid, paint);
                if (window.maximized()) {
                    c.drawRoundRect(max - s, mid - .55f * s, max + .55f * s, mid + s, 1.4f * dp, 1.4f * dp, paint);
                    framePath.rewind();
                    framePath.moveTo(max - .45f * s, mid - s);
                    framePath.lineTo(max + s, mid - s);
                    framePath.lineTo(max + s, mid + .45f * s);
                    c.drawPath(framePath, paint);
                } else {
                    c.drawRoundRect(max - s, mid - s, max + s, mid + s, 1.8f * dp, 1.8f * dp, paint);
                }
                paint.setColor(hit == Hit.CLOSE ? 0xffffffff : ink);
                c.drawLine(close - s, mid - s, close + s, mid + s, paint);
                c.drawLine(close - s, mid + s, close + s, mid - s, paint);
            }

            // Unified silhouette border on floating/snapped windows; edge-filling windows stay flush.
            if (!flushEdge) {
                float edge = .5f * dp;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp);
                paint.setColor(focused ? 0x72000000 : 0x4d000000);
                strokeFrame(c, l - edge, t - edge, r + edge, b + edge, topR + edge, botR + edge);
                paint.setStrokeWidth(focused ? 1.15f * dp : .9f * dp);
                paint.setColor(focused ? 0x4affffff : 0x20ffffff);
                strokeFrame(c, l + edge, t + edge, r - edge, b - edge,
                        Math.max(0f, topR - edge), Math.max(0f, botR - edge));
            }

            if (desktop.canResize(window)) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.6f * dp);
                paint.setColor(0x44000000);
                boolean compactGrip = window.width < DesktopSession.MIN_WIDTH_DP * dp;
                grip(c, r, b, compactGrip);
                paint.setStrokeWidth(1.3f * dp);
                paint.setColor(focused ? 0xc8ffffff : 0x80ffffff);
                grip(c, r, b, compactGrip);
            }
            if (pressed == this && desktop.preview() != DesktopSession.Snap.NONE) {
                float pr = desktop.preview() == DesktopSession.Snap.FULL ? 0f : DesktopSession.CORNER_DP * dp;
                paint.setColor(0x2c7ec8ff);
                paint.setStyle(Paint.Style.FILL);
                c.drawRoundRect(desktop.previewLeft(), desktop.previewTop(), desktop.previewRight(),
                        desktop.previewBottom(), pr, pr, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * dp);
                paint.setColor(0xaa9ad8ff);
                c.drawRoundRect(desktop.previewLeft(), desktop.previewTop(), desktop.previewRight(),
                        desktop.previewBottom(), pr, pr, paint);
            }
        }

        private void addContentOutline(float l, float top, float r, float b, float botR, Path.Direction direction) {
            frameRadii[0] = frameRadii[1] = frameRadii[2] = frameRadii[3] = 0f;
            frameRadii[4] = frameRadii[5] = frameRadii[6] = frameRadii[7] = botR;
            frameRect.set(l, top, r, b);
            framePath.addRoundRect(frameRect, frameRadii, direction);
        }

        private void drawVeil(Canvas c, float l, float top, float r, float b, float botR) {
            float a = veilAlpha * (2f - veilAlpha);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((Math.round(255 * a) << 24) | 0xf5f6f8);
            framePath.rewind();
            addContentOutline(l, top, r, b, botR, Path.Direction.CW);
            c.drawPath(framePath, paint);

            float w = r - l, h = b - top;
            if (icon != null && w >= 32 * dp && h >= 32 * dp) {
                float cx = (l + r) * .5f, cy = (top + b) * .5f;
                float iconSize = Math.min(Math.min(w, h) * .72f,
                        Math.max(34 * dp, Math.min(64 * dp, Math.min(w, h) * .34f)));
                paint.setColor((Math.round(18 * a) << 24) | 0xffffff);
                c.drawCircle(cx, cy, iconSize * .68f, paint);
                int half = Math.round(iconSize * .5f);
                int ix = Math.round(cx) - half, iy = Math.round(cy) - half;
                icon.setAlpha(Math.round(255 * a));
                icon.setBounds(ix, iy, ix + half * 2, iy + half * 2);
                icon.draw(c);
                icon.setAlpha(255);
            }
        }

        private void strokeFrame(Canvas c, float l, float t, float r, float b, float tr, float br) {
            if (Math.abs(tr - br) <= .5f) {
                c.drawRoundRect(l, t, r, b, tr, tr, paint);
                return;
            }
            frameRadii[0] = frameRadii[1] = frameRadii[2] = frameRadii[3] = tr;
            frameRadii[4] = frameRadii[5] = frameRadii[6] = frameRadii[7] = br;
            frameRect.set(l, t, r, b);
            framePath.rewind();
            framePath.addRoundRect(frameRect, frameRadii, Path.Direction.CW);
            c.drawPath(framePath, paint);
        }

        private void grip(Canvas c, float right, float bottom, boolean compact) {
            if (compact) {
                // Keep the visual inside the corner and retain the full resize target.
                c.drawLine(right - 7.5f * dp, bottom - 2 * dp, right - 2 * dp, bottom - 7.5f * dp, paint);
                return;
            }
            c.drawLine(right - 13.5f * dp, bottom - 5 * dp, right - 5 * dp, bottom - 13.5f * dp, paint);
            c.drawLine(right - 9 * dp, bottom - 5 * dp, right - 5 * dp, bottom - 9 * dp, paint);
        }
    }
}
