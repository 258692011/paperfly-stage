package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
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
import android.widget.Switch;

/** Short taps select destinations, checkboxes form batches, long presses drag out into the scene. */
@android.annotation.SuppressLint("ViewConstructor") // Scene-owned, bound to a live shelf.
final class TransferShelfPanel extends LinearLayout {
    interface Actions {
        void setShelfEnabled(boolean enabled);
        boolean headerTarget();
        boolean contentGrabEnabled();
        void setContentGrabEnabled(boolean enabled);
        Bitmap preview(String uri);
        void send(String id, View dragOrigin, boolean system);
        void remove(String id);
        void clear();
        void dismiss();
    }

    private final TransferShelf shelf;
    private final Actions actions;
    private final TransferMenuDrag handles;
    private final TextView title;
    private final TextView clear;
    private final Button choose;
    private final Button share;
    private final LinearLayout rows;
    private final Switch grab;
    private final TextView disabled;
    private final LinearLayout footer;
    private int expandedTop = -1, expandedParentHeight;

    TransferShelfPanel(Context context, TransferShelf shelf, Actions actions, TransferMenuDrag handles) {
        super(context);
        this.shelf = shelf;
        this.actions = actions;
        this.handles = handles;
        setOrientation(VERTICAL);
        setBackground(WorkbenchUi.panel(context, WorkbenchTokens.PANEL_RADIUS));
        setElevation(dp(12));
        setClickable(true);
        setPadding(dp(12), dp(4), dp(12), dp(12));
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = WorkbenchUi.text(context, "", WorkbenchTokens.TITLE_SP, WorkbenchUi.INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(6), 0, 0, 0);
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
        android.widget.ImageView close = WorkbenchUi.iconButton(context, WorkbenchIcon.Kind.CLOSE, "收起暂存架");
        close.setOnClickListener(v -> actions.dismiss());
        header.addView(close, new LayoutParams(dp(48), dp(48)));
        addView(header);
        ScrollView scroller = new ScrollView(context);
        rows = WorkbenchUi.column(context);
        LinearLayout body = WorkbenchUi.column(context);
        LinearLayout controls = WorkbenchUi.column(context);
        controls.setBackground(WorkbenchUi.groupCard(context, 16));
        Switch enabled = WorkbenchUi.toggle(context, controls, "启用暂存架", null, shelf.enabled());
        grab = WorkbenchUi.toggle(context, controls, "长按抓取文字与图片", null, actions.contentGrabEnabled());
        grab.setOnCheckedChangeListener((button, checked) -> actions.setContentGrabEnabled(checked));
        enabled.setOnCheckedChangeListener((button, checked) -> {
            expandedTop = checked ? -1 : getTop();
            expandedParentHeight = ((View) getParent()).getHeight();
            actions.setShelfEnabled(checked);
            syncVisibility();
        });
        body.addView(controls);
        disabled = WorkbenchUi.text(context, "暂存架已关闭，已有素材保留到退出工作台。", 13, WorkbenchUi.MUTED);
        disabled.setPadding(dp(6), dp(14), dp(6), dp(8));
        body.addView(disabled);
        body.addView(rows);
        scroller.addView(body, new ScrollView.LayoutParams(-1, -2));
        addView(scroller, new LayoutParams(-1, -2, 1));
        footer = new LinearLayout(context);
        share = WorkbenchUi.button(context, "系统分享", false);
        share.setOnClickListener(v -> actions.send(null, null, true));
        footer.addView(share, new LayoutParams(0, -2, 1));
        choose = WorkbenchUi.button(context, "", true);
        choose.setOnClickListener(v -> actions.send(null, null, false));
        choose.setOnLongClickListener(v -> { actions.send(null, v, false); return true; });
        if (handles != null) handles.bind(choose, (x, y) -> actions.send(null, choose, false), null);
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
        choose.setText(count == 0 ? "勾选后批量发送" : "发送 " + count + " 项");
        for (Button button : new Button[]{choose, share}) {
            button.setEnabled(count > 0);
            button.setAlpha(count > 0 ? 1f : .48f);
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Keep the switch under the finger when collapsing a tall batch. A rotated
        // or resized scene should use its own centered position.
        if (expandedTop >= 0 && ((View) getParent()).getHeight() != expandedParentHeight) expandedTop = -1;
        setTranslationY(expandedTop >= 0 ? Math.min(0, expandedTop - top) : 0);
    }

    private void syncVisibility() {
        boolean enabled = shelf.enabled();
        boolean hasItems = enabled && shelf.size() > 0;
        title.setText(hasItems ? "暂存架 · " + shelf.size() : "暂存架");
        clear.setText("清空");
        clear.setVisibility(hasItems ? VISIBLE : GONE);
        footer.setVisibility(hasItems ? VISIBLE : GONE);
        rows.setVisibility(enabled ? VISIBLE : GONE);
        disabled.setVisibility(enabled ? GONE : VISIBLE);
        View grabRow = (View) grab.getParent();
        grabRow.setEnabled(enabled);
        grabRow.setAlpha(enabled ? 1 : .48f);
        grab.setEnabled(enabled);
        HostPointerIcons.setHand(grabRow, enabled);
        HostPointerIcons.setHand(grab, enabled);
    }

    private CheckBox selectionBox(Context context) {
        CheckBox check = new CheckBox(context);
        check.setButtonDrawable(null);
        var blank = WorkbenchUi.shape(context, WorkbenchUi.FIELD, 6);
        blank.setStroke(dp(1), WorkbenchUi.MUTED);
        var marked = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                WorkbenchUi.shape(context, WorkbenchUi.SUCCESS, 6),
                new InsetDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.CHECK, WorkbenchUi.ON_ACCENT), dp(2))});
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_checked}, marked);
        states.addState(new int[]{}, blank);
        check.setBackground(new InsetDrawable(states, dp(12), dp(17), dp(12), dp(17)));
        HostPointerIcons.setHand(check);
        return check;
    }

    private void refresh() {
        Context context = getContext();
        syncVisibility();
        rows.removeAllViews();
        String gesture = handles != null ? "双指" : "长按";
        TextView tip = WorkbenchUi.text(context, shelf.size() == 0
                ? gesture + (actions.headerTarget() ? "拖到顶栏「暂存」键" : "拖到屏幕顶部中央") + "暂存，退出工作台后清空。"
                : "轻点发送，" + gesture + "拖出。退出工作台后清空。", 13, WorkbenchUi.MUTED);
        tip.setPadding(dp(6), dp(12), dp(6), dp(12));
        rows.addView(tip);
        for (OneStepTrayState.TrayItem item : shelf.items()) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(WorkbenchUi.groupCard(context, 12));
            CheckBox check = selectionBox(context);
            check.setContentDescription("选择 " + item.title);
            check.setChecked(shelf.selected(item.id));
            check.setGravity(Gravity.CENTER);
            check.setOnCheckedChangeListener((button, checked) -> {
                if (checked != shelf.selected(item.id)) shelf.toggle(item.id);
                syncSelection();
            });
            row.addView(check, new LayoutParams(dp(44), dp(54)));
            WorkbenchIcon.Kind kind = item.hasText() ? WorkbenchIcon.Kind.CLIPBOARD :
                    item.isVisual() ? WorkbenchIcon.Kind.IMAGE : WorkbenchIcon.Kind.FOLDER;
            ImageView type = WorkbenchUi.icon(context, kind, WorkbenchUi.MUTED);
            Bitmap thumbnail = item.isVisual() && item.hasUri() ? actions.preview(item.contentUri) : null;
            if (thumbnail != null && !thumbnail.isRecycled()) type.setImageBitmap(thumbnail);
            else type.setPadding(dp(6), dp(6), dp(6), dp(6));
            row.addView(type, new LayoutParams(dp(36), dp(36)));
            LinearLayout itemView = WorkbenchUi.column(context);
            itemView.setGravity(Gravity.CENTER_VERTICAL);
            itemView.setFocusable(true);
            itemView.setBackground(WorkbenchUi.touch(context, 0, 12));
            itemView.setMinimumHeight(dp(54));
            itemView.setPadding(dp(10), dp(6), 0, dp(6));
            TextView caption = WorkbenchUi.text(context, item.title, 14, WorkbenchUi.INK);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            itemView.addView(caption);
            String detail = item.hasText() ? "文字" : (item.isVisual() ? "图片" : "文件") + " · " + item.mimeType;
            itemView.addView(WorkbenchUi.text(context, detail, 12, WorkbenchUi.MUTED));
            itemView.setOnClickListener(v -> actions.send(item.id, null, false));
            itemView.setOnLongClickListener(v -> { actions.send(item.id, v, false); return true; });
            if (handles != null) handles.bind(itemView, (x, y) -> actions.send(item.id, itemView, false), null);
            type.setOnClickListener(v -> itemView.performClick());
            type.setOnLongClickListener(v -> itemView.performLongClick());
            if (handles != null) handles.bind(type, (x, y) -> actions.send(item.id, type, false), null);
            row.addView(itemView, new LayoutParams(0, -2, 1));
            android.widget.ImageView remove = WorkbenchUi.iconButton(context, WorkbenchIcon.Kind.TRASH, "移除 " + item.title);
            remove.setImageDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.TRASH, WorkbenchUi.DANGER));
            remove.setOnClickListener(v -> { actions.remove(item.id); refresh(); });
            row.addView(remove, new LayoutParams(dp(46), dp(46)));
            LayoutParams lp = new LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            rows.addView(row, lp);
        }
        syncSelection();
    }
}
