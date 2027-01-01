package cn.paperfly.workbench;

import cn.paperfly.workbench.model.DesktopTrayPreferences;
import cn.paperfly.workbench.model.DesktopTrayPreferences.Item;
import cn.paperfly.workbench.model.DesktopTrayPreferences.Placement;
import cn.paperfly.workbench.model.WindowPreferences;
import cn.paperfly.workbench.model.WindowPreferences.IconSize;
import cn.paperfly.workbench.model.WindowPreferences.Option;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class DesktopPanelsTest {
    @Test public void immediateDesktopChoicesMergeWithChangesMadeWhileThePanelWasOpen() {
        AtomicReference<WindowPreferences> current = new AtomicReference<>(WindowPreferences.DEFAULT
                .with(Option.HIDE_DESKTOP_ADD, true));
        DesktopTrayPreferences customTray = DesktopTrayPreferences.DEFAULT
                .with(Item.POWER, Placement.BAR)
                .with(Item.SCREENSHOT, Placement.HIDDEN);
        Runnable apply = DesktopPanels.applyAppearance(current::get, IconSize.LARGE,
                WindowPreferences.TaskbarHeight.TALL, false, true, true, customTray, current::set);
        apply.run();
        assertEquals(IconSize.LARGE, current.get().iconSize);
        assertEquals(customTray, current.get().desktopTray);
        WindowPreferences.AppKey app = new WindowPreferences.AppKey("example.app", 10);
        WindowPreferences latest = current.get().with(Option.LIGHTEN_WALLPAPER, true)
                .withPreservedLongPress(app, true)
                .withRatio(app, new WindowPreferences.Ratio(9f / 16, true));
        current.set(latest);
        apply.run();
        assertEquals(latest.withIconSize(IconSize.LARGE).withTaskbarHeight(WindowPreferences.TaskbarHeight.TALL)
                .with(Option.HIDE_DESKTOP_ADD, false)
                .with(Option.COMPACT_DESKTOP_TITLE, true)
                .with(Option.AUTO_HIDE_TASKBAR, true)
                .withDesktopTray(customTray), current.get());
    }
}
