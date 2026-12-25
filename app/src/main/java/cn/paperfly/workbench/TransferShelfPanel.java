package cn.paperfly.workbench;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.widget.ImageView;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Short taps select destinations, checkboxes form batches, long presses drag out into the scene. */
final class TransferShelfPanel extends LinearLayout {
    private static final ColorStateList CHECK_TINT = new ColorStateList(
            new int[][]{{android.R.attr.state_checked}, {}},
            new int[]{WorkbenchUi.ACCENT, WorkbenchUi.MUTED});

    interface Actions {
        Bitmap preview(String uri);
        void send(String id, View dragOrigin, boolean system);
        void remove(String id);
        void clear();
        void dismiss();
    }

    private final TransferShelf shelf;
    private final Actions actions;
    private final TextView title;
    private final TextView clear;
    private final Button choose;
    private final Button share;
    private final LinearLayout rows;

    TransferShelfPanel(Context context, TransferShelf shelf, Actions actions) {
        super(context);
        this.shelf = shelf;
        this.actions = actions;
        setOrientation(VERTICAL);
        setBackground(WorkbenchUi.panel(context, 24));
        setElevation(dp(12));
        setClickable(true);
        setPadding(dp(16), dp(8), dp(16), dp(16));
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = WorkbenchUi.text(context, "", 18, WorkbenchUi.INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(2), 0, 0, 0);
        header.addView(title, new LayoutParams(0, -2, 1));
        clear = WorkbenchUi.text(context, "清空", 14, WorkbenchUi.DANGER);
        clear.setGravity(Gravity.CENTER);
        clear.setBackground(WorkbenchUi.touch(context, 0, 12));
        clear.setOnClickListener(v -> {
            if ("清空".contentEquals(clear.getText())) {
                clear.setText("确认清空");
            } else {
                actions.clear();
                refresh();
            }
        });
        header.addView(clear, new LayoutParams(dp(76), dp(48)));
        View close = WorkbenchUi.iconButton(context, WorkbenchIcon.Kind.CLOSE, "收起暂存架");
        close.setOnClickListener(v -> actions.dismiss());
        header.addView(close, new LayoutParams(dp(48), dp(48)));
        addView(header);
        ScrollView scroller = new ScrollView(context);
        rows = WorkbenchUi.column(context);
        scroller.addView(rows, new ScrollView.LayoutParams(-1, -2));
        addView(scroller, new LayoutParams(-1, -2, 1));
        LinearLayout footer = new LinearLayout(context);
        share = WorkbenchUi.button(context, "分享", false);
        share.setOnClickListener(v -> actions.send(null, null, true));
        footer.addView(share, new LayoutParams(0, -2, 1));
        choose = WorkbenchUi.button(context, "", true);
        choose.setOnClickListener(v -> actions.send(null, null, false));
        choose.setOnLongClickListener(v -> { actions.send(null, v, false); return true; });
        LayoutParams lp = new LayoutParams(0, -2, 1.35f);
        lp.setMarginStart(dp(8));
        footer.addView(choose, lp);
        addView(footer);
        refresh();
    }

    private int dp(int value) { return WorkbenchUi.dp(getContext(), value); }

    private void syncSelection() {
        int count = shelf.selectedCount();
        clear.setText("清空");
        choose.setText(count == 0 ? "选择窗口" : "发送 " + count + " 项");
        choose.setEnabled(count > 0);
        share.setEnabled(count > 0);
        choose.setAlpha(count > 0 ? 1f : .52f);
        share.setAlpha(count > 0 ? 1f : .52f);
    }

    private void refresh() {
        Context context = getContext();
        boolean empty = shelf.size() == 0;
        title.setText(empty ? "跨窗暂存架" : "跨窗暂存架 · " + shelf.size());
        clear.setVisibility(empty ? GONE : VISIBLE);
        ((View) choose.getParent()).setVisibility(empty ? GONE : VISIBLE);
        rows.removeAllViews();
        if (empty) {
            View symbol = WorkbenchUi.icon(context, WorkbenchIcon.Kind.COLLECTION, WorkbenchUi.MUTED);
            LayoutParams size = new LayoutParams(dp(42), dp(42));
            size.gravity = Gravity.CENTER_HORIZONTAL;
            size.topMargin = dp(14);
            rows.addView(symbol, size);
            TextView heading = WorkbenchUi.text(context, "把内容拖到屏幕顶部暂存", 16, WorkbenchUi.INK);
            heading.setGravity(Gravity.CENTER);
            heading.setPadding(0, dp(12), 0, dp(6));
            rows.addView(heading);
        }
        TextView tip = WorkbenchUi.text(context, empty
                ? "也可在系统分享里选择「传到工作台窗口」。"
                : "轻点发送，长按拖出，勾选可多选。", 13, WorkbenchUi.MUTED);
        tip.setGravity(empty ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        tip.setPadding(dp(2), dp(2), dp(2), dp(14));
        rows.addView(tip);
        for (OneStepTrayState.TrayItem item : shelf.items()) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(WorkbenchUi.shape(context, WorkbenchUi.FIELD, 12));
            CheckBox check = new CheckBox(context);
            check.setButtonTintList(CHECK_TINT);
            check.setContentDescription("选择 " + item.title);
            check.setChecked(shelf.selected(item.id));
            check.setOnCheckedChangeListener((button, checked) -> {
                if (checked != shelf.selected(item.id)) shelf.toggle(item.id);
                syncSelection();
            });
            row.addView(check, new LayoutParams(dp(44), dp(60)));
            WorkbenchIcon.Kind kind = item.hasText() ? WorkbenchIcon.Kind.CLIPBOARD :
                    item.isVisual() ? WorkbenchIcon.Kind.IMAGE : WorkbenchIcon.Kind.FOLDER;
            ImageView type = WorkbenchUi.icon(context, kind, WorkbenchUi.MUTED_READABLE);
            Bitmap thumbnail = item.isVisual() && item.hasUri() ? actions.preview(item.contentUri) : null;
            if (thumbnail != null && !thumbnail.isRecycled()) type.setImageBitmap(thumbnail);
            else type.setPadding(dp(6), dp(6), dp(6), dp(6));
            row.addView(type, new LayoutParams(dp(36), dp(36)));
            LinearLayout itemView = WorkbenchUi.column(context);
            itemView.setGravity(Gravity.CENTER_VERTICAL);
            itemView.setFocusable(true);
            itemView.setBackground(WorkbenchUi.touch(context, 0, 12));
            itemView.setMinimumHeight(dp(54));
            itemView.setPadding(dp(12), dp(10), 0, dp(10));
            TextView caption = WorkbenchUi.text(context, item.title, 15, WorkbenchUi.INK);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            itemView.addView(caption);
            String detail = item.hasText() ? "文字 · " + item.text.length() + " 字" : item.isVisual() ? "图片" : "文件";
            WorkbenchUi.space(itemView, 3);
            itemView.addView(WorkbenchUi.text(context, detail, 12, WorkbenchUi.MUTED));
            itemView.setOnClickListener(v -> actions.send(item.id, null, false));
            itemView.setOnLongClickListener(v -> { actions.send(item.id, v, false); return true; });
            type.setOnClickListener(v -> itemView.performClick());
            type.setOnLongClickListener(v -> itemView.performLongClick());
            row.addView(itemView, new LayoutParams(0, -2, 1));
            View remove = WorkbenchUi.iconButton(context, WorkbenchIcon.Kind.TRASH, "移除 " + item.title);
            remove.setOnClickListener(v -> { actions.remove(item.id); refresh(); });
            row.addView(remove, new LayoutParams(dp(46), dp(46)));
            LayoutParams lp = new LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            rows.addView(row, lp);
        }
        TextView lifetime = WorkbenchUi.text(context, "退出工作台时自动清空", 12, WorkbenchUi.MUTED);
        lifetime.setGravity(Gravity.CENTER);
        lifetime.setPadding(0, dp(8), 0, dp(10));
        rows.addView(lifetime);
        syncSelection();
    }
}
