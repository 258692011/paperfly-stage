package cn.paperfly.workbench;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class HyperRibbonLiftTest {
    private final HyperRibbonSession session = new HyperRibbonSession();
    private final HyperRibbonLift lift = new HyperRibbonLift();

    private HyperRibbonSession.LayoutSnapshot layout() {
        return session.layout(3200f, 2136f, 2.75f, false);
    }

    @Test public void crossingSlimSeamAloneDoesNotTriggerAReorder() {
        session.sync(Arrays.asList("a", "b", "c"), true);
        HyperRibbonSession.LayoutSnapshot start = layout();
        StageLayout.Bounds a = start.boundsOf("a");
        assertTrue(lift.begin(start, "a", new StageMotion(a.left), new StageMotion(a.top)));
        float toSeam = start.handles.get(1).screenX - (a.left + a.right) * .5f;
        assertFalse(lift.move(toSeam + 9f, 0));
        assertTrue(lift.move(toSeam + 14f, 0));
        assertFalse(lift.move(toSeam - 9f, 0));
        assertTrue(lift.move(toSeam - 14f, 0));
        assertFalse(lift.finish(session, start, true));
    }

    @Test public void nativeShortDragReturnsAndLongerDragInsertsBeforeLeftNeighbour() {
        session.sync(Arrays.asList("c", "a", "b"), true);
        session.setWindowWidth("a", HyperRibbonSession.PRESET_HALF);
        HyperRibbonSession.LayoutSnapshot start = layout();
        StageLayout.Bounds pane = start.boundsOf("a");
        StageMotion x = new StageMotion(pane.left), y = new StageMotion(pane.top);
        assertTrue(lift.begin(start, "a", x, y));
        assertFalse(lift.move(-524, 0));
        assertEquals(pane.left - 524, x.value, .01);
        assertFalse(lift.finish(session, layout(), true));
        assertFalse(lift.active());
        assertTrue(lift.raised("a"));
        lift.settled();
        assertFalse(lift.showing());
        assertEquals(start.order, session.order());

        x.snap(pane.left);
        assertTrue(lift.begin(start, "a", x, y));
        assertTrue(lift.move(-1405, 80));
        assertEquals(pane.top + 80, y.value, .01);
        StageMotion c = new StageMotion(start.boundsOf("c").left);
        StageMotion b = new StageMotion(start.boundsOf("b").left);
        lift.shiftSibling("c", c);
        lift.shiftSibling("b", b);
        assertEquals(c.value + pane.width() + start.gapPx, c.target, .01);
        assertEquals(b.value, b.target, 0);
        assertEquals(start.order, session.order());
        assertTrue(lift.finish(session, layout(), true));
        assertEquals(Arrays.asList("a", "c", "b"), session.order());
        assertEquals(c.target, layout().boundsOf("c").left, .01);
        assertEquals(pane.width(), layout().boundsOf("a").width(), .01);
    }

    @Test public void reversalBeforeReleaseRestoresTargetsWithoutClearingSiblingVelocity() {
        session.sync(Arrays.asList("a", "b", "c"), true);
        HyperRibbonSession.LayoutSnapshot start = layout();
        StageMotion x = new StageMotion(start.boundsOf("a").left);
        StageMotion b = new StageMotion(start.boundsOf("b").left + 3);
        StageMotion c = new StageMotion(start.boundsOf("c").left);
        assertTrue(lift.begin(start, "a", x, new StageMotion(start.top)));
        assertTrue(lift.move(1920, 0));
        lift.shiftSibling("b", b);
        lift.shiftSibling("c", c);
        assertEquals(x.value - 1920 + 3, b.target, .01);
        assertEquals(start.boundsOf("b").left, c.target, .01);
        b.step(.016);
        double velocity = b.velocity;
        assertTrue(velocity < 0);
        assertTrue(lift.move(20, 0));
        lift.shiftSibling("b", b);
        lift.shiftSibling("c", c);
        assertEquals(velocity, b.velocity, 0);
        assertEquals(start.boundsOf("b").left + 3, b.target, .01);
        assertEquals(start.boundsOf("c").left, c.target, .01);
        assertFalse(lift.finish(session, layout(), true));
        assertEquals(start.order, session.order());
    }

    @Test public void pairSwapKeepsBothWidthsAndDoesNotChatterAtBoundary() {
        session.sync(Arrays.asList("a", "b"), true);
        session.setWindowWidth("b", 2f / 3f);
        HyperRibbonSession.LayoutSnapshot start = layout();
        StageLayout.Bounds a = start.boundsOf("a"), b = start.boundsOf("b");
        StageMotion x = new StageMotion(a.left), y = new StageMotion(a.top);
        float half = (b.left + b.right - a.left - a.right) * .25f;
        assertTrue(lift.begin(start, "a", x, y));
        assertFalse(lift.move(half + 2, 0));
        assertTrue(lift.move(half + 32, 0));
        assertFalse(lift.move(half - 2, 0));
        assertTrue(lift.finish(session, layout(), true));
        assertEquals(Arrays.asList("b", "a"), session.order());
        assertEquals(a.width(), layout().boundsOf("a").width(), .01);
        assertEquals(b.width(), layout().boundsOf("b").width(), .01);
    }

    @Test public void catchingAPaneWhileSettlingUsesDisplayedPositionAndPreservesLetterboxing() {
        session.sync(Arrays.asList("a", "b"), true);
        StageMotion x = new StageMotion(360), y = new StageMotion(415);
        x.target(0);
        assertTrue(lift.begin(layout(), "a", x, y));
        assertFalse(lift.move(50, 0));
        assertEquals(410, x.value, 0);
        assertEquals(415, y.value, 0);
        assertTrue(lift.move(500, 0));
        assertEquals(860, x.value, 0);
        assertTrue(lift.finish(session, layout(), true));
    }

    @Test public void cancellationAndGeometryChangesDoNotCommitAnOldSlot() {
        StageMotion x = new StageMotion(0), y = new StageMotion(0);
        session.sync(Collections.singletonList("a"), true);
        assertFalse(lift.begin(layout(), "a", x, y));
        session.sync(Arrays.asList("a", "b"), true);
        assertFalse(lift.begin(layout(), "missing", x, y));
        assertTrue(lift.begin(layout(), "a", x, y));
        assertTrue(lift.move(1200, 0));
        assertFalse(lift.begin(layout(), "b", x, y));
        assertFalse(lift.finish(session, layout(), false));
        assertFalse(lift.finish(session, layout(), true));
        assertTrue(lift.begin(layout(), "a", x, y));
        assertTrue(lift.move(1200, 0));
        session.sync(Arrays.asList("a", "b", "c"), true);
        assertFalse(lift.finish(session, layout(), true));
        assertEquals(Arrays.asList("a", "b", "c"), session.order());
        lift.clear();
        assertFalse(lift.showing());
    }

    @Test public void reachablePartialPaneAcceptsDropButHiddenPaneDoesNot() {
        session.sync(Arrays.asList("a", "b", "c", "d"), true);
        session.setWindowWidth("a", HyperRibbonSession.PRESET_HALF);
        HyperRibbonSession.LayoutSnapshot start = layout();
        assertTrue(start.isPartiallyOffScreen("c"));
        assertFalse(start.isOnScreen("d"));
        StageMotion x = new StageMotion(start.boundsOf("b").left);
        assertTrue(lift.begin(start, "b", x, new StageMotion(start.top)));
        assertTrue(lift.move(1800, 0));
        assertTrue(lift.finish(session, layout(), true));
        assertEquals(Arrays.asList("a", "c", "b", "d"), session.order());
    }

    @Test public void verticalRibbonDragReordersAlongVerticalAxis() {
        session.sync(Arrays.asList("a", "b", "c"), true, false, true);
        session.setWindowWidth("a", HyperRibbonSession.VERTICAL_HALF);
        session.setWindowWidth("b", HyperRibbonSession.VERTICAL_HALF);
        session.setWindowWidth("c", HyperRibbonSession.VERTICAL_HALF);
        HyperRibbonSession.LayoutSnapshot start = layout();
        assertTrue(start.vertical);
        StageMotion ax = new StageMotion(start.boundsOf("a").left);
        StageMotion ay = new StageMotion(start.boundsOf("a").top);
        StageMotion bx = new StageMotion(start.boundsOf("b").left);
        StageMotion by = new StageMotion(start.boundsOf("b").top);
        assertTrue(lift.begin(start, "a", ax, ay));
        assertTrue(lift.move(0, start.boundsOf("b").height() * 0.8f));
        lift.shiftSibling("b", bx, by);
        assertEquals(start.boundsOf("b").left, bx.target, 0.01);
        assertTrue(by.target < start.boundsOf("b").top);
        assertTrue(lift.finish(session, layout(), true));
        assertEquals(Arrays.asList("b", "a", "c"), session.order());
    }

    @Test public void verticalMainAndFullHeightPanesCanDragUpwardWithinTopHandleTravel() {
        float lw = 2400f, lh = 1080f, ld = 3f;
        for (float frac : new float[]{HyperRibbonSession.VERTICAL_MAIN, HyperRibbonSession.PRESET_FULL}) {
            // Centered middle pane (b) drags upward within its available top-handle travel to swap with a
            HyperRibbonSession midSession = new HyperRibbonSession();
            midSession.sync(Arrays.asList("a", "b", "c"), true, false, true);
            midSession.setWindowWidth("a", frac);
            midSession.setWindowWidth("b", frac);
            midSession.setWindowWidth("c", frac);
            midSession.focus("b");
            midSession.scrollToReveal("b", lw, lh, ld, false);
            HyperRibbonSession.LayoutSnapshot midSnap = midSession.layout(lw, lh, ld, false);
            StageLayout.Bounds b = midSnap.boundsOf("b");
            float dotsCenterY = b.top + 12f * ld;
            float usableUpTravel = dotsCenterY - 4f; // stays strictly inside the top screen edge
            HyperRibbonLift midLift = new HyperRibbonLift();
            assertTrue(midLift.begin(midSnap, "b", new StageMotion(b.left), new StageMotion(b.top)));
            assertTrue("frac=" + frac + " must cross upper slot within " + usableUpTravel + "px",
                    midLift.move(0, -usableUpTravel));
            assertTrue(midLift.finish(midSession, midSession.layout(lw, lh, ld, false), true));
            assertEquals(Arrays.asList("b", "a", "c"), midSession.order());

            // Trailing last pane (c) pinned to bottom drags upward to swap with b
            HyperRibbonSession tailSession = new HyperRibbonSession();
            tailSession.sync(Arrays.asList("a", "b", "c"), true, false, true);
            tailSession.setWindowWidth("a", frac);
            tailSession.setWindowWidth("b", frac);
            tailSession.setWindowWidth("c", frac);
            tailSession.focus("c");
            tailSession.scrollToReveal("c", lw, lh, ld, false);
            HyperRibbonSession.LayoutSnapshot tailSnap = tailSession.layout(lw, lh, ld, false);
            StageLayout.Bounds c = tailSnap.boundsOf("c");
            float tailUpTravel = (c.top + 12f * ld) - 4f;
            HyperRibbonLift tailLift = new HyperRibbonLift();
            assertTrue(tailLift.begin(tailSnap, "c", new StageMotion(c.left), new StageMotion(c.top)));
            assertTrue("tail frac=" + frac + " must cross upper slot within " + tailUpTravel + "px",
                    tailLift.move(0, -tailUpTravel));
            assertTrue(tailLift.finish(tailSession, tailSession.layout(lw, lh, ld, false), true));
            assertEquals(Arrays.asList("a", "c", "b"), tailSession.order());
        }
    }
}
