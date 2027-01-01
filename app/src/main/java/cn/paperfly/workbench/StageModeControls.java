package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.WorkbenchIcon.Kind;
import cn.paperfly.workbench.model.WindowPreferences;
import cn.paperfly.workbench.model.WindowPreferences.Option;
import cn.paperfly.workbench.model.WindowPreferences.TaskbarHeight;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static cn.paperfly.workbench.WorkbenchUi.dp;

/** Inline workspace controls. The host retains ownership of layout and session mutations. */
final class StageModeControls {
    interface Source {
        ParallelLayout.Preset preset();
        int cards();
        void choosePreset(ParallelLayout.Preset preset);
        HyperArrangePanel.RibbonActions ribbon();
        OpenCanvasSession canvas();
        void canvasChanged(boolean overview);
        SpatialCanvasController board();
        SpatialCanvasSession spatial();
        OneStepModeController oneStep();
        WindowPreferences preferences();
        void desktopAppearance(WindowPreferences value);
        void arrangeDesktop(boolean tile);
        void reloadDesktop();
    }

    private StageModeControls() {}

    static LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(parent.getContext());
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (parent.getChildCount() > 0) lp.topMargin = dp(parent.getContext(), 7);
        parent.addView(row, lp);
        return row;
    }

    private static void cell(LinearLayout row, View item) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(row.getContext(), 6));
        row.addView(item, lp);
    }

    static TextView button(LinearLayout row, String text, Kind icon, Runnable click) {
        Context c = row.getContext();
        TextView v = WorkbenchUi.text(c, text, 13, WorkbenchUi.INK);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine();
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setMinimumHeight(dp(c, 38));
        v.setPadding(dp(c, 6), 0, dp(c, 6), 0);
        v.setBackground(WorkbenchUi.keycap(c, false, 12));
        v.setFocusable(true);
        HostPointerIcons.setHand(v);
        v.setOnClickListener(ignored -> click.run());
        if (icon != null) {
            WorkbenchIcon glyph = new WorkbenchIcon(icon, WorkbenchUi.INK);
            glyph.setBounds(0, 0, dp(c, 16), dp(c, 16));
            v.setCompoundDrawablesRelative(glyph, null, null, null);
            v.setCompoundDrawablePadding(dp(c, 3));
        }
        cell(row, v);
        return v;
    }

    static void tool(LinearLayout row, String label, Kind kind, Runnable click) {
        TextView tile = button(row, label, kind, click);
        Drawable icon = tile.getCompoundDrawablesRelative()[0];
        icon.setBounds(0, 0, dp(row.getContext(), 18), dp(row.getContext(), 18));
        tile.setCompoundDrawablesRelative(null, icon, null, null);
        tile.setPadding(0, dp(row.getContext(), 7), 0, dp(row.getContext(), 7));
        tile.setTextSize(12);
        tile.setMinimumHeight(dp(row.getContext(), 56));
    }

    static void mark(TextView key, boolean checked, boolean enabled) {
        key.setEnabled(enabled);
        key.setSelected(checked);
        key.setAlpha(enabled ? 1 : .45f);
        key.setTextColor(checked ? WorkbenchUi.SUCCESS : WorkbenchUi.INK);
        key.setBackground(checked ? WorkbenchUi.touchBorder(key.getContext(), WorkbenchUi.STATUS_ON_BG,
                0x665ce0a0, 12) : WorkbenchUi.keycap(key.getContext(), false, 12));
    }

    private static TextView toggle(LinearLayout row, String label, Kind icon, BooleanSupplier state,
                                   Consumer<Boolean> set, boolean enabled) {
        TextView key = button(row, label, icon, () -> {});
        Runnable refresh = () -> {
            boolean on = state.getAsBoolean();
            mark(key, on, enabled);
            key.setContentDescription(label + (on ? "，已开" : "，已关"));
        };
        key.setOnClickListener(v -> { set.accept(!state.getAsBoolean()); refresh.run(); });
        refresh.run();
        return key;
    }

    static void populate(WorkbenchDialog dialog, LinearLayout parent, WorkspaceMode mode, StageMenu.Actions actions) {
        Context c = parent.getContext();
        Source source = actions;
        switch (mode) {
            case PARALLEL -> {
                ParallelLayout.Preset preset = source.preset();
                int count = preset == null ? 2 : Math.max(2, preset.tileCount);
                LinearLayout tabs = row(parent);
                LinearLayout choices = row(parent);
                tabs.addView(new CapsuleSwitcher(c, new String[]{"双窗", "三窗", "四窗"},
                        new Kind[]{Kind.SPLIT, Kind.MULTITASK, Kind.LAYOUT_GRID}, count - 2,
                        i -> presets(choices, i + 2, source)), new LinearLayout.LayoutParams(-1, -2));
                presets(choices, count, source);
                toggle(row(parent), "三点常驻", Kind.MORE, actions::parallelMenusPinned,
                        actions::setParallelMenusPinned, true);
            }
            case WORKBENCH_WINDOWS -> {
                var layout = actions.layoutInfo();
                var ribbon = source.ribbon();
                LinearLayout commands = row(parent);
                button(commands, "恢复列宽", Kind.RESET, () -> dialog.runAfterDismiss(ribbon::resetUniformColumns));
                button(commands, "平铺适屏", Kind.LAYOUT_GRID, () -> dialog.runAfterDismiss(ribbon::fitEvenly));
                for (int i = 0; i < commands.getChildCount(); i++) {
                    commands.getChildAt(i).setEnabled(layout.count() >= 2);
                    commands.getChildAt(i).setAlpha(layout.count() >= 2 ? 1 : .45f);
                }
                LinearLayout axis = row(parent);
                boolean vertical = layout.landscape() && layout.verticalRibbon();
                axis(axis, "左右连排", Kind.SPLIT, !vertical, true, () -> {
                    ribbon.setLandscapeVertical(false);
                    return !actions.layoutInfo().verticalRibbon();
                });
                axis(axis, "上下连排", Kind.SPLIT_HORIZONTAL, vertical, layout.landscape(),
                        () -> {
                            ribbon.setLandscapeVertical(true);
                            return actions.layoutInfo().verticalRibbon();
                        });
                active(row(parent), actions);
            }
            case OPEN_CANVAS -> {
                OpenCanvasSession canvas = source.canvas();
                LinearLayout entries = row(parent);
                boolean panorama = canvas.isPanoramicTrio() || canvas.expandedCount() == 3;
                boolean overview = canvas.isOverview();
                axis(entries, "全景三格", Kind.OPEN_CANVAS, panorama, canvas.size() > 0,
                        () -> applyCanvasChange(source, overview, canvas.enterPanoramicTrio()));
                if (canvas.size() == 2) {
                    axis(entries, "双窗 5:5", Kind.SPLIT, !panorama && canvas.expandedCount() == 0
                            && canvas.pair().split() == .5f, true,
                            () -> applyCanvasChange(source, overview, canvas.setSplitRatio(OpenCanvasSession.SplitRatio.EQUAL)));
                } else if (canvas.size() >= 3) {
                    axis(entries, "品字", Kind.MULTITASK, !panorama && canvas.expandedCount() == 1, true,
                            () -> applyCanvasChange(source, overview, canvas.applyExpandedCount(1)));
                    axis(entries, "三窗等分", Kind.LAYOUT_GRID, !panorama && canvas.expandedCount() == 0, true,
                            () -> applyCanvasChange(source, overview, canvas.applyExpandedCount(0)));
                }
                LinearLayout nav = row(parent);
                active(nav, actions);
                button(nav, overview ? "退出总览" : "全景总览", Kind.OPEN_CANVAS,
                        () -> dialog.runAfterDismiss(actions::openCanvasOverview));
            }
            case SPATIAL_CANVAS -> {
                var board = source.board();
                var session = source.spatial();
                LinearLayout nav = row(parent);
                button(nav, "鸟瞰", Kind.SPATIAL_CANVAS, () -> dialog.runAfterDismiss(board::fitBoard));
                button(nav, "三列重排", Kind.LAYOUT_GRID, () -> dialog.runAfterDismiss(board::arrangeGrid));
                if (session.focusedId() != null)
                    button(nav, "精读", Kind.RESIZE, () -> dialog.runAfterDismiss(() -> board.align(session.focusedId())));
                LinearLayout switches = row(parent);
                active(switches, actions);
                toggle(switches, "重力体感", Kind.RAIL_TILTED, board::tiltEnabled, board::setTiltEnabled,
                        board.localDisplay() && board.tiltSupported());
                toggle(switches, "小地图", Kind.LOCATION, () -> !board.compact(), on -> board.toggleMap(), true);
                LinearLayout zoom = row(parent);
                button(zoom, "缩小", Kind.COLLAPSE, () -> dialog.runAfterDismiss(() -> board.zoom(.8f)));
                button(zoom, "100%", Kind.RESET, () -> dialog.runAfterDismiss(() -> board.zoom(1 / session.zoom())));
                button(zoom, "放大", Kind.RESIZE, () -> dialog.runAfterDismiss(() -> board.zoom(1.25f)));
            }
            case ONE_STEP -> {
                OneStepModeController controller = source.oneStep();
                row(parent).addView(new WorkbenchUi.Choices(c, new String[]{"胡桃木", "一步绿", "T1 黑"},
                        controller.preferredTheme().ordinal(), controller::chooseTheme), -1, -2);
                LinearLayout slots = row(parent);
                for (int n = OneStepLayout.MIN_SIDE_SLOTS; n <= controller.maxSideSlots(); n++) {
                    int target = n;
                    axis(slots, n + " 窗", Kind.MULTITASK, n == controller.sideSlotCount(), true,
                            () -> {
                                controller.chooseSlots(target);
                                return controller.sideSlotCount() == target;
                            });
                }
                button(row(parent), "精工布局与主题", Kind.SLIDERS,
                        () -> dialog.runAfterDismiss(() -> controller.showOneStepSettings(null)));
                LinearLayout sides = row(parent);
                boolean left = source.preferences().enabled(Option.ONE_STEP_LEFT);
                axis(sides, "左侧", Kind.RAIL_LEFT, left, true, () -> {
                    controller.chooseLeft(true);
                    return source.preferences().enabled(Option.ONE_STEP_LEFT);
                });
                axis(sides, "右侧", Kind.RAIL_RIGHT, !left, true, () -> {
                    controller.chooseLeft(false);
                    return !source.preferences().enabled(Option.ONE_STEP_LEFT);
                });
            }
            case PC_DESKTOP -> {
                LinearLayout desktop = row(parent);
                button(desktop, "重载画面", Kind.REFRESH, () -> dialog.runAfterDismiss(source::reloadDesktop));
                button(desktop, "桌面设置", Kind.PC_DESKTOP, () -> dialog.replaceWith(actions::desktopSettings));
                toggle(row(parent), "自动隐藏任务栏", Kind.DOCK, () -> source.preferences().enabled(Option.AUTO_HIDE_TASKBAR),
                        on -> source.desktopAppearance(source.preferences().with(Option.AUTO_HIDE_TASKBAR, on)), true);
                row(parent).addView(new WorkbenchUi.Choices(c, new String[]{"紧凑", "标准", "加高"},
                        source.preferences().taskbarHeight.ordinal(),
                        i -> source.desktopAppearance(source.preferences().withTaskbarHeight(TaskbarHeight.values()[i]))), -1, -2);
            }
            case STAGE -> throw new IllegalArgumentException("Stage has its own preview binding");
        }
    }

    private static boolean applyCanvasChange(Source source, boolean overview, boolean changed) {
        if (changed) source.canvasChanged(overview);
        return changed;
    }

    private static void active(LinearLayout row, StageMenu.Actions actions) {
        toggle(row, "全部活跃", Kind.LIVE, actions::isRailActive, on -> actions.railActivity(),
                PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT));
    }

    private static void axis(LinearLayout row, String label, Kind kind, boolean selected, boolean enabled, BooleanSupplier apply) {
        TextView key = button(row, label, kind, () -> {});
        key.setSelected(selected);
        key.setEnabled(enabled);
        key.setAlpha(enabled ? 1 : .45f);
        key.setBackground(WorkbenchUi.option(row.getContext(), selected, 11));
        key.setOnClickListener(v -> {
            if (!apply.getAsBoolean()) return;
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                child.setSelected(child == v);
                child.setBackground(WorkbenchUi.option(row.getContext(), child == v, 11));
            }
        });
    }

    private static void presets(LinearLayout row, int count, Source source) {
        row.removeAllViews();
        Context c = row.getContext();
        int cards = source.cards();
        ParallelLayout.Preset selected = source.preset();
        for (ParallelLayout.Preset preset : ParallelLayout.Preset.forCount(count)) {
            boolean enabled = StageMenuPresentation.selectable(preset, cards);
            boolean checked = preset == selected;
            View tile = new ParallelLayoutPicker.ThumbnailView(c, preset, checked);
            tile.setMinimumHeight(dp(c, 46));
            tile.setSelected(checked);
            tile.setContentDescription(preset.label + (enabled ? "" : "，窗口不足"));
            tile.setTooltipText(preset.label);
            tile.setBackground(WorkbenchUi.option(c, checked, 10));
            tile.setFocusable(enabled);
            tile.setEnabled(enabled);
            tile.setAlpha(enabled ? 1 : .4f);
            tile.setOnClickListener(v -> {
                source.choosePreset(preset);
                presets(row, count, source);
            });
            cell(row, tile);
        }
    }
}
