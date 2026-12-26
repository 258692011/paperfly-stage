package cn.paperfly.workbench;

import android.app.Activity;
import android.view.View;

import java.util.function.Consumer;

import cn.paperfly.workbench.RailActivityPolicy.CardOverride;

/** This setting belongs to the current PC window, including when its Stage card has several apps. */
final class DesktopActivityMenu {
    private DesktopActivityMenu() {}

    static WorkbenchDialog create(Activity host, View window, String name, boolean globalActive,
                                  CardOverride selected, Consumer<CardOverride> change) {
        WorkbenchDialog menu = new WorkbenchDialog(host, "后台活跃", name + " · 仅此窗口，本次会话有效", 320)
                .anchoredCenter(window);
        option(menu, "跟随全局", globalActive ? "当前为最小化后保持活跃" : "当前为最小化后自动暂停",
                CardOverride.DEFAULT, selected, change);
        option(menu, "保持活跃", "最小化后继续运行，可能增加耗电",
                CardOverride.KEEP_ACTIVE, selected, change);
        option(menu, "自动暂停", "最小化后暂停，打开窗口时恢复",
                CardOverride.PAUSE, selected, change);
        return menu;
    }

    private static void option(WorkbenchDialog menu, String name, String detail, CardOverride choice,
                               CardOverride selected, Consumer<CardOverride> change) {
        boolean current = choice == selected;
        menu.settingsRow(menu.body, null, name, detail, current ? "已选" : null, current, false,
                choice != CardOverride.PAUSE, true, () -> change.accept(choice)).setSelected(current);
    }
}
