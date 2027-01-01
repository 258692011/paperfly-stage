package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.*;

public class StageMenuNavigatorTest {
    @Test public void inlineChoiceThenActualParentThenRoot() {
        var events = new ArrayList<String>();
        var queue = new ArrayList<Runnable>();
        var nav = new StageMenuNavigator();
        assertFalse(nav.back(queue::add));
        nav.parent(new StageMenuNavigator.Parent("全部设置", () -> events.add("全部设置")));
        nav.inline(() -> {
            events.add("关闭选项");
            nav.inline(null);
        });
        assertTrue(nav.back(queue::add));
        assertTrue(queue.isEmpty());
        assertTrue(nav.back(queue::add));
        assertEquals(List.of("关闭选项"), events);
        queue.get(0).run();
        assertEquals(List.of("关闭选项", "全部设置"), events);
        nav.parent(null);
        assertFalse(nav.back(queue::add));
    }

    @Test public void sameScreenCanReturnToDifferentCallersWithoutLeakingRoutes() {
        var events = new ArrayList<String>();
        var stage = new StageMenuNavigator();
        var home = new StageMenuNavigator();
        stage.parent(new StageMenuNavigator.Parent("主菜单", () -> events.add("主菜单")));
        home.parent(new StageMenuNavigator.Parent("帮助与设置", () -> events.add("帮助与设置")));
        assertTrue(home.back(Runnable::run));
        assertTrue(stage.back(Runnable::run));
        assertEquals(List.of("帮助与设置", "主菜单"), events);
    }
}
