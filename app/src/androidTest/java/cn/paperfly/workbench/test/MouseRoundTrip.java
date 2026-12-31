package cn.paperfly.workbench.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;

import cn.paperfly.workbench.StageActivity;
import cn.paperfly.workbench.external.ExternalCursorOverlay;

import org.json.JSONArray;

/** Emulator-only mouse input at the phone window or its Activity. The two probes judge delivery. */
public final class MouseRoundTrip extends Instrumentation {
    private StageActivity stage;
    private boolean systemInput;
    private UiAutomation automation;
    private long down;
    private boolean delivered;
    private static final int MOVE_COUNT = 86;
    private final long[] dispatch = new long[MOVE_COUNT * 2];
    private int moves;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        systemInput = args != null && "system".equals(args.getString("input"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            if (!"ranchu".equals(Build.HARDWARE)) throw new IllegalStateException("isolated emulator required");
            runOnMainSync(this::findStage);
            if (stage == null) throw new IllegalStateException("open the external desktop first");
            SharedPreferences p = stage.getSharedPreferences("workspace", Context.MODE_PRIVATE);
            JSONArray windows = new JSONArray(p.getString("live_scene", "[]"));
            if (!"PC_DESKTOP".equals(p.getString("live_mode", "")) || p.getInt("scene_width", 0) != 1600
                    || p.getInt("scene_height", 0) != 900 || windows.length() != 2
                    || !windows.getJSONObject(0).getString("component").startsWith("cn.paperfly.workbench.mouse.a/")
                    || !windows.getJSONObject(1).getString("component").startsWith("cn.paperfly.workbench.mouse.b/"))
                throw new IllegalStateException("expected only Mouse A and Mouse B");
            if (systemInput) {
                if (Build.VERSION.SDK_INT != 36) throw new IllegalStateException("API 36 required");
                automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
                if (automation == null) throw new IllegalStateException("no system input automation");
                requirePhoneFocus();
            }
            send(MotionEvent.ACTION_HOVER_MOVE, 1280);
            SystemClock.sleep(450);
            if (systemInput) requirePhoneFocus();
            down = SystemClock.uptimeMillis();
            send(MotionEvent.ACTION_DOWN, 1280);
            try {
                SystemClock.sleep(200);
                for (int i = 1; i <= MOVE_COUNT; i++) {
                    send(MotionEvent.ACTION_MOVE, 1280 - 20 * Math.min(i, MOVE_COUNT - i));
                    SystemClock.sleep(i == MOVE_COUNT / 2 ? 450 : 22);
                }
                send(MotionEvent.ACTION_UP, 1280);
            } catch (RuntimeException failure) {
                try {
                    send(MotionEvent.ACTION_CANCEL, 1280);
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                    result.putString("cleanup", cleanup.toString());
                }
                throw failure;
            }
            SystemClock.sleep(450);
            result.putString(systemInput ? "systemDispatch" : "moveDispatch", new JSONArray(dispatch).toString());
            result.putString("trace", "sent, check probe events");
            finish(Activity.RESULT_OK, result);
        } catch (Exception e) {
            result.putString("trace", e.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void findStage() {
        boolean external = false;
        for (View root : WindowInspector.getGlobalWindowViews()) {
            Display display = root.getDisplay();
            if (display == null) continue;
            if (display.getDisplayId() != Display.DEFAULT_DISPLAY) {
                if (root.isShown() && hasCursor(root)) external = true;
                continue;
            }
            Context c = root.getContext();
            while (c instanceof ContextWrapper && !(c instanceof Activity)) c = ((ContextWrapper)c).getBaseContext();
            if (c instanceof StageActivity && root.isShown() && root.getWidth() == 2560 && root.getHeight() == 1800)
                stage = (StageActivity)c;
        }
        if (!external) stage = null;
    }

    private boolean hasCursor(View view) {
        if (view instanceof ExternalCursorOverlay) return true;
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup)view;
            for (int i = 0; i < parent.getChildCount(); i++) if (hasCursor(parent.getChildAt(i))) return true;
        }
        return false;
    }

    private void requirePhoneFocus() {
        runOnMainSync(() -> delivered = !stage.isDestroyed() && !stage.isFinishing() && stage.hasWindowFocus());
        if (!delivered) throw new IllegalStateException("expected focused phone workbench");
    }

    private void recordMove(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_MOVE) return;
        dispatch[moves * 2] = event.getEventTime();
        dispatch[moves * 2 + 1] = SystemClock.uptimeMillis();
        moves++;
    }

    private void send(int action, float x) {
        MotionEvent.PointerProperties tool = new MotionEvent.PointerProperties();
        tool.id = 0;
        tool.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords point = new MotionEvent.PointerCoords();
        point.x = x;
        point.y = 900;
        boolean pressed = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE;
        point.pressure = pressed ? 1 : 0;
        long time = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties[] tools = {tool};
        MotionEvent.PointerCoords[] points = {point};
        int buttons = pressed ? MotionEvent.BUTTON_PRIMARY : 0;
        long start = down == 0 ? time : down;
        MotionEvent event = systemInput && Build.VERSION.SDK_INT >= 34
                ? MotionEvent.obtain(start, time, action, 1, tools, points, 0, buttons, 1, 1,
                        91, 0, InputDevice.SOURCE_MOUSE, Display.DEFAULT_DISPLAY, 0, MotionEvent.CLASSIFICATION_NONE)
                : MotionEvent.obtain(start, time, action, 1, tools, points, 0, buttons, 1, 1,
                        91, 0, InputDevice.SOURCE_MOUSE, 0);
        try {
            if (systemInput) {
                recordMove(event);
                delivered = automation.injectInputEvent(event, action != MotionEvent.ACTION_MOVE);
            } else runOnMainSync(() -> {
                recordMove(event);
                delivered = !stage.isDestroyed() && !stage.isFinishing()
                        && (action == MotionEvent.ACTION_HOVER_MOVE
                        ? stage.dispatchGenericMotionEvent(event) : stage.dispatchTouchEvent(event));
            });
            if (!delivered) throw new IllegalStateException("mouse dispatch interrupted");
        } finally {
            event.recycle();
        }
    }
}
