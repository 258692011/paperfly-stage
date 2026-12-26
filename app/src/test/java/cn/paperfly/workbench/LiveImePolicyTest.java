package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static cn.paperfly.workbench.LiveImePolicy.*;
import static org.junit.Assert.*;

public class LiveImePolicyTest {
    @Test public void ordinaryDisplayFollowsThePresentationForEveryConnection() {
        assertSame(LOCAL, forDisplay(true, false, false));
        assertSame(PHONE, forDisplay(true, false, true));
        assertEquals(CHANGED, PHONE.change(false, false, policy -> policy == LOCAL));
        assertEquals(0, LOCAL.value);
        assertEquals(1, PHONE.value);
    }

    @Test public void failedRestoreCanBeRetriedWithoutRewritingOtherDisplays() {
        List<LiveImePolicy> attempts = new ArrayList<>();
        assertEquals(FAILED, PHONE.change(false, false, next -> {
            attempts.add(next);
            return false;
        }));
        assertEquals(CHANGED, PHONE.change(false, false, attempts::add));
        assertEquals(0, LOCAL.change(false, false, attempts::add));
        assertEquals(0, PHONE.change(true, false, attempts::add));
        assertEquals(0, SYSTEM.change(false, false, attempts::add));
        assertEquals(Arrays.asList(LOCAL, LOCAL), attempts);
    }

    @Test public void replacementWarnsOnlyForADegradedExternalKeyboard() {
        LiveImePolicy replacement = configure(true, true, policy -> policy == LOCAL);
        assertTrue(replacement.phoneImeFailed(true));
        assertFalse(replacement.phoneImeFailed(false));
        assertFalse(PHONE.phoneImeFailed(true));
        assertFalse(SYSTEM.phoneImeFailed(true));
    }

    @Test public void rejectedRestoreStillClearsThePhoneKeyboard() {
        assertTrue(needsRebind(FAILED, false));
        assertFalse(needsRebind(FAILED, true));
        assertTrue(needsRebind(CHANGED, true));
        assertTrue(needsRebind(CHANGED | FAILED, true));
        assertFalse(needsRebind(0, false));
        assertFalse(needsRebind(0, true));
    }

    @Test public void stableCanvasKeepsTheKeyboardOutsideTheClippedBuffer() {
        assertSame(PHONE, forDisplay(true, true, true));
        assertSame(PHONE, forDisplay(true, true, false));
        assertEquals(0, PHONE.layoutDisplay(7, false));
        assertFalse(PHONE.settleFocus(false));
    }

    @Test public void untrustedDisplaysAreLeftToAndroid() {
        for (boolean extended : new boolean[]{true, false}) {
            assertSame(SYSTEM, forDisplay(false, false, extended));
            assertSame(SYSTEM, configure(false, extended, policy -> {
                throw new AssertionError("Cannot override an untrusted display");
            }));
        }
    }

    @Test public void newAndReplacementDisplaysStartWithTheRightPolicy() {
        List<LiveImePolicy> applied = new ArrayList<>();
        assertSame(PHONE, configure(true, true, applied::add));
        assertSame(LOCAL, configure(true, false, applied::add));
        assertEquals(Arrays.asList(PHONE, LOCAL), applied);
    }

    @Test public void unavailablePhonePolicyFallsBackToTheWindowKeyboard() {
        List<LiveImePolicy> attempted = new ArrayList<>();
        LiveImePolicy actual = configure(true, true, policy -> {
            attempted.add(policy);
            return policy == LOCAL;
        });
        assertEquals(Arrays.asList(PHONE, LOCAL), attempted);
        assertSame(LOCAL, actual);
        assertEquals(8, actual.keyboardDisplay(8));
        assertEquals(8, actual.layoutDisplay(8, true));
    }

    @Test public void backChecksThePhoneWithoutResizingExternalContent() {
        assertEquals(0, PHONE.keyboardDisplay(8));
        assertEquals(8, PHONE.layoutDisplay(8, true));
        assertEquals(9, PHONE.layoutDisplay(9, true));
        assertEquals(8, LOCAL.keyboardDisplay(8));
        assertEquals(8, LOCAL.layoutDisplay(8, false));
    }

    @Test public void firstShortTouchpadTapCanWaitForSharedFocus() {
        assertTrue(PHONE.settleFocus(true));
        assertTrue(LOCAL.settleFocus(false));
        LiveFocusPolicy.ImeHandoff handoff = new LiveFocusPolicy.ImeHandoff();
        handoff.start(0, 7, PHONE.settleFocus(true) ? 320 : 0, 100);
        assertEquals(0, handoff.delayMs(7, LiveTouchTracker.ACTION_DOWN, 101, 12, 24, 101));
        assertEquals(LiveFocusPolicy.ImeHandoff.SETTLE_MS - 12,
                handoff.delayMs(7, LiveTouchTracker.ACTION_UP, 101, 12, 24, 112));
        handoff.start(7, 7, 320, 130);
        assertFalse(handoff.pending());
    }

    @Test public void routeReadbackRepairsSilentOverridesAndHonorsManagedDisplays() {
        assertSame(PHONE, PHONE.observed(-1));
        assertSame(LOCAL, PHONE.observed(0));
        assertSame(PHONE, LOCAL.observed(1));
        assertEquals(CHANGED, PHONE.change(false, true, 2, next -> next == PHONE));
        assertEquals(FAILED, LOCAL.change(false, false, 2, next -> false));
        assertSame(SYSTEM, SYSTEM.observed(0));
        assertEquals(0, SYSTEM.change(false, true, 2, next -> { throw new AssertionError(); }));
        assertTrue(SYSTEM.systemManaged(true));
        assertTrue(PHONE.systemManaged(false));
        assertFalse(PHONE.systemManaged(true));
    }

    @Test public void presentationTouchMayTakeWindowFocusEvenOnTheSameRootTask() {
        LiveFocusPolicy.ImeHandoff tap = new LiveFocusPolicy.ImeHandoff();
        tap.start(7, 7, 320, 100, true);
        assertEquals(0, tap.delayMs(7, LiveTouchTracker.ACTION_DOWN, 101, 12, 24, 101));
        assertEquals(36, tap.delayMs(7, LiveTouchTracker.ACTION_UP, 101, 12, 24, 112));
        tap.start(7, 7, 320, 100, true);
        tap.delayMs(7, LiveTouchTracker.ACTION_DOWN, 101, 12, 24, 101);
        assertEquals(0, tap.delayMs(7, LiveTouchTracker.ACTION_MOVE, 101, 120, 24, 106));
        assertEquals(0, tap.delayMs(7, LiveTouchTracker.ACTION_UP, 101, 120, 24, 109));
        tap.start(7, 7, 320, 100, false);
        assertFalse(tap.pending());
    }
}
