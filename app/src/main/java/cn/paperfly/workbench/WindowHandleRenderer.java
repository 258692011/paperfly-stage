package cn.paperfly.workbench;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Shared minimalist bare three-dot renderer for window top handles across Parallel,
 * Open Canvas, Hyper Ribbon, and Spatial Canvas modes. Zero per-frame allocations and zero heavy capsule box.
 */
final class WindowHandleRenderer {
    private final Paint pressHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinBackdrop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final WorkbenchIcon pinIcon = new WorkbenchIcon(WorkbenchIcon.Kind.PIN, WorkbenchUi.SUCCESS);

    WindowHandleRenderer() {
        pressHalo.setStyle(Paint.Style.FILL);
        outerRim.setStyle(Paint.Style.FILL);
        dotCore.setStyle(Paint.Style.FILL);
        pinBackdrop.setStyle(Paint.Style.FILL);
    }

    void draw(Canvas canvas, float cx, float cy, float density,
              boolean focused, boolean pressed, boolean pinned) {
        if (pinned) {
            float bgR = (pressed ? 10.5f : 9.2f) * density;
            pinBackdrop.setColor(pressed ? 0x8812161c : 0x5c12161c);
            canvas.drawCircle(cx, cy, bgR, pinBackdrop);
            int half = Math.round(7f * density);
            pinIcon.setBounds(Math.round(cx) - half, Math.round(cy) - half,
                    Math.round(cx) + half, Math.round(cy) + half);
            pinIcon.draw(canvas);
            return;
        }
        if (pressed) {
            float halfW = 16f * density;
            float halfH = 6.5f * density;
            pressHalo.setColor(0x4612151c);
            canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH,
                    halfH, halfH, pressHalo);
        }
        float r = (focused || pressed ? 2.15f : 1.75f) * density;
        float rimR = r + 1.15f * density;
        float spacing = 6.8f * density;
        // Dual-contrast bare dots: crisp dark outer ring + bright silver core, readable on pure white and pure black apps.
        outerRim.setColor(pressed ? 0xb80b0e14 : focused ? 0x920b0e14 : 0x6a0b0e14);
        dotCore.setColor(pressed ? 0xffffffff : focused ? 0xfff8fafc : 0xdcedf1f7);
        for (int i = -1; i <= 1; i++) {
            float x = cx + i * spacing;
            canvas.drawCircle(x, cy, rimR, outerRim);
            canvas.drawCircle(x, cy, r, dotCore);
        }
    }
}
