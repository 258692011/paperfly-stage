package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;

/** Single-window handle. Split members have individual handles. */
@SuppressLint("ViewConstructor")
final class TopRailHandle extends View {
    static final int TOUCH_WIDTH_DP = 44;
    static final int TOUCH_HEIGHT_DP = 32;

    private final WindowHandleRenderer renderer = new WindowHandleRenderer();
    private boolean pressed;

    TopRailHandle(Context c, Runnable openMenu) {
        super(c);
        setFocusable(true);
        setClickable(true);
        setContentDescription(c.getString(R.string.stage_menu_description));
        setTooltipText(c.getString(R.string.stage_menu_description));
        setOnClickListener(v -> openMenu.run());
        setOnContextClickListener(v -> performClick());
        HostPointerIcons.setHand(this);
    }

    void appName(String name) {
        setContentDescription(name+" · 窗口菜单");
        setTooltipText(getContentDescription());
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
