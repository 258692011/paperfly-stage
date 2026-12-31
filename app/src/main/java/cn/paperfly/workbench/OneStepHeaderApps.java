package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.WorkspaceOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java clean ordering and pin-management policy for the OneStep top rail:
 * shows running windows first (in slot order), followed strictly by pinned Dock entries
 * in user order (expanding folders inline), with no recent-app or catalog padding.
 */
final class OneStepHeaderApps {
    private OneStepHeaderApps() {}

    enum RunState { IDLE, PRIMARY, SIDE_LIVE, SIDE_PAUSED }

    static final class RunningSlot {
        final int instance;
        final String component;
        final String packageName;
        final String label;
        final int userId;
        final boolean primary;
        final boolean live;

        RunningSlot(int instance, String component, String packageName, String label, int userId,
                    boolean primary, boolean live) {
            this.instance = instance;
            this.component = component;
            this.packageName = packageName;
            this.label = label;
            this.userId = userId;
            this.primary = primary;
            this.live = live;
        }
    }

    static final class CatalogApp {
        final String key;
        final String component;
        final String packageName;
        final String label;
        final int userId;

        CatalogApp(String key, String component, String packageName, String label, int userId) {
            this.key = key;
            this.component = component;
            this.packageName = packageName;
            this.label = label;
            this.userId = userId;
        }
    }

    static final class Item {
        final int instance;
        final String key;
        final String component;
        final String packageName;
        final String label;
        final int userId;
        final RunState runState;

        Item(int instance, String key, String component, String packageName, String label,
             int userId, RunState runState) {
            this.instance = instance;
            this.key = key;
            this.component = component;
            this.packageName = packageName;
            this.label = label;
            this.userId = userId;
            this.runState = runState == null ? RunState.IDLE : runState;
        }
    }

    static final class PinMenuState {
        final boolean cloneOnly;
        final boolean pinned;
        final boolean inFolder;
        final String folderName;
        final boolean canMoveEarlier;
        final boolean canMoveLater;
        final String moveEarlierLabel;
        final String moveLaterLabel;

        PinMenuState(boolean cloneOnly, boolean pinned, boolean inFolder, String folderName,
                     boolean canMoveEarlier, boolean canMoveLater,
                     String moveEarlierLabel, String moveLaterLabel) {
            this.cloneOnly = cloneOnly;
            this.pinned = pinned;
            this.inFolder = inFolder;
            this.folderName = folderName;
            this.canMoveEarlier = canMoveEarlier;
            this.canMoveLater = canMoveLater;
            this.moveEarlierLabel = moveEarlierLabel;
            this.moveLaterLabel = moveLaterLabel;
        }
    }

    static List<Item> build(List<RunningSlot> running, WorkspaceOptions options, List<CatalogApp> catalogEntries) {
        List<Item> items = new ArrayList<>();
        Set<String> seenIdentity = new HashSet<>();

        // 1. Running windows first (Primary, then Side live/paused in slot order).
        if (running != null) {
            for (RunningSlot r : running) {
                if (r == null || r.component == null || r.packageName == null) continue;
                String identity = identity(r.userId, r.packageName);
                if (!seenIdentity.add(identity)) continue;
                RunState state = r.primary
                        ? RunState.PRIMARY
                        : (r.live ? RunState.SIDE_LIVE : RunState.SIDE_PAUSED);
                items.add(new Item(r.instance, r.userId + ":" + r.component, r.component,
                        r.packageName, r.label, r.userId, state));
            }
        }

        // 2. Pinned Dock entries only (clean mode: no recent apps and no catalog padding).
        if (options == null || options.dockEntries.isEmpty() || catalogEntries == null || catalogEntries.isEmpty()) {
            return items;
        }

        Map<String, CatalogApp> ownerByComponent = new HashMap<>();
        Map<String, CatalogApp> ownerByPackage = new HashMap<>();
        for (CatalogApp app : catalogEntries) {
            if (app == null || app.userId != 0 || app.component == null || app.packageName == null) continue;
            ownerByComponent.putIfAbsent(app.component, app);
            ownerByPackage.putIfAbsent(app.packageName, app);
        }

        for (DockEntry entry : options.dockEntries) {
            if (entry.isFolder()) {
                for (String member : entry.members) {
                    appendPinned(items, seenIdentity, ownerByComponent, ownerByPackage, member);
                }
            } else {
                appendPinned(items, seenIdentity, ownerByComponent, ownerByPackage, entry.component);
            }
        }

        return items;
    }

    static Set<String> visibleIdlePackages(List<Item> items) {
        if (items == null || items.isEmpty()) return Collections.emptySet();
        Set<String> packages = new LinkedHashSet<>();
        for (Item item : items) {
            if (item != null && item.runState == RunState.IDLE && item.userId == 0 && item.packageName != null) {
                packages.add(item.packageName);
            }
        }
        return packages;
    }

    static PinMenuState inspectPinMenu(WorkspaceOptions options, String component, int userId,
                                       boolean running, Set<String> visibleIdlePackages) {
        if (userId != 0) {
            return new PinMenuState(true, false, false, null, false, false, null, null);
        }
        if (options == null || component == null || component.isEmpty()) {
            return new PinMenuState(false, false, false, null, false, false, null, null);
        }
        DockEntry location = findDockLocation(options, component);
        if (location == null) {
            return new PinMenuState(false, false, false, null, false, false, null, null);
        }
        if (location.isFolder()) {
            return new PinMenuState(false, true, true, location.name, false, false, null, null);
        }
        int earlierIndex = running ? -1 : findVisibleNeighborIndex(options, location, visibleIdlePackages, -1);
        int laterIndex = running ? -1 : findVisibleNeighborIndex(options, location, visibleIdlePackages, 1);
        String earlierLabel = earlierIndex >= 0
                ? moveLabel(options.dockEntries.get(earlierIndex), visibleIdlePackages, true)
                : null;
        String laterLabel = laterIndex >= 0
                ? moveLabel(options.dockEntries.get(laterIndex), visibleIdlePackages, false)
                : null;
        return new PinMenuState(false, true, false, null,
                earlierIndex >= 0, laterIndex >= 0, earlierLabel, laterLabel);
    }

    static WorkspaceOptions moveVisiblePin(WorkspaceOptions options, String component,
                                           Set<String> visibleIdlePackages, int direction) {
        if (options == null || component == null || component.isEmpty() || direction == 0) return options;
        int step = direction < 0 ? -1 : 1;
        DockEntry location = findDockLocation(options, component);
        if (location == null || location.isFolder()) return options;
        int from = options.dockEntries.indexOf(location);
        int target = findVisibleNeighborIndex(options, location, visibleIdlePackages, step);
        if (from < 0 || target < 0 || from == target) return options;
        WorkspaceOptions updated = options;
        int cursor = from;
        while (cursor != target) {
            updated = updated.moveDockEntry(location.id, step);
            cursor += step;
        }
        return updated;
    }

    static WorkspaceOptions pinStandalone(WorkspaceOptions options, String component) {
        if (options == null || component == null || component.isEmpty()) return options;
        DockEntry location = findDockLocation(options, component);
        if (location != null && location.isFolder()) {
            return options.removeFromDockFolder(location.id, component);
        }
        return options.pin(component, true);
    }

    static WorkspaceOptions unpin(WorkspaceOptions options, String component) {
        if (options == null || component == null || component.isEmpty()) return options;
        return options.pin(component, false);
    }

    static String pinnedSummary(WorkspaceOptions options) {
        int total = options == null ? 0 : options.dockAppCount();
        if (total <= 0) return "仅显示运行中 · 点此固定常用应用";
        int standalone = options.pinnedApps.size();
        int inFolders = Math.max(0, total - standalone);
        if (inFolders == 0) {
            return "已固定 " + standalone + " 个 · 与 Dock 固定项共用";
        }
        if (standalone == 0) {
            return "已展开 " + inFolders + " 个 Dock 文件夹应用 · 点此添加独立固定";
        }
        return "已固定 " + standalone + " 个，另展开 " + inFolders + " 个文件夹应用";
    }

    private static void appendPinned(List<Item> items, Set<String> seenIdentity,
                                     Map<String, CatalogApp> ownerByComponent,
                                     Map<String, CatalogApp> ownerByPackage,
                                     String component) {
        if (component == null || component.isEmpty()) return;
        AppTarget target;
        try {
            target = new AppTarget(component);
        } catch (IllegalArgumentException invalid) {
            return;
        }
        String identity = identity(0, target.packageName);
        if (seenIdentity.contains(identity)) return;
        CatalogApp matched = ownerByComponent.get(target.component);
        if (matched == null) matched = ownerByPackage.get(target.packageName);
        if (matched == null) return;
        seenIdentity.add(identity);
        items.add(new Item(-1, matched.key, matched.component, matched.packageName,
                matched.label, matched.userId, RunState.IDLE));
    }

    private static DockEntry findDockLocation(WorkspaceOptions options, String component) {
        try {
            return options.dockLocation(component);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static int findVisibleNeighborIndex(WorkspaceOptions options, DockEntry location,
                                                Set<String> visibleIdlePackages, int step) {
        if (visibleIdlePackages == null || visibleIdlePackages.isEmpty()) return -1;
        int from = options.dockEntries.indexOf(location);
        if (from < 0) return -1;
        for (int i = from + step; i >= 0 && i < options.dockEntries.size(); i += step) {
            if (isEntryVisibleInIdleStrip(options.dockEntries.get(i), visibleIdlePackages)) {
                return i;
            }
        }
        return -1;
    }

    private static String moveLabel(DockEntry neighbor, Set<String> visibleIdlePackages, boolean earlier) {
        if (neighbor != null && neighbor.isFolder()
                && countVisibleInIdleStrip(neighbor, visibleIdlePackages) > 1) {
            String suffix = earlier ? "前" : "后";
            if (neighbor.name != null && !neighbor.name.isEmpty()) {
                return "移至「" + neighbor.name + "」" + suffix;
            }
            return "移至文件夹" + suffix;
        }
        return earlier ? "向前移动一位" : "向后移动一位";
    }

    private static boolean isEntryVisibleInIdleStrip(DockEntry entry, Set<String> visibleIdlePackages) {
        return countVisibleInIdleStrip(entry, visibleIdlePackages) > 0;
    }

    private static int countVisibleInIdleStrip(DockEntry entry, Set<String> visibleIdlePackages) {
        if (entry == null || visibleIdlePackages == null || visibleIdlePackages.isEmpty()) return 0;
        if (entry.isFolder()) {
            int count = 0;
            for (String member : entry.members) {
                try {
                    if (visibleIdlePackages.contains(new AppTarget(member).packageName)) count++;
                } catch (IllegalArgumentException ignored) {
                }
            }
            return count;
        }
        try {
            return visibleIdlePackages.contains(new AppTarget(entry.component).packageName) ? 1 : 0;
        } catch (IllegalArgumentException ignored) {
            return 0;
        }
    }

    private static String identity(int userId, String packageName) {
        return userId + ":" + packageName;
    }
}
