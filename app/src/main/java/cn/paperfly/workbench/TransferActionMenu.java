package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import cn.paperfly.workbench.model.TransferPayload;

import java.util.List;
import java.util.Map;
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
        int width = Math.min(dp(376), Math.max(1, scene.getWidth() - dp(24)));
        panel = content;
        backdrop.addView(content, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER));
        backdrop.setPadding(0, dp(16), 0, dp(16));
        scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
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
        bg.setColor(0xF2181D26);
        bg.setCornerRadius(dp(18));
        bg.setStroke(Math.max(1, dp(1)), 0x38FFFFFF);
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
        int sceneW = Math.max(1, scene.getWidth());
        int sceneH = Math.max(1, scene.getHeight());
        int cardW = Math.min(dp(296), Math.max(dp(220), sceneW - dp(32)));
        int maxH = Math.max(dp(180), Math.round(sceneH * 0.68f));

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
