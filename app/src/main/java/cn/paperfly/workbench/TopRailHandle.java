package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;

/**
 * Refined minimalist bare three-dot menu handle at the top-center of the main app area
 * when Stage uses a horizontal (top or bottom) rail. Shares {@link WindowHandleRenderer}
 * so its dual-contrast visual matches tiled, ribbon, canvas, and spatial window handles.
 */
@SuppressLint("ViewConstructor")
final class TopRailHandle extends View {
    static final int TOUCH_WIDTH_DP = 68;
    static final int TOUCH_HEIGHT_DP = 28;

    private final WindowHandleRenderer renderer = new WindowHandleRenderer();
    private boolean pressed;

    TopRailHandle(Context c, Runnable openMenu) {
        super(c);
        setFocusable(true);
        setClickable(true);
        setContentDescription(c.getString(R.string.stage_menu_description));
        setTooltipText(c.getString(R.string.stage_menu_description));
        setOnClickListener(v -> openMenu.run());
    }

    void appName(String name) {
        setContentDescription(getContext().getString(R.string.stage_menu_current_app, name));
        setTooltipText(getContext().getString(R.string.stage_menu_tooltip, name));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!pressed) { pressed = true; invalidate(); }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (pressed) { pressed = false; invalidate(); }
        }
        return super.onTouchEvent(event);
    }

    @Override protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        renderer.draw(canvas, getWidth() * 0.5f, getHeight() * 0.5f, density, true, pressed, false);
    }
}
