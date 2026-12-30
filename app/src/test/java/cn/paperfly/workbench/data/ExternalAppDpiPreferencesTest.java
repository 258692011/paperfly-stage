package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.WindowPreferences;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ExternalAppDpiPreferencesTest {
    private static WindowPreferences.AppKey app(String pkg, int userId) {
        return new WindowPreferences.AppKey(pkg, userId);
    }

    @Test public void missingKeyMigratesToEmptyAndPersistsPerUserOverrides() {
        AtomicReference<String> stored = new AtomicReference<>();
        ExternalAppDpiPreferences prefs = new ExternalAppDpiPreferences(stored::get, stored::set);
        WindowPreferences.AppKey main = app("com.example.chat", 0);
        WindowPreferences.AppKey clone = app("com.example.chat", 999);

        assertEquals(ExternalAppDpiPreferences.UNSET, prefs.get(main));
        assertTrue(prefs.set(main, 240));
        assertTrue(prefs.set(clone, 360));

        ExternalAppDpiPreferences reloaded = new ExternalAppDpiPreferences(stored::get, stored::set);
        assertEquals(240, reloaded.get(main));
        assertEquals(360, reloaded.get(clone));
        assertEquals(ExternalAppDpiPreferences.UNSET, reloaded.get(app("com.example.other", 0)));

        assertTrue(reloaded.set(main, ExternalAppDpiPreferences.UNSET));
        ExternalAppDpiPreferences afterClear = new ExternalAppDpiPreferences(stored::get, stored::set);
        assertEquals(ExternalAppDpiPreferences.UNSET, afterClear.get(main));
        assertEquals(360, afterClear.get(clone));
    }

    @Test public void rejectsOutOfRangeDpiAndHandlesNullKeySafely() {
        AtomicReference<String> stored = new AtomicReference<>();
        ExternalAppDpiPreferences prefs = new ExternalAppDpiPreferences(stored::get, stored::set);
        WindowPreferences.AppKey app = app("com.example.reader", 0);

        assertEquals(ExternalAppDpiPreferences.UNSET, prefs.get(null));
        assertFalse(prefs.set(null, 240));
        assertThrows(IllegalArgumentException.class, () -> prefs.set(app, 99));
        assertThrows(IllegalArgumentException.class, () -> prefs.set(app, 641));
        assertThrows(IllegalArgumentException.class, () -> prefs.set(app, -160));
        assertTrue(prefs.set(app, ExternalAppDpiPreferences.MIN_DPI));
        assertTrue(prefs.set(app, ExternalAppDpiPreferences.MAX_DPI));
        assertEquals(ExternalAppDpiPreferences.MAX_DPI, prefs.get(app));
    }

    @Test public void protectsCorruptedAndFutureSchemasWhileHonoringSessionEdits() {
        String[] protectedPayloads = {
                "{not-json",
                "{\"version\":2,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240}]} trailing",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":99}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240.5}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":-1,\"dpi\":240}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240},"
                        + "{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":320}]}"
        };
        WindowPreferences.AppKey app = app("com.example.a", 0);
        for (String payload : protectedPayloads) {
            AtomicReference<String> stored = new AtomicReference<>(payload);
            ExternalAppDpiPreferences prefs = new ExternalAppDpiPreferences(stored::get, stored::set);
            assertEquals(ExternalAppDpiPreferences.UNSET, prefs.get(app));
            assertFalse(prefs.set(app, 280));
            assertEquals(280, prefs.get(app));
            assertEquals(payload, stored.get());
        }

        // Wrong preference value type (ClassCastException on read) is also protected.
        AtomicBoolean wrote = new AtomicBoolean();
        ExternalAppDpiPreferences wrongType = new ExternalAppDpiPreferences(
                () -> { throw new ClassCastException("int stored in string key"); },
                v -> wrote.set(true));
        assertEquals(ExternalAppDpiPreferences.UNSET, wrongType.get(app));
        assertFalse(wrongType.set(app, 300));
        assertEquals(300, wrongType.get(app));
        assertFalse(wrote.get());
    }

    @Test public void retriesPersistenceAfterTransientWriteFailure() {
        AtomicReference<String> stored = new AtomicReference<>();
        AtomicBoolean failNext = new AtomicBoolean(true);
        ExternalAppDpiPreferences prefs = new ExternalAppDpiPreferences(stored::get, value -> {
            if (failNext.get()) throw new IllegalStateException("disk busy");
            stored.set(value);
        });
        WindowPreferences.AppKey app = app("com.example.video", 0);

        assertFalse(prefs.set(app, 260));
        assertEquals(260, prefs.get(app));
        assertNull(stored.get());

        failNext.set(false);
        assertTrue(prefs.set(app, 300));
        ExternalAppDpiPreferences reloaded = new ExternalAppDpiPreferences(stored::get, stored::set);
        assertEquals(300, reloaded.get(app));
    }
}
