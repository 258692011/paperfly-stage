package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Interactive overlay for authentic ColorOS 17 Open Canvas (全景虚拟屏):
 * - Clean live peeking edges (subtle 1dp rim only — no dark scrim covering live app content);
 * - Up to 2 simultaneous slim DividerHandles (vertical & horizontal) matching OPPO's 2-app,
 *   3-column, 2+1 T-stack, 2D 2+1, and 3-full layouts, including seam dividers on expanded windows;
 * - Top-center three-dot GrabberPill on each visible window (solid dots when focused, outlined dots
 *   when unfocused; tap for menu, drag to float & swap slots);
 * - Panoramic Overview header + per-window tap targets & close buttons;
 * - Visual slot replacement picker when adding a 4th app onto a full 3-app canvas.
 *
 * IMPORTANT: In normal (non-overview, non-picking) mode, root MUST stay non-clickable
 * (setOnClickListener(null) BEFORE setClickable(false)) so touches pass through freely to AppWindows.
 */
@SuppressLint("ViewConstructor")
final class OpenCanvasOverlay extends FrameLayout {
    private static final int MAX_DIVIDERS = 2;

    interface Actions {
        void openWindowMenu(String cardId, View anchor);
        void selectOverviewSlot(int slot);
        void closeSlot(String cardId);
        void exitOverview();
        void openLayoutPicker(View anchor);
        void onDividerTap(int dividerIndex);
        void onDividerDragStart(int dividerIndex);
        void onDividerDragMove(int dividerIndex, float localCoord);
        void onDividerDragEnd(int dividerIndex, float localCoord, boolean commit);
        void onGrabberDragStart(int slot);
        void onGrabberDragMove(int slot, float rawX, float rawY);
        void onGrabberDragEnd(int slot, float rawX, float rawY, boolean commit);
    }

    private final Actions actions;
    private final int touchSlop;
    private final Paint peekBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overviewFocusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overviewIdlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pickScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pickBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dropFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dropBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final GrabberPill[] grabbers = new GrabberPill[OpenCanvasSession.MAX_VISIBLE];
    private final FrameLayout[] overviewTargets = new FrameLayout[OpenCanvasSession.MAX_VISIBLE];
    private final TextView[] overviewLabels = new TextView[OpenCanvasSession.MAX_VISIBLE];
    private final ImageView[] overviewCloseButtons = new ImageView[OpenCanvasSession.MAX_VISIBLE];
    private final FrameLayout[] pickTargets = new FrameLayout[OpenCanvasSession.MAX_VISIBLE];
    private final TextView[] pickBadges = new TextView[OpenCanvasSession.MAX_VISIBLE];
    private final DividerHandle[] dividerHandles = new DividerHandle[MAX_DIVIDERS];
    private final TextView actionHint;

    private final LinearLayout overviewHeader;
    private final TextView overviewSubtitle;
    private final Button overviewLayoutButton;

    private final LinearLayout pickHeader;
    private final TextView pickPrompt;

    private final float[] liveLeft = new float[OpenCanvasSession.MAX_VISIBLE];
    private final float[] liveTop = new float[OpenCanvasSession.MAX_VISIBLE];
    private final float[] liveRight = new float[OpenCanvasSession.MAX_VISIBLE];
    private final float[] liveBottom = new float[OpenCanvasSession.MAX_VISIBLE];
    private final OpenCanvasLayout.PeekEdge[] livePeek = new OpenCanvasLayout.PeekEdge[OpenCanvasSession.MAX_VISIBLE];
    private int liveCount = 0;

    private OpenCanvasLayout latestLayout;
    private List<String> cardIds = Collections.emptyList();
    private List<String> names = Collections.emptyList();
    private boolean active;
    private boolean overview;
    private boolean picking;
    private boolean settled;
    private int focusedSlot = -1;
    private boolean scrollLinked;

    void setScrollLinked(boolean value) {
        if (scrollLinked == value) return;
        scrollLinked = value;
        for (DividerHandle handle : dividerHandles) {
            handle.describe();
            handle.invalidate();
        }
    }
    private int activeDividerIndex = -1;
    private int activeGrabberSlot = -1;
    private int dropTargetSlot = -1;
    private String lastHintText;
    private Consumer<String> onPickSlot;
    private Runnable onCancelPick;

    OpenCanvasOverlay(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setWillNotDraw(false);
        float d = getResources().getDisplayMetrics().density;

        peekBorderPaint.setStyle(Paint.Style.STROKE);
        peekBorderPaint.setColor(0x2effffff);
        peekBorderPaint.setStrokeWidth(1f * d);

        overviewFocusPaint.setStyle(Paint.Style.STROKE);
        overviewFocusPaint.setColor(WorkbenchUi.ACCENT);
        overviewFocusPaint.setStrokeWidth(2f * d);
        overviewIdlePaint.setStyle(Paint.Style.STROKE);
        overviewIdlePaint.setColor(0x55ffffff);
        overviewIdlePaint.setStrokeWidth(1.2f * d);

        pickScrimPaint.setStyle(Paint.Style.FILL);
        pickScrimPaint.setColor(0x66080a0e);
        pickBorderPaint.setStyle(Paint.Style.STROKE);
        pickBorderPaint.setColor(0x99f2f4f7);
        pickBorderPaint.setStrokeWidth(1.5f * d);

        dropFillPaint.setStyle(Paint.Style.FILL);
        dropFillPaint.setColor(0x24ffffff);
        dropBorderPaint.setStyle(Paint.Style.STROKE);
        dropBorderPaint.setColor(WorkbenchUi.ACCENT);
        dropBorderPaint.setStrokeWidth(2.4f * d);

        for (int i = 0; i < OpenCanvasSession.MAX_VISIBLE; i++) {
            int slot = i;
            livePeek[i] = OpenCanvasLayout.PeekEdge.NONE;

            FrameLayout overviewCard = new FrameLayout(context);
            overviewCard.setVisibility(GONE);
            overviewCard.setFocusable(true);
            overviewCard.setBackground(WorkbenchUi.touch(context, 0x00000000, 14));
            overviewCard.setOnClickListener(v -> {
                if (overview && !picking && slot < cardIds.size()) {
                    actions.selectOverviewSlot(slot);
                }
            });

            TextView label = WorkbenchUi.text(context, "", 12, WorkbenchUi.INK);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(12), dp(5), dp(12), dp(5));
            label.setBackground(WorkbenchUi.glass(context, 14));
            label.setElevation(dp(4));
            LayoutParams labelLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            labelLp.bottomMargin = dp(10);
            overviewCard.addView(label, labelLp);

            ImageView closeBtn = new ImageView(context);
            closeBtn.setImageDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.CLOSE, WorkbenchUi.INK));
            closeBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            closeBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
            closeBtn.setBackground(WorkbenchUi.touchBorder(context, 0xb814171c, 0x44ffffff, 14));
            closeBtn.setElevation(dp(6));
            closeBtn.setContentDescription("关闭此窗口");
            closeBtn.setOnClickListener(v -> {
                if (overview && !picking && slot < cardIds.size()) {
                    actions.closeSlot(cardIds.get(slot));
                }
            });
            LayoutParams closeLp = new LayoutParams(dp(28), dp(28), Gravity.TOP | Gravity.END);
            closeLp.topMargin = dp(8);
            closeLp.rightMargin = dp(8);
            overviewCard.addView(closeBtn, closeLp);

            overviewTargets[i] = overviewCard;
            overviewLabels[i] = label;
            overviewCloseButtons[i] = closeBtn;
            addView(overviewCard, new LayoutParams(1, 1));

            FrameLayout pickCard = new FrameLayout(context);
            pickCard.setVisibility(GONE);
            pickCard.setFocusable(true);
            pickCard.setBackground(WorkbenchUi.touch(context, 0x00000000, 14));
            TextView badge = WorkbenchUi.text(context, "", 13, WorkbenchUi.ON_ACCENT);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setGravity(Gravity.CENTER);
            badge.setSingleLine(true);
            badge.setEllipsize(TextUtils.TruncateAt.END);
            badge.setPadding(dp(16), dp(9), dp(16), dp(9));
            badge.setBackground(WorkbenchUi.shape(context, WorkbenchUi.ACCENT, 20));
            badge.setElevation(dp(6));
            pickCard.addView(badge, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            pickCard.setOnClickListener(v -> {
                if (!picking || slot >= cardIds.size()) return;
                String chosen = cardIds.get(slot);
                Consumer<String> callback = onPickSlot;
                cancelSlotPick(false);
                if (callback != null) callback.accept(chosen);
            });
            pickTargets[i] = pickCard;
            pickBadges[i] = badge;
            addView(pickCard, new LayoutParams(1, 1));
        }

        for (int i = 0; i < MAX_DIVIDERS; i++) {
            DividerHandle handle = new DividerHandle(context, i);
            dividerHandles[i] = handle;
            addView(handle, new LayoutParams(dp(36), dp(84)));
        }

        // The horizontal divider's touch padding reaches into the next row.
        // Give the three visible dots priority there, keeping the seam itself draggable.
        for (int i = 0; i < grabbers.length; i++) {
            grabbers[i] = new GrabberPill(context, i);
            addView(grabbers[i], new LayoutParams(dp(64), dp(30)));
        }

        actionHint = WorkbenchUi.text(context, "", 12, WorkbenchUi.ON_ACCENT);
        actionHint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        actionHint.setPadding(dp(14), dp(7), dp(14), dp(7));
        actionHint.setBackground(WorkbenchUi.shape(context, WorkbenchUi.ACCENT, 18));
        actionHint.setElevation(dp(12));
        actionHint.setVisibility(GONE);
        LayoutParams hintLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hintLp.topMargin = dp(20);
        addView(actionHint, hintLp);

        overviewHeader = new LinearLayout(context);
        overviewHeader.setOrientation(LinearLayout.HORIZONTAL);
        overviewHeader.setGravity(Gravity.CENTER_VERTICAL);
        overviewHeader.setPadding(dp(14), dp(6), dp(8), dp(6));
        overviewHeader.setBackground(WorkbenchUi.glass(context, 22));
        overviewHeader.setElevation(dp(12));
        overviewHeader.setVisibility(GONE);

        TextView overviewTitle = WorkbenchUi.text(context, "全景总览", 13, WorkbenchUi.INK);
        overviewTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        overviewHeader.addView(overviewTitle);

        overviewSubtitle = WorkbenchUi.text(context, "", 12, WorkbenchUi.MUTED);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        subLp.setMarginStart(dp(8));
        overviewHeader.addView(overviewSubtitle, subLp);

        overviewLayoutButton = WorkbenchUi.button(context, "排布", false);
        overviewLayoutButton.setTextSize(12);
        overviewLayoutButton.setMinHeight(dp(30));
        overviewLayoutButton.setMinimumHeight(dp(30));
        overviewLayoutButton.setPadding(dp(10), dp(2), dp(10), dp(2));
        overviewLayoutButton.setBackground(WorkbenchUi.touchBorder(context, WorkbenchUi.TILE, WorkbenchUi.LINE, 15));
        overviewLayoutButton.setOnClickListener(v -> actions.openLayoutPicker(overviewLayoutButton));
        LinearLayout.LayoutParams layoutBtnLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30));
        layoutBtnLp.setMarginStart(dp(12));
        overviewHeader.addView(overviewLayoutButton, layoutBtnLp);

        Button doneBtn = WorkbenchUi.button(context, "完成", true);
        doneBtn.setTextSize(12);
        doneBtn.setMinHeight(dp(30));
        doneBtn.setMinimumHeight(dp(30));
        doneBtn.setPadding(dp(12), dp(2), dp(12), dp(2));
        doneBtn.setOnClickListener(v -> actions.exitOverview());
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30));
        doneLp.setMarginStart(dp(6));
        overviewHeader.addView(doneBtn, doneLp);

        LayoutParams ohLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        ohLp.topMargin = dp(10);
        addView(overviewHeader, ohLp);

        pickHeader = new LinearLayout(context);
        pickHeader.setOrientation(LinearLayout.HORIZONTAL);
        pickHeader.setGravity(Gravity.CENTER_VERTICAL);
        pickHeader.setPadding(dp(16), dp(8), dp(10), dp(8));
        pickHeader.setBackground(WorkbenchUi.glass(context, 22));
        pickHeader.setElevation(dp(12));
        pickHeader.setVisibility(GONE);
        pickPrompt = WorkbenchUi.text(context, "", 13, WorkbenchUi.INK);
        pickPrompt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pickPrompt.setSingleLine(true);
        pickPrompt.setEllipsize(TextUtils.TruncateAt.END);
        pickHeader.addView(pickPrompt);

        Button pickCancel = WorkbenchUi.button(context, "取消", false);
        pickCancel.setTextSize(12);
        pickCancel.setMinHeight(dp(34));
        pickCancel.setMinimumHeight(dp(34));
        pickCancel.setPadding(dp(12), dp(4), dp(12), dp(4));
        pickCancel.setBackground(WorkbenchUi.touchBorder(context, WorkbenchUi.TILE, WorkbenchUi.LINE, 17));
        pickCancel.setOnClickListener(v -> cancelSlotPick(true));
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(34));
        pcLp.setMarginStart(dp(12));
        pickHeader.addView(pickCancel, pcLp);

        LayoutParams phLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        phLp.bottomMargin = dp(24);
        addView(pickHeader, phLp);

        setClickable(false);
        setVisibility(GONE);
    }

    boolean isPickingSlot() { return picking; }

    boolean isDividerDragging() { return activeDividerIndex >= 0; }

    boolean isGrabberDragging() { return activeGrabberSlot >= 0; }

    void setDragFeedback(int dividerIndex, float dividerCoord, String hintText, boolean highlight) {
        if (dividerIndex >= 0 && dividerIndex < MAX_DIVIDERS) {
            DividerHandle h = dividerHandles[dividerIndex];
            h.highlighted = highlight;
            if (h.verticalBar) h.setTranslationX(dividerCoord - h.getWidth() / 2f);
            else h.setTranslationY(dividerCoord - h.getHeight() / 2f);
            h.invalidate();
        }
        updateHint(hintText);
    }

    void setGrabberDropTarget(int targetSlot, String hintText) {
        if (dropTargetSlot != targetSlot) {
            dropTargetSlot = targetSlot;
            invalidate();
        }
        updateHint(hintText);
    }

    private void updateHint(String hintText) {
        boolean show = hintText != null && !hintText.isEmpty();
        if (show) {
            if (!hintText.equals(lastHintText)) {
                lastHintText = hintText;
                actionHint.setText(hintText);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            if (actionHint.getVisibility() != VISIBLE) actionHint.setVisibility(VISIBLE);
        } else {
            lastHintText = null;
            if (actionHint.getVisibility() != GONE) actionHint.setVisibility(GONE);
        }
    }

    void cancelInteractions() {
        activeDividerIndex = -1;
        activeGrabberSlot = -1;
        dropTargetSlot = -1;
        for (DividerHandle h : dividerHandles) h.cancel();
        for (GrabberPill p : grabbers) p.cancel();
        updateHint(null);
        invalidate();
    }

    void startSlotPick(String incomingAppName, Consumer<String> onPick, Runnable onCancel) {
        picking = true;
        onPickSlot = onPick;
        onCancelPick = onCancel;
        pickPrompt.setText(incomingAppName == null || incomingAppName.isEmpty()
                ? "轻点要替换的全景窗口" : "轻点要替换的窗口，放入「" + incomingAppName + "」");
        updateRootBackdropClick();
        layoutChildren();
    }

    boolean cancelSlotPick(boolean notify) {
        if (!picking) return false;
        picking = false;
        Runnable cancel = onCancelPick;
        onPickSlot = null;
        onCancelPick = null;
        updateRootBackdropClick();
        layoutChildren();
        if (notify && cancel != null) cancel.run();
        return true;
    }

    void hide() {
        if (!active && getVisibility() == GONE && !picking) return;
        active = false;
        overview = false;
        liveCount = 0;
        latestLayout = null;
        cancelInteractions();
        if (picking) cancelSlotPick(false);
        setOnClickListener(null);
        setClickable(false);
        setVisibility(GONE);
    }

    void render(OpenCanvasLayout layout, int count, float[] lefts, float[] tops, float[] rights, float[] bottoms,
                OpenCanvasLayout.PeekEdge[] peeks, List<String> cardIds, List<String> names,
                int focusedSlot, boolean overview, String layoutSummary, boolean settled) {
        this.active = true;
        this.latestLayout = layout;
        this.liveCount = Math.max(0, Math.min(OpenCanvasSession.MAX_VISIBLE, count));
        for (int i = 0; i < this.liveCount; i++) {
            liveLeft[i] = lefts[i];
            liveTop[i] = tops[i];
            liveRight[i] = rights[i];
            liveBottom[i] = bottoms[i];
            livePeek[i] = peeks[i] == null ? OpenCanvasLayout.PeekEdge.NONE : peeks[i];
        }
        this.cardIds = cardIds;
        this.names = names;
        this.focusedSlot = focusedSlot;
        this.overview = overview;
        this.settled = settled;
        if (picking && liveCount == 0) cancelSlotPick(false);
        if (layoutSummary != null && !layoutSummary.contentEquals(overviewSubtitle.getText())) {
            overviewSubtitle.setText(layoutSummary);
        }
        updateRootBackdropClick();
        layoutChildren();
    }

    private void updateRootBackdropClick() {
        if (picking) {
            setOnClickListener(v -> cancelSlotPick(true));
            setClickable(true);
        } else if (active && overview) {
            setOnClickListener(v -> actions.exitOverview());
            setClickable(true);
        } else {
            // CRITICAL: setOnClickListener(null) sets clickable=true internally on Android!
            // Always clear listener BEFORE setClickable(false) so touches pass through to AppWindows.
            setOnClickListener(null);
            setClickable(false);
        }
    }

    private void layoutChildren() {
        int rootVis = active && (liveCount > 0 || picking) ? VISIBLE : GONE;
        if (getVisibility() != rootVis) setVisibility(rootVis);
        if (rootVis != VISIBLE) return;

        int ohVis = overview && !picking ? VISIBLE : GONE;
        if (overviewHeader.getVisibility() != ohVis) overviewHeader.setVisibility(ohVis);
        int phVis = picking ? VISIBLE : GONE;
        if (pickHeader.getVisibility() != phVis) pickHeader.setVisibility(phVis);

        int barW = dp(64), topInset = dp(2);
        boolean busyDragging = isDividerDragging();
        for (int i = 0; i < OpenCanvasSession.MAX_VISIBLE; i++) {
            boolean hasSlot = i < liveCount && i < cardIds.size();
            boolean isPeek = hasSlot && livePeek[i] != OpenCanvasLayout.PeekEdge.NONE;
            float l = hasSlot ? liveLeft[i] : 0f;
            float t = hasSlot ? liveTop[i] : 0f;
            float r = hasSlot ? liveRight[i] : 0f;
            float b = hasSlot ? liveBottom[i] : 0f;
            float w = Math.max(0f, r - l);
            float h = Math.max(0f, b - t);
            boolean onScreen = w > 1f && h > 1f && r > 1f && l < getWidth() - 1f && b > 1f && t < getHeight() - 1f;
            String name = i < names.size() ? names.get(i) : "此窗口";

            GrabberPill pill = grabbers[i];
            boolean isThisGrabberDragging = activeGrabberSlot == i;
            boolean showGrabber = hasSlot && !overview && !picking && !busyDragging
                    && (isThisGrabberDragging || (!isPeek && onScreen && settled && activeGrabberSlot < 0));
            int gVis = showGrabber ? VISIBLE : GONE;
            if (pill.getVisibility() != gVis) pill.setVisibility(gVis);
            if (showGrabber) {
                float gx = l + (w - barW) / 2f;
                float gy = t + topInset;
                if (Math.abs(pill.getTranslationX() - gx) > 0.25f) pill.setTranslationX(gx);
                if (Math.abs(pill.getTranslationY() - gy) > 0.25f) pill.setTranslationY(gy);
                CharSequence desc = "全景窗口把手：" + name;
                if (!desc.equals(pill.getContentDescription())) {
                    pill.setContentDescription(desc);
                    pill.setTooltipText("轻点打开菜单，按住拖动可交换位置");
                }
                pill.invalidate();
            }

            FrameLayout overviewCard = overviewTargets[i];
            boolean showOverviewCard = hasSlot && overview && !picking && settled;
            int oVis = showOverviewCard ? VISIBLE : GONE;
            if (overviewCard.getVisibility() != oVis) overviewCard.setVisibility(oVis);
            if (showOverviewCard) {
                LayoutParams lp = (LayoutParams) overviewCard.getLayoutParams();
                int cw = Math.max(1, Math.round(w)), ch = Math.max(1, Math.round(h));
                if (lp.width != cw || lp.height != ch) {
                    lp.width = cw;
                    lp.height = ch;
                    overviewCard.setLayoutParams(lp);
                }
                if (Math.abs(overviewCard.getTranslationX() - l) > 0.25f) overviewCard.setTranslationX(l);
                if (Math.abs(overviewCard.getTranslationY() - t) > 0.25f) overviewCard.setTranslationY(t);
                if (!name.contentEquals(overviewLabels[i].getText())) {
                    overviewLabels[i].setText(name);
                    overviewCard.setContentDescription("进入 " + name);
                }
                overviewCloseButtons[i].setVisibility(liveCount > 1 ? VISIBLE : GONE);
            }

            FrameLayout pickCard = pickTargets[i];
            boolean showPickCard = hasSlot && picking;
            int pVis = showPickCard ? VISIBLE : GONE;
            if (pickCard.getVisibility() != pVis) pickCard.setVisibility(pVis);
            if (showPickCard) {
                LayoutParams lp = (LayoutParams) pickCard.getLayoutParams();
                int cw = Math.max(1, Math.round(w)), ch = Math.max(1, Math.round(h));
                if (lp.width != cw || lp.height != ch) {
                    lp.width = cw;
                    lp.height = ch;
                    pickCard.setLayoutParams(lp);
                }
                if (Math.abs(pickCard.getTranslationX() - l) > 0.25f) pickCard.setTranslationX(l);
                if (Math.abs(pickCard.getTranslationY() - t) > 0.25f) pickCard.setTranslationY(t);
                String replaceLabel = "替换 " + name;
                if (!replaceLabel.contentEquals(pickBadges[i].getText())) {
                    pickBadges[i].setText(replaceLabel);
                    pickCard.setContentDescription(replaceLabel);
                }
            }
        }

        int divCount = (!overview && !picking && !isGrabberDragging() && latestLayout != null)
                ? Math.min(MAX_DIVIDERS, latestLayout.dividerCount()) : 0;
        for (int i = 0; i < MAX_DIVIDERS; i++) {
            DividerHandle h = dividerHandles[i];
            boolean isThisDragging = activeDividerIndex == i;
            boolean show = i < divCount && (isThisDragging || (settled && activeDividerIndex < 0));
            int vis = show ? VISIBLE : GONE;
            if (h.getVisibility() != vis) h.setVisibility(vis);
            if (show) {
                OpenCanvasLayout.DividerSpec spec = latestLayout.divider(i);
                h.verticalBar = spec.verticalBar;
                int dw = spec.verticalBar ? dp(36) : dp(84);
                int dh = spec.verticalBar ? dp(84) : dp(36);
                LayoutParams dlp = (LayoutParams) h.getLayoutParams();
                if (dlp.width != dw || dlp.height != dh) {
                    dlp.width = dw;
                    dlp.height = dh;
                    h.setLayoutParams(dlp);
                }
                if (!isThisDragging) {
                    float cx = (spec.bounds.left + spec.bounds.right) / 2f;
                    float cy = (spec.bounds.top + spec.bounds.bottom) / 2f;
                    h.setTranslationX(cx - dw / 2f);
                    h.setTranslationY(cy - dh / 2f);
                }
                h.invalidate();
            }
        }
        invalidate();
    }

    boolean hitsAction(float rawX, float rawY) {
        if (!active || getVisibility() != VISIBLE) return false;
        if (picking || overview || isDividerDragging() || isGrabberDragging()) return true;
        int[] loc = new int[2];
        for (GrabberPill pill : grabbers) {
            if (!pill.isShown()) continue;
            pill.getLocationOnScreen(loc);
            if (rawX >= loc[0] && rawX < loc[0] + pill.getWidth()
                    && rawY >= loc[1] && rawY < loc[1] + pill.getHeight()) return true;
        }
        for (DividerHandle handle : dividerHandles) {
            if (!handle.isShown()) continue;
            handle.getLocationOnScreen(loc);
            if (rawX >= loc[0] && rawX < loc[0] + handle.getWidth()
                    && rawY >= loc[1] && rawY < loc[1] + handle.getHeight()) return true;
        }
        return false;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!active || liveCount == 0) return;
        float d = getResources().getDisplayMetrics().density;
        float radius = 16f * d;

        if (picking) {
            canvas.drawRect(0f, 0f, getWidth(), getHeight(), pickScrimPaint);
            float inset = 1.5f * d;
            for (int i = 0; i < liveCount; i++) {
                canvas.drawRoundRect(liveLeft[i] + inset, liveTop[i] + inset,
                        liveRight[i] - inset, liveBottom[i] - inset, radius, radius, pickBorderPaint);
            }
            return;
        }

        if (overview) {
            float inset = 1.2f * d;
            for (int i = 0; i < liveCount; i++) {
                Paint stroke = i == focusedSlot ? overviewFocusPaint : overviewIdlePaint;
                canvas.drawRoundRect(liveLeft[i] + inset, liveTop[i] + inset,
                        liveRight[i] - inset, liveBottom[i] - inset, radius, radius, stroke);
            }
            return;
        }

        if (dropTargetSlot >= 0 && dropTargetSlot < liveCount) {
            float inset = 2f * d;
            float l = Math.max(0f, liveLeft[dropTargetSlot]) + inset;
            float t = Math.max(0f, liveTop[dropTargetSlot]) + inset;
            float r = Math.min(getWidth(), liveRight[dropTargetSlot]) - inset;
            float b = Math.min(getHeight(), liveBottom[dropTargetSlot]) - inset;
            if (r > l && b > t) {
                canvas.drawRoundRect(l, t, r, b, radius, radius, dropFillPaint);
                canvas.drawRoundRect(l, t, r, b, radius, radius, dropBorderPaint);
            }
        }

        // Authentic OPPO look: peeking windows stay crisp & unobstructed — subtle 1dp rim only.
        int sw = getWidth(), sh = getHeight();
        for (int i = 0; i < liveCount; i++) {
            if (livePeek[i] == OpenCanvasLayout.PeekEdge.NONE) continue;
            float vl = Math.max(0f, Math.min(sw, liveLeft[i]));
            float vt = Math.max(0f, Math.min(sh, liveTop[i]));
            float vr = Math.max(vl, Math.min(sw, liveRight[i]));
            float vb = Math.max(vt, Math.min(sh, liveBottom[i]));
            if (vr - vl < 4f * d || vb - vt < 4f * d) continue;
            canvas.drawRoundRect(vl + 0.5f * d, vt + 0.5f * d, vr - 0.5f * d, vb - 0.5f * d,
                    radius, radius, peekBorderPaint);
        }
    }

    private final class DividerHandle extends View {
        private final int dividerIndex;
        private final Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillBar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float startCoord;
        private boolean movePosted;
        private final Runnable drawLatestMove = this::drawLatestMove;

        private void drawLatestMove() {
            movePosted = false;
            if (dragging) actions.onDividerDragMove(dividerIndex, lastLocalCoord);
        }

        private void discardMove() {
            if (movePosted) removeCallbacks(drawLatestMove);
            movePosted = false;
        }
        boolean verticalBar = true;
        boolean highlighted;
        private boolean pressed;
        private boolean dragging;
        private float downRawX, downRawY, lastLocalCoord;

        DividerHandle(Context context, int dividerIndex) {
            super(context);
            this.dividerIndex = dividerIndex;
            setFocusable(true);
            setVisibility(GONE);
            describe();
            pillBg.setStyle(Paint.Style.FILL);
            pillBar.setStyle(Paint.Style.FILL);
        }

        void describe() {
            setContentDescription(scrollLinked ? "同步滑动已开启，轻点交换位置，窗口菜单可关闭同步"
                    : "拖动调节全景窗口大小或切换虚拟屏，轻点交换位置");
        }

        void cancel() {
            discardMove();
            pressed = false;
            dragging = false;
            highlighted = false;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            pillBg.setColor(highlighted ? WorkbenchUi.ACCENT : pressed || dragging ? 0x8814171c : 0x3814171c);
            pillBar.setColor(scrollLinked ? StageScrollLink.HIGHLIGHT
                    : highlighted ? WorkbenchUi.ON_ACCENT : pressed || dragging ? 0xffffffff : 0xd8eef2f7);
            if (verticalBar) {
                float bgW = (dragging ? 10f : 7f) * d, bgH = 56f * d;
                canvas.drawRoundRect(cx - bgW / 2f, cy - bgH / 2f, cx + bgW / 2f, cy + bgH / 2f, bgW / 2f, bgW / 2f, pillBg);
                float barW = 3.2f * d, barH = 40f * d;
                canvas.drawRoundRect(cx - barW / 2f, cy - barH / 2f, cx + barW / 2f, cy + barH / 2f, barW / 2f, barW / 2f, pillBar);
            } else {
                float bgW = 56f * d, bgH = (dragging ? 10f : 7f) * d;
                canvas.drawRoundRect(cx - bgW / 2f, cy - bgH / 2f, cx + bgW / 2f, cy + bgH / 2f, bgH / 2f, bgH / 2f, pillBg);
                float barW = 40f * d, barH = 3.2f * d;
                canvas.drawRoundRect(cx - barW / 2f, cy - barH / 2f, cx + barW / 2f, cy + barH / 2f, barH / 2f, barH / 2f, pillBar);
            }
        }

        @Override public boolean performClick() {
            super.performClick();
            actions.onDividerTap(dividerIndex);
            return true;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (overview || picking || latestLayout == null || dividerIndex >= latestLayout.dividerCount()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                discardMove();
                pressed = true;
                dragging = false;
                highlighted = false;
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                startCoord = verticalBar ? getX() + getWidth() * .5f : getY() + getHeight() * .5f;
                lastLocalCoord = startCoord;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            }
            if (!pressed) return true;
            if (event.getPointerCount() > 1) action = MotionEvent.ACTION_CANCEL;
            if (action == MotionEvent.ACTION_MOVE) {
                float rx = event.getRawX(), ry = event.getRawY();
                if (!dragging && Math.hypot(rx - downRawX, ry - downRawY) > touchSlop) {
                    dragging = true;
                    activeDividerIndex = dividerIndex;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    actions.onDividerDragStart(dividerIndex);
                }
                if (dragging) {
                    lastLocalCoord = startCoord + (verticalBar ? rx - downRawX : ry - downRawY);
                    if (latestLayout.slotCount() != 2) {
                        actions.onDividerDragMove(dividerIndex, lastLocalCoord);
                    } else if (!movePosted) {
                        movePosted = true;
                        postOnAnimation(drawLatestMove);
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean wasDrag = dragging;
                float coord = action == MotionEvent.ACTION_UP
                        ? startCoord + (verticalBar ? event.getRawX() - downRawX : event.getRawY() - downRawY)
                        : lastLocalCoord;
                discardMove();
                if (wasDrag && action == MotionEvent.ACTION_UP && latestLayout.slotCount() == 2) {
                    actions.onDividerDragMove(dividerIndex, coord);
                }
                pressed = false;
                dragging = false;
                highlighted = false;
                if (activeDividerIndex == dividerIndex) activeDividerIndex = -1;
                updateHint(null);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (wasDrag) {
                    actions.onDividerDragEnd(dividerIndex, coord, action == MotionEvent.ACTION_UP);
                } else if (action == MotionEvent.ACTION_UP) {
                    performClick();
                }
                invalidate();
                return true;
            }
            return super.onTouchEvent(event);
        }
    }

    private final class GrabberPill extends View {
        private final int slot;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean pressed;
        private boolean dragging;
        private float downRawX, downRawY;

        GrabberPill(Context context, int slot) {
            super(context);
            this.slot = slot;
            setFocusable(true);
            setVisibility(GONE);
            float d = getResources().getDisplayMetrics().density;
            bgPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(0.8f * d);
            dotFillPaint.setStyle(Paint.Style.FILL);
            dotStrokePaint.setStyle(Paint.Style.STROKE);
            dotStrokePaint.setStrokeWidth(1.1f * d);
        }

        void cancel() {
            pressed = false;
            dragging = false;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            boolean focused = slot == focusedSlot;
            float cx = getWidth() / 2f;
            float cy = 10f * d;
            float halfW = (pressed || dragging ? 16.5f : 14f) * d;
            float halfH = (pressed || dragging ? 6.2f : 5.2f) * d;
            bgPaint.setColor(pressed || dragging ? 0x9914171c : focused ? 0x5c14171c : 0x3414171c);
            rimPaint.setColor(pressed || dragging ? 0x77ffffff : focused ? 0x40ffffff : 0x24ffffff);
            canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, halfH, halfH, bgPaint);
            canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, halfH, halfH, rimPaint);

            float dotR = (pressed || dragging ? 1.8f : 1.6f) * d;
            float spacing = 5.6f * d;
            if (focused || pressed || dragging) {
                dotFillPaint.setColor(pressed || dragging ? 0xffffffff : 0xf2f5f6f8);
                canvas.drawCircle(cx - spacing, cy, dotR, dotFillPaint);
                canvas.drawCircle(cx, cy, dotR, dotFillPaint);
                canvas.drawCircle(cx + spacing, cy, dotR, dotFillPaint);
            } else {
                // Authentic OPPO visual: unfocused windows show hollow three-dot indicators!
                dotStrokePaint.setColor(0xc8f5f6f8);
                canvas.drawCircle(cx - spacing, cy, dotR, dotStrokePaint);
                canvas.drawCircle(cx, cy, dotR, dotStrokePaint);
                canvas.drawCircle(cx + spacing, cy, dotR, dotStrokePaint);
            }
        }

        @Override public boolean performClick() {
            super.performClick();
            if (slot < cardIds.size()) actions.openWindowMenu(cardIds.get(slot), this);
            return true;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (overview || picking || slot >= cardIds.size()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pressed = true;
                dragging = false;
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                float rx = event.getRawX(), ry = event.getRawY();
                if (!dragging && liveCount >= 2 && Math.hypot(rx - downRawX, ry - downRawY) > touchSlop) {
                    dragging = true;
                    activeGrabberSlot = slot;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    actions.onGrabberDragStart(slot);
                }
                if (dragging) {
                    actions.onGrabberDragMove(slot, rx, ry);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean wasPressed = pressed;
                boolean wasDrag = dragging;
                float rx = event.getRawX(), ry = event.getRawY();
                pressed = false;
                dragging = false;
                if (activeGrabberSlot == slot) activeGrabberSlot = -1;
                dropTargetSlot = -1;
                updateHint(null);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                if (wasDrag) {
                    actions.onGrabberDragEnd(slot, rx, ry, action == MotionEvent.ACTION_UP);
                } else if (action == MotionEvent.ACTION_UP && wasPressed) {
                    performClick();
                }
                return true;
            }
            return super.onTouchEvent(event);
        }
    }

    private int dp(float value) {
        return WorkbenchUi.dp(getContext(), value);
    }
}
