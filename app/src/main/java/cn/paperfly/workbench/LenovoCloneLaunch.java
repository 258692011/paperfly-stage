package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/** ZUI otherwise replaces even an explicit --user launch with its user picker on the owner profile. */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
final class LenovoCloneLaunch {
    private LenovoCloneLaunch() {}

    // Only call after the engine has validated the requested user and public entry.
    static boolean shouldRoute(String manufacturer, int owner, int target, BooleanSupplier hasClone) {
        return "lenovo".equalsIgnoreCase(manufacturer) && target >= 0 && owner >= 0
                && (target != owner || hasClone.getAsBoolean());
    }

    // The flag is a separate ZUI Intent field. Neither am start -f nor Intent.toUri carries it.
    static void markUserSelected(Object intent) throws ReflectiveOperationException {
        Class<?> type = intent.getClass();
        int flag = type.getField("ZUI_FLAG_NO_NEED_CHECK_CLONE").getInt(null);
        type.getMethod("addZuiFlags", int.class).invoke(intent, flag);
    }

    static String callingPackage(int uid, String contextPackage) {
        // The root helper uses a system Context, whose package belongs to UID 1000.
        return uid == 0 ? "root" : contextPackage;
    }

    interface StartCall {
        int submit() throws ReflectiveOperationException;
    }

    /** Only a missing API before dispatch permits am fallback. Binder exceptions are wrapped in
     * InvocationTargetException and must propagate, as a start may already have been submitted. */
    static boolean tryStart(StartCall call) throws ReflectiveOperationException {
        int status;
        try {
            status = call.submit();
        } catch (NoSuchFieldException | NoSuchMethodException | ClassNotFoundException | IllegalAccessException missing) {
            return false;
        }
        // START_SUCCESS, START_TASK_TO_FRONT and START_DELIVERED_TO_TOP still need root verification.
        if (status == 0 || status == 2 || status == 3) return true;
        throw new IllegalStateException("系统未接受应用启动请求 (" + status + ")");
    }

    static int submit(Object manager, String contextPackage, ComponentName launcher,
            int user, int display, boolean additional) throws ReflectiveOperationException {
        Intent intent = Intent.makeMainActivity(launcher).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (additional) intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        markUserSelected(intent);
        ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(display);
        ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class)
                .invoke(options, LiveLaunchPolicy.WINDOWING_MODE_FULLSCREEN);
        Method start = manager.getClass().getMethod("startActivityAsUser",
                Class.forName("android.app.IApplicationThread"), String.class, String.class,
                Intent.class, String.class, IBinder.class, String.class, int.class, int.class,
                Class.forName("android.app.ProfilerInfo"), Bundle.class, int.class);
        String caller = callingPackage(Process.myUid(), contextPackage);
        return (int) start.invoke(manager, null, caller, null, intent, null, null, null,
                0, 0, null, options.toBundle(), user);
    }
}
