package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;

import org.junit.Test;
import static org.junit.Assert.*;

public class ScreenOnPolicyTest {
    @Test public void onlyVisibleAppWindowsCanRequestScreenOn() {
        int keep = 0x80;
        assertTrue(ScreenOnPolicy.requestsScreenOn(keep, 1, 0, 2, 1f, 1, 1));
        assertTrue(ScreenOnPolicy.requestsScreenOn(keep, 1000, 0, 2, .5f, 10, 1));
        assertFalse(ScreenOnPolicy.requestsScreenOn(0, 1, 0, 2, 1f, 1, 1));
        assertFalse(ScreenOnPolicy.requestsScreenOn(keep, 1, 2, 2, 1f, 1, 1));
        assertFalse(ScreenOnPolicy.requestsScreenOn(keep, 1, 0, 2, 0f, 1, 1));
        assertFalse(ScreenOnPolicy.requestsScreenOn(keep, 1, 0, 2, 1f, 0, 1));
        assertFalse(ScreenOnPolicy.requestsScreenOn(keep, 1, 0, 2, 1f, 1, 0));
        assertFalse(ScreenOnPolicy.requestsScreenOn(keep, 2011, 0, 2, 1f, 1, 1));
        assertFalse(ScreenOnPolicy.requestsScreenOn(keep, 2038, 0, 2, 1f, 1, 1));
    }

    @Test public void sameRequestsFollowFocusChangesAndStop() {
        int[] requests = {7, 9};
        assertTrue(ScreenOnPolicy.requested(requests, 7));
        assertFalse(ScreenOnPolicy.requested(requests, 8));
        assertTrue(ScreenOnPolicy.requested(requests, 9));
        assertFalse(ScreenOnPolicy.requested(ScreenOnPolicy.NONE, 9));
        assertFalse(ScreenOnPolicy.requested(new int[]{0, -1}, 0));
    }

    @Test public void alwaysOverridesRequestsOnlyWhileForeground() {
        for (ScreenOnMode mode : ScreenOnMode.values()) {
            assertTrue(ScreenOnPolicy.shouldKeepOn(true, mode, true));
            assertEquals(mode == ScreenOnMode.ALWAYS, ScreenOnPolicy.shouldKeepOn(true, mode, false));
            assertFalse(ScreenOnPolicy.shouldKeepOn(false, mode, true));
            assertFalse(ScreenOnPolicy.shouldKeepOn(false, mode, false));
        }
    }
}
