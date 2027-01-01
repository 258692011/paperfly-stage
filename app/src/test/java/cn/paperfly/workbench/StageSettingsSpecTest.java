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

        assertEquals(List.of("窗口与多窗", "显示", "交互", "系统"),
                sections.stream().map(section -> section.kind.title).toList());
        assertEquals(List.of("背景与壁纸", "分屏卡片", "应用栏末尾加号", "预览角标", "底部 Dock 栏",
                "贴边把手与胶囊", "主菜单快捷键"), titles(sections.get(0)));
        assertEquals(List.of("外接显示器", "工作台全屏", "应用栏活跃", "息屏策略", "功耗浮标"), titles(sections.get(1)));
        assertEquals(List.of("手势与拖放", "输入法宽度兼容"), titles(sections.get(2)));
        assertEquals(List.of("启动时加载", "诊断、更新与反馈"), titles(sections.get(3)));
        assertEquals("始终常亮", find(sections, StageMenuPresentation.Command.KEEP_SCREEN_ON).statusPill);
        assertTrue(find(sections, StageMenuPresentation.Command.POWER_OVERLAY).checked);
        assertEquals("跟随胶囊", find(sections, StageMenuPresentation.Command.DOCK_SETTINGS).statusPill);
    }

    private static List<String> titles(StageSettingsSpec.Section section) {
        return section.items.stream().map(item -> item.title).toList();
    }

    @Test public void allModesRetainFourGroupsEvenWithNoWindow() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            var menu = new StageMenuPresentation(false, false, false, false, 36, true, mode, false,
                    ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false);
            var sections = StageSettingsSpec.buildMoreSections(menu.moreRows(), null);
            assertEquals(4, sections.size());
            assertEquals(menu.moreRows().size(), sections.stream().mapToInt(g -> g.items.size()).sum());
            assertEquals(List.of("手势与拖放", "输入法宽度兼容", "通知跳转"), titles(sections.get(2)));
            for (var section : sections) for (var item : section.items) assertNull(item.description);
        }
    }

    @Test
    public void dockAndHubSummariesReflectDisabledAndFloatingStates() {
        assertEquals("已关闭", StageSettingsSpec.dockSummary(
                new WorkspaceOptions(Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), false, false), false));
        assertEquals("常驻显示", StageSettingsSpec.dockSummary(
                new WorkspaceOptions(Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), true, false), false));
        assertEquals("跟随胶囊", StageSettingsSpec.dockSummary(
                new WorkspaceOptions(Collections.emptyList(), Collections.emptyList(), Collections.emptySet(), true, true), true));
        assertEquals("常驻显示", StageSettingsSpec.dockSummary(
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
