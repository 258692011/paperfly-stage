package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class LiveStageCleanupTest {
    private static final class FakeEngine implements LiveStageCleanup.CloseBackend {
        final LinkedHashSet<Integer> windows = new LinkedHashSet<>();
        final Map<Integer, String> windowIdsByDisplay = new LinkedHashMap<>();
        final Set<Integer> insetFails = new HashSet<>();
        final Map<Integer, RuntimeException> removeThrowsAfterDrop = new HashMap<>();
        final Map<Integer, Throwable> removeThrowsBeforeDrop = new HashMap<>();
        final List<Integer> releasedDisplays = new ArrayList<>();
        final List<Integer> forceRemovedDisplays = new ArrayList<>();
        final List<Boolean> prepareHandoffForces = new ArrayList<>();
        final List<Boolean> removeForces = new ArrayList<>();
        final List<String> openedWindowIds = new ArrayList<>();
        final List<String> reboundWindowIds = new ArrayList<>();
        final List<Integer> focusedDisplays = new ArrayList<>();
        final List<Integer> touchedDisplays = new ArrayList<>();
        int nextDisplayId = 30;
        boolean throwOnPrepareHandoff;
        boolean pipBlocked;
        boolean throwLinkageOnPrepareHandoff;
        boolean leaveWindowDespiteOkMessage;
        int host = 42;
        int focusedDisplay = 10;
        boolean resetAllCalled;
        boolean clearAllCalled;
        int partialCloseCalls;
        Boolean partialCloseHadRemaining;
        int releaseFailureLogs;
        int unexpectedForceLogs;

        FakeEngine(Integer... displayIds) {
            for (Integer id : displayIds) {
                windows.add(id);
                windowIdsByDisplay.put(id, "win-" + id);
            }
        }

        void registerWindow(int displayId, String windowId) {
            windows.add(displayId);
            windowIdsByDisplay.put(displayId, windowId);
        }

        int openWindow(String windowId) {
            if (windowIdsByDisplay.containsValue(windowId)) {
                throw new IllegalArgumentException("窗口已在工作台中");
            }
            int displayId = nextDisplayId++;
            windows.add(displayId);
            windowIdsByDisplay.put(displayId, windowId);
            openedWindowIds.add(windowId);
            return displayId;
        }

        int rebindWindow(String windowId) {
            for (Map.Entry<Integer, String> entry : windowIdsByDisplay.entrySet()) {
                if (windowId.equals(entry.getValue()) && windows.contains(entry.getKey())) {
                    reboundWindowIds.add(windowId);
                    return entry.getKey();
                }
            }
            throw new IllegalStateException("应用窗口已移出");
        }

        String closeSingleWindow(int displayId) {
            if (!windows.contains(displayId)) return LiveStageCleanup.WINDOW_REMOVED;
            if (insetFails.contains(displayId)) return LiveStageCleanup.INSET_CLEAR_FAILED;
            windows.remove(displayId);
            windowIdsByDisplay.remove(displayId);
            releasedDisplays.add(displayId);
            return LiveStageCleanup.WINDOW_CLOSED;
        }

        Map<String, Integer> liveWindowsSnapshot() {
            Map<String, Integer> snapshot = new LinkedHashMap<>();
            for (int id : windows) {
                String windowId = windowIdsByDisplay.get(id);
                if (windowId != null) snapshot.put(windowId, id);
            }
            return snapshot;
        }

        @Override public void cancelAppLockWatch() {}
        @Override public void restorePausedBeforeHandoff() {}
        @Override public void prepareHandoff(boolean force) {
            prepareHandoffForces.add(force);
            if (pipBlocked) throw new LiveTaskHandoff.PinnedTaskBlocked(null);
            if (throwLinkageOnPrepareHandoff) throw new NoSuchMethodError("legacy api missing");
            if (throwOnPrepareHandoff && !force) throw new IllegalStateException("无法安全交还应用任务，请重试");
        }
        @Override public List<Integer> snapshotDisplayIds() { return new ArrayList<>(windows); }
        @Override public String removeDisplay(int displayId, boolean force) {
            removeForces.add(force);
            if (force) {
                forceRemoveDisplay(displayId);
                return LiveStageCleanup.WINDOW_RETURNED;
            }
            Throwable beforeError = removeThrowsBeforeDrop.get(displayId);
            if (beforeError instanceof RuntimeException) throw (RuntimeException) beforeError;
            if (beforeError instanceof LinkageError) throw (LinkageError) beforeError;
            boolean insetCleared = !insetFails.contains(displayId);
            if (LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(insetCleared, true)) {
                return LiveStageCleanup.INSET_CLEAR_FAILED;
            }
            if (!leaveWindowDespiteOkMessage) {
                windows.remove(displayId);
                windowIdsByDisplay.remove(displayId);
            }
            RuntimeException afterError = removeThrowsAfterDrop.get(displayId);
            if (afterError != null) throw afterError;
            releasedDisplays.add(displayId);
            return LiveStageCleanup.WINDOW_RETURNED;
        }
        @Override public void forceRemoveDisplay(int displayId) {
            forceRemovedDisplays.add(displayId);
            windows.remove(displayId);
            windowIdsByDisplay.remove(displayId);
            releasedDisplays.add(displayId);
        }
        @Override public boolean containsDisplay(int displayId) { return windows.contains(displayId); }
        @Override public boolean hasWindows() { return !windows.isEmpty(); }
        @Override public void finishHandoff() {}
        @Override public void resetPartialClose(boolean hasRemainingWindows) {
            partialCloseCalls++;
            partialCloseHadRemaining = hasRemainingWindows;
            focusedDisplay = -1;
            if (!hasRemainingWindows) host = -1;
        }
        @Override public void resetAllState() {
            resetAllCalled = true;
            host = -1;
            focusedDisplay = -1;
        }
        @Override public void clearAllWindowsAndResetState() {
            clearAllCalled = true;
            windows.clear();
            windowIdsByDisplay.clear();
            resetAllState();
        }
        @Override public void logReleaseFailure(int displayId, Throwable error) { releaseFailureLogs++; }
        @Override public void logUnexpectedForceFailure(Throwable error) { unexpectedForceLogs++; }
        @Override public void logFinalCleanupFailure(int displayId, Throwable error) {}
    }

    private static final class FakeServiceSession implements LiveStageCleanup.SessionBackend {
        final int sdkInt;
        final FakeEngine engine;
        Object activeSession;
        final List<Boolean> closeForces = new ArrayList<>();
        int stageEngineCleanups;
        int detachCalls;
        int warningLogs;
        boolean ownershipQueryUnavailable;

        FakeServiceSession(int sdkInt, FakeEngine engine, Object activeSession) {
            this.sdkInt = sdkInt;
            this.engine = engine;
            this.activeSession = activeSession;
        }

        @Override public boolean hasActiveSession() { return activeSession != null; }
        @Override public boolean hasWindows() { return engine.hasWindows(); }
        @Override public String closeLiveEngine(boolean force) {
            closeForces.add(force);
            try {
                return LiveStageCleanup.closeStage(sdkInt, force, engine);
            } catch (LiveTaskHandoff.PinnedTaskBlocked blocked) {
                return blocked.getMessage();
            }
        }
        @Override public void cleanupStageEngine() { stageEngineCleanups++; }
        @Override public void detachSession() {
            detachCalls++;
            activeSession = null;
        }
        @Override public void logCleanupWarning(String detail, Throwable error) { warningLogs++; }

        void simulateAttachSession(Object newToken) {
            if (newToken.equals(activeSession)) return;
            LiveStageCleanup.prepareSessionSwitch(this);
            activeSession = newToken;
        }

        LiveStageCleanup.SessionOwnership queryOwnership(Object token) {
            if (ownershipQueryUnavailable) return LiveStageCleanup.SessionOwnership.unverified();
            if (token == null || !token.equals(activeSession)) {
                return LiveStageCleanup.SessionOwnership.sessionEnded();
            }
            return LiveStageCleanup.SessionOwnership.verifiedActive(engine.liveWindowsSnapshot());
        }
    }

    private static final class FakeClientWindow {
        final String windowId;
        int displayId;
        int pendingCloseDisplayId = -1;
        boolean primary;
        boolean ready;
        boolean requested;
        boolean failed;
        boolean hasPendingLoad;
        boolean hasSurface = true;
        boolean available = true;
        boolean budgetReserved;
        boolean enqueuedAutoLoad;
        boolean enqueuedRebind;
        final CanvasCommitQueue commits = new CanvasCommitQueue();
        boolean inputBlocked, pendingLayout, replanResize;

        FakeClientWindow(String windowId, int displayId, boolean primary, boolean ready) {
            this.windowId = windowId;
            this.displayId = displayId;
            this.primary = primary;
            this.ready = ready;
            this.requested = displayId >= 0;
            this.budgetReserved = displayId >= 0;
        }

        LiveStageCleanup.ClientWindowState snapshot() {
            return new LiveStageCleanup.ClientWindowState(
                    windowId, displayId, pendingCloseDisplayId, ready, requested, failed,
                    hasPendingLoad, hasSurface, available, false);
        }
    }

    private static final class FakeStageClient {
        final FakeServiceSession service;
        final Object sessionToken;
        final List<FakeClientWindow> windows = new ArrayList<>();
        List<String> currentDraft;
        final Map<String, List<String>> savedSets = new LinkedHashMap<>();
        boolean railKeepActive;

        FakeStageClient(FakeServiceSession service, Object sessionToken, List<String> draftIds) {
            this.service = service;
            this.sessionToken = sessionToken;
            this.currentDraft = new ArrayList<>(draftIds);
        }

        boolean shouldAutoLoad(FakeClientWindow w) {
            return RailLazyLoadPolicy.shouldAutoLoad(
                    w.primary, w.requested || w.displayId >= 0, false, false, false, false, railKeepActive);
        }

        boolean attemptCloseAndRecover(List<String> nextDefinition) {
            String closeResult = null;
            try {
                closeResult = LiveStageCleanup.closeSession(service);
            } catch (RuntimeException ignored) {
                closeResult = null;
            }
            boolean completed = PlatformCapabilities.isLegacyCloseComplete(closeResult, false);
            if (completed) {
                if (nextDefinition != null) currentDraft = new ArrayList<>(nextDefinition);
                windows.clear();
                return true;
            }
            LiveStageCleanup.SessionOwnership ownership = service.queryOwnership(sessionToken);
            recover(ownership);
            resumeFocusAndInput();
            return false;
        }

        void recover(LiveStageCleanup.SessionOwnership ownership) {
            for (FakeClientWindow w : windows) {
                LiveStageCleanup.WindowRecovery recovery = LiveStageCleanup.planWindowRecovery(w.snapshot(), ownership);
                switch (recovery.action) {
                    case IGNORE:
                        break;
                    case KEEP_READY:
                        boolean interrupted = w.commits.cancelForRecovery(false, w.inputBlocked);
                        w.replanResize = recovery.needsCanvasReplan(interrupted, w.pendingLayout);
                        if (interrupted) w.inputBlocked = false;
                        w.hasPendingLoad = false;
                        w.pendingCloseDisplayId = -1;
                        break;
                    case KEEP_EXISTING_UNREADY:
                        w.displayId = recovery.serverDisplayId;
                        w.pendingCloseDisplayId = -1;
                        w.requested = true;
                        w.ready = false;
                        w.hasPendingLoad = false;
                        if (!w.failed && shouldAutoLoad(w)) {
                            w.enqueuedRebind = true;
                            w.hasPendingLoad = true;
                        }
                        break;
                    case RESET_RELEASED:
                        resetClientWindow(w, -1, false);
                        if (w.available && shouldAutoLoad(w)) {
                            w.enqueuedAutoLoad = true;
                            w.hasPendingLoad = true;
                        }
                        break;
                    case RESET_SESSION_ENDED:
                        resetClientWindow(w, -1, true);
                        break;
                    case MARK_UNVERIFIED_RETRY:
                        resetClientWindow(w, recovery.pendingCloseDisplayId, true);
                        break;
                    case KEEP_UNOPENED:
                        w.hasPendingLoad = false;
                        if (!w.failed && LiveStageCleanup.shouldAutoLoadUnopened(ownership) && shouldAutoLoad(w)) {
                            w.enqueuedAutoLoad = true;
                            w.hasPendingLoad = true;
                        }
                        break;
                }
            }
        }

        private void resetClientWindow(FakeClientWindow w, int pendingCloseDisplayId, boolean failed) {
            w.displayId = -1;
            w.pendingCloseDisplayId = pendingCloseDisplayId;
            w.ready = false;
            w.requested = false;
            w.failed = failed;
            w.hasPendingLoad = false;
            w.budgetReserved = false;
            w.enqueuedAutoLoad = false;
            w.enqueuedRebind = false;
        }

        void resumeFocusAndInput() {
            FakeClientWindow primary = null;
            for (FakeClientWindow w : windows) {
                if (w.primary) {
                    primary = w;
                    break;
                }
            }
            if (primary != null && primary.ready && primary.displayId > 0) {
                service.engine.focusedDisplays.add(primary.displayId);
            } else {
                service.engine.focusedDisplays.add(0);
            }
        }

        boolean forwardTouch(FakeClientWindow w) {
            if (!w.ready || w.displayId < 0 || w.inputBlocked) return false;
            service.engine.touchedDisplays.add(w.displayId);
            return true;
        }

        void runPendingLoads() {
            for (FakeClientWindow w : windows) {
                if (!w.hasPendingLoad) continue;
                w.hasPendingLoad = false;
                if (w.requested) {
                    int displayId = service.engine.rebindWindow(w.windowId);
                    w.displayId = displayId;
                    w.ready = true;
                    w.failed = false;
                    w.pendingCloseDisplayId = -1;
                } else {
                    service.simulateAttachSession(sessionToken);
                    int displayId = service.engine.openWindow(w.windowId);
                    w.displayId = displayId;
                    w.requested = true;
                    w.ready = true;
                    w.failed = false;
                    w.budgetReserved = true;
                    w.pendingCloseDisplayId = -1;
                }
            }
        }

        boolean tapToRetry(FakeClientWindow w) {
            int displayToClose = w.displayId >= 0 ? w.displayId : w.pendingCloseDisplayId;
            if (w.failed && displayToClose >= 0) {
                String result = service.engine.closeSingleWindow(displayToClose);
                if (!LiveStageCleanup.isSingleWindowClosedForRetry(result)) {
                    return false;
                }
                if (w.displayId == displayToClose) w.displayId = -1;
                if (w.pendingCloseDisplayId == displayToClose) w.pendingCloseDisplayId = -1;
                w.requested = false;
                w.budgetReserved = false;
            }
            w.failed = false;
            w.hasPendingLoad = true;
            runPendingLoads();
            return w.ready;
        }
    }

    @Test public void android14TerminalCleanupNeverForceReleasesDisplayWhenInsetRemovalFails() {
        FakeEngine engine = new FakeEngine(10, 20);
        engine.insetFails.add(20);
        FakeServiceSession service = new FakeServiceSession(34, engine, "session-1");

        LiveStageCleanup.cleanupTerminal(34, service);

        assertEquals(List.of(false), service.closeForces);
        assertEquals(List.of(10), engine.releasedDisplays);
        assertTrue("WeChat display with uncleared inset must not be force-removed", engine.forceRemovedDisplays.isEmpty());
        assertFalse("Android 14+ must never blindly clear windows map", engine.clearAllCalled);
        assertTrue("Residual inset-protected display must stay tracked", engine.windows.contains(20));
        assertEquals(42, engine.host);
        assertEquals(1, service.warningLogs);
        assertEquals(1, service.stageEngineCleanups);
        assertNull("Dead session token is detached on terminal cleanup", service.activeSession);
    }

    @Test public void android14PlusRejectsForceCloseEvenIfRequestedDirectly() {
        for (int sdk : new int[]{30, 34, 36, 37}) {
            FakeEngine engine = new FakeEngine(20);
            engine.insetFails.add(20);

            String result = LiveStageCleanup.closeStage(sdk, true, engine);

            assertEquals("sdk=" + sdk, LiveStageCleanup.INSET_CLEAR_FAILED, result);
            assertTrue("sdk=" + sdk, engine.releasedDisplays.isEmpty());
            assertTrue("sdk=" + sdk, engine.forceRemovedDisplays.isEmpty());
            assertFalse("sdk=" + sdk, engine.clearAllCalled);
            assertTrue("sdk=" + sdk, engine.windows.contains(20));
            assertEquals("sdk=" + sdk, 42, engine.host);
        }
    }

    @Test public void sessionSwitchNeverForcesAndBlocksHandingResidualWindowsToNewSession() {
        FakeEngine engine = new FakeEngine(10, 20);
        engine.insetFails.add(20);
        FakeServiceSession service = new FakeServiceSession(36, engine, "session-1");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.simulateAttachSession("session-2"));

        assertEquals(LiveStageCleanup.INSET_CLEAR_FAILED, failure.getMessage());
        assertEquals(List.of(false), service.closeForces);
        assertTrue("Display 20 must remain unreleased", !engine.releasedDisplays.contains(20));
        assertTrue("Residual window must remain tracked", engine.windows.contains(20));
        assertEquals("Old session must stay intact on failed switch", "session-1", service.activeSession);
        assertEquals(0, service.detachCalls);
    }

    @Test public void newSessionAfterFailedTerminalCleanupCannotInheritResidualWindowsUntilCleared() {
        FakeEngine engine = new FakeEngine(20);
        engine.insetFails.add(20);
        FakeServiceSession service = new FakeServiceSession(35, engine, "dead-session");

        // App process dies -> terminal cleanup detaches dead session but keeps protected display 20.
        LiveStageCleanup.cleanupTerminal(35, service);
        assertNull(service.activeSession);
        assertTrue(engine.windows.contains(20));
        assertTrue(engine.releasedDisplays.isEmpty());

        // New session attempts to attach while inset clear still fails -> rejected, no inheritance.
        IllegalStateException rejected = assertThrows(IllegalStateException.class,
                () -> service.simulateAttachSession("new-session"));
        assertEquals(LiveStageCleanup.INSET_CLEAR_FAILED, rejected.getMessage());
        assertNull("New session must not attach while residual windows exist", service.activeSession);
        assertTrue(engine.windows.contains(20));
        assertTrue(engine.releasedDisplays.isEmpty());

        // Later retry succeeds in clearing inset -> display releases cleanly and new session attaches.
        engine.insetFails.clear();
        service.simulateAttachSession("new-session");
        assertEquals("new-session", service.activeSession);
        assertTrue(engine.windows.isEmpty());
        assertEquals(List.of(20), engine.releasedDisplays);
        assertEquals(-1, engine.host);
    }

    @Test public void ordinaryCloseDoesNotReportSuccessWhenInsetOrRemoveFails() {
        // Case 1: inset removal aborts display release.
        FakeEngine insetEngine = new FakeEngine(10, 20);
        insetEngine.insetFails.add(20);
        FakeServiceSession insetService = new FakeServiceSession(34, insetEngine, "session-1");
        String insetResult = LiveStageCleanup.closeSession(insetService);
        assertEquals(LiveStageCleanup.INSET_CLEAR_FAILED, insetResult);
        assertFalse(PlatformCapabilities.isLegacyCloseComplete(insetResult, false));
        assertEquals("session-1", insetService.activeSession);
        assertTrue(insetEngine.windows.contains(20));
        assertEquals(42, insetEngine.host);
        assertEquals(Boolean.TRUE, insetEngine.partialCloseHadRemaining);

        // Case 2: remove throws RuntimeException after dropping window from map.
        FakeEngine afterDropEngine = new FakeEngine(10);
        afterDropEngine.removeThrowsAfterDrop.put(10, new IllegalStateException("display release failed"));
        FakeServiceSession afterDropService = new FakeServiceSession(34, afterDropEngine, "session-1");
        String afterDropResult = LiveStageCleanup.closeSession(afterDropService);
        assertEquals(LiveStageCleanup.RELEASE_FAILED, afterDropResult);
        assertFalse(PlatformCapabilities.isLegacyCloseComplete(afterDropResult, false));
        assertEquals("session-1", afterDropService.activeSession);
        assertEquals(1, afterDropEngine.releaseFailureLogs);
        assertEquals(Boolean.FALSE, afterDropEngine.partialCloseHadRemaining);
        assertEquals(-1, afterDropEngine.host);

        // Case 3: remove throws LinkageError before dropping window from map.
        FakeEngine linkageEngine = new FakeEngine(10);
        linkageEngine.removeThrowsBeforeDrop.put(10, new NoSuchMethodError("missing method"));
        FakeServiceSession linkageService = new FakeServiceSession(34, linkageEngine, "session-1");
        String linkageResult = LiveStageCleanup.closeSession(linkageService);
        assertEquals(LiveStageCleanup.RELEASE_FAILED, linkageResult);
        assertEquals("session-1", linkageService.activeSession);
        assertTrue(linkageEngine.windows.contains(10));
        assertEquals(42, linkageEngine.host);

        // Case 4: remove returned OK string but failed to remove window from map.
        FakeEngine stuckEngine = new FakeEngine(10);
        stuckEngine.leaveWindowDespiteOkMessage = true;
        FakeServiceSession stuckService = new FakeServiceSession(34, stuckEngine, "session-1");
        String stuckResult = LiveStageCleanup.closeSession(stuckService);
        assertEquals(LiveStageCleanup.RELEASE_FAILED, stuckResult);
        assertEquals("session-1", stuckService.activeSession);
        assertTrue(stuckEngine.windows.contains(10));
    }

    @Test public void android10TerminalCleanupPreservesForcedReleaseAndFinalCleanup() {
        FakeEngine engine = new FakeEngine(10, 20);
        engine.throwLinkageOnPrepareHandoff = true;
        FakeServiceSession service = new FakeServiceSession(29, engine, "api29-session");

        LiveStageCleanup.cleanupTerminal(29, service);

        assertEquals(List.of(true), service.closeForces);
        assertEquals(List.of(true), engine.prepareHandoffForces);
        assertEquals(List.of(10, 20), engine.forceRemovedDisplays);
        assertEquals(List.of(10, 20), engine.releasedDisplays);
        assertTrue(engine.clearAllCalled);
        assertTrue(engine.windows.isEmpty());
        assertEquals(-1, engine.host);
        assertEquals(1, engine.unexpectedForceLogs);
        assertEquals(1, service.stageEngineCleanups);
        assertNull(service.activeSession);
    }

    @Test public void android10SessionSwitchUsesSafeCloseInsteadOfForcedCleanup() {
        FakeEngine engine = new FakeEngine(10);
        engine.throwOnPrepareHandoff = true;
        FakeServiceSession service = new FakeServiceSession(29, engine, "api29-session-1");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.simulateAttachSession("api29-session-2"));

        assertEquals("无法安全交还应用任务，请重试", failure.getMessage());
        assertEquals(List.of(false), service.closeForces);
        assertEquals(List.of(false), engine.prepareHandoffForces);
        assertTrue(engine.forceRemovedDisplays.isEmpty());
        assertFalse(engine.clearAllCalled);
        assertTrue(engine.windows.contains(10));
        assertEquals("api29-session-1", service.activeSession);
    }

    @Test public void pinnedTaskFailureKeepsDisplaysAndSessionUntilSuccessfulRetry() {
        FakeEngine engine = new FakeEngine(10, 20);
        FakeServiceSession service = new FakeServiceSession(36, engine, "current");
        engine.pipBlocked = true;
        assertEquals(LiveStageCleanup.PINNED_TASK_BLOCKED, LiveStageCleanup.closeSession(service));
        assertFalse(PlatformCapabilities.isLegacyCloseComplete(LiveStageCleanup.PINNED_TASK_BLOCKED, false));
        assertEquals("current", service.activeSession);
        assertTrue(engine.releasedDisplays.isEmpty());
        assertTrue(engine.forceRemovedDisplays.isEmpty());
        engine.pipBlocked = false;
        assertEquals(LiveStageCleanup.STAGE_CLOSED, LiveStageCleanup.closeSession(service));
        assertNull(service.activeSession);
        assertEquals(List.of(10, 20), engine.releasedDisplays);
    }

    @Test public void blockedReturnHomeKeepsClientWindowsAndFocusUntilRetry() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(10, "win-a");
        engine.registerWindow(20, "win-b");
        FakeServiceSession service = new FakeServiceSession(36, engine, "current");
        FakeStageClient client = new FakeStageClient(service, "current", List.of("win-a", "win-b"));
        FakeClientWindow a = new FakeClientWindow("win-a", 10, true, true);
        FakeClientWindow b = new FakeClientWindow("win-b", 20, false, true);
        client.windows.add(a);
        client.windows.add(b);
        engine.pipBlocked = true;
        assertFalse(client.attemptCloseAndRecover(null));
        assertEquals("current", service.activeSession);
        assertEquals(List.of(a, b), client.windows);
        assertTrue(a.ready && b.ready);
        assertEquals(10, a.displayId);
        assertEquals(20, b.displayId);
        assertTrue(engine.openedWindowIds.isEmpty());
        assertEquals(List.of(10), engine.focusedDisplays);
        assertEquals(List.of("win-a", "win-b"), client.currentDraft);
        engine.pipBlocked = false;
        assertTrue(client.attemptCloseAndRecover(null));
        assertTrue(client.windows.isEmpty());
        assertEquals(List.of(10, 20), engine.releasedDisplays);
        assertEquals(1, service.detachCalls);
    }

    @Test public void cleanCloseCompletesAndDetachesSession() {
        FakeEngine engine = new FakeEngine(10, 20);
        FakeServiceSession service = new FakeServiceSession(36, engine, "session-1");

        String result = LiveStageCleanup.closeSession(service);

        assertEquals(LiveStageCleanup.STAGE_CLOSED, result);
        assertTrue(PlatformCapabilities.isLegacyCloseComplete(result, false));
        assertTrue(engine.windows.isEmpty());
        assertEquals(List.of(10, 20), engine.releasedDisplays);
        assertTrue(engine.resetAllCalled);
        assertEquals(-1, engine.host);
        assertNull(service.activeSession);
        assertEquals(1, service.detachCalls);
    }

    @Test public void partialCloseResetsReleasedPrimaryWindowKeepsSurvivingMemberAndRetriesCleanly() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(10, "win-a");
        engine.registerWindow(20, "win-b");
        engine.insetFails.add(20);
        FakeServiceSession service = new FakeServiceSession(34, engine, "session-1");
        FakeStageClient client = new FakeStageClient(service, "session-1", List.of("win-a", "win-b"));
        client.savedSets.put("work", List.of("win-a", "win-b"));
        client.savedSets.put("other", List.of("win-c"));

        FakeClientWindow winA = new FakeClientWindow("win-a", 10, true, true);
        FakeClientWindow winB = new FakeClientWindow("win-b", 20, false, true);
        client.windows.add(winA);
        client.windows.add(winB);

        // applyDefinition fails partially: display 10 (win-a) released, display 20 (win-b) kept.
        assertFalse(client.attemptCloseAndRecover(List.of("win-c")));

        // Released window must NOT stay ready or receive focus/input on released display 10.
        assertFalse(winA.ready);
        assertEquals(-1, winA.displayId);
        assertFalse(winA.budgetReserved);
        assertTrue("Primary released window is queued to safely reopen", winA.enqueuedAutoLoad);
        assertFalse(client.forwardTouch(winA));
        assertEquals(List.of(0), engine.focusedDisplays);
        assertTrue(engine.touchedDisplays.isEmpty());

        // Surviving member stays ready on display 20 and is NEVER recreated.
        assertTrue(winB.ready);
        assertEquals(20, winB.displayId);
        assertTrue(winB.budgetReserved);
        assertFalse(winB.enqueuedAutoLoad);
        assertFalse(winB.enqueuedRebind);
        assertTrue(client.forwardTouch(winB));
        assertEquals(List.of(20), engine.touchedDisplays);

        // Original draft and saved workspace sets stay untouched.
        assertEquals(List.of("win-a", "win-b"), client.currentDraft);
        assertEquals(List.of("win-a", "win-b"), client.savedSets.get("work"));
        assertEquals(List.of("win-c"), client.savedSets.get("other"));

        // Safe reopen creates a fresh display for win-a without touching win-b.
        client.runPendingLoads();
        assertTrue(winA.ready);
        assertEquals(30, winA.displayId);
        assertEquals(List.of("win-a"), engine.openedWindowIds);
        assertEquals(20, winB.displayId);

        // Once inset clear succeeds, retrying applyDefinition closes both 20 and 30 cleanly.
        engine.insetFails.clear();
        assertTrue(client.attemptCloseAndRecover(List.of("win-c")));
        assertEquals(List.of("win-c"), client.currentDraft);
        assertTrue(engine.windows.isEmpty());
        assertNull(service.activeSession);
        assertEquals(List.of(10, 20, 30), engine.releasedDisplays);
    }

    @Test public void partialCloseReleasedLazyRailWindowStaysUnloadedUntilTappedWhilePrimaryStaysLive() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(10, "win-rail");
        engine.registerWindow(20, "win-primary");
        engine.insetFails.add(20);
        FakeServiceSession service = new FakeServiceSession(35, engine, "session-1");
        FakeStageClient client = new FakeStageClient(service, "session-1", List.of("win-primary", "win-rail"));
        client.railKeepActive = false;

        FakeClientWindow primary = new FakeClientWindow("win-primary", 20, true, true);
        FakeClientWindow rail = new FakeClientWindow("win-rail", 10, false, true);
        client.windows.add(primary);
        client.windows.add(rail);

        assertFalse(client.attemptCloseAndRecover(List.of("win-other")));

        // Primary survived -> keeps ready and gets focus on display 20, never duplicated.
        assertTrue(primary.ready);
        assertEquals(20, primary.displayId);
        assertEquals(List.of(20), engine.focusedDisplays);
        assertTrue(engine.openedWindowIds.isEmpty());

        // Released lazy rail window is reset, NOT auto-opened, and cannot receive input on display 10.
        assertFalse(rail.ready);
        assertEquals(-1, rail.displayId);
        assertFalse(rail.enqueuedAutoLoad);
        assertFalse(client.forwardTouch(rail));

        // Tapping the released rail window safely opens it on a new display without recreating primary.
        assertTrue(client.tapToRetry(rail));
        assertTrue(rail.ready);
        assertEquals(30, rail.displayId);
        assertEquals(List.of("win-rail"), engine.openedWindowIds);
        assertEquals(20, primary.displayId);
    }

    @Test public void cancelledUnsentPreviewStillRelayoutsAfterFailedReturn() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(11, "clock");
        engine.insetFails.add(11);
        FakeStageClient client = new FakeStageClient(new FakeServiceSession(36, engine, "session"),
                "session", List.of("clock"));
        FakeClientWindow w = new FakeClientWindow("clock", 11, true, true);
        client.windows.add(w);
        // The unsubmitted batch rolled back its request, preview and input gate.
        w.pendingLayout = true;
        assertFalse(client.attemptCloseAndRecover(null));
        assertTrue(w.replanResize);
        assertTrue(client.forwardTouch(w));
        assertTrue(engine.openedWindowIds.isEmpty());
        w.pendingLayout = false;
        assertFalse(client.attemptCloseAndRecover(null));
        assertFalse(w.replanResize);
    }

    @Test public void failedReturnDuringResizeDropsOldFenceAndRestoresTouchOnSurvivingTask() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(11, "clock");
        engine.insetFails.add(11);
        FakeServiceSession service = new FakeServiceSession(36, engine, "session");
        FakeStageClient client = new FakeStageClient(service, "session", List.of("clock"));
        FakeClientWindow w = new FakeClientWindow("clock", 11, true, true);
        client.windows.add(w);
        w.inputBlocked = true;
        w.commits.add(CanvasSize.nativeDisplay(1628, 2560, 320), 500);
        w.commits.deferInteraction();
        assertFalse(client.forwardTouch(w));
        assertFalse(client.attemptCloseAndRecover(null));
        assertTrue(w.replanResize);
        assertFalse(w.commits.interactionDeferred());
        assertTrue(client.forwardTouch(w));
        assertEquals(List.of(11), engine.touchedDisplays);
        CanvasSize next = CanvasSize.nativeDisplay(1612, 906, 320);
        w.commits.add(next, 800);
        assertNull(w.commits.ready(600));
        assertSame(next, w.commits.ready(800));
        assertTrue(engine.openedWindowIds.isEmpty());
    }

    @Test public void fullCloseFailureKeepsAllSurvivingMembersReadyWithoutDuplicationAndRetries() {
        // Android 10 legacy return-home fails in prepareHandoff before releasing any window.
        FakeEngine api29Engine = new FakeEngine();
        api29Engine.registerWindow(10, "win-a");
        api29Engine.registerWindow(20, "win-b");
        api29Engine.throwOnPrepareHandoff = true;
        FakeServiceSession api29Service = new FakeServiceSession(29, api29Engine, "api29-session");
        FakeStageClient api29Client = new FakeStageClient(api29Service, "api29-session", List.of("win-a", "win-b"));
        FakeClientWindow a = new FakeClientWindow("win-a", 10, true, true);
        FakeClientWindow b = new FakeClientWindow("win-b", 20, false, true);
        api29Client.windows.add(a);
        api29Client.windows.add(b);

        assertFalse(api29Client.attemptCloseAndRecover(null));
        assertTrue(a.ready);
        assertEquals(10, a.displayId);
        assertTrue(b.ready);
        assertEquals(20, b.displayId);
        assertTrue(api29Engine.openedWindowIds.isEmpty());
        assertEquals(List.of(10), api29Engine.focusedDisplays);
        assertEquals(List.of("win-a", "win-b"), api29Client.currentDraft);

        // Retry after handoff issue resolves -> closes both cleanly.
        api29Engine.throwOnPrepareHandoff = false;
        assertTrue(api29Client.attemptCloseAndRecover(null));
        assertTrue(api29Engine.windows.isEmpty());
        assertNull(api29Service.activeSession);
        assertEquals(List.of(10, 20), api29Engine.releasedDisplays);

        // Android 14+ all-windows inset clear failure -> all survive untouched.
        FakeEngine api34Engine = new FakeEngine();
        api34Engine.registerWindow(11, "win-1");
        api34Engine.registerWindow(22, "win-2");
        api34Engine.insetFails.add(11);
        api34Engine.insetFails.add(22);
        FakeServiceSession api34Service = new FakeServiceSession(34, api34Engine, "api34-session");
        FakeStageClient api34Client = new FakeStageClient(api34Service, "api34-session", List.of("win-1", "win-2"));
        FakeClientWindow w1 = new FakeClientWindow("win-1", 11, true, true);
        FakeClientWindow w2 = new FakeClientWindow("win-2", 22, false, true);
        api34Client.windows.add(w1);
        api34Client.windows.add(w2);

        assertFalse(api34Client.attemptCloseAndRecover(List.of("win-next")));
        assertTrue(w1.ready);
        assertEquals(11, w1.displayId);
        assertTrue(w2.ready);
        assertEquals(22, w2.displayId);
        assertTrue(api34Engine.openedWindowIds.isEmpty());
        assertEquals(List.of("win-1", "win-2"), api34Client.currentDraft);
    }

    @Test public void failedCloseAfterAllDisplaysDroppedResetsEveryWindowAndBlocksDeadFocus() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(10, "win-a");
        engine.registerWindow(20, "win-b");
        engine.removeThrowsAfterDrop.put(10, new IllegalStateException("display release failed"));
        FakeServiceSession service = new FakeServiceSession(34, engine, "session-1");
        FakeStageClient client = new FakeStageClient(service, "session-1", List.of("win-a", "win-b"));
        FakeClientWindow winA = new FakeClientWindow("win-a", 10, true, true);
        FakeClientWindow winB = new FakeClientWindow("win-b", 20, false, true);
        client.windows.add(winA);
        client.windows.add(winB);

        assertFalse(client.attemptCloseAndRecover(List.of("win-next")));

        assertTrue(engine.windows.isEmpty());
        assertFalse(winA.ready);
        assertEquals(-1, winA.displayId);
        assertFalse(winB.ready);
        assertEquals(-1, winB.displayId);
        assertEquals(List.of(0), engine.focusedDisplays);
        assertFalse(client.forwardTouch(winA));
        assertFalse(client.forwardTouch(winB));
        assertEquals(List.of("win-a", "win-b"), client.currentDraft);

        // Primary reopens safely; lazy rail stays unloaded until tapped.
        client.runPendingLoads();
        assertTrue(winA.ready);
        assertEquals(30, winA.displayId);
        assertFalse(winB.ready);
        assertEquals(-1, winB.displayId);
    }

    @Test public void survivingMidLoadWindowRebindsExistingDisplayInsteadOfDuplicating() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(25, "win-mid");
        engine.insetFails.add(25);
        FakeServiceSession service = new FakeServiceSession(35, engine, "session-1");
        FakeStageClient client = new FakeStageClient(service, "session-1", List.of("win-mid"));

        // Client dropped LoadRequest callback while switchingDefinition=true, so displayId is still -1.
        FakeClientWindow mid = new FakeClientWindow("win-mid", -1, true, false);
        mid.requested = true;
        mid.hasPendingLoad = true;
        client.windows.add(mid);

        assertFalse(client.attemptCloseAndRecover(List.of("win-other")));

        assertFalse(mid.ready);
        assertEquals(25, mid.displayId);
        assertTrue(mid.requested);
        assertTrue(mid.enqueuedRebind);
        assertFalse(mid.enqueuedAutoLoad);

        client.runPendingLoads();
        assertTrue(mid.ready);
        assertEquals(25, mid.displayId);
        assertEquals(List.of("win-mid"), engine.reboundWindowIds);
        assertTrue("Surviving mid-load window must never call openInstance again", engine.openedWindowIds.isEmpty());
    }

    @Test public void legacyReturnHomeFailedPartialCloseOnApi29RecoversAndRetries() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(10, "win-a");
        engine.registerWindow(20, "win-b");
        engine.removeThrowsBeforeDrop.put(20, new IllegalStateException("release failed"));
        FakeServiceSession service = new FakeServiceSession(29, engine, "api29-session");
        FakeStageClient client = new FakeStageClient(service, "api29-session", List.of("win-a", "win-b"));
        FakeClientWindow winA = new FakeClientWindow("win-a", 10, true, true);
        FakeClientWindow winB = new FakeClientWindow("win-b", 20, false, true);
        client.windows.add(winA);
        client.windows.add(winB);

        assertFalse(client.attemptCloseAndRecover(null));
        assertFalse(winA.ready);
        assertEquals(-1, winA.displayId);
        assertTrue(winB.ready);
        assertEquals(20, winB.displayId);
        assertEquals(List.of(0), engine.focusedDisplays);
        assertEquals(List.of("win-a", "win-b"), client.currentDraft);

        // Primary win-a safely reopens; win-b is NOT duplicated.
        client.runPendingLoads();
        assertTrue(winA.ready);
        assertEquals(30, winA.displayId);
        assertEquals(List.of("win-a"), engine.openedWindowIds);

        // Retry returnHome once display 20 error clears -> closes both 20 and 30.
        engine.removeThrowsBeforeDrop.clear();
        assertTrue(client.attemptCloseAndRecover(null));
        assertTrue(engine.windows.isEmpty());
        assertNull(service.activeSession);
        assertEquals(List.of(10, 20, 30), engine.releasedDisplays);
    }

    @Test public void unverifiedOwnershipClearsReadyBlocksDeadInputAndRetriesSafelyWithoutDuplicating() {
        FakeEngine engine = new FakeEngine();
        engine.registerWindow(10, "win-a");
        engine.registerWindow(20, "win-b");
        engine.insetFails.add(20);
        FakeServiceSession service = new FakeServiceSession(34, engine, "session-1");
        service.ownershipQueryUnavailable = true;
        FakeStageClient client = new FakeStageClient(service, "session-1", List.of("win-a", "win-b"));
        FakeClientWindow winA = new FakeClientWindow("win-a", 10, true, true);
        FakeClientWindow winB = new FakeClientWindow("win-b", 20, false, true);
        client.windows.add(winA);
        client.windows.add(winB);

        assertFalse(client.attemptCloseAndRecover(List.of("win-other")));

        // Neither window may remain ready or hold live displayId when ownership is unverified.
        assertFalse(winA.ready);
        assertEquals(-1, winA.displayId);
        assertEquals(10, winA.pendingCloseDisplayId);
        assertTrue(winA.failed);
        assertFalse(winB.ready);
        assertEquals(-1, winB.displayId);
        assertEquals(20, winB.pendingCloseDisplayId);
        assertTrue(winB.failed);
        assertEquals(List.of(0), engine.focusedDisplays);
        assertFalse(client.forwardTouch(winA));
        assertFalse(client.forwardTouch(winB));
        assertTrue("Unverified recovery must not auto-open and risk duplicating surviving windows",
                engine.openedWindowIds.isEmpty());

        // Tap-to-retry on already-released win-a: closeSingleWindow(10) -> WINDOW_REMOVED -> safely reopens!
        assertTrue(client.tapToRetry(winA));
        assertTrue(winA.ready);
        assertEquals(30, winA.displayId);
        assertEquals(-1, winA.pendingCloseDisplayId);
        assertEquals(List.of("win-a"), engine.openedWindowIds);

        // Tap-to-retry on still-protected win-b: closeSingleWindow(20) -> INSET_CLEAR_FAILED -> no duplicate!
        assertFalse(client.tapToRetry(winB));
        assertFalse(winB.ready);
        assertEquals(20, winB.pendingCloseDisplayId);
        assertEquals(List.of("win-a"), engine.openedWindowIds);

        // Once inset clear succeeds, tap-to-retry closes 20 cleanly and reopens win-b.
        engine.insetFails.clear();
        assertTrue(client.tapToRetry(winB));
        assertTrue(winB.ready);
        assertEquals(31, winB.displayId);
        assertEquals(-1, winB.pendingCloseDisplayId);
        assertEquals(List.of("win-a", "win-b"), engine.openedWindowIds);
    }

    @Test public void sessionEndedOwnershipResetsLiveWindowsAndDisablesAutoLoadForUnopened() {
        LiveStageCleanup.SessionOwnership ended = LiveStageCleanup.SessionOwnership.fromServiceReply(
                true, false, new String[0], new int[0]);
        assertEquals(LiveStageCleanup.OwnershipStatus.SESSION_ENDED, ended.status);
        assertFalse(LiveStageCleanup.shouldAutoLoadUnopened(ended));

        LiveStageCleanup.ClientWindowState live = new LiveStageCleanup.ClientWindowState(
                "win-a", 10, -1, true, true, false, false, true, true, false);
        LiveStageCleanup.WindowRecovery liveRecovery = LiveStageCleanup.planWindowRecovery(live, ended);
        assertEquals(LiveStageCleanup.RecoveryAction.RESET_SESSION_ENDED, liveRecovery.action);
        assertEquals(-1, liveRecovery.serverDisplayId);
        assertEquals(-1, liveRecovery.pendingCloseDisplayId);

        LiveStageCleanup.ClientWindowState unopened = new LiveStageCleanup.ClientWindowState(
                "win-b", -1, -1, false, false, false, false, true, true, false);
        LiveStageCleanup.WindowRecovery unopenedRecovery = LiveStageCleanup.planWindowRecovery(unopened, ended);
        assertEquals(LiveStageCleanup.RecoveryAction.KEEP_UNOPENED, unopenedRecovery.action);
    }

    @Test public void serviceReplyParsingAndRetryCloseResultsRespectBoundaries() {
        assertEquals(LiveStageCleanup.OwnershipStatus.UNVERIFIED,
                LiveStageCleanup.SessionOwnership.fromServiceReply(false, true, new String[]{"a"}, new int[]{10}).status);
        assertEquals(LiveStageCleanup.OwnershipStatus.UNVERIFIED,
                LiveStageCleanup.SessionOwnership.fromServiceReply(true, true, null, new int[]{10}).status);
        assertEquals(LiveStageCleanup.OwnershipStatus.UNVERIFIED,
                LiveStageCleanup.SessionOwnership.fromServiceReply(true, true, new String[]{"a"}, null).status);
        assertEquals(LiveStageCleanup.OwnershipStatus.UNVERIFIED,
                LiveStageCleanup.SessionOwnership.fromServiceReply(true, true, new String[]{"a", "b"}, new int[]{10}).status);

        LiveStageCleanup.SessionOwnership valid = LiveStageCleanup.SessionOwnership.fromServiceReply(
                true, true, new String[]{"a", "b"}, new int[]{10, 20});
        assertEquals(LiveStageCleanup.OwnershipStatus.VERIFIED_ACTIVE, valid.status);
        assertEquals(Map.of("a", 10, "b", 20), valid.ownedWindowDisplays);
        assertTrue(LiveStageCleanup.shouldAutoLoadUnopened(valid));

        assertTrue(LiveStageCleanup.isSingleWindowClosedForRetry(LiveStageCleanup.WINDOW_CLOSED));
        assertTrue(LiveStageCleanup.isSingleWindowClosedForRetry(LiveStageCleanup.WINDOW_REMOVED));
        assertTrue(LiveStageCleanup.isSingleWindowClosedForRetry(LiveStageCleanup.WINDOW_RETURNED));
        assertTrue(LiveStageCleanup.isSingleWindowClosedForRetry(LiveStageCleanup.SESSION_ENDED));
        assertFalse(LiveStageCleanup.isSingleWindowClosedForRetry(LiveStageCleanup.INSET_CLEAR_FAILED));
        assertFalse(LiveStageCleanup.isSingleWindowClosedForRetry(LiveStageCleanup.RELEASE_FAILED));
        assertFalse(LiveStageCleanup.isSingleWindowClosedForRetry(null));
    }

    @Test public void hostTaskRemovedTriggersTerminalCleanupWhenVerifiedAbsent() {
        FakeEngine engine = new FakeEngine(10, 20);
        FakeServiceSession service = new FakeServiceSession(37, engine, "session-1");

        LiveStageCleanup.HostTaskCleanupOutcome outcome = LiveStageCleanup.handleHostTaskRemoved(
                "session-1", 42, 0, LiveStageCleanup.HOST_REMOVAL_RETRY_DELAYS_MS.length,
                new LiveStageCleanup.HostTaskCleanupBackend() {
                    @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                        return token.equals(service.activeSession) && engine.host == hostTaskId;
                    }
                    @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                        return LiveStageCleanup.HostTaskCheck.REMOVED;
                    }
                    @Override public void cleanupTerminalForRemovedHost() {
                        LiveStageCleanup.cleanupTerminal(service.sdkInt, service);
                    }
                });

        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.CLEANED, outcome);
        assertEquals(List.of(10, 20), engine.releasedDisplays);
        assertTrue(engine.windows.isEmpty());
        assertEquals(-1, engine.host);
        assertNull(service.activeSession);
        assertEquals(1, service.detachCalls);
    }

    @Test public void hostTaskRemovedIgnoresStaleSessionOrDifferentHostTask() {
        FakeEngine engine = new FakeEngine(10);
        FakeServiceSession service = new FakeServiceSession(37, engine, "session-2");
        final int[] presenceChecks = { 0 };
        final int[] cleanups = { 0 };
        LiveStageCleanup.HostTaskCleanupBackend backend = new LiveStageCleanup.HostTaskCleanupBackend() {
            @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                return token.equals(service.activeSession) && engine.host == hostTaskId;
            }
            @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                presenceChecks[0]++;
                return LiveStageCleanup.HostTaskCheck.REMOVED;
            }
            @Override public void cleanupTerminalForRemovedHost() {
                cleanups[0]++;
            }
        };

        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.IGNORED_STALE,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 0, 2, backend));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.IGNORED_STALE,
                LiveStageCleanup.handleHostTaskRemoved("session-2", 99, 0, 2, backend));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.IGNORED_STALE,
                LiveStageCleanup.handleHostTaskRemoved(null, 42, 0, 2, backend));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.IGNORED_STALE,
                LiveStageCleanup.handleHostTaskRemoved("session-2", -1, 0, 2, backend));

        assertEquals(0, presenceChecks[0]);
        assertEquals(0, cleanups[0]);
        assertEquals("session-2", service.activeSession);
        assertTrue(engine.windows.contains(10));
    }

    @Test public void hostTaskRemovedRetriesTransientPresenceAndFailsClosedWhenStillAlive() {
        FakeEngine engine = new FakeEngine(10);
        FakeServiceSession service = new FakeServiceSession(36, engine, "session-1");
        final LiveStageCleanup.HostTaskCheck[] checkResult = { LiveStageCleanup.HostTaskCheck.STILL_PRESENT };
        LiveStageCleanup.HostTaskCleanupBackend backend = new LiveStageCleanup.HostTaskCleanupBackend() {
            @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                return token.equals(service.activeSession) && engine.host == hostTaskId;
            }
            @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                return checkResult[0];
            }
            @Override public void cleanupTerminalForRemovedHost() {
                LiveStageCleanup.cleanupTerminal(service.sdkInt, service);
            }
        };

        // Still present on attempt 0 and 1 -> retries; still present on final attempt -> aborts safely.
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.RETRY_LATER,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 0, 2, backend));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.RETRY_LATER,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 1, 2, backend));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.ABORTED_PRESENT,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 2, 2, backend));
        assertTrue(engine.releasedDisplays.isEmpty());
        assertEquals("session-1", service.activeSession);

        // Unverifiable -> retries then fails closed without releasing displays.
        checkResult[0] = LiveStageCleanup.HostTaskCheck.UNVERIFIABLE;
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.RETRY_LATER,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 0, 1, backend));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.ABORTED_UNVERIFIABLE,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 1, 1, backend));
        assertTrue(engine.releasedDisplays.isEmpty());
        assertEquals("session-1", service.activeSession);

        // Transiently present on attempt 0, then absent on retry attempt 1 -> cleans up.
        checkResult[0] = LiveStageCleanup.HostTaskCheck.REMOVED;
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.CLEANED,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 1, 2, backend));
        assertEquals(List.of(10), engine.releasedDisplays);
        assertNull(service.activeSession);
    }

    @Test public void hostTaskRemovedPreservesAndroid14InsetProtectionAndLegacyApi29Cleanup() {
        // Android 14+: inset clear failure on one display must not force-release it.
        FakeEngine api34Engine = new FakeEngine(10, 20);
        api34Engine.insetFails.add(20);
        FakeServiceSession api34Service = new FakeServiceSession(34, api34Engine, "session-1");
        LiveStageCleanup.HostTaskCleanupOutcome api34Outcome = LiveStageCleanup.handleHostTaskRemoved(
                "session-1", 42, 0, 2,
                new LiveStageCleanup.HostTaskCleanupBackend() {
                    @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                        return token.equals(api34Service.activeSession) && api34Engine.host == hostTaskId;
                    }
                    @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                        return LiveStageCleanup.HostTaskCheck.REMOVED;
                    }
                    @Override public void cleanupTerminalForRemovedHost() {
                        LiveStageCleanup.cleanupTerminal(api34Service.sdkInt, api34Service);
                    }
                });
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.CLEANED, api34Outcome);
        assertEquals(List.of(10), api34Engine.releasedDisplays);
        assertTrue(api34Engine.forceRemovedDisplays.isEmpty());
        assertTrue(api34Engine.windows.contains(20));
        assertNull(api34Service.activeSession);

        // Android 10 (API 29): terminal cleanup keeps forced release behavior.
        FakeEngine api29Engine = new FakeEngine(10);
        api29Engine.throwOnPrepareHandoff = true;
        FakeServiceSession api29Service = new FakeServiceSession(29, api29Engine, "api29-session");
        LiveStageCleanup.HostTaskCleanupOutcome api29Outcome = LiveStageCleanup.handleHostTaskRemoved(
                "api29-session", 42, 0, 2,
                new LiveStageCleanup.HostTaskCleanupBackend() {
                    @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                        return token.equals(api29Service.activeSession) && api29Engine.host == hostTaskId;
                    }
                    @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                        return LiveStageCleanup.HostTaskCheck.REMOVED;
                    }
                    @Override public void cleanupTerminalForRemovedHost() {
                        LiveStageCleanup.cleanupTerminal(api29Service.sdkInt, api29Service);
                    }
                });
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.CLEANED, api29Outcome);
        assertEquals(List.of(10), api29Engine.forceRemovedDisplays);
        assertTrue(api29Engine.windows.isEmpty());
        assertNull(api29Service.activeSession);
    }

    @Test public void containsTaskIdHandlesAndroid12RootsAndLegacyStackTaskArrays() {
        // Android 12+: matches either rootId or childTaskIds.
        assertTrue(LiveStageCleanup.containsTaskId(false, 42, 42, null));
        assertTrue(LiveStageCleanup.containsTaskId(false, 42, 42, new int[0]));
        assertTrue(LiveStageCleanup.containsTaskId(false, 42, 99, new int[]{11, 42}));
        assertFalse(LiveStageCleanup.containsTaskId(false, 42, 99, new int[]{11, 12}));
        assertFalse(LiveStageCleanup.containsTaskId(false, -1, -1, new int[]{-1}));

        // Android 10/11 legacy StackInfo: leaf taskIds take precedence over distinct stackId.
        assertTrue(LiveStageCleanup.containsTaskId(true, 42, 7, new int[]{11, 42}));
        assertFalse("Distinct legacy stackId must not falsely match target taskId when taskIds exist",
                LiveStageCleanup.containsTaskId(true, 42, 42, new int[]{100, 101}));
        assertTrue(LiveStageCleanup.containsTaskId(true, 42, 42, null));
        assertTrue(LiveStageCleanup.containsTaskId(true, 42, 42, new int[0]));
    }

    @Test public void evaluateHostTaskPresenceTreatsEmptyAndMalformedSnapshotsAsUnverifiable() {
        // Null or empty root snapshots can never prove the host task disappeared.
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(false, 42, null));
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(false, 42, Collections.emptyList()));
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(true, 42, Collections.emptyList()));

        // Malformed snapshots fail closed when host is not found.
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(false, 42,
                        Arrays.asList(new LiveStageCleanup.TaskRootSnapshot(10, null), null)));
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(false, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(-1, null))));
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(true, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(7, null))));
        assertEquals(LiveStageCleanup.HostTaskCheck.UNVERIFIABLE,
                LiveStageCleanup.evaluateHostTaskPresence(true, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(7, new int[0]))));

        // Valid snapshots confirm presence or absence accurately.
        assertEquals(LiveStageCleanup.HostTaskCheck.STILL_PRESENT,
                LiveStageCleanup.evaluateHostTaskPresence(false, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(1, new int[]{42}))));
        assertEquals(LiveStageCleanup.HostTaskCheck.REMOVED,
                LiveStageCleanup.evaluateHostTaskPresence(false, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(1, new int[]{99}))));
        assertEquals(LiveStageCleanup.HostTaskCheck.STILL_PRESENT,
                LiveStageCleanup.evaluateHostTaskPresence(true, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(7, new int[]{42}))));
        assertEquals(LiveStageCleanup.HostTaskCheck.REMOVED,
                LiveStageCleanup.evaluateHostTaskPresence(true, 42,
                        List.of(new LiveStageCleanup.TaskRootSnapshot(42, new int[]{100}))));
    }

    @Test public void hostTaskRemovedRecoversFromEmptySnapshotOnRetryAndAbortsIfStillEmpty() {
        FakeEngine engine = new FakeEngine(10);
        FakeServiceSession service = new FakeServiceSession(37, engine, "session-1");
        final List<LiveStageCleanup.TaskRootSnapshot>[] snapshot = new List[] { Collections.emptyList() };
        LiveStageCleanup.HostTaskCleanupBackend backend = new LiveStageCleanup.HostTaskCleanupBackend() {
            @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                return token.equals(service.activeSession) && engine.host == hostTaskId;
            }
            @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                return LiveStageCleanup.evaluateHostTaskPresence(false, hostTaskId, snapshot[0]);
            }
            @Override public void cleanupTerminalForRemovedHost() {
                LiveStageCleanup.cleanupTerminal(service.sdkInt, service);
            }
        };

        // Empty snapshot on attempt 0 -> UNVERIFIABLE -> retry, never immediate cleanup.
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.RETRY_LATER,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 0, 2, backend));
        assertTrue(engine.releasedDisplays.isEmpty());

        // Still empty on final attempt -> ABORTED_UNVERIFIABLE.
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.ABORTED_UNVERIFIABLE,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 2, 2, backend));
        assertTrue(engine.releasedDisplays.isEmpty());

        // Valid snapshot without host task on retry -> cleans up.
        snapshot[0] = List.of(new LiveStageCleanup.TaskRootSnapshot(1, new int[]{1}));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.CLEANED,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 1, 2, backend));
        assertEquals(List.of(10), engine.releasedDisplays);
        assertNull(service.activeSession);
    }

    @Test public void postRegisterCheckCleansUpHostRemovedBeforeFirstOpenCompletedWithoutRetrying() {
        FakeEngine engine = new FakeEngine(10);
        FakeServiceSession service = new FakeServiceSession(37, engine, "session-1");
        final List<LiveStageCleanup.TaskRootSnapshot>[] snapshot = new List[] {
                List.of(new LiveStageCleanup.TaskRootSnapshot(42, new int[]{42}))
        };
        LiveStageCleanup.HostTaskCleanupBackend backend = new LiveStageCleanup.HostTaskCleanupBackend() {
            @Override public boolean matchesSessionAndHost(Object token, int hostTaskId) {
                return token.equals(service.activeSession) && engine.host == hostTaskId;
            }
            @Override public LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int hostTaskId) {
                return LiveStageCleanup.evaluateHostTaskPresence(false, hostTaskId, snapshot[0]);
            }
            @Override public void cleanupTerminalForRemovedHost() {
                LiveStageCleanup.cleanupTerminal(service.sdkInt, service);
            }
        };

        // Host still alive right after registration -> stops immediately without retrying even with retry budget.
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.ABORTED_PRESENT,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 0, 2, false, backend));
        assertTrue(engine.releasedDisplays.isEmpty());
        assertEquals("session-1", service.activeSession);

        // Transiently unverifiable right after registration -> retries, then cleans up when confirmed absent.
        snapshot[0] = Collections.emptyList();
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.RETRY_LATER,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 0, 2, false, backend));
        assertTrue(engine.releasedDisplays.isEmpty());

        // Host removed during pre-register race before cold launch finished -> cleaned on retry.
        snapshot[0] = List.of(new LiveStageCleanup.TaskRootSnapshot(1, new int[]{1}));
        assertEquals(LiveStageCleanup.HostTaskCleanupOutcome.CLEANED,
                LiveStageCleanup.handleHostTaskRemoved("session-1", 42, 1, 2, false, backend));
        assertEquals(List.of(10), engine.releasedDisplays);
        assertNull(service.activeSession);
    }

    @Test public void hostTaskRemovalWatcherRetriesTransientRegistrationAndPreventsDuplicates() {
        List<String> events = new ArrayList<>();
        final int[] registerCalls = { 0 };
        final int[] unregisterCalls = { 0 };
        final boolean[] failRegisterTransient = { true };
        final boolean[] failRegisterPermanent = { false };
        final boolean[] failUnregister = { false };

        HostTaskRemovalWatcher.Logger silentLogger = new HostTaskRemovalWatcher.Logger() {
            @Override public void info(String message) {}
            @Override public void warn(String message, Throwable error) {}
        };
        HostTaskRemovalWatcher watcher = new HostTaskRemovalWatcher(
                (session, taskId) -> events.add(session + ":" + taskId),
                w -> {
                    registerCalls[0]++;
                    if (failRegisterPermanent[0]) {
                        throw new NoSuchMethodException("registerTaskStackListener missing");
                    }
                    if (failRegisterTransient[0]) {
                        throw new java.lang.reflect.InvocationTargetException(
                                new IllegalStateException("temporary ATM failure"));
                    }
                    return new HostTaskRemovalWatcher.RegistrationHandle() {
                        @Override public int removeTransactionCode() { return 7; }
                        @Override public void unregister() {
                            unregisterCalls[0]++;
                            if (failUnregister[0]) throw new IllegalStateException("transient unregister failure");
                        }
                    };
                },
                silentLogger);

        // Transient failure on first window -> not registered, returns false.
        assertFalse(watcher.watch("session-1", 42));
        assertFalse(watcher.isRegistered());
        assertFalse(watcher.isPermanentlyUnavailable());
        assertEquals(1, registerCalls[0]);

        // Subsequent open retries and succeeds -> newly armed (returns true).
        failRegisterTransient[0] = false;
        assertTrue(watcher.watch("session-1", 42));
        assertTrue(watcher.isRegistered());
        assertEquals(2, registerCalls[0]);

        // Repeated watch for same session + host -> no duplicate registration, returns false.
        assertFalse(watcher.watch("session-1", 42));
        assertEquals(2, registerCalls[0]);

        // Matching removal dispatches; unrelated task ignored.
        watcher.dispatchTaskRemoved(99);
        assertTrue(events.isEmpty());
        watcher.dispatchTaskRemoved(42);
        assertEquals(List.of("session-1:42"), events);

        // Failed unregister retains handle -> next watch reuses it instead of registering a duplicate.
        failUnregister[0] = true;
        watcher.clear();
        assertEquals(1, unregisterCalls[0]);
        assertTrue(watcher.isRegistered());
        assertTrue(watcher.watch("session-2", 43));
        assertEquals(2, registerCalls[0]);

        // Clean unregister detaches handle.
        failUnregister[0] = false;
        watcher.clear();
        assertEquals(2, unregisterCalls[0]);
        assertFalse(watcher.isRegistered());

        // Three consecutive transient failures stop retrying for the same target; switching target resets budget.
        failRegisterTransient[0] = true;
        assertFalse(watcher.watch("session-cap", 50));
        assertFalse(watcher.watch("session-cap", 50));
        assertFalse(watcher.watch("session-cap", 50));
        assertEquals(5, registerCalls[0]);
        assertFalse(watcher.watch("session-cap", 50));
        assertEquals("4th attempt for same target must be skipped after hitting cap", 5, registerCalls[0]);
        failRegisterTransient[0] = false;
        assertTrue("Switching target resets transient retry counter", watcher.watch("session-next", 51));
        assertEquals(6, registerCalls[0]);
        watcher.clear();

        // Permanent failure stops future registration attempts.
        failRegisterPermanent[0] = true;
        assertFalse(watcher.watch("session-3", 44));
        assertTrue(watcher.isPermanentlyUnavailable());
        assertEquals(7, registerCalls[0]);
        assertFalse(watcher.watch("session-3", 44));
        assertEquals(7, registerCalls[0]);
    }

    @Test
    public void evaluateSingleWindowCloseDetachesOnSuccessAndPreservesRetryableFailureMessage() {
        for (String success : List.of(
                LiveStageCleanup.WINDOW_CLOSED,
                LiveStageCleanup.WINDOW_REMOVED,
                LiveStageCleanup.WINDOW_RETURNED,
                LiveStageCleanup.SESSION_ENDED)) {
            LiveStageCleanup.SingleWindowCloseOutcome outcome =
                    LiveStageCleanup.evaluateSingleWindowClose(success);
            assertTrue("Expected close success for " + success, outcome.closed);
            assertNull(outcome.failureMessage);
        }

        LiveStageCleanup.SingleWindowCloseOutcome pipBlocked =
                LiveStageCleanup.evaluateSingleWindowClose(LiveStageCleanup.PINNED_TASK_BLOCKED);
        assertFalse(pipBlocked.closed);
        assertEquals(LiveStageCleanup.PINNED_TASK_BLOCKED, pipBlocked.failureMessage);

        LiveStageCleanup.SingleWindowCloseOutcome insetFailed =
                LiveStageCleanup.evaluateSingleWindowClose(LiveStageCleanup.INSET_CLEAR_FAILED);
        assertFalse(insetFailed.closed);
        assertEquals(LiveStageCleanup.INSET_CLEAR_FAILED, insetFailed.failureMessage);

        LiveStageCleanup.SingleWindowCloseOutcome nullResult =
                LiveStageCleanup.evaluateSingleWindowClose(null);
        assertFalse(nullResult.closed);
        assertEquals(LiveStageCleanup.RELEASE_FAILED, nullResult.failureMessage);

        LiveStageCleanup.SingleWindowCloseOutcome emptyResult =
                LiveStageCleanup.evaluateSingleWindowClose("");
        assertFalse(emptyResult.closed);
        assertEquals(LiveStageCleanup.RELEASE_FAILED, emptyResult.failureMessage);
    }

    @Test
    public void desktopColdLaunchCloseDefersUntilOpenThenSupportsRetryAfterRejection() {
        // 1. Cold-launching window (no display yet, open in flight) defers close instead of detaching blindly.
        assertEquals(LiveStageCleanup.DesktopCloseAction.DEFER_AFTER_OPEN,
                LiveStageCleanup.planDesktopWindowClose(-1, -1, true));

        // 2. Unopened / failed window with no display and no in-flight open detaches immediately.
        assertEquals(LiveStageCleanup.DesktopCloseAction.DETACH_IMMEDIATELY,
                LiveStageCleanup.planDesktopWindowClose(-1, -1, false));

        // 3. Once open succeeds with display 15, close targets the display; if service rejects (e.g. PiP),
        //    window stays attached so the user can retry and succeed on the next close attempt.
        assertEquals(LiveStageCleanup.DesktopCloseAction.CLOSE_DISPLAY,
                LiveStageCleanup.planDesktopWindowClose(15, -1, true));
        LiveStageCleanup.SingleWindowCloseOutcome rejected =
                LiveStageCleanup.evaluateSingleWindowClose(LiveStageCleanup.PINNED_TASK_BLOCKED);
        assertFalse(rejected.closed);
        assertEquals(LiveStageCleanup.PINNED_TASK_BLOCKED, rejected.failureMessage);

        assertEquals(LiveStageCleanup.DesktopCloseAction.CLOSE_DISPLAY,
                LiveStageCleanup.planDesktopWindowClose(15, -1, false));
        LiveStageCleanup.SingleWindowCloseOutcome retrySucceeded =
                LiveStageCleanup.evaluateSingleWindowClose(LiveStageCleanup.WINDOW_CLOSED);
        assertTrue(retrySucceeded.closed);
        assertNull(retrySucceeded.failureMessage);

        // 4. Pending close display without live display still closes via service before detaching.
        assertEquals(LiveStageCleanup.DesktopCloseAction.CLOSE_DISPLAY,
                LiveStageCleanup.planDesktopWindowClose(-1, 15, false));
    }
}
