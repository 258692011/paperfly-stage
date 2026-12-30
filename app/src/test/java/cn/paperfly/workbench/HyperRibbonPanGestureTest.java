package cn.paperfly.workbench;

import static cn.paperfly.workbench.HyperRibbonPanGesture.Route.*;
import static cn.paperfly.workbench.StylusInputPolicy.*;
import static org.junit.Assert.*;

import cn.paperfly.workbench.model.MenuPreferences;
import java.util.Arrays;
import org.junit.Test;

public final class HyperRibbonPanGestureTest {
    private final HyperRibbonPanGesture pan = new HyperRibbonPanGesture(10);

    private HyperRibbonPanGesture.Route event(int action, int fingers, boolean enabled) {
        return pan.route(action, fingers, enabled, 0f, 0f, 0f, 0f);
    }

    private void begin() {
        assertEquals(PASS, event(ACTION_DOWN, 1, true));
        assertEquals(PASS, event(ACTION_POINTER_DOWN, 2, true));
        assertFalse(pan.tracking());
        assertEquals(PASS, event(ACTION_POINTER_DOWN, 3, true));
        assertTrue(pan.pending());
    }

    private HyperRibbonPanGesture.Route move(float dx) {
        return pan.route(ACTION_MOVE, 3, true, dx, dx, dx, 0f);
    }

    @Test public void firstStepIncludesSlopThenTracksCentroidAndReversesWithoutJumping() {
        begin();
        assertEquals(PASS, move(-8f));
        assertEquals(CLAIM, pan.route(ACTION_MOVE, 3, true, -21f, -25f, -14f, 4f));
        assertEquals(20f, pan.scrollBy(), .001f);
        assertEquals(MOVE, move(-95f));
        assertEquals(75f, pan.scrollBy(), .001f);
        assertEquals(MOVE, move(-60f));
        assertEquals(-35f, pan.scrollBy(), .001f);
        assertEquals(RELEASE, event(ACTION_POINTER_UP, 3, true));
        assertEquals(CONSUME, event(ACTION_MOVE, 2, true));
        assertEquals(CONSUME, event(ACTION_UP, 1, true));
        assertFalse(pan.tracking());
        begin();
        assertEquals(CLAIM, move(32f));
        assertEquals(-32f, pan.scrollBy(), .001f);
    }

    @Test public void globalDefaultIsOnAndDisabledOrRejectedSequencesPassThrough() {
        assertTrue(MenuPreferences.DEFAULT.touchGesturesEnabled);
        assertEquals(PASS, event(ACTION_POINTER_DOWN, 3, false));
        assertEquals(PASS, move(60f));
        begin();
        assertEquals(PASS, event(ACTION_MOVE, 3, false));
        assertEquals(PASS, move(60f));
        begin();
        assertEquals(PASS, pan.route(ACTION_MOVE, 3, true, 15, 12, 12, -30));
        assertEquals(PASS, move(70));
        begin();
        assertEquals(PASS, pan.route(ACTION_MOVE, 3, true, -60, 0, 60, 1));
        assertEquals(PASS, pan.route(ACTION_MOVE, 3, true, -90, 0, 0, 1));
        assertEquals(PASS, event(ACTION_POINTER_UP, 3, true));
    }

    @Test public void fourthFingerOnlyEntersShortcutsBeforeClaim() {
        begin();
        assertEquals(PASS, event(ACTION_POINTER_DOWN, 4, true));
        assertFalse(pan.tracking());
        begin();
        assertEquals(CLAIM, move(40));
        assertEquals(CANCEL, event(ACTION_POINTER_DOWN, 4, true));
        assertEquals(CONSUME, event(ACTION_POINTER_DOWN, 5, true));
        assertEquals(CONSUME, event(ACTION_POINTER_UP, 5, true));
        assertEquals(CONSUME, event(ACTION_UP, 1, true));
        assertFalse(pan.tracking());
    }

    @Test public void cancelOrHostInterruptionStopsOnceAndProtectsTheRemainingTouches() {
        begin();
        assertEquals(CLAIM, move(60));
        assertEquals(CANCEL, event(ACTION_CANCEL, 3, true));
        assertFalse(pan.tracking());
        begin();
        assertEquals(CLAIM, move(60));
        assertEquals(CANCEL, event(ACTION_MOVE, 3, false));
        assertEquals(CONSUME, event(ACTION_POINTER_UP, 3, true));
        begin(); // A new DOWN also recovers from a dropped terminal UP.
        assertEquals(CLAIM, move(60));
        pan.interrupt();
        assertEquals(CONSUME, move(150));
        assertEquals(CONSUME, event(ACTION_UP, 1, true));
        assertFalse(pan.tracking());
    }

    @Test public void onlyOverflowingHorizontalLayoutsSupportTheGesture() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        assertFalse(HyperRibbonPanGesture.supported(session.layout(2400, 1600, 2, false)));
        session.sync(Arrays.asList("a", "b", "c"), true, false, true);
        assertFalse(HyperRibbonPanGesture.supported(session.layout(2400, 1600, 2, true)));
        session.sync(Arrays.asList("a", "b", "c"), true);
        session.setWindowWidth("b", HyperRibbonSession.PRESET_HALF);
        assertTrue(HyperRibbonPanGesture.supported(session.layout(2400, 1600, 2, false)));
        session.setWindowWidth("a", HyperRibbonSession.MIN_WIDTH_FRAC);
        session.setWindowWidth("b", HyperRibbonSession.MIN_WIDTH_FRAC);
        assertFalse(HyperRibbonPanGesture.supported(session.layout(2400, 1600, 2, false)));
    }

    @Test public void fastReleaseCannotCoastPastTheMiddleOfThreeDefaultPhonePanes() {
        assertEquals(0f, HyperRibbonPanGesture.releaseVelocity(900f, 1120, 80), 0f);
        assertEquals(-750f, HyperRibbonPanGesture.releaseVelocity(-750f, 1120, 10), 0f);
        for (int sign : new int[]{-1, 1}) {
            HyperRibbonSession session = new HyperRibbonSession();
            session.sync(Arrays.asList("a", "b", "c"), false, true);
            session.scrollToReveal(sign > 0 ? "c" : "a", 1120, 2100, 3, false);
            session.scrollBy(-sign * 572, 1120, 2100, 3, false);
            HyperRibbonSession.Fling fling = new HyperRibbonSession.Fling();
            assertTrue(fling.start(HyperRibbonPanGesture.releaseVelocity(sign * 12000, 1120, 1), 0L));
            for (long i = 1; i < 200 && fling.running(); i++) {
                session.scrollBy(fling.step(i * 16_666_667L), 1120, 2100, 3, false);
            }
            assertFalse(fling.running());
            assertEquals("b", session.snapToNearestMainWindow(1120, 2100, 3, false));
        }
    }

    @Test public void dragMovesTheWholeStripAndPreservesTheWindowOrderAndWidths() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("first", "middle", "last"), false, true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(1000, 2100, 3, false);
        begin();
        assertEquals(CLAIM, move(-550));
        assertTrue(session.scrollBy(pan.scrollBy(), 1000, 2100, 3, false));
        HyperRibbonSession.LayoutSnapshot after = session.layout(1000, 2100, 3, false);
        assertEquals(start.order, after.order);
        for (String id : start.order) {
            assertEquals(start.boundsOf(id).left - 550, after.boundsOf(id).left, .001f);
            assertEquals(start.boundsOf(id).width(), after.boundsOf(id).width(), .001f);
        }
        assertEquals("middle", session.snapToNearestMainWindow(1000, 2100, 3, false));
    }
}
