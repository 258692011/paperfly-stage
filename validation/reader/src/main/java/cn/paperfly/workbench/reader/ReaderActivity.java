package cn.paperfly.workbench.reader;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A long list of clickable rows. Only installed for input tests, never linked to the host. */
public final class ReaderActivity extends Activity {
    private static final String TAG = "ReaderProbe";
    private final StringBuilder gesture = new StringBuilder();
    private String name;
    private ScrollView page;
    private TextView title;
    private int taps;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) taps = state.getInt("taps");
        name = getString(R.string.app_name);
        int color = getPackageName().endsWith(".a") ? 0xff144c58
                : getPackageName().endsWith(".b") ? 0xff533d7a : 0xff8d411f;
        LinearLayout column = column();
        title = new TextView(this);
        title.setTextColor(0xffffffff);
        title.setTextSize(18);
        title.setBackgroundColor(color);
        title.setGravity(Gravity.CENTER);
        // Only a local synthetic reader. Tests can exercise FLAG_SECURE without using a real account.
        title.setOnLongClickListener(v -> {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            Log.i("ReaderSample", getPackageName() + " protected");
            return true;
        });
        LinearLayout header = new LinearLayout(this);
        header.setBackgroundColor(color);
        header.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        EditText number = new EditText(this);
        number.setId(R.id.reader_number);
        number.setSingleLine();
        number.setHint(R.string.input_hint);
        number.setHintTextColor(0xccffffff);
        number.setTextColor(0xffffffff);
        number.setTextSize(15);
        number.setInputType(InputType.TYPE_CLASS_NUMBER);
        number.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        number.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        header.addView(number, dp(92), -1);
        column.addView(header, -1, dp(64));
        column.setFocusableInTouchMode(true);
        column.requestFocus();
        page = new ScrollView(this);
        page.setId(R.id.reader_list);
        LinearLayout rows = column();
        // Preserve the reading position across all five modes, with room for the last fling.
        for (int i = 0; i < 200; i++) {
            TextView row = new TextView(this);
            row.setGravity(Gravity.CENTER);
            row.setTextSize(19);
            row.setTextColor(color);
            row.setBackgroundColor(i % 2 == 0 ? 0xfff2f4f7 : 0xffffffff);
            row.setText(getString(R.string.row, name, i + 1));
            row.setOnClickListener(v -> { taps++; report("click"); });
            rows.addView(row, -1, dp(72));
        }
        page.addView(rows);
        column.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(column);
        report("ready");
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("taps", taps);
        super.onSaveInstanceState(state);
    }

    @Override public void onBackPressed() {
        Log.i("ReaderNavigation", getPackageName() + " back task=" + getTaskId());
    }

    @Override protected void onRestoreInstanceState(Bundle state) {
        super.onRestoreInstanceState(state);
        page.post(() -> report("restored"));
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            gesture.setLength(0);
            Log.i("ReaderSample", getPackageName() + " point " + event.getX() + " " + event.getY());
        }
        if (action != MotionEvent.ACTION_MOVE || gesture.length() == 1) gesture.append(action);
        boolean result = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_DOWN) report("down");
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) report("end");
        return result;
    }

    private void report(String type) {
        title.setText(getString(R.string.status, name, page.getScrollY(), taps));
        Log.i(TAG, getPackageName() + " " + type + " task=" + getTaskId() + " y=" + page.getScrollY()
                + " taps=" + taps + " gesture=" + gesture);
    }
}
