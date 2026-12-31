package cn.paperfly.workbench.external;

import android.view.InputDevice;
import android.view.MotionEvent;
import cn.paperfly.workbench.model.MouseSpeed;

import org.junit.Test;

import static org.junit.Assert.*;

public class MousePointerTest {
    private final MousePointer pointer = new MousePointer();

    @Test public void singleMouseAcceptsKnownAuxiliaryBitsOnly() {
        int mouse = InputDevice.SOURCE_MOUSE;
        int tool = MotionEvent.TOOL_TYPE_MOUSE;
        assertTrue(ExternalPointerTarget.mouseSource(mouse, tool, 1));
        assertTrue(ExternalPointerTarget.mouseSource(mouse | InputDevice.SOURCE_TOUCHPAD, tool, 1));
        assertTrue(ExternalPointerTarget.mouseSource(mouse | InputDevice.SOURCE_KEYBOARD,
                MotionEvent.TOOL_TYPE_UNKNOWN, 1));
        assertFalse(ExternalPointerTarget.mouseSource(mouse, MotionEvent.TOOL_TYPE_FINGER, 1));
        assertFalse(ExternalPointerTarget.mouseSource(mouse, MotionEvent.TOOL_TYPE_STYLUS, 1));
        assertFalse(ExternalPointerTarget.mouseSource(mouse, tool, 2));
        assertFalse(ExternalPointerTarget.mouseSource(mouse | InputDevice.SOURCE_GAMEPAD, tool, 1));
        assertFalse(ExternalPointerTarget.mouseSource(InputDevice.SOURCE_TOUCHSCREEN, tool, 1));
    }

    @Test public void enterAndItsDuplicateMoveAreOneSampleEvenAtTheHostEdge() {
        pointer.configure(1920, 1080, 100);
        pointer.start(7, 300, 100);
        assertFalse(pointer.duplicateHover(MotionEvent.ACTION_HOVER_ENTER, 17, 999, 600));
        pointer.sample(7, 999, 600, 8, 4, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertTrue(pointer.duplicateHover(MotionEvent.ACTION_HOVER_MOVE, 17, 999, 600));
        assertFalse(pointer.duplicateHover(MotionEvent.ACTION_HOVER_MOVE, 18, 999, 600));
        pointer.sample(7, 999, 600, 8, 4, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(308, pointer.x, 0);
        assertEquals(104, pointer.y, 0);
    }

    @Test public void buttonsDoNotReplayMovementAndDragCanLoseRelativeAxes() {
        pointer.configure(1920, 1080, 100);
        pointer.start(7, 300, 100);
        pointer.sample(7, 500, 400, 10, 20, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(7, 500, 400, 10, 20, 1000, 800, MotionEvent.ACTION_DOWN);
        assertEquals(305, pointer.x, 0);
        assertEquals(110, pointer.y, 0);
        pointer.sample(7, 510, 390, 0, 0, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, Float.NaN, 40, 0, 0, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(7, 510, 390, Float.NaN, Float.POSITIVE_INFINITY, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(310, pointer.x, 0);
        assertEquals(105, pointer.y, 0);
    }

    @Test public void interpolatedDragMovesOnceAndEachPinnedAxisStillTravels() {
        pointer.configure(1920, 1080, 100);
        pointer.start(7, 400, 300);
        pointer.sample(7, 990, 400, 0, 0, 1000, 800, MotionEvent.ACTION_DOWN);
        pointer.sample(7, 993, 405, 9, 10, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, 999, 410, 9, 10, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, 999, 412, 8, 5, 1000, 800, MotionEvent.ACTION_MOVE);
        pointer.sample(7, 996, 411, -3, -1, 1000, 800, MotionEvent.ACTION_MOVE);
        assertEquals(407, pointer.x, 0);
        assertEquals(305.5f, pointer.y, 0);
    }

    @Test public void mouseEventsReserveZeroForTrackpadDragsAndPreserveOtherIds() {
        assertEquals(-1, ExternalPointerTarget.mouseDeviceId(0));
        assertEquals(-1, ExternalPointerTarget.mouseDeviceId(-1));
        assertEquals(49, ExternalPointerTarget.mouseDeviceId(49));
    }

    @Test public void relativeTravelIsIsotropicAndConsumesEveryBatchedSample() {
        pointer.configure(1920, 1080, 100);
        pointer.start(4, 200, 300);
        pointer.sample(4, 1279, 719, 4, 4, 1280, 720, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(4, 1279, 719, 1.25f, 1.25f, 1280, 720, MotionEvent.ACTION_HOVER_MOVE);
        // Button transition at the pinned local edge must not teleport the pointer.
        pointer.sample(4, 1279, 719, 0, 0, 1280, 720, MotionEvent.ACTION_DOWN);
        assertEquals(202.625f, pointer.x, .001f);
        assertEquals(302.625f, pointer.y, .001f);
    }

    @Test public void mouseSpeedIsIndependentOfExternalResolution() {
        for (int[] size : new int[][] {{1280, 720}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {2160, 3840}}) {
            pointer.reset();
            pointer.start(2, 400, 300);
            pointer.configure(size[0], size[1], 50);
            pointer.sample(2, 501, 399, 1, -1, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
            assertEquals(400.25f, pointer.x, 0);
            assertEquals(299.75f, pointer.y, 0);
            pointer.configure(size[0], size[1], 100);
            pointer.sample(2, 521, 389, 20, -10, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
            assertEquals(410.25f, pointer.x, 0);
            assertEquals(294.75f, pointer.y, 0);
            pointer.configure(size[0], size[1], 23);
            pointer.sample(2, 541, 379, 20, -10, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
            assertEquals(412.55f, pointer.x, .001f);
            assertEquals(293.6f, pointer.y, .001f);
        }
    }

    @Test public void invalidMouseSpeedsFallBackToHalfOfMaximum() {
        for (int value : new int[]{Integer.MIN_VALUE, 0, 101, Integer.MAX_VALUE}) {
            assertEquals(50, MouseSpeed.normalize(value));
            assertEquals(.25f, MouseSpeed.gain(value), 0);
        }
    }

    @Test public void slowestSettingAccumulatesFractionsAndEveryStepIsFaster() {
        float last = 0;
        for (int percent = 1; percent <= 100; percent++) {
            pointer.configure(2560, 1600, percent);
            pointer.start(3, 0, 0);
            for (int i = 1; i <= 200; i++)
                pointer.sample(3, i, i, 1, 1, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
            assertTrue(pointer.x > last);
            assertEquals(percent, pointer.x, .001f);
            assertEquals(pointer.x, pointer.y, 0);
            last = pointer.x;
        }
        assertEquals(100f, last, 0);
    }

    @Test public void absoluteOnlyMouseUsesReducedGainInCenterButCoordinateInputStaysAbsolute() {
        pointer.configure(3840, 2160, 100);
        pointer.start(3, 700, 600);
        pointer.sample(3, 500, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(3, 520, 390, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(710, pointer.x, 0);
        assertEquals(595, pointer.y, 0);
        pointer.start(0, pointer.x, pointer.y);
        pointer.sample(0, 500, 400, 0, 0, 1001, 801, MotionEvent.ACTION_DOWN);
        assertEquals(1919.5f, pointer.x, 0);
        assertEquals(1079.5f, pointer.y, 0);
    }

    @Test public void sensitivityAndReversalApplyImmediatelyWithNoOvershoot() {
        pointer.configure(1920, 1080, 50);
        pointer.start(2, 1900, 0);
        pointer.sample(2, 50, 50, 100, -10, 400, 900, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(1919, pointer.x, 0);
        assertEquals(0, pointer.y, 0);
        pointer.sample(2, 49, 51, -1, 1, 400, 900, MotionEvent.ACTION_HOVER_MOVE);
        float slow = pointer.y;
        assertEquals(.25f, slow, 0);
        pointer.configure(1920, 1080, 100);
        pointer.sample(2, 48, 52, -1, 1, 400, 900, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(.5f, pointer.y - slow, 0);
        assertEquals(1919, pointer.x + pointer.y, .001f);
    }

    @Test public void absoluteFallbackReanchorsAfterSwitchAndReachesAllEdges() {
        pointer.configure(3408, 2272, 100);
        pointer.start(2, 1740, 800);
        pointer.sample(2, 0, 0, 5, 5, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        pointer.start(3, 374, 488);
        pointer.sample(3, 1510, 920, 0, 0, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(374, pointer.x, 0);
        assertEquals(488, pointer.y, 0);
        pointer.sample(3, 2435, 1119, 0, 0, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(3407, pointer.x, 0);
        assertEquals(2271, pointer.y, 0);
        pointer.sample(3, 0, 0, 0, 0, 2436, 1120, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(0, pointer.x, 0);
        assertEquals(0, pointer.y, 0);
    }

    private void coordinates(float x, float y, int action) {
        pointer.start(7, pointer.x, pointer.y);
        pointer.sample(7, x, y, 0, 0, 1001, 801, action);
    }

    @Test public void coordinateOnlyRetracesBothAxesAcrossBatchesAndButtonChanges() {
        for (int speed : new int[]{1, 23, 50, 100}) {
            pointer.reset();
            pointer.configure(3840, 2160, speed);
            pointer.start(7, 1043, 1370);
            coordinates(410, 520, MotionEvent.ACTION_HOVER_ENTER);
            coordinates(470, 480, MotionEvent.ACTION_HOVER_MOVE);
            assertEquals(1043 + 60 * MouseSpeed.gain(speed), pointer.x, .001f);
            assertEquals(1370 - 40 * MouseSpeed.gain(speed), pointer.y, .001f);
            coordinates(812, 120, MotionEvent.ACTION_HOVER_MOVE);
            float x = pointer.x, y = pointer.y;
            coordinates(812, 120, MotionEvent.ACTION_DOWN);
            // Coalesced drag samples, including an excursion beyond the host bounds.
            pointer.sample(7, 940, 60, 0, 0, 1001, 801, MotionEvent.ACTION_MOVE);
            assertTrue(pointer.x > x && pointer.y < y);
            pointer.sample(7, 1005, -10, 0, 0, 1001, 801, MotionEvent.ACTION_MOVE);
            assertEquals(3839, pointer.x, 0);
            assertEquals(0, pointer.y, 0);
            coordinates(812, 120, MotionEvent.ACTION_MOVE);
            assertEquals(x, pointer.x, .001f);
            assertEquals(y, pointer.y, .001f);
            coordinates(812, 120, MotionEvent.ACTION_UP);
            coordinates(410, 520, MotionEvent.ACTION_HOVER_MOVE);
            assertEquals(1043, pointer.x, .001f);
            assertEquals(1370, pointer.y, .001f);
        }
    }

    @Test public void buttonAndWheelJitterDoNotResetTheReturnPath() {
        pointer.configure(3840, 2160, 50);
        pointer.start(7, 1920, 1080);
        coordinates(500, 400, MotionEvent.ACTION_HOVER_MOVE);
        coordinates(850, 140, MotionEvent.ACTION_HOVER_MOVE);
        float x = pointer.x, y = pointer.y;
        coordinates(851, 139, MotionEvent.ACTION_SCROLL);
        coordinates(849, 141, MotionEvent.ACTION_DOWN);
        assertEquals(x, pointer.x, 0);
        assertEquals(y, pointer.y, 0);
        coordinates(500, 400, MotionEvent.ACTION_MOVE);
        coordinates(501, 399, MotionEvent.ACTION_UP);
        assertEquals(1920, pointer.x, .001f);
        assertEquals(1080, pointer.y, .001f);
        coordinates(850, 140, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(x, pointer.x, .001f);
        assertEquals(y, pointer.y, .001f);
    }

    @Test public void edgesAllowFineReversalEvenAfterOvershootingAndDoNotResetTheOtherAxis() {
        pointer.configure(3840, 2160, 50);
        pointer.start(7, 1919, 2154);
        coordinates(500, 400, MotionEvent.ACTION_HOVER_MOVE);
        coordinates(1000, 720, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(3839, pointer.x, 0);
        assertEquals(2159, pointer.y, 0);
        coordinates(999, 719, MotionEvent.ACTION_HOVER_MOVE);
        assertTrue(pointer.x < 3839 && pointer.x > 3838);
        assertEquals(2158.75f, pointer.y, .001f);
        coordinates(500, 718, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(1919, pointer.x, .001f);
    }

    @Test public void firstSamplePinnedOnPhoneCanStillReachThatEdgeAfterMovingAway() {
        pointer.configure(1920, 1080, 50);
        pointer.start(7, 814, 327);
        coordinates(0, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(814, pointer.x, 0);
        assertEquals(327, pointer.y, 0);
        coordinates(1, 799, MotionEvent.ACTION_HOVER_MOVE);
        coordinates(80, 720, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(834, pointer.x, .001f);
        assertEquals(307, pointer.y, .001f);
        coordinates(40, 760, MotionEvent.ACTION_HOVER_MOVE);
        // Use the whole return stroke instead of teleporting on the last pixel.
        assertTrue(pointer.x > 0 && pointer.x < 800);
        assertTrue(pointer.y > 350 && pointer.y < 1079);
        coordinates(0, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(0, pointer.x, 0);
        assertEquals(1079, pointer.y, 0);
    }

    @Test public void speedAndBoundsChangesDoNotMoveAStationaryMouseOrReplayTheOldCurve() {
        pointer.configure(3840, 2160, 50);
        pointer.start(7, 1900, 1000);
        coordinates(500, 400, MotionEvent.ACTION_HOVER_MOVE);
        coordinates(840, 180, MotionEvent.ACTION_HOVER_MOVE);
        float x = pointer.x, y = pointer.y;
        pointer.configure(3840, 2160, 100);
        coordinates(840, 180, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(x, pointer.x, 0);
        assertEquals(y, pointer.y, 0);
        coordinates(830, 190, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(x - 5, pointer.x, .001f);
        assertEquals(y + 5, pointer.y, .001f);
        pointer.sample(7, 500, 100, 0, 0, 601, 401, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(x - 5, pointer.x, .001f);
        assertEquals(y + 5, pointer.y, .001f);
        pointer.sample(7, 502, 104, 2, 4, 601, 401, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(x - 4, pointer.x, .001f);
        assertEquals(y + 7, pointer.y, .001f);
    }

    @Test public void buttonlessBridgeDownDoesNotInventASecondClickOrReplaceOtherButtons() {
        int mouse = MotionEvent.TOOL_TYPE_MOUSE;
        assertTrue(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_DOWN, 0, 0, mouse, 1f));
        assertFalse(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_DOWN, 2, 0, mouse, 1f));
        assertFalse(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_DOWN, 0, 2, mouse, 1f));
        assertFalse(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_DOWN, 0, 0, mouse, 0f));
        assertFalse(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_DOWN, 0, 0, MotionEvent.TOOL_TYPE_FINGER, 1f));
        assertFalse(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_UP, 0, 0, mouse, 1f));
        assertFalse(ExternalPointerTarget.missingPrimary(MotionEvent.ACTION_HOVER_ENTER, 0, 0, mouse, 1f));
    }

    @Test public void hoverExitAndReenterAtDistantHostCoordinateDoesNotJump() {
        pointer.configure(1920, 1080, 50);
        pointer.start(7, 960, 540);
        pointer.sample(7, 500, 10, 8, -4, 1080, 2400, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(962f, pointer.x, 0f);
        assertEquals(539f, pointer.y, 0f);

        // Cursor leaves the host window into system bars and re-enters at a far corner with zero relative delta.
        pointer.hoverExit();
        pointer.sample(7, 1079, 2399, 0, 0, 1080, 2400, MotionEvent.ACTION_HOVER_ENTER);
        assertEquals(962f, pointer.x, 0f);
        assertEquals(539f, pointer.y, 0f);

        // Next regular relative move continues smoothly from the anchored cursor.
        pointer.sample(7, 1075, 2395, -4, -4, 1080, 2400, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(961f, pointer.x, 0f);
        assertEquals(538f, pointer.y, 0f);
    }

    @Test public void hoverExitBeforeClickDragPreservesRelativeGainAndReanchorsCleanly() {
        pointer.configure(1920, 1080, 100);
        pointer.start(7, 400, 300);
        pointer.sample(7, 980, 400, 4, 0, 1000, 800, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(402f, pointer.x, 0f);

        // Android emits HOVER_EXIT right before ACTION_DOWN; drag MOVE can arrive with zero relative axes.
        pointer.hoverExit();
        pointer.sample(7, 980, 400, 0, 0, 1000, 800, MotionEvent.ACTION_DOWN);
        pointer.sample(7, 990, 410, 0, 0, 1000, 800, MotionEvent.ACTION_MOVE);
        assertEquals(407f, pointer.x, 0f);
        assertEquals(305f, pointer.y, 0f);
    }

    @Test public void absoluteOnlyMouseDoesNotJumpOnHoverExitOrReenter() {
        pointer.configure(1920, 1080, 100);
        pointer.start(5, 800, 500);
        pointer.sample(5, 500, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(5, 520, 410, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(810f, pointer.x, 0f);
        assertEquals(505f, pointer.y, 0f);

        pointer.hoverExit();
        pointer.sample(5, 50, 750, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_ENTER);
        assertEquals(810f, pointer.x, 0f);
        assertEquals(505f, pointer.y, 0f);

        // Even if HOVER_ENTER arrives without a prior HOVER_EXIT, never synthesize a jump.
        pointer.sample(5, 600, 200, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_ENTER);
        assertEquals(810f, pointer.x, 0f);
        assertEquals(505f, pointer.y, 0f);

        // Batched HOVER_MOVE right after hoverExit re-anchors on first sample and moves on second.
        pointer.hoverExit();
        pointer.sample(5, 400, 300, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(810f, pointer.x, 0f);
        assertEquals(505f, pointer.y, 0f);
        pointer.sample(5, 420, 310, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(820f, pointer.x, 0f);
        assertEquals(510f, pointer.y, 0f);
    }

    @Test public void absoluteOnlyMouseReenteringBesideAnyPhoneEdgeDoesNotTeleport() {
        // Right edge: 1px step from 999 -> 1000 after re-entry must move by base gain, not jump to 1919.
        pointer.configure(1920, 1080, 100);
        pointer.start(5, 810, 500);
        pointer.sample(5, 500, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        pointer.hoverExit();
        pointer.sample(5, 999, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_ENTER);
        assertEquals(810f, pointer.x, 0f);
        pointer.sample(5, 1000, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(810.5f, pointer.x, 0.001f);

        // Moving away from the edge and then reversing back restores full edge reach smoothly.
        pointer.sample(5, 900, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertTrue(pointer.x < 810f);
        pointer.sample(5, 1000, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(1919f, pointer.x, 0f);

        // Left, top, and bottom edge re-entries after mode switch (hoverExit) also keep base gain.
        pointer.start(5, 900, 540);
        pointer.hoverExit();
        pointer.sample(5, 1, 1, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_ENTER);
        pointer.sample(5, 0, 0, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(899.5f, pointer.x, 0.001f);
        assertEquals(539.5f, pointer.y, 0.001f);

        pointer.hoverExit();
        pointer.sample(5, 500, 799, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_ENTER);
        pointer.sample(5, 500, 800, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(540f, pointer.y, 0.001f);

        // Batched historical samples right beside right edge after hoverExit stay bounded.
        pointer.hoverExit();
        pointer.sample(5, 998, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(5, 999, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        pointer.sample(5, 1000, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(900.5f, pointer.x, 0.001f);

        // Near-edge re-entry that clamps to display edge under base gain must respond on first reverse pixel.
        pointer.start(5, 1918, 500);
        pointer.hoverExit();
        pointer.sample(5, 990, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_ENTER);
        pointer.sample(5, 1000, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(1919f, pointer.x, 0f);
        pointer.sample(5, 999, 400, 0, 0, 1001, 801, MotionEvent.ACTION_HOVER_MOVE);
        assertEquals(1918.5f, pointer.x, 0.001f);
    }
}
