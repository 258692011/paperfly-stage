package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.external.ExternalDisplayPreferences;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Unified settings & mode switcher panel for external monitor projection.
 * Uses grouped cards, frameless segmented tracks, in-place live toggles (no unexpected dismissal),
 * and full breadcrumb back navigation.
 */
final class ExternalDisplayPanel {
    interface Actions {
        void onOutputMode();
        void onTrackpad();
        void onSelectMode(ExternalDisplayPolicy.Mode mode);
        void onSelectDefaultWorkspaceMode(WorkspaceMode mode);
        void onSelectScale(ExternalDisplayPolicy.DisplayScale scale);
        void onSelectActiveAppScale(ExternalDisplayPolicy.AppScalePreset preset);
        void onSelectAspectMode(ExternalDisplayPolicy.AspectMode aspectMode);
        void onSelectSensitivity(float sensitivity);
        void onTogglePrivacyCurtain();
        default void onSetPrivacyCurtain(boolean enabled) { onTogglePrivacyCurtain(); }
        void onToggleCapFourK(boolean enabled);
        void onToggleNaturalScroll(boolean enabled);
        void onTogglePromptOnConnect(boolean enabled);
    }

    private static final Object PRIVACY_SWITCH_TAG = new Object();
    private static final Object PRIVACY_SYNCING_TAG = new Object();

    private ExternalDisplayPanel() {}

    static void syncPrivacyCurtain(WorkbenchDialog dialog, boolean enabled) {
        if (dialog == null) return;
        View v = dialog.findPanelViewWithTag(PRIVACY_SWITCH_TAG);
        if (!(v instanceof android.widget.Switch)) return;
        android.widget.Switch sw = (android.widget.Switch) v;
        if (sw.isChecked() == enabled) return;
        sw.setTag(R.id.stage_direct_style, PRIVACY_SYNCING_TAG);
        try {
            sw.setChecked(enabled);
        } finally {
            sw.setTag(R.id.stage_direct_style, null);
        }
    }

    static WorkbenchDialog create(Activity activity,
            ExternalDisplayPolicy.DisplayInfo connectedDisplay,
            ExternalDisplayPolicy.Mode activeMode,
            ExternalDisplayPreferences prefs,
            String activeAppName,
            ExternalDisplayPolicy.AppScalePreset activeAppScale,
            boolean privacyCurtainActive,
            Actions actions) {
        return create(activity, null, connectedDisplay, activeMode, prefs, activeAppName, activeAppScale,
                privacyCurtainActive, actions, null);
    }

    static WorkbenchDialog create(Activity activity,
            View anchor,
            ExternalDisplayPolicy.DisplayInfo connectedDisplay,
            ExternalDisplayPolicy.Mode activeMode,
            ExternalDisplayPreferences prefs,
            String activeAppName,
            ExternalDisplayPolicy.AppScalePreset activeAppScale,
            boolean privacyCurtainActive,
            Actions actions,
            Runnable onBack) {
        boolean connected = connectedDisplay != null;
        boolean extended = connected && activeMode == ExternalDisplayPolicy.Mode.EXTENDED;
        String subtitle = connected
                ? (connectedDisplay.name.isEmpty() ? "已连接外屏" : connectedDisplay.name)
                + (extended ? "" : " · " + connectedDisplay.signalLabel())
                : "通过 USB-C 视频线、HDMI 扩展坞或无线投屏接入显示器";
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "外接显示器", subtitle, 460).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction("全部设置", onBack);
        Context c = dialog.getContext();

        // Status banner
        LinearLayout statusCard = WorkbenchUi.column(c);
        statusCard.setPadding(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 11));
        statusCard.setBackground(WorkbenchUi.touchBorder(c,
                connected ? WorkbenchUi.SCOPE_BG : WorkbenchUi.GROUP_CARD,
                connected ? 0x667bc9f0 : WorkbenchUi.LINE, 15));
        TextView statusTitle = WorkbenchUi.text(c,
                connected ? (extended ? "正在扩展大屏" : "正在使用系统镜像")
                        : "未检测到独立的扩展显示器",
                14, WorkbenchUi.INK);
        statusTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusCard.addView(statusTitle);
        TextView statusDetail = WorkbenchUi.text(c,
                connected
                        ? (extended ? "外屏有黑边时，可在「分辨率与刷新率」中查看可用的校准和输出选项。"
                                : "切换到「扩展大屏」后，可调整外屏分辨率和刷新率，用手机控制光标和输入文字。")
                        : "接入支持视频输出的显示器后可切换投屏模式。若系统锁定镜像，请先在系统设置中开启副屏扩展。",
                12, WorkbenchUi.MUTED_READABLE);
        statusDetail.setPadding(0, WorkbenchUi.dp(c, 4), 0, 0);
        statusDetail.setLineSpacing(0f, 1.2f);
        statusCard.addView(statusDetail);
        dialog.body.addView(statusCard);

        LinearLayout controls = dialog.settingsGroup(extended ? "显示与操控" : "伴侣触控板", null);
        if (extended) {
            dialog.settingsRow(controls, WorkbenchIcon.Kind.DISPLAY, "分辨率与刷新率",
                    "当前输出 " + connectedDisplay.signalLabel(),
                    null, true, true, true, true, actions::onOutputMode);
        }
        dialog.settingsRow(controls, WorkbenchIcon.Kind.SHORTCUT, "触控板手势",
                "三指拖移、捏合缩放、轻扫快捷操作与纯触控板",
                prefs.trackpad().preset.label, true, true, false, true, actions::onTrackpad);

        // Group 1: Projection & Default Mode
        LinearLayout modeGroup = dialog.settingsGroup("投屏与默认模式", "外接显示");
        LinearLayout modePad = paddedColumn(c);
        modePad.addView(fieldTitle(c, "投屏模式（切换会重置宿主显示）", false));
        LinearLayout modeTrack = buildTrack(c);
        for (ExternalDisplayPolicy.Mode mode : new ExternalDisplayPolicy.Mode[] {
                ExternalDisplayPolicy.Mode.EXTENDED, ExternalDisplayPolicy.Mode.MIRROR }) {
            boolean selected = connected && activeMode == mode;
            boolean enabled = connected || mode == ExternalDisplayPolicy.Mode.MIRROR;
            TextView option = buildSegOption(c,
                    mode == ExternalDisplayPolicy.Mode.EXTENDED ? "扩展大屏 + 触控板" : "系统镜像（本机直控）",
                    selected, enabled);
            option.setOnClickListener(v -> {
                if (selected) return;
                dialog.runAfterDismiss(() -> actions.onSelectMode(mode));
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 38), 1f);
            if (modeTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            modeTrack.addView(option, lp);
        }
        modePad.addView(modeTrack);

        modePad.addView(fieldTitle(c, "进入外屏默认模式（大屏内仍可随时切换）", true));
        WorkspaceMode[] defaultModeState = { prefs.externalWorkspaceMode() };
        WorkspaceMode[] modeChoices = new WorkspaceMode[] {
                WorkspaceMode.PC_DESKTOP, WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.STAGE, WorkspaceMode.PARALLEL,
                WorkspaceMode.ONE_STEP, null
        };
        String[] modeNames = new String[] {
                "PC 多窗口", "星图白板", "澎湃分屏", "全景屏", "台前调度", "平铺多窗", "一步模式", "跟随本机"
        };
        List<TextView> modeButtons = new ArrayList<>();
        Runnable syncModeButtons = () -> {
            for (int i = 0; i < modeButtons.size(); i++) {
                applySegState(c, modeButtons.get(i), modeChoices[i] == defaultModeState[0], true);
            }
        };
        for (int start = 0; start < modeChoices.length; start += 4) {
            LinearLayout rowTrack = buildTrack(c);
            int end = Math.min(modeChoices.length, start + 4);
            for (int i = start; i < end; i++) {
                final WorkspaceMode chosen = modeChoices[i];
                TextView option = buildSegOption(c, modeNames[i], chosen == defaultModeState[0], true);
                option.setOnClickListener(v -> {
                    defaultModeState[0] = chosen;
                    syncModeButtons.run();
                    actions.onSelectDefaultWorkspaceMode(chosen);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
                if (rowTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
                rowTrack.addView(option, lp);
                modeButtons.add(option);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            if (start > 0) rowLp.topMargin = WorkbenchUi.dp(c, 6);
            modePad.addView(rowTrack, rowLp);
        }
        modeGroup.addView(modePad, new LinearLayout.LayoutParams(-1, -2));

        // Group 2: Scale, Aspect Ratio & Touchpad (all live in-place)
        LinearLayout displayGroup = dialog.settingsGroup("缩放、比例与触控板", "实时生效");
        LinearLayout dispPad = paddedColumn(c);

        dispPad.addView(fieldTitle(c, "外屏桌面缩放", false));
        ExternalDisplayPolicy.DisplayScale[] scaleState = { prefs.displayScale() };
        ExternalDisplayPolicy.DisplayScale[] allScales = ExternalDisplayPolicy.DisplayScale.values();
        List<TextView> scaleButtons = new ArrayList<>();
        LinearLayout scaleTrack = buildTrack(c);
        Runnable syncScales = () -> {
            for (int i = 0; i < scaleButtons.size(); i++) {
                applySegState(c, scaleButtons.get(i), allScales[i] == scaleState[0], true);
            }
        };
        for (ExternalDisplayPolicy.DisplayScale scale : allScales) {
            TextView option = buildSegOption(c, scale.label + " " + Math.round(scale.factor * 100) + "%",
                    scale == scaleState[0], true);
            option.setOnClickListener(v -> {
                scaleState[0] = scale;
                syncScales.run();
                actions.onSelectScale(scale);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
            if (scaleTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            scaleTrack.addView(option, lp);
            scaleButtons.add(option);
        }
        dispPad.addView(scaleTrack);

        if (activeAppName != null && !activeAppName.isEmpty()) {
            dispPad.addView(fieldTitle(c, "当前应用独立缩放 · " + activeAppName, true));
            ExternalDisplayPolicy.AppScalePreset[] appScaleState = {
                    activeAppScale == null ? ExternalDisplayPolicy.AppScalePreset.AUTO : activeAppScale
            };
            ExternalDisplayPolicy.AppScalePreset[] allPresets = ExternalDisplayPolicy.AppScalePreset.values();
            List<TextView> appScaleButtons = new ArrayList<>();
            LinearLayout appScaleTrack = buildTrack(c);
            Runnable syncAppScales = () -> {
                for (int i = 0; i < appScaleButtons.size(); i++) {
                    applySegState(c, appScaleButtons.get(i), allPresets[i] == appScaleState[0], true);
                }
            };
            for (ExternalDisplayPolicy.AppScalePreset preset : allPresets) {
                TextView option = buildSegOption(c, preset.label, preset == appScaleState[0], true);
                option.setOnClickListener(v -> {
                    appScaleState[0] = preset;
                    syncAppScales.run();
                    actions.onSelectActiveAppScale(preset);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
                if (appScaleTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
                appScaleTrack.addView(option, lp);
                appScaleButtons.add(option);
            }
            dispPad.addView(appScaleTrack);
        }

        dispPad.addView(fieldTitle(c, "画面比例校正（仅调整画面，不改变输出信号）", true));
        ExternalDisplayPolicy.AspectMode[] aspectState = { prefs.aspectMode() };
        ExternalDisplayPolicy.AspectMode[] aspectModes = ExternalDisplayPolicy.AspectMode.values();
        List<TextView> aspectButtons = new ArrayList<>();
        Runnable syncAspects = () -> {
            for (int i = 0; i < aspectButtons.size(); i++) {
                applySegState(c, aspectButtons.get(i), aspectModes[i] == aspectState[0], true);
            }
        };
        for (int rowStart = 0; rowStart < aspectModes.length; rowStart += 3) {
            LinearLayout aspectTrack = buildTrack(c);
            for (int i = rowStart; i < Math.min(rowStart + 3, aspectModes.length); i++) {
                final ExternalDisplayPolicy.AspectMode mode = aspectModes[i];
                TextView option = buildSegOption(c, mode.label, mode == aspectState[0], true);
                option.setOnClickListener(v -> {
                    aspectState[0] = mode;
                    syncAspects.run();
                    actions.onSelectAspectMode(mode);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
                if (aspectTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
                aspectTrack.addView(option, lp);
                aspectButtons.add(option);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            if (rowStart > 0) rowLp.topMargin = WorkbenchUi.dp(c, 6);
            dispPad.addView(aspectTrack, rowLp);
        }

        dispPad.addView(fieldTitle(c, "伴侣触控板灵敏度", true));
        float[] sensState = { prefs.touchpadSensitivity() };
        float[] values = new float[] { 0.85f, 1.15f, 1.55f };
        String[] labels = new String[] { "精细", "标准", "灵敏" };
        List<TextView> sensButtons = new ArrayList<>();
        LinearLayout sensTrack = buildTrack(c);
        Runnable syncSens = () -> {
            for (int i = 0; i < sensButtons.size(); i++) {
                applySegState(c, sensButtons.get(i), Math.abs(sensState[0] - values[i]) < 0.15f, true);
            }
        };
        for (int i = 0; i < values.length; i++) {
            final float value = values[i];
            TextView option = buildSegOption(c, labels[i], Math.abs(sensState[0] - value) < 0.15f, true);
            option.setOnClickListener(v -> {
                sensState[0] = value;
                syncSens.run();
                actions.onSelectSensitivity(value);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WorkbenchUi.dp(c, 36), 1f);
            if (sensTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            sensTrack.addView(option, lp);
            sensButtons.add(option);
        }
        dispPad.addView(sensTrack);
        displayGroup.addView(dispPad, new LinearLayout.LayoutParams(-1, -2));

        // Group 3: Live toggles (stay in panel)
        LinearLayout togglesGroup = dialog.settingsGroup("保护与交互", "自动生效");
        if (extended) {
            final android.widget.Switch[] privacyRef = new android.widget.Switch[1];
            privacyRef[0] = dialog.switchRowLive(togglesGroup, WorkbenchIcon.Kind.DISPLAY, "外屏隐私遮屏",
                    "暂时隐藏外接显示器内容，工作台应用继续在后台运行",
                    privacyCurtainActive, true, true,
                    on -> on ? "已遮屏" : "未开启",
                    null,
                    checked -> {
                        if (privacyRef[0] != null && privacyRef[0].getTag(R.id.stage_direct_style) == PRIVACY_SYNCING_TAG) {
                            return;
                        }
                        actions.onSetPrivacyCurtain(checked);
                    });
            privacyRef[0].setTag(PRIVACY_SWITCH_TAG);
        }
        dialog.switchRowLive(togglesGroup, WorkbenchIcon.Kind.MEMORY, "4K 画布上限保护",
                "外屏超 2K 时应用画布封顶 2K 档，降低显存与发热（推荐）",
                prefs.capFourKCanvas(), true, true,
                on -> on ? "推荐已开" : "已关闭",
                null,
                actions::onToggleCapFourK);
        dialog.switchRowLive(togglesGroup, WorkbenchIcon.Kind.SWITCH_MODE, "自然双指滚动",
                "内容跟随手指方向滚动，关闭后切换为传统滚轮方向",
                prefs.naturalScroll(), true, true,
                on -> on ? "自然滚动" : "传统滚轮",
                null,
                actions::onToggleNaturalScroll);
        dialog.switchRowLive(togglesGroup, WorkbenchIcon.Kind.DISPLAY, "接入外屏自动提示",
                "检测到外接显示器接入时弹出快速切换提示",
                prefs.promptOnConnect(), true, false,
                on -> on ? "已开启" : "已关闭",
                null,
                actions::onTogglePromptOnConnect);

        if (onBack != null) {
            dialog.action("返回全部设置", false, () -> dialog.runAfterDismiss(onBack));
        }
        return dialog;
    }

    private static LinearLayout paddedColumn(Context c) {
        LinearLayout col = WorkbenchUi.column(c);
        col.setPadding(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 12));
        return col;
    }

    private static LinearLayout buildTrack(Context c) {
        LinearLayout track = new LinearLayout(c);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setPadding(WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3));
        track.setBackground(WorkbenchUi.segmentedTrack(c, 11));
        return track;
    }

    private static TextView fieldTitle(Context c, String text, boolean topSpace) {
        TextView tv = WorkbenchUi.text(c, text, 12, WorkbenchUi.MUTED_READABLE);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, topSpace ? 11 : 0), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 6));
        return tv;
    }

    private static TextView buildSegOption(Context c, String label, boolean selected, boolean enabled) {
        TextView tv = WorkbenchUi.text(c, label, 12, WorkbenchUi.INK);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(1);
        tv.setFocusable(enabled);
        applySegState(c, tv, selected, enabled);
        return tv;
    }

    private static void applySegState(Context c, TextView tv, boolean selected, boolean enabled) {
        tv.setSelected(selected);
        tv.setEnabled(enabled);
        tv.setAlpha(enabled ? 1f : 0.4f);
        tv.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE);
        tv.setBackground(selected ? WorkbenchUi.shape(c, WorkbenchUi.ACCENT, 8.5f) : WorkbenchUi.touch(c, 0, 8.5f));
    }
}
