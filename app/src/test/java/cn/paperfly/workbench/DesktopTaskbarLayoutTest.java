package cn.paperfly.workbench;

import org.junit.Test;

import static cn.paperfly.workbench.DesktopTaskbarLayout.Status.*;
import static cn.paperfly.workbench.DesktopTaskbarLayout.*;
import static org.junit.Assert.*;

public final class DesktopTaskbarLayoutTest {
    @Test public void externalLayerFitsOnlyBoundedNonEmptyTaskbars() {
        assertTrue(fitsLayerBudget(1600, 80));
        assertTrue(fitsLayerBudget(4096, 128));
        assertFalse(fitsLayerBudget(4096, 129));
        assertFalse(fitsLayerBudget(5120, 80));
        assertFalse(fitsLayerBudget(0, 80));
        assertFalse(fitsLayerBudget(1600, -1));
        assertFalse(fitsLayerBudget(Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    @Test public void overflowFitsWholeTargetsAtTheEndsOfTheStrip() {
        assertEquals(104, taskSlot(313, 6, 122, 101));
        assertEquals(312, taskViewport(313, 6, 104));
        assertEquals(122, taskSlot(313, 2, 122, 101));
        assertEquals(244, taskViewport(313, 2, 122));
        assertEquals(0, taskViewport(313, 0, 122));
        assertEquals(80, taskViewport(80, 4, 101));
        for (int width = 101; width <= 800; width++) {
            int slot = taskSlot(width, 6, 122, 101);
            int strip = taskViewport(width, 6, slot);
            assertTrue(slot >= 101 && slot <= 122);
            assertTrue(strip <= width && strip % slot == 0);
            assertTrue(strip / slot >= Math.min(3, width / 101));
        }
    }

    @Test public void powerGivesWayToCountThenTitleWithoutWrapping() {
        assertEquals(FULL, status(148, 34, 40, 13, 12, 64, 148));
        assertEquals(COUNT, status(147, 34, 40, 13, 12, 64, 148));
        assertEquals(TITLE, status(63, 34, 40, 13, 12, 64, 148));
        assertEquals(HIDDEN, status(39, 34, 40, 13, 12, 64, 148));
    }

    @Test public void largeFontsAndShortBarsDoNotClipSecondLine() {
        assertEquals(FULL, status(280, 34, 60, 18, 16, 90, 230));
        assertEquals(TITLE, status(280, 33, 60, 18, 16, 90, 230));
        assertEquals(HIDDEN, status(280, 17, 60, 18, 16, 90, 230));
    }

    @Test public void reserveControlsAndUpToThreeTaskSlotsAtAnyDensity() {
        for (int density : new int[] {1, 2, 3}) {
            assertEquals(0, leftBudget(360*density, 110*density, 20*density, 131*density, 46*density, 6));
            assertEquals(101*density, leftBudget(540*density, 150*density, 20*density, 131*density, 46*density, 12));
            assertEquals(135*density, leftBudget(540*density, 150*density, 20*density, 122*density, 46*density, 0));
        }
    }

    @Test public void wideBarsKeepLargeTimeWhenOnlyTheDateMustYield() {
        assertEquals(2, clockLines(true, 38, 20, 18, 18));
        assertEquals(1, clockLines(true, 38, 24, 19, 18));
        assertEquals(0, clockLines(true, 38, 39, 22, 18));
        assertEquals(1, clockLines(false, 38, 20, 18, 18));
        assertEquals(0, clockLines(false, 38, 21, 18, 18));
    }

    @Test public void narrowBarsKeepBothSystemPanelsDesktopAndOneTaskReachable() {
        for (float d : new float[]{1f, 1.25f, 1.5f, 2f, 2.75f, 4f}) {
            int slot = Math.round(42*d) + 2*Math.round(2*d);
            int regular = Math.round(40*d) + 2*Math.round(38*d) + 7*Math.round(d) + 2*Math.round(4*d);
            int margins = 2*(Math.round(6*d) + Math.round(4*d));
            int tray = 2*Math.round(38*d) + Math.round(3*d) + Math.round(2*d) + Math.round(12*d);
            for (int width : new int[]{250, 280, 320}) {
                int pixels = Math.round(width*d);
                int budget = trayBudget(pixels, margins, regular, slot);
                boolean compact = budget < tray + 2*Math.round(7*d);
                assertEquals(width < 320, compact);
                if (compact) {
                    int buttons = 3*Math.round(COMPACT_BUTTON_DP*d) + 6*Math.round(d);
                    int compactSlot = Math.round(COMPACT_TASK_DP*d) + 2*Math.round(2*d);
                    budget = trayBudget(pixels, 2*Math.round(2*d) + Math.round(4*d), buttons, compactSlot);
                    if (width == 280) assertTrue(budget >= tray + compactSlot);
                }
                assertTrue(budget >= tray + (compact ? 0 : 2*Math.round(7*d)));
            }
        }
    }

    @Test public void extendedTrayYieldsBarThenChevronWhenSpaceTightens() {
        assertEquals(ExtendedTrayFit.HIDDEN, extendedTrayFit(200, false, 24, 52, 7));
        assertEquals(ExtendedTrayFit.FULL, extendedTrayFit(83, true, 24, 52, 7));
        assertEquals(ExtendedTrayFit.CHEVRON_ONLY, extendedTrayFit(82, true, 24, 52, 7));
        assertEquals(ExtendedTrayFit.CHEVRON_ONLY, extendedTrayFit(31, true, 24, 0, 7));
        assertEquals(ExtendedTrayFit.HIDDEN, extendedTrayFit(30, true, 24, 52, 7));
        assertEquals(ExtendedTrayFit.HIDDEN, extendedTrayFit(0, true, 24, 52, 7));
    }
}
