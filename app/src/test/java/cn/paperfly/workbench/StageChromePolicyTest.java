package cn.paperfly.workbench;

import static org.junit.Assert.*;

import cn.paperfly.workbench.WindowActionMenu.AspectOption;
import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.FloatingHubConfig.Action;
import cn.paperfly.workbench.model.FloatingHubConfig.IdleStyle;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceDraft;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceOptions;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public final class StageChromePolicyTest {
    @Test public void horizontalHubHonorsAvailableSpaceAndHandle() {
        assertFalse(StageChromePolicy.horizontalHubFits(false, 800, 4, 36, 6, 12, 28, 0));
        assertFalse(StageChromePolicy.horizontalHubFits(true, 201, 4, 36, 6, 12, 28, 0));
        assertTrue(StageChromePolicy.horizontalHubFits(true, 202, 4, 36, 6, 12, 28, 0));
        assertFalse(StageChromePolicy.horizontalHubFits(true, 202, 0, 36, 6, 12, 28, 0));
    }

    @Test public void fourButtonCapsuleReservesVisiblePillAndBothMargins() {
        int pill = 112 + 6 + 6;
        int capsule = 4 * 36 + 3 * 5 + 24;
        int row = capsule + pill;
        assertEquals(row, StageChromePolicy.hubRowWidth(capsule, 0, pill));
        assertTrue(StageChromePolicy.horizontalHubFits(true, row, 4, 36, 5, 24, 0, pill));
        assertFalse(StageChromePolicy.horizontalHubFits(true, row - 1, 4, 36, 5, 24, 0, pill));
        assertTrue(StageChromePolicy.horizontalHubFits(true, row - 1, 4, 36, 5, 24, 0, 0));
        assertEquals(36 + 24 + pill, StageChromePolicy.hubRowWidth(36 + 24, 0, pill));
        assertEquals(28 + capsule, StageChromePolicy.hubRowWidth(capsule, 28, pill));
        assertEquals(28 + pill, StageChromePolicy.hubRowWidth(36 + 24, 28, pill));
    }

    @Test public void hubReserveAndOrientationUseCurrentActionsAndSafeWidth() {
        int padding = 24, handle = 28;
        assertEquals(36, StageChromePolicy.hubActionSpan(1, 36, 5));
        int span = StageChromePolicy.hubActionSpan(4, 36, 5);
        assertEquals(159, span);
        int required = span + padding + handle;
        assertFalse(StageChromePolicy.horizontalHubFits(true, 0, 4, 36, 5, padding, handle, 0));
        assertTrue(StageChromePolicy.horizontalHubFits(true, required, 4, 36, 5, padding, handle, 0));
        assertFalse(StageChromePolicy.horizontalHubFits(true, required - 1, 4, 36, 5, padding, handle, 0));
        assertTrue(StageChromePolicy.horizontalHubFits(true, required - 1, 3, 36, 5, padding, handle, 0));
        assertTrue(StageChromePolicy.horizontalHubFits(true, required - 1, 4, 36, 5, padding, 0, 0));
    }

    @Test
    public void onlyAutomaticEmbeddedCapsuleHandsOffToFloatingHub() {
        FloatingHubConfig saved = FloatingHubConfig.DEFAULT.withPosition(true, 0.85f);
        for (FloatingHubConfig.Placement placement : FloatingHubConfig.Placement.values()) {
            for (StageChromePolicy.GlobalControl from : StageChromePolicy.GlobalControl.values()) {
                for (StageChromePolicy.GlobalControl to : StageChromePolicy.GlobalControl.values()) {
                    assertEquals(placement == FloatingHubConfig.Placement.AUTO
                                    && from == StageChromePolicy.GlobalControl.STAGE_BAR
                                    && to == StageChromePolicy.GlobalControl.FLOATING_HUB,
                            StageChromePolicy.handOffAutoCapsule(from, to, saved.withPlacement(placement)));
                }
            }
        }
        StageChromePolicy.GlobalControl hub = StageChromePolicy.GlobalControl.FLOATING_HUB;
        assertFalse(StageChromePolicy.floatingHubAtTopRight(hub, saved));
        assertTrue(StageChromePolicy.floatingHubAtTopRight(hub,
                saved.withPosition(true, FloatingHubConfig.TOP_CORNER_VERTICAL_FRACTION)));
        assertFalse(StageChromePolicy.floatingHubAtTopRight(hub,
                saved.withPosition(false, FloatingHubConfig.TOP_CORNER_VERTICAL_FRACTION)));
    }

    @Test
    public void globalControlSelectsSingleOwnerAcrossAllModesAndStates() {
        assertEquals(StageChromePolicy.GlobalControl.NONE,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, false));
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, true));
        // Stage left/right rail retains open space above the rail in fullscreen, so keep STAGE_BAR instead of collapsing.
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, true, false, false, true));
        // Stage horizontal (top/bottom) rail uses refined top-center bare three-dot handle (TOP_HANDLE_WITH_HUB).
        assertEquals(StageChromePolicy.GlobalControl.TOP_HANDLE_WITH_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, true, false, true));
        assertEquals(StageChromePolicy.GlobalControl.TOP_HANDLE_WITH_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, true, true, false, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, true, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, true, false, true, true));
        assertEquals(StageChromePolicy.GlobalControl.ONE_STEP_HEADER,
                StageChromePolicy.globalControl(WorkspaceMode.ONE_STEP, false, false, false, true));
        assertEquals(StageChromePolicy.GlobalControl.NONE,
                StageChromePolicy.globalControl(WorkspaceMode.PC_DESKTOP, false, false, false, true));
        assertEquals(StageChromePolicy.GlobalControl.NONE,
                StageChromePolicy.globalControl(WorkspaceMode.PC_DESKTOP, true, false, false, true));
        for (WorkspaceMode mode : new WorkspaceMode[]{
                WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.SPATIAL_CANVAS}) {
            assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                    StageChromePolicy.globalControl(mode, false, false, false, true));
            assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                    StageChromePolicy.globalControl(mode, true, false, false, true));
        }
    }

    @Test
    public void floatingHubVisibilityAndRestorePillRules() {
        assertTrue(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.FLOATING_HUB, true, false, false, false));
        // Floating hub remains visible alongside the floating Dock so edge capsule and Dock expand together.
        assertTrue(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.FLOATING_HUB, true, true, false, false));
        assertFalse(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.FLOATING_HUB, true, false, true, false));
        // Stage normal mode shows hub only in restore-pill mode when split pane is temporarily enlarged.
        assertFalse(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.STAGE_BAR, false, false, false, false));
        assertTrue(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.STAGE_BAR, false, false, false, true));
        assertTrue(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.TOP_HANDLE_WITH_HUB, false, false, false, false));
        assertTrue(StageChromePolicy.showsFloatingHub(
                StageChromePolicy.GlobalControl.TOP_HANDLE_WITH_HUB, false, false, false, true));

        assertTrue(StageChromePolicy.showsRestorePill(WorkspaceMode.STAGE, true, false, false, false, false));
        assertTrue(StageChromePolicy.showsRestorePill(WorkspaceMode.PARALLEL, false, true, false, false, false));
        assertTrue(StageChromePolicy.showsRestorePill(WorkspaceMode.WORKBENCH_WINDOWS, false, false, true, false, false));
        assertTrue(StageChromePolicy.showsRestorePill(WorkspaceMode.OPEN_CANVAS, false, false, false, true, false));
        assertTrue(StageChromePolicy.showsRestorePill(WorkspaceMode.SPATIAL_CANVAS, false, false, false, false, true));
        assertFalse(StageChromePolicy.showsRestorePill(WorkspaceMode.ONE_STEP, true, true, true, true, true));
    }

    @Test
    public void horizontalRailKeepsDirectMenuAndUsesTheSameEdgeCapsule() {
        FloatingHubConfig cfg = FloatingHubConfig.DEFAULT;
        var side = StageChromePolicy.GlobalControl.STAGE_BAR;
        var hub = StageChromePolicy.GlobalControl.FLOATING_HUB;
        var top = StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, true, false, true);
        assertTrue(top.hasFloatingHub());
        assertFalse(StageChromePolicy.animateRailChange(StageChromePolicy.GlobalControl.NONE, top, cfg));
        assertTrue(StageChromePolicy.floatingHubAtTopRight(top,
                cfg.withPosition(true, FloatingHubConfig.TOP_CORNER_VERTICAL_FRACTION)));
        assertFalse(StageChromePolicy.floatingHubAtTopRight(top,
                cfg.withPosition(false, FloatingHubConfig.TOP_CORNER_VERTICAL_FRACTION)));
        assertFalse(StageChromePolicy.floatingHubAtTopRight(top, cfg.withPosition(true, 0.5f)));
        assertTrue(StageChromePolicy.keepHubCenter(top, hub));
        assertTrue(StageChromePolicy.keepHubCenter(hub, top));
        assertFalse(StageChromePolicy.keepHubCenter(side, top));
        assertFalse(StageChromePolicy.keepHubCenter(hub, hub));
        assertTrue(StageChromePolicy.animateRailChange(side, top, cfg));
        assertTrue(StageChromePolicy.animateRailChange(top, side, cfg));
        assertFalse(StageChromePolicy.animateRailChange(top, hub, cfg));
        assertFalse(StageChromePolicy.animateRailChange(side, hub, cfg));
        assertFalse(StageChromePolicy.animateRailChange(top, side, cfg.withPlacement(FloatingHubConfig.Placement.TOP_LEFT)));
        assertFalse(StageChromePolicy.showsFloatingHub(top, false, false, true, true));
        assertTrue(StageChromePolicy.linksCapsuleToFloatingDock(WorkspaceMode.STAGE, top, cfg,
                WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
        assertTrue(StageChromePolicy.linksCapsuleToFloatingDock(WorkspaceMode.STAGE, top, cfg,
                WorkspaceOptions.DockDisplayMode.ALWAYS, false));
        assertFalse(StageChromePolicy.linksCapsuleToFloatingDock(WorkspaceMode.STAGE, top,
                cfg.withIdleStyle(IdleStyle.TRANSLUCENT_CAPSULE), WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
        assertEquals("右侧边缘 · 顶部菜单", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.STAGE, true, false, true, cfg.withPosition(true, 0.5f)));
    }

    @Test
    public void capsuleToFloatingDockLinkageRespectsModeIdleStyleAndPersistence() {
        FloatingHubConfig edgeBar = FloatingHubConfig.DEFAULT;
        FloatingHubConfig translucent = edgeBar.withIdleStyle(IdleStyle.TRANSLUCENT_CAPSULE);
        StageChromePolicy.GlobalControl hub = StageChromePolicy.GlobalControl.FLOATING_HUB;

        // Unified-Dock modes link edge bar to floating Dock in FOLLOW_CAPSULE and when ALWAYS is suppressed (e.g. fullscreen).
        for (WorkspaceMode mode : new WorkspaceMode[]{
                WorkspaceMode.STAGE, WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.SPATIAL_CANVAS}) {
            assertTrue(mode.name(), StageChromePolicy.linksCapsuleToFloatingDock(
                    mode, hub, edgeBar, WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
            assertTrue(mode.name(), StageChromePolicy.linksCapsuleToFloatingDock(
                    mode, hub, edgeBar, WorkspaceOptions.DockDisplayMode.ALWAYS, false));
            assertFalse(mode.name(), StageChromePolicy.linksCapsuleToFloatingDock(
                    mode, hub, edgeBar, WorkspaceOptions.DockDisplayMode.ALWAYS, true));
            assertFalse(mode.name(), StageChromePolicy.linksCapsuleToFloatingDock(
                    mode, hub, edgeBar, WorkspaceOptions.DockDisplayMode.OFF, false));
            assertFalse(mode.name(), StageChromePolicy.linksCapsuleToFloatingDock(
                    mode, hub, translucent, WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
            assertFalse(mode.name(), StageChromePolicy.linksCapsuleToFloatingDock(
                    mode, StageChromePolicy.GlobalControl.STAGE_BAR, edgeBar, WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
        }

        // OneStep (top header) and PC Desktop (taskbar) never link to the floating bottom Dock.
        assertFalse(StageChromePolicy.linksCapsuleToFloatingDock(
                WorkspaceMode.ONE_STEP, hub, edgeBar, WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
        assertFalse(StageChromePolicy.linksCapsuleToFloatingDock(
                WorkspaceMode.PC_DESKTOP, hub, edgeBar, WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE, false));
    }

    @Test
    public void powerOverlayAvoidsSpatialMinimapAndTopHeaders() {
        assertEquals(8f, StageChromePolicy.powerOverlayRightInsetDp(WorkspaceMode.PARALLEL, true, 118f), 0.01f);
        assertEquals(138f, StageChromePolicy.powerOverlayRightInsetDp(WorkspaceMode.SPATIAL_CANVAS, true, 118f), 0.01f);
        assertEquals(8f, StageChromePolicy.powerOverlayRightInsetDp(WorkspaceMode.SPATIAL_CANVAS, false, 118f), 0.01f);
        assertEquals(120f, StageChromePolicy.powerOverlayRightInsetDp(WorkspaceMode.STAGE, false, 0f, true, 110f), 0.01f);
        assertEquals(8f, StageChromePolicy.powerOverlayRightInsetDp(WorkspaceMode.STAGE, false, 0f, false, 110f), 0.01f);

        // StageLayout respects vertical top-of-rail control capsule reserve so side cards never overlap.
        WorkspaceStyle portraitSide = new WorkspaceStyle(
                WorkspaceStyle.DEFAULT.backgroundStart, WorkspaceStyle.DEFAULT.backgroundMiddle, WorkspaceStyle.DEFAULT.backgroundEnd,
                112, 190, WorkspaceStyle.DEFAULT.maxRailFraction, false, WorkspaceStyle.CARDS_DEFAULT, 1f, "", 0f, true,
                WorkspaceStyle.RailEdge.SIDE, false, WorkspaceStyle.RailEdge.SIDE, false);
        StageLayout narrow = new StageLayout(1120, 2436, 3f, true, 8, portraitSide);
        narrow.topControlReservePx = Math.round(140 * 3f);
        assertEquals(Math.round(140 * 3f), narrow.railTop(), 0.01f);
        assertTrue(narrow.target(1, 0).top >= narrow.railTop());

        assertEquals(64f, StageChromePolicy.powerOverlayTopInsetDp(WorkspaceMode.ONE_STEP, 0f, 56f, false), 0.01f);
        assertEquals(86f, StageChromePolicy.powerOverlayTopInsetDp(WorkspaceMode.STAGE, 80f, 0f, false), 0.01f);
        assertEquals(10f, StageChromePolicy.powerOverlayTopInsetDp(WorkspaceMode.PARALLEL, 0f, 0f, true), 0.01f);
    }

    @Test
    public void edgeExclusionVerticalRangeClampsWithinSceneBounds() {
        int[] mid = StageChromePolicy.edgeExclusionVerticalRange(500, 100, 1000);
        assertArrayEquals(new int[]{450, 550}, mid);
        int[] top = StageChromePolicy.edgeExclusionVerticalRange(10, 100, 1000);
        assertArrayEquals(new int[]{0, 100}, top);
        int[] bottom = StageChromePolicy.edgeExclusionVerticalRange(990, 100, 1000);
        assertArrayEquals(new int[]{900, 1000}, bottom);
        int[] tiny = StageChromePolicy.edgeExclusionVerticalRange(20, 100, 60);
        assertArrayEquals(new int[]{0, 60}, tiny);
    }

    @Test
    public void replacingOneBoundButtonKeepsTheOtherSlotsAndModePreferences() {
        FloatingHubConfig full = FloatingHubConfig.DEFAULT
                .withActions(Arrays.asList(Action.DOCK, Action.SWITCH_MODE, Action.MENU, Action.ADD_APP))
                .withPlacement(FloatingHubConfig.Placement.BOTTOM_RIGHT)
                .withIdleStyle(IdleStyle.TRANSLUCENT_CAPSULE)
                .toggleQuickSwitchMode(WorkspaceMode.OPEN_CANVAS)
                .withSwitchModeBehavior(FloatingHubConfig.SwitchModeBehavior.PICKER_MENU);
        FloatingHubConfig changed = full.replaceAction(Action.SWITCH_MODE, Action.ENLARGE);
        assertEquals(Arrays.asList(Action.DOCK, Action.ENLARGE, Action.MENU, Action.ADD_APP),
                changed.actions);
        assertEquals(Arrays.asList(Action.MENU, Action.DOCK, Action.ENLARGE, Action.ADD_APP),
                changed.verticalOrderedActions());
        assertEquals(full, changed.replaceAction(Action.ENLARGE, Action.SWITCH_MODE));
        assertSame(full, full.replaceAction(Action.MENU, Action.ENLARGE));
        assertSame(full, full.replaceAction(Action.DOCK, Action.ADD_APP));
        assertSame(full, full.replaceAction(Action.DOCK, Action.MENU));
        assertSame(full, full.replaceAction(Action.HOME, Action.ENLARGE));
        assertSame(full, full.replaceAction(Action.SWITCH_MODE, null));
    }

    @Test
    public void floatingHubConfigEnforcesBoundsAndMandatoryMenuAction() {
        FloatingHubConfig def = FloatingHubConfig.DEFAULT;
        assertEquals(Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.ADD_APP), def.actions);
        assertEquals(IdleStyle.EDGE_BAR, def.idleStyle);

        // Cannot remove MENU
        assertSame(def, def.toggleAction(Action.MENU));

        // Add up to MAX_ACTIONS (4), keeping MENU leading (top in vertical capsules)
        FloatingHubConfig four = def.toggleAction(Action.OPEN_ON_PHYSICAL);
        assertEquals(Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.ADD_APP, Action.OPEN_ON_PHYSICAL), four.actions);
        // 5th action ignored cleanly
        assertSame(four, four.toggleAction(Action.FULLSCREEN));
        // Removing an optional action works
        FloatingHubConfig backToThree = four.toggleAction(Action.SWITCH_MODE);
        assertEquals(Arrays.asList(Action.MENU, Action.ADD_APP, Action.OPEN_ON_PHYSICAL), backToThree.actions);
        FloatingHubConfig downToTwo = backToThree.toggleAction(Action.ADD_APP);
        assertEquals(Arrays.asList(Action.MENU, Action.OPEN_ON_PHYSICAL), downToTwo.actions);

        // Vertical ordering pins MENU first even for legacy configs where MENU was trailing
        FloatingHubConfig trailingMenu = new FloatingHubConfig(
                Arrays.asList(Action.SWITCH_MODE, Action.OPEN_ON_PHYSICAL, Action.MENU),
                IdleStyle.EDGE_BAR, false, 0.3f);
        assertEquals(Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.OPEN_ON_PHYSICAL),
                trailingMenu.verticalOrderedActions());

        // Position clamping
        FloatingHubConfig pos = def.withPosition(true, 0.99f);
        assertTrue(pos.dockedRight);
        assertEquals(FloatingHubConfig.MAX_VERTICAL_FRACTION, pos.verticalFraction, 0.0001f);

        // Validation guards
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(Collections.singletonList(Action.DOCK), IdleStyle.EDGE_BAR, false, 0.3f));
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(Arrays.asList(Action.DOCK, Action.DOCK, Action.MENU), IdleStyle.EDGE_BAR, false, 0.3f));
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(Arrays.asList(Action.DOCK, Action.SWITCH_MODE, Action.ADD_APP, Action.FULLSCREEN, Action.MENU),
                        IdleStyle.EDGE_BAR, false, 0.3f));
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(Collections.singletonList(Action.MENU), IdleStyle.EDGE_BAR, false, Float.NaN));
    }

    @Test
    public void floatingHubQuickSwitchModesCycleAndValidateBounds() {
        FloatingHubConfig def = FloatingHubConfig.DEFAULT;
        assertEquals(Arrays.asList(WorkspaceMode.STAGE, WorkspaceMode.PARALLEL), def.quickSwitchModes);

        // Default A <-> B round-trip
        assertEquals(WorkspaceMode.PARALLEL, def.nextQuickSwitchMode(WorkspaceMode.STAGE));
        assertEquals(WorkspaceMode.STAGE, def.nextQuickSwitchMode(WorkspaceMode.PARALLEL));
        // Outside current cycle jumps to first configured mode
        assertEquals(WorkspaceMode.STAGE, def.nextQuickSwitchMode(WorkspaceMode.PC_DESKTOP));
        assertEquals(WorkspaceMode.STAGE, def.nextQuickSwitchMode(null));

        // Cannot drop below 2 modes
        assertSame(def, def.toggleQuickSwitchMode(WorkspaceMode.STAGE));

        // Add third mode, then drop PARALLEL to form STAGE <-> WORKBENCH_WINDOWS
        FloatingHubConfig three = def.toggleQuickSwitchMode(WorkspaceMode.WORKBENCH_WINDOWS);
        assertEquals(Arrays.asList(WorkspaceMode.STAGE, WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS),
                three.quickSwitchModes);
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS, three.nextQuickSwitchMode(WorkspaceMode.PARALLEL));
        assertEquals(WorkspaceMode.STAGE, three.nextQuickSwitchMode(WorkspaceMode.WORKBENCH_WINDOWS));

        FloatingHubConfig customPair = three.toggleQuickSwitchMode(WorkspaceMode.PARALLEL);
        assertEquals(Arrays.asList(WorkspaceMode.STAGE, WorkspaceMode.WORKBENCH_WINDOWS), customPair.quickSwitchModes);
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceModeSpec.nextQuickSwitchMode(customPair, WorkspaceMode.STAGE));
        assertEquals(WorkspaceMode.STAGE,
                WorkspaceModeSpec.nextQuickSwitchMode(customPair, WorkspaceMode.WORKBENCH_WINDOWS));
        assertEquals(WorkspaceMode.STAGE,
                WorkspaceModeSpec.nextQuickSwitchMode(customPair, WorkspaceMode.ONE_STEP));

        // Other mutators preserve quickSwitchModes
        FloatingHubConfig moved = customPair
                .toggleAction(Action.DOCK)
                .withIdleStyle(IdleStyle.TRANSLUCENT_CAPSULE)
                .withPosition(true, 0.5f);
        assertEquals(customPair.quickSwitchModes, moved.quickSwitchModes);

        // Chain formatting: 2 modes use <->, 3+ use ->
        assertEquals("台前调度 ↔ 连排分屏",
                WorkspaceModeSpec.formatQuickSwitchChain(customPair.quickSwitchModes));
        assertEquals("台前调度 → 多任务 → 连排分屏",
                WorkspaceModeSpec.formatQuickSwitchChain(three.quickSwitchModes));

        // Validation guards
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(FloatingHubConfig.DEFAULT_ACTIONS, IdleStyle.EDGE_BAR, false, 0.3f,
                        Collections.singletonList(WorkspaceMode.STAGE)));
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(FloatingHubConfig.DEFAULT_ACTIONS, IdleStyle.EDGE_BAR, false, 0.3f,
                        Arrays.asList(WorkspaceMode.STAGE, WorkspaceMode.STAGE)));
        assertThrows(IllegalArgumentException.class, () ->
                new FloatingHubConfig(FloatingHubConfig.DEFAULT_ACTIONS, IdleStyle.EDGE_BAR, false, 0.3f,
                        Arrays.asList(WorkspaceMode.STAGE, null)));
    }

    @Test
    public void floatingHubSwitchModeBehaviorAndCollapsePolicy() {
        FloatingHubConfig def = FloatingHubConfig.DEFAULT;
        assertEquals(FloatingHubConfig.SwitchModeBehavior.QUICK_SWITCH, def.switchModeBehavior);

        FloatingHubConfig picker = def.withSwitchModeBehavior(FloatingHubConfig.SwitchModeBehavior.PICKER_MENU);
        assertEquals(FloatingHubConfig.SwitchModeBehavior.PICKER_MENU, picker.switchModeBehavior);
        assertSame(picker, picker.withSwitchModeBehavior(FloatingHubConfig.SwitchModeBehavior.PICKER_MENU));
        assertNotEquals(def, picker);

        // Other mutators preserve switchModeBehavior
        FloatingHubConfig preserved = picker
                .toggleAction(Action.DOCK)
                .toggleQuickSwitchMode(WorkspaceMode.WORKBENCH_WINDOWS)
                .withIdleStyle(IdleStyle.TRANSLUCENT_CAPSULE)
                .withPosition(true, 0.45f);
        assertEquals(FloatingHubConfig.SwitchModeBehavior.PICKER_MENU, preserved.switchModeBehavior);

        assertThrows(NullPointerException.class, () -> def.withSwitchModeBehavior(null));

        // Mode switch, rail-active, and Dock action let StageActivity own collapse/toggle directly.
        assertFalse(StageChromePolicy.shouldCollapseHubOnAction(Action.SWITCH_MODE));
        assertFalse(StageChromePolicy.shouldCollapseHubOnAction(Action.RAIL_ACTIVE));
        assertTrue(StageChromePolicy.shouldCollapseHubOnAction(Action.MENU));
        assertTrue(StageChromePolicy.shouldCollapseHubOnAction(Action.ADD_APP));
        assertFalse(StageChromePolicy.shouldCollapseHubOnAction(Action.DOCK));
        assertTrue(StageChromePolicy.shouldCollapseHubOnAction(Action.FULLSCREEN));
        assertTrue(StageChromePolicy.shouldCollapseHubOnAction(Action.ENLARGE));

        // FloatingHubConfig can bind ENLARGE alongside MENU while keeping MENU leading.
        FloatingHubConfig withEnlarge = def.toggleAction(Action.ENLARGE);
        assertTrue(withEnlarge.contains(Action.ENLARGE));
        assertEquals(Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.ADD_APP, Action.ENLARGE),
                withEnlarge.verticalOrderedActions());
    }

    @Test
    public void floatingHubRailActiveActionPolicyAndAvailabilityAcrossModesAndSdks() {
        FloatingHubConfig withRail = FloatingHubConfig.DEFAULT.toggleAction(Action.RAIL_ACTIVE);
        assertTrue(withRail.contains(Action.RAIL_ACTIVE));
        assertEquals(Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.ADD_APP, Action.RAIL_ACTIVE),
                withRail.actions);
        assertEquals(Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.ADD_APP, Action.RAIL_ACTIVE),
                withRail.verticalOrderedActions());
        assertEquals(FloatingHubConfig.DEFAULT, withRail.toggleAction(Action.RAIL_ACTIVE));

        // Android 11+: editable only in modes with rail activity toggle (STAGE, ONE_STEP).
        assertTrue(StageChromePolicy.isRailActiveActionEditable(WorkspaceMode.STAGE, PlatformCapabilities.ANDROID_11));
        assertTrue(StageChromePolicy.isRailActiveActionEditable(WorkspaceMode.ONE_STEP, PlatformCapabilities.ANDROID_11));
        assertTrue(StageChromePolicy.isRailActiveActionEditable(null, PlatformCapabilities.ANDROID_11));
        for (WorkspaceMode mode : new WorkspaceMode[]{
                WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.PC_DESKTOP}) {
            assertFalse("mode=" + mode, StageChromePolicy.isRailActiveActionEditable(mode, PlatformCapabilities.ANDROID_11));
            assertFalse("notice non-empty for " + mode,
                    StageChromePolicy.railActiveUnavailableNotice(mode, PlatformCapabilities.ANDROID_11).isEmpty());
        }

        // Android 10 (API 29): side-rail pause is unsupported across all modes.
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            assertFalse("sdk29 mode=" + mode,
                    StageChromePolicy.isRailActiveActionEditable(mode, PlatformCapabilities.ANDROID_10));
            assertEquals("当前系统默认保持实时运行",
                    StageChromePolicy.railActiveUnavailableNotice(mode, PlatformCapabilities.ANDROID_10));
        }

        assertEquals("侧栏活跃 · 已开启",
                StageChromePolicy.railActiveActionDescription(true, true, WorkspaceMode.STAGE, PlatformCapabilities.ANDROID_11));
        assertEquals("侧栏活跃 · 已关闭",
                StageChromePolicy.railActiveActionDescription(false, true, WorkspaceMode.STAGE, PlatformCapabilities.ANDROID_11));
        assertEquals("侧栏活跃 · 当前系统常开",
                StageChromePolicy.railActiveActionDescription(false, false, WorkspaceMode.STAGE, PlatformCapabilities.ANDROID_10));
        assertEquals("侧栏活跃 · 当前模式常开",
                StageChromePolicy.railActiveActionDescription(false, false, WorkspaceMode.PARALLEL, PlatformCapabilities.ANDROID_11));
        assertEquals("侧栏活跃 · 当前模式不可切换",
                StageChromePolicy.railActiveActionDescription(false, false, WorkspaceMode.WORKBENCH_WINDOWS, PlatformCapabilities.ANDROID_11));
    }

    @Test
    public void spatialAndParallelWindowAdaptationAreIndependentOfFocusAndSliceReadiness() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            for (boolean focused : new boolean[]{false, true}) {
                WindowActionSpec menu = WindowActionSpec.build(mode, focused, false, true, true,
                        false, false, false, false, false, false, false, false, false, PairSync.OFF);
                boolean expected = mode == WorkspaceMode.SPATIAL_CANVAS || mode == WorkspaceMode.PARALLEL;
                assertEquals(expected, menu.showWindowAdaptation(false));
                assertFalse(menu.showWindowAdaptation(true));
            }
        }
    }

    @Test
    public void parallelLayoutPickerAlwaysExposesTwoSplitAndScalesGroupsByCardCount() {
        assertTrue(ParallelLayoutPicker.sectionsFor(1, 1).isEmpty());

        List<ParallelLayoutPicker.Section> twoCards = ParallelLayoutPicker.sectionsFor(2, 2);
        assertEquals(2, twoCards.size());
        assertEquals("两分屏", twoCards.get(0).title);
        assertEquals(List.of(ParallelLayout.Preset.PAIR_LEFT_RIGHT, ParallelLayout.Preset.PAIR_TOP_BOTTOM),
                twoCards.get(0).presets);
        assertEquals("四分屏", twoCards.get(1).title);
        assertEquals(List.of(ParallelLayout.Preset.FOUR_GRID), twoCards.get(1).presets);

        List<ParallelLayoutPicker.Section> threeCards = ParallelLayoutPicker.sectionsFor(3, 3);
        assertEquals(3, threeCards.size());
        assertEquals("两分屏", threeCards.get(0).title);
        assertEquals("三分屏", threeCards.get(1).title);
        assertEquals(5, threeCards.get(1).presets.size());
        assertEquals("四分屏", threeCards.get(2).title);
        assertEquals(List.of(ParallelLayout.Preset.FOUR_GRID), threeCards.get(2).presets);

        List<ParallelLayoutPicker.Section> shrunkenFromFour = ParallelLayoutPicker.sectionsFor(2, 4);
        assertEquals(3, shrunkenFromFour.size());
        assertEquals(2, shrunkenFromFour.get(0).presets.size());
        assertEquals(5, shrunkenFromFour.get(1).presets.size());
        assertEquals(5, shrunkenFromFour.get(2).presets.size());
    }

    @Test public void spatialAspectButtonsGroupAllRatiosAndKeepDockOrder() {
        AppDisplayProfile.Mode[] modes = {AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Mode.PORTRAIT,
                AppDisplayProfile.Mode.MODERATE, AppDisplayProfile.Mode.LANDSCAPE, AppDisplayProfile.Mode.FILL};
        int[] titles = {R.string.window_mode_auto, R.string.window_mode_portrait,
                R.string.window_mode_moderate, R.string.window_mode_landscape, R.string.window_mode_fill};
        AspectOption[] options = AspectOption.values();
        assertEquals(modes.length, options.length);
        List<String> ratios = new java.util.ArrayList<>(), automatic = new java.util.ArrayList<>();
        for (int i = 0; i < options.length; i++) {
            AspectOption option = options[i];
            assertEquals(modes[i], option.mode);
            assertEquals(titles[i], option.titleRes);
            (option.fixedRatio() ? ratios : automatic).add(option.label);
        }
        assertEquals(List.of("自动", "铺满"), automatic);
        assertEquals(List.of("9:16", "3:4", "16:9"), ratios);
    }

    @Test public void spatialMenuHighlightsOneModeAndKeepsOtherWindowCommands() {
        WindowActionSpec menu = WindowActionSpec.build(WorkspaceMode.SPATIAL_CANVAS, false, false,
                false, true, true, true, true, false, false, false, false, false, false, PairSync.OFF);
        assertTrue(menu.showWindowAdaptation(false));
        assertEquals(3, menu.quickItems.size());
        assertEquals(WindowActionSpec.QuickCommand.ENLARGE, menu.quickItems.get(0).command);
        assertEquals(WindowActionSpec.QuickCommand.RESTORE_SLICE, menu.quickItems.get(1).command);
        assertEquals(WindowActionSpec.QuickCommand.OPEN_ON_PHYSICAL, menu.quickItems.get(2).command);
        for (AppDisplayProfile.Mode current : AppDisplayProfile.Mode.values()) {
            int selected = 0;
            for (AspectOption option : AspectOption.values()) {
                if (option.selected(current)) {
                    assertEquals(current, option.mode);
                    selected++;
                }
            }
            assertEquals(1, selected);
        }
    }

    @Test
    public void onlySpatialCanvasShowsSliceAndRestoreEvenWithSavedCrops() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            for (boolean cropped : new boolean[]{false, true}) {
                WindowActionSpec menu = WindowActionSpec.build(mode, true, false, false, false,
                        cropped, true, false, false, false, false, false, false, false, PairSync.OFF);
                if (mode == WorkspaceMode.SPATIAL_CANVAS) {
                    assertEquals(1, menu.quickItems.size());
                    assertTrue(menu.showWindowAdaptation(false));
                    assertEquals(cropped ? WindowActionSpec.QuickCommand.RESTORE_SLICE
                            : WindowActionSpec.QuickCommand.SLICE, menu.quickItems.get(0).command);
                } else if (mode == WorkspaceMode.WORKBENCH_WINDOWS) {
                    assertEquals(1, menu.quickItems.size());
                    assertEquals(WindowActionSpec.QuickCommand.ADD_APP, menu.quickItems.get(0).command);
                } else {
                    assertTrue(mode.name(), menu.quickItems.isEmpty());
                }
            }
        }
    }

    @Test
    public void openCanvasKeepsReplacementAvailableWhileEnlarged() {
        for (boolean enlarged : new boolean[]{false, true}) {
            WindowActionSpec menu = WindowActionSpec.build(
                    WorkspaceMode.OPEN_CANVAS, true, false, enlarged, !enlarged,
                    false, false, false, true, false, false, false, false, false, PairSync.OFF);
            assertFalse(menu.showReplaceTile);
            assertEquals(2, menu.quickItems.size());
            assertEquals(WindowActionSpec.QuickCommand.REPLACE_APP, menu.quickItems.get(1).command);
            assertEquals("替换应用", menu.quickItems.get(1).label);
            assertEquals(enlarged ? WindowActionSpec.QuickCommand.RESTORE_LAYOUT
                    : WindowActionSpec.QuickCommand.ENLARGE, menu.quickItems.get(0).command);
        }
    }

    @Test
    public void windowAndDividerActionSpecsMatchModeCapabilities() {
        WindowActionSpec parallelPinned = WindowActionSpec.build(
                WorkspaceMode.PARALLEL, true, true, false, true,
                false, true, true, true, true, false, false, false, true, PairSync.BOTH);
        assertEquals("已固定", parallelPinned.statusBadge);
        assertFalse(parallelPinned.showReplaceTile);
        assertTrue(parallelPinned.showSyncScroll);
        assertTrue(parallelPinned.sync.scroll);
        assertTrue(parallelPinned.sync.tap);
        assertEquals(3, parallelPinned.quickItems.size());

        WindowActionSpec hyper = WindowActionSpec.build(
                WorkspaceMode.WORKBENCH_WINDOWS, true, false, false, true,
                true, true, false, false, false, false, false, true, false, PairSync.OFF);
        assertNull(hyper.statusBadge);
        assertFalse(hyper.statusHighlighted);
        assertTrue(hyper.showHyperWidthTiers);
        assertFalse(hyper.showReturnToStage);
        assertEquals(2, hyper.quickItems.size());

        WindowActionSpec hyperEnlarged = WindowActionSpec.build(
                WorkspaceMode.WORKBENCH_WINDOWS, true, false, true, true,
                false, true, false, false, false, false, false, true, false, PairSync.OFF);
        assertEquals("临时放大", hyperEnlarged.statusBadge);
        assertTrue(hyperEnlarged.statusHighlighted);

        DividerActionSpec stageSplit = DividerActionSpec.build(
                WorkspaceMode.STAGE, true, true, true, PairSync.OFF, false, true, true, false);
        assertFalse(stageSplit.compactRelationshipOnly);
        assertEquals("分屏布局", stageSplit.secondaryCardTitle);
        assertTrue(stageSplit.showReturnToRailHint);
        assertEquals("左侧", stageSplit.firstPositionLabel());
        assertEquals("右侧", stageSplit.secondPositionLabel());
        assertEquals("交换左右", stageSplit.swapLabel());
        assertTrue(DividerActionSpec.supportsDoubleTapSwap(stageSplit.mode));
        assertTrue(stageSplit.hasPaneMenus());
        DividerActionSpec enlargedSplit = DividerActionSpec.build(
                WorkspaceMode.STAGE, false, true, false, PairSync.OFF, false, true, false, true);
        assertTrue(enlargedSplit.hasPaneMenus());

        DividerActionSpec oneStep = DividerActionSpec.build(
                WorkspaceMode.ONE_STEP, true, true, true, PairSync.OFF, false, true, false, false);
        assertFalse(DividerActionSpec.supportsDoubleTapSwap(oneStep.mode));
        assertFalse(oneStep.hasPaneMenus());
        assertFalse(oneStep.compactRelationshipOnly);
        assertEquals("分屏布局", oneStep.secondaryCardTitle);
        assertEquals("交换左右", oneStep.swapLabel());

        DividerActionSpec parallelDivider = DividerActionSpec.build(
                WorkspaceMode.PARALLEL, false, true, true, PairSync.TAP, true, false, true, false);
        assertTrue(parallelDivider.compactRelationshipOnly);
        assertTrue(parallelDivider.hasPaneMenus());
        assertTrue(parallelDivider.sync.tap);
        assertFalse(parallelDivider.sync.scroll);
        assertEquals("50/50 均分", parallelDivider.secondaryCardTitle);
        assertFalse(parallelDivider.showReturnToRailHint);
        assertEquals("上方", parallelDivider.firstPositionLabel());
        assertEquals("下方", parallelDivider.secondPositionLabel());
        assertEquals("交换上下", parallelDivider.swapLabel());
    }

    @Test public void stagePaneMenuActsOnOneWindowAndShowsTheReverseActionWhenDirected() {
        WindowActionSpec pane = WindowActionSpec.stageSplit(false, false);
        assertEquals(WorkspaceMode.STAGE, pane.mode);
        assertFalse(pane.showReplaceTile || pane.showReturnToStage || pane.showSyncScroll || pane.showSwitchLayout);
        assertEquals(2, pane.quickItems.size());
        assertEquals(WindowActionSpec.QuickCommand.DIRECTED_SWITCH, pane.quickItems.get(0).command);
        assertEquals("定向切换", pane.quickItems.get(0).label);
        assertFalse(pane.quickItems.get(0).active);
        assertEquals(WindowActionSpec.QuickCommand.ENLARGE, pane.quickItems.get(1).command);
        WindowActionSpec directed = WindowActionSpec.stageSplit(true, false);
        assertEquals("恢复整组切换", directed.quickItems.get(0).label);
        assertTrue(directed.quickItems.get(0).active);
        assertEquals("定向切换中", directed.statusBadge);
        WindowActionSpec enlarged = WindowActionSpec.stageSplit(true, true);
        assertEquals(1, enlarged.quickItems.size());
        assertEquals(WindowActionSpec.QuickCommand.RESTORE_LAYOUT, enlarged.quickItems.get(0).command);
    }

    @Test
    public void parallelLayoutAdjacentTilesCoverMultiTilePresetsAndTapCoordinates() {
        ParallelLayout fourGrid = new ParallelLayout(2400, 1600, 2f, 4,
                new float[]{.5f, .35f, .65f, 2f / 3f, 2f / 3f}, ParallelLayout.PAIR_AUTO, ParallelLayout.Preset.FOUR_GRID);
        // Upper half of vertical center divider flanks tiles 0 and 1; lower half flanks tiles 2 and 3.
        assertArrayEquals(new int[]{0, 1}, fourGrid.adjacentTilesAt(ParallelLayout.Axis.COLUMNS, 1200f, 200f));
        assertArrayEquals(new int[]{2, 3}, fourGrid.adjacentTilesAt(ParallelLayout.Axis.COLUMNS, 1200f, 1300f));
        assertArrayEquals(new int[]{0, 2}, fourGrid.adjacentTilesAt(ParallelLayout.Axis.ROWS, 500f, 560f));
        assertArrayEquals(new int[]{1, 3}, fourGrid.adjacentTilesAt(ParallelLayout.Axis.TRAILING_ROWS, 1800f, 1040f));

        ParallelLayout threeLeftMain = new ParallelLayout(2400, 1600, 2f, 3,
                new float[]{.5f, .5f, .4f, 2f / 3f, 2f / 3f}, ParallelLayout.PAIR_AUTO, ParallelLayout.Preset.THREE_LEFT_MAIN);
        assertArrayEquals(new int[]{0, 1}, threeLeftMain.adjacentTilesAt(ParallelLayout.Axis.COLUMNS, 1200f, 200f));
        assertArrayEquals(new int[]{0, 2}, threeLeftMain.adjacentTilesAt(ParallelLayout.Axis.COLUMNS, 1200f, 1200f));
        assertArrayEquals(new int[]{1, 2}, threeLeftMain.adjacentTilesAt(ParallelLayout.Axis.TRAILING_ROWS, 1800f, 640f));

        ParallelLayout triCols = new ParallelLayout(2400, 1600, 2f, 3,
                new float[]{1f / 3f, .5f, .5f, 2f / 3f, 2f / 3f}, ParallelLayout.PAIR_AUTO, ParallelLayout.Preset.THREE_COLUMNS);
        assertArrayEquals(new int[]{0, 1}, triCols.adjacentTiles(ParallelLayout.Axis.COLUMNS));
        assertArrayEquals(new int[]{1, 2}, triCols.adjacentTiles(ParallelLayout.Axis.SECOND_COLUMNS));

        // Non-50/50 multi-column divider uses honest "恢复默认比例" label instead of "50/50 均分".
        DividerActionSpec triSpec = DividerActionSpec.build(
                WorkspaceMode.PARALLEL, true, true, false, PairSync.OFF, true, false, false, false, false);
        assertEquals("恢复默认比例", triSpec.secondaryCardTitle);
    }

    @Test
    public void hyperRibbonEqualizePairPreservesSiblingsAndScrollPosition() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("w1", "w2", "w3", "w4"), true);
        session.setWindowWidth("w1", 0.30f);
        session.setWindowWidth("w2", 0.60f);
        session.setWindowWidth("w3", 0.30f);
        session.setWindowWidth("w4", 0.50f);
        session.setScrollX(320f, 2000f, 1200f, 2f, false);
        float beforeScroll = session.layout(2000f, 1200f, 2f, false).scrollX;
        assertTrue(beforeScroll > 0f);

        assertTrue(session.equalizePair("w2", "w3"));
        assertEquals(0.30f, session.widthFraction("w1"), 0.001f);
        assertEquals(0.45f, session.widthFraction("w2"), 0.001f);
        assertEquals(0.45f, session.widthFraction("w3"), 0.001f);
        assertEquals(0.50f, session.widthFraction("w4"), 0.001f);
        assertEquals(beforeScroll, session.layout(2000f, 1200f, 2f, false).scrollX, 0.5f);
    }

    @Test
    public void cardSessionSwapsPrimarySplitMembersPreservingIdentitiesAndWeights() {
        AppTarget a = new AppTarget("com.a/.Main");
        AppTarget b = new AppTarget("com.b/.Main");
        WorkspaceCard card = new WorkspaceCard("card-1", Arrays.asList(a, b), a.id, 0.35f, 1);
        WorkspaceDraft draft = new WorkspaceDraft(new WorkspaceDefinition(
                WorkspaceDefinition.CURRENT_ID, "当前", Collections.singletonList(card), WorkspaceStyle.DEFAULT));
        CardSession session = new CardSession();
        session.bind(draft);
        session.add(1, a);
        session.add(2, b);

        assertTrue(session.swapPrimarySplitMembers(0, 1));
        WorkspaceCard swapped = draft.snapshot().cards.get(0);
        assertEquals("card-1", swapped.id);
        assertEquals(Arrays.asList(b, a), swapped.apps);
        assertEquals(a.id, swapped.focusedWindowId);
        assertEquals(0.65f, swapped.weights.get(0), 0.001f);
        assertEquals(0.35f, swapped.weights.get(1), 0.001f);
    }

    @Test
    public void edgeBarInwardSwipeDoesNotRaceWithTouchSlop() {
        float slop = 8f, expand = 12f;
        // Right-docked inward swipe: 9 -> 11 -> 15 remains PENDING until expand threshold, never enters DRAG.
        assertEquals(StageChromePolicy.EdgeBarMove.PENDING,
                StageChromePolicy.classifyEdgeBarMove(false, true, -9f, 0f, slop, expand));
        assertEquals(StageChromePolicy.EdgeBarMove.PENDING,
                StageChromePolicy.classifyEdgeBarMove(false, true, -11f, 1f, slop, expand));
        assertEquals(StageChromePolicy.EdgeBarMove.EXPAND,
                StageChromePolicy.classifyEdgeBarMove(false, true, -15f, 1f, slop, expand));

        // Left-docked inward swipe behaves symmetrically.
        assertEquals(StageChromePolicy.EdgeBarMove.PENDING,
                StageChromePolicy.classifyEdgeBarMove(false, false, 10f, 0f, slop, expand));
        assertEquals(StageChromePolicy.EdgeBarMove.EXPAND,
                StageChromePolicy.classifyEdgeBarMove(false, false, 12.5f, 0f, slop, expand));

        // Vertical drag or outward movement enters DRAG immediately once past touchSlop.
        assertEquals(StageChromePolicy.EdgeBarMove.DRAG,
                StageChromePolicy.classifyEdgeBarMove(false, true, -2f, 9f, slop, expand));
        assertEquals(StageChromePolicy.EdgeBarMove.DRAG,
                StageChromePolicy.classifyEdgeBarMove(false, true, 9f, 0f, slop, expand));

        // Already expanded edge bar always drags horizontally across edges.
        assertEquals(StageChromePolicy.EdgeBarMove.DRAG,
                StageChromePolicy.classifyEdgeBarMove(true, true, -10f, 0f, slop, expand));
    }

    @Test
    public void hyperWindowMenuPromotesReplaceAndAddOnlyInNormalLayout() {
        WindowActionSpec normal = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, false, true, false, true, true, true, false, false, false, true, false, PairSync.OFF);
        assertFalse(normal.showReplaceTile);
        assertTrue(normal.showHyperWidthTiers);
        assertEquals(4, normal.quickItems.size());
        assertEquals(WindowActionSpec.QuickCommand.ENLARGE, normal.quickItems.get(0).command);
        assertEquals(WindowActionSpec.QuickCommand.OPEN_ON_PHYSICAL, normal.quickItems.get(1).command);
        assertEquals(WindowActionSpec.QuickCommand.REPLACE_APP, normal.quickItems.get(2).command);
        assertEquals(WindowActionSpec.QuickCommand.ADD_APP, normal.quickItems.get(3).command);
        WindowActionSpec single = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, false, false, false, true, true, true, false, false, false, false, false, PairSync.OFF);
        assertFalse(single.showHyperWidthTiers);
        assertEquals(3, single.quickItems.size());
        assertEquals(WindowActionSpec.QuickCommand.ADD_APP, single.quickItems.get(2).command);
        WindowActionSpec enlarged = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, true, true, false, true, true, true, false, false, false, true, false, PairSync.OFF);
        assertFalse(enlarged.showReplaceTile);
        assertEquals(2, enlarged.quickItems.size());
        assertFalse(enlarged.showReturnToStage);
        WindowActionSpec parallel = WindowActionSpec.build(WorkspaceMode.PARALLEL,
                true, false, false, true, false, true, true, true, true, false, false, false, false, PairSync.OFF);
        assertTrue(parallel.showReplaceTile);
        assertTrue(parallel.showReturnToStage);
    }

    @Test
    public void hyperWindowMenuExposesBackgroundActivityStateAndBadge() {
        WindowActionSpec active = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, false, true, false, false, true, true, false, false, false, true, false, PairSync.OFF,
                true, true);
        assertTrue(active.showBackgroundActivity);
        assertTrue(active.backgroundActive);
        assertEquals("后台活跃", active.statusBadge);
        assertTrue(active.statusHighlighted);
        assertTrue(active.showsBackgroundStatusBadge());

        WindowActionSpec paused = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, false, true, false, false, true, true, false, false, false, true, false, PairSync.OFF,
                true, false);
        assertTrue(paused.showBackgroundActivity);
        assertFalse(paused.backgroundActive);
        assertEquals("离屏暂停", paused.statusBadge);
        assertFalse(paused.statusHighlighted);
        assertTrue(paused.showsBackgroundStatusBadge());

        WindowActionSpec enlarged = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, true, true, false, false, true, true, false, false, false, true, false, PairSync.OFF,
                true, true);
        assertTrue(enlarged.showBackgroundActivity);
        assertTrue(enlarged.backgroundActive);
        assertEquals("临时放大", enlarged.statusBadge);
        assertTrue(enlarged.statusHighlighted);
        assertFalse(enlarged.showsBackgroundStatusBadge());

        WindowActionSpec unsupported = WindowActionSpec.build(WorkspaceMode.WORKBENCH_WINDOWS,
                true, false, false, true, false, false, true, true, false, false, false, true, false, PairSync.OFF,
                false, true);
        assertFalse(unsupported.showBackgroundActivity);
        assertFalse(unsupported.backgroundActive);
        assertNull(unsupported.statusBadge);

        WindowActionSpec parallel = WindowActionSpec.build(WorkspaceMode.PARALLEL,
                true, false, false, true, false, false, true, true, true, false, false, false, false, PairSync.OFF,
                true, true);
        assertFalse(parallel.showBackgroundActivity);
        assertFalse(parallel.backgroundActive);
        assertEquals("聚焦中", parallel.statusBadge);
    }

    @Test
    public void sidebarDetentKeepsMinorRetreatsButAllowsReversing() {
        assertFalse(StageChromePolicy.sidebarReady(19f, false));
        assertTrue(StageChromePolicy.sidebarReady(20f, false));
        assertTrue(StageChromePolicy.sidebarReady(16f, true));
        assertFalse(StageChromePolicy.sidebarReady(13f, true));
        assertTrue(StageChromePolicy.shouldCommitSidebarPull(20f, 0f, false));
        assertFalse(StageChromePolicy.shouldCommitSidebarPull(16f, 0f, false));
        assertTrue(StageChromePolicy.shouldCommitSidebarPull(16f, -45f, true));
        assertFalse(StageChromePolicy.shouldCommitSidebarPull(16f, -420f, true));
        assertFalse(StageChromePolicy.shouldCommitSidebarPull(13f, 0f, true));
        assertTrue(StageChromePolicy.shouldCommitSidebarPull(12f, 420f, false));
        assertFalse(StageChromePolicy.shouldCommitSidebarPull(4f, 800f, false));
    }

    @Test
    public void sidebarCapsuleClearsHandleThroughoutPullAndRetraction() {
        for (float density : new float[]{0.75f, 1f, 1.5f, 2.625f, 3.5f}) {
            int inset = Math.round(28 * density) + Math.round(8 * density);
            for (boolean right : new boolean[]{false, true}) {
                int margin = Math.round(StageChromePolicy.sidebarBarMarginDp("OPPO", right) * density);
                float slide = StageChromePolicy.sidebarSlideDistancePx(inset, margin, density);
                assertTrue(slide > 0f);
                float handleEnd = margin + (4.5f + 1.35f) * density;
                for (int travel = 0; travel <= 90; travel++) {
                    float pull = StageChromePolicy.sidebarReveal(0f, travel, 8f, false);
                    float push = StageChromePolicy.sidebarReveal(1f, travel, 8f, true);
                    assertTrue(inset - slide * (1f - pull) > handleEnd);
                    assertTrue(inset - slide * (1f - push) > handleEnd);
                }
            }
        }
    }

    @Test
    public void sidebarTravelIsContinuousAndOverdragIsBounded() {
        assertEquals(0f, StageChromePolicy.dampedSidebarProgress(-1f, 60f), 0f);
        assertEquals(0f, StageChromePolicy.dampedSidebarProgress(10f, 0f), 0f);
        assertEquals(1f, StageChromePolicy.dampedSidebarProgress(60f, 60f), 0f);
        float previous = 0f;
        for (int distance = 1; distance <= 300; distance++) {
            float progress = StageChromePolicy.dampedSidebarProgress(distance, 60f);
            assertTrue(progress > previous && progress - previous < 0.023f);
            assertTrue(progress < 1.063f);
            previous = progress;
        }
        float before = 1f - StageChromePolicy.dampedSidebarProgress(59.9f, 60f);
        float after = StageChromePolicy.dampedSidebarProgress(60.1f, 60f) - 1f;
        assertEquals(before, after, 0.00002f);
    }

    @Test
    public void sidebarCanReverseFromTheVisiblePoseWithoutJumpingOnInterception() {
        assertTrue(StageChromePolicy.sidebarReveal(0f, 8f, 8f, false) > 0f);
        assertEquals(1f, StageChromePolicy.sidebarReveal(1f, 8f, 8f, true), 0f);
        assertEquals(0.6f, StageChromePolicy.sidebarReveal(0.6f, 8f, 8f, true), 0f);
        assertTrue(StageChromePolicy.sidebarReveal(0.6f, 10f, 8f, true) < 0.6f);
        assertTrue(StageChromePolicy.sidebarReveal(0.6f, 10f, 8f, false) > 0.6f);
        assertEquals(0f, StageChromePolicy.sidebarReveal(0.6f, 80f, 8f, true), 0f);
        assertTrue(StageChromePolicy.sidebarReveal(0.6f, 80f, 8f, false) < 1.063f);
    }

    @Test
    public void sidebarSettleDependsOnRemainingDistanceAndDirection() {
        long slow = StageChromePolicy.sidebarSettleMillis(0.6f, 0f);
        assertTrue(StageChromePolicy.sidebarSettleMillis(0.1f, 0f) < slow);
        assertTrue(StageChromePolicy.sidebarSettleMillis(0.6f, 700f) < slow);
        assertEquals(slow, StageChromePolicy.sidebarSettleMillis(-0.6f, -700f));
        assertTrue(StageChromePolicy.sidebarSettleMillis(0f, 3000f) > 0);
    }

    @Test
    public void sidebarCenterKeepsTheHandleInPlaceAndClearsCutouts() {
        for (int menuHeight : new int[]{64, 87, 128, 168}) {
            assertEquals(90f, StageChromePolicy.sidebarCenterInset(58f, 0f, 64f, menuHeight), 0f);
            assertEquals(108f, StageChromePolicy.sidebarCenterInset(76f, 0f, 64f, menuHeight), 0f);
        }
        assertEquals(124f, StageChromePolicy.sidebarCenterInset(58f, 40f, 64f, 168f), 0f);
    }

    @Test
    public void heldMenuWaitsForSlopThenMovesFreelyInsteadOfOpeningOrClosing() {
        for (boolean right : new boolean[]{false, true}) {
            for (boolean expanded : new boolean[]{false, true}) {
                assertEquals(StageChromePolicy.SidebarMove.PENDING,
                        StageChromePolicy.classifySidebarMove(expanded, right, true, 3f, -4f, 8f));
                for (float dx : new float[]{-16f, 16f}) {
                    assertEquals(StageChromePolicy.SidebarMove.DRAG,
                            StageChromePolicy.classifySidebarMove(expanded, right, true, dx, 0f, 8f));
                }
                assertEquals(StageChromePolicy.SidebarMove.DRAG,
                        StageChromePolicy.classifySidebarMove(expanded, right, true, 0f, -8f, 8f));
            }
        }
    }

    @Test
    public void oppoRightHandleClearsSmartSidebarWithoutMovingOtherEdges() {
        assertEquals(20, StageChromePolicy.sidebarBarMarginDp("OPPO", true));
        assertEquals(20, StageChromePolicy.sidebarBarMarginDp("oppo", true));
        assertEquals(3, StageChromePolicy.sidebarBarMarginDp("OPPO", false));
        assertEquals(3, StageChromePolicy.sidebarBarMarginDp("Other", true));
        assertEquals(3, StageChromePolicy.sidebarBarMarginDp(null, false));
    }

    @Test
    public void dockingTracksFingerAcrossMidpointRegardlessOfMenuWidth() {
        for (boolean right : new boolean[]{false, true}) {
            assertFalse(StageChromePolicy.sidebarDockRight(499f, 1000f, right));
            assertEquals(right, StageChromePolicy.sidebarDockRight(500f, 1000f, right));
            assertTrue(StageChromePolicy.sidebarDockRight(501f, 1000f, right));
        }
    }

    @Test
    public void sidebarMoveClassifiesPullPushAndDragSymmetrically() {
        float slop = 8f;
        assertEquals(StageChromePolicy.SidebarMove.PENDING,
                StageChromePolicy.classifySidebarMove(false, true, false, -5f, 2f, slop));
        // Right-docked: inward (-x) pulls open when collapsed, outward (+x) pushes close when expanded.
        assertEquals(StageChromePolicy.SidebarMove.PULL_OPEN,
                StageChromePolicy.classifySidebarMove(false, true, false, -10f, 8f, slop));
        assertEquals(StageChromePolicy.SidebarMove.PUSH_CLOSE,
                StageChromePolicy.classifySidebarMove(true, true, false, 10f, -8f, slop));
        // Left-docked mirrors symmetrically.
        assertEquals(StageChromePolicy.SidebarMove.PULL_OPEN,
                StageChromePolicy.classifySidebarMove(false, false, false, 10f, 8f, slop));
        assertEquals(StageChromePolicy.SidebarMove.PUSH_CLOSE,
                StageChromePolicy.classifySidebarMove(true, false, false, -10f, 8f, slop));
        // Steep diagonal or opposite direction falls back to repositioning DRAG.
        assertEquals(StageChromePolicy.SidebarMove.DRAG,
                StageChromePolicy.classifySidebarMove(false, true, false, -6f, 10f, slop));
        assertEquals(StageChromePolicy.SidebarMove.DRAG,
                StageChromePolicy.classifySidebarMove(false, true, false, 10f, 0f, slop));
        assertEquals(StageChromePolicy.SidebarMove.DRAG,
                StageChromePolicy.classifySidebarMove(true, true, false, -10f, 0f, slop));
    }

    @Test
    public void placementMatrixControlsEmbeddedRailCornerFloatingAndHorizontalRails() {
        // Left vertical side rail: AUTO / TOP_LEFT / BOTTOM_LEFT embed in STAGE_BAR; opposite corners & FREE_EDGE float.
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, false,
                        FloatingHubConfig.Placement.AUTO, true));
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, false,
                        FloatingHubConfig.Placement.TOP_LEFT, true));
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, true, false, false, false,
                        FloatingHubConfig.Placement.BOTTOM_LEFT, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, false,
                        FloatingHubConfig.Placement.TOP_RIGHT, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, true, false, false, false,
                        FloatingHubConfig.Placement.BOTTOM_RIGHT, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, false,
                        FloatingHubConfig.Placement.FREE_EDGE, true));

        // Right vertical side rail mirrors symmetrically.
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, true,
                        FloatingHubConfig.Placement.TOP_RIGHT, true));
        assertEquals(StageChromePolicy.GlobalControl.STAGE_BAR,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, true,
                        FloatingHubConfig.Placement.BOTTOM_RIGHT, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, true,
                        FloatingHubConfig.Placement.TOP_LEFT, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, false, true,
                        FloatingHubConfig.Placement.BOTTOM_LEFT, true));

        // Horizontal (top/bottom) rail: AUTO keeps TOP_HANDLE_WITH_HUB; explicit corner or FREE_EDGE shows FLOATING_HUB.
        assertEquals(StageChromePolicy.GlobalControl.TOP_HANDLE_WITH_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, true, false, false,
                        FloatingHubConfig.Placement.AUTO, true));
        for (FloatingHubConfig.Placement explicit : new FloatingHubConfig.Placement[]{
                FloatingHubConfig.Placement.TOP_LEFT, FloatingHubConfig.Placement.BOTTOM_LEFT,
                FloatingHubConfig.Placement.TOP_RIGHT, FloatingHubConfig.Placement.BOTTOM_RIGHT,
                FloatingHubConfig.Placement.FREE_EDGE}) {
            assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                    StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, true, false, false, explicit, true));
            assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                    StageChromePolicy.globalControl(WorkspaceMode.STAGE, true, true, false, false, explicit, true));
        }

        // Hidden rail and non-Stage modes always fall back to FLOATING_HUB (except OneStep/Desktop).
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.STAGE, false, false, true, false,
                        FloatingHubConfig.Placement.BOTTOM_LEFT, true));
        assertEquals(StageChromePolicy.GlobalControl.FLOATING_HUB,
                StageChromePolicy.globalControl(WorkspaceMode.PARALLEL, false, false, false, false,
                        FloatingHubConfig.Placement.BOTTOM_RIGHT, true));
        assertEquals(StageChromePolicy.GlobalControl.ONE_STEP_HEADER,
                StageChromePolicy.globalControl(WorkspaceMode.ONE_STEP, false, false, false, false,
                        FloatingHubConfig.Placement.BOTTOM_RIGHT, true));
        assertEquals(StageChromePolicy.GlobalControl.NONE,
                StageChromePolicy.globalControl(WorkspaceMode.PC_DESKTOP, false, false, false, false,
                        FloatingHubConfig.Placement.BOTTOM_RIGHT, true));

        // Bottom-of-rail flag & effective floating hub coordinates.
        assertFalse(StageChromePolicy.stageBarAtBottom(FloatingHubConfig.Placement.AUTO));
        assertFalse(StageChromePolicy.stageBarAtBottom(FloatingHubConfig.Placement.TOP_LEFT));
        assertFalse(StageChromePolicy.stageBarAtBottom(FloatingHubConfig.Placement.TOP_RIGHT));
        assertFalse(StageChromePolicy.stageBarAtBottom(FloatingHubConfig.Placement.FREE_EDGE));
        assertTrue(StageChromePolicy.stageBarAtBottom(FloatingHubConfig.Placement.BOTTOM_LEFT));
        assertTrue(StageChromePolicy.stageBarAtBottom(FloatingHubConfig.Placement.BOTTOM_RIGHT));

        FloatingHubConfig bottomRight = FloatingHubConfig.DEFAULT.withPlacement(FloatingHubConfig.Placement.BOTTOM_RIGHT);
        assertTrue(bottomRight.effectiveDockedRight());
        assertEquals(FloatingHubConfig.BOTTOM_CORNER_VERTICAL_FRACTION, bottomRight.effectiveVerticalFraction(), 0.0001f);
        FloatingHubConfig topLeft = FloatingHubConfig.DEFAULT.withPosition(true, 0.5f)
                .withPlacement(FloatingHubConfig.Placement.TOP_LEFT);
        assertFalse(topLeft.effectiveDockedRight());
        assertEquals(FloatingHubConfig.TOP_CORNER_VERTICAL_FRACTION, topLeft.effectiveVerticalFraction(), 0.0001f);
        FloatingHubConfig preserved = bottomRight.toggleAction(Action.DOCK).withIdleStyle(IdleStyle.TRANSLUCENT_CAPSULE);
        assertEquals(FloatingHubConfig.Placement.BOTTOM_RIGHT, preserved.placement);
    }

    @Test
    public void bottomDockAvoidanceAdaptsBetweenTabletSideBySideAndPhoneLift() {
        // Tablet landscape: 2400px wide, 360px rail + 16px gap => 376px symmetric margin, 1648px left for Dock >= 560px.
        StageChromePolicy.BottomDockAvoidance tablet = StageChromePolicy.resolveBottomDockAvoidance(
                true, true, false, 2400, 48, 360, 16, 560, 136);
        assertTrue(tablet.sideBySide);
        assertEquals(376, tablet.dockSideMarginPx);
        assertEquals(0, tablet.capsuleBottomOffsetPx);

        // Phone portrait: always lifts capsule above Dock without compressing Dock.
        StageChromePolicy.BottomDockAvoidance phone = StageChromePolicy.resolveBottomDockAvoidance(
                true, true, true, 1080, 48, 192, 16, 560, 198);
        assertFalse(phone.sideBySide);
        assertEquals(48, phone.dockSideMarginPx);
        assertEquals(198, phone.capsuleBottomOffsetPx);

        // Narrow non-phone window (remaining Dock width < min): lifts above Dock.
        StageChromePolicy.BottomDockAvoidance narrow = StageChromePolicy.resolveBottomDockAvoidance(
                true, true, false, 900, 48, 220, 16, 560, 136);
        assertFalse(narrow.sideBySide);
        assertEquals(48, narrow.dockSideMarginPx);
        assertEquals(136, narrow.capsuleBottomOffsetPx);

        // Dock hidden or fullscreen: capsule drops cleanly back to bottom corner.
        StageChromePolicy.BottomDockAvoidance hiddenDock = StageChromePolicy.resolveBottomDockAvoidance(
                true, false, true, 1080, 48, 192, 16, 560, 198);
        assertFalse(hiddenDock.sideBySide);
        assertEquals(48, hiddenDock.dockSideMarginPx);
        assertEquals(0, hiddenDock.capsuleBottomOffsetPx);

        // Top corner or non-bottom placement never disturbs Dock.
        StageChromePolicy.BottomDockAvoidance topCorner = StageChromePolicy.resolveBottomDockAvoidance(
                false, true, false, 2400, 48, 360, 16, 560, 136);
        assertFalse(topCorner.sideBySide);
        assertEquals(48, topCorner.dockSideMarginPx);
        assertEquals(0, topCorner.capsuleBottomOffsetPx);
    }

    @Test
    public void cornerOrEdgeDragClassifierSnapsFourCornersAndMidEdgeFreeFloat() {
        StageChromePolicy.DragSnapTarget tl = StageChromePolicy.classifyCornerOrEdgeDrag(120f, 100f, 1000f, 1000f, false);
        assertEquals(FloatingHubConfig.Placement.TOP_LEFT, tl.placement);
        assertFalse(tl.dockedRight);

        StageChromePolicy.DragSnapTarget bl = StageChromePolicy.classifyCornerOrEdgeDrag(180f, 880f, 1000f, 1000f, true);
        assertEquals(FloatingHubConfig.Placement.BOTTOM_LEFT, bl.placement);
        assertFalse(bl.dockedRight);

        StageChromePolicy.DragSnapTarget tr = StageChromePolicy.classifyCornerOrEdgeDrag(820f, 200f, 1000f, 1000f, false);
        assertEquals(FloatingHubConfig.Placement.TOP_RIGHT, tr.placement);
        assertTrue(tr.dockedRight);

        StageChromePolicy.DragSnapTarget br = StageChromePolicy.classifyCornerOrEdgeDrag(880f, 920f, 1000f, 1000f, false);
        assertEquals(FloatingHubConfig.Placement.BOTTOM_RIGHT, br.placement);
        assertTrue(br.dockedRight);

        StageChromePolicy.DragSnapTarget midRight = StageChromePolicy.classifyCornerOrEdgeDrag(760f, 500f, 1000f, 1000f, false);
        assertEquals(FloatingHubConfig.Placement.FREE_EDGE, midRight.placement);
        assertTrue(midRight.dockedRight);
        assertTrue(midRight.verticalFraction > 0.35f && midRight.verticalFraction < 0.55f);

        StageChromePolicy.DragSnapTarget midLeft = StageChromePolicy.classifyCornerOrEdgeDrag(200f, 500f, 1000f, 1000f, true);
        assertEquals(FloatingHubConfig.Placement.FREE_EDGE, midLeft.placement);
        assertFalse(midLeft.dockedRight);

        // Allocation-free scratch overloads reuse caller instances cleanly across repeated invocations.
        StageChromePolicy.DragSnapTarget snapScratch = new StageChromePolicy.DragSnapTarget();
        assertSame(snapScratch, StageChromePolicy.classifyCornerOrEdgeDrag(880f, 920f, 1000f, 1000f, false, snapScratch));
        assertEquals(FloatingHubConfig.Placement.BOTTOM_RIGHT, snapScratch.placement);
        assertTrue(snapScratch.dockedRight);
        assertSame(snapScratch, StageChromePolicy.classifyCornerOrEdgeDrag(120f, 100f, 1000f, 1000f, true, snapScratch));
        assertEquals(FloatingHubConfig.Placement.TOP_LEFT, snapScratch.placement);
        assertFalse(snapScratch.dockedRight);

        StageChromePolicy.BottomDockAvoidance dockScratch = new StageChromePolicy.BottomDockAvoidance();
        assertSame(dockScratch, StageChromePolicy.resolveBottomDockAvoidance(
                true, true, false, 2400, 48, 360, 16, 560, 136, dockScratch));
        assertTrue(dockScratch.sideBySide);
        assertEquals(376, dockScratch.dockSideMarginPx);
        assertSame(dockScratch, StageChromePolicy.resolveBottomDockAvoidance(
                true, true, true, 1080, 48, 192, 16, 560, 198, dockScratch));
        assertFalse(dockScratch.sideBySide);
        assertEquals(48, dockScratch.dockSideMarginPx);
        assertEquals(198, dockScratch.capsuleBottomOffsetPx);
    }

    @Test
    public void stageLayoutBottomAndDetachedControlSlotsPreservePrimaryCanvasBounds() {
        StageLayout topSlot = new StageLayout(2400, 1600, 2f, false, 5, WorkspaceStyle.DEFAULT);
        topSlot.topControlReservePx = 112;
        StageLayout bottomSlot = new StageLayout(2400, 1600, 2f, false, 5, WorkspaceStyle.DEFAULT);
        bottomSlot.railControlSlot = StageLayout.RAIL_CONTROL_BOTTOM;
        bottomSlot.bottomControlReservePx = 120;
        StageLayout detachedSlot = new StageLayout(2400, 1600, 2f, false, 5, WorkspaceStyle.DEFAULT);
        detachedSlot.railControlSlot = StageLayout.RAIL_CONTROL_NONE;

        // Primary canvas must remain bit-for-bit identical (zero app resize when moving capsule).
        StageLayout.Bounds pTop = topSlot.canvasTarget(0, 0);
        StageLayout.Bounds pBottom = bottomSlot.canvasTarget(0, 0);
        StageLayout.Bounds pDetached = detachedSlot.canvasTarget(0, 0);
        assertEquals(pTop.left, pBottom.left, 0.001f);
        assertEquals(pTop.top, pBottom.top, 0.001f);
        assertEquals(pTop.right, pBottom.right, 0.001f);
        assertEquals(pTop.bottom, pBottom.bottom, 0.001f);
        assertEquals(pTop.left, pDetached.left, 0.001f);
        assertEquals(pTop.bottom, pDetached.bottom, 0.001f);

        // Bottom slot releases top space and reserves bottomControlReservePx.
        assertTrue(bottomSlot.railTop() < topSlot.railTop());
        assertEquals(16f, bottomSlot.railTop(), 0.01f);
        assertEquals(1600f - 120f, bottomSlot.railBottom(), 0.01f);
        assertTrue(bottomSlot.target(1, 0).top >= bottomSlot.railTop());

        // Detached slot releases both top and bottom control reserves.
        assertEquals(16f, detachedSlot.railTop(), 0.01f);
        assertEquals(1600f - 16f, detachedSlot.railBottom(), 0.01f);

        // Live summary strings match active host geometry.
        FloatingHubConfig free = FloatingHubConfig.DEFAULT.withPlacementAndPosition(
                FloatingHubConfig.Placement.FREE_EDGE, true, .5f);
        assertEquals("右侧边缘 · 长按可拖动", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.STAGE, true, false, false, free));
        assertEquals("怀旧服顶栏", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.ONE_STEP, false, false, false, free));
        assertEquals("桌面任务栏", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.PC_DESKTOP, false, false, false, free));
        assertEquals("左侧栏底部空档", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.STAGE, false, false, false,
                FloatingHubConfig.DEFAULT.withPlacement(FloatingHubConfig.Placement.BOTTOM_LEFT)));
        assertEquals("右下角 · 贴边悬浮", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.STAGE, false, false, false,
                FloatingHubConfig.DEFAULT.withPlacement(FloatingHubConfig.Placement.BOTTOM_RIGHT)));
        assertEquals("右侧栏底部空档", StageChromePolicy.livePlacementSummary(
                WorkspaceMode.STAGE, false, false, true,
                FloatingHubConfig.DEFAULT.withPlacement(FloatingHubConfig.Placement.BOTTOM_RIGHT)));
    }

    @Test
    public void stageBarAdaptsHorizontallyOnPhoneLandscapeBeforeStackingVertically() {
        // Use 1px == 1dp for clear exact boundary assertions (38 max, 28 min, 34 normalMin, 5/3 pad, 19/17 icon @ 32).
        // Phone landscape rail (~127dp) with 3 actions stays horizontal at full 38dp button width instead of stacking vertically.
        StageChromePolicy.StageBarLayout phoneLandscape3 = StageChromePolicy.resolveStageBarLayout(
                127, 3, 38, 28, 34, 5, 3, 19, 17, 32);
        assertFalse(phoneLandscape3.vertical);
        assertEquals(38, phoneLandscape3.buttonWidthPx);
        assertEquals(5, phoneLandscape3.stripPadXPx);
        assertEquals(2, phoneLandscape3.stripInsetXDp);
        assertEquals(19, phoneLandscape3.iconSizePx);

        // Tablet portrait default rail (112dp) with 3 actions adapts button width to 34dp horizontally.
        StageChromePolicy.StageBarLayout tabletPortrait3 = StageChromePolicy.resolveStageBarLayout(
                112, 3, 38, 28, 34, 5, 3, 19, 17, 32);
        assertFalse(tabletPortrait3.vertical);
        assertEquals(34, tabletPortrait3.buttonWidthPx);
        assertEquals(5, tabletPortrait3.stripPadXPx);
        assertEquals(19, tabletPortrait3.iconSizePx);

        // Compact phone landscape rail (107dp) with 3 actions uses compact padding and stays horizontal.
        StageChromePolicy.StageBarLayout compactLandscape3 = StageChromePolicy.resolveStageBarLayout(
                107, 3, 38, 28, 34, 5, 3, 19, 17, 32);
        assertFalse(compactLandscape3.vertical);
        assertEquals(33, compactLandscape3.buttonWidthPx);
        assertEquals(3, compactLandscape3.stripPadXPx);
        assertEquals(1, compactLandscape3.stripInsetXDp);
        assertEquals(19, compactLandscape3.iconSizePx);

        // 4 actions on phone landscape rail (127dp) also stay horizontal with compact icon size.
        StageChromePolicy.StageBarLayout phoneLandscape4 = StageChromePolicy.resolveStageBarLayout(
                127, 4, 38, 28, 34, 5, 3, 19, 17, 32);
        assertFalse(phoneLandscape4.vertical);
        assertEquals(30, phoneLandscape4.buttonWidthPx);
        assertEquals(3, phoneLandscape4.stripPadXPx);
        assertEquals(17, phoneLandscape4.iconSizePx);

        // Exact horizontal minimum boundary for 3 actions: 3 * 28 + 3 * 2 = 90dp.
        StageChromePolicy.StageBarLayout minFit3 = StageChromePolicy.resolveStageBarLayout(
                90, 3, 38, 28, 34, 5, 3, 19, 17, 32);
        assertFalse(minFit3.vertical);
        assertEquals(28, minFit3.buttonWidthPx);
        assertEquals(17, minFit3.iconSizePx);

        // Narrower than 90dp (e.g. 89dp or 68dp icon-only rail) falls back to vertical stack.
        StageChromePolicy.StageBarLayout narrow3 = StageChromePolicy.resolveStageBarLayout(
                89, 3, 38, 28, 34, 5, 3, 19, 17, 32);
        assertTrue(narrow3.vertical);
        assertEquals(38, narrow3.buttonWidthPx);
        assertEquals(19, narrow3.iconSizePx);

        // Single action and unmeasured width (0) stay horizontal at full size.
        StageChromePolicy.StageBarLayout single = StageChromePolicy.resolveStageBarLayout(
                60, 1, 38, 28, 34, 5, 3, 19, 17, 32);
        assertFalse(single.vertical);
        assertEquals(38, single.buttonWidthPx);
        assertFalse(StageChromePolicy.resolveStageBarLayout(0, 4, 38, 28, 34, 5, 3, 19, 17, 32).vertical);

        // Zero-allocation helper matches resolveStageBarLayout and horizontal strip never overflows available width
        // across both integer and fractional densities (including single-button narrow rails like 48dp @ 2.5x).
        float[] densities = {1f, 1.5f, 2.5f, 2.625f, 3.5f};
        for (float density : densities) {
            int maxBtn = Math.round(38f * density);
            int minBtn = Math.round(28f * density);
            int normalMinBtn = Math.round(34f * density);
            int normalPad = Math.round(5f * density);
            int compactPad = Math.round(3f * density);
            int iconPx = Math.round(19f * density);
            int compactIconPx = Math.round(17f * density);
            int iconThresholdPx = Math.round(32f * density);

            // Explicit regression check for 48dp single-button rail at fractional density (e.g., 120px @ 2.5x).
            int rail48Px = Math.round(48f * density);
            StageChromePolicy.StageBarLayout single48 = StageChromePolicy.resolveStageBarLayout(
                    rail48Px, 1, maxBtn, minBtn, normalMinBtn, normalPad, compactPad,
                    iconPx, compactIconPx, iconThresholdPx);
            assertFalse(single48.vertical);
            assertTrue("single48 overflow density=" + density,
                    single48.buttonWidthPx + single48.stripPadXPx * 2 <= rail48Px);

            int maxWidth = Math.round(200f * density);
            for (int count = 1; count <= 4; count++) {
                for (int width = 0; width <= maxWidth; width++) {
                    StageChromePolicy.StageBarLayout layout = StageChromePolicy.resolveStageBarLayout(
                            width, count, maxBtn, minBtn, normalMinBtn, normalPad, compactPad,
                            iconPx, compactIconPx, iconThresholdPx);
                    assertEquals("density=" + density + " count=" + count + " width=" + width,
                            layout.vertical,
                            StageChromePolicy.shouldStackStageBarVertically(width, count, minBtn, compactPad));
                    if (!layout.vertical && width > 0) {
                        int totalStripWidth = count * layout.buttonWidthPx + layout.stripPadXPx * 2;
                        assertTrue("overflow density=" + density + " count=" + count + " width=" + width
                                        + " total=" + totalStripWidth,
                                totalStripWidth <= width);
                        int expectedIcon = layout.buttonWidthPx < iconThresholdPx ? compactIconPx : iconPx;
                        assertEquals("icon density=" + density + " count=" + count + " width=" + width,
                                Math.min(expectedIcon, layout.buttonWidthPx), layout.iconSizePx);
                    }
                }
            }
        }
    }
}
