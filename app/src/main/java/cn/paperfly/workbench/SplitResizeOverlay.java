package cn.paperfly.workbench;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import java.util.ArrayList;
import java.util.List;

/** Opaque from the first resize frame. Draw icons in scene coordinates so they never stretch. */
final class SplitResizeOverlay extends View {
    private static final int PLATE_FILL_MAX_ALPHA = 0x0c;
    private static final int PLATE_RIM_MAX_ALPHA = 0x12;

    private static final class Pane {
        String windowId;
        final RectF bounds = new RectF();
        float cornerRadiusPx;
        Drawable sourceIcon;
        Drawable icon;
        boolean ownsIcon;
        String boundName;
        String fallbackGlyph = "";

        void bind(Context context, String windowId, float left, float top, float right, float bottom,
                float cornerRadiusPx, Drawable sourceDrawable, String appName) {
            this.windowId = windowId;
            bounds.set(left, top, right, bottom);
            this.cornerRadiusPx = Math.max(0f, cornerRadiusPx);
            if (this.sourceIcon != sourceDrawable) {
                this.sourceIcon = sourceDrawable;
                if (sourceDrawable == null) {
                    this.icon = null;
                    this.ownsIcon = false;
                } else {
                    Drawable.ConstantState state = sourceDrawable.getConstantState();
                    if (state != null) {
                        this.icon = state.newDrawable(context.getResources()).mutate();
                        this.ownsIcon = true;
                    } else {
                        this.icon = sourceDrawable;
                        this.ownsIcon = false;
                    }
                }
            }
            if (!java.util.Objects.equals(boundName, appName)) {
                boundName = appName;
                fallbackGlyph = firstGlyph(appName);
            }
        }

        void clear() {
            windowId = null;
            sourceIcon = null;
            icon = null;
            ownsIcon = false;
            boundName = null;
            fallbackGlyph = "";
        }
    }

    private final List<Pane> pool = new ArrayList<>(4);
    private int activeCount;

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plateFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plateRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint fallbackPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF plateRect = new RectF();
    private final Rect iconBounds = new Rect();
    private final Rect savedIconBounds = new Rect();
    private final DecelerateInterpolator interpolator = new DecelerateInterpolator(1.3f);
    private final float density;

    private float maskAlpha;
    private ValueAnimator alphaAnimator;
    private boolean opaqueFrameDrawn;
    private boolean opaqueFrameCommitted;
    private int opaqueCommitGeneration;
    private Runnable onOpaqueFrameCommitted;

    private void resetOpaqueFrame() {
        opaqueFrameDrawn = false;
        opaqueFrameCommitted = false;
        opaqueCommitGeneration++;
    }

    private void notifyOpaqueFrameCommitted(int expectedGeneration) {
        if (expectedGeneration != opaqueCommitGeneration || !opaqueFrameDrawn
                || maskAlpha != 1f || getVisibility() != VISIBLE) {
            return;
        }
        opaqueFrameCommitted = true;
        if (onOpaqueFrameCommitted != null) onOpaqueFrameCommitted.run();
    }

    SplitResizeOverlay(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(GONE);

        basePaint.setColor(Color.WHITE);
        plateFillPaint.setColor(WorkbenchUi.ON_ACCENT);
        plateRimPaint.setStyle(Paint.Style.STROKE);
        plateRimPaint.setStrokeWidth(Math.max(1f, 0.75f * density));
        plateRimPaint.setColor(WorkbenchUi.ON_ACCENT);

        fallbackPaint.setColor(WorkbenchUi.ON_ACCENT);
        fallbackPaint.setTextAlign(Paint.Align.CENTER);
        fallbackPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    void beginBatch() {
        activeCount = 0;
    }

    void putPane(String windowId, float left, float top, float right, float bottom,
            float cornerRadiusPx, Drawable sourceDrawable, String appName) {
        if (right <= left || bottom <= top) return;
        Pane pane = null;
        for (int i = activeCount; i < pool.size(); i++) {
            if (windowId != null && windowId.equals(pool.get(i).windowId)) {
                pane = pool.get(i);
                if (i != activeCount) {
                    pool.set(i, pool.get(activeCount));
                    pool.set(activeCount, pane);
                }
                break;
            }
        }
        if (pane == null) {
            // A frame covering the previous panes cannot authorize detaching this pane's mirror.
            // Keep the existing fence for ordinary geometry changes during the same drag.
            if (opaqueFrameDrawn) resetOpaqueFrame();
            if (activeCount < pool.size()) {
                pane = pool.get(activeCount);
            } else {
                pane = new Pane();
                pool.add(pane);
            }
        }
        pane.bind(getContext(), windowId, left, top, right, bottom, cornerRadiusPx,
                sourceDrawable, appName);
        activeCount++;
    }

    void finishBatch() {
        for (int i = activeCount; i < pool.size(); i++) {
            pool.get(i).clear();
        }
        if (activeCount > 0 && maskAlpha > 0f) {
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            invalidate();
        } else if (getVisibility() != GONE) {
            setVisibility(GONE);
        }
    }

    void setOnOpaqueFrameCommitted(Runnable callback) {
        this.onOpaqueFrameCommitted = callback;
    }

    boolean hasCommittedOpaqueFrame() {
        return opaqueFrameCommitted && maskAlpha == 1f && getVisibility() == VISIBLE;
    }

    void showOpaque() {
        // A new drag may interrupt the previous reveal at any opacity.
        if (alphaAnimator != null) alphaAnimator.cancel();
        maskAlpha = 1f;
        if (activeCount > 0) setVisibility(VISIBLE);
        invalidate();
    }

    void fadeOut(Runnable onComplete) {
        resetOpaqueFrame();
        ValueAnimator animator = ValueAnimator.ofFloat(maskAlpha, 0f);
        animator.setDuration(SplitResizeMaskPolicy.FADE_OUT_MS);
        animator.setInterpolator(interpolator);
        animator.addUpdateListener(a -> {
            maskAlpha = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override public void onAnimationEnd(Animator animation) {
                if (alphaAnimator == animation) alphaAnimator = null;
                if (cancelled) return;
                maskAlpha = 0f;
                setVisibility(GONE);
                onComplete.run();
            }
        });
        alphaAnimator = animator;
        animator.start();
    }

    void clearImmediate() {
        if (alphaAnimator != null) {
            alphaAnimator.cancel();
            alphaAnimator = null;
        }
        resetOpaqueFrame();
        maskAlpha = 0f;
        activeCount = 0;
        for (int i = 0; i < pool.size(); i++) {
            pool.get(i).clear();
        }
        if (getVisibility() != GONE) setVisibility(GONE);
    }

    boolean isVisiblyActive() {
        return getVisibility() == VISIBLE;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (maskAlpha <= 0.004f || activeCount <= 0) return;
        int alpha255 = Math.max(0, Math.min(255, Math.round(maskAlpha * 255f)));
        float iconScale = 0.90f + 0.10f * maskAlpha;

        basePaint.setAlpha(alpha255);
        plateFillPaint.setAlpha(Math.round(PLATE_FILL_MAX_ALPHA * maskAlpha));
        plateRimPaint.setAlpha(Math.round(PLATE_RIM_MAX_ALPHA * maskAlpha));

        for (int i = 0; i < activeCount; i++) {
            Pane pane = pool.get(i);
            float left = pane.bounds.left;
            float top = pane.bounds.top;
            float right = pane.bounds.right;
            float bottom = pane.bounds.bottom;
            float width = right - left;
            float height = bottom - top;
            if (width <= 1f || height <= 1f) continue;

            float radius = Math.min(pane.cornerRadiusPx, Math.min(width, height) * 0.5f);

            canvas.drawRoundRect(left, top, right, bottom, radius, radius, basePaint);

            float cx = (left + right) * 0.5f;
            float cy = (top + bottom) * 0.5f;
            float minEdge = Math.min(width, height);
            float baseIconPx = Math.min(54f * density, minEdge * 0.34f);
            if (baseIconPx < 16f * density) continue;
            float iconPx = baseIconPx * iconScale;
            float platePadding = Math.max(6f * density, iconPx * 0.18f);
            float plateSize = Math.min(minEdge - 8f * density, iconPx + platePadding * 2f);
            if (plateSize > iconPx + 2f * density) {
                float halfPlate = plateSize * 0.5f;
                plateRect.set(cx - halfPlate, cy - halfPlate, cx + halfPlate, cy + halfPlate);
                float plateRadius = plateSize * 0.27f;
                canvas.drawRoundRect(plateRect, plateRadius, plateRadius, plateFillPaint);
                canvas.drawRoundRect(plateRect, plateRadius, plateRadius, plateRimPaint);
            }

            if (pane.icon != null) {
                int half = Math.max(1, Math.round(iconPx * 0.5f));
                int icx = Math.round(cx);
                int icy = Math.round(cy);
                pane.icon.copyBounds(savedIconBounds);
                int savedAlpha = pane.ownsIcon ? alpha255 : pane.icon.getAlpha();
                try {
                    iconBounds.set(icx - half, icy - half, icx + half, icy + half);
                    pane.icon.setBounds(iconBounds);
                    pane.icon.setAlpha(alpha255);
                    pane.icon.draw(canvas);
                } finally {
                    pane.icon.setBounds(savedIconBounds);
                    if (!pane.ownsIcon) pane.icon.setAlpha(savedAlpha);
                }
            } else if (!pane.fallbackGlyph.isEmpty()) {
                fallbackPaint.setAlpha(alpha255);
                fallbackPaint.setTextSize(iconPx * 0.54f);
                float baseline = cy - (fallbackPaint.ascent() + fallbackPaint.descent()) * 0.5f;
                canvas.drawText(pane.fallbackGlyph, cx, baseline, fallbackPaint);
            }
        }
        if (maskAlpha == 1f && alphaAnimator == null && !opaqueFrameDrawn) {
            opaqueFrameDrawn = true;
            int expectedGeneration = ++opaqueCommitGeneration;
            Runnable notify = () -> notifyOpaqueFrameCommitted(expectedGeneration);
            ViewTreeObserver observer = getViewTreeObserver();
            if (canvas.isHardwareAccelerated() && observer.isAlive()) {
                observer.registerFrameCommitCallback(notify);
            } else {
                postOnAnimation(notify);
            }
        }
    }

    @Override protected void onDetachedFromWindow() {
        clearImmediate();
        super.onDetachedFromWindow();
    }

    private static String firstGlyph(String name) {
        if (name == null) return "";
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return "";
        int cp = trimmed.codePointAt(0);
        return new String(Character.toChars(cp));
    }
}
