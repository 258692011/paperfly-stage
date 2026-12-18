package cn.paperfly.workbench;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;

/** Transient outlines and a finger-following app label. Live surfaces stay in their panes. */
final class SplitReturnPreview {
    final SplitReturnDrag drag;
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final float unit;
    private final String hint, firstLabel, secondLabel;
    private float x, y;

    SplitReturnPreview(SplitReturnDrag drag, float density, float width, String first, String second) {
        this.drag = drag;
        unit = density;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(14 * unit);
        float max = width - 48 * unit;
        hint = fit("选中相邻窗口，拖到高亮栏", max);
        firstLabel = fit(first, max);
        secondLabel = fit(second, max);
    }

    private String fit(String text, float max) {
        return TextUtils.ellipsize(text, paint, Math.max(1, max), TextUtils.TruncateAt.END).toString();
    }

    void move(float x, float y) {
        this.x = x;
        this.y = y;
        drag.pick(x, y);
    }

    void draw(Canvas canvas, int width, int height) {
        StageLayout.Bounds selected = drag.selected();
        boolean over = drag.drop(x, y) != null;
        frame(canvas, drag.rail, over ? 0x664cf0b5 : 0x334cf0b5, 0xff65f6c3);
        if (selected == null) {
            frame(canvas, drag.first, 0x15000000, 0xdde8f4ff);
            frame(canvas, drag.second, 0x15000000, 0xdde8f4ff);
        } else {
            frame(canvas, selected, 0x224cf0b5, 0xff65f6c3);
        }
        String label = selected == null ? hint : over ? "松手移出分屏"
                : selected == drag.first ? firstLabel : secondLabel;
        float half = paint.measureText(label) / 2 + 14 * unit;
        float cx = selected == null ? width / 2f : x;
        float cy = selected == null ? drag.first.top + 28 * unit : y - 48 * unit;
        cx = Math.max(half, Math.min(width - half, cx));
        cy = Math.max(20 * unit, Math.min(height - 20 * unit, cy));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(over ? 0xff65f6c3 : 0xf51b2028);
        canvas.drawRoundRect(cx-half, cy-18*unit, cx+half, cy+18*unit, 18*unit, 18*unit, paint);
        paint.setColor(over ? 0xff11211c : 0xffffffff);
        canvas.drawText(label, cx, cy - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private void frame(Canvas canvas, StageLayout.Bounds b, int fill, int stroke) {
        float r = 12 * unit, inset = 2 * unit;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawRoundRect(b.left+inset,b.top+inset,b.right-inset,b.bottom-inset,r,r,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * unit);
        paint.setColor(stroke);
        canvas.drawRoundRect(b.left+inset,b.top+inset,b.right-inset,b.bottom-inset,r,r,paint);
    }
}
