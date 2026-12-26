package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class HyperQuickNavMathTest {
    private static HyperRibbonSession.LayoutSnapshot ribbon(List<String> ids, float w, float h, float density, float scrollX) {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(ids, w >= h);
        if (scrollX > 0f) {
            session.setScrollX(scrollX, w, h, density, false);
        }
        return session.layout(w, h, density, false);
    }

    private static List<String> ids(int count) {
        List<String> list = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) list.add("w" + i);
        return list;
    }

    @Test
    public void scrubEligibilityRequiresScrollableRibbon() {
        HyperRibbonSession.LayoutSnapshot pair = ribbon(Arrays.asList("a", "b"), 2400f, 1500f, 2f, 0f);
        assertFalse(HyperQuickNavMath.canScrub(pair));
        assertTrue(HyperQuickNavMath.canFoldOverview(pair));

        HyperRibbonSession.LayoutSnapshot single = ribbon(Collections.singletonList("a"), 2400f, 1500f, 2f, 0f);
        assertFalse(HyperQuickNavMath.canScrub(single));
        assertFalse(HyperQuickNavMath.canFoldOverview(single));

        HyperRibbonSession.LayoutSnapshot six = ribbon(ids(6), 2400f, 1500f, 2f, 0f);
        assertTrue(HyperQuickNavMath.canScrub(six));
        assertTrue(HyperQuickNavMath.canFoldOverview(six));
    }

    @Test
    public void scrubIsMonotonicZeroJumpAndReachesBothEndsAcrossAllAnchorsAndStartScrolls() {
        float vw = 2400f, vh = 1500f, density = 2f;
        HyperRibbonSession.LayoutSnapshot maxSnap = ribbon(ids(6), vw, vh, density, 99999f);
        float maxScroll = maxSnap.maxScroll;
        assertTrue(maxScroll > 100f);

        float[] startFracs = {0f, 0.35f, 0.5f, 0.75f, 1f};
        float[] startFingerXs = {64f, 600f, 1200f, 2336f};
        for (float frac : startFracs) {
            HyperRibbonSession.LayoutSnapshot snap = ribbon(ids(6), vw, vh, density, maxScroll * frac);
            for (float anchorX : startFingerXs) {
                HyperQuickNavMath.ScrubTrack track = new HyperQuickNavMath.ScrubTrack(
                        snap, anchorX, 1380f, 1460f, anchorX, density);

                // Zero jump on activation.
                assertEquals(snap.scrollX, track.scrollForFingerX(anchorX), 0.01f);

                // Strictly non-decreasing across the full viewport width (never jumps backwards!).
                float prev = -1f;
                for (float x = 0f; x <= vw; x += 24f) {
                    float cur = track.scrollForFingerX(x);
                    assertTrue("Non-monotonic at frac=" + frac + " anchor=" + anchorX + " x=" + x
                            + " prev=" + prev + " cur=" + cur, cur >= prev - 0.001f);
                    prev = cur;
                }

                // Reaches both 0 and maxScroll at viewport edges.
                assertEquals(0f, track.scrollForFingerX(track.usableLeft), 0.5f);
                assertEquals(maxScroll, track.scrollForFingerX(track.usableRight), 0.5f);

                // Dragging right from left edge at maxScroll never drops backwards.
                if (frac == 1f && anchorX == 64f) {
                    assertEquals(maxScroll, track.scrollForFingerX(82f), 0.01f);
                    assertEquals(maxScroll, track.scrollForFingerX(136f), 0.01f);
                    assertEquals(maxScroll, track.scrollForFingerX(800f), 0.01f);
                }
            }
        }
    }

    @Test
    public void scrubPlacesPreviewAboveBottomMenuAndBelowTopMenu() {
        HyperRibbonSession.LayoutSnapshot snap = ribbon(ids(4), 2400f, 1500f, 2f, 0f);
        HyperQuickNavMath.ScrubTrack bottomTrack = new HyperQuickNavMath.ScrubTrack(
                snap, 64f, 1380f, 1460f, 64f, 2f);
        assertTrue(bottomTrack.boxBottom < 1380f);
        assertTrue(bottomTrack.boxTop > snap.top);

        HyperQuickNavMath.ScrubTrack topTrack = new HyperQuickNavMath.ScrubTrack(
                snap, 64f, 40f, 120f, 64f, 2f);
        assertTrue("Expected preview below top-anchored menu", topTrack.boxTop >= 120f);
        assertTrue(topTrack.boxBottom <= snap.bottom);
    }

    @Test
    public void foldOverviewShowsSixWindowsInOneLandscapeRowAndHitsCorrectCard() {
        HyperRibbonSession.LayoutSnapshot snap = ribbon(ids(6), 2400f, 1500f, 2f, 99999f);
        HyperQuickNavMath.FoldOverview overview = HyperQuickNavMath.foldOverview(snap, "w6", 2f);

        assertEquals(6, overview.cards.size());
        assertEquals(6, overview.columns);
        assertEquals(1, overview.rows);

        HyperQuickNavMath.FoldCard first = overview.cards.get(0);
        HyperQuickNavMath.FoldCard last = overview.cards.get(5);
        assertEquals("w1", first.windowId);
        assertFalse(first.focused);
        assertEquals("w6", last.windowId);
        assertTrue(last.focused);
        assertTrue(last.onScreen);

        assertAllCardsInsidePanelAndViewport(overview, 2400f, 1500f);
        for (int i = 1; i < overview.cards.size(); i++) {
            assertTrue(overview.cards.get(i).left > overview.cards.get(i - 1).right);
        }

        HyperQuickNavMath.FoldCard hit = overview.hitCard(
                (first.left + first.right) * 0.5f, (first.top + first.bottom) * 0.5f);
        assertNotNull(hit);
        assertEquals("w1", hit.windowId);
        assertNull(overview.hitCard(overview.panelLeft - 10f, overview.panelTop - 10f));
    }

    @Test
    public void foldOverviewWrapsPortraitSixWindowsIntoTwoRowsOfThree() {
        HyperRibbonSession.LayoutSnapshot snap = ribbon(ids(6), 1080f, 2340f, 3f, 0f);
        HyperQuickNavMath.FoldOverview overview = HyperQuickNavMath.foldOverview(snap, "w1", 3f);

        assertEquals(6, overview.cards.size());
        assertEquals(3, overview.columns);
        assertEquals(2, overview.rows);
        assertTrue(overview.cards.get(3).top > overview.cards.get(0).bottom);
        assertAllCardsInsidePanelAndViewport(overview, 1080f, 2340f);
    }

    @Test
    public void foldOverviewNeverOverflowsCompactOrExtremeMultiWindowViewports() {
        // 320x240 dp landscape viewport with 12 windows (the exact reviewer edge case).
        HyperRibbonSession.LayoutSnapshot small12 = ribbon(ids(12), 640f, 480f, 2f, 0f);
        HyperQuickNavMath.FoldOverview ovSmall12 = HyperQuickNavMath.foldOverview(small12, "w1", 2f);
        assertEquals(12, ovSmall12.cards.size());
        assertAllCardsInsidePanelAndViewport(ovSmall12, 640f, 480f);

        // Narrow split portrait viewport with 16 windows.
        HyperRibbonSession.LayoutSnapshot narrow16 = ribbon(ids(16), 720f, 1280f, 3f, 0f);
        HyperQuickNavMath.FoldOverview ovNarrow16 = HyperQuickNavMath.foldOverview(narrow16, "w8", 3f);
        assertEquals(16, ovNarrow16.cards.size());
        assertAllCardsInsidePanelAndViewport(ovNarrow16, 720f, 1280f);
    }

    private static void assertAllCardsInsidePanelAndViewport(
            HyperQuickNavMath.FoldOverview overview, float vw, float vh) {
        assertTrue(overview.panelLeft >= 0f);
        assertTrue(overview.panelTop >= 0f);
        assertTrue(overview.panelRight <= vw + 0.5f);
        assertTrue(overview.panelBottom <= vh + 0.5f);
        for (HyperQuickNavMath.FoldCard c : overview.cards) {
            assertTrue("card width > 0", c.width() > 0f);
            assertTrue("card height > 0", c.height() > 0f);
            assertTrue("card left inside panel", c.left >= overview.panelLeft - 0.5f);
            assertTrue("card right inside panel", c.right <= overview.panelRight + 0.5f);
            assertTrue("card top inside panel", c.top >= overview.panelTop + overview.headerHeight - 0.5f);
            assertTrue("card bottom inside panel", c.bottom <= overview.panelBottom + 0.5f);
        }
    }
}
