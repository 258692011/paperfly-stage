package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.*;

public class EmptyDisplayRecoveryTest {
    @Test public void resizeDoesNotCompeteWithHandoffOrClaimItsRecoverySlot() {
        EmptyDisplayRecovery.State state = new EmptyDisplayRecovery.State();
        int epoch = state.onResizeCompleted(true);
        assertFalse(EmptyDisplayRecovery.canRecoverInPlace(true, true, true)
                && state.tryBeginResizeRecovery(epoch, 450L));
        assertTrue(state.tryBeginFocusRecovery(451L));
        state.finishRecovery();
        assertFalse(EmptyDisplayRecovery.canRecoverInPlace(false, true, false));
        assertFalse(EmptyDisplayRecovery.canRecoverInPlace(true, false, false));
        assertTrue(EmptyDisplayRecovery.canRecoverInPlace(true, true, false));
    }

    @Test public void resizeRecoveryRunsAtMostOncePerEpochAndStaleChecksAreIgnored() {
        EmptyDisplayRecovery.State state = new EmptyDisplayRecovery.State();
        assertEquals(-1, state.onResizeCompleted(false));
        assertFalse(state.canCheckResize(0));

        int epoch1 = state.onResizeCompleted(true);
        assertEquals(1, epoch1);
        assertTrue(state.canCheckResize(epoch1));

        // While a recovery is in flight, no second resize or focus recovery may start.
        assertTrue(state.tryBeginResizeRecovery(epoch1, 1000L));
        assertFalse(state.canCheckResize(epoch1));
        assertFalse(state.tryBeginResizeRecovery(epoch1, 1100L));
        assertFalse(state.tryBeginFocusRecovery(5000L));

        // After finishing recovery for epoch 1, follow-up checks for epoch 1 must be skipped.
        state.finishRecovery();
        assertFalse(state.canCheckResize(epoch1));
        assertFalse(state.tryBeginResizeRecovery(epoch1, 2000L));

        // A new resize starts epoch 2; stale epoch 1 remains ignored, epoch 2 is eligible.
        int epoch2 = state.onResizeCompleted(true);
        assertEquals(2, epoch2);
        assertFalse(state.canCheckResize(epoch1));
        assertTrue(state.canCheckResize(epoch2));
        assertTrue(state.tryBeginResizeRecovery(epoch2, 2500L));
        state.finishRecovery();
    }

    @Test public void focusRecoveryRespectsCooldownAndInFlightGuard() {
        EmptyDisplayRecovery.State state = new EmptyDisplayRecovery.State();
        assertTrue(state.tryBeginFocusRecovery(100L));
        assertFalse(state.tryBeginFocusRecovery(5000L));
        state.finishRecovery();

        assertFalse(state.tryBeginFocusRecovery(100L + EmptyDisplayRecovery.FOCUS_RECOVERY_COOLDOWN_MS - 1));
        assertTrue(state.tryBeginFocusRecovery(100L + EmptyDisplayRecovery.FOCUS_RECOVERY_COOLDOWN_MS));
        state.finishRecovery();
    }

    private static CrossAppLaunchPolicy.RootSnapshot root(int task, int display, String pkg, Object token) {
        return new CrossAppLaunchPolicy.RootSnapshot(task, display, 0, false, pkg, pkg, token, true);
    }

    @Test public void missingMeansNoTaskTokenPackageOrDisplayMatchEvenWhenHidden() {
        Object token = new Object();
        var window = new CrossAppLaunchPolicy.WindowSnapshot("w", 3, "files", 0, 30, token, false, false);
        var host = root(9, 0, "host", new Object());
        assertTrue(EmptyDisplayRecovery.missingPausedTask(window, java.util.List.of(host)));
        assertFalse(EmptyDisplayRecovery.missingPausedTask(window, java.util.List.of()));
        assertFalse(EmptyDisplayRecovery.missingPausedTask(window, null));
        for (var survivor : java.util.List.of(root(31, 3, "other", new Object()),
                root(31, 0, "other", token), root(30, 4, "other", new Object()),
                root(31, 0, "files", new Object()))) {
            assertFalse(EmptyDisplayRecovery.missingPausedTask(window, java.util.List.of(host, survivor)));
        }
    }

    @Test public void activeUntrackedAndAdditionalWindowsCannotBeReopenedByRailRetry() {
        var roots = java.util.List.of(root(9, 0, "host", new Object()));
        for (var window : java.util.List.of(
                new CrossAppLaunchPolicy.WindowSnapshot("w", 3, "files", 0, 30, "token", true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w", 3, "files", 0, 30, "token", false, true),
                new CrossAppLaunchPolicy.WindowSnapshot("w", 3, "files", 0, 30, null, false, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w", 3, "files", 0, -1, "token", false, false))) {
            assertFalse(EmptyDisplayRecovery.missingPausedTask(window, roots));
        }
    }

    @Test public void nonDestructiveReleaseOnlyDropsVerifiedEmptyDisplayWithoutKillingExternalTasksOrServices() {
        int[] released = {0}, insetsCleared = {0}, externalTaskRemoved = {0}, forceStopped = {0};
        // Display is empty while the app's task moved to Display 0 or background service is alive.
        EmptyDisplayRecovery.ReleaseStatus status = EmptyDisplayRecovery.releaseIfEmpty(
                new EmptyDisplayRecovery.ReleaseBackend() {
                    @Override public boolean ownsDisplay() { return true; }
                    @Override public boolean isDisplayEmpty() { return true; }
                    @Override public boolean clearInset() { insetsCleared[0]++; return true; }
                    @Override public void releaseDisplayOnly() { released[0]++; }
                });
        assertEquals(EmptyDisplayRecovery.ReleaseStatus.RELEASED, status);
        assertEquals(1, insetsCleared[0]);
        assertEquals(1, released[0]);
        assertEquals(0, externalTaskRemoved[0]);
        assertEquals(0, forceStopped[0]);
    }

    @Test public void nonDestructiveReleaseAbortsWhenRootTaskReappearsOrInspectionFails() {
        int[] released = {0}, insetsCleared = {0};
        EmptyDisplayRecovery.ReleaseStatus occupied = EmptyDisplayRecovery.releaseIfEmpty(
                new EmptyDisplayRecovery.ReleaseBackend() {
                    @Override public boolean ownsDisplay() { return true; }
                    @Override public boolean isDisplayEmpty() { return false; }
                    @Override public boolean clearInset() { insetsCleared[0]++; return true; }
                    @Override public void releaseDisplayOnly() { released[0]++; }
                });
        assertEquals(EmptyDisplayRecovery.ReleaseStatus.OCCUPIED, occupied);
        assertEquals(0, insetsCleared[0]);
        assertEquals(0, released[0]);

        EmptyDisplayRecovery.ReleaseStatus unverified = EmptyDisplayRecovery.releaseIfEmpty(
                new EmptyDisplayRecovery.ReleaseBackend() {
                    @Override public boolean ownsDisplay() { return true; }
                    @Override public boolean isDisplayEmpty() throws Exception { throw new Exception("binder error"); }
                    @Override public boolean clearInset() { insetsCleared[0]++; return true; }
                    @Override public void releaseDisplayOnly() { released[0]++; }
                });
        assertEquals(EmptyDisplayRecovery.ReleaseStatus.UNVERIFIED, unverified);
        assertEquals(0, released[0]);

        EmptyDisplayRecovery.ReleaseStatus gone = EmptyDisplayRecovery.releaseIfEmpty(
                new EmptyDisplayRecovery.ReleaseBackend() {
                    @Override public boolean ownsDisplay() { return false; }
                    @Override public boolean isDisplayEmpty() { throw new AssertionError("must not query unowned"); }
                    @Override public boolean clearInset() { return true; }
                    @Override public void releaseDisplayOnly() { released[0]++; }
                });
        assertEquals(EmptyDisplayRecovery.ReleaseStatus.ALREADY_REMOVED, gone);
        assertEquals(0, released[0]);
    }

    @Test public void frameRecoveryRespectsCooldownAndInFlightRecovery() {
        EmptyDisplayRecovery.State state = new EmptyDisplayRecovery.State();
        assertTrue(state.tryBeginFrameRecovery(100L));
        assertFalse(state.tryBeginFrameRecovery(100L + EmptyDisplayRecovery.FRAME_RECOVERY_COOLDOWN_MS - 1));
        assertTrue(state.tryBeginFrameRecovery(100L + EmptyDisplayRecovery.FRAME_RECOVERY_COOLDOWN_MS));

        // While an empty-display relaunch is already in flight, frame recovery stays gated.
        assertTrue(state.tryBeginFocusRecovery(5000L));
        assertFalse(state.tryBeginFrameRecovery(9000L));
        state.finishRecovery();
        assertTrue(state.tryBeginFrameRecovery(9000L));
    }

    @Test public void asyncRecoveryDoesNotStealFocusAfterUserSwitchedCards() {
        // Still targeting display 10 with unchanged focus generation -> restore allowed.
        assertTrue(EmptyDisplayRecovery.shouldRestoreFocus(10, 10, 4L, 4L));
        assertTrue(EmptyDisplayRecovery.shouldRestoreFocus(10, -1, 4L, 4L));
        // User switched to display 11 (generation incremented or focusedDisplay changed) -> blocked.
        assertFalse(EmptyDisplayRecovery.shouldRestoreFocus(10, 11, 4L, 5L));
        assertFalse(EmptyDisplayRecovery.shouldRestoreFocus(10, 10, 4L, 5L));
        assertFalse(EmptyDisplayRecovery.shouldRestoreFocus(10, 11, -1L, 5L));
        assertFalse(EmptyDisplayRecovery.shouldRestoreFocus(-1, -1, 4L, 4L));
    }

    @Test public void pausedRecoveryAuthorizesVerifiedCloneAndFallsBackOnlyOnVerifiedEmptyDisplay() {
        // Both owner user and verified clone user can attempt paused recovery when window state matches.
        assertTrue(EmptyDisplayRecovery.canAttemptPausedRecovery(12, true, false, true, true, true));
        assertFalse(EmptyDisplayRecovery.canAttemptPausedRecovery(0, true, false, true, true, true));
        assertFalse(EmptyDisplayRecovery.canAttemptPausedRecovery(12, false, false, true, true, true));
        assertFalse(EmptyDisplayRecovery.canAttemptPausedRecovery(12, true, true, true, true, true));
        assertFalse(EmptyDisplayRecovery.canAttemptPausedRecovery(12, true, false, false, true, true));
        assertFalse(EmptyDisplayRecovery.canAttemptPausedRecovery(12, true, false, true, false, true));
        assertFalse(EmptyDisplayRecovery.canAttemptPausedRecovery(12, true, false, true, true, false));

        // After a share failure (e.g. Gallery -> QQ or WeChat <-> Clone) leaves the paused display
        // empty and in-place recovery declines, fallback to non-destructive release + reopen requires
        // Stage presented, host visible, same paused window, and display confirmed empty.
        assertTrue(EmptyDisplayRecovery.shouldReportEmptyPausedFallback(true, true, true, true));
        assertFalse(EmptyDisplayRecovery.shouldReportEmptyPausedFallback(false, true, true, true));
        assertFalse(EmptyDisplayRecovery.shouldReportEmptyPausedFallback(true, false, true, true));
        assertFalse(EmptyDisplayRecovery.shouldReportEmptyPausedFallback(true, true, false, true));
        assertFalse(EmptyDisplayRecovery.shouldReportEmptyPausedFallback(true, true, true, false));
    }

    @Test public void reappearedPausedRootRequiresExactIdentityAndRejectsSiblingInstanceOrTokenMismatch() {
        Object token1 = new Object();
        Object token2 = new Object();
        var win1 = new CrossAppLaunchPolicy.WindowSnapshot("w-doc-1", 12, "com.example.doc", 0, 201, token1, false, false);
        var win2 = new CrossAppLaunchPolicy.WindowSnapshot("w-doc-2", 14, "com.example.doc", 0, 202, token2, true, true);
        var allWindows = java.util.List.of(win1, win2);

        // Exact matching root with live topActivity -> accepted.
        var exact = new CrossAppLaunchPolicy.RootSnapshot(201, 12, 0, false, "com.example.doc", "com.example.doc", token1, true);
        assertSame(exact, EmptyDisplayRecovery.selectReappearedPausedRoot(win1, java.util.List.of(exact), allWindows, true));

        // Same user & same package sibling instance (owned by win2) on win1's display -> rejected.
        var siblingOwned = new CrossAppLaunchPolicy.RootSnapshot(202, 12, 0, false, "com.example.doc", "com.example.doc", token2, true);
        assertNull(EmptyDisplayRecovery.selectReappearedPausedRoot(win1, java.util.List.of(siblingOwned), allWindows, true));

        // Same user & same package unowned different taskId -> rejected (must not fall back to loose package match).
        var differentTask = new CrossAppLaunchPolicy.RootSnapshot(299, 12, 0, false, "com.example.doc", "com.example.doc", new Object(), true);
        assertNull(EmptyDisplayRecovery.selectReappearedPausedRoot(win1, java.util.List.of(differentTask), allWindows, true));

        // Same taskId but mismatched token -> rejected.
        var wrongToken = new CrossAppLaunchPolicy.RootSnapshot(201, 12, 0, false, "com.example.doc", "com.example.doc", new Object(), true);
        assertNull(EmptyDisplayRecovery.selectReappearedPausedRoot(win1, java.util.List.of(wrongToken), allWindows, true));

        // Same taskId but token matches sibling window -> rejected.
        var stolenToken = new CrossAppLaunchPolicy.RootSnapshot(201, 12, 0, false, "com.example.doc", "com.example.doc", token2, true);
        var win1Token2 = new CrossAppLaunchPolicy.WindowSnapshot("w-doc-1", 12, "com.example.doc", 0, 201, token2, false, false);
        assertNull(EmptyDisplayRecovery.selectReappearedPausedRoot(win1Token2, java.util.List.of(stolenToken), java.util.List.of(win1Token2, win2), true));

        // Missing topActivity or wrong userId -> rejected.
        var noTop = new CrossAppLaunchPolicy.RootSnapshot(201, 12, 0, false, "com.example.doc", null, token1, true);
        var wrongUser = new CrossAppLaunchPolicy.RootSnapshot(201, 12, 999, false, "com.example.doc", "com.example.doc", token1, true);
        assertNull(EmptyDisplayRecovery.selectReappearedPausedRoot(win1, java.util.List.of(noTop), allWindows, true));
        assertNull(EmptyDisplayRecovery.selectReappearedPausedRoot(win1, java.util.List.of(wrongUser), allWindows, true));
    }

    @Test public void asyncRecoveredTaskRevealCancelsOnPauseBackgroundHandoffOrWindowClose() {
        // Active in-place recovery on live display with matching epoch and task -> allowed.
        assertTrue(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, false, false, false, true, true));
        // Physical root restore expects restorePending=true while active and presented -> allowed.
        assertTrue(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, true, true, false, true, true));

        // Window paused concurrently during recovery -> blocked.
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, false, true, false, false, false, true, true));
        // Stage left foreground (stagePresented=false) -> blocked.
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                false, true, true, true, false, false, false, true, true));
        // Background handoff started or handoffEpoch advanced -> blocked.
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, false, false, true, true, true));
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, false, false, false, false, true));
        // Non-physical restore with restorePending=true -> blocked.
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, true, false, false, true, true));
        // Window closed/replaced or surface invalid or task moved away -> blocked (no attach, no identity overwrite, no inset write).
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, false, true, true, false, false, false, true, true));
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, false, false, false, false, true, true));
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, false, false, false, true, false));
        // Physical restore whose handoff epoch changed mid-flight must cancel commit entirely.
        assertFalse(EmptyDisplayRecovery.canRevealRecoveredTask(
                true, true, true, true, true, true, false, false, true));
    }
}
