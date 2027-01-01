package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.Toast;
import cn.paperfly.workbench.data.WorkspacePersistence;
import cn.paperfly.workbench.model.ImeWidthCompatChoice;
import cn.paperfly.workbench.model.ReloadAppPolicy;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class StageSystemSettings {
    private StageSystemSettings() {}

    static void ime(WorkbenchDialog dialog, LinearLayout group, boolean divider, String pkg,
                    ImeWidthCompatChoice current, Consumer<ImeWidthCompatChoice> apply) {
        if (pkg.isEmpty()) {
            dialog.settingsRow(group, WorkbenchIcon.Kind.KEYBOARD, "输入法宽度兼容", null,
                    "未检测到", false, false, divider, false, null);
            return;
        }
        StageMorePanel.choices(dialog, group, "输入法宽度兼容", new String[]{"默认", "宽度对齐", "1:1"},
                current == null ? 0 : current.ordinal(), i -> apply.accept(ImeWidthCompatChoice.values()[i]), divider);
    }

    static WorkbenchDialog startup(Activity host, StageMenuNavigator.Parent parent) {
        WorkbenchDialog dialog = new WorkbenchDialog(host, "启动时加载", null, 420).panelSurface().backTo(parent);
        var store = WorkspacePersistence.get(host);
        var message = WorkbenchUi.text(dialog.getContext(), "正在读取…", 14, WorkbenchUi.MUTED);
        dialog.body.addView(message);
        store.library(library -> {
            if (!dialog.isShowing()) return;
            dialog.body.removeView(message);
            LinearLayout group = dialog.settingsCard();
            String[] labels = {"仅保留后台运行中", "每次从空白开始", "始终恢复上次工作台"};
            for (ReloadAppPolicy policy : ReloadAppPolicy.values()) {
                boolean selected = policy == library.reloadAppPolicy;
                dialog.settingsRow(group, selected ? WorkbenchIcon.Kind.CHECK : WorkbenchIcon.Kind.APPS,
                        labels[policy.ordinal()], null, null, selected, false, policy != ReloadAppPolicy.RESTORE_LAST,
                        false, () -> store.setReloadAppPolicy(policy, saved -> {
                            if (dialog.isShowing()) dialog.replaceWith(parent.reopen());
                        }, error -> Toast.makeText(host, error, Toast.LENGTH_LONG).show()));
            }
            dialog.fit();
        }, message::setText);
        return dialog;
    }

    static WorkbenchDialog support(Activity host, StageMenuNavigator.Parent parent, boolean external,
                                   Executor worker, Consumer<WorkbenchDialog> show) {
        String title = "诊断、更新与反馈";
        WorkbenchDialog dialog = new WorkbenchDialog(host, title, null, 420).panelSurface().backTo(parent);
        LinearLayout group = dialog.settingsCard();
        dialog.settingsRow(group, WorkbenchIcon.Kind.MEMORY, "诊断记录", null, null, false, true, true, true, () -> {
            WorkbenchDialog details = new WorkbenchDialog(host, "诊断记录", null, 460).panelSurface()
                    .backAction(title, () -> show.accept(support(host, parent, external, worker, show)));
            var text = WorkbenchUi.text(details.getContext(), "正在读取…", 13, WorkbenchUi.MUTED);
            details.body.addView(text);
            show.accept(details);
            worker.execute(() -> {
                String report = host.getSharedPreferences("workspace", Activity.MODE_PRIVATE)
                        .getString("last_stage_report", "尚无窗口记录。");
                host.runOnUiThread(() -> {
                    if (details.isShowing()) { text.setText(report); details.fit(); }
                });
            });
        });
        dialog.settingsRow(group, WorkbenchIcon.Kind.REFRESH, "软件更新", null,
                external ? "在手机上打开" : BuildConfig.VERSION_NAME,
                false, true, true, true, () -> host.startActivity(new Intent(host, SoftwareUpdateActivity.class)));
        dialog.settingsRow(group, WorkbenchIcon.Kind.SHORTCUT, "意见反馈", null,
                external ? "在手机上打开" : null, false, true, false, true, () -> {
            try {
                host.startActivity(BuildConfig.FEEDBACK_ORIGIN.isEmpty()
                        ? new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/businiaoyo/paperfly-stage/issues/new/choose"))
                        : new Intent(host, FeedbackActivity.class));
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(host, "无法打开反馈页面", Toast.LENGTH_SHORT).show();
            }
        });
        return dialog;
    }
}
