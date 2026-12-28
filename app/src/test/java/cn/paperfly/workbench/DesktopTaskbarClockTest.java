package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DesktopTaskbarClockTest {
    @Test public void schedulesAtTheMinuteBoundaryWithoutAccumulatingDeliveryLag() {
        assertEquals(60_000L, DesktopTaskbarClock.nextDelayMs(true, true, true, 0));
        assertEquals(1L, DesktopTaskbarClock.nextDelayMs(true, true, true, 59_999));
        assertEquals(59_837L, DesktopTaskbarClock.nextDelayMs(true, true, true, 60_163));
        assertEquals(39_700L, DesktopTaskbarClock.nextDelayMs(true, true, true, 6 * 60_000 + 20_300));
    }

    @Test public void noTickWhilePausedDetachedOrHidden() {
        assertEquals(-1, DesktopTaskbarClock.nextDelayMs(false, true, true, 10));
        assertEquals(-1, DesktopTaskbarClock.nextDelayMs(true, false, true, 10));
        assertEquals(-1, DesktopTaskbarClock.nextDelayMs(true, true, false, 10));
    }
}
