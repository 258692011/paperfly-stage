package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;

/** Native rounded outline with a one-pixel glint along the flat part of the top edge. */
final class WorkbenchSurface extends GradientDrawable {
    private final Paint light = new Paint();
    private final float radius;

    WorkbenchSurface(Context context, float radiusDp, int top, int bottom, int rim, int highlight) {
        super(Orientation.TOP_BOTTOM, new int[]{top, bottom});
        radius = WorkbenchUi.dp(context, radiusDp);
        setCornerRadius(radius);
        setStroke(1, rim);
        light.setColor(highlight);
    }

    @Override public void draw(Canvas canvas) {
        super.draw(canvas);
        Rect bounds = getBounds();
        float inset = Math.min(radius, bounds.height() * .5f);
        if (bounds.width() > 2 * inset) {
            canvas.drawRect(bounds.left + inset, bounds.top, bounds.right - inset, bounds.top + 1, light);
        }
    }
}
