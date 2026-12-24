package cn.paperfly.workbench;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Shared iPadOS / HyperOS-inspired frosted micro-pill three-dot renderer for top window handles
 * across Stage (horizontal rail), Parallel, Open Canvas, Hyper Ribbon, and Spatial Canvas modes.
 * Uses only primitive Canvas ops with zero per-frame allocations and zero offscreen blur passes.
 */
final class WindowHandleRenderer {
    static final float PILL_WIDTH_DP = 24.5f;
    static final float PILL_HEIGHT_DP = 8.8f;
    static final float PRESSED_PILL_WIDTH_DP = 27.0f;
    static final float PRESSED_PILL_HEIGHT_DP = 10.0f;
    static final float DOT_RADIUS_FOCUSED_DP = 1.40f;
    static final float DOT_RADIUS_UNFOCUSED_DP = 1.32f;
    static final float DOT_RADIUS_PRESSED_DP = 1.50f;
    static final float DOT_SPACING_DP = 5.3f;
    static final float DOT_SPACING_PRESSED_DP = 5.6f;
    static final float PINNED_WIDTH_DP = 20.5f;
    static final float PINNED_HEIGHT_DP = 11.6f;
    static final float PRESSED_PINNED_WIDTH_DP = 23.0f;
    static final float PRESSED_PINNED_HEIGHT_DP = 13.2f;
    static final float RIM_STROKE_DP = 0.55f;

    private final Paint pillFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final WorkbenchIcon pinIcon = new WorkbenchIcon(WorkbenchIcon.Kind.PIN, WorkbenchUi.SUCCESS);

    WindowHandleRenderer() {
        pillFill.setStyle(Paint.Style.FILL);
        pillRim.setStyle(Paint.Style.STROKE);
        dotCore.setStyle(Paint.Style.FILL);
    }

    void draw(Canvas canvas, float cx, float cy, float density,
              boolean focused, boolean pressed, boolean pinned) {
        if (density <= 0f) return;
        if (pinned) {
            float halfW = (pressed ? PRESSED_PINNED_WIDTH_DP : PINNED_WIDTH_DP) * 0.5f * density;
            float halfH = (pressed ? PRESSED_PINNED_HEIGHT_DP : PINNED_HEIGHT_DP) * 0.5f * density;
            drawGlassPill(canvas, cx, cy, halfW, halfH, density,
                    pressed ? 0x88141820 : 0x66181c24,
                    pressed ? 0x4affffff : 0x33ffffff);
            int half = Math.round((pressed ? 5.6f : 5.0f) * density);
            pinIcon.setBounds(Math.round(cx) - half, Math.round(cy) - half,
                    Math.round(cx) + half, Math.round(cy) + half);
            pinIcon.draw(canvas);
            return;
        }

        float halfW = (pressed ? PRESSED_PILL_WIDTH_DP : PILL_WIDTH_DP) * 0.5f * density;
        float halfH = (pressed ? PRESSED_PILL_HEIGHT_DP : PILL_HEIGHT_DP) * 0.5f * density;
        int fillColor = pressed ? 0x84141820 : focused ? 0x60181c24 : 0x34181c24;
        int rimColor = pressed ? 0x4affffff : focused ? 0x2effffff : 0x1cffffff;
        drawGlassPill(canvas, cx, cy, halfW, halfH, density, fillColor, rimColor);

        float dotR = (pressed ? DOT_RADIUS_PRESSED_DP
                : focused ? DOT_RADIUS_FOCUSED_DP : DOT_RADIUS_UNFOCUSED_DP) * density;
        float spacing = (pressed ? DOT_SPACING_PRESSED_DP : DOT_SPACING_DP) * density;
        dotCore.setColor(pressed ? 0xffffffff : focused ? 0xf7ffffff : 0xc6ffffff);
        for (int i = -1; i <= 1; i++) {
            canvas.drawCircle(cx + i * spacing, cy, dotR, dotCore);
        }
    }

    private void drawGlassPill(Canvas canvas, float cx, float cy, float halfW, float halfH,
                               float density, int fillColor, int rimColor) {
        pillFill.setColor(fillColor);
        canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH,
                halfH, halfH, pillFill);

        float stroke = Math.max(1f, RIM_STROKE_DP * density);
        float inset = stroke * 0.5f;
        float rimRadius = Math.max(0f, halfH - inset);
        pillRim.setStrokeWidth(stroke);
        pillRim.setColor(rimColor);
        canvas.drawRoundRect(cx - halfW + inset, cy - halfH + inset,
                cx + halfW - inset, cy + halfH - inset,
                rimRadius, rimRadius, pillRim);
    }
}
