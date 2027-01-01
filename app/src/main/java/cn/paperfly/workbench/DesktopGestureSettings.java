package cn.paperfly.workbench;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import cn.paperfly.workbench.data.WorkspacePersistence;
import cn.paperfly.workbench.model.DesktopGestures;
import cn.paperfly.workbench.model.DesktopGestures.Scope;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Preference changes and shell reconnects share one ordered, short-lived IPC worker. */
final class DesktopGestureSettings {
    private static final Binder OWNER = new Binder();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());
    private static final DesktopGestureState STATE = new DesktopGestureState();

    static void disconnected() {
        STATE.disconnected();
    }

    static void takeEntry(String ticket, java.util.function.Consumer<String> result) {
        WORKER.execute(() -> {
            IWorkbenchService service = BridgeState.readyFrom(BridgeSource.SHELL) ? BridgeState.service() : null;
            String component = null;
            try {
                if (service != null) component = service.takeGestureEntry(ticket, OWNER);
            } catch (Exception | LinkageError ignored) {
                // A disconnected or older helper can still follow the ordinary launcher route.
            }
            String target = component;
            MAIN.post(() -> result.accept(target));
        });
    }

    static void attached(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        int generation = STATE.beginAttach();
        MAIN.post(() -> {
            if (!STATE.isCurrent(generation)) return;
            WorkspacePersistence.get(app).library(library -> {
                if (!STATE.isCurrent(generation)) return;
                if (library.desktopGestures != DesktopGestures.OFF) {
                    apply(app, library.desktopGestures, false, generation);
                } else {
                    STATE.finishNoop(generation);
                }
            }, ignored -> STATE.finishNoop(generation));
        });
    }

    private static boolean configure(IWorkbenchService service, DesktopGestures mode) {
        try {
            if (mode.pinchScope == Scope.GLOBAL)
                return service.setGlobalPinchGesture(mode.three, mode.corner, mode.cornerScope == Scope.GLOBAL, OWNER);
            if (mode.cornerScope == Scope.GLOBAL)
                return service.setGlobalCornerGesture(mode.three, mode.pinch, OWNER);
            return service.setDesktopEntryGestures(mode.three, mode.corner, mode.pinch, OWNER);
        } catch (Exception unavailable) {
            return false;
        }
    }

    private static void apply(Context app, DesktopGestures mode, boolean feedback, int generation) {
        IWorkbenchService service = BridgeState.readyFrom(BridgeSource.SHELL) ? BridgeState.service() : null;
        IBinder binder = service == null ? null : service.asBinder();
        WORKER.execute(() -> {
            if (!STATE.isCurrent(generation)) return;
            DesktopGestures candidate = mode;
            boolean ok = service != null && configure(service, candidate);
            while (!ok && service != null && candidate.hasGlobal()) {
                if (!STATE.isCurrent(generation)) return;
                candidate = candidate.narrowerScope();
                ok = configure(service, candidate);
            }
            IWorkbenchService current = BridgeState.readyFrom(BridgeSource.SHELL) ? BridgeState.service() : null;
            boolean sameHelper = binder != null && current != null && current.asBinder() == binder;
            if (!STATE.finishApply(generation, sameHelper, ok, candidate)) return;
            if (feedback) {
                boolean appliedOk = ok && sameHelper;
                String result = mode == DesktopGestures.OFF
                        ? (appliedOk || service == null ? "快捷手势已关闭" : "关闭结果未确认，请重新激活")
                        : !appliedOk ? "偏好已保存，当前设备或连接不支持所选手势"
                        : candidate != mode ? DesktopGestureState.fallbackMessage(candidate)
                        : mode.hasGlobal() ? "已开启全局手势，可在普通应用中试用" : "已开启，请回到系统桌面试用";
                MAIN.post(() -> {
                    if (STATE.isCurrent(generation)) Toast.makeText(app, result, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    static String summary(DesktopGestures mode) {
        return STATE.summary(mode, BridgeState.readyFrom(BridgeSource.SHELL));
    }

    private static WorkbenchUi.Choices scope(WorkbenchDialog dialog, String label, String hint, Scope current,
                                      boolean connected) {
        Context c = dialog.getContext();
        int pad = WorkbenchUi.dp(c, 4);
        LinearLayout heading = new LinearLayout(c);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        heading.setPadding(pad, pad, pad, pad);
        heading.addView(WorkbenchUi.text(c, label, 16, WorkbenchUi.INK));
        TextView description = WorkbenchUi.text(c, hint, 13, WorkbenchUi.MUTED);
        description.setPadding(WorkbenchUi.dp(c, 12), 0, 0, 0);
        heading.addView(description, new LinearLayout.LayoutParams(0, -2, 1));
        dialog.body.addView(heading);
        WorkbenchUi.Choices group = new WorkbenchUi.Choices(c,
                new String[]{"关闭", "仅桌面", "全局"}, current.ordinal());
        group.setContentDescription(label + "生效范围");
        if (!connected) {
            group.getChildAt(1).setEnabled(current != Scope.OFF);
            group.getChildAt(2).setEnabled(current == Scope.GLOBAL);
        }
        dialog.body.addView(group);
        return group;
    }

    static WorkbenchDialog panel(android.app.Activity activity, DesktopGestures mode) {
        Context app = activity.getApplicationContext();
        boolean connected = Build.VERSION.SDK_INT >= 33 && BridgeState.readyFrom(BridgeSource.SHELL);
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "桌面快捷手势", null, 520).panelSurface();
        Context c = dialog.getContext();
        dialog.body.addView(WorkbenchUi.text(c, connected
                ? "全局识别会读取应用内触摸，可能增加耗电或与其他手势冲突。"
                : "需要 Android 13 以上系统及无线或 USB 调试激活。部分设备不支持。", 13, WorkbenchUi.MUTED));
        WorkbenchUi.Choices corner = scope(dialog, "右下角内滑", "向屏幕中心斜滑。在应用内，请从右下角往左、往上各约一指宽处起滑，避开屏幕边缘和导航条。", mode.cornerScope, connected);
        WorkbenchUi.Choices pinch = scope(dialog, "四指捏合", "张开四指，同时向内收拢约三分之一", mode.pinchScope, connected);
        TextView warning = WorkbenchUi.text(c, "全局手势会将普通全屏应用带到工作台主位。锁屏、键盘弹出或窗口受保护时暂停，不保存触摸轨迹。\n"
                + "工作台进程退出后手势会停止。重新打开工作台并确认无线或 USB 调试已连接，系统会尝试恢复已保存的手势。", 13, WorkbenchUi.MUTED);
        int pad = WorkbenchUi.dp(c, 8);
        warning.setPadding(pad, pad, pad, pad);
        warning.setLineSpacing(WorkbenchUi.dp(c, 3), 1f);
        dialog.body.addView(warning);
        dialog.divider();
        Switch three = dialog.switchRow(WorkbenchIcon.Kind.SHORTCUT, "三指上滑",
                "仅在桌面生效，三指同时向上滑动", mode.three, null);
        three.setEnabled(connected || mode.three);
        Runnable update = () -> {
            DesktopGestures choice = DesktopGestures.of(three.isChecked(), Scope.values()[corner.selected()], Scope.values()[pinch.selected()]);
            WorkspacePersistence.get(app).setDesktopGestures(choice, saved -> {
                apply(app, saved.desktopGestures, true, STATE.beginApply());
            }, message -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
        };
        corner.onChange(update);
        pinch.onChange(update);
        three.setOnCheckedChangeListener((button, checked) -> update.run());
        return dialog;
    }
}
