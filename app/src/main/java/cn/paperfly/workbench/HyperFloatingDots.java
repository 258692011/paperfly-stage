package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * Minimalist HyperOS-style three floating dots centred at the very top of a ribbon window.
 * No heavy title bar or dark background plate; draws only three subtle dual-contrast dots
 * so they remain legible on both bright and dark apps without obstructing content.
 */
@SuppressLint("ViewConstructor")
final class HyperFloatingDots extends View {
    static final int TOUCH_WIDTH_DP = 52;
    static final int TOUCH_HEIGHT_DP = 24;

    interface Actions {
        void onTap(View anchor);
        boolean onLiftStart();
        void onLiftMove(float dx, float dy);
        void onLiftEnd(boolean commit);
    }

    private final Actions actions;
    private final int touchSlop;
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean focusedStyle = true;
    private float downRawX, downRawY;
    private boolean tracking, lifting;

    HyperFloatingDots(Context context, String appName, Actions actions) {
        super(context);
        this.actions = actions;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        haloPaint.setStyle(Paint.Style.FILL);
        dotPaint.setStyle(Paint.Style.FILL);
        updateColors();
        name(appName);
        setFocusable(true);
    }

    void name(String appName) {
        setContentDescription("窗口操作：" + appName);
        setTooltipText(appName + " · 轻点打开窗口菜单，左右拖动换位");
    }

    void setFocusedStyle(boolean focused) {
        if (focusedStyle == focused) return;
        focusedStyle = focused;
        updateColors();
        invalidate();
    }

    void position(float windowLeft, float windowTop, float windowWidth, float z) {
        int touchW = dp(TOUCH_WIDTH_DP);
        int touchH = dp(TOUCH_HEIGHT_DP);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        if (lp.width != touchW || lp.height != touchH) {
            lp.width = touchW;
            lp.height = touchH;
            setLayoutParams(lp);
        }
        setTranslationX(windowLeft + (windowWidth - touchW) * 0.5f);
        setTranslationY(windowTop + dp(2));
        setTranslationZ(z);
    }

    private void updateColors() {
        // Dual-contrast soft dots: light outer rim + cool neutral grey core, clearly visible
        // on both white pages (Notes/Gallery) and dark apps without any bulky pill backdrop.
        haloPaint.setColor(focusedStyle ? 0x55ffffff : 0x33ffffff);
        dotPaint.setColor(focusedStyle ? 0xc8636973 : 0x786c727d);
    }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() * 0.5f;
        float cy = dp(9.5f);
        float spacing = dp(6.5f);
        float r = dp(1.85f);
        float haloR = r + dp(0.9f);
        for (int i = -1; i <= 1; i++) {
            float x = cx + i * spacing;
            canvas.drawCircle(x, cy, haloR, haloPaint);
            canvas.drawCircle(x, cy, r, dotPaint);
        }
    }

    boolean cancelGesture() {
        if (!tracking) return false;
        tracking = false;
        if (lifting) {
            lifting = false;
            actions.onLiftEnd(false);
        }
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        cancelGesture();
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelGesture();
            tracking = true;
            downRawX = event.getRawX();
            downRawY = event.getRawY();
            return true;
        }
        if (!tracking) return true;
        if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
            cancelGesture();
            return true;
        }
        if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP) return true;

        // Moving this View changes local coordinates on every frame.
        float dx = event.getRawX() - downRawX;
        float dy = event.getRawY() - downRawY;
        if (!lifting && Math.max(Math.abs(dx), Math.abs(dy)) > touchSlop) {
            if (Math.abs(dx) <= Math.abs(dy) || !actions.onLiftStart()) {
                tracking = false;
                return true;
            }
            lifting = true;
        }
        if (lifting) actions.onLiftMove(dx, dy);
        if (action == MotionEvent.ACTION_UP && tracking) {
            tracking = false;
            if (lifting) {
                lifting = false;
                actions.onLiftEnd(true);
            } else {
                performClick();
            }
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        actions.onTap(this);
        return true;
    }

    private int dp(float value) { return WorkbenchUi.dp(getContext(), value); }
}
