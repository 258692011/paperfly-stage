package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalOutput;
import cn.paperfly.workbench.external.ExternalOutput.Preset;
import java.util.Collections;
import java.util.List;

/** The active signal comes from DisplayManager. Requested modes may be declined by the OS. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed by the panel with its session actions.
final class ExternalOutputControls extends LinearLayout {
    interface Actions {
        void onSelectOutput(Preset preset, DisplayModeInfo mode);
        void onToggleCapFourK(boolean enabled);
    }

    private static final Preset[] PRESETS = { Preset.AUTO, Preset.FAST, Preset.ECO, Preset.SYSTEM };
    private final Actions actions;
    private final TextView signal, request, hint, expand, quality;
    private final LinearLayout presets, choices, limits;
    private List<DisplayModeInfo> timings = Collections.emptyList();
    private boolean expanded;

    ExternalOutputControls(Context c, Actions actions) {
        super(c);
        this.actions = actions;
        setOrientation(VERTICAL);
        setPadding(dp(12), dp(12), dp(12), dp(12));
        signal = text(16, WorkbenchUi.INK);
        signal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        signal.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        request = text(12, WorkbenchUi.MUTED_READABLE);
        presets = track();
        for (Preset preset : PRESETS) {
            button(presets, preset.label, v -> actions.onSelectOutput(preset, null));
        }
        hint = text(12, WorkbenchUi.MUTED_READABLE);
        expand = text(13, WorkbenchUi.INK);
        expand.setGravity(Gravity.CENTER);
        expand.setBackground(WorkbenchUi.touch(c, WorkbenchUi.TILE, 11));
        expand.setPadding(dp(6), dp(9), dp(6), dp(9));
        expand.setMinHeight(dp(42));
        expand.setFocusable(true);
        expand.setOnClickListener(v -> {
            expanded = !expanded;
            syncExpanded();
        });
        choices = WorkbenchUi.column(c);
        addView(choices, new LayoutParams(-1, -2));
        quality = text(12, WorkbenchUi.MUTED_READABLE);
        limits = track();
        button(limits, "均衡 · 2560", v -> actions.onToggleCapFourK(true));
        button(limits, "清晰", v -> actions.onToggleCapFourK(false));
    }

    void setSharpLimit(int edge) {
        ((TextView) limits.getChildAt(1)).setText(getContext().getString(R.string.external_output_sharp, edge));
    }

    void bind(DisplayInfo info, ExternalOutput output, boolean capFourK) {
        Context context = getContext();
        signal.setText(context.getString(R.string.external_output_current, info.summary()));
        DisplayModeInfo target = output.target();
        request.setText(target == null ? context.getString(R.string.external_output_system)
                : context.getString(output.matches(info) ? R.string.external_output_matching
                        : R.string.external_output_pending, target.label()));
        boolean highRefresh = output.highRefreshAvailable();
        for (int i = 0; i < PRESETS.length; i++) {
            TextView option = (TextView) presets.getChildAt(i);
            highlight(option, output.preset() == PRESETS[i]);
            boolean available = PRESETS[i] == Preset.SYSTEM || (!output.modes().isEmpty()
                    && (PRESETS[i] != Preset.FAST || highRefresh));
            option.setEnabled(available);
            option.setAlpha(available ? 1f : 0.42f);
        }
        hint.setText(switch (output.preset()) {
            case AUTO -> highRefresh
                    ? "优先匹配屏幕比例，再选最高分辨率和该分辨率下的最高刷新率。"
                    : "按屏幕比例优先选高清档。本次连接未提供高于 60 Hz 的档位。";
            case FAST -> "优先高刷新率，可能降低分辨率、增加发热与耗电。";
            case ECO -> target != null && target.refreshRate > 60.1f
                    ? "本次连接没有 60 Hz 或更低的档位，省电仅在本次连接生效。"
                    : "优先 1080p、60 Hz 以内的档位，省电仅在本次连接生效。";
            case SYSTEM -> "跟随系统的分辨率和刷新率。";
            case MANUAL -> "仅请求本次连接提供的组合。系统、线材或转接器可能限制实际输出。";
        });
        if (!timings.equals(output.modes())) {
            timings = output.modes();
            choices.removeAllViews();
            for (int i = 0; i < timings.size(); i += 2) {
                LinearLayout row = newTrack();
                choices.addView(row, rowParams());
                for (int j = i; j < Math.min(i + 2, timings.size()); j++) {
                    DisplayModeInfo mode = timings.get(j);
                    button(row, mode.label(), v -> actions.onSelectOutput(Preset.MANUAL, mode));
                }
            }
        }
        for (int i = 0; i < timings.size(); i++) {
            LinearLayout row = (LinearLayout) choices.getChildAt(i / 2);
            highlight((TextView) row.getChildAt(i % 2), output.modeId() == timings.get(i).modeId);
        }
        syncExpanded();
        boolean eco = output.preset() == Preset.ECO;
        quality.setText(eco ? "应用画质  ·  省电时长边上限为 1920 像素，切换其他模式可调整"
                : "应用画质  ·  单窗长边上限，受显存预算限制。提高画质会增加耗电。");
        limits.setVisibility(eco ? GONE : VISIBLE);
        highlight((TextView) limits.getChildAt(0), capFourK);
        highlight((TextView) limits.getChildAt(1), !capFourK);
    }

    private void syncExpanded() {
        boolean available = !timings.isEmpty();
        expand.setEnabled(available);
        expand.setText(available
                ? (expanded ? "收起可选档位" : getContext().getString(R.string.external_output_choices, timings.size()))
                : "系统未提供可选档位");
        choices.setVisibility(available && expanded ? VISIBLE : GONE);
    }

    private int dp(float value) { return WorkbenchUi.dp(getContext(), value); }

    private TextView text(int sp, int color) {
        TextView view = WorkbenchUi.text(getContext(), "", sp, color);
        view.setLineSpacing(0f, 1.12f);
        addView(view, rowParams());
        return view;
    }

    private LayoutParams rowParams() {
        LayoutParams lp = new LayoutParams(-1, -2);
        if (getChildCount() > 0) lp.topMargin = dp(7);
        return lp;
    }

    private LinearLayout track() {
        LinearLayout row = newTrack();
        addView(row, rowParams());
        return row;
    }

    private LinearLayout newTrack() {
        LinearLayout row = new LinearLayout(getContext());
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        row.setBackground(WorkbenchUi.segmentedTrack(getContext(), 11));
        return row;
    }

    private void button(LinearLayout row, String title, OnClickListener listener) {
        TextView view = WorkbenchUi.text(getContext(), title, 12, WorkbenchUi.INK);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(40));
        view.setPadding(dp(2), dp(5), dp(2), dp(5));
        view.setFocusable(true);
        view.setOnClickListener(listener);
        LayoutParams lp = new LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) lp.leftMargin = dp(3);
        row.addView(view, lp);
    }

    private void highlight(TextView view, boolean selected) {
        if (view.getBackground() != null && view.isSelected() == selected) return;
        view.setSelected(selected);
        view.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE);
        view.setBackground(selected ? WorkbenchUi.shape(getContext(), WorkbenchUi.ACCENT, 8.5f)
                : WorkbenchUi.touch(getContext(), 0, 8.5f));
    }
}
