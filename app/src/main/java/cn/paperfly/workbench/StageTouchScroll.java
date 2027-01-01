package cn.paperfly.workbench;

import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import cn.paperfly.workbench.data.TouchScrollPreferences;
import cn.paperfly.workbench.external.ExternalStagePresentation;

/** Only a companion scroll can acquire a stroke. The first wheel uses normal scene hit testing. */
final class StageTouchScroll implements TouchScrollGesture.Sink {
    interface Target {
        long scrollGeneration(Rect bounds);
        boolean sendScrollTouch(int display, MotionEvent event);
    }

    private static final long INITIAL_BACKDATE_MS = 16L;
    private static final long SLOP_STEP_MS = 8L;

    private final TouchScrollGesture stroke = new TouchScrollGesture(this);
    private final TouchScrollPreferences preferences;
    private final Handler main;
    private final Runnable releasePress = this::checkIdleRelease;
    private final Rect bounds = new Rect();
    private final MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
    private final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
    private boolean acquiring, slopPending, suppressPadMomentum;
    private Target target;
    private long generation, downTime, lastEventTime, lastMoveAt, idleTimeoutMs;

    StageTouchScroll(Handler main, TouchScrollPreferences preferences) {
        this.main = main;
        this.preferences = preferences;
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        coords[0].size = 1f;
    }

    void dispatch(ExternalStagePresentation presentation, float x, float y, float h, float v) {
        if (stroke.interrupted()) return; // Never retarget the remainder of a gesture.
        if (target != null) {
            if (target.scrollGeneration(null) != generation || !stroke.advance(v)) {
                interrupt();
            } else if (stroke.singleStroke()) {
                // Keep idle guard aligned with active finger input even while clamped at an edge.
                lastMoveAt = SystemClock.uptimeMillis();
            }
            return;
        }
        // A horizontal gesture, a host control or an app using wheel input stays on that path.
        acquiring = stroke.beginWheel(h, v);
        try {
            presentation.dispatchSyntheticScroll(x, y, h, v);
        } finally {
            acquiring = false;
        }
    }

    boolean acquire(Target app, String pkg, int dpi, MotionEvent event) {
        if (!acquiring) return false;
        TouchScrollPreferences.Mode mode = preferences.mode(pkg);
        if (mode == TouchScrollPreferences.Mode.WHEEL) return false;
        boolean singleStroke = mode == TouchScrollPreferences.Mode.TOUCH_SWIPE;
        generation = app.scrollGeneration(bounds);
        if (generation < 0 || !bounds.contains((int) event.getX(), (int) event.getY())
                || !stroke.start(event.getY(), bounds.top, bounds.bottom, dpi, singleStroke)) return false;
        acquiring = false;
        target = app;
        suppressPadMomentum = singleStroke;
        coords[0].x = event.getX();
        if (!stroke.advance(event.getAxisValue(MotionEvent.AXIS_VSCROLL))) interrupt();
        return true;
    }

    /** True while a single-stroke swipe owns the gesture and relies on the app's native fling. */
    boolean handlesNativeMomentum() {
        return suppressPadMomentum;
    }

    void interrupt(Target app) {
        if (app == target) interrupt();
    }

    void interrupt() {
        if (target == null) return;
        main.removeCallbacks(releasePress);
        stroke.interrupt();
        target = null;
    }

    int end(boolean cancel) {
        main.removeCallbacks(releasePress);
        boolean targetValid = target == null || target.scrollGeneration(null) == generation;
        int display = stroke.end(cancel, targetValid);
        target = null;
        acquiring = false;
        slopPending = false;
        suppressPadMomentum = false;
        return display;
    }

    int end() {
        return end(true);
    }

    @Override public int down(float y) {
        long now = SystemClock.uptimeMillis();
        // Space DOWN -> slop MOVE -> first delta MOVE so even a one-sample flick gives
        // VelocityTracker finite, strictly non-decreasing timestamps.
        downTime = stroke.singleStroke() ? Math.max(0L, now - INITIAL_BACKDATE_MS) : now;
        lastEventTime = downTime;
        lastMoveAt = now;
        idleTimeoutMs = Math.max(1L, ViewConfiguration.getLongPressTimeout() * 3L / 4L);
        slopPending = stroke.singleStroke();
        if (!send(MotionEvent.ACTION_DOWN, y, downTime)) return -1;
        main.removeCallbacks(releasePress);
        main.postDelayed(releasePress, idleTimeoutMs);
        return (int) (generation >>> 32);
    }

    @Override public boolean move(float y) {
        long now = SystemClock.uptimeMillis();
        long eventTime;
        if (slopPending) {
            slopPending = false;
            eventTime = Math.min(now, downTime + SLOP_STEP_MS);
        } else {
            eventTime = Math.max(lastEventTime, now);
        }
        lastEventTime = eventTime;
        lastMoveAt = now;
        return send(MotionEvent.ACTION_MOVE, y, eventTime);
    }

    @Override public void up(float y) {
        main.removeCallbacks(releasePress);
        long eventTime = Math.max(lastEventTime, SystemClock.uptimeMillis());
        lastEventTime = eventTime;
        send(MotionEvent.ACTION_UP, y, eventTime);
    }

    @Override public void cancel(float y) {
        main.removeCallbacks(releasePress);
        long eventTime = Math.max(lastEventTime, SystemClock.uptimeMillis());
        lastEventTime = eventTime;
        send(MotionEvent.ACTION_CANCEL, y, eventTime);
    }

    private void checkIdleRelease() {
        if (target == null) return;
        if (!stroke.singleStroke()) {
            // Cover-safe cancel mode keeps a fixed deadline from DOWN so a large non-scrolling
            // clickable view can never fire long-press, while allowing a later drag to restart.
            stroke.cancel();
            return;
        }
        long elapsed = SystemClock.uptimeMillis() - lastMoveAt;
        if (elapsed < idleTimeoutMs) {
            main.postDelayed(releasePress, idleTimeoutMs - elapsed);
            return;
        }
        // Single-stroke swipe locks out any second DOWN for the rest of this physical gesture.
        interrupt();
    }

    private boolean send(int action, float y, long eventTime) {
        coords[0].y = y;
        coords[0].pressure = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ? 0f : 1f;
        MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, 1,
                props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            return target.sendScrollTouch((int) (generation >>> 32), event);
        } finally {
            event.recycle();
        }
    }
}
