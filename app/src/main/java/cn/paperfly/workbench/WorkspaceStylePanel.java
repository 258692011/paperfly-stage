package cn.paperfly.workbench;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.function.Consumer;

/** Streamlined background & fine-tuning panel with explicit region grouping and return-to-parent flow. */
final class WorkspaceStylePanel {
    private static final int[][] PALETTES = {
            {0xff141d2b, 0xff274049, 0xff162131},
            {0xff202124, 0xff202124, 0xff202124},
            {0xff122b25, 0xff345b45, 0xff152a22},
            {0xff665e55, 0xff665e55, 0xff665e55},
            {0xff201b38, 0xff514466, 0xff211d34}
    };

    static void show(Activity activity, View anchor, WorkspaceStyle value, Consumer<Dialog> show,
                     Consumer<WorkspaceStyle> apply, Runnable image, Runnable onBack, String backLabel,
                     boolean lighter, Consumer<Boolean> setLighter) {
        String parentTitle = (backLabel == null || backLabel.isEmpty()) ? "主菜单" : backLabel;
        WorkbenchDialog dialog = new WorkbenchDialog(activity,
                "背景与壁纸",
                null,
                460).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction(parentTitle, onBack);
        Context c = dialog.getContext();

        // Group 1: Background & wallpaper
        LinearLayout bgGroup = dialog.settingsCard();
        BackgroundChoices backgrounds = new BackgroundChoices(c, value, selected -> {
            int[] colors = selected < 2
                    ? new int[]{value.backgroundStart, value.backgroundMiddle, value.backgroundEnd}
                    : PALETTES[selected - 2];
            apply.accept(selected == 0 ? value : value.withBackground(colors[0], colors[1], colors[2], "", selected == 1));
        });
        backgrounds.setPadding(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 12),
                WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 4));
        bgGroup.addView(backgrounds, new LinearLayout.LayoutParams(-1, -2));
        dialog.groupDivider(bgGroup);
        dialog.settingsRow(bgGroup, WorkbenchIcon.Kind.IMAGE, "选择背景图片", null,
                null, false, true, true, true, image);
        dialog.switchRowLive(bgGroup, WorkbenchIcon.Kind.APPEARANCE, "减轻桌面壁纸遮罩",
                null, lighter, false, setLighter);
        show.accept(dialog);
    }

    private static final class BackgroundChoices extends LinearLayout {
        int selected;
        final View[] options = new View[7];

        BackgroundChoices(Context c, WorkspaceStyle style, java.util.function.IntConsumer changed) {
            super(c);
            setOrientation(VERTICAL);
            String[] names = {"原背景", "桌面壁纸", "深海", "石墨", "森林", "暖灰", "紫夜"};
            for (int start = 0; start < 7; start += 3) {
                LinearLayout row = new LinearLayout(c);
                LayoutParams rl = new LayoutParams(-1, -2);
                rl.bottomMargin = WorkbenchUi.dp(c, 8);
                addView(row, rl);
                for (int col = 0; col < 3; col++) {
                    int index = start + col;
                    LayoutParams lp = new LayoutParams(0, WorkbenchUi.dp(c, 60), 1);
                    if (col > 0) lp.leftMargin = WorkbenchUi.dp(c, 8);
                    if (index >= 7) {
                        row.addView(new View(c), lp);
                        continue;
                    }
                    LinearLayout tile = WorkbenchUi.column(c);
                    tile.setGravity(Gravity.CENTER);
                    tile.setContentDescription(names[index] + "背景");
                    tile.setFocusable(true);
                    int[] colors = index == 0
                            ? new int[]{style.backgroundStart, style.backgroundMiddle, style.backgroundEnd}
                            : index == 1 ? new int[]{0xff5bbba8, 0xff567cba, 0xff9c71b6} : PALETTES[index - 2];
                    View swatch = new View(c);
                    GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
                    gradient.setCornerRadius(WorkbenchUi.dp(c, 5));
                    swatch.setBackground(gradient);
                    tile.addView(swatch, new LayoutParams(WorkbenchUi.dp(c, 38), WorkbenchUi.dp(c, 18)));
                    TextView label = WorkbenchUi.text(c, names[index], 12, WorkbenchUi.INK);
                    label.setGravity(Gravity.CENTER);
                    label.setPadding(0, WorkbenchUi.dp(c, 6), 0, 0);
                    tile.addView(label);
                    row.addView(tile, lp);
                    options[index] = tile;
                    tile.setOnClickListener(v -> { select(index); changed.accept(index); });
                }
            }
            select(0);
        }

        void select(int value) {
            selected = value;
            for (int i = 0; i < options.length; i++) {
                GradientDrawable bg = WorkbenchUi.shape(getContext(), i == selected ? 0x26ffffff : WorkbenchUi.TILE, 14);
                bg.setStroke(WorkbenchUi.dp(getContext(), i == selected ? 1.5f : .75f),
                        i == selected ? WorkbenchUi.ACCENT : WorkbenchUi.LINE);
                options[i].setBackground(bg);
                options[i].setSelected(i == selected);
            }
        }
    }
}
