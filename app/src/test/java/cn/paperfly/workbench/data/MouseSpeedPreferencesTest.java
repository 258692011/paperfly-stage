package cn.paperfly.workbench.data;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class MouseSpeedPreferencesTest {
    private final AtomicReference<String> data = new AtomicReference<>();

    private MouseSpeedPreferences open() {
        return new MouseSpeedPreferences(data::get, data::set);
    }

    @Test public void legacySettingsDefaultToHalfSpeedAndEachSelectionSurvivesRestart() {
        assertEquals(50, open().percent());
        assertNull(data.get());
        for (int value : new int[]{1, 23, 100, 50}) {
            assertTrue(open().select(value));
            assertEquals("1:" + value, data.get());
            assertEquals(value, open().percent());
        }
    }

    @Test public void invalidSelectionCannotChangeSavedOrLiveSpeed() {
        MouseSpeedPreferences prefs = open();
        assertTrue(prefs.select(31));
        assertFalse(prefs.select(0));
        assertFalse(prefs.select(101));
        assertEquals(31, prefs.percent());
        assertEquals(31, open().percent());
    }

    @Test public void unreadableAndFutureDataGetSessionOnlyChanges() {
        for (String raw : new String[]{"", "1:", "1:0", "1:101", "1:2.5", "1:+4", "1:03", "2:52"}) {
            data.set(raw);
            MouseSpeedPreferences prefs = open();
            assertEquals(50, prefs.percent());
            assertFalse(prefs.select(24));
            assertEquals(24, prefs.percent());
            assertEquals(raw, data.get());
        }
        MouseSpeedPreferences wrongType = new MouseSpeedPreferences(
                () -> { throw new ClassCastException(); }, ignored -> fail());
        assertFalse(wrongType.select(12));
        assertEquals(12, wrongType.percent());
    }

    @Test public void failedWriteKeepsSessionSpeedAndAllowsRetry() {
        MouseSpeedPreferences prefs = new MouseSpeedPreferences(data::get, value -> {
            if (data.get() == null) throw new IllegalStateException();
            data.set(value);
        });
        assertFalse(prefs.select(37));
        assertEquals(37, prefs.percent());
        assertNull(data.get());
        data.set("1:50");
        assertTrue(prefs.select(37));
        assertEquals(37, open().percent());
    }
}
