package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import cn.paperfly.workbench.DesktopSession.Window;
import cn.paperfly.workbench.external.ExternalDisplayPolicy;

import static cn.paperfly.workbench.WorkbenchUi.dp;

/** Compact actions for the window whose title handle was tapped. */
final class DesktopWindowMenu {
    enum Preset {
        PHONE(9, 16), PORTRAIT(3, 4), SQUARE(1, 1), LANDSCAPE(4, 3), WIDE(16, 9);

        final String label;
        final float ratio;

        Preset(int width, int height) {
            label = width + ":" + height;
            ratio = (float) width / height;
        }

        boolean matches(Window window) {
            return Math.abs(window.width - window.height * ratio) <= 1.5f;
        }
    }

    static final class DpiControl {
        final WindowDpiSection.DpiControl delegate;

        DpiControl(int currentDpi, int customDpi, ExternalDisplayPolicy.AppScalePreset preset,
                   Consumer<ExternalDisplayPolicy.AppScalePreset> applyPreset, IntConsumer applyCustomDpi) {
            this(new WindowDpiSection.DpiControl(currentDpi, customDpi, preset, applyPreset, applyCustomDpi));
        }

        DpiControl(WindowDpiSection.DpiControl delegate) {
            this.delegate = delegate;
        }
    }

    private DesktopWindowMenu() {}

    static String dpiBadgeText(int currentDpi, int customDpi, ExternalDisplayPolicy.AppScalePreset preset,
                               int draftDpi, boolean customExpanded) {
        return WindowDpiSection.dpiBadgeText(currentDpi, customDpi, preset, draftDpi, customExpanded);
    }

    static int dpiMaxProgress() {
        return WindowDpiSection.dpiMaxProgress();
    }

    static int dpiProgress(int dpi) {
        return WindowDpiSection.dpiProgress(dpi);
    }

    static int dpiFromProgress(int progress) {
        return WindowDpiSection.dpiFromProgress(progress);
    }

    static WorkbenchDialog create(Activity activity, View anchor, String name, DesktopSession session,
                                  Window window, BooleanSupplier valid, boolean hasSavedRatio, Runnable rememberRatio,
                                  Consumer<Boolean> changed) {
        return create(activity, anchor, name, session, window, valid, hasSavedRatio, rememberRatio, changed, null);
    }

    static WorkbenchDialog create(Activity activity, View anchor, String name, DesktopSession session,
                                  Window window, BooleanSupplier valid, boolean hasSavedRatio, Runnable rememberRatio,
                                  Consumer<Boolean> changed, DpiControl dpiControl) {
        WorkbenchDialog menu = new WorkbenchDialog(activity, name + " 窗口菜单", null, 306)
                .menuSurface().anchoredBelowCentered(anchor);
        Context c = menu.getContext();
        LinearLayout strip = new LinearLayout(c);
        strip.setBackground(WorkbenchUi.segmentedTrack(c, 13));
        strip.setBaselineAligned(false);
        int pad = dp(c, 4);
        strip.setPadding(pad, pad, pad, pad);
        Consumer<Boolean> resized = sizeChanged -> {
            rememberRatio.run();
            changed.accept(sizeChanged);
        };
        for (Preset preset : Preset.values()) {
            View cell = ratioCell(c, preset, preset.matches(window));
            cell.setOnClickListener(v -> apply(menu, valid, window,
                    () -> session.setAspect(window, preset.ratio), resized));
            strip.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        menu.body.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        WorkbenchUi.space(menu.body, 6);

        LinearLayout actions = new LinearLayout(c);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setBaselineAligned(false);
        Action lock = new Action(c);
        bindLock(lock, window.locked());
        lock.setOnClickListener(v -> {
            if (!valid.getAsBoolean()) {
                menu.dismiss();
                return;
            }
            session.toggleLock(window);
            rememberRatio.run();
            bindLock(lock, window.locked());
        });
        actions.addView(lock, new LinearLayout.LayoutParams(0, -2, 1));
        View divider = new View(c);
        divider.setBackgroundColor(WorkbenchUi.LINE);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(Math.max(1, dp(c, .75f)), dp(c, 18));
        line.setMargins(pad, 0, pad, 0);
        actions.addView(divider, line);
        Action pin = new Action(c);
        boolean pinned = session.pinned(window);
        bindAction(pin, pinned ? "取消置顶" : "始终置顶", WorkbenchIcon.Kind.PIN, pinned,
                WorkbenchUi.SUCCESS, WorkbenchUi.STATUS_ON_BG);
        pin.setOnClickListener(v -> apply(menu, valid, window, () -> session.togglePin(window), changed));
        actions.addView(pin, new LinearLayout.LayoutParams(0, -2, 1));
        if (window.canRestoreSize()) {
            View undo = WorkbenchUi.iconButton(c, WorkbenchIcon.Kind.RESET, "还原上次尺寸");
            undo.setOnClickListener(v -> apply(menu, valid, window, () -> session.restoreSize(window), resized));
            actions.addView(undo, new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        }
        menu.body.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        if (dpiControl != null) WindowDpiSection.addToMenu(menu, c, valid, dpiControl.delegate);
        if (window.hasPreference() || hasSavedRatio) {
            menu.row(WorkbenchIcon.Kind.RESET, "恢复默认比例和形态", "清除此应用记住的比例、大小和形态", false, false, () -> {
                if (!valid.getAsBoolean()) return;
                session.resetRatio(window);
                resized.accept(true);
            });
        }
        return menu;
    }

    private static void apply(WorkbenchDialog menu, BooleanSupplier valid, Window window,
                              Runnable action, Consumer<Boolean> changed) {
        menu.runAfterDismiss(() -> {
            if (!valid.getAsBoolean()) return;
            float width = window.width, height = window.height;
            action.run();
            changed.accept(window.width != width || window.height != height);
        });
    }

    private static View ratioCell(Context c, Preset preset, boolean selected) {
        int ink = selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK;
        LinearLayout cell = WorkbenchUi.column(c);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(0, dp(c, 8), 0, dp(c, 7));
        cell.setFocusable(true);
        cell.setSelected(selected);
        cell.setContentDescription("窗口比例 " + preset.label);
        cell.setBackground(WorkbenchUi.touch(c, selected ? WorkbenchUi.ACCENT : 0, 9));

        FrameLayout icon = new FrameLayout(c);
        View outline = new View(c);
        GradientDrawable shape = WorkbenchUi.shape(c, selected ? 0x12000000 : 0x12ffffff, 3);
        shape.setStroke(Math.max(1, dp(c, 1.35f)), ink);
        outline.setBackground(shape);
        int side = dp(c, 19);
        icon.addView(outline, new FrameLayout.LayoutParams(
                Math.round(side * Math.min(1, preset.ratio)),
                Math.round(side / Math.max(1, preset.ratio)), Gravity.CENTER));
        cell.addView(icon, new LinearLayout.LayoutParams(side, side));
        WorkbenchUi.space(cell, 6);
        TextView label = WorkbenchUi.text(c, preset.label, 12, ink);
        label.setGravity(Gravity.CENTER);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cell.addView(label);
        return cell;
    }

    private static final class Action extends FrameLayout {
        final TextView label;

        Action(Context c) {
            super(c);
            setMinimumHeight(dp(c, 44));
            setFocusable(true);
            label = WorkbenchUi.text(c, "", 13, WorkbenchUi.INK);
            label.setGravity(Gravity.CENTER);
            label.setCompoundDrawablePadding(dp(c, 6));
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(label, new LayoutParams(-2, -2, Gravity.CENTER));
        }
    }

    private static void bindLock(Action button, boolean locked) {
        bindAction(button, locked ? "已锁定" : "锁定比例",
                locked ? WorkbenchIcon.Kind.LOCK : WorkbenchIcon.Kind.UNLOCK, locked,
                WorkbenchUi.ON_ACCENT, WorkbenchUi.ACCENT);
        button.setContentDescription(locked ? "解除比例锁定" : "锁定比例");
    }

    private static void bindAction(Action button, String text, WorkbenchIcon.Kind kind,
                                   boolean active, int activeInk, int activeFill) {
        Context c = button.getContext();
        int ink = active ? activeInk : WorkbenchUi.INK;
        button.setContentDescription(text);
        button.label.setText(text);
        button.label.setTextColor(ink);
        button.setSelected(active);
        button.setBackground(WorkbenchUi.touch(c, active ? activeFill : 0, 11));
        WorkbenchIcon icon = new WorkbenchIcon(kind, ink);
        icon.setBounds(0, 0, dp(c, 18), dp(c, 18));
        button.label.setCompoundDrawablesRelative(icon, null, null, null);
    }
}
