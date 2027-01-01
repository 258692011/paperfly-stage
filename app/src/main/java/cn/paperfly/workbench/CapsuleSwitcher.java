package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;

import static cn.paperfly.workbench.WorkbenchUi.dp;

/** Equal-width tabs with a sliding, hardware-clipped copy of their dark ink. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed only with tab data.
final class CapsuleSwitcher extends FrameLayout {
    private static final PathInterpolator EASE = new PathInterpolator(.22f, 1f, .36f, 1f);
    private final FrameLayout thumb;
    private final LinearLayout tabs, darkInk;
    private int selected;
    private int target = Integer.MIN_VALUE;

    // Translation uses physical child left edges, including in an RTL layout.
    @android.annotation.SuppressLint("RtlHardcoded")
    CapsuleSwitcher(Context c, String[] labels, WorkbenchIcon.Kind[] icons, int initial, IntConsumer onSelect) {
        super(c);
        if (labels.length < 2 || labels.length != icons.length || initial < 0 || initial >= labels.length)
            throw new IllegalArgumentException("Invalid capsule tabs");
        selected = initial;
        int inset = dp(c, 4);
        setPadding(inset, inset, inset, inset);
        var track = WorkbenchUi.shape(c, WorkbenchTokens.TRACK, WorkbenchTokens.CAPSULE);
        track.setStroke(1, WorkbenchTokens.TRACK_RIM);
        setBackground(track);
        tabs = new LinearLayout(c);
        tabs.setBaselineAligned(false);
        addView(tabs, new LayoutParams(-1, -2));

        // Only tabs receive input. Opposite translations keep both sets of glyphs
        // aligned even while the thumb crosses a label or reverses mid-flight.
        thumb = new FrameLayout(c);
        thumb.setBackground(WorkbenchUi.porcelain(c, WorkbenchTokens.CAPSULE));
        thumb.setClipToOutline(true);
        thumb.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        darkInk = new LinearLayout(c);
        darkInk.setBaselineAligned(false);
        thumb.addView(darkInk, new LayoutParams(-1, -1, Gravity.LEFT));
        addView(thumb, new LayoutParams(0, 0, Gravity.LEFT));
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            LinearLayout tab = label(c, labels[i], icons[i], WorkbenchUi.MUTED);
            tab.setFocusable(true);
            tab.setSelected(i == initial);
            tab.setContentDescription(labels[i]);
            tab.setBackground(WorkbenchUi.touch(c, 0, WorkbenchTokens.CAPSULE));
            tab.setOnClickListener(v -> {
                if (selected == index) return;
                select(index, true);
                onSelect.accept(index);
            });
            HostPointerIcons.setHand(tab);
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
            darkInk.addView(label(c, labels[i], icons[i], WorkbenchUi.ON_ACCENT),
                    new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private static LinearLayout label(Context c, String text, WorkbenchIcon.Kind kind, int ink) {
        LinearLayout row = new LinearLayout(c);
        row.setMinimumHeight(dp(c, 36));
        row.setGravity(Gravity.CENTER);
        row.addView(WorkbenchUi.icon(c, kind, ink), new LinearLayout.LayoutParams(dp(c, 16), dp(c, 16)));
        TextView label = WorkbenchUi.text(c, text, 13, ink);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPaddingRelative(dp(c, 5), 0, 0, 0);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(label, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    /** Rebind without dispatching a second selection to the owner. */
    void select(int index, boolean animate) {
        if (index < 0 || index >= tabs.getChildCount()) throw new IndexOutOfBoundsException(String.valueOf(index));
        tabs.getChildAt(selected).setSelected(false);
        selected = index;
        tabs.getChildAt(index).setSelected(true);
        if (isLaidOut()) position(animate);
    }

    @Override protected void onMeasure(int width, int height) {
        super.onMeasure(width, height);
        int w = tabs.getMeasuredWidth(), h = tabs.getMeasuredHeight();
        darkInk.getLayoutParams().width = w;
        thumb.measure(MeasureSpec.makeMeasureSpec(w / tabs.getChildCount(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (changed || target != tabs.getChildAt(selected).getLeft()) position(false);
    }

    private void position(boolean animate) {
        target = tabs.getChildAt(selected).getLeft();
        translate(thumb, target, animate);
        translate(darkInk, -target, animate);
    }

    private static void translate(View view, int x, boolean animate) {
        view.animate().cancel();
        if (animate) view.animate().translationX(x).setDuration(WorkbenchTokens.SLIDE_MS).setInterpolator(EASE).start();
        else view.setTranslationX(x);
    }

    @Override protected void onDetachedFromWindow() {
        thumb.animate().cancel();
        darkInk.animate().cancel();
        target = Integer.MIN_VALUE;
        super.onDetachedFromWindow();
    }
}
