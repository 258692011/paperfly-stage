package cn.paperfly.workbench.data;

import org.junit.Test;
import static org.junit.Assert.*;

public final class TouchScrollPreferencesTest {
    private static final String BILI = "tv.danmaku.bili";
    private static final String HD = "tv.danmaku.bilibilihd";

    @Test public void missingLegacyKeyEnablesOnlyTheTwoBiliApps() {
        TouchScrollPreferences prefs = new TouchScrollPreferences(null);
        assertTrue(prefs.enabled(BILI));
        assertTrue(prefs.enabled(HD));
        assertFalse(prefs.enabled(BILI + ".other"));
        assertFalse(prefs.enabled(null));
        assertNull(prefs.update("", true));
    }

    @Test public void overridesAreIndependentAndSurviveRestart() {
        TouchScrollPreferences prefs = new TouchScrollPreferences(null);
        prefs.update(BILI, false);
        TouchScrollPreferences after = new TouchScrollPreferences(prefs.update("other.feed", true));
        assertFalse(after.enabled(BILI));
        assertTrue(after.enabled(HD));
        assertTrue(after.enabled("other.feed"));
        after.update(BILI, true);
        assertFalse(after.update("other.feed", false).contains("other.feed"));
    }

    @Test public void damagedOrFutureDataCannotBeOverwritten() {
        for (String raw : new String[] {"broken", "{version:2,apps:{}}",
                "{version:1,apps:{foo:true,bar:1}}", "{version:1}"}) {
            TouchScrollPreferences prefs = new TouchScrollPreferences(raw);
            assertTrue(prefs.enabled(BILI));
            assertFalse(prefs.enabled("foo"));
            assertNull(prefs.update(BILI, false));
            assertFalse(prefs.enabled(BILI));
            assertNull(prefs.update("other.feed", true));
        }
    }
}
