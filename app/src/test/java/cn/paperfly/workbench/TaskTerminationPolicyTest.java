package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TaskTerminationPolicyTest {
    @Test
    public void forceStopsSingleClosedAppAndRemovesOwnedTask() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, tasks,
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.other.app", 0)),
                Collections.singletonList(99));
        assertEquals(Collections.singletonList(42), plan.taskIdsToRemove);
        assertTrue(plan.forceStop);
        assertFalse(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void skipsForceStopWhenSamePackageAndUserStillOpenInAnotherWindow() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, tasks,
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.example.app", 0)),
                Collections.singletonList(43));
        assertEquals(Collections.singletonList(42), plan.taskIdsToRemove);
        assertFalse(plan.forceStop);
        assertFalse(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void allowsForceStopForCloneUserWhenPrimaryUserIsStillOpen() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                new TaskTerminationPolicy.OwnedTask(77, 15, 999, "com.tencent.mm", "com.tencent.mm"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                15, "com.tencent.mm", 999, 77, tasks,
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.tencent.mm", 0)),
                Collections.singletonList(55));
        assertEquals(Collections.singletonList(77), plan.taskIdsToRemove);
        assertTrue(plan.forceStop);
        assertFalse(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void neverForceStopsWorkbenchItself() {
        for (String protectedPkg : Arrays.asList(
                TaskTerminationPolicy.WORKBENCH_PACKAGE,
                TaskTerminationPolicy.PREVIEW_WORKBENCH_PACKAGE)) {
            assertTrue(TaskTerminationPolicy.isProtectedWorkbenchPackage(protectedPkg));
            assertFalse(TaskTerminationPolicy.canForceStop(protectedPkg, 0, Collections.emptyList()));
            List<TaskTerminationPolicy.OwnedTask> tasks = Collections.singletonList(
                    new TaskTerminationPolicy.OwnedTask(11, 10, 0, protectedPkg, protectedPkg));
            TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                    10, protectedPkg, 0, 11,
                    tasks, Collections.emptyList(), Collections.emptyList());
            assertFalse(plan.forceStop);
            assertTrue(plan.taskIdsToRemove.isEmpty());
        }
        assertFalse(TaskTerminationPolicy.isProtectedWorkbenchPackage("com.example.app"));
    }

    @Test
    public void preservesUnrelatedTaskOnDisplayForFallbackHandoff() {
        List<TaskTerminationPolicy.OwnedTask> tasks = Arrays.asList(
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app"),
                new TaskTerminationPolicy.OwnedTask(43, 10, 0, "com.unrelated.app", "com.unrelated.app"),
                new TaskTerminationPolicy.OwnedTask(44, 0, 0, "com.example.app", "com.example.app"));
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, tasks, Collections.emptyList(), Collections.emptyList());
        assertEquals(Collections.singletonList(42), plan.taskIdsToRemove);
        assertTrue(plan.forceStop);
        assertTrue(plan.hasOtherTasksOnDisplay);
    }

    @Test
    public void includesKnownTaskIdWhenDisplayIsEmptyUnlessOwnedByPeer() {
        TaskTerminationPolicy.Plan removedKnown = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Collections.emptyList(),
                Collections.emptyList(), Collections.singletonList(88));
        assertEquals(Collections.singletonList(42), removedKnown.taskIdsToRemove);
        assertTrue(removedKnown.forceStop);

        TaskTerminationPolicy.Plan protectedKnown = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Collections.emptyList(),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.example.app", 0)),
                Collections.singletonList(42));
        assertTrue(protectedKnown.taskIdsToRemove.isEmpty());
        assertFalse(protectedKnown.forceStop);
    }

    @Test
    public void skipsFallbackHandoffForDrainedOrDyingTargetTask() {
        TaskTerminationPolicy.OwnedTask target =
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app");
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Collections.singletonList(target),
                Collections.emptyList(), Collections.emptyList());

        assertTrue(TaskTerminationPolicy.hasPlannedTasksRemaining(10, plan, Collections.singletonList(target)));
        assertFalse(TaskTerminationPolicy.hasPlannedTasksRemaining(10, plan, Collections.emptyList()));

        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.emptyList()));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.singletonList(target)));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 0, true, Collections.singletonList(target)));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, false, Collections.singletonList(target)));
    }

    @Test
    public void fallsBackToHandoffWhenTerminationFailedOrUnrelatedTaskRemains() {
        TaskTerminationPolicy.OwnedTask target =
                new TaskTerminationPolicy.OwnedTask(42, 10, 0, "com.example.app", "com.example.app");
        TaskTerminationPolicy.OwnedTask unrelated =
                new TaskTerminationPolicy.OwnedTask(43, 10, 0, "com.other.app", "com.other.app");
        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                10, "com.example.app", 0, 42, Arrays.asList(target, unrelated),
                Collections.emptyList(), Collections.emptyList());

        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 0, false, Collections.singletonList(target)));
        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.singletonList(unrelated)));
        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, null));
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(10, plan, 1, true, Collections.emptyList()));
    }

    @Test
    public void delegatedWindowCloseRemovesOwnedTaskWithoutForceStoppingSharedHost() {
        TaskTerminationPolicy.OwnedTask geminiTask = new TaskTerminationPolicy.OwnedTask(
                81, 14, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);
        // Closing Gemini alone removes its own task without force-stopping shared Google host.
        TaskTerminationPolicy.Plan delegatedClose = TaskTerminationPolicy.plan(
                14, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0, 81,
                Collections.singletonList(geminiTask), Collections.emptyList(), Collections.emptyList(), false);
        assertEquals(Collections.singletonList(81), delegatedClose.taskIdsToRemove);
        assertFalse(delegatedClose.forceStop);
        assertFalse(delegatedClose.hasOtherTasksOnDisplay);
        assertFalse(TaskTerminationPolicy.needsFallbackHandoff(14, delegatedClose, 1, false, Collections.emptyList()));
        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(14, delegatedClose, 0, false,
                Collections.singletonList(geminiTask)));

        // Closing Google while Gemini (running under Google host package) is still open must skip forceStop.
        TaskTerminationPolicy.OwnedTask googleTask = new TaskTerminationPolicy.OwnedTask(
                80, 13, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);
        TaskTerminationPolicy.Plan googleCloseWithGeminiPeer = TaskTerminationPolicy.plan(
                13, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0, 80,
                Collections.singletonList(googleTask),
                Arrays.asList(
                        new TaskTerminationPolicy.PeerWindow(LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, 0),
                        new TaskTerminationPolicy.PeerWindow(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0)),
                Collections.singletonList(81),
                true);
        assertEquals(Collections.singletonList(80), googleCloseWithGeminiPeer.taskIdsToRemove);
        assertFalse(googleCloseWithGeminiPeer.forceStop);
    }

    @Test
    public void delegatedWindowCloseProtectsPeerAndUnownedGoogleTasksOnSameDisplay() {
        TaskTerminationPolicy.OwnedTask geminiTask = new TaskTerminationPolicy.OwnedTask(
                81, 14, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);
        TaskTerminationPolicy.OwnedTask peerGoogleTask = new TaskTerminationPolicy.OwnedTask(
                80, 14, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);
        TaskTerminationPolicy.OwnedTask extraGoogleTask = new TaskTerminationPolicy.OwnedTask(
                82, 14, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);

        TaskTerminationPolicy.Plan plan = TaskTerminationPolicy.plan(
                14, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0, 81,
                Arrays.asList(geminiTask, peerGoogleTask, extraGoogleTask),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0)),
                Collections.singletonList(80),
                false);
        assertEquals(Collections.singletonList(81), plan.taskIdsToRemove);
        assertFalse(plan.forceStop);
        assertTrue(plan.hasOtherTasksOnDisplay);
        // After removing 81, remaining peer/unowned tasks on display 14 trigger safe fallback handoff.
        assertTrue(TaskTerminationPolicy.needsFallbackHandoff(14, plan, 1, false,
                Arrays.asList(peerGoogleTask, extraGoogleTask)));

        // Ordinary close must also never delete a peer task listed in remainingTaskIds.
        TaskTerminationPolicy.OwnedTask googleOn13 = new TaskTerminationPolicy.OwnedTask(
                80, 13, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);
        TaskTerminationPolicy.OwnedTask geminiOn13 = new TaskTerminationPolicy.OwnedTask(
                81, 13, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE);
        TaskTerminationPolicy.Plan ordinaryWithPeerOnDisplay = TaskTerminationPolicy.plan(
                13, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0, 80,
                Arrays.asList(googleOn13, geminiOn13),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0)),
                Collections.singletonList(81),
                true);
        assertEquals(Collections.singletonList(80), ordinaryWithPeerOnDisplay.taskIdsToRemove);
        assertFalse(ordinaryWithPeerOnDisplay.forceStop);
        assertTrue(ordinaryWithPeerOnDisplay.hasOtherTasksOnDisplay);
    }

    @Test
    public void hibernatedCloseVerifiesLiveSystemTaskAndProtectsPhysicalScreenReuse() {
        TaskTerminationPolicy.SystemTask hostStage = new TaskTerminationPolicy.SystemTask(
                1, 0, 0, TaskTerminationPolicy.WORKBENCH_PACKAGE, TaskTerminationPolicy.WORKBENCH_PACKAGE,
                true, true, false, null);
        TaskTerminationPolicy.SystemTask backgroundOwned = new TaskTerminationPolicy.SystemTask(
                51, 0, 0, "com.example.app", "com.example.app",
                false, false, true, null);

        // Verified backgrounded hibernated task with no peers or other system tasks -> removeTask + forceStop.
        TaskTerminationPolicy.Plan solo = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, backgroundOwned),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.other.app", 0)),
                Collections.singletonList(99), true);
        assertEquals(Collections.singletonList(51), solo.taskIdsToRemove);
        assertTrue(solo.forceStop);
        assertFalse(solo.hasOtherTasksOnDisplay);

        // Reopened original task on physical screen (visible, focused, moved to another display, or nested) -> preserve.
        TaskTerminationPolicy.SystemTask reopenedVisible = new TaskTerminationPolicy.SystemTask(
                51, 0, 0, "com.example.app", "com.example.app", true, false, true, null);
        TaskTerminationPolicy.Plan visiblePlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, reopenedVisible),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(visiblePlan.taskIdsToRemove.isEmpty());
        assertFalse(visiblePlan.forceStop);

        TaskTerminationPolicy.SystemTask reopenedFocused = new TaskTerminationPolicy.SystemTask(
                51, 0, 0, "com.example.app", "com.example.app", false, true, true, null);
        TaskTerminationPolicy.Plan focusedPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, reopenedFocused),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(focusedPlan.taskIdsToRemove.isEmpty());
        assertFalse(focusedPlan.forceStop);

        TaskTerminationPolicy.SystemTask movedDisplay = new TaskTerminationPolicy.SystemTask(
                51, 2, 0, "com.example.app", "com.example.app", false, false, true, null);
        TaskTerminationPolicy.Plan movedPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, movedDisplay),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(movedPlan.taskIdsToRemove.isEmpty());
        assertFalse(movedPlan.forceStop);

        TaskTerminationPolicy.SystemTask splitContainerWithKnown = new TaskTerminationPolicy.SystemTask(
                90, 0, 0, null, null, true, false, false, new int[]{51, 52});
        TaskTerminationPolicy.Plan nestedPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, splitContainerWithKnown),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(nestedPlan.taskIdsToRemove.isEmpty());
        assertFalse(nestedPlan.forceStop);

        // User opened a new task of the same package on physical screen -> remove only old owned task, never forceStop.
        TaskTerminationPolicy.SystemTask newPhysicalTask = new TaskTerminationPolicy.SystemTask(
                88, 0, 0, "com.example.app", "com.example.app", true, true, false, null);
        TaskTerminationPolicy.Plan withNewTask = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, backgroundOwned, newPhysicalTask),
                Collections.emptyList(), Collections.emptyList(), true);
        assertEquals(Collections.singletonList(51), withNewTask.taskIdsToRemove);
        assertFalse(withNewTask.forceStop);

        // Original task gone while user opened a new task -> neither removeTask nor forceStop.
        TaskTerminationPolicy.Plan goneWithNewTask = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, newPhysicalTask),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(goneWithNewTask.taskIdsToRemove.isEmpty());
        assertFalse(goneWithNewTask.forceStop);

        // Recycled task ID / mismatched token -> skip destructive ops.
        TaskTerminationPolicy.SystemTask wrongToken = new TaskTerminationPolicy.SystemTask(
                51, 0, 0, "com.example.app", "com.example.app", false, false, false, null);
        TaskTerminationPolicy.Plan wrongTokenPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, wrongToken),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(wrongTokenPlan.taskIdsToRemove.isEmpty());
        assertFalse(wrongTokenPlan.forceStop);

        // Query failed (null / empty) or missing expected token -> conservative skip.
        TaskTerminationPolicy.Plan queryFailed = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true, null,
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(queryFailed.taskIdsToRemove.isEmpty());
        assertFalse(queryFailed.forceStop);

        TaskTerminationPolicy.Plan emptySnapshot = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true, Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(emptySnapshot.taskIdsToRemove.isEmpty());
        assertFalse(emptySnapshot.forceStop);

        TaskTerminationPolicy.Plan noToken = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, false,
                Arrays.asList(hostStage, backgroundOwned),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(noToken.taskIdsToRemove.isEmpty());
        assertFalse(noToken.forceStop);

        // Peer window of same package+user, shared task, delegated host, or opaque split container -> protected.
        TaskTerminationPolicy.Plan peerSamePkg = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, backgroundOwned),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.example.app", 0)),
                Collections.singletonList(52), true);
        assertEquals(Collections.singletonList(51), peerSamePkg.taskIdsToRemove);
        assertFalse(peerSamePkg.forceStop);

        TaskTerminationPolicy.Plan sharedTask = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, backgroundOwned),
                Collections.singletonList(new TaskTerminationPolicy.PeerWindow("com.example.app", 0)),
                Collections.singletonList(51), true);
        assertTrue(sharedTask.taskIdsToRemove.isEmpty());
        assertFalse(sharedTask.forceStop);

        TaskTerminationPolicy.SystemTask delegatedOwned = new TaskTerminationPolicy.SystemTask(
                81, 0, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                false, false, true, null);
        TaskTerminationPolicy.Plan delegated = TaskTerminationPolicy.planHibernated(
                LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, 0, 81, true,
                Arrays.asList(hostStage, delegatedOwned),
                Collections.emptyList(), Collections.emptyList(), false);
        assertEquals(Collections.singletonList(81), delegated.taskIdsToRemove);
        assertFalse(delegated.forceStop);

        TaskTerminationPolicy.SystemTask otherSplitContainer = new TaskTerminationPolicy.SystemTask(
                91, 0, 0, null, null, false, false, false, new int[]{60, 61});
        TaskTerminationPolicy.Plan opaqueSplit = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, backgroundOwned, otherSplitContainer),
                Collections.emptyList(), Collections.emptyList(), true);
        assertEquals(Collections.singletonList(51), opaqueSplit.taskIdsToRemove);
        assertFalse(opaqueSplit.forceStop);

        // Single-child root whose sole child is itself ([51]) is a valid standalone leaf task.
        TaskTerminationPolicy.SystemTask selfLeaf = new TaskTerminationPolicy.SystemTask(
                51, 0, 0, "com.example.app", "com.example.app", false, false, true, new int[]{51});
        TaskTerminationPolicy.Plan selfLeafPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, selfLeaf),
                Collections.emptyList(), Collections.emptyList(), true);
        assertEquals(Collections.singletonList(51), selfLeafPlan.taskIdsToRemove);
        assertTrue(selfLeafPlan.forceStop);

        // Single-child root whose sole child differs from root id ([52]) is an opaque container:
        // must neither removeTask(51) nor forceStopPackage.
        TaskTerminationPolicy.SystemTask mismatchedChildContainer = new TaskTerminationPolicy.SystemTask(
                51, 0, 0, "com.example.app", "com.example.app", false, false, true, new int[]{52});
        TaskTerminationPolicy.Plan mismatchedChildPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, mismatchedChildContainer),
                Collections.emptyList(), Collections.emptyList(), true);
        assertTrue(mismatchedChildPlan.taskIdsToRemove.isEmpty());
        assertFalse(mismatchedChildPlan.forceStop);

        // Another opaque single-child container (root 92 wrapping child 63) blocks package-wide forceStop.
        TaskTerminationPolicy.SystemTask otherSingleChildContainer = new TaskTerminationPolicy.SystemTask(
                92, 0, 0, null, null, false, false, false, new int[]{63});
        TaskTerminationPolicy.Plan otherSingleChildPlan = TaskTerminationPolicy.planHibernated(
                "com.example.app", 0, 51, true,
                Arrays.asList(hostStage, selfLeaf, otherSingleChildContainer),
                Collections.emptyList(), Collections.emptyList(), true);
        assertEquals(Collections.singletonList(51), otherSingleChildPlan.taskIdsToRemove);
        assertFalse(otherSingleChildPlan.forceStop);
    }
}
