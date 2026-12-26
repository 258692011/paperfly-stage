package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.OutputChoice;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class OutputPreferencesTest {
    private final UUID first = new UUID(0, 1);
    private final UUID second = new UUID(0, 2);
    private final AtomicReference<String> data = new AtomicReference<>();

    private OutputPreferences open() {
        return new OutputPreferences(data::get, data::set);
    }

    @Test public void legacySettingsRequireFirstConfirmationAndRemainIndependent() {
        OutputPreferences prefs = open();
        assertNull(prefs.get(first));
        assertNull(data.get());
        assertTrue(prefs.set(first, OutputChoice.AUTO));
        assertTrue(prefs.set(second, OutputChoice.HIGH_REFRESH));
        assertSame(OutputChoice.AUTO, open().get(first));
        assertSame(OutputChoice.HIGH_REFRESH, open().get(second));
        assertTrue(open().set(second, OutputChoice.SYSTEM));
        assertSame(OutputChoice.SYSTEM, open().get(second));
        assertSame(OutputChoice.AUTO, open().get(first));
        assertFalse(data.get().contains("displayId"));
        assertFalse(data.get().contains("modeId"));
    }

    @Test public void manualTimingPreservesFractionalRefreshAfterRestart() {
        OutputChoice timing = OutputChoice.manual(2560, 1440, 119.88f);
        assertTrue(open().set(first, timing));
        OutputChoice restored = open().get(first);
        assertEquals(timing, restored);
        assertEquals(timing.hashCode(), restored.hashCode());
        assertNotEquals(OutputChoice.manual(2560, 1440, 120f), restored);
        assertThrows(IllegalArgumentException.class, () -> OutputChoice.manual(0, 1440, 60f));
        assertThrows(IllegalArgumentException.class, () -> OutputChoice.manual(1920, 1080, Float.NaN));
    }

    @Test public void damagedOrFutureDataStaysUntouchedEvenWhenSelectingAnotherMonitor() throws Exception {
        OutputPreferences prefs = open();
        prefs.set(first, OutputChoice.AUTO);
        prefs.set(second, OutputChoice.manual(1920, 1080, 60f));
        String valid = data.get();
        JSONObject badRecord = new JSONObject(valid);
        badRecord.getJSONArray("profiles").getJSONObject(1).put("width", "1920");
        for (String raw : new String[] { "{", "{}", valid + "bad", badRecord.toString(),
                new JSONObject(valid).put("version", 2).toString(),
                valid.replace("MANUAL", "UNKNOWN") }) {
            data.set(raw);
            OutputPreferences guarded = open();
            assertNull(guarded.get(first));
            assertFalse(guarded.set(first, OutputChoice.SYSTEM));
            assertSame(OutputChoice.SYSTEM, guarded.get(first));
            assertEquals(raw, data.get());
        }
    }

    @Test public void unexpectedPreferenceTypeCannotBeOverwritten() {
        OutputPreferences guarded = new OutputPreferences(() -> { throw new ClassCastException(); },
                ignored -> fail("Must not overwrite a different preference type"));
        assertFalse(guarded.set(first, OutputChoice.SYSTEM));
    }

    @Test public void retryAfterFailedSaveRetainsSessionChoices() {
        OutputPreferences prefs = new OutputPreferences(data::get, value -> {
            if (data.get() == null) throw new IllegalStateException("Write unavailable");
            data.set(value);
        });
        assertFalse(prefs.set(first, OutputChoice.AUTO));
        assertSame(OutputChoice.AUTO, prefs.get(first));
        data.set("");
        assertTrue(prefs.set(second, OutputChoice.SYSTEM));
        assertSame(OutputChoice.AUTO, open().get(first));
        assertSame(OutputChoice.SYSTEM, open().get(second));
    }

    @Test public void onlyLeastRecentlyConfirmedProfileIsEvictedAtCapacity() {
        OutputPreferences prefs = open();
        for (int i = 1; i <= OutputPreferences.MAX_PROFILES; i++) {
            assertTrue(prefs.set(new UUID(0, i), OutputChoice.AUTO));
        }
        assertTrue(prefs.set(first, OutputChoice.SYSTEM));
        assertTrue(prefs.set(new UUID(1, 1), OutputChoice.HIGH_REFRESH));
        OutputPreferences reopened = open();
        assertSame(OutputChoice.SYSTEM, reopened.get(first));
        assertNull(reopened.get(second));
        assertSame(OutputChoice.HIGH_REFRESH, reopened.get(new UUID(1, 1)));
    }

    @Test public void energySavingDoesNotReplaceAConfirmedMonitorProfile() {
        OutputPreferences prefs = open();
        OutputChoice manual = OutputChoice.manual(2560, 1440, 119.88f);
        assertTrue(prefs.set(first, manual));
        String original = data.get();
        assertFalse(prefs.set(first, OutputChoice.ECO));
        assertEquals(original, data.get());
        assertEquals(manual, prefs.get(first));
        assertEquals(manual, open().get(first));
    }

    @Test public void followingSystemAfterAnIgnoredModeStopsReplayOnTheNextConnection() {
        OutputChoice ignored = OutputChoice.manual(2560, 1440, 60f);
        assertTrue(open().set(first, ignored));
        assertTrue(open().set(second, OutputChoice.HIGH_REFRESH));
        OutputPreferences restored = open();
        assertEquals(ignored, restored.get(first));
        assertTrue(restored.set(first, OutputChoice.SYSTEM));
        OutputPreferences reconnected = open();
        assertSame(OutputChoice.SYSTEM, reconnected.get(first));
        assertSame(OutputChoice.HIGH_REFRESH, reconnected.get(second));
    }
}
