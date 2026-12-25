package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextUtils;
import android.text.TextPaint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Lightweight, allocation-free overlay rendered above all workspace windows during an active
 * cross-window drag: highlights the hovered DropTarget and renders a floating content pill.
 */
final class TransferDragOverlay extends View {
    private final float density;
    private final Paint targetFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grabFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grabStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private final RectF targetRect = new RectF();
    private final RectF grabRect = new RectF();
    private final RectF pillRect = new RectF();
    private final RectF thumbRect = new RectF();
    private final Paint keyline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final WorkbenchIcon trayIcon = new WorkbenchIcon(WorkbenchIcon.Kind.COLLECTION, WorkbenchUi.INK);
    private final WorkbenchIcon trayActive = new WorkbenchIcon(WorkbenchIcon.Kind.CHECK, WorkbenchUi.ON_ACCENT);
    private String title = "", detail = "", badge = "";
    private float pillWidth;


    private boolean active;
    private boolean showShelf;
    private boolean hasGrabHighlight;
    private boolean oneStepTheme;
    private final RectF shelfRect = new RectF();
    private float fingerX;
    private float fingerY;
    private String summary = "";
    private String subLabel = "";
    private int count;
    private Bitmap thumbnail;
    private TransferPolicy.DropTarget hoveredTarget;

    TransferDragOverlay(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        setVisibility(GONE);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        keyline.setColor(0xA0101318);
        keyline.setStyle(Paint.Style.STROKE);
        keyline.setStrokeWidth(dp(4));
        targetFill.setStyle(Paint.Style.FILL);
        targetFill.setColor(0x22FFFFFF);

        targetStroke.setStyle(Paint.Style.STROKE);
        targetStroke.setStrokeWidth(dp(2.5f));
        targetStroke.setColor(WorkbenchUi.ACCENT);

        grabFill.setStyle(Paint.Style.FILL);
        grabFill.setColor(0x16FFFFFF);

        grabStroke.setStyle(Paint.Style.STROKE);
        grabStroke.setStrokeWidth(dp(2.2f));
        grabStroke.setColor(WorkbenchUi.ACCENT);

        pillBg.setStyle(Paint.Style.FILL);
        pillBg.setColor(0xF7181B20);

        pillStroke.setStyle(Paint.Style.STROKE);
        pillStroke.setStrokeWidth(dp(1.2f));
        pillStroke.setColor(0x66FFFFFF);

        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextSize(dp(15f));
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);

        subTextPaint.setColor(WorkbenchUi.MUTED_READABLE);
        subTextPaint.setTextSize(dp(12f));

        badgeBg.setStyle(Paint.Style.FILL);
        badgeBg.setColor(WorkbenchUi.ACCENT);

        badgeText.setColor(0xFF0A141E);
        badgeText.setTextSize(dp(13f));
        badgeText.setTypeface(Typeface.DEFAULT_BOLD);
        badgeText.setTextAlign(Paint.Align.CENTER);
    }

    void setOneStepTheme(boolean enabled) {
        if (this.oneStepTheme == enabled) return;
        this.oneStepTheme = enabled;
        if (enabled) {
            targetFill.setColor(OneStepCraftUi.ONESTEP_GREEN_FILL);
            targetStroke.setColor(0xF02DBE60);
            grabFill.setColor(OneStepCraftUi.ONESTEP_GREEN_FILL);
            grabStroke.setColor(0xF52DBE60);
            badgeBg.setColor(OneStepCraftUi.ONESTEP_GREEN);
            badgeText.setColor(0xFFFFFFFF);
        } else {
            targetFill.setColor(0x22FFFFFF);
            targetStroke.setColor(WorkbenchUi.ACCENT);
            grabFill.setColor(0x16FFFFFF);
            grabStroke.setColor(WorkbenchUi.ACCENT);
            badgeBg.setColor(WorkbenchUi.ACCENT);
            badgeText.setColor(0xFF0A141E);
        }
        if (active || showShelf) invalidate();
    }

    void showShelfTarget(boolean visible) {
        showShelf = visible;
        if (visible || active) setVisibility(VISIBLE);
        else setVisibility(GONE);
        invalidate();
    }

    void show(float x, float y, String summary, String subLabel, int count, Bitmap thumbnail) {
        this.active = true;
        this.fingerX = x;
        this.fingerY = y;
        this.hoveredTarget = null;
        updateContent(summary, subLabel, count, thumbnail);
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        invalidate();
    }

    void update(float x, float y, TransferPolicy.DropTarget hovered) {
        if (!active) return;
        this.fingerX = x;
        this.fingerY = y;
        boolean changed = !TextUtils.equals(hovered == null ? null : hovered.label,
                hoveredTarget == null ? null : hoveredTarget.label);
        this.hoveredTarget = hovered;
        if (changed) measureContent();
        invalidate();
    }

    void updateContent(String summary, String subLabel, int count, Bitmap thumbnail) {
        this.summary = summary == null ? "" : summary;
        this.subLabel = subLabel == null ? "" : subLabel;
        this.count = count;
        this.thumbnail = thumbnail;
        badge = count > 1 ? String.valueOf(count) : "";
        measureContent();
        if (active) invalidate();
    }

    void showGrabHighlight(RectF rect, float x, float y, String summary, String subLabel, Bitmap thumbnail) {
        if (rect != null && rect.width() > 4f && rect.height() > 4f) {
            this.grabRect.set(rect);
            this.hasGrabHighlight = true;
        } else {
            this.hasGrabHighlight = false;
        }
        show(x, y, summary, subLabel, 0, thumbnail);
    }

    void clearGrabHighlight() {
        if (!hasGrabHighlight) return;
        hasGrabHighlight = false;
        if (active) invalidate();
    }

    void hide() {
        this.active = false;
        this.showShelf = false;
        this.hasGrabHighlight = false;
        this.hoveredTarget = null;
        this.thumbnail = null;
        this.summary = "";
        this.subLabel = "";
        this.count = 0;
        title = detail = badge = "";
        if (getVisibility() != GONE) setVisibility(GONE);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (active) measureContent();
    }

    private void measureContent() {
        float fixed = dp(thumbnail == null ? 28 : 78);
        float available = Math.max(1, Math.min(dp(212), getWidth() - dp(24) - fixed));
        String status = hoveredTarget == null ? subLabel : "松手选择操作 · " + hoveredTarget.label;
        title = TextUtils.ellipsize(summary, textPaint, available, TextUtils.TruncateAt.END).toString();
        detail = TextUtils.ellipsize(status, subTextPaint, available, TextUtils.TruncateAt.END).toString();
        pillWidth = fixed + Math.min(available, Math.max(dp(96),
                Math.max(textPaint.measureText(title), subTextPaint.measureText(detail))));
    }

    @Override protected void onDraw(Canvas canvas) {
        boolean deposit = showShelf && active && TransferShelf.atEdge(fingerX, fingerY, getWidth(), density);
        if (active && !deposit) {
            if (hasGrabHighlight) outline(canvas, grabRect, oneStepTheme ? 4 : 10, grabFill, grabStroke);
            if (hoveredTarget != null) {
                float inset = dp(3);
                targetRect.set(hoveredTarget.left + inset, hoveredTarget.top + inset,
                        hoveredTarget.right - inset, hoveredTarget.bottom - inset);
                if (targetRect.width() > 4 && targetRect.height() > 4)
                    outline(canvas, targetRect, oneStepTheme ? 2 : 16, targetFill, targetStroke);
            }
        }
        if (showShelf) {
            float center = getWidth() * .5f;
            float half = Math.min(dp(76), getWidth() * .36f);
            shelfRect.set(center - half, dp(3), center + half, dp(44));
            canvas.drawRoundRect(shelfRect, dp(21), dp(21), deposit ? badgeBg : pillBg);
            canvas.drawRoundRect(shelfRect, dp(21), dp(21), pillStroke);
            WorkbenchIcon icon = deposit ? trayActive : trayIcon;
            int x = Math.round(center - dp(42)), y = Math.round(shelfRect.centerY() - dp(10));
            icon.setBounds(x, y, x + Math.round(dp(20)), y + Math.round(dp(20)));
            icon.draw(canvas);
            badgeText.setColor(deposit ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK);
            canvas.drawText(deposit ? "松手暂存" : "拖入暂存", center + dp(12),
                    shelfRect.centerY() + dp(5), badgeText);
        }
        if (!active || deposit) return;
        float half = pillWidth * .5f;
        float cx = Math.max(half + dp(12), Math.min(getWidth() - half - dp(12), fingerX));
        // Leave the top app strip clear as the pointer approaches it, without flipping sides.
        float clearance = Math.min(dp(158), getHeight() * .43f);
        float cy = Math.max(clearance, fingerY - dp(66));

        pillRect.set(cx - half, cy - dp(30), cx + half, cy + dp(30));
        canvas.drawRoundRect(pillRect, dp(18), dp(18), pillBg);
        canvas.drawRoundRect(pillRect, dp(18), dp(18), hoveredTarget == null ? pillStroke : targetStroke);
        float left = pillRect.left + dp(14);
        if (thumbnail != null && !thumbnail.isRecycled()) {
            float scale = dp(40) / Math.max(thumbnail.getWidth(), thumbnail.getHeight());
            float hw = thumbnail.getWidth() * scale / 2, hh = thumbnail.getHeight() * scale / 2;
            thumbRect.set(left + dp(20) - hw, cy - hh, left + dp(20) + hw, cy + hh);
            canvas.drawBitmap(thumbnail, null, thumbRect, bitmapPaint);
            left += dp(50);
        }
        canvas.drawText(title, left, cy + dp(detail.isEmpty() ? 5 : -2), textPaint);
        if (!detail.isEmpty()) canvas.drawText(detail, left, cy + dp(16), subTextPaint);
        if (count > 1) {
            float bx = pillRect.right - dp(4), by = pillRect.top + dp(4);
            canvas.drawCircle(bx, by, dp(12), badgeBg);
            badgeText.setColor(oneStepTheme ? WorkbenchUi.INK : WorkbenchUi.ON_ACCENT);
            canvas.drawText(badge, bx, by + dp(5), badgeText);
        }
    }

    private void outline(Canvas canvas, RectF rect, int radius, Paint fill, Paint stroke) {
        float r = dp(radius);
        canvas.drawRoundRect(rect, r, r, fill);
        canvas.drawRoundRect(rect, r, r, keyline);
        canvas.drawRoundRect(rect, r, r, stroke);
    }

    private float dp(float v) {
        return v * density;
    }
}
