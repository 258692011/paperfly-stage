package cn.paperfly.workbench;

import static cn.paperfly.workbench.OpenCanvasLayout.PeekEdge.*;
import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public final class OpenCanvasPeekGestureTest {
    private final OpenCanvasPeekGesture gesture = new OpenCanvasPeekGesture(16, 2f);
    private final StageLayout.Bounds left = new StageLayout.Bounds(-1000, 0, 200, 800);
    private final StageLayout.Bounds full = new StageLayout.Bounds(0, 0, 1200, 800);

    @Test public void tapWorksOnThumbnailsButDragDoesNot() {
        gesture.begin(NONE, 0, 0, 0);
        gesture.move(5, 3, 120);
        assertTrue(gesture.commit());
        gesture.move(600, 0, 220);
        assertFalse(gesture.dragging());
        assertFalse(gesture.commit());
    }

    @Test public void crossAxisScrollDoesNotTurnIntoTapOrPeek() {
        gesture.begin(RIGHT, 1000, 0, 0);
        gesture.move(997, 30, 15);
        gesture.move(625, 350, 210);
        assertFalse(gesture.dragging());
        assertFalse(gesture.commit());
    }

    @Test public void fastFlickExpiresWhenHeldAndDeliberateReverseCancels() {
        gesture.begin(LEFT, 0, 0, 0);
        gesture.setPath(left, full);
        gesture.move(70, 0, 40);
        assertTrue(gesture.commit());
        gesture.move(70, 0, 200);
        assertFalse(gesture.commit());
        gesture.move(500, 0, 490);
        assertTrue(gesture.commit());
        gesture.move(410, 0, 530);
        assertFalse(gesture.commit());
    }

    @Test public void tabletHasABoundedReachAndCannotPanBeyondTheTarget() {
        gesture.begin(LEFT, 0, 0, 0);
        gesture.setPath(new StageLayout.Bounds(-3000, 0, 80, 800), new StageLayout.Bounds(0, 0, 3080, 800));
        gesture.move(216, 0, 800);
        assertTrue(gesture.commit());
        gesture.move(3080, 0, 1700);
        assertEquals(1f, gesture.progress(), 0f);
        assertEquals(0f, gesture.releaseRate(), 0f);
        gesture.move(-100, 0, 2500);
        assertEquals(0f, gesture.progress(), 0f);
        assertFalse(gesture.commit());
    }

    @Test public void oneMotionPathTracksTheSeamAndPreservesBothCanvasSizes() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a","b"));
        session.applyExpandedCount(1);
        for (boolean portrait : new boolean[]{false,true}) {
            OpenCanvasLayout base = session.layout(portrait ? 1600 : 2400, portrait ? 2400 : 1600, 2f);
            OpenCanvasLayout target = base.focusedOn(1);
            StageLayout.Bounds from = base.screenBounds(1), to = target.screenBounds(1);
            gesture.begin(base.peekEdge(1), 1000, 1000, 0);
            gesture.setPath(from, to);
            gesture.move(portrait ? 1000 : 980, portrait ? 980 : 1000, 35);
            assertEquals(4, gesture.progress() * (portrait ? from.top-to.top : from.left-to.left), .01f);
            gesture.move(portrait ? 1000 : 500, portrait ? 500 : 1000, 300);
            assertTrue(gesture.commit());
            for (int i = 0; i < 2; i++) {
                assertEquals(base.canvasPane(i).width(), target.canvasPane(i).width(), 0f);
                assertEquals(base.canvasPane(i).height(), target.canvasPane(i).height(), 0f);
            }
            assertEquals(0, session.focusedSlot());
        }
    }

    @Test public void panoramicTrioPeekTracksSeamOnCompactPhoneWithZeroCanvasResize() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b", "c"));
        OpenCanvasLayout base = session.layout(1080, 2400, 2.625f);
        OpenCanvasLayout targetRight = base.focusedOn(1);
        gesture.begin(base.peekEdge(1), 1040, 1200, 0);
        gesture.setPath(base.screenBounds(1), targetRight.screenBounds(1));
        gesture.move(700, 1200, 220);
        assertTrue(gesture.dragging());
        assertTrue(gesture.commit());
        for (int i = 0; i < 3; i++) {
            assertEquals(base.canvasPane(i).width(), targetRight.canvasPane(i).width(), 0f);
            assertEquals(base.canvasPane(i).height(), targetRight.canvasPane(i).height(), 0f);
        }

        OpenCanvasLayout targetBottom = base.focusedOn(2);
        gesture.begin(base.peekEdge(2), 540, 2360, 0);
        gesture.setPath(base.screenBounds(2), targetBottom.screenBounds(2));
        gesture.move(540, 1600, 220);
        assertTrue(gesture.dragging());
        assertTrue(gesture.commit());
    }

    @Test public void verticalTravelLeavesTheRightPaneFixedInTheTwoExpandedLayout() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a","b","c"));
        session.applyExpandedCount(2);
        OpenCanvasLayout base = session.layout(2400,1600,2f).focusedOn(0);
        OpenCanvasLayout target = base.focusedOn(1);
        gesture.begin(base.peekEdge(1), 400, 1500, 0);
        gesture.setPath(base.screenBounds(1), target.screenBounds(1));
        gesture.move(390, 900, 480);
        assertTrue(gesture.progress() > 0f && gesture.progress() < 1f);
        StageMotion x = new StageMotion(0), y = new StageMotion(0);
        StageMotion w = new StageMotion(0), h = new StageMotion(0);
        StageLayout.Bounds right = base.screenBounds(2);
        new OpenCanvasPeekGesture.Path(right, target.screenBounds(2))
                .apply(x, y, w, h, gesture.progress(), gesture.releaseRate());
        assertEquals(right.left, x.value, .01);
        assertEquals(right.top, y.value, .01);
        assertEquals(right.height(), h.value, .01);
        assertEquals(0, y.velocity, 0);
    }

    @Test public void interruptedZoomStartsAtVisibleBoundsAndHandsOffWithoutOvershooting() {
        StageLayout.Bounds shown = new StageLayout.Bounds(30, -260, 930, 340);
        gesture.begin(TOP, 400, 0, 0);
        gesture.setPath(shown, full);
        gesture.move(400, 466, 18);
        assertEquals(450f / 460f, gesture.progress(), .0001f);
        StageMotion x = new StageMotion(0), y = new StageMotion(0);
        StageMotion w = new StageMotion(0), h = new StageMotion(0);
        OpenCanvasPeekGesture.Path path = new OpenCanvasPeekGesture.Path(shown, full);
        path.apply(x, y, w, h, 0f, 0f);
        assertEquals(shown.top, y.value, 0);
        path.apply(x, y, w, h, gesture.progress(), gesture.releaseRate());
        assertEquals(790f, y.value + h.value, .01);
        assertEquals(1.5, w.value / h.value, .001);
        assertTrue(w.velocity > 0);
        w.target(full.width());
        for (int i = 0; i < 40; i++) {
            w.step(1d / 60);
            assertTrue(w.value <= full.width());
        }
        assertFalse(w.moving());
    }
}
