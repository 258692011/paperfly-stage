package cn.paperfly.workbench.data;

import org.junit.Test;
import static org.junit.Assert.*;

public final class TouchScrollPreferencesTest {
    private static final String BILI = "tv.danmaku.bili";
    private static final String HD = "tv.danmaku.bilibilihd";
    private static final String DOUYIN = "com.ss.android.ugc.aweme";
    private static final String KUAISHOU = "com.smile.gifmaker";
    private static final String XHS = "com.xingin.xhs";

    @Test public void missingLegacyKeyEnablesDefaultShortVideoAndFeedApps() {
        TouchScrollPreferences prefs = new TouchScrollPreferences(null);
        assertEquals(TouchScrollPreferences.Mode.TOUCH_CANCEL, prefs.mode(BILI));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_CANCEL, prefs.mode(HD));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode(DOUYIN));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode("com.ss.android.ugc.aweme.lite"));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode("com.ss.android.ugc.live"));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode("com.zhiliaoapp.musically"));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode("com.ss.android.ugc.trill"));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode(KUAISHOU));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode("com.kuaishou.nebula"));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, prefs.mode(XHS));
        assertEquals(TouchScrollPreferences.Mode.WHEEL, prefs.mode("com.tencent.mm"));
        assertEquals(TouchScrollPreferences.Mode.WHEEL, prefs.mode("com.android.chrome"));
        assertTrue(prefs.enabled(BILI));
        assertTrue(prefs.enabled(HD));
        assertTrue(prefs.enabled(DOUYIN));
        assertFalse(prefs.enabled(BILI + ".other"));
        assertFalse(prefs.enabled(null));
        assertNull(prefs.update("", true));
    }

    @Test public void overridesAreIndependentAndSurviveRestart() {
        TouchScrollPreferences prefs = new TouchScrollPreferences(null);
        prefs.update(BILI, false);
        prefs.update(DOUYIN, false);
        TouchScrollPreferences after = new TouchScrollPreferences(prefs.update("other.feed", true));
        assertEquals(TouchScrollPreferences.Mode.WHEEL, after.mode(BILI));
        assertEquals(TouchScrollPreferences.Mode.WHEEL, after.mode(DOUYIN));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_CANCEL, after.mode(HD));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, after.mode(KUAISHOU));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, after.mode("other.feed"));
        after.update(BILI, true);
        after.update(DOUYIN, true);
        String saved = after.update("other.feed", false);
        assertFalse(saved.contains("other.feed"));
        assertFalse(saved.contains(DOUYIN));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_CANCEL, after.mode(BILI));
        assertEquals(TouchScrollPreferences.Mode.TOUCH_SWIPE, after.mode(DOUYIN));
    }

    @Test public void damagedOrFutureDataCannotBeOverwritten() {
        for (String raw : new String[] {"broken", "{version:2,apps:{}}",
                "{version:1,apps:{foo:true,bar:1}}", "{version:1}"}) {
            TouchScrollPreferences prefs = new TouchScrollPreferences(raw);
            assertTrue(prefs.enabled(BILI));
            assertTrue(prefs.enabled(DOUYIN));
            assertFalse(prefs.enabled("foo"));
            assertNull(prefs.update(BILI, false));
            assertFalse(prefs.enabled(BILI));
            assertNull(prefs.update("other.feed", true));
        }
    }
}
