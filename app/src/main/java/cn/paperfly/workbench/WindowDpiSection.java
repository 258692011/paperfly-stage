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
        final int customDpi;
        final ExternalDisplayPolicy.AppScalePreset preset;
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

    static String dpiBadgeText(int currentDpi, int customDpi, ExternalDisplayPolicy.AppScalePreset preset,
                               int draftDpi, boolean customExpanded) {
        if (customExpanded) return draftDpi + " DPI";
        if (customDpi > 0) return customDpi + " DPI";
        if (preset == ExternalDisplayPolicy.AppScalePreset.DESKTOP) return "较小 · " + currentDpi;
        if (preset == ExternalDisplayPolicy.AppScalePreset.LARGE) return "较大 · " + currentDpi;
        if (preset != null && preset != ExternalDisplayPolicy.AppScalePreset.AUTO) {
            return preset.label + " · " + currentDpi;
        }
        return "默认 · " + currentDpi;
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

    /** Appends the DPI section directly inside {@link DesktopWindowMenu} with a top divider. */
    static void addToMenu(WorkbenchDialog menu, Context c, BooleanSupplier valid, DpiControl control) {
        View sectionDivider = new View(c);
        sectionDivider.setBackgroundColor(WorkbenchUi.LINE);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, .75f)));
        divLp.setMargins(dp(c, 4), dp(c, 6), dp(c, 4), dp(c, 8));
        menu.body.addView(sectionDivider, divLp);
        populate(menu, menu.body, c, valid, control, true);
    }

    /** Appends the DPI section inside a grouped glass card matching {@link WindowActionMenu}. */
    static void addToGroupCard(WorkbenchDialog menu, LinearLayout card, Context c,
                               BooleanSupplier valid, DpiControl control) {
        card.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        populate(menu, card, c, valid, control, false);
    }

    private static void populate(WorkbenchDialog menu, LinearLayout container, Context c,
                                 BooleanSupplier valid, DpiControl control, boolean padHeader) {
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (padHeader) header.setPadding(dp(c, 4), 0, dp(c, 4), 0);
        else header.setPadding(dp(c, 2), 0, dp(c, 2), 0);
        TextView title = WorkbenchUi.text(c, "独立 DPI", 13, WorkbenchUi.INK);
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
        slider.setContentDescription("调整独立 DPI");
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(0, dp(c, 36), 1);
        sliderLp.setMargins(dp(c, 2), 0, dp(c, 2), 0);
        tuner.addView(slider, sliderLp);

        TextView plus = dpiStepButton(c, "+", "提高 10 DPI");
        tuner.addView(plus, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));

        TextView applyBtn = WorkbenchUi.text(c, "应用", 12, WorkbenchUi.ON_ACCENT);
        applyBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        applyBtn.setGravity(Gravity.CENTER);
        applyBtn.setPadding(dp(c, 10), 0, dp(c, 10), 0);
        applyBtn.setMinHeight(dp(c, 34));
        applyBtn.setFocusable(true);
        applyBtn.setContentDescription("应用自定义 DPI");
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(-2, dp(c, 34));
        applyLp.leftMargin = dp(c, 6);
        tuner.addView(applyBtn, applyLp);
        container.addView(tuner, tunerLp);

        int[] lastOverride = {-1};
        int[] lastSelected = {Integer.MIN_VALUE};
        int[] lastCanApply = {-1};
        Runnable syncUi = () -> {
            boolean showCustom = customExpanded[0];
            int targetVis = showCustom ? View.VISIBLE : View.GONE;
            if (tuner.getVisibility() != targetVis) tuner.setVisibility(targetVis);

            boolean activeOverride = showCustom || control.customDpi > 0
                    || control.preset != ExternalDisplayPolicy.AppScalePreset.AUTO;
            badge.setText(dpiBadgeText(control.currentDpi, control.customDpi, control.preset,
                    draftDpi[0], showCustom));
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

            boolean canApply = showCustom && (control.customDpi <= 0 || draftDpi[0] != control.customDpi);
            int canApplyKey = canApply ? 1 : 0;
            if (lastCanApply[0] != canApplyKey) {
                lastCanApply[0] = canApplyKey;
                applyBtn.setEnabled(canApply);
                applyBtn.setAlpha(canApply ? 1f : .48f);
                applyBtn.setTextColor(canApply ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE);
                applyBtn.setBackground(WorkbenchUi.touch(c, canApply ? WorkbenchUi.ACCENT : WorkbenchUi.TILE, 10));
            }
        };

        Consumer<ExternalDisplayPolicy.AppScalePreset> pickPreset = preset -> {
            if (control.customDpi == 0 && control.preset == preset) {
                menu.dismiss();
                return;
            }
            menu.runAfterDismiss(() -> {
                if (!valid.getAsBoolean()) return;
                control.applyPreset.accept(preset);
            });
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

        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                draftDpi[0] = dpiFromProgress(progress);
                syncUi.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        minus.setOnClickListener(v -> setDraft.accept(ExternalDisplayPolicy.stepAppDpi(draftDpi[0], -1)));
        plus.setOnClickListener(v -> setDraft.accept(ExternalDisplayPolicy.stepAppDpi(draftDpi[0], 1)));
        applyBtn.setOnClickListener(v -> {
            if (control.customDpi > 0 && draftDpi[0] == control.customDpi) return;
            menu.runAfterDismiss(() -> {
                if (!valid.getAsBoolean()) return;
                control.applyCustomDpi.accept(draftDpi[0]);
            });
        });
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
