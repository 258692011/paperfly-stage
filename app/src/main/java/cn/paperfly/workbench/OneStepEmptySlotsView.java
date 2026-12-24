package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import java.util.List;

/**
 * Lightweight zero-allocation structural backdrop & collapsed edge-handle layer for OneStep Craft:
 * - BACKDROP mode (behind live windows): fills crisp 2dp obsidian dark seams (0dp pure square windows,
 *   no wallpaper bleed, no harsh bright-white border overlays) and renders recessed empty slots with
 *   tactile circular "+" buttons.
 * - OVERLAY mode (above live windows): stays completely clean while expanded; when collapsed to
 *   fullscreen focus mode, draws the high-contrast charcoal + vermilion side-edge grab handle
 *   (legible on both pure-white and pure-black apps).
 */
@SuppressLint("ViewConstructor")
final class OneStepEmptySlotsView extends View {
    private final boolean overlay;
    private final Paint seamBackdrop = new Paint();
    private final Paint emptyFill = new Paint();
    private final Paint emptyTopSheen = new Paint();
    private final Paint plusCircleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plusCircleRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plusGlyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint handleShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tempRect = new RectF();

    private final float density;
    private final float plusRadiusPx;
    private final float plusHalfPx;
    private final float handleVisualW;
    private final float handleVisualH;
    private final float handleCoreW;
    private final float handleCoreH;
    private final float handleEdgeInset;

    private final LinearGradient[] slotShaders = new LinearGradient[OneStepLayout.MAX_SIDE_SLOTS];
    private OneStepLayout layout;
    private int filledSideCount;
    private float openProgress = 1f;

    OneStepEmptySlotsView(Context context) {
        this(context, false);
    }

    OneStepEmptySlotsView(Context context, boolean overlay) {
        super(context);
        this.overlay = overlay;
        this.density = context.getResources().getDisplayMetrics().density;
        this.plusRadiusPx = 15f * density;
        this.plusHalfPx = 6.5f * density;
        this.handleVisualW = 5f * density;
        this.handleVisualH = 38f * density;
        this.handleCoreW = 2f * density;
        this.handleCoreH = 12f * density;
        this.handleEdgeInset = 3.5f * density;

        seamBackdrop.setStyle(Paint.Style.FILL);
        seamBackdrop.setColor(OneStepCraftUi.SEAM_DARK);

        emptyFill.setStyle(Paint.Style.FILL);
        emptyFill.setColor(OneStepCraftUi.EMPTY_TOP);

        emptyTopSheen.setStyle(Paint.Style.FILL);
        emptyTopSheen.setColor(0x0DFFFFFF);

        plusCircleFill.setStyle(Paint.Style.FILL);
        plusCircleFill.setColor(0xFF282C35);

        plusCircleRim.setStyle(Paint.Style.STROKE);
        plusCircleRim.setStrokeWidth(Math.max(1f, 0.9f * density));
        plusCircleRim.setColor(0x2EFFFFFF);

        plusGlyph.setStyle(Paint.Style.STROKE);
        plusGlyph.setStrokeCap(Paint.Cap.ROUND);
        plusGlyph.setStrokeWidth(Math.max(1.5f, 1.6f * density));
        plusGlyph.setColor(0xD8F0F2F5);

        emptyLabelPaint.setColor(0x78D8DDE6);
        emptyLabelPaint.setTextSize(10f * density);
        emptyLabelPaint.setTextAlign(Paint.Align.CENTER);
        emptyLabelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        handleShadow.setStyle(Paint.Style.STROKE);
        handleShadow.setStrokeWidth(Math.max(2f, 2.2f * density));
        handleShadow.setColor(0x5A000000);

        handleFill.setStyle(Paint.Style.FILL);
        handleFill.setColor(0xDA1E2128);

        handleRim.setStyle(Paint.Style.STROKE);
        handleRim.setStrokeWidth(Math.max(1f, 1f * density));
        handleRim.setColor(0x90FFFFFF);

        handleCore.setStyle(Paint.Style.FILL);
        handleCore.setColor(OneStepCraftUi.VERMILION);

        setClickable(false);
        setFocusable(false);
    }

    void update(OneStepLayout layout, int filledSideCount, float openProgress) {
        int clampedCount = Math.max(0, filledSideCount);
        float clampedProgress = Math.max(0f, Math.min(1f, openProgress));
        if (this.layout == layout && this.filledSideCount == clampedCount
                && Float.compare(this.openProgress, clampedProgress) == 0) {
            return;
        }
        boolean layoutChanged = this.layout != layout;
        this.layout = layout;
        this.filledSideCount = clampedCount;
        this.openProgress = clampedProgress;
        if (layoutChanged && !overlay) {
            for (int i = 0; i < slotShaders.length; i++) slotShaders[i] = null;
            if (layout != null) {
                List<StageLayout.Bounds> slots = layout.sideSlotBounds();
                int count = Math.min(slots.size(), slotShaders.length);
                for (int i = 0; i < count; i++) {
                    StageLayout.Bounds b = slots.get(i);
                    if (b.bottom > b.top) {
                        slotShaders[i] = new LinearGradient(
                                0f, b.top, 0f, b.bottom,
                                OneStepCraftUi.EMPTY_TOP, OneStepCraftUi.EMPTY_BOT,
                                Shader.TileMode.CLAMP);
                    }
                }
            }
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (layout == null) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (!overlay) {
            if (openProgress > 0.02f) {
                seamBackdrop.setAlpha(Math.round(0xFF * openProgress));
                float contentTop = layout.headerBounds().bottom * openProgress;
                canvas.drawRect(0f, contentTop, w, h, seamBackdrop);

                int slotAlpha = Math.round(0xFF * openProgress);
                emptyFill.setAlpha(slotAlpha);
                emptyTopSheen.setAlpha(Math.round(0x0D * openProgress));
                plusCircleFill.setAlpha(slotAlpha);
                plusCircleRim.setAlpha(Math.round(0x2E * openProgress));
                plusGlyph.setAlpha(Math.round(0xD8 * openProgress));
                emptyLabelPaint.setAlpha(Math.round(0x78 * openProgress));

                List<StageLayout.Bounds> slots = layout.sideSlotBounds();
                if (filledSideCount < slots.size()) {
                    float sheenH = Math.max(1f, density);
                    float minLabelW = 84f * density;
                    float minLabelH = 88f * density;
                    float r = plusRadiusPx;
                    float half = plusHalfPx;
                    for (int i = filledSideCount; i < slots.size(); i++) {
                        StageLayout.Bounds b = layout.sideSlotBounds(i, openProgress);
                        if (b.width() <= 0f || b.height() <= 0f) continue;
                        emptyFill.setShader(i < slotShaders.length ? slotShaders[i] : null);
                        canvas.drawRect(b.left, b.top, b.right, b.bottom, emptyFill);
                        canvas.drawRect(b.left, b.top, b.right, b.top + sheenH, emptyTopSheen);

                        boolean showLabel = b.width() >= minLabelW && b.height() >= minLabelH;
                        float cx = (b.left + b.right) * 0.5f;
                        float cy = (b.top + b.bottom) * 0.5f - (showLabel ? 7f * density : 0f);
                        float circleR = Math.min(r, Math.min(b.width(), b.height()) * 0.24f);
                        float cross = Math.min(half, circleR * 0.45f);
                        canvas.drawCircle(cx, cy, circleR, plusCircleFill);
                        canvas.drawCircle(cx, cy, circleR, plusCircleRim);
                        canvas.drawLine(cx - cross, cy, cx + cross, cy, plusGlyph);
                        canvas.drawLine(cx, cy - cross, cx, cy + cross, plusGlyph);
                        if (showLabel) {
                            canvas.drawText("空活窗位", cx, cy + circleR + 14f * density, emptyLabelPaint);
                        }
                    }
                }
            }
            return;
        }

        // Overlay pass stays clean when expanded (0 ugly white borders over live windows).
        // When collapsed into focus mode, render the high-contrast charcoal + vermilion edge handle.
        if (openProgress < 0.25f) {
            float factor = 1f - (openProgress / 0.25f);
            StageLayout.Bounds hb = layout.edgeHandleBounds();
            if (hb.width() <= 0f || hb.height() <= 0f) return;

            float cy = (hb.top + hb.bottom) * 0.5f;
            float left = layout.sideLeft()
                    ? hb.left + handleEdgeInset
                    : hb.right - handleEdgeInset - handleVisualW;
            float top = cy - handleVisualH * 0.5f;
            float radius = handleVisualW * 0.5f;

            handleShadow.setAlpha(Math.round(0x5A * factor));
            handleFill.setAlpha(Math.round(0xDA * factor));
            handleRim.setAlpha(Math.round(0x90 * factor));
            handleCore.setAlpha(Math.round(0xFF * factor));

            tempRect.set(left, top, left + handleVisualW, top + handleVisualH);
            canvas.drawRoundRect(tempRect, radius, radius, handleShadow);
            canvas.drawRoundRect(tempRect, radius, radius, handleFill);
            canvas.drawRoundRect(tempRect, radius, radius, handleRim);

            float coreLeft = left + (handleVisualW - handleCoreW) * 0.5f;
            float coreTop = cy - handleCoreH * 0.5f;
            tempRect.set(coreLeft, coreTop, coreLeft + handleCoreW, coreTop + handleCoreH);
            canvas.drawRoundRect(tempRect, handleCoreW * 0.5f, handleCoreW * 0.5f, handleCore);
        }
    }
}
