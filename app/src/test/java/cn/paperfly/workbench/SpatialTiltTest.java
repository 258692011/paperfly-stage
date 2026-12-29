package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SpatialTiltTest {
    private final SpatialTilt tilt = new SpatialTilt();
    private final SpatialCanvasSession board = new SpatialCanvasSession();
    private long time = 10_000_000_000_000L;

    private void hold(int rotation, float x, float y, float z) {
        for (int i = 0; i < 18; i++) tilt.sample(time += 20_000_000L, rotation, x, y, z);
    }

    private void prepare() {
        board.viewport(1500, 1000);
        board.put("a", "A", 1000, 1000);
        board.put("b", "B", 1000, 1000);
    }

    @Test public void horizontalMotionTracksTheScreenInAllFourRotations() {
        prepare();
        float[][] right = {{-3, 0}, {0, 3}, {3, 0}, {0, -3}};
        for (int rotation = 0; rotation < 4; rotation++) {
            hold(rotation, 0, 0, 9.81f);
            assertFalse(tilt.moving(time));
            hold(rotation, right[rotation][0], right[rotation][1], 9.3f);
            assertTrue(tilt.moving(time));
            float before = board.centerX();
            assertTrue(tilt.advance(board, 16_000_000L));
            assertTrue(board.centerX() > before);
            assertEquals(0, board.centerY(), .001f);
        }
    }

    @Test public void uprightPhonePitchesInBothDirectionsAndStopsAtRest() {
        prepare();
        hold(0, 0, 9.81f, 0);
        hold(0, 0, 9.3f, 3);
        assertTrue(tilt.advance(board, 16_000_000L));
        float up = board.centerY();
        assertTrue(up < 0);
        hold(0, 0, 9.3f, -3);
        assertTrue(tilt.advance(board, 16_000_000L));
        assertTrue(board.centerY() > up);
        tilt.sample(time += 20_000_000L, 0, 0, 9.81f, 0);
        assertFalse(tilt.moving(time));
        assertFalse(tilt.advance(board, 16_000_000L));
    }

    @Test public void jitterOutliersAndStaleSamplesDoNotMoveCamera() {
        hold(0, .1f, 6, 7.7f);
        hold(0, -.3f, 6.2f, 7.5f);
        hold(0, Float.NaN, 0, 0);
        hold(0, 0, 0, 0);
        hold(0, 15, 0, 0);
        hold(0, -4, 6, 6.7f);
        assertFalse(tilt.moving(time));
        hold(0, 0, 6, 7.7f);
        assertTrue(tilt.moving(time));
        assertFalse(tilt.moving(time + 300_000_000L));
        tilt.reset();
        hold(0, 0, 6, 7.7f);
        assertFalse(tilt.moving(time));
    }

    @Test public void speedIsFrameRateIndependentAndDiagonalStallsAreBounded() {
        prepare();
        hold(0, 0, 0, 9.8f);
        hold(0, -4, 4, 8);
        assertTrue(tilt.advance(board, 20_000_000L));
        float first = board.centerX();
        assertEquals(first, board.centerY(), .01f);
        assertTrue(tilt.advance(board, 10_000_000L));
        assertTrue(tilt.advance(board, 10_000_000L));
        assertEquals(2 * first, board.centerX(), .01f);
        assertTrue(tilt.advance(board, 600_000_000L));
        assertEquals(4 * first, board.centerX(), .01f);
        assertEquals(108, Math.hypot(board.centerX(), board.centerY()), .01);
    }

    @Test public void physicalQuarterTurnDoesNotPanBeforeTheDisplayCatchesUp() {
        hold(0, 0, 9.81f, 0);
        hold(0, 9.81f, 0, 0);
        assertFalse(tilt.moving(time));
        hold(0, 3, 9.3f, 0);
        assertFalse(tilt.moving(time));
        hold(0, 0, 9.81f, 0);
        hold(0, 3, 9.3f, 0);
        assertTrue(tilt.moving(time));
        tilt.sample(time += 20_000_000L, 0, 9.81f, 0, 0);
        assertFalse(tilt.moving(time));
        hold(1, 9.81f, 0, 0);
        assertFalse(tilt.moving(time));
        hold(1, 9.3f, 3, 0);
        assertTrue(tilt.moving(time));
    }

    @Test public void cameraMovesInPixelsWithoutAlteringZoomLayoutOrFocus() {
        assertFalse(board.panByTilt(20, 20));
        prepare();
        board.fly(0, 0, 2f, false);
        board.project(false);
        SpatialCanvasSession.Tile a = board.get("a");
        float left = a.left, top = a.top, size = a.width;
        assertTrue(board.panByTilt(40, -60));
        board.project(true);
        assertEquals(left - 40, a.left, .01f);
        assertEquals(top + 60, a.top, .01f);
        assertEquals("a", board.focusedId());
        assertEquals(0, a.x, 0);
        assertEquals(0, a.y, 0);
        assertEquals(size, a.width, 0);
        assertEquals(2, board.zoom(), .001f);
        assertTrue(board.panByTilt(10000, 0));
        assertFalse(board.panByTilt(1, 0));
        float edge = board.centerX();
        board.gesture(0, 0, -200, 0, 1f);
        assertEquals(edge + 100, board.centerX(), .01f);
        assertFalse(board.panByTilt(50, 0));
        assertTrue(board.panByTilt(-10, 0));
        assertEquals(edge + 95, board.centerX(), .01f);
    }

    @Test public void holdingAtEdgeDoesNotRequestMoreFramesUntilDirectionChanges() {
        prepare();
        hold(0, 0, 0, 9.81f);
        hold(0, -3, 0, 9.3f);
        board.panByTilt(5000, 0);
        assertFalse(tilt.advance(board, 16_000_000L));
        hold(0, -3, 0, 9.3f);
        assertFalse(tilt.moving(time));
        hold(0, 3, 0, 9.3f);
        assertTrue(tilt.moving(time));
        assertTrue(tilt.advance(board, 16_000_000L));
    }
}
