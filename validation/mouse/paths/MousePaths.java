package cn.paperfly.workbench.external;

import android.view.MotionEvent;
import java.util.Locale;

/** Standalone acceptance criteria. A known failing route must remain visible and exit nonzero. */
public final class MousePaths {
    private static int failures;

    public static void main(String[] args) {
        for (int width : new int[]{1920, 2560, 3840}) {
            for (boolean relative : new boolean[]{true, false}) {
                for (int direction : new int[]{1, -1}) {
                    replay(width, relative, direction, false);
                    replay(width, relative, direction, true);
                }
            }
        }
        System.out.println("Failed paths: " + failures);
        if (failures != 0) System.exit(1);
    }

    private static void replay(int width, boolean relative, int direction, boolean drag) {
        MousePointer pointer = new MousePointer();
        pointer.configure(width, width * 9 / 16, 50);
        float origin = width / 2f;
        pointer.start(9, origin, 540);
        pointer.sample(9, 540, 1200, 0, 0, 1080, 2400, MotionEvent.ACTION_HOVER_MOVE);
        if (drag) pointer.sample(9, 540, 1200, 0, 0, 1080, 2400, MotionEvent.ACTION_DOWN);
        boolean ok = pointer.x == origin;
        float turn = 0;
        for (int i = 1; i <= 72; i++) {
            int dx = direction * (i <= 36 ? 10 : -10);
            int phoneX = 540 + direction * 10 * Math.min(i, 72 - i);
            float before = pointer.x;
            pointer.start(9, before, pointer.y);
            pointer.sample(9, phoneX, 1200, relative ? dx : 0, 0, 1080, 2400,
                    drag ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_HOVER_MOVE);
            float delta = pointer.x - before;
            ok &= delta * dx > 0 && pointer.x > 0 && pointer.x < width - 1 && pointer.y == 540;
            if (i == 1 || relative) ok &= Math.abs(delta - dx * 0.25f) < 0.001f;
            if (i == 36) turn = pointer.x - origin;
        }
        float last = pointer.x;
        if (drag) pointer.sample(9, 540, 1200, 0, 0, 1080, 2400, MotionEvent.ACTION_UP);
        ok &= last == pointer.x && Math.abs(last - origin) <= 1f;
        if (!ok) failures++;
        System.out.printf(Locale.ROOT, "%s %d %s %s dir=%+d turn=%+.3f return=%+.3f px%n",
                ok ? "PASS" : "FAIL", width, relative ? "relative" : "coordinates",
                drag ? "drag" : "hover", direction, turn, last - origin);
    }
}
