package cn.paperfly.workbench;

import java.util.Objects;

/**
 * Pure-Java state machine for auto-hiding the title bar of a maximized PC window.
 * Supports top-edge mouse hover reveal (with short dwell & auto-hide on leave) and
 * single-finger top-edge pull-down reveal (with live tracking & tap-outside dismiss),
 * without allocating objects on touch/hover hot paths.
 */
final class DesktopMaxTitleBar {
    static final float HOVER_TRIGGER_DP = 4f;
    static final float HOVER_KEEP_SLOP_DP = 8f;
    static final float TOUCH_EDGE_DP = 28f;
    static final float TOUCH_EDGE_BELOW_STATUS_DP = 16f;
    static final float TOUCH_EDGE_MAX_FRACTION = 0.18f;
    static final float SWIPE_SLOPE_RATIO = 1.4f;
    static final float COMMIT_FRACTION = 0.45f;
    static final float VISIBLE_EPSILON_PX = 0.5f;
    static final long HOVER_DWELL_MS = 120L;
    static final long HOVER_HIDE_DELAY_MS = 350L;
    static final long TOUCH_HIDE_DELAY_MS = 3500L;
    static final float SHOW_ANIM_MS = 160f;
    static final float HIDE_ANIM_MS = 180f;

    enum PendingTimer { NONE, DWELL_REVEAL, AUTO_HIDE }
    enum TouchDecision { PASS, CLAIM_NOW, CONSUME }

    private String windowId;
    private float progress;
    private float target;
    private boolean menuLocked;
    private boolean pointerHeld;
    private boolean openedByTouch;
    private boolean hoverPendingReveal;
    private boolean hoverInsideTitle;
    private PendingTimer timer = PendingTimer.NONE;
    private long timerDeadlineMs = -1L;

    private boolean touchTracking;
    private boolean touchClaimed;
    private boolean touchDraining;
    private float touchStartX, touchStartY;
    private float touchTitleHeight = 1f;
    private float touchSlop = 1f;

    String windowId() { return windowId; }
    float progress() { return progress; }
    float target() { return target; }
    boolean isOverlayFor(String id) { return windowId != null && windowId.equals(id); }
    float progressFor(String id) { return isOverlayFor(id) ? progress : 0f; }
    boolean isTrackingOrConsuming() { return touchTracking || touchClaimed || touchDraining; }
    boolean isTouchConsuming() { return touchClaimed || touchDraining; }
    boolean isTouchClaimed() { return touchClaimed; }
    boolean openedByTouch() { return openedByTouch; }
    boolean isMenuLocked() { return menuLocked; }
    PendingTimer pendingTimer() { return timer; }
    long pendingDeadlineMs() { return timer == PendingTimer.NONE ? -1L : timerDeadlineMs; }

    long pendingDelayMs(long nowMs) {
        if (timer == PendingTimer.NONE) return -1L;
        return Math.max(0L, timerDeadlineMs - nowMs);
    }

    /** Single source of truth for rendered bottom edge and hit-testable height of the overlay title bar. */
    float visibleBottom(String id, float titleH) {
        return visibleBottom(id, titleH, 0f);
    }

    float visibleBottom(String id, float titleH, float topInset) {
        if (!isOverlayFor(id) || titleH <= 0f || progress <= 0.001f) return 0f;
        float safeInset = Math.max(0f, topInset);
        float bottom = (safeInset + titleH) * easeOutCubic(progress);
        return bottom > VISIBLE_EPSILON_PX ? bottom : 0f;
    }

    boolean isInteractiveFor(String id, float titleH) {
        return isInteractiveFor(id, titleH, 0f);
    }

    boolean isInteractiveFor(String id, float titleH, float topInset) {
        return visibleBottom(id, titleH, topInset) > VISIBLE_EPSILON_PX;
    }

    static float topSwipeEdge(float sceneH, float dp) {
        return topSwipeEdge(sceneH, dp, 0f);
    }

    static float topSwipeEdge(float sceneH, float dp, float statusBarTop) {
        float preferred = Math.max(TOUCH_EDGE_DP * dp,
                statusBarTop > 0f ? statusBarTop + TOUCH_EDGE_BELOW_STATUS_DP * dp : 0f);
        return Math.min(preferred, Math.max(0f, sceneH) * TOUCH_EDGE_MAX_FRACTION);
    }

    static float hoverTriggerHeight(float dp) {
        return Math.max(4f, HOVER_TRIGGER_DP * dp);
    }

    static float easeOutCubic(float value) {
        float clamped = clamp01(value);
        float inv = 1f - clamped;
        return 1f - inv * inv * inv;
    }

    boolean syncTarget(String topMaximizedWindowId) {
        if (Objects.equals(windowId, topMaximizedWindowId)) return false;
        windowId = topMaximizedWindowId;
        progress = 0f;
        target = 0f;
        menuLocked = false;
        pointerHeld = false;
        openedByTouch = false;
        hoverPendingReveal = false;
        hoverInsideTitle = false;
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        clearTimer();
        return true;
    }

    void onPointerHover(float x, float y, boolean active, boolean dragging,
                        float sceneW, float titleH, float dp, long nowMs) {
        onPointerHover(x, y, active, dragging, sceneW, titleH, 0f, dp, nowMs);
    }

    void onPointerHover(float x, float y, boolean active, boolean dragging,
                        float sceneW, float titleH, float topInset, float dp, long nowMs) {
        onPointerHover(x, y, active, dragging, false, sceneW, titleH, topInset, dp, nowMs);
    }

    void onPointerHover(float x, float y, boolean active, boolean dragging, boolean suppressReveal,
                        float sceneW, float titleH, float topInset, float dp, long nowMs) {
        if (!active) {
            hoverPendingReveal = false;
            hoverInsideTitle = false;
            if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
            if (windowId != null && target > 0.5f && !menuLocked && !pointerHeld && !touchClaimed) {
                scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + HOVER_HIDE_DELAY_MS);
            }
            return;
        }
        if (windowId == null || touchClaimed || touchDraining || dragging) return;
        boolean inHorizontal = x >= 0f && x < sceneW;
        float triggerH = hoverTriggerHeight(dp);
        float keepH = Math.max(0f, topInset) + Math.max(1f, titleH) + HOVER_KEEP_SLOP_DP * dp;

        if (target > 0.5f) {
            if (inHorizontal && y >= -1f && y <= keepH) {
                hoverInsideTitle = true;
                if (timer == PendingTimer.AUTO_HIDE) clearTimer();
            } else {
                hoverInsideTitle = false;
                if (!menuLocked && !pointerHeld && timer != PendingTimer.AUTO_HIDE) {
                    scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + HOVER_HIDE_DELAY_MS);
                }
            }
            return;
        }

        hoverInsideTitle = false;
        if (menuLocked || suppressReveal) {
            hoverPendingReveal = false;
            if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
            return;
        }
        if (inHorizontal && y >= -1f && y <= triggerH) {
            if (progress > 0.05f) {
                revealByHover();
            } else if (!hoverPendingReveal) {
                hoverPendingReveal = true;
                scheduleTimer(PendingTimer.DWELL_REVEAL, nowMs + HOVER_DWELL_MS);
            }
        } else {
            hoverPendingReveal = false;
            if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
        }
    }

    void onTimerFired(long nowMs) {
        if (timer == PendingTimer.NONE || nowMs < timerDeadlineMs) return;
        PendingTimer fired = timer;
        clearTimer();
        if (windowId == null) return;
        if (fired == PendingTimer.DWELL_REVEAL) {
            if (hoverPendingReveal) revealByHover();
        } else if (fired == PendingTimer.AUTO_HIDE) {
            if (!menuLocked && !pointerHeld && !hoverInsideTitle && !touchClaimed) {
                target = 0f;
            }
        }
    }

    TouchDecision onTouchDown(float x, float y, boolean mouse, float sceneW, float sceneH,
                              float titleH, float dp, float slop, long nowMs) {
        return onTouchDown(x, y, mouse, sceneW, sceneH, titleH, 0f, 0f, dp, slop, nowMs);
    }

    TouchDecision onTouchDown(float x, float y, boolean mouse, float sceneW, float sceneH,
                              float titleH, float visibleTopInset, float statusBarTop,
                              float dp, float slop, long nowMs) {
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        if (windowId == null) return TouchDecision.PASS;
        float safeTitleH = Math.max(1f, titleH);
        float visibleBottom = visibleBottom(windowId, safeTitleH, visibleTopInset);
        if (visibleBottom > VISIBLE_EPSILON_PX) {
            if (y >= visibleBottom) {
                if (!menuLocked) hideNow();
            } else if (x >= 0f && x < sceneW && y >= 0f) {
                pointerHeld = true;
                target = 1f;
                if (timer == PendingTimer.AUTO_HIDE) clearTimer();
            }
            return TouchDecision.PASS;
        }
        hoverPendingReveal = false;
        if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
        if (target > 0.5f && !menuLocked) {
            // Reveal animation had not yet painted a visible strip; cancel it so the app click stays unobstructed.
            target = 0f;
            openedByTouch = false;
            hoverInsideTitle = false;
            clearTimer();
        }
        if (!mouse && sceneW > 0f && sceneH > 0f
                && x >= 0f && x < sceneW
                && y >= 0f && y <= topSwipeEdge(sceneH, dp, statusBarTop)) {
            touchTracking = true;
            touchStartX = x;
            touchStartY = y;
            touchTitleHeight = safeTitleH;
            touchSlop = Math.max(1f, slop);
        }
        return TouchDecision.PASS;
    }

    TouchDecision onTouchMove(float x, float y) {
        if (touchDraining) return TouchDecision.CONSUME;
        if (!touchTracking && !touchClaimed) return TouchDecision.PASS;
        float dx = x - touchStartX;
        float dy = y - touchStartY;
        if (!touchClaimed) {
            float absDx = Math.abs(dx);
            if (dy < -touchSlop || (absDx > touchSlop && absDx * SWIPE_SLOPE_RATIO >= Math.max(0f, dy))) {
                touchTracking = false;
                return TouchDecision.PASS;
            }
            if (dy > touchSlop && dy > absDx * SWIPE_SLOPE_RATIO) {
                touchClaimed = true;
                touchTracking = false;
                openedByTouch = true;
                hoverPendingReveal = false;
                clearTimer();
                progress = clamp01(dy / touchTitleHeight);
                target = 1f;
                return TouchDecision.CLAIM_NOW;
            }
            return TouchDecision.PASS;
        }
        progress = clamp01(dy / touchTitleHeight);
        return TouchDecision.CONSUME;
    }

    boolean onTouchEnd(float x, float y, boolean canceled, long nowMs) {
        boolean wasClaimed = touchClaimed;
        boolean wasDraining = touchDraining;
        boolean wasHeld = pointerHeld;
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        pointerHeld = false;
        if (wasDraining) return true;
        if (wasClaimed) {
            float dy = y - touchStartY;
            boolean commit = !canceled && dy >= Math.max(touchSlop, touchTitleHeight * COMMIT_FRACTION);
            if (commit) {
                target = 1f;
                openedByTouch = true;
                scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + TOUCH_HIDE_DELAY_MS);
            } else {
                target = 0f;
                clearTimer();
            }
            return true;
        }
        if (wasHeld && windowId != null && target > 0.5f && !menuLocked && !hoverInsideTitle) {
            long delay = openedByTouch ? TOUCH_HIDE_DELAY_MS : HOVER_HIDE_DELAY_MS;
            scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + delay);
        }
        return false;
    }

    boolean onPointerDown() {
        if (touchDraining) return true;
        boolean wasClaimed = touchClaimed;
        touchTracking = false;
        touchClaimed = false;
        if (wasClaimed) {
            // Downstream already received ACTION_CANCEL; drain remaining events until UP/CANCEL.
            touchDraining = true;
            target = 0f;
            clearTimer();
            return true;
        }
        return false;
    }

    void setMenuLocked(boolean locked, long nowMs) {
        menuLocked = locked;
        if (windowId == null) return;
        if (locked) {
            target = 1f;
            hoverPendingReveal = false;
            hoverInsideTitle = false;
            clearTimer();
        } else if (target > 0.5f && !pointerHeld && !hoverInsideTitle) {
            scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + HOVER_HIDE_DELAY_MS);
        }
    }

    void hideNow() {
        target = 0f;
        pointerHeld = false;
        hoverPendingReveal = false;
        hoverInsideTitle = false;
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        clearTimer();
        if (progress <= 0.001f) openedByTouch = false;
    }

    void cancelAll() {
        pointerHeld = false;
        openedByTouch = false;
        hoverPendingReveal = false;
        hoverInsideTitle = false;
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        clearTimer();
        if (!menuLocked) {
            target = 0f;
            progress = 0f;
        }
    }

    boolean needsAnimation() {
        return windowId != null && !touchClaimed && Math.abs(progress - target) > 0.001f;
    }

    boolean stepAnimation(float dtMs) {
        if (windowId == null || touchClaimed) return false;
        float clampedDt = Math.max(1f, Math.min(48f, dtMs));
        if (target > progress) {
            progress = Math.min(target, progress + clampedDt / SHOW_ANIM_MS);
        } else if (target < progress) {
            progress = Math.max(target, progress - clampedDt / HIDE_ANIM_MS);
            if (progress <= 0.001f && target <= 0.001f) openedByTouch = false;
        }
        return needsAnimation();
    }

    private void revealByHover() {
        hoverPendingReveal = false;
        hoverInsideTitle = true;
        if (progress <= 0.001f) openedByTouch = false;
        clearTimer();
        target = 1f;
    }

    private void scheduleTimer(PendingTimer kind, long deadlineMs) {
        timer = kind;
        timerDeadlineMs = deadlineMs;
    }

    private void clearTimer() {
        timer = PendingTimer.NONE;
        timerDeadlineMs = -1L;
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
