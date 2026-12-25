package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import cn.paperfly.workbench.model.TransferPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Anchored light menu (Preference B) displayed on drop so the user explicitly chooses the
 * target action (e.g. WeChat "发送给朋友" / "分享到朋友圈", Weibo "发微博", or direct paste).
 * Also renders a compact target-window picker when invoked via ShareRelayActivity.
 */
final class TransferActionMenu {
    private final StageScene scene;
    private final FrameLayout backdrop;
    private LinearLayout panel;
    private Runnable dismissCallback;
    private float anchorX, anchorY;
    private boolean centered;
    private int preferredWidth;

    TransferActionMenu(StageScene scene) {
        this.scene = scene;
        this.backdrop = new FrameLayout(scene.getContext()) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                if (panel != null) {
                    int max = Math.max(1, MeasureSpec.getSize(widthSpec) - dp(24));
                    panel.getLayoutParams().width = Math.min(preferredWidth, max);
                }
                super.onMeasure(widthSpec, heightSpec);
            }

            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                if (panel == null) return;
                int w = panel.getMeasuredWidth(), h = panel.getMeasuredHeight();
                int gap = dp(12), maxX = r - l - w - gap, maxY = b - t - h - gap;
                int x = centered ? (r - l - w) / 2 : Math.round(anchorX - w / 2f);
                int y = centered ? (b - t - h) / 2 : Math.round(anchorY - h - gap);
                if (y < gap && !centered) y = Math.round(anchorY + gap);
                x = Math.max(gap, Math.min(maxX, x));
                y = Math.max(gap, Math.min(maxY, y));
                panel.layout(x, y, x + w, y + h);
            }
        };
        this.backdrop.setBackgroundColor(0x42070a0e);
        this.backdrop.setClipChildren(false);
        this.backdrop.setClipToPadding(false);
        this.backdrop.setTranslationZ(dp(120));
        this.backdrop.setOnClickListener(v -> dismiss(true));
    }

    boolean isShowing() {
        return panel != null;
    }

    void dismiss(boolean notify) {
        Runnable cb = notify ? dismissCallback : null;
        dismissCallback = null;
        if (panel != null) {
            panel.animate().cancel();
            backdrop.removeAllViews();
            panel = null;
        }
        if (backdrop.getParent() == scene) {
            scene.removeView(backdrop);
        }
        backdrop.setPadding(0, 0, 0, 0);
        if (cb != null) cb.run();
    }

    void showShelf(TransferShelf shelf, TransferShelfPanel.Actions actions) {
        dismiss(false);
        dismissCallback = actions::dismiss;
        TransferShelfPanel content = new TransferShelfPanel(scene.getContext(), shelf, actions);
        presentCard(content, 0, 0, true, dp(392));
    }

    interface SelectionActions {
        void onStartDrag(boolean imageSelected, String selectedText, float sceneX, float sceneY);
        void onPickTarget(boolean imageSelected, String selectedText, TransferPolicy.DropTarget target);
        void onCopyText(String selectedText);
        void onStash(boolean imageSelected, String selectedText);
        void onSystemShare(boolean imageSelected, String selectedText);
        void onRequestImagePreview(Consumer<Bitmap> onReady);
        void onDismiss();
    }

    /**
     * Shows the Workbench Selection Box after a stationary deep long-press:
     * users can pick whole text / URL / address / sentence or grabbed image,
     * drag the preview card straight onto any live window, or tap a target app directly.
     */
    @SuppressLint("ClickableViewAccessibility")
    void showSelectionBox(float anchorX, float anchorY,
                          String sourceLabel, Drawable sourceIcon,
                          ContentGrabPolicy.GrabResult grab,
                          Bitmap initialImagePreview,
                          List<TransferPolicy.DropTarget> targets,
                          Function<TransferPolicy.DropTarget, Drawable> iconProvider,
                          BiConsumer<String, Consumer<Drawable>> asyncIconLoader,
                          SelectionActions actions) {
        dismiss(false);
        if (grab == null || !grab.hasContent() || actions == null) return;
        this.dismissCallback = actions::onDismiss;
        Context ctx = scene.getContext();
        LinearLayout card = createCard(ctx);

        boolean compact = scene.getHeight() < dp(430);

        // State inside this selection box instance.
        final boolean[] imageMode = {grab.primaryKind == ContentGrabPolicy.PrimaryKind.IMAGE && grab.hasImage()};
        final String[] currentText = {grab.primaryText};
        final Bitmap[] currentThumb = {initialImagePreview};

        LinearLayout header = heading(ctx, sourceIcon,
                TextUtils.isEmpty(sourceLabel) ? "已抓取内容" : "来自 " + sourceLabel, null);
        card.addView(header);
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout body = WorkbenchUi.column(ctx);
        scroll.addView(body);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1f));

        // 2. Smart Segment & Image Chips (shown when multiple choices exist)
        List<Runnable> chipRestylers = new ArrayList<>();
        boolean showChips = grab.segments.size() > 1 || (grab.hasText() && grab.hasImage());

        // Preview container + controls referenced by chip clicks
        LinearLayout previewCard = new LinearLayout(ctx);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        previewCard.setBackground(WorkbenchUi.field(ctx, 16));
        previewCard.setMinimumHeight(dp(compact ? 62 : 80));

        LinearLayout previewMeta = new LinearLayout(ctx);
        previewMeta.setOrientation(LinearLayout.HORIZONTAL);
        previewMeta.setGravity(Gravity.CENTER_VERTICAL);
        TextView kindTag = new TextView(ctx);
        kindTag.setTextColor(WorkbenchUi.MUTED_READABLE);
        kindTag.setTextSize(12f);
        kindTag.setTypeface(Typeface.DEFAULT_BOLD);
        previewMeta.addView(kindTag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView dragCue = new TextView(ctx);
        dragCue.setText("按住拖出");
        WorkbenchIcon drag = new WorkbenchIcon(WorkbenchIcon.Kind.CORNER_EXPAND, WorkbenchUi.MUTED);
        drag.setBounds(0, 0, dp(16), dp(16));
        dragCue.setCompoundDrawablePadding(dp(4));
        dragCue.setCompoundDrawables(null, null, drag, null);
        dragCue.setTextColor(WorkbenchUi.MUTED);
        dragCue.setTextSize(12f);
        previewMeta.addView(dragCue);
        previewCard.addView(previewMeta, new LinearLayout.LayoutParams(-1, -2));

        TextView previewText = new TextView(ctx);
        previewText.setTextColor(WorkbenchUi.INK);
        previewText.setTextSize(17f);
        previewText.setLineSpacing(0f, 1.25f);
        previewText.setMaxLines(compact ? 2 : 4);
        previewText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ptp = new LinearLayout.LayoutParams(-1, -2);
        ptp.topMargin = dp(6);
        previewCard.addView(previewText, ptp);

        ImageView previewImage = new ImageView(ctx);
        previewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewImage.setAdjustViewBounds(true);
        LinearLayout.LayoutParams pip = new LinearLayout.LayoutParams(-1, dp(compact ? 68 : 136));
        pip.topMargin = dp(8);
        previewCard.addView(previewImage, pip);

        // Footer Copy button (hidden in pure image mode)
        View copyBtn = buildFooterChip(ctx, "复制", WorkbenchIcon.Kind.CLIPBOARD, false);

        Runnable syncPreview = () -> {
            if (imageMode[0]) {
                kindTag.setText(grab.bubbleCapture ? "消息截图" : "图片区域");
                previewText.setVisibility(currentThumb[0] == null ? View.VISIBLE : View.GONE);
                previewText.setText("正在准备截图…");
                previewImage.setVisibility(currentThumb[0] != null ? View.VISIBLE : View.GONE);
                if (currentThumb[0] != null && !currentThumb[0].isRecycled()) {
                    previewImage.setImageBitmap(currentThumb[0]);
                } else {
                    actions.onRequestImagePreview(bmp -> {
                        if (panel != card) return;
                        if (bmp == null || bmp.isRecycled()) {
                            if (imageMode[0]) {
                                previewText.setVisibility(View.VISIBLE);
                                previewText.setText("图片区域暂不可截取");
                                previewImage.setVisibility(View.GONE);
                            }
                            return;
                        }
                        currentThumb[0] = bmp;
                        if (imageMode[0]) {
                            previewText.setVisibility(View.GONE);
                            previewImage.setVisibility(View.VISIBLE);
                            previewImage.setImageBitmap(bmp);
                        }
                    });
                }
                copyBtn.setVisibility(View.GONE);
            } else {
                String txt = currentText[0] == null ? "" : currentText[0];
                String url = ContentGrabPolicy.extractFirstUrl(txt);
                String addr = ContentGrabPolicy.detectAddress(txt);
                kindTag.setText(grab.bubbleCapture ? "识别文字 · " + txt.length() + " 字" : url != null ? "文字 · 含链接" : addr != null ? "文字 · 含地点" : "文字 · " + txt.length() + " 字");
                previewText.setVisibility(View.VISIBLE);
                previewText.setText(txt);
                previewImage.setVisibility(View.GONE);
                copyBtn.setVisibility(View.VISIBLE);
            }
            for (Runnable r : chipRestylers) r.run();
        };

        if (showChips) {
            HorizontalScrollView chipScroll = new HorizontalScrollView(ctx);
            chipScroll.setHorizontalScrollBarEnabled(false);
            chipScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout chipRow = new LinearLayout(ctx);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            chipRow.setPadding(dp(16), 0, dp(16), dp(4));

            for (ContentGrabPolicy.TextSegment seg : grab.segments) {
                TextView chip = new TextView(ctx);
                chip.setText(grab.bubbleCapture && seg.kind == ContentGrabPolicy.SegmentKind.FULL_TEXT ? "识别文字" : seg.label);
                chip.setTextSize(12f);
                chip.setPadding(dp(14), dp(9), dp(14), dp(9));
                chip.setSingleLine(true);
                Runnable restyle = () -> {
                    boolean active = !imageMode[0] && seg.value.equals(currentText[0]);
                    styleChip(chip, active);
                };
                chip.setOnClickListener(v -> {
                    imageMode[0] = false;
                    currentText[0] = seg.value;
                    syncPreview.run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                if (chipRow.getChildCount() > 0) clp.leftMargin = dp(6);
                chipRow.addView(chip, clp);
                chipRestylers.add(restyle);
            }
            if (grab.hasImage()) {
                TextView imgChip = new TextView(ctx);
                imgChip.setText(grab.bubbleCapture ? "消息截图" : "图片区域");
                imgChip.setTextSize(12f);
                imgChip.setPadding(dp(14), dp(9), dp(14), dp(9));
                imgChip.setSingleLine(true);
                Runnable restyle = () -> styleChip(imgChip, imageMode[0]);
                imgChip.setOnClickListener(v -> {
                    imageMode[0] = true;
                    syncPreview.run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                if (chipRow.getChildCount() > 0) clp.leftMargin = dp(6);
                chipRow.addView(imgChip, clp);
                chipRestylers.add(restyle);
            }
            chipScroll.addView(chipRow, new FrameLayout.LayoutParams(-2, -2));
            body.addView(chipScroll, new LinearLayout.LayoutParams(-1, -2));
        }

        // Draggable content card: crossing touch slop transfers the same pointer to the scene.
        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        final float[] dragDown = new float[2];
        final boolean[] dragLifted = {false};
        final int[] sceneLoc = new int[2];
        previewCard.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                dragDown[0] = ev.getRawX();
                dragDown[1] = ev.getRawY();
                dragLifted[0] = false;
                return true;
            }
            if (act == MotionEvent.ACTION_MOVE && !dragLifted[0]) {
                float dx = ev.getRawX() - dragDown[0];
                float dy = ev.getRawY() - dragDown[1];
                if (dx * dx + dy * dy >= slop * slop) {
                    dragLifted[0] = true;
                    scene.getLocationOnScreen(sceneLoc);
                    float sx = ev.getRawX() - sceneLoc[0];
                    float sy = ev.getRawY() - sceneLoc[1];
                    actions.onStartDrag(imageMode[0], currentText[0], sx, sy);
                    return true;
                }
            }
            return true;
        });

        LinearLayout previewWrap = new LinearLayout(ctx);
        previewWrap.setOrientation(LinearLayout.VERTICAL);
        previewWrap.setPadding(dp(16), dp(6), dp(16), dp(6));
        previewWrap.addView(previewCard, new LinearLayout.LayoutParams(-1, -2));
        body.addView(previewWrap, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout targetSection = WorkbenchUi.column(ctx);
        targetSection.setPadding(dp(16), compact ? 0 : dp(8), dp(16), dp(8));
        if (targets != null && !targets.isEmpty()) {
            if (!compact) targetSection.addView(WorkbenchUi.text(ctx, "发送到", 13, WorkbenchUi.MUTED));
            HorizontalScrollView appScroll = new HorizontalScrollView(ctx);
            appScroll.setHorizontalScrollBarEnabled(false);
            appScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout appRow = new LinearLayout(ctx);
            appRow.setOrientation(LinearLayout.HORIZONTAL);
            appRow.setPadding(0, compact ? 0 : dp(8), 0, dp(2));
            for (TransferPolicy.DropTarget t : targets) {
                LinearLayout tile = new LinearLayout(ctx);
                tile.setOrientation(LinearLayout.HORIZONTAL);
                tile.setContentDescription("发送到 " + t.label);
                tile.setGravity(Gravity.CENTER_VERTICAL);
                tile.setPadding(dp(10), dp(9), dp(14), dp(9));
                tile.setBackground(WorkbenchUi.touch(ctx, WorkbenchUi.TILE, 24));

                Drawable icon = iconProvider == null ? null : iconProvider.apply(t);
                ImageView iv = new ImageView(ctx);
                if (icon != null) {
                    iv.setImageDrawable(icon);
                } else {
                    GradientDrawable placeholder = new GradientDrawable();
                    placeholder.setColor(0x28FFFFFF);
                    placeholder.setShape(GradientDrawable.OVAL);
                    iv.setBackground(placeholder);
                    if (asyncIconLoader != null && t.packageName != null && !t.packageName.isEmpty()) {
                        asyncIconLoader.accept(t.packageName, loaded -> {
                            if (loaded != null && iv.isAttachedToWindow()) {
                                iv.setBackground(null);
                                iv.setImageDrawable(loaded);
                            }
                        });
                    }
                }
                tile.addView(iv, new LinearLayout.LayoutParams(dp(28), dp(28)));

                TextView name = new TextView(ctx);
                name.setText(t.label);
                name.setTextColor(WorkbenchUi.INK);
                name.setTextSize(14f);
                name.setMaxWidth(dp(112));
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
                nlp.leftMargin = dp(8);
                tile.addView(name, nlp);

                tile.setOnClickListener(v -> actions.onPickTarget(imageMode[0], currentText[0], t));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
                if (appRow.getChildCount() > 0) tlp.leftMargin = dp(6);
                appRow.addView(tile, tlp);
            }
            appScroll.addView(appRow, new FrameLayout.LayoutParams(-2, -2));
            targetSection.addView(appScroll, new LinearLayout.LayoutParams(-1, -2));
        } else {
            targetSection.addView(WorkbenchUi.text(ctx, "打开另一个窗口后，就可以直接拖过去。", 13, WorkbenchUi.MUTED));
        }
        body.addView(targetSection, new LinearLayout.LayoutParams(-1, -2));

        // 4. Bottom Action Row: Copy / Stash / System Share
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(dp(16), dp(compact ? 8 : 12), dp(16), dp(compact ? 10 : 16));

        copyBtn.setOnClickListener(v -> {
            dismiss(false);
            actions.onCopyText(currentText[0]);
        });
        View stashBtn = buildFooterChip(ctx, "暂存", WorkbenchIcon.Kind.COLLECTION, true);
        stashBtn.setOnClickListener(v -> {
            dismiss(false);
            actions.onStash(imageMode[0], currentText[0]);
        });
        View shareBtn = buildFooterChip(ctx, "分享", WorkbenchIcon.Kind.SHARE, false);
        shareBtn.setOnClickListener(v -> {
            dismiss(false);
            actions.onSystemShare(imageMode[0], currentText[0]);
        });

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        b1.rightMargin = dp(6);
        footer.addView(copyBtn, b1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        b2.rightMargin = dp(6);
        footer.addView(stashBtn, b2);
        footer.addView(shareBtn, new LinearLayout.LayoutParams(0, dp(46), 1f));
        card.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        syncPreview.run();
        presentCard(card, anchorX, anchorY, false, dp(372));
    }

    private void styleChip(TextView chip, boolean active) {
        chip.setSelected(active);
        chip.setTextColor(active ? WorkbenchUi.ON_ACCENT : WorkbenchUi.MUTED_READABLE);
        chip.setBackground(WorkbenchUi.touch(chip.getContext(), active ? WorkbenchUi.ACCENT : WorkbenchUi.TILE, 20));
    }

    private View buildFooterChip(Context ctx, String label, WorkbenchIcon.Kind kind, boolean accent) {
        int color = accent ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK;
        LinearLayout button = new LinearLayout(ctx);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(label);
        button.setFocusable(true);
        button.setBackground(WorkbenchUi.touch(ctx, accent ? WorkbenchUi.ACCENT : WorkbenchUi.TILE, 14));
        button.addView(WorkbenchUi.icon(ctx, kind, color), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView text = WorkbenchUi.text(ctx, label, 14, color);
        text.setSingleLine();
        text.setPadding(dp(5), 0, 0, 0);
        button.addView(text);
        return button;
    }

    private LinearLayout heading(Context ctx, Drawable icon, String title, String detail) {
        LinearLayout row = new LinearLayout(ctx);
        row.setPadding(dp(18), dp(8), dp(8), dp(8));
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (icon != null) {
            ImageView badge = new ImageView(ctx);
            badge.setImageDrawable(icon);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(30), dp(30));
            lp.rightMargin = dp(10);
            row.addView(badge, lp);
        }
        LinearLayout labels = WorkbenchUi.column(ctx);
        TextView name = WorkbenchUi.text(ctx, title, 17, WorkbenchUi.INK);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(name);
        if (!TextUtils.isEmpty(detail)) {
            TextView sub = WorkbenchUi.text(ctx, detail, 13, WorkbenchUi.MUTED);
            sub.setSingleLine();
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(3), 0, 0);
            labels.addView(sub);
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        View close = WorkbenchUi.iconButton(ctx, WorkbenchIcon.Kind.CLOSE, "关闭");
        close.setOnClickListener(v -> dismiss(true));
        row.addView(close, new LinearLayout.LayoutParams(dp(46), dp(46)));
        return row;
    }

    /** Shows the Preference B drop action menu anchored near (anchorX, anchorY). */
    void showActionMenu(float anchorX, float anchorY,
                        TransferPolicy.DropTarget target, Drawable targetIcon,
                        TransferPayload payload, Bitmap preview,
                        List<TransferPolicy.ActionOption> options,
                        Map<String, Drawable> optionIcons,
                        Consumer<TransferPolicy.ActionOption> onChoose,
                        Runnable onDismiss) {
        dismiss(false);
        if (options == null || options.isEmpty()) {
            if (onDismiss != null) onDismiss.run();
            return;
        }
        this.dismissCallback = onDismiss;
        Context ctx = scene.getContext();
        LinearLayout card = createCard(ctx);

        LinearLayout header = heading(ctx, targetIcon, options.size() == 1 && options.get(0).kind == TransferPolicy.ActionOption.Kind.SYSTEM_CHOOSER
                ? "选择分享方式" : ctx.getString(R.string.transfer_send_to, target.label),
                payload == null ? null : payload.summary);
        if (preview != null && !preview.isRecycled()) {
            ImageView thumb = new ImageView(ctx);
            thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
            thumb.setImageBitmap(preview);
            header.addView(thumb, header.getChildCount() - 1, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(6), dp(12), dp(6));
        for (TransferPolicy.ActionOption option : options) {
            Drawable optIcon = option.activityClass != null && optionIcons != null
                    ? optionIcons.get(option.activityClass) : null;
            View row = actionRow(ctx, option, optIcon, () -> {
                dismiss(false);
                onChoose.accept(option);
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2, 1);
        card.addView(scroll, sp);

        WorkbenchUi.space(card, 8);

        presentCard(card, anchorX, anchorY, false);
    }

    /** Shows a centered target-window picker when content arrives from ShareRelayActivity. */
    void showTargetPicker(List<TransferPolicy.DropTarget> targets,
                          Function<TransferPolicy.DropTarget, Drawable> iconProvider,
                          TransferPayload payload, Bitmap preview,
                          Consumer<TransferPolicy.DropTarget> onPickTarget,
                          Runnable onStash, Runnable onDismiss) {
        dismiss(false);
        if (onStash == null && (targets == null || targets.isEmpty())) {
            if (onDismiss != null) onDismiss.run();
            return;
        }
        this.dismissCallback = onDismiss;
        Context ctx = scene.getContext();
        LinearLayout card = createCard(ctx);

        Drawable previewIcon = preview != null && !preview.isRecycled()
                ? new android.graphics.drawable.BitmapDrawable(ctx.getResources(), preview) : null;
        LinearLayout header = heading(ctx, previewIcon, "选择目标窗口", payload == null ? null : payload.summary);
        if (onStash != null) {
            TextView stash = WorkbenchUi.text(ctx, "暂存", 14, WorkbenchUi.ON_ACCENT);
            stash.setGravity(Gravity.CENTER);
            stash.setContentDescription("放入跨窗暂存架");
            stash.setBackground(WorkbenchUi.touch(ctx, WorkbenchUi.ACCENT, 12));
            stash.setOnClickListener(v -> { dismiss(false); onStash.run(); });
            header.addView(stash, header.getChildCount() - 1, new LinearLayout.LayoutParams(dp(60), dp(40)));
        }
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(6), dp(12), dp(6));
        for (TransferPolicy.DropTarget target : targets) {
            Drawable icon = iconProvider == null ? null : iconProvider.apply(target);
            String stateHint = target.kind == TransferPolicy.DropTarget.Kind.LIVE_WINDOW ? "运行中"
                    : target.kind == TransferPolicy.DropTarget.Kind.PAUSED_RAIL ? "侧栏已暂停 · 点击自动恢复"
                    : target.kind == TransferPolicy.DropTarget.Kind.LAZY_RAIL ? "侧栏未启动 · 点击自动打开"
                    : "Dock 快捷入口";
            View row = targetRow(ctx, target.label, stateHint, icon, () -> {
                dismiss(false);
                onPickTarget.accept(target);
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        card.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        WorkbenchUi.space(card, 8);

        presentCard(card, scene.getWidth() * 0.5f, scene.getHeight() * 0.5f, true);
    }

    private LinearLayout createCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(WorkbenchUi.panel(ctx, 24));
        card.setElevation(dp(16));
        card.setClickable(true);
        return card;
    }

    private View actionRow(Context ctx, TransferPolicy.ActionOption option, Drawable icon, Runnable onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setMinimumHeight(dp(46));

        row.setBackground(WorkbenchUi.touch(ctx, WorkbenchUi.FIELD, 14));

        if (icon != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(icon);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(24), dp(24));
            ip.rightMargin = dp(10);
            row.addView(iv, ip);
        } else {
            ImageView glyph = WorkbenchUi.icon(ctx, option.kind == TransferPolicy.ActionOption.Kind.PASTE_TEXT
                    ? WorkbenchIcon.Kind.PASTE : WorkbenchIcon.Kind.SHARE, WorkbenchUi.INK);
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(24), dp(24));
            gp.rightMargin = dp(10);
            row.addView(glyph, gp);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(ctx);
        label.setText(option.label);
        label.setTextColor(WorkbenchUi.INK);
        label.setTextSize(15f);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(label);

        if (!option.subtitle.isEmpty()) {
            TextView sub = new TextView(ctx);
            sub.setText(option.subtitle);
            sub.setTextColor(WorkbenchUi.MUTED);
            sub.setTextSize(13f);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(sub);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(WorkbenchUi.icon(ctx, WorkbenchIcon.Kind.NEXT, WorkbenchUi.MUTED),
                new LinearLayout.LayoutParams(dp(20), dp(20)));
        row.setOnClickListener(v -> onClick.run());

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(2), 0, dp(2));
        wrap.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private View targetRow(Context ctx, String labelText, String hintText, Drawable icon, Runnable onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));
        row.setMinimumHeight(dp(48));

        row.setBackground(WorkbenchUi.touch(ctx, WorkbenchUi.FIELD, 14));

        if (icon != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(icon);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(28), dp(28));
            ip.rightMargin = dp(10);
            row.addView(iv, ip);
        }
        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(ctx);
        label.setText(labelText);
        label.setTextColor(WorkbenchUi.INK);
        label.setTextSize(15f);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(label);

        TextView hint = new TextView(ctx);
        hint.setText(hintText);
        hint.setTextColor(WorkbenchUi.MUTED);
        hint.setTextSize(13f);
        hint.setSingleLine(true);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(hint);

        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(WorkbenchUi.icon(ctx, WorkbenchIcon.Kind.NEXT, WorkbenchUi.MUTED),
                new LinearLayout.LayoutParams(dp(20), dp(20)));
        row.setOnClickListener(v -> onClick.run());

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(2), 0, dp(2));
        wrap.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private View divider(Context ctx) {
        View line = new View(ctx);
        line.setBackgroundColor(0x24FFFFFF);
        return line;
    }

    private void presentCard(LinearLayout card, float anchorX, float anchorY, boolean centered) {
        presentCard(card, anchorX, anchorY, centered, dp(348));
    }

    private void presentCard(LinearLayout card, float anchorX, float anchorY, boolean centered, int preferredWidthPx) {
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.centered = centered;
        this.preferredWidth = preferredWidthPx;
        this.panel = card;
        backdrop.removeAllViews();
        backdrop.setPadding(dp(12), dp(12), dp(12), dp(12));
        backdrop.addView(card, new FrameLayout.LayoutParams(preferredWidthPx, -2));
        if (backdrop.getParent() != scene) {
            scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        }
        backdrop.bringToFront();

        card.setAlpha(0f);
        card.setScaleX(0.98f);
        card.setScaleY(0.98f);
        card.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(140L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private int dp(int v) {
        return Math.round(v * scene.getResources().getDisplayMetrics().density);
    }
}
