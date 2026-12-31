package cn.paperfly.workbench;

/** Converts vertical companion scroll into bounded, app-local finger strokes. */
final class TouchScrollGesture {
    interface Sink {
        /** Returns the display that accepted DOWN, or -1 on failure. */
        int down(float y);
        boolean move(float y);
        void up(float y);
        void cancel(float y);
    }

    private final Sink sink;
    private float min, max, anchor, pixelsPerTick, slop, y;
    private boolean pressed, interrupted, wheelSeen, singleStroke;
    // Ending a stroke releases its finger, but does not undo the focus change from DOWN.
    private int touchedDisplay = -1;

    TouchScrollGesture(Sink sink) { this.sink = sink; }

    // Latch the route before synchronous dispatch. A callback may end the gesture,
    // in which case no returning stack frame should re-latch the old wheel stream.
    boolean beginWheel(float horizontal, float vertical) {
        if (wheelSeen) return false;
        wheelSeen = true;
        return Math.abs(vertical) > Math.abs(horizontal);
    }

    boolean start(float cursorY, int top, int bottom, int densityDpi) {
        return start(cursorY, top, bottom, densityDpi, true);
    }

    boolean start(float cursorY, int top, int bottom, int densityDpi, boolean singleStroke) {
        if (interrupted || pressed || !(cursorY >= top && cursorY < bottom) || densityDpi <= 0) return false;
        float dp = densityDpi / 160f;
        // Start beyond Android's usual 8 dp touch slop, including for a slow first tick.
        slop = 10f * dp;
        pixelsPerTick = 48f * dp;
        min = top + 1f;
        max = bottom - 2f;
        if (max - min < 4f * slop) return false;
        anchor = clamp(cursorY);
        this.singleStroke = singleStroke;
        return true;
    }

    boolean singleStroke() { return singleStroke; }

    boolean advance(float ticks) {
        if (interrupted || !Float.isFinite(ticks)) return false;
        if (ticks == 0f) return true;
        float delta = pixelsPerTick * ticks;
        if (!singleStroke && pressed && (y + delta < min || y + delta > max)) cancel();
        if (!pressed) {
            // Reserve room in the requested direction, even with the cursor against an edge.
            float room = Math.max(2f * slop, (max - min) * .45f);
            y = delta < 0 ? Math.max(anchor, min + room) : Math.min(anchor, max - room);
            int display = sink.down(y);
            if (display <= 0) return false;
            touchedDisplay = display;
            pressed = true;
            // ScrollView and ViewPager can consume the first MOVE when intercepting a child.
            // Cross slop separately so a short swipe still carries its full travel and velocity.
            y = clamp(y + Math.copySign(slop, delta));
            if (!sink.move(y)) {
                cancel();
                return false;
            }
        }
        float next = clamp(y + delta);
        if (singleStroke && next == y) return true;
        y = next;
        if (sink.move(y)) return true;
        cancel();
        return false;
    }

    boolean interrupted() { return interrupted; }

    void interrupt() {
        cancel();
        interrupted = true;
    }

    /** Only the physical gesture's end consumes the focus record. */
    int end(boolean cancel) {
        return end(cancel, true);
    }

    int end(boolean cancel, boolean targetValid) {
        if (cancel || interrupted || !singleStroke || !targetValid) cancel();
        else finish();
        interrupted = wheelSeen = singleStroke = false;
        int display = touchedDisplay;
        touchedDisplay = -1;
        return display;
    }

    int end() { return end(true); }

    void finish() {
        if (!pressed) return;
        pressed = false;
        // Let the app's own VelocityTracker and ViewPager/OverScroller settle the swipe
        // once per gesture instead of feeding synthetic wheel inertia after lift.
        sink.up(y);
    }

    void cancel() {
        if (!pressed) return;
        pressed = false;
        sink.cancel(y);
    }

    private float clamp(float value) {
        return Math.max(min, Math.min(max, value));
    }
}
