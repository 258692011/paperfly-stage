package cn.paperfly.workbench;

import cn.paperfly.workbench.CrossAppLaunchPolicy.RootSnapshot;
import cn.paperfly.workbench.ExternalTaskActivationPolicy.Action;
import cn.paperfly.workbench.ExternalTaskActivationPolicy.Decision;
import cn.paperfly.workbench.ExternalTaskActivationPolicy.EventKind;
import cn.paperfly.workbench.ExternalTaskActivationPolicy.WindowState;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ExternalTaskActivationPolicyTest {
    private static final Object TOKEN = new Object();
    private static final Object OTHER_TOKEN = new Object();

    private static WindowState window(boolean active, boolean restorePending,
                                      boolean physicalHandoff, boolean physicalInProgress,
                                      long selfMutationAt, long activationNotifyAt) {
        return new WindowState("win-wechat", 20, "com.tencent.mm", 0, 63, TOKEN,
                active, true, restorePending, false, physicalHandoff, physicalInProgress,
                selfMutationAt, activationNotifyAt);
    }

    @Test public void reclaimsPausedSideTaskStuckHiddenOnDisplayZero() {
        WindowState paused = window(false, false, false, false, 1000L, 0L);
        RootSnapshot hiddenOnZero = new RootSnapshot(63, 0, 0, false,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED,
                2000L, true, paused, Collections.singletonList(hiddenOnZero));
        assertEquals(Action.RECLAIM_HIDDEN_AND_SELECT, decision.action);
        assertEquals("win-wechat", decision.windowId);
        assertEquals(20, decision.displayId);
        assertEquals(63, decision.taskId);
        assertSame(TOKEN, decision.taskToken);
        assertTrue(decision.needsResume);
    }

    @Test public void ignoresVisibleActiveTaskMovedToDisplayZero() {
        WindowState active = window(true, false, false, false, 1000L, 0L);
        RootSnapshot visibleOnZero = new RootSnapshot(63, 0, 0, true,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.MOVED_TO_FRONT,
                2000L, true, active, Collections.singletonList(visibleOnZero));
        assertEquals(Action.IGNORE, decision.action);
    }

    @Test public void ignoresPausedTaskAlreadyVisibleOnDisplayZero() {
        WindowState paused = window(false, false, false, false, 1000L, 0L);
        RootSnapshot visibleOnZero = new RootSnapshot(63, 0, 0, true,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED,
                2000L, true, paused, Collections.singletonList(visibleOnZero));
        assertEquals(Action.IGNORE, decision.action);
    }

    @Test public void ignoresActiveTaskTemporarilyInvisibleOnDisplayZero() {
        WindowState active = window(true, false, false, false, 1000L, 0L);
        RootSnapshot transitioningOnZero = new RootSnapshot(63, 0, 0, false,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED,
                2000L, true, active, Collections.singletonList(transitioningOnZero));
        assertEquals(Action.IGNORE, decision.action);
    }

    @Test public void ignoresDisplayZeroReclaimWhenTargetDisplayStillHasTask() {
        WindowState paused = window(false, false, false, false, 1000L, 0L);
        RootSnapshot hiddenOnZero = new RootSnapshot(63, 0, 0, false,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        RootSnapshot otherOnTarget = new RootSnapshot(77, 20, 0, true,
                "com.other.app", "com.other.app", OTHER_TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED,
                2000L, true, paused, Arrays.asList(hiddenOnZero, otherOnTarget));
        assertEquals(Action.IGNORE, decision.action);
    }

    @Test public void promotesNonFocusedSideTaskActivatedInPlace() {
        WindowState active = window(true, false, false, false, 1000L, 0L);
        RootSnapshot inPlace = new RootSnapshot(63, 20, 0, true,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision moved = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.MOVED_TO_FRONT,
                2000L, true, active, Collections.singletonList(inPlace));
        assertEquals(Action.SELECT_IN_PLACE, moved.action);
        assertFalse(moved.needsResume);

        Decision restart = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.ACTIVITY_RESTART,
                2000L, true, active, Collections.singletonList(inPlace));
        assertEquals(Action.SELECT_IN_PLACE, restart.action);
        assertFalse(restart.needsResume);

        // Non-explicit display-changed on an active in-place task is ignored.
        Decision displayOnly = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED,
                2000L, true, active, Collections.singletonList(inPlace));
        assertEquals(Action.IGNORE, displayOnly.action);
    }

    @Test public void acceleratesOnlyExactMovesFromTheFocusedDisplayToAnEmptyOwner() {
        WindowState active = window(true, false, false, false, 0, 0);
        WindowState paused = window(false, false, false, false, 0, 0);
        RootSnapshot visible = new RootSnapshot(63, 19, 0, true,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        RootSnapshot hidden = new RootSnapshot(63, 19, 0, false,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        RootSnapshot occupied = new RootSnapshot(78, 20, 0, true,
                "other", "other", OTHER_TOKEN, true);
        RootSnapshot stale = new RootSnapshot(63, 19, 0, true,
                "com.tencent.mm", "com.tencent.mm", OTHER_TOKEN, true);
        Decision decision = activationFrom(19, active, visible);
        assertEquals(Action.RETURN_FROM_FOCUSED, decision.action);
        assertEquals(20, decision.displayId);
        assertSame(TOKEN, decision.taskToken);
        assertFalse(decision.needsResume);
        assertEquals(Action.RETURN_FROM_FOCUSED, activationFrom(19, paused, hidden).action);
        assertTrue(activationFrom(19, paused, hidden).needsResume);
        assertEquals(Action.IGNORE, activationFrom(19, active, visible, occupied).action);
        assertEquals(Action.IGNORE, activationFrom(19, active, hidden).action);
        assertEquals(Action.IGNORE, activationFrom(19, active, stale).action);
        assertEquals(Action.IGNORE, activationFrom(18, active, visible).action);
        assertEquals(Action.IGNORE, activationFrom(-1, active, visible).action);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(true, true, false, 19,
                EventKind.DISPLAY_CHANGED, 2000L, false, active, Collections.singletonList(visible)).action);
    }

    @Test public void staleWindowTaskTokenOrPauseStateInvalidatesFastReturn() {
        Decision decision = new Decision(Action.RETURN_FROM_FOCUSED, "target", 20, 63, TOKEN, true);
        assertTrue(decision.matchesHandoff(new CrossAppLaunchPolicy.HandoffPlan("target", 20, 19, 63, TOKEN, true)));
        assertFalse(decision.matchesHandoff(new CrossAppLaunchPolicy.HandoffPlan("other", 20, 19, 63, TOKEN, true)));
        assertFalse(decision.matchesHandoff(new CrossAppLaunchPolicy.HandoffPlan("target", 21, 19, 63, TOKEN, true)));
        assertFalse(decision.matchesHandoff(new CrossAppLaunchPolicy.HandoffPlan("target", 20, 19, 64, TOKEN, true)));
        assertFalse(decision.matchesHandoff(new CrossAppLaunchPolicy.HandoffPlan("target", 20, 19, 63, OTHER_TOKEN, true)));
        assertFalse(decision.matchesHandoff(new CrossAppLaunchPolicy.HandoffPlan("target", 20, 19, 63, TOKEN, false)));
    }

    private static Decision activationFrom(int focused, WindowState target, RootSnapshot... roots) {
        return ExternalTaskActivationPolicy.decide(true, true, false, focused,
                EventKind.DISPLAY_CHANGED, 2000L, true, target, Arrays.asList(roots));
    }

    @Test public void promotesPausedSideTaskActivatedInPlaceWithResumeFlag() {
        WindowState paused = window(false, false, false, false, 1000L, 0L);
        RootSnapshot inPlace = new RootSnapshot(63, 20, 0, false,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.ACTIVITY_RESTART,
                2000L, true, paused, Collections.singletonList(inPlace));
        assertEquals(Action.SELECT_IN_PLACE, decision.action);
        assertTrue(decision.needsResume);
    }

    @Test public void ignoresAlreadyFocusedPrimaryDisplay() {
        WindowState active = window(true, false, false, false, 1000L, 0L);
        RootSnapshot inPlace = new RootSnapshot(63, 20, 0, true,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        Decision decision = ExternalTaskActivationPolicy.decide(
                true, true, false, 20, EventKind.MOVED_TO_FRONT,
                2000L, true, active, Collections.singletonList(inPlace));
        assertEquals(Action.IGNORE, decision.action);
    }

    @Test public void queuedPauseCallbackIsNotANewActivationAfterSlowRecovery() {
        WindowState paused = window(false, false, false, false, 1080L, 0L);
        // setHidden triggered a callback before the visibility transaction finished.
        assertFalse(ExternalTaskActivationPolicy.canProceed(true, false, 1077L, true, paused));
        assertFalse(ExternalTaskActivationPolicy.canProceed(true, false, 1085L, true, paused));
        assertTrue(ExternalTaskActivationPolicy.canProceed(true, false, 2430L, true, paused));
    }

    @Test public void suppressesSelfMutationsCooldownAndLifecycleGuards() {
        RootSnapshot hiddenOnZero = new RootSnapshot(63, 0, 0, false,
                "com.tencent.mm", "com.tencent.mm", TOKEN, true);
        // Inside self-mutation suppression window (also filtered by cheap pre-filter before Binder IPC)
        WindowState recentMutation = window(false, false, false, false, 1000L, 0L);
        assertFalse(ExternalTaskActivationPolicy.canProceed(true, false, 1500L, true, recentMutation));
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 1500L, true,
                recentMutation,
                Collections.singletonList(hiddenOnZero)).action);
        // Inside activation cooldown window
        WindowState inCooldown = window(false, false, false, false, 1000L, 2000L);
        assertFalse(ExternalTaskActivationPolicy.canProceed(true, false, 2300L, true, inCooldown));
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2300L, true,
                inCooldown,
                Collections.singletonList(hiddenOnZero)).action);
        assertTrue(ExternalTaskActivationPolicy.canProceed(
                true, false, 2500L, true, window(false, false, false, false, 1000L, 2000L)));
        // Host hidden / not presented / background handoff / physical handoff / restorePending
        WindowState ok = window(false, false, false, false, 1000L, 0L);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                false, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true,
                ok, Collections.singletonList(hiddenOnZero)).action);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, false, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true,
                ok, Collections.singletonList(hiddenOnZero)).action);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, true, 19, EventKind.DISPLAY_CHANGED, 2000L, true,
                ok, Collections.singletonList(hiddenOnZero)).action);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true,
                window(false, true, false, false, 1000L, 0L),
                Collections.singletonList(hiddenOnZero)).action);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true,
                window(false, false, true, false, 1000L, 0L),
                Collections.singletonList(hiddenOnZero)).action);
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true,
                window(false, false, false, true, 1000L, 0L),
                Collections.singletonList(hiddenOnZero)).action);
    }

    @Test public void enforcesExactTokenUserPackageAndIsolation() {
        WindowState paused = window(false, false, false, false, 1000L, 0L);
        // Wrong token
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true, paused,
                Collections.singletonList(new RootSnapshot(63, 0, 0, false,
                        "com.tencent.mm", "com.tencent.mm", OTHER_TOKEN, true))).action);
        // Clone user mismatch
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true, paused,
                Collections.singletonList(new RootSnapshot(63, 0, 10, false,
                        "com.tencent.mm", "com.tencent.mm", TOKEN, true))).action);
        // Non-isolated container
        assertEquals(Action.IGNORE, ExternalTaskActivationPolicy.decide(
                true, true, false, 19, EventKind.DISPLAY_CHANGED, 2000L, true, paused,
                Collections.singletonList(new RootSnapshot(63, 0, 0, false,
                        "com.tencent.mm", "com.tencent.mm", TOKEN, false))).action);
    }
}
