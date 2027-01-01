package cn.paperfly.workbench;

/**
 * Pure-Java guardrails for detecting and recovering owned virtual displays left empty
 * after a resize/rotation (for example when an app kills itself on density change)
 * or when the user focuses an empty card.
 */
final class EmptyDisplayRecovery {
    static final long[] POST_RESIZE_CHECK_DELAYS_MS = {450L, 1100L};
    static final long FOCUS_RECOVERY_COOLDOWN_MS = 2000L;
    static final long FRAME_RECOVERY_COOLDOWN_MS = 2500L;

    private EmptyDisplayRecovery() {}

    static boolean canRecoverInPlace(boolean active, boolean usableSurface, boolean restorePending) {
        return active && usableSurface && !restorePending;
    }

    /**
     * Authorizes in-place recovery of a paused rail window for either the owner user or a
     * verified clone profile, keeping cross-user boundaries strictly enforced.
     */
    static boolean canAttemptPausedRecovery(int displayId, boolean canPresentInput, boolean windowActive,
                                            boolean userAuthorized, boolean matchingWindowId,
                                            boolean validSurface) {
        return displayId > 0 && canPresentInput && !windowActive && userAuthorized
                && matchingWindowId && validSurface;
    }

    /**
     * Strictly verifies a task that reappeared on a paused window's own display before resuming it.
     * Never falls back to loose package matching when the original task identity is known, and
     * never claims a task owned by another workbench window (e.g. a sibling multi-instance window).
     */
    static CrossAppLaunchPolicy.RootSnapshot selectReappearedPausedRoot(
            CrossAppLaunchPolicy.WindowSnapshot target,
            java.util.List<CrossAppLaunchPolicy.RootSnapshot> onDisplay,
            java.util.List<CrossAppLaunchPolicy.WindowSnapshot> allWindows,
            boolean requireToken) {
        if (target == null || target.displayId <= 0 || target.userId < 0
                || target.packageName == null || target.taskId < 0
                || (requireToken && target.taskToken == null)
                || onDisplay == null || onDisplay.isEmpty()) {
            return null;
        }
        CrossAppLaunchPolicy.RootSnapshot matched = null;
        for (CrossAppLaunchPolicy.RootSnapshot root : onDisplay) {
            if (root == null || root.displayId != target.displayId
                    || root.userId != target.userId
                    || root.topPackageName == null
                    || !target.packageName.equals(root.basePackageName)) {
                continue;
            }
            if (root.taskId != target.taskId) continue;
            if (requireToken && (root.token == null || !target.taskToken.equals(root.token))) continue;
            if (isOwnedByOtherWindow(target, root, allWindows, requireToken)) return null;
            if (matched != null) return null;
            matched = root;
        }
        return matched;
    }

    private static boolean isOwnedByOtherWindow(
            CrossAppLaunchPolicy.WindowSnapshot self,
            CrossAppLaunchPolicy.RootSnapshot root,
            java.util.List<CrossAppLaunchPolicy.WindowSnapshot> allWindows,
            boolean requireToken) {
        if (allWindows == null) return false;
        for (CrossAppLaunchPolicy.WindowSnapshot other : allWindows) {
            if (other == null || other.displayId == self.displayId) continue;
            if (self.windowId != null && self.windowId.equals(other.windowId)) continue;
            if (other.taskId >= 0 && other.taskId == root.taskId) return true;
            if (requireToken && other.taskToken != null && other.taskToken.equals(root.token)) return true;
        }
        return false;
    }

    /**
     * Guards async empty-display task reveal against concurrent pause, background handoff,
     * display close, or task displacement between launch/check and the reveal transaction.
     */
    static boolean canRevealRecoveredTask(boolean stagePresented, boolean sameWindow,
                                          boolean active, boolean usableSurface,
                                          boolean restorePending, boolean physicalRestore,
                                          boolean handoffInFlight, boolean epochMatches,
                                          boolean taskStillMatches) {
        return stagePresented && sameWindow && active && usableSurface
                && (!restorePending || physicalRestore)
                && !handoffInFlight && epochMatches && taskStillMatches;
    }

    /**
     * When in-place paused recovery declines or fails (for example, after a cross-app share
     * failure displaced or replaced the target task), report the display as empty only if the
     * host is visible, the same paused window is still bound, and the display holds zero roots.
     * This allows the host to fall back to non-destructive empty-display release and clean reopen
     * instead of permanently stranding the window.
     */
    static boolean shouldReportEmptyPausedFallback(boolean stagePresented, boolean hostVisible,
                                                   boolean samePausedWindow, boolean displayEmpty) {
        return stagePresented && hostVisible && samePausedWindow && displayEmpty;
    }

    /** An empty display alone is not proof of task loss. It may be parked or displaced. */
    static boolean missingPausedTask(CrossAppLaunchPolicy.WindowSnapshot window,
                                     java.util.List<CrossAppLaunchPolicy.RootSnapshot> roots) {
        if (window == null || window.active || window.additionalInstance || window.displayId <= 0
                || window.taskId < 0 || window.taskToken == null || window.packageName == null
                || roots == null || roots.isEmpty()) return false;
        for (CrossAppLaunchPolicy.RootSnapshot root : roots) {
            if (root == null || root.displayId == window.displayId || root.taskId == window.taskId
                    || window.taskToken.equals(root.token)) return false;
            if (root.userId == window.userId && (window.packageName.equals(root.basePackageName)
                    || window.packageName.equals(root.topPackageName))) return false;
        }
        return true;
    }

    enum ReleaseStatus {
        RELEASED,
        ALREADY_REMOVED,
        OCCUPIED,
        INSET_CLEAR_FAILED,
        UNVERIFIED
    }

    interface ReleaseBackend {
        boolean ownsDisplay();
        /** Returns true only when the display is confirmed to hold zero root tasks. */
        boolean isDisplayEmpty() throws Exception;
        /** Clears any tracked synthetic status bar inset without touching external tasks. */
        boolean clearInset();
        /** Releases only the VirtualDisplay/area/surface; never removes tasks or force-stops apps. */
        void releaseDisplayOnly();
    }

    /**
     * Non-destructive release for an owned display believed to be empty. Re-verifies emptiness
     * immediately before releasing so a reappearing task or external/background app work is
     * never terminated or force-stopped.
     */
    static ReleaseStatus releaseIfEmpty(ReleaseBackend backend) {
        if (backend == null) return ReleaseStatus.UNVERIFIED;
        if (!backend.ownsDisplay()) return ReleaseStatus.ALREADY_REMOVED;
        boolean empty;
        try {
            empty = backend.isDisplayEmpty();
        } catch (Exception | LinkageError error) {
            return ReleaseStatus.UNVERIFIED;
        }
        if (!empty) return ReleaseStatus.OCCUPIED;
        if (!backend.clearInset()) return ReleaseStatus.INSET_CLEAR_FAILED;
        backend.releaseDisplayOnly();
        return ReleaseStatus.RELEASED;
    }

    /**
     * Async empty-display recovery must not steal focus back to an old display after the user
     * switched to another card while relaunch was in flight.
     */
    static boolean shouldRestoreFocus(
            int restoreFocusDisplay,
            int currentFocusedDisplay,
            long expectedFocusGeneration,
            long currentFocusGeneration) {
        if (restoreFocusDisplay < 0) return false;
        if (expectedFocusGeneration >= 0L && currentFocusGeneration != expectedFocusGeneration) {
            return false;
        }
        return currentFocusedDisplay < 0 || currentFocusedDisplay == restoreFocusDisplay;
    }

    static final class State {
        private int resizeEpoch;
        private int recoveredResizeEpoch;
        private long lastRecoveryAtMs;
        private boolean hasRecovered;
        private boolean recoveryInFlight;
        private long lastFrameRecoveryAtMs;
        private boolean hasFrameRecovered;

        int onResizeCompleted(boolean changed) {
            if (!changed) return -1;
            return ++resizeEpoch;
        }

        boolean canCheckResize(int expectedEpoch) {
            return !recoveryInFlight
                    && expectedEpoch > 0
                    && expectedEpoch == resizeEpoch
                    && recoveredResizeEpoch < expectedEpoch;
        }

        boolean tryBeginResizeRecovery(int expectedEpoch, long nowMs) {
            if (!canCheckResize(expectedEpoch)) return false;
            recoveryInFlight = true;
            recoveredResizeEpoch = expectedEpoch;
            lastRecoveryAtMs = nowMs;
            hasRecovered = true;
            return true;
        }

        boolean tryBeginFocusRecovery(long nowMs) {
            if (recoveryInFlight) return false;
            if (hasRecovered && nowMs - lastRecoveryAtMs < FOCUS_RECOVERY_COOLDOWN_MS) return false;
            recoveryInFlight = true;
            lastRecoveryAtMs = nowMs;
            hasRecovered = true;
            return true;
        }

        boolean tryBeginFrameRecovery(long nowMs) {
            if (recoveryInFlight) return false;
            if (hasFrameRecovered && nowMs - lastFrameRecoveryAtMs < FRAME_RECOVERY_COOLDOWN_MS) return false;
            lastFrameRecoveryAtMs = nowMs;
            hasFrameRecovered = true;
            return true;
        }

        void finishRecovery() {
            recoveryInFlight = false;
        }
    }
}
