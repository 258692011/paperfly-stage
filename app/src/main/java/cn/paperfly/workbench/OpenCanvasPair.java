package cn.paperfly.workbench;

/**
 * Session-only sizes as shares of the space left after the gutter. Keep the last
 * ordinary split while a window is pushed out. Revealing it only moves the viewport.
 */
record OpenCanvasPair(Axis axis, float split, float firstLarge, float secondLarge) {
    enum Axis { AUTO, SIDE_BY_SIDE, STACKED }

    static final float MIN_SPLIT = .25f;
    static final float MAX_SPLIT = 1f - MIN_SPLIT;
    static final float MIN_PEEK = .05f;
    static final OpenCanvasPair DEFAULT = new OpenCanvasPair(Axis.AUTO, .5f, .9f, .9f);

    boolean stacked(int width, int height) {
        return axis == Axis.AUTO ? height > width : axis == Axis.STACKED;
    }

    OpenCanvasPair withAxis(Axis next) {
        return new OpenCanvasPair(next, split, firstLarge, secondLarge);
    }

    OpenCanvasPair swapped() {
        return new OpenCanvasPair(axis, 1f - split, secondLarge, firstLarge);
    }

    OpenCanvasPair at(float position) {
        if (position > MAX_SPLIT) return new OpenCanvasPair(axis, split, position, secondLarge);
        if (position < MIN_SPLIT) return new OpenCanvasPair(axis, split, firstLarge, 1f - position);
        return new OpenCanvasPair(axis, position, firstLarge, secondLarge);
    }

    // No jump on entry/exit. The inner 0.8% sticks and the next 1.2% eases back to the finger.
    static float position(float raw) {
        float p = Math.max(MIN_PEEK, Math.min(1f - MIN_PEEK, raw));
        float stop = p < .4f ? .3f : p > .6f ? .7f : .5f;
        float distance = Math.abs(p - stop);
        if (distance >= .02f) return p;
        if (distance <= .008f) return stop;
        float t = (distance - .008f) / .012f;
        return stop + (p - stop) * t * (2f - t);
    }
}
