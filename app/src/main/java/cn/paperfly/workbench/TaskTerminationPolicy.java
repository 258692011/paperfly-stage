package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Pure Java decision policy for terminating a closed single window's tasks and background process. */
final class TaskTerminationPolicy {
    static final String WORKBENCH_PACKAGE = BuildConfig.APPLICATION_ID;
    static final String PREVIEW_WORKBENCH_PACKAGE = "cn.paperfly.workbench.v2";

    private TaskTerminationPolicy() {}

    static boolean isProtectedWorkbenchPackage(String packageName) {
        return WORKBENCH_PACKAGE.equals(packageName) || PREVIEW_WORKBENCH_PACKAGE.equals(packageName);
    }

    static final class PeerWindow {
        final String packageName;
        final int userId;

        PeerWindow(String packageName, int userId) {
            this.packageName = packageName;
            this.userId = userId;
        }
    }

    static final class OwnedTask {
        final int taskId;
        final int displayId;
        final int userId;
        final String basePackage;
        final String topPackage;

        OwnedTask(int taskId, int displayId, int userId, String basePackage, String topPackage) {
            this.taskId = taskId;
            this.displayId = displayId;
            this.userId = userId;
            this.basePackage = basePackage;
            this.topPackage = topPackage;
        }
    }

    static final class SystemTask {
        final int taskId;
        final int displayId;
        final int userId;
        final String basePackage;
        final String topPackage;
        final boolean visible;
        final boolean focused;
        final boolean tokenMatchesTarget;
        final int[] childTaskIds;

        SystemTask(int taskId, int displayId, int userId, String basePackage, String topPackage,
                   boolean visible, boolean focused, boolean tokenMatchesTarget, int[] childTaskIds) {
            this.taskId = taskId;
            this.displayId = displayId;
            this.userId = userId;
            this.basePackage = basePackage;
            this.topPackage = topPackage;
            this.visible = visible;
            this.focused = focused;
            this.tokenMatchesTarget = tokenMatchesTarget;
            this.childTaskIds = childTaskIds == null ? null : childTaskIds.clone();
        }
    }

    static final class Plan {
        final List<Integer> taskIdsToRemove;
        final boolean forceStop;
        final boolean hasOtherTasksOnDisplay;

        Plan(List<Integer> taskIdsToRemove, boolean forceStop, boolean hasOtherTasksOnDisplay) {
            this.taskIdsToRemove = Collections.unmodifiableList(new ArrayList<>(taskIdsToRemove));
            this.forceStop = forceStop;
            this.hasOtherTasksOnDisplay = hasOtherTasksOnDisplay;
        }
    }

    static boolean canForceStop(String targetPackage, int targetUser, Collection<PeerWindow> remainingWindows) {
        if (targetPackage == null || targetPackage.isEmpty()) return false;
        if (isProtectedWorkbenchPackage(targetPackage)) return false;
        if (targetUser < 0) return false;
        if (remainingWindows != null) {
            for (PeerWindow peer : remainingWindows) {
                if (peer != null && peer.userId == targetUser && targetPackage.equals(peer.packageName)) {
                    return false;
                }
            }
        }
        return true;
    }

    static boolean matchesTargetPackage(OwnedTask task, String targetPackage) {
        if (task == null || targetPackage == null || targetPackage.isEmpty()) return false;
        if (task.basePackage != null && !task.basePackage.isEmpty()) {
            return targetPackage.equals(task.basePackage);
        }
        if (task.topPackage != null && !task.topPackage.isEmpty()) {
            return targetPackage.equals(task.topPackage);
        }
        return false;
    }

    static Plan plan(int ownedDisplayId, String targetPackage, int targetUser, int knownTaskId,
                     List<OwnedTask> displayTasks, List<SystemTask> systemTasks,
                     Collection<PeerWindow> remainingWindows,
                     Collection<Integer> remainingTaskIds, boolean allowForceStop) {
        if (ownedDisplayId <= 0 || displayTasks == null) {
            return new Plan(Collections.emptyList(), false, true);
        }
        Set<Integer> removeIds = new LinkedHashSet<>();
        boolean hasOtherTasks = false;
        for (OwnedTask task : displayTasks) {
            if (task == null || task.displayId != ownedDisplayId || task.taskId < 0) continue;
            if (task.userId != targetUser
                    || (remainingTaskIds != null && remainingTaskIds.contains(task.taskId))) {
                hasOtherTasks = true;
                continue;
            }
            if (matchesTargetPackage(task, targetPackage)) {
                if (isProtectedWorkbenchPackage(targetPackage)
                        || (!allowForceStop && knownTaskId >= 0 && task.taskId != knownTaskId)) {
                    hasOtherTasks = true;
                } else {
                    removeIds.add(task.taskId);
                }
            } else {
                hasOtherTasks = true;
            }
        }
        boolean hasVerifiedSystemSnapshot = systemTasks != null && !systemTasks.isEmpty();
        boolean hasOtherSamePackageTask = false;
        if (hasVerifiedSystemSnapshot && targetPackage != null && !targetPackage.isEmpty()) {
            for (SystemTask task : systemTasks) {
                if (task == null || task.taskId < 0) continue;
                boolean sameUser = task.userId == targetUser;
                boolean touchesPkg = sameUser && (targetPackage.equals(task.basePackage)
                        || targetPackage.equals(task.topPackage));
                boolean opaqueContainer = isOpaqueContainer(task);
                if (task.displayId == ownedDisplayId) {
                    if (opaqueContainer) {
                        if (removeIds.remove(task.taskId)) hasOtherTasks = true;
                        hasOtherSamePackageTask = true;
                    } else if (!removeIds.contains(task.taskId) && touchesPkg) {
                        hasOtherSamePackageTask = true;
                    }
                } else {
                    boolean isMigratedKnown = knownTaskId >= 0
                            && (task.taskId == knownTaskId || containsChildTask(task.childTaskIds, knownTaskId));
                    if (touchesPkg || opaqueContainer || isMigratedKnown) {
                        hasOtherSamePackageTask = true;
                    }
                }
            }
        }
        boolean forceStop = hasVerifiedSystemSnapshot
                && !hasOtherSamePackageTask
                && allowForceStop
                && canForceStop(targetPackage, targetUser, remainingWindows);
        return new Plan(new ArrayList<>(removeIds), forceStop, hasOtherTasks);
    }

    static List<Integer> remainingPlannedTaskIds(int ownedDisplayId, Plan plan, List<OwnedTask> displayTasks) {
        if (ownedDisplayId <= 0 || plan == null || plan.taskIdsToRemove.isEmpty() || displayTasks == null) {
            return Collections.emptyList();
        }
        Set<Integer> plannedRemovalIds = new LinkedHashSet<>(plan.taskIdsToRemove);
        Set<Integer> lingering = new LinkedHashSet<>();
        for (OwnedTask task : displayTasks) {
            if (task != null && task.displayId == ownedDisplayId && plannedRemovalIds.contains(task.taskId)) {
                lingering.add(task.taskId);
            }
        }
        return new ArrayList<>(lingering);
    }

    static boolean hasPlannedTasksRemaining(int ownedDisplayId, Plan plan, List<OwnedTask> displayTasks) {
        return !remainingPlannedTaskIds(ownedDisplayId, plan, displayTasks).isEmpty();
    }

    static boolean needsFallbackHandoff(int ownedDisplayId, Plan plan, Collection<Integer> removedTaskIds,
                                        boolean forceStopped, List<OwnedTask> remainingDisplayTasks) {
        if (ownedDisplayId <= 0 || plan == null) return false;
        if (remainingDisplayTasks == null) return true;
        Set<Integer> plannedRemovalIds = new LinkedHashSet<>(plan.taskIdsToRemove);
        for (OwnedTask task : remainingDisplayTasks) {
            if (task == null || task.displayId != ownedDisplayId || task.taskId < 0) continue;
            if (!plannedRemovalIds.contains(task.taskId)) {
                return true;
            }
            if (!forceStopped && (removedTaskIds == null || !removedTaskIds.contains(task.taskId))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesSystemTaskPackage(SystemTask task, String targetPackage) {
        if (task == null || targetPackage == null || targetPackage.isEmpty()) return false;
        if (task.basePackage != null && !task.basePackage.isEmpty()) {
            return targetPackage.equals(task.basePackage);
        }
        if (task.topPackage != null && !task.topPackage.isEmpty()) {
            return targetPackage.equals(task.topPackage);
        }
        return false;
    }

    private static boolean containsChildTask(int[] childTaskIds, int targetTaskId) {
        if (childTaskIds == null) return false;
        for (int childId : childTaskIds) {
            if (childId == targetTaskId) return true;
        }
        return false;
    }

    private static boolean isOpaqueContainer(SystemTask task) {
        if (task == null || task.childTaskIds == null || task.childTaskIds.length == 0) return false;
        if (task.childTaskIds.length > 1) return true;
        return task.childTaskIds[0] != task.taskId;
    }

    /**
     * Plan destructive cleanup for a hibernated window whose VirtualDisplay was already released.
     * Verifies against a live system root-task snapshot that the cached task is still an
     * independent background task on display 0 owned by this window, and skips package-wide
     * force-stop whenever another live system task (or an opaque container whose children do not
     * exclusively identify the root task itself) could belong to the same package and user. When
     * the live snapshot is unavailable or empty, skips destructive operations conservatively.
     */
    static Plan planHibernated(String targetPackage, int targetUser, int knownTaskId,
                               boolean hasExpectedToken, List<SystemTask> systemTasks,
                               Collection<PeerWindow> remainingWindows,
                               Collection<Integer> remainingTaskIds, boolean allowForceStop) {
        if (targetPackage == null || targetPackage.isEmpty()
                || isProtectedWorkbenchPackage(targetPackage)
                || targetUser < 0
                || knownTaskId < 0
                || !hasExpectedToken
                || systemTasks == null
                || systemTasks.isEmpty()
                || (remainingTaskIds != null && remainingTaskIds.contains(knownTaskId))) {
            return new Plan(Collections.emptyList(), false, false);
        }
        boolean ownedTaskRemovable = false;
        boolean knownTaskInUse = false;
        boolean hasOtherSamePackageTask = false;
        for (SystemTask task : systemTasks) {
            if (task == null || task.taskId < 0) continue;
            boolean sameUser = task.userId == targetUser;
            boolean matchesPkg = sameUser && matchesSystemTaskPackage(task, targetPackage);
            boolean touchesPkg = sameUser && (targetPackage.equals(task.basePackage)
                    || targetPackage.equals(task.topPackage));
            boolean opaqueContainer = isOpaqueContainer(task);
            if (task.taskId == knownTaskId) {
                if (matchesPkg && task.tokenMatchesTarget && !opaqueContainer) {
                    if (task.displayId == 0 && !task.visible && !task.focused) {
                        ownedTaskRemovable = true;
                    } else {
                        knownTaskInUse = true;
                    }
                } else if (touchesPkg || opaqueContainer) {
                    hasOtherSamePackageTask = true;
                }
            } else {
                if (containsChildTask(task.childTaskIds, knownTaskId)) {
                    knownTaskInUse = true;
                }
                if (touchesPkg || opaqueContainer) {
                    hasOtherSamePackageTask = true;
                }
            }
        }
        if (knownTaskInUse) {
            return new Plan(Collections.emptyList(), false, true);
        }
        List<Integer> removeIds = ownedTaskRemovable
                ? Collections.singletonList(knownTaskId)
                : Collections.emptyList();
        boolean forceStop = ownedTaskRemovable
                && !hasOtherSamePackageTask
                && allowForceStop
                && canForceStop(targetPackage, targetUser, remainingWindows);
        return new Plan(removeIds, forceStop, hasOtherSamePackageTask);
    }
}
