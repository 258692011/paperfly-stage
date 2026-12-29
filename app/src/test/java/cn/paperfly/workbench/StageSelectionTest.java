package cn.paperfly.workbench;

import static org.junit.Assert.*;

import org.junit.Test;

public final class StageSelectionTest {
    private final StageSelection selection = new StageSelection();
    private final Runnable first = () -> fail("obsolete continuation");
    private final Runnable latest = () -> {};

    @Test public void firstRailFrameBelongsOnlyToTheCurrentColdSelection() {
        selection.awaitOpen(8, null);
        assertTrue(selection.awaitRailFrame(8));
        assertTrue(selection.awaitingOpen());
        assertTrue(selection.needsFirstFrame(8));
        selection.onBackground();
        assertTrue(selection.needsFirstFrame(8));
        selection.awaitOpen(9, null);
        assertFalse(selection.needsFirstFrame(8));
        assertFalse(selection.awaitRailFrame(8));
        assertTrue(selection.awaitRailFrame(9));
        selection.cancel(9);
        assertFalse(selection.needsFirstFrame(9));
        assertNull(selection.takeOpened(9));
    }

    @Test public void railWaitNeverClaimsDirectedExchangeOrExternalContinuation() {
        selection.awaitOpen(2, latest);
        assertFalse(selection.awaitRailFrame(2));
        assertSame(latest, selection.takeOpened(2).after);
        selection.awaitOpen(3, null, 47);
        assertFalse(selection.awaitRailFrame(3));
        assertTrue(selection.needsFirstFrame(3));
        assertEquals(47, selection.takeOpened(3).directedTarget);
    }

    @Test public void repeatedRailTapDoesNotBypassTheFirstFrameGate() {
        assertFalse(selection.keepRailWait(8, null, -1));
        selection.awaitOpen(8, null);
        assertFalse(selection.keepRailWait(8, null, -1));
        assertTrue(selection.awaitRailFrame(8));
        assertTrue(selection.keepRailWait(8, null, -1));
        assertFalse(selection.keepRailWait(8, latest, -1));
        assertFalse(selection.keepRailWait(8, null, 0));
        assertFalse(selection.keepRailWait(9, null, -1));
        assertTrue(selection.needsFirstFrame(8));
        selection.takeOpened(8);
        assertFalse(selection.keepRailWait(8, null, -1));
    }

    @Test public void laterSelectionOwnsOpenEvenIfBothWindowsEventuallySucceed() {
        selection.awaitOpen(1, first);
        selection.awaitOpen(2, latest);
        assertNull(selection.takeOpened(1));
        assertTrue(selection.awaitingOpen(2));
        assertSame(latest, selection.takeOpened(2).after);
        assertNull(selection.takeOpened(2));
        assertNull(selection.takeOpened(1));
        assertFalse(selection.awaitingOpen());
    }

    @Test public void oldFailureCannotDiscardNewerContinuation() {
        selection.awaitOpen(1, first);
        selection.awaitOpen(2, latest);
        selection.openFailed(1, false);
        selection.cancel(1);
        assertSame(latest, selection.takeOpened(2).after);
        selection.awaitOpen(3, first);
        selection.openFailed(3, false);
        assertFalse(selection.awaitingOpen());
        assertNull(selection.takeOpened(3));
    }

    @Test public void resumeSupersedesOpenBeforeTheRailResponds() {
        selection.awaitOpen(1, first);
        StageSelection.Request request = selection.beginResume(2, latest);
        assertNull(selection.takeOpened(1));
        assertFalse(selection.awaitingOpen());
        assertTrue(selection.finishResume(request));
        assertFalse(selection.finishResume(request));
    }

    @Test public void sameWindowResumeRequiresTheExactAttempt() {
        StageSelection.Request old = selection.beginResume(1, first);
        StageSelection.Request current = selection.beginResume(1, latest);
        assertFalse(selection.finishResume(old));
        assertNull(selection.takeOpened(1));
        assertNull(selection.takeDeferred());
        assertTrue(selection.finishResume(current));
        assertSame(latest, current.after);
    }

    @Test public void dockDropCannotInheritAnotherWindowsCallback() {
        selection.awaitOpen(1, first);
        selection.awaitOpen(2, null);
        assertNull(selection.takeOpened(2).after);
        assertNull(selection.takeOpened(1));
    }

    @Test public void reclaimRunsOnlyTheLatestSelectionAndNeverAnOlderRetry() {
        selection.retrySurface(1, first);
        selection.defer(2, latest);
        assertNull(selection.takeOpened(2));
        StageSelection.Request request = selection.takeDeferred();
        assertEquals(2, request.windowId);
        assertFalse(request.retryingSurface());
        assertSame(latest, request.after);
        assertNull(selection.takeDeferred());
        selection.retrySurface(3, latest);
        assertTrue(selection.takeDeferred().retryingSurface());
        assertNull(selection.takeDeferred());
    }

    @Test public void modeChangeOrRemovalInvalidatesEveryKindOfRequest() {
        selection.defer(1, first);
        selection.clear();
        assertNull(selection.takeDeferred());
        selection.retrySurface(2, first);
        selection.cancel(2);
        assertNull(selection.takeDeferred());
        StageSelection.Request resume = selection.beginResume(3, first);
        selection.cancel(3);
        assertFalse(selection.finishResume(resume));
        selection.awaitOpen(4, first);
        selection.clear();
        assertNull(selection.takeOpened(4));
    }

    @Test public void backgroundDiscardsTransientGesturesButUnlockCanStillChooseTarget() {
        selection.defer(1, first);
        selection.onBackground();
        assertNull(selection.takeDeferred());
        StageSelection.Request resume = selection.beginResume(2, first);
        selection.onBackground();
        assertFalse(selection.finishResume(resume));
        selection.awaitOpen(3, first);
        selection.openFailed(3, true);
        selection.onBackground();
        assertTrue(selection.awaitingOpen(3));
        assertNull(selection.takeOpened(3).after);
        assertFalse(selection.awaitingOpen());
    }

    @Test public void pauseNeverReplaysAnInteractionAfterTheDisplayOpens() {
        selection.awaitOpen(4, first);
        selection.onBackground();
        assertNull(selection.takeOpened(4).after);
        assertNull(selection.takeOpened(4));
    }

    @Test public void lockResultAloneKeepsOnlyTheTarget() {
        selection.awaitOpen(7, first);
        selection.openFailed(7, true);
        assertTrue(selection.awaitingOpen(7));
        assertNull(selection.takeOpened(7).after);
    }

    @Test public void pauseBeforeLockReplyKeepsTargetUntilUnlockOrExplicitReselection() {
        selection.awaitOpen(7, first);
        selection.onBackground();
        selection.openFailed(7, true);
        assertNull(selection.takeOpened(7).after);
        selection.awaitOpen(7, first);
        selection.onBackground();
        selection.awaitOpen(8, latest);
        selection.openFailed(7, true);
        assertNull(selection.takeOpened(7));
        assertSame(latest, selection.takeOpened(8).after);
    }

    @Test public void callbackIsNotWhatDistinguishesSelectionFromTouchRepair() {
        selection.retrySurface(4, null);
        assertTrue(selection.takeDeferred().explicitlySelected());
        selection.retryTouch(4);
        StageSelection.Request touch = selection.takeDeferred();
        assertTrue(touch.retryingSurface());
        assertFalse(touch.explicitlySelected());
        selection.retrySurface(5, latest);
        assertSame(latest, selection.takeDeferred().after);
    }

    @Test public void pauseDropsBothKindsOfSurfaceRetry() {
        selection.retrySurface(2, first);
        selection.onBackground();
        assertNull(selection.takeDeferred());
        selection.retryTouch(3);
        selection.onBackground();
        assertNull(selection.takeDeferred());
    }

    @Test public void onlyPlainCurrentResumeCanReopenMissingTask() {
        assertFalse(selection.canRecoverPaused(4));
        StageSelection.Request old = selection.beginResume(4, null);
        assertFalse(selection.canRecoverPaused(5));
        assertTrue(selection.canRecoverPaused(4));
        assertTrue(selection.finishResume(old));
        assertFalse(selection.canRecoverPaused(4));
        assertNull(selection.takeOpened(4));
        StageSelection.Request transfer = selection.beginResume(4, first);
        assertFalse(selection.canRecoverPaused(4));
        assertTrue(selection.finishResume(transfer));
        selection.beginResume(4, null);
        selection.onBackground();
        assertFalse(selection.canRecoverPaused(4));
    }

    @Test public void laterTapStillWinsDuringReopen() {
        StageSelection.Request old = selection.beginResume(4, null);
        assertTrue(selection.canRecoverPaused(4));
        StageSelection.Request current = selection.beginResume(5, latest);
        assertFalse(selection.finishResume(old));
        assertTrue(selection.finishResume(current));
    }

    @Test public void directedTapKeepsItsPaneThroughReclaimReopenAndUnlock() {
        selection.defer(2, null, 0);
        StageSelection.Request deferred = selection.takeDeferred();
        assertEquals(0, deferred.directedTarget);
        selection.retrySurface(2, null, deferred.directedTarget);
        StageSelection.Request retry = selection.takeDeferred();
        assertEquals(0, retry.directedTarget);
        selection.beginResume(2, null, retry.directedTarget);
        assertTrue(selection.canRecoverPaused(2));
        assertTrue(selection.reopen(2));
        selection.onBackground();
        selection.openFailed(2, true);
        assertEquals(-1, selection.openingDirectedTarget(3));
        assertEquals(0, selection.openingDirectedTarget(2));
        assertEquals(0, selection.takeOpened(2).directedTarget);
    }

    @Test public void laterSelectionDoesNotInheritOrReopenAnEarlierDirectedTap() {
        selection.awaitOpen(2, null, 0);
        selection.awaitOpen(2, latest);
        assertEquals(-1, selection.takeOpened(2).directedTarget);
        selection.beginResume(2, null, 1);
        StageSelection.Request newer = selection.beginResume(3, null);
        assertFalse(selection.reopen(2));
        assertTrue(selection.finishResume(newer));
        assertEquals(-1, newer.directedTarget);
        selection.beginResume(3, null, 0);
        selection.clear();
        assertFalse(selection.reopen(3));
    }

    @Test public void onlyCurrentHandoffMayExchangeAndItCannotReopenTasks() {
        StageSelection.Request old = selection.beginHandoff(4, null, 0);
        assertTrue(selection.awaitingHandoff());
        assertFalse(selection.canRecoverPaused(4));
        assertFalse(selection.reopen(4));
        StageSelection.Request current = selection.beginHandoff(4, null, 1);
        assertFalse(selection.finishHandoff(old));
        assertTrue(selection.finishHandoff(current));
        assertFalse(selection.awaitingHandoff());
        assertFalse(selection.finishHandoff(current));
        StageSelection.Request paused = selection.beginHandoff(4, null, 0);
        selection.onBackground();
        assertFalse(selection.finishHandoff(paused));
        StageSelection.Request other = selection.beginHandoff(4, null, 0);
        selection.awaitOpen(5, latest);
        assertFalse(selection.finishHandoff(other));
        assertSame(latest, selection.takeOpened(5).after);
    }

    @Test public void railTapOrWindowRemovalCancelsPendingSplitDetach() {
        StageSelection.Request detach = selection.beginHandoff(2, null, -1);
        StageSelection.Request tap = selection.beginResume(3, latest, 2);
        assertFalse(selection.finishHandoff(detach));
        assertTrue(selection.finishResume(tap));
        StageSelection.Request removed = selection.beginHandoff(2, null, -1);
        selection.cancel(2);
        assertFalse(selection.finishHandoff(removed));
        assertFalse(selection.awaitingHandoff());
    }

    @Test public void normalSelectionDoesNotWaitForDirectedFirstFrame() {
        assertEquals(StageSelection.FirstFrame.PROCEED, selection.checkFirstFrame(2, null, -1, 0, true));
        assertFalse(selection.awaitingOpen());
    }
}
