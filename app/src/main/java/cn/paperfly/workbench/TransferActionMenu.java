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
    private boolean twoFingerDrag;
    private final TransferMenuDrag handles = new TransferMenuDrag();

    void setTwoFingerDrag(boolean enabled) { twoFingerDrag = enabled; }

    private boolean usePair() {
        return twoFingerDrag && scene.getDisplay() != null
                && scene.getDisplay().getDisplayId() == android.view.Display.DEFAULT_DISPLAY;
    }

    boolean canDrag(MotionEvent event, int first) { return isShowing() && handles.matches(event, first); }
    void startDrag(float x, float y) { handles.start(x, y); }

    TransferActionMenu(StageScene scene) {
        this.scene = scene;
        this.backdrop = new FrameLayout(scene.getContext());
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
        handles.clear();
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
        TransferShelfPanel content = new TransferShelfPanel(scene.getContext(), shelf, actions, usePair() ? handles : null);
        int width = Math.min(dp(376), Math.max(1, scene.getWidth() - dp(24)));
        panel = content;
        backdrop.addView(content, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER));
        backdrop.setPadding(0, dp(16), 0, dp(16));
        scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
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

        // State inside this selection box instance.
        final boolean[] imageMode = {grab.primaryKind == ContentGrabPolicy.PrimaryKind.IMAGE && grab.hasImage()};
        final String[] currentText = {grab.primaryText};
        final Bitmap[] currentThumb = {initialImagePreview};

        // 1. Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(11), dp(8), dp(9));
        if (sourceIcon != null) {
            ImageView icon = new ImageView(ctx);
            icon.setImageDrawable(sourceIcon);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(24), dp(24));
            ip.rightMargin = dp(9);
            header.addView(icon, ip);
        }
        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(ctx);
        title.setText(sourceLabel == null || sourceLabel.isEmpty() ? "工作台内容抓取" : ("已从 " + sourceLabel + " 抓取"));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(title);
        TextView sub = new TextView(ctx);
        sub.setText(usePair() ? "双指拖出下方内容，或点选目标应用" : "按住下方内容拖出，或直接点选目标应用");
        sub.setTextColor(0xB3DDE6F2);
        sub.setTextSize(12f);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(sub);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        View closeBtn = WorkbenchUi.iconButton(ctx, WorkbenchIcon.Kind.CLOSE, "关闭选择框");
        closeBtn.setOnClickListener(v -> dismiss(true));
        header.addView(closeBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

        // 2. Smart Segment & Image Chips (shown when multiple choices exist)
        List<TextView> chipViews = new ArrayList<>();
        List<Runnable> chipRestylers = new ArrayList<>();
        boolean showChips = grab.segments.size() > 1 || (grab.hasText() && grab.hasImage());

        // Preview container + controls referenced by chip clicks
        LinearLayout previewCard = new LinearLayout(ctx);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable previewBg = new GradientDrawable();
        previewBg.setColor(0x22FFFFFF);
        previewBg.setCornerRadius(dp(14));
        previewBg.setStroke(Math.max(1, dp(1)), 0x557AD8FF);
        previewCard.setBackground(previewBg);

        LinearLayout previewMeta = new LinearLayout(ctx);
        previewMeta.setOrientation(LinearLayout.HORIZONTAL);
        previewMeta.setGravity(Gravity.CENTER_VERTICAL);
        TextView kindTag = new TextView(ctx);
        kindTag.setTextColor(0xFF7AD8FF);
        kindTag.setTextSize(12f);
        kindTag.setTypeface(Typeface.DEFAULT_BOLD);
        previewMeta.addView(kindTag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView dragCue = new TextView(ctx);
        dragCue.setText(usePair() ? "双指拖出 ⠿" : "按住拖出 ⠿");
        dragCue.setTextColor(0xCCE6F1FF);
        dragCue.setTextSize(12f);
        previewMeta.addView(dragCue);
        previewCard.addView(previewMeta, new LinearLayout.LayoutParams(-1, -2));

        TextView previewText = new TextView(ctx);
        previewText.setTextColor(0xFFFFFFFF);
        previewText.setTextSize(14f);
        previewText.setLineSpacing(0f, 1.25f);
        previewText.setMaxLines(5);
        previewText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ptp = new LinearLayout.LayoutParams(-1, -2);
        ptp.topMargin = dp(6);
        previewCard.addView(previewText, ptp);

        ImageView previewImage = new ImageView(ctx);
        previewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewImage.setAdjustViewBounds(true);
        LinearLayout.LayoutParams pip = new LinearLayout.LayoutParams(-1, dp(112));
        pip.topMargin = dp(8);
        previewCard.addView(previewImage, pip);

        // Footer Copy button (hidden in pure image mode)
        TextView copyBtn = buildFooterChip(ctx, "复制", false);

        Runnable syncPreview = () -> {
            if (imageMode[0]) {
                kindTag.setText("已选图片区域");
                previewText.setVisibility(currentThumb[0] == null ? View.VISIBLE : View.GONE);
                previewText.setText("正在截取高清图片…");
                previewImage.setVisibility(currentThumb[0] != null ? View.VISIBLE : View.GONE);
                if (currentThumb[0] != null && !currentThumb[0].isRecycled()) {
                    previewImage.setImageBitmap(currentThumb[0]);
                } else {
                    actions.onRequestImagePreview(bmp -> {
                        if (!isShowing()) return;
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
                kindTag.setText(url != null ? "文字 · 含链接" : addr != null ? "文字 · 含地点" : "已选文字 · " + txt.length() + " 字");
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
            chipRow.setPadding(dp(12), dp(8), dp(12), dp(2));

            for (ContentGrabPolicy.TextSegment seg : grab.segments) {
                TextView chip = new TextView(ctx);
                chip.setText(seg.label);
                chip.setTextSize(12f);
                chip.setPadding(dp(11), dp(6), dp(11), dp(6));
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
                chipViews.add(chip);
                chipRestylers.add(restyle);
            }
            if (grab.hasImage()) {
                TextView imgChip = new TextView(ctx);
                imgChip.setText("图片区域");
                imgChip.setTextSize(12f);
                imgChip.setPadding(dp(11), dp(6), dp(11), dp(6));
                imgChip.setSingleLine(true);
                Runnable restyle = () -> styleChip(imgChip, imageMode[0]);
                imgChip.setOnClickListener(v -> {
                    imageMode[0] = true;
                    syncPreview.run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                if (chipRow.getChildCount() > 0) clp.leftMargin = dp(6);
                chipRow.addView(imgChip, clp);
                chipViews.add(imgChip);
                chipRestylers.add(restyle);
            }
            chipScroll.addView(chipRow, new FrameLayout.LayoutParams(-2, -2));
            card.addView(chipScroll, new LinearLayout.LayoutParams(-1, -2));
        }

        // Draggable content card: drag past touchSlop OR long-press lifts straight into cross-window DRAGGING!
        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        final float[] dragDown = new float[2];
        final boolean[] dragLifted = {false};
        final int[] sceneLoc = new int[2];
        View.OnTouchListener singleDrag = (v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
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
        };
        if (usePair()) {
            handles.bind(previewCard, (x, y) -> actions.onStartDrag(imageMode[0], currentText[0], x, y), singleDrag);
        } else previewCard.setOnTouchListener(singleDrag);

        LinearLayout previewWrap = new LinearLayout(ctx);
        previewWrap.setOrientation(LinearLayout.VERTICAL);
        previewWrap.setPadding(dp(12), dp(8), dp(12), dp(8));
        previewWrap.addView(previewCard, new LinearLayout.LayoutParams(-1, -2));
        card.addView(previewWrap, new LinearLayout.LayoutParams(-1, -2));

        // 3. Quick Target Apps Strip (one-tap delivery to any open window!)
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        LinearLayout targetSection = new LinearLayout(ctx);
        targetSection.setOrientation(LinearLayout.VERTICAL);
        targetSection.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView targetHeading = new TextView(ctx);
        targetHeading.setText(targets != null && !targets.isEmpty() ? "发送到其他窗口" : "暂未打开其他目标窗口");
        targetHeading.setTextColor(0xB3DDE6F2);
        targetHeading.setTextSize(12f);
        targetSection.addView(targetHeading);

        if (targets != null && !targets.isEmpty()) {
            HorizontalScrollView appScroll = new HorizontalScrollView(ctx);
            appScroll.setHorizontalScrollBarEnabled(false);
            appScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout appRow = new LinearLayout(ctx);
            appRow.setOrientation(LinearLayout.HORIZONTAL);
            appRow.setPadding(0, dp(8), 0, dp(2));
            for (TransferPolicy.DropTarget t : targets) {
                LinearLayout tile = new LinearLayout(ctx);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(dp(8), dp(6), dp(8), dp(6));
                GradientDrawable tileBg = new GradientDrawable();
                tileBg.setColor(0x18FFFFFF);
                tileBg.setCornerRadius(dp(12));
                tile.setBackground(tileBg);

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
                tile.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(34)));

                TextView name = new TextView(ctx);
                name.setText(t.label);
                name.setTextColor(0xFFFFFFFF);
                name.setTextSize(12f);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(58), -2);
                nlp.topMargin = dp(4);
                tile.addView(name, nlp);

                tile.setOnClickListener(v -> actions.onPickTarget(imageMode[0], currentText[0], t));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
                if (appRow.getChildCount() > 0) tlp.leftMargin = dp(6);
                appRow.addView(tile, tlp);
            }
            appScroll.addView(appRow, new FrameLayout.LayoutParams(-2, -2));
            targetSection.addView(appScroll, new LinearLayout.LayoutParams(-1, -2));
        } else {
            TextView emptyHint = new TextView(ctx);
            emptyHint.setText("在工作台打开第二个应用即可直接拖放；现在可先点下方「暂存」或「系统分享」");
            emptyHint.setTextColor(0x8CDCE4F0);
            emptyHint.setTextSize(12f);
            LinearLayout.LayoutParams ehp = new LinearLayout.LayoutParams(-1, -2);
            ehp.topMargin = dp(4);
            targetSection.addView(emptyHint, ehp);
        }
        card.addView(targetSection, new LinearLayout.LayoutParams(-1, -2));

        // 4. Bottom Action Row: Copy / Stash / System Share
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(dp(10), dp(8), dp(10), dp(10));

        copyBtn.setOnClickListener(v -> {
            dismiss(false);
            actions.onCopyText(currentText[0]);
        });
        TextView stashBtn = buildFooterChip(ctx, "暂存", false);
        stashBtn.setOnClickListener(v -> {
            dismiss(false);
            actions.onStash(imageMode[0], currentText[0]);
        });
        TextView shareBtn = buildFooterChip(ctx, "系统分享", true);
        shareBtn.setOnClickListener(v -> {
            dismiss(false);
            actions.onSystemShare(imageMode[0], currentText[0]);
        });

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        b1.rightMargin = dp(6);
        footer.addView(copyBtn, b1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        b2.rightMargin = dp(6);
        footer.addView(stashBtn, b2);
        footer.addView(shareBtn, new LinearLayout.LayoutParams(0, dp(38), 1.15f));
        card.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        syncPreview.run();
        presentCard(card, anchorX, anchorY, false, dp(336));
    }

    private void styleChip(TextView chip, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (active) {
            bg.setColor(0xFF42B8FF);
            chip.setTextColor(0xFF0A141E);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            bg.setColor(0x1EFFFFFF);
            bg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
            chip.setTextColor(0xE6EEF5FF);
            chip.setTypeface(Typeface.DEFAULT);
        }
        chip.setBackground(bg);
    }

    private TextView buildFooterChip(Context ctx, String label, boolean accent) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(accent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(11));
        if (accent) {
            bg.setColor(0xFF42B8FF);
            tv.setTextColor(0xFF0A141E);
        } else {
            bg.setColor(0x1EFFFFFF);
            tv.setTextColor(0xFFFFFFFF);
        }
        tv.setBackground(bg);
        return tv;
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

        // Header: target app icon + title + payload summary
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (targetIcon != null) {
            ImageView icon = new ImageView(ctx);
            icon.setImageDrawable(targetIcon);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(26), dp(26));
            ip.rightMargin = dp(10);
            header.addView(icon, ip);
        }
        LinearLayout titleBox = new LinearLayout(ctx);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(ctx);
        title.setText(ctx.getString(R.string.transfer_send_to, target.label));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(title);

        if (payload != null && !payload.summary.isEmpty()) {
            TextView sub = new TextView(ctx);
            sub.setText(payload.summary);
            sub.setTextColor(0x99DDE6F2);
            sub.setTextSize(11.5f);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            titleBox.addView(sub);
        }
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));
        if (preview != null && !preview.isRecycled()) {
            ImageView thumb = new ImageView(ctx);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setImageBitmap(preview);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(30), dp(30));
            tp.leftMargin = dp(8);
            header.addView(thumb, tp);
        }
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(6), dp(6), dp(6), dp(6));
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

        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        TextView cancel = new TextView(ctx);
        cancel.setText("取消");
        cancel.setTextColor(0xB3DCE4F0);
        cancel.setTextSize(13f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(12), dp(10), dp(12), dp(10));
        cancel.setOnClickListener(v -> dismiss(true));
        card.addView(cancel, new LinearLayout.LayoutParams(-1, -2));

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

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(12), dp(14), dp(10));
        if (preview != null && !preview.isRecycled()) {
            ImageView thumb = new ImageView(ctx);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setImageBitmap(preview);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(34), dp(34));
            tp.rightMargin = dp(10);
            header.addView(thumb, tp);
        }
        LinearLayout titleBox = new LinearLayout(ctx);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(ctx);
        title.setText("选择目标窗口");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(title);
        if (payload != null && !payload.summary.isEmpty()) {
            TextView sub = new TextView(ctx);
            sub.setText(payload.summary);
            sub.setTextColor(0x99DDE6F2);
            sub.setTextSize(12f);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            titleBox.addView(sub);
        }
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));
        if (onStash != null) {
            TextView stash = WorkbenchUi.text(ctx, "暂存", 14, WorkbenchUi.ON_ACCENT);
            stash.setGravity(Gravity.CENTER);
            stash.setContentDescription("放入跨窗暂存架");
            stash.setBackground(WorkbenchUi.touch(ctx, WorkbenchUi.ACCENT, 12));
            stash.setOnClickListener(v -> { dismiss(false); onStash.run(); });
            header.addView(stash, new LinearLayout.LayoutParams(dp(60), dp(40)));
        }
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(6), dp(6), dp(6), dp(6));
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

        card.addView(divider(ctx), new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        TextView cancel = new TextView(ctx);
        cancel.setText("取消");
        cancel.setTextColor(0xB3DCE4F0);
        cancel.setTextSize(13f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(12), dp(10), dp(12), dp(10));
        cancel.setOnClickListener(v -> dismiss(true));
        card.addView(cancel, new LinearLayout.LayoutParams(-1, -2));

        presentCard(card, scene.getWidth() * 0.5f, scene.getHeight() * 0.5f, true);
    }

    private LinearLayout createCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFA161B24);
        bg.setCornerRadius(dp(18));
        bg.setStroke(Math.max(1, dp(1)), 0x44FFFFFF);
        card.setBackground(bg);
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

        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setColor(0x18FFFFFF);
        rowBg.setCornerRadius(dp(12));
        row.setBackground(rowBg);

        if (icon != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(icon);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(24), dp(24));
            ip.rightMargin = dp(10);
            row.addView(iv, ip);
        } else {
            TextView glyph = new TextView(ctx);
            glyph.setText(option.kind == TransferPolicy.ActionOption.Kind.PASTE_TEXT ? "⎘" : "↗");
            glyph.setTextColor(0xFF6CD0FF);
            glyph.setTextSize(16f);
            glyph.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(24), dp(24));
            gp.rightMargin = dp(10);
            row.addView(glyph, gp);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(ctx);
        label.setText(option.label);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(14f);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(label);

        if (!option.subtitle.isEmpty()) {
            TextView sub = new TextView(ctx);
            sub.setText(option.subtitle);
            sub.setTextColor(0x8CDCE4F0);
            sub.setTextSize(11f);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(sub);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));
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

        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setColor(0x18FFFFFF);
        rowBg.setCornerRadius(dp(12));
        row.setBackground(rowBg);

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
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(14f);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(label);

        TextView hint = new TextView(ctx);
        hint.setText(hintText);
        hint.setTextColor(0x8CDCE4F0);
        hint.setTextSize(11f);
        hint.setSingleLine(true);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(hint);

        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));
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

    @SuppressLint("RtlHardcoded")
    private void presentCard(LinearLayout card, float anchorX, float anchorY, boolean centered) {
        presentCard(card, anchorX, anchorY, centered, dp(296));
    }

    @SuppressLint("RtlHardcoded")
    private void presentCard(LinearLayout card, float anchorX, float anchorY, boolean centered, int preferredWidthPx) {
        int sceneW = Math.max(1, scene.getWidth());
        int sceneH = Math.max(1, scene.getHeight());
        int cardW = Math.min(preferredWidthPx, Math.max(dp(220), sceneW - dp(32)));
        int maxH = Math.max(dp(180), Math.round(sceneH * 0.72f));

        card.measure(
                View.MeasureSpec.makeMeasureSpec(cardW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
        int measuredH = Math.min(maxH, card.getMeasuredHeight());

        int left;
        int top;
        if (centered) {
            left = (sceneW - cardW) / 2;
            top = (sceneH - measuredH) / 2;
        } else {
            int margin = dp(12);
            left = Math.round(anchorX - cardW * 0.5f);
            top = Math.round(anchorY - measuredH - dp(18));
            if (top < margin) top = Math.round(anchorY + dp(18));
            left = Math.max(margin, Math.min(sceneW - cardW - margin, left));
            top = Math.max(margin, Math.min(sceneH - measuredH - margin, top));
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardW, measuredH);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = left;
        lp.topMargin = top;

        this.panel = card;
        backdrop.removeAllViews();
        backdrop.addView(card, lp);
        if (backdrop.getParent() != scene) {
            scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        }
        backdrop.bringToFront();

        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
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
