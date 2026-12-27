package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** A gesture-local overlay. Live windows stay at their current sizes until release. */
@SuppressLint("ViewConstructor")
final class RailSplitPreview extends View {
    private final SplitDrop plan;
    private final View oldDivider;
    private final float[] dividers;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float baseline;
    private SplitDrop.Slot shown;

    RailSplitPreview(Context context, SplitDrop plan, View oldDivider, float density) {
        super(context);
        this.plan = plan;
        this.oldDivider = oldDivider;
        dividers = new float[plan.target.apps.size() + plan.incoming - 1];
        setVisibility(INVISIBLE);
        this.density = density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        text.setColor(WorkbenchUi.INK);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(15 * density);
        baseline = -(text.ascent() + text.descent()) / 2;
        paint.setStrokeWidth(2 * density);
    }

    void show(SplitDrop.Slot slot) {
        if (shown == slot) return;
        if (slot == null || shown == null) {
            setVisibility(slot == null ? INVISIBLE : VISIBLE);
            oldDivider.setAlpha(slot == null ? 1 : 0);
        }
        shown = slot;
        if (slot != null) plan.railDividers(slot, dividers);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (shown == null) return;
        StageLayout.Bounds area = plan.split.bounds();
        boolean across = shown.horizontal();
        float gap = across ? plan.split.gapX() : plan.split.gapY();
        float start = across ? area.left : area.top;
        float end = across ? area.right : area.bottom;
        for (int i = 0; i <= dividers.length; i++) {
            float stop = i == dividers.length ? end : dividers[i] - gap / 2;
            boolean active = i >= shown.index() && i < shown.index() + plan.incoming;
            if (across) pane(canvas, start, area.top, stop, area.bottom, active);
            else pane(canvas, area.left, start, area.right, stop, active);
            if (i < dividers.length) divider(canvas, across, dividers[i], gap / 2);
            start = stop + gap;
        }
        badge(canvas, area, shown.bounds(), shown.railLabel(), across);
    }

    private void pane(Canvas canvas, float l, float t, float r, float b, boolean active) {
        float radius = 14 * density;
        // Cover obsolete gaps in an existing split. For a single main window only tint the drop zone.
        boolean wasSplit = plan.target.apps.size() > 1;
        if (active || wasSplit) {
            paint.setColor(!wasSplit ? 0x584889ff : active ? 0xff8bb8ff : 0xda29384e);
            canvas.drawRoundRect(l, t, r, b, radius, radius, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(active ? 0xff4285ff : wasSplit ? 0x99ffffff : 0x806597dd);
        canvas.drawRoundRect(l + density, t + density, r - density, b - density, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void divider(Canvas canvas, boolean across, float position, float half) {
        StageLayout.Bounds area = plan.split.bounds();
        float x = across ? position : (area.left + area.right) / 2;
        float y = across ? (area.top + area.bottom) / 2 : position;
        paint.setColor(0xe6151c2a);
        if (across) canvas.drawRect(x - half, area.top, x + half, area.bottom, paint);
        else canvas.drawRect(area.left, y - half, area.right, y + half, paint);
        float w = across ? density : 22 * density, h = across ? 22 * density : density;
        paint.setColor(WorkbenchUi.INK);
        canvas.drawRoundRect(x - w, y - h, x + w, y + h, density, density, paint);
    }

    private void badge(Canvas canvas, StageLayout.Bounds area, StageLayout.Bounds b, String label, boolean across) {
        float halfWidth = text.measureText(label) / 2 + 16 * density;
        if (2 * halfWidth > area.width()) {
            label = across ? "左右分屏" : "上下分屏";
            halfWidth = text.measureText(label) / 2 + 10 * density;
        }
        float halfHeight = 18 * density;
        if (2 * halfWidth > area.width() || 2 * halfHeight > area.height()) return;
        float x = Math.max(area.left + halfWidth, Math.min(area.right - halfWidth, (b.left + b.right) / 2));
        // Keep the cue toward the divider on vertical drops, away from the fingertip at the edge.
        float inset = Math.min(halfHeight + 16 * density, b.height() / 2);
        float y = shown.side() == RailSplitDrop.TOP ? b.bottom - inset : b.top + inset;
        y = Math.max(area.top + halfHeight, Math.min(area.bottom - halfHeight, y));
        paint.setColor(0xf2162032);
        canvas.drawRoundRect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight,
                halfHeight, halfHeight, paint);
        canvas.drawText(label, x, y + baseline, text);
    }
}
