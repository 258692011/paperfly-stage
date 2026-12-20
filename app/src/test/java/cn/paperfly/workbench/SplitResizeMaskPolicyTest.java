package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class SplitResizeMaskPolicyTest {
    @Test public void dividerKeepsOnlyUnchangedNeighboursUntilTheMaskIsGone() {
        SplitResizeMaskPolicy mask = new SplitResizeMaskPolicy();
        assertFalse(mask.keepStationaryMirror("left", false));
        mask.beginDrag(Arrays.asList("top", "bottom"), 100L);
        assertTrue(mask.keepStationaryMirror("left", false));
        assertFalse(mask.keepStationaryMirror("top", false));
        assertFalse(mask.keepStationaryMirror("left", true));
        int generation = mask.beginCommit(Arrays.asList("top", "bottom"), true, false, 150L);
        assertTrue(mask.keepStationaryMirror("left", false));
        assertFalse(mask.keepStationaryMirror("bottom", false));
        assertTrue(mask.beginReveal(generation));
        assertTrue(mask.keepStationaryMirror("left", false));
        assertTrue(mask.finishReveal(generation));
        assertFalse(mask.keepStationaryMirror("left", false));
    }

    @Test public void dragCoversOnlyAffectedPanesAndBlocksTouchUntilReveal() {
        SplitResizeMaskPolicy policy = new SplitResizeMaskPolicy();
        assertEquals(SplitResizeMaskPolicy.Phase.IDLE, policy.phase());
        assertFalse(policy.isActive());

        int dragGen = policy.beginDrag(Arrays.asList("win-a", "win-b"), 100L);
        assertTrue(dragGen > 0);
        assertEquals(SplitResizeMaskPolicy.Phase.DRAGGING, policy.phase());
        assertTrue(policy.isActive());
        assertTrue(policy.isMasked("win-a"));
        assertTrue(policy.isMasked("win-b"));
        assertFalse(policy.isMasked("win-c"));
        assertTrue(policy.blocksPaneTouch("win-a"));
        assertFalse(policy.blocksPaneTouch("win-c"));

        // Dynamic addition during drag works; ignored outside DRAGGING.
        assertTrue(policy.includeDraggedWindow("win-c"));
        assertFalse(policy.includeDraggedWindow("win-c"));
        assertTrue(policy.isMasked("win-c"));

        int cancelGen = policy.beginCommit(Collections.emptyList(), false, false, 120L);
        assertTrue(cancelGen > dragGen);
        assertTrue(policy.blocksPaneTouch("win-a"));
        assertEquals(0L, policy.nextRevealDelayMs(120L));
        assertTrue(policy.beginReveal(cancelGen));
        assertEquals(SplitResizeMaskPolicy.Phase.REVEALING, policy.phase());
        assertFalse(policy.blocksPaneTouch("win-a"));
        assertTrue(policy.isMasked("win-a"));
        assertFalse(policy.finishReveal(dragGen));
        assertTrue(policy.finishReveal(cancelGen));
        assertEquals(SplitResizeMaskPolicy.Phase.IDLE, policy.phase());
        assertFalse(policy.isActive());
    }

    @Test public void affectedSplitWindowIdsIsolateDraggedBoundaryInThreePaneCard() {
        AppTarget first = new AppTarget("com.example.a/.A");
        AppTarget second = new AppTarget("com.example.b/.B");
        AppTarget third = new AppTarget("com.example.c/.C");
        Map<String, Float> weights = new java.util.LinkedHashMap<>();
        weights.put(first.id, 0.34f);
        weights.put(second.id, 0.33f);
        weights.put(third.id, 0.33f);
        WorkspaceCard card = new WorkspaceCard(
                "card-1", Arrays.asList(first, second, third),
                first.id, weights, 0, false, Collections.emptyMap());

        List<String> pair0 = SplitResizeMaskPolicy.affectedSplitWindowIds(
                card, Arrays.asList(0.42f, 0.25f, 0.33f), 0);
        assertEquals(Arrays.asList(first.id, second.id), pair0);

        List<String> pair1 = SplitResizeMaskPolicy.affectedSplitWindowIds(
                card, Arrays.asList(0.34f, 0.26f, 0.40f), 1);
        assertEquals(Arrays.asList(second.id, third.id), pair1);

        // Accessibility action without an active pointer boundary still detects changed members.
        List<String> a11y = SplitResizeMaskPolicy.affectedSplitWindowIds(
                card, Arrays.asList(0.34f, 0.38f, 0.28f), -1);
        assertEquals(Arrays.asList(second.id, third.id), a11y);
    }

    @Test public void ordinaryDisplayCommitWaitsForRpcFramesAndSettleWindow() {
        SplitResizeMaskPolicy policy = new SplitResizeMaskPolicy();
        policy.beginDrag(Arrays.asList("w1", "w2"), 100L);
        int commitGen = policy.beginCommit(Arrays.asList("w1", "w2"), true, false, 200L);
        assertEquals(SplitResizeMaskPolicy.Phase.COMMITTING, policy.phase());
        assertTrue(policy.blocksPaneTouch("w1"));

        // While RPC is in flight, nextRevealDelay points at hard timeout cap.
        assertEquals(SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS, policy.nextRevealDelayMs(200L));

        // RPC finishes at t=240; both frames still pending.
        policy.onResizeRpcFinished(240L);
        assertEquals(SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS - 40L, policy.nextRevealDelayMs(240L));

        // First window commits at t=270; second still pending.
        assertTrue(policy.onWindowCanvasSettled("w1", 270L));
        assertFalse(policy.onWindowCanvasSettled("w1", 275L));
        assertEquals(SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS - 70L, policy.nextRevealDelayMs(270L));

        // Second window commits quickly at t=290 -> must still honor ORDINARY_DISPLAY_SETTLE_MS from resizeDoneAt (240 + 220 = 460).
        assertTrue(policy.onWindowCanvasSettled("w2", 290L));
        assertEquals((240L + SplitResizeMaskPolicy.ORDINARY_DISPLAY_SETTLE_MS) - 290L, policy.nextRevealDelayMs(290L));
        assertEquals(0L, policy.nextRevealDelayMs(240L + SplitResizeMaskPolicy.ORDINARY_DISPLAY_SETTLE_MS));

        assertTrue(policy.beginReveal(commitGen));
        assertEquals(SplitResizeMaskPolicy.Phase.REVEALING, policy.phase());
        assertTrue(policy.finishReveal(commitGen));
        assertEquals(SplitResizeMaskPolicy.Phase.IDLE, policy.phase());
    }

    @Test public void densityChangeAndSlowFrameExtendCommitHoldWithinCap() {
        SplitResizeMaskPolicy policy = new SplitResizeMaskPolicy();
        policy.beginDrag(Arrays.asList("w1", "w2"), 0L);
        policy.beginCommit(Arrays.asList("w1", "w2"), true, true, 100L);
        policy.onResizeRpcFinished(130L);

        // Fast frames still wait ORDINARY_DENSITY_SETTLE_MS (300ms) after RPC finish (130 + 300 = 430).
        policy.onWindowCanvasSettled("w1", 160L);
        policy.onWindowCanvasSettled("w2", 170L);
        assertEquals((130L + SplitResizeMaskPolicy.ORDINARY_DENSITY_SETTLE_MS) - 170L, policy.nextRevealDelayMs(170L));

        // Slow second frame arriving AFTER settle window still gets POST_COMMIT_FRAME_SETTLE_MS.
        SplitResizeMaskPolicy slow = new SplitResizeMaskPolicy();
        slow.beginDrag(Arrays.asList("w1", "w2"), 0L);
        slow.beginCommit(Arrays.asList("w1", "w2"), true, false, 100L);
        slow.onResizeRpcFinished(130L);
        slow.onWindowCanvasSettled("w1", 200L);
        slow.onWindowCanvasSettled("w2", 600L);
        assertEquals(SplitResizeMaskPolicy.POST_COMMIT_FRAME_SETTLE_MS, slow.nextRevealDelayMs(600L));
        assertEquals(0L, slow.nextRevealDelayMs(600L + SplitResizeMaskPolicy.POST_COMMIT_FRAME_SETTLE_MS));
    }

    @Test public void stableCanvasUsesShortSettleAndHardCapPreventsStuckMask() {
        SplitResizeMaskPolicy stable = new SplitResizeMaskPolicy();
        stable.beginDrag(Arrays.asList("w1", "w2"), 0L);
        stable.beginCommit(Arrays.asList("w1", "w2"), false, false, 100L);
        stable.onResizeRpcFinished(220L);
        stable.onWindowCanvasSettled("w1", 220L);
        stable.onWindowCanvasSettled("w2", 225L);
        long expectedReady = Math.max(220L + SplitResizeMaskPolicy.STABLE_CANVAS_SETTLE_MS,
                225L + SplitResizeMaskPolicy.POST_COMMIT_FRAME_SETTLE_MS);
        assertEquals(expectedReady - 225L, stable.nextRevealDelayMs(225L));

        // Static / stalled window hits MAX_COMMIT_HOLD_MS hard cap and reveals cleanly.
        SplitResizeMaskPolicy stalled = new SplitResizeMaskPolicy();
        stalled.beginDrag(Collections.singletonList("w1"), 0L);
        int gen = stalled.beginCommit(Collections.singletonList("w1"), true, false, 500L);
        stalled.onResizeRpcFinished(520L);
        assertEquals(SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS - 20L, stalled.nextRevealDelayMs(520L));
        assertEquals(0L, stalled.nextRevealDelayMs(500L + SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS));
        assertTrue(stalled.beginReveal(gen));
    }

    @Test public void emptyCommitReDragMidRevealAndWindowRemovalAreSafe() {
        SplitResizeMaskPolicy policy = new SplitResizeMaskPolicy();
        policy.beginDrag(Arrays.asList("w1", "w2"), 10L);
        // Rounded to same pixels -> no actual resize updates -> immediately reveal.
        int revealGen = policy.beginCommit(Collections.emptyList(), true, false, 50L);
        assertTrue(policy.beginReveal(revealGen));
        assertEquals(SplitResizeMaskPolicy.Phase.REVEALING, policy.phase());

        // User starts another drag before reveal animation ends -> stale finishReveal must be rejected.
        int secondDragGen = policy.beginDrag(Arrays.asList("w1", "w2"), 80L);
        assertFalse(policy.finishReveal(revealGen));
        assertEquals(SplitResizeMaskPolicy.Phase.DRAGGING, policy.phase());
        assertTrue(secondDragGen > revealGen);

        // Removing all masked windows resets policy cleanly to IDLE.
        assertTrue(policy.onWindowRemoved("w1"));
        assertTrue(policy.isActive());
        assertTrue(policy.onWindowRemoved("w2"));
        assertEquals(SplitResizeMaskPolicy.Phase.IDLE, policy.phase());
        assertFalse(policy.isActive());
    }

    @Test public void directRatioResetDuringRevealCoversOnlyNewlyResizedPanes() {
        SplitResizeMaskPolicy policy = new SplitResizeMaskPolicy();
        policy.beginDrag(Arrays.asList("left", "right"), 10L);
        int previous = policy.beginCommit(Collections.emptyList(), false, false, 50L);
        assertTrue(policy.beginReveal(previous));

        int reset = policy.beginCommit(Arrays.asList("top", "bottom"), true, false, 100L);
        assertFalse(policy.finishReveal(previous));
        assertFalse(policy.isMasked("left"));
        assertTrue(policy.isMasked("top"));
        assertTrue(policy.isMasked("bottom"));
        assertTrue(policy.blocksPaneTouch("top"));
        assertEquals(SplitResizeMaskPolicy.MAX_COMMIT_HOLD_MS, policy.nextRevealDelayMs(100L));
        assertTrue(policy.beginReveal(reset));
        assertTrue(policy.finishReveal(reset));
    }

    @Test public void partialRpcFailureWithZeroTimestampStableWindowRestoresTouchAndKeepsLateFrameFence() {
        SplitResizeMaskPolicy policy = new SplitResizeMaskPolicy();
        CanvasCommitQueue queueA = new CanvasCommitQueue();
        CanvasSize sizeA = CanvasSize.nativeDisplay(1100, 1400, 320);

        policy.beginDrag(Arrays.asList("win-a", "win-b"), 0L);
        int commitGen = policy.beginCommit(Arrays.asList("win-a", "win-b"), false, false, 100L);

        // Window A succeeds RPC and installs frame fence; window B fails RPC and settles immediately.
        queueA.add(sizeA, 200L);
        assertTrue(policy.onWindowCanvasSettled("win-b", 120L));
        // Interactive split/parallel resize must NOT roll back window A's frame fence on B's failure.
        assertFalse(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(false, false, true));
        policy.onResizeRpcFinished(130L);

        // Static / zero-timestamp frame on A does not satisfy fence yet; mask keeps waiting.
        assertNull(queueA.ready(0L));
        assertEquals(SplitResizeMaskPolicy.Phase.COMMITTING, policy.phase());
        assertTrue(policy.blocksPaneTouch("win-a"));

        // Interaction grace expires -> A defers interaction (restores touch) while preserving the fence.
        assertTrue(queueA.deferInteraction());
        assertTrue(policy.onWindowCanvasSettled("win-a", 400L));
        long revealDelay = policy.nextRevealDelayMs(400L);
        assertEquals(SplitResizeMaskPolicy.POST_COMMIT_FRAME_SETTLE_MS, revealDelay);
        assertEquals(0L, policy.nextRevealDelayMs(400L + revealDelay));
        assertTrue(policy.beginReveal(commitGen));
        assertFalse(policy.blocksPaneTouch("win-a"));
        assertTrue(policy.finishReveal(commitGen));
        assertEquals(SplitResizeMaskPolicy.Phase.IDLE, policy.phase());

        // Late real matching frame on stable canvas A still commits cleanly after touch was restored.
        assertSame(sizeA, queueA.ready(250L));
        assertFalse(queueA.interactionDeferred());
    }
}
