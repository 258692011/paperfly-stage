package cn.paperfly.workbench;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.TextView;
import cn.paperfly.workbench.external.ExternalDisplayMonitor;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalDisplayPreferences;
import cn.paperfly.workbench.external.ExternalStagePresentation;
import cn.paperfly.workbench.model.OutputChoice;

/** Owns the window's mode vote for the lifetime of one Presentation, independent of relayout. */
final class ExternalOutputController {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final StageExternalPresenter.Host host;
    private final ExternalDisplayPreferences prefs;
    private final ExternalStagePresentation presentation;
    private final ExternalDisplayMonitor monitor;
    private final Runnable check = this::checkDisplay;
    private final DisplayInfo baseline;
    private DisplayInfo actual;
    private OutputChoice selected = OutputChoice.SYSTEM;
    private ExternalOutputTrial trial;
    private WorkbenchDialog confirm, picker;
    private TextView status;
    private boolean userSelection;
    private boolean verified;
    private boolean closed;

    ExternalOutputController(Activity activity, StageExternalPresenter.Host host,
            ExternalDisplayPreferences prefs, ExternalStagePresentation presentation,
            ExternalDisplayMonitor monitor, DisplayInfo info) {
        this.activity = activity;
        this.host = host;
        this.prefs = prefs;
        this.presentation = presentation;
        this.monitor = monitor;
        baseline = actual = info;
    }

    void start() {
        OutputChoice saved = prefs.outputChoice(actual);
        if (saved == OutputChoice.SYSTEM) return;
        select(saved == null ? OutputChoice.AUTO : saved, false, saved != null);
    }

    void showPicker(boolean local, Runnable back) {
        if (closed || !host.isForeground() || host.modalOpen()) return;
        if (trial != null) {
            host.notice("正在等待显示器切换，请稍候");
            return;
        }
        picker = ExternalOutputPanel.create(activity, actual, baseline, selected,
                choice -> select(choice, true, false), back);
        host.showDialog(picker, local);
    }

    private void select(OutputChoice choice, boolean user, boolean confirmed) {
        if (closed || trial != null || !host.isForeground()) return;
        userSelection = user;
        verified = false;
        trial = new ExternalOutputTrial(baseline, actual, choice, confirmed, SystemClock.uptimeMillis());
        if (!trial.available()) {
            trial = null;
            if (user || confirmed) host.notice("当前接口未提供该档位，已保留实际输出");
            return;
        }
        host.cancelStageTouches();
        if (!apply(trial.target)) {
            restore("系统未接受显示模式，已请求恢复原输出");
            return;
        }
        // Let a released vote settle before the first verification.
        if (choice.kind == OutputChoice.Kind.SYSTEM && selected != OutputChoice.SYSTEM) {
            main.postDelayed(check, 800L);
        } else {
            evaluate(false);
            if (trial != null && user && confirm == null) {
                host.notice("正在请求 " + ExternalOutputPanel.modeSignal(trial.target));
            }
        }
    }

    private boolean apply(DisplayModeInfo target) {
        try {
            presentation.updateDisplayMode(target == null ? 0 : target.modeId,
                    target == null ? 0f : target.refreshRate);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    void onDisplayChanged(DisplayInfo info) {
        if (closed || actual.displayId != info.displayId) return;
        boolean newSignal = actual.activeModeId != info.activeModeId
                || actual.signalWidth != info.signalWidth || actual.signalHeight != info.signalHeight
                || Math.abs(actual.refreshRate - info.refreshRate) >= .5f
                || !actual.supportedModes.equals(info.supportedModes);
        actual = info;
        if (trial != null) evaluate(false);
        else if (newSignal && picker != null && picker.isShowing()) {
            picker.dismiss();
            host.notice("显示器输出已改变，请重新选择");
        }
    }

    private void checkDisplay() {
        if (closed || trial == null) return;
        if (confirm == null) {
            // A few drivers omit the first display-change notification. Re-read once
            // before the apply deadline, without polling the device during a countdown.
            verified = true;
            monitor.refresh();
        }
        if (trial != null) evaluate(false);
    }

    private void evaluate(boolean keep) {
        if (trial == null || closed) return;
        main.removeCallbacks(check);
        long now = SystemClock.uptimeMillis();
        switch (trial.observe(actual, now, keep)) {
            case APPLYING:
                main.postDelayed(check, verified ? trial.remaining(now) : Math.min(1200L, trial.remaining(now)));
                break;
            case CONFIRMING:
                if (confirm == null) {
                    if (!host.isForeground() || host.modalOpen()) {
                        restore("已请求恢复原输出");
                        return;
                    }
                    showConfirmation();
                }
                long left = trial.remaining(now);
                status.setText(activity.getString(R.string.stage_confirm_output, actual.signalLabel(),
                        (left + 999) / 1000));
                main.postDelayed(check, Math.min(1000L, left));
                break;
            case KEEP:
                selected = trial.choice;
                boolean report = userSelection || confirm != null;
                boolean saved = !report || prefs.setOutputChoice(baseline, selected);
                finishTrial();
                if (!saved) host.notice("无法写入显示偏好，本次调整仅当前会话生效");
                else if (report) host.notice("当前输出 " + actual.signalLabel());
                break;
            case RESTORE:
                restore(confirm == null ? "系统未切到目标档位，已请求恢复原输出" : "未保留更改，已请求恢复原输出");
                break;
        }
    }

    private void showConfirmation() {
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "保留此显示模式？", null, 390).panelSurface();
        confirm = dialog;
        status = WorkbenchUi.text(dialog.getContext(), "", 14, WorkbenchUi.INK);
        status.setLineSpacing(0f, 1.25f);
        dialog.body.addView(status);
        dialog.action("恢复原输出", false, () -> {
            if (confirm == dialog) restore("已请求恢复原输出");
        });
        dialog.action("保留", true, () -> {
            if (confirm != dialog) return;
            monitor.refresh();
            if (confirm == dialog) evaluate(true);
        });
        // StageActivity defers loading live app surfaces while its stage menu is open.
        // This decision belongs only to the phone, so do not block the new external frame.
        dialog.preferHostSurface();
        dialog.setOnDismissListener(ignored -> {
            if (confirm == dialog) restore("已请求恢复原输出");
        });
        dialog.show();
    }

    boolean handleBack() {
        if (confirm == null) return false;
        confirm.dismiss();
        return true;
    }

    private void restore(String message) {
        if (trial == null || closed) return;
        DisplayModeInfo previous = trial.restoreMode(actual);
        finishTrial();
        if (!apply(previous)) apply(null);
        if (host.isForeground()) host.notice(message);
    }

    private void finishTrial() {
        main.removeCallbacks(check);
        trial = null;
        WorkbenchDialog old = confirm;
        confirm = null;
        status = null;
        if (old != null && old.isShowing()) old.dismiss();
    }

    void close() {
        closed = true;
        finishTrial();
        if (picker != null && picker.isShowing()) picker.dismiss();
        picker = null;
    }
}
