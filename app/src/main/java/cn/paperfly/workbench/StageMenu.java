package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * High-readability adaptive Control Center menu:
 * - Sticky top header (app identity + explicit Back/Close + unified memory/power telemetry)
 *   and sticky bottom footer so short screens never lose navigation or exit actions.
 * - Collapsible dual summary triggers for Rail / Primary live controls (keeps portrait phones
 *   single-screen without scrolling) and automatic 2-column layout on short-wide landscape phones.
 * - All toggle hero cards (including Workspace Fullscreen) apply in-place with live state sync.
 */
final class StageMenu {
    interface Actions {
        void switchMode();
        void scenes();
        void freeform();
        void railActivity();
        boolean parallelMenusPinned();
        void setParallelMenusPinned(boolean pinned);
        default Drawable appIcon() { return null; }
        default boolean isSliceCropped() { return false; }
        default void editSlice() {}
        default void restoreSlice() {}
        default boolean isRailActive() { return false; }
        default boolean isFullscreen() { return false; }
        default boolean isDockVisible() { return true; }
        default void toggleDockVisible() {}
        default boolean isPowerOverlay() { return false; }
        default MenuSlots menuSlots() { return MenuSlots.DEFAULT; }
        default void editHeroSlot(int slotIndex) {}
        default void customizeMenu() {}
        default void setFullscreen(boolean fullscreen) { fullscreen(); }
        default void applyRailPosition(StageMenuPresentation.RailPosition position) {}
        default void applyCardMode(int cardMode) {}
        default void applyFlatRail(boolean flatRail) {}
        default void previewCustomRailDimension(boolean horizontal, boolean portrait, int dp) {}
        default void commitCustomRailDimension(boolean horizontal, boolean portrait, int dp) {}
        default void applyAspectRatio(float aspectRatio) {}
        default void previewPrimaryScale(float scale) {}
        default void commitPrimaryScale(float scale) {}
        default void cancelStylePreview() {}
        default WorkspaceStyle currentStyle() { return WorkspaceStyle.DEFAULT; }
        default boolean isPhonePortrait() { return false; }
        default boolean isPortraitScene() { return isPhonePortrait(); }
        default int customRailMaxDp(boolean horizontal) {
            return horizontal ? WorkspaceStyle.MAX_CUSTOM_HORIZONTAL_RAIL_DP : WorkspaceStyle.MAX_CUSTOM_SIDE_RAIL_DP;
        }
        default void openOnPhysicalDisplay() {}
        void pairAxis();
        default void hyperArrange() {}
        default void spatialSettings() {}
        default void desktopSettings() {}
        default void openCanvasOverview() {}
        default void openCanvasLayout() {}
        void focusWorkbench();
        default void revealDock() {}
        void replaceTile();
        default void moreSettings() {}
        void dock();
        int transferShelfCount();
        void transferShelf();
        void keepScreenOn();
        void powerOverlay();
        void shortcuts();
        default void externalDisplay() {}
        void back();
        void fullscreen();
        void combinations();
        void appearance();
        void split();
        void newWindow();
        void memory();
        void remove();
        void exit();
    }

    private static final Object MEMORY_VALUE_TAG = new Object();
    private static final Object POWER_SEP_TAG = new Object();
    private static final Object POWER_VALUE_TAG = new Object();
    private static final Object TELEMETRY_BAR_TAG = new Object();
    private static final Object TWO_COLUMN_STATE_TAG = new Object();

    static final class SliderDragController {
        enum ProgressAction { IGNORE, UPDATE_LABEL_ONLY, PREVIEW, COMMIT }

        private boolean dragging;
        private boolean cancelled;

        boolean isDragging() { return dragging; }

        void onTouchDown() { cancelled = false; }

        void onTouchCancel() { cancelled = true; }

        void onStartTracking() {
            cancelled = false;
            dragging = true;
        }

        boolean cancelActiveDrag() {
            if (!dragging) return false;
            dragging = false;
            cancelled = true;
            return true;
        }

        ProgressAction onProgressChanged(boolean syncing, boolean fromUser) {
            if (syncing) return ProgressAction.IGNORE;
            if (fromUser && cancelled) return ProgressAction.IGNORE;
            if (!fromUser) return ProgressAction.UPDATE_LABEL_ONLY;
            return dragging ? ProgressAction.PREVIEW : ProgressAction.COMMIT;
        }

        boolean onStopTracking() {
            boolean shouldCommit = dragging && !cancelled;
            dragging = false;
            cancelled = false;
            return shouldCommit;
        }
    }

    private static final class TriggerChip {
        final StageMenuPresentation.DirectTab tab;
        final LinearLayout container;
        final TextView title;
        final TextView summary;
        final TextView arrow;
        Boolean appliedOpen;

        TriggerChip(StageMenuPresentation.DirectTab tab, LinearLayout container,
                    TextView title, TextView summary, TextView arrow) {
            this.tab = tab;
            this.container = container;
            this.title = title;
            this.summary = summary;
            this.arrow = arrow;
        }

        void apply(Context c, boolean open, String summaryText) {
            String safeSummary = summaryText == null ? "" : summaryText;
            if (!safeSummary.contentEquals(summary.getText())) summary.setText(safeSummary);
            if (appliedOpen != null && appliedOpen == open) return;
            appliedOpen = open;
            container.setSelected(open);
            container.setBackground(WorkbenchUi.touchBorder(c,
                    open ? WorkbenchUi.SCOPE_BG : WorkbenchUi.TILE,
                    open ? 0x777bc9f0 : WorkbenchUi.LINE, 13));
            title.setTextColor(WorkbenchUi.INK);
            summary.setTextColor(open ? WorkbenchUi.SCOPE_INK : WorkbenchUi.MUTED_READABLE);
            arrow.setText(open ? "▴" : "▾");
            arrow.setTextColor(open ? WorkbenchUi.SCOPE_INK : WorkbenchUi.MUTED_READABLE);
        }
    }

    private static final class DirectStyleBinding {
        final TriggerChip railTrigger;
        final TriggerChip primaryTrigger;
        final View drawerContainer;
        final View railPane;
        final View primaryPane;
        final TextView posSummary;
        final List<SegmentButton<StageMenuPresentation.RailPosition>> posButtons = new ArrayList<>();
        final View railSubContainer;
        final TextView cardSummary;
        final List<SegmentButton<StageMenuPresentation.CardStyleOption>> cardButtons = new ArrayList<>();
        final LinearLayout customDrawer;
        final TextView customTitle;
        final TextView customValue;
        final TextView customReset;
        final SeekBar customSlider;
        final View tiltRow;
        final TextView tiltSummary;
        final List<SegmentButton<StageMenuPresentation.RailTiltOption>> tiltButtons = new ArrayList<>();
        final TextView aspectSummary;
        final List<SegmentButton<StageMenuPresentation.AspectOption>> aspectButtons = new ArrayList<>();
        final TextView scaleSummary;
        final LinearLayout scaleDrawer;
        final TextView scaleHint;
        final TextView scaleValue;
        final TextView scaleReset;
        final SeekBar scaleSlider;
        final WorkbenchDialog dialog;
        final Actions actions;
        final Runnable onFullscreenSync;

        StageMenuPresentation.DirectTab openDrawer;
        boolean horizontalRail;
        boolean portraitScene;
        int customMin = WorkspaceStyle.MIN_CUSTOM_SIDE_RAIL_DP;
        int customMax = WorkspaceStyle.MAX_CUSTOM_SIDE_RAIL_DP;
        boolean dragHorizontal;
        boolean dragPortrait;
        int dragCustomMin = WorkspaceStyle.MIN_CUSTOM_SIDE_RAIL_DP;
        int dragCustomMax = WorkspaceStyle.MAX_CUSTOM_SIDE_RAIL_DP;
        final SliderDragController customDrag = new SliderDragController();
        final SliderDragController scaleDrag = new SliderDragController();
        boolean syncingSliders;

        DirectStyleBinding(WorkbenchDialog dialog, Actions actions,
                           StageMenuPresentation.DirectTab initialDrawer,
                           TriggerChip railTrigger, TriggerChip primaryTrigger,
                           View drawerContainer, View railPane, View primaryPane,
                           TextView posSummary, View railSubContainer, TextView cardSummary,
                           LinearLayout customDrawer, TextView customTitle, TextView customValue,
                           TextView customReset, SeekBar customSlider,
                           View tiltRow, TextView tiltSummary,
                           TextView aspectSummary, TextView scaleSummary,
                           LinearLayout scaleDrawer, TextView scaleHint, TextView scaleValue,
                           TextView scaleReset, SeekBar scaleSlider,
                           Runnable onFullscreenSync) {
            this.dialog = dialog;
            this.actions = actions;
            this.openDrawer = initialDrawer;
            this.railTrigger = railTrigger;
            this.primaryTrigger = primaryTrigger;
            this.drawerContainer = drawerContainer;
            this.railPane = railPane;
            this.primaryPane = primaryPane;
            this.posSummary = posSummary;
            this.railSubContainer = railSubContainer;
            this.cardSummary = cardSummary;
            this.customDrawer = customDrawer;
            this.customTitle = customTitle;
            this.customValue = customValue;
            this.customReset = customReset;
            this.customSlider = customSlider;
            this.tiltRow = tiltRow;
            this.tiltSummary = tiltSummary;
            this.aspectSummary = aspectSummary;
            this.scaleSummary = scaleSummary;
            this.scaleDrawer = scaleDrawer;
            this.scaleHint = scaleHint;
            this.scaleValue = scaleValue;
            this.scaleReset = scaleReset;
            this.scaleSlider = scaleSlider;
            this.onFullscreenSync = onFullscreenSync;
        }

        void cancelActiveSliderPreview(Context c) {
            boolean cancelledCustom = customDrag.cancelActiveDrag();
            boolean cancelledScale = scaleDrag.cancelActiveDrag();
            if (!cancelledCustom && !cancelledScale) return;
            if (cancelledCustom) customDrawer.setBackground(WorkbenchUi.field(c, 12));
            if (cancelledScale) scaleDrawer.setBackground(WorkbenchUi.field(c, 12));
            dialog.setPreviewPeek(false, null);
            actions.cancelStylePreview();
        }

        private static String railLabel(int dp) { return dp + " dp"; }
        private static String scaleLabel(int percent) { return percent + "%"; }

        static int effectiveDefaultCustomDp(boolean horiz, boolean portrait, int min, int max) {
            return Math.max(min, Math.min(max, WorkspaceStyle.defaultCustomRailDpFor(horiz, portrait)));
        }

        void toggleDrawer(Context c, StageMenuPresentation.DirectTab tab, WorkspaceStyle style,
                          boolean phonePortrait, boolean portrait, boolean fullscreen) {
            openDrawer = (openDrawer == tab) ? null : tab;
            sync(c, style, phonePortrait, portrait, fullscreen);
        }

        void sync(Context c, WorkspaceStyle style, boolean phonePortrait, boolean portrait, boolean fullscreen) {
            StageMenuPresentation.RailPosition pos = StageMenuPresentation.RailPosition.resolve(style, phonePortrait);
            StageMenuPresentation.CardStyleOption card = StageMenuPresentation.CardStyleOption.resolve(style.cardMode);
            StageMenuPresentation.RailTiltOption tilt = StageMenuPresentation.RailTiltOption.resolve(style.flatRail);
            StageMenuPresentation.AspectOption aspect = StageMenuPresentation.AspectOption.resolve(style.aspectRatio);
            boolean hidden = pos == StageMenuPresentation.RailPosition.HIDDEN;
            boolean horiz = pos == StageMenuPresentation.RailPosition.TOP || pos == StageMenuPresentation.RailPosition.BOTTOM;
            boolean tiltVisible = !hidden && card != StageMenuPresentation.CardStyleOption.ICONS;
            boolean customVisible = !hidden && card == StageMenuPresentation.CardStyleOption.CUSTOM;

            if (customDrag.isDragging() && (horiz != dragHorizontal || portrait != dragPortrait || !customVisible)) {
                cancelActiveSliderPreview(c);
                style = actions.currentStyle();
            } else if (scaleDrag.isDragging() && fullscreen) {
                cancelActiveSliderPreview(c);
                style = actions.currentStyle();
            }

            horizontalRail = horiz;
            portraitScene = portrait;
            customMin = StageLayout.customRailMinDp(horiz);
            customMax = Math.max(customMin, actions.customRailMaxDp(horiz));
            int customDp = Math.max(customMin, Math.min(customMax, style.customRailDpFor(horiz, portrait)));
            int scalePct = Math.max(60, Math.min(100, Math.round(style.primaryScale * 100f)));

            String railSummaryText = hidden ? "已隐藏"
                    : pos.shortLabel + " · " + (customVisible ? (customDp + "dp") : card.label);
            String primarySummaryText = fullscreen ? "工作台全屏"
                    : aspect.label + " · " + scalePct + "%";

            railTrigger.apply(c, openDrawer == StageMenuPresentation.DirectTab.RAIL, railSummaryText);
            primaryTrigger.apply(c, openDrawer == StageMenuPresentation.DirectTab.PRIMARY, primarySummaryText);

            boolean layoutHeightChanged = false;
            int nextDrawerVis = openDrawer != null ? View.VISIBLE : View.GONE;
            int nextRailVis = openDrawer == StageMenuPresentation.DirectTab.RAIL ? View.VISIBLE : View.GONE;
            int nextPrimaryVis = openDrawer == StageMenuPresentation.DirectTab.PRIMARY ? View.VISIBLE : View.GONE;
            if (drawerContainer.getVisibility() != nextDrawerVis) {
                drawerContainer.setVisibility(nextDrawerVis);
                layoutHeightChanged = true;
            }
            if (railPane.getVisibility() != nextRailVis) {
                railPane.setVisibility(nextRailVis);
                layoutHeightChanged = true;
            }
            if (primaryPane.getVisibility() != nextPrimaryVis) {
                primaryPane.setVisibility(nextPrimaryVis);
                layoutHeightChanged = true;
            }

            posSummary.setText(pos.summaryLabel);
            for (SegmentButton<StageMenuPresentation.RailPosition> btn : posButtons) {
                btn.apply(c, btn.value == pos, true);
            }

            // Collapse invalid rail sub-options cleanly when rail is hidden.
            int nextSubVis = hidden ? View.GONE : View.VISIBLE;
            if (railSubContainer.getVisibility() != nextSubVis) {
                railSubContainer.setVisibility(nextSubVis);
                layoutHeightChanged = true;
            }
            String railText = customVisible ? railLabel(customDp) : null;
            cardSummary.setText(customVisible
                    ? c.getString(R.string.stage_custom_rail_summary, railText) : card.label);
            for (SegmentButton<StageMenuPresentation.CardStyleOption> btn : cardButtons) {
                btn.apply(c, btn.value == card, !hidden);
            }

            int nextCustomVis = customVisible ? View.VISIBLE : View.GONE;
            if (customDrawer.getVisibility() != nextCustomVis) {
                customDrawer.setVisibility(nextCustomVis);
                layoutHeightChanged = true;
            }
            if (customVisible && !customDrag.isDragging()) {
                boolean adjustable = customMax > customMin;
                customTitle.setText(horiz ? "主窗 / 顶底栏分隔" : "主窗 / 应用栏分隔");
                customValue.setText(railText);
                int defaultDp = effectiveDefaultCustomDp(horiz, portrait, customMin, customMax);
                customReset.setVisibility(adjustable && customDp != defaultDp ? View.VISIBLE : View.GONE);
                customSlider.setEnabled(adjustable);
                syncingSliders = true;
                try {
                    customSlider.setMax(Math.max(0, customMax - customMin));
                    customSlider.setProgress(Math.max(0, customDp - customMin));
                } finally {
                    syncingSliders = false;
                }
                customSlider.setContentDescription(horiz ? "主窗与顶底栏分隔高度" : "主窗与应用栏分隔宽度");
            }

            int nextTiltVis = tiltVisible ? View.VISIBLE : View.GONE;
            if (tiltRow.getVisibility() != nextTiltVis) {
                tiltRow.setVisibility(nextTiltVis);
                layoutHeightChanged = true;
            }
            if (tiltVisible) {
                tiltSummary.setText(tilt.label);
                for (SegmentButton<StageMenuPresentation.RailTiltOption> btn : tiltButtons) {
                    btn.apply(c, btn.value == tilt, true);
                }
            }

            aspectSummary.setText(fullscreen ? "全屏铺满（点任意比例退出）" : aspect.summary);
            for (SegmentButton<StageMenuPresentation.AspectOption> btn : aspectButtons) {
                btn.apply(c, !fullscreen && btn.value == aspect, true);
            }

            String scaleText = scaleLabel(scalePct);
            scaleSummary.setText(fullscreen ? "全屏铺满" : scaleText);
            scaleSummary.setTextColor(fullscreen ? WorkbenchUi.MUTED_READABLE : WorkbenchUi.INK);
            scaleDrawer.setAlpha(fullscreen ? .52f : 1f);
            scaleHint.setText(fullscreen ? "工作台全屏下自动铺满，退出全屏后可调缩放" : "纯画面缩放（不改应用分辨率）");
            scaleSlider.setEnabled(!fullscreen);
            scaleReset.setEnabled(!fullscreen);
            if (!scaleDrag.isDragging()) {
                scaleValue.setText(scaleText);
                scaleReset.setVisibility(!fullscreen && scalePct != 100 ? View.VISIBLE : View.GONE);
                syncingSliders = true;
                try {
                    scaleSlider.setProgress(scalePct - 60);
                } finally {
                    syncingSliders = false;
                }
            }
            if (layoutHeightChanged && dialog.isShowing()) {
                dialog.fit();
            }
            if (onFullscreenSync != null) onFullscreenSync.run();
        }
    }

    private static final class SegmentButton<T> {
        final T value;
        final LinearLayout container;
        final ImageView icon;
        final TextView label;
        final WorkbenchIcon.Kind iconKind;
        Boolean appliedSelected;
        Boolean appliedEnabled;

        SegmentButton(T value, LinearLayout container, ImageView icon, TextView label, WorkbenchIcon.Kind iconKind) {
            this.value = value;
            this.container = container;
            this.icon = icon;
            this.label = label;
            this.iconKind = iconKind;
        }

        void apply(Context c, boolean selected, boolean enabled) {
            if (appliedSelected != null && appliedSelected == selected
                    && appliedEnabled != null && appliedEnabled == enabled) {
                return;
            }
            appliedSelected = selected;
            appliedEnabled = enabled;
            container.setEnabled(enabled);
            container.setSelected(selected);
            container.setAlpha(enabled ? 1f : .40f);
            // Frameless inside segmentedTrack: only the active pill lights up.
            container.setBackground(selected ? WorkbenchUi.shape(c, WorkbenchUi.ACCENT, 9) : WorkbenchUi.touch(c, 0, 9));
            int fg = selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE;
            label.setTextColor(fg);
            if (icon != null && iconKind != null) {
                icon.setImageDrawable(new WorkbenchIcon(iconKind, selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE));
            }
        }
    }

    private static final class HeroCardViews {
        final LinearLayout card;
        final ImageView icon;
        final TextView title;
        final TextView badge;
        final TextView subtitle;

        HeroCardViews(LinearLayout card, ImageView icon, TextView title, TextView badge, TextView subtitle) {
            this.card = card;
            this.icon = icon;
            this.title = title;
            this.badge = badge;
            this.subtitle = subtitle;
        }

        void bind(Context c, WorkbenchIcon.Kind iconKind, StageMenuPresentation.Row row, boolean longClickable) {
            card.setBackground(WorkbenchUi.touchBorder(c, row.backgroundColor(), row.borderColor(), 15));
            card.setEnabled(row.enabled || longClickable);
            card.setClickable(row.enabled);
            card.setLongClickable(longClickable);
            card.setAlpha(row.enabled ? 1f : .42f);
            String desc = row.contentDescription(row.subtitle);
            card.setContentDescription(longClickable ? desc + "，长按可更换此快捷卡" : desc);
            card.setTooltipText(row.subtitle);
            icon.setImageDrawable(new WorkbenchIcon(iconKind, row.iconColor()));
            title.setText(row.label);
            title.setTextColor(row.labelColor());
            if (row.badge != null && !row.badge.isEmpty()) {
                badge.setVisibility(View.VISIBLE);
                badge.setText(row.badge);
                badge.setTextColor(row.badgeTextColor());
                badge.setBackground(WorkbenchUi.shape(c, row.badgeFillColor(), 99));
            } else {
                badge.setVisibility(View.GONE);
            }
            subtitle.setText(row.subtitle == null ? "" : row.subtitle);
            subtitle.setTextColor(row.subtitleColor());
        }
    }

    static WorkbenchDialog create(Activity activity, View anchor, String app, String memory,
                                  String powerSummary, int powerColor, boolean fullscreen,
                                  boolean multiMember, boolean railActive,
                                  boolean cardCommands, WorkspaceMode mode, boolean showPairAxis,
                                  ScreenOnMode screenOnMode, boolean powerOverlay, WorkspaceStyle style,
                                  boolean supportsTopRail, Actions actions) {
        Rect bounds = WindowCompat.currentWindowBounds(activity);
        WindowInsets insets = WindowCompat.currentWindowInsets(activity, activity.getWindow().getDecorView());
        Insets safe = WindowCompat.systemBarsAndCutoutInsets(insets);
        float density = Math.max(1f, activity.getResources().getDisplayMetrics().density);
        int usableWidthDp = Math.round(Math.max(0, bounds.width() - safe.left - safe.right) / density);
        int usableHeightDp = Math.round(Math.max(0, bounds.height() - safe.top - safe.bottom) / density);
        return create(activity, anchor, app, memory, powerSummary, powerColor, fullscreen,
                multiMember, railActive, cardCommands, mode, showPairAxis, screenOnMode, powerOverlay,
                style, supportsTopRail, usableWidthDp, usableHeightDp, actions);
    }

    static WorkbenchDialog create(Activity activity, View anchor, String app, String memory,
                                  String powerSummary, int powerColor, boolean fullscreen,
                                  boolean multiMember, boolean railActive,
                                  boolean cardCommands, WorkspaceMode mode, boolean showPairAxis,
                                  ScreenOnMode screenOnMode, boolean powerOverlay, WorkspaceStyle style,
                                  boolean supportsTopRail, int usableWidthDp, int usableHeightDp, Actions actions) {
        WorkspaceMode resolved = mode == null ? WorkspaceMode.DEFAULT : mode;
        WorkspaceModeSpec modeSpec = WorkspaceModeSpec.of(resolved);
        boolean hasApp = app != null;
        boolean nonStage = resolved != WorkspaceMode.STAGE;
        boolean parallelMode = resolved == WorkspaceMode.PARALLEL;
        StageMenuPresentation presentation = new StageMenuPresentation(
                hasApp, multiMember, fullscreen, railActive, android.os.Build.VERSION.SDK_INT, cardCommands,
                resolved, showPairAxis, screenOnMode, powerOverlay, actions.parallelMenusPinned(), style, supportsTopRail,
                actions.menuSlots(), actions.isDockVisible());

        boolean twoColumn = StageMenuPresentation.useTwoColumnLayout(usableWidthDp, usableHeightDp);
        StageMenuPresentation.DirectTab initialDrawer = StageMenuPresentation.shouldAutoExpandDirectControls(usableHeightDp, twoColumn)
                ? StageMenuPresentation.DirectTab.RAIL : null;

        String surfaceTitle = nonStage ? modeSpec.shortLabel : "工作台";
        int preferredWidthDp = twoColumn ? 660 : 460;
        WorkbenchDialog d = new WorkbenchDialog(activity, surfaceTitle, null, preferredWidthDp).anchoredTo(anchor).menuSurface();
        View layoutMarker = new View(d.getContext());
        layoutMarker.setTag(TWO_COLUMN_STATE_TAG);
        layoutMarker.setSelected(twoColumn);
        layoutMarker.setVisibility(View.GONE);
        d.body.addView(layoutMarker, new LinearLayout.LayoutParams(0, 0));

        // Sticky top header stays visible regardless of body scrolling.
        d.setStickyHeader(buildStickyHeader(d, hasApp ? app : surfaceTitle, actions.appIcon(), hasApp,
                memory, powerSummary, powerColor, twoColumn, actions::back, actions::memory));

        LinearLayout primaryCol;
        LinearLayout secondaryCol;
        if (twoColumn) {
            LinearLayout columns = new LinearLayout(d.getContext());
            columns.setBaselineAligned(false);
            primaryCol = WorkbenchUi.column(d.getContext());
            secondaryCol = WorkbenchUi.column(d.getContext());
            columns.addView(primaryCol, new LinearLayout.LayoutParams(0, -2, 1.08f));
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -2, 0.92f);
            rightLp.leftMargin = WorkbenchUi.dp(d.getContext(), 10);
            columns.addView(secondaryCol, rightLp);
            d.body.addView(columns, new LinearLayout.LayoutParams(-1, -2));
        } else {
            primaryCol = d.body;
            secondaryCol = d.body;
        }

        modeStrip(d, primaryCol, presentation.modeRow(), resolved, twoColumn, actions::switchMode);

        final DirectStyleBinding[] directHolder = new DirectStyleBinding[1];
        final Runnable[] heroSyncHolder = new Runnable[1];
        Runnable onFullscreenToggled = () -> {
            if (heroSyncHolder[0] != null) heroSyncHolder[0].run();
            if (directHolder[0] != null) {
                directHolder[0].sync(d.getContext(), actions.currentStyle(),
                        actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            }
        };

        heroSyncHolder[0] = heroCards(d, primaryCol, presentation.heroRows(), presentation.customHeroEditable(),
                parallelMode, hasApp, modeSpec.fullscreenLabel, actions, onFullscreenToggled);

        if (presentation.showsStageDirectControls()) {
            directHolder[0] = stageDirectControls(d, primaryCol, style == null ? WorkspaceStyle.DEFAULT : style,
                    supportsTopRail, fullscreen, initialDrawer, actions, () -> {
                        if (heroSyncHolder[0] != null) heroSyncHolder[0].run();
                    });
        } else if (!presentation.modeActionRows().isEmpty()) {
            modeActionsBlock(d, primaryCol, modeSpec.label + "操作", presentation.modeActionRows(), actions);
        }

        // Current window actions (Split/Layout + Slice + Physical/New Window).
        if (!presentation.windowActionRows().isEmpty()) {
            currentWindowBlock(d, secondaryCol, hasApp ? app : null, presentation.windowActionRows(),
                    actions.isSliceCropped(), twoColumn, actions);
        }

        // Stable 2x2 workspace grid + dedicated full-width All Settings bar.
        workspaceGridBlock(d, secondaryCol, presentation.quickActionRows(), presentation.moreEntryRow(),
                actions.transferShelfCount(), twoColumn, actions);

        // Sticky footer buttons.
        if (hasApp) {
            Button close = d.action("关闭当前窗口", false, () -> d.runAfterDismiss(actions::remove));
            styleFooterButton(close, WorkbenchUi.TILE, WorkbenchUi.LINE, WorkbenchUi.INK, twoColumn);
            close.setContentDescription("关闭当前应用窗口，保留其他窗口");
        }
        Button exit = d.action("回到主页面", false, () -> d.runAfterDismiss(actions::exit));
        styleFooterButton(exit, WorkbenchUi.DANGER_SURFACE, 0x48ff8c82, WorkbenchUi.DANGER, twoColumn);
        return d;
    }

    static boolean isTwoColumn(WorkbenchDialog dialog) {
        if (dialog == null) return false;
        View marker = dialog.findPanelViewWithTag(TWO_COLUMN_STATE_TAG);
        return marker != null && marker.isSelected();
    }

    static void updateMemorySummary(WorkbenchDialog dialog, String memory) {
        if (dialog == null) return;
        TextView value = dialog.findPanelViewWithTag(MEMORY_VALUE_TAG);
        if (value == null) return;
        value.setText(memory);
        View telemetry = dialog.findPanelViewWithTag(TELEMETRY_BAR_TAG);
        if (telemetry != null) {
            telemetry.setContentDescription("系统可用内存 " + memory + "，点击查看内存与功耗详情");
        }
    }

    static void updatePowerSummary(WorkbenchDialog dialog, String powerSummary, int powerColor) {
        if (dialog == null) return;
        View sep = dialog.findPanelViewWithTag(POWER_SEP_TAG);
        TextView value = dialog.findPanelViewWithTag(POWER_VALUE_TAG);
        if (value == null) return;
        if (powerSummary == null || powerSummary.isEmpty()) {
            value.setVisibility(View.GONE);
            if (sep != null) sep.setVisibility(View.GONE);
            return;
        }
        value.setVisibility(View.VISIBLE);
        if (sep != null) sep.setVisibility(View.VISIBLE);
        if (!powerSummary.contentEquals(value.getText())) value.setText(powerSummary);
        value.setTextColor(powerColor);
    }

    static void updateDirectStyle(WorkbenchDialog dialog, WorkspaceStyle style, boolean phonePortrait, boolean fullscreen) {
        updateDirectStyle(dialog, style, phonePortrait, phonePortrait, fullscreen);
    }

    static void updateDirectStyle(WorkbenchDialog dialog, WorkspaceStyle style, boolean phonePortrait, boolean portrait, boolean fullscreen) {
        if (dialog == null || dialog.body == null) return;
        Object binding = dialog.body.getTag(R.id.stage_direct_style);
        if (binding instanceof DirectStyleBinding) {
            ((DirectStyleBinding) binding).sync(dialog.getContext(), style == null ? WorkspaceStyle.DEFAULT : style, phonePortrait, portrait, fullscreen);
        }
    }

    static void cancelActiveSliderPreview(WorkbenchDialog dialog) {
        if (dialog == null || dialog.body == null) return;
        Object binding = dialog.body.getTag(R.id.stage_direct_style);
        if (binding instanceof DirectStyleBinding) {
            ((DirectStyleBinding) binding).cancelActiveSliderPreview(dialog.getContext());
        }
    }

    private static View buildStickyHeader(WorkbenchDialog d, String title, Drawable appIcon, boolean hasApp,
                                          String memory, String powerSummary, int powerColor, boolean compactSingleLine,
                                          Runnable backAction, Runnable memoryAction) {
        Context c = d.getContext();
        LinearLayout container = WorkbenchUi.column(c);

        LinearLayout topRow = new LinearLayout(c);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        if (hasApp && appIcon != null) {
            ImageView icon = new ImageView(c);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            StageDock.bindIcon(icon, appIcon);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int iconSize = WorkbenchUi.dp(c, compactSingleLine ? 22 : 26);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
            iconLp.rightMargin = WorkbenchUi.dp(c, 8);
            topRow.addView(icon, iconLp);
        } else if (hasApp) {
            View dot = new View(c);
            dot.setBackground(WorkbenchUi.shape(c, WorkbenchUi.SUCCESS, 4));
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 8));
            dotParams.rightMargin = WorkbenchUi.dp(c, 8);
            topRow.addView(dot, dotParams);
        }

        TextView name = WorkbenchUi.text(c, title, compactSingleLine ? 15f : 16f, WorkbenchUi.INK);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        topRow.addView(name, compactSingleLine
                ? new LinearLayout.LayoutParams(-2, -2)
                : new LinearLayout.LayoutParams(0, -2, 1));

        if (compactSingleLine) {
            LinearLayout inlineTele = buildTelemetryBar(d, memory, powerSummary, powerColor, true, memoryAction);
            LinearLayout.LayoutParams teleLp = new LinearLayout.LayoutParams(0, -2, 1);
            teleLp.leftMargin = WorkbenchUi.dp(c, 10);
            teleLp.rightMargin = WorkbenchUi.dp(c, 8);
            topRow.addView(inlineTele, teleLp);
        }

        if (hasApp) {
            LinearLayout backBtn = new LinearLayout(c);
            backBtn.setGravity(Gravity.CENTER);
            backBtn.setMinimumHeight(WorkbenchUi.dp(c, compactSingleLine ? 30 : 32));
            backBtn.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 5));
            backBtn.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 99));
            backBtn.setFocusable(true);
            backBtn.setContentDescription("向当前应用发送一次返回");
            backBtn.setTooltipText("向当前应用发送一次返回");
            backBtn.addView(WorkbenchUi.icon(c, WorkbenchIcon.Kind.BACK, WorkbenchUi.INK),
                    new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 14)));
            TextView backLabel = WorkbenchUi.text(c, "返回", 12, WorkbenchUi.INK);
            backLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(-2, -2);
            backLp.leftMargin = WorkbenchUi.dp(c, 4);
            backBtn.addView(backLabel, backLp);
            backBtn.setOnClickListener(v -> d.runAfterDismiss(backAction));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = WorkbenchUi.dp(c, 8);
            topRow.addView(backBtn, lp);
        }

        FrameLayout closeBtn = new FrameLayout(c);
        int closeSize = WorkbenchUi.dp(c, compactSingleLine ? 30 : 32);
        closeBtn.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 99));
        closeBtn.setFocusable(true);
        closeBtn.setContentDescription("收起主菜单");
        closeBtn.setTooltipText("收起主菜单");
        closeBtn.addView(WorkbenchUi.icon(c, WorkbenchIcon.Kind.CLOSE, WorkbenchUi.MUTED_READABLE),
                new FrameLayout.LayoutParams(WorkbenchUi.dp(c, 14), WorkbenchUi.dp(c, 14), Gravity.CENTER));
        closeBtn.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(closeSize, closeSize);
        closeLp.leftMargin = WorkbenchUi.dp(c, 7);
        topRow.addView(closeBtn, closeLp);

        container.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

        if (!compactSingleLine) {
            LinearLayout telemetryBar = buildTelemetryBar(d, memory, powerSummary, powerColor, false, memoryAction);
            LinearLayout.LayoutParams teleLp = new LinearLayout.LayoutParams(-1, -2);
            teleLp.topMargin = WorkbenchUi.dp(c, 8);
            container.addView(telemetryBar, teleLp);
        }

        View divider = new View(c);
        divider.setBackgroundColor(0x18ffffff);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-1, Math.max(1, WorkbenchUi.dp(c, 1)));
        divLp.topMargin = WorkbenchUi.dp(c, compactSingleLine ? 8 : 9);
        divLp.bottomMargin = WorkbenchUi.dp(c, compactSingleLine ? 7 : 8);
        container.addView(divider, divLp);
        return container;
    }

    private static LinearLayout buildTelemetryBar(WorkbenchDialog d, String memory, String powerSummary,
                                                  int powerColor, boolean inline, Runnable memoryAction) {
        Context c = d.getContext();
        LinearLayout bar = new LinearLayout(c);
        bar.setTag(TELEMETRY_BAR_TAG);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, inline ? 5 : 6),
                WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, inline ? 5 : 6));
        bar.setBackground(WorkbenchUi.touch(c, WorkbenchUi.GROUP, 11));
        bar.setFocusable(true);
        bar.setContentDescription("系统可用内存 " + memory + "，点击查看内存与功耗详情");
        bar.setTooltipText("查看内存与功耗详情");

        TextView memPrefix = WorkbenchUi.text(c, inline ? "内存" : "可用内存", 12, WorkbenchUi.MUTED_READABLE);
        memPrefix.setMaxLines(1);
        bar.addView(memPrefix);

        TextView memValue = WorkbenchUi.text(c, memory, 12, WorkbenchUi.INK);
        memValue.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        memValue.setFontFeatureSettings("tnum");
        memValue.setMaxLines(1);
        memValue.setTag(MEMORY_VALUE_TAG);
        LinearLayout.LayoutParams memLp = new LinearLayout.LayoutParams(-2, -2);
        memLp.leftMargin = WorkbenchUi.dp(c, 5);
        bar.addView(memValue, memLp);

        boolean hasPower = powerSummary != null && !powerSummary.isEmpty();
        TextView sep = WorkbenchUi.text(c, "·", 12, 0x66ffffff);
        sep.setTag(POWER_SEP_TAG);
        sep.setVisibility(hasPower ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(-2, -2);
        sepLp.leftMargin = WorkbenchUi.dp(c, 7);
        sepLp.rightMargin = WorkbenchUi.dp(c, 7);
        bar.addView(sep, sepLp);

        TextView powerVal = WorkbenchUi.text(c, hasPower ? powerSummary : "", 12, powerColor);
        powerVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        powerVal.setFontFeatureSettings("tnum");
        powerVal.setMaxLines(1);
        powerVal.setEllipsize(TextUtils.TruncateAt.END);
        powerVal.setTag(POWER_VALUE_TAG);
        powerVal.setVisibility(hasPower ? View.VISIBLE : View.GONE);
        bar.addView(powerVal, new LinearLayout.LayoutParams(-2, -2));

        bar.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));

        TextView detailText = WorkbenchUi.text(c, "详情", 12, WorkbenchUi.MUTED_READABLE);
        detailText.setMaxLines(1);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(-2, -2);
        detailLp.leftMargin = WorkbenchUi.dp(c, 6);
        bar.addView(detailText, detailLp);

        ImageView arrow = WorkbenchUi.icon(c, WorkbenchIcon.Kind.NEXT, WorkbenchUi.MUTED_READABLE);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 13), WorkbenchUi.dp(c, 13));
        arrowLp.leftMargin = WorkbenchUi.dp(c, 2);
        bar.addView(arrow, arrowLp);

        bar.setOnClickListener(v -> d.runAfterDismiss(memoryAction));
        return bar;
    }

    private static void modeStrip(WorkbenchDialog d, LinearLayout parent, StageMenuPresentation.Row row,
                                  WorkspaceMode mode, boolean compact, Runnable switchMode) {
        Context c = d.getContext();
        LinearLayout strip = new LinearLayout(c);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, compact ? 7 : 9),
                WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, compact ? 7 : 9));
        strip.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 14));
        strip.setFocusable(true);
        strip.setContentDescription("当前模式：" + row.label + "，点击切换工作台模式");

        FrameLayout iconBox = new FrameLayout(c);
        iconBox.setBackground(WorkbenchUi.shape(c, WorkbenchUi.SCOPE_BG, 10));
        iconBox.addView(WorkbenchUi.icon(c, StageModePanel.iconFor(mode), WorkbenchUi.SCOPE_INK),
                new FrameLayout.LayoutParams(WorkbenchUi.dp(c, 18), WorkbenchUi.dp(c, 18), Gravity.CENTER));
        int boxSize = WorkbenchUi.dp(c, compact ? 30 : 34);
        strip.addView(iconBox, new LinearLayout.LayoutParams(boxSize, boxSize));

        LinearLayout words = WorkbenchUi.column(c);
        TextView title = WorkbenchUi.text(c, row.label, 14, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        words.addView(title);
        TextView desc = WorkbenchUi.text(c, row.subtitle == null ? "" : row.subtitle, 12, WorkbenchUi.MUTED_READABLE);
        desc.setMaxLines(1);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
        descLp.topMargin = WorkbenchUi.dp(c, 2);
        words.addView(desc, descLp);
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, -2, 1);
        wordsLp.leftMargin = WorkbenchUi.dp(c, 10);
        wordsLp.rightMargin = WorkbenchUi.dp(c, 8);
        strip.addView(words, wordsLp);

        LinearLayout pill = new LinearLayout(c);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 5));
        pill.setBackground(WorkbenchUi.shape(c, WorkbenchUi.SCOPE_BG, 99));
        TextView pillText = WorkbenchUi.text(c, compact ? "切换" : "切换模式", 12, WorkbenchUi.SCOPE_INK);
        pillText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.addView(pillText);
        ImageView arrow = WorkbenchUi.icon(c, WorkbenchIcon.Kind.NEXT, WorkbenchUi.SCOPE_INK);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 12), WorkbenchUi.dp(c, 12));
        arrowLp.leftMargin = WorkbenchUi.dp(c, 2);
        pill.addView(arrow, arrowLp);
        strip.addView(pill);

        strip.setOnClickListener(v -> d.runAfterDismiss(switchMode));
        parent.addView(strip, new LinearLayout.LayoutParams(-1, -2));
    }

    private static Runnable heroCards(WorkbenchDialog d, LinearLayout parent, List<StageMenuPresentation.Row> rows,
                                      boolean customEditable, boolean parallelMode, boolean hasApp,
                                      String fullscreenLabel, Actions actions, Runnable onFullscreenToggled) {
        if (rows.isEmpty()) return null;
        Context c = d.getContext();

        if (customEditable) {
            LinearLayout head = new LinearLayout(c);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = WorkbenchUi.text(c, "常用快捷", 12, WorkbenchUi.MUTED_READABLE);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            head.addView(label, new LinearLayout.LayoutParams(0, -2, 1));

            TextView editHint = WorkbenchUi.text(c, "长按可换 · 自定义", 12, WorkbenchUi.SCOPE_INK);
            editHint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            editHint.setPadding(WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 2));
            editHint.setBackground(WorkbenchUi.touch(c, 0, 8));
            editHint.setFocusable(true);
            editHint.setContentDescription("自定义主菜单顶部大卡");
            editHint.setOnClickListener(v -> d.runAfterDismiss(actions::customizeMenu));
            head.addView(editHint);

            LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
            headLp.topMargin = WorkbenchUi.dp(c, 10);
            headLp.bottomMargin = WorkbenchUi.dp(c, 5);
            head.setPadding(WorkbenchUi.dp(c, 2), 0, WorkbenchUi.dp(c, 2), 0);
            parent.addView(head, headLp);
        }

        LinearLayout container = new LinearLayout(c);
        container.setBaselineAligned(false);
        LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(-1, -2);
        if (!customEditable) containerParams.topMargin = WorkbenchUi.dp(c, 9);
        List<Runnable> fullscreenSyncs = new ArrayList<>();

        for (StageMenuPresentation.Row row : rows) {
            WorkbenchIcon.Kind iconKind = iconForCommand(row.command);
            LinearLayout card = WorkbenchUi.column(c);
            card.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
            card.setFocusable(true);

            LinearLayout topRow = new LinearLayout(c);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = WorkbenchUi.icon(c, iconKind, row.iconColor());
            topRow.addView(icon, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 17), WorkbenchUi.dp(c, 17)));
            TextView title = WorkbenchUi.text(c, row.label, 13.5f, row.labelColor());
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1);
            titleLp.leftMargin = WorkbenchUi.dp(c, 6);
            titleLp.rightMargin = WorkbenchUi.dp(c, 4);
            topRow.addView(title, titleLp);

            TextView badge = WorkbenchUi.text(c, "", 12, row.badgeTextColor());
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setPadding(WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 7), WorkbenchUi.dp(c, 2));
            topRow.addView(badge);
            card.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

            TextView subtitle = WorkbenchUi.text(c, "", 12, row.subtitleColor());
            subtitle.setMaxLines(1);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = WorkbenchUi.dp(c, 5);
            card.addView(subtitle, subLp);

            HeroCardViews views = new HeroCardViews(card, icon, title, badge, subtitle);
            boolean canLongPress = row.slotIndex >= 0;

            if (row.command == StageMenuPresentation.Command.DOCK_VISIBLE) {
                card.setOnClickListener(v -> {
                    if (!parallelMode && actions.isFullscreen()) {
                        views.bind(c, iconKind,
                                StageMenuPresentation.dockVisibleRow(actions.isDockVisible(), true, false)
                                        .withSlotIndex(row.slotIndex), canLongPress);
                        return;
                    }
                    actions.toggleDockVisible();
                    views.bind(c, iconKind,
                            StageMenuPresentation.dockVisibleRow(actions.isDockVisible(), actions.isFullscreen(), parallelMode)
                                    .withSlotIndex(row.slotIndex), canLongPress);
                });
            } else if (row.command == StageMenuPresentation.Command.WORKSPACE_FULLSCREEN) {
                // In-place fullscreen toggle (no menu dismissal), syncing dependent tiles & sliders immediately.
                card.setOnClickListener(v -> {
                    if (!hasApp && !actions.isFullscreen()) return;
                    actions.setFullscreen(!actions.isFullscreen());
                    if (onFullscreenToggled != null) onFullscreenToggled.run();
                });
            } else if (row.enabled) {
                if (row.command == StageMenuPresentation.Command.RAIL_ACTIVITY) {
                    card.setOnClickListener(v -> {
                        actions.railActivity();
                        views.bind(c, iconKind,
                                StageMenuPresentation.railActivityRow(actions.isRailActive(), parallelMode, android.os.Build.VERSION.SDK_INT)
                                        .withSlotIndex(row.slotIndex), canLongPress);
                    });
                } else if (row.command == StageMenuPresentation.Command.PIN_PARALLEL_MENUS) {
                    card.setOnClickListener(v -> {
                        actions.setParallelMenusPinned(!actions.parallelMenusPinned());
                        views.bind(c, iconKind,
                                StageMenuPresentation.parallelMenusRow(actions.parallelMenusPinned())
                                        .withSlotIndex(row.slotIndex), canLongPress);
                    });
                } else if (row.command == StageMenuPresentation.Command.POWER_OVERLAY) {
                    card.setOnClickListener(v -> {
                        actions.powerOverlay();
                        views.bind(c, iconKind,
                                StageMenuPresentation.powerOverlayRow(actions.isPowerOverlay())
                                        .withSlotIndex(row.slotIndex), canLongPress);
                    });
                } else {
                    Runnable handler = handlerFor(row.command, actions);
                    card.setOnClickListener(v -> d.runAfterDismiss(handler));
                }
            }
            if (canLongPress) {
                int slotIndex = row.slotIndex;
                card.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    d.runAfterDismiss(() -> actions.editHeroSlot(slotIndex));
                    return true;
                });
            }
            views.bind(c, iconKind, row, canLongPress);

            if (row.command == StageMenuPresentation.Command.DOCK_VISIBLE) {
                int slotIndex = row.slotIndex;
                fullscreenSyncs.add(() -> views.bind(c, iconKind,
                        StageMenuPresentation.dockVisibleRow(actions.isDockVisible(), actions.isFullscreen(), parallelMode)
                                .withSlotIndex(slotIndex), canLongPress));
            } else if (row.command == StageMenuPresentation.Command.WORKSPACE_FULLSCREEN) {
                int slotIndex = row.slotIndex;
                fullscreenSyncs.add(() -> views.bind(c, iconKind,
                        StageMenuPresentation.fullscreenRow(actions.isFullscreen(), hasApp, parallelMode, fullscreenLabel)
                                .withSlotIndex(slotIndex), canLongPress));
            }

            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(0, -2, 1);
            if (container.getChildCount() > 0) cardParams.leftMargin = WorkbenchUi.dp(c, 8);
            container.addView(card, cardParams);
        }
        parent.addView(container, containerParams);
        if (fullscreenSyncs.isEmpty()) return null;
        return () -> { for (Runnable sync : fullscreenSyncs) sync.run(); };
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private static DirectStyleBinding stageDirectControls(WorkbenchDialog d, LinearLayout parent,
                                                          WorkspaceStyle initialStyle,
                                                          boolean supportsTopRail, boolean fullscreen,
                                                          StageMenuPresentation.DirectTab initialDrawer,
                                                          Actions actions, Runnable onFullscreenSync) {
        Context c = d.getContext();

        // Compact dual trigger chips: keeps portrait phones single-screen until user expands.
        LinearLayout triggerRow = new LinearLayout(c);
        triggerRow.setBaselineAligned(false);
        TriggerChip railTrigger = buildTriggerChip(c, StageMenuPresentation.DirectTab.RAIL, "应用栏调节");
        TriggerChip primaryTrigger = buildTriggerChip(c, StageMenuPresentation.DirectTab.PRIMARY, "主窗调节");
        triggerRow.addView(railTrigger.container, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams rightTrigLp = new LinearLayout.LayoutParams(0, -2, 1);
        rightTrigLp.leftMargin = WorkbenchUi.dp(c, 8);
        triggerRow.addView(primaryTrigger.container, rightTrigLp);
        LinearLayout.LayoutParams trigRowLp = new LinearLayout.LayoutParams(-1, -2);
        trigRowLp.topMargin = WorkbenchUi.dp(c, 8);
        parent.addView(triggerRow, trigRowLp);

        // Expandable live-control drawer container (uses frameless segmented tracks inside).
        LinearLayout box = WorkbenchUi.column(c);
        box.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
        box.setBackground(WorkbenchUi.groupCard(c, 15));

        LinearLayout railPane = WorkbenchUi.column(c);
        TextView posSummary = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        posSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        railPane.addView(sectionHeader(c, "位置", posSummary));

        LinearLayout posGroup = buildSegmentedTrack(c);
        LinearLayout.LayoutParams posGroupLp = new LinearLayout.LayoutParams(-1, -2);
        posGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        railPane.addView(posGroup, posGroupLp);

        LinearLayout railSubContainer = WorkbenchUi.column(c);
        LinearLayout.LayoutParams subContainerLp = new LinearLayout.LayoutParams(-1, -2);
        subContainerLp.topMargin = WorkbenchUi.dp(c, 10);

        TextView cardSummary = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        cardSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        railSubContainer.addView(sectionHeader(c, "样式与宽度", cardSummary));
        LinearLayout cardGroup = buildSegmentedTrack(c);
        LinearLayout.LayoutParams cardGroupLp = new LinearLayout.LayoutParams(-1, -2);
        cardGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        railSubContainer.addView(cardGroup, cardGroupLp);

        LinearLayout customDrawer = buildSliderDrawer(c);
        LinearLayout.LayoutParams customDrawerLp = new LinearLayout.LayoutParams(-1, -2);
        customDrawerLp.topMargin = WorkbenchUi.dp(c, 8);
        TextView customTitle = WorkbenchUi.text(c, "主窗 / 应用栏分隔", 12, WorkbenchUi.MUTED_READABLE);
        customTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView customValue = buildSliderValueView(c);
        TextView customReset = buildResetPill(c, "重置");
        customDrawer.addView(buildSliderHeader(c, customTitle, customValue, customReset));
        SeekBar customSlider = buildCompactSeekBar(c, "主窗与应用栏分隔");
        customDrawer.addView(customSlider, new LinearLayout.LayoutParams(-1, WorkbenchUi.dp(c, 36)));
        LinearLayout customEnds = new LinearLayout(c);
        customEnds.setPadding(WorkbenchUi.dp(c, 2), 0, WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 2));
        TextView mainMore = WorkbenchUi.text(c, "主窗更大", 12, WorkbenchUi.MUTED_READABLE);
        TextView railMore = WorkbenchUi.text(c, "应用栏更大", 12, WorkbenchUi.MUTED_READABLE);
        customEnds.addView(mainMore, new LinearLayout.LayoutParams(0, -2, 1));
        customEnds.addView(railMore);
        customDrawer.addView(customEnds);
        railSubContainer.addView(customDrawer, customDrawerLp);

        LinearLayout tiltRow = WorkbenchUi.column(c);
        LinearLayout.LayoutParams tiltRowLp = new LinearLayout.LayoutParams(-1, -2);
        tiltRowLp.topMargin = WorkbenchUi.dp(c, 10);
        TextView tiltSummary = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        tiltSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tiltRow.addView(sectionHeader(c, "卡片视角", tiltSummary));
        LinearLayout tiltGroup = buildSegmentedTrack(c);
        LinearLayout.LayoutParams tiltGroupLp = new LinearLayout.LayoutParams(-1, -2);
        tiltGroupLp.topMargin = WorkbenchUi.dp(c, 6);
        tiltRow.addView(tiltGroup, tiltGroupLp);
        railSubContainer.addView(tiltRow, tiltRowLp);
        railPane.addView(railSubContainer, subContainerLp);
        box.addView(railPane, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout primaryPane = WorkbenchUi.column(c);
        TextView aspectSummary = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        aspectSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        primaryPane.addView(sectionHeader(c, "画面比例", aspectSummary));

        LinearLayout aspectTrack = buildSegmentedTrack(c);
        LinearLayout.LayoutParams aspectTrackLp = new LinearLayout.LayoutParams(-1, -2);
        aspectTrackLp.topMargin = WorkbenchUi.dp(c, 6);
        primaryPane.addView(aspectTrack, aspectTrackLp);

        TextView scaleSummary = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        scaleSummary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout scaleHeader = sectionHeader(c, "显示缩放", scaleSummary);
        LinearLayout.LayoutParams scaleHeadLp = new LinearLayout.LayoutParams(-1, -2);
        scaleHeadLp.topMargin = WorkbenchUi.dp(c, 10);
        primaryPane.addView(scaleHeader, scaleHeadLp);

        LinearLayout scaleDrawer = buildSliderDrawer(c);
        LinearLayout.LayoutParams scaleDrawerLp = new LinearLayout.LayoutParams(-1, -2);
        scaleDrawerLp.topMargin = WorkbenchUi.dp(c, 6);
        TextView scaleHint = WorkbenchUi.text(c, "纯画面缩放（不改应用分辨率）", 12, WorkbenchUi.MUTED_READABLE);
        TextView scaleValue = buildSliderValueView(c);
        TextView scaleReset = buildResetPill(c, "100%");
        scaleDrawer.addView(buildSliderHeader(c, scaleHint, scaleValue, scaleReset));
        SeekBar scaleSlider = buildCompactSeekBar(c, "主窗显示缩放");
        scaleSlider.setMax(40);
        scaleDrawer.addView(scaleSlider, new LinearLayout.LayoutParams(-1, WorkbenchUi.dp(c, 36)));
        primaryPane.addView(scaleDrawer, scaleDrawerLp);
        box.addView(primaryPane, new LinearLayout.LayoutParams(-1, -2));

        DirectStyleBinding binding = new DirectStyleBinding(
                d, actions, initialDrawer,
                railTrigger, primaryTrigger, box, railPane, primaryPane,
                posSummary, railSubContainer, cardSummary,
                customDrawer, customTitle, customValue, customReset, customSlider,
                tiltRow, tiltSummary,
                aspectSummary, scaleSummary,
                scaleDrawer, scaleHint, scaleValue, scaleReset, scaleSlider,
                onFullscreenSync);
        d.body.setTag(R.id.stage_direct_style, binding);

        railTrigger.container.setOnClickListener(v -> binding.toggleDrawer(c, StageMenuPresentation.DirectTab.RAIL,
                actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen()));
        primaryTrigger.container.setOnClickListener(v -> binding.toggleDrawer(c, StageMenuPresentation.DirectTab.PRIMARY,
                actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen()));

        for (StageMenuPresentation.RailPosition pos : StageMenuPresentation.RailPosition.options()) {
            WorkbenchIcon.Kind iconKind = iconForRailPosition(pos);
            SegmentButton<StageMenuPresentation.RailPosition> btn = buildIconSegment(c, pos, iconKind, pos.shortLabel);
            btn.container.setContentDescription("应用栏位置：" + pos.summaryLabel);
            btn.container.setOnClickListener(v -> {
                actions.applyRailPosition(pos);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (posGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            posGroup.addView(btn.container, lp);
            binding.posButtons.add(btn);
        }

        for (StageMenuPresentation.CardStyleOption opt : StageMenuPresentation.CardStyleOption.values()) {
            SegmentButton<StageMenuPresentation.CardStyleOption> btn = buildTextSegment(c, opt, opt.label);
            btn.container.setContentDescription("应用栏样式：" + opt.label);
            btn.container.setOnClickListener(v -> {
                actions.applyCardMode(opt.mode);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (cardGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            cardGroup.addView(btn.container, lp);
            binding.cardButtons.add(btn);
        }

        customReset.setOnClickListener(v -> {
            int defaultDp = DirectStyleBinding.effectiveDefaultCustomDp(
                    binding.horizontalRail, binding.portraitScene, binding.customMin, binding.customMax);
            actions.commitCustomRailDimension(binding.horizontalRail, binding.portraitScene, defaultDp);
            binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
        });
        customSlider.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) binding.customDrag.onTouchDown();
            else if (action == MotionEvent.ACTION_CANCEL) binding.customDrag.onTouchCancel();
            return false;
        });
        customSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                binding.customDrag.onStartTracking();
                binding.dragHorizontal = binding.horizontalRail;
                binding.dragPortrait = binding.portraitScene;
                binding.dragCustomMin = binding.customMin;
                binding.dragCustomMax = binding.customMax;
                customDrawer.setBackground(WorkbenchUi.menuPanel(c, 13));
                d.setPreviewPeek(true, customDrawer);
            }

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                SliderDragController.ProgressAction effect =
                        binding.customDrag.onProgressChanged(binding.syncingSliders, fromUser);
                if (effect == SliderDragController.ProgressAction.IGNORE) return;
                boolean horiz = binding.customDrag.isDragging() ? binding.dragHorizontal : binding.horizontalRail;
                boolean portrait = binding.customDrag.isDragging() ? binding.dragPortrait : binding.portraitScene;
                int min = binding.customDrag.isDragging() ? binding.dragCustomMin : binding.customMin;
                int max = binding.customDrag.isDragging() ? binding.dragCustomMax : binding.customMax;
                int dp = min + progress;
                customValue.setText(DirectStyleBinding.railLabel(dp));
                int defaultDp = DirectStyleBinding.effectiveDefaultCustomDp(horiz, portrait, min, max);
                customReset.setVisibility(max > min && dp != defaultDp ? View.VISIBLE : View.GONE);
                if (effect == SliderDragController.ProgressAction.PREVIEW) {
                    actions.previewCustomRailDimension(horiz, portrait, dp);
                } else if (effect == SliderDragController.ProgressAction.COMMIT) {
                    actions.commitCustomRailDimension(horiz, portrait, dp);
                    binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                boolean shouldCommit = binding.customDrag.onStopTracking();
                customDrawer.setBackground(WorkbenchUi.field(c, 12));
                d.setPreviewPeek(false, customDrawer);
                if (!shouldCommit) {
                    actions.cancelStylePreview();
                } else {
                    int dp = binding.dragCustomMin + seekBar.getProgress();
                    actions.commitCustomRailDimension(binding.dragHorizontal, binding.dragPortrait, dp);
                }
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            }
        });

        for (StageMenuPresentation.RailTiltOption opt : StageMenuPresentation.RailTiltOption.values()) {
            WorkbenchIcon.Kind iconKind = opt.flat ? WorkbenchIcon.Kind.RAIL_FLAT : WorkbenchIcon.Kind.RAIL_TILTED;
            SegmentButton<StageMenuPresentation.RailTiltOption> btn = buildInlineIconSegment(c, opt, iconKind, opt.label);
            btn.container.setContentDescription("应用栏卡片视角：" + opt.label);
            btn.container.setOnClickListener(v -> {
                actions.applyFlatRail(opt.flat);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (tiltGroup.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            tiltGroup.addView(btn.container, lp);
            binding.tiltButtons.add(btn);
        }

        for (StageMenuPresentation.AspectOption opt : StageMenuPresentation.AspectOption.values()) {
            SegmentButton<StageMenuPresentation.AspectOption> btn = buildTextSegment(c, opt, opt.label);
            btn.container.setContentDescription("画面比例：" + opt.summary);
            btn.container.setOnClickListener(v -> {
                actions.applyAspectRatio(opt.ratio);
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (aspectTrack.getChildCount() > 0) lp.leftMargin = WorkbenchUi.dp(c, 3);
            aspectTrack.addView(btn.container, lp);
            binding.aspectButtons.add(btn);
        }

        scaleReset.setOnClickListener(v -> {
            actions.commitPrimaryScale(1f);
            binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
        });
        scaleSlider.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) binding.scaleDrag.onTouchDown();
            else if (action == MotionEvent.ACTION_CANCEL) binding.scaleDrag.onTouchCancel();
            return false;
        });
        scaleSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                binding.scaleDrag.onStartTracking();
                scaleDrawer.setBackground(WorkbenchUi.menuPanel(c, 13));
                d.setPreviewPeek(true, scaleDrawer);
            }

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                SliderDragController.ProgressAction effect =
                        binding.scaleDrag.onProgressChanged(binding.syncingSliders, fromUser);
                if (effect == SliderDragController.ProgressAction.IGNORE) return;
                int pct = 60 + progress;
                scaleValue.setText(DirectStyleBinding.scaleLabel(pct));
                scaleReset.setVisibility(pct != 100 ? View.VISIBLE : View.GONE);
                if (effect == SliderDragController.ProgressAction.PREVIEW) {
                    actions.previewPrimaryScale(pct / 100f);
                } else if (effect == SliderDragController.ProgressAction.COMMIT) {
                    actions.commitPrimaryScale(pct / 100f);
                    binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                boolean shouldCommit = binding.scaleDrag.onStopTracking();
                scaleDrawer.setBackground(WorkbenchUi.field(c, 12));
                d.setPreviewPeek(false, scaleDrawer);
                if (!shouldCommit) {
                    actions.cancelStylePreview();
                } else {
                    int pct = 60 + seekBar.getProgress();
                    actions.commitPrimaryScale(pct / 100f);
                }
                binding.sync(c, actions.currentStyle(), actions.isPhonePortrait(), actions.isPortraitScene(), actions.isFullscreen());
            }
        });

        binding.sync(c, initialStyle, supportsTopRail, actions.isPortraitScene(), fullscreen);

        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(-1, -2);
        boxLp.topMargin = WorkbenchUi.dp(c, 7);
        parent.addView(box, boxLp);
        return binding;
    }

    private static TriggerChip buildTriggerChip(Context c, StageMenuPresentation.DirectTab tab, String titleText) {
        LinearLayout container = new LinearLayout(c);
        container.setGravity(Gravity.CENTER_VERTICAL);
        container.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 9));
        container.setFocusable(true);
        container.setContentDescription(titleText + "，点按展开或收起");

        LinearLayout words = WorkbenchUi.column(c);
        TextView title = WorkbenchUi.text(c, titleText, 13, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        words.addView(title);

        TextView summary = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
        summary.setMaxLines(1);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(-1, -2);
        sumLp.topMargin = WorkbenchUi.dp(c, 2);
        words.addView(summary, sumLp);
        container.addView(words, new LinearLayout.LayoutParams(0, -2, 1));

        TextView arrow = WorkbenchUi.text(c, "▾", 13, WorkbenchUi.MUTED_READABLE);
        LinearLayout.LayoutParams arrLp = new LinearLayout.LayoutParams(-2, -2);
        arrLp.leftMargin = WorkbenchUi.dp(c, 6);
        container.addView(arrow, arrLp);

        return new TriggerChip(tab, container, title, summary, arrow);
    }

    private static LinearLayout buildSegmentedTrack(Context c) {
        LinearLayout track = new LinearLayout(c);
        track.setBaselineAligned(false);
        track.setPadding(WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3), WorkbenchUi.dp(c, 3));
        track.setBackground(WorkbenchUi.segmentedTrack(c, 11));
        return track;
    }

    private static LinearLayout buildSliderDrawer(Context c) {
        LinearLayout drawer = WorkbenchUi.column(c);
        drawer.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 4));
        drawer.setBackground(WorkbenchUi.field(c, 12));
        return drawer;
    }

    private static TextView buildSliderValueView(Context c) {
        TextView value = WorkbenchUi.text(c, "", 12, WorkbenchUi.INK);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        value.setFontFeatureSettings("tnum");
        value.setMaxLines(1);
        return value;
    }

    private static TextView buildResetPill(Context c, String label) {
        TextView reset = WorkbenchUi.text(c, label, 12, WorkbenchUi.INK);
        reset.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        reset.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 2));
        reset.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 99));
        reset.setFocusable(true);
        reset.setContentDescription("恢复默认" + label);
        return reset;
    }

    private static LinearLayout buildSliderHeader(Context c, TextView title, TextView value, TextView reset) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(-2, -2);
        valLp.leftMargin = WorkbenchUi.dp(c, 6);
        row.addView(value, valLp);
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-2, -2);
        resetLp.leftMargin = WorkbenchUi.dp(c, 6);
        row.addView(reset, resetLp);
        return row;
    }

    private static SeekBar buildCompactSeekBar(Context c, String description) {
        SeekBar bar = new SeekBar(c);
        bar.setProgressTintList(ColorStateList.valueOf(WorkbenchUi.ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x30ffffff));
        bar.setContentDescription(description);
        return bar;
    }

    private static <T> SegmentButton<T> buildInlineIconSegment(Context c, T value, WorkbenchIcon.Kind iconKind, String text) {
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(WorkbenchUi.dp(c, 36));
        box.setPadding(WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 6));
        box.setFocusable(true);
        ImageView icon = WorkbenchUi.icon(c, iconKind, WorkbenchUi.MUTED_READABLE);
        box.addView(icon, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 15), WorkbenchUi.dp(c, 15)));
        TextView label = WorkbenchUi.text(c, text, 12.5f, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setMaxLines(1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = WorkbenchUi.dp(c, 5);
        box.addView(label, lp);
        return new SegmentButton<>(value, box, icon, label, iconKind);
    }

    private static void modeActionsBlock(WorkbenchDialog d, LinearLayout parent, String heading,
                                         List<StageMenuPresentation.Row> rows, Actions actions) {
        Context c = d.getContext();
        LinearLayout box = WorkbenchUi.column(c);
        box.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 10));
        box.setBackground(WorkbenchUi.groupCard(c, 15));
        box.addView(sectionHeader(c, heading, null));
        addTwoColumnGrid(d, box, rows, actions, 7, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = WorkbenchUi.dp(c, 9);
        parent.addView(box, lp);
    }

    private static void currentWindowBlock(WorkbenchDialog d, LinearLayout parent, String appName,
                                           List<StageMenuPresentation.Row> rows, boolean sliceCropped,
                                           boolean compact, Actions actions) {
        Context c = d.getContext();
        if (!compact) {
            String title = appName != null && !appName.isEmpty() ? "当前窗口 · " + appName : "当前窗口";
            TextView sec = WorkbenchUi.text(c, title, 12, WorkbenchUi.MUTED_READABLE);
            sec.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            sec.setMaxLines(1);
            sec.setEllipsize(TextUtils.TruncateAt.END);
            sec.setPadding(WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 5));
            parent.addView(sec, new LinearLayout.LayoutParams(-1, -2));
        }

        LinearLayout strip = new LinearLayout(c);
        strip.setBaselineAligned(false);
        for (int i = 0; i < rows.size(); i++) {
            StageMenuPresentation.Row row = rows.get(i);
            boolean activeSlice = row.command == StageMenuPresentation.Command.SLICE_WINDOW && sliceCropped;
            String label = activeSlice ? "调整裁切" : row.label;
            LinearLayout btn = WorkbenchUi.column(c);
            btn.setGravity(Gravity.CENTER);
            btn.setMinimumHeight(WorkbenchUi.dp(c, compact ? 48 : 54));
            btn.setPadding(WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 8));
            btn.setBackground(WorkbenchUi.touchBorder(c,
                    activeSlice ? WorkbenchUi.STATUS_ON_BG : WorkbenchUi.TILE,
                    activeSlice ? 0x665ce0a0 : WorkbenchUi.LINE, 13));
            btn.setFocusable(true);
            btn.setContentDescription(label);
            int fg = activeSlice ? WorkbenchUi.SUCCESS : WorkbenchUi.INK;
            btn.addView(WorkbenchUi.icon(c, iconForCommand(row.command), activeSlice ? WorkbenchUi.SUCCESS : WorkbenchUi.ACCENT),
                    new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 17), WorkbenchUi.dp(c, 17)));
            TextView tv = WorkbenchUi.text(c, label, 12.5f, fg);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(-1, -2);
            tvLp.topMargin = WorkbenchUi.dp(c, 4);
            btn.addView(tv, tvLp);
            Runnable handler = handlerFor(row.command, actions);
            btn.setOnClickListener(v -> d.runAfterDismiss(handler));

            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) cellLp.leftMargin = WorkbenchUi.dp(c, 7);
            strip.addView(btn, cellLp);
        }
        parent.addView(strip, new LinearLayout.LayoutParams(-1, -2));

        if (sliceCropped) {
            LinearLayout restoreBar = new LinearLayout(c);
            restoreBar.setGravity(Gravity.CENTER);
            restoreBar.setMinimumHeight(WorkbenchUi.dp(c, 36));
            restoreBar.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 6));
            restoreBar.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.GROUP_CARD, WorkbenchUi.LINE, 11));
            restoreBar.setFocusable(true);
            restoreBar.addView(WorkbenchUi.icon(c, WorkbenchIcon.Kind.COLLAPSE, WorkbenchUi.ACCENT),
                    new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 15), WorkbenchUi.dp(c, 15)));
            TextView lbl = WorkbenchUi.text(c, "还原完整窗口", 12.5f, WorkbenchUi.INK);
            lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-2, -2);
            lblLp.leftMargin = WorkbenchUi.dp(c, 6);
            restoreBar.addView(lbl, lblLp);
            restoreBar.setOnClickListener(v -> d.runAfterDismiss(actions::restoreSlice));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, -2);
            barLp.topMargin = WorkbenchUi.dp(c, 6);
            parent.addView(restoreBar, barLp);
        }
    }

    private static void workspaceGridBlock(WorkbenchDialog d, LinearLayout parent,
                                           List<StageMenuPresentation.Row> rows,
                                           StageMenuPresentation.Row moreEntry,
                                           int shelfCount, boolean compact, Actions actions) {
        Context c = d.getContext();
        if (!compact) {
            TextView sec = WorkbenchUi.text(c, "工作台", 12, WorkbenchUi.MUTED_READABLE);
            sec.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            sec.setPadding(WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 2), WorkbenchUi.dp(c, 5));
            parent.addView(sec, new LinearLayout.LayoutParams(-1, -2));
        }
        addTwoColumnGrid(d, parent, rows, actions, compact ? 7 : 0, shelfCount);

        // Dedicated full-width All Workspace Settings gateway.
        LinearLayout moreBar = new LinearLayout(c);
        moreBar.setGravity(Gravity.CENTER_VERTICAL);
        moreBar.setMinimumHeight(WorkbenchUi.dp(c, compact ? 44 : 50));
        moreBar.setPadding(WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 9), WorkbenchUi.dp(c, 11), WorkbenchUi.dp(c, 9));
        moreBar.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 14));
        moreBar.setFocusable(true);
        moreBar.setContentDescription(moreEntry.contentDescription(moreEntry.subtitle));

        FrameLayout icoBox = new FrameLayout(c);
        icoBox.setBackground(WorkbenchUi.shape(c, 0x18ffffff, 9));
        icoBox.addView(WorkbenchUi.icon(c, WorkbenchIcon.Kind.SLIDERS, WorkbenchUi.ACCENT),
                new FrameLayout.LayoutParams(WorkbenchUi.dp(c, 16), WorkbenchUi.dp(c, 16), Gravity.CENTER));
        moreBar.addView(icoBox, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 30), WorkbenchUi.dp(c, 30)));

        LinearLayout words = WorkbenchUi.column(c);
        TextView title = WorkbenchUi.text(c, moreEntry.label, 14, WorkbenchUi.INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(1);
        words.addView(title);
        if (moreEntry.subtitle != null && !moreEntry.subtitle.isEmpty()) {
            TextView sub = WorkbenchUi.text(c, moreEntry.subtitle, 12, WorkbenchUi.MUTED_READABLE);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = WorkbenchUi.dp(c, 2);
            words.addView(sub, subLp);
        }
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(0, -2, 1);
        wLp.leftMargin = WorkbenchUi.dp(c, 10);
        wLp.rightMargin = WorkbenchUi.dp(c, 6);
        moreBar.addView(words, wLp);

        moreBar.addView(WorkbenchUi.icon(c, WorkbenchIcon.Kind.NEXT, WorkbenchUi.MUTED_READABLE),
                new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 15), WorkbenchUi.dp(c, 15)));
        moreBar.setOnClickListener(v -> d.runAfterDismiss(actions::moreSettings));

        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(-1, -2);
        moreLp.topMargin = WorkbenchUi.dp(c, 8);
        parent.addView(moreBar, moreLp);
    }

    private static void addTwoColumnGrid(WorkbenchDialog d, LinearLayout parent, List<StageMenuPresentation.Row> rows,
                                         Actions actions, int topMarginDp, int shelfCount) {
        Context c = d.getContext();
        LinearLayout grid = WorkbenchUi.column(c);
        for (int i = 0; i < rows.size(); i += 2) {
            LinearLayout line = new LinearLayout(c);
            line.setBaselineAligned(false);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lineLp.topMargin = WorkbenchUi.dp(c, 7);
            if (i + 1 == rows.size()) {
                line.addView(quickTile(d, rows.get(i), actions, shelfCount), new LinearLayout.LayoutParams(-1, -2));
            } else {
                for (int col = 0; col < 2; col++) {
                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1);
                    if (col > 0) cellLp.leftMargin = WorkbenchUi.dp(c, 7);
                    line.addView(quickTile(d, rows.get(i + col), actions, shelfCount), cellLp);
                }
            }
            grid.addView(line, lineLp);
        }
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, -2);
        if (topMarginDp > 0) gridLp.topMargin = WorkbenchUi.dp(c, topMarginDp);
        parent.addView(grid, gridLp);
    }

    private static LinearLayout quickTile(WorkbenchDialog d, StageMenuPresentation.Row row,
                                          Actions actions, int shelfCount) {
        Context c = d.getContext();
        LinearLayout tile = new LinearLayout(c);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setMinimumHeight(WorkbenchUi.dp(c, 50));
        tile.setPadding(WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 8), WorkbenchUi.dp(c, 10), WorkbenchUi.dp(c, 8));
        tile.setBackground(WorkbenchUi.touchBorder(c, WorkbenchUi.TILE, WorkbenchUi.LINE, 13));
        tile.setFocusable(true);
        tile.setContentDescription(row.contentDescription(row.subtitle));

        FrameLayout icoBox = new FrameLayout(c);
        icoBox.setBackground(WorkbenchUi.shape(c, 0x16ffffff, 8));
        icoBox.addView(WorkbenchUi.icon(c, iconForCommand(row.command), WorkbenchUi.ACCENT),
                new FrameLayout.LayoutParams(WorkbenchUi.dp(c, 16), WorkbenchUi.dp(c, 16), Gravity.CENTER));
        tile.addView(icoBox, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 28), WorkbenchUi.dp(c, 28)));

        LinearLayout words = WorkbenchUi.column(c);
        LinearLayout titleLine = new LinearLayout(c);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = WorkbenchUi.text(c, row.label, 13.5f, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        titleLine.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (row.command == StageMenuPresentation.Command.TRANSFER_SHELF && shelfCount > 0) {
            TextView count = WorkbenchUi.text(c, String.valueOf(shelfCount), 12f, WorkbenchUi.SCOPE_INK);
            count.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            count.setPadding(WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 1), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 1));
            count.setBackground(WorkbenchUi.shape(c, WorkbenchUi.SCOPE_BG, 99));
            LinearLayout.LayoutParams cntLp = new LinearLayout.LayoutParams(-2, -2);
            cntLp.leftMargin = WorkbenchUi.dp(c, 4);
            titleLine.addView(count, cntLp);
        }
        words.addView(titleLine, new LinearLayout.LayoutParams(-1, -2));

        if (row.subtitle != null && !row.subtitle.isEmpty()) {
            TextView sub = WorkbenchUi.text(c, row.subtitle, 12, WorkbenchUi.MUTED_READABLE);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = WorkbenchUi.dp(c, 1);
            words.addView(sub, subLp);
        }
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, -2, 1);
        wordsLp.leftMargin = WorkbenchUi.dp(c, 8);
        tile.addView(words, wordsLp);

        Runnable handler = handlerFor(row.command, actions);
        tile.setOnClickListener(v -> d.runAfterDismiss(handler));
        return tile;
    }

    private static LinearLayout sectionHeader(Context c, String title, TextView trailing) {
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = WorkbenchUi.text(c, title, 12, WorkbenchUi.MUTED_READABLE);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) header.addView(trailing);
        return header;
    }

    private static <T> SegmentButton<T> buildIconSegment(Context c, T value, WorkbenchIcon.Kind iconKind, String text) {
        LinearLayout box = WorkbenchUi.column(c);
        box.setGravity(Gravity.CENTER);
        box.setPadding(WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6));
        box.setFocusable(true);
        ImageView icon = WorkbenchUi.icon(c, iconKind, WorkbenchUi.MUTED_READABLE);
        box.addView(icon, new LinearLayout.LayoutParams(WorkbenchUi.dp(c, 16), WorkbenchUi.dp(c, 16)));
        TextView label = WorkbenchUi.text(c, text, 12, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = WorkbenchUi.dp(c, 3);
        box.addView(label, lp);
        return new SegmentButton<>(value, box, icon, label, iconKind);
    }

    private static <T> SegmentButton<T> buildTextSegment(Context c, T value, String text) {
        LinearLayout box = WorkbenchUi.column(c);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(WorkbenchUi.dp(c, 36));
        box.setPadding(WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6), WorkbenchUi.dp(c, 4), WorkbenchUi.dp(c, 6));
        box.setFocusable(true);
        TextView label = WorkbenchUi.text(c, text, 12.5f, WorkbenchUi.INK);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        box.addView(label, new LinearLayout.LayoutParams(-1, -2));
        return new SegmentButton<>(value, box, null, label, null);
    }

    private static WorkbenchIcon.Kind iconForRailPosition(StageMenuPresentation.RailPosition pos) {
        switch (pos) {
            case TOP: return WorkbenchIcon.Kind.RAIL_TOP;
            case BOTTOM: return WorkbenchIcon.Kind.RAIL_BOTTOM;
            case LEFT: return WorkbenchIcon.Kind.RAIL_LEFT;
            case RIGHT: return WorkbenchIcon.Kind.RAIL_RIGHT;
            case HIDDEN:
            default: return WorkbenchIcon.Kind.RAIL_HIDE;
        }
    }

    private static WorkbenchIcon.Kind iconForCommand(StageMenuPresentation.Command cmd) {
        switch (cmd) {
            case LAYOUT: return WorkbenchIcon.Kind.APPS;
            case SPLIT_CARD: return WorkbenchIcon.Kind.SPLIT;
            case SLICE_WINDOW: return WorkbenchIcon.Kind.CROP_CAPTURE;
            case NEW_WINDOW: return WorkbenchIcon.Kind.PLUS;
            case PARALLEL_PAIR_AXIS:
            case OPEN_CANVAS_LAYOUT:
            case SCENE_PRESETS: return WorkbenchIcon.Kind.LAYOUT_GRID;
            case TRANSFER_SHELF: return WorkbenchIcon.Kind.CLIPBOARD;
            case SPATIAL_SETTINGS: return WorkbenchIcon.Kind.SPATIAL_CANVAS;
            case DESKTOP_SETTINGS: return WorkbenchIcon.Kind.PC_DESKTOP;
            case HYPER_ARRANGE: return WorkbenchIcon.Kind.FREEFORM_WINDOWS;
            case OPEN_CANVAS_OVERVIEW: return WorkbenchIcon.Kind.OPEN_CANVAS;
            case FOCUS_WORKBENCH: return WorkbenchIcon.Kind.SIDEBAR;
            case REVEAL_DOCK: return WorkbenchIcon.Kind.DOCK;
            case REPLACE_TILE: return WorkbenchIcon.Kind.SWITCH_MODE;
            case OPEN_ON_PHYSICAL: return WorkbenchIcon.Kind.PHYSICAL_SCREEN;
            case WORKSPACE_FULLSCREEN: return WorkbenchIcon.Kind.FULLSCREEN;
            case RAIL_ACTIVITY: return WorkbenchIcon.Kind.LIVE;
            case PIN_PARALLEL_MENUS: return WorkbenchIcon.Kind.MORE;
            case DOCK_VISIBLE: return WorkbenchIcon.Kind.DOCK_APPS;
            case APP_COMBINATIONS: return WorkbenchIcon.Kind.COLLECTION;
            case APPEARANCE: return WorkbenchIcon.Kind.APPEARANCE;
            case MORE_SETTINGS: return WorkbenchIcon.Kind.SLIDERS;
            case DOCK_SETTINGS: return WorkbenchIcon.Kind.DOCK;
            case KEEP_SCREEN_ON: return WorkbenchIcon.Kind.SCREEN_ON;
            case POWER_OVERLAY: return WorkbenchIcon.Kind.LIVE;
            case SHORTCUTS: return WorkbenchIcon.Kind.KEYBOARD;
            case EXTERNAL_DISPLAY: return WorkbenchIcon.Kind.DISPLAY;
            case CUSTOMIZE_MENU: return WorkbenchIcon.Kind.RENAME;
            default: return WorkbenchIcon.Kind.APPS;
        }
    }

    private static Runnable handlerFor(StageMenuPresentation.Command cmd, Actions actions) {
        switch (cmd) {
            case LAYOUT: return actions::freeform;
            case SPLIT_CARD: return actions::split;
            case SLICE_WINDOW: return actions::editSlice;
            case NEW_WINDOW: return actions::newWindow;
            case PARALLEL_PAIR_AXIS: return actions::pairAxis;
            case SPATIAL_SETTINGS: return actions::spatialSettings;
            case DESKTOP_SETTINGS: return actions::desktopSettings;
            case HYPER_ARRANGE: return actions::hyperArrange;
            case OPEN_CANVAS_OVERVIEW: return actions::openCanvasOverview;
            case OPEN_CANVAS_LAYOUT: return actions::openCanvasLayout;
            case FOCUS_WORKBENCH: return actions::focusWorkbench;
            case REVEAL_DOCK: return actions::revealDock;
            case REPLACE_TILE: return actions::replaceTile;
            case OPEN_ON_PHYSICAL: return actions::openOnPhysicalDisplay;
            case WORKSPACE_FULLSCREEN: return actions::fullscreen;
            case RAIL_ACTIVITY: return actions::railActivity;
            case PIN_PARALLEL_MENUS: return () -> actions.setParallelMenusPinned(!actions.parallelMenusPinned());
            case DOCK_VISIBLE: return actions::toggleDockVisible;
            case APP_COMBINATIONS: return actions::combinations;
            case SCENE_PRESETS: return actions::scenes;
            case TRANSFER_SHELF: return actions::transferShelf;
            case APPEARANCE: return actions::appearance;
            case MORE_SETTINGS: return actions::moreSettings;
            case DOCK_SETTINGS: return actions::dock;
            case KEEP_SCREEN_ON: return actions::keepScreenOn;
            case POWER_OVERLAY: return actions::powerOverlay;
            case SHORTCUTS: return actions::shortcuts;
            case EXTERNAL_DISPLAY: return actions::externalDisplay;
            case CUSTOMIZE_MENU: return actions::customizeMenu;
            default: return () -> {};
        }
    }

    private static void styleFooterButton(Button button, int fill, int stroke, int textColor, boolean compact) {
        Context c = button.getContext();
        int heightPx = WorkbenchUi.dp(c, compact ? 38 : 42);
        button.setTextColor(textColor);
        button.setTextSize(compact ? 13f : 13.5f);
        button.setMinHeight(heightPx);
        button.setMinimumHeight(heightPx);
        button.setBackground(WorkbenchUi.touchBorder(c, fill, stroke, heightPx / 2f));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) button.getLayoutParams();
        lp.height = heightPx;
        button.setLayoutParams(lp);
    }
}
