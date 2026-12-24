package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/** Structured touch-gesture and hardware-keyboard shortcuts reference panel with keycap badges. */
final class ShortcutsPanel {
    private ShortcutsPanel() {}

    static void show(Activity activity, boolean gesturesEnabled, Runnable toggleGestures, Consumer<android.app.Dialog> show) {
        show(activity, null, gesturesEnabled, enabled -> toggleGestures.run(), show, null);
    }

    static void show(Activity activity, View anchor, boolean gesturesEnabled, Consumer<Boolean> setGestures,
                     Consumer<android.app.Dialog> show, Runnable onBack) {
        show(activity, anchor, gesturesEnabled, setGestures, show, onBack, "全部设置");
    }

    static void show(Activity activity, View anchor, boolean gesturesEnabled, Consumer<Boolean> setGestures,
                     Consumer<android.app.Dialog> show, Runnable onBack, String backLabel) {
        String parentTitle = (backLabel == null || backLabel.isEmpty()) ? "全部设置" : backLabel;
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "手势与快捷键",
                "触控手势与外接键盘", 480).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction(parentTitle, onBack);
        Context c = dialog.getContext();

        LinearLayout toggleGroup = dialog.settingsGroup("手势开关", "全局触控");
        dialog.switchRowLive(toggleGroup, WorkbenchIcon.Kind.SHORTCUT, "多指全局手势",
                "四指/五指横滑切窗、捏合回桌面",
                gesturesEnabled, true, checked -> {
                    if (setGestures != null) setGestures.accept(checked);
                });
        dialog.settingsRow(toggleGroup, WorkbenchIcon.Kind.SHORTCUT, "外部手势 / URL 调用",
                "复制 paperfly:// 链接，供第三方手势软件调用",
                null, false, true, false, true,
                () -> UrlSchemePanel.show(activity, null, show));

        LinearLayout gestures = dialog.settingsGroup("触控与控件手势", "按屏幕区域");
        gestureRow(c, gestures, "贴边银条 · 轻点 / 向内轻滑", "展开悬浮胶囊，向边缘推回收起", true);
        gestureRow(c, gestures, "银条或按钮 · 长按", "拖动调高度或换边，原地松手编辑按钮", true);
        gestureRow(c, gestures, "澎湃分屏 · 轻点银条再按住", "横向滑动快速切窗", true);
        gestureRow(c, gestures, "窗口顶边三点 · 轻点", "打开当前单窗菜单；拖动可调换或移窗", true);
        gestureRow(c, gestures, "分隔条 · 轻点 / 拖动", "轻点管理相邻双窗；拖动实时调比例", true);
        gestureRow(c, gestures, "Dock 图标 · 长按 / 向上拖", "管理应用或拖入分屏与替换格位", true);
        gestureRow(c, gestures, "四指 / 五指横滑与捏合", "切换相邻应用窗口或回到系统桌面", false);

        LinearLayout keys = dialog.settingsGroup("外接键盘快捷键", "实体键盘");
        shortcutRow(c, keys, "切换到下一个窗口", new String[]{"Alt", "Tab"}, true);
        shortcutRow(c, keys, "切换到上一个窗口", new String[]{"Alt", "Shift", "Tab"}, true);
        shortcutRow(c, keys, "显示 / 隐藏 Dock 栏", new String[]{"Ctrl", "Alt", "D"}, true);
        shortcutRow(c, keys, "添加应用到工作台", new String[]{"Ctrl", "Alt", "N"}, false);

        dialog.action(onBack != null ? "返回" + parentTitle : "完成", false, () -> {
            if (onBack != null) dialog.runAfterDismiss(onBack);
            else dialog.dismiss();
        });
        show.accept(dialog);
    }

    private static void gestureRow(Context c, LinearLayout parent, String gesture, String effect, boolean divider) {
        LinearLayout row = WorkbenchUi.column(c);
        row.setPadding(WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 11));
        TextView title = WorkbenchUi.text(c, gesture, 14, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(title);
        TextView desc = WorkbenchUi.text(c, effect, 12, WorkbenchUi.MUTED_READABLE);
        desc.setPadding(0, WorkbenchUi.dp(c, 4), 0, 0);
        desc.setLineSpacing(0f, 1.2f);
        row.addView(desc);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        if (divider) addHairline(c, parent);
    }

    private static void shortcutRow(Context c, LinearLayout parent, String action, String[] caps, boolean divider) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(WorkbenchUi.dp(c, 48));
        row.setPadding(WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 8));
        TextView title = WorkbenchUi.text(c, action, 14, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout capRow = new LinearLayout(c);
        capRow.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < caps.length; i++) {
            if (i > 0) {
                TextView plus = WorkbenchUi.text(c, "+", 12, WorkbenchUi.MUTED_READABLE);
                plus.setPadding(WorkbenchUi.dp(c, 4), 0, WorkbenchUi.dp(c, 4), 0);
                capRow.addView(plus);
            }
            TextView cap = WorkbenchUi.text(c, caps[i], 12, WorkbenchUi.ACCENT);
            cap.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            cap.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 4));
            android.graphics.drawable.GradientDrawable capBg = WorkbenchUi.shape(c, WorkbenchUi.TILE, 7);
            capBg.setStroke(Math.max(1, WorkbenchUi.dp(c, 1)), WorkbenchUi.RIM);
            cap.setBackground(capBg);
            capRow.addView(cap);
        }
        row.addView(capRow);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        if (divider) addHairline(c, parent);
    }

    private static void addHairline(Context c, LinearLayout parent) {
        View line = new View(c);
        line.setBackgroundColor(WorkbenchUi.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, WorkbenchUi.dp(c, .65f)));
        lp.setMargins(WorkbenchUi.dp(c, 12), 0, WorkbenchUi.dp(c, 12), 0);
        parent.addView(line, lp);
    }
}
