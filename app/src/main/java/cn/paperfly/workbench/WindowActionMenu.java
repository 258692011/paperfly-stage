package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/**
 * Unified anchored single-window action menu shared across Parallel, Hyper Ribbon,
 * Open Canvas, and Spatial Canvas modes.
 */
final class WindowActionMenu {
    interface Callbacks {
        default void toggleEnlarge() {}
        default void toggleSlice() {}
        default void togglePin() {}
        default void openOnPhysical() {}
        default void setHyperWidth(float fraction) {}
        default void moveHyper(int delta) {}
        default void addAppRight() {}
        default void openCanvasOverview() {}
        default void swapWithNeighbor() {}
        default void replaceTile() {}
        default void switchLayout() {}
        default void toggleSyncScroll() {}
        default void returnToStage() {}
        void closeWindow();
    }

    static final class HyperOptions {
        final float currentWidthFrac;
        final boolean landscape;
        final int count;
        final boolean compactPortrait;
        final boolean canMoveLeft;
        final boolean canMoveRight;

        HyperOptions(float currentWidthFrac, boolean landscape, int count, boolean compactPortrait,
                     boolean canMoveLeft, boolean canMoveRight) {
            this.currentWidthFrac = currentWidthFrac;
            this.landscape = landscape;
            this.count = count;
            this.compactPortrait = compactPortrait;
            this.canMoveLeft = canMoveLeft;
            this.canMoveRight = canMoveRight;
        }
    }

    private WindowActionMenu() {}

    static WorkbenchDialog create(Activity activity, View anchor, String appName, Drawable appIcon,
                                  WindowActionSpec spec, HyperOptions hyper, Callbacks callbacks) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, appName, null, 316).menuSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        Context c = dialog.getContext();

        // 1. Clean header: icon + app name + status badge
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(c, 4), dp(c, 2), dp(c, 4), dp(c, 10));
        ImageView iconView = new ImageView(c);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        StageDock.bindIcon(iconView, appIcon);
        iconView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(iconView, new LinearLayout.LayoutParams(dp(c, 28), dp(c, 28)));

        TextView title = WorkbenchUi.text(c, appName, 15, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.leftMargin = dp(c, 10);
        titleLp.rightMargin = dp(c, 8);
        header.addView(title, titleLp);

        if (spec.statusBadge != null) {
            TextView badge = WorkbenchUi.text(c, spec.statusBadge, 10,
                    spec.statusHighlighted ? WorkbenchUi.SUCCESS : WorkbenchUi.MUTED);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3));
            badge.setBackground(WorkbenchUi.shape(c,
                    spec.statusHighlighted ? 0x225ce0a0 : 0x18ffffff, 99));
            header.addView(badge);
        }
        dialog.body.addView(header);

        // 2. Quick 4-slot action strip
        if (!spec.quickItems.isEmpty()) {
            LinearLayout strip = new LinearLayout(c);
            strip.setBaselineAligned(false);
            for (int i = 0; i < spec.quickItems.size(); i++) {
                WindowActionSpec.QuickItem item = spec.quickItems.get(i);
                LinearLayout tile = WorkbenchUi.column(c);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(c, 4), dp(c, 9), dp(c, 4), dp(c, 8));
                tile.setFocusable(true);
                tile.setContentDescription(item.label);
                tile.setBackground(WorkbenchUi.touchBorder(c,
                        item.active ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                        item.active ? 0x66ffffff : WorkbenchUi.LINE, 12));
                int fg = item.active ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK;
                tile.addView(WorkbenchUi.icon(c, iconForQuick(item.command), fg),
                        new LinearLayout.LayoutParams(dp(c, 17), dp(c, 17)));
                TextView lbl = WorkbenchUi.text(c, item.label, 11, fg);
                lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                lbl.setGravity(Gravity.CENTER);
                lbl.setMaxLines(1);
                LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-1, -2);
                lblLp.topMargin = dp(c, 4);
                tile.addView(lbl, lblLp);
                tile.setOnClickListener(v -> dialog.runAfterDismiss(() -> runQuick(item.command, callbacks)));
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (i > 0) cellLp.leftMargin = dp(c, 6);
                strip.addView(tile, cellLp);
            }
            LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(-1, -2);
            stripLp.bottomMargin = dp(c, 8);
            dialog.body.addView(strip, stripLp);
        }

        // 3. Mode-specific extension block (Hyper width presets & move)
        if (spec.showHyperWidthTiers && hyper != null) {
            addHyperWidthBlock(dialog, hyper, callbacks);
            if (hyper.canMoveLeft || hyper.canMoveRight) {
                LinearLayout moveRow = new LinearLayout(c);
                moveRow.setBaselineAligned(false);
                if (hyper.canMoveLeft) {
                    moveRow.addView(compactActionPill(dialog, WorkbenchIcon.Kind.BACK, "左移一位",
                            () -> callbacks.moveHyper(-1)), new LinearLayout.LayoutParams(0, -2, 1f));
                }
                if (hyper.canMoveRight) {
                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, -2, 1f);
                    if (hyper.canMoveLeft) rLp.leftMargin = dp(c, 6);
                    moveRow.addView(compactActionPill(dialog, WorkbenchIcon.Kind.NEXT, "右移一位",
                            () -> callbacks.moveHyper(1)), rLp);
                }
                LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(-1, -2);
                mrLp.bottomMargin = dp(c, 6);
                dialog.body.addView(moveRow, mrLp);
            }
        }

        // 4. Common list rows
        if (spec.showAddAppRight) {
            dialog.row(WorkbenchIcon.Kind.PLUS, "添加应用",
                    "在当前应用右侧加入", false, false, callbacks::addAppRight);
        }
        if (spec.showOpenCanvasOverview) {
            dialog.row(WorkbenchIcon.Kind.OPEN_CANVAS, "全景总览（四指捏合）",
                    "缩放虚拟画布，一览全部运行窗口", false, false, callbacks::openCanvasOverview);
        }
        if (spec.showSwapWithNeighbor) {
            dialog.row(WorkbenchIcon.Kind.SWITCH_MODE, "与邻窗交换位置",
                    "也可按住顶部三点直接拖动换位", false, false, callbacks::swapWithNeighbor);
        }
        if (spec.showReplaceTile) {
            dialog.row(WorkbenchIcon.Kind.APPS, "替换此格应用",
                    "选择新应用放入当前格位", false, false, callbacks::replaceTile);
        }
        if (spec.showSwitchLayout) {
            dialog.row(WorkbenchIcon.Kind.LAYOUT_GRID, "切换多窗布局",
                    "选择 2 / 3 / 4 窗排列方式", true, false, callbacks::switchLayout);
        }
        if (spec.showSyncScroll) {
            dialog.switchRow(WorkbenchIcon.Kind.SPLIT, "同步滑动",
                    "单指上下同滚，双指可单独对齐", spec.syncScrollChecked, callbacks::toggleSyncScroll);
        }
        if (spec.showReturnToStage) {
            dialog.row(WorkbenchIcon.Kind.SIDEBAR, "切回台前调度",
                    null, false, false, callbacks::returnToStage);
        }

        dialog.divider();
        dialog.row(WorkbenchIcon.Kind.CLOSE, "关闭此窗口",
                "移出该应用，保留其余窗口", false, true, callbacks::closeWindow);
        return dialog;
    }

    private static void addHyperWidthBlock(WorkbenchDialog dialog, HyperOptions hyper, Callbacks callbacks) {
        Context c = dialog.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        box.setBackground(WorkbenchUi.groupCard(c, 13));
        box.setPadding(dp(c, 8), dp(c, 7), dp(c, 8), dp(c, 8));
        TextView heading = WorkbenchUi.text(c, "窗口宽度（相邻应用自动顺移）", 10, WorkbenchUi.MUTED);
        heading.setPadding(dp(c, 2), 0, 0, dp(c, 6));
        box.addView(heading);

        LinearLayout bar = new LinearLayout(c);
        bar.setBaselineAligned(false);
        HyperRibbonSession.WidthTier snapped = HyperRibbonSession.snapTier(
                hyper.currentWidthFrac, hyper.landscape, hyper.count, hyper.compactPortrait);
        List<HyperRibbonSession.WidthTier> tiers = HyperRibbonSession.widthTiers(
                hyper.landscape, hyper.count, hyper.compactPortrait);
        for (int i = 0; i < tiers.size(); i++) {
            HyperRibbonSession.WidthTier tier = tiers.get(i);
            boolean active = tier == snapped;
            LinearLayout cell = WorkbenchUi.column(c);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(c, 2), dp(c, 7), dp(c, 2), dp(c, 7));
            cell.setBackground(WorkbenchUi.touchBorder(c,
                    active ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                    active ? 0x66ffffff : WorkbenchUi.LINE, 10));
            cell.setFocusable(true);
            TextView t = WorkbenchUi.text(c, tier.label, 11, active ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setGravity(Gravity.CENTER);
            cell.addView(t);
            TextView pct = WorkbenchUi.text(c, tier.percentText, 10, active ? 0xb3121418 : WorkbenchUi.MUTED);
            pct.setGravity(Gravity.CENTER);
            cell.addView(pct);
            cell.setOnClickListener(v -> dialog.runAfterDismiss(() -> callbacks.setHyperWidth(tier.fraction)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(c, 5);
            bar.addView(cell, lp);
        }
        box.addView(bar);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(-1, -2);
        boxLp.bottomMargin = dp(c, 8);
        dialog.body.addView(box, boxLp);
    }

    private static LinearLayout compactActionPill(WorkbenchDialog dialog, WorkbenchIcon.Kind icon,
                                                  String label, Runnable action) {
        Context c = dialog.getContext();
        LinearLayout pill = new LinearLayout(c);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        pill.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 11));
        pill.setFocusable(true);
        pill.addView(WorkbenchUi.icon(c, icon, WorkbenchUi.INK),
                new LinearLayout.LayoutParams(dp(c, 15), dp(c, 15)));
        TextView t = WorkbenchUi.text(c, label, 12, WorkbenchUi.INK);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(c, 5);
        pill.addView(t, lp);
        pill.setOnClickListener(v -> dialog.runAfterDismiss(action));
        return pill;
    }

    private static WorkbenchIcon.Kind iconForQuick(WindowActionSpec.QuickCommand cmd) {
        switch (cmd) {
            case ENLARGE: return WorkbenchIcon.Kind.FULLSCREEN;
            case RESTORE_LAYOUT: return WorkbenchIcon.Kind.COLLAPSE;
            case SLICE: return WorkbenchIcon.Kind.CROP_CAPTURE;
            case RESTORE_SLICE: return WorkbenchIcon.Kind.COLLAPSE;
            case PIN: return WorkbenchIcon.Kind.PIN;
            case OPEN_ON_PHYSICAL:
            default: return WorkbenchIcon.Kind.PHYSICAL_SCREEN;
        }
    }

    private static void runQuick(WindowActionSpec.QuickCommand cmd, Callbacks callbacks) {
        switch (cmd) {
            case ENLARGE:
            case RESTORE_LAYOUT:
                callbacks.toggleEnlarge();
                break;
            case SLICE:
            case RESTORE_SLICE:
                callbacks.toggleSlice();
                break;
            case PIN:
                callbacks.togglePin();
                break;
            case OPEN_ON_PHYSICAL:
                callbacks.openOnPhysical();
                break;
        }
    }

    private static int dp(Context c, float value) {
        return WorkbenchUi.dp(c, value);
    }
}
