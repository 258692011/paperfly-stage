package cn.paperfly.workbench;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.model.AppDpiOverride;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static cn.paperfly.workbench.WorkbenchUi.dp;

/**
 * Shared per-window independent DPI control section embedded inside window three-dot menus
 * ({@link DesktopWindowMenu} and {@link WindowActionMenu}) across both local and external stages.
 */
final class WindowDpiSection {
    static final class DpiControl {
        final int currentDpi;
        private int customDpi;
        private ExternalDisplayPolicy.AppScalePreset preset;
        final Consumer<ExternalDisplayPolicy.AppScalePreset> applyPreset;
        final IntConsumer applyCustomDpi;

        DpiControl(int currentDpi, int customDpi, ExternalDisplayPolicy.AppScalePreset preset,
                   Consumer<ExternalDisplayPolicy.AppScalePreset> applyPreset, IntConsumer applyCustomDpi) {
            this.currentDpi = ExternalDisplayPolicy.clampAppDpi(currentDpi);
            this.customDpi = customDpi >= ExternalDisplayPolicy.APP_DPI_MIN
                    && customDpi <= ExternalDisplayPolicy.APP_DPI_MAX ? customDpi : 0;
            this.preset = preset == null ? ExternalDisplayPolicy.AppScalePreset.AUTO : preset;
            this.applyPreset = applyPreset;
            this.applyCustomDpi = applyCustomDpi;
        }

        void commitCustom(int dpi) {
            int value = ExternalDisplayPolicy.clampAppDpi(dpi);
            if (customDpi == value) return;
            customDpi = value;
            preset = ExternalDisplayPolicy.AppScalePreset.AUTO;
            applyCustomDpi.accept(value);
        }

        void commitPreset(ExternalDisplayPolicy.AppScalePreset next) {
            if (customDpi == 0 && preset == next) return;
            customDpi = 0;
            preset = next;
            applyPreset.accept(next);
        }
    }

    private WindowDpiSection() {}

    static ExternalDisplayPolicy.AppScalePreset toScalePreset(AppDpiOverride.Preset preset) {
        if (preset == AppDpiOverride.Preset.SMALLER) return ExternalDisplayPolicy.AppScalePreset.DESKTOP;
        if (preset == AppDpiOverride.Preset.LARGER) return ExternalDisplayPolicy.AppScalePreset.LARGE;
        return ExternalDisplayPolicy.AppScalePreset.AUTO;
    }

    static AppDpiOverride.Preset toLocalPreset(ExternalDisplayPolicy.AppScalePreset preset) {
        if (preset == ExternalDisplayPolicy.AppScalePreset.DESKTOP) return AppDpiOverride.Preset.SMALLER;
        if (preset == ExternalDisplayPolicy.AppScalePreset.LARGE) return AppDpiOverride.Preset.LARGER;
        return AppDpiOverride.Preset.AUTO;
    }

    static int dpiMaxProgress() {
        return (ExternalDisplayPolicy.APP_DPI_MAX - ExternalDisplayPolicy.APP_DPI_MIN)
                / ExternalDisplayPolicy.APP_DPI_STEP;
    }

    static int dpiProgress(int dpi) {
        return (ExternalDisplayPolicy.snapAppDpi(dpi) - ExternalDisplayPolicy.APP_DPI_MIN)
                / ExternalDisplayPolicy.APP_DPI_STEP;
    }

    static int dpiFromProgress(int progress) {
        return ExternalDisplayPolicy.clampAppDpi(
                ExternalDisplayPolicy.APP_DPI_MIN + progress * ExternalDisplayPolicy.APP_DPI_STEP);
    }

    static String summary(DpiControl control) {
        if (control == null) return "默认";
        if (control.customDpi > 0) return String.valueOf(control.customDpi);
        return switch (control.preset) {
            case AUTO -> "默认";
            case DESKTOP -> "较小";
            case LARGE -> "较大";
            default -> control.preset.label;
        };
    }

    static void addToGroupCard(LinearLayout container, Context c, BooleanSupplier valid, DpiControl control) {
        container.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(c, 2), 0, dp(c, 2), 0);
        TextView title = WorkbenchUi.text(c, "DPI", 13, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        TextView badge = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setPadding(dp(c, 9), dp(c, 3), dp(c, 9), dp(c, 3));
        header.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        container.addView(header, new LinearLayout.LayoutParams(-1, -2));
        WorkbenchUi.space(container, 6);

        String[] tierLabels = {"默认", "较小", "较大", "自定义"};
        String[] tierDescs = {"默认 DPI", "较小 DPI", "较大 DPI", "自定义 DPI"};
        TextView[] tierCells = new TextView[tierLabels.length];
        LinearLayout tierStrip = new LinearLayout(c);
        tierStrip.setBackground(WorkbenchUi.segmentedTrack(c, 12));
        tierStrip.setBaselineAligned(false);
        int pad = dp(c, 3);
        tierStrip.setPadding(pad, pad, pad, pad);

        int initialDpi = control.customDpi > 0
                ? control.customDpi : ExternalDisplayPolicy.snapAppDpi(control.currentDpi);
        int[] draftDpi = {initialDpi};
        boolean[] customExpanded = {control.customDpi > 0};

        for (int i = 0; i < tierLabels.length; i++) {
            TextView cell = dpiPresetCell(c, tierLabels[i], tierDescs[i]);
            tierCells[i] = cell;
            tierStrip.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        container.addView(tierStrip, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tuner = new LinearLayout(c);
        tuner.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tunerLp = new LinearLayout.LayoutParams(-1, -2);
        tunerLp.topMargin = dp(c, 8);
        TextView minus = dpiStepButton(c, "−", "降低 10 DPI");
        tuner.addView(minus, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));

        SeekBar slider = new SeekBar(c);
        slider.setMax(dpiMaxProgress());
        slider.setProgress(dpiProgress(initialDpi));
        slider.setProgressTintList(ColorStateList.valueOf(WorkbenchUi.ACCENT));
        slider.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(0x30ffffff));
        slider.setContentDescription("调整DPI");
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(0, dp(c, 36), 1);
        sliderLp.setMargins(dp(c, 2), 0, dp(c, 2), 0);
        tuner.addView(slider, sliderLp);

        TextView plus = dpiStepButton(c, "+", "提高 10 DPI");
        tuner.addView(plus, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));

        container.addView(tuner, tunerLp);

        int[] lastOverride = {-1};
        int[] lastSelected = {Integer.MIN_VALUE};
        Runnable syncUi = () -> {
            boolean showCustom = customExpanded[0];
            int targetVis = showCustom ? View.VISIBLE : View.GONE;
            if (tuner.getVisibility() != targetVis) tuner.setVisibility(targetVis);

            boolean activeOverride = showCustom || control.customDpi > 0
                    || control.preset != ExternalDisplayPolicy.AppScalePreset.AUTO;
            badge.setText(showCustom ? draftDpi[0] + " DPI" : summary(control));
            int overrideKey = activeOverride ? 1 : 0;
            if (lastOverride[0] != overrideKey) {
                lastOverride[0] = overrideKey;
                badge.setTextColor(activeOverride ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE);
                badge.setBackground(WorkbenchUi.shape(c, activeOverride ? WorkbenchUi.ACCENT : WorkbenchUi.TILE, 99));
            }

            int selectedIndex;
            if (showCustom || control.customDpi > 0) {
                selectedIndex = 3;
            } else if (control.preset == ExternalDisplayPolicy.AppScalePreset.AUTO) {
                selectedIndex = 0;
            } else if (control.preset == ExternalDisplayPolicy.AppScalePreset.DESKTOP) {
                selectedIndex = 1;
            } else if (control.preset == ExternalDisplayPolicy.AppScalePreset.LARGE) {
                selectedIndex = 2;
            } else {
                selectedIndex = -1;
            }
            if (lastSelected[0] != selectedIndex) {
                lastSelected[0] = selectedIndex;
                for (int i = 0; i < tierCells.length; i++) {
                    boolean selected = i == selectedIndex;
                    tierCells[i].setSelected(selected);
                    tierCells[i].setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
                    tierCells[i].setBackground(WorkbenchUi.touch(c, selected ? WorkbenchUi.ACCENT : 0, 9));
                }
            }

        };

        Consumer<ExternalDisplayPolicy.AppScalePreset> pickPreset = preset -> {
            if (!valid.getAsBoolean()) return;
            control.commitPreset(preset);
            customExpanded[0] = false;
            syncUi.run();
        };
        tierCells[0].setOnClickListener(v -> pickPreset.accept(ExternalDisplayPolicy.AppScalePreset.AUTO));
        tierCells[1].setOnClickListener(v -> pickPreset.accept(ExternalDisplayPolicy.AppScalePreset.DESKTOP));
        tierCells[2].setOnClickListener(v -> pickPreset.accept(ExternalDisplayPolicy.AppScalePreset.LARGE));
        tierCells[3].setOnClickListener(v -> {
            if (!customExpanded[0]) {
                customExpanded[0] = true;
                syncUi.run();
            }
        });

        IntConsumer setDraft = nextDpi -> {
            draftDpi[0] = ExternalDisplayPolicy.clampAppDpi(nextDpi);
            int targetProgress = dpiProgress(draftDpi[0]);
            if (slider.getProgress() != targetProgress) slider.setProgress(targetProgress);
            syncUi.run();
        };

        Runnable commit = () -> {
            if (valid.getAsBoolean()) control.commitCustom(draftDpi[0]);
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                draftDpi[0] = dpiFromProgress(progress);
                syncUi.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) { commit.run(); }
        });
        minus.setOnClickListener(v -> { setDraft.accept(ExternalDisplayPolicy.stepAppDpi(draftDpi[0], -1)); commit.run(); });
        plus.setOnClickListener(v -> { setDraft.accept(ExternalDisplayPolicy.stepAppDpi(draftDpi[0], 1)); commit.run(); });
        syncUi.run();
    }

    private static TextView dpiPresetCell(Context c, String label, String description) {
        TextView cell = WorkbenchUi.text(c, label, 12, WorkbenchUi.INK);
        cell.setGravity(Gravity.CENTER);
        cell.setSingleLine(true);
        cell.setMinHeight(dp(c, 34));
        cell.setPadding(dp(c, 2), dp(c, 7), dp(c, 2), dp(c, 7));
        cell.setFocusable(true);
        cell.setContentDescription(description);
        return cell;
    }

    private static TextView dpiStepButton(Context c, String symbol, String description) {
        TextView button = WorkbenchUi.text(c, symbol, 16, WorkbenchUi.INK);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        button.setContentDescription(description);
        button.setBackground(WorkbenchUi.touch(c, WorkbenchUi.TILE, 10));
        return button;
    }
}
