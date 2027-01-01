package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Minimalist anchored menus for HyperOS-style horizontal multi-split:
 * - Per-window floating three-dot menu (independent width presets, reorder left/right, focus, close).
 * - Ribbon-wide arrangement menu (standard 3-up columns, fit evenly, add app).
 */
final class HyperArrangePanel {
    interface RibbonActions {
        void resetUniformColumns();
        void fitEvenly();
        void addApp();
        default void setLandscapeVertical(boolean vertical) {}
    }

    private HyperArrangePanel() {}

    static WorkbenchDialog arrangeMenu(Activity activity, View anchor, int totalCount,
                                       int onScreenCount, RibbonActions actions) {
        return arrangeMenu(activity, anchor, totalCount, onScreenCount, true, false, actions);
    }

    static WorkbenchDialog arrangeMenu(Activity activity, View anchor, int totalCount,
                                       int onScreenCount, boolean landscape,
                                       boolean landscapeVertical, RibbonActions actions) {
        boolean vertical = landscape && landscapeVertical;
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "整理连排", null, 360).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (landscape) {
            addAxisToggle(dialog, landscapeVertical, actions);
        }
        dialog.row(WorkbenchIcon.Kind.PLUS, totalCount == 1 ? "添加第二个应用" : "添加应用",
                totalCount == 1
                        ? (vertical ? "在当前应用下方加入，点边缘快速切换" : "与当前应用左右分屏")
                        : "也可从 Dock 拖到分隔条插入",
                false, false, actions::addApp);
        if (totalCount >= 2) {
            dialog.row(WorkbenchIcon.Kind.FREEFORM_WINDOWS,
                    vertical ? "恢复默认主窗高度" : (totalCount == 2 ? "恢复左右分屏" : "恢复默认列宽"),
                    vertical ? "主窗 84% 高，上下露出相邻边缘" : null,
                    false, false, actions::resetUniformColumns);
        }
        if (totalCount >= 2 && (vertical || totalCount > 2)) {
            dialog.row(WorkbenchIcon.Kind.LAYOUT_GRID, "平铺适应当前屏幕",
                    vertical ? "将应用均分排入当前屏幕高度" : "将应用均分排入当前屏幕宽度",
                    false, false, actions::fitEvenly);
        }
        return dialog;
    }

    private static void addAxisToggle(WorkbenchDialog dialog, boolean landscapeVertical, RibbonActions actions) {
        Context c = dialog.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        box.setBackground(WorkbenchUi.groupCard(c, 13));
        box.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 8));
        TextView heading = WorkbenchUi.text(c, "横屏排列方向（竖屏保持左右）", 10, WorkbenchUi.MUTED);
        heading.setPadding(WorkbenchUi.dp(c, 2), 0, 0, WorkbenchUi.dp(c, 6));
        box.addView(heading);

        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBaselineAligned(false);
        addWidthPreset(dialog, bar, "左右连排", "并排对照", !landscapeVertical,
                () -> actions.setLandscapeVertical(false));
        addWidthPreset(dialog, bar, "上下连排", "横屏游戏秒切", landscapeVertical,
                () -> actions.setLandscapeVertical(true));
        box.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = WorkbenchUi.dp(c, 8);
        dialog.body.addView(box, lp);
    }

    private static void addWidthPreset(WorkbenchDialog dialog, LinearLayout parent,
                                       String label, String pct, boolean highlighted, Runnable action) {
        Context c = dialog.getContext();
        LinearLayout tile = WorkbenchUi.column(c);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 10));
        tile.setBackground(WorkbenchUi.touchBorder(c,
                highlighted ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                highlighted ? 0x66ffffff : WorkbenchUi.LINE, 14));
        tile.setFocusable(true);
        tile.setContentDescription(label + " " + pct);
        TextView title = WorkbenchUi.text(c, label, 12, highlighted ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        tile.addView(title);
        TextView sub = WorkbenchUi.text(c, pct, 11, highlighted ? 0xb3121418 : WorkbenchUi.MUTED);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = WorkbenchUi.dp(c, 3);
        tile.addView(sub, subLp);
        tile.setOnClickListener(v -> dialog.runAfterDismiss(action));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 58), 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
        parent.addView(tile, lp);
    }
}
