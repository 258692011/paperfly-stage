package cn.paperfly.workbench;

import cn.paperfly.workbench.AppCatalog.Entry;
import cn.paperfly.workbench.AppPanel.Item;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DesktopStartMenuTest {
    private final Entry clock = new Entry("时钟", "clock/.Main", "clock", "SHI ZHONG");
    private final Entry clone = new Entry("时钟 · 分身", "clock/.Main", "clock", "SHI ZHONG", 10);
    private final Entry files = new Entry("文件", "files/.Main", "files", "WEN JIAN");
    private final Entry notes = new Entry("便签", "notes/.Main", "notes", "BIAN QIAN");
    private final Entry phone = new Entry("电话", "phone/.Main", "phone", "DIAN HUA");
    private final List<Entry> all = List.of(clock, clone, files, notes, phone);
    private final Item running = new Item(41, clone.component, clone.name, true, true, false, 0, 1, 10);

    @Test public void recentWindowsLeadOneDeduplicatedRowWithoutRemovingLibraryApps() {
        var rows = DesktopStartMenu.plan(all, List.of(running, running), List.of(files.component,
                files.component, clock.component, phone.component, notes.component), true).rows;
        assertEquals("常用", rows.get(0).label);
        assertEquals(List.of(clone, files, clock, phone), rows.get(1).items);
        assertEquals("全部应用", rows.get(2).label);
        assertEquals(all.subList(0, 4), rows.get(3).items);
        assertEquals(List.of(phone), rows.get(4).items);
        assertEquals(5, rows.size());
    }

    @Test public void namePinyinAndInitialsFilterWithoutUnrelatedRecents() {
        for (String query : List.of("时钟", "shizhong", "SZ")) {
            List<Entry> filtered = all.stream().filter(e -> AppSearchIndex.matches(e.searchKey, query)).toList();
            var rows = DesktopStartMenu.plan(filtered, List.of(running), List.of(files.component), false).rows;
            assertEquals(1, rows.size());
            assertEquals(List.of(clock, clone), rows.get(0).items);
        }
        assertTrue(DesktopStartMenu.plan(List.of(), List.of(running), List.of(clock.component), false).rows.isEmpty());
    }

    @Test public void selectingExistingWindowDoesNotAddAndNewLaunchRetainsProfile() {
        class Host implements AppPanel.Host {
            String event = "";
            public List<Item> selected() { return List.of(running); }
            public void add(String component) { fail(); }
            public void add(String component, int userId) { event += userId + ":" + component; }
            public void select(int id) { event += "focus" + id; }
            public void remove(int id) { fail(); }
            public void move(int id, int delta) { fail(); }
        }
        Host host = new Host();
        DesktopStartMenu.launch(host, clone, running);
        assertEquals("focus41", host.event);
        DesktopStartMenu.launch(host, clone, null);
        assertEquals("focus4110:clock/.Main", host.event);
    }

    @Test public void startButtonIsCenteredIndependentlyOfRunningTasks() {
        assertEquals(284, DesktopTaskbarLayout.startLeft(800, 48, 92));
        assertEquals(75, DesktopTaskbarLayout.startLeft(320, 31, 69));
    }
}
