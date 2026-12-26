package cn.paperfly.workbench.external;

import static org.junit.Assert.*;
import org.junit.Test;

public final class PinchGeometryTest {
    @Test public void oppositeFingerMotionKeepsTheCursorCentered() {
        PinchGeometry geometry = new PinchGeometry();
        assertTrue(geometry.start(640, 360, 0, 0, 1280, 720));
        float base = geometry.dx;
        assertTrue(base > 0);
        geometry.move(2);
        assertEquals(2 * base, geometry.dx, .001f);
        assertEquals(0, geometry.dy, 0);
        assertEquals(640, geometry.x, 0);
        assertEquals(360, geometry.y, 0);
        geometry.move(.5f);
        assertEquals(base / 2, geometry.dx, .001f);
    }

    @Test public void prefersVerticalAxisNearLeftEdge() {
        PinchGeometry geometry = new PinchGeometry();
        assertTrue(geometry.start(31, 480, 30, 80, 800, 870));
        assertEquals(0f, geometry.dx, 0);
        assertTrue(geometry.dy > 0f);
        assertEquals(31, geometry.x, 0);
        assertEquals(480, geometry.y, 0);
    }

    @Test public void extremeScalesStayWithinCroppedAppAndDoNotEscapeAtCorners() {
        PinchGeometry geometry = new PinchGeometry();
        for (int x : new int[]{30, 400, 749}) {
            for (int y : new int[]{40, 400, 909}) {
                assertTrue(geometry.start(x, y, 30, 40, 750, 910));
                for (float scale : new float[]{.001f, .5f, 1, 2, 100}) {
                    geometry.move(scale);
                    assertTrue(geometry.x - geometry.dx >= 30);
                    assertTrue(geometry.x + geometry.dx < 750);
                    assertTrue(geometry.y - geometry.dy >= 40);
                    assertTrue(geometry.y + geometry.dy < 910);
                    assertTrue(geometry.dx + geometry.dy > 0);
                }
            }
        }
    }

    @Test public void rejectsInvalidOrClippedCursorAndUnusableBounds() {
        PinchGeometry geometry = new PinchGeometry();
        assertFalse(geometry.start(Float.NaN, 4, 0, 0, 1024, 768));
        assertFalse(geometry.start(640, 320, 0, 0, 640, 640));
        assertFalse(geometry.start(12, 5, 20, 0, 640, 640));
        assertFalse(geometry.start(5, 5, 0, 0, 24, 24));
    }
}
