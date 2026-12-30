package cn.paperfly.workbench;

import android.view.MotionEvent;
import java.util.function.*;

/** Claims a local four/five-finger stream and cancels the original app before switching. */
final class StageTouchGestures {
    interface TouchEventView {
        int actionMasked();
        int pointerCount();
        long eventTime();
        int flags();
        int source();
        int pointerId(int index);
        int findPointerIndex(int pointerId);
        float x(int index);
        float y(int index);
        int toolType(int index);
    }

    interface DownstreamSink {
        boolean forward();
        void cancel();
    }

    private final MultitouchGesture gesture;
    private final BooleanSupplier blocked;
    private final BooleanSupplier globalEnabled;
    private final BooleanSupplier tapBackEnabled;
    private final Runnable cancelTouches;
    private final IntConsumer command;
    private final float[] centerScratch = new float[3];
    private final MotionEventAdapter eventAdapter = new MotionEventAdapter();
    private final MotionDownstreamSink motionSink = new MotionDownstreamSink();

    StageTouchGestures(float density, BooleanSupplier blocked, Runnable cancelTouches, IntConsumer command) {
        this(density, blocked, () -> true, () -> false, cancelTouches, command);
    }

    StageTouchGestures(float density, BooleanSupplier blocked, BooleanSupplier globalEnabled,
                       BooleanSupplier tapBackEnabled, Runnable cancelTouches, IntConsumer command) {
        gesture = new MultitouchGesture(64 * density, 20 * density);
        this.blocked = blocked;
        this.globalEnabled = globalEnabled;
        this.tapBackEnabled = tapBackEnabled;
        this.cancelTouches = cancelTouches;
        this.command = command;
    }

    boolean dispatch(MotionEvent event, Predicate<MotionEvent> downstream) {
        eventAdapter.event = event;
        motionSink.event = event;
        motionSink.downstream = downstream;
        try {
            return dispatchEvent(eventAdapter, motionSink);
        } finally {
            eventAdapter.event = null;
            motionSink.event = null;
            motionSink.downstream = null;
        }
    }

    boolean dispatchEvent(TouchEventView event, DownstreamSink sink) {
        int action = event.actionMasked(), count = event.pointerCount();
        long eventTime = event.eventTime();
        boolean globalActive = globalEnabled.getAsBoolean();
        boolean tapActive = tapBackEnabled.getAsBoolean();
        boolean pointerCanceled = action == StylusInputPolicy.ACTION_POINTER_UP
                && (event.flags() & MultitouchGesture.FLAG_CANCELED) != 0;
        boolean bypass = gesture.needsCheck(action) && (pointerCanceled
                || StylusInputPolicy.shouldBypassMultitouchGesture(
                hasStylusOrPalm(event, count),
                blocked.getAsBoolean() || (!globalActive && !tapActive)));
        if (!bypass && !gesture.isOwned() && tapActive && gesture.trackingPreClaim()) {
            if (action == StylusInputPolicy.ACTION_POINTER_DOWN) {
                validateTrackedPointers(event);
                if (count > 4) {
                    gesture.invalidatePreClaimTap();
                } else {
                    for (int i = 0; i < count; i++) {
                        gesture.recordPreClaimPointer(event.pointerId(i), event.x(i), event.y(i));
                    }
                }
            } else if (action == StylusInputPolicy.ACTION_MOVE) {
                validateTrackedPointers(event);
            } else if (action == StylusInputPolicy.ACTION_POINTER_UP) {
                gesture.invalidatePreClaimTap();
            }
        }
        if (!bypass && !gesture.isOwned() && action == StylusInputPolicy.ACTION_POINTER_DOWN && count >= 4
                && !globalActive && (!tapActive || !gesture.canStartTap(count, eventTime))) {
            bypass = true;
        }
        MultitouchGesture.Route route = gesture.route(action, count, bypass);
        if (route == MultitouchGesture.Route.PASS) {
            if (!bypass && tapActive && action == StylusInputPolicy.ACTION_DOWN && count == 1) {
                gesture.onFirstDown(eventTime, event.pointerId(0), event.x(0), event.y(0));
            }
            return sink.forward();
        }
        if (route == MultitouchGesture.Route.CONSUME) {
            if (action == StylusInputPolicy.ACTION_MOVE && gesture.trackingTap()) {
                validateTrackedPointers(event);
            }
            return true;
        }
        if (route == MultitouchGesture.Route.CLAIM) {
            sink.cancel();
            cancelTouches.run();
        }
        computeCenter(event, centerScratch);
        if (route == MultitouchGesture.Route.FINISH) {
            if (gesture.isTapEligible()) {
                validateTrackedPointers(event);
            }
            int intent = gesture.finish(centerScratch[0], centerScratch[1], centerScratch[2],
                    eventTime, globalActive, tapActive);
            if (intent != MultitouchGesture.NONE) command.accept(intent);
        } else {
            boolean allowTapOnBegin = route == MultitouchGesture.Route.CLAIM && tapActive;
            gesture.begin(centerScratch[0], centerScratch[1], centerScratch[2], count, eventTime, allowTapOnBegin);
        }
        return true;
    }

    private void validateTrackedPointers(TouchEventView event) {
        int tracked = gesture.tapPointerCount();
        for (int i = 0; i < tracked; i++) {
            int idx = event.findPointerIndex(gesture.tapPointerId(i));
            if (idx >= 0) gesture.checkTrackedPointer(i, true, event.x(idx), event.y(idx));
            else gesture.checkTrackedPointer(i, false, 0f, 0f);
        }
    }

    private static boolean hasStylusOrPalm(TouchEventView event, int count) {
        int source = event.source();
        for (int i = 0; i < count; i++) {
            if (StylusInputPolicy.isStylusOrPalmPointer(event.toolType(i), source)) return true;
        }
        return false;
    }

    private static void computeCenter(TouchEventView event, float[] out) {
        float x = 0, y = 0;
        int n = event.pointerCount();
        for (int i = 0; i < n; i++) {
            x += event.x(i);
            y += event.y(i);
        }
        if (n <= 0) {
            out[0] = out[1] = out[2] = 0f;
            return;
        }
        x /= n;
        y /= n;
        float radius = 0;
        for (int i = 0; i < n; i++) radius += (float) Math.hypot(event.x(i) - x, event.y(i) - y);
        out[0] = x;
        out[1] = y;
        out[2] = radius / n;
    }

    private static final class MotionEventAdapter implements TouchEventView {
        MotionEvent event;
        @Override public int actionMasked() { return event.getActionMasked(); }
        @Override public int pointerCount() { return event.getPointerCount(); }
        @Override public long eventTime() { return event.getEventTime(); }
        @Override public int flags() { return event.getFlags(); }
        @Override public int source() { return event.getSource(); }
        @Override public int pointerId(int index) { return event.getPointerId(index); }
        @Override public int findPointerIndex(int pointerId) { return event.findPointerIndex(pointerId); }
        @Override public float x(int index) { return event.getX(index); }
        @Override public float y(int index) { return event.getY(index); }
        @Override public int toolType(int index) { return event.getToolType(index); }
    }

    private static final class MotionDownstreamSink implements DownstreamSink {
        MotionEvent event;
        Predicate<MotionEvent> downstream;
        @Override public boolean forward() { return downstream.test(event); }
        @Override public void cancel() {
            MotionEvent cancel = MotionEvent.obtain(event);
            try {
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                downstream.test(cancel);
            } finally {
                cancel.recycle();
            }
        }
    }
}
