package cn.paperfly.workbench.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import cn.paperfly.workbench.model.AppDpiOverride;
import cn.paperfly.workbench.model.WindowPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Per-app local DPI overrides keyed by (packageName, userId), strictly separated from external
 * display settings and saved workspace combinations.
 *
 * <p>All disk I/O runs on a dedicated serial background executor using verified temp-write,
 * {@code fsync}, and atomic replace, keeping layout/render paths allocation-free and non-blocking
 * while ensuring failed writes are detected and never leak into subsequent saves of other apps.
 */
public final class LocalAppDpiPreferences {
    public enum SaveStatus {
        SAVED,
        PROTECTED_DATA,
        WRITE_FAILED
    }

    interface Storage {
        String read() throws IOException;
        void write(String document) throws IOException;
    }

    private static final String FILE_NAME = "local_app_dpi.json";
    private static final int VERSION = 1;
    private static LocalAppDpiPreferences instance;

    private final Storage storage;
    private final Executor ioExecutor;
    private final Executor callbackExecutor;
    private final Object lock = new Object();
    private final LinkedHashMap<WindowPreferences.AppKey, AppDpiOverride> persisted = new LinkedHashMap<>();
    private final LinkedHashMap<WindowPreferences.AppKey, AppDpiOverride> sessionOverrides = new LinkedHashMap<>();
    private final LinkedHashMap<WindowPreferences.AppKey, Long> latestTokens = new LinkedHashMap<>();
    private long nextToken;
    private boolean loaded;
    private boolean preloadScheduled;
    private boolean protectedData;

    public static synchronized LocalAppDpiPreferences get(Context context) {
        if (instance == null) {
            Context app = context.getApplicationContext();
            Handler main = new Handler(Looper.getMainLooper());
            instance = new LocalAppDpiPreferences(
                    new VerifiedFileStorage(app::getFilesDir),
                    Executors.newSingleThreadExecutor(),
                    main::post);
        }
        return instance;
    }

    LocalAppDpiPreferences(Storage storage, Executor ioExecutor, Executor callbackExecutor) {
        this.storage = storage;
        this.ioExecutor = ioExecutor;
        this.callbackExecutor = callbackExecutor;
    }

    /** Schedules background preload once. Never performs disk or directory I/O on the calling thread. */
    public void preload(Runnable onOverridesLoaded) {
        synchronized (lock) {
            if (loaded) {
                if (!persisted.isEmpty() && onOverridesLoaded != null) {
                    callbackExecutor.execute(onOverridesLoaded);
                }
                return;
            }
            if (preloadScheduled && onOverridesLoaded == null) return;
            preloadScheduled = true;
        }
        ioExecutor.execute(() -> {
            boolean hasPersisted = ensureLoadedOnIo();
            if (hasPersisted && onOverridesLoaded != null) {
                callbackExecutor.execute(onOverridesLoaded);
            }
        });
    }

    /**
     * Non-blocking O(1) memory lookup safe for layout/canvas planning paths.
     * Call {@link #preload(Runnable)} during startup to populate persisted overrides off the UI thread.
     */
    public AppDpiOverride get(WindowPreferences.AppKey key) {
        if (key == null) return AppDpiOverride.DEFAULT;
        synchronized (lock) {
            if (sessionOverrides.isEmpty() && persisted.isEmpty()) return AppDpiOverride.DEFAULT;
            AppDpiOverride session = sessionOverrides.get(key);
            if (session != null) return session;
            AppDpiOverride saved = persisted.get(key);
            return saved == null ? AppDpiOverride.DEFAULT : saved;
        }
    }

    public AppDpiOverride get(String packageName, int userId) {
        synchronized (lock) {
            if (sessionOverrides.isEmpty() && persisted.isEmpty()) return AppDpiOverride.DEFAULT;
        }
        return get(appKey(packageName, userId));
    }

    /**
     * Applies the override immediately in memory for the current session and serializes persistence
     * on the background I/O queue. Only advances the persisted snapshot after verified disk commit.
     */
    public void set(WindowPreferences.AppKey key, AppDpiOverride override, Consumer<SaveStatus> onResult) {
        if (key == null) {
            if (onResult != null) callbackExecutor.execute(() -> onResult.accept(SaveStatus.WRITE_FAILED));
            return;
        }
        AppDpiOverride normalized = override == null ? AppDpiOverride.DEFAULT : override;
        final long token;
        synchronized (lock) {
            token = ++nextToken;
            sessionOverrides.put(key, normalized);
            latestTokens.put(key, token);
        }
        ioExecutor.execute(() -> {
            ensureLoadedOnIo();
            LinkedHashMap<WindowPreferences.AppKey, AppDpiOverride> candidate;
            synchronized (lock) {
                if (protectedData) {
                    notifyStatus(onResult, SaveStatus.PROTECTED_DATA);
                    return;
                }
                candidate = new LinkedHashMap<>(persisted);
            }
            if (normalized.isDefault()) candidate.remove(key);
            else candidate.put(key, normalized);
            try {
                String encoded = encode(candidate);
                storage.write(encoded);
                synchronized (lock) {
                    if (normalized.isDefault()) persisted.remove(key);
                    else persisted.put(key, normalized);
                    Long latest = latestTokens.get(key);
                    if (latest != null && latest == token) {
                        sessionOverrides.remove(key);
                        latestTokens.remove(key);
                    }
                }
                notifyStatus(onResult, SaveStatus.SAVED);
            } catch (IOException | JSONException | RuntimeException failed) {
                notifyStatus(onResult, SaveStatus.WRITE_FAILED);
            }
        });
    }

    public void set(String packageName, int userId, AppDpiOverride override, Consumer<SaveStatus> onResult) {
        set(appKey(packageName, userId), override, onResult);
    }

    private void notifyStatus(Consumer<SaveStatus> onResult, SaveStatus status) {
        if (onResult != null) callbackExecutor.execute(() -> onResult.accept(status));
    }

    private boolean ensureLoadedOnIo() {
        synchronized (lock) {
            if (loaded) return !persisted.isEmpty();
        }
        LinkedHashMap<WindowPreferences.AppKey, AppDpiOverride> decoded = new LinkedHashMap<>();
        boolean damaged = false;
        try {
            String raw = storage.read();
            if (raw != null) {
                decode(raw, decoded);
            }
        } catch (IOException | JSONException | RuntimeException error) {
            decoded.clear();
            damaged = true;
        }
        synchronized (lock) {
            if (!loaded) {
                loaded = true;
                protectedData = damaged;
                if (!damaged) persisted.putAll(decoded);
            }
            return !persisted.isEmpty();
        }
    }

    private static String encode(Map<WindowPreferences.AppKey, AppDpiOverride> entries) throws JSONException {
        JSONArray items = new JSONArray();
        for (Map.Entry<WindowPreferences.AppKey, AppDpiOverride> entry : entries.entrySet()) {
            WindowPreferences.AppKey app = entry.getKey();
            AppDpiOverride value = entry.getValue();
            JSONObject item = new JSONObject()
                    .put("package", app.packageName())
                    .put("userId", app.userId());
            if (value.hasCustomDpi()) item.put("dpi", value.customDpi);
            else item.put("preset", value.preset.key);
            items.put(item);
        }
        return new JSONObject().put("version", VERSION).put("apps", items).toString();
    }

    private static void decode(String raw, Map<WindowPreferences.AppKey, AppDpiOverride> out) throws JSONException {
        JSONTokener input = new JSONTokener(raw);
        Object parsed = input.nextValue();
        if (!(parsed instanceof JSONObject root) || input.nextClean() != 0
                || !Integer.valueOf(VERSION).equals(root.get("version"))) {
            throw new JSONException("Unsupported local app DPI schema");
        }
        JSONArray items = root.getJSONArray("apps");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            Object rawPkg = item.get("package");
            Object rawUser = item.get("userId");
            if (!(rawPkg instanceof String pkg) || !(rawUser instanceof Integer userId)) {
                throw new JSONException("Invalid local app DPI identity");
            }
            WindowPreferences.AppKey key = new WindowPreferences.AppKey(pkg, userId);
            if (out.containsKey(key)) throw new JSONException("Duplicate local app DPI entry");
            boolean hasDpi = item.has("dpi");
            boolean hasPreset = item.has("preset");
            if (hasDpi == hasPreset) throw new JSONException("Entry must define exactly one of dpi or preset");
            AppDpiOverride value;
            if (hasDpi) {
                Object rawDpi = item.get("dpi");
                if (!(rawDpi instanceof Integer dpi) || !AppDpiOverride.isValidCustomDpi(dpi)) {
                    throw new JSONException("Invalid local app custom DPI");
                }
                value = AppDpiOverride.ofCustomDpi(dpi);
            } else {
                Object rawPreset = item.get("preset");
                if (!(rawPreset instanceof String presetKey)) {
                    throw new JSONException("Invalid local app DPI preset");
                }
                AppDpiOverride.Preset preset = AppDpiOverride.Preset.fromKey(presetKey);
                if (preset == null || preset == AppDpiOverride.Preset.AUTO) {
                    throw new JSONException("Invalid local app DPI preset value");
                }
                value = AppDpiOverride.ofPreset(preset);
            }
            out.put(key, value);
        }
    }

    private static WindowPreferences.AppKey appKey(String packageName, int userId) {
        if (packageName == null || packageName.isEmpty() || userId < 0) return null;
        try {
            return new WindowPreferences.AppKey(packageName, userId);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Lazy-initialized file storage whose write path throws {@link IOException} on any sync, close,
     * or rename failure instead of silently succeeding.
     */
    static final class VerifiedFileStorage implements Storage {
        private final Supplier<File> dirSupplier;
        private File targetFile;
        private File tempFile;

        VerifiedFileStorage(Supplier<File> dirSupplier) {
            this.dirSupplier = dirSupplier;
        }

        private void resolveFiles() throws IOException {
            if (targetFile != null) return;
            File dir = dirSupplier.get();
            if (dir == null) throw new IOException("Storage directory unavailable");
            targetFile = new File(dir, FILE_NAME);
            tempFile = new File(dir, FILE_NAME + ".tmp");
        }

        @Override public String read() throws IOException {
            resolveFiles();
            if (!targetFile.exists()) return null;
            return new String(Files.readAllBytes(targetFile.toPath()), StandardCharsets.UTF_8);
        }

        @Override public void write(String document) throws IOException {
            resolveFiles();
            byte[] bytes = document.getBytes(StandardCharsets.UTF_8);
            try {
                try (FileOutputStream stream = new FileOutputStream(tempFile)) {
                    stream.write(bytes);
                    stream.flush();
                    stream.getFD().sync();
                }
                try {
                    Files.move(tempFile.toPath(), targetFile.toPath(),
                            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(tempFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | RuntimeException error) {
                try {
                    Files.deleteIfExists(tempFile.toPath());
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp file.
                }
                if (error instanceof IOException io) throw io;
                throw new IOException("Local app DPI write failed", error);
            }
        }
    }
}
