package cn.paperfly.workbench.external;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * Lightweight hardware-accelerated desktop pointer rendered over the external Presentation.
 * Zero per-frame allocations; auto-fades when idle and wakes instantly on pointer input.
 */
public final class ExternalCursorOverlay extends View {
    private static final long AUTO_HIDE_MS = 6000L;
    private static final long PULSE_DURATION_MS = 180L;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final Handler main = new Handler(Looper.getMainLooper());
    private float cursorX = 960f;
    private float cursorY = 540f;
    private float scale = 1.35f;
    private boolean visible = true;
    private boolean dragging;
    private boolean pulseActive;
    private boolean secondaryPulse;
    private final Runnable hideIdle = () -> {
        if (!dragging) {
            visible = false;
            invalidate();
        }
    };
    private final Runnable clearPulse = () -> {
        pulseActive = false;
        invalidate();
    };

    public ExternalCursorOverlay(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0xFF141820);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        shadowPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setColor(0x55000000);
        shadowPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setStrokeJoin(Paint.Join.ROUND);

        ringPaint.setStyle(Paint.Style.STROKE);
        rebuildArrow(scale);
    }

    public void setDensityScale(float uiDensity) {
        float next = Math.max(1.0f, Math.min(2.6f, uiDensity));
        if (Math.abs(next - scale) < 0.05f) return;
        scale = next;
        rebuildArrow(scale);
        invalidate();
    }

    public void updatePosition(float x, float y, boolean dragging) {
        this.cursorX = x;
        this.cursorY = y;
        this.dragging = dragging;
        this.visible = true;
        scheduleAutoHide();
        invalidate();
    }

    public void pulseClick(boolean secondary) {
        visible = true;
        pulseActive = true;
        secondaryPulse = secondary;
        main.removeCallbacks(clearPulse);
        main.postDelayed(clearPulse, PULSE_DURATION_MS);
        scheduleAutoHide();
        invalidate();
    }

    private void scheduleAutoHide() {
        main.removeCallbacks(hideIdle);
        if (!dragging) main.postDelayed(hideIdle, AUTO_HIDE_MS);
    }

    private void rebuildArrow(float s) {
        arrow.rewind();
        // Crisp 24px-base macOS-inspired desktop pointer tip at (0, 0).
        arrow.moveTo(0f, 0f);
        arrow.lineTo(0f, 18.5f * s);
        arrow.lineTo(4.4f * s, 14.4f * s);
        arrow.lineTo(7.8f * s, 21.0f * s);
        arrow.lineTo(10.4f * s, 19.7f * s);
        arrow.lineTo(7.1f * s, 13.3f * s);
        arrow.lineTo(13.2f * s, 13.3f * s);
        arrow.close();
        strokePaint.setStrokeWidth(1.55f * s);
        shadowPaint.setStrokeWidth(3.2f * s);
        ringPaint.setStrokeWidth(2.0f * s);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!visible) return;
        int save = canvas.save();
        canvas.translate(cursorX, cursorY);
        if (dragging) {
            ringPaint.setColor(0xCCE7EEFB);
            canvas.drawCircle(0f, 0f, 10f * scale, ringPaint);
        } else if (pulseActive) {
            ringPaint.setColor(secondaryPulse ? 0xCC9CC2FF : 0xCCFFFFFF);
            canvas.drawCircle(0f, 0f, 11.5f * scale, ringPaint);
        }
        canvas.drawPath(arrow, shadowPaint);
        canvas.drawPath(arrow, fillPaint);
        canvas.drawPath(arrow, strokePaint);
        canvas.restoreToCount(save);
    }

    @Override protected void onDetachedFromWindow() {
        main.removeCallbacks(hideIdle);
        main.removeCallbacks(clearPulse);
        super.onDetachedFromWindow();
    }
}
