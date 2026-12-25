package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Interactive editor for the edge floating hub capsule:
 * - Live capsule preview with dynamic active-placement badge;
 * - Placement picker (four screen corners, auto rail gap, and free-edge floating);
 * - 2-column selectable action chips (1..4 actions, MENU locked);
 * - Mode switch behavior & quick-switch cycle editor;
 * - Floating idle style switcher (EDGE_BAR vs TRANSLUCENT_CAPSULE) + reset & return to parent.
 */
final class FloatingHubEditor {
    private FloatingHubEditor() {}

    static WorkbenchDialog create(Activity activity, View anchor,
                                  Supplier<FloatingHubConfig> current,
                                  Consumer<FloatingHubConfig> onChange) {
        return create(activity, anchor, current, null, onChange, null);
    }

    static WorkbenchDialog create(Activity activity, View anchor,
                                  Supplier<FloatingHubConfig> current,
                                  Consumer<FloatingHubConfig> onChange,
                                  Runnable onBack) {
        return create(activity, anchor, current, null, onChange, onBack);
    }

    static WorkbenchDialog create(Activity activity, View anchor,
                                  Supplier<FloatingHubConfig> current,
                                  Supplier<String> liveLocationLabel,
                                  Consumer<FloatingHubConfig> onChange,
                                  Runnable onBack) {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "悬浮控制胶囊",
                "长按胶囊拖动换角或贴边 · 松手就近吸附", 420).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction("全部设置", onBack);
        Context c = dialog.getContext();

        // Live preview card with dynamic location badge
        LinearLayout previewGroup = dialog.settingsGroup("实时预览", "");
        LinearLayout previewBox = WorkbenchUi.column(c);
        previewBox.setGravity(Gravity.CENTER_HORIZONTAL);
        previewBox.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
        LinearLayout previewCapsule = new LinearLayout(c);
        previewCapsule.setOrientation(LinearLayout.HORIZONTAL);
        previewCapsule.setGravity(Gravity.CENTER_VERTICAL);
        previewCapsule.setBackground(WorkbenchUi.glass(c, 20));
        previewCapsule.setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4));
        previewBox.addView(previewCapsule, new LinearLayout.LayoutParams(-2, -2));
        TextView locationBadge = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
        locationBadge.setGravity(Gravity.CENTER);
        locationBadge.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), 0);
        previewBox.addView(locationBadge, new LinearLayout.LayoutParams(-1, -2));
        previewGroup.addView(previewBox, new LinearLayout.LayoutParams(-1, -2));

        // Placement picker: 4-corner visual frame + auto / free-edge options
        LinearLayout placementGroup = dialog.settingsGroup("停靠位置", "同侧嵌入侧栏空档 · 异侧贴边悬浮");
        placementGroup.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        LinearLayout cornerBoard = WorkbenchUi.column(c);
        cornerBoard.setBackground(WorkbenchUi.segmentedTrack(c, 14));
        cornerBoard.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        LinearLayout topCornersRow = new LinearLayout(c);
        topCornersRow.setBaselineAligned(false);
        cornerBoard.addView(topCornersRow, new LinearLayout.LayoutParams(-1, -2));
        TextView boardCenterHint = WorkbenchUi.text(c, "点击四角或长按胶囊直接拖动", 12, WorkbenchUi.MUTED_READABLE);
        boardCenterHint.setGravity(Gravity.CENTER);
        boardCenterHint.setPadding(0, dp(c, 10), 0, dp(c, 10));
        cornerBoard.addView(boardCenterHint, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout bottomCornersRow = new LinearLayout(c);
        bottomCornersRow.setBaselineAligned(false);
        cornerBoard.addView(bottomCornersRow, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams boardLp = new LinearLayout.LayoutParams(-1, -2);
        boardLp.bottomMargin = dp(c, 8);
        placementGroup.addView(cornerBoard, boardLp);

        LinearLayout modePlacementRow = new LinearLayout(c);
        modePlacementRow.setBaselineAligned(false);
        LinearLayout.LayoutParams modePlacementLp = new LinearLayout.LayoutParams(-1, -2);
        modePlacementLp.bottomMargin = dp(c, 6);
        placementGroup.addView(modePlacementRow, modePlacementLp);

        TextView placementHint = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
        placementHint.setPadding(dp(c, 2), dp(c, 2), dp(c, 2), 0);
        placementHint.setLineSpacing(0f, 1.2f);
        placementGroup.addView(placementHint, new LinearLayout.LayoutParams(-1, -2));

        // 2-column action chip grid inside group card
        LinearLayout actionGroup = dialog.settingsGroup("快捷按钮", "1~4 项 · 主菜单必留");
        actionGroup.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        TextView countLabel = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
        countLabel.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 8));
        actionGroup.addView(countLabel);

        LinearLayout chipGrid = WorkbenchUi.column(c);
        actionGroup.addView(chipGrid, new LinearLayout.LayoutParams(-1, -2));

        // Mode switch behavior & quick-switch cycle editor inside group card
        LinearLayout modeGroup = dialog.settingsGroup("切换模式方式", "一键切换 / 弹出菜单");
        modeGroup.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        LinearLayout behaviorRow = new LinearLayout(c);
        behaviorRow.setBaselineAligned(false);
        LinearLayout.LayoutParams behaviorRowLp = new LinearLayout.LayoutParams(-1, -2);
        behaviorRowLp.bottomMargin = dp(c, 10);
        modeGroup.addView(behaviorRow, behaviorRowLp);

        TextView modeChainLabel = WorkbenchUi.text(c, "", 13, WorkbenchUi.INK);
        modeChainLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        modeChainLabel.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 2));
        modeGroup.addView(modeChainLabel);
        TextView modeHintLabel = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
        modeHintLabel.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 8));
        modeGroup.addView(modeHintLabel);
        LinearLayout modeChipGrid = WorkbenchUi.column(c);
        modeGroup.addView(modeChipGrid, new LinearLayout.LayoutParams(-1, -2));

        // Idle style section inside group card
        LinearLayout idleGroup = dialog.settingsGroup("悬浮贴边形态", "异侧角落 / 无空档 / 自由贴边");
        idleGroup.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        LinearLayout idleRow = new LinearLayout(c);
        idleRow.setBaselineAligned(false);
        idleGroup.addView(idleRow, new LinearLayout.LayoutParams(-1, -2));

        final List<Runnable> syncHooks = new ArrayList<>();
        final boolean[] minModeWarning = { false };

        Runnable refresh = () -> {
            FloatingHubConfig cfg = current.get();
            String liveLoc = liveLocationLabel != null ? liveLocationLabel.get() : null;
            if (liveLoc == null || liveLoc.isEmpty()) {
                liveLoc = cfg.placement == FloatingHubConfig.Placement.AUTO
                        ? (cfg.dockedRight ? "侧栏空档 / 右侧边缘" : "侧栏空档 / 左侧边缘")
                        : cfg.placement.label;
            }
            locationBadge.setText("当前位置 · " + liveLoc);
            placementHint.setText(placementDetail(cfg.placement));
            countLabel.setText("已选 " + cfg.actions.size() + " / " + FloatingHubConfig.MAX_ACTIONS + " 项（默认 3 项）");
            boolean hasSwitchAction = cfg.contains(FloatingHubConfig.Action.SWITCH_MODE);
            boolean quickSwitch = cfg.switchModeBehavior == FloatingHubConfig.SwitchModeBehavior.QUICK_SWITCH;
            modeChainLabel.setVisibility(quickSwitch ? View.VISIBLE : View.GONE);
            modeChipGrid.setVisibility(quickSwitch ? View.VISIBLE : View.GONE);
            modeChainLabel.setText(WorkspaceModeSpec.formatQuickSwitchChain(cfg.quickSwitchModes));
            if (!quickSwitch) {
                modeHintLabel.setText(hasSwitchAction
                        ? "点一下「切换模式」按钮将弹出完整模式选择菜单"
                        : "在上方勾选「切换模式」按钮后，点一下即可弹出模式选择菜单");
                modeHintLabel.setTextColor(WorkbenchUi.MUTED_READABLE);
                modeHintLabel.setPadding(dp(c, 2), 0, dp(c, 2), 0);
            } else if (minModeWarning[0]) {
                modeHintLabel.setText("至少保留 2 种模式用于一键切换，请先多选一个再取消");
                modeHintLabel.setTextColor(WorkbenchUi.SCOPE_INK);
                modeHintLabel.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 8));
            } else if (!hasSwitchAction) {
                modeHintLabel.setText("在上方勾选「切换模式」按钮后，点一下即可按此顺序直切");
                modeHintLabel.setTextColor(WorkbenchUi.MUTED_READABLE);
                modeHintLabel.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 8));
            } else {
                modeHintLabel.setText("点击增减常用模式（至少 2 项），2 项时 A ↔ B 直接互切");
                modeHintLabel.setTextColor(WorkbenchUi.MUTED_READABLE);
                modeHintLabel.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 8));
            }
            behaviorRow.setAlpha(hasSwitchAction ? 1f : 0.65f);
            modeChipGrid.setAlpha(hasSwitchAction ? 1f : 0.65f);
            previewCapsule.removeAllViews();
            List<FloatingHubConfig.Action> previewActions = cfg.verticalOrderedActions();
            for (int i = 0; i < previewActions.size(); i++) {
                FloatingHubConfig.Action act = previewActions.get(i);
                if (i > 0) {
                    View sep = new View(c);
                    sep.setBackgroundColor(0x28ffffff);
                    LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(Math.max(1, dp(c, 1)), dp(c, 14));
                    sepLp.leftMargin = dp(c, 3);
                    sepLp.rightMargin = dp(c, 3);
                    previewCapsule.addView(sep, sepLp);
                }
                FrameLayout pill = new FrameLayout(c);
                pill.setBackground(WorkbenchUi.shape(c, act == FloatingHubConfig.Action.MENU ? 0x26ffffff : 0, 16));
                pill.addView(WorkbenchUi.icon(c, WorkbenchFloatingHub.iconFor(act), WorkbenchUi.INK),
                        new FrameLayout.LayoutParams(dp(c, 18), dp(c, 18), Gravity.CENTER));
                previewCapsule.addView(pill, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));
            }
            for (Runnable hook : syncHooks) hook.run();
        };

        addCornerTile(c, topCornersRow, FloatingHubConfig.Placement.TOP_LEFT, "↖ 左上角", false, current, onChange, refresh, syncHooks);
        addCornerTile(c, topCornersRow, FloatingHubConfig.Placement.TOP_RIGHT, "右上角 ↗", true, current, onChange, refresh, syncHooks);
        addCornerTile(c, bottomCornersRow, FloatingHubConfig.Placement.BOTTOM_LEFT, "↙ 左下角", false, current, onChange, refresh, syncHooks);
        addCornerTile(c, bottomCornersRow, FloatingHubConfig.Placement.BOTTOM_RIGHT, "右下角 ↘", true, current, onChange, refresh, syncHooks);

        FloatingHubConfig.Placement[] modePlacements = {
                FloatingHubConfig.Placement.AUTO,
                FloatingHubConfig.Placement.FREE_EDGE
        };
        for (int i = 0; i < modePlacements.length; i++) {
            FloatingHubConfig.Placement option = modePlacements[i];
            LinearLayout card = WorkbenchUi.column(c);
            card.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
            card.setFocusable(true);
            TextView title = WorkbenchUi.text(c, option.label, 13, WorkbenchUi.INK);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            card.addView(title);
            TextView detail = WorkbenchUi.text(c,
                    option == FloatingHubConfig.Placement.AUTO ? "默认 · 随侧栏顶部空档" : "全模式统一边缘拖动",
                    12, WorkbenchUi.MUTED_READABLE);
            detail.setPadding(0, dp(c, 3), 0, 0);
            detail.setMaxLines(2);
            detail.setLineSpacing(0f, 1.18f);
            card.addView(detail);
            syncHooks.add(() -> {
                boolean selected = current.get().placement == option;
                card.setBackground(WorkbenchUi.touchBorder(c,
                        selected ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                        selected ? 0x66ffffff : WorkbenchUi.LINE, 12));
                title.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
                detail.setTextColor(selected ? 0xc0121418 : WorkbenchUi.MUTED_READABLE);
                card.setContentDescription(option.label + "，" + (selected ? "已选" : "未选"));
            });
            card.setOnClickListener(v -> {
                FloatingHubConfig prev = current.get();
                FloatingHubConfig next = option == FloatingHubConfig.Placement.FREE_EDGE && prev.placement.isCorner()
                        ? prev.withPlacementAndPosition(option, prev.effectiveDockedRight(), prev.effectiveVerticalFraction())
                        : prev.withPlacement(option);
                if (!next.equals(prev)) {
                    onChange.accept(next);
                    refresh.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(c, 8);
            modePlacementRow.addView(card, lp);
        }

        FloatingHubConfig.Action[] allActions = FloatingHubConfig.Action.values();
        for (int i = 0; i < allActions.length; i += 2) {
            LinearLayout line = new LinearLayout(c);
            line.setBaselineAligned(false);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lineLp.topMargin = dp(c, 8);
            for (int col = 0; col < 2 && i + col < allActions.length; col++) {
                FloatingHubConfig.Action act = allActions[i + col];
                boolean locked = act == FloatingHubConfig.Action.MENU;
                LinearLayout chip = new LinearLayout(c);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setMinimumHeight(dp(c, 46));
                chip.setPadding(dp(c, 10), dp(c, 9), dp(c, 10), dp(c, 9));
                chip.setFocusable(true);
                ImageView icon = WorkbenchUi.icon(c, WorkbenchFloatingHub.iconFor(act), WorkbenchUi.INK);
                chip.addView(icon, new LinearLayout.LayoutParams(dp(c, 17), dp(c, 17)));
                TextView title = WorkbenchUi.text(c, act.label, 13, WorkbenchUi.INK);
                title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                title.setMaxLines(1);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, -2, 1f);
                tLp.leftMargin = dp(c, 8);
                tLp.rightMargin = dp(c, 4);
                chip.addView(title, tLp);
                TextView badge = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
                chip.addView(badge);

                syncHooks.add(() -> {
                    FloatingHubConfig cfg = current.get();
                    boolean selected = cfg.contains(act);
                    boolean atLimit = !selected && cfg.actions.size() >= FloatingHubConfig.MAX_ACTIONS;
                    chip.setAlpha(atLimit ? 0.45f : 1f);
                    chip.setBackground(WorkbenchUi.touchBorder(c,
                            selected ? 0x265ce0a0 : WorkbenchUi.TILE,
                            selected ? 0x775ce0a0 : WorkbenchUi.LINE, 12));
                    badge.setText(locked ? "必留" : selected ? "已选" : "+");
                    badge.setTextColor(selected ? WorkbenchUi.SUCCESS : WorkbenchUi.MUTED_READABLE);
                    chip.setContentDescription(act.label + "，" + (locked ? "必留" : selected ? "已选" : "未选"));
                });

                if (!locked) {
                    chip.setOnClickListener(v -> {
                        FloatingHubConfig prev = current.get();
                        FloatingHubConfig next = prev.toggleAction(act);
                        if (!next.equals(prev)) {
                            minModeWarning[0] = false;
                            onChange.accept(next);
                            refresh.run();
                        }
                    });
                }
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (col > 0) cellLp.leftMargin = dp(c, 8);
                line.addView(chip, cellLp);
            }
            if (i + 1 == allActions.length) {
                LinearLayout.LayoutParams spacerLp = new LinearLayout.LayoutParams(0, 1, 1f);
                spacerLp.leftMargin = dp(c, 8);
                line.addView(new View(c), spacerLp);
            }
            chipGrid.addView(line, lineLp);
        }

        FloatingHubConfig.SwitchModeBehavior[] behaviors = FloatingHubConfig.SwitchModeBehavior.values();
        for (int i = 0; i < behaviors.length; i++) {
            FloatingHubConfig.SwitchModeBehavior behaviorOption = behaviors[i];
            LinearLayout card = WorkbenchUi.column(c);
            card.setPadding(dp(c, 12), dp(c, 11), dp(c, 12), dp(c, 11));
            card.setFocusable(true);
            TextView title = WorkbenchUi.text(c, behaviorOption.label, 13, WorkbenchUi.INK);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            card.addView(title);
            TextView detail = WorkbenchUi.text(c, behaviorOption.detail, 12, WorkbenchUi.MUTED_READABLE);
            detail.setPadding(0, dp(c, 4), 0, 0);
            detail.setMaxLines(2);
            detail.setLineSpacing(0f, 1.2f);
            card.addView(detail);
            syncHooks.add(() -> {
                boolean selected = current.get().switchModeBehavior == behaviorOption;
                card.setBackground(WorkbenchUi.touchBorder(c,
                        selected ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                        selected ? 0x66ffffff : WorkbenchUi.LINE, 12));
                title.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
                detail.setTextColor(selected ? 0xc0121418 : WorkbenchUi.MUTED_READABLE);
                card.setContentDescription(behaviorOption.label + "，" + (selected ? "已选" : "未选"));
            });
            card.setOnClickListener(v -> {
                FloatingHubConfig prev = current.get();
                FloatingHubConfig next = prev.withSwitchModeBehavior(behaviorOption);
                if (!next.equals(prev)) {
                    minModeWarning[0] = false;
                    onChange.accept(next);
                    refresh.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(c, 8);
            behaviorRow.addView(card, lp);
        }

        List<WorkspaceModeSpec> availableModes = WorkspaceModeSpec.availableSpecs();
        for (int i = 0; i < availableModes.size(); i += 2) {
            LinearLayout line = new LinearLayout(c);
            line.setBaselineAligned(false);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lineLp.topMargin = dp(c, 8);
            for (int col = 0; col < 2 && i + col < availableModes.size(); col++) {
                WorkspaceModeSpec spec = availableModes.get(i + col);
                WorkspaceMode mode = spec.mode;
                LinearLayout chip = new LinearLayout(c);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setMinimumHeight(dp(c, 46));
                chip.setPadding(dp(c, 10), dp(c, 9), dp(c, 10), dp(c, 9));
                chip.setFocusable(true);
                ImageView icon = WorkbenchUi.icon(c, StageModePanel.iconFor(mode), WorkbenchUi.INK);
                chip.addView(icon, new LinearLayout.LayoutParams(dp(c, 17), dp(c, 17)));
                TextView title = WorkbenchUi.text(c, spec.shortLabel, 13, WorkbenchUi.INK);
                title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, -2, 1f);
                tLp.leftMargin = dp(c, 8);
                tLp.rightMargin = dp(c, 4);
                chip.addView(title, tLp);
                TextView badge = WorkbenchUi.text(c, "", 12, WorkbenchUi.MUTED_READABLE);
                badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                chip.addView(badge);

                syncHooks.add(() -> {
                    FloatingHubConfig cfg = current.get();
                    int idx = cfg.quickSwitchIndex(mode);
                    boolean selected = idx >= 0;
                    chip.setBackground(WorkbenchUi.touchBorder(c,
                            selected ? 0x265ce0a0 : WorkbenchUi.TILE,
                            selected ? 0x775ce0a0 : WorkbenchUi.LINE, 12));
                    badge.setText(selected ? String.valueOf(idx + 1) : "+");
                    badge.setTextColor(selected ? WorkbenchUi.SUCCESS : WorkbenchUi.MUTED_READABLE);
                    chip.setContentDescription(spec.label + "，" + (selected ? "第 " + (idx + 1) + " 项" : "未加入一键切换"));
                });

                chip.setOnClickListener(v -> {
                    FloatingHubConfig prev = current.get();
                    FloatingHubConfig next = prev.toggleQuickSwitchMode(mode);
                    if (!next.equals(prev)) {
                        minModeWarning[0] = false;
                        onChange.accept(next);
                        refresh.run();
                    } else if (prev.hasQuickSwitchMode(mode)
                            && prev.quickSwitchModes.size() <= FloatingHubConfig.MIN_QUICK_SWITCH_MODES) {
                        minModeWarning[0] = true;
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        refresh.run();
                    }
                });
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (col > 0) cellLp.leftMargin = dp(c, 8);
                line.addView(chip, cellLp);
            }
            if (i + 1 == availableModes.size()) {
                LinearLayout.LayoutParams spacerLp = new LinearLayout.LayoutParams(0, 1, 1f);
                spacerLp.leftMargin = dp(c, 8);
                line.addView(new View(c), spacerLp);
            }
            modeChipGrid.addView(line, lineLp);
        }

        FloatingHubConfig.IdleStyle[] styles = FloatingHubConfig.IdleStyle.values();
        for (int i = 0; i < styles.length; i++) {
            FloatingHubConfig.IdleStyle styleOption = styles[i];
            LinearLayout card = WorkbenchUi.column(c);
            card.setPadding(dp(c, 12), dp(c, 11), dp(c, 12), dp(c, 11));
            card.setFocusable(true);
            TextView title = WorkbenchUi.text(c, styleOption.label, 13, WorkbenchUi.INK);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            card.addView(title);
            TextView detail = WorkbenchUi.text(c, styleOption.detail, 12, WorkbenchUi.MUTED_READABLE);
            detail.setPadding(0, dp(c, 4), 0, 0);
            detail.setMaxLines(2);
            detail.setLineSpacing(0f, 1.2f);
            card.addView(detail);
            syncHooks.add(() -> {
                boolean selected = current.get().idleStyle == styleOption;
                card.setBackground(WorkbenchUi.touchBorder(c,
                        selected ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                        selected ? 0x66ffffff : WorkbenchUi.LINE, 12));
                title.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
                detail.setTextColor(selected ? 0xc0121418 : WorkbenchUi.MUTED_READABLE);
            });
            card.setOnClickListener(v -> {
                FloatingHubConfig prev = current.get();
                FloatingHubConfig next = prev.withIdleStyle(styleOption);
                if (!next.equals(prev)) {
                    onChange.accept(next);
                    refresh.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(c, 8);
            idleRow.addView(card, lp);
        }

        dialog.action("恢复默认", false, () -> {
            minModeWarning[0] = false;
            onChange.accept(FloatingHubConfig.DEFAULT);
            refresh.run();
        });
        dialog.action(onBack != null ? "完成并返回" : "完成", true, () -> {
            if (onBack != null) dialog.runAfterDismiss(onBack);
            else dialog.dismiss();
        });

        refresh.run();
        return dialog;
    }

    private static void addCornerTile(Context c, LinearLayout row, FloatingHubConfig.Placement corner,
                                      String label, boolean trailing,
                                      Supplier<FloatingHubConfig> current,
                                      Consumer<FloatingHubConfig> onChange,
                                      Runnable refresh,
                                      List<Runnable> syncHooks) {
        TextView btn = WorkbenchUi.text(c, label, 13, WorkbenchUi.INK);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER);
        btn.setMinimumHeight(dp(c, 42));
        btn.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        btn.setFocusable(true);
        syncHooks.add(() -> {
            boolean selected = current.get().placement == corner;
            btn.setBackground(WorkbenchUi.touchBorder(c,
                    selected ? WorkbenchUi.ACCENT : WorkbenchUi.TILE,
                    selected ? 0x66ffffff : WorkbenchUi.LINE, 11));
            btn.setTextColor(selected ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
            btn.setContentDescription(corner.label + "，" + (selected ? "已选" : "未选"));
        });
        btn.setOnClickListener(v -> {
            FloatingHubConfig prev = current.get();
            FloatingHubConfig next = prev.withPlacement(corner);
            if (!next.equals(prev)) {
                onChange.accept(next);
                refresh.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (trailing) lp.leftMargin = dp(c, 10);
        row.addView(btn, lp);
    }

    private static String placementDetail(FloatingHubConfig.Placement placement) {
        switch (placement) {
            case TOP_LEFT:
                return "左侧栏时嵌入顶部空档（零遮挡），右侧栏、顶/底栏及其他模式自动停靠左上边缘悬浮。";
            case BOTTOM_LEFT:
                return "左侧栏时嵌入底部空档并释放顶部空间；宽屏与 Dock 并排避让，窄屏或手机竖屏自动抬至 Dock 上方。";
            case TOP_RIGHT:
                return "右侧栏时嵌入顶部空档（零遮挡），左侧栏、顶/底栏及其他模式自动停靠右上边缘悬浮。";
            case BOTTOM_RIGHT:
                return "右侧栏时嵌入底部空档并释放顶部空间；左侧栏或其他模式停靠右下边缘悬浮，宽屏与 Dock 并排避让。";
            case FREE_EDGE:
                return "全模式释放侧栏空档，统一使用边缘悬浮胶囊，长按细条或按钮可在左右边缘任意高度拖动。";
            case AUTO:
            default:
                return "有左/右侧栏时停在顶部空档，顶/底栏显示顶部把手，平铺/隐藏侧栏等无空档模式自动切为边缘悬浮。";
        }
    }

    private static int dp(Context c, float value) {
        return WorkbenchUi.dp(c, value);
    }
}
