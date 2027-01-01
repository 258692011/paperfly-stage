package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.FloatingHubConfig.SwitchModeBehavior;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Only settings used by the fixed rail pair and the three edge shortcuts. */
final class FloatingHubEditor {
    private FloatingHubEditor() {}

    static WorkbenchDialog create(Activity activity, View anchor,
                                  Supplier<FloatingHubConfig> current, Supplier<String> liveLocation,
                                  Consumer<FloatingHubConfig> onChange, Runnable onBack,
                                  Supplier<Boolean> horizontal, Consumer<Boolean> setHorizontal) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "贴边把手与胶囊", null, 380)
                .panelSurface().backAction("全部设置", onBack);
        Context c = dialog.getContext();
        LinearLayout body = dialog.body;
        FloatingHubConfig cfg = current.get();
        TextView location = WorkbenchUi.text(c, liveLocation.get(), 13, WorkbenchUi.MUTED);
        body.addView(location);
        section(body, "平铺、连排、全景和无限屏的把手位置");
        body.addView(new WorkbenchUi.Choices(c, new String[]{"左侧", "右侧"}, cfg.dockedRight ? 1 : 0, i -> {
            FloatingHubConfig latest = current.get();
            onChange.accept(latest.withPosition(i == 1, latest.verticalFraction));
            location.setText(liveLocation.get());
        }));
        section(body, "向内拉出快捷键");
        body.addView(new WorkbenchUi.Choices(c, new String[]{"竖排", "横排"}, horizontal.get() ? 1 : 0,
                i -> setHorizontal.accept(i == 1)));
        section(body, "切换模式键");
        boolean quick = cfg.switchModeBehavior == SwitchModeBehavior.QUICK_SWITCH;
        LinearLayout sequence = WorkbenchUi.column(c);
        body.addView(new WorkbenchUi.Choices(c, new String[]{"按顺序切换", "打开模式菜单"}, quick ? 0 : 1, i -> {
            onChange.accept(current.get().withSwitchModeBehavior(i == 0
                    ? SwitchModeBehavior.QUICK_SWITCH : SwitchModeBehavior.PICKER_MENU));
            sequence.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        }));
        sequence.setVisibility(quick ? View.VISIBLE : View.GONE);
        body.addView(sequence);
        TextView hint = section(sequence, "切换顺序 · 至少选择两项");
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        List<Runnable> refresh = new ArrayList<>();
        for (WorkspaceModeSpec mode : WorkspaceModeSpec.availableSpecs()) {
            TextView item = WorkbenchUi.text(c, mode.label, 14, WorkbenchUi.INK);
            item.setGravity(android.view.Gravity.CENTER);
            sequence.addView(item, -1, WorkbenchUi.dp(c, 40));
            WorkbenchUi.space(sequence, 4);
            refresh.add(() -> {
                int index = current.get().quickSwitchIndex(mode.mode);
                item.setSelected(index >= 0);
                item.setText(index < 0 ? mode.label : (index + 1) + "  " + mode.label);
                item.setBackground(WorkbenchUi.option(c, index >= 0, 10));
            });
            item.setOnClickListener(v -> {
                FloatingHubConfig latest = current.get();
                FloatingHubConfig next = latest.toggleQuickSwitchMode(mode.mode);
                if (next == latest) {
                    hint.setText("请先添加其他模式");
                    return;
                }
                onChange.accept(next);
                hint.setText("切换顺序 · 至少选择两项");
                refresh.forEach(Runnable::run);
            });
        }
        refresh.forEach(Runnable::run);
        return dialog;
    }

    private static TextView section(LinearLayout body, String title) {
        WorkbenchUi.space(body, 12);
        TextView label = WorkbenchUi.text(body.getContext(), title, 13, WorkbenchUi.MUTED);
        body.addView(label);
        WorkbenchUi.space(body, 6);
        return label;
    }
}
