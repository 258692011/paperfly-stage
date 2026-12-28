package cn.paperfly.workbench;

import cn.paperfly.workbench.model.DesktopGestures;
import org.junit.Test;
import static org.junit.Assert.*;

public class DesktopGestureTest {
    private static final String CAPS = "add device 1: /dev/input/event5\n"
            + "    ABS (0003): 002f  : value 0, min 0, max 9, fuzz 0\n"
            + "                0035  : value 0, min 0, max 10000, fuzz 0\n"
            + "                0036  : value 0, min 0, max 20000, fuzz 0\n"
            + "                0039  : value 0, min 0, max 65535, fuzz 0\n    INPUT_PROP_DIRECT\n";
    private static DesktopGesture start(DesktopGestures mode, int r) {
        return new DesktopGesture(mode, DesktopTouchPanel.find(CAPS, false),
                r, r % 2 == 0 ? 500 : 1000, r % 2 == 0 ? 1000 : 500);
    }
    private static void down(DesktopGesture g, int slot, long time, int x, int y) {
        g.axis(47, slot, time);
        g.axis(57, slot + 17, time);
        move(g, slot, x, y);
    }
    private static void move(DesktopGesture g, int slot, int x, int y) {
        g.axis(47, slot, 0);
        g.axis(53, x * 20, 0);
        g.axis(54, y * 20, 0);
    }

    @Test public void requiresOneUnambiguousTouchscreen() {
        assertEquals("/dev/input/event5", DesktopTouchPanel.find(CAPS, false).path);
        assertNull(DesktopTouchPanel.find(CAPS + CAPS, false));
        assertNull(DesktopTouchPanel.find(CAPS.replace("INPUT_PROP_DIRECT",""), false));
        assertNull(DesktopTouchPanel.find(CAPS.replace("event5","event5/../mouse0"), false));
        assertNull(DesktopTouchPanel.find(CAPS.replace("0039","0041"), false));
        assertNull(DesktopTouchPanel.find(CAPS.replace("max 9,", "max 32,"), false));
    }
    @Test public void cornerMatchesLogicalBottomRightInAllRotations() {
        int[][] paths = {{450,940,380,830}, {60,950,120,840}, {50,60,120,170}, {440,50,380,160}};
        for (int r=0; r<4; r++) {
            for (DesktopGestures mode : DesktopGestures.values()) {
                DesktopGesture g = start(mode, r);
                int[] p = paths[r];
                down(g,0,0,p[0],p[1]);
                assertFalse(g.frame(0));
                move(g,0,p[2],p[3]);
                assertEquals(mode.corner, g.frame(130));
                assertFalse(g.frame(160));
            }
        }
    }

    @Test public void inAppRequiresAnInsetDiagonalSwipeWithOneFingerInEveryRotation() {
        int[][] paths = {{450,940,380,830}, {60,950,120,840}, {50,60,120,170}, {440,50,380,160}};
        for (int r = 0; r < paths.length; r++) {
            DesktopGesture g = new DesktopGesture(DesktopGestures.CORNER, DesktopTouchPanel.find(CAPS, false),
                    r, r % 2 == 0 ? 500 : 1000, r % 2 == 0 ? 1000 : 500, true);
            int[] p = paths[r];
            down(g, 0, 0, p[0], p[1]);
            assertFalse(g.frame(0));
            move(g, 0, p[2], p[3]);
            assertTrue(g.frame(130));
            assertFalse(g.frame(160));
        }
        int[][] rejected = {{495,950}, {455,990}, {419,950}, {450,915}, {450,940}};
        for (int[] p : rejected) {
            DesktopGesture g = new DesktopGesture(DesktopGestures.CORNER, DesktopTouchPanel.find(CAPS, false),
                    0, 500, 1000, true);
            down(g, 0, 0, p[0], p[1]);
            assertFalse(g.frame(0));
            if (p[1] == 940) down(g, 1, 40, 448, 952);
            move(g, 0, p[0] - 80, p[1] - 120);
            assertFalse(g.frame(130));
        }
    }

    @Test public void cornerOnTheOuterEdgeIsDesktopOnlyEvenWithGlobalPinchEnabled() {
        DesktopGestures mode = DesktopGestures.GLOBAL_CORNER_GLOBAL_PINCH;
        DesktopGesture home = start(mode, 0);
        DesktopGesture app = inApp(mode, 0);
        for (DesktopGesture gesture : new DesktopGesture[]{home, app}) {
            down(gesture, 0, 0, 495, 990);
            assertFalse(gesture.frame(0));
            move(gesture, 0, 416, 854);
            assertEquals(gesture == home, gesture.frame(160));
        }
        DesktopGesture inset = inApp(mode, 0);
        down(inset, 0, 0, 454, 954);
        assertFalse(inset.frame(0));
        move(inset, 0, 375, 818);
        assertTrue(inset.frame(160));
    }

    @Test public void rejectsOldEdgeHoldTopRightStraightPullsAndShortDrags() {
        int[][] paths = {{490,500,370,500},{10,500,160,500},{460,950,455,780},
                {460,950,320,940},{450,60,380,170},{450,940,420,900},{310,930,210,770},
                {465,990,470,720},{455,945,365,990}};
        for (int[] p : paths) {
            DesktopGesture g = start(DesktopGestures.ALL,0);
            down(g,0,0,p[0],p[1]);
            g.frame(0);
            move(g,0,p[2],p[3]);
            assertFalse(g.frame(140));
            assertFalse(g.frame(600));
        }
    }

    private static void square(DesktopGesture g, int radius, int dx, int dy, boolean start) {
        for (int i=0; i<4; i++) {
            int x = 250 + dx + (i%2 == 0 ? -radius : radius);
            int y = 450 + dy + (i<2 ? -radius : radius);
            if (start) down(g,i,i*20,x,y);
            else move(g,i,x,y);
        }
    }

    private static DesktopGesture inApp(DesktopGestures mode, int rotation) {
        return new DesktopGesture(mode.inApps(), DesktopTouchPanel.find(CAPS, false), rotation,
                rotation % 2 == 0 ? 500 : 1000, rotation % 2 == 0 ? 1000 : 500, true);
    }

    @Test public void pinchAndCornerAreIndependentInAppsInEveryRotation() {
        int[][] paths = {{450,940,380,830}, {60,950,120,840}, {50,60,120,170}, {440,50,380,160}};
        for (DesktopGestures mode : DesktopGestures.values()) {
            for (int r = 0; r < 4; r++) {
                DesktopGesture pinch = inApp(mode, r);
                square(pinch, 100, 0, 0, true);
                assertFalse(pinch.frame(70));
                square(pinch, 60, 0, 0, false);
                assertEquals(mode.pinchScope == DesktopGestures.Scope.GLOBAL, pinch.frame(230));
                assertFalse(pinch.frame(250));

                DesktopGesture swipe = inApp(mode, r);
                int[] p = paths[r];
                down(swipe, 0, 0, p[0], p[1]);
                assertFalse(swipe.frame(0));
                move(swipe, 0, p[2], p[3]);
                assertEquals(mode.cornerScope == DesktopGestures.Scope.GLOBAL, swipe.frame(180));
            }
        }
    }

    @Test public void inAppPinchAllowsStaggeredContactsButRejectsScrollZoomAndLateFingers() {
        for (int count = 1; count <= 5; count++) {
            DesktopGesture g = inApp(DesktopGestures.THREE_GLOBAL_CORNER_GLOBAL_PINCH, 0);
            for (int i = 0; i < count; i++) {
                down(g, i, 30 * i, 150 + (i % 2) * 200, 350 + (i / 2) * 200);
                assertFalse(g.frame(30 * i));
            }
            for (int i = 0; i < count; i++) move(g, i, 200 + (i % 2) * 100, 400 + (i / 2) * 100);
            assertEquals(count == 4, g.frame(160));
        }
        DesktopGesture g = inApp(DesktopGestures.GLOBAL_PINCH, 0);
        for (int i = 0; i < 4; i++) down(g, i, i * 60, 150 + (i % 2) * 200, 350 + (i / 2) * 200);
        assertFalse(g.frame(190));
        square(g, 60, 0, 0, false);
        assertFalse(g.frame(300));
    }

    @Test public void exactlyFourFingersContractAndFireOnce() {
        for (DesktopGestures mode : DesktopGestures.values()) {
            DesktopGesture g = start(mode,0);
            square(g,100,0,0,true);
            assertFalse(g.frame(65));
            square(g,80,0,0,false);
            assertFalse(g.frame(130));
            square(g,60,5,6,false);
            assertEquals(mode.pinch, g.frame(230));
            assertFalse(g.frame(240));
        }
    }

    @Test public void pinchRejectsTranslationExpansionTinyClusterExtraFingerAndEarlyLift() {
        for (int fault=0; fault<6; fault++) {
            DesktopGesture g = start(DesktopGestures.ALL,0);
            square(g,fault==2 ? 18 : 90,0,0,true);
            g.frame(65);
            if (fault==3) down(g,4,100,270,560);
            if (fault==4) g.axis(57,-1,100);
            if (fault==5) {
                move(g,0,250,450);
                move(g,1,250,450);
            } else square(g,fault==0 ? 90 : fault==1 ? 140 : 10,0,fault==0 ? -130 : 0,false);
            assertFalse(g.frame(210));
        }
    }

    @Test public void bottomGestureCanStartNearEdgeButRejectsAdditionalContacts() {
        DesktopGesture g = start(DesktopGestures.ALL,0);
        down(g,0,0,492,985);
        g.frame(0);
        move(g,0,412,865);
        assertTrue(g.frame(120));
        g = start(DesktopGestures.ALL,0);
        down(g,0,0,492,985);
        g.frame(0);
        down(g,1,40,400,900);
        down(g,2,55,310,880);
        g.frame(60);
        move(g,0,492,800);
        move(g,1,400,760);
        move(g,2,310,740);
        assertFalse(g.frame(160));
    }

    @Test public void allThreeMustTravelUpTogetherExactlyOnce() {
        for (DesktopGestures mode : DesktopGestures.values()) {
            DesktopGesture g = start(mode, 0);
            for (int i=0; i<3; i++) down(g,i,0,100+i*80,500);
            assertFalse(g.frame(0));
            for (int i=0; i<2; i++) move(g,i,100+i*80,400);
            assertFalse(g.frame(120));
            move(g,2,260,410);
            assertEquals(mode.three, g.frame(160));
            assertFalse(g.frame(180));
        }
    }
    @Test public void rejectsLateFourthAndReversedFingers() {
        for (int fault=0; fault<3; fault++) {
            DesktopGesture g = start(DesktopGestures.THREE, 0);
            for (int i=0; i<3; i++) down(g,i,fault==0 && i==2 ? 220 : 0,100+i*80,500);
            if (fault==1) down(g,3,50,330,550);
            g.frame(240);
            if (fault==2) { move(g,2,260,550); g.frame(270); }
            for (int i=0; i<3; i++) move(g,i,100+i*80,400);
            assertFalse(g.frame(360));
        }
    }

    @Test public void laterEdgeFingerCannotTurnADownwardReversalIntoThreeFingerUp() {
        DesktopGesture g = start(DesktopGestures.ALL, 0);
        down(g, 0, 0, 180, 500);
        g.frame(0);
        down(g, 1, 40, 300, 500);
        down(g, 2, 50, 490, 500);
        g.frame(50);
        move(g, 0, 180, 535);
        assertFalse(g.frame(85));
        move(g, 0, 180, 400);
        move(g, 1, 300, 400);
        move(g, 2, 490, 400);
        assertFalse(g.frame(200));
    }

    @Test public void ambiguousFirstSlotIsRejectedAndNextContactRecovers() {
        DesktopGesture g = start(DesktopGestures.ALL, 0);
        g.axis(57, 5, 0); // Initial slot not reported by the kernel.
        g.axis(53, 200, 0);
        g.axis(54, 10000, 0);
        g.frame(0);
        down(g, 0, 40, 12, 510);
        move(g, 0, 110, 510);
        assertFalse(g.frame(80));
        g.axis(57, -1, 90);
        g.frame(90);
        down(g, 0, 120, 465, 950);
        g.frame(120);
        move(g, 0, 385, 820);
        assertTrue(g.frame(210));
    }
}
