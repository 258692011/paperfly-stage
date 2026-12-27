package cn.paperfly.workbench;

import cn.paperfly.workbench.DesktopSession.Window;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DesktopSessionTest {
    @Test public void onlyFreeResizeClearsPreferenceAfterTemporaryLayout() {
        desk.setAspect(a, 9f / 16);
        desk.toggleLock(a);
        desk.begin(a, true, 0, 0);
        assertFalse(desk.commit(-30, -50));
        assertTrue(desk.arrange(true));
        desk.begin(a, false, a.left + 20, a.top - 10);
        assertFalse(desk.commit(a.left + 40, a.top - 10));
        desk.begin(a, true, 0, 0);
        assertTrue(desk.commit(-30, -50));
        assertFalse(desk.commit(-30, -50));
    }

    @Test public void compactTitleKeepsContentRatioAndTopEdge() {
        desk.setAspect(a, 4f / 3);
        float edge = a.top - desk.titleHeight();
        desk.viewport(1280, 844, 1, false, true);
        assertEquals(28, desk.titleHeight(), 0);
        assertEquals(edge, a.top - desk.titleHeight(), 1);
        assertEquals(4f / 3, a.width / a.height, .003);
        desk.viewport(1280, 844, 1, false, false);
        assertEquals(36, desk.titleHeight(), 0);
        assertEquals(edge, a.top - desk.titleHeight(), 1);
    }

    private final DesktopSession desk = new DesktopSession();
    private Window a, b, c;

    @Before public void open() {
        desk.viewport(1280, 844, 1);
        a = desk.add("a");
        b = desk.add("b");
        c = desk.add("c");
    }

    @Test public void onlyFreeContentRatioAndLockReturnOnReopen() {
        desk.setAspect(a, 9f / 16);
        desk.toggleLock(a);
        desk.toggleMax(a);
        var choice = a.ratio();
        desk.remove(a.id);
        desk.viewport(660, 1100, 1.4f);
        Window fresh = desk.add("a", choice);
        assertEquals(9f / 16, fresh.width / fresh.height, .003);
        assertTrue(fresh.locked());
        assertFalse(fresh.maximized());
        assertTrue(fresh.top + fresh.height <= 1100);
        desk.toggleLock(fresh);
        desk.begin(fresh, true, 0, 0);
        desk.commit(80, -40);
        assertNull(fresh.ratio());
        assertSame(fresh, desk.add("a", choice));
        assertNull(fresh.ratio());
        desk.setAspect(fresh, 1);
        desk.resetRatio(fresh);
        assertNull(fresh.ratio());
        assertFalse(fresh.canRestoreSize());
    }

    @Test public void fixedCanvasIsCenteredWithoutStretchOrClickThrough() {
        desk.setAspect(a, 9f / 16);
        StageLayout.Bounds fit = a.fittedContent(2400, 1080);
        assertEquals(2400f / 1080, fit.width() / fit.height(), .001f);
        assertEquals(a.width, fit.width(), .01f);
        assertTrue(a.inMargin(a.left + 24, a.top + 5));
        assertFalse(a.inMargin(a.left + 24, fit.top + 5));
        assertEquals(a.top + a.height / 2, (fit.top + fit.bottom) / 2, .01f);
        desk.toggleMax(a);
        fit = a.fittedContent(1080, 2400);
        assertEquals(.45f, fit.width() / fit.height(), .001f);
        assertTrue(a.inMargin(a.left + 1, a.top + 64));
        assertFalse(a.inMargin(fit.left + 1, a.top + 64));
        a.fitCanvas((int) a.width, (int) a.height);
        assertFalse(a.inMargin(a.left + 1, a.top + 1));
    }

    private static void same(StageLayout.Bounds before, Window after) {
        assertEquals(before.left, after.left, 1);
        assertEquals(before.top, after.top, 1);
        assertEquals(before.width(), after.width, 1);
        assertEquals(before.height(), after.height, 1);
    }

    @Test public void minimizedWindowHandoffIncludesHiddenSetsAndEndsOnRestoreOrRemoval() {
        assertFalse(desk.hasMinimizedWindows());
        desk.minimize(a);
        assertTrue(desk.hasMinimizedWindows());
        desk.toggleShowDesktop();
        assertTrue(desk.hasMinimizedWindows());
        desk.toggleShowDesktop();
        assertTrue(desk.hasMinimizedWindows());
        desk.raise(a);
        assertFalse(desk.hasMinimizedWindows());
        desk.minimize(b);
        desk.remove(b.id);
        assertFalse(desk.hasMinimizedWindows());
    }

    @Test public void focusAndMinimizeOnlyReorderTheStack() {
        assertSame(a, desk.front());
        assertSame(c, desk.add("c"));
        StageLayout.Bounds original = b.content();
        desk.raise(b);
        assertTrue(b.z > a.z && a.z > c.z);
        desk.minimize(b);
        assertSame(a, desk.front());
        assertFalse(desk.visible("b"));
        desk.remove("a");
        assertSame(c, desk.front());
        desk.minimize(c);
        assertNull(desk.front());
        assertFalse(desk.arrange(true));
        desk.raise(b);
        assertSame(b, desk.front());
        same(original, b);
        desk.reset();
        assertEquals(0, desk.size());
        assertNull(desk.front());
    }

    @Test public void moveAndResizeUseLastSampleAndCancelRollsBack() {
        StageLayout.Bounds original = a.content(), other = b.content();
        desk.begin(a, false, 200, 50);
        desk.drag(330, 100);
        desk.cancel();
        same(original, a);
        desk.begin(a, false, 200, 50);
        desk.drag(210, 65);
        desk.commit(321, 81);
        assertEquals(original.left + 121, a.left, .01f);
        assertEquals(original.top + 31, a.top, .01f);
        StageLayout.Bounds moved = a.content();
        desk.begin(a, true, 800, 550);
        desk.drag(301, 120);
        desk.cancel();
        same(moved, a);
        desk.begin(a, true, 800, 550);
        desk.commit(703, 600);
        assertEquals(moved.width() - 97, a.width, .01f);
        assertEquals(moved.height() + 50, a.height, .01f);
        desk.begin(a, true, 703, 600);
        desk.commit(1600, 1100);
        assertEquals(1280 - 6, a.left + a.width, .01f);
        assertEquals(844 - DesktopSession.TASKBAR_DP - 6, a.top + a.height, .01f);
        same(other, b);
    }

    @Test public void snapAndMaximizeRetainNormalGeometryAcrossRotation() {
        StageLayout.Bounds original = a.content();
        desk.begin(a, false, 120, 46);
        desk.drag(1279, 256);
        assertEquals(DesktopSession.Snap.RIGHT, desk.preview());
        desk.commit(1279, 256);
        StageLayout.Bounds right = a.content();
        assertTrue(right.left > 640);
        desk.toggleMax(a);
        assertTrue(a.maximized());
        assertEquals(0, a.left, .01f);
        assertEquals(desk.titleHeight(), a.top, .01f);
        assertEquals(1280, a.width, .01f);
        assertEquals(844 - DesktopSession.TASKBAR_DP - desk.titleHeight(), a.height, .01f);
        desk.viewport(844, 1280, 1);
        assertEquals(844, a.width, .01f);
        assertEquals(1280 - DesktopSession.TASKBAR_DP - desk.titleHeight(), a.height, .01f);
        desk.minimize(a);
        desk.raise(a);
        desk.viewport(1280, 844, 1);
        desk.toggleMax(a);
        same(right, a);
        desk.begin(a, false, 800, 20);
        desk.commit(640, 250);
        assertEquals(original.width(), a.width, 1);
        assertEquals(original.height(), a.height, 1);
        StageLayout.Bounds restored = a.content();
        desk.begin(a, false, a.left + 120, a.top - 20);
        desk.commit(560, 0);
        assertTrue(a.maximized());
        desk.toggleMax(a);
        same(restored, a);
    }

    @Test public void tileIncludesTitleAndDoesNotRestoreMinimizedApps() {
        StageLayout.Bounds original = a.content();
        desk.raise(c);
        assertTrue(desk.arrange(true));
        assertSame(c, desk.front());
        assertTrue(a.left + a.width < b.left);
        assertTrue(b.top + b.height < c.top - desk.titleHeight());
        assertTrue(c.width > a.width);
        desk.minimize(c);
        assertTrue(desk.arrange(true));
        assertFalse(desk.visible(c.id));
        assertEquals(a.height, b.height, .01f);
        assertTrue(desk.arrange(false));
        same(original, a);
    }

    @Test public void compactScreensRejectImpossibleGridAndKeepHandlesReachable() {
        desk.viewport(800, 600, 2.5f);
        StageLayout.Bounds original = a.content();
        assertFalse(desk.arrange(true));
        same(original, a);
        desk.begin(a, true, 200, 200);
        desk.commit(-500, -500);
        assertTrue(a.width >= 238 * 2.5f);
        desk.begin(a, false, 160, 140);
        desk.drag(830, 420);
        assertEquals(DesktopSession.Snap.NONE, desk.preview());
        desk.commit(830, 420);
        assertTrue(a.left + a.width > 800 && a.left <= 800 - 56 * 2.5f);
        assertTrue(a.top >= desk.titleHeight() && a.top <= 600 - DesktopSession.TASKBAR_DP * 2.5f);
    }

    @Test public void compactCascadeKeepsCaptionControlsOnScreen() {
        Window fourth = desk.add("d");
        desk.viewport(320, 480, 1);
        assertTrue(fourth.left + fourth.width <= 320);
        desk.begin(fourth, false, fourth.left + 30, fourth.top - 15);
        desk.commit(270, 220);
        assertTrue(fourth.left + fourth.width > 320);
        assertTrue(desk.arrange(false));
        assertTrue(fourth.left + fourth.width <= 320);
    }

    @Test public void overflowSurvivesReleaseCancelAndRestoreWithoutResizing() {
        float width = a.width, height = a.height;
        desk.begin(a, false, a.left + 320, a.top - 16);
        desk.commit(50, 680);
        assertEquals(-270, a.left, 1);
        assertTrue(a.top + a.height > 844);
        StageLayout.Bounds moved = a.content();
        desk.begin(a, false, 50, 680);
        desk.drag(450, 240);
        desk.cancel();
        same(moved, a);
        desk.toggleMax(a);
        desk.toggleMax(a);
        same(moved, a);
        desk.begin(a, false, 50, 680);
        desk.commit(440, 100);
        assertEquals(120, a.left, 1);
        assertEquals(width, a.width, 0);
        assertEquals(height, a.height, 0);
    }

    @Test public void showDesktopMinimizesVisibleWindowsAndRestoresOnlyThatSet() {
        desk.minimize(c);
        assertTrue(desk.toggleShowDesktop());
        assertNull(desk.front());
        assertFalse(desk.visible("a"));
        assertFalse(desk.visible("b"));
        assertFalse(desk.visible("c"));

        assertTrue(desk.toggleShowDesktop());
        assertTrue(desk.visible("a"));
        assertTrue(desk.visible("b"));
        assertFalse(desk.visible("c"));
        assertSame(a, desk.front());

        // Raising one window after Show Desktop clears the saved restore set.
        assertTrue(desk.toggleShowDesktop());
        desk.raise(c);
        assertTrue(desk.toggleShowDesktop());
        assertNull(desk.front());
        assertTrue(desk.toggleShowDesktop());
        assertTrue(desk.visible("c"));
        assertFalse(desk.visible("a"));
        assertFalse(desk.visible("b"));
    }

    @Test public void fullSnapPreviewCoversEntireWorkAreaAboveTaskbar() {
        desk.begin(a, false, 200, 100);
        desk.drag(400, 4);
        assertEquals(DesktopSession.Snap.FULL, desk.preview());
        assertEquals(0, desk.previewLeft(), .01f);
        assertEquals(0, desk.previewTop(), .01f);
        assertEquals(1280, desk.previewRight(), .01f);
        assertEquals(844 - DesktopSession.TASKBAR_DP, desk.previewBottom(), .01f);
        desk.cancel();
    }

    @Test public void halfSnapFallsBackToFlushWorkAreaOnNarrowScreenAndRestoresOnWideScreen() {
        desk.begin(a, false, 120, 46);
        desk.commit(1279, 256);
        assertFalse(a.maximized());
        assertFalse(desk.fillsWorkArea(a));
        assertTrue(a.left > 640);

        // Rotate to a narrow screen where two 238dp halves do not fit.
        desk.viewport(800, 1280, 2.5f);
        assertFalse(a.maximized());
        assertTrue(desk.fillsWorkArea(a));
        assertEquals(0, a.left, .01f);
        assertEquals(desk.titleHeight(), a.top, .01f);
        assertEquals(800, a.width, .01f);

        // Rotate back to wide landscape: original right-half snap is restored.
        desk.viewport(1280, 844, 1);
        assertFalse(desk.fillsWorkArea(a));
        assertTrue(a.left > 640);
    }

    @Test public void canceledOrRemovedGestureCannotResurrectWindow() {
        StageLayout.Bounds original = b.content();
        desk.begin(b, false, 240, 120);
        desk.drag(5, 240);
        desk.viewport(844, 1280, 1);
        desk.commit(5, 240);
        desk.viewport(1280, 844, 1);
        same(original, b);
        desk.begin(b, true, 400, 350);
        desk.drag(510, 490);
        desk.remove("b");
        desk.commit(400, 420);
        assertFalse(desk.moving());
        assertFalse(desk.visible("b"));
        assertNotSame(b, desk.add("b"));
    }

    @Test public void bottomOnlyOutlineTopPushesTopCornerRoundingAboveContentSeam() {
        assertEquals(0, DesktopSession.bottomOnlyOutlineTop(0f));
        assertEquals(0, DesktopSession.bottomOnlyOutlineTop(-2f));
        assertEquals(-12, DesktopSession.bottomOnlyOutlineTop(12f));
        assertEquals(-13, DesktopSession.bottomOnlyOutlineTop(12.2f));
        assertEquals(DesktopSession.CORNER_DP,
                StagePresentation.cardCornerRadiusDp(cn.paperfly.workbench.model.WorkspaceMode.PC_DESKTOP, false, true, false));
    }

    @Test public void resizingAndUnsnappingTrackOnlySizeChangingGestures() {
        assertFalse(desk.resizing("a"));
        assertFalse(desk.unsnapping("a"));

        // Plain move of an unsnapped window does not resize.
        desk.begin(a, false, 200, 50);
        desk.drag(260, 80);
        assertFalse(desk.resizing("a"));
        assertFalse(desk.unsnapping("a"));
        assertFalse(desk.resizing("b"));
        desk.commit(260, 80);

        // Corner resize marks only the dragged window as resizing (non-unsnapping).
        desk.begin(a, true, 800, 550);
        desk.drag(720, 480);
        assertTrue(desk.resizing("a"));
        assertFalse(desk.unsnapping("a"));
        assertFalse(desk.resizing("b"));
        desk.cancel();
        assertFalse(desk.resizing("a"));
        assertFalse(desk.unsnapping("a"));

        // Dragging a maximized window from its title bar unsnaps immediately and resizes.
        desk.toggleMax(a);
        assertTrue(a.maximized());
        desk.begin(a, false, 400, 20);
        desk.drag(440, 120);
        assertTrue(desk.resizing("a"));
        assertTrue(desk.unsnapping("a"));
        assertFalse(desk.resizing("b"));
        desk.commit(440, 120);
        assertFalse(desk.resizing("a"));
        assertFalse(desk.unsnapping("a"));

        // Dragging a left-snapped window also reports unsnapping until canceled or removed.
        desk.begin(b, false, 120, 46);
        desk.commit(4, 240);
        desk.begin(b, false, 120, 20);
        desk.drag(220, 160);
        assertTrue(desk.resizing("b"));
        assertTrue(desk.unsnapping("b"));
        desk.remove("b");
        assertFalse(desk.resizing("b"));
        assertFalse(desk.unsnapping("b"));
    }

    @Test public void leftEdgeResizeAndKeyboardSnapPreserveBoundsAndRightEdge() {
        float originalRight = b.left + b.width;
        float originalLeft = b.left;
        desk.begin(b, DesktopSession.EDGE_LEFT, originalLeft, b.top + 80);
        desk.commit(originalLeft + 60, b.top + 80);
        assertEquals(originalRight, b.left + b.width, 1f);
        assertEquals(originalLeft + 60, b.left, 1f);

        // Keyboard snap toggles left half, switches to right half, and toggles back to floating.
        assertTrue(desk.snap(b, DesktopSession.Snap.LEFT));
        assertTrue(b.left <= 8f);
        assertTrue(b.width < 700f);
        assertTrue(desk.snap(b, DesktopSession.Snap.RIGHT));
        assertTrue(b.left > 600f);
        assertTrue(desk.snap(b, DesktopSession.Snap.RIGHT));
        assertEquals(originalLeft + 60, b.left, 2f);

        // Compact screen rejects half-snap cleanly.
        desk.viewport(400, 600, 1f);
        assertFalse(desk.snap(b, DesktopSession.Snap.LEFT));
    }

    @Test public void topAndTopLeftEdgeResizeKeepBottomRightAnchored() {
        float originalBottom = b.top + b.height;
        float originalRight = b.left + b.width;
        float originalTop = b.top;
        float originalLeft = b.left;
        desk.begin(b, DesktopSession.EDGE_TOP | DesktopSession.EDGE_LEFT, originalLeft, originalTop - desk.titleHeight());
        desk.commit(originalLeft + 40, originalTop - desk.titleHeight() + 50);
        assertEquals(originalBottom, b.top + b.height, 1f);
        assertEquals(originalRight, b.left + b.width, 1f);
        assertEquals(originalTop + 50, b.top, 1f);
        assertEquals(originalLeft + 40, b.left, 1f);
    }

    @Test public void restoringTaskbarOnlyLiftsWindowsPreviouslyInsideTheScreen() {
        desk.viewport(1280, 844, 1, true);
        desk.begin(a, false, a.left + 60, a.top - 16);
        desk.commit(300, 838 - a.height - 16);
        assertEquals(838, a.top + a.height, 1);
        float height = a.height;
        desk.begin(b, false, b.left + 60, b.top - 16);
        desk.commit(350, 650);
        assertTrue(b.top + b.height > 844);
        StageLayout.Bounds overflow = b.content();

        desk.viewport(1280, 844, 1, false);
        assertEquals(844 - DesktopSession.TASKBAR_DP - 6, a.top + a.height, 1);
        assertEquals(height, a.height, 0);
        same(overflow, b);
        desk.toggleMax(a);
        desk.toggleMax(a);
        assertEquals(844 - DesktopSession.TASKBAR_DP - 6, a.top + a.height, 1);
    }

    @Test public void externalTaskbarTogglePreservesFreeWindowsAndReprojectsMaximizedWindows() {
        desk.toggleMax(a);
        StageLayout.Bounds maximized = a.content(), free = b.content();
        desk.viewport(1280, 844, 1, true);
        same(free, b);
        assertEquals(844, a.top + a.height, .01f);
        assertSame(a, desk.front());
        desk.viewport(1280, 844, 1);
        same(maximized, a);
        same(free, b);
    }
}
