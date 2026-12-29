package cn.paperfly.workbench;

import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** Arbitrates local ribbon drags and four/five-finger shortcuts before app dispatch. */
final class StageTouchGestures {
    private final MultitouchGesture gesture;
    private final BooleanSupplier blocked, panAllowed;
    private final Runnable cancelTouches;
    private final IntConsumer command;
    private final HyperRibbonModeController ribbon;
    private final HyperRibbonPanGesture pan;
    private final float[] startX = new float[32]; // Android pointer IDs, independent of index order.
    private float startY;
    private VelocityTracker velocity;
    private long lastMotionTime;

    StageTouchGestures(float density, int touchSlop, HyperRibbonModeController ribbon,
            BooleanSupplier panAllowed, BooleanSupplier blocked, Runnable cancelTouches, IntConsumer command) {
        gesture = new MultitouchGesture(64 * density);
        pan = new HyperRibbonPanGesture(touchSlop);
        this.ribbon = ribbon;
        this.panAllowed = panAllowed;
        this.blocked = blocked;
        this.cancelTouches = cancelTouches;
        this.command = command;
    }

    boolean dispatch(MotionEvent event, Predicate<MotionEvent> downstream) {
        int action = event.getActionMasked(), count = event.getPointerCount();
        boolean check = gesture.needsCheck(action);
        boolean bypass = check && StylusInputPolicy.shouldBypassMultitouchGesture(
                hasStylusOrPalm(event, count), blocked.getAsBoolean());
        if (pan.tracking() || action == MotionEvent.ACTION_POINTER_DOWN && count == 3 && check) {
            if (dispatchPan(event, downstream, check && !bypass)) return true;
        }
        MultitouchGesture.Route route = gesture.route(action, count, bypass);
        if (route == MultitouchGesture.Route.PASS) return downstream.test(event);
        if (route == MultitouchGesture.Route.CONSUME) return true;
        if (route == MultitouchGesture.Route.CLAIM) {
            cancelChild(event, downstream);
            cancelTouches.run();
        }
        float[] center = center(event);
        if (route == MultitouchGesture.Route.FINISH) {
            int intent = gesture.finish(center[0], center[1], center[2]);
            if (intent != MultitouchGesture.NONE) command.accept(intent);
        } else {
            gesture.begin(center[0], center[1], center[2]);
        }
        return true;
    }

    private boolean dispatchPan(MotionEvent event, Predicate<MotionEvent> downstream, boolean allowed) {
        int action = event.getActionMasked(), count = event.getPointerCount();
        if (action == MotionEvent.ACTION_DOWN) {
            if (pan.dragging()) ribbon.onScrollEnd(0f, 0L);
            interruptRibbonPan();
        }
        boolean enabled = allowed && count == 3 && event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER
                && event.getToolType(1) == MotionEvent.TOOL_TYPE_FINGER
                && event.getToolType(2) == MotionEvent.TOOL_TYPE_FINGER
                && panAllowed.getAsBoolean() && ribbon.canPanHorizontally(pan.dragging());
        float dx0 = 0f, dx1 = 0f, dx2 = 0f, dy = 0f;
        if (enabled && action == MotionEvent.ACTION_POINTER_DOWN) {
            for (int i = 0; i < 3; i++) startX[event.getPointerId(i)] = event.getX(i);
            startY = meanY(event);
        } else if (enabled && action == MotionEvent.ACTION_MOVE) {
            dx0 = event.getX(0) - startX[event.getPointerId(0)];
            dx1 = event.getX(1) - startX[event.getPointerId(1)];
            dx2 = event.getX(2) - startX[event.getPointerId(2)];
            if (pan.pending()) dy = meanY(event) - startY;
        }
        HyperRibbonPanGesture.Route route = pan.route(action, count, enabled, dx0, dx1, dx2, dy);
        if (pan.pending() || pan.dragging()) {
            if (velocity == null) velocity = VelocityTracker.obtain();
            velocity.addMovement(event);
            lastMotionTime = event.getEventTime();
        }
        if (route == HyperRibbonPanGesture.Route.CLAIM) {
            cancelChild(event, downstream);
            ribbon.onScrollStart(); // beginInteraction also cancels any other touched panes.
        }
        if (pan.dragging()) {
            if (pan.scrollBy() != 0f) ribbon.onScrollBy(pan.scrollBy());
        } else if (!pan.pending()) {
            float speed = 0f;
            if (route == HyperRibbonPanGesture.Route.RELEASE && velocity != null
                    && (android.os.Build.VERSION.SDK_INT < 33 || (event.getFlags() & MotionEvent.FLAG_CANCELED) == 0)) {
                velocity.computeCurrentVelocity(1000, 12000f);
                for (int i = 0; i < 3; i++) speed += velocity.getXVelocity(event.getPointerId(i)) / 3f;
                speed = HyperRibbonPanGesture.releaseVelocity(speed, ribbon.layout(false).viewportWidth,
                        event.getEventTime() - lastMotionTime);
            }
            recycleVelocity();
            if (route == HyperRibbonPanGesture.Route.RELEASE || route == HyperRibbonPanGesture.Route.CANCEL) {
                ribbon.onScrollEnd(speed, event.getEventTime());
            }
        }
        return route != HyperRibbonPanGesture.Route.PASS;
    }

    void interruptRibbonPan() {
        pan.interrupt();
        recycleVelocity();
    }

    private void recycleVelocity() {
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    private static float meanY(MotionEvent event) {
        return (event.getY(0) + event.getY(1) + event.getY(2)) / 3f;
    }

    private static void cancelChild(MotionEvent event, Predicate<MotionEvent> downstream) {
        MotionEvent cancel = MotionEvent.obtainNoHistory(event);
        try {
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            downstream.test(cancel);
        } finally {
            cancel.recycle();
        }
    }

    private static boolean hasStylusOrPalm(MotionEvent event, int count) {
        int source = event.getSource();
        for (int i = 0; i < count; i++) {
            if (StylusInputPolicy.isStylusOrPalmPointer(event.getToolType(i), source)) return true;
        }
        return false;
    }

    private static float[] center(MotionEvent event) {
        float x = 0f, y = 0f;
        int n = event.getPointerCount();
        for (int i = 0; i < n; i++) { x += event.getX(i); y += event.getY(i); }
        x /= n;
        y /= n;
        float radius = 0f;
        for (int i = 0; i < n; i++) radius += Math.hypot(event.getX(i) - x, event.getY(i) - y);
        return new float[]{x, y, radius / n};
    }
}
