package cn.paperfly.workbench;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AppListOrderTest {
    private final AppCatalog.Entry browser = app("浏览器", "browser", "Liu Lan Qi");
    private final AppCatalog.Entry notes = app("笔记", "notes", "Bi Ji");
    private final AppCatalog.Entry settings = app("设置", "settings", "She Zhi");
    private final List<AppCatalog.Entry> directory = List.of(settings, notes, browser);

    @Test public void visibleChoicesStayPutWhileSearchIndexArrives() {
        List<AppCatalog.Entry> shown = List.of(app("浏览器", "browser", "浏览器"),
                app("设置", "settings", "设置"), app("笔记", "notes", "笔记"));
        assertEquals(List.of(browser, settings, notes), AppListOrder.refreshIndex(shown, directory));
        assertNull(AppListOrder.refreshIndex(shown, List.of(settings, notes)));
        AppCatalog.Entry clone = new AppCatalog.Entry("浏览器", "browser/.Main", "browser", "Liu Lan Qi", 999);
        assertNull(AppListOrder.refreshIndex(shown, List.of(settings, notes, clone)));
        assertNull(AppListOrder.refreshIndex(shown, List.of(settings, notes,
                app("新名称", "browser", "Xin Ming Cheng"))));
    }

    @Test public void coldNameGridKeepsLastCellButSearchAndReopenUsePinyin() {
        AppCatalog.Entry music = app("YT Music", "music", "YT Music");
        AppCatalog.Entry probe = app("工作台验证", "probe", "Gong Zuo Tai Yan Zheng");
        List<AppCatalog.Entry> cold = AppListOrder.sorted(List.of(
                app("工作台验证", "probe", "工作台验证"), music), AppListOrder.Mode.NAME, List.of(), Map.of());
        List<AppCatalog.Entry> indexed = List.of(probe, music);
        List<AppCatalog.Entry> shown = AppListOrder.refreshIndex(cold, indexed);
        assertEquals(List.of(music, probe), shown);
        assertTrue(AppSearchIndex.matches(shown.get(1).searchKey, "gztyz"));
        assertEquals(indexed, AppListOrder.sorted(indexed, AppListOrder.Mode.NAME, List.of(), Map.of()));
    }

    @Test public void recentComponentsRankByPackage() {
        List<String> recent = List.of("browser/.Alias", "settings/.Main", "browser/.Main");
        assertEquals(List.of(browser, settings, notes),
                AppListOrder.sorted(directory, AppListOrder.Mode.RECENT, recent, Map.of()));
    }

    @Test public void recentWithoutHistoryAndNameUseThePinyinIndex() {
        assertEquals(List.of(notes, browser, settings),
                AppListOrder.sorted(directory, AppListOrder.Mode.RECENT, List.of(), Map.of()));
        assertEquals(List.of(notes, browser, settings),
                AppListOrder.sorted(directory, AppListOrder.Mode.NAME, List.of("browser/.Main"), Map.of()));
        assertTrue(browser.searchKey.contains("llq"));
        assertTrue(notes.searchKey.contains("biji"));
    }

    @Test public void installDatesSortNewestFirstWithStableNameFallback() {
        assertEquals(List.of(settings, notes, browser), AppListOrder.sorted(directory,
                AppListOrder.Mode.INSTALLED, List.of(), Map.of("notes", 12L, "settings", 19L)));
        assertEquals(List.of(notes, settings, browser), AppListOrder.sorted(directory,
                AppListOrder.Mode.INSTALLED, List.of(), Map.of("notes", 12L, "settings", 12L)));
    }

    private AppCatalog.Entry app(String name, String packageName, String romanized) {
        return new AppCatalog.Entry(name, packageName + "/.Main", packageName, romanized);
    }
}
