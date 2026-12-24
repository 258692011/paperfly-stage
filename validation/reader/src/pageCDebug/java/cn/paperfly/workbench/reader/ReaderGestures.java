package cn.paperfly.workbench.reader;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;

/** Fixed gestures on the regression tablet. This test runs in C while A and B are being compared. */
public final class ReaderGestures extends Instrumentation {
    private final MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[2];
    private final MotionEvent.PointerCoords[] points = new MotionEvent.PointerCoords[2];
    private String gesture;
    private long down;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        gesture = args.getString("gesture");
        start();
    }

    @Override public void onStart() {
        if (!"ranchu".equals(Build.HARDWARE) || Build.VERSION.SDK_INT != 36) {
            finish(Activity.RESULT_CANCELED, new Bundle());
            return;
        }
        for (int i = 0; i < 2; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            points[i] = new MotionEvent.PointerCoords();
            points[i].x = 550 + 120 * i;
            points[i].pressure = points[i].size = 1;
        }
        getUiAutomation();
        down = SystemClock.uptimeMillis();
        send(MotionEvent.ACTION_DOWN, 1, 1220);
        switch (gesture) {
            case "hold":
                SystemClock.sleep(600);
                drag(1, 1220, 560);
                break;
            case "pinch":
                // Keep the first contact down past the host's 1800 ms interaction boost.
                SystemClock.sleep(2100);
                send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 1220);
                for (int i = 1; i <= 10; i++) {
                    SystemClock.sleep(18);
                    points[0].x -= 6;
                    points[1].x += 6;
                    send(MotionEvent.ACTION_MOVE, 2, 1220);
                }
                send(MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 1220);
                send(MotionEvent.ACTION_UP, 1, 1220);
                finish(Activity.RESULT_OK, new Bundle());
                return;
            case "two":
            case "join":
                int y = "join".equals(gesture) ? 940 : 1220;
                if (y == 940) drag(1, 1220, y);
                send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, y);
                drag(2, y, 650);
                send(MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, 650);
                drag(1, 650, 560);
                break;
            case "cancel":
                drag(1, 1220, 560);
                break;
            default: throw new IllegalArgumentException("unknown gesture");
        }
        send("cancel".equals(gesture) ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP, 1, 560);
        finish(Activity.RESULT_OK, new Bundle());
    }

    private void drag(int count, int start, int end) {
        for (int i = 1; i <= 10; i++) {
            SystemClock.sleep(18);
            send(MotionEvent.ACTION_MOVE, count, start + (end - start) * i / 10);
        }
    }

    private void send(int action, int count, int y) {
        for (int i = 0; i < count; i++) points[i].y = y;
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count,
                properties, points, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            if (!getUiAutomation().injectInputEvent(event, true)) throw new AssertionError("input " + action);
        } finally {
            event.recycle();
        }
    }
}
