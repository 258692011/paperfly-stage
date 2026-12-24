package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class StageMenuPresentationTest {
    @Test public void notificationSettingsRequireAnActivityIntentCheckAndStayInMore() {
        for (int sdk : new int[]{29, 30, 31, 36}) {
            for (WorkspaceMode mode : WorkspaceMode.values()) {
                StageMenuPresentation menu = new StageMenuPresentation(true, false, false, false, sdk,
                        mode == WorkspaceMode.STAGE, mode, false, ScreenOnMode.PRIMARY, false, true,
                        WorkspaceStyle.DEFAULT, false);
                assertEquals(sdk >= 31, commands(menu.moreRows()).contains(StageMenuPresentation.Command.NOTIFICATION_ROUTING));
                assertFalse(commands(menu.quickActionRows()).contains(StageMenuPresentation.Command.NOTIFICATION_ROUTING));
            }
        }
    }

    @Test public void stageHeroCardsShowOpenOnPhysicalAndRailActivityWithExplicitStatus() {
        StageMenuPresentation paused = new StageMenuPresentation(true, false, false, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.OPEN_ON_PHYSICAL,
                StageMenuPresentation.Command.RAIL_ACTIVITY), commands(paused.heroRows()));

        StageMenuPresentation.Row physical = row(paused, StageMenuPresentation.Command.OPEN_ON_PHYSICAL);
        assertEquals("切回原屏", physical.label);
        assertNull(physical.badge);
        assertEquals("当前应用移至物理主屏", physical.subtitle);
        assertFalse(physical.toggle);
        assertTrue(physical.enabled);
        assertFalse(physical.accentBackground());

        StageMenuPresentation.Row railOff = row(paused, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("侧栏活跃", railOff.label);
        assertEquals("省电", railOff.badge);
        assertEquals("已省电暂停 · 点此实时动", railOff.subtitle);
        assertTrue(railOff.warmHint);
        assertEquals(StageMenuPresentation.Row.WARN_BORDER, railOff.borderColor());

        StageMenuPresentation active = new StageMenuPresentation(true, false, true, true);
        StageMenuPresentation.Row railOn = row(active, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("侧栏活跃", railOn.label);
        assertEquals("实时", railOn.badge);
        assertEquals("实时运行中 · 耗电略增", railOn.subtitle);
        assertFalse(railOn.warmHint);
        assertTrue(railOn.accentBackground());
        assertEquals(WorkbenchUi.ACCENT, railOn.backgroundColor());
        assertEquals(WorkbenchUi.ON_ACCENT, railOn.labelColor());
    }

    @Test public void nonEditableRailActivityOnLegacyApiStaysVisibleAndDisabled() {
        StageMenuPresentation legacy = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertFalse(commands(legacy.heroRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        StageMenuPresentation parallel = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, false, WorkspaceMode.PARALLEL, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertFalse(commands(parallel.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        StageMenuPresentation.Row rail = row(legacy, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertEquals("侧栏活跃", rail.label);
        assertEquals("常开", rail.badge);
        assertEquals("当前系统保持实时运行", rail.subtitle);
        assertTrue(rail.checked);
        assertFalse(rail.enabled);
        assertFalse(rail.accentBackground());
    }

    @Test public void openOnPhysicalAndFullscreenAspectRespectHasAppState() {
        StageMenuPresentation empty = new StageMenuPresentation(false, false, false, true);
        assertFalse(row(empty, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).enabled);
        assertEquals("打开应用后可切回原屏", row(empty, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).subtitle);
        assertFalse(empty.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
        assertTrue(empty.aspectOptionEnabled(StageMenuPresentation.AspectOption.AUTO));

        StageMenuPresentation emptyFullscreen = new StageMenuPresentation(false, false, true, true);
        assertTrue(emptyFullscreen.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
        assertEquals(StageMenuPresentation.AspectOption.FULLSCREEN, emptyFullscreen.aspectOption());

        StageMenuPresentation withApp = new StageMenuPresentation(true, false, false, true);
        assertTrue(row(withApp, StageMenuPresentation.Command.OPEN_ON_PHYSICAL).enabled);
        assertTrue(withApp.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
    }

    @Test public void nonRailModesHideRailActivityCardAndStageDirectControls() {
        for (WorkspaceMode mode : Arrays.asList(
                WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceMode.OPEN_CANVAS,
                WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.PC_DESKTOP)) {
            StageMenuPresentation presentation = new StageMenuPresentation(
                    true, false, false, true, PlatformCapabilities.ANDROID_11, false, mode, true,
                    ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
            assertEquals(mode == WorkspaceMode.PARALLEL
                    ? Arrays.asList(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN, StageMenuPresentation.Command.PIN_PARALLEL_MENUS)
                    : Collections.singletonList(StageMenuPresentation.Command.WORKSPACE_FULLSCREEN),
                    commands(presentation.heroRows()));
            assertEquals("沉浸全屏", row(presentation, StageMenuPresentation.Command.WORKSPACE_FULLSCREEN).label);
            assertFalse(presentation.showsStageDirectControls());
            assertEquals("背景与输入法", row(presentation, StageMenuPresentation.Command.APPEARANCE).label);
        }
    }

    @Test public void tileMenuToggleReflectsItsPreferenceEvenInFullscreen() {
        for (boolean pinned : new boolean[]{true, false}) {
            StageMenuPresentation menu = new StageMenuPresentation(
                    true, false, true, true, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.PARALLEL, true,
                    ScreenOnMode.PRIMARY, false, pinned, WorkspaceStyle.DEFAULT, true);
            StageMenuPresentation.Row row = row(menu, StageMenuPresentation.Command.PIN_PARALLEL_MENUS);
            assertEquals(pinned, row.checked);
            assertTrue(row.enabled);
            assertEquals("三点常驻", row.label);
        }
    }

    @Test public void boardSettingsAreAvailableWithAllAppsSleeping() {
        StageMenuPresentation board = new StageMenuPresentation(
                false, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.SPATIAL_CANVAS, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.SPATIAL_SETTINGS,
                StageMenuPresentation.Command.REVEAL_DOCK),
                commands(board.modeActionRows()));
    }

    @Test public void desktopOffersWindowArrangementWithoutCardEditingOrAnAppFullscreenCommand() {
        StageMenuPresentation desktop = new StageMenuPresentation(
                true, true, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.PC_DESKTOP, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals("PC 多窗口", desktop.modeRow().label);
        assertEquals(Arrays.asList(StageMenuPresentation.Command.DESKTOP_SETTINGS,
                StageMenuPresentation.Command.FOCUS_WORKBENCH), commands(desktop.modeActionRows()));
        assertEquals("排列窗口", desktop.modeActionRows().get(0).label);
        assertFalse(commands(desktop.quickActionRows()).contains(StageMenuPresentation.Command.LAYOUT));
        assertFalse(commands(desktop.quickActionRows()).contains(StageMenuPresentation.Command.SPLIT_CARD));
    }

    @Test public void oneStepModeKeepsRailActivityCardWithoutStageRailDirectControls() {
        StageMenuPresentation oneStep = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.ONE_STEP, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.RAIL_ACTIVITY), commands(oneStep.heroRows()));
        assertFalse(oneStep.showsStageDirectControls());
    }

    @Test public void railPositionOptionsIncludeTopAndBottomOnBothPhonePortraitAndTablets() {
        List<StageMenuPresentation.RailPosition> expected = Arrays.asList(
                StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.BOTTOM,
                StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.RIGHT,
                StageMenuPresentation.RailPosition.HIDDEN);
        assertEquals(expected, StageMenuPresentation.RailPosition.options());

        // Default style has topRail=false, topRailInPhonePortrait=true:
        // phone portrait defaults to TOP; tablets and landscape default to LEFT.
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(WorkspaceStyle.DEFAULT, true));
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(WorkspaceStyle.DEFAULT, false));
    }

    @Test public void applyingRailPositionInPhonePortraitAndTabletPreservesUnrelatedPreferences() {
        WorkspaceStyle initial = WorkspaceStyle.DEFAULT;
        WorkspaceStyle phoneLeft = StageMenuPresentation.RailPosition.apply(
                initial, StageMenuPresentation.RailPosition.LEFT, true);
        assertFalse(phoneLeft.railHidden);
        assertFalse(phoneLeft.topRailInPhonePortrait);
        assertFalse(phoneLeft.topRail);
        assertFalse(phoneLeft.railRight);
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(phoneLeft, true));

        WorkspaceStyle phoneTop = StageMenuPresentation.RailPosition.apply(
                phoneLeft, StageMenuPresentation.RailPosition.TOP, true);
        assertFalse(phoneTop.railHidden);
        assertTrue(phoneTop.topRailInPhonePortrait);
        assertFalse(phoneTop.topRail);

        // Tablet / landscape (phonePortrait=false): tapping TOP enables topRail without breaking portrait preference.
        WorkspaceStyle tabletTop = StageMenuPresentation.RailPosition.apply(
                initial, StageMenuPresentation.RailPosition.TOP, false);
        assertFalse(tabletTop.railHidden);
        assertTrue(tabletTop.topRail);
        assertTrue(tabletTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(tabletTop, false));

        // Tablet / landscape: tapping RIGHT clears topRail while keeping phone portrait preference intact.
        WorkspaceStyle tabletRight = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.RIGHT, false);
        assertFalse(tabletRight.railHidden);
        assertFalse(tabletRight.topRail);
        assertTrue(tabletRight.railRight);
        assertTrue(tabletRight.topRailInPhonePortrait);

        // Phone portrait switching to LEFT clears only phone portrait topRail without clobbering landscape/tablet topRail.
        WorkspaceStyle phoneLeftWithLandscapeTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.LEFT, true);
        assertFalse(phoneLeftWithLandscapeTop.railHidden);
        assertFalse(phoneLeftWithLandscapeTop.topRailInPhonePortrait);
        assertTrue(phoneLeftWithLandscapeTop.topRail);
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, true));
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, false));

        // Hiding preserves topRail, side, and portrait preferences.
        WorkspaceStyle hiddenFromTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.HIDDEN, false);
        assertTrue(hiddenFromTop.railHidden);
        assertTrue(hiddenFromTop.topRail);
        assertTrue(hiddenFromTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.HIDDEN,
                StageMenuPresentation.RailPosition.resolve(hiddenFromTop, false));
    }

    @Test public void hiddenRailDisablesCardStyleAndFullscreenIntegratesIntoAspectOptions() {
        assertEquals(Arrays.asList(
                StageMenuPresentation.AspectOption.AUTO,
                StageMenuPresentation.AspectOption.FULLSCREEN,
                StageMenuPresentation.AspectOption.RATIO_16_9,
                StageMenuPresentation.AspectOption.RATIO_16_10,
                StageMenuPresentation.AspectOption.RATIO_4_3,
                StageMenuPresentation.AspectOption.RATIO_1_1),
                Arrays.asList(StageMenuPresentation.AspectOption.values()));

        WorkspaceStyle hiddenStyle = WorkspaceStyle.DEFAULT.withRailHidden(true).withAspectRatio(16f / 9f);
        StageMenuPresentation hiddenNormal = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, hiddenStyle, true);
        assertFalse(hiddenNormal.cardStyleEnabled());
        assertTrue(hiddenNormal.aspectRatioEnabled());
        assertEquals(StageMenuPresentation.AspectOption.RATIO_16_9, hiddenNormal.aspectOption());
        assertEquals("16:9 居中", hiddenNormal.aspectRatioSummary());

        StageMenuPresentation full = new StageMenuPresentation(
                true, false, true, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, hiddenStyle, true);
        assertTrue(full.aspectRatioEnabled());
        assertEquals(StageMenuPresentation.AspectOption.FULLSCREEN, full.aspectOption());
        assertEquals("全屏铺满 · 隐藏 Dock", full.aspectRatioSummary());
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.AUTO));
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.RATIO_16_9));
        assertTrue(full.aspectOptionEnabled(StageMenuPresentation.AspectOption.FULLSCREEN));
    }

    @Test public void stageQuickActionsAndMorePanelSeparateHighAndLowFrequencyCommands() {
        StageMenuPresentation single = new StageMenuPresentation(true, false, false, false);
        assertTrue(single.showsBackButton());
        assertEquals("台前调度", single.modeRow().label);
        assertEquals("切换模式", single.modeRow().badge);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.SPLIT_CARD,
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.APPEARANCE,
                StageMenuPresentation.Command.MORE_SETTINGS), commands(single.quickActionRows()));
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.CUSTOMIZE_MENU,
                StageMenuPresentation.Command.NEW_WINDOW,
                StageMenuPresentation.Command.DOCK_SETTINGS,
                StageMenuPresentation.Command.FLOATING_HUB_SETTINGS,
                StageMenuPresentation.Command.KEEP_SCREEN_ON,
                StageMenuPresentation.Command.POWER_OVERLAY,
                StageMenuPresentation.Command.SHORTCUTS,
                StageMenuPresentation.Command.EXTERNAL_DISPLAY), commands(single.moreRows()));

        StageMenuPresentation multi = new StageMenuPresentation(true, true, false, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.LAYOUT,
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.APPEARANCE,
                StageMenuPresentation.Command.MORE_SETTINGS), commands(multi.quickActionRows()));
        assertEquals("分屏与布局", row(multi, StageMenuPresentation.Command.LAYOUT).label);
        assertFalse(commands(multi.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertFalse(commands(multi.moreRows()).contains(StageMenuPresentation.Command.NEW_WINDOW));

        StageMenuPresentation empty = new StageMenuPresentation(false, false, false, false);
        assertFalse(empty.showsBackButton());
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.APP_COMBINATIONS,
                StageMenuPresentation.Command.APPEARANCE,
                StageMenuPresentation.Command.MORE_SETTINGS), commands(empty.quickActionRows()));
        assertFalse(commands(empty.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
    }

    @Test public void modeActionRowsMatchParallelHyperAndOpenCanvasAndKeepOpenOnPhysicalInMore() {
        StageMenuPresentation parallelTwo = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.PARALLEL, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.PARALLEL_PAIR_AXIS,
                StageMenuPresentation.Command.REPLACE_TILE,
                StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.REVEAL_DOCK), commands(parallelTwo.modeActionRows()));
        assertTrue(commands(parallelTwo.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));

        StageMenuPresentation parallelThree = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.PARALLEL, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.REPLACE_TILE,
                StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.REVEAL_DOCK), commands(parallelThree.modeActionRows()));

        StageMenuPresentation hyper = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.WORKBENCH_WINDOWS, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.HYPER_ARRANGE,
                StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.REVEAL_DOCK), commands(hyper.modeActionRows()));
        assertTrue(commands(hyper.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));

        StageMenuPresentation canvasMulti = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, false, WorkspaceMode.OPEN_CANVAS, true,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.OPEN_CANVAS_OVERVIEW,
                StageMenuPresentation.Command.OPEN_CANVAS_LAYOUT,
                StageMenuPresentation.Command.REPLACE_TILE,
                StageMenuPresentation.Command.FOCUS_WORKBENCH,
                StageMenuPresentation.Command.REVEAL_DOCK), commands(canvasMulti.modeActionRows()));
        assertTrue(commands(canvasMulti.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
    }

    @Test public void moreRowsReflectScreenOnChoiceAndPowerOverlayToggle() {
        StageMenuPresentation enabled = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.ALWAYS, true, true, WorkspaceStyle.DEFAULT, false);
        StageMenuPresentation.Row screenOn = row(enabled, StageMenuPresentation.Command.KEEP_SCREEN_ON);
        StageMenuPresentation.Row overlay = row(enabled, StageMenuPresentation.Command.POWER_OVERLAY);
        assertFalse(screenOn.toggle);
        assertEquals("息屏策略", screenOn.label);
        assertEquals("始终常亮", screenOn.subtitle);
        assertEquals("按系统超时息屏", row(new StageMenuPresentation(true, false, false, false),
                StageMenuPresentation.Command.KEEP_SCREEN_ON).subtitle);
        assertEquals("按系统超时息屏", StageMenuPresentation.screenOnLabel(ScreenOnMode.VISIBLE, 32));
        assertEquals("跟随主应用", StageMenuPresentation.screenOnLabel(ScreenOnMode.PRIMARY, 33));
        assertEquals("跟随所有可见应用", StageMenuPresentation.screenOnLabel(ScreenOnMode.VISIBLE, 36));
        assertTrue(overlay.toggle);
        assertTrue(overlay.checked);
    }

    @Test public void checkedButDisabledStateCardDoesNotUseAccent() {
        StageMenuPresentation.Row row = new StageMenuPresentation.Row(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN, "工作台全屏", "已开", "已铺满", true, true, false, false);
        assertFalse(row.accentBackground());
        assertEquals(WorkbenchUi.TILE, row.backgroundColor());
        assertEquals(WorkbenchUi.LINE, row.borderColor());
        assertEquals(WorkbenchUi.ACCENT, row.iconColor());
        assertEquals(WorkbenchUi.INK, row.labelColor());
    }

    @Test public void memorySummaryFormatsAvailableAndTotalSystemMemory() {
        assertEquals("正在采样", StageMenuPresentation.memorySummary(-1, -1, false));
        assertEquals("暂不可用", StageMenuPresentation.memorySummary(-1, -1, true));
        assertEquals("暂不可用", StageMenuPresentation.memorySummary(512 * 1024, 0, true));
        assertEquals("6.4 / 15.2 GB", StageMenuPresentation.memorySummary(
                Math.round(6.4 * 1024 * 1024), Math.round(15.2 * 1024 * 1024), false));
        assertEquals("680 MB / 15.2 GB", StageMenuPresentation.memorySummary(
                680 * 1024, Math.round(15.2 * 1024 * 1024), true));
        assertEquals("512 / 960 MB", StageMenuPresentation.memorySummary(512 * 1024, 960 * 1024, true));
        assertEquals("12.0 / 12.0 GB", StageMenuPresentation.memorySummary(14L * 1024 * 1024, 12L * 1024 * 1024, true));
    }

    private static StageMenuPresentation.Row row(StageMenuPresentation presentation, StageMenuPresentation.Command command) {
        if (presentation.modeRow().command == command) return presentation.modeRow();
        for (StageMenuPresentation.Row row : presentation.heroRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.modeActionRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.quickActionRows()) if (row.command == command) return row;
        for (StageMenuPresentation.Row row : presentation.moreRows()) if (row.command == command) return row;
        throw new AssertionError("Missing " + command);
    }

    private static List<StageMenuPresentation.Command> commands(List<StageMenuPresentation.Row> rows) {
        List<StageMenuPresentation.Command> result = new ArrayList<>();
        for (StageMenuPresentation.Row row : rows) result.add(row.command);
        return result;
    }

    @Test public void bottomPositionSurvivesStyleEditsAndKeepsPhonePreferenceIndependent() {
        WorkspaceStyle tablet = StageMenuPresentation.RailPosition.apply(WorkspaceStyle.DEFAULT,
                StageMenuPresentation.RailPosition.BOTTOM, false);
        assertEquals(StageMenuPresentation.RailPosition.TOP, StageMenuPresentation.RailPosition.resolve(tablet, true));
        WorkspaceStyle edited = tablet.withCardMode(2).withAspectRatio(1).withRailHidden(true);
        assertEquals(StageMenuPresentation.RailPosition.HIDDEN, StageMenuPresentation.RailPosition.resolve(edited, false));
        WorkspaceStyle both = StageMenuPresentation.RailPosition.apply(edited, StageMenuPresentation.RailPosition.BOTTOM, true);
        assertEquals(StageMenuPresentation.RailPosition.BOTTOM, StageMenuPresentation.RailPosition.resolve(both, false));
        WorkspaceStyle right = StageMenuPresentation.RailPosition.apply(both, StageMenuPresentation.RailPosition.RIGHT, false);
        assertEquals(StageMenuPresentation.RailPosition.RIGHT, StageMenuPresentation.RailPosition.resolve(right, false));
        assertEquals(StageMenuPresentation.RailPosition.BOTTOM, StageMenuPresentation.RailPosition.resolve(right, true));
    }

    @Test public void customHeroSlotsAndRailTiltSyncWithMorePanelFallback() {
        MenuSlots customSlots = MenuSlots.DEFAULT
                .withStageHero(0, MenuSlotAction.WORKSPACE_FULLSCREEN)
                .withStageHero(1, MenuSlotAction.DOCK_VISIBLE);
        WorkspaceStyle flatCustom = WorkspaceStyle.DEFAULT
                .withCardMode(WorkspaceStyle.CARDS_CUSTOM)
                .withFlatRail(true);
        StageMenuPresentation stage = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, flatCustom, false, customSlots, true);
        assertEquals(Arrays.asList(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN,
                StageMenuPresentation.Command.DOCK_VISIBLE), commands(stage.heroRows()));
        assertEquals(StageMenuPresentation.CardStyleOption.CUSTOM, stage.cardStyle());
        assertEquals(StageMenuPresentation.RailTiltOption.FLAT, stage.railTilt());
        assertTrue(stage.railTiltEnabled());
        assertTrue(commands(stage.moreRows()).contains(StageMenuPresentation.Command.OPEN_ON_PHYSICAL));
        assertTrue(commands(stage.moreRows()).contains(StageMenuPresentation.Command.RAIL_ACTIVITY));
        assertTrue(commands(stage.moreRows()).contains(StageMenuPresentation.Command.EXTERNAL_DISPLAY));

        StageMenuPresentation iconOnly = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT.withCardMode(WorkspaceStyle.CARDS_ICONS), false,
                MenuSlots.DEFAULT, true);
        assertFalse(iconOnly.railTiltEnabled());
    }
}
