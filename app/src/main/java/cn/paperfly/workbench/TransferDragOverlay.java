package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Lightweight, allocation-free overlay rendered above all workspace windows during an active
 * cross-window drag: highlights the hovered DropTarget and renders a floating content pill.
 */
final class TransferDragOverlay extends View {
    private final float density;
    private final TransferSceneAdapter adapter;
    private final Paint targetFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grabFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grabStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private final RectF targetRect = new RectF();
    private final RectF grabRect = new RectF();
    private final RectF pillRect = new RectF();
    private final RectF thumbRect = new RectF();
    private final RectF targetTagRect = new RectF();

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

    TransferDragOverlay(Context context, TransferSceneAdapter adapter) {
        super(context);
        this.adapter = adapter;
        this.density = context.getResources().getDisplayMetrics().density;
        setVisibility(GONE);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        targetFill.setStyle(Paint.Style.FILL);
        targetFill.setColor(0x2856C8FF);

        targetStroke.setStyle(Paint.Style.STROKE);
        targetStroke.setStrokeWidth(dp(2.5f));
        targetStroke.setColor(0xE67AD8FF);

        grabFill.setStyle(Paint.Style.FILL);
        grabFill.setColor(0x2E42B8FF);

        grabStroke.setStyle(Paint.Style.STROKE);
        grabStroke.setStrokeWidth(dp(2.2f));
        grabStroke.setColor(0xF57AD8FF);

        pillBg.setStyle(Paint.Style.FILL);
        pillBg.setColor(0xEE181C24);

        pillStroke.setStyle(Paint.Style.STROKE);
        pillStroke.setStrokeWidth(dp(1.2f));
        pillStroke.setColor(0x66FFFFFF);

        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextSize(dp(13.5f));
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);

        subTextPaint.setColor(0xB8DDE6F2);
        subTextPaint.setTextSize(dp(11f));

        badgeBg.setStyle(Paint.Style.FILL);
        badgeBg.setColor(0xFF42B8FF);

        badgeText.setColor(0xFF0A141E);
        badgeText.setTextSize(dp(11.5f));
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
            targetFill.setColor(0x2856C8FF);
            targetStroke.setColor(0xE67AD8FF);
            grabFill.setColor(0x2E42B8FF);
            grabStroke.setColor(0xF57AD8FF);
            badgeBg.setColor(0xFF42B8FF);
            badgeText.setColor(0xFF0A141E);
        }
        if (active || showShelf) invalidate();
    }

    float headerBottom() {
        return oneStepTheme ? adapter.transferHeaderBottom(shelfRect) : 0f;
    }

    boolean hitsShelf(float x, float y, int width) {
        return headerBottom() > 0f ? shelfRect.contains(x, y) : TransferShelf.atEdge(x, y, width, density);
    }

    String dragHint(boolean fromShelf) {
        if (headerBottom() > 0f) return fromShelf ? "拖到窗口或顶栏应用" : "拖到窗口、顶栏应用或暂存键";
        return fromShelf ? "拖到目标窗口松手" : "拖到窗口或顶部暂存架";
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
        this.summary = summary == null ? "" : summary;
        this.subLabel = subLabel == null ? "" : subLabel;
        this.count = count;
        this.thumbnail = thumbnail;
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        invalidate();
    }

    void update(float x, float y, TransferPolicy.DropTarget hovered) {
        if (!active) return;
        this.fingerX = x;
        this.fingerY = y;
        this.hoveredTarget = hovered;
        invalidate();
    }

    void updateContent(String summary, String subLabel, int count, Bitmap thumbnail) {
        this.summary = summary == null ? "" : summary;
        this.subLabel = subLabel == null ? "" : subLabel;
        this.count = count;
        this.thumbnail = thumbnail;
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
        if (getVisibility() != GONE) setVisibility(GONE);
    }

    @Override protected void onDraw(Canvas canvas) {
        float header = headerBottom();
        boolean deposit = showShelf && active && (header > 0f ? shelfRect.contains(fingerX, fingerY)
                : TransferShelf.atEdge(fingerX, fingerY, getWidth(), density));
        if (showShelf && header > 0f) {
            if (deposit) canvas.drawRoundRect(shelfRect, dp(7), dp(7), targetFill);
            canvas.drawRoundRect(shelfRect, dp(7), dp(7), targetStroke);
        } else if (showShelf) {
            float cx = getWidth() * .5f;
            float halfWidth = Math.min(dp(76), getWidth() * .36f);
            shelfRect.set(cx - halfWidth, dp(3), cx + halfWidth, dp(44));
            canvas.drawRoundRect(shelfRect, dp(16), dp(16), deposit ? badgeBg : pillBg);
            canvas.drawRoundRect(shelfRect, dp(16), dp(16), targetStroke);
            Paint paint = deposit ? badgeText : textPaint;
            String hint = deposit ? "松手暂存" : "拖到这里暂存";
            float left = deposit ? cx : cx - paint.measureText(hint) * .5f;
            canvas.drawText(hint, left, shelfRect.centerY() - (paint.ascent() + paint.descent()) * .5f, paint);
        }
        if (!active || (deposit && header <= 0f)) return;
        float rTarget = oneStepTheme ? dp(2f) : dp(18f);
        if (hasGrabHighlight && grabRect.width() > 4f && grabRect.height() > 4f) {
            float rGrab = oneStepTheme ? dp(4f) : dp(12f);
            canvas.drawRoundRect(grabRect, rGrab, rGrab, grabFill);
            canvas.drawRoundRect(grabRect, rGrab, rGrab, grabStroke);
        }
        boolean onIcon = header > 0f && hoveredTarget != null && hoveredTarget.top < header;
        String hint = deposit ? "松手暂存" : subLabel;
        if (onIcon) hint = "松手传到 " + hoveredTarget.label;
        if (hoveredTarget != null && !deposit) {
            float inset = dp(3f);
            targetRect.set(hoveredTarget.left + inset, hoveredTarget.top + inset,
                    hoveredTarget.right - inset, hoveredTarget.bottom - inset);
            if (targetRect.width() > 4f && targetRect.height() > 4f) {
                canvas.drawRoundRect(targetRect, rTarget, rTarget, targetFill);
                canvas.drawRoundRect(targetRect, rTarget, rTarget, targetStroke);
            }
            if (!onIcon && targetRect.width() > 4f && targetRect.height() > 4f) {
                String tag = "松手传到 " + hoveredTarget.label;
                float tagW = Math.min(targetRect.width() - dp(16f), textPaint.measureText(tag) + dp(22f));
                float tagH = dp(30f);
                float cx = targetRect.centerX();
                float top = Math.max(dp(12f), targetRect.top + dp(12f));
                targetTagRect.set(cx - tagW * 0.5f, top, cx + tagW * 0.5f, top + tagH);
                canvas.drawRoundRect(targetTagRect, tagH * 0.5f, tagH * 0.5f, badgeBg);
                Paint.FontMetrics fm = badgeText.getFontMetrics();
                float baseline = targetTagRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(tag, targetTagRect.centerX(), baseline, badgeText);
            }
        }

        boolean hasThumb = thumbnail != null && !thumbnail.isRecycled();
        float padH = dp(12f);
        float padV = dp(9f);
        float thumbSize = hasThumb ? dp(36f) : 0f;
        float thumbGap = hasThumb ? dp(10f) : 0f;
        float titleW = textPaint.measureText(summary);
        float subW = hint.isEmpty() ? 0f : subTextPaint.measureText(hint);
        float contentW = Math.min(dp(200f), Math.max(dp(72f), Math.max(titleW, subW)));
        float pillW = padH * 2f + thumbSize + thumbGap + contentW;
        float pillH = Math.max(dp(44f), padV * 2f + (hasThumb ? thumbSize : dp(30f)));

        float cx = Math.max(pillW * 0.5f + dp(8f), Math.min(getWidth() - pillW * 0.5f - dp(8f), fingerX));
        float minTop = header > 0f ? header + dp(6f) : dp(showShelf ? 50f : 12f);
        float cy = Math.max(pillH * 0.5f + minTop, fingerY - dp(48f));
        pillRect.set(cx - pillW * 0.5f, cy - pillH * 0.5f, cx + pillW * 0.5f, cy + pillH * 0.5f);
        float radius = dp(16f);
        canvas.drawRoundRect(pillRect, radius, radius, pillBg);
        canvas.drawRoundRect(pillRect, radius, radius, pillStroke);

        float textLeft = pillRect.left + padH;
        if (hasThumb) {
            float tTop = pillRect.centerY() - thumbSize * 0.5f;
            thumbRect.set(textLeft, tTop, textLeft + thumbSize, tTop + thumbSize);
            canvas.drawBitmap(thumbnail, null, thumbRect, bitmapPaint);
            textLeft += thumbSize + thumbGap;
        }
        float maxTextW = pillRect.right - padH - textLeft;
        String clippedTitle = ellipsize(summary, textPaint, maxTextW);
        if (hint.isEmpty()) {
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            canvas.drawText(clippedTitle, textLeft, pillRect.centerY() - (fm.ascent + fm.descent) * 0.5f, textPaint);
        } else {
            canvas.drawText(clippedTitle, textLeft, pillRect.centerY() - dp(3f), textPaint);
            String clippedSub = ellipsize(hint, subTextPaint, maxTextW);
            canvas.drawText(clippedSub, textLeft, pillRect.centerY() + dp(12f), subTextPaint);
        }

        if (count > 1) {
            float cr = dp(11f);
            float bx = pillRect.right - dp(4f);
            float by = pillRect.top + dp(4f);
            canvas.drawCircle(bx, by, cr, badgeBg);
            Paint.FontMetrics fm = badgeText.getFontMetrics();
            canvas.drawText(String.valueOf(count), bx, by - (fm.ascent + fm.descent) * 0.5f, badgeText);
        }
    }

    private static String ellipsize(String text, Paint paint, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0f) return "";
        if (paint.measureText(text) <= maxWidth) return text;
        int end = text.length();
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText("…") > maxWidth) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    private float dp(float v) {
        return v * density;
    }
}
