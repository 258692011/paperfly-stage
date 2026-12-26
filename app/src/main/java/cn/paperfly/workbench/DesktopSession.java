package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Session-only PC desktop. The stacking order is independent of card and taskbar order. */
final class DesktopSession {
    static final int TITLE_DP = 36;
    static final int CORNER_DP = 12;
    static final int TASKBAR_DP = 48;
    static final int EDGE_NONE = 0;
    static final int EDGE_LEFT = 1;
    static final int EDGE_RIGHT = 1 << 1;
    static final int EDGE_BOTTOM = 1 << 2;
    static final int EDGE_TOP = 1 << 3;
    enum Snap { NONE, LEFT, RIGHT, FULL }

    /** Offset the round-rect outline top above y=0 so app top corners stay flush against the title bar. */
    static int bottomOnlyOutlineTop(float radius) {
        return radius > 0f ? -(int) Math.ceil(radius) : 0;
    }

    static final class Window {
        final String id;
        // Content bounds in scene pixels, shared by the app, its frame and input.
        float left, top, width, height;
        int z;
        boolean minimized;
        private float x, y, w, h; // normal outer bounds as fractions of the work area
        private Snap snap = Snap.NONE, beforeMax = Snap.NONE;

        Window(String id) { this.id = id; }
        boolean maximized() { return snap == Snap.FULL; }
        StageLayout.Bounds content() {
            return new StageLayout.Bounds(left, top, left + width, top + height);
        }
    }

    private final Map<String, Window> windows = new LinkedHashMap<>();
    private final ArrayList<Window> stack = new ArrayList<>();
    private final ArrayList<String> desktopHidden = new ArrayList<>();
    private float dp = 1, margin, areaW = 1, areaH = 2, workH = 2, title = 1;
    private int sceneW, sceneH;
    private boolean taskbarHidden;
    private Window held;
    private float downX, downY, initialX, initialY, initialW, initialH;
    private boolean unsnapping;
    private int resizeEdges;
    private Snap preview = Snap.NONE;

    Window get(String id) { return windows.get(id); }
    boolean fillsWorkArea(Window window) {
        return window != null && (window.snap == Snap.FULL || (window.snap != Snap.NONE && !halvesFit()));
    }
    boolean visible(String id) {
        Window window = get(id);
        return window != null && !window.minimized;
    }
    boolean hasMinimizedWindows() {
        for (Window window : stack) if (window.minimized) return true;
        return false;
    }
    int size() { return stack.size(); }
    float titleHeight() { return title; }
    boolean moving() { return held != null; }
    boolean resizing(String id) { return held != null && held.id.equals(id) && (resizeEdges != EDGE_NONE || unsnapping); }
    boolean unsnapping(String id) { return held != null && held.id.equals(id) && unsnapping; }
    Snap preview() { return preview; }
    Window front() {
        for (int i = stack.size() - 1; i >= 0; i--) {
            Window window = stack.get(i);
            if (!window.minimized) return window;
        }
        return null;
    }

    void viewport(int width, int height, float density) {
        viewport(width, height, density, false);
    }

    void viewport(int width, int height, float density, boolean hideTaskbar) {
        if (width <= 0 || height <= 0 || density <= 0) return;
        boolean sameScreen = width == sceneW && height == sceneH && dp == density;
        if (sameScreen && taskbarHidden == hideTaskbar) return;
        cancel();
        float previousWorkH = workH;
        taskbarHidden = hideTaskbar;
        sceneW = width;
        sceneH = height;
        dp = density;
        margin = Math.min(Math.round(6 * dp), Math.min(width, height) * .04f);
        workH = Math.max(2, height - (hideTaskbar ? 0 : Math.round(TASKBAR_DP * dp)));
        areaW = Math.max(1, width - margin * 2);
        areaH = Math.max(2, workH - margin * 2);
        title = Math.min(Math.round(TITLE_DP * dp), areaH * .4f);
        for (Window window : stack) {
            // A taskbar toggle should never resize a free window that still fits.
            if (sameScreen && window.snap == Snap.NONE) {
                boolean fitBefore = window.top + window.height <= previousWorkH;
                position(window, window.left, window.top - title, window.width, window.height + title);
                if (!hideTaskbar && fitBefore)
                    window.top = Math.min(window.top, margin + areaH - window.height);
                remember(window);
            } else project(window);
        }
    }

    Window add(String id) {
        Window window = windows.get(id);
        if (window == null) {
            desktopHidden.clear();
            window = new Window(id);
            cascade(window, stack.size());
            windows.put(id, window);
            stack.add(0, window);
            reindex();
        }
        return window;
    }

    void remove(String id) {
        Window window = windows.remove(id);
        if (window == null) return;
        if (held == window) cancel();
        desktopHidden.remove(id);
        stack.remove(window);
        reindex();
    }

    void reset() {
        cancel();
        desktopHidden.clear();
        stack.clear();
        windows.clear();
    }

    void raise(Window window) {
        desktopHidden.clear();
        window.minimized = false;
        if (stack.get(stack.size() - 1) == window) return;
        stack.remove(window);
        stack.add(window);
        reindex();
    }

    private void reindex() {
        for (int i = 0; i < stack.size(); i++) stack.get(i).z = i;
    }

    void minimize(Window window) {
        if (held == window) cancel();
        desktopHidden.clear();
        window.minimized = true;
    }

    /** Windows-style Show Desktop: minimize all visible windows, or restore the last hidden set. */
    boolean toggleShowDesktop() {
        cancel();
        if (stack.isEmpty()) return false;
        if (front() != null) {
            desktopHidden.clear();
            for (Window window : stack) {
                if (!window.minimized) {
                    desktopHidden.add(window.id);
                    window.minimized = true;
                }
            }
            return !desktopHidden.isEmpty();
        }
        boolean restored = false;
        if (!desktopHidden.isEmpty()) {
            for (String id : desktopHidden) {
                Window window = windows.get(id);
                if (window != null && window.minimized) {
                    window.minimized = false;
                    restored = true;
                }
            }
            desktopHidden.clear();
        }
        if (!restored) {
            for (Window window : stack) {
                if (window.minimized) {
                    window.minimized = false;
                    restored = true;
                }
            }
        }
        return restored;
    }

    void toggleMax(Window window) {
        cancel();
        raise(window);
        if (window.maximized()) window.snap = window.beforeMax;
        else {
            window.beforeMax = window.snap;
            window.snap = Snap.FULL;
        }
        project(window);
    }

    /** Keyboard-friendly snap (e.g. Alt+Left/Right/Up) that stays within work area bounds. */
    boolean snap(Window window, Snap target) {
        if (window == null || target == null) return false;
        cancel();
        raise(window);
        if (target == Snap.FULL) {
            if (!window.maximized()) {
                window.beforeMax = window.snap;
                window.snap = Snap.FULL;
                project(window);
                return true;
            }
            return false;
        }
        if ((target == Snap.LEFT || target == Snap.RIGHT) && !halvesFit()) return false;
        if (window.snap == target) {
            window.snap = Snap.NONE;
        } else {
            window.snap = target;
        }
        project(window);
        return true;
    }

    private float minWidth() { return Math.min(areaW, 238 * dp); }
    private float minHeight() { return Math.min(areaH, title + 128 * dp); }
    private float gap() { return Math.round(8 * dp); }
    private static float limit(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }

    private void cascade(Window window, int index) {
        float step = index % 4;
        window.x = .035f + step * .11f;
        // Leave the titles of rear windows exposed, even with the first app in front.
        window.y = .185f - step * .06f;
        window.w = .60f;
        window.h = .69f;
        window.snap = Snap.NONE;
        project(window);
    }

    private void project(Window window) {
        if (window.snap == Snap.NONE) {
            position(window, margin + areaW * window.x, margin + areaH * window.y,
                    areaW * window.w, areaH * window.h);
            // A smaller viewport can grow a normal window to its minimum size.
            // Only preserve overflow on axes where the user actually placed it outside.
            if (window.x + window.w <= 1.0001f)
                window.left = Math.min(window.left, margin + areaW - window.width);
            if (window.y + window.h <= 1.0001f)
                window.top = Math.min(window.top, margin + areaH - window.height);
        } else if (window.snap == Snap.FULL) {
            // Maximized PC windows flush directly against screen top/left/right and the taskbar.
            window.left = 0;
            window.top = title;
            window.width = Math.max(1, sceneW);
            window.height = Math.max(1, workH - title);
        } else {
            boolean half = halvesFit();
            if (!half) {
                window.left = 0;
                window.top = title;
                window.width = Math.max(1, sceneW);
                window.height = Math.max(1, workH - title);
                return;
            }
            float width = halfWidth();
            float x = window.snap == Snap.RIGHT ? areaW - width : 0;
            position(window, margin + x, margin, width, areaH);
        }
    }

    private void position(Window window, float left, float top, float width, float height) {
        width = limit(Math.round(width), minWidth(), areaW);
        height = limit(Math.round(height), minHeight(), areaH);
        // Leave a draggable title segment beyond the three 40dp caption buttons on the right.
        float leftLimit = margin + Math.min(width, 168 * dp) - width;
        float rightLimit = margin + areaW - Math.min(width, 56 * dp);
        window.left = limit(Math.round(left), leftLimit, rightLimit);
        window.top = limit(Math.round(top), margin, margin + areaH - title) + title;
        window.width = width;
        window.height = height - title;
    }

    private void remember(Window window) {
        window.x = (window.left - margin) / areaW;
        window.y = (window.top - title - margin) / areaH;
        window.w = window.width / areaW;
        window.h = (window.height + title) / areaH;
        window.snap = Snap.NONE;
    }

    void place(Window window, float x, float y) {
        cancel();
        raise(window);
        window.snap = Snap.NONE;
        project(window);
        position(window, x - window.width / 2, y - title / 2, window.width, window.height + title);
        remember(window);
    }

    /** Keep minimized tasks in the bar. Refuse an unreadable grid instead of losing controls. */
    boolean arrange(boolean tile) {
        cancel();
        int count = 0;
        for (Window window : stack) if (!window.minimized) count++;
        if (count == 0) return false;
        int cols = 1, rows = 1;
        if (tile) {
            int maxCols = (int) ((areaW + gap()) / (minWidth() + gap()));
            int maxRows = (int) ((areaH + gap()) / (minHeight() + gap()));
            int minCols = (count + maxRows - 1) / maxRows;
            if (minCols > maxCols) return false;
            int preferred = Math.round((float) Math.sqrt(count * areaW / areaH));
            cols = Math.min(count, Math.max(minCols, Math.min(preferred, maxCols)));
            rows = (count + cols - 1) / cols;
        }
        int i = 0;
        for (Window window : windows.values()) {
            if (window.minimized) continue;
            if (tile) {
                int row = i / cols;
                int inRow = Math.min(cols, count - row * cols);
                float cellW = (areaW + gap()) / inRow, cellH = (areaH + gap()) / rows;
                position(window, margin + (i % cols) * cellW, margin + row * cellH,
                        cellW - gap(), cellH - gap());
                remember(window);
            } else cascade(window, i);
            i++;
        }
        return true;
    }

    private float halfWidth() { return (float) Math.floor((areaW - gap()) / 2); }
    private boolean halvesFit() { return halfWidth() >= minWidth(); }
    float previewLeft() {
        if (preview == Snap.FULL) return 0;
        return preview == Snap.RIGHT ? margin + areaW - halfWidth() : margin;
    }
    float previewRight() {
        if (preview == Snap.FULL) return sceneW;
        return preview == Snap.LEFT ? margin + halfWidth() : margin + areaW;
    }
    float previewTop() { return preview == Snap.FULL ? 0 : margin; }
    float previewBottom() { return preview == Snap.FULL ? workH : margin + areaH; }

    void begin(Window window, boolean resize, float x, float y) {
        begin(window, resize ? (EDGE_RIGHT | EDGE_BOTTOM) : EDGE_NONE, x, y);
    }

    void begin(Window window, int edges, float x, float y) {
        cancel();
        raise(window);
        held = window;
        resizeEdges = edges;
        unsnapping = edges == EDGE_NONE && window.snap != Snap.NONE;
        downX = x;
        downY = y;
        initialX = window.left;
        initialY = window.top - title;
        initialW = window.width;
        initialH = window.height + title;
        if (edges == EDGE_NONE && window.snap != Snap.NONE) {
            initialW = limit(window.w * areaW, minWidth(), areaW);
            initialH = limit(window.h * areaH, minHeight(), areaH);
            initialX = x - (x - initialX) * initialW / window.width;
        }
    }

    // Preview never changes the committed placement. No snapshot or allocation per MOVE.
    void drag(float x, float y) {
        if (held == null) return;
        float dx = x - downX, dy = y - downY;
        if (resizeEdges != EDGE_NONE) {
            float newLeft = initialX;
            float newTop = initialY;
            float newWidth = initialW;
            float newHeight = initialH;
            if ((resizeEdges & EDGE_LEFT) != 0) {
                float rightEdge = initialX + initialW;
                newLeft = limit(initialX + dx, Math.max(Math.min(margin, initialX), rightEdge - areaW), rightEdge - minWidth());
                newWidth = rightEdge - newLeft;
            } else if ((resizeEdges & EDGE_RIGHT) != 0) {
                newWidth = Math.min(initialW + dx, Math.max(initialW, margin + areaW - initialX));
            }
            if ((resizeEdges & EDGE_TOP) != 0) {
                float bottomEdge = initialY + initialH;
                newTop = limit(initialY + dy, Math.max(margin, bottomEdge - areaH), bottomEdge - minHeight());
                newHeight = bottomEdge - newTop;
            } else if ((resizeEdges & EDGE_BOTTOM) != 0) {
                newHeight = Math.min(initialH + dy, Math.max(initialH, margin + areaH - initialY));
            }
            position(held, newLeft, newTop, newWidth, newHeight);
        } else {
            position(held, initialX + dx, initialY + dy, initialW, initialH);
            float edge = 20 * dp;
            preview = y < edge ? Snap.FULL
                    : halvesFit() && x < edge ? Snap.LEFT
                    : halvesFit() && x > sceneW - edge ? Snap.RIGHT : Snap.NONE;
        }
    }

    void commit(float x, float y) {
        if (held == null) return;
        drag(x, y);
        if (preview == Snap.NONE) remember(held);
        else {
            if (preview == Snap.FULL && !held.maximized()) held.beforeMax = held.snap;
            held.snap = preview;
            project(held);
        }
        held = null;
        resizeEdges = EDGE_NONE;
        unsnapping = false;
        preview = Snap.NONE;
    }

    Window cancel() {
        Window restored = held;
        if (restored != null) project(restored);
        held = null;
        resizeEdges = EDGE_NONE;
        unsnapping = false;
        preview = Snap.NONE;
        return restored;
    }
}
