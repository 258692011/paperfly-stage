package cn.paperfly.workbench.data;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalKeyboardPreferencesTest {
    private final AtomicReference<String> data = new AtomicReference<>();
    private ExternalKeyboardPreferences open() {
        return new ExternalKeyboardPreferences(data::get, data::set);
    }

    @Test public void legacyDefaultsToPhoneAndBothChoicesSurviveRestart() {
        assertTrue(open().onPhone());
        assertNull(data.get());
        assertTrue(open().select(false));
        assertFalse(open().onPhone());
        assertTrue(open().select(true));
        assertTrue(open().onPhone());
    }

    @Test public void damagedOrFuturePreferenceIsNeverOverwritten() {
        for (String value : new String[]{"", "1:unknown", "2:window", "1:phone "}) {
            data.set(value);
            ExternalKeyboardPreferences prefs = open();
            assertTrue(prefs.onPhone());
            assertFalse(prefs.select(false));
            assertFalse(prefs.onPhone());
            assertEquals(value, data.get());
        }
        ExternalKeyboardPreferences wrongType = new ExternalKeyboardPreferences(
                () -> { throw new ClassCastException(); }, ignored -> fail());
        assertFalse(wrongType.select(false));
    }

    @Test public void failedWriteDoesNotBlockAnotherAttempt() {
        ExternalKeyboardPreferences prefs = new ExternalKeyboardPreferences(data::get, value -> {
            if (data.get() == null) throw new IllegalStateException();
            data.set(value);
        });
        assertFalse(prefs.select(false));
        assertFalse(prefs.onPhone());
        data.set("1:phone");
        assertTrue(prefs.select(false));
        assertFalse(open().onPhone());
    }
}
