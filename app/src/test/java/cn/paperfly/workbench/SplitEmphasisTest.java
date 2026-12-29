package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.Arrays;
import static org.junit.Assert.*;
import org.junit.Test;

public class SplitEmphasisTest {
    @Test public void resizingIsTemporaryAndRemovalInvalidatesReturn() {
        AppTarget a=new AppTarget("a/.A"), b=new AppTarget("b/.B"), c=new AppTarget("c/.C");
        WorkspaceCard group = new WorkspaceCard("group",Arrays.asList(a,b,c),a.id,.4f,1);
        SplitEmphasis temp = new SplitEmphasis(group,1);
        assertEquals(.4f,group.weights.get(0),.0001f);
        assertEquals(.73f,temp.enlarged.weights.get(1),.0001f);
        assertEquals(4f/3,temp.enlarged.weights.get(0)/temp.enlarged.weights.get(2),.0001f);
        assertEquals(a.id,temp.returnFocus);
        assertTrue(temp.applies(group.withFocus(b.id)));
        assertFalse(temp.applies(group.withApps(Arrays.asList(a,b),a.id)));
        assertFalse(temp.applies(group.withSplit(.3f,1)));
    }

    @Test public void directedExchangeKeepsZoomAndRestoresFocusByPosition() {
        AppTarget a=new AppTarget("a/.A"), b=new AppTarget("b/.B"), c=new AppTarget("c/.C");
        WorkspaceCard group = new WorkspaceCard("group",Arrays.asList(a,b),a.id,.4f,1);
        SplitEmphasis temp = new SplitEmphasis(group,1);
        WorkspaceCard replaced = new WorkspaceCard("group",Arrays.asList(c,b),c.id,.4f,1);
        SplitEmphasis remapped = temp.afterExchange(replaced);
        assertTrue(remapped.applies(replaced));
        assertEquals(temp.enlarged.weights,remapped.enlarged.weights);
        assertEquals(c.id,remapped.returnFocus);
        assertEquals(replaced.apps,remapped.enlarged.apps);
        assertEquals(b.id,new SplitEmphasis(group.withFocus(b.id),1).afterExchange(replaced).returnFocus);
    }

    @Test public void threePaneEmphasisKeepsPeersAtMinimumLiveEdgeOnInnerScreen() {
        AppTarget a = new AppTarget("a/.A"), b = new AppTarget("b/.B"), c = new AppTarget("c/.C");
        WorkspaceCard equalThree = new WorkspaceCard("group", Arrays.asList(a, b, c), a.id, .5f, 1)
                .withSplit(Arrays.asList(1f / 3f, 1f / 3f, 1f / 3f), 1);

        // Portrait foldable inner screen (1480px card span): peers stay >= 320px while enlarged pane grows meaningfully.
        float innerSpan = 1480f;
        float minPeer = SplitEmphasis.preferredMinPeerPx(innerSpan, 3, 2.625f);
        assertEquals(320f, minPeer, 0.01f);
        assertTrue(SplitEmphasis.canEnlarge(equalThree, 2, innerSpan, minPeer));
        SplitEmphasis inner = new SplitEmphasis(equalThree, 2, innerSpan, minPeer);
        assertTrue(inner.enlarged.weights.get(0) * innerSpan >= 319.5f);
        assertTrue(inner.enlarged.weights.get(1) * innerSpan >= 319.5f);
        assertTrue(inner.enlarged.weights.get(2) > 0.55f);
        assertEquals(1f, inner.enlarged.weights.get(0) + inner.enlarged.weights.get(1) + inner.enlarged.weights.get(2), 1e-4f);

        // Compact tall outer screen (1040x2208): aspect-safe minimum peer preserves full height within 3200px cap.
        float outerSpan = 1040f, outerHeight = 2208f;
        float outerMinPeer = SplitEmphasis.preferredMinPeerPx(outerSpan, outerHeight, 3, 2.625f, CanvasSize.DEFAULT_MAX_EDGE);
        assertTrue(outerMinPeer >= 221f && outerMinPeer < 320f);
        assertTrue(SplitEmphasis.canEnlarge(equalThree, 2, outerSpan, outerMinPeer));
        SplitEmphasis outer = new SplitEmphasis(equalThree, 2, outerSpan, outerMinPeer);
        int peerWidth = (int) Math.floor(outer.enlarged.weights.get(0) * outerSpan);
        assertTrue(outer.enlarged.weights.get(2) > 0.55f);
        ViewportPlanner.Plan peerPlan = ViewportPlanner.plan(
                peerWidth, (int) outerHeight, (int) outerSpan, (int) outerHeight,
                1080, 2208, 420, true, false, "Generic", "fold", 36,
                AppCapabilitySignals.unknown("a/.A", "a"), cn.paperfly.workbench.model.AppDisplayProfile.DEFAULT, null);
        StageLayout.Bounds peerPane = new StageLayout.Bounds(0, 0, peerWidth, outerHeight);
        StageLayout.Bounds fitted = StageLayout.fitCanvas(peerPane, peerPlan.canvas().width, peerPlan.canvas().height);
        assertEquals(outerHeight, fitted.height(), 16f);
    }

    @Test public void verticalAndLegacy1920BudgetSplitsPreserveFullPeerExtent() {
        AppTarget a = new AppTarget("a/.A"), b = new AppTarget("b/.B"), c = new AppTarget("c/.C");
        WorkspaceCard verticalThree = new WorkspaceCard("group", Arrays.asList(a, b, c), a.id, .5f, 2)
                .withSplit(Arrays.asList(1f / 3f, 1f / 3f, 1f / 3f), 2);

        // Vertical 3-pane split (2208 wide x 1040 tall): peers keep aspect-safe height within 3200px cap.
        float minVertical = SplitEmphasis.preferredMinPeerPx(1040f, 2208f, 3, 2.625f, CanvasSize.DEFAULT_MAX_EDGE);
        SplitEmphasis vertical = new SplitEmphasis(verticalThree, 2, 1040f, minVertical);
        int peerHeight = (int) Math.floor(vertical.enlarged.weights.get(0) * 1040f);
        ViewportPlanner.Plan vPlan = ViewportPlanner.plan(
                2208, peerHeight, 2208, 1040,
                2208, 1768, 420, true, false, "Generic", "fold", 36,
                AppCapabilitySignals.unknown("a/.A", "a"), cn.paperfly.workbench.model.AppDisplayProfile.DEFAULT, null);
        StageLayout.Bounds vFitted = StageLayout.fitCanvas(
                new StageLayout.Bounds(0, 0, 2208f, peerHeight), vPlan.canvas().width, vPlan.canvas().height);
        assertEquals(2208f, vFitted.width(), 16f);

        // Legacy 1920px budget fallback on 1480x2208: aspect-safe peer width fits within 1920 cap without vertical shrink.
        WorkspaceCard horizThree = verticalThree.withSplit(Arrays.asList(1f / 3f, 1f / 3f, 1f / 3f), 1);
        float legacyMin = SplitEmphasis.preferredMinPeerPx(1480f, 2208f, 3, 2.625f, 1920);
        assertTrue(legacyMin >= 368f);
        SplitEmphasis legacy = new SplitEmphasis(horizThree, 2, 1480f, legacyMin);
        int legacyPeerW = (int) Math.floor(legacy.enlarged.weights.get(0) * 1480f);
        ViewportPlanner.Plan legacyPlan = ViewportPlanner.plan(
                legacyPeerW, 2208, 1480, 2208,
                1768, 2208, 420, false, false, "Generic", "fold", 36,
                AppCapabilitySignals.unknown("a/.A", "a"), cn.paperfly.workbench.model.AppDisplayProfile.DEFAULT, null);
        assertTrue(legacyPlan.canvas().width >= 320 && legacyPlan.canvas().height <= 1920);
        StageLayout.Bounds lFitted = StageLayout.fitCanvas(
                new StageLayout.Bounds(0, 0, legacyPeerW, 2208f), legacyPlan.canvas().width, legacyPlan.canvas().height);
        assertEquals(2208f, lFitted.height(), 16f);
    }

    @Test public void alreadyNarrowPeerIsNotExpandedAndMaxWeightCannotEnlarge() {
        AppTarget a = new AppTarget("a/.A"), b = new AppTarget("b/.B"), c = new AppTarget("c/.C");
        WorkspaceCard skewed = new WorkspaceCard("group", Arrays.asList(a, b, c), a.id, .5f, 1)
                .withSplit(Arrays.asList(0.15f, 0.55f, 0.30f), 1);
        SplitEmphasis zoomed = new SplitEmphasis(skewed, 2, 1480f, 320f);
        assertEquals(0.15f, zoomed.enlarged.weights.get(0), 1e-4f);
        assertTrue(zoomed.enlarged.weights.get(1) * 1480f >= 319.5f);
        assertTrue(zoomed.enlarged.weights.get(2) > 0.60f);

        WorkspaceCard maxed = skewed.withSplit(Arrays.asList(0.04f, 0.04f, 0.92f), 1);
        assertFalse(SplitEmphasis.canEnlarge(maxed, 2, 1480f, 320f));
    }

    @Test public void refitAcrossFoldTightensPeerFloorsAndClearsWhenSpaceRunsOut() {
        AppTarget a = new AppTarget("a/.A"), b = new AppTarget("b/.B"), c = new AppTarget("c/.C");
        WorkspaceCard equalThree = new WorkspaceCard("group", Arrays.asList(a, b, c), a.id, .5f, 1)
                .withSplit(Arrays.asList(1f / 3f, 1f / 3f, 1f / 3f), 1);

        // Enlarged on wide inner screen (2208px span): peers shrink to ~14.5% (320px).
        float innerMin = SplitEmphasis.preferredMinPeerPx(2208f, 1500f, 3, 2.625f, CanvasSize.DEFAULT_MAX_EDGE);
        SplitEmphasis inner = new SplitEmphasis(equalThree, 2, 2208f, innerMin);
        assertTrue(inner.enlarged.weights.get(0) < 0.16f);

        // Folding to tall narrow outer screen (1040x2208) refits peers up to >= 223px so 3200px cap holds.
        float outerMin = SplitEmphasis.preferredMinPeerPx(1040f, 2208f, 3, 2.625f, CanvasSize.DEFAULT_MAX_EDGE);
        SplitEmphasis folded = inner.refit(1040f, outerMin);
        assertNotNull(folded);
        assertEquals(inner.returnFocus, folded.returnFocus);
        assertEquals(inner.targetIndex, folded.targetIndex);
        int peerWidth = (int) Math.floor(folded.enlarged.weights.get(0) * 1040f);
        assertTrue(peerWidth >= 221);
        ViewportPlanner.Plan peerPlan = ViewportPlanner.plan(
                peerWidth, 2208, 1040, 2208,
                1080, 2208, 420, true, false, "Generic", "fold", 36,
                AppCapabilitySignals.unknown("a/.A", "a"), cn.paperfly.workbench.model.AppDisplayProfile.DEFAULT, null);
        StageLayout.Bounds fitted = StageLayout.fitCanvas(
                new StageLayout.Bounds(0, 0, peerWidth, 2208f), peerPlan.canvas().width, peerPlan.canvas().height);
        assertEquals(2208f, fitted.height(), 16f);

        // Unfolding back to wide inner screen relaxes peers back to 320px and restores full enlargement.
        SplitEmphasis unfolded = folded.refit(2208f, innerMin);
        assertNotNull(unfolded);
        assertEquals(inner.enlarged.weights, unfolded.enlarged.weights);

        // When legacy 1920 cap leaves no room to enlarge a narrow 1040x2208 3-pane card, refit returns null to restore.
        float impossibleMin = SplitEmphasis.preferredMinPeerPx(1040f, 2208f, 3, 2.625f, 1920);
        assertNull(inner.refit(1040f, impossibleMin));
    }
}
