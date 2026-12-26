package cn.paperfly.workbench.external;

import android.graphics.Rect;
import android.view.MotionEvent;

/** Scene views with custom hit regions that cannot be inferred from their rectangular bounds. */
public interface ExternalPointerTarget {
    enum Shape { ARROW, HAND, GRAB, HORIZONTAL, VERTICAL, DIAGONAL_DOWN, DIAGONAL_UP }

    /** Return null on transparent regions so a lower window can handle the point. */
    Shape pointerShape(float x, float y);

    /** Pin both fingers to the same live app, even across window edges. */
    interface App extends ExternalPointerTarget {
        /** Writes the visible app-local area. A negative generation rejects this gesture. */
        long zoomGeneration(Rect area);
        boolean dispatchZoom(long generation, MotionEvent event);
    }
}
