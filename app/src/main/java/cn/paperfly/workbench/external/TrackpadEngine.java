package cn.paperfly.workbench.external;

/**
 * Pure Java touchpad state machine with velocity-based cursor acceleration, tap-to-click,
 * tap-and-drag, two-finger right-click/scroll, and three-finger workbench shortcuts.
 */
public final class TrackpadEngine {
    public interface Listener {
        void onCursorMoved(float x, float y, boolean dragging);
        void onPrimaryClick(float x, float y);
        void onPrimaryDragStart(float x, float y);
        void onPrimaryDragMove(float x, float y);
        void onPrimaryDragEnd(float x, float y, boolean cancel);
        void onSecondaryClick(float x, float y);
        void onScroll(float x, float y, float hScroll, float vScroll);
        void onThreeFingerSwipe(SwipeDirection direction);
    }

    public enum SwipeDirection {
        LEFT, RIGHT, UP, DOWN
    }

    private static final long TAP_TIMEOUT_MS = 230L;
    private static final long DOUBLE_TAP_WINDOW_MS = 260L;
    private static final float BASE_GAIN = 1.35f;
    private static final float SCROLL_UNIT_PX = 28f;

    private final float touchSlopPx;
    private final float threeFingerSwipeThresholdPx;
    private final Listener listener;

    private float displayWidth = 1920f;
    private float displayHeight = 1080f;
    private float cursorX = 960f;
    private float cursorY = 540f;
    private float sensitivity = 1.15f;
    private boolean naturalScroll = true;
    private boolean dragLocked;

    private boolean active;
    private int maxPointers;
    private int activePointers;
    private long downTimeMs;
    private long lastMoveTimeMs;
    private float startCentroidX, startCentroidY;
    private float lastCentroidX, lastCentroidY;
    private float totalTravelPx;
    private boolean movedBeyondSlop;
    private boolean tapDragActive;
    private boolean threeFingerTriggered;
    private long lastSingleTapUpMs = -1L;
    private float scrollCarryX, scrollCarryY;

    public TrackpadEngine(float touchSlopPx, float density, Listener listener) {
        this.touchSlopPx = Math.max(6f, touchSlopPx);
        this.threeFingerSwipeThresholdPx = Math.max(48f, 64f * Math.max(1f, density));
        this.listener = listener;
    }

    public void setDisplaySize(float width, float height) {
        if (width <= 0f || height <= 0f) return;
        float normX = displayWidth > 0f ? cursorX / displayWidth : 0.5f;
        float normY = displayHeight > 0f ? cursorY / displayHeight : 0.5f;
        displayWidth = width;
        displayHeight = height;
        cursorX = clamp(normX * width, 0f, Math.max(0f, width - 1f));
        cursorY = clamp(normY * height, 0f, Math.max(0f, height - 1f));
        if (listener != null) listener.onCursorMoved(cursorX, cursorY, isDragging());
    }

    public void setSensitivity(float value) {
        sensitivity = clamp(value, 0.5f, 2.2f);
    }

    public float sensitivity() {
        return sensitivity;
    }

    public void setNaturalScroll(boolean natural) {
        naturalScroll = natural;
    }

    public boolean naturalScroll() {
        return naturalScroll;
    }

    public float cursorX() {
        return cursorX;
    }

    public float cursorY() {
        return cursorY;
    }

    public boolean isDragging() {
        return dragLocked || tapDragActive;
    }

    public boolean isDragLocked() {
        return dragLocked;
    }

    public void setDragLocked(boolean locked) {
        if (dragLocked == locked) return;
        dragLocked = locked;
        if (listener == null) return;
        if (locked) {
            listener.onPrimaryDragStart(cursorX, cursorY);
        } else {
            listener.onPrimaryDragEnd(cursorX, cursorY, false);
        }
        listener.onCursorMoved(cursorX, cursorY, isDragging());
    }

    public void triggerPrimaryClick() {
        if (dragLocked) {
            setDragLocked(false);
            return;
        }
        if (listener != null) listener.onPrimaryClick(cursorX, cursorY);
    }

    public void triggerSecondaryClick() {
        if (listener != null) listener.onSecondaryClick(cursorX, cursorY);
    }

    public void onDown(float centroidX, float centroidY, int pointerCount, long timeMs) {
        active = true;
        maxPointers = Math.max(1, pointerCount);
        activePointers = maxPointers;
        downTimeMs = timeMs;
        lastMoveTimeMs = timeMs;
        startCentroidX = lastCentroidX = centroidX;
        startCentroidY = lastCentroidY = centroidY;
        totalTravelPx = 0f;
        movedBeyondSlop = false;
        threeFingerTriggered = false;
        scrollCarryX = 0f;
        scrollCarryY = 0f;

        if (!dragLocked && maxPointers == 1 && lastSingleTapUpMs >= 0L
                && timeMs - lastSingleTapUpMs <= DOUBLE_TAP_WINDOW_MS) {
            tapDragActive = true;
            if (listener != null) {
                listener.onPrimaryDragStart(cursorX, cursorY);
                listener.onCursorMoved(cursorX, cursorY, true);
            }
        }
    }

    public void onPointerCountChanged(float centroidX, float centroidY, int pointerCount, long timeMs) {
        if (!active) return;
        if (pointerCount > maxPointers) {
            maxPointers = pointerCount;
            if (tapDragActive) {
                tapDragActive = false;
                if (listener != null) listener.onPrimaryDragEnd(cursorX, cursorY, true);
            }
        }
        activePointers = pointerCount;
        lastCentroidX = centroidX;
        lastCentroidY = centroidY;
        lastMoveTimeMs = timeMs;
        if (pointerCount >= 3 && !threeFingerTriggered) {
            startCentroidX = centroidX;
            startCentroidY = centroidY;
        }
    }

    public void onMove(float centroidX, float centroidY, int pointerCount, long timeMs) {
        if (!active) return;
        if (pointerCount > maxPointers) maxPointers = pointerCount;
        activePointers = pointerCount;
        float dx = centroidX - lastCentroidX;
        float dy = centroidY - lastCentroidY;
        long dt = Math.max(4L, timeMs - lastMoveTimeMs);
        lastCentroidX = centroidX;
        lastCentroidY = centroidY;
        lastMoveTimeMs = timeMs;

        float stepDist = (float) Math.hypot(dx, dy);
        totalTravelPx += stepDist;
        if (totalTravelPx > touchSlopPx) movedBeyondSlop = true;

        if (maxPointers >= 3 || pointerCount >= 3) {
            if (!threeFingerTriggered && pointerCount >= 3) {
                float totalDx = centroidX - startCentroidX;
                float totalDy = centroidY - startCentroidY;
                if (Math.hypot(totalDx, totalDy) >= threeFingerSwipeThresholdPx) {
                    threeFingerTriggered = true;
                    SwipeDirection direction;
                    if (Math.abs(totalDx) >= Math.abs(totalDy)) {
                        direction = totalDx > 0f ? SwipeDirection.RIGHT : SwipeDirection.LEFT;
                    } else {
                        direction = totalDy > 0f ? SwipeDirection.DOWN : SwipeDirection.UP;
                    }
                    if (listener != null) listener.onThreeFingerSwipe(direction);
                }
            }
            return;
        }

        if (pointerCount == 2) {
            if (!movedBeyondSlop) return;
            float sign = naturalScroll ? 1f : -1f;
            scrollCarryX += (dx * sign) / SCROLL_UNIT_PX;
            scrollCarryY += (dy * sign) / SCROLL_UNIT_PX;
            if (Math.abs(scrollCarryX) >= 0.15f || Math.abs(scrollCarryY) >= 0.15f) {
                float emitX = scrollCarryX;
                float emitY = scrollCarryY;
                scrollCarryX = 0f;
                scrollCarryY = 0f;
                if (listener != null) listener.onScroll(cursorX, cursorY, emitX, emitY);
            }
            return;
        }

        if (pointerCount == 1 && maxPointers == 1) {
            float speedPxPerMs = stepDist / dt;
            float accel = accelerationForSpeed(speedPxPerMs);
            float scale = BASE_GAIN * sensitivity * accel;
            float nextX = clamp(cursorX + dx * scale, 0f, Math.max(0f, displayWidth - 1f));
            float nextY = clamp(cursorY + dy * scale, 0f, Math.max(0f, displayHeight - 1f));
            if (nextX != cursorX || nextY != cursorY) {
                cursorX = nextX;
                cursorY = nextY;
                if (listener != null) {
                    if (isDragging()) listener.onPrimaryDragMove(cursorX, cursorY);
                    listener.onCursorMoved(cursorX, cursorY, isDragging());
                }
            }
        }
    }

    public void onUp(long timeMs) {
        if (!active) return;
        boolean quickTap = !movedBeyondSlop && (timeMs - downTimeMs <= TAP_TIMEOUT_MS);
        int gesturePointers = maxPointers;
        boolean wasTapDrag = tapDragActive;
        resetGesture();

        if (wasTapDrag) {
            if (listener != null) {
                listener.onPrimaryDragEnd(cursorX, cursorY, false);
                listener.onCursorMoved(cursorX, cursorY, dragLocked);
            }
            return;
        }
        if (quickTap) {
            if (gesturePointers == 1) {
                lastSingleTapUpMs = timeMs;
                triggerPrimaryClick();
            } else if (gesturePointers == 2) {
                triggerSecondaryClick();
            }
        }
    }

    public void onCancel() {
        if (!active) return;
        boolean wasTapDrag = tapDragActive;
        resetGesture();
        if (wasTapDrag && listener != null) {
            listener.onPrimaryDragEnd(cursorX, cursorY, true);
            listener.onCursorMoved(cursorX, cursorY, dragLocked);
        }
    }

    /** Velocity curve: slow moves stay precise; fast flicks cross large monitors smoothly. */
    static float accelerationForSpeed(float speedPxPerMs) {
        if (speedPxPerMs <= 0.25f) return 0.72f;
        if (speedPxPerMs <= 0.9f) return 0.72f + (speedPxPerMs - 0.25f) * 0.95f;
        return Math.min(2.85f, 1.34f + (speedPxPerMs - 0.9f) * 0.85f);
    }

    private void resetGesture() {
        active = false;
        maxPointers = 0;
        activePointers = 0;
        totalTravelPx = 0f;
        movedBeyondSlop = false;
        tapDragActive = false;
        threeFingerTriggered = false;
        scrollCarryX = 0f;
        scrollCarryY = 0f;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
