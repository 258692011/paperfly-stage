package cn.paperfly.workbench;

import android.hardware.display.VirtualDisplayConfig;
import android.os.RemoteException;
import android.util.Log;
import java.lang.reflect.Proxy;
import java.util.concurrent.Executor;

/** One listener per player display. Each instance is scoped to the session that created it. */
final class LiveBrightness {
    private final IStageSession client;
    private volatile int displayId = -1;

    LiveBrightness(IStageSession client) {
        this.client = client;
    }

    // Use the optional API 36 callback without requiring a newer compile SDK.
    @android.annotation.SuppressLint("PrivateApi") // Public in API 36, absent from compileSdk 34.
    boolean install(VirtualDisplayConfig.Builder builder) {
        try {
            Class<?> type = Class.forName("android.hardware.display.VirtualDisplayConfig$BrightnessListener");
            Object listener = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "onBrightnessChanged": send((float) args[0]); return null;
                            case "hashCode": return System.identityHashCode(proxy);
                            case "equals": return proxy == args[0];
                            case "toString": return "WorkbenchBrightness";
                            default: return null;
                        }
                    });
            builder.getClass().getMethod("setDefaultBrightness", float.class).invoke(builder, 0f);
            builder.getClass().getMethod("setBrightnessListener", Executor.class, type)
                    .invoke(builder, (Executor) Runnable::run, listener);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Log.i("WorkbenchLive", "Player brightness unavailable", failure);
            return false;
        }
    }

    void bind(int id) {
        displayId = id;
    }

    private void send(float value) {
        int id = displayId;
        if (id <= 0) return;
        try {
            client.onPlayerBrightness(id, value);
        } catch (RemoteException | RuntimeException ignored) {
            // Session death owns cleanup.
        }
    }
}
