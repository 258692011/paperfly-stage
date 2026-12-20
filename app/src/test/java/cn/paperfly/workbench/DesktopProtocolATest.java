package cn.paperfly.workbench;

import cn.paperfly.workbench.model.DesktopGestures;
import org.junit.Test;
import static org.junit.Assert.*;

/** Direct touchscreen with no ABS_MT_SLOT, as advertised on Honor MAA-AN10. */
public class DesktopProtocolATest {
    private static final String CAPS = "add device 1: /dev/input/event7\n"
            + "    ABS (0003): 0000  : value 0, min 0, max 1223, fuzz 0\n"
            + "                0035  : value 0, min 0, max 9791, fuzz 0\n"
            + "                0036  : value 0, min 0, max 21599, fuzz 0\n"
            + "                0039  : value 0, min 0, max 9, fuzz 0\n    INPUT_PROP_DIRECT\n";

    private static DesktopGesture gesture(DesktopGestures mode) {
        DesktopTouchPanel panel = DesktopTouchPanel.find(CAPS, false);
        assertNotNull(panel);
        assertTrue(panel.typeA);
        assertEquals(10, panel.slots);
        return new DesktopGesture(mode, panel, 0, 370, 815);
    }

    private static void contact(DesktopGesture g, int id, int x, int y, long time) {
        assertFalse(g.event(3, 53, x, time));
        assertFalse(g.event(3, 54, y, time));
        assertFalse(g.event(3, 57, id, time));
        assertFalse(g.event(0, 2, 0, time));
    }

    @Test public void inAppCornerOnSlotlessTouchscreen() {
        DesktopGesture g = new DesktopGesture(DesktopGestures.CORNER,
                DesktopTouchPanel.find(CAPS, false), 0, 370, 815, true);
        contact(g, 6, 8800, 19900, 0);
        assertFalse(g.event(0, 0, 0, 0));
        contact(g, 6, 6800, 16200, 100);
        assertTrue(g.event(0, 0, 0, 100));
    }

    @Test public void stableIdsAcrossReorderedContactsAndRelease() {
        for (DesktopGestures mode : DesktopGestures.values()) {
            DesktopGesture g = gesture(mode);
            contact(g, 9, 2300, 13000, 0);
            assertFalse(g.event(0, 0, 0, 0));
            contact(g, 9, 2300, 12990, 40);
            contact(g, 2, 4900, 13000, 40);
            contact(g, 0, 7500, 13000, 40);
            assertFalse(g.event(0, 0, 0, 40));
            contact(g, 0, 7500, 9300, 155);
            contact(g, 9, 2300, 9300, 155);
            contact(g, 2, 4900, 9300, 155);
            assertEquals(mode.three, g.event(0, 0, 0, 155));
            assertFalse(g.event(0, 2, 0, 170));
            assertFalse(g.event(0, 0, 0, 170));
            contact(g, 6, 8800, 19900, 200);
            g.event(0, 0, 0, 200);
            contact(g, 6, 6800, 16200, 300);
            assertEquals(mode.corner, g.event(0, 0, 0, 300));
            g.event(0, 2, 0, 400);
            g.event(0, 0, 0, 400);
        }
    }

    @Test public void malformedMissingOrReplacedContactCancelsSwipe() {
        for (int fault = 0; fault < 5; fault++) {
            DesktopGesture g = gesture(DesktopGestures.ALL);
            contact(g, 1, 9000, 20100, 0);
            g.event(0, 0, 0, 0);
            contact(g, 1, 7800, 18800, 120);
            g.event(0, 0, 0, 120);

            if (fault == 0) contact(g, 2, 7800, 18800, 190);
            if (fault == 1) contact(g, 10, 7800, 18800, 190);
            if (fault == 2) g.event(3, 57, 1, 190);
            if (fault == 3) {
                contact(g, 1, 7800, 18800, 190);
                contact(g, 1, 7800, 18800, 190);
            }
            if (fault == 4) g.event(1, 330, 0, 190);
            assertFalse(g.event(0, 0, 0, 190));
            contact(g, 1, 6100, 15900, 220);
            assertFalse(g.event(0, 0, 0, 220));
        }
    }

    @Test public void pinchMatchesReorderedContacts() {
        checkPinch(gesture(DesktopGestures.ALL));
        checkPinch(new DesktopGesture(DesktopGestures.GLOBAL_PINCH.inApps(),
                DesktopTouchPanel.find(CAPS, false), 0, 370, 815, true));
    }

    private static void checkPinch(DesktopGesture g) {
        contact(g,9,2000,7000,0);
        contact(g,1,7400,7000,0);
        contact(g,3,7400,13000,0);
        contact(g,4,2000,13000,0);
        assertFalse(g.event(0,0,0,0));
        contact(g,4,3200,11700,150);
        contact(g,1,6200,8300,150);
        contact(g,9,3200,8300,150);
        contact(g,3,6200,11700,150);
        assertTrue(g.event(0,0,0,150));
    }

    @Test public void excludesUnboundedIdsAndAmbiguousPanels() {
        assertNull(DesktopTouchPanel.find(CAPS.replace("max 9,", "max 65535,"), false));
        assertNull(DesktopTouchPanel.find(CAPS.replace("0039", "0040"), false));
        assertNull(DesktopTouchPanel.find(CAPS + CAPS, false));
        assertNull(DesktopTouchPanel.find(CAPS.replace("INPUT_PROP_DIRECT", ""), false));
    }

    @Test public void typeBStillConsumesSlotDeltasAndIgnoresOtherEvents() {
        DesktopTouchPanel panel = DesktopTouchPanel.find(CAPS.replace("0035  :", "002f  : value 0, min 0, max 9, fuzz 0\n                0035  :"), false);
        assertFalse(panel.typeA);
        DesktopGesture g = new DesktopGesture(DesktopGestures.CORNER, panel, 0, 370, 815);
        g.event(3, 47, 3, 0);
        g.event(3, 57, 24, 0);
        g.event(3, 53, 8810, 0);
        g.event(3, 54, 20100, 0);
        g.event(0, 0, 0, 0);
        g.event(3, 53, 7650, 90);
        assertFalse(g.event(0, 0, 0, 90));
        g.event(3, 54, 16000, 110);
        assertTrue(g.event(0, 0, 0, 110));
        g.event(3, 57, -1, 200);
        assertFalse(g.event(0, 0, 0, 200));
    }
}
