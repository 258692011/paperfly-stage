package cn.paperfly.workbench;

import java.util.Arrays;

/**
 * Pure policy for deciding retry backoff, pending retention, and failure display fallback when
 * reclaiming workspace tasks after stop/screen-off.
 */
final class StageReclaimPolicy {
    static final int MAX_HOST_PENDING_ATTEMPTS = 12;
    static final long FAST_RETRY_DELAY_MS = 120L;
    static final long MEDIUM_RETRY_DELAY_MS = 200L;
    static final long SLOW_RETRY_DELAY_MS = 300L;
    static final long BACKGROUND_HANDOFF_SETTLE_MS = 180L;

    static final class Decision {
        final boolean retry;
        final long retryDelayMs;
        final boolean keepPending;
        final int[] failureDisplays;

        Decision(boolean retry, long retryDelayMs, boolean keepPending, int[] failureDisplays) {
            this.retry = retry;
            this.retryDelayMs = retryDelayMs;
            this.keepPending = keepPending;
            this.failureDisplays = failureDisplays;
        }
    }

    private StageReclaimPolicy() {}

    enum InterruptedResume { NONE, TASKS, SURFACES }

    static InterruptedResume interruptedOnStop(boolean reclaimRunning, boolean surfaceResumePending) {
        if (surfaceResumePending) return InterruptedResume.SURFACES;
        return reclaimRunning ? InterruptedResume.TASKS : InterruptedResume.NONE;
    }

    static long retryDelayMs(int attempt) {
        if (attempt < 4) return FAST_RETRY_DELAY_MS;
        if (attempt < 8) return MEDIUM_RETRY_DELAY_MS;
        return SLOW_RETRY_DELAY_MS;
    }

    static Decision decide(boolean success, boolean hostPending, int attempt,
                           int[] failedDisplays, int[] openDisplays) {
        return decide(success, hostPending, false, attempt, failedDisplays, openDisplays);
    }

    static Decision decide(boolean success, boolean hostPending, boolean physicalRootPending,
                           int attempt, int[] failedDisplays, int[] openDisplays) {
        if ((hostPending || physicalRootPending) && attempt < MAX_HOST_PENDING_ATTEMPTS) {
            return new Decision(true, retryDelayMs(attempt), true, new int[0]);
        }
        int[] failures;
        if (failedDisplays != null && failedDisplays.length > 0) {
            failures = Arrays.copyOf(failedDisplays, failedDisplays.length);
        } else if (!success || hostPending) {
            failures = openDisplays == null ? new int[0] : Arrays.copyOf(openDisplays, openDisplays.length);
        } else {
            failures = new int[0];
        }
        return new Decision(false, 0L, hostPending, failures);
    }

    static boolean shouldResumeOnWindowFocus(boolean hasFocus, boolean ending, boolean stopped,
                                             boolean paused, boolean serviceReady,
                                             boolean pending, boolean running) {
        return hasFocus && !ending && !stopped && !paused && serviceReady && pending && !running;
    }

    enum PhysicalHandoffAction {
        NONE,
        MARK_PENDING,
        RECONCILE_NOW
    }

    static PhysicalHandoffAction afterPhysicalHandoff(
            boolean success, boolean movedToMain, boolean sameGeneration, boolean surfacesParked,
            boolean hasFocus, boolean ending, boolean stopped, boolean paused,
            boolean serviceReady, boolean reclaimRunning) {
        if (!sameGeneration || surfacesParked) return PhysicalHandoffAction.NONE;
        if (success) return PhysicalHandoffAction.MARK_PENDING;
        if (!movedToMain) return PhysicalHandoffAction.NONE;
        if (shouldResumeOnWindowFocus(hasFocus, ending, stopped, paused, serviceReady, true, reclaimRunning)) {
            return PhysicalHandoffAction.RECONCILE_NOW;
        }
        return PhysicalHandoffAction.MARK_PENDING;
    }

    static boolean shouldWakeReconciledDisplay(boolean active, boolean surfaceAttached, boolean restorePending) {
        return active && surfaceAttached && !restorePending;
    }

    // A task moved back while hidden can hold the entire WAKE transition open for five seconds.
    static boolean needsRevealBeforePause(String manufacturer, String device, int sdk, boolean pending) {
        return pending && sdk == 35 && "marble".equalsIgnoreCase(device)
                && "Xiaomi".equalsIgnoreCase(manufacturer);
    }

    /**
     * After a background handoff moves owned tasks onto display 0, Android 16+ Shell transitions
     * and OEM ActivityEmbedding/MultiLands transitions can still be reparenting those task layers
     * asynchronously. Deferring reclaim briefly avoids moving the task back to its virtual display
     * while the outgoing display-0 reparent transaction is still in flight.
     */
    static long handoffSettleRemainingMs(int sdk, long lastHandoffUptimeMs, long nowUptimeMs) {
        if (sdk < 36 || lastHandoffUptimeMs <= 0L) return 0L;
        long elapsed = nowUptimeMs - lastHandoffUptimeMs;
        if (elapsed < 0L || elapsed >= BACKGROUND_HANDOFF_SETTLE_MS) return 0L;
        return BACKGROUND_HANDOFF_SETTLE_MS - elapsed;
    }
}
