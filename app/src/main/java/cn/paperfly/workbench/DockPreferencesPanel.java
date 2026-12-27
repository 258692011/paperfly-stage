package cn.paperfly.workbench;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;
import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.WorkspaceOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Settings for the fixed shortcuts and the bottom Dock display policy, with live in-place toggles. */
final class DockPreferencesPanel {
    private final Activity activity;
    private final Supplier<WorkspaceOptions> options;
    private final Consumer<WorkspaceOptions> update;
    private final Consumer<Dialog> show;
    private final Function<String, String> label;
    private final DockFolderEditor folders;
    private final boolean parallel;
    private final View anchor;
    private final Runnable onBack;
    private final String backLabel;

    DockPreferencesPanel(Activity activity, Supplier<WorkspaceOptions> options,
                         Consumer<WorkspaceOptions> update, Consumer<Dialog> show,
                         Function<String, String> label, DockFolderEditor folders) {
        this(activity, options, update, show, label, folders, false, null, null, null);
    }

    DockPreferencesPanel(Activity activity, Supplier<WorkspaceOptions> options,
                         Consumer<WorkspaceOptions> update, Consumer<Dialog> show,
                         Function<String, String> label, DockFolderEditor folders,
                         boolean parallel) {
        this(activity, options, update, show, label, folders, parallel, null, null, null);
    }

    DockPreferencesPanel(Activity activity, Supplier<WorkspaceOptions> options,
                         Consumer<WorkspaceOptions> update, Consumer<Dialog> show,
                         Function<String, String> label, DockFolderEditor folders,
                         boolean parallel, View anchor, Runnable onBack) {
        this(activity, options, update, show, label, folders, parallel, anchor, onBack, "全部设置");
    }

    DockPreferencesPanel(Activity activity, Supplier<WorkspaceOptions> options,
                         Consumer<WorkspaceOptions> update, Consumer<Dialog> show,
                         Function<String, String> label, DockFolderEditor folders,
                         boolean parallel, View anchor, Runnable onBack, String backLabel) {
        this.activity = activity;
        this.options = options;
        this.update = update;
        this.show = show;
        this.label = label;
        this.folders = folders;
        this.parallel = parallel;
        this.anchor = anchor;
        this.onBack = onBack;
        this.backLabel = (backLabel == null || backLabel.isEmpty()) ? "全部设置" : backLabel;
    }

    void display() {
        WorkspaceOptions current = options.get();
        DockMenuPresentation presentation = new DockMenuPresentation(current, parallel);
        WorkbenchDialog dialog = new WorkbenchDialog(activity, "底部 Dock 栏",
                parallel ? "长按图标管理，拖动可替换窗口" : "长按图标管理，向上拖入分屏", 440).panelSurface();
        if (anchor != null) dialog.anchoredTo(anchor);
        if (onBack != null) dialog.backAction(backLabel, onBack);

        LinearLayout displayGroup = dialog.settingsGroup("显示方式", "屏幕底部");
        final LinearLayout autoHideContainer = WorkbenchUi.column(dialog.getContext());
        dialog.switchRowLive(displayGroup, WorkbenchIcon.Kind.DOCK,
                presentation.dockVisible.label,
                parallel ? "由悬浮胶囊按需呼出" : "关闭后释放底部空间给主应用",
                presentation.dockVisible.checked,
                true,
                false,
                on -> on ? "已开启" : "已关闭",
                on -> parallel ? "由悬浮胶囊按需呼出" : (on ? "底部常驻或自动隐藏显示" : "已关闭 · 释放底部空间"),
                checked -> {
                    WorkspaceOptions cur = options.get();
                    if (cur.dockVisible != checked) {
                        WorkspaceOptions next = new DockMenuPresentation(cur, parallel).toggleDockVisible();
                        update.accept(next);
                        boolean showAutoHide = new DockMenuPresentation(next, parallel).showsAutoHide;
                        autoHideContainer.setVisibility(showAutoHide ? View.VISIBLE : View.GONE);
                        dialog.fit();
                    }
                });

        dialog.groupDivider(autoHideContainer);
        dialog.switchRowLive(autoHideContainer, WorkbenchIcon.Kind.APPEARANCE,
                presentation.dockAutoHide.label,
                "2.5 秒无操作后收起，底部轻扫可唤回",
                presentation.dockAutoHide.checked,
                true,
                false,
                on -> on ? "2.5 秒" : "常驻",
                on -> on ? "2.5 秒无操作后收起，底部轻扫唤回" : "始终显示在底部",
                checked -> {
                    WorkspaceOptions cur = options.get();
                    if (cur.dockAutoHide != checked) {
                        update.accept(new DockMenuPresentation(cur, parallel).toggleDockAutoHide());
                    }
                });
        autoHideContainer.setVisibility(presentation.showsAutoHide ? View.VISIBLE : View.GONE);
        displayGroup.addView(autoHideContainer, new LinearLayout.LayoutParams(-1, -2));

        int count = current.dockAppCount();
        LinearLayout pinGroup = dialog.settingsGroup("固定应用与文件夹",
                "Dock 固定区 · " + count + "/" + WorkspaceOptions.MAX_DOCK_APPS);
        int entryCount = current.dockEntries.size();
        boolean canAddMore = count < WorkspaceOptions.MAX_DOCK_APPS;
        for (int i = 0; i < entryCount; i++) {
            DockEntry entry = current.dockEntries.get(i);
            String title = entry.isFolder() ? entry.name : label.apply(entry.component);
            String detail = entry.isFolder()
                    ? entry.members.size() + " 个应用"
                    : "轻点排序或取消固定";
            String badge = entry.isFolder() ? entry.members.size() + " 项" : "已固定";
            dialog.settingsRow(pinGroup,
                    entry.isFolder() ? WorkbenchIcon.Kind.FOLDER : WorkbenchIcon.Kind.APPS,
                    title, detail, badge, entry.isFolder(), true, true, true,
                    () -> edit(entry.id));
        }
        dialog.settingsRow(pinGroup, WorkbenchIcon.Kind.FOLDER, "新建文件夹",
                "收纳多个应用为一个入口", null, false, true, canAddMore, true,
                () -> folders.create(null, this::display));
        if (canAddMore) {
            dialog.settingsRow(pinGroup, WorkbenchIcon.Kind.PLUS, "添加固定应用",
                    "选择常驻 Dock 的应用", null, false, true, false, true, this::pick);
        }

        if (onBack != null) {
            dialog.action("返回" + backLabel, false, () -> dialog.runAfterDismiss(onBack));
        }
        show.accept(dialog);
    }

    private void edit(String id) {
        WorkspaceOptions current = options.get();
        DockEntry entry = current.dockEntry(id);
        if (entry == null) return;
        int index = current.dockEntries.indexOf(entry);
        WorkbenchDialog dialog = new WorkbenchDialog(activity,
                entry.isFolder() ? entry.name : label.apply(entry.component),
                entry.isFolder() ? "调整此 Dock 文件夹的位置与成员" : "调整此固定应用在 Dock 中的顺序",
                360).panelSurface().backAction("底部 Dock 栏", this::display);
        if (anchor != null) dialog.anchoredTo(anchor);

        LinearLayout group = dialog.settingsGroup("管理此项", "Dock 固定区");
        boolean canMoveBack = index > 0;
        boolean canMoveNext = index + 1 < current.dockEntries.size();
        if (canMoveBack) {
            dialog.settingsRow(group, WorkbenchIcon.Kind.BACK, "向前移动一位",
                    "调整在 Dock 栏中的排序位置", null, false, false, true, true,
                    () -> change(options.get().moveDockEntry(id, -1)));
        }
        if (canMoveNext) {
            dialog.settingsRow(group, WorkbenchIcon.Kind.NEXT, "向后移动一位",
                    "调整在 Dock 栏中的排序位置", null, false, false, true, true,
                    () -> change(options.get().moveDockEntry(id, 1)));
        }
        if (entry.isFolder()) {
            dialog.settingsRow(group, WorkbenchIcon.Kind.APPS, "编辑文件夹应用",
                    "增删或调整此文件夹内的应用", entry.members.size() + " 项", true, true, true, true,
                    () -> folders.edit(id, this::display));
            dialog.settingsRow(group, WorkbenchIcon.Kind.RENAME, "重命名文件夹",
                    "修改文件夹显示名称", null, false, true, true, true,
                    () -> folders.rename(id, this::display));
            dialog.settingsRow(group, WorkbenchIcon.Kind.REMOVE, "解散文件夹",
                    "成员将全部回到 Dock 固定区", null, false, false, false, true,
                    () -> change(options.get().dissolveDockFolder(id)));
        } else {
            dialog.settingsRow(group, WorkbenchIcon.Kind.CLOSE, "取消固定",
                    "从 Dock 固定区移除此应用（不影响运行中窗口）", null, false, false, false, true,
                    () -> change(options.get().pin(entry.component, false)));
        }
        dialog.action("返回 Dock 设置", false, () -> dialog.runAfterDismiss(this::display));
        show.accept(dialog);
    }

    private void change(WorkspaceOptions value) {
        update.accept(value);
        display();
    }

    private void pick() { pickPins(this::display); }

    void pickPins(Runnable afterClose) {
        AppPanel panel = new AppPanel(activity, new AppPanel.Host() {
            @Override public List<AppPanel.Item> selected() {
                List<String> pins = options.get().pinnedApps;
                List<AppPanel.Item> items = new ArrayList<>();
                for (int i = 0; i < pins.size(); i++) {
                    String component = pins.get(i);
                    items.add(new AppPanel.Item(i, component, label.apply(component), false, true, false, i, pins.size()));
                }
                return items;
            }
            @Override public void add(String component) {
                WorkspaceOptions current = options.get();
                DockEntry location = current.dockLocation(component);
                try {
                    update.accept(location != null && location.isFolder()
                            ? current.removeFromDockFolder(location.id, component) : current.pin(component, true));
                } catch (IllegalArgumentException error) {
                    Toast.makeText(activity, "最多固定 " + WorkspaceOptions.MAX_DOCK_APPS + " 个应用", Toast.LENGTH_SHORT).show();
                }
            }
            @Override public void remove(int id) {
                WorkspaceOptions current = options.get();
                if (id >= 0 && id < current.pinnedApps.size()) update.accept(current.pin(current.pinnedApps.get(id), false));
            }
            @Override public void move(int id, int delta) {
                WorkspaceOptions current = options.get();
                if (id >= 0 && id < current.pinnedApps.size()) {
                    DockEntry entry = current.dockLocation(current.pinnedApps.get(id));
                    if (entry != null) update.accept(current.moveDockEntry(entry.id, delta));
                }
            }
            @Override public void select(int id) {}
        }).forPins().onClose(afterClose);
        show.accept(panel);
    }
}
