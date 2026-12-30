package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveFocusPolicyTest {
    @Test public void workbenchDisplaysShareOneInputTarget(){
        int ownFocus=1<<5;
        int otherFlags=(1<<1)|(1<<3)|(1<<8);
        assertEquals(otherFlags,LiveFocusPolicy.withSharedFocus(otherFlags|ownFocus,ownFocus));
        assertEquals(otherFlags,LiveFocusPolicy.withSharedFocus(otherFlags,ownFocus));
        assertEquals(0,LiveFocusPolicy.withSharedFocus(0,0));
    }

    @Test public void restoresTaskFocusabilityOnRedmiK80UltraWithAndroid17(){
        assertTrue(LiveFocusPolicy.restoreTaskFocusability("Xiaomi","dali",37));
        assertFalse(LiveFocusPolicy.restoreTaskFocusability("Xiaomi","dali",36));
        assertFalse(LiveFocusPolicy.restoreTaskFocusability("Xiaomi","violin",37));
        assertFalse(LiveFocusPolicy.restoreTaskFocusability("Honor","dali",37));
    }

    @Test public void missedFrameOnlyRepairsVerifiedReusedTasksWithoutFocus(){
        assertTrue(LiveFocusPolicy.repairMissedFrameFocusability(36,true,false,true,true));
        assertFalse(LiveFocusPolicy.repairMissedFrameFocusability(35,true,false,true,true));
        assertFalse(LiveFocusPolicy.repairMissedFrameFocusability(36,false,false,true,true));
        assertFalse(LiveFocusPolicy.repairMissedFrameFocusability(36,true,true,true,true));
        assertFalse(LiveFocusPolicy.repairMissedFrameFocusability(36,true,false,false,true));
        assertFalse(LiveFocusPolicy.repairMissedFrameFocusability(36,true,false,true,false));
    }

    @Test public void localKeyboardSwitchOnlyDefersFirstShortRelease() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(2, 3, 320, 100);
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_DOWN, 88, 100, 80, 101));
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_MOVE, 88, 111, 78, 105));
        assertEquals(LiveFocusPolicy.ImeHandoff.SETTLE_MS - 10,
                handoff.delayMs(3, LiveTouchTracker.ACTION_UP, 88, 112, 80, 110));
        assertFalse(handoff.pending());
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_DOWN, 111, 100, 80, 111));
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_UP, 111, 100, 80, 112));
    }

    @Test public void hostMenuAndResetTransitionsAlsoArmHandoff() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        for (int previous : new int[]{-1, 0}) {
            handoff.start(previous, 3, 320, 100);
            assertTrue(handoff.pending());
            assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_DOWN, 50, 40, 40, 102));
            assertEquals(LiveFocusPolicy.ImeHandoff.SETTLE_MS - 12,
                    handoff.delayMs(3, LiveTouchTracker.ACTION_UP, 50, 42, 41, 112));
            assertFalse(handoff.pending());
        }
    }

    @Test public void implicitDownFromTouchFocusProtectsImmediateRelease() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(-1, 5, 320, 200);
        handoff.recordImplicitDown(5, 199, 120, 300, 201);
        assertTrue(handoff.pending());
        assertEquals(LiveFocusPolicy.ImeHandoff.SETTLE_MS - 8,
                handoff.delayMs(5, LiveTouchTracker.ACTION_UP, 199, 121, 299, 208));
        assertFalse(handoff.pending());
    }

    @Test public void sameDisplayHostTargetAndFallbackKeyboardDoNotArmHandoff() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(3, 3, 320, 100);
        assertFalse(handoff.pending());
        handoff.start(2, 0, 320, 100);
        assertFalse(handoff.pending());
        handoff.start(2, -1, 320, 100);
        assertFalse(handoff.pending());
        handoff.start(2, 3, 0, 100);
        assertFalse(handoff.pending());
    }

    @Test public void dragCancellationAndMultitouchDisarmEvenIfFingerReturnsToOrigin() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        for (int action : new int[]{LiveTouchTracker.ACTION_MOVE, LiveTouchTracker.ACTION_CANCEL,
                LiveTouchTracker.ACTION_POINTER_DOWN, LiveTouchTracker.ACTION_DOWN}) {
            handoff.start(2, 3, 160, 100);
            handoff.delayMs(3, LiveTouchTracker.ACTION_DOWN, 77, 100, 80, 101);
            float x = action == LiveTouchTracker.ACTION_MOVE ? 109 : 100;
            assertEquals(0, handoff.delayMs(3, action, 77, x, 80, 104));
            assertFalse(handoff.pending());
            assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_UP, 77, 100, 80, 109));
        }
    }

    @Test public void unrelatedOrLateReleaseCannotConsumeAnotherSwitch() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(2, 3, 320, 100);
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_UP, 77, 0, 0, 101));
        int deadline = (int) (100 + LiveFocusPolicy.ImeHandoff.SETTLE_MS);
        for (int[] up : new int[][]{{2, 77, 110}, {3, 78, 110}, {3, 77, deadline}, {3, 77, 200}}) {
            handoff.start(2, 3, 320, 100);
            handoff.delayMs(3, LiveTouchTracker.ACTION_DOWN, 77, 100, 80, 101);
            assertEquals(0, handoff.delayMs(up[0], LiveTouchTracker.ACTION_UP, up[1], 100, 80, up[2]));
            assertFalse(handoff.pending());
        }
    }

    @Test public void supportedPointersCoverFingerStylusAndPrimaryMouseOnly() {
        assertTrue(LiveFocusPolicy.ImeHandoff.isSupportedPointer(1, LiveFocusPolicy.ImeHandoff.TOOL_FINGER, 0));
        assertTrue(LiveFocusPolicy.ImeHandoff.isSupportedPointer(1, LiveFocusPolicy.ImeHandoff.TOOL_STYLUS, 0));
        assertTrue(LiveFocusPolicy.ImeHandoff.isSupportedPointer(1, LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, 0));
        assertTrue(LiveFocusPolicy.ImeHandoff.isSupportedPointer(
                1, LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, LiveFocusPolicy.ImeHandoff.BUTTON_PRIMARY));
        assertFalse(LiveFocusPolicy.ImeHandoff.isSupportedPointer(2, LiveFocusPolicy.ImeHandoff.TOOL_FINGER, 0));
        assertFalse(LiveFocusPolicy.ImeHandoff.isSupportedPointer(1, LiveFocusPolicy.ImeHandoff.TOOL_MOUSE, 2));
        assertFalse(LiveFocusPolicy.ImeHandoff.isSupportedPointer(1, 0, 0));
    }

    @Test public void diagonalDragBeyondRadialSlopDisarmsEvenIfPointerReturnsToOrigin() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(2, 3, 160, 100); // slop = 8 px, radial^2 = 64
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_DOWN, 77, 100, 80, 101));
        // (5, 5) has distance^2 = 50 <= 64: still within radial tap slop.
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_MOVE, 77, 105, 85, 103));
        assertTrue(handoff.pending());
        // (7, 7) has distance^2 = 98 > 64: disarms immediately.
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_MOVE, 77, 107, 87, 105));
        assertFalse(handoff.pending());
        assertEquals(0, handoff.delayMs(3, LiveTouchTracker.ACTION_UP, 77, 100, 80, 110));
    }

    @Test public void staleAsyncLayoutProbeCannotClearNewerFocus() {
        // Probe started when display 5 was not focused, but focus moved to 5 before probe returned.
        assertFalse(LiveFocusPolicy.shouldInvalidateStaleFocus(false, 4, 5, 5, 5, true));
        // Probe started when display 5 was focused, but a newer focus transaction bumped generation.
        assertFalse(LiveFocusPolicy.shouldInvalidateStaleFocus(true, 4, 5, 5, 5, true));
        // Different window instance on the same display ID must not be invalidated.
        assertFalse(LiveFocusPolicy.shouldInvalidateStaleFocus(true, 4, 4, 5, 5, false));
        // Focused at probe start, unchanged focus generation, same window, same display: safe to invalidate.
        assertTrue(LiveFocusPolicy.shouldInvalidateStaleFocus(true, 4, 4, 5, 5, true));
        // Display 0 / negative never invalidated via virtual probe.
        assertFalse(LiveFocusPolicy.shouldInvalidateStaleFocus(true, 4, 4, 0, 0, true));
    }

    @Test public void externalTapGraceIsOneShotAndCannotReturnAfterADrag() {
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(4, 4, 160, 100, true);
        assertEquals(0, handoff.delayMs(4, LiveTouchTracker.ACTION_DOWN, 100, 6, 7, 100));
        assertEquals(48, handoff.delayMs(4, LiveTouchTracker.ACTION_UP, 100, 6, 7, 100));
        assertFalse(handoff.pending());
        handoff.start(4, 4, 160, 200, true);
        assertEquals(0, handoff.delayMs(4, LiveTouchTracker.ACTION_DOWN, 200, 6, 7, 201));
        assertEquals(0, handoff.delayMs(4, LiveTouchTracker.ACTION_MOVE, 200, 16, 7, 207));
        assertFalse(handoff.pending());
        assertEquals(0, handoff.delayMs(4, LiveTouchTracker.ACTION_UP, 200, 6, 7, 214));
        handoff.start(4, 4, 160, 300, true);
        assertEquals(0, handoff.delayMs(4, LiveTouchTracker.ACTION_DOWN, 300, 6, 7, 300));
        assertEquals(0, handoff.delayMs(4, LiveTouchTracker.ACTION_UP, 300, 6, 7, 380));
    }

    @Test public void mouseButtonPairLeavesOnlyTheRemainingHandoffTimeOnUp() {
        for (boolean implicit : new boolean[]{false, true}) {
            LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
            handoff.start(2, 3, 160, 100);
            if (implicit) {
                handoff.rememberMouse(3, 20);
                handoff.recordImplicitDown(3, 95, 80, 40, 101);
            } else assertEquals(0, handoff.pointerDelayMs(3, 0, 95, 80, 40, 101, 3, 20, 0));
            assertEquals(0, handoff.pointerDelayMs(3, 11, 95, 80, 40, 102, 3, 20, 1));
            assertEquals(0, handoff.pointerDelayMs(3, 2, 95, 81, 40, 110, 3, 20, 0));
            assertEquals(0, handoff.pointerDelayMs(3, 12, 95, 81, 40, 130, 3, 20, 1));
            assertEquals(16, handoff.pointerDelayMs(3, 1, 95, 81, 40, 132, 3, 20, 0));
            assertFalse(handoff.pending());
        }
    }

    @Test public void otherButtonsDevicesGesturesAndDragsDoNotInheritMouseHandoff() {
        int[][] interruptions = {
                {3, 11, 95, 80, 20, 2}, {3, 12, 95, 80, 30, 1}, {4, 11, 95, 80, 20, 1},
                {3, 12, 94, 80, 20, 1}, {3, 2, 95, 99, 20, 0}, {3, 3, 95, 80, 20, 0},
                {3, 1, 95, 80, 21, 0}
        };
        for (int[] sample : interruptions) {
            LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
            handoff.start(2, 3, 160, 100);
            handoff.pointerDelayMs(3, 0, 95, 80, 40, 101, 3, 20, 0);
            assertEquals(0, handoff.pointerDelayMs(sample[0], sample[1], sample[2], sample[3],
                    40, 110, 3, sample[4], sample[5]));
            assertFalse(handoff.pending());
            assertEquals(0, handoff.pointerDelayMs(3, 1, 95, 80, 40, 132, 3, 20, 0));
        }
    }
}
