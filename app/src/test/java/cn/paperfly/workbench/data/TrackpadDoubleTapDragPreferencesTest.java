package cn.paperfly.workbench.data;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrackpadDoubleTapDragPreferencesTest {
    private final AtomicReference<String> data = new AtomicReference<>();

    private TrackpadDoubleTapDragPreferences open() {
        return new TrackpadDoubleTapDragPreferences(data::get, data::set);
    }

    @Test public void legacySettingsDefaultToEnabledAndSelectionsSurviveRestart() {
        assertTrue(open().enabled());
        assertNull(data.get());

        TrackpadDoubleTapDragPreferences prefs = open();
        assertTrue(prefs.select(false));
        assertFalse(prefs.enabled());
        assertEquals("1:off", data.get());
        assertFalse(open().enabled());

        assertTrue(open().select(true));
        assertEquals("1:on", data.get());
        assertTrue(open().enabled());
    }

    @Test public void damagedAndFutureDataStayProtectedWithSessionOnlyChanges() {
        for (String raw : new String[]{"", "on", "off", "1:", "1:true", "1:false", "2:on", "2:off"}) {
            data.set(raw);
            TrackpadDoubleTapDragPreferences prefs = open();
            assertTrue(prefs.enabled());
            assertFalse(prefs.select(false));
            assertFalse(prefs.enabled());
            assertEquals(raw, data.get());
            assertTrue(open().enabled());
        }
        TrackpadDoubleTapDragPreferences wrongType = new TrackpadDoubleTapDragPreferences(
                () -> { throw new ClassCastException(); }, ignored -> fail());
        assertTrue(wrongType.enabled());
        assertFalse(wrongType.select(false));
        assertFalse(wrongType.enabled());
    }

    @Test public void failedWritePreservesOriginalDataAndAllowsRetry() {
        data.set("1:on");
        boolean[] failWrite = { true };
        TrackpadDoubleTapDragPreferences prefs = new TrackpadDoubleTapDragPreferences(data::get, value -> {
            if (failWrite[0]) throw new IllegalStateException("disk busy");
            data.set(value);
        });
        assertTrue(prefs.enabled());
        assertFalse(prefs.select(false));
        assertFalse(prefs.enabled());
        assertEquals("1:on", data.get());

        failWrite[0] = false;
        assertTrue(prefs.select(false));
        assertEquals("1:off", data.get());
        assertFalse(open().enabled());
    }
}
