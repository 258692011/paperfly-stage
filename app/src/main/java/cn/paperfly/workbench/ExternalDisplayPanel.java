package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.external.ExternalDisplayPreferences;
import cn.paperfly.workbench.model.WorkspaceMode;

/** Bounded settings & mode switcher panel for external monitor projection. */
final class ExternalDisplayPanel {
    interface Actions {
        void onSelectMode(ExternalDisplayPolicy.Mode mode);
        void onSelectDefaultWorkspaceMode(WorkspaceMode mode);
        void onSelectScale(ExternalDisplayPolicy.DisplayScale scale);
        void onSelectActiveAppScale(ExternalDisplayPolicy.AppScalePreset preset);
        void onSelectAspectMode(ExternalDisplayPolicy.AspectMode aspectMode);
        void onSelectSensitivity(float sensitivity);
        void onTogglePrivacyCurtain();
        void onToggleCapFourK(boolean enabled);
        void onToggleNaturalScroll(boolean enabled);
        void onTogglePromptOnConnect(boolean enabled);
    }

    private ExternalDisplayPanel() {}

    static WorkbenchDialog create(Activity activity,
            ExternalDisplayPolicy.DisplayInfo connectedDisplay,
            ExternalDisplayPolicy.Mode activeMode,
            ExternalDisplayPreferences prefs,
            String activeAppName,
            ExternalDisplayPolicy.AppScalePreset activeAppScale,
            boolean privacyCurtainActive,
            Actions actions) {
        boolean connected = connectedDisplay != null;
        String subtitle = connected
                ? "已发现：" + (connectedDisplay.name.isEmpty() ? "外接显示器" : connectedDisplay.name)
                + " · " + connectedDisplay.summary()
                : "通过 USB-C 视频线、HDMI 扩展坞或无线投屏接入显示器";
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "外接显示器", subtitle, 440).panelSurface();
        Context c = dialog.getContext();

        // Status banner
        LinearLayout statusCard = WorkbenchUi.column(c);
        statusCard.setPadding(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 10));
        statusCard.setBackground(WorkbenchUi.touchBorder(c,
                connected ? 0x26E7EEFB : WorkbenchUi.TILE,
                connected ? 0x55E7EEFB : WorkbenchUi.LINE, 14));
        TextView statusTitle = WorkbenchUi.text(c,
                connected ? (activeMode == ExternalDisplayPolicy.Mode.EXTENDED
                        ? "当前状态：扩展大屏投屏中（本机为伴侣控制台）"
                        : "当前状态：已检测到外接显示器（系统镜像中）")
                        : "未检测到独立的扩展显示器",
                13, WorkbenchUi.INK);
        statusTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusCard.addView(statusTitle);
        TextView statusDetail = WorkbenchUi.text(c,
                connected
                        ? "扩展大屏按显示器原生比例 100% 铺满，应用窗口无缝迁移不重启；本机提供精准触控板、中文输入法接力与模拟全键盘。"
                        : "接入支持视频输出的显示器后将自动提示切换；若部分设备默认锁定系统镜像，请先在系统设置中开启扩展/副屏显示。",
                12, WorkbenchUi.MUTED);
        statusDetail.setPadding(0, WorkbenchUi.dp(c, 4), 0, 0);
        statusCard.addView(statusDetail);
        dialog.body.addView(statusCard);

        // Mode switcher
        dialog.body.addView(sectionLabel(c, "投屏模式"));
        LinearLayout modeRow = new LinearLayout(c);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (ExternalDisplayPolicy.Mode mode : new ExternalDisplayPolicy.Mode[] {
                ExternalDisplayPolicy.Mode.EXTENDED, ExternalDisplayPolicy.Mode.MIRROR }) {
            boolean selected = connected && activeMode == mode;
            boolean enabled = connected || mode == ExternalDisplayPolicy.Mode.MIRROR;
            TextView option = segmentButton(c,
                    mode == ExternalDisplayPolicy.Mode.EXTENDED ? "扩展大屏 + 伴侣触控板" : "系统镜像（本机直控）",
                    selected, enabled,
                    () -> dialog.runAfterDismiss(() -> actions.onSelectMode(mode)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 42), 1f);
            if (modeRow.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 8);
            modeRow.addView(option, lp);
        }
        dialog.body.addView(modeRow);

        // External default workspace mode selector (all 7 modes + follow phone)
        dialog.body.addView(sectionLabel(c, "进入外屏默认模式（大屏内仍可随时自由切换全部模式）"));
        WorkspaceMode defaultMode = prefs.externalWorkspaceMode();
        WorkspaceMode[] modeChoices = new WorkspaceMode[] {
                WorkspaceMode.PC_DESKTOP, WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.STAGE, WorkspaceMode.PARALLEL,
                WorkspaceMode.ONE_STEP, null
        };
        String[] modeNames = new String[] {
                "PC 多窗口", "星图白板", "澎湃多分屏", "全景虚拟屏", "台前调度", "平铺多窗", "一步模式", "跟随本机"
        };
        for (int start = 0; start < modeChoices.length; start += 4) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int end = Math.min(modeChoices.length, start + 4);
            for (int i = start; i < end; i++) {
                final WorkspaceMode chosen = modeChoices[i];
                boolean selected = chosen == defaultMode;
                TextView option = segmentButton(c, modeNames[i], selected, true,
                        () -> dialog.runAfterDismiss(() -> actions.onSelectDefaultWorkspaceMode(chosen)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
                if (row.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
                row.addView(option, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            if (start > 0) rowLp.topMargin = WorkbenchUi.dp(c, 6);
            dialog.body.addView(row, rowLp);
        }

        // Desktop scale selector
        dialog.body.addView(sectionLabel(c, "外屏桌面缩放"));
        ExternalDisplayPolicy.DisplayScale currentScale = prefs.displayScale();
        LinearLayout scaleRow = new LinearLayout(c);
        scaleRow.setOrientation(LinearLayout.HORIZONTAL);
        for (ExternalDisplayPolicy.DisplayScale scale : ExternalDisplayPolicy.DisplayScale.values()) {
            boolean selected = scale == currentScale;
            TextView option = segmentButton(c,
                    scale.label + " " + Math.round(scale.factor * 100) + "%",
                    selected, true,
                    () -> dialog.runAfterDismiss(() -> actions.onSelectScale(scale)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 38), 1f);
            if (scaleRow.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
            scaleRow.addView(option, lp);
        }
        dialog.body.addView(scaleRow);

        if (activeAppName != null && !activeAppName.isEmpty()) {
            dialog.body.addView(sectionLabel(c, "当前应用外屏独立缩放 · " + activeAppName));
            ExternalDisplayPolicy.AppScalePreset currentAppScale = activeAppScale == null
                    ? ExternalDisplayPolicy.AppScalePreset.AUTO : activeAppScale;
            LinearLayout appScaleRow = new LinearLayout(c);
            appScaleRow.setOrientation(LinearLayout.HORIZONTAL);
            for (ExternalDisplayPolicy.AppScalePreset preset : ExternalDisplayPolicy.AppScalePreset.values()) {
                TextView option = segmentButton(c, preset.label, preset == currentAppScale, true,
                        () -> dialog.runAfterDismiss(() -> actions.onSelectActiveAppScale(preset)));
                option.setTextSize(11);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
                if (appScaleRow.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 5);
                appScaleRow.addView(option, lp);
            }
            dialog.body.addView(appScaleRow);
        }

        // Universal aspect-ratio / anti-stretch selector
        String aspectHeading = connected && connectedDisplay.hasAnisotropicSignal()
                ? "画面比例校正（检测到非方形像素信号 " + connectedDisplay.signalWidth + "×" + connectedDisplay.signalHeight + "）"
                : "外屏画面比例（防拉伸校正）";
        dialog.body.addView(sectionLabel(c, aspectHeading));
        ExternalDisplayPolicy.AspectMode currentAspect = prefs.aspectMode();
        ExternalDisplayPolicy.AspectMode[] aspectModes = ExternalDisplayPolicy.AspectMode.values();
        for (int rowStart = 0; rowStart < aspectModes.length; rowStart += 3) {
            LinearLayout aspectRow = new LinearLayout(c);
            aspectRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = rowStart; i < Math.min(rowStart + 3, aspectModes.length); i++) {
                final ExternalDisplayPolicy.AspectMode mode = aspectModes[i];
                TextView option = segmentButton(c, mode.label, mode == currentAspect, true,
                        () -> dialog.runAfterDismiss(() -> actions.onSelectAspectMode(mode)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
                if (aspectRow.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 6);
                aspectRow.addView(option, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            if (rowStart > 0) rowLp.topMargin = WorkbenchUi.dp(c, 6);
            dialog.body.addView(aspectRow, rowLp);
        }

        // Touchpad sensitivity selector
        dialog.body.addView(sectionLabel(c, "伴侣触控板灵敏度"));
        float currentSens = prefs.touchpadSensitivity();
        LinearLayout sensRow = new LinearLayout(c);
        sensRow.setOrientation(LinearLayout.HORIZONTAL);
        float[] values = new float[] { 0.85f, 1.15f, 1.55f };
        String[] labels = new String[] { "精细", "标准", "灵敏" };
        for (int i = 0; i < values.length; i++) {
            final float value = values[i];
            boolean selected = Math.abs(currentSens - value) < 0.15f;
            TextView option = segmentButton(c, labels[i], selected, true,
                    () -> dialog.runAfterDismiss(() -> actions.onSelectSensitivity(value)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 38), 1f);
            if (sensRow.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 8);
            sensRow.addView(option, lp);
        }
        dialog.body.addView(sensRow);

        dialog.divider();

        if (connected && activeMode == ExternalDisplayPolicy.Mode.EXTENDED) {
            dialog.switchRow(WorkbenchIcon.Kind.DISPLAY, "外屏隐私遮屏",
                    "暂时隐藏外接显示器内容，工作台应用继续在后台运行",
                    privacyCurtainActive, actions::onTogglePrivacyCurtain);
        }

        boolean cap4k = prefs.capFourKCanvas();
        dialog.switchRow(WorkbenchIcon.Kind.MEMORY, "4K 画布上限保护",
                "外屏超 2K 时应用画布封顶 2K 档，降低显存与发热（推荐）",
                cap4k, () -> actions.onToggleCapFourK(!cap4k));

        boolean natural = prefs.naturalScroll();
        dialog.switchRow(WorkbenchIcon.Kind.SWITCH_MODE, "自然双指滚动",
                "内容跟随手指方向滚动，关闭后切换为传统滚轮方向",
                natural, () -> actions.onToggleNaturalScroll(!natural));

        boolean prompt = prefs.promptOnConnect();
        dialog.switchRow(WorkbenchIcon.Kind.DISPLAY, "接入外屏自动提示",
                "检测到外接显示器接入时弹出快速切换提示",
                prompt, () -> actions.onTogglePromptOnConnect(!prompt));

        return dialog;
    }

    private static TextView sectionLabel(Context c, String text) {
        TextView tv = WorkbenchUi.text(c, text, 12, WorkbenchUi.MUTED);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6));
        return tv;
    }

    private static TextView segmentButton(Context c, String label, boolean selected, boolean enabled, Runnable onClick) {
        TextView tv = WorkbenchUi.text(c, label, 12, selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(WorkbenchUi.touchBorder(c,
                selected ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                selected ? 0x66FFFFFF : WorkbenchUi.LINE, 12));
        tv.setEnabled(enabled);
        tv.setAlpha(enabled ? 1f : 0.4f);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }
}
