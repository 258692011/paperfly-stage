package cn.paperfly.workbench.external;

import android.view.MotionEvent;
import cn.paperfly.workbench.model.MouseSpeed;

/** Mouse travel is already accelerated by Android. Apply one gain, never a second velocity curve. */
final class MousePointer {
    private static final int NONE = Integer.MIN_VALUE;
    private int device = NONE;
    private boolean hasRelative;
    private long lastEnter = -1;
    private float lastX, lastY;
    private float edgeX, edgeY, gain;
    private final CoordinateAxis horizontal = new CoordinateAxis();
    private final CoordinateAxis vertical = new CoordinateAxis();
    float x, y;

    void configure(float width, float height, int speedPercent) {
        float nextGain = MouseSpeed.gain(speedPercent);
        if (edgeX != width - 1 || edgeY != height - 1 || gain != nextGain) {
            horizontal.rebase(lastX, x);
            vertical.rebase(lastY, y);
        }
        edgeX = width - 1;
        edgeY = height - 1;
        gain = nextGain;
    }

    void reset() {
        device = NONE;
        hasRelative = false;
        horizontal.limit = vertical.limit = 0;
        lastEnter = -1;
    }

    void start(int id, float cursorX, float cursorY) {
        if (device != id) reset();
        else if (!hasRelative && (cursorX != x || cursorY != y)) {
            horizontal.rebase(lastX, cursorX);
            vertical.rebase(lastY, cursorY);
        }
        x = cursorX;
        y = cursorY;
    }

    boolean duplicateHover(int action, long time, float px, float py) {
        // ViewGroup may synthesize ENTER and then dispatch the original MOVE.
        boolean duplicate = action == MotionEvent.ACTION_HOVER_MOVE && lastEnter == time
                && px == lastX && py == lastY;
        lastEnter = action == MotionEvent.ACTION_HOVER_ENTER ? time : -1;
        return duplicate;
    }

    void sample(int id, float px, float py, float dx, float dy, int width, int height, int action) {
        if (width < 2 || height < 2 || !Float.isFinite(px) || !Float.isFinite(py)) return;
        boolean moving = action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER
                || action == MotionEvent.ACTION_MOVE;
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) dx = dy = 0;
        if (moving && (dx != 0 || dy != 0)) hasRelative = true;
        if (moving && hasRelative) {
            // Android can interpolate drag coordinates while repeating the last relative
            // axes. Count the coordinate difference once, except at a pinned phone edge.
            if (device == id && (action == MotionEvent.ACTION_MOVE || (dx == 0 && dy == 0))) {
                dx = dragDelta(lastX, px, dx, width);
                dy = dragDelta(lastY, py, dy, height);
            }
            x = clamp(x + dx * gain, edgeX);
            y = clamp(y + dy * gain, edgeY);
        } else if (id <= 0 && !hasRelative) {
            // Coordinate-only accessibility/test input has no preceding mouse travel.
            x = clamp(px / (width - 1) * edgeX, edgeX);
            y = clamp(py / (height - 1) * edgeY, edgeY);
        } else if (!hasRelative) {
            x = horizontal.sample(x, lastX, px, width - 1, edgeX, gain, moving);
            y = vertical.sample(y, lastY, py, height - 1, edgeY, gain, moving);
        }
        device = id;
        lastX = px;
        lastY = py;
    }

    private static float dragDelta(float before, float now, float relative, int size) {
        if (now == before && ((now <= 0 && relative < 0) || (now >= size - 1 && relative > 0))) return relative;
        return now - before;
    }

    // Coordinate-only mice stop reporting at the phone boundary. Use the same
    // position function in both directions, independent of event batching.
    private static final class CoordinateAxis {
        private int limit;
        private float origin, cursor;

        void rebase(float phone, float display) {
            origin = clamp(phone, limit);
            cursor = display;
        }

        float sample(float position, float before, float now, int max, float edge,
                     float gain, boolean moving) {
            if (limit != max) {
                limit = max;
                rebase(now, position);
                return position;
            }
            // Button and wheel coordinates can jitter. They neither move the
            // cursor nor replace the curve used for the return stroke.
            if (!moving || now == before) return position;
            // If acquired at a phone endpoint with the cursor mid-display, wait
            // for the first reversal to use all available room on the way back.
            if ((origin == 0 && cursor != 0 && now < before)
                    || (origin == limit && cursor != edge && now > before)) {
                rebase(before, position);
            }
            float phone = clamp(now, limit);
            float delta = phone - origin;
            if (delta == 0) return cursor;
            float room = delta > 0 ? limit - origin : origin;
            float remaining = delta > 0 ? edge - cursor : cursor;
            float distance = Math.abs(delta);
            float extra = remaining - room * gain;
            float travel = distance * gain;
            // Blend in only the missing range. Smoothstep has zero slope at both
            // ends, keeping fine control at the boundary as well as in the centre.
            float band = Math.min(room, limit * .35f);
            if (extra > 0 && room - distance < band) {
                float t = 1 - (room - distance) / band;
                travel += extra * t * t * (3 - 2 * t);
            }
            float result = distance >= room ? (delta > 0 ? edge : 0)
                    : clamp(cursor + Math.copySign(travel, delta), edge);
            // Drop excess travel after an early clamp, so reversal responds at once.
            if (extra < 0 && travel >= remaining) rebase(phone, result);
            return result;
        }
    }

    private static float clamp(float value, float edge) {
        return Math.max(0, Math.min(edge, value));
    }
}
