package cn.paperfly.workbench.external;

import android.view.InputDevice;
import android.view.MotionEvent;

import org.junit.Test;

import static org.junit.Assert.*;

public class MousePointerTest {
    private final MousePointer pointer = new MousePointer();

    @Test public void singleMouseAcceptsKnownAuxiliaryBitsOnly() {
        int mouse = InputDevice.SOURCE_MOUSE;
        int tool = MotionEvent.TOOL_TYPE_MOUSE;
        assertTrue(ExternalPointerTarget.mouseSource(mouse, tool, 1));
        assertTrue(ExternalPointerTarget.mouseSource(mouse | InputDevice.SOURCE_TOUCHPAD, tool, 1));
        assertTrue(ExternalPointerTarget.mouseSource(mouse | InputDevice.SOURCE_KEYBOARD,
                MotionEvent.TOOL_TYPE_UNKNOWN, 1));
        assertFalse(ExternalPointerTarget.mouseSource(mouse, MotionEvent.TOOL_TYPE_FINGER, 1));
        assertFalse(ExternalPointerTarget.mouseSource(mouse, MotionEvent.TOOL_TYPE_STYLUS, 1));
        assertFalse(ExternalPointerTarget.mouseSource(mouse, tool, 2));
        assertFalse(ExternalPointerTarget.mouseSource(mouse | InputDevice.SOURCE_GAMEPAD, tool, 1));
        assertFalse(ExternalPointerTarget.mouseSource(InputDevice.SOURCE_TOUCHSCREEN, tool, 1));
    }

    @Test public void enterAndItsDuplicateMoveAreOneSampleEvenAtTheHostEdge() {
        pointer.configure(1920, 1080, 1.15f);
        pointer.start(7, 300, 100);
        assertFalse(pointer.duplicateHover(MotionEvent.ACTION_HOVER_ENTER, 17, 999, 600));
        pointer.sample(7, 999, 600, 8, 4, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertTrue(pointer.duplicateHover(MotionEvent.ACTION_HOVER_MOVE, 17, 999, 600));
        assertFalse(pointer.duplicateHover(MotionEvent.ACTION_HOVER_MOVE, 18, 999, 600));
        pointer.sample(7, 999, 600, 8, 4, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(316, pointer.x, 0);
        assertEquals(108, pointer.y, 0);
    }

    @Test public void buttonsDoNotReplayMovementAndDragCanLoseRelativeAxes() {
        pointer.configure(1920, 1080, 1.15f);
        pointer.start(7, 300, 100);
        pointer.sample(7, 500, 400, 10, 20, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(7, 500, 400, 10, 20, 1000, 800, MotionEvent.ACTION_DOWN);
        assertEquals(310, pointer.x, 0);
        assertEquals(120, pointer.y, 0);
        pointer.sample(7, 510, 390, 0, 0, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, Float.NaN, 40, 0, 0, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(7, 510, 390, Float.NaN, Float.POSITIVE_INFINITY, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(320, pointer.x, 0);
        assertEquals(110, pointer.y, 0);
    }

    @Test public void interpolatedDragMovesOnceAndEachPinnedAxisStillTravels() {
        pointer.configure(1920, 1080, 1.15f);
        pointer.start(7, 400, 300);
        pointer.sample(7, 990, 400, 0, 0, 1000, 800, MotionEvent.ACTION_DOWN);
        pointer.sample(7, 993, 405, 9, 10, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, 999, 410, 9, 10, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, 999, 412, 8, 5, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, 996, 411, -3, -1, 1000, 800, MotionEvent.ACTION_MOVE);
        assertEquals(414, pointer.x, 0);
        assertEquals(311, pointer.y, 0);
    }

    @Test public void mouseEventsReserveZeroForTrackpadDragsAndPreserveOtherIds() {
        assertEquals(-1, ExternalPointerTarget.mouseDeviceId(0));
        assertEquals(-1, ExternalPointerTarget.mouseDeviceId(-1));
        assertEquals(49, ExternalPointerTarget.mouseDeviceId(49));
    }

    @Test public void relativeTravelIsIsotropicAndConsumesEveryBatchedSample() {
        pointer.configure(1920, 1080, 1.15f);
        pointer.start(4, 200, 300);
        pointer.sample(4, 1279, 719, 4, 4, 1280, 720, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(4, 1279, 719, 1.25f, 1.25f, 1280, 720, MotionEvent.ACTION_HOVER_MOVE);
        // Button transition at the pinned local edge must not teleport the pointer.
        pointer.sample(4, 1279, 719, 0, 0, 1280, 720, MotionEvent.ACTION_DOWN);
        assertEquals(205.25f, pointer.x, .001f);
        assertEquals(305.25f, pointer.y, .001f);
    }

    @Test public void sensitivityAndReversalApplyImmediatelyWithNoOvershoot() {
        pointer.configure(1920, 1080, .85f);
        pointer.start(2, 1900, 0);
        pointer.sample(2, 50, 50, 100, -10, 400, 900, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(1919, pointer.x, 0);
        assertEquals(0, pointer.y, 0);
        pointer.sample(2, 49, 51, -1, 1, 400, 900, MotionEvent.ACTION_HOVER_MOVE);
        float slow = pointer.y;
        assertTrue(slow > 0 && slow < 1);
        pointer.configure(1920, 1080, 1.55f);
        pointer.sample(2, 48, 52, -1, 1, 400, 900, MotionEvent.ACTION_HOVER_MOVE);
        assertTrue(pointer.y - slow > 1);
        assertEquals(1919, pointer.x + pointer.y, .001f);
    }

    @Test public void absoluteFallbackReanchorsAfterSwitchAndReachesAllEdges() {
        pointer.configure(3408, 2272, 1.15f);
        pointer.start(2, 1740, 800);
        pointer.sample(2, 0, 0, 5, 5, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        pointer.start(3, 374, 488);
        pointer.sample(3, 1510, 920, 0, 0, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(374, pointer.x, 0);
        assertEquals(488, pointer.y, 0);
        pointer.sample(3, 2435, 1119, 0, 0, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(3407, pointer.x, 0);
        assertEquals(2271, pointer.y, 0);
        pointer.sample(3, 0, 0, 0, 0, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(0, pointer.x, 0);
        assertEquals(0, pointer.y, 0);
    }
}
