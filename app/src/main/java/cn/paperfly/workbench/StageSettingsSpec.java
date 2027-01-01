package cn.paperfly.workbench;

import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.WorkspaceOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java information architecture for the Level-2 "All Workspace Settings" panel.
 * Groups every setting cleanly with live status pills and explicit enabled states.
 */
final class StageSettingsSpec {
    enum SectionKind {
        WINDOWS("窗口与多窗"), DISPLAY_POWER("显示"), INTERACTION("交互"), SYSTEM("系统");
        final String title;

        SectionKind(String title) { this.title = title; }
    }

    static final class Summary {
        final FloatingHubConfig floatingHub;
        final WorkspaceOptions options;
        final boolean floatingControlsMode;
        final ScreenOnMode screenOnMode;
        final int sdkInt;
        final boolean powerOverlayEnabled;
        final boolean touchGesturesEnabled;

        Summary(FloatingHubConfig floatingHub, WorkspaceOptions options, boolean floatingControlsMode,
                ScreenOnMode screenOnMode, int sdkInt, boolean powerOverlayEnabled,
                boolean touchGesturesEnabled) {
            this.floatingHub = floatingHub == null ? FloatingHubConfig.DEFAULT : floatingHub;
            this.options = options == null ? WorkspaceOptions.DEFAULT : options;
            this.floatingControlsMode = floatingControlsMode;
            this.screenOnMode = screenOnMode == null ? ScreenOnMode.PRIMARY : screenOnMode;
            this.sdkInt = sdkInt;
            this.powerOverlayEnabled = powerOverlayEnabled;
            this.touchGesturesEnabled = touchGesturesEnabled;
        }
    }

    static final class Item {
        final StageMenuPresentation.Command command;
        final String title;
        final String whereTag;
        final String description;
        final String statusPill;
        final boolean statusActive;
        final boolean toggle;
        final boolean checked;
        final boolean enabled;

        Item(StageMenuPresentation.Command command, String title, String whereTag, String description,
             String statusPill, boolean statusActive, boolean toggle, boolean checked) {
            this(command, title, whereTag, description, statusPill, statusActive, toggle, checked, true);
        }

        Item(StageMenuPresentation.Command command, String title, String whereTag, String description,
             String statusPill, boolean statusActive, boolean toggle, boolean checked, boolean enabled) {
            this.command = command;
            this.title = title;
            this.whereTag = whereTag;
            this.description = description;
            this.statusPill = statusPill;
            this.statusActive = statusActive;
            this.toggle = toggle;
            this.checked = checked;
            this.enabled = enabled;
        }
    }

    static final class Section {
        final SectionKind kind;
        final List<Item> items;

        Section(SectionKind kind, List<Item> items) {
            this.kind = kind;
            this.items = Collections.unmodifiableList(items);
        }
    }

    private StageSettingsSpec() {}

    static List<Section> buildMoreSections(List<StageMenuPresentation.Row> rows, Summary summary) {
        Summary s = summary == null
                ? new Summary(FloatingHubConfig.DEFAULT, WorkspaceOptions.DEFAULT, false,
                        ScreenOnMode.PRIMARY, PlatformCapabilities.ANDROID_11, false, true)
                : summary;
        List<Section> result = new ArrayList<>();
        if (rows == null || rows.isEmpty()) return result;
        for (SectionKind kind : SectionKind.values()) {
            List<Item> items = new ArrayList<>();
            for (StageMenuPresentation.Row row : rows) {
                if (row == null || section(row.command) != kind) continue;
                String pill = switch (row.command) {
                    case DOCK_SETTINGS -> dockSummary(s.options, s.floatingControlsMode);
                    case FLOATING_HUB_SETTINGS -> floatingHubSummary(s.floatingHub);
                    case KEEP_SCREEN_ON -> StageMenuPresentation.screenOnLabel(s.screenOnMode, s.sdkInt);
                    case SHORTCUTS -> gesturesSummary(s.touchGesturesEnabled);
                    case RAIL_ACTIVITY -> row.enabled ? null : "常开";
                    default -> null;
                };
                boolean active = switch (row.command) {
                    case DOCK_SETTINGS -> s.options.dockDisplayMode() != WorkspaceOptions.DockDisplayMode.OFF;
                    case SHORTCUTS -> s.touchGesturesEnabled;
                    default -> false;
                };
                items.add(new Item(row.command, row.label, null, null, pill, active, row.toggle, row.checked, row.enabled));
            }
            result.add(new Section(kind, items));
        }
        return Collections.unmodifiableList(result);
    }

    private static SectionKind section(StageMenuPresentation.Command command) {
        return switch (command) {
            case EXTERNAL_DISPLAY, WORKSPACE_FULLSCREEN, RAIL_ACTIVITY, KEEP_SCREEN_ON, POWER_OVERLAY ->
                    SectionKind.DISPLAY_POWER;
            case SHORTCUTS, INPUT_METHOD, NOTIFICATION_ROUTING -> SectionKind.INTERACTION;
            case STARTUP, SUPPORT -> SectionKind.SYSTEM;
            default -> SectionKind.WINDOWS;
        };
    }

    static String floatingHubWhereTag(FloatingHubConfig config) {
        FloatingHubConfig c = config == null ? FloatingHubConfig.DEFAULT : config;
        switch (c.placement) {
            case TOP_LEFT: return "屏幕左上角";
            case BOTTOM_LEFT: return "屏幕左下角";
            case TOP_RIGHT: return "屏幕右上角";
            case BOTTOM_RIGHT: return "屏幕右下角";
            case FREE_EDGE: return c.dockedRight ? "右侧自由贴边" : "左侧自由贴边";
            case AUTO:
            default: return c.dockedRight ? "侧栏 / 右侧边缘" : "侧栏 / 左侧边缘";
        }
    }

    static String floatingHubSummary(FloatingHubConfig config) {
        FloatingHubConfig c = config == null ? FloatingHubConfig.DEFAULT : config;
        if (c.placement != FloatingHubConfig.Placement.AUTO) {
            return c.actions.size() + " 键 · " + c.placement.label;
        }
        String style = c.idleStyle == FloatingHubConfig.IdleStyle.TRANSLUCENT_CAPSULE ? "半透明胶囊" : "贴边细条";
        return c.actions.size() + " 键 · " + style;
    }

    static String dockSummary(WorkspaceOptions options, boolean floatingControlsMode) {
        WorkspaceOptions o = options == null ? WorkspaceOptions.DEFAULT : options;
        switch (o.dockDisplayMode()) {
            case ALWAYS: return "常驻显示";
            case FOLLOW_CAPSULE: return "跟随胶囊";
            case OFF:
            default: return "已关闭";
        }
    }

    static String gesturesSummary(boolean enabled) {
        return enabled ? "多指手势已开" : "多指手势已关";
    }
}
