package cn.paperfly.workbench;

import org.junit.Test;

import static cn.paperfly.workbench.DesktopTaskbarLayout.*;
import static org.junit.Assert.*;

public final class DesktopTaskbarLayoutTest {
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
}
