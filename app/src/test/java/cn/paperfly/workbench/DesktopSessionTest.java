package cn.paperfly.workbench;

import cn.paperfly.workbench.DesktopSession.Window;
import cn.paperfly.workbench.model.WindowPreferences;
import cn.paperfly.workbench.model.WindowPreferences.TaskbarHeight;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DesktopSessionTest {
    @Test public void resizeSnapAndUnsnapUpdatePreferenceWhilePlainMoveDoesNot() {
        desk.setAspect(a, 9f / 16);
        desk.toggleLock(a);
        // Locked resize updates remembered area fraction while keeping the exact aspect.
        desk.begin(a, true, 0, 0);
        assertTrue(desk.commit(-30, -50));
        assertNotNull(a.ratio());
        assertEquals(9f / 16, a.ratio().aspect(), .0001f);
        assertTrue(a.ratio().locked());
        assertTrue(a.ratio().hasArea());

        // Temporary tiling clears in-session constraints; plain move does not commit a new preference.
        assertTrue(desk.arrange(true));
        desk.begin(a, false, a.left + 20, a.top - 10);
        assertFalse(desk.commit(a.left + 40, a.top - 10));

        // Free resize after tiling commits the new explicit ratio and area.
        desk.begin(a, true, 0, 0);
        assertTrue(desk.commit(-30, -50));
        assertNotNull(a.ratio());
        assertEquals(a.width / a.height, a.ratio().aspect(), .0001f);
        assertFalse(a.ratio().locked());
        assertTrue(a.ratio().hasArea());
        assertEquals(WindowPreferences.Form.FREE, a.ratio().form());

        // Dragging to top edge commits FULL form; dragging back to center commits FREE form.
        desk.begin(a, false, a.left + 40, a.top - 10);
        assertTrue(desk.commit(400, 4));
        assertEquals(WindowPreferences.Form.FULL, a.ratio().form());
        desk.begin(a, false, 400, 10);
        assertTrue(desk.commit(450, 200));
        assertEquals(WindowPreferences.Form.FREE, a.ratio().form());

        // Committing without an active gesture returns false.
        assertFalse(desk.commit(-30, -50));
    }

    @Test public void mirrorEligibilityTracksOcclusionStackingOffscreenAndMotion() {
        // Default cascade stacks a (front) over b over c with overlapping bounds.
        assertTrue(desk.isMirrorEligible(a));
        assertFalse(desk.isMirrorEligible(b));
        assertFalse(desk.isMirrorEligible(c));

        // Pinning b lifts it above a; now b is unoccluded and a is occluded.
        desk.togglePin(b);
        assertTrue(desk.isMirrorEligible(b));
        assertFalse(desk.isMirrorEligible(a));
        desk.togglePin(b);
        assertTrue(desk.isMirrorEligible(a));

        // Minimizing a exposes b (still overlapping c).
        desk.minimize(a);
        assertFalse(desk.isMirrorEligible(a));
        assertTrue(desk.isMirrorEligible(b));
        assertFalse(desk.isMirrorEligible(c));

        // Non-overlapping snapped halves are both unoccluded and mirror-eligible.
        desk.snap(a, DesktopSession.Snap.LEFT);
        desk.snap(b, DesktopSession.Snap.RIGHT);
        desk.minimize(c);
        assertTrue(desk.isMirrorEligible(a));
        assertTrue(desk.isMirrorEligible(b));

        // Maximizing a covers b completely.
        desk.toggleMax(a);
        assertTrue(desk.isMirrorEligible(a));
        assertFalse(desk.isMirrorEligible(b));
        desk.toggleMax(a);

        // Moving any window disables mirroring until the gesture finishes.
        desk.begin(a, false, a.left + 20, a.top - 10);
        assertFalse(desk.isMirrorEligible(a));
        assertFalse(desk.isMirrorEligible(b));
        desk.cancel();
        assertTrue(desk.isMirrorEligible(a));

        // A partially offscreen window falls back to TextureView.
        desk.place(a, 10, 120);
        assertTrue(a.left < 0f);
        assertFalse(desk.isMirrorEligible(a));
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

    @Test public void freeResizeAreaLockAndFormsReturnOnReopenAndAcrossRotation() {
        // Free drag resize remembers exact content aspect and size on the same screen.
        desk.begin(a, DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_BOTTOM, 0, 0);
        assertTrue(desk.commit(-220, -120));
        float resizedW = a.width, resizedH = a.height;
        WindowPreferences.Ratio freeChoice = a.ratio();
        assertNotNull(freeChoice);
        assertEquals(resizedW / resizedH, freeChoice.aspect(), .001f);
        assertFalse(freeChoice.locked());
        assertTrue(freeChoice.hasArea());
        assertEquals(WindowPreferences.Form.FREE, freeChoice.form());

        desk.remove(a.id);
        Window sameScreen = desk.add("a", freeChoice);
        assertEquals(resizedW, sameScreen.width, 1.5f);
        assertEquals(resizedH, sameScreen.height, 1.5f);
        assertFalse(sameScreen.locked());
        assertFalse(sameScreen.canRestoreSize());

        // Maximizing preserves both FULL form and the underlying custom free ratio/size.
        desk.toggleMax(sameScreen);
        WindowPreferences.Ratio maxChoice = sameScreen.ratio();
        assertEquals(WindowPreferences.Form.FULL, maxChoice.form());
        assertEquals(freeChoice.aspect(), maxChoice.aspect(), .001f);
        assertEquals(freeChoice.areaFraction(), maxChoice.areaFraction(), .001f);

        desk.remove(sameScreen.id);
        Window reopenedMax = desk.add("a", maxChoice);
        assertTrue(reopenedMax.maximized());
        assertFalse(reopenedMax.canRestoreSize());
        desk.toggleMax(reopenedMax);
        assertFalse(reopenedMax.maximized());
        assertEquals(resizedW, reopenedMax.width, 1.5f);
        assertEquals(resizedH, reopenedMax.height, 1.5f);

        // Left/right snap on a default window remembers only the form and restores default on unsnap.
        desk.snap(b, DesktopSession.Snap.LEFT);
        WindowPreferences.Ratio leftOnly = b.ratio();
        assertNotNull(leftOnly);
        assertFalse(leftOnly.hasAspect());
        assertFalse(leftOnly.hasArea());
        assertEquals(WindowPreferences.Form.LEFT, leftOnly.form());
        desk.remove(b.id);
        Window reopenedLeft = desk.add("b", leftOnly);
        assertTrue(reopenedLeft.left <= 8f && reopenedLeft.width < 700f);
        desk.snap(reopenedLeft, DesktopSession.Snap.LEFT);
        assertNull(reopenedLeft.ratio());

        // Locked preset with custom size returns across screen rotation without overflowing.
        desk.setAspect(reopenedMax, 9f / 16);
        desk.toggleLock(reopenedMax);
        desk.begin(reopenedMax, true, 0, 0);
        assertTrue(desk.commit(40, 80));
        WindowPreferences.Ratio lockedChoice = reopenedMax.ratio();
        desk.remove(reopenedMax.id);
        desk.viewport(660, 1100, 1.4f);
        Window rotated = desk.add("a", lockedChoice);
        assertEquals(9f / 16, rotated.width / rotated.height, .005f);
        assertTrue(rotated.locked());
        assertFalse(rotated.maximized());
        assertTrue(rotated.top + rotated.height <= 1100);
        assertSame(rotated, desk.add("a", freeChoice));

        // Reset clears aspect, area, lock, and form completely.
        desk.toggleMax(rotated);
        assertTrue(rotated.hasPreference());
        desk.resetRatio(rotated);
        assertNull(rotated.ratio());
        assertFalse(rotated.hasPreference());
        assertFalse(rotated.maximized());
        assertFalse(rotated.canRestoreSize());
    }

    @Test public void initialPreferenceAddedBeforeViewportAppliesOnceViewportIsKnown() {
        DesktopSession freshDesk = new DesktopSession();
        WindowPreferences.Ratio pref = new WindowPreferences.Ratio(9f / 16, true, .28f, WindowPreferences.Form.RIGHT);
        Window win = freshDesk.add("early", pref);
        freshDesk.viewport(1280, 844, 1);
        assertTrue(win.left > 640f);
        assertTrue(win.locked());
        freshDesk.snap(win, DesktopSession.Snap.RIGHT);
        assertEquals(9f / 16, win.width / win.height, .005f);
        float expectedArea = .28f * (1280 - 12) * (844 - WindowPreferences.DEFAULT.taskbarHeight.dp - 12 - DesktopSession.TITLE_DP);
        assertEquals(expectedArea, win.width * win.height, expectedArea * .02f);
    }

    @Test public void temporaryArrangePreservesRememberedFreePreferenceAcrossFormChanges() {
        desk.setAspect(a, 9f / 16);
        desk.toggleLock(a);
        desk.begin(a, true, 0, 0);
        assertTrue(desk.commit(-40, -60));
        WindowPreferences.Ratio original = a.ratio();
        assertNotNull(original);

        // Tile then cascade, then maximize: underlying custom ratio, area and lock stay intact.
        assertTrue(desk.arrange(true));
        assertTrue(desk.arrange(false));
        desk.toggleMax(a);
        WindowPreferences.Ratio maxed = a.ratio();
        assertEquals(WindowPreferences.Form.FULL, maxed.form());
        assertEquals(original.aspect(), maxed.aspect(), .0001f);
        assertEquals(original.areaFraction(), maxed.areaFraction(), .0001f);
        assertTrue(maxed.locked());

        // Reopen with that preference and unmaximize: restores original custom ratio, lock and size.
        desk.remove(a.id);
        Window reopened = desk.add("a", maxed);
        assertTrue(reopened.maximized());
        desk.toggleMax(reopened);
        assertEquals(9f / 16, reopened.width / reopened.height, .005f);
        assertTrue(reopened.locked());
        float expectedArea = original.areaFraction()
                * (1280 - 12) * (844 - WindowPreferences.DEFAULT.taskbarHeight.dp - 12 - DesktopSession.TITLE_DP);
        assertEquals(expectedArea, reopened.width * reopened.height, expectedArea * .02f);

        // Tiling then left-snapping also keeps the underlying free preference.
        assertTrue(desk.arrange(true));
        assertTrue(desk.snap(reopened, DesktopSession.Snap.LEFT));
        WindowPreferences.Ratio snapped = reopened.ratio();
        assertEquals(WindowPreferences.Form.LEFT, snapped.form());
        assertEquals(original.aspect(), snapped.aspect(), .0001f);
        assertEquals(original.areaFraction(), snapped.areaFraction(), .0001f);
        assertTrue(snapped.locked());
    }

    @Test public void narrowReopenRotatedToWideScreenRestoresSavedAreaFraction() {
        WindowPreferences.Ratio wideMax = new WindowPreferences.Ratio(2f, false, .40f, WindowPreferences.Form.FULL);
        desk.remove(a.id);
        desk.viewport(660, 1100, 1);
        Window reopened = desk.add("a", wideMax);
        assertTrue(reopened.maximized());

        // Rotate to wide landscape where 2:1 at 40% area easily fits, then unmaximize.
        desk.viewport(1280, 844, 1);
        desk.toggleMax(reopened);
        assertFalse(reopened.maximized());
        assertEquals(2f, reopened.width / reopened.height, .01f);
        float expectedArea = .40f * (1280 - 12) * (844 - WindowPreferences.DEFAULT.taskbarHeight.dp - 12 - DesktopSession.TITLE_DP);
        assertEquals(expectedArea, reopened.width * reopened.height, expectedArea * .02f);
    }

    @Test public void noOpResizeOnSnappedWindowPreservesSnapForm() {
        assertTrue(desk.snap(b, DesktopSession.Snap.LEFT));
        assertEquals(WindowPreferences.Form.LEFT, b.ratio().form());

        // Dragging the left edge further past the screen boundary produces no size change.
        desk.begin(b, DesktopSession.EDGE_LEFT, b.left, b.top + 80);
        assertFalse(desk.commit(b.left - 80, b.top + 80));
        assertEquals(WindowPreferences.Form.LEFT, b.ratio().form());

        // Dragging the right edge inward then returning to the starting width also preserves LEFT snap.
        float rightEdge = b.left + b.width;
        desk.begin(b, DesktopSession.EDGE_RIGHT, rightEdge, b.top + 80);
        desk.drag(rightEdge - 90, b.top + 80);
        assertFalse(desk.commit(rightEdge, b.top + 80));
        assertEquals(WindowPreferences.Form.LEFT, b.ratio().form());

        // Free window after a taskbar toggle keeps its exact pixel bounds on a no-op resize.
        desk.setAspect(a, 4f / 3);
        desk.begin(a, true, 0, 0);
        assertTrue(desk.commit(-120, -90));
        desk.viewport(1280, 844, 1, true);
        StageLayout.Bounds beforeNoOp = a.content();
        desk.begin(a, DesktopSession.EDGE_RIGHT, a.left + a.width, a.top + 60);
        desk.drag(a.left + a.width - 50, a.top + 60);
        assertFalse(desk.commit(a.left + a.width + 50, a.top + 60));
        same(beforeNoOp, a);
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
        assertEquals(844 - WindowPreferences.DEFAULT.taskbarHeight.dp - 6, a.top + a.height, .01f);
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
        assertSame(a, desk.topMaximized());
        assertEquals(0, a.left, .01f);
        assertEquals(0, a.top, .01f);
        assertEquals(1280, a.width, .01f);
        assertEquals(844, a.height, .01f);
        desk.viewport(844, 1280, 1);
        assertEquals(844, a.width, .01f);
        assertEquals(1280, a.height, .01f);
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
        assertTrue(a.top >= desk.titleHeight() && a.top <= 600 - WindowPreferences.DEFAULT.taskbarHeight.dp * 2.5f);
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

    @Test public void fullSnapPreviewMatchesTheEntireScreenOnCommit() {
        desk.begin(a, false, 200, 100);
        desk.drag(400, 4);
        assertEquals(DesktopSession.Snap.FULL, desk.preview());
        assertTrue(desk.showsTaskbar());
        assertEquals(0, desk.previewLeft(), .01f);
        assertEquals(0, desk.previewTop(), .01f);
        assertEquals(1280, desk.previewRight(), .01f);
        assertEquals(844, desk.previewBottom(), .01f);
        float bottom = desk.previewBottom();
        desk.commit(400, 4);
        assertFalse(desk.showsTaskbar());
        assertEquals(bottom, a.top + a.height, .01f);
        desk.begin(a, false, 400, 10);
        desk.drag(480, 230);
        desk.cancel();
        assertFalse(desk.showsTaskbar());
        assertEquals(bottom, a.top + a.height, .01f);
        desk.begin(a, false, 400, 10);
        desk.commit(480, 230);
        assertTrue(desk.showsTaskbar());
    }

    @Test public void taskbarFollowsFrontWindowWithoutResizingOtherCanvases() {
        StageLayout.Bounds original = a.content(), free = b.content();
        assertTrue(desk.snap(c, DesktopSession.Snap.LEFT));
        StageLayout.Bounds half = c.content();
        desk.toggleMax(a);
        assertFalse(desk.showsTaskbar());
        assertEquals(844, a.canvasBounds().bottom, 0);
        same(free, b);
        same(half, c);
        desk.raise(b);
        assertTrue(desk.showsTaskbar());
        assertEquals(844, a.canvasBounds().bottom, 0);
        desk.minimize(b);
        assertFalse(desk.showsTaskbar());
        desk.minimize(a);
        assertTrue(desk.showsTaskbar());
        desk.raise(a);
        assertFalse(desk.showsTaskbar());
        desk.toggleMax(a);
        assertTrue(desk.showsTaskbar());
        same(original, a);
        same(half, c);
    }

    @Test public void rememberedAndPinnedMaximizedWindowsRespectShowDesktopAndClose() {
        desk.remove(a.id);
        Window restored = desk.add(a.id, new WindowPreferences.Ratio(0, false, 0, WindowPreferences.Form.FULL));
        assertTrue(desk.showsTaskbar()); // Restored in the background.
        desk.raise(restored);
        assertFalse(desk.showsTaskbar());
        desk.togglePin(restored);
        desk.raise(b);
        assertFalse(desk.showsTaskbar());
        assertTrue(desk.toggleShowDesktop());
        assertTrue(desk.showsTaskbar());
        assertTrue(desk.toggleShowDesktop());
        assertFalse(desk.showsTaskbar());
        desk.remove(restored.id);
        assertTrue(desk.showsTaskbar());
        assertTrue(desk.snap(b, DesktopSession.Snap.FULL));
        assertFalse(desk.showsTaskbar());
        assertTrue(desk.arrange(true));
        assertTrue(desk.showsTaskbar());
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
        assertTrue(desk.showsTaskbar());
        assertEquals(1280 - WindowPreferences.DEFAULT.taskbarHeight.dp * 2.5f, a.top + a.height, .01f);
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

        // Dragging a maximized window from its overlaid title bar unsnaps immediately from y=0.
        desk.toggleMax(a);
        assertTrue(a.maximized());
        assertEquals(0f, a.top, .01f);
        desk.begin(a, false, 400, 16);
        desk.drag(440, 120);
        assertTrue(desk.resizing("a"));
        assertTrue(desk.unsnapping("a"));
        assertEquals(104f + desk.titleHeight(), a.top, 1f);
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

    @Test public void changingHeightOnTheSameScreenReflowsSnapsButKeepsFreeAndMaximizedCanvases() {
        assertEquals(60, WindowPreferences.DEFAULT.taskbarHeight.dp);
        StageLayout.Bounds free = c.content();
        desk.toggleMax(a);
        StageLayout.Bounds full = a.content();
        assertTrue(desk.snap(b, DesktopSession.Snap.LEFT));
        for (TaskbarHeight height : TaskbarHeight.values()) {
            desk.viewport(1280, 844, 1, false, false, height);
            assertTrue(desk.showsTaskbar());
            assertEquals(844 - height.dp - 6, b.top + b.height, .01f);
            same(full, a);
            same(free, c);
        }
        desk.raise(a);
        assertFalse(desk.showsTaskbar());
        same(full, a);
        desk.toggleMax(a);
        assertTrue(desk.showsTaskbar());
        assertEquals(844 - 72 - 6, b.top + b.height, .01f);
    }

    @Test public void heightRespectsDensityShortScreenAndExternalFullscreen() {
        assertTrue(desk.snap(a, DesktopSession.Snap.RIGHT));
        desk.viewport(800, 1280, 2.625f, false, true, TaskbarHeight.COMPACT);
        assertEquals(1280 - Math.round(48 * 2.625f), a.top + a.height, .01f);
        desk.viewport(800, 1280, 2.625f, true, true, TaskbarHeight.TALL);
        assertFalse(desk.showsTaskbar());
        assertEquals(1280, a.top + a.height, .01f);
        desk.viewport(800, 1280, 2.625f, false, true, TaskbarHeight.TALL);
        assertTrue(desk.showsTaskbar());
        assertEquals(1280 - Math.round(72 * 2.625f), a.top + a.height, .01f);
        desk.viewport(1280, 600, 2.5f, false, true, TaskbarHeight.TALL);
        assertTrue(a.height > 0);
        assertTrue(a.top + a.height <= 600 - 72 * 2.5f);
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
        assertEquals(844 - WindowPreferences.DEFAULT.taskbarHeight.dp - 6, a.top + a.height, 1);
        assertEquals(height, a.height, 0);
        same(overflow, b);
        desk.toggleMax(a);
        desk.toggleMax(a);
        assertEquals(844 - WindowPreferences.DEFAULT.taskbarHeight.dp - 6, a.top + a.height, 1);
    }

    @Test public void externalTaskbarTogglePreservesFreeAndMaximizedWindows() {
        desk.toggleMax(a);
        StageLayout.Bounds maximized = a.content(), free = b.content();
        desk.viewport(1280, 844, 1, true);
        assertFalse(desk.showsTaskbar());
        same(free, b);
        assertEquals(844, a.top + a.height, .01f);
        assertSame(a, desk.front());
        desk.raise(b);
        assertFalse(desk.showsTaskbar());
        desk.viewport(1280, 844, 1);
        assertTrue(desk.showsTaskbar());
        same(maximized, a);
        same(free, b);
        desk.raise(a);
        assertFalse(desk.showsTaskbar());
        assertSame(a, desk.topMaximized());
        desk.raise(b);
        assertTrue(desk.showsTaskbar());
        assertNull(desk.topMaximized());
        desk.togglePin(a);
        assertFalse(desk.showsTaskbar());
        assertSame(a, desk.topMaximized());

        // Pinning a free window must not block an active maximized window behind it
        // from hiding the taskbar or owning the auto-hide maximized title bar.
        desk.togglePin(b);
        assertTrue(desk.pinned(b));
        assertFalse(b.maximized());
        desk.raise(a);
        assertSame(a, desk.front());
        assertTrue(a.maximized());
        assertFalse(desk.showsTaskbar());
        assertSame(a, desk.topMaximized());
    }

    @Test public void autoHideTaskbarReclaimsWorkAreaWithoutResizingFittingFreeWindows() {
        DesktopSession desk = new DesktopSession();
        desk.viewport(1280, 844, 1, false, false, false, WindowPreferences.TaskbarHeight.STANDARD);
        Window snapped = desk.add("left");
        desk.snap(snapped, DesktopSession.Snap.LEFT);
        Window free = desk.add("free");
        float freeW = free.width, freeH = free.height;
        assertTrue(desk.showsTaskbar());
        assertFalse(desk.allowsAutoHideTaskbar());
        assertEquals(844 - WindowPreferences.TaskbarHeight.STANDARD.dp - 6, snapped.top + snapped.height, 1f);

        // Enabling auto-hide reclaims taskbar height for snapped windows while keeping free window size.
        desk.viewport(1280, 844, 1, false, true, false, WindowPreferences.TaskbarHeight.STANDARD);
        assertFalse(desk.showsTaskbar());
        assertTrue(desk.allowsAutoHideTaskbar());
        assertTrue(desk.autoHideTaskbar());
        assertEquals(844f - 6, snapped.top + snapped.height, 1f);
        assertEquals(freeW, free.width, 0.01f);
        assertEquals(freeH, free.height, 0.01f);

        // External manual fullscreen suppresses the auto-hide overlay altogether.
        desk.viewport(1280, 844, 1, true, true, false, WindowPreferences.TaskbarHeight.STANDARD);
        assertFalse(desk.showsTaskbar());
        assertFalse(desk.allowsAutoHideTaskbar());

        // Restoring persistent taskbar moves snapped window back above the bar.
        desk.viewport(1280, 844, 1, false, false, false, WindowPreferences.TaskbarHeight.STANDARD);
        assertTrue(desk.showsTaskbar());
        assertFalse(desk.allowsAutoHideTaskbar());
        assertEquals(844 - WindowPreferences.TaskbarHeight.STANDARD.dp - 6, snapped.top + snapped.height, 1f);
    }
}
