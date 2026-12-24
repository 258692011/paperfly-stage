package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.List;
import java.util.function.Consumer;

/** Unified mode picker panel presented from the top control strip and stage menu. */
final class StageModePanel {
    private StageModePanel() {}

    static WorkbenchIcon.Kind iconFor(WorkspaceMode mode) {
        if (mode == null) return WorkbenchIcon.Kind.SIDEBAR;
        switch (mode) {
            case PARALLEL: return WorkbenchIcon.Kind.MULTITASK;
            case WORKBENCH_WINDOWS: return WorkbenchIcon.Kind.FREEFORM_WINDOWS;
            case OPEN_CANVAS: return WorkbenchIcon.Kind.OPEN_CANVAS;
            case ONE_STEP: return WorkbenchIcon.Kind.ONE_STEP;
            case SPATIAL_CANVAS: return WorkbenchIcon.Kind.SPATIAL_CANVAS;
            case PC_DESKTOP: return WorkbenchIcon.Kind.PC_DESKTOP;
            case STAGE:
            default: return WorkbenchIcon.Kind.SIDEBAR;
        }
    }

    static WorkbenchDialog create(Activity activity, View anchor, WorkspaceMode currentMode,
                                  Consumer<WorkspaceMode> onSelect) {
        return create(activity, anchor, currentMode, onSelect, null);
    }

    static WorkbenchDialog create(Activity activity, View anchor, WorkspaceMode currentMode,
                                  Consumer<WorkspaceMode> onSelect, Runnable onBack) {
        WorkspaceMode active = WorkspaceModeSpec.resolveAvailable(currentMode);
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "切换工作台模式",
                "切换时保留所有运行中的应用，不重启窗口", 390);
        if (onBack != null) {
            dialog.panelSurface().backAction("主菜单", onBack);
        } else {
            dialog.menuSurface();
        }
        if (anchor != null) dialog.anchoredTo(anchor);
        Context c = dialog.getContext();
        List<WorkspaceModeSpec> specs = WorkspaceModeSpec.availableSpecs();
        for (int i = 0; i < specs.size(); i++) {
            WorkspaceModeSpec spec = specs.get(i);
            boolean selected = spec.mode == active;
            LinearLayout card = buildModeCard(c, spec, selected);
            card.setOnClickListener(v -> {
                if (selected) {
                    if (onBack != null) dialog.runAfterDismiss(onBack);
                    else dialog.dismiss();
                } else {
                    dialog.runAfterDismiss(() -> onSelect.accept(spec.mode));
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = WorkbenchUi.dp(c, 8);
            dialog.body.addView(card, lp);
        }
        return dialog;
    }

    private static LinearLayout buildModeCard(Context c, WorkspaceModeSpec spec, boolean selected) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(WorkbenchUi.dp(c, 64));
        row.setPadding(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 10));
        row.setBackground(WorkbenchUi.touchBorder(c,
                selected ? 0x28ffffff : WorkbenchUi.TILE,
                selected ? 0x66ffffff : WorkbenchUi.LINE, 16));
        row.setFocusable(true);
        row.setSelected(selected);
        row.setContentDescription(spec.label + "，" + (selected ? "当前模式，" : "") + spec.description);

        FrameLayout iconBox = new FrameLayout(c);
        iconBox.setBackground(WorkbenchUi.shape(c,
                selected ? WorkbenchUi.ACCENT : 0x1affffff, 12));
        ImageView icon = WorkbenchUi.icon(c, iconFor(spec.mode),
                selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.ACCENT);
        iconBox.addView(icon, new FrameLayout.LayoutParams(
                WorkbenchUi.dp(c, 20), WorkbenchUi.dp(c, 20), Gravity.CENTER));
        row.addView(iconBox, new LinearLayout.LayoutParams(
                WorkbenchUi.dp(c, 40), WorkbenchUi.dp(c, 40)));

        LinearLayout texts = WorkbenchUi.column(c);
        LinearLayout titleRow = new LinearLayout(c);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = WorkbenchUi.text(c, spec.label, 14, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        titleRow.addView(title);

        TextView badge = WorkbenchUi.text(c, spec.capacityBadge, 11,
                selected ? WorkbenchUi.ACCENT : WorkbenchUi.MUTED);
        badge.setPadding(WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 2));
        badge.setBackground(WorkbenchUi.shape(c, selected ? 0x28ffffff : 0x14ffffff, 99));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
        badgeLp.leftMargin = WorkbenchUi.dp(c, 8);
        titleRow.addView(badge, badgeLp);
        texts.addView(titleRow);

        TextView desc = WorkbenchUi.text(c, spec.description, 12, WorkbenchUi.MUTED);
        desc.setMaxLines(2);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
        descLp.topMargin = WorkbenchUi.dp(c, 3);
        texts.addView(desc, descLp);

        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, -2, 1f);
        textLp.leftMargin = WorkbenchUi.dp(c, 12);
        textLp.rightMargin = WorkbenchUi.dp(c, 8);
        row.addView(texts, textLp);

        if (selected) {
            ImageView check = WorkbenchUi.icon(c, WorkbenchIcon.Kind.CHECK, WorkbenchUi.ACCENT);
            row.addView(check, new LinearLayout.LayoutParams(
                    WorkbenchUi.dp(c, 18), WorkbenchUi.dp(c, 18)));
        }
        return row;
    }
}
