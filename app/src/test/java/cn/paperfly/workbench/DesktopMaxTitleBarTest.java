package cn.paperfly.workbench;

import org.junit.Test;

import static cn.paperfly.workbench.DesktopMaxTitleBar.*;
import static org.junit.Assert.*;

public final class DesktopMaxTitleBarTest {
    @Test public void hoverTopEdgeRevealsAfterDwellAndHidesAfterLeave() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        assertTrue(bar.syncTarget("win-a"));
        assertFalse(bar.isInteractiveFor("win-a", 36f));
        assertEquals(0f, bar.progressFor("win-a"), 0f);
        assertEquals(0f, bar.visibleBottom("win-a", 36f), 0f);

        // Passing briefly across the top edge does not reveal if pointer moves away before dwell.
        bar.onPointerHover(400f, 1f, true, false, 1280f, 36f, 1f, 1000L);
        assertEquals(PendingTimer.DWELL_REVEAL, bar.pendingTimer());
        assertEquals(HOVER_DWELL_MS, bar.pendingDelayMs(1000L));
        bar.onPointerHover(400f, 40f, true, false, 1280f, 36f, 1f, 1060L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        bar.onTimerFired(1200L);
        assertEquals(0f, bar.target(), 0f);

        // Staying at top edge through dwell starts reveal; first frame before paint is NOT hit-testable.
        bar.onPointerHover(400f, 2f, true, false, 1280f, 36f, 1f, 2000L);
        assertEquals(PendingTimer.DWELL_REVEAL, bar.pendingTimer());
        bar.onTimerFired(2000L + HOVER_DWELL_MS);
        assertEquals(1f, bar.target(), 0f);
        assertFalse(bar.isInteractiveFor("win-a", 36f));
        assertEquals(0f, bar.visibleBottom("win-a", 36f), 0f);
        assertTrue(bar.needsAnimation());

        while (bar.stepAnimation(16f)) { /* advance to full reveal */ }
        assertEquals(1f, bar.progressFor("win-a"), 0.001f);
        assertEquals(36f, bar.visibleBottom("win-a", 36f), 0.01f);
        assertTrue(bar.isInteractiveFor("win-a", 36f));

        // Hovering anywhere inside title bar + keep slop keeps it open.
        bar.onPointerHover(400f, 42f, true, false, 1280f, 36f, 1f, 2500L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());

        // Leaving title bar schedules auto-hide after HOVER_HIDE_DELAY_MS.
        bar.onPointerHover(400f, 120f, true, false, 1280f, 36f, 1f, 3000L);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        assertEquals(HOVER_HIDE_DELAY_MS, bar.pendingDelayMs(3000L));
        bar.onTimerFired(3000L + HOVER_HIDE_DELAY_MS);
        assertEquals(0f, bar.target(), 0f);

        // Returning to top edge mid-collapse re-reveals immediately without waiting for dwell.
        bar.stepAnimation(40f);
        assertTrue(bar.progressFor("win-a") > 0.05f);
        bar.onPointerHover(400f, 1f, true, false, 1280f, 36f, 1f, 3400L);
        assertEquals(1f, bar.target(), 0f);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());

        // Hover exit schedules auto-hide.
        bar.onPointerHover(0f, 0f, false, false, 1280f, 36f, 1f, 4000L);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        bar.onTimerFired(4000L + HOVER_HIDE_DELAY_MS);
        assertEquals(0f, bar.target(), 0f);
        while (bar.stepAnimation(16f)) { /* advance to hidden */ }
        assertEquals(0f, bar.progressFor("win-a"), 0.001f);
        assertFalse(bar.isInteractiveFor("win-a", 36f));
    }

    @Test public void hitAreaMatchesVisibleBottomDuringRevealAndCollapse() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");

        // On reveal frame 0 (target=1, progress=0), visibleBottom is 0 so clicking top-right cannot hit invisible Close.
        bar.onPointerHover(1260f, 1f, true, false, 1280f, 36f, 1f, 1000L);
        bar.onTimerFired(1000L + HOVER_DWELL_MS);
        assertEquals(1f, bar.target(), 0f);
        assertEquals(0f, bar.visibleBottom("win-a", 36f), 0f);
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(1260f, 18f, true, 1280f, 800f, 36f, 1f, 8f, 1125L));
        assertEquals(0f, bar.target(), 0f);

        // Fully open then collapse partway to ~35% linear progress (~72.5% eased visible height).
        bar.onPointerHover(400f, 1f, true, false, 1280f, 36f, 1f, 2000L);
        bar.onTimerFired(2000L + HOVER_DWELL_MS);
        while (bar.stepAnimation(16f)) { /* open */ }
        bar.onPointerHover(400f, 200f, true, false, 1280f, 36f, 1f, 2500L);
        bar.onTimerFired(2500L + HOVER_HIDE_DELAY_MS);
        bar.stepAnimation(48f);
        bar.stepAnimation(48f);
        bar.stepAnimation(21f);
        float visible = bar.visibleBottom("win-a", 36f);
        assertTrue("Expected ~72% visible height mid-collapse, got " + visible, visible > 20f && visible < 32f);

        // Tapping inside the still-visible strip catches and holds the title bar open.
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(400f, visible - 4f, false, 1280f, 800f, 36f, 1f, 8f, 3000L));
        assertEquals(1f, bar.target(), 0f);

        // Tapping below visibleBottom immediately dismisses without consuming.
        assertFalse(bar.onTouchEnd(400f, visible - 4f, false, 3050L));
        bar.onTouchDown(400f, visible + 2f, false, 1280f, 800f, 36f, 1f, 8f, 3100L);
        assertEquals(0f, bar.target(), 0f);
    }

    @Test public void mouseClickNearTopEdgeCancelsPendingDwell() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");
        bar.onPointerHover(200f, 2f, true, false, 1280f, 36f, 1f, 1000L);
        assertEquals(PendingTimer.DWELL_REVEAL, bar.pendingTimer());
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(200f, 2f, true, 1280f, 800f, 36f, 1f, 8f, 1040L));
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertFalse(bar.isTrackingOrConsuming());
        bar.onTimerFired(1200L);
        assertEquals(0f, bar.target(), 0f);
    }

    @Test public void draggingPointerNeverTriggersHoverReveal() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");
        bar.onPointerHover(300f, 0f, true, true, 1280f, 36f, 1f, 1000L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertEquals(0f, bar.target(), 0f);
    }

    @Test public void topEdgeTouchPullDownRevealsTracksAndAutoHides() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");

        // Down inside top swipe strip starts tracking without consuming DOWN.
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(500f, 10f, false, 1280f, 800f, 36f, 1f, 8f, 1000L));
        assertTrue(bar.isTrackingOrConsuming());
        assertFalse(bar.isTouchClaimed());

        // Downward move past slop with strong vertical ratio claims the gesture.
        assertEquals(TouchDecision.CLAIM_NOW, bar.onTouchMove(502f, 28f));
        assertTrue(bar.isTouchClaimed());
        assertEquals(18f / 36f, bar.progressFor("win-a"), 0.001f);
        assertEquals(TouchDecision.CONSUME, bar.onTouchMove(502f, 46f));
        assertEquals(1f, bar.progressFor("win-a"), 0.001f);

        // Lifting commits reveal and schedules touch auto-hide timeout.
        assertTrue(bar.onTouchEnd(502f, 46f, false, 1100L));
        assertEquals(1f, bar.target(), 0f);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        assertEquals(TOUCH_HIDE_DELAY_MS, bar.pendingDelayMs(1100L));

        // Tapping outside the title bar immediately hides it without consuming the tap.
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(500f, 200f, false, 1280f, 800f, 36f, 1f, 8f, 1500L));
        assertEquals(0f, bar.target(), 0f);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
    }

    @Test public void horizontalSwipeTapShortPullAndMultiTouchDrainCleanly() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");

        // Horizontal swipe near top edge yields immediately to the app.
        bar.onTouchDown(500f, 8f, false, 1280f, 800f, 36f, 1f, 8f, 1000L);
        assertEquals(TouchDecision.PASS, bar.onTouchMove(520f, 12f));
        assertFalse(bar.isTrackingOrConsuming());

        // Plain tap near top edge never claims.
        bar.onTouchDown(500f, 8f, false, 1280f, 800f, 36f, 1f, 8f, 2000L);
        assertFalse(bar.onTouchEnd(501f, 9f, false, 2050L));
        assertEquals(0f, bar.target(), 0f);

        // Short pull that ends below commit threshold snaps back hidden.
        bar.onTouchDown(500f, 6f, false, 1280f, 800f, 36f, 1f, 8f, 3000L);
        assertEquals(TouchDecision.CLAIM_NOW, bar.onTouchMove(500f, 18f));
        assertTrue(bar.onTouchEnd(500f, 18f, false, 3080L));
        assertEquals(0f, bar.target(), 0f);
        while (bar.stepAnimation(16f)) { /* finish collapse */ }

        // Second finger cancels an active pull and drains all remaining events until final UP.
        bar.onTouchDown(500f, 6f, false, 1280f, 800f, 36f, 1f, 8f, 4000L);
        assertEquals(TouchDecision.CLAIM_NOW, bar.onTouchMove(500f, 36f));
        assertTrue(bar.onPointerDown());
        assertFalse(bar.isTouchClaimed());
        assertTrue(bar.isTouchConsuming());
        assertTrue(bar.isTrackingOrConsuming());
        assertEquals(0f, bar.target(), 0f);
        // Subsequent MOVE and extra POINTER_DOWN stay consumed, never leaking to canceled downstream.
        assertEquals(TouchDecision.CONSUME, bar.onTouchMove(500f, 52f));
        assertTrue(bar.onPointerDown());
        assertTrue(bar.onTouchEnd(500f, 52f, false, 4120L));
        assertFalse(bar.isTouchConsuming());
        assertFalse(bar.isTrackingOrConsuming());
    }

    @Test public void menuLockAndTitlePressHoldBarOpenUntilDismissed() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");
        bar.onPointerHover(300f, 1f, true, false, 1280f, 36f, 1f, 1000L);
        bar.onTimerFired(1000L + HOVER_DWELL_MS);
        while (bar.stepAnimation(16f)) { /* advance to full reveal */ }
        assertEquals(1f, bar.target(), 0f);

        // Pressing inside visible title bar pauses auto-hide.
        bar.onTouchDown(300f, 18f, true, 1280f, 800f, 36f, 1f, 8f, 1200L);
        bar.onPointerHover(300f, 200f, true, false, 1280f, 36f, 1f, 1250L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());

        // Opening window menu locks the bar open even after pointer release.
        bar.setMenuLocked(true, 1300L);
        bar.onTouchEnd(300f, 18f, false, 1310L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertEquals(1f, bar.target(), 0f);

        // Closing menu schedules auto-hide even if no hover event arrived while dialog was open.
        bar.setMenuLocked(false, 2000L);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        assertEquals(HOVER_HIDE_DELAY_MS, bar.pendingDelayMs(2000L));
        bar.onTimerFired(2000L + HOVER_HIDE_DELAY_MS);
        assertEquals(0f, bar.target(), 0f);
    }

    @Test public void switchingOrClearingTargetResetsStateImmediately() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");
        bar.onPointerHover(300f, 1f, true, false, 1280f, 36f, 1f, 1000L);
        bar.onTimerFired(1000L + HOVER_DWELL_MS);
        while (bar.stepAnimation(16f)) { /* advance to full reveal */ }
        assertEquals(1f, bar.progressFor("win-a"), 0.001f);

        assertTrue(bar.syncTarget("win-b"));
        assertEquals(0f, bar.progressFor("win-a"), 0f);
        assertEquals(0f, bar.progressFor("win-b"), 0f);
        assertFalse(bar.isInteractiveFor("win-b", 36f));
        assertEquals(PendingTimer.NONE, bar.pendingTimer());

        assertTrue(bar.syncTarget(null));
        assertFalse(bar.syncTarget(null));
    }

    @Test public void touchRevealClearsStatusBarInsetAndAvoidsJumpingDuringCollapse() {
        DesktopMaxTitleBar bar = new DesktopMaxTitleBar();
        bar.syncTarget("win-a");
        float dp = 2f;
        float titleH = 72f;
        float statusTop = 48f;

        // Swipe starting just below a visible 48px status bar still enters the top pull zone.
        assertEquals(80f, topSwipeEdge(1800f, dp, statusTop), 0.01f);
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(1280f, 60f, false, 2560f, 1800f, titleH, 0f, statusTop, dp, 16f, 1000L));
        assertEquals(TouchDecision.CLAIM_NOW, bar.onTouchMove(1280f, 100f));
        assertTrue(bar.openedByTouch());
        assertTrue(bar.onTouchEnd(1280f, 180f, false, 1200L));
        while (bar.stepAnimation(16f)) { /* open */ }
        // Visible bottom includes statusTop + titleH so controls sit completely below the status bar.
        assertEquals(statusTop + titleH, bar.visibleBottom("win-a", titleH, statusTop), 0.01f);

        // Tapping outside dismisses, keeping openedByTouch true until collapse completes (no jump).
        bar.onTouchDown(1280f, 500f, false, 2560f, 1800f, titleH, statusTop, statusTop, dp, 16f, 1500L);
        assertEquals(0f, bar.target(), 0f);
        assertTrue(bar.openedByTouch());
        bar.stepAnimation(48f);
        assertTrue(bar.openedByTouch());
        while (bar.stepAnimation(16f)) { /* finish collapse */ }
        assertFalse(bar.openedByTouch());
        assertEquals(0f, bar.visibleBottom("win-a", titleH, statusTop), 0f);
    }
}
