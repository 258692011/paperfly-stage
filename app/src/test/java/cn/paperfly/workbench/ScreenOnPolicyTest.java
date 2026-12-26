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

    @Test public void oneStepSideVisibilityMatchesOpenStateCapacityAndIgnoresIconRailStyle() {
        // Expanded within capacity: visible even if underlying Stage style uses icon-only rail.
        assertTrue(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, false, false, false, 1, 3, 1f));
        assertTrue(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, false, true, true, 3, 3, 0.5f));
        // Collapsed (openProgress <= 0.02f): hidden and must not keep screen on.
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, false, false, false, 1, 3, 0.02f));
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, false, false, false, 1, 3, 0f));
        // Overflow past sideSlotCount() or invalid slot: hidden.
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, false, false, false, 4, 3, 1f));
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, false, false, false, 0, 3, 1f));
        // Hidden rail or paused card: not visible.
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, true, true, false, false, 1, 3, 1f));
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(true, false, false, false, false, 1, 3, 1f));
        // Ordinary Stage rail still respects icon-only rail and empty clip bounds.
        assertTrue(ScreenOnPolicy.isSideWindowVisibleForScreenOn(false, true, false, false, false, 4, 3, 0f));
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(false, true, false, true, false, 1, 3, 1f));
        assertFalse(ScreenOnPolicy.isSideWindowVisibleForScreenOn(false, true, false, false, true, 1, 3, 1f));
    }
}
