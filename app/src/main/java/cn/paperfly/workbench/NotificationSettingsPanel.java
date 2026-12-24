package cn.paperfly.workbench;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import cn.paperfly.workbench.model.NotificationTargets;
import cn.paperfly.workbench.model.NotificationTargets.Target;
import java.util.Map;
import java.util.function.Consumer;

/** Remains open across the two independent system grants. Settings never grant access themselves. */
final class NotificationSettingsPanel {
    static final int REQUEST_POST = 712;
    final WorkbenchDialog dialog;
    private final Activity host;
    private final ComponentName listener;
    private final Map<Target, String> windows;
    private final Consumer<NotificationTargets> save;
    private NotificationTargets choices;
    private boolean requested;

    NotificationSettingsPanel(Activity host, Map<Target, String> windows, NotificationTargets choices,
                              Consumer<NotificationTargets> save) {
        this.host = host;
        this.windows = windows;
        this.choices = choices;
        this.save = save;
        listener = new ComponentName(host, WorkbenchNotificationListener.class);
        dialog = new WorkbenchDialog(host, "通知跳转",
                "新消息会多一条静音通知。点「在工作台打开」回到已有窗口，原通知仍按系统方式打开。", 440).panelSurface();
        refresh();
    }

    void refresh() {
        dialog.body.removeAllViews();
        NotificationManager manager = host.getSystemService(NotificationManager.class);
        boolean access = manager.isNotificationListenerAccessGranted(listener);
        boolean enabled = manager.areNotificationsEnabled();
        NotificationChannel channel = manager.getNotificationChannel(WorkbenchNotificationListener.CHANNEL);
        boolean blocked = channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
        permission(access, "通知使用权", "允许工作台接收系统通知", this::accessSettings);
        permission(enabled && !blocked, "发送通知", enabled && blocked ? "开启「在工作台打开」通知类别" : "允许显示跳转入口",
                () -> postSettings(enabled && blocked));
        note("系统会授予全部通知的访问权限。工作台只为勾选的应用提供入口，不解析或保存消息正文。");
        dialog.divider();
        if (windows.isEmpty()) note("先把需要的应用加入工作台。");
        else note("每个应用只保留最新入口。同一应用有多个窗口时暂停跳转。");
        for (Map.Entry<Target, String> entry : windows.entrySet()) {
            Target target = entry.getKey();
            option(target, entry.getValue(), target.userId() == 0 ? "主应用" : "分身 · 用户 " + target.userId());
        }
        for (Target target : choices.enabled()) {
            if (!windows.containsKey(target)) option(target, target.packageName(),
                    (target.userId() == 0 ? "主应用" : "分身 · 用户 " + target.userId()) + " · 未在工作台打开");
        }
    }

    private void option(Target target, String title, String detail) {
        Switch toggle = dialog.switchRow(WorkbenchIcon.Kind.APPS, title, detail, choices.enabled().contains(target), null);
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            choices = choices.with(target, enabled);
            save.accept(choices);
        });
    }

    private void note(String text) {
        TextView label = WorkbenchUi.text(dialog.getContext(), text, 13, WorkbenchUi.MUTED);
        int h = WorkbenchUi.dp(host, 12), v = WorkbenchUi.dp(host, 6);
        label.setPadding(h, v, h, v);
        dialog.body.addView(label);
    }

    private void permission(boolean enabled, String title, String hint, Runnable open) {
        View row = WorkbenchUi.row(dialog.getContext(), enabled ? WorkbenchIcon.Kind.CHECK : WorkbenchIcon.Kind.SLIDERS,
                title, enabled ? "已允许 · 管理权限" : hint, true, false);
        dialog.body.addView(row);
        row.setOnClickListener(v -> open.run());
    }

    private void accessSettings() {
        if (Build.VERSION.SDK_INT >= 30 && open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString()))) return;
        if (!open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) settingsUnavailable();
    }

    private void postSettings(boolean channelBlocked) {
        if (Build.VERSION.SDK_INT >= 33 && !requested
                && host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requested = true;
            host.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST);
            return;
        }
        if (channelBlocked && open(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, host.getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, WorkbenchNotificationListener.CHANNEL))) return;
        if (!open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, host.getPackageName()))) settingsUnavailable();
    }

    private boolean open(Intent intent) {
        try { host.startActivity(intent); return true; }
        catch (RuntimeException unavailable) { return false; }
    }

    private void settingsUnavailable() {
        Toast.makeText(host, "请在系统设置中管理工作台的通知权限", Toast.LENGTH_LONG).show();
    }
}
