package cn.paperfly.workbench;

import cn.paperfly.workbench.AppCatalog.Entry;
import cn.paperfly.workbench.AppPickerLayout.Row;
import cn.paperfly.workbench.model.AppPickerPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

/** Shares the picker's filtered catalog, recycled tiles and profile-aware selection. */
final class DesktopStartMenu {
    private DesktopStartMenu() {}

    static AppPickerLayout.Plan<Entry> plan(List<Entry> filtered, List<AppPanel.Item> running,
                                            List<String> recent, boolean showFrequent) {
        List<Row<Entry>> rows = new ArrayList<>();
        if (showFrequent && !filtered.isEmpty()) {
            var apps = new LinkedHashMap<String, Entry>();
            for (Entry entry : filtered) apps.putIfAbsent(entry.userId + ":" + entry.packageName, entry);
            List<Entry> frequent = new ArrayList<>(4);
            for (AppPanel.Item item : running) {
                Entry app = apps.remove(AppPickerPreferences.userPackageOf(item.key));
                if (app != null) frequent.add(app);
                if (frequent.size() == 4) break;
            }
            for (String component : recent) {
                if (frequent.size() == 4) break;
                Entry app = apps.remove(AppPickerPreferences.userPackageOf("0:" + component));
                if (app != null) frequent.add(app);
            }
            if (!frequent.isEmpty()) {
                rows.add(Row.header("常用"));
                rows.add(Row.grid("", false, frequent));
            }
        }
        if (showFrequent && !filtered.isEmpty()) rows.add(Row.header("全部应用"));
        for (int i = 0; i < filtered.size(); i += 4)
            rows.add(Row.grid("", false, new ArrayList<>(filtered.subList(i, Math.min(i + 4, filtered.size())))));
        return new AppPickerLayout.Plan<>(rows, Collections.emptyMap(), false);
    }

    static void launch(AppPanel.Host host, Entry app, AppPanel.Item selected) {
        if (selected == null) host.add(app.component, app.userId);
        else host.select(selected.id);
    }
}
