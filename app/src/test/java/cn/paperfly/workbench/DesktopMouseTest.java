package cn.paperfly.workbench;

import android.view.MotionEvent;

import cn.paperfly.workbench.external.ExternalPointerTarget;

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

    @Test public void parallelTileCrossHoverAndDividerGapResolveSingleOwner() {
        Object tileLeft = new Object(), tileRight = new Object();
        // Crossing directly from left tile to right tile: right tile enters while left tile exits.
        hit.offer(tileRight, 22, MotionEvent.ACTION_HOVER_ENTER, 4f, 120f, 960, 1080);
        hit.offer(tileLeft, 21, MotionEvent.ACTION_HOVER_EXIT, 964f, 120f, 960, 1080);
        assertSame(tileRight, hit.window);
        assertEquals(22, hit.display);
        assertEquals(4f, hit.x, 0f);

        // Moving onto a parallel divider gutter exits the previous tile with no window hit.
        hit.offer(tileRight, 22, MotionEvent.ACTION_HOVER_EXIT, -4f, 120f, 960, 1080);
        assertNull(hit.window);
    }

    @Test public void crossPaneDragKeepsButtonReleaseBoundToOriginTile() {
        Object tileLeft = new Object(), tileRight = new Object();
        DesktopMouse.Press<Object> press = new DesktopMouse.Press<>();
        press.down(tileLeft, 21, 9, 500L);
        // Pointer drags over right tile before releasing button: button owner stays tileLeft.
        hit.offer(tileRight, 22, MotionEvent.ACTION_HOVER_MOVE, 20f, 30f, 960, 1080);
        assertSame(tileLeft, press.owner(9, 500L));
        assertEquals(21, press.display());
        // Releasing another tile never clears tileLeft's ownership.
        press.release(tileRight);
        assertSame(tileLeft, press.owner(9, 500L));
        press.release(tileLeft);
        assertNull(press.owner(9, 500L));
    }

    @Test public void zeroDeviceIdCompanionMouseStaysConsistentAcrossRailFocusAndQueue() {
        // Trackpad synthetic drag activates instant rail drag; companion mouse with deviceId 0 does not.
        int mouseSrc = android.view.InputDevice.SOURCE_MOUSE;
        assertTrue(ExternalPointerTarget.isSyntheticTrackpadRailDrag(true, mouseSrc, MotionEvent.BUTTON_PRIMARY, 0));
        assertFalse(ExternalPointerTarget.isSyntheticTrackpadRailDrag(false, mouseSrc, MotionEvent.BUTTON_PRIMARY, 0));
        assertFalse(ExternalPointerTarget.isSyntheticTrackpadRailDrag(true, mouseSrc, MotionEvent.BUTTON_SECONDARY, 0));
        assertFalse(ExternalPointerTarget.isSyntheticTrackpadRailDrag(true, mouseSrc, MotionEvent.BUTTON_PRIMARY, 7));

        // Keeping raw deviceId 0 consistent across DOWN, BUTTON_PRESS, BUTTON_RELEASE, UP, and HOVER
        // preserves DesktopMouse ownership and LiveFocusPolicy IME UP-grace matching.
        DesktopMouse.Press<Object> press = new DesktopMouse.Press<>();
        Object pane = new Object();
        press.down(pane, 31, 0, 900L);
        assertSame(pane, press.owner(0, 900L));
        assertNull(press.owner(-1, 900L));

        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(10, 31, 320, 1000L, true);
        assertEquals(0L, handoff.pointerDelayMs(
                31, LiveTouchTracker.ACTION_DOWN, 900L, 100f, 100f, 1000L,
                LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, 0, 0));
        assertEquals(0L, handoff.pointerDelayMs(
                31, LiveFocusPolicy.ImeHandoff.BUTTON_PRESS, 900L, 100f, 100f, 1005L,
                LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, 0, LiveFocusPolicy.ImeHandoff.BUTTON_PRIMARY));
        assertEquals(0L, handoff.pointerDelayMs(
                31, LiveFocusPolicy.ImeHandoff.BUTTON_RELEASE, 900L, 100f, 100f, 1020L,
                LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, 0, LiveFocusPolicy.ImeHandoff.BUTTON_PRIMARY));
        long upDelay = handoff.pointerDelayMs(
                31, LiveTouchTracker.ACTION_UP, 900L, 100f, 100f, 1025L,
                LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, 0, 0);
        assertEquals(LiveFocusPolicy.ImeHandoff.SETTLE_MS - 25L, upDelay);

        press.release(pane);
        assertNull(press.owner(0, 900L));
    }
}
