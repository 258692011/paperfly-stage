package cn.paperfly.workbench;

import org.junit.Test;

import java.util.List;

import cn.paperfly.workbench.DesktopTaskbarRightClick.BarAction;
import cn.paperfly.workbench.DesktopTaskbarRightClick.MenuKey;
import cn.paperfly.workbench.DesktopTaskbarRightClick.Outcome;
import cn.paperfly.workbench.DesktopTaskbarRightClick.SecondaryClick;
import cn.paperfly.workbench.DesktopTaskbarRightClick.TaskAction;
import cn.paperfly.workbench.model.WindowPreferences.TaskbarHeight;

import static org.junit.Assert.*;

public final class DesktopTaskbarRightClickTest {
    @Test public void physicalMouseRightClickTriggersOnceOnReleaseAndSuppressesContextClickDuplicate() {
        SecondaryClick click = new SecondaryClick();
        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertTrue(click.isTracking());
        assertEquals(Outcome.CONSUME, click.onContextClick());
        assertEquals(Outcome.CONSUME, click.onMove());
        assertEquals(Outcome.TRIGGER, click.onUp(24f, 18f, 60, 48, false));
        assertFalse(click.isTracking());
    }

    @Test public void syntheticTouchpadSecondaryClickTriggersWithoutActionButtonPress() {
        SecondaryClick click = new SecondaryClick();
        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertEquals(Outcome.TRIGGER, click.onUp(12f, 12f, 44, 44, false));
        assertFalse(click.isTracking());
    }

    @Test public void draggingOutsideBoundsOrCancelAbortsRightClickWithoutLeftClick() {
        SecondaryClick click = new SecondaryClick();
        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertEquals(Outcome.CONSUME, click.onUp(-1f, 10f, 44, 44, false));
        assertFalse(click.isTracking());

        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertEquals(Outcome.CONSUME, click.onUp(44f, 10f, 44, 44, false));

        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertEquals(Outcome.CONSUME, click.onUp(10f, 10f, 44, 44, true));

        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertEquals(Outcome.CONSUME, click.onCancel());
        assertEquals(Outcome.PASS, click.onUp(10f, 10f, 44, 44, false));
    }

    @Test public void primaryTouchOrChordPassesThroughNormally() {
        SecondaryClick click = new SecondaryClick();
        assertEquals(Outcome.PASS, click.onDown(false, true));
        assertEquals(Outcome.PASS, click.onMove());
        assertEquals(Outcome.PASS, click.onUp(10f, 10f, 44, 44, false));

        assertEquals(Outcome.PASS, click.onDown(true, true));
        assertFalse(click.isTracking());
        assertEquals(Outcome.PASS, click.onCancel());
    }

    @Test public void directContextClickWithoutPriorSecondaryDownTriggersImmediately() {
        SecondaryClick click = new SecondaryClick();
        assertEquals(Outcome.TRIGGER, click.onContextClick());
    }

    @Test public void anchorPositionClampsWithinTaskbarWidth() {
        assertEquals(0, DesktopTaskbarRightClick.anchorLeft(-20f, 1280, 2));
        assertEquals(499, DesktopTaskbarRightClick.anchorLeft(500f, 1280, 2));
        assertEquals(1278, DesktopTaskbarRightClick.anchorLeft(1300f, 1280, 2));
        assertEquals(639, DesktopTaskbarRightClick.anchorLeft(Float.NaN, 1280, 2));
        assertEquals(0, DesktopTaskbarRightClick.anchorLeft(10f, 0, 2));
    }

    @Test public void barMenuAdaptsToEmptyMinimizedAndVisibleWindows() {
        assertEquals(List.of(
                BarAction.TASKBAR_HEIGHT,
                BarAction.AUTO_HIDE_TASKBAR,
                BarAction.PIN_APPS,
                BarAction.DESKTOP_SETTINGS,
                BarAction.WORKSPACE_MENU),
                DesktopTaskbarRightClick.barActions(false, false));

        assertEquals(List.of(
                BarAction.RESTORE_WINDOWS,
                BarAction.TASKBAR_HEIGHT,
                BarAction.AUTO_HIDE_TASKBAR,
                BarAction.PIN_APPS,
                BarAction.DESKTOP_SETTINGS,
                BarAction.WORKSPACE_MENU),
                DesktopTaskbarRightClick.barActions(true, false));

        assertEquals(List.of(
                BarAction.TILE,
                BarAction.CASCADE,
                BarAction.RELOAD,
                BarAction.SHOW_DESKTOP,
                BarAction.TASKBAR_HEIGHT,
                BarAction.AUTO_HIDE_TASKBAR,
                BarAction.PIN_APPS,
                BarAction.DESKTOP_SETTINGS,
                BarAction.WORKSPACE_MENU),
                DesktopTaskbarRightClick.barActions(true, true));

        assertEquals("自动隐藏任务栏", DesktopTaskbarRightClick.autoHideLabel(false));
        assertEquals("取消自动隐藏任务栏", DesktopTaskbarRightClick.autoHideLabel(true));
    }

    @Test public void taskMenuReflectsWindowStateAndUserBoundary() {
        // Closed pinned shortcut (available)
        assertEquals(List.of(TaskAction.OPEN_APP, TaskAction.TOGGLE_TASKBAR_PIN),
                DesktopTaskbarRightClick.taskActions(false, true, false, false, false, false, false, true));

        // Closed pinned shortcut (temporarily unavailable)
        assertEquals(List.of(TaskAction.TOGGLE_TASKBAR_PIN),
                DesktopTaskbarRightClick.taskActions(false, false, false, false, false, false, false, true));

        // Focused visible free window (main user, supports physical handoff)
        assertEquals(List.of(
                TaskAction.MINIMIZE,
                TaskAction.MAXIMIZE,
                TaskAction.PIN_TOP,
                TaskAction.NEW_WINDOW,
                TaskAction.OPEN_ON_PHYSICAL,
                TaskAction.TOGGLE_TASKBAR_PIN,
                TaskAction.CLOSE),
                DesktopTaskbarRightClick.taskActions(true, true, false, true, false, false, true, true));

        // Unfocused visible maximized & pinned clone window (cannot pin to taskbar)
        assertEquals(List.of(
                TaskAction.BRING_TO_FRONT,
                TaskAction.MINIMIZE,
                TaskAction.RESTORE_SIZE,
                TaskAction.UNPIN_TOP,
                TaskAction.NEW_WINDOW,
                TaskAction.CLOSE),
                DesktopTaskbarRightClick.taskActions(true, true, false, false, true, true, false, false));

        // Minimized window
        assertEquals(List.of(
                TaskAction.RESTORE_WINDOW,
                TaskAction.NEW_WINDOW,
                TaskAction.OPEN_ON_PHYSICAL,
                TaskAction.TOGGLE_TASKBAR_PIN,
                TaskAction.CLOSE),
                DesktopTaskbarRightClick.taskActions(true, true, true, false, true, false, true, true));
    }

    @Test public void heightLabelsCoverAllTaskbarHeights() {
        assertEquals("任务栏高度 · 紧凑", DesktopTaskbarRightClick.heightEntryLabel(TaskbarHeight.COMPACT));
        assertEquals("任务栏高度 · 标准", DesktopTaskbarRightClick.heightEntryLabel(TaskbarHeight.STANDARD));
        assertEquals("任务栏高度 · 加高", DesktopTaskbarRightClick.heightEntryLabel(TaskbarHeight.TALL));
    }

    @Test public void canceledSecondaryClickDoesNotBlockNextPrimaryClick() {
        SecondaryClick click = new SecondaryClick();
        assertEquals(Outcome.CONSUME, click.onDown(true, false));
        assertEquals(Outcome.CONSUME, click.onCancel());
        assertFalse(click.isTracking());
        assertEquals(Outcome.PASS, click.onDown(false, true));
        assertEquals(Outcome.PASS, click.onMove());
        assertEquals(Outcome.PASS, click.onUp(12f, 12f, 44, 44, false));
    }

    @Test public void menuKeyHandlesRepeatsEarlyShiftReleaseFocusLossAndCancel() {
        MenuKey key = new MenuKey();
        final int menuCode = 82;
        final int f10Code = 140;

        // Standard MENU key with repeats triggers once on valid UP.
        assertEquals(Outcome.CONSUME, key.onKeyDown(menuCode, true, 0, true));
        assertTrue(key.isActive());
        assertEquals(Outcome.CONSUME, key.onKeyDown(menuCode, true, 1, true));
        assertEquals(Outcome.TRIGGER, key.onKeyUp(menuCode, false, true));
        assertFalse(key.isActive());
        assertEquals(Outcome.PASS, key.onKeyUp(menuCode, false, true));

        // Shift+F10 stays active even if Shift is released before F10 UP.
        assertEquals(Outcome.CONSUME, key.onKeyDown(f10Code, true, 0, true));
        assertEquals(Outcome.CONSUME, key.onKeyDown(f10Code, false, 1, true));
        assertEquals(Outcome.TRIGGER, key.onKeyUp(f10Code, false, true));
        assertFalse(key.isActive());

        // Losing focus while Shift+F10 is held consumes repeat/UP without triggering or leaking,
        // and leaves no stale state when taskbar regains focus.
        assertEquals(Outcome.CONSUME, key.onKeyDown(f10Code, true, 0, true));
        key.onFocusLost();
        assertEquals(Outcome.CONSUME, key.onKeyDown(f10Code, false, 1, false));
        assertEquals(Outcome.CONSUME, key.onKeyUp(f10Code, false, false));
        assertFalse(key.isActive());
        // After regaining focus, plain F10 (without Shift) must pass through untouched.
        assertEquals(Outcome.PASS, key.onKeyDown(f10Code, false, 0, true));
        assertEquals(Outcome.PASS, key.onKeyUp(f10Code, false, true));

        // Losing focus and regaining it before key UP still cancels the interrupted press.
        assertEquals(Outcome.CONSUME, key.onKeyDown(f10Code, true, 0, true));
        key.onFocusLost();
        assertEquals(Outcome.CONSUME, key.onKeyUp(f10Code, false, true));
        assertFalse(key.isActive());

        // Canceled UP consumes without triggering.
        assertEquals(Outcome.CONSUME, key.onKeyDown(f10Code, true, 0, true));
        assertEquals(Outcome.CONSUME, key.onKeyUp(f10Code, true, true));
        assertFalse(key.isActive());

        // Unfocused or unrelated key passes through.
        assertEquals(Outcome.PASS, key.onKeyDown(f10Code, true, 0, false));
        assertEquals(Outcome.PASS, key.onKeyDown(f10Code, false, 0, true));
        assertFalse(key.isActive());
    }

    @Test public void scrolledTaskbarViewportHitTestingRespectsClipAndScrollOffset() {
        // Two 44px slots at [2..46) and [50..94) inside an 80px-wide HorizontalScrollView scrolled by 40px.
        // Visible content window is [40..120).
        // localX=4 -> contentX=44 -> inside first slot [2..46).
        assertTrue(DesktopTaskbarRightClick.hitsChildInViewport(4f, 20f, 80, 48, 40, 0, 2, 0, 46, 48));
        // localX=8 -> contentX=48 -> in the 4px gap between slot 1 and slot 2.
        assertFalse(DesktopTaskbarRightClick.hitsChildInViewport(8f, 20f, 80, 48, 40, 0, 2, 0, 46, 48));
        assertFalse(DesktopTaskbarRightClick.hitsChildInViewport(8f, 20f, 80, 48, 40, 0, 50, 0, 94, 48));
        // localX=20 -> contentX=60 -> inside second slot [50..94).
        assertTrue(DesktopTaskbarRightClick.hitsChildInViewport(20f, 20f, 80, 48, 40, 0, 50, 0, 94, 48));
        // Outside viewport right edge must never match even if contentX falls in a slot.
        assertFalse(DesktopTaskbarRightClick.hitsChildInViewport(82f, 20f, 80, 48, 0, 0, 50, 0, 94, 48));
        // Outside viewport left edge must never match even if scrolled.
        assertFalse(DesktopTaskbarRightClick.hitsChildInViewport(-5f, 20f, 80, 48, 40, 0, 2, 0, 46, 48));
    }

    @Test public void barRightClickTargetRoutesExtendedTrayWithoutLeakingToBarMenu() {
        assertEquals(DesktopTaskbarRightClick.BarTarget.TRAY_CUSTOMIZE,
                DesktopTaskbarRightClick.barRightClickTarget(true, true));
        assertEquals(DesktopTaskbarRightClick.BarTarget.NONE,
                DesktopTaskbarRightClick.barRightClickTarget(true, false));
        assertEquals(DesktopTaskbarRightClick.BarTarget.TASKBAR_MENU,
                DesktopTaskbarRightClick.barRightClickTarget(false, false));
        assertEquals(DesktopTaskbarRightClick.BarTarget.TASKBAR_MENU,
                DesktopTaskbarRightClick.barRightClickTarget(false, true));
    }
}
