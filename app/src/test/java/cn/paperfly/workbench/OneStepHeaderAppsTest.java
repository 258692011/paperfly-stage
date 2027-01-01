package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.WorkspaceOptions;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class OneStepHeaderAppsTest {
    private static final String APP_A = "com.example.a/.MainActivity";
    private static final String APP_B = "com.example.b/.MainActivity";
    private static final String APP_C = "com.example.c/.MainActivity";
    private static final String APP_D = "com.example.d/.MainActivity";
    private static final String APP_E = "com.example.e/.MainActivity";
    private static final String APP_B_ALT = "com.example.b/.AliasActivity";
    private static final String FOLDER_ID = "11111111-1111-1111-1111-111111111111";

    private static OneStepHeaderApps.CatalogApp catalog(String component, String label) {
        return catalog(component, label, 0);
    }

    private static OneStepHeaderApps.CatalogApp catalog(String component, String label, int userId) {
        String pkg = component.substring(0, component.indexOf('/'));
        return new OneStepHeaderApps.CatalogApp(userId + ":" + component, component, pkg, label, userId);
    }

    private static OneStepHeaderApps.RunningSlot running(int id, String component, String label,
                                                         int userId, boolean primary, boolean live) {
        String pkg = component.substring(0, component.indexOf('/'));
        return new OneStepHeaderApps.RunningSlot(id, component, pkg, label, userId, primary, live);
    }

    @Test
    public void cleanModeShowsRunningThenPinnedOnlyWithoutRecentsOrCatalogPadding() {
        WorkspaceOptions options = new WorkspaceOptions(
                Arrays.asList(APP_C, APP_B),
                Arrays.asList(APP_D, APP_E),
                Collections.emptySet(), true, false);
        List<OneStepHeaderApps.RunningSlot> running = Arrays.asList(
                running(1, APP_A, "A", 0, true, true),
                running(2, APP_B, "B", 0, false, false));
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_A, "A"),
                catalog(APP_B, "B"),
                catalog(APP_C, "C"),
                catalog(APP_D, "D"),
                catalog(APP_E, "E"));

        List<OneStepHeaderApps.Item> items = OneStepHeaderApps.build(running, options, catalog);

        assertEquals(3, items.size());
        assertEquals(APP_A, items.get(0).component);
        assertEquals(OneStepHeaderApps.RunState.PRIMARY, items.get(0).runState);
        assertEquals(APP_B, items.get(1).component);
        assertEquals(OneStepHeaderApps.RunState.SIDE_PAUSED, items.get(1).runState);
        assertEquals(APP_C, items.get(2).component);
        assertEquals(OneStepHeaderApps.RunState.IDLE, items.get(2).runState);
    }

    @Test
    public void emptyPinsShowsOnlyRunningWindows() {
        List<OneStepHeaderApps.RunningSlot> running = Collections.singletonList(
                running(1, APP_A, "A", 0, true, true));
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_A, "A"),
                catalog(APP_B, "B"),
                catalog(APP_C, "C"));

        List<OneStepHeaderApps.Item> items = OneStepHeaderApps.build(running, WorkspaceOptions.DEFAULT, catalog);

        assertEquals(1, items.size());
        assertEquals(APP_A, items.get(0).component);
        assertTrue(OneStepHeaderApps.visibleIdlePackages(items).isEmpty());
    }

    @Test
    public void foldersExpandInlineInPinnedOrderAndPreserveUnavailableConfig() {
        DockEntry folder = DockEntry.folder(FOLDER_ID, "社交", Arrays.asList(APP_B, APP_C));
        WorkspaceOptions options = WorkspaceOptions.fromDockEntries(
                Arrays.asList(DockEntry.app(APP_A), folder, DockEntry.app(APP_D)),
                Collections.emptyList(), Collections.emptySet(), true, false);
        // APP_C is unavailable (not in catalog), APP_A is already running.
        List<OneStepHeaderApps.RunningSlot> running = Collections.singletonList(
                running(1, APP_A, "A", 0, true, true));
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_A, "A"),
                catalog(APP_B, "B"),
                catalog(APP_D, "D"));

        List<OneStepHeaderApps.Item> items = OneStepHeaderApps.build(running, options, catalog);

        assertEquals(3, items.size());
        assertEquals(APP_A, items.get(0).component);
        assertEquals(APP_B, items.get(1).component);
        assertEquals(APP_D, items.get(2).component);
        // Unavailable pinned app stays intact in persistent options.
        assertEquals(4, options.dockAppCount());
    }

    @Test
    public void dynamicAliasMatchesByPackageAndCloneRunningStaysDistinctFromOwnerPin() {
        WorkspaceOptions options = new WorkspaceOptions(
                Collections.singletonList(APP_B),
                Collections.emptyList(), Collections.emptySet(), true, false);
        // Clone (userId=999) of package B is running; owner (userId=0) B switched to alias activity.
        List<OneStepHeaderApps.RunningSlot> running = Collections.singletonList(
                running(5, APP_B, "B 分身", 999, true, true));
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_B_ALT, "B 新图标", 0),
                catalog(APP_B, "B 分身", 999));

        List<OneStepHeaderApps.Item> items = OneStepHeaderApps.build(running, options, catalog);

        assertEquals(2, items.size());
        assertEquals(999, items.get(0).userId);
        assertEquals(OneStepHeaderApps.RunState.PRIMARY, items.get(0).runState);
        assertEquals(0, items.get(1).userId);
        assertEquals(APP_B_ALT, items.get(1).component);
        assertEquals("0:" + APP_B_ALT, items.get(1).key);
        assertEquals(OneStepHeaderApps.RunState.IDLE, items.get(1).runState);
    }

    @Test
    public void moveVisiblePinSkipsRunningEntriesSoVisualMoveAlwaysTakesEffect() {
        // Order: [A, B(running), C] -> visible idle strip is [A, C].
        WorkspaceOptions options = new WorkspaceOptions(
                Arrays.asList(APP_A, APP_B, APP_C),
                Collections.emptyList(), Collections.emptySet(), true, false);
        List<OneStepHeaderApps.RunningSlot> running = Collections.singletonList(
                running(1, APP_B, "B", 0, true, true));
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_A, "A"),
                catalog(APP_B, "B"),
                catalog(APP_C, "C"));

        List<OneStepHeaderApps.Item> before = OneStepHeaderApps.build(running, options, catalog);
        Set<String> visibleIdle = OneStepHeaderApps.visibleIdlePackages(before);

        OneStepHeaderApps.PinMenuState stateC = OneStepHeaderApps.inspectPinMenu(
                options, APP_C, 0, false, visibleIdle);
        assertTrue(stateC.pinned);
        assertFalse(stateC.inFolder);
        assertTrue(stateC.canMoveEarlier);
        assertFalse(stateC.canMoveLater);

        WorkspaceOptions moved = OneStepHeaderApps.moveVisiblePin(options, APP_C, visibleIdle, -1);
        List<OneStepHeaderApps.Item> after = OneStepHeaderApps.build(running, moved, catalog);

        assertEquals(3, after.size());
        assertEquals(APP_B, after.get(0).component);
        assertEquals(APP_C, after.get(1).component);
        assertEquals(APP_A, after.get(2).component);
    }

    @Test
    public void inspectPinMenuHandlesRunningPinnedFolderAndCloneStates() {
        DockEntry folder = DockEntry.folder(FOLDER_ID, "效率", Arrays.asList(APP_B, APP_C));
        WorkspaceOptions options = WorkspaceOptions.fromDockEntries(
                Arrays.asList(DockEntry.app(APP_A), folder),
                Collections.emptyList(), Collections.emptySet(), true, false);
        Set<String> visibleIdle = Collections.singleton("com.example.b");

        // Running pinned item does not offer move earlier/later in the running segment.
        OneStepHeaderApps.PinMenuState runningPinned = OneStepHeaderApps.inspectPinMenu(
                options, APP_A, 0, true, visibleIdle);
        assertTrue(runningPinned.pinned);
        assertFalse(runningPinned.canMoveEarlier);
        assertFalse(runningPinned.canMoveLater);

        // Folder member reports folder metadata and unpins or extracts cleanly.
        OneStepHeaderApps.PinMenuState folderState = OneStepHeaderApps.inspectPinMenu(
                options, APP_B, 0, false, visibleIdle);
        assertTrue(folderState.pinned);
        assertTrue(folderState.inFolder);
        assertEquals("效率", folderState.folderName);
        assertFalse(folderState.canMoveEarlier);
        assertFalse(folderState.canMoveLater);

        WorkspaceOptions extracted = OneStepHeaderApps.pinStandalone(options, APP_B);
        assertFalse(extracted.dockLocation(APP_B).isFolder());

        WorkspaceOptions unpinned = OneStepHeaderApps.unpin(options, APP_B);
        assertEquals(null, unpinned.dockLocation(APP_B));

        // Clone app is marked cloneOnly.
        OneStepHeaderApps.PinMenuState cloneState = OneStepHeaderApps.inspectPinMenu(
                options, APP_A, 999, true, visibleIdle);
        assertTrue(cloneState.cloneOnly);
        assertFalse(cloneState.pinned);
    }

    @Test
    public void pinnedSummaryDistinguishesStandaloneAndFolderPins() {
        assertEquals("仅显示运行中 · 点此固定常用应用",
                OneStepHeaderApps.pinnedSummary(WorkspaceOptions.DEFAULT));

        WorkspaceOptions standaloneOnly = new WorkspaceOptions(
                Arrays.asList(APP_A, APP_B),
                Collections.emptyList(), Collections.emptySet(), true, false);
        assertEquals("已固定 2 个 · 与 Dock 固定项共用",
                OneStepHeaderApps.pinnedSummary(standaloneOnly));

        DockEntry folder = DockEntry.folder(FOLDER_ID, "常用", Arrays.asList(APP_B, APP_C));
        WorkspaceOptions mixed = WorkspaceOptions.fromDockEntries(
                Arrays.asList(DockEntry.app(APP_A), folder),
                Collections.emptyList(), Collections.emptySet(), true, false);
        assertEquals("已固定 1 个，另展开 2 个文件夹应用",
                OneStepHeaderApps.pinnedSummary(mixed));

        WorkspaceOptions folderOnly = WorkspaceOptions.fromDockEntries(
                Collections.singletonList(folder),
                Collections.emptyList(), Collections.emptySet(), true, false);
        assertEquals("已展开 2 个 Dock 文件夹应用 · 点此添加独立固定",
                OneStepHeaderApps.pinnedSummary(folderOnly));
    }

    @Test
    public void moveVisiblePinAcrossFolderUsesFolderLabelWhenMultipleMembersVisible() {
        DockEntry folder = DockEntry.folder(FOLDER_ID, "工具", Arrays.asList(APP_A, APP_B));
        WorkspaceOptions options = WorkspaceOptions.fromDockEntries(
                Arrays.asList(folder, DockEntry.app(APP_C)),
                Collections.emptyList(), Collections.emptySet(), true, false);
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_A, "A"),
                catalog(APP_B, "B"),
                catalog(APP_C, "C"));

        List<OneStepHeaderApps.Item> before = OneStepHeaderApps.build(Collections.emptyList(), options, catalog);
        Set<String> visibleIdle = OneStepHeaderApps.visibleIdlePackages(before);
        OneStepHeaderApps.PinMenuState stateC = OneStepHeaderApps.inspectPinMenu(
                options, APP_C, 0, false, visibleIdle);
        assertTrue(stateC.canMoveEarlier);
        assertEquals("移至「工具」前", stateC.moveEarlierLabel);

        WorkspaceOptions moved = OneStepHeaderApps.moveVisiblePin(options, APP_C, visibleIdle, -1);
        List<OneStepHeaderApps.Item> after = OneStepHeaderApps.build(Collections.emptyList(), moved, catalog);

        assertEquals(3, after.size());
        assertEquals(APP_C, after.get(0).component);
        assertEquals(APP_A, after.get(1).component);
        assertEquals(APP_B, after.get(2).component);

        Set<String> afterIdle = OneStepHeaderApps.visibleIdlePackages(after);
        OneStepHeaderApps.PinMenuState movedStateC = OneStepHeaderApps.inspectPinMenu(
                moved, APP_C, 0, false, afterIdle);
        assertTrue(movedStateC.canMoveLater);
        assertEquals("移至「工具」后", movedStateC.moveLaterLabel);
    }

    @Test
    public void folderWithRunningAndUnavailableMembersKeepsSingleStepLabelOrSkipsWhenHidden() {
        // Folder has 3 members: A (running), B (unavailable), C (visible idle).
        DockEntry folder = DockEntry.folder(FOLDER_ID, "效率", Arrays.asList(APP_A, APP_B, APP_C));
        WorkspaceOptions options = WorkspaceOptions.fromDockEntries(
                Arrays.asList(DockEntry.app(APP_D), folder, DockEntry.app(APP_E)),
                Collections.emptyList(), Collections.emptySet(), true, false);
        List<OneStepHeaderApps.RunningSlot> running = Collections.singletonList(
                running(1, APP_A, "A", 0, true, true));
        List<OneStepHeaderApps.CatalogApp> catalog = Arrays.asList(
                catalog(APP_A, "A"),
                catalog(APP_C, "C"),
                catalog(APP_D, "D"),
                catalog(APP_E, "E"));

        List<OneStepHeaderApps.Item> singleVisible = OneStepHeaderApps.build(running, options, catalog);
        Set<String> idleWithOneFolderMember = OneStepHeaderApps.visibleIdlePackages(singleVisible);
        OneStepHeaderApps.PinMenuState stateE = OneStepHeaderApps.inspectPinMenu(
                options, APP_E, 0, false, idleWithOneFolderMember);
        assertTrue(stateE.canMoveEarlier);
        assertEquals("向前移动一位", stateE.moveEarlierLabel);

        // If C is also running, the folder has 0 visible idle members, so E skips it and swaps past D.
        List<OneStepHeaderApps.RunningSlot> bothRunning = Arrays.asList(
                running(1, APP_A, "A", 0, true, true),
                running(2, APP_C, "C", 0, false, true));
        List<OneStepHeaderApps.Item> zeroVisible = OneStepHeaderApps.build(bothRunning, options, catalog);
        Set<String> idleWithHiddenFolder = OneStepHeaderApps.visibleIdlePackages(zeroVisible);
        OneStepHeaderApps.PinMenuState stateESkip = OneStepHeaderApps.inspectPinMenu(
                options, APP_E, 0, false, idleWithHiddenFolder);
        assertTrue(stateESkip.canMoveEarlier);
        assertEquals("向前移动一位", stateESkip.moveEarlierLabel);

        WorkspaceOptions moved = OneStepHeaderApps.moveVisiblePin(options, APP_E, idleWithHiddenFolder, -1);
        List<OneStepHeaderApps.Item> after = OneStepHeaderApps.build(bothRunning, moved, catalog);
        assertEquals(4, after.size());
        assertEquals(APP_E, after.get(2).component);
        assertEquals(APP_D, after.get(3).component);
    }
}
