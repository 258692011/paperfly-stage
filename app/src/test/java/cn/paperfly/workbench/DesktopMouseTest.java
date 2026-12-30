package cn.paperfly.workbench;

import android.view.MotionEvent;

import org.junit.Test;

import static org.junit.Assert.*;

public class DesktopMouseTest {
    private final DesktopMouse.Hit<Object> hit = new DesktopMouse.Hit<>();
    private final Object back = new Object(), front = new Object();

    @Test public void onlyTheDownDeviceCanSendButtonsToTheOriginalWindow() {
        DesktopMouse.Press<Object> press = new DesktopMouse.Press<>();
        press.down(front, 12, 7, 100L);
        hit.offer(back, 11, MotionEvent.ACTION_HOVER_MOVE, 10, 20, 100, 100);
        press.release(back);
        assertNull(press.owner(8, 100L));
        assertSame(front, press.owner(7, 100L));
        assertEquals(12, press.display());
        press.release(front);
        assertNull(press.owner(7, 100L));
    }

    @Test public void cancelAndDisplayReplacementDropLateReleases() {
        DesktopMouse.Press<Object> press = new DesktopMouse.Press<>();
        press.down(back, 11, 0, 100L);
        assertNull(press.owner(-1, 100L));
        // Both CANCEL and setLiveDisplay release the old owner before reuse.
        press.release(back);
        assertNull(press.owner(0, 100L));
        press.down(back, 19, -1, 200L);
        assertNull(press.owner(-1, 100L));
        assertNull(press.owner(0, 100L));
        assertSame(back, press.owner(-1, 200L));
        assertEquals(19, press.display());
        press.release(back);
        assertNull(press.owner(-1, 200L));
    }

    @Test public void newFrontWindowSurvivesFinalMoveAndExitOfPreviousWindow() {
        hit.offer(front, 12, MotionEvent.ACTION_HOVER_ENTER, 10.5f, 20, 100, 100);
        hit.offer(front, 12, MotionEvent.ACTION_HOVER_MOVE, 10.5f, 20, 100, 100);
        hit.offer(back, 11, MotionEvent.ACTION_HOVER_MOVE, 71, 52, 100, 100);
        hit.offer(back, 11, MotionEvent.ACTION_HOVER_EXIT, 71, 52, 100, 100);
        assertSame(front, hit.window);
        assertEquals(12, hit.display);
        assertEquals(10.5f, hit.x, 0);
        assertEquals(20, hit.y, 0);
    }

    @Test public void captionOrOutsideDoesNotLeaveThePreviousAppHovered() {
        hit.offer(back, 11, MotionEvent.ACTION_HOVER_MOVE, 95, 22, 100, 100);
        hit.offer(back, 11, MotionEvent.ACTION_HOVER_EXIT, 95, 22, 100, 100);
        assertNull(hit.window);
        hit.offer(back, 11, MotionEvent.ACTION_HOVER_MOVE, 100, 22, 100, 100);
        hit.offer(front, 12, MotionEvent.ACTION_HOVER_MOVE, 5, -1, 100, 100);
        hit.offer(front, 12, MotionEvent.ACTION_HOVER_MOVE, Float.NaN, 5, 100, 100);
        assertNull(hit.window);
        hit.offer(front, 12, MotionEvent.ACTION_HOVER_MOVE, 0, 0, 100, 100);
        assertSame(front, hit.window);
    }

    @Test public void wheelAndDragBelongToSeparateRoutes() {
        assertTrue(DesktopMouse.hoverAction(MotionEvent.ACTION_HOVER_EXIT));
        assertFalse(DesktopMouse.hoverAction(MotionEvent.ACTION_SCROLL));
        assertFalse(DesktopMouse.hoverAction(MotionEvent.ACTION_MOVE));
        assertFalse(DesktopMouse.buttonAction(MotionEvent.ACTION_UP));
        assertTrue(DesktopMouse.buttonAction(MotionEvent.ACTION_BUTTON_PRESS));
        assertTrue(DesktopMouse.buttonAction(MotionEvent.ACTION_BUTTON_RELEASE));
    }
}
