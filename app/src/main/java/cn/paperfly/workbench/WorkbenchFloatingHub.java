package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.model.FloatingHubConfig;
import java.util.List;

/**
 * Unified edge-docked floating hub with flagship OEM sidebar feel (ColorOS / HyperOS style):
 * - Idle EDGE_BAR: ultra-slim 4.5dp x 48dp dual-contrast bar along left/right screen edge.
 * - Interactive inward pull: capsule smoothly slides out attached to the finger with damped
 *   elasticity, tactile detent haptic at threshold, velocity flick detection, and spring settle/retract.
 * - Keeps edgeBar permanently attached inside row across gestures so Android never cancels active touches.
 * - Expanded outward push or tap: smoothly slides capsule back into the edge bar.
 * - Vertical/cross-screen drag repositions height and snaps to left/right edge with spring ease.
 * - Long-press on the edge bar or capsule buttons silently opens FloatingHubEditor.
 * - Temporary enlargement displays a clear silver "回到原布局" pill.
 */
@SuppressLint("ViewConstructor")
final class WorkbenchFloatingHub extends FrameLayout {
    interface Listener {
        void onAction(FloatingHubConfig.Action action, View anchor);
        void onRestoreLayout();
        void onOpenEditor(View anchor);
        void onPositionChanged(boolean dockedRight, float verticalFraction);
        void onExpandedChanged(boolean expanded);
        default void onExpandInput() {}
        default void onBoundsChanged() {}
    }

    interface QuickNavHost {
        boolean canScrub();
        boolean canFoldOverview();
        boolean onScrubStart(float anchorCenterX, float anchorTopY, float anchorBottomY, float startFingerX);
        void onScrubMove(float localX, float rawY);
        void onScrubEnd(boolean commit);
        void onDoubleTap();
    }

    private static final int EDGE_HIT_W_DP = 24;
    private static final int EDGE_HIT_H_DP = 64;
    private static final int CAPSULE_BTN_DP = 36;
    private static final int SIDE_MARGIN_DP = 8;
    private static final int TOP_SAFE_DP = 58;
    private static final int BOTTOM_SAFE_DP = 76;

    private final Listener listener;
    private final int touchSlop;
    private final float density;
    private final float slideDistancePx;
    private int capsuleHeightPx;
    private final int longPressMs;
    private final DecelerateInterpolator decel = new DecelerateInterpolator(1.7f);
    private final OvershootInterpolator springOut = new OvershootInterpolator(0.95f);

    private final LinearLayout row;
    private final EdgeBarView edgeBar;
    private final LinearLayout capsule;
    private final LinearLayout restorePill;
    private final TextView restoreLabel;
    private final LinearLayout imeExpandPill;

    private FloatingHubConfig config = FloatingHubConfig.DEFAULT;
    private QuickNavHost quickNavHost;
    private List<FloatingHubConfig.Action> builtCapsuleActions;
    private Boolean builtRowRight;
    private boolean expanded;
    private boolean peeking;
    private boolean collapsing;
    private boolean restoreVisible;
    private boolean restoreOnly;
    private boolean imeExpandVisible;
    private int insetTopPx, insetBottomPx, insetLeftPx, insetRightPx;

    private boolean dragging;
    private boolean containerDragging;
    private float startReveal, startAlpha;
    private boolean pullingClose;
    private boolean detentArmed;
    private boolean dragMoved;
    private boolean longPressFired;
    private boolean scrubbing;
    private boolean awaitingSecondTap;
    private float downRawX, downRawY, startTx, startTy;
    private VelocityTracker velocityTracker;
    private final int[] hitLoc = new int[2];
    private final int[] parentLoc = new int[2];
    private final Rect scratchExcl = new Rect();
    private final Rect lastNotifiedExcl = new Rect();
    private final Runnable longPressTask;
    private final Runnable pendingSingleTap;

    WorkbenchFloatingHub(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        density = getResources().getDisplayMetrics().density;
        // Only the margin between bar and capsule lies between the leading edge and the screen.
        slideDistancePx = dp(EDGE_HIT_W_DP) + dp(SIDE_MARGIN_DP) + dp(CAPSULE_BTN_DP) + 2 * dp(4);
        this.pendingSingleTap = () -> {
            if (!awaitingSecondTap) return;
            awaitingSecondTap = false;
            setExpanded(!expanded);
        };
        this.longPressTask = () -> {
            if (!dragMoved && !peeking && !pullingClose && !restoreOnly) {
                if (!expanded && quickNavHost != null && quickNavHost.canScrub() && startQuickNavScrub()) {
                    longPressFired = true;
                    scrubbing = true;
                    settleInterruptedTransition();
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    return;
                }
                longPressFired = true;
                settleInterruptedTransition();
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                this.listener.onOpenEditor(anchorView());
            }
        };
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.longPressMs = ViewConfiguration.getLongPressTimeout();
        setClipChildren(false);
        setClipToPadding(false);

        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);

        edgeBar = new EdgeBarView(context);
        edgeBar.setContentDescription("工作台侧边栏把手，轻点或向内拉出展开，上下拖动调位置");
        edgeBar.setTooltipText("轻点/向内拉展开 · 拖动换位");

        capsule = new LinearLayout(context);
        capsule.setOrientation(LinearLayout.VERTICAL);
        capsule.setGravity(Gravity.CENTER_HORIZONTAL);
        capsule.setBackground(WorkbenchUi.glass(context, 22));
        capsule.setElevation(dp(10));
        capsule.setPadding(dp(4), dp(5), dp(4), dp(5));

        restorePill = new LinearLayout(context);
        restorePill.setOrientation(LinearLayout.HORIZONTAL);
        restorePill.setGravity(Gravity.CENTER_VERTICAL);
        restorePill.setBackground(WorkbenchUi.touch(context, WorkbenchUi.ACCENT, 18));
        restorePill.setElevation(dp(10));
        restorePill.setPadding(dp(10), dp(7), dp(12), dp(7));
        restorePill.setFocusable(true);
        restorePill.setContentDescription("回到原布局");
        ImageView restoreIcon = WorkbenchUi.icon(context, WorkbenchIcon.Kind.COLLAPSE, WorkbenchUi.ON_ACCENT);
        restorePill.addView(restoreIcon, new LinearLayout.LayoutParams(dp(15), dp(15)));
        restoreLabel = WorkbenchUi.text(context, "回到原布局", 12, WorkbenchUi.ON_ACCENT);
        restoreLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        restoreLabel.setSingleLine(true);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-2, -2);
        lblLp.leftMargin = dp(5);
        restorePill.addView(restoreLabel, lblLp);
        restorePill.setOnClickListener(v -> listener.onRestoreLayout());

        imeExpandPill = new LinearLayout(context);
        imeExpandPill.setOrientation(LinearLayout.HORIZONTAL);
        imeExpandPill.setGravity(Gravity.CENTER_VERTICAL);
        imeExpandPill.setBackground(WorkbenchUi.touch(context, WorkbenchUi.ACCENT, 18));
        imeExpandPill.setElevation(dp(10));
        imeExpandPill.setPadding(dp(10), dp(7), dp(12), dp(7));
        imeExpandPill.setFocusable(true);
        imeExpandPill.setContentDescription("临时展开当前输入窗口");
        ImageView expandIcon = WorkbenchUi.icon(context, WorkbenchIcon.Kind.RESIZE, WorkbenchUi.ON_ACCENT);
        imeExpandPill.addView(expandIcon, new LinearLayout.LayoutParams(dp(15), dp(15)));
        TextView expandLabel = WorkbenchUi.text(context, "展开输入", 12, WorkbenchUi.ON_ACCENT);
        expandLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        expandLabel.setSingleLine(true);
        LinearLayout.LayoutParams expandLblLp = new LinearLayout.LayoutParams(-2, -2);
        expandLblLp.leftMargin = dp(5);
        imeExpandPill.addView(expandLabel, expandLblLp);
        imeExpandPill.setOnClickListener(v -> listener.onExpandInput());

        addView(row, new LayoutParams(-2, -2));
        syncRowOrder(true);
        rebuildCapsuleButtons();
        syncVisibility();
    }

    void setQuickNavHost(QuickNavHost host) {
        this.quickNavHost = host;
    }

    void setImeExpandVisible(boolean visible) {
        if (imeExpandVisible == visible) return;
        imeExpandVisible = visible;
        syncVisibility();
        if (!dragging) snapToConfig(false);
    }

    void finishScrubFromHost() {
        removeCallbacks(longPressTask);
        removeCallbacks(pendingSingleTap);
        awaitingSecondTap = false;
        if (scrubbing) {
            scrubbing = false;
            longPressFired = false;
            edgeBar.pressed = false;
            edgeBar.invalidate();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        }
    }

    @Override public void setVisibility(int visibility) {
        if (visibility != VISIBLE) finishScrubFromHost();
        super.setVisibility(visibility);
    }

    private boolean startQuickNavScrub() {
        ViewParent parent = getParent();
        if (!(parent instanceof View) || quickNavHost == null) return false;
        View host = (View) parent;
        host.getLocationOnScreen(parentLoc);
        edgeBar.getLocationOnScreen(hitLoc);
        float anchorCenterX = (hitLoc[0] - parentLoc[0]) + edgeBar.getWidth() * 0.5f;
        float anchorTopY = hitLoc[1] - parentLoc[1];
        float anchorBottomY = anchorTopY + edgeBar.getHeight();
        float localFingerX = downRawX - parentLoc[0];
        return quickNavHost.onScrubStart(anchorCenterX, anchorTopY, anchorBottomY, localFingerX);
    }

    static WorkbenchIcon.Kind iconFor(FloatingHubConfig.Action action) {
        if (action == null) return WorkbenchIcon.Kind.MENU;
        switch (action) {
            case DOCK: return WorkbenchIcon.Kind.DOCK;
            case SWITCH_MODE: return WorkbenchIcon.Kind.MULTITASK;
            case OPEN_ON_PHYSICAL: return WorkbenchIcon.Kind.PHYSICAL_SCREEN;
            case ADD_APP: return WorkbenchIcon.Kind.PLUS;
            case FULLSCREEN: return WorkbenchIcon.Kind.FULLSCREEN;
            case BACK_APP: return WorkbenchIcon.Kind.BACK;
            case TRANSFER_SHELF: return WorkbenchIcon.Kind.CLIPBOARD;
            case HOME: return WorkbenchIcon.Kind.EXIT;
            case MENU:
            default: return WorkbenchIcon.Kind.MENU;
        }
    }

    FloatingHubConfig config() {
        return config;
    }

    boolean isExpanded() {
        return expanded;
    }

    View anchorView() {
        if (capsule.getVisibility() == VISIBLE) return capsule;
        if (restorePill.getVisibility() == VISIBLE) return restorePill;
        return edgeBar;
    }

    void setSafeInsets(int left, int top, int right, int bottom) {
        if (insetLeftPx == left && insetTopPx == top && insetRightPx == right && insetBottomPx == bottom) return;
        insetLeftPx = left;
        insetTopPx = top;
        insetRightPx = right;
        insetBottomPx = bottom;
        if (!dragging) snapToConfig(false);
    }

    void applyConfig(FloatingHubConfig next) {
        if (next == null) next = FloatingHubConfig.DEFAULT;
        boolean actionsChanged = !config.actions.equals(next.actions);
        boolean styleChanged = config.idleStyle != next.idleStyle;
        boolean sideChanged = config.dockedRight != next.dockedRight;
        config = next;
        if (actionsChanged || styleChanged || sideChanged) {
            capsule.animate().cancel();
            endSlideTracking();
            collapsing = false;
            resetCapsuleTransforms();
            if (sideChanged) syncRowOrder(false);
            if (actionsChanged) rebuildCapsuleButtons();
            syncVisibility();
        }
        if (!dragging) snapToConfig(false);
    }

    void setRestoreState(boolean showRestore, boolean onlyRestore) {
        if (restoreVisible == showRestore && restoreOnly == onlyRestore) return;
        restoreVisible = showRestore;
        restoreOnly = onlyRestore;
        if (onlyRestore) {
            capsule.animate().cancel();
            expanded = false;
            endSlideTracking();
            collapsing = false;
            resetCapsuleTransforms();
        }
        syncVisibility();
        if (!dragging) snapToConfig(false);
    }

    void setExpanded(boolean value) {
        if (restoreOnly) value = false;
        if (expanded == value && !peeking && !pullingClose) return;
        settleCapsule(value, 0f);
    }

    // Tap, pull, reversal and cancellation all start from the currently displayed pose.
    private void settleCapsule(boolean open, float towardTargetDpPerSecond) {
        boolean changed = expanded != open;
        boolean wasHidden = capsule.getVisibility() != VISIBLE;
        capsule.animate().cancel();
        expanded = open;
        endSlideTracking();
        collapsing = !open && !wasHidden && config.idleStyle == FloatingHubConfig.IdleStyle.EDGE_BAR;
        if (wasHidden && open) {
            syncVisibility();
            capsule.setTranslationX(capsuleOffEdgeTranslation());
            capsule.setAlpha(0f);
        } else if (!open && !collapsing) {
            syncVisibility();
        } else {
            // A preview disables every button. Enable them on release without resetting translation.
            syncCapsuleInteractivity();
        }
        if (open || collapsing) {
            float target = open ? 0f : capsuleOffEdgeTranslation();
            float remaining = (target - capsule.getTranslationX()) / slideDistancePx;
            capsule.animate()
                    .translationX(target)
                    .alpha(open ? 1f : 0f)
                    .setDuration(StageChromePolicy.sidebarSettleMillis(remaining, towardTargetDpPerSecond))
                    .setInterpolator(open ? springOut : decel)
                    .withEndAction(open ? null : this::finishCollapse)
                    .start();
        }
        if (changed) listener.onExpandedChanged(open);
    }

    private void finishCollapse() {
        if (!collapsing) return;
        collapsing = false;
        syncVisibility();
        resetCapsuleTransforms();
    }

    boolean collapse() {
        if (!expanded && !peeking) return false;
        setExpanded(false);
        return true;
    }

    /** Cleanly settle any cancelled expand/collapse animation back to a deterministic state. */
    private void settleInterruptedTransition() {
        capsule.animate().cancel();
        if (collapsing || (!expanded && peeking)) {
            collapsing = false;
            peeking = false;
            resetCapsuleTransforms();
            syncVisibility();
            snapToConfig(false);
        } else if (expanded) {
            resetCapsuleTransforms();
        }
    }

    /** Compute local system gesture exclusion rect for the slim edge bar (null/empty when hidden). */
    boolean exclusionRect(Rect out, int sceneWidth, int sceneHeight) {
        if (getVisibility() != VISIBLE || sceneWidth <= 0 || sceneHeight <= 0 || restoreOnly) return false;
        int w = dp(StageChromePolicy.EDGE_EXCLUSION_WIDTH_DP);
        int h = dp(StageChromePolicy.EDGE_EXCLUSION_HEIGHT_DP);
        int centerY = Math.round(getTranslationY() + Math.max(dp(EDGE_HIT_H_DP), getHeight()) * 0.5f);
        int[] range = StageChromePolicy.edgeExclusionVerticalRange(centerY, h, sceneHeight);
        if (range[1] <= range[0]) return false;
        if (config.dockedRight) {
            out.set(Math.max(0, sceneWidth - w), range[0], sceneWidth, range[1]);
        } else {
            out.set(0, range[0], Math.min(sceneWidth, w), range[1]);
        }
        return !out.isEmpty();
    }

    boolean hits(float rawX, float rawY) {
        if (getVisibility() != VISIBLE) return false;
        getLocationOnScreen(hitLoc);
        return rawX >= hitLoc[0] && rawX < hitLoc[0] + getWidth()
                && rawY >= hitLoc[1] && rawY < hitLoc[1] + getHeight();
    }

    private float capsuleOffEdgeTranslation() {
        return config.dockedRight ? slideDistancePx : -slideDistancePx;
    }

    private void resetCapsuleTransforms() {
        capsule.setTranslationX(0f);
        capsule.setAlpha(1f);
    }

    private void beginSlide(boolean closing) {
        capsule.animate().cancel();
        startReveal = capsule.getVisibility() == VISIBLE
                ? 1f - capsule.getTranslationX() / capsuleOffEdgeTranslation() : 0f;
        startAlpha = capsule.getVisibility() == VISIBLE ? capsule.getAlpha() : 0f;
        pullingClose = closing;
        peeking = !closing;
        collapsing = detentArmed = false;
        syncVisibility();
    }

    private void endSlideTracking() {
        recycleVelocityTracker();
        peeking = pullingClose = detentArmed = false;
        edgeBar.setPullVisual(0f, false);
    }

    private float inwardTravel(MotionEvent event) {
        float dx = (event.getRawX() - downRawX) / density;
        return config.dockedRight ? -dx : dx;
    }

    private void updateSlide(MotionEvent event) {
        float inward = inwardTravel(event);
        float travel = pullingClose ? -inward : inward;
        boolean ready = StageChromePolicy.sidebarReady(travel, detentArmed);
        if (ready && !detentArmed) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        detentArmed = ready;

        float reveal = StageChromePolicy.sidebarReveal(startReveal, travel, touchSlop / density, pullingClose);
        capsule.setTranslationX(capsuleOffEdgeTranslation() * (1f - reveal));
        capsule.setAlpha(pullingClose ? Math.min(startAlpha, reveal * 2.25f)
                : Math.min(1f, startAlpha + (reveal - startReveal) * 2.25f));
        edgeBar.setPullVisual(Math.min(1f, Math.abs(reveal - startReveal)), ready);
    }

    private void finishSlide(MotionEvent event) {
        float velocity = 0f;
        if (velocityTracker != null && event.getActionMasked() == MotionEvent.ACTION_UP) {
            velocityTracker.addMovement(event);
            velocityTracker.computeCurrentVelocity(1000);
            float vx = velocityTracker.getXVelocity() / density;
            velocity = config.dockedRight ? -vx : vx;
        }
        float travel = inwardTravel(event);
        if (pullingClose) {
            travel = -travel;
            velocity = -velocity;
        }
        boolean commit = event.getActionMasked() == MotionEvent.ACTION_UP
                && StageChromePolicy.shouldCommitSidebarPull(travel, velocity, detentArmed);
        boolean open = pullingClose ? !commit : commit;
        settleCapsule(open, commit ? velocity : -velocity);
    }

    private void notifyBoundsIfChanged() {
        ViewParent parent = getParent();
        if (!(parent instanceof View)) return;
        View host = (View) parent;
        boolean hasExcl = exclusionRect(scratchExcl, host.getWidth(), host.getHeight());
        if (!hasExcl) scratchExcl.setEmpty();
        if (!scratchExcl.equals(lastNotifiedExcl)) {
            lastNotifiedExcl.set(scratchExcl);
            listener.onBoundsChanged();
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (restoreOnly || edgeBar.getVisibility() == VISIBLE && !expanded && !peeking
                && config.idleStyle == FloatingHubConfig.IdleStyle.EDGE_BAR) {
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downRawX = event.getRawX();
            downRawY = event.getRawY();
            startTx = getTranslationX();
            startTy = getTranslationY();
            containerDragging = false;
            // A short flick may only produce one MOVE beyond slop. Include the button's
            // initial samples, before we know whether the child click will be intercepted.
            if (expanded && config.idleStyle == FloatingHubConfig.IdleStyle.EDGE_BAR) {
                startVelocityTracking(event);
            }
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (velocityTracker != null) velocityTracker.addMovement(event);
            float dx = event.getRawX() - downRawX;
            float dy = event.getRawY() - downRawY;
            StageChromePolicy.SidebarMove move = StageChromePolicy.classifySidebarMove(
                    expanded, config.dockedRight, dx, dy, touchSlop);
            if (!containerDragging && move != StageChromePolicy.SidebarMove.PENDING) {
                animate().cancel();
                // The visible handle is only a few dp from the edge. Allow pushing the menu
                // itself back, while keeping vertical and cross-screen repositioning intact.
                if (config.idleStyle == FloatingHubConfig.IdleStyle.EDGE_BAR
                        && move == StageChromePolicy.SidebarMove.PUSH_CLOSE) {
                    beginSlide(true);
                    updateSlide(event);
                    return true;
                }
                recycleVelocityTracker();
                settleInterruptedTransition();
                containerDragging = true;
                dragging = true;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            recycleVelocityTracker();
            containerDragging = false;
            dragging = false;
        }
        return false;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (pullingClose) {
            if (action == MotionEvent.ACTION_MOVE) {
                if (velocityTracker != null) velocityTracker.addMovement(event);
                updateSlide(event);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                finishSlide(event);
            }
            return true;
        }
        if (!containerDragging) {
            // No button accepted DOWN (for example the space between two actions).
            if (action == MotionEvent.ACTION_DOWN) recycleVelocityTracker();
            return super.onTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            ViewParent parent = getParent();
            if (parent instanceof View) {
                View host = (View) parent;
                float maxX = Math.max(0f, host.getWidth() - getWidth());
                float maxY = Math.max(0f, host.getHeight() - getHeight());
                setTranslationX(Math.max(0f, Math.min(maxX, startTx + (event.getRawX() - downRawX))));
                setTranslationY(Math.max(0f, Math.min(maxY, startTy + (event.getRawY() - downRawY))));
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            containerDragging = false;
            dragging = false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            if (action == MotionEvent.ACTION_UP) {
                handleEdgeDragEnd(getTranslationX(), getTranslationY());
            } else {
                snapToConfig(true);
            }
            return true;
        }
        return true;
    }

    /** Keep all three children permanently attached in docked order; never remove edgeBar mid-gesture. */
    private void syncRowOrder(boolean force) {
        if (!force && builtRowRight != null && builtRowRight == config.dockedRight) return;
        builtRowRight = config.dockedRight;
        row.removeAllViews();
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(EDGE_HIT_W_DP), dp(EDGE_HIT_H_DP));
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(-2, -2);
        capLp.leftMargin = dp(SIDE_MARGIN_DP);
        capLp.rightMargin = dp(SIDE_MARGIN_DP);
        LinearLayout.LayoutParams resLp = new LinearLayout.LayoutParams(-2, dp(36));
        resLp.leftMargin = dp(6);
        resLp.rightMargin = dp(6);
        LinearLayout.LayoutParams imeLp = new LinearLayout.LayoutParams(-2, dp(36));
        imeLp.leftMargin = dp(6);
        imeLp.rightMargin = dp(6);
        if (config.dockedRight) {
            row.addView(restorePill, resLp);
            row.addView(imeExpandPill, imeLp);
            row.addView(capsule, capLp);
            row.addView(edgeBar, barLp);
        } else {
            row.addView(edgeBar, barLp);
            row.addView(capsule, capLp);
            row.addView(imeExpandPill, imeLp);
            row.addView(restorePill, resLp);
        }
    }

    private void rebuildCapsuleButtons() {
        List<FloatingHubConfig.Action> actions = config.verticalOrderedActions();
        if (builtCapsuleActions != null && builtCapsuleActions.equals(actions)) return;
        builtCapsuleActions = actions;
        capsule.removeAllViews();
        Context c = getContext();
        int btnSize = dp(CAPSULE_BTN_DP);
        capsuleHeightPx = capsule.getPaddingTop() + capsule.getPaddingBottom() + btnSize * actions.size();
        for (int i = 0; i < actions.size(); i++) {
            FloatingHubConfig.Action act = actions.get(i);
            if (i > 0) {
                View sep = new View(c);
                sep.setBackgroundColor(0x22ffffff);
                LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(dp(18), Math.max(1, dp(0.75f)));
                sepLp.topMargin = dp(2);
                sepLp.bottomMargin = dp(2);
                capsuleHeightPx += sepLp.height + sepLp.topMargin + sepLp.bottomMargin;
                capsule.addView(sep, sepLp);
            }
            FrameLayout btn = new FrameLayout(c);
            boolean isMenu = act == FloatingHubConfig.Action.MENU;
            btn.setBackground(WorkbenchUi.touch(c, isMenu ? 0x24ffffff : 0, 18));
            btn.setFocusable(true);
            btn.setContentDescription(act.label);
            btn.setTooltipText(act.label);
            ImageView iv = WorkbenchUi.icon(c, iconFor(act), WorkbenchUi.INK);
            btn.addView(iv, new LayoutParams(dp(18), dp(18), Gravity.CENTER));
            btn.setOnClickListener(v -> {
                if (!isCapsuleInteractive()) return;
                if (config.idleStyle == FloatingHubConfig.IdleStyle.EDGE_BAR && expanded) {
                    setExpanded(false);
                }
                listener.onAction(act, anchorView());
            });
            btn.setOnLongClickListener(v -> {
                if (!isCapsuleInteractive()) return false;
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                listener.onOpenEditor(anchorView());
                return true;
            });
            capsule.addView(btn, new LinearLayout.LayoutParams(btnSize, btnSize));
        }
    }

    private boolean isCapsuleInteractive() {
        if (restoreOnly || peeking || collapsing || pullingClose) return false;
        return expanded || config.idleStyle == FloatingHubConfig.IdleStyle.TRANSLUCENT_CAPSULE;
    }

    private void syncCapsuleInteractivity() {
        boolean interactive = isCapsuleInteractive();
        for (int i = 0; i < capsule.getChildCount(); i++) {
            View child = capsule.getChildAt(i);
            if (child instanceof FrameLayout) {
                child.setEnabled(interactive);
                child.setClickable(interactive);
                child.setLongClickable(interactive);
            }
        }
    }

    private void syncVisibility() {
        boolean showCapsule = !restoreOnly
                && (expanded || peeking || collapsing || config.idleStyle == FloatingHubConfig.IdleStyle.TRANSLUCENT_CAPSULE);
        boolean showEdgeBar = !restoreOnly && (config.idleStyle == FloatingHubConfig.IdleStyle.EDGE_BAR || !showCapsule);
        boolean showRestorePill = restoreVisible && !expanded && !peeking && !collapsing;
        boolean showImeExpandPill = imeExpandVisible && !restoreVisible && !restoreOnly && !expanded && !peeking && !collapsing;

        if (showCapsule) {
            if (!expanded && !peeking && !collapsing && !pullingClose) {
                capsule.setTranslationX(0f);
                capsule.setAlpha(0.62f);
            }
            syncCapsuleInteractivity();
            if (capsule.getVisibility() != VISIBLE) capsule.setVisibility(VISIBLE);
        } else if (capsule.getVisibility() != GONE) {
            capsule.setVisibility(GONE);
        }

        int barVis = showEdgeBar ? VISIBLE : GONE;
        if (edgeBar.getVisibility() != barVis) edgeBar.setVisibility(barVis);
        int resVis = showRestorePill ? VISIBLE : GONE;
        if (restorePill.getVisibility() != resVis) restorePill.setVisibility(resVis);
        int imeVis = showImeExpandPill ? VISIBLE : GONE;
        if (imeExpandPill.getVisibility() != imeVis) imeExpandPill.setVisibility(imeVis);
        edgeBar.invalidate();
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!dragging) {
            snapToConfig(false);
            notifyBoundsIfChanged();
        }
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(longPressTask);
        removeCallbacks(pendingSingleTap);
        awaitingSecondTap = false;
        scrubbing = false;
        recycleVelocityTracker();
        capsule.animate().cancel();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    private void startVelocityTracking(MotionEvent down) {
        // EdgeBarView may take over the same DOWN in its own local coordinates.
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
        else velocityTracker.clear();
        velocityTracker.addMovement(down);
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    // Normalize the center of the handle, not the top of a row whose height changes mid-pull.
    private float dockInset(int marginDp, int safeInsetPx, int height) {
        if (restoreOnly || config.idleStyle != FloatingHubConfig.IdleStyle.EDGE_BAR) {
            return Math.max(dp(marginDp), safeInsetPx) + height * 0.5f;
        }
        int handleHeight = dp(EDGE_HIT_H_DP);
        return StageChromePolicy.sidebarCenterInset(dp(marginDp), safeInsetPx,
                handleHeight, Math.max(handleHeight, capsuleHeightPx));
    }

    void snapToConfig(boolean animateMove) {
        ViewParent parent = getParent();
        if (!(parent instanceof View)) return;
        View host = (View) parent;
        int hostW = host.getWidth();
        int hostH = host.getHeight();
        int selfW = getWidth() > 0 ? getWidth() : getMeasuredWidth();
        int selfH = getHeight() > 0 ? getHeight() : getMeasuredHeight();
        if (hostW <= 0 || hostH <= 0 || selfW <= 0 || selfH <= 0) return;

        float minX = insetLeftPx;
        float maxX = Math.max(minX, hostW - selfW - insetRightPx);
        float targetX = config.dockedRight ? maxX : minX;

        float minY = dockInset(TOP_SAFE_DP, insetTopPx, selfH) - selfH * 0.5f;
        float maxY = Math.max(minY, hostH - dockInset(BOTTOM_SAFE_DP, insetBottomPx, selfH) - selfH * 0.5f);
        float spanY = Math.max(0f, maxY - minY);
        float normalized = (config.verticalFraction - FloatingHubConfig.MIN_VERTICAL_FRACTION)
                / (FloatingHubConfig.MAX_VERTICAL_FRACTION - FloatingHubConfig.MIN_VERTICAL_FRACTION);
        float targetY = minY + spanY * Math.max(0f, Math.min(1f, normalized));

        animate().cancel();
        if (animateMove) {
            animate().translationX(targetX).translationY(targetY).setDuration(220)
                    .setInterpolator(decel)
                    .withEndAction(this::notifyBoundsIfChanged).start();
        } else {
            setTranslationX(targetX);
            setTranslationY(targetY);
            notifyBoundsIfChanged();
        }
    }

    private void handleEdgeDragEnd(float finalTx, float finalTy) {
        ViewParent parent = getParent();
        if (!(parent instanceof View)) return;
        View host = (View) parent;
        int hostW = host.getWidth();
        int hostH = host.getHeight();
        if (hostW <= 0 || hostH <= 0) return;

        boolean nextRight = (finalTx + getWidth() * 0.5f) > hostW * 0.5f;
        int height = getHeight();
        float minY = dockInset(TOP_SAFE_DP, insetTopPx, height) - height * 0.5f;
        float maxY = Math.max(minY, hostH - dockInset(BOTTOM_SAFE_DP, insetBottomPx, height) - height * 0.5f);
        float spanY = Math.max(1f, maxY - minY);
        float ratio = Math.max(0f, Math.min(1f, (finalTy - minY) / spanY));
        float nextFrac = FloatingHubConfig.MIN_VERTICAL_FRACTION
                + ratio * (FloatingHubConfig.MAX_VERTICAL_FRACTION - FloatingHubConfig.MIN_VERTICAL_FRACTION);
        FloatingHubConfig updated = config.withPosition(nextRight, nextFrac);
        boolean sideChanged = updated.dockedRight != config.dockedRight;
        config = updated;
        if (sideChanged) syncRowOrder(false);
        syncVisibility();
        snapToConfig(true);
        listener.onPositionChanged(config.dockedRight, config.verticalFraction);
    }

    private final class EdgeBarView extends View {
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean pressed;
        private float pullProgress;
        private boolean pullReady;

        EdgeBarView(Context context) {
            super(context);
            setFocusable(true);
            haloPaint.setStyle(Paint.Style.FILL);
            barPaint.setStyle(Paint.Style.FILL);
        }

        void setPullVisual(float progress, boolean ready) {
            if (Math.abs(pullProgress - progress) < 0.01f && pullReady == ready) return;
            pullProgress = progress;
            pullReady = ready;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            float grow = pressed ? 1f : 0f;
            float stretch = Math.max(grow, pullProgress);
            float barW = (4.5f + 1.8f * stretch) * d;
            float barH = (48f + 9f * stretch) * d;
            float cy = getHeight() * 0.5f;
            float inwardShift = pullProgress * 4.5f * d;
            float left = config.dockedRight
                    ? (getWidth() - dp(3) - barW - inwardShift)
                    : (dp(3) + inwardShift);
            haloPaint.setColor(pullReady ? 0xb40a0e14 : pressed ? 0x990a0e14 : 0x780a0e14);
            barPaint.setColor(pullReady ? 0xffffffff : pressed ? 0xf8ffffff : 0xeef5f7fa);
            float haloPad = (1.35f + 0.35f * stretch) * d;
            canvas.drawRoundRect(left - haloPad, cy - barH * 0.5f - haloPad,
                    left + barW + haloPad, cy + barH * 0.5f + haloPad,
                    (barW + haloPad * 2f) * 0.5f, (barW + haloPad * 2f) * 0.5f, haloPaint);
            canvas.drawRoundRect(left, cy - barH * 0.5f, left + barW, cy + barH * 0.5f,
                    barW * 0.5f, barW * 0.5f, barPaint);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                WorkbenchFloatingHub.this.animate().cancel();
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                startTx = WorkbenchFloatingHub.this.getTranslationX();
                startTy = WorkbenchFloatingHub.this.getTranslationY();
                dragging = false;
                dragMoved = false;
                longPressFired = false;
                scrubbing = false;
                pressed = true;
                pullProgress = 0f;
                pullReady = false;
                invalidate();
                startVelocityTracking(event);
                removeCallbacks(longPressTask);
                if (awaitingSecondTap) {
                    removeCallbacks(pendingSingleTap);
                    awaitingSecondTap = false;
                    if (quickNavHost != null && quickNavHost.canFoldOverview()) {
                        recycleVelocityTracker();
                        longPressFired = true;
                        pressed = false;
                        invalidate();
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        quickNavHost.onDoubleTap();
                        return true;
                    }
                }
                postDelayed(longPressTask, longPressMs);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (scrubbing) {
                    ViewParent parent = WorkbenchFloatingHub.this.getParent();
                    if (parent instanceof View && quickNavHost != null) {
                        ((View) parent).getLocationOnScreen(parentLoc);
                        quickNavHost.onScrubMove(event.getRawX() - parentLoc[0], event.getRawY());
                    }
                    return true;
                }
                if (longPressFired) return true;
                if (velocityTracker != null) velocityTracker.addMovement(event);
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;

                if (!dragMoved) {
                    StageChromePolicy.SidebarMove move = StageChromePolicy.classifySidebarMove(
                            expanded, config.dockedRight, dx, dy, touchSlop);
                    if (move == StageChromePolicy.SidebarMove.PENDING) return true;
                    removeCallbacks(longPressTask);
                    dragMoved = true;
                    if (move == StageChromePolicy.SidebarMove.DRAG) {
                        settleInterruptedTransition();
                        dragging = true;
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    } else {
                        beginSlide(move == StageChromePolicy.SidebarMove.PUSH_CLOSE);
                    }
                }

                if (peeking || pullingClose) {
                    updateSlide(event);
                    return true;
                }

                if (dragging) {
                    ViewParent parent = WorkbenchFloatingHub.this.getParent();
                    if (parent instanceof View) {
                        View host = (View) parent;
                        float maxX = Math.max(0f, host.getWidth() - WorkbenchFloatingHub.this.getWidth());
                        float maxY = Math.max(0f, host.getHeight() - WorkbenchFloatingHub.this.getHeight());
                        WorkbenchFloatingHub.this.setTranslationX(Math.max(0f, Math.min(maxX, startTx + dx)));
                        WorkbenchFloatingHub.this.setTranslationY(Math.max(0f, Math.min(maxY, startTy + dy)));
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(longPressTask);
                boolean wasScrubbing = scrubbing;
                boolean wasDragging = dragging;
                if (!peeking && !pullingClose) recycleVelocityTracker();
                boolean wasMoved = dragMoved;
                boolean wasLongPress = longPressFired;
                scrubbing = false;
                dragging = false;
                dragMoved = false;
                longPressFired = false;
                pressed = false;
                invalidate();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);

                if (wasScrubbing) {
                    if (quickNavHost != null) quickNavHost.onScrubEnd(action == MotionEvent.ACTION_UP);
                } else if (peeking || pullingClose) {
                    finishSlide(event);
                } else if (wasDragging) {
                    if (action == MotionEvent.ACTION_UP) {
                        handleEdgeDragEnd(WorkbenchFloatingHub.this.getTranslationX(),
                                WorkbenchFloatingHub.this.getTranslationY());
                    } else {
                        snapToConfig(true);
                    }
                } else if (!wasMoved && !wasLongPress && action == MotionEvent.ACTION_UP) {
                    performClick();
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    settleInterruptedTransition();
                }
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override public boolean performClick() {
            super.performClick();
            if (!expanded && quickNavHost != null && quickNavHost.canFoldOverview()) {
                awaitingSecondTap = true;
                removeCallbacks(pendingSingleTap);
                postDelayed(pendingSingleTap, 220L);
                return true;
            }
            setExpanded(!expanded);
            return true;
        }
    }

    private int dp(float value) {
        return WorkbenchUi.dp(getContext(), value);
    }
}
