package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class OpenCanvasPinchGestureTest {
    @Test public void ignoresFewerThanFourFingers() {
        OpenCanvasPinchGesture gesture = new OpenCanvasPinchGesture(2f);
        assertEquals(OpenCanvasPinchGesture.Result.NONE,
                gesture.update(3, new float[]{0, 200, 400}, new float[]{0, 0, 0}));
        assertFalse(gesture.isActive());
    }

    @Test public void detectsFourFingerPinchInOnceAndSpreadOutOnce() {
        OpenCanvasPinchGesture gesture = new OpenCanvasPinchGesture(2f);
        // Start with 4 fingers spaced at radius 300px around (500, 500).
        assertEquals(OpenCanvasPinchGesture.Result.NONE, gesture.update(4,
                new float[]{200, 800, 500, 500}, new float[]{500, 500, 200, 800}));
        assertTrue(gesture.isActive());

        // Pinch inward to radius 180px -> fires PINCH_IN once.
        assertEquals(OpenCanvasPinchGesture.Result.PINCH_IN, gesture.update(4,
                new float[]{320, 680, 500, 500}, new float[]{500, 500, 320, 680}));
        // Continued inward movement does not double-fire.
        assertEquals(OpenCanvasPinchGesture.Result.NONE, gesture.update(4,
                new float[]{400, 600, 500, 500}, new float[]{500, 500, 400, 600}));

        // Reset and test spread outward -> fires SPREAD_OUT once.
        gesture.reset();
        assertEquals(OpenCanvasPinchGesture.Result.NONE, gesture.update(4,
                new float[]{350, 650, 500, 500}, new float[]{500, 500, 350, 650}));
        assertEquals(OpenCanvasPinchGesture.Result.SPREAD_OUT, gesture.update(4,
                new float[]{200, 800, 500, 500}, new float[]{500, 500, 200, 800}));
    }
}
