package cn.paperfly.workbench;

import static cn.paperfly.workbench.LiveTouchTracker.*;
import static cn.paperfly.workbench.SyncScrollPolicy.Step.*;
import static org.junit.Assert.*;

import org.junit.Test;

public final class SyncScrollPolicyTest {
    private final SyncScrollPolicy policy = new SyncScrollPolicy();

    @Test public void pairedTapRequiresClearPhoneAndBothPanesEvenWhileSwitchingRoutes() {
        assertTrue(SyncScrollPolicy.keyboardsHidden(7, 9, display -> false));
        for (int keyboard : new int[]{0, 7, 9}) {
            assertFalse(SyncScrollPolicy.keyboardsHidden(7, 9, display -> display == keyboard));
            assertFalse(SyncScrollPolicy.keyboardsHidden(7, 9, display -> display == keyboard ? null : Boolean.FALSE));
        }
    }

    private void begin() {
        policy.begin(100, 350, 400, 700, 800, 300, 1200, 14, 12);
    }

    private SyncScrollPolicy.Step sample(int action, long time, float x, float y) {
        return policy.sample(action, 100, time, x, y, true);
    }

    @Test public void noDownForTapSmallJitterOrUpOnlyJump() {
        begin();
        assertEquals(NONE, sample(ACTION_UP, 130, 350, 400));
        begin();
        assertEquals(NONE, sample(ACTION_MOVE, 120, 362, 414));
        assertEquals(NONE, sample(ACTION_UP, 121, 362, 415));
        begin();
        assertEquals(NONE, sample(ACTION_UP, 120, 65, 5));
        assertEquals(NONE, sample(ACTION_MOVE, 130, 45, 5));
    }

    @Test public void sevenToThreeWaitsForBothSlopsThenScalesEachAxis() {
        policy.begin(100, 350, 400, 700, 800, 300, 1200, 6, 12);
        assertEquals(NONE, sample(ACTION_MOVE, 110, 350, 392)); // peer moves exactly 12
        assertEquals(START, sample(ACTION_MOVE, 128, 354, 378));
        assertEquals(150, policy.startX(), .001f);
        assertEquals(600, policy.startY(), .001f);
        assertEquals(MOVE, sample(ACTION_MOVE, 150, 420, 240));
        assertEquals(150, policy.startX(), .001f); // ignore lateral drift
        assertEquals(360, policy.y(), .001f);
        assertEquals(UP, sample(ACTION_UP, 180, 420, 180));
        assertEquals(270, policy.y(), .001f);
        assertEquals(NONE, policy.cancel());
    }

    @Test public void horizontalRowGestureCannotBecomeAClickOrRestartAsVertical() {
        begin();
        assertEquals(NONE, sample(ACTION_MOVE, 120, 400, 403));
        assertEquals(NONE, sample(ACTION_MOVE, 145, 405, 220));
        assertEquals(NONE, sample(ACTION_UP, 155, 405, 200));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 125, 350, 300));
        assertEquals(CANCEL, sample(ACTION_MOVE, 135, 500, 300));
        assertEquals(NONE, sample(ACTION_UP, 150, 520, 200));
    }

    @Test public void shortDragOrFinalJumpCancelsInsteadOfReleasingOverAClickableRow() {
        begin();
        assertEquals(START, sample(ACTION_MOVE, 115, 350, 380));
        assertEquals(CANCEL, sample(ACTION_UP, 130, 350, 375));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 115, 350, 380));
        assertEquals(CANCEL, sample(ACTION_UP, 140, 350, 70));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 115, 350, 180));
        assertEquals(CANCEL, sample(ACTION_UP, 160, 350, 575));
    }

    @Test public void heldSelectionRemainsLocalButLongScrollMayFling() {
        begin();
        assertEquals(NONE, sample(ACTION_MOVE, 300, 350, 405));
        assertEquals(NONE, sample(ACTION_MOVE, 500, 350, 450));
        assertEquals(NONE, sample(ACTION_UP, 510, 350, 600));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 132, 350, 339));
        assertEquals(MOVE, sample(ACTION_MOVE, 2580, 350, 230));
        assertEquals(UP, sample(ACTION_UP, 2600, 350, 200));
    }

    @Test public void secondFingerCancelsOnceAndDoesNotResumeOnPointerUp() {
        begin();
        assertEquals(NONE, policy.sample(ACTION_POINTER_DOWN, 100, 110, 350, 399, false));
        assertEquals(NONE, sample(ACTION_MOVE, 150, 350, 220));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 145, 350, 320));
        assertEquals(CANCEL, policy.sample(ACTION_POINTER_DOWN, 100, 150, 350, 320, false));
        assertEquals(NONE, sample(ACTION_POINTER_UP, 170, 350, 279));
        assertEquals(NONE, sample(ACTION_MOVE, 190, 350, 250));
        assertEquals(NONE, sample(ACTION_UP, 215, 350, 215));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 125, 350, 280));
        assertEquals(CANCEL, policy.sample(ACTION_MOVE, 100, 140, 350, 120, false));
    }

    @Test public void dragReturningToOriginAndExplicitCancelNeverEndAsTap() {
        begin();
        assertEquals(START, sample(ACTION_MOVE, 110, 350, 330));
        assertEquals(MOVE, sample(ACTION_MOVE, 180, 350, 400));
        assertEquals(CANCEL, sample(ACTION_UP, 190, 350, 401));
        assertEquals(NONE, policy.cancel());
        begin();
        assertEquals(START, sample(ACTION_MOVE, 125, 350, 200));
        assertEquals(CANCEL, sample(ACTION_CANCEL, 160, 350, 200));
        assertEquals(NONE, sample(ACTION_UP, 180, 350, 200));
    }

    @Test public void staleClockStaleStreamAndNonFiniteCoordinatesAreRejected() {
        begin();
        assertEquals(START, sample(ACTION_MOVE, 175, 350, 300));
        assertEquals(CANCEL, sample(ACTION_MOVE, 160, 350, 200));
        begin();
        assertEquals(NONE, policy.sample(ACTION_MOVE, 99, 180, 350, 200, true));
        begin();
        assertEquals(START, sample(ACTION_MOVE, 175, 350, 300));
        assertEquals(CANCEL, sample(ACTION_MOVE, 180, Float.NaN, 240));
        policy.begin(100, 12, 10, 500, 500, 0, 300, 10, 10);
        assertEquals(NONE, sample(ACTION_MOVE, 140, 350, 120));
        policy.begin(100, 12, 10, 500, 500, 100, 300, -1, 10);
        assertEquals(NONE, sample(ACTION_MOVE, 140, 350, 120));
    }

    @Test public void coordinatesClipToLastPixelAndBoundaryDriftCannotCreateATap() {
        begin();
        assertEquals(START, sample(ACTION_MOVE, 130, 350, 910));
        assertEquals(1199, policy.y(), 0);
        assertEquals(MOVE, sample(ACTION_MOVE, 170, 350, -200));
        assertEquals(0, policy.y(), 0);
        assertEquals(CANCEL, policy.cancel());
        assertEquals(NONE, policy.cancel());
        policy.begin(100, 498, 498, 500, 500, 100, 300, 10, 10);
        assertEquals(99, policy.startX(), 0);
        assertEquals(NONE, sample(ACTION_MOVE, 130, 498, 900));
        assertEquals(NONE, sample(ACTION_UP, 150, 498, 940));
    }

    private void withTap(boolean scroll) {
        policy.begin(100, 350, 400, 700, 800, 300, 1200, 14, 12, scroll, true);
    }

    @Test public void tapIsOptInMappedAndCommittedOnlyOnceOnUp() {
        withTap(false);
        assertEquals(NONE, sample(ACTION_MOVE, 120, 352, 403));
        assertEquals(TAP, sample(ACTION_UP, 180, 355, 402));
        assertEquals(150, policy.startX(), .01f);
        assertEquals(600, policy.startY(), .01f);
        assertEquals(NONE, sample(ACTION_UP, 181, 355, 402));
        withTap(true);
        assertEquals(TAP, sample(ACTION_UP, 100, 350, 400));
    }

    @Test public void returningToOriginOrLosingAnExcursionFromTheQueueNeverTaps() {
        withTap(false);
        assertEquals(NONE, sample(ACTION_MOVE, 110, 350, 290));
        assertEquals(NONE, sample(ACTION_UP, 150, 350, 400));
        withTap(true);
        assertEquals(NONE, sample(ACTION_MOVE, 110, 360, 411));
        assertEquals(NONE, sample(ACTION_UP, 150, 350, 400));
        withTap(true);
        assertEquals(NONE, policy.sample(ACTION_UP, 100, 150, 350, 400, true, false));
        withTap(true);
        assertEquals(NONE, sample(ACTION_UP, 150, 380, 400));
        withTap(true);
        assertEquals(START, sample(ACTION_MOVE, 110, 350, 290));
        assertEquals(CANCEL, sample(ACTION_UP, 150, 350, 400));
    }

    @Test public void heldCanceledOrMultiTouchGesturesCannotTap() {
        withTap(true);
        assertEquals(NONE, sample(ACTION_UP, 500, 350, 400));
        withTap(false);
        assertEquals(NONE, sample(ACTION_CANCEL, 130, 350, 400));
        assertEquals(NONE, sample(ACTION_UP, 150, 350, 400));
        withTap(true);
        assertEquals(NONE, policy.sample(ACTION_MOVE, 100, 140, 350, 400, false));
        assertEquals(NONE, sample(ACTION_UP, 150, 350, 400));
    }
}
