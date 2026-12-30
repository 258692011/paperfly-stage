package cn.paperfly.workbench.external;

import android.content.SharedPreferences;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayScale;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalDisplayPreferencesTest {
    private static UUID key(String name, int displayId, DisplayModeInfo first, DisplayModeInfo... others) {
        java.util.List<DisplayModeInfo> modes = new java.util.ArrayList<>(Arrays.asList(others));
        modes.add(first);
        return ExternalDisplayPreferences.profileKey(new DisplayInfo(displayId, name, first.width,
                first.height, first.width, first.height, 160, first.refreshRate, first.modeId, 0, modes));
    }

    @Test public void monitorKeySurvivesHotplugAndModeChangeButSeparatesCapabilities() {
        DisplayModeInfo normal = new DisplayModeInfo(1, 3408, 2272, 60f);
        DisplayModeInfo fast = new DisplayModeInfo(2, 2560, 1440, 120f);
        UUID initial = key("Monitor", 1, normal, fast);
        assertEquals(initial, key("Monitor", 5, new DisplayModeInfo(41, 2560, 1440, 120.00001f),
                new DisplayModeInfo(42, 3408, 2272, 59.94f), normal));
        assertNotEquals(initial, key("Other monitor", 1, normal, fast));
        assertNotEquals(initial, key("Monitor", 1, normal));
        assertNotEquals(initial, key("Monitor", 1, normal, new DisplayModeInfo(2, 2560, 1440, 60f)));
    }

    @Test public void customDpiPersistsClampsAndSwitchesCleanlyWithScalePresets() {
        MemorySharedPreferences storage = new MemorySharedPreferences();
        ExternalDisplayPreferences prefs = new ExternalDisplayPreferences(storage);
        assertEquals(0, prefs.customDensityDpi());
        assertEquals(DisplayScale.STANDARD, prefs.displayScale());

        // Switching from preset 181 to explicit custom 181 and back preserves exact mode state.
        prefs.setCustomDensityDpi(181);
        assertEquals(181, prefs.customDensityDpi());
        prefs.setDisplayScale(DisplayScale.STANDARD);
        assertEquals(0, prefs.customDensityDpi());
        assertEquals(DisplayScale.STANDARD, prefs.displayScale());

        // Lower desktop DPI and out-of-range clamping survive restart.
        prefs.setCustomDensityDpi(140);
        assertEquals(140, new ExternalDisplayPreferences(storage).customDensityDpi());
        prefs.setCustomDensityDpi(80);
        assertEquals(ExternalDisplayPolicy.MIN_CUSTOM_DPI, prefs.customDensityDpi());
        prefs.setCustomDensityDpi(720);
        assertEquals(ExternalDisplayPolicy.MAX_CUSTOM_DPI, prefs.customDensityDpi());

        // Selecting a DisplayScale clears custom DPI; setting <= 0 also clears custom DPI.
        prefs.setDisplayScale(DisplayScale.COMPACT);
        assertEquals(0, prefs.customDensityDpi());
        assertEquals(DisplayScale.COMPACT, prefs.displayScale());
        prefs.setCustomDensityDpi(160);
        prefs.setCustomDensityDpi(0);
        assertEquals(0, prefs.customDensityDpi());

        // Malformed stored type degrades safely to 0 without throwing.
        storage.data.put("custom_density_dpi", "bad");
        assertEquals(0, prefs.customDensityDpi());
    }

    private static final class MemorySharedPreferences implements SharedPreferences {
        final Map<String, Object> data = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(data); }
        @Override public String getString(String key, String defValue) {
            Object v = data.get(key);
            if (v == null) return defValue;
            if (v instanceof String s) return s;
            throw new ClassCastException();
        }
        @Override public Set<String> getStringSet(String key, Set<String> defValues) { return defValues; }
        @Override public int getInt(String key, int defValue) {
            Object v = data.get(key);
            if (v == null) return defValue;
            if (v instanceof Integer i) return i;
            throw new ClassCastException();
        }
        @Override public long getLong(String key, long defValue) { return defValue; }
        @Override public float getFloat(String key, float defValue) { return defValue; }
        @Override public boolean getBoolean(String key, boolean defValue) { return defValue; }
        @Override public boolean contains(String key) { return data.containsKey(key); }
        @Override public Editor edit() {
            return new Editor() {
                private final Map<String, Object> staged = new HashMap<>(data);
                @Override public Editor putString(String key, String value) { staged.put(key, value); return this; }
                @Override public Editor putStringSet(String key, Set<String> values) { staged.put(key, values); return this; }
                @Override public Editor putInt(String key, int value) { staged.put(key, value); return this; }
                @Override public Editor putLong(String key, long value) { staged.put(key, value); return this; }
                @Override public Editor putFloat(String key, float value) { staged.put(key, value); return this; }
                @Override public Editor putBoolean(String key, boolean value) { staged.put(key, value); return this; }
                @Override public Editor remove(String key) { staged.remove(key); return this; }
                @Override public Editor clear() { staged.clear(); return this; }
                @Override public boolean commit() { data.clear(); data.putAll(staged); return true; }
                @Override public void apply() { commit(); }
            };
        }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
    }
}
