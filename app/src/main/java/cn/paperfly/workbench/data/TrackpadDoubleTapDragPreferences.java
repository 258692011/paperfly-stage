package cn.paperfly.workbench.data;

import android.content.SharedPreferences;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Independent versioned setting in external_display_prefs for double-tap-and-hold dragging. */
public final class TrackpadDoubleTapDragPreferences {
    public static final String PREF_KEY = "trackpad_double_tap_drag";
    private static final String ON = "1:on";
    private static final String OFF = "1:off";
    private final Consumer<String> write;
    private boolean enabled = true;
    private boolean protectedData;

    public TrackpadDoubleTapDragPreferences(SharedPreferences prefs) {
        this(() -> prefs.getString(PREF_KEY, null), value -> prefs.edit().putString(PREF_KEY, value).apply());
    }

    TrackpadDoubleTapDragPreferences(Supplier<String> read, Consumer<String> write) {
        this.write = write;
        try {
            String raw = read.get();
            // Missing key in legacy installations defaults to enabled for compatibility.
            if (raw == null) return;
            if (ON.equals(raw)) {
                enabled = true;
                return;
            }
            if (OFF.equals(raw)) {
                enabled = false;
                return;
            }
        } catch (RuntimeException unreadable) {
            // Wrong type or unavailable storage.
        }
        protectedData = true;
    }

    public boolean enabled() { return enabled; }

    public boolean select(boolean value) {
        enabled = value;
        if (protectedData) return false;
        try {
            write.accept(value ? ON : OFF);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
