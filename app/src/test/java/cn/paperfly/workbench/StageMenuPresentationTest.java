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
import static cn.paperfly.workbench.StageMenuPresentation.Command.*;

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

    private static StageMenuPresentation menu(WorkspaceMode mode, MenuSlots slots) {
        return new StageMenuPresentation(true, false, false, true, 36, true, mode, false,
                ScreenOnMode.PRIMARY, true, true, WorkspaceStyle.DEFAULT, false, slots, true);
    }

    @Test public void everyModeHasTwoWorkspaceCardsAndTheSameFourTools() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            var menu = menu(mode, MenuSlots.DEFAULT);
            assertEquals(WorkspaceModeSpec.of(mode).label, menu.modeRow().label);
            var expected = switch (mode) {
                case STAGE -> List.of(RAIL_ACTIVITY, DOCK_VISIBLE);
                case ONE_STEP -> List.of(RAIL_ACTIVITY, WORKSPACE_FULLSCREEN);
                case PC_DESKTOP -> List.of(DESKTOP_TILE, DESKTOP_CASCADE);
                default -> List.of(WORKSPACE_FULLSCREEN, DOCK_VISIBLE);
            };
            assertEquals(expected, commands(menu.heroRows()));
            assertEquals(List.of(APP_COMBINATIONS, SCENE_PRESETS, TRANSFER_SHELF, MORE_SETTINGS),
                    commands(menu.quickActionRows()));
            assertEquals(mode == WorkspaceMode.STAGE, menu.showsStageDirectControls());
            assertEquals(mode == WorkspaceMode.STAGE || mode == WorkspaceMode.ONE_STEP,
                    commands(menu.moreRows()).contains(SPLIT_CARD));
        }
    }

    @Test public void legacySlotsCannotReintroduceAnyWindowActionsOrHideSettings() {
        for (WorkspaceMode mode : List.of(WorkspaceMode.STAGE, WorkspaceMode.PARALLEL)) {
            var defaults = menu(mode, MenuSlots.DEFAULT);
            for (MenuSlotAction choice : MenuSlotAction.values()) {
                boolean parallel = mode == WorkspaceMode.PARALLEL;
                if (!(parallel ? choice.isValidForParallelHero() : choice.isValidForStageHero())) continue;
                for (int slot = 0; slot < 2; slot++) {
                    MenuSlots value = parallel ? MenuSlots.DEFAULT.withParallelHero(slot, choice)
                            : MenuSlots.DEFAULT.withStageHero(slot, choice);
                    var menu = menu(mode, value);
                    var cards = commands(menu.heroRows());
                    assertEquals(2, new java.util.HashSet<>(cards).size());
                    assertTrue(Collections.disjoint(cards, List.of(SPLIT_CARD, OPEN_ON_PHYSICAL, NEW_WINDOW,
                            LAYOUT, STAGE_ENLARGE, SLICE_WINDOW, REPLACE_TILE, PIN_PARALLEL_MENUS)));
                    assertTrue(Collections.disjoint(cards, commands(menu.quickActionRows())));
                    assertEquals(commands(defaults.moreRows()), commands(menu.moreRows()));
                    assertEquals(MenuSlots.DEFAULT.phoneSideAction, value.phoneSideAction);
                }
            }
        }
    }

    @Test public void presetsFollowActualWindowCountsAndAllowEmptyGridSlots() {
        var seen = new java.util.HashSet<ParallelLayout.Preset>();
        for (int n = 2; n <= 4; n++) {
            var group = ParallelLayout.Preset.forCount(n);
            assertEquals(n == 2 ? 2 : 5, group.size());
            for (var preset : group) {
                assertTrue(seen.add(preset));
                assertEquals(n, preset.tileCount);
                assertTrue(StageMenuPresentation.selectable(preset, n));
                assertFalse(StageMenuPresentation.selectable(preset, 1));
                assertEquals(preset == ParallelLayout.Preset.FOUR_GRID, StageMenuPresentation.selectable(preset, n - 1));
            }
        }
        assertEquals(ParallelLayout.Preset.values().length, seen.size());
    }

    @Test public void floatingDockRemainsActionableInFullscreenAndStageEnlargement() {
        for (WorkspaceMode mode : List.of(WorkspaceMode.STAGE, WorkspaceMode.PARALLEL,
                WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceMode.OPEN_CANVAS, WorkspaceMode.SPATIAL_CANVAS)) {
            for (boolean visible : List.of(false, true)) {
                for (boolean enlarged : List.of(false, true)) {
                    if (enlarged && mode != WorkspaceMode.STAGE) continue;
                    var menu = new StageMenuPresentation(true, false, !enlarged, true, 36, true,
                            mode, false, ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT,
                            false, MenuSlots.DEFAULT, visible, enlarged);
                    var dock = menu.heroRows().get(1);
                    assertEquals(DOCK_VISIBLE, dock.command);
                    assertTrue(dock.enabled);
                    assertEquals(visible, dock.checked);
                }
            }
        }
    }

    @Test public void emptyStageWithHiddenFloatingDockCanRevealItEvenOnLegacyAndroid() {
        var menu = new StageMenuPresentation(false, false, true, true, 29, true,
                WorkspaceMode.STAGE, false, ScreenOnMode.ALWAYS, false, true, WorkspaceStyle.DEFAULT, false,
                MenuSlots.DEFAULT, false);
        assertFalse(menu.heroRows().get(0).enabled);
        assertTrue(menu.heroRows().get(1).enabled);
        assertFalse(menu.heroRows().get(1).checked);
        assertFalse(menu.showsBackButton());
        assertTrue(menu.moreRows().stream().anyMatch(r -> r.command == WORKSPACE_FULLSCREEN && r.enabled));
    }

    @Test public void railPositionOptionsIncludeTopAndBottomOnBothPhonePortraitAndTablets() {
        List<StageMenuPresentation.RailPosition> expected = Arrays.asList(
                StageMenuPresentation.RailPosition.LEFT, StageMenuPresentation.RailPosition.RIGHT,
                StageMenuPresentation.RailPosition.TOP, StageMenuPresentation.RailPosition.BOTTOM);
        assertEquals(expected, StageMenuPresentation.RailPosition.options());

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

        WorkspaceStyle tabletTop = StageMenuPresentation.RailPosition.apply(
                initial, StageMenuPresentation.RailPosition.TOP, false);
        assertFalse(tabletTop.railHidden);
        assertTrue(tabletTop.topRail);
        assertTrue(tabletTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(tabletTop, false));

        WorkspaceStyle tabletRight = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.RIGHT, false);
        assertFalse(tabletRight.railHidden);
        assertFalse(tabletRight.topRail);
        assertTrue(tabletRight.railRight);
        assertTrue(tabletRight.topRailInPhonePortrait);

        WorkspaceStyle phoneLeftWithLandscapeTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.LEFT, true);
        assertFalse(phoneLeftWithLandscapeTop.railHidden);
        assertFalse(phoneLeftWithLandscapeTop.topRailInPhonePortrait);
        assertTrue(phoneLeftWithLandscapeTop.topRail);
        assertEquals(StageMenuPresentation.RailPosition.LEFT,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, true));
        assertEquals(StageMenuPresentation.RailPosition.TOP,
                StageMenuPresentation.RailPosition.resolve(phoneLeftWithLandscapeTop, false));

        WorkspaceStyle hiddenFromTop = StageMenuPresentation.RailPosition.apply(
                tabletTop, StageMenuPresentation.RailPosition.HIDDEN, false);
        assertTrue(hiddenFromTop.railHidden);
        assertTrue(hiddenFromTop.topRail);
        assertTrue(hiddenFromTop.topRailInPhonePortrait);
        assertEquals(StageMenuPresentation.RailPosition.HIDDEN,
                StageMenuPresentation.RailPosition.resolve(hiddenFromTop, false));
    }

    @Test public void responsiveViewportRulesAdaptShortLandscapeAndTallTablets() {
        // Short wide phone landscape uses two-column layout.
        assertTrue(StageMenuPresentation.useTwoColumnLayout(760, 340));
        assertTrue(StageMenuPresentation.useCompactSpacing(340, true, false));

        // Portrait phones and tablets auto-expand Rail direct controls in single-column layout.
        assertFalse(StageMenuPresentation.useTwoColumnLayout(360, 620));
        assertTrue(StageMenuPresentation.useCompactSpacing(818, false, true));
        assertFalse(StageMenuPresentation.useCompactSpacing(818, false, false));
        assertFalse(StageMenuPresentation.useCompactSpacing(960, false, true));

        // Tall tablet portrait also auto-expands the rail drawer.
        assertFalse(StageMenuPresentation.useTwoColumnLayout(720, 960));

        // Tablet landscape (>= 520dp tall) stays single-column (460dp bounded dialog).
        assertFalse(StageMenuPresentation.useTwoColumnLayout(1024, 640));
    }

    @Test public void checkedButDisabledStateCardDoesNotUseAccent() {
        StageMenuPresentation.Row row = new StageMenuPresentation.Row(
                StageMenuPresentation.Command.WORKSPACE_FULLSCREEN, "工作台全屏", "已开", "已铺满", true, true, false, false);
        assertFalse(row.activeBackground());
        assertEquals(WorkbenchUi.TILE, row.backgroundColor());
        assertEquals(WorkbenchUi.LINE, row.borderColor());
        assertEquals(WorkbenchUi.INK, row.iconColor());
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

    private static List<StageMenuPresentation.Command> commands(List<StageMenuPresentation.Row> rows) {
        List<StageMenuPresentation.Command> result = new ArrayList<>();
        for (StageMenuPresentation.Row row : rows) result.add(row.command);
        return result;
    }
}
