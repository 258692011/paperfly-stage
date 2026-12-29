package cn.paperfly.workbench;

import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

public class ScreenOffPolicyTest {
    @Test public void onlyLocalScreenOffWithMemberHidingNeedsTheHostFocusRequest() {
        assertTrue(ScreenOffPolicy.shouldReturnFocus(30, 0, false));
        assertTrue(ScreenOffPolicy.shouldReturnFocus(36, 0, false));
        assertFalse(ScreenOffPolicy.shouldReturnFocus(36, 0, true));
        assertFalse(ScreenOffPolicy.shouldReturnFocus(36, 7, false));
        assertFalse(ScreenOffPolicy.shouldReturnFocus(36, -1, false));
        assertFalse(ScreenOffPolicy.shouldReturnFocus(29, 0, false));
    }

    @Test public void lateDisplayIsIndependentOfPreviouslySubmittedBatches() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        assertArrayEquals(new int[0], lock.newlyActive(new int[0], -1));
        int[] first = lock.newlyActive(new int[]{4,5}, -1);
        assertArrayEquals(new int[]{4,5}, first);
        assertArrayEquals(new int[]{6}, lock.newlyActive(new int[]{5,4,6}, -1));
        assertArrayEquals(new int[]{5}, lock.retryTargets(lock, first, new int[]{5,6}));
        assertArrayEquals(new int[0], lock.newlyActive(new int[]{6,5}, -1));
        assertArrayEquals(new int[]{5}, lock.newlyActive(new int[]{6,5}, 5));
        assertArrayEquals(new int[]{4}, lock.newlyActive(new int[]{4,5,6}, -1));
    }

    @Test public void resumeOrRollbackWhileAsleepRepausesAllStillLiveMembers() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        lock.newlyActive(new int[]{3,4,5,6});
        assertArrayEquals(new int[]{4,6,7}, lock.newlyActive(new int[]{3,4,6,7}, 4,5,6,6));
        assertArrayEquals(new int[0], lock.newlyActive(new int[]{3,4,6,7}));
        assertArrayEquals(new int[]{3,4,6,7}, lock.beginWake(new int[]{3,4,6,7}, Collections.emptySet()));
    }

    @Test public void emptyPartialRetryDoesNotStealInFlightFocusCallback() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        int[] active = {4,5};
        lock.newlyActive(active);
        int[] first = lock.beginWake(active, Collections.singleton(5));
        assertArrayEquals(new int[]{4}, first);
        int[] empty = lock.beginWake(active, Collections.singleton(5));
        assertEquals(0, empty.length);
        assertFalse(lock.finishWake(empty));
        assertTrue(lock.wakeInFlight());
        assertTrue(lock.finishWake(first));
        assertFalse(lock.finishWake(first));
        assertFalse(lock.wakeInFlight());
        assertTrue(lock.hasPendingWake());
        assertArrayEquals(new int[0], lock.newlyActive(active, 4));
        assertArrayEquals(new int[]{5}, lock.beginWake(active, Collections.emptySet()));
    }

    @Test public void repeatedResumeWithNoRemainingTargetsWaitsForActualCompletion() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        int[] active = {4};
        lock.newlyActive(active);
        int[] first = lock.beginWake(active, Collections.emptySet());
        assertNull(lock.beginWake(active, Collections.emptySet()));
        assertTrue(lock.wakeInFlight());
        assertTrue(lock.finishWake(first));
        assertFalse(lock.wakeInFlight());
        assertFalse(lock.hasPendingWake());
    }

    @Test public void retryBelongsToExactlyOneSleepCycle() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        int[] batch = lock.newlyActive(new int[]{4,5}, -1);
        ScreenOffPolicy next = new ScreenOffPolicy();
        next.newlyActive(new int[]{4,5}, -1);
        assertArrayEquals(batch, lock.retryTargets(lock, batch, batch));
        assertArrayEquals(new int[0], lock.retryTargets(next, batch, batch));
        lock.beginWake(batch, Collections.emptySet());
        assertArrayEquals(new int[0], lock.retryTargets(lock, batch, batch));
        assertArrayEquals(new int[0], lock.newlyActive(new int[]{6}, -1));
    }

    @Test public void wakeOnlyStillActiveMembersOnceEvenAfterHandoff() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        int[] asleep = {5,2,4};
        lock.newlyActive(asleep, -1);
        assertArrayEquals(new int[]{5,4}, lock.beginWake(new int[]{4,5,8}, Collections.emptySet()));
        assertArrayEquals(new int[]{5,2,4}, asleep);
        assertNull(lock.beginWake(asleep, Collections.emptySet()));
        assertArrayEquals(new int[0], new ScreenOffPolicy().beginWake(asleep, Collections.emptySet()));
    }

    @Test public void onlyWakeReclaimedDisplaysAndKeepFailuresUntilExplicitRetry() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        int[] active = {4,5,6};
        lock.newlyActive(active, -1);
        int[] first = lock.beginWake(active, Collections.singleton(5));
        assertArrayEquals(new int[]{4,6}, first);
        assertTrue(lock.hasPendingWake());
        assertTrue(lock.wakeInFlight());
        int[] retry = lock.beginWake(active, Collections.emptySet());
        assertArrayEquals(new int[]{5}, retry);
        assertFalse(lock.finishWake(first));
        assertTrue(lock.wakeInFlight());
        assertTrue(lock.finishWake(retry));
        assertFalse(lock.wakeInFlight());
        assertFalse(lock.hasPendingWake());
        assertArrayEquals(new int[]{4,5,6}, active);
        assertNull(lock.beginWake(active, Collections.emptySet()));
    }

    @Test public void wakeDisplaysHappyPathUsesOneBatchCall() {
        int[] calls = {0};
        ScreenOffPolicy.WakeOutcome outcome = ScreenOffPolicy.wakeDisplays(new int[]{4, 5}, batch -> {
            calls[0]++;
            assertArrayEquals(new int[]{4, 5}, batch);
            return new ScreenOffPolicy.WakeReply(true, null);
        });
        assertEquals(1, calls[0]);
        assertArrayEquals(new int[]{4, 5}, outcome.restored);
        assertArrayEquals(new int[]{4, 5}, outcome.woken);
        assertArrayEquals(new int[0], outcome.empty);
        assertArrayEquals(new int[0], outcome.missing);
        assertArrayEquals(new int[0], outcome.failed);
    }

    @Test public void singleEmptyDisplaySkipsBlindRetryAndReportsEmpty() {
        int[] calls = {0};
        ScreenOffPolicy.WakeOutcome outcome = ScreenOffPolicy.wakeDisplays(new int[]{7}, batch -> {
            calls[0]++;
            return new ScreenOffPolicy.WakeReply(false, new int[]{7});
        });
        assertEquals(1, calls[0]);
        assertArrayEquals(new int[0], outcome.restored);
        assertArrayEquals(new int[]{7}, outcome.empty);
        assertArrayEquals(new int[]{7}, outcome.missing);
        assertArrayEquals(new int[0], outcome.failed);
    }

    @Test public void singleTransientFailureRetriesOnceAndTracksPersistentFailure() {
        int[] transientCalls = {0};
        ScreenOffPolicy.WakeOutcome recovered = ScreenOffPolicy.wakeDisplays(new int[]{7}, batch -> {
            transientCalls[0]++;
            return new ScreenOffPolicy.WakeReply(transientCalls[0] == 2, null);
        });
        assertEquals(2, transientCalls[0]);
        assertArrayEquals(new int[]{7}, recovered.restored);
        assertArrayEquals(new int[]{7}, recovered.woken);
        assertArrayEquals(new int[0], recovered.failed);

        int[] persistentCalls = {0};
        ScreenOffPolicy.WakeOutcome failed = ScreenOffPolicy.wakeDisplays(new int[]{7}, batch -> {
            persistentCalls[0]++;
            return new ScreenOffPolicy.WakeReply(false, null);
        });
        assertEquals(2, persistentCalls[0]);
        assertArrayEquals(new int[0], failed.restored);
        assertArrayEquals(new int[0], failed.empty);
        assertArrayEquals(new int[]{7}, failed.failed);
    }

    @Test public void multiDisplayWakeClassifiesRestoredEmptyAndFailedIndependently() {
        java.util.List<int[]> requested = new java.util.ArrayList<>();
        ScreenOffPolicy.WakeOutcome outcome = ScreenOffPolicy.wakeDisplays(new int[]{4, 5, 6}, batch -> {
            requested.add(batch.clone());
            if (batch.length > 1) return new ScreenOffPolicy.WakeReply(false, new int[]{5});
            if (batch[0] == 4) return new ScreenOffPolicy.WakeReply(true, null);
            return new ScreenOffPolicy.WakeReply(false, null);
        });
        assertEquals(3, requested.size());
        assertArrayEquals(new int[]{4, 5, 6}, requested.get(0));
        assertArrayEquals(new int[]{4}, requested.get(1));
        assertArrayEquals(new int[]{6}, requested.get(2));
        assertArrayEquals(new int[]{4}, outcome.restored);
        assertArrayEquals(new int[]{4}, outcome.woken);
        assertArrayEquals(new int[]{5}, outcome.empty);
        assertArrayEquals(new int[]{5}, outcome.missing);
        assertArrayEquals(new int[]{6}, outcome.failed);
    }

    @Test public void supersededEarlierWakeBatchStillReportsItsOutcomeBeforeLatestFinishes() {
        ScreenOffPolicy lock = new ScreenOffPolicy();
        int[] active = {4, 5, 6};
        lock.newlyActive(active);
        int[] first = lock.beginWake(active, Collections.singleton(5));
        int[] second = lock.beginWake(active, Collections.emptySet());
        assertTrue(lock.hasActiveWakeBatches());

        // First batch returns after second batch superseded waking: its results must still be accepted.
        assertTrue(lock.acceptWakeResult(first));
        assertFalse(lock.finishWake(first));
        assertTrue(lock.hasActiveWakeBatches());
        assertTrue(lock.wakeInFlight());

        // Second batch completes and clears the cycle.
        assertTrue(lock.acceptWakeResult(second));
        assertTrue(lock.finishWake(second));
        assertFalse(lock.hasActiveWakeBatches());
        assertFalse(lock.wakeInFlight());
        assertFalse(lock.hasPendingWake());
    }

    @Test public void wakeOutcomeSeparatesNoOpActiveDisplaysFromActuallyWokenEmptyAndMissing() {
        ScreenOffPolicy.WakeOutcome noOp = ScreenOffPolicy.wakeDisplays(new int[]{4, 5},
                batch -> new ScreenOffPolicy.WakeReply(true, false, null, null, null));
        assertArrayEquals(new int[]{4, 5}, noOp.succeededDisplays());
        assertArrayEquals(new int[0], noOp.wokenDisplays());
        assertArrayEquals(new int[0], noOp.missingDisplays());

        ScreenOffPolicy.WakeOutcome mixedBatch = ScreenOffPolicy.wakeDisplays(new int[]{4, 5, 6},
                batch -> new ScreenOffPolicy.WakeReply(true, true, new int[]{5}, null, null));
        assertArrayEquals(new int[]{4, 5, 6}, mixedBatch.succeededDisplays());
        assertArrayEquals(new int[]{5}, mixedBatch.wokenDisplays());
        assertArrayEquals(new int[0], mixedBatch.missingDisplays());

        ScreenOffPolicy.WakeOutcome partial = ScreenOffPolicy.wakeDisplays(new int[]{4, 5, 6, 7}, batch -> {
            if (batch.length > 1) {
                return new ScreenOffPolicy.WakeReply(false, false, null, new int[]{6}, new int[]{6, 7});
            }
            if (batch[0] == 4) return new ScreenOffPolicy.WakeReply(true, true, new int[]{4}, null, null);
            return new ScreenOffPolicy.WakeReply(true, false, new int[0], null, null);
        });
        assertArrayEquals(new int[]{4, 5}, partial.succeededDisplays());
        assertArrayEquals(new int[]{4}, partial.wokenDisplays());
        assertArrayEquals(new int[]{6}, partial.emptyDisplays());
        assertArrayEquals(new int[]{6, 7}, partial.missingDisplays());
        assertArrayEquals(new int[0], partial.failedDisplays());
    }

    @Test public void compensatedFailurePreservesWokenDisplayAcrossIdempotentRetry() {
        int[] singleCalls = {0};
        ScreenOffPolicy.WakeOutcome single = ScreenOffPolicy.wakeDisplays(new int[]{7}, batch -> {
            singleCalls[0]++;
            if (singleCalls[0] == 1) {
                return new ScreenOffPolicy.WakeReply(false, true, new int[]{7}, null, null);
            }
            return new ScreenOffPolicy.WakeReply(true, false, new int[0], null, null);
        });
        assertEquals(2, singleCalls[0]);
        assertArrayEquals(new int[]{7}, single.succeededDisplays());
        assertArrayEquals(new int[]{7}, single.wokenDisplays());
        assertArrayEquals(new int[0], single.failedDisplays());

        ScreenOffPolicy.WakeOutcome multi = ScreenOffPolicy.wakeDisplays(new int[]{4, 5}, batch -> {
            if (batch.length > 1) {
                return new ScreenOffPolicy.WakeReply(false, true, new int[]{5}, null, null);
            }
            return new ScreenOffPolicy.WakeReply(true, false, new int[0], null, null);
        });
        assertArrayEquals(new int[]{4, 5}, multi.succeededDisplays());
        assertArrayEquals(new int[]{5}, multi.wokenDisplays());
        assertArrayEquals(new int[0], multi.failedDisplays());
    }
}
