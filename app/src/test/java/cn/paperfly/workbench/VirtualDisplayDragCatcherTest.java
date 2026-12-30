package cn.paperfly.workbench;

import android.view.WindowManager.LayoutParams;
import org.junit.Test;

import static cn.paperfly.workbench.VirtualDisplayDragCatcher.Mode.*;
import static cn.paperfly.workbench.VirtualDisplayDragCatcher.Placement.*;
import static org.junit.Assert.*;

public final class VirtualDisplayDragCatcherTest {
    private static final int BASE = LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL
            | LayoutParams.FLAG_LAYOUT_IN_SCREEN | LayoutParams.FLAG_HARDWARE_ACCELERATED;

    @Test public void idleListenerCannotObscureButtonsEvenOnAndroid11() {
        int idle = IDLE.flagsFor(BASE);
        assertNotEquals(0, idle & LayoutParams.FLAG_NOT_TOUCHABLE);
        assertEquals(0f, IDLE.alpha, 0f);
        // API 30 still counts the frame of an alpha-zero, non-touchable overlay.
        assertNotEquals(0, idle & LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        assertTrue(IDLE.size > 0 && IDLE.y + IDLE.size <= 0);
        assertFalse(IDLE.resolveCenter(new int[2], 2, 2, 800, 1200));
    }

    @Test public void pointAndFullCaptureReturnToTheSameIdleWindow() {
        int idle = IDLE.flagsFor(BASE);
        for (VirtualDisplayDragCatcher.Mode mode : new VirtualDisplayDragCatcher.Mode[]{POINT, FULL}) {
            int active = mode.flagsFor(idle);
            assertEquals(BASE, active);
            assertEquals(0, mode.y);
            assertEquals(1f, mode.alpha, 0f);
            assertEquals(idle, IDLE.flagsFor(active));
        }
        assertEquals(2, POINT.size);
        assertEquals(LayoutParams.MATCH_PARENT, FULL.size);
    }

    @Test public void onlyUseTheActualReceiverInsideTheCanvas() {
        int[] rtl = {798, 30};
        assertTrue(POINT.resolveCenter(rtl, 2, 2, 800, 1200));
        assertArrayEquals(new int[]{799, 31}, rtl);
        int[] inset = {0, 40};
        assertTrue(FULL.resolveCenter(inset, 800, 1160, 800, 1200));
        assertArrayEquals(new int[]{400, 620}, inset);
        assertFalse(POINT.resolveCenter(new int[]{0, IDLE.y}, 2, 2, 800, 1200));
        assertFalse(POINT.resolveCenter(new int[]{799, 0}, 2, 2, 800, 1200));
        assertFalse(POINT.resolveCenter(new int[2], 800, 1200, 800, 1200));
        assertFalse(FULL.resolveCenter(new int[2], 2, 2, 800, 1200));
    }

    @Test public void lateLayoutCanRecoverWithoutUsingTheOldLocationAsCanvasSize() {
        int[] point = {800, 1200};
        int width = point[0], height = point[1];
        for (VirtualDisplayDragCatcher.Mode mode : new VirtualDisplayDragCatcher.Mode[]{POINT, FULL}) {
            point[0] = 0;
            point[1] = IDLE.y;
            assertEquals(WAIT_FOR_LAYOUT, mode.placement(point, 2, 2, width, height, 45));
            point[1] = 0;
            boolean small = mode == POINT;
            assertEquals(READY, mode.placement(point, small ? 2 : width, small ? 2 : height,
                    width, height, 90));
            assertArrayEquals(small ? new int[]{1, 1} : new int[]{400, 600}, point);
        }
    }

    @Test public void stopWaitingOnResetOrLayoutTimeout() {
        int[] point = {0, IDLE.y};
        assertEquals(WAIT_FOR_LAYOUT, POINT.placement(point, 2, 2, 800, 1200, 135));
        assertEquals(CANCEL, POINT.placement(point, 2, 2, 800, 1200, 180));
        assertEquals(CANCEL, FULL.placement(point, 2, 2, 800, 1200, 225));
        assertEquals(CANCEL, IDLE.placement(point, 2, 2, 800, 1200, 45));
    }
}
