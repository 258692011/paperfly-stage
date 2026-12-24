package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import java.util.List;
import java.util.function.Consumer;

/**
 * Refactored Level-2 "More Settings" panel:
 * - Top visual screen-region map so users immediately see which screen zone each setting controls;
 * - Grouped high-readability cards with live status pills and spatial scope tags;
 * - In-place live toggle for Power Overlay (never kicks user out);
 * - Unified back navigation to the parent Main Menu.
 */
final class StageMorePanel {
    interface Actions {
        default void customizeMenu() {}
        void openOnPhysicalDisplay();
        default void railActivity() {}
        default void fullscreen() {}
        default void pinParallelMenus() {}
        default void split() {}
        default void freeform() {}
        default void combinations() {}
        default void appearance() {}
        void newWindow();
        default void externalDisplay() {}
        void dock();
        default void floatingHub() {}
        void keepScreenOn();
        void powerOverlay();
        default void setPowerOverlay(boolean enabled) { powerOverlay(); }
        void shortcuts();
        void notificationRouting();
    }

    private StageMorePanel() {}

    static WorkbenchDialog create(Activity activity, View anchor, List<StageMenuPresentation.Row> rows, Actions actions) {
        return create(activity, anchor, rows, null, actions, null);
    }

    static WorkbenchDialog create(Activity activity, View anchor, List<StageMenuPresentation.Row> rows,
                                  StageSettingsSpec.Summary summary, Actions actions, Runnable onBack) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "更多设置",
                "按屏幕区域管理", 460).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction("主菜单", onBack);

        Context c = dialog.getContext();
        StageSettingsSpec.Summary resolvedSummary = summary == null
                ? new StageSettingsSpec.Summary(null, null, false, ScreenOnMode.PRIMARY,
                        android.os.Build.VERSION.SDK_INT, false, true)
                : summary;

        // Compact spatial schematic showing where each control lives on screen.
        ScreenZoneMapView zoneMap = new ScreenZoneMapView(c,
                resolvedSummary.floatingHub.dockedRight,
                resolvedSummary.floatingControlsMode || resolvedSummary.options.dockVisible,
                resolvedSummary.powerOverlayEnabled);
        LinearLayout mapCard = WorkbenchUi.column(c);
        android.graphics.drawable.GradientDrawable mapBg = WorkbenchUi.shape(c, WorkbenchUi.GROUP_CARD, 16);
        mapBg.setStroke(Math.max(1, WorkbenchUi.dp(c, .75f)), WorkbenchUi.LINE);
        mapCard.setBackground(mapBg);
        mapCard.setPadding(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 10));
        mapCard.addView(zoneMap, new LinearLayout.LayoutParams(-1, WorkbenchUi.dp(c, 84)));
        LinearLayout.LayoutParams mapLp = new LinearLayout.LayoutParams(-1, -2);
        mapLp.bottomMargin = WorkbenchUi.dp(c, 6);
        dialog.body.addView(mapCard, mapLp);

        List<StageSettingsSpec.Section> sections = StageSettingsSpec.buildMoreSections(rows, resolvedSummary);
        for (StageSettingsSpec.Section section : sections) {
            LinearLayout group = dialog.settingsGroup(section.kind.title, section.kind.scopeTag);
            List<StageSettingsSpec.Item> items = section.items;
            for (int i = 0; i < items.size(); i++) {
                StageSettingsSpec.Item item = items.get(i);
                boolean dividerBelow = i + 1 < items.size();
                if (item.command == StageMenuPresentation.Command.POWER_OVERLAY) {
                    dialog.switchRowLive(group, WorkbenchIcon.Kind.LIVE, item.title,
                            item.description, item.checked, dividerBelow,
                            checked -> {
                                actions.setPowerOverlay(checked);
                                zoneMap.setPowerActive(checked);
                            });
                } else if (item.toggle) {
                    Runnable toggleAction = actionFor(item.command, actions);
                    dialog.switchRowLive(group, iconFor(item.command), item.title,
                            item.description, item.checked, dividerBelow,
                            checked -> { if (toggleAction != null) toggleAction.run(); });
                } else {
                    boolean isWindowAction = section.kind == StageSettingsSpec.SectionKind.CURRENT_WINDOW;
                    dialog.settingsRow(group, iconFor(item.command), item.title, item.description,
                            item.statusPill, item.statusActive, !isWindowAction, dividerBelow, true,
                            actionFor(item.command, actions));
                }
            }
        }

        if (onBack != null) {
            dialog.action("返回主菜单", false, () -> dialog.runAfterDismiss(onBack));
        }
        return dialog;
    }

    static WorkbenchDialog screenOnPicker(Activity activity, ScreenOnMode current, Consumer<ScreenOnMode> select) {
        return screenOnPicker(activity, null, current, select, null);
    }

    static WorkbenchDialog screenOnPicker(Activity activity, View anchor, ScreenOnMode current,
                                          Consumer<ScreenOnMode> select, Runnable onBack) {
        int sdk = android.os.Build.VERSION.SDK_INT;
        boolean automatic = sdk >= 33;
        String hint = automatic
                ? "前台运行时的自动息屏规则"
                : "跟随应用常亮需要 Android 13 及以上";
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "息屏策略", hint, 440).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction("更多设置", onBack);

        LinearLayout group = dialog.settingsGroup("亮屏模式", "整块屏幕");
        ScreenOnMode[] values = ScreenOnMode.values();
        int visibleCount = 0;
        for (ScreenOnMode mode : values) {
            if (automatic || mode != ScreenOnMode.VISIBLE) visibleCount++;
        }
        int seen = 0;
        for (ScreenOnMode mode : values) {
            if (!automatic && mode == ScreenOnMode.VISIBLE) continue;
            seen++;
            String detail;
            switch (mode) {
                case PRIMARY:
                    detail = automatic ? "仅跟随当前主操作应用，切换窗口时自动同步" : "按系统设定超时自动息屏";
                    break;
                case VISIBLE:
                    detail = "包含分屏与活跃侧栏预览，适合边看视频边记笔记";
                    break;
                case ALWAYS:
                    detail = "工作台在前台期间持续亮屏，不受应用停播影响";
                    break;
                default:
                    throw new AssertionError(mode);
            }
            boolean chosen = current == mode || (!automatic && current == ScreenOnMode.VISIBLE && mode == ScreenOnMode.PRIMARY);
            dialog.settingsRow(group,
                    chosen ? WorkbenchIcon.Kind.CHECK : WorkbenchIcon.Kind.SCREEN_ON,
                    StageMenuPresentation.screenOnLabel(mode, sdk),
                    detail,
                    chosen ? "当前生效" : null,
                    chosen,
                    false,
                    seen < visibleCount,
                    true,
                    () -> {
                        select.accept(mode);
                        if (onBack != null) onBack.run();
                    });
        }
        if (onBack != null) {
            dialog.action("返回更多设置", false, () -> dialog.runAfterDismiss(onBack));
        }
        return dialog;
    }

    private static WorkbenchIcon.Kind iconFor(StageMenuPresentation.Command command) {
        switch (command) {
            case CUSTOMIZE_MENU: return WorkbenchIcon.Kind.RENAME;
            case OPEN_ON_PHYSICAL: return WorkbenchIcon.Kind.PHYSICAL_SCREEN;
            case RAIL_ACTIVITY: return WorkbenchIcon.Kind.LIVE;
            case WORKSPACE_FULLSCREEN: return WorkbenchIcon.Kind.FULLSCREEN;
            case PIN_PARALLEL_MENUS: return WorkbenchIcon.Kind.MORE;
            case SPLIT_CARD: return WorkbenchIcon.Kind.SPLIT;
            case LAYOUT: return WorkbenchIcon.Kind.APPS;
            case APP_COMBINATIONS: return WorkbenchIcon.Kind.COLLECTION;
            case APPEARANCE: return WorkbenchIcon.Kind.APPEARANCE;
            case NEW_WINDOW: return WorkbenchIcon.Kind.PLUS;
            case EXTERNAL_DISPLAY: return WorkbenchIcon.Kind.DISPLAY;
            case DOCK_SETTINGS: return WorkbenchIcon.Kind.DOCK;
            case FLOATING_HUB_SETTINGS: return WorkbenchIcon.Kind.RENAME;
            case KEEP_SCREEN_ON: return WorkbenchIcon.Kind.SCREEN_ON;
            case POWER_OVERLAY: return WorkbenchIcon.Kind.LIVE;
            case NOTIFICATION_ROUTING: return WorkbenchIcon.Kind.SHORTCUT;
            case SHORTCUTS: return WorkbenchIcon.Kind.KEYBOARD;
            default: return WorkbenchIcon.Kind.APPS;
        }
    }

    private static Runnable actionFor(StageMenuPresentation.Command command, Actions actions) {
        switch (command) {
            case CUSTOMIZE_MENU: return actions::customizeMenu;
            case OPEN_ON_PHYSICAL: return actions::openOnPhysicalDisplay;
            case RAIL_ACTIVITY: return actions::railActivity;
            case WORKSPACE_FULLSCREEN: return actions::fullscreen;
            case PIN_PARALLEL_MENUS: return actions::pinParallelMenus;
            case SPLIT_CARD: return actions::split;
            case LAYOUT: return actions::freeform;
            case APP_COMBINATIONS: return actions::combinations;
            case APPEARANCE: return actions::appearance;
            case NEW_WINDOW: return actions::newWindow;
            case EXTERNAL_DISPLAY: return actions::externalDisplay;
            case DOCK_SETTINGS: return actions::dock;
            case FLOATING_HUB_SETTINGS: return actions::floatingHub;
            case KEEP_SCREEN_ON: return actions::keepScreenOn;
            case POWER_OVERLAY: return actions::powerOverlay;
            case NOTIFICATION_ROUTING: return actions::notificationRouting;
            case SHORTCUTS: return actions::shortcuts;
            default: return null;
        }
    }

    /**
     * Minimal zero-allocation screen schematic illustrating where the Floating Hub,
     * Bottom Dock, Top-Right Power Overlay, and Center App Window sit on screen.
     */
    private static final class ScreenZoneMapView extends View {
        private final Paint frameFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint frameStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint zoneFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean hubRight;
        private final boolean dockActive;
        private boolean powerActive;

        ScreenZoneMapView(Context context, boolean hubRight, boolean dockActive, boolean powerActive) {
            super(context);
            this.hubRight = hubRight;
            this.dockActive = dockActive;
            this.powerActive = powerActive;
            float d = context.getResources().getDisplayMetrics().density;
            frameFill.setColor(0x360a0d12);
            frameStroke.setStyle(Paint.Style.STROKE);
            frameStroke.setStrokeWidth(Math.max(1f, 1.1f * d));
            frameStroke.setColor(0x44ffffff);
            labelPaint.setTextSize(10f * d);
            labelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setPowerActive(boolean active) {
            if (powerActive == active) return;
            powerActive = active;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density;
            float padX = 12f * d;
            float boxW = Math.min(w - padX * 2f, 232f * d);
            float boxH = h - 4f * d;
            float left = (w - boxW) * 0.5f;
            float top = 2f * d;
            float right = left + boxW;
            float bottom = top + boxH;
            float r = 11f * d;

            // Screen body
            canvas.drawRoundRect(left, top, right, bottom, r, r, frameFill);
            canvas.drawRoundRect(left, top, right, bottom, r, r, frameStroke);

            // Center app window zone
            float winL = left + 26f * d, winT = top + 14f * d;
            float winR = right - 26f * d, winB = bottom - 22f * d;
            zoneFill.setColor(0x18ffffff);
            canvas.drawRoundRect(winL, winT, winR, winB, 6f * d, 6f * d, zoneFill);
            labelPaint.setColor(0xb8e2e7ef);
            canvas.drawText("应用窗口", (winL + winR) * 0.5f, (winT + winB) * 0.5f + 3.5f * d, labelPaint);

            // Top-right Power Overlay capsule
            float pW = 46f * d, pH = 14f * d;
            float pR = right - 8f * d, pL = pR - pW, pT = top + 6f * d;
            zoneFill.setColor(powerActive ? 0x445ce0a0 : 0x20ffffff);
            canvas.drawRoundRect(pL, pT, pR, pT + pH, 7f * d, 7f * d, zoneFill);
            labelPaint.setColor(powerActive ? WorkbenchUi.SUCCESS : 0x99d0d6e0);
            canvas.drawText("功耗浮标", (pL + pR) * 0.5f, pT + 10.5f * d, labelPaint);

            // Edge Floating Hub slim bar + callout chip (always visible even on narrow portrait phones)
            float barW = 4f * d, barH = 28f * d;
            float barX = hubRight ? (right - 4.5f * d - barW) : (left + 4.5f * d);
            float barY = (top + bottom - barH) * 0.5f;
            zoneFill.setColor(WorkbenchUi.SCOPE_INK);
            canvas.drawRoundRect(barX, barY, barX + barW, barY + barH, barW * 0.5f, barW * 0.5f, zoneFill);
            float chipW = 48f * d, chipH = 14f * d;
            float chipX = hubRight ? (barX - 4f * d - chipW) : (barX + barW + 4f * d);
            float chipY = (top + bottom - chipH) * 0.5f;
            zoneFill.setColor(0x447bc9f0);
            canvas.drawRoundRect(chipX, chipY, chipX + chipW, chipY + chipH, 7f * d, 7f * d, zoneFill);
            labelPaint.setColor(WorkbenchUi.SCOPE_INK);
            canvas.drawText("控制胶囊", chipX + chipW * 0.5f, chipY + 10.5f * d, labelPaint);

            // Bottom Dock bar
            float dW = 86f * d, dH = 13f * d;
            float dL = (left + right - dW) * 0.5f, dT = bottom - dH - 5f * d;
            zoneFill.setColor(dockActive ? WorkbenchUi.SCOPE_BG : 0x16ffffff);
            canvas.drawRoundRect(dL, dT, dL + dW, dT + dH, 6.5f * d, 6.5f * d, zoneFill);
            labelPaint.setColor(dockActive ? WorkbenchUi.SCOPE_INK : 0x80d0d6e0);
            canvas.drawText(dockActive ? "底部 Dock 栏" : "Dock 已关",
                    (dL + dL + dW) * 0.5f, dT + 10f * d, labelPaint);
        }
    }
}
