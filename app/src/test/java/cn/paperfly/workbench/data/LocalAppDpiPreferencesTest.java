package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.AppDpiOverride;
import cn.paperfly.workbench.model.WindowPreferences;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LocalAppDpiPreferencesTest {
    private static final Executor DIRECT = Runnable::run;

    private static WindowPreferences.AppKey app(String pkg, int userId) {
        return new WindowPreferences.AppKey(pkg, userId);
    }

    private static final class FakeStorage implements LocalAppDpiPreferences.Storage {
        String document;
        IOException readError;
        IOException writeError;
        int readCount;
        int writeCount;

        @Override public String read() throws IOException {
            readCount++;
            if (readError != null) throw readError;
            return document;
        }

        @Override public void write(String next) throws IOException {
            writeCount++;
            if (writeError != null) throw writeError;
            document = next;
        }
    }

    private static final class ManualExecutor implements Executor {
        private final Queue<Runnable> queue = new ArrayDeque<>();

        @Override public void execute(Runnable command) {
            queue.add(command);
        }

        void runNext() {
            Runnable next = queue.poll();
            assertNotNull("Expected queued task", next);
            next.run();
        }

        void drain() {
            while (!queue.isEmpty()) queue.poll().run();
        }
    }

    @Test public void migratesMissingFileAndIsolatesMainAndCloneUsers() {
        FakeStorage storage = new FakeStorage();
        LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        WindowPreferences.AppKey main = app("com.tencent.mm", 0);
        WindowPreferences.AppKey clone = app("com.tencent.mm", 999);

        AtomicInteger loadedCallbacks = new AtomicInteger();
        prefs.preload(loadedCallbacks::incrementAndGet);
        assertEquals(0, loadedCallbacks.get());
        assertEquals(AppDpiOverride.DEFAULT, prefs.get(main));

        AtomicReference<LocalAppDpiPreferences.SaveStatus> status = new AtomicReference<>();
        prefs.set(main, AppDpiOverride.ofPreset(AppDpiOverride.Preset.SMALLER), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());
        prefs.set(clone, AppDpiOverride.ofCustomDpi(280), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());

        LocalAppDpiPreferences reloaded = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        reloaded.preload(loadedCallbacks::incrementAndGet);
        assertEquals(1, loadedCallbacks.get());
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.SMALLER), reloaded.get(main));
        assertEquals(AppDpiOverride.ofCustomDpi(280), reloaded.get(clone));
        assertEquals(AppDpiOverride.DEFAULT, reloaded.get(app("com.example.other", 0)));

        // Switching from preset to custom DPI and back to default stays mutually exclusive.
        reloaded.set(main, AppDpiOverride.ofCustomDpi(240), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());
        LocalAppDpiPreferences afterCustom = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        afterCustom.preload(null);
        assertEquals(AppDpiOverride.ofCustomDpi(240), afterCustom.get(main));

        afterCustom.set(main, AppDpiOverride.DEFAULT, status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());
        LocalAppDpiPreferences afterClear = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        afterClear.preload(null);
        assertEquals(AppDpiOverride.DEFAULT, afterClear.get(main));
        assertEquals(AppDpiOverride.ofCustomDpi(280), afterClear.get(clone));
    }

    @Test public void lookupNeverBlocksOnDiskIoAndPreloadRunsAsynchronously() {
        FakeStorage storage = new FakeStorage();
        storage.document = "{\"version\":1,\"apps\":[{\"package\":\"com.example.chat\",\"userId\":0,\"dpi\":260}]}";
        ManualExecutor io = new ManualExecutor();
        ManualExecutor main = new ManualExecutor();
        LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, io, main);
        WindowPreferences.AppKey key = app("com.example.chat", 0);

        // Calling get() before preload completes never touches storage on the calling thread.
        assertEquals(AppDpiOverride.DEFAULT, prefs.get(key));
        assertEquals(0, storage.readCount);

        AtomicBoolean notified = new AtomicBoolean();
        prefs.preload(() -> notified.set(true));
        assertEquals(0, storage.readCount);
        io.runNext();
        assertEquals(1, storage.readCount);
        assertEquals(AppDpiOverride.ofCustomDpi(260), prefs.get(key));
        assertFalse(notified.get());
        main.runNext();
        assertTrue(notified.get());
    }

    @Test public void handlesInvalidKeysSafely() {
        FakeStorage storage = new FakeStorage();
        LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        AtomicReference<LocalAppDpiPreferences.SaveStatus> status = new AtomicReference<>();

        assertEquals(AppDpiOverride.DEFAULT, prefs.get((WindowPreferences.AppKey) null));
        assertEquals(AppDpiOverride.DEFAULT, prefs.get("", 0));
        assertEquals(AppDpiOverride.DEFAULT, prefs.get("com.example.a", -1));

        prefs.set(null, AppDpiOverride.ofCustomDpi(240), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.WRITE_FAILED, status.get());
        prefs.set("", 0, AppDpiOverride.ofCustomDpi(240), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.WRITE_FAILED, status.get());
        prefs.set("com.example.a", -1, AppDpiOverride.ofCustomDpi(240), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.WRITE_FAILED, status.get());
        assertEquals(0, storage.writeCount);
    }

    @Test public void protectsCorruptedAndFutureSchemasWhileHonoringSessionEdits() {
        String[] protectedPayloads = {
                "{not-json",
                "{\"version\":2,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240}]} trailing",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":99}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240.5}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":-1,\"dpi\":240}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"preset\":\"auto\"}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"preset\":\"huge\"}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240,\"preset\":\"smaller\"}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0}]}",
                "{\"version\":1,\"apps\":[{\"package\":\"com.example.a\",\"userId\":0,\"dpi\":240},"
                        + "{\"package\":\"com.example.a\",\"userId\":0,\"preset\":\"larger\"}]}"
        };
        WindowPreferences.AppKey app = app("com.example.a", 0);
        for (String payload : protectedPayloads) {
            FakeStorage storage = new FakeStorage();
            storage.document = payload;
            LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
            prefs.preload(null);
            assertEquals(AppDpiOverride.DEFAULT, prefs.get(app));

            AtomicReference<LocalAppDpiPreferences.SaveStatus> status = new AtomicReference<>();
            prefs.set(app, AppDpiOverride.ofCustomDpi(300), status::set);
            assertEquals(LocalAppDpiPreferences.SaveStatus.PROTECTED_DATA, status.get());
            assertEquals(AppDpiOverride.ofCustomDpi(300), prefs.get(app));
            assertEquals(payload, storage.document);
            assertEquals(0, storage.writeCount);
        }

        FakeStorage unreadable = new FakeStorage();
        unreadable.readError = new IOException("storage permission error");
        LocalAppDpiPreferences unreadablePrefs = new LocalAppDpiPreferences(unreadable, DIRECT, DIRECT);
        AtomicReference<LocalAppDpiPreferences.SaveStatus> status = new AtomicReference<>();
        unreadablePrefs.set(app, AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.PROTECTED_DATA, status.get());
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), unreadablePrefs.get(app));
        assertEquals(0, unreadable.writeCount);
    }

    @Test public void isolatesFailedWritesFromOtherAppsAndRetriesCleanly() {
        FakeStorage storage = new FakeStorage();
        storage.writeError = new IOException("disk full");
        LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        WindowPreferences.AppKey failedApp = app("com.example.first", 0);
        WindowPreferences.AppKey otherApp = app("com.example.second", 0);
        AtomicReference<LocalAppDpiPreferences.SaveStatus> status = new AtomicReference<>();

        prefs.set(failedApp, AppDpiOverride.ofCustomDpi(220), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.WRITE_FAILED, status.get());
        assertEquals(AppDpiOverride.ofCustomDpi(220), prefs.get(failedApp));
        assertNull(storage.document);

        // Disk recovers; saving another app must NOT leak failedApp's unpersisted edit to disk.
        storage.writeError = null;
        prefs.set(otherApp, AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());

        LocalAppDpiPreferences reloaded = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        reloaded.preload(null);
        assertEquals(AppDpiOverride.DEFAULT, reloaded.get(failedApp));
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), reloaded.get(otherApp));

        // Explicit retry for failedApp succeeds and persists cleanly.
        prefs.set(failedApp, AppDpiOverride.ofCustomDpi(260), status::set);
        assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());
        LocalAppDpiPreferences afterRetry = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        afterRetry.preload(null);
        assertEquals(AppDpiOverride.ofCustomDpi(260), afterRetry.get(failedApp));
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), afterRetry.get(otherApp));
    }

    @Test public void rapidEditsPreserveLatestSessionChoiceAcrossQueuedIo() {
        FakeStorage storage = new FakeStorage();
        ManualExecutor io = new ManualExecutor();
        LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, io, DIRECT);
        WindowPreferences.AppKey key = app("com.example.rapid", 0);

        prefs.set(key, AppDpiOverride.ofPreset(AppDpiOverride.Preset.SMALLER), null);
        prefs.set(key, AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), null);

        // Completing the first queued write must not revert the newer in-memory session override.
        io.runNext();
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), prefs.get(key));

        io.drain();
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), prefs.get(key));
        LocalAppDpiPreferences reloaded = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
        reloaded.preload(null);
        assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.LARGER), reloaded.get(key));
    }

    @Test public void verifiedFileStorageDefersDirResolutionDetectsRenameFailureAndRecovers() throws IOException {
        File dir = Files.createTempDirectory("local-app-dpi-test").toFile();
        try {
            AtomicInteger dirCalls = new AtomicInteger();
            LocalAppDpiPreferences.VerifiedFileStorage storage = new LocalAppDpiPreferences.VerifiedFileStorage(() -> {
                dirCalls.incrementAndGet();
                return dir;
            });
            LocalAppDpiPreferences prefs = new LocalAppDpiPreferences(storage, DIRECT, DIRECT);
            WindowPreferences.AppKey failedApp = app("com.example.fail", 0);
            WindowPreferences.AppKey okApp = app("com.example.ok", 0);

            // Construction and pre-load lookup must not touch the filesystem or resolve filesDir.
            assertEquals(AppDpiOverride.DEFAULT, prefs.get(failedApp));
            assertEquals(0, dirCalls.get());

            // Preload on empty directory succeeds with no overrides.
            prefs.preload(null);
            assertEquals(1, dirCalls.get());

            // Block target path with a non-empty directory so atomic/fallback move genuinely fails.
            File blocker = new File(dir, "local_app_dpi.json");
            assertTrue(blocker.mkdir());
            File inside = new File(blocker, "nested");
            assertTrue(inside.createNewFile());

            AtomicReference<LocalAppDpiPreferences.SaveStatus> status = new AtomicReference<>();
            prefs.set(failedApp, AppDpiOverride.ofCustomDpi(250), status::set);
            assertEquals(LocalAppDpiPreferences.SaveStatus.WRITE_FAILED, status.get());
            assertEquals(AppDpiOverride.ofCustomDpi(250), prefs.get(failedApp));
            assertFalse(new File(dir, "local_app_dpi.json.tmp").exists());

            // Clear the blocker; saving okApp must commit cleanly without leaking failedApp.
            assertTrue(inside.delete());
            assertTrue(blocker.delete());
            prefs.set(okApp, AppDpiOverride.ofPreset(AppDpiOverride.Preset.SMALLER), status::set);
            assertEquals(LocalAppDpiPreferences.SaveStatus.SAVED, status.get());

            LocalAppDpiPreferences reloaded = new LocalAppDpiPreferences(
                    new LocalAppDpiPreferences.VerifiedFileStorage(() -> dir), DIRECT, DIRECT);
            reloaded.preload(null);
            assertEquals(AppDpiOverride.DEFAULT, reloaded.get(failedApp));
            assertEquals(AppDpiOverride.ofPreset(AppDpiOverride.Preset.SMALLER), reloaded.get(okApp));
        } finally {
            for (File child : dir.listFiles() == null ? new File[0] : dir.listFiles()) {
                if (child.isDirectory()) {
                    for (File nested : child.listFiles() == null ? new File[0] : child.listFiles()) nested.delete();
                }
                child.delete();
            }
            dir.delete();
        }
    }
}
