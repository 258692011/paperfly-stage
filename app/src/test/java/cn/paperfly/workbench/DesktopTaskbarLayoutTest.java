package cn.paperfly.workbench;

import org.junit.Test;

import static cn.paperfly.workbench.DesktopTaskbarLayout.Status.*;
import static cn.paperfly.workbench.DesktopTaskbarLayout.*;
import static org.junit.Assert.*;

public final class DesktopTaskbarLayoutTest {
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
}
