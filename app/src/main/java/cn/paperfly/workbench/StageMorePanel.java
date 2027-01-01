package cn.paperfly.workbench;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import java.util.List;
import java.util.function.Consumer;

/** Fixed settings groups with inline toggles and navigation back to the main menu. */
final class StageMorePanel {
    interface Actions {
        default void customizeMenu() {}
        void startup();
        void support();
        void desktop();
        void railExtra(WorkbenchDialog dialog, LinearLayout group, boolean add, boolean divider);
        void ime(WorkbenchDialog dialog, LinearLayout group, boolean divider);
        default void railActivity() {}
        default void setRailActivity(boolean active) { railActivity(); }
        default void fullscreen() {}
        default void setFullscreen(boolean enabled) { fullscreen(); }
        default void pinParallelMenus() {}
        default void setParallelMenusPinned(boolean pinned) { pinParallelMenus(); }
        default void split() {}
        default void freeform() {}
        default void appearance() {}
        default void externalDisplay() {}
        default AppOrientationPolicy.Direction direction() { return null; }
        void direction(AppOrientationPolicy.Direction value);
        void dock();
        default void floatingHub() {}
        void keepScreenOn();
        void powerOverlay();
        default void setPowerOverlay(boolean enabled) { powerOverlay(); }
        void shortcuts();
        void notificationRouting();
    }

    private StageMorePanel() {}

    static WorkbenchDialog create(Activity activity, View anchor, List<StageMenuPresentation.Row> rows, Actions actions) {
        return create(activity, anchor, rows, null, actions, null);
    }

    static WorkbenchDialog create(Activity activity, View anchor, List<StageMenuPresentation.Row> rows,
                                  StageSettingsSpec.Summary summary, Actions actions, Runnable onBack) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "全部设置",
                null, 460).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction("主菜单", onBack);

        StageSettingsSpec.Summary resolvedSummary = summary == null
                ? new StageSettingsSpec.Summary(null, null, false, ScreenOnMode.PRIMARY,
                        android.os.Build.VERSION.SDK_INT, false, true)
                : summary;

        List<StageSettingsSpec.Section> sections = StageSettingsSpec.buildMoreSections(rows, resolvedSummary);
        for (StageSettingsSpec.Section section : sections) {
            LinearLayout group = dialog.settingsGroup(section.kind.title, null);
            if (section.kind == StageSettingsSpec.SectionKind.DISPLAY_POWER) {
                AppOrientationPolicy.Direction direction = actions.direction();
                if (direction != null) {
                    choices(dialog, group, "工作台方向", new String[]{"自动", "竖屏", "横屏"}, direction.ordinal(),
                            i -> actions.direction(AppOrientationPolicy.Direction.values()[i]), true);
                }
            }
            List<StageSettingsSpec.Item> items = section.items;
            for (int i = 0; i < items.size(); i++) {
                StageSettingsSpec.Item item = items.get(i);
                boolean dividerBelow = i + 1 < items.size();
                var command = item.command;
                if (command == StageMenuPresentation.Command.RAIL_ADD || command == StageMenuPresentation.Command.RAIL_BADGES) {
                    actions.railExtra(dialog, group, command == StageMenuPresentation.Command.RAIL_ADD, dividerBelow);
                } else if (command == StageMenuPresentation.Command.INPUT_METHOD) {
                    actions.ime(dialog, group, dividerBelow);
                } else if (item.toggle) {
                    Consumer<Boolean> toggle = switch (command) {
                        case POWER_OVERLAY -> actions::setPowerOverlay;
                        case RAIL_ACTIVITY -> actions::setRailActivity;
                        case WORKSPACE_FULLSCREEN -> actions::setFullscreen;
                        case PIN_PARALLEL_MENUS -> actions::setParallelMenusPinned;
                        default -> throw new AssertionError(command);
                    };
                    dialog.switchRowLive(group, iconFor(command), item.title, null, item.checked,
                            item.enabled, dividerBelow, item.statusPill == null ? null : ignored -> item.statusPill,
                            null, toggle);
                } else {
                    var title = dialog.settingsRow(group, iconFor(command), item.title, null,
                            item.statusPill, item.statusActive, item.enabled, dividerBelow, true,
                            item.enabled ? actionFor(command, actions) : null);
                    if (!item.enabled) title.setAlpha(.45f);
                }
            }
        }
        return dialog;
    }

    static void choices(WorkbenchDialog dialog, LinearLayout group, String title, String[] labels, int index,
                        java.util.function.IntConsumer select, boolean divider) {
        var c = group.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        int pad = WorkbenchUi.dp(c, 12);
        box.setPadding(pad, pad, pad, pad);
        box.addView(WorkbenchUi.text(c, title, 14, WorkbenchUi.INK));
        WorkbenchUi.space(box, 7);
        box.addView(new WorkbenchUi.Choices(c, labels, index, select), -1, -2);
        group.addView(box);
        if (divider) dialog.groupDivider(group);
    }

    static WorkbenchDialog screenOnPicker(Activity activity, ScreenOnMode current, Consumer<ScreenOnMode> select) {
        return screenOnPicker(activity, null, current, select, null);
    }

    static WorkbenchDialog screenOnPicker(Activity activity, View anchor, ScreenOnMode current,
                                          Consumer<ScreenOnMode> select, Runnable onBack) {
        return screenOnPicker(activity, anchor, current, select, onBack, "全部设置");
    }

    static WorkbenchDialog screenOnPicker(Activity activity, View anchor, ScreenOnMode current,
                                          Consumer<ScreenOnMode> select, Runnable onBack, String backLabel) {
        int sdk = android.os.Build.VERSION.SDK_INT;
        boolean automatic = sdk >= 33;
        String parentTitle = (backLabel == null || backLabel.isEmpty()) ? "全部设置" : backLabel;
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "息屏策略", null, 440).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction(parentTitle, onBack);

        LinearLayout group = dialog.settingsGroup("亮屏模式", "整块屏幕");
        ScreenOnMode[] values = ScreenOnMode.values();
        int visibleCount = 0;
        for (ScreenOnMode mode : values) {
            if (automatic || mode != ScreenOnMode.VISIBLE) visibleCount++;
        }
        int seen = 0;
        for (ScreenOnMode mode : values) {
            if (!automatic && mode == ScreenOnMode.VISIBLE) continue;
            seen++;
            String detail;
            switch (mode) {
                case PRIMARY:
                    detail = automatic ? "仅跟随当前主操作应用，切换窗口时自动同步" : "按系统设定超时自动息屏";
                    break;
                case VISIBLE:
                    detail = "包含分屏与活跃应用栏预览，适合边看视频边记笔记";
                    break;
                case ALWAYS:
                    detail = "工作台在前台期间持续亮屏，不受应用停播影响";
                    break;
                default:
                    throw new AssertionError(mode);
            }
            boolean chosen = current == mode || (!automatic && current == ScreenOnMode.VISIBLE && mode == ScreenOnMode.PRIMARY);
            dialog.settingsRow(group,
                    chosen ? WorkbenchIcon.Kind.CHECK : WorkbenchIcon.Kind.SCREEN_ON,
                    StageMenuPresentation.screenOnLabel(mode, sdk),
                    detail,
                    chosen ? "当前生效" : null,
                    chosen,
                    false,
                    seen < visibleCount,
                    true,
                    () -> {
                        select.accept(mode);
                        if (onBack != null) onBack.run();
                    });
        }
        return dialog;
    }

    private static WorkbenchIcon.Kind iconFor(StageMenuPresentation.Command command) {
        switch (command) {
            case STARTUP: return WorkbenchIcon.Kind.REFRESH;
            case SUPPORT: return WorkbenchIcon.Kind.MEMORY;
            case DESKTOP_SETTINGS: return WorkbenchIcon.Kind.PC_DESKTOP;
            case CUSTOMIZE_MENU: return WorkbenchIcon.Kind.RENAME;
            case RAIL_ACTIVITY: return WorkbenchIcon.Kind.LIVE;
            case WORKSPACE_FULLSCREEN: return WorkbenchIcon.Kind.FULLSCREEN;
            case PIN_PARALLEL_MENUS: return WorkbenchIcon.Kind.MORE;
            case SPLIT_CARD: return WorkbenchIcon.Kind.SPLIT;
            case LAYOUT: return WorkbenchIcon.Kind.APPS;
            case APPEARANCE: return WorkbenchIcon.Kind.APPEARANCE;
            case EXTERNAL_DISPLAY: return WorkbenchIcon.Kind.DISPLAY;
            case DOCK_SETTINGS: return WorkbenchIcon.Kind.DOCK;
            case FLOATING_HUB_SETTINGS: return WorkbenchIcon.Kind.RENAME;
            case KEEP_SCREEN_ON: return WorkbenchIcon.Kind.SCREEN_ON;
            case POWER_OVERLAY: return WorkbenchIcon.Kind.LIVE;
            case NOTIFICATION_ROUTING: return WorkbenchIcon.Kind.SHORTCUT;
            case SHORTCUTS: return WorkbenchIcon.Kind.KEYBOARD;
            default: return WorkbenchIcon.Kind.APPS;
        }
    }

    private static Runnable actionFor(StageMenuPresentation.Command command, Actions actions) {
        switch (command) {
            case STARTUP: return actions::startup;
            case SUPPORT: return actions::support;
            case DESKTOP_SETTINGS: return actions::desktop;
            case CUSTOMIZE_MENU: return actions::customizeMenu;
            case RAIL_ACTIVITY: return actions::railActivity;
            case WORKSPACE_FULLSCREEN: return actions::fullscreen;
            case PIN_PARALLEL_MENUS: return actions::pinParallelMenus;
            case SPLIT_CARD: return actions::split;
            case LAYOUT: return actions::freeform;
            case APPEARANCE: return actions::appearance;
            case EXTERNAL_DISPLAY: return actions::externalDisplay;
            case DOCK_SETTINGS: return actions::dock;
            case FLOATING_HUB_SETTINGS: return actions::floatingHub;
            case KEEP_SCREEN_ON: return actions::keepScreenOn;
            case POWER_OVERLAY: return actions::powerOverlay;
            case NOTIFICATION_ROUTING: return actions::notificationRouting;
            case SHORTCUTS: return actions::shortcuts;
            default: return null;
        }
    }
}
