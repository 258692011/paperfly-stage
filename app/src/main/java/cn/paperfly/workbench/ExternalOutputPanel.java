package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.model.OutputChoice;
import java.util.List;
import java.util.function.Consumer;

/** Physical output choices. A preferred strategy and the signal actually in use can differ. */
final class ExternalOutputPanel {
    private ExternalOutputPanel() {}

    static WorkbenchDialog create(Activity activity, DisplayInfo info, DisplayInfo baseline, OutputChoice selected,
                                  Runnable calibrate,
                                  Consumer<OutputChoice> onSelect, Runnable back) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "分辨率与刷新率",
                "当前输出 " + info.signalLabel(), 460).panelSurface();
        dialog.backAction("外接显示器", back);

        Context c = dialog.getContext();
        TextView hint = WorkbenchUi.text(c,
                "切换时外屏可能短暂黑屏。请在手机上确认，超时自动恢复。高刷更耗电，实际输出由系统决定。",
                13, WorkbenchUi.MUTED_READABLE);
        hint.setLineSpacing(0f, 1.2f);
        int inset = WorkbenchUi.dp(c, 4);
        hint.setPadding(inset, 0, inset, 0);
        dialog.body.addView(hint);

        LinearLayout presets = dialog.settingsGroup("输出方式", null);
        DisplayModeInfo automatic = ExternalOutputTrial.recommend(baseline, info, false);
        DisplayModeInfo fast = ExternalOutputTrial.recommend(baseline, info, true);
        option(dialog, presets, WorkbenchIcon.Kind.DISPLAY, "自动适配",
                automatic == null ? "使用系统提供的信号" : "匹配屏幕比例，推荐 " + modeSignal(automatic),
                OutputChoice.AUTO, OutputChoice.AUTO.equals(selected), true, onSelect);
        option(dialog, presets, WorkbenchIcon.Kind.LIVE, "高刷优先",
                fast == null ? "使用系统提供的信号" : "优先选择高刷新率，目标 " + modeSignal(fast),
                OutputChoice.HIGH_REFRESH, OutputChoice.HIGH_REFRESH.equals(selected), true, onSelect);
        option(dialog, presets, WorkbenchIcon.Kind.SLIDERS, "跟随系统",
                "由系统选择分辨率和刷新率",
                OutputChoice.SYSTEM, OutputChoice.SYSTEM.equals(selected), true, onSelect);
        dialog.settingsRow(presets, WorkbenchIcon.Kind.DISPLAY, "外屏黑边校准",
                "画布 " + info.width + "×" + info.height + " · 检查或恢复有线外屏的画布",
                null, false, true, false, true, calibrate);

        List<DisplayModeInfo> modes = ExternalDisplayPolicy.outputModes(info);
        if (!modes.isEmpty()) {
            LinearLayout manual = dialog.settingsGroup("手动选择", modes.size() + " 档");
            for (int i = 0; i < modes.size(); i++) {
                DisplayModeInfo mode = modes.get(i);
                boolean active = matches(mode, info.signalWidth, info.signalHeight, info.refreshRate);
                boolean chosen = selected != null && selected.kind == OutputChoice.Kind.MANUAL
                        && matches(mode, selected.width, selected.height, selected.refreshRate);
                String detail = Math.round(mode.refreshRate) + " Hz · "
                        + ExternalDisplayPolicy.aspectLabel(mode.width, mode.height)
                        + (active ? " · 当前输出" : "");
                option(dialog, manual, null, mode.width + "×" + mode.height, detail,
                        OutputChoice.manual(mode.width, mode.height, mode.refreshRate),
                        chosen, i + 1 < modes.size(), onSelect);
            }
        }
        return dialog;
    }

    private static boolean matches(DisplayModeInfo mode, int width, int height, float refreshRate) {
        return mode.width == width && mode.height == height
                && Math.round(mode.refreshRate) == Math.round(refreshRate);
    }

    private static void option(WorkbenchDialog dialog, LinearLayout group, WorkbenchIcon.Kind icon,
                               String title, String detail, OutputChoice choice, boolean chosen,
                               boolean divider, Consumer<OutputChoice> onSelect) {
        LinearLayout row = dialog.settingsRow(group, icon, title, detail, chosen ? "已选" : null,
                chosen, false, divider, true, () -> onSelect.accept(choice));
        row.setSelected(chosen);
        row.setContentDescription(title + "，" + detail);
    }

    static String modeSignal(DisplayModeInfo mode) {
        return signal(mode.width, mode.height, mode.refreshRate);
    }

    private static String signal(int width, int height, float refreshRate) {
        String hz = Float.isFinite(refreshRate) && refreshRate >= 1f ? " · " + Math.round(refreshRate) + " Hz" : "";
        return width + "×" + height + hz;
    }
}
