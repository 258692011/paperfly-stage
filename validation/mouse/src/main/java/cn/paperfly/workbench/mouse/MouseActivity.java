package cn.paperfly.workbench.mouse;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.UUID;

/** One independent target. Read bounded evidence on demand with dumpsys activity. */
public final class MouseActivity extends Activity {
    private final String session = UUID.randomUUID().toString();
    private final ArrayDeque<JSONArray> events = new ArrayDeque<>();
    private int serial, clicks, contexts, starts, stops, edits, moves;
    private int testKeys, changes, minDragX;
    // Record only bounded test-app input timings. No JSON work on MOVE.
    private final long[] moveTimes = new long[128];
    private final long[] arrivals = new long[moveTimes.length];
    private final int[] moveX = new int[moveTimes.length];
    private final long[] firstDraw = new long[moveTimes.length];
    private long firstChange;
    private final ArrayDeque<JSONArray> editorEvents = new ArrayDeque<>();
    private String hover = "";
    private EditText editor;
    private SeekBar slider;
    private ScrollView list;
    private TextView status;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.setBackgroundColor(getPackageName().endsWith(".a") ? 0xffe0f2fe : 0xffdcfce7);
        root.setFocusableInTouchMode(true);
        status = new TextView(this);
        status.setTextSize(17);
        status.setTextColor(Color.BLACK);
        root.addView(status, -1, dp(36));

        Button button = new Button(this);
        button.setText("Click");
        button.setOnClickListener(v -> { clicks++; refresh(); });
        button.setOnContextClickListener(v -> { contexts++; refresh(); return true; });
        root.addView(target(button, "button"), dp(92), dp(50));

        editor = new EditText(this) {
            @Override public boolean onKeyPreIme(int key, KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN
                        && (key == KeyEvent.KEYCODE_X || key == KeyEvent.KEYCODE_Y)) {
                    mark("preIme");
                }
                return super.onKeyPreIme(key, event);
            }

            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection connection = super.onCreateInputConnection(info);
                if (connection != null) mark("connection");
                return connection;
            }
        };
        editor.setHint("Type xy");
        editor.setSingleLine();
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // First focus can consume a click. Count delivery to this view, then verify the result.
        editor.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) edits++;
            return false;
        });
        editor.setOnKeyListener((v, code, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (code == KeyEvent.KEYCODE_X || code == KeyEvent.KEYCODE_Y)) {
                testKeys++;
                mark("key");
            }
            return false;
        });
        // IMEs can commit through InputConnection without dispatching any key events.
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (changes++ == 0) firstChange = SystemClock.uptimeMillis();
                mark("change");
            }
        });
        root.addView(target(editor, "editor"), -1, dp(54));

        slider = new SeekBar(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                // A batched MOVE may be superseded before the control draws. Leave its slot empty.
                if (moves > 0 && moves <= firstDraw.length && firstDraw[moves - 1] == 0 && isPressed())
                    firstDraw[moves - 1] = SystemClock.uptimeMillis();
            }
        };
        slider.setProgress(25);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { starts++; }
            @Override public void onStopTrackingTouch(SeekBar bar) { stops++; refresh(); }
            @Override public void onProgressChanged(SeekBar bar, int p, boolean user) {}
        });
        root.addView(target(slider, "slider"), -1, dp(54));

        list = new ScrollView(this);
        TextView rows = new TextView(this);
        rows.setTextSize(19);
        rows.setTextColor(0xff1e293b);
        StringBuilder labels = new StringBuilder();
        for (int i = 1; i <= 80; i++) labels.append("    Row ").append(i).append("\n");
        rows.setText(labels);
        list.addView(rows);
        root.addView(target(list, "list"), new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        root.requestFocus();
        refresh();
    }

    // Only timing and phase names, never arbitrary key codes or editor contents.
    private void mark(String phase) {
        if (editorEvents.size() == 32) editorEvents.removeFirst();
        editorEvents.add(new JSONArray().put(SystemClock.uptimeMillis()).put(phase));
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        mark(focused ? "focus" : "blur");
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private void refresh() {
        status.setText(getString(R.string.app_name) + "    Click " + clicks + "    Right " + contexts
                + "    Drag " + stops);
    }

    private View target(View v, String name) {
        v.setOnHoverListener((view, e) -> {
            hover = e.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT ? "" : name;
            return false;
        });
        return v;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        record(e);
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        record(e);
        return super.dispatchGenericMotionEvent(e);
    }

    private void record(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER
                || action == MotionEvent.ACTION_HOVER_EXIT) return;
        if (action == MotionEvent.ACTION_DOWN) minDragX = Math.round(e.getX());
        if (action == MotionEvent.ACTION_MOVE) {
            if (moves < moveTimes.length) {
                moveTimes[moves] = e.getEventTime();
                arrivals[moves] = SystemClock.uptimeMillis();
                moveX[moves] = Math.round(e.getX());
            }
            minDragX = Math.min(minDragX, Math.round(e.getX()));
            moves++;
            return;
        }
        if (events.size() == 64) events.removeFirst();
        events.add(new JSONArray().put(++serial).put(e.getEventTime()).put(action).put(e.getSource())
                .put(e.getButtonState()).put(e.getActionButton()).put(Math.round(e.getX()))
                .put(Math.round(e.getY())).put(e.getToolType(0)));
    }

    @Override public void dump(String prefix, java.io.FileDescriptor fd, PrintWriter out, String[] args) {
        if (args == null || args.length != 1 || !"mouse-state".equals(args[0])) {
            super.dump(prefix, fd, out, args == null ? new String[0] : args);
            return;
        }
        try {
            // Only expose the expected test token, never arbitrary editor contents.
            String value = editor.getText().toString();
            JSONArray samples = new JSONArray();
            JSONArray draws = new JSONArray();
            for (int i = 0; i < Math.min(moves, moveTimes.length); i++) {
                samples.put(new JSONArray().put(moveTimes[i]).put(arrivals[i]).put(moveX[i]));
                draws.put(firstDraw[i]);
            }
            out.println("MOUSE_STATE " + new JSONObject().put("pkg", getPackageName())
                    .put("session", session).put("display", getDisplay().getDisplayId())
                    .put("time", SystemClock.uptimeMillis()).put("hover", hover)
                    .put("clicks", clicks).put("contexts", contexts).put("edits", edits)
                    .put("starts", starts).put("stops", stops).put("progress", slider.getProgress())
                    .put("scroll", list.getScrollY()).put("moves", moves).put("minDragX", minDragX)
                    .put("moveSamples", samples).put("moveDraws", draws)
                    .put("keys", testKeys).put("changes", changes).put("firstChange", firstChange)
                    .put("focus", hasWindowFocus() && editor.hasFocus())
                    .put("text", value.isEmpty() || value.equals("xy") ? value : "unexpected")
                    .put("editorEvents", new JSONArray(editorEvents))
                    .put("seq", serial).put("events", new JSONArray(events)));
        } catch (JSONException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
