package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java lifecycle and timing policy for the split/parallel resize mask.
 *
 * <p>Covers only the panes affected by a ratio change, keeps them covered across the
 * asynchronous display resize and app relayout settle window, and releases smoothly once matching
 * frames have settled (or when a hard timeout expires).
 */
final class SplitResizeMaskPolicy {
    enum Phase {
        IDLE,
        DRAGGING,
        COMMITTING,
        REVEALING
    }

    static final long FADE_OUT_MS = 170L;
    static final long STABLE_CANVAS_SETTLE_MS = 40L;
    static final long ORDINARY_DISPLAY_SETTLE_MS = 220L;
    static final long ORDINARY_DENSITY_SETTLE_MS = 300L;
    static final long POST_COMMIT_FRAME_SETTLE_MS = 36L;
    static final long MAX_COMMIT_HOLD_MS = 1000L;

    private Phase phase = Phase.IDLE;
    private int generation;
    private final LinkedHashSet<String> maskedWindowIds = new LinkedHashSet<>();
    private final LinkedHashSet<String> pendingCommitWindowIds = new LinkedHashSet<>();
    private boolean resizingInFlight;
    private long commitStartedAtMs;
    private long resizeDoneAtMs;
    private long lastFrameSettledAtMs;
    private long settleMs;

    Phase phase() {
        return phase;
    }

    int generation() {
        return generation;
    }

    boolean isActive() {
        return phase != Phase.IDLE;
    }

    boolean isDragging() {
        return phase == Phase.DRAGGING;
    }

    boolean isCommitting() {
        return phase == Phase.COMMITTING;
    }

    boolean isMasked(String windowId) {
        return phase != Phase.IDLE && windowId != null && maskedWindowIds.contains(windowId);
    }

    boolean keepStationaryMirror(String windowId, boolean pendingResize) {
        return isActive() && windowId != null && !pendingResize && !isMasked(windowId);
    }

    boolean blocksPaneTouch(String windowId) {
        return (phase == Phase.DRAGGING || phase == Phase.COMMITTING)
                && windowId != null && maskedWindowIds.contains(windowId);
    }

    Set<String> maskedWindowIds() {
        return Collections.unmodifiableSet(maskedWindowIds);
    }

    int beginDrag(Collection<String> windowIds, long nowMs) {
        List<String> valid = sanitizeIds(windowIds);
        if (valid.isEmpty()) return generation;
        generation++;
        phase = Phase.DRAGGING;
        resizingInFlight = false;
        commitStartedAtMs = nowMs;
        resizeDoneAtMs = nowMs;
        lastFrameSettledAtMs = nowMs;
        settleMs = 0L;
        maskedWindowIds.clear();
        maskedWindowIds.addAll(valid);
        pendingCommitWindowIds.clear();
        return generation;
    }

    boolean includeDraggedWindow(String windowId) {
        if (phase != Phase.DRAGGING || windowId == null || windowId.isEmpty()) return false;
        return maskedWindowIds.add(windowId);
    }

    int beginCommit(Collection<String> resizingWindowIds, boolean hasOrdinaryDisplay,
            boolean densityChanged, long nowMs) {
        List<String> pending = sanitizeIds(resizingWindowIds);
        if (phase != Phase.DRAGGING) maskedWindowIds.clear();
        maskedWindowIds.addAll(pending);
        if (maskedWindowIds.isEmpty()) {
            reset();
            return generation;
        }
        generation++;
        pendingCommitWindowIds.clear();
        phase = Phase.COMMITTING;
        resizingInFlight = !pending.isEmpty();
        commitStartedAtMs = nowMs;
        resizeDoneAtMs = nowMs;
        lastFrameSettledAtMs = nowMs;
        // A cancelled drag has no RPC or new frame. Its panes still have to spring back.
        if (pending.isEmpty()) {
            settleMs = 0L;
            return generation;
        }
        settleMs = !hasOrdinaryDisplay
                ? STABLE_CANVAS_SETTLE_MS
                : (densityChanged ? ORDINARY_DENSITY_SETTLE_MS : ORDINARY_DISPLAY_SETTLE_MS);
        pendingCommitWindowIds.addAll(pending);
        return generation;
    }

    void onResizeRpcFinished(long nowMs) {
        if (phase != Phase.COMMITTING) return;
        resizingInFlight = false;
        resizeDoneAtMs = Math.max(commitStartedAtMs, nowMs);
    }

    boolean onWindowCanvasSettled(String windowId, long nowMs) {
        if (phase != Phase.COMMITTING || windowId == null) return false;
        boolean removed = pendingCommitWindowIds.remove(windowId);
        if (removed && pendingCommitWindowIds.isEmpty()) {
            lastFrameSettledAtMs = Math.max(commitStartedAtMs, nowMs);
        }
        return removed;
    }

    boolean onWindowRemoved(String windowId) {
        if (windowId == null || phase == Phase.IDLE) return false;
        boolean changed = maskedWindowIds.remove(windowId);
        changed |= pendingCommitWindowIds.remove(windowId);
        if (maskedWindowIds.isEmpty()) {
            reset();
            return true;
        }
        return changed;
    }

    boolean hasHardTimedOut(long nowMs) {
        return phase == Phase.COMMITTING && nowMs >= commitStartedAtMs + MAX_COMMIT_HOLD_MS;
    }

    long nextRevealDelayMs(long nowMs) {
        if (phase != Phase.COMMITTING) return -1L;
        long hardDeadline = commitStartedAtMs + MAX_COMMIT_HOLD_MS;
        if (nowMs >= hardDeadline) return 0L;
        if (settleMs == 0L) return 0L;
        if (resizingInFlight || !pendingCommitWindowIds.isEmpty()) {
            return hardDeadline - nowMs;
        }
        long settledReadyAt = Math.max(
                resizeDoneAtMs + settleMs,
                lastFrameSettledAtMs + POST_COMMIT_FRAME_SETTLE_MS);
        long readyAt = Math.min(hardDeadline, settledReadyAt);
        return Math.max(0L, readyAt - nowMs);
    }

    boolean beginReveal(int expectedGeneration) {
        if (expectedGeneration != generation || phase != Phase.COMMITTING) return false;
        phase = Phase.REVEALING;
        resizingInFlight = false;
        pendingCommitWindowIds.clear();
        return true;
    }

    boolean finishReveal(int expectedGeneration) {
        if (expectedGeneration != generation || phase != Phase.REVEALING) return false;
        reset();
        return true;
    }

    void reset() {
        generation++;
        phase = Phase.IDLE;
        resizingInFlight = false;
        commitStartedAtMs = 0L;
        resizeDoneAtMs = 0L;
        lastFrameSettledAtMs = 0L;
        settleMs = 0L;
        maskedWindowIds.clear();
        pendingCommitWindowIds.clear();
    }

    static List<String> affectedSplitWindowIds(WorkspaceCard card, List<Float> previewWeights, int activeBoundary) {
        if (card == null || card.apps.isEmpty()) return Collections.emptyList();
        LinkedHashSet<String> affected = new LinkedHashSet<>();
        int count = card.apps.size();
        if (previewWeights != null && previewWeights.size() == count && card.weights.size() == count) {
            for (int i = 0; i < count; i++) {
                if (Math.abs(previewWeights.get(i) - card.weights.get(i)) > 1e-5f) {
                    affected.add(card.apps.get(i).id);
                }
            }
        }
        if (activeBoundary >= 0 && activeBoundary + 1 < count) {
            affected.add(card.apps.get(activeBoundary).id);
            affected.add(card.apps.get(activeBoundary + 1).id);
        }
        return new ArrayList<>(affected);
    }

    private static List<String> sanitizeIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyList();
        List<String> valid = new ArrayList<>(ids.size());
        for (String id : ids) {
            if (id != null && !id.isEmpty()) valid.add(id);
        }
        return valid;
    }
}
