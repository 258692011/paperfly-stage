package cn.paperfly.workbench;

/**
 * Pure-Java state machine for auto-hiding the PC taskbar as a bottom overlay.
 * Supports bottom-edge mouse hover reveal (with short dwell & auto-hide on leave) and
 * single-finger bottom-edge pull-up reveal (with live tracking & tap-outside dismiss),
 * without allocating objects on touch/hover hot paths.
 */
final class DesktopAutoHideTaskbar {
    static final float HOVER_TRIGGER_DP = 4f;
    static final float HOVER_KEEP_SLOP_DP = 8f;
    static final float TOUCH_EDGE_DP = 28f;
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

    private boolean active;
    private float progress;
    private float target;
    private boolean menuLocked;
    private boolean pointerHeld;
    private boolean openedByTouch;
    private boolean hoverPendingReveal;
    private boolean hoverInsideBar;
    private PendingTimer timer = PendingTimer.NONE;
    private long timerDeadlineMs = -1L;

    private boolean touchTracking;
    private boolean touchClaimed;
    private boolean touchDraining;
    private float touchStartX, touchStartY;
    private float touchBarHeight = 1f;
    private float touchSlop = 1f;

    boolean isActive() { return active; }
    float progress() { return progress; }
    float target() { return target; }
    boolean isVisible() { return active && progress > 0.001f; }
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

    /** Single source of truth for rendered height and hit-testable strip of the overlay taskbar. */
    float visibleHeight(float barHeight) {
        if (!active || barHeight <= 0f || progress <= 0.001f) return 0f;
        float visible = barHeight * easeOutCubic(progress);
        return visible > VISIBLE_EPSILON_PX ? visible : 0f;
    }

    boolean isInteractive(float barHeight) {
        return visibleHeight(barHeight) > VISIBLE_EPSILON_PX;
    }

    static float bottomSwipeEdge(float sceneH, float dp) {
        return Math.min(TOUCH_EDGE_DP * dp, Math.max(0f, sceneH) * TOUCH_EDGE_MAX_FRACTION);
    }

    static float hoverTriggerHeight(float dp) {
        return Math.max(4f, HOVER_TRIGGER_DP * dp);
    }

    static float easeOutCubic(float value) {
        float clamped = clamp01(value);
        float inv = 1f - clamped;
        return 1f - inv * inv * inv;
    }

    boolean syncActive(boolean shouldBeActive) {
        if (active == shouldBeActive) return false;
        active = shouldBeActive;
        progress = 0f;
        target = 0f;
        menuLocked = false;
        pointerHeld = false;
        openedByTouch = false;
        hoverPendingReveal = false;
        hoverInsideBar = false;
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        clearTimer();
        return true;
    }

    void onPointerHover(float x, float y, boolean hoverActive, boolean dragging,
                        float sceneW, float sceneBottom, float barHeight, float dp, long nowMs) {
        onPointerHover(x, y, hoverActive, dragging, false, sceneW, sceneBottom, barHeight, dp, nowMs);
    }

    void onPointerHover(float x, float y, boolean hoverActive, boolean dragging, boolean suppressReveal,
                        float sceneW, float sceneBottom, float barHeight, float dp, long nowMs) {
        if (!hoverActive) {
            hoverPendingReveal = false;
            hoverInsideBar = false;
            if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
            if (active && target > 0.5f && !menuLocked && !pointerHeld && !touchClaimed) {
                scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + HOVER_HIDE_DELAY_MS);
            }
            return;
        }
        if (!active || touchClaimed || touchDraining || dragging || sceneW <= 0f || sceneBottom <= 0f) return;
        boolean inHorizontal = x >= 0f && x < sceneW;
        float triggerTop = sceneBottom - hoverTriggerHeight(dp);
        float keepTop = sceneBottom - Math.max(1f, barHeight) - HOVER_KEEP_SLOP_DP * dp;

        if (target > 0.5f) {
            if (inHorizontal && y >= keepTop && y <= sceneBottom + 1f) {
                hoverInsideBar = true;
                if (timer == PendingTimer.AUTO_HIDE) clearTimer();
            } else {
                hoverInsideBar = false;
                if (!menuLocked && !pointerHeld && timer != PendingTimer.AUTO_HIDE) {
                    scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + HOVER_HIDE_DELAY_MS);
                }
            }
            return;
        }

        hoverInsideBar = false;
        if (menuLocked || suppressReveal) {
            hoverPendingReveal = false;
            if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
            return;
        }
        if (inHorizontal && y >= triggerTop && y <= sceneBottom + 1f) {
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
        if (!active) return;
        if (fired == PendingTimer.DWELL_REVEAL) {
            if (hoverPendingReveal) revealByHover();
        } else if (fired == PendingTimer.AUTO_HIDE) {
            if (!menuLocked && !pointerHeld && !hoverInsideBar && !touchClaimed) {
                target = 0f;
            }
        }
    }

    TouchDecision onTouchDown(float x, float y, boolean bypassSwipe, float sceneW, float sceneBottom,
                              float barHeight, float dp, float slop, long nowMs) {
        touchTracking = false;
        touchClaimed = false;
        touchDraining = false;
        if (!active) return TouchDecision.PASS;
        float safeBarH = Math.max(1f, barHeight);
        float visibleH = visibleHeight(safeBarH);
        if (visibleH > VISIBLE_EPSILON_PX) {
            float barTop = sceneBottom - visibleH;
            if (y < barTop) {
                if (!menuLocked) hideNow();
            } else if (x >= 0f && x < sceneW && y <= sceneBottom) {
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
            hoverInsideBar = false;
            clearTimer();
        }
        if (!bypassSwipe && sceneW > 0f && sceneBottom > 0f
                && x >= 0f && x < sceneW
                && y >= sceneBottom - bottomSwipeEdge(sceneBottom, dp) && y <= sceneBottom) {
            touchTracking = true;
            touchStartX = x;
            touchStartY = y;
            touchBarHeight = safeBarH;
            touchSlop = Math.max(1f, slop);
        }
        return TouchDecision.PASS;
    }

    TouchDecision onTouchMove(float x, float y) {
        if (touchDraining) return TouchDecision.CONSUME;
        if (!touchTracking && !touchClaimed) return TouchDecision.PASS;
        float dx = x - touchStartX;
        float dyUp = touchStartY - y;
        if (!touchClaimed) {
            float absDx = Math.abs(dx);
            if (dyUp < -touchSlop || (absDx > touchSlop && absDx * SWIPE_SLOPE_RATIO >= Math.max(0f, dyUp))) {
                touchTracking = false;
                return TouchDecision.PASS;
            }
            if (dyUp > touchSlop && dyUp > absDx * SWIPE_SLOPE_RATIO) {
                touchClaimed = true;
                touchTracking = false;
                openedByTouch = true;
                hoverPendingReveal = false;
                clearTimer();
                progress = clamp01(dyUp / touchBarHeight);
                target = 1f;
                return TouchDecision.CLAIM_NOW;
            }
            return TouchDecision.PASS;
        }
        progress = clamp01(dyUp / touchBarHeight);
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
            float dyUp = touchStartY - y;
            boolean commit = !canceled && dyUp >= Math.max(touchSlop, touchBarHeight * COMMIT_FRACTION);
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
        if (wasHeld && active && target > 0.5f && !menuLocked && !hoverInsideBar) {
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
        if (menuLocked == locked) return;
        menuLocked = locked;
        if (!active) return;
        if (locked) {
            hoverPendingReveal = false;
            if (timer == PendingTimer.DWELL_REVEAL) clearTimer();
            if (target > 0.5f || progress > 0.001f) {
                target = 1f;
                clearTimer();
            }
        } else if (target > 0.5f && !pointerHeld && !hoverInsideBar) {
            long delay = openedByTouch ? TOUCH_HIDE_DELAY_MS : HOVER_HIDE_DELAY_MS;
            scheduleTimer(PendingTimer.AUTO_HIDE, nowMs + delay);
        }
    }

    void cancelTouchTracking() {
        touchTracking = false;
    }

    void hideNow() {
        target = 0f;
        pointerHeld = false;
        hoverPendingReveal = false;
        hoverInsideBar = false;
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
        hoverInsideBar = false;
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
        return active && !touchClaimed && Math.abs(progress - target) > 0.001f;
    }

    boolean stepAnimation(float dtMs) {
        if (!active || touchClaimed) return false;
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
        hoverInsideBar = true;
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
