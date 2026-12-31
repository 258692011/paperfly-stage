package cn.paperfly.workbench.external;

import android.content.SharedPreferences;
import cn.paperfly.workbench.data.ExternalAppDpiPreferences;
import cn.paperfly.workbench.data.TrackpadDoubleTapDragPreferences;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayScale;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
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

    @Test public void globalCustomDpiAndPerAppCustomDpiPersistIndependently() {
        MemorySharedPreferences store = new MemorySharedPreferences();
        ExternalDisplayPreferences prefs = new ExternalDisplayPreferences(store);

        prefs.setCustomDensityDpi(140);
        assertTrue(prefs.setAppCustomDpi("com.example.chat", 0, 220));
        assertTrue(prefs.setAppScalePreset("com.example.browser", 0, AppScalePreset.DESKTOP));

        ExternalDisplayPreferences reloaded = new ExternalDisplayPreferences(store);
        assertEquals(140, reloaded.customDensityDpi());
        assertEquals(220, reloaded.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.DESKTOP, reloaded.appScalePreset("com.example.browser", 0));

        // Resetting global DPI must not clear per-app DPI or scale presets.
        reloaded.setDisplayScale(DisplayScale.STANDARD);
        ExternalDisplayPreferences afterReset = new ExternalDisplayPreferences(store);
        assertEquals(0, afterReset.customDensityDpi());
        assertEquals(220, afterReset.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.DESKTOP, afterReset.appScalePreset("com.example.browser", 0));
    }

    @Test public void customDpiAndScalePresetStayMutuallyExclusiveAndIsolatedByUser() {
        MemorySharedPreferences store = new MemorySharedPreferences();
        ExternalDisplayPreferences prefs = new ExternalDisplayPreferences(store);

        assertTrue(prefs.setAppScalePreset("com.example.chat", 0, AppScalePreset.LARGE));
        assertTrue(prefs.setAppCustomDpi("com.example.chat", 999, 320));

        assertEquals(AppScalePreset.LARGE, prefs.appScalePreset("com.example.chat", 0));
        assertEquals(0, prefs.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.AUTO, prefs.appScalePreset("com.example.chat", 999));
        assertEquals(320, prefs.appCustomDpi("com.example.chat", 999));

        assertTrue(prefs.setAppCustomDpi("com.example.chat", 0, 260));
        assertEquals(AppScalePreset.AUTO, prefs.appScalePreset("com.example.chat", 0));
        assertEquals(260, prefs.appCustomDpi("com.example.chat", 0));
        assertEquals(320, prefs.appCustomDpi("com.example.chat", 999));

        ExternalDisplayPreferences reloaded = new ExternalDisplayPreferences(store);
        assertEquals(260, reloaded.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.AUTO, reloaded.appScalePreset("com.example.chat", 0));
        assertEquals(320, reloaded.appCustomDpi("com.example.chat", 999));

        assertTrue(reloaded.setAppScalePreset("com.example.chat", 0, AppScalePreset.DESKTOP));
        ExternalDisplayPreferences reloadedAgain = new ExternalDisplayPreferences(store);
        assertEquals(0, reloadedAgain.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.DESKTOP, reloadedAgain.appScalePreset("com.example.chat", 0));
        assertEquals(320, reloadedAgain.appCustomDpi("com.example.chat", 999));
    }

    @Test public void futureDpiSchemaPreservesExistingScalePresetOnDiskWhileHonoringSessionEdits() {
        MemorySharedPreferences store = new MemorySharedPreferences();
        String futurePayload = "{\"version\":2,\"apps\":[{\"package\":\"com.example.chat\",\"userId\":0,\"dpi\":280}]}";
        store.data.put("app_scale_com.example.chat", AppScalePreset.LARGE.key);
        store.data.put(ExternalAppDpiPreferences.PREF_KEY, futurePayload);

        ExternalDisplayPreferences prefs = new ExternalDisplayPreferences(store);
        assertEquals(AppScalePreset.LARGE, prefs.appScalePreset("com.example.chat", 0));
        assertEquals(0, prefs.appCustomDpi("com.example.chat", 0));

        // Session-only custom DPI overrides scale preset in memory without deleting persisted preset.
        assertFalse(prefs.setAppCustomDpi("com.example.chat", 0, 320));
        assertEquals(320, prefs.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.AUTO, prefs.appScalePreset("com.example.chat", 0));
        assertEquals(AppScalePreset.LARGE.key, store.data.get("app_scale_com.example.chat"));
        assertEquals(futurePayload, store.data.get(ExternalAppDpiPreferences.PREF_KEY));

        // Session-only switch back to percentage preset also keeps disk untouched.
        assertFalse(prefs.setAppScalePreset("com.example.chat", 0, AppScalePreset.DESKTOP));
        assertEquals(0, prefs.appCustomDpi("com.example.chat", 0));
        assertEquals(AppScalePreset.DESKTOP, prefs.appScalePreset("com.example.chat", 0));
        assertEquals(AppScalePreset.LARGE.key, store.data.get("app_scale_com.example.chat"));
        assertEquals(futurePayload, store.data.get(ExternalAppDpiPreferences.PREF_KEY));

        // Reloading restores original disk preset and future DPI payload intact.
        ExternalDisplayPreferences reloaded = new ExternalDisplayPreferences(store);
        assertEquals(AppScalePreset.LARGE, reloaded.appScalePreset("com.example.chat", 0));
        assertEquals(0, reloaded.appCustomDpi("com.example.chat", 0));
        assertEquals(futurePayload, store.data.get(ExternalAppDpiPreferences.PREF_KEY));
    }

    @Test public void failedWriteForAppADoesNotLeakIntoSubsequentSaveForAppB() {
        MemorySharedPreferences store = new MemorySharedPreferences();
        ExternalDisplayPreferences prefs = new ExternalDisplayPreferences(store);
        assertTrue(prefs.setAppCustomDpi("com.example.a", 0, 320));

        // Direction 1: App A (320 DPI) -> 较小 fails on write; App B saves 240 DPI cleanly.
        store.failNextApply = true;
        assertFalse(prefs.setAppScalePreset("com.example.a", 0, AppScalePreset.DESKTOP));
        assertEquals(0, prefs.appCustomDpi("com.example.a", 0));
        assertEquals(AppScalePreset.DESKTOP, prefs.appScalePreset("com.example.a", 0));

        store.failNextApply = false;
        assertTrue(prefs.setAppCustomDpi("com.example.b", 0, 240));

        ExternalDisplayPreferences afterDirection1 = new ExternalDisplayPreferences(store);
        assertEquals(320, afterDirection1.appCustomDpi("com.example.a", 0));
        assertEquals(AppScalePreset.AUTO, afterDirection1.appScalePreset("com.example.a", 0));
        assertEquals(240, afterDirection1.appCustomDpi("com.example.b", 0));

        // Direction 2: App A (较小) -> 300 DPI fails on write; App B saves 280 DPI cleanly.
        assertTrue(afterDirection1.setAppScalePreset("com.example.a", 0, AppScalePreset.DESKTOP));
        store.failNextApply = true;
        assertFalse(afterDirection1.setAppCustomDpi("com.example.a", 0, 300));
        assertEquals(300, afterDirection1.appCustomDpi("com.example.a", 0));
        assertEquals(AppScalePreset.AUTO, afterDirection1.appScalePreset("com.example.a", 0));

        store.failNextApply = false;
        assertTrue(afterDirection1.setAppCustomDpi("com.example.b", 0, 280));

        ExternalDisplayPreferences afterDirection2 = new ExternalDisplayPreferences(store);
        assertEquals(0, afterDirection2.appCustomDpi("com.example.a", 0));
        assertEquals(AppScalePreset.DESKTOP, afterDirection2.appScalePreset("com.example.a", 0));
        assertEquals(280, afterDirection2.appCustomDpi("com.example.b", 0));
    }

    @Test public void doubleTapDragPersistsIndependentlyAndProtectsFutureVersions() {
        MemorySharedPreferences store = new MemorySharedPreferences();
        ExternalDisplayPreferences prefs = new ExternalDisplayPreferences(store);
        assertTrue(prefs.doubleTapDrag().enabled());

        assertTrue(prefs.doubleTapDrag().select(false));
        assertFalse(new ExternalDisplayPreferences(store).doubleTapDrag().enabled());
        assertNull(store.data.get("trackpad"));

        // Future version payload is preserved on disk while honoring session toggle.
        store.data.put(TrackpadDoubleTapDragPreferences.PREF_KEY, "2:off");
        ExternalDisplayPreferences futurePrefs = new ExternalDisplayPreferences(store);
        assertTrue(futurePrefs.doubleTapDrag().enabled());
        assertFalse(futurePrefs.doubleTapDrag().select(false));
        assertFalse(futurePrefs.doubleTapDrag().enabled());
        assertEquals("2:off", store.data.get(TrackpadDoubleTapDragPreferences.PREF_KEY));
    }

    private static final class MemorySharedPreferences implements SharedPreferences {
        final Map<String, Object> data = new HashMap<>();
        boolean failNextApply;

        @Override public Map<String, ?> getAll() { return new HashMap<>(data); }
        @Override public String getString(String key, String defValue) {
            Object v = data.get(key);
            if (v == null) return defValue;
            if (v instanceof String s) return s;
            throw new ClassCastException();
        }
        @Override public Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = data.get(key);
            if (v == null) return defValues;
            @SuppressWarnings("unchecked") Set<String> set = (Set<String>) v;
            return new HashSet<>(set);
        }
        @Override public int getInt(String key, int defValue) {
            Object v = data.get(key);
            if (v == null) return defValue;
            if (v instanceof Integer i) return i;
            throw new ClassCastException();
        }
        @Override public long getLong(String key, long defValue) {
            Object v = data.get(key);
            return v == null ? defValue : (Long) v;
        }
        @Override public float getFloat(String key, float defValue) {
            Object v = data.get(key);
            return v == null ? defValue : (Float) v;
        }
        @Override public boolean getBoolean(String key, boolean defValue) {
            Object v = data.get(key);
            return v == null ? defValue : (Boolean) v;
        }
        @Override public boolean contains(String key) { return data.containsKey(key); }
        @Override public Editor edit() { return new MemoryEditor(); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

        private final class MemoryEditor implements Editor {
            private final Map<String, Object> pending = new HashMap<>();
            private final Set<String> removals = new HashSet<>();
            private boolean clear;

            @Override public Editor putString(String k, String v) { pending.put(k, v); removals.remove(k); return this; }
            @Override public Editor putStringSet(String k, Set<String> v) { pending.put(k, v); removals.remove(k); return this; }
            @Override public Editor putInt(String k, int v) { pending.put(k, v); removals.remove(k); return this; }
            @Override public Editor putLong(String k, long v) { pending.put(k, v); removals.remove(k); return this; }
            @Override public Editor putFloat(String k, float v) { pending.put(k, v); removals.remove(k); return this; }
            @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); removals.remove(k); return this; }
            @Override public Editor remove(String k) { removals.add(k); pending.remove(k); return this; }
            @Override public Editor clear() { clear = true; pending.clear(); removals.clear(); return this; }
            @Override public boolean commit() { apply(); return true; }
            @Override public void apply() {
                if (failNextApply) throw new IllegalStateException("disk busy");
                if (clear) data.clear();
                for (String k : removals) data.remove(k);
                data.putAll(pending);
            }
        }
    }
}
