package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class StageReclaimPolicyTest {
    @Test public void stoppedDuringResumeRetainsTheCorrectRecoveryPath() {
        assertEquals(StageReclaimPolicy.InterruptedResume.NONE,
                StageReclaimPolicy.interruptedOnStop(false, false));
        assertEquals(StageReclaimPolicy.InterruptedResume.TASKS,
                StageReclaimPolicy.interruptedOnStop(true, false));
        assertEquals(StageReclaimPolicy.InterruptedResume.SURFACES,
                StageReclaimPolicy.interruptedOnStop(false, true));
        assertEquals(StageReclaimPolicy.InterruptedResume.SURFACES,
                StageReclaimPolicy.interruptedOnStop(true, true));
    }

    @Test public void physicalReturnRetryIsBoundedAndNeverFailsUnrelatedWindows() {
        int[] failed = {18}, open = {18, 19};
        StageReclaimPolicy.Decision waiting = StageReclaimPolicy.decide(false, false, true, 0, failed, open);
        assertTrue(waiting.retry);
        assertTrue(waiting.keepPending);
        StageReclaimPolicy.Decision expired = StageReclaimPolicy.decide(false, false, true,
                StageReclaimPolicy.MAX_HOST_PENDING_ATTEMPTS, failed, open);
        assertFalse(expired.retry);
        assertFalse(expired.keepPending);
        assertArrayEquals(failed, expired.failureDisplays);
        assertFalse(StageReclaimPolicy.decide(false, false, false, 0, failed, open).retry);
    }

    @Test public void hiddenReclaimWorkaroundOnlyAppliesOnVerifiedDeviceAndSdk() {
        assertTrue(StageReclaimPolicy.needsRevealBeforePause("Xiaomi", "marble", 35, true));
        assertFalse(StageReclaimPolicy.needsRevealBeforePause("Xiaomi", "marble", 35, false));
        assertFalse(StageReclaimPolicy.needsRevealBeforePause("Xiaomi", "marble", 36, true));
        assertFalse(StageReclaimPolicy.needsRevealBeforePause("Xiaomi", "violin", 35, true));
        assertFalse(StageReclaimPolicy.needsRevealBeforePause(null, "marble", 35, true));
    }

    @Test
    public void hostPendingRetriesWithStagedBackoffAndKeepsPending() {
        int[] open = {11, 12};
        StageReclaimPolicy.Decision first = StageReclaimPolicy.decide(false, true, 0, new int[0], open);
        assertTrue(first.retry);
        assertTrue(first.keepPending);
        assertEquals(StageReclaimPolicy.FAST_RETRY_DELAY_MS, first.retryDelayMs);
        assertArrayEquals(new int[0], first.failureDisplays);

        StageReclaimPolicy.Decision mid = StageReclaimPolicy.decide(false, true, 4, new int[0], open);
        assertTrue(mid.retry);
        assertTrue(mid.keepPending);
        assertEquals(StageReclaimPolicy.MEDIUM_RETRY_DELAY_MS, mid.retryDelayMs);

        StageReclaimPolicy.Decision late = StageReclaimPolicy.decide(false, true, 8, new int[0], open);
        assertTrue(late.retry);
        assertTrue(late.keepPending);
        assertEquals(StageReclaimPolicy.SLOW_RETRY_DELAY_MS, late.retryDelayMs);
    }

    @Test
    public void hostPendingTimeoutRetainsPendingForFocusResumeAndMarksOpenDisplaysFailed() {
        int[] open = {21, 22, 23};
        StageReclaimPolicy.Decision exhausted = StageReclaimPolicy.decide(
                false, true, StageReclaimPolicy.MAX_HOST_PENDING_ATTEMPTS, new int[0], open);
        assertFalse(exhausted.retry);
        assertEquals(0L, exhausted.retryDelayMs);
        assertTrue(exhausted.keepPending);
        assertArrayEquals(open, exhausted.failureDisplays);
    }

    @Test
    public void ipcFailureWithoutExplicitDisplaysFallsBackToAllOpenDisplays() {
        int[] open = {31, 32};
        StageReclaimPolicy.Decision decision = StageReclaimPolicy.decide(false, false, 0, null, open);
        assertFalse(decision.retry);
        assertFalse(decision.keepPending);
        assertArrayEquals(open, decision.failureDisplays);
    }

    @Test
    public void partialFailureMarksOnlyReportedDisplays() {
        int[] open = {41, 42, 43};
        int[] failed = {42};
        StageReclaimPolicy.Decision decision = StageReclaimPolicy.decide(false, false, 0, failed, open);
        assertFalse(decision.retry);
        assertFalse(decision.keepPending);
        assertArrayEquals(failed, decision.failureDisplays);
    }

    @Test
    public void successClearsPendingAndFailures() {
        int[] open = {51, 52};
        StageReclaimPolicy.Decision decision = StageReclaimPolicy.decide(true, false, 2, new int[0], open);
        assertFalse(decision.retry);
        assertFalse(decision.keepPending);
        assertArrayEquals(new int[0], decision.failureDisplays);
    }

    @Test
    public void windowFocusOnlyResumesWhenFocusedForegroundPendingAndIdle() {
        assertTrue(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(false, false, false, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, true, false, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, true, false, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, true, true, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, false, true, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, true, false, false));
        assertFalse(StageReclaimPolicy.shouldResumeOnWindowFocus(true, false, false, false, true, true, true));
    }

    @Test
    public void wakeReconciledDisplayTargetsOnlyActiveAttachedReadyWindows() {
        assertTrue(StageReclaimPolicy.shouldWakeReconciledDisplay(true, true, false));
        assertFalse(StageReclaimPolicy.shouldWakeReconciledDisplay(false, true, false));
        assertFalse(StageReclaimPolicy.shouldWakeReconciledDisplay(true, false, false));
        assertFalse(StageReclaimPolicy.shouldWakeReconciledDisplay(true, true, true));
    }

    @Test
    public void physicalHandoffReconcilesImmediatelyWhenMovedButBringToFrontFailedInForeground() {
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING,
                StageReclaimPolicy.afterPhysicalHandoff(true, true, true, false, true, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.NONE,
                StageReclaimPolicy.afterPhysicalHandoff(false, false, true, false, true, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW,
                StageReclaimPolicy.afterPhysicalHandoff(false, true, true, false, true, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING,
                StageReclaimPolicy.afterPhysicalHandoff(false, true, true, false, false, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING,
                StageReclaimPolicy.afterPhysicalHandoff(false, true, true, false, true, false, false, true, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING,
                StageReclaimPolicy.afterPhysicalHandoff(false, true, true, false, true, false, false, false, true, true));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.NONE,
                StageReclaimPolicy.afterPhysicalHandoff(false, true, false, false, true, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.NONE,
                StageReclaimPolicy.afterPhysicalHandoff(false, true, true, true, true, false, false, false, true, false));
    }

    @Test
    public void backgroundHandoffSettleWindowAppliesOnlyToRecentApi36PlusHandoffs() {
        long settle = StageReclaimPolicy.BACKGROUND_HANDOFF_SETTLE_MS;
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(35, 1000L, 1040L));
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(37, 0L, 1040L));
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(37, -1L, 1040L));
        assertEquals(settle - 40L, StageReclaimPolicy.handoffSettleRemainingMs(36, 1000L, 1040L));
        assertEquals(settle - 40L, StageReclaimPolicy.handoffSettleRemainingMs(37, 1000L, 1040L));
        assertEquals(settle, StageReclaimPolicy.handoffSettleRemainingMs(37, 1000L, 1000L));
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(37, 1000L, 1000L + settle));
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(37, 1000L, 1000L + settle + 50L));
        // Guard against negative elapsed timestamps never stalling reclaim.
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(37, 2000L, 1990L));
        // Exact boundary: 1ms before settle still defers; at settle releases the whole batch.
        assertEquals(1L, StageReclaimPolicy.handoffSettleRemainingMs(36, 1000L, 1000L + settle - 1L));
        assertEquals(0L, StageReclaimPolicy.handoffSettleRemainingMs(36, 1000L, 1000L + settle));
    }

    @Test
    public void backgroundHibernateSchedulingRespectsSdkExternalStageAndPresentation() {
        assertTrue(StageReclaimPolicy.shouldScheduleBackgroundHibernate(30, false, true, true));
        assertTrue(StageReclaimPolicy.shouldScheduleBackgroundHibernate(37, false, true, true));
        assertFalse("Android 10 keeps tasks on virtual displays in background",
                StageReclaimPolicy.shouldScheduleBackgroundHibernate(29, false, true, true));
        assertFalse("External display sessions must never hibernate",
                StageReclaimPolicy.shouldScheduleBackgroundHibernate(36, true, true, true));
        assertFalse("Parked-surface sessions stay on their dedicated path",
                StageReclaimPolicy.shouldScheduleBackgroundHibernate(36, false, false, true));
        assertFalse("No live displays to hibernate",
                StageReclaimPolicy.shouldScheduleBackgroundHibernate(36, false, true, false));
    }

    @Test
    public void scheduledHibernateFailsClosedOnStaleSessionEpochHostVisibilityOrInvalidRoots() {
        assertTrue(StageReclaimPolicy.shouldRunScheduledHibernate(true, true, true, false, false, true));
        assertFalse(StageReclaimPolicy.shouldRunScheduledHibernate(false, true, true, false, false, true));
        assertFalse(StageReclaimPolicy.shouldRunScheduledHibernate(true, false, true, false, false, true));
        assertFalse(StageReclaimPolicy.shouldRunScheduledHibernate(true, true, false, false, false, true));
        assertFalse(StageReclaimPolicy.shouldRunScheduledHibernate(true, true, true, true, false, true));
        assertFalse("Visible host must never hibernate",
                StageReclaimPolicy.shouldRunScheduledHibernate(true, true, true, false, true, true));
        assertFalse("Invalid or empty root snapshot must fail closed",
                StageReclaimPolicy.shouldRunScheduledHibernate(true, true, true, false, false, false));
    }

    @Test
    public void canHibernateWindowEnforcesAllSafetyGuards() {
        assertTrue(StageReclaimPolicy.canHibernateWindow(
                true, false, true, false, false, false, true, true, true));
        assertFalse("No live display",
                StageReclaimPolicy.canHibernateWindow(false, false, true, false, false, false, true, true, true));
        assertFalse("Stable canvas area excluded",
                StageReclaimPolicy.canHibernateWindow(true, true, true, false, false, false, true, true, true));
        assertFalse("Must have completed background snapshot",
                StageReclaimPolicy.canHibernateWindow(true, false, false, false, false, false, true, true, true));
        assertFalse("Restoring physical root",
                StageReclaimPolicy.canHibernateWindow(true, false, true, true, false, false, true, true, true));
        assertFalse("Physical handoff in progress",
                StageReclaimPolicy.canHibernateWindow(true, false, true, false, true, false, true, true, true));
        assertFalse("Tracked top inset not yet cleared",
                StageReclaimPolicy.canHibernateWindow(true, false, true, false, false, true, true, true, true));
        assertFalse("Missing verified task identity",
                StageReclaimPolicy.canHibernateWindow(true, false, true, false, false, false, false, true, true));
        assertFalse("Non-empty display (e.g. PiP or failed handoff)",
                StageReclaimPolicy.canHibernateWindow(true, false, true, false, false, false, true, false, true));
        assertFalse("Invalid surface",
                StageReclaimPolicy.canHibernateWindow(true, false, true, false, false, false, true, true, false));
    }

    @Test
    public void hibernationStatePreservesIdempotentLiveMappingsAcrossDroppedReconcileReply() {
        StageReclaimPolicy.HibernationState<String> state = new StageReclaimPolicy.HibernationState<>();
        state.putLive(10, "win-a", "calc");
        state.putLive(11, "win-b", "notes");

        // Hibernate both windows after background handoff.
        assertNotNull(state.hibernate(10, "win-a"));
        assertNotNull(state.hibernate(11, "win-b"));
        assertFalse(state.hasLive());
        assertTrue(state.hasHibernated());
        assertTrue(state.hasAny());
        assertEquals(2, state.totalCount());
        assertTrue(state.containsWindowId("win-a"));
        assertTrue(state.containsWindowId("win-b"));
        assertTrue(state.liveWindowDisplays().isEmpty());

        // First resume materializes win-a -> 20 and win-b -> 21, but client drops the reply.
        assertEquals(10, state.materialize("win-a", 20).oldDisplayId);
        assertEquals(11, state.materialize("win-b", 21).oldDisplayId);
        assertFalse(state.hasHibernated());

        // Second quick resume (<1.5s, no re-hibernation) still reports authoritative live mappings.
        java.util.Map<String, Integer> authoritative = state.liveWindowDisplays();
        assertEquals(Integer.valueOf(20), authoritative.get("win-a"));
        assertEquals(Integer.valueOf(21), authoritative.get("win-b"));
        assertEquals(2, authoritative.size());
    }

    @Test
    public void hibernationStateSupportsReturnReleaseRollbackAndPeerEnumeration() {
        StageReclaimPolicy.HibernationState<String> state = new StageReclaimPolicy.HibernationState<>();
        state.putLive(10, "win-1", "pkg-inst-1");
        state.putLive(11, "win-2", "pkg-inst-2");
        state.putLive(12, "win-3", "other");

        // Hibernate win-2 and win-3 while win-1 stays live -> allWindows() still protects peer win-2.
        state.hibernate(11, "win-2");
        state.hibernate(12, "win-3");
        assertEquals(3, state.allWindows().size());
        assertTrue(state.allWindows().contains("pkg-inst-1"));
        assertTrue(state.allWindows().contains("pkg-inst-2"));
        assertTrue(state.allWindows().contains("other"));

        // Non-destructive returnWindow / releaseEmpty lookup by oldDisplayId & stable windowId.
        assertNull("Mismatched oldDisplayId must not match hibernated window",
                state.findHibernated(99, "win-2"));
        StageReclaimPolicy.HibernationState.Entry<String> foundByBoth = state.findHibernated(11, "win-2");
        assertNotNull(foundByBoth);
        assertEquals("pkg-inst-2", foundByBoth.window);
        assertNotNull(state.removeHibernated("win-2"));
        assertFalse("Removed hibernated window must not block re-open with same windowId",
                state.containsWindowId("win-2"));
        assertNull(state.findHibernated(11, null));

        // Rollback after rebind materialization failure restores hibernated entry under old displayId.
        StageReclaimPolicy.HibernationState.Entry<String> mat = state.materialize("win-3", 35);
        assertNotNull(mat);
        assertEquals("other", state.getLive(35));
        assertTrue(state.rollbackMaterialize("win-3", 35, mat.oldDisplayId));
        assertNull(state.getLive(35));
        StageReclaimPolicy.HibernationState.Entry<String> restored = state.findHibernated(12, "win-3");
        assertNotNull(restored);
        assertEquals(12, restored.oldDisplayId);
        assertEquals("other", restored.window);

        // Full close drains hibernated windows cleanly.
        assertEquals(1, state.drainHibernated().size());
        assertFalse(state.hasHibernated());
        state.removeLive(10);
        assertFalse(state.hasAny());
        assertEquals(0, state.totalCount());
    }

    @Test
    public void hibernationStateRetainsDroppedWindowIdsUntilReopenedOrExplicitlyCleared() {
        StageReclaimPolicy.HibernationState<String> state = new StageReclaimPolicy.HibernationState<>();
        state.putLive(10, "win-fail", "calc");
        state.hibernate(10, "win-fail");

        // Materialization fails and server drops the window -> failure ID stays readable for next reconcile.
        assertNotNull(state.recordDropped("win-fail"));
        assertFalse(state.containsWindowId("win-fail"));
        assertEquals(java.util.List.of("win-fail"), state.droppedWindowIdsSnapshot());

        // Even after a dropped reply and another reconcile, droppedWindowIds still includes win-fail.
        assertEquals(java.util.List.of("win-fail"), state.droppedWindowIdsSnapshot());

        // Re-opening win-fail clears the dropped record automatically.
        state.putLive(44, "win-fail", "calc-reopened");
        assertTrue(state.droppedWindowIdsSnapshot().isEmpty());
        assertTrue("Reopened live window must block stale old-displayId return",
                state.containsWindowId("win-fail"));
    }
}
