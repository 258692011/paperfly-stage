package cn.paperfly.workbench;

import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceOptions;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class StageSettingsSpecTest {
    @Test
    public void groupsMoreRowsByScreenRegionWithoutDroppingCommands() {
        StageMenuPresentation presentation = new StageMenuPresentation(
                true, false, false, false, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.ALWAYS, true, true, WorkspaceStyle.DEFAULT, false);
        FloatingHubConfig hub = new FloatingHubConfig(
                Arrays.asList(FloatingHubConfig.Action.DOCK, FloatingHubConfig.Action.MENU),
                FloatingHubConfig.IdleStyle.TRANSLUCENT_CAPSULE,
                false, 0.4f);
        WorkspaceOptions opts = new WorkspaceOptions(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), true, true);
        StageSettingsSpec.Summary summary = new StageSettingsSpec.Summary(
                hub, opts, false, ScreenOnMode.ALWAYS, 34, true, false);

        List<StageSettingsSpec.Section> sections = StageSettingsSpec.buildMoreSections(presentation.moreRows(), summary);
        assertEquals(4, sections.size());

        // Section 1: Exposed controls (Control Capsule first, Dock second, plus Customize Menu)
        assertEquals(StageSettingsSpec.SectionKind.EXPOSED_CONTROLS, sections.get(0).kind);
        assertEquals(3, sections.get(0).items.size());
        assertEquals(StageMenuPresentation.Command.FLOATING_HUB_SETTINGS, sections.get(0).items.get(0).command);
        assertEquals(StageMenuPresentation.Command.DOCK_SETTINGS, sections.get(0).items.get(1).command);
        assertEquals(StageMenuPresentation.Command.CUSTOMIZE_MENU, sections.get(0).items.get(2).command);
        StageSettingsSpec.Item dockItem = find(sections, StageMenuPresentation.Command.DOCK_SETTINGS);
        StageSettingsSpec.Item hubItem = find(sections, StageMenuPresentation.Command.FLOATING_HUB_SETTINGS);
        assertEquals("屏幕底部", dockItem.whereTag);
        assertEquals("自动隐藏", dockItem.statusPill);
        assertTrue(dockItem.statusActive);
        assertEquals("侧栏 / 左侧边缘", hubItem.whereTag);
        assertEquals("2 键 · 半透明胶囊", hubItem.statusPill);

        // Section 2: Display & Power
        assertEquals(StageSettingsSpec.SectionKind.DISPLAY_POWER, sections.get(1).kind);
        StageSettingsSpec.Item screenOn = find(sections, StageMenuPresentation.Command.KEEP_SCREEN_ON);
        StageSettingsSpec.Item power = find(sections, StageMenuPresentation.Command.POWER_OVERLAY);
        assertEquals("整块屏幕", screenOn.whereTag);
        assertEquals("始终常亮", screenOn.statusPill);
        assertEquals("屏幕右上角", power.whereTag);
        assertTrue(power.toggle);
        assertTrue(power.checked);

        // Section 3: Interaction
        assertEquals(StageSettingsSpec.SectionKind.INTERACTION, sections.get(2).kind);
        StageSettingsSpec.Item shortcuts = find(sections, StageMenuPresentation.Command.SHORTCUTS);
        assertEquals("多指手势已关", shortcuts.statusPill);
        assertFalse(shortcuts.statusActive);

        // Section 4: Current window (NEW_WINDOW in Stage single-member)
        assertEquals(StageSettingsSpec.SectionKind.CURRENT_WINDOW, sections.get(3).kind);
        assertEquals(1, sections.get(3).items.size());
        assertEquals(StageMenuPresentation.Command.NEW_WINDOW, sections.get(3).items.get(0).command);
    }

    @Test
    public void omitsCurrentWindowSectionWhenNoWindowCommandsApply() {
        StageMenuPresentation empty = new StageMenuPresentation(false, false, false, false);
        List<StageSettingsSpec.Section> sections = StageSettingsSpec.buildMoreSections(empty.moreRows(), null);
        assertEquals(3, sections.size());
        for (StageSettingsSpec.Section section : sections) {
            assertNotEquals(StageSettingsSpec.SectionKind.CURRENT_WINDOW, section.kind);
        }
    }

    @Test
    public void dockAndHubSummariesReflectDisabledAndFloatingStates() {
        assertEquals("已关闭", StageSettingsSpec.dockSummary(
                new WorkspaceOptions(Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), false, false), false));
        assertEquals("常驻显示", StageSettingsSpec.dockSummary(
                new WorkspaceOptions(Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), true, false), false));
        assertEquals("浮钮呼出", StageSettingsSpec.dockSummary(
                new WorkspaceOptions(Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), false, false), true));
        assertEquals("浮钮呼出 · 1 固定", StageSettingsSpec.dockSummary(
                WorkspaceOptions.DEFAULT.pin("com.a/.Main", true), true));
        assertEquals("3 键 · 贴边细条", StageSettingsSpec.floatingHubSummary(FloatingHubConfig.DEFAULT));
        assertEquals("侧栏 / 左侧边缘", StageSettingsSpec.floatingHubWhereTag(FloatingHubConfig.DEFAULT));
        FloatingHubConfig bottomRight = FloatingHubConfig.DEFAULT.withPlacement(FloatingHubConfig.Placement.BOTTOM_RIGHT);
        assertEquals("屏幕右下角", StageSettingsSpec.floatingHubWhereTag(bottomRight));
        assertEquals("3 键 · 右下角", StageSettingsSpec.floatingHubSummary(bottomRight));
        FloatingHubConfig freeRight = FloatingHubConfig.DEFAULT.withPlacementAndPosition(
                FloatingHubConfig.Placement.FREE_EDGE, true, 0.5f);
        assertEquals("右侧自由贴边", StageSettingsSpec.floatingHubWhereTag(freeRight));
        assertEquals("3 键 · 自由贴边", StageSettingsSpec.floatingHubSummary(freeRight));
        assertEquals("多指手势已开", StageSettingsSpec.gesturesSummary(true));
        assertEquals("多指手势已关", StageSettingsSpec.gesturesSummary(false));
        assertTrue(StageSettingsSpec.buildMoreSections(Collections.emptyList(), null).isEmpty());
    }

    @Test
    public void preservesDisabledToggleStateForLegacyRailActivityInMorePanel() {
        MenuSlots custom = MenuSlots.DEFAULT.withStageHero(1, MenuSlotAction.WORKSPACE_FULLSCREEN);
        StageMenuPresentation legacy = new StageMenuPresentation(
                true, false, false, true, PlatformCapabilities.ANDROID_10, true, WorkspaceMode.STAGE, false,
                ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, custom, true);
        List<StageSettingsSpec.Section> sections = StageSettingsSpec.buildMoreSections(legacy.moreRows(), null);
        StageSettingsSpec.Item rail = find(sections, StageMenuPresentation.Command.RAIL_ACTIVITY);
        assertTrue(rail.toggle);
        assertTrue(rail.checked);
        assertFalse(rail.enabled);
        assertEquals("常开", rail.statusPill);
    }

    private static StageSettingsSpec.Item find(List<StageSettingsSpec.Section> sections,
                                               StageMenuPresentation.Command command) {
        for (StageSettingsSpec.Section section : sections) {
            for (StageSettingsSpec.Item item : section.items) {
                if (item.command == command) return item;
            }
        }
        throw new AssertionError("Missing command: " + command);
    }
}
