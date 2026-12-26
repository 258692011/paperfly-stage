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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class HyperDockInsertTest {
    private static final float W = 3200f, H = 2136f, D = 2.75f;
    private final HyperRibbonSession live = new HyperRibbonSession();
    private final HyperDockInsert drop = new HyperDockInsert();

    private HyperRibbonSession.LayoutSnapshot begin(boolean adding) {
        HyperRibbonSession.LayoutSnapshot start = live.layout(W, H, D, false);
        drop.begin(live, start, D, false, adding);
        return start;
    }

    private static void sameBounds(StageLayout.Bounds expected, StageLayout.Bounds actual) {
        assertEquals(expected.left, actual.left, .01f);
        assertEquals(expected.right, actual.right, .01f);
        assertEquals(expected.top, actual.top, .01f);
        assertEquals(expected.bottom, actual.bottom, .01f);
    }

    @Test public void dropInTheSeamProjectsThreeEqualPanesAndDoesNotChangeTheLivePair() {
        for (float fraction : new float[] {1f / 3f, .5f, 2f / 3f}) {
            live.sync(Arrays.asList("a", "b"), true);
            live.setWindowWidth("a", fraction);
            live.focus("b");
            HyperRibbonSession.LayoutSnapshot start = begin(true);
            float x = start.handles.get(0).screenX;
            assertTrue(drop.move(start, x, 900));
            StageLayout.Bounds target = drop.target();
            StageLayout.Bounds a = drop.presentation("a"), b = drop.presentation("b");
            assertEquals(960, a.width(), .01f);
            assertEquals(960, b.width(), .01f);
            assertEquals(960, target.width(), .01f);
            assertTrue(a.right < target.left && target.right < b.left);
            assertFalse(drop.move(start, x + 15, 890));
            assertSame(target, drop.target());
            assertSame(start, live.layout(W, H, D, false));
            assertEquals(Arrays.asList("a", "b"), live.order());
            assertEquals(fraction, live.widthFraction("a"), .001f);
            assertEquals("b", live.focusedWindowId());
            int index = drop.finish(start, x, 900);
            assertEquals(1, index);
            assertFalse(drop.previewing());
            live.sync(Arrays.asList("a", "b", "c"), true);
            live.moveToIndex("c", index);
            HyperRibbonSession.LayoutSnapshot result = live.layout(W, H, D, false);
            assertEquals(Arrays.asList("a", "c", "b"), result.order);
            sameBounds(target, result.boundsOf("c"));
            sameBounds(a, result.boundsOf("a"));
            sameBounds(b, result.boundsOf("b"));
            drop.covering(false);
        }
    }

    @Test public void finalPositionWinsAndCentresHaveHysteresis() {
        live.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot start = begin(true);
        float centre = start.boundsOf("a").width() * .5f;
        assertTrue(drop.move(start, 50, 800));
        assertTrue(drop.target().right < drop.presentation("a").left);
        assertFalse(drop.move(start, centre + 2, 800));
        assertTrue(drop.move(start, centre + 60, 800));
        assertTrue(drop.target().left > drop.presentation("a").right);
        assertFalse(drop.move(start, centre - 2, 800));
        assertEquals(2, drop.finish(start, W - 5, 800));
        begin(true);
        assertEquals(0, drop.finish(start, 5, 800));
    }

    @Test public void coverFirstMoveBeforeDockExitAndClearOnCancel() {
        live.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot start = begin(true);
        assertFalse(drop.move(start, W / 2f, H - 10));
        assertTrue(drop.arming());
        assertTrue(drop.covering(false));
        assertNull(drop.target());
        drop.clear();
        assertFalse(drop.covering(false));
        begin(false);
        assertFalse(drop.arming());
        assertFalse(drop.covering(true));
    }

    @Test public void dragExitCancelAndStaleLayoutCannotLeaveAnInsertion() {
        live.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot start = begin(true);
        assertTrue(drop.move(start, W / 2f, 700));
        assertTrue(drop.covering(false));
        assertTrue(drop.move(start, W / 2f, H - 1));
        assertNull(drop.target());
        assertNull(drop.presentation("a"));
        assertTrue(drop.covering(true));
        assertFalse(drop.covering(false));
        assertTrue(drop.move(start, W / 2f, 700));
        assertTrue(drop.clear());
        assertFalse(drop.clear());
        assertEquals(-1, drop.finish(start, W / 2f, 700));
        assertSame(start, live.layout(W, H, D, false));
        begin(true);
        drop.move(start, W / 2f, 700);
        live.moveToIndex("b", 0);
        assertEquals(-1, drop.finish(live.layout(W, H, D, false), W / 2f, 700));
        assertFalse(drop.previewing());
        assertEquals(Arrays.asList("b", "a"), live.order());
        begin(true);
        assertEquals(-1, drop.finish(live.layout(H, W, D, false), 100, 100));
        begin(true);
        assertEquals(-1, drop.finish(live.layout(W, H, D, false), -1, 120));
    }

    @Test public void existingAppOnlySwitchesAndFirstAdditionUsesPickerSlot() {
        live.sync(Collections.singletonList("a"), true);
        HyperRibbonSession.LayoutSnapshot start = begin(true);
        assertFalse(drop.move(start, W / 4, 400));
        assertSame(start.addSlot, drop.target());
        assertFalse(drop.previewing());
        assertEquals(1, drop.finish(start, 250, 400));
        live.sync(Arrays.asList("a", "b", "c"), true);
        start = begin(false);
        assertFalse(drop.move(start, 120, 500));
        assertFalse(drop.previewing());
        assertNull(drop.presentation("a"));
        assertEquals("切换到此应用", drop.label());
        assertSame(start, live.layout(W, H, D, false));
        assertTrue(drop.finish(start, 240, 500) >= 0);
        assertEquals(Arrays.asList("a", "b", "c"), live.order());
    }

    @Test public void portraitAndScrolledRibbonMatchCommittedBoundsIncludingReveal() {
        for (boolean portrait : new boolean[] {false, true}) {
            live.clear();
            float w = portrait ? H : W, h = portrait ? W : H;
            List<String> order = new ArrayList<>(Arrays.asList("dock-insert", "b", "c"));
            live.sync(order, !portrait);
            live.setWindowWidth("dock-insert", HyperRibbonSession.PRESET_WIDE);
            live.setWindowWidth("b", HyperRibbonSession.PRESET_HALF);
            live.setWindowWidth("c", HyperRibbonSession.PRESET_WIDE);
            live.scrollToReveal("c", w, h, D, true);
            HyperRibbonSession.LayoutSnapshot start = live.layout(w, h, D, true);
            drop.begin(live, start, D, true, true);
            float seam = start.boundsOf("c").left - start.gapPx * .5f;
            assertTrue(drop.move(start, seam, 460));
            StageLayout.Bounds incoming = drop.target();
            StageLayout.Bounds c = drop.presentation("c");
            assertTrue(incoming.left >= 0 && incoming.right <= w);
            assertSame(start, live.layout(w, h, D, true));
            int index = drop.finish(start, seam, 460);
            assertEquals(2, index);
            order.add("d");
            live.sync(order, !portrait);
            live.moveToIndex("d", index);
            live.scrollToReveal("d", w, h, D, true);
            HyperRibbonSession.LayoutSnapshot result = live.layout(w, h, D, true);
            sameBounds(incoming, result.boundsOf("d"));
            sameBounds(c, result.boundsOf("c"));
        }
    }

    @Test public void verticalRibbonInsertUsesVerticalSlotCentersAndMatchesCommittedBounds() {
        List<String> order = new ArrayList<>(Arrays.asList("a", "b"));
        live.sync(order, true, false, true);
        live.setWindowWidth("a", HyperRibbonSession.VERTICAL_HALF);
        live.setWindowWidth("b", HyperRibbonSession.VERTICAL_HALF);
        HyperRibbonSession.LayoutSnapshot start = live.layout(W, H, D, true);
        assertTrue(start.vertical);
        drop.begin(live, start, D, true, true);
        float midSeamY = (start.boundsOf("a").bottom + start.boundsOf("b").top) * 0.5f;
        assertTrue(drop.move(start, W * 0.5f, midSeamY));
        StageLayout.Bounds incoming = drop.target();
        assertNotNull(incoming);
        assertEquals(0f, incoming.left, 0f);
        assertEquals(W, incoming.right, 0f);
        int index = drop.finish(start, W * 0.5f, midSeamY);
        assertEquals(1, index);
        order.add("c");
        live.sync(order, true, false, true);
        live.moveToIndex("c", index);
        live.scrollToReveal("c", W, H, D, true);
        HyperRibbonSession.LayoutSnapshot result = live.layout(W, H, D, true);
        sameBounds(incoming, result.boundsOf("c"));
    }
}
