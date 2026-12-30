package cn.paperfly.workbench;

import cn.paperfly.workbench.DesktopSession.Window;
import cn.paperfly.workbench.DesktopWindowMenu.Preset;
import cn.paperfly.workbench.model.WindowPreferences;

import org.junit.Before;
import org.junit.Test;

import static cn.paperfly.workbench.DesktopSession.*;
import static org.junit.Assert.*;

public final class DesktopWindowMenuTest {
    private final DesktopSession desk = new DesktopSession();
    private Window a, b;

    @Before public void open() {
        desk.viewport(1280, 844, 1);
        a = desk.add("a");
        b = desk.add("b");
    }

    private static void same(StageLayout.Bounds before, Window after) {
        assertEquals(before.left, after.left, 1);
        assertEquals(before.top, after.top, 1);
        assertEquals(before.width(), after.width, 1);
        assertEquals(before.height(), after.height, 1);
    }

    @Test public void presetsUseOnlyContentAndUndoThePreviousFreePlacement() {
        float[] expected = {9f / 16, 3f / 4, 1, 4f / 3, 16f / 9};
        assertEquals(expected.length, Preset.values().length);
        StageLayout.Bounds original = a.content(), neighbor = b.content();
        assertFalse(a.locked());
        for (Preset p : Preset.values()) {
            desk.setAspect(a, p.ratio);
            assertTrue(p.matches(a));
            assertEquals(expected[p.ordinal()], a.width / a.height, .005f);
            assertTrue(a.left >= 0 && a.left + a.width <= 1280);
            assertTrue(a.top >= desk.titleHeight() && a.top + a.height <= 844 - WindowPreferences.DEFAULT.taskbarHeight.dp);
            assertTrue(a.canRestoreSize());
            assertFalse(b.canRestoreSize());
            desk.restoreSize(a);
            assertFalse(a.canRestoreSize());
            same(original, a);
            same(neighbor, b);
        }
    }

    @Test public void smallWindowUsesProportionalCanvasWithoutChangingInputBounds() {
        for (Preset p : Preset.values()) {
            desk.setAspect(a, p.ratio);
            desk.toggleLock(a);
            desk.begin(a, true, 0, 0);
            desk.commit(-1000, -1000);
            StageLayout.Bounds visible = a.content(), target = a.canvasBounds();
            int w = Math.round(target.width()), h = Math.round(target.height());
            CanvasSize canvas = CanvasSize.nativePaneWithin(w, h, 240, w, h);
            assertTrue(CanvasSize.validLiveBounds(canvas.width, canvas.height));
            assertEquals(p.ratio, canvas.width / (float) canvas.height, .01f);
            same(visible, a);
            desk.toggleLock(a);
        }
    }

    @Test public void repeatingTheSamePresetKeepsUndo() {
        StageLayout.Bounds original = a.content();
        desk.setAspect(a, Preset.WIDE.ratio);
        desk.setAspect(a, Preset.WIDE.ratio);
        desk.restoreSize(a);
        same(original, a);
    }

    @Test public void unlockedPresetCanResizeFreelyAndThenLockACustomRatio() {
        desk.setAspect(a, 1);
        desk.begin(a, EDGE_RIGHT, 0, 0);
        desk.commit(-70, 0);
        assertFalse(Preset.SQUARE.matches(a));
        float ratio = a.width / a.height;
        desk.toggleLock(a);
        desk.begin(a, EDGE_BOTTOM, 0, 0);
        desk.commit(0, -60);
        assertEquals(ratio, a.width / a.height, .004f);
        desk.setAspect(a, Preset.PHONE.ratio);
        assertTrue(a.locked());
        desk.restoreSize(a);
        desk.begin(a, EDGE_RIGHT, 0, 0);
        desk.commit(70, 0);
        assertEquals(ratio, a.width / a.height, .004f);
    }

    @Test public void allLockedEdgesAndCornersKeepTheirOppositeAnchorAndCancelCleanly() {
        desk.setAspect(a, 4f / 3);
        desk.toggleLock(a);
        StageLayout.Bounds original = a.content();
        for (int x : new int[]{0, EDGE_LEFT, EDGE_RIGHT}) {
            for (int y : new int[]{0, EDGE_TOP, EDGE_BOTTOM}) {
                if ((x | y) == 0) continue;
                desk.begin(a, x | y, 0, 0);
                desk.drag(x == EDGE_LEFT ? 60 : -60, y == EDGE_TOP ? 70 : -70);
                assertTrue(a.width < original.width());
                assertTrue(Preset.LANDSCAPE.matches(a));
                if (x == EDGE_LEFT) assertEquals(original.right, a.left + a.width, 1);
                if (x == EDGE_RIGHT) assertEquals(original.left, a.left, 1);
                if (y == EDGE_TOP) assertEquals(original.bottom, a.top + a.height, 1);
                if (y == EDGE_BOTTOM) assertEquals(original.top, a.top, 1);
                desk.cancel();
                same(original, a);
            }
        }
    }

    @Test public void shortScreenPortraitSurvivesMovesRotationAndSnapRestore() {
        desk.viewport(800, 360, 1);
        desk.setAspect(a, Preset.PHONE.ratio);
        desk.toggleLock(a);
        assertTrue(Preset.PHONE.matches(a));
        assertTrue(a.top + a.height <= 360 - WindowPreferences.DEFAULT.taskbarHeight.dp);
        desk.begin(a, false, 300, 25);
        desk.commit(360, 30);
        assertTrue(Preset.PHONE.matches(a));
        desk.toggleMax(a);
        desk.viewport(360, 800, 1);
        desk.toggleMax(a);
        assertTrue(Preset.PHONE.matches(a));
        desk.viewport(800, 360, 1, true);
        assertTrue(desk.canResize(a));
        desk.snap(a, Snap.RIGHT);
        assertFalse(desk.canResize(a));
        desk.begin(a, false, 610, 20);
        desk.commit(450, 70);
        assertTrue(desk.canResize(a));
        assertTrue(Preset.PHONE.matches(a));
        desk.viewport(800, 360, 1, false);
        assertTrue(Preset.PHONE.matches(a));
    }

    private StageLayout.Bounds resizeNarrowPortrait() {
        desk.viewport(800, 360, 1);
        desk.setAspect(a, Preset.PHONE.ratio);
        desk.begin(a, EDGE_BOTTOM, 0, 0);
        desk.commit(0, -40);
        int available = 360 - WindowPreferences.DEFAULT.taskbarHeight.dp - 2 * 6 - TITLE_DP;
        assertEquals(Math.round(available * Preset.PHONE.ratio), a.width, 0);
        assertEquals(available - 40, a.height, 0);
        return a.content();
    }

    @Test public void narrowFreeWindowSurvivesUndoCancelAndTaskbarChanges() {
        StageLayout.Bounds narrow = resizeNarrowPortrait();
        desk.setAspect(a, Preset.SQUARE.ratio);
        desk.restoreSize(a);
        same(narrow, a);
        desk.begin(a, EDGE_RIGHT, 0, 0);
        desk.drag(120, 0);
        desk.cancel();
        same(narrow, a);
        desk.viewport(800, 360, 1, true);
        same(narrow, a);
        desk.viewport(800, 360, 1, false);
        same(narrow, a);
    }

    @Test public void lockingANarrowCustomWindowDoesNotEnlargeTheFirstResize() {
        StageLayout.Bounds narrow = resizeNarrowPortrait();
        desk.toggleLock(a);
        desk.begin(a, EDGE_BOTTOM, 0, 0);
        desk.drag(0, 8);
        assertEquals(narrow.height() + 8, a.height, 1);
        assertEquals(narrow.width() / narrow.height(), a.width / a.height, .005f);
        desk.cancel();
        same(narrow, a);
        desk.toggleMax(a);
        desk.toggleMax(a);
        same(narrow, a);
    }

    @Test public void narrowMinimumIsLocalToTheFreeWindowAndResetsAfterGrowth() {
        resizeNarrowPortrait();
        desk.begin(b, EDGE_RIGHT, 0, 0);
        desk.commit(-800, 0);
        assertEquals(238, b.width, 0);
        desk.begin(a, EDGE_RIGHT, 0, 0);
        desk.commit(130, 0);
        desk.begin(a, EDGE_RIGHT, 0, 0);
        desk.commit(-130, 0);
        assertEquals(238, a.width, 0);
        desk.toggleMax(a);
        desk.toggleMax(a);
        assertEquals(238, a.width, 0);
    }

    @Test public void pinnedLayerAndKeyboardFocusAreIndependent() {
        StageLayout.Bounds original = a.content();
        desk.togglePin(a);
        desk.raise(b);
        assertSame(b, desk.front());
        assertTrue(a.z > b.z);
        Window c = desk.add("c");
        desk.raise(c);
        assertTrue(a.z > c.z && c.z > b.z);
        desk.togglePin(b);
        assertFalse(desk.pinned(a));
        assertTrue(b.z > c.z && c.z > a.z);
        desk.minimize(b);
        assertFalse(desk.pinned(b));
        desk.raise(b);
        desk.togglePin(b);
        desk.remove("b");
        assertFalse(desk.pinned(desk.add("b")));
        assertSame(c, desk.front());
        same(original, a);
    }

    @Test public void handleStaysClearOfCaptionButtonsAndVisibleAfterMovingOffScreen() {
        assertEquals(400, DesktopModeController.handleCenter(100, 600, 40, 1280, 1), 0);
        assertEquals(92, DesktopModeController.handleCenter(0, 238, 40, 1280, 1), 0);
        assertEquals(24, DesktopModeController.handleCenter(-432, 600, 40, 1280, 1), 0);
        assertEquals(1256, DesktopModeController.handleCenter(1224, 600, 40, 1280, 1), 0);
    }
}
