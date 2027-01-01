package cn.paperfly.workbench.external;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BlackoutWakeGestureTest {

    @Test
    public void singleTapDoesNotWake() {
        BlackoutWakeGesture gesture = new BlackoutWakeGesture(24f, 3f);
        gesture.onDown(400f, 800f, 1, 1000L);
        assertFalse(gesture.onUp(402f, 801f, 1060L));
    }

    @Test
    public void cleanDoubleTapWakesAndResets() {
        BlackoutWakeGesture gesture = new BlackoutWakeGesture(24f, 3f);
        gesture.onDown(400f, 800f, 1, 1000L);
        assertFalse(gesture.onUp(404f, 802f, 1070L));

        gesture.onDown(430f, 820f, 1, 1250L);
        assertTrue(gesture.onUp(432f, 818f, 1320L));

        // After waking, the next single tap must not immediately wake again.
        gesture.onDown(430f, 820f, 1, 1400L);
        assertFalse(gesture.onUp(430f, 820f, 1450L));
    }

    @Test
    public void slowGapPromotesSecondTapSoThirdTapWakes() {
        BlackoutWakeGesture gesture = new BlackoutWakeGesture(24f, 3f);
        gesture.onDown(400f, 800f, 1, 1000L);
        assertFalse(gesture.onUp(400f, 800f, 1050L));

        // Gap > 400ms: does not wake, becomes the new first tap.
        gesture.onDown(400f, 800f, 1, 1500L);
        assertFalse(gesture.onUp(400f, 800f, 1550L));

        // Third tap quickly after second tap wakes cleanly.
        gesture.onDown(410f, 805f, 1, 1750L);
        assertTrue(gesture.onUp(410f, 805f, 1800L));
    }

    @Test
    public void distantTapsDoNotWakeButNextNearbyTapWakes() {
        BlackoutWakeGesture gesture = new BlackoutWakeGesture(24f, 3f);
        gesture.onDown(100f, 100f, 1, 1000L);
        assertFalse(gesture.onUp(100f, 100f, 1050L));

        // > 100dp * 3 = 300px away
        gesture.onDown(600f, 900f, 1, 1200L);
        assertFalse(gesture.onUp(600f, 900f, 1250L));

        gesture.onDown(610f, 905f, 1, 1400L);
        assertTrue(gesture.onUp(610f, 905f, 1450L));
    }

    @Test
    public void dragAndFlickDoNotWakeAndClearPendingTap() {
        BlackoutWakeGesture gesture = new BlackoutWakeGesture(24f, 3f);
        gesture.onDown(400f, 800f, 1, 1000L);
        assertFalse(gesture.onUp(400f, 800f, 1050L));

        // Drag exceeds tap slop (12dp * 3 = 36px)
        gesture.onDown(400f, 800f, 1, 1180L);
        gesture.onMove(460f, 800f);
        assertFalse(gesture.onUp(460f, 800f, 1240L));

        // Quick flick without intermediate ACTION_MOVE also fails via onUp coordinates
        gesture.onDown(400f, 800f, 1, 1300L);
        assertFalse(gesture.onUp(480f, 800f, 1340L));
    }

    @Test
    public void longPressMultiTouchAndCancelRejectWake() {
        BlackoutWakeGesture gesture = new BlackoutWakeGesture(24f, 3f);

        // Long press (> 350ms) does not wake
        gesture.onDown(400f, 800f, 1, 1000L);
        assertFalse(gesture.onUp(400f, 800f, 1050L));
        gesture.onDown(400f, 800f, 1, 1200L);
        assertFalse(gesture.onUp(400f, 800f, 1600L));

        // Multi-touch clears pending first tap
        gesture.onDown(400f, 800f, 1, 2000L);
        assertFalse(gesture.onUp(400f, 800f, 2050L));
        gesture.onDown(400f, 800f, 1, 2150L);
        gesture.onPointerDown();
        assertFalse(gesture.onUp(400f, 800f, 2200L));

        // Cancel clears pending first tap
        gesture.onDown(400f, 800f, 1, 3000L);
        assertFalse(gesture.onUp(400f, 800f, 3050L));
        gesture.onDown(400f, 800f, 1, 3150L);
        gesture.onCancel();
        gesture.onDown(400f, 800f, 1, 3250L);
        assertFalse(gesture.onUp(400f, 800f, 3300L));
    }

    @Test
    public void brightnessStateCapturesNormalizesAndRestoresIdempotently() {
        BlackoutWakeGesture.BrightnessState state = new BlackoutWakeGesture.BrightnessState();
        assertFalse(state.isApplied());
        assertTrue(Float.isNaN(state.exit()));

        // Normal system brightness (-1f) -> blackout (0f) -> restores system brightness (-1f)
        assertEquals(0.0f, state.enter(BlackoutWakeGesture.BrightnessState.OVERRIDE_NONE), 0.0f);
        assertTrue(state.isApplied());
        // Re-entering while already applied does not overwrite saved brightness with 0f
        assertEquals(0.0f, state.enter(0.0f), 0.0f);
        assertEquals(BlackoutWakeGesture.BrightnessState.OVERRIDE_NONE, state.exit(), 0.0f);
        assertFalse(state.isApplied());
        assertTrue(Float.isNaN(state.exit()));

        // Explicit positive brightness is preserved across blackout
        assertEquals(0.0f, state.enter(0.65f), 0.0f);
        assertEquals(0.65f, state.exit(), 0.0001f);

        // Zero or NaN pre-existing brightness falls back to system brightness so wake is never stuck dark
        assertEquals(0.0f, state.enter(0.0f), 0.0f);
        assertEquals(BlackoutWakeGesture.BrightnessState.OVERRIDE_NONE, state.exit(), 0.0f);
        assertEquals(0.0f, state.enter(Float.NaN), 0.0f);
        assertEquals(BlackoutWakeGesture.BrightnessState.OVERRIDE_NONE, state.exit(), 0.0f);
    }

    @Test
    public void touchIsolationProtectsPhysicalMouseDragDuringBlackout() {
        // Finger touch during blackout stays isolated in the blackout surface.
        assertTrue(BlackoutWakeGesture.shouldIsolateTouchFromCompanion(true, false));
        // Physical mouse input continues normal forwarding even while blacked out.
        assertFalse(BlackoutWakeGesture.shouldIsolateTouchFromCompanion(true, true));
        // Normal non-blackout finger input uses the companion deck pipeline.
        assertFalse(BlackoutWakeGesture.shouldIsolateTouchFromCompanion(false, false));
    }

    @Test
    public void phoneImeRecoveryBlockedDuringBlackoutOnly() {
        assertTrue(BlackoutWakeGesture.allowPhoneImeRecovery(
                false, false, true, false, false, false, true));
        assertFalse(BlackoutWakeGesture.allowPhoneImeRecovery(
                false, false, true, false, true, false, true));
        assertFalse(BlackoutWakeGesture.allowPhoneImeRecovery(
                false, false, true, false, false, false, false));
        assertFalse(BlackoutWakeGesture.allowPhoneImeRecovery(
                true, false, true, false, false, false, true));
    }

    @Test
    public void hostLifecycleInterruptExitsBlackout() {
        assertTrue(BlackoutWakeGesture.shouldExitOnHostInterrupt(true, true));
        assertFalse(BlackoutWakeGesture.shouldExitOnHostInterrupt(false, true));
        assertFalse(BlackoutWakeGesture.shouldExitOnHostInterrupt(true, false));
    }

    @Test
    public void phoneDownOnlyCancelsTapRecoveryOutsideFingerBlackout() {
        // Finger touch during blackout must not cancel an in-flight blackout IME dismissal.
        assertFalse(BlackoutWakeGesture.shouldCancelTapRecoveryOnPhoneDown(true, false));
        // Physical mouse click or normal non-blackout touch keeps standard cancellation behavior.
        assertTrue(BlackoutWakeGesture.shouldCancelTapRecoveryOnPhoneDown(true, true));
        assertTrue(BlackoutWakeGesture.shouldCancelTapRecoveryOnPhoneDown(false, false));
    }

    @Test
    public void fallbackPhoneImeShownDuringBlackoutIsDismissedSafely() {
        assertTrue(BlackoutWakeGesture.shouldDismissPhoneImeOnShown(true, false, true, true, false));
        assertFalse(BlackoutWakeGesture.shouldDismissPhoneImeOnShown(false, false, true, true, false));
        assertFalse(BlackoutWakeGesture.shouldDismissPhoneImeOnShown(true, true, true, true, false));
        assertFalse(BlackoutWakeGesture.shouldDismissPhoneImeOnShown(true, false, false, true, false));
        assertFalse(BlackoutWakeGesture.shouldDismissPhoneImeOnShown(true, false, true, false, false));
        assertFalse(BlackoutWakeGesture.shouldDismissPhoneImeOnShown(true, false, true, true, true));
    }
}
