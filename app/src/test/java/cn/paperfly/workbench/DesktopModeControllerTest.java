package cn.paperfly.workbench;

import org.junit.Test;
import cn.paperfly.workbench.external.ExternalPointerTarget.Shape;

import java.util.ArrayList;
import java.util.List;

import cn.paperfly.workbench.DesktopModeController.PanelRequest;
import cn.paperfly.workbench.DesktopModeController.SystemPanel;
import cn.paperfly.workbench.DesktopModeController.Hit;

import static org.junit.Assert.*;

public final class DesktopModeControllerTest {
    @Test public void mouseStartsMovingAndSizingAtDesktopDensity() {
        for (Hit hit : new Hit[]{Hit.MOVE, Hit.RESIZE}) {
            assertEquals(2, hit.dragSlop(16, 1f, true, 42, 1));
            assertEquals(3, hit.dragSlop(16, 1.5f, true, -1, 1));
            assertEquals(4, hit.dragSlop(4, 3f, true, 42, 1));
            assertEquals(1, hit.dragSlop(8, .3f, true, 42, 1));
        }
    }

    @Test public void touchTrackpadAndCaptionActionsKeepTheirExistingTolerance() {
        for (Hit hit : Hit.values()) {
            assertEquals(16, hit.dragSlop(16, 1f, false, 42, 1));
            assertEquals(16, hit.dragSlop(16, 1f, true, 0, 1));
            for (int buttons : new int[]{0, 2, 3, 4})
                assertEquals(16, hit.dragSlop(16, 1f, true, 42, buttons));
            if (hit != Hit.MOVE && hit != Hit.RESIZE)
                assertEquals(16, hit.dragSlop(16, 1f, true, 42, 1));
        }
    }

    @Test public void blankDesktopDragCannotTurnIntoSettingsLongPress() {
        assertFalse(DesktopShortcutLayer.movedBeyondSlop(0, 0, 12));
        assertFalse(DesktopShortcutLayer.movedBeyondSlop(12, 0, 12));
        assertTrue(DesktopShortcutLayer.movedBeyondSlop(-9, 9, 12));
        assertTrue(DesktopShortcutLayer.movedBeyondSlop(294, 61, 12));
    }

    private static class TestHost implements DesktopModeController.Host {
        @Override public void preview(String id) { fail(); }
        @Override public void changed(String id, boolean sizeChanged) { fail("Unexpected commit"); }
        @Override public void sync() { fail(); }
        @Override public void select(String id) { fail(); }
        @Override public void close(String id) { fail(); }
        @Override public void arrange() { fail(); }
        @Override public void add() { fail(); }
        @Override public void startMenu() { fail("Unexpected workbench menu"); }
        @Override public void openSystemPanel(PanelRequest request) { fail(); }
    }

    private static DesktopModeController panelController(List<PanelRequest> requests) {
        return new DesktopModeController(null, new DesktopSession(), new TestHost() {
            @Override public void openSystemPanel(PanelRequest request) { requests.add(request); }
        });
    }

    @Test public void onlyLatestPanelRequestCanRunAndOnlyOnce() {
        List<PanelRequest> requests = new ArrayList<>();
        DesktopModeController controller = panelController(requests);
        controller.requestSystemPanel(SystemPanel.NOTIFICATIONS);
        controller.requestSystemPanel(SystemPanel.QUICK_SETTINGS);
        assertEquals(SystemPanel.NOTIFICATIONS, requests.get(0).panel);
        assertEquals(SystemPanel.QUICK_SETTINGS, requests.get(1).panel);
        assertFalse(requests.get(0).claim());
        assertTrue(requests.get(1).claim());
        assertFalse(requests.get(1).claim());
    }

    @Test public void loadingAndResumingCannotStealPanelFocusDuringHostHandoffOrWhileCovered() {
        List<PanelRequest> requests = new ArrayList<>();
        DesktopModeController controller = panelController(requests);
        controller.requestSystemPanel(SystemPanel.NOTIFICATIONS);
        controller.onHostFocusChanged(false); // A window loads before the worker starts.
        controller.onHostFocusChanged(true);
        assertTrue(controller.preservePanelFocus());
        assertTrue(requests.get(0).claim());
        controller.onHostFocusChanged(true); // Helper moves focus to the physical display.
        assertTrue(controller.preservePanelFocus());
        controller.onHostFocusChanged(false); // SystemUI takes focus.
        assertTrue(controller.preservePanelFocus()); // Another window resumes.
        controller.cancel(); // Rotation while covered.
        assertTrue(controller.preservePanelFocus());
        controller.onHostFocusChanged(true);
        assertFalse(controller.preservePanelFocus());
    }

    @Test public void returningToAppRotatingPausingOrExitingCancelsQueuedPanelAndRestoresFocus() {
        List<PanelRequest> requests = new ArrayList<>();
        DesktopModeController controller = panelController(requests);
        for (Runnable cancel : List.<Runnable>of(controller::releasePanelFocus, controller::cancel,
                () -> controller.setTrayActive(false), controller::onExit)) {
            controller.requestSystemPanel(SystemPanel.QUICK_SETTINGS);
            cancel.run();
            assertFalse(requests.get(requests.size() - 1).claim());
            assertFalse(controller.preservePanelFocus());
        }
    }

    @Test public void staleFailureDoesNotReleaseNewerPanel() {
        List<PanelRequest> requests = new ArrayList<>();
        DesktopModeController controller = panelController(requests);
        controller.requestSystemPanel(SystemPanel.NOTIFICATIONS);
        assertTrue(requests.get(0).claim());
        controller.requestSystemPanel(SystemPanel.QUICK_SETTINGS);
        assertFalse(controller.onPanelFailure(requests.get(0)));
        assertTrue(controller.preservePanelFocus());
        assertTrue(requests.get(1).claim());
        assertTrue(controller.onPanelFailure(requests.get(1)));
        assertFalse(controller.preservePanelFocus());
    }

    @Test public void activityHandleKeepsItsTouchAreaClearOfCaptionButtonsEvenOnNarrowWindows() {
        for (float dp : new float[]{1, 1.5f, 2.75f}) {
            for (float width : new float[]{238, 280, 320, 672}) {
                float center = DesktopModeController.activityHandleCenter(width * dp, 40 * dp, dp);
                assertTrue(center - 24 * dp >= 48 * dp);
                assertTrue(center + 24 * dp < (width - 120) * dp);
                if (width >= 320) assertEquals(width * dp / 2, center, .01f);
            }
        }
    }

    @Test public void pauseRestoresOnlyTheDraggedSurfaceOnceBeforeAnyLateCancel() {
        DesktopSession desk = new DesktopSession();
        desk.viewport(1280, 844, 1);
        desk.add("a");
        DesktopSession.Window window = desk.add("b");
        StageLayout.Bounds initial = window.content();
        List<String> restored = new ArrayList<>();
        DesktopModeController controller = new DesktopModeController(null, desk, new TestHost() {
            @Override public void preview(String id) {
                assertFalse(desk.moving());
                assertFalse(desk.resizing(id));
                assertFalse(desk.unsnapping(id));
                assertEquals(DesktopSession.Snap.NONE, desk.preview());
                assertEquals(initial.left, window.left, 0);
                assertEquals(initial.top, window.top, 0);
                assertEquals(initial.width(), window.width, 0);
                assertEquals(initial.height(), window.height, 0);
                restored.add(id);
            }
        });

        desk.begin(window, false, 350, 130);
        desk.drag(4, 185);
        assertEquals(DesktopSession.Snap.LEFT, desk.preview());
        assertNotEquals(initial.left, window.left, 0);
        controller.cancel();
        assertEquals(List.of("b"), restored);
        controller.cancel();
        assertEquals(1, restored.size());

        desk.begin(window, true, 950, 580);
        desk.drag(850, 510);
        assertNotEquals(initial.width(), window.width, 0);
        controller.cancel();
        controller.cancel();
        assertEquals(List.of("b", "b"), restored);
        assertFalse(controller.hasActiveVeil());
        controller.beginVeilSync();
        controller.setVeil("b", true, true);
        controller.endVeilSync();
        controller.clearVeilsImmediate();
        assertFalse(controller.hasActiveVeil());
    }

    @Test public void marginClaimsPointerWithoutAdvertisingAButton() {
        assertNull(Hit.NONE.pointer(DesktopSession.EDGE_NONE));
        assertEquals(Shape.ARROW, Hit.MARGIN.pointer(DesktopSession.EDGE_NONE));
        assertEquals(Shape.HAND, Hit.MENU.pointer(DesktopSession.EDGE_NONE));
        assertEquals(Shape.GRAB, Hit.MOVE.pointer(DesktopSession.EDGE_NONE));
        assertEquals(Shape.HORIZONTAL, Hit.RESIZE.pointer(DesktopSession.EDGE_LEFT));
    }

    @Test public void pointerMatchesAllFourEdgesAndAllFourCorners() {
        int left = DesktopSession.EDGE_LEFT, right = DesktopSession.EDGE_RIGHT;
        int top = DesktopSession.EDGE_TOP, bottom = DesktopSession.EDGE_BOTTOM;
        assertEquals(Shape.HORIZONTAL, DesktopModeController.resizePointer(left));
        assertEquals(Shape.HORIZONTAL, DesktopModeController.resizePointer(right));
        assertEquals(Shape.VERTICAL, DesktopModeController.resizePointer(top));
        assertEquals(Shape.VERTICAL, DesktopModeController.resizePointer(bottom));
        assertEquals(Shape.DIAGONAL_UP, DesktopModeController.resizePointer(top | right));
        assertEquals(Shape.DIAGONAL_UP, DesktopModeController.resizePointer(bottom | left));
        assertEquals(Shape.DIAGONAL_DOWN, DesktopModeController.resizePointer(top | left));
        assertEquals(Shape.DIAGONAL_DOWN, DesktopModeController.resizePointer(bottom | right));
        assertEquals(Shape.ARROW, DesktopModeController.resizePointer(DesktopSession.EDGE_NONE));
    }

    @Test public void resizeMaskCoversAllEightEdgesWhileProtectingTitleButtonsAndMaximizedState() {
        float left = 100, contentTop = 136, width = 500, height = 400, titleH = 36, btnW = 40, dp = 1f;
        // 4 corners
        assertEquals(DesktopSession.EDGE_LEFT | DesktopSession.EDGE_TOP,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 104, 102));
        assertEquals(DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_TOP,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 597, 102));
        assertEquals(DesktopSession.EDGE_LEFT | DesktopSession.EDGE_BOTTOM,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 108, 528));
        assertEquals(DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_BOTTOM,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 588, 520));
        // 4 straight edges
        assertEquals(DesktopSession.EDGE_TOP,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 300, 102));
        assertEquals(DesktopSession.EDGE_BOTTOM,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 300, 533));
        assertEquals(DesktopSession.EDGE_LEFT,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 103, 300));
        assertEquals(DesktopSession.EDGE_RIGHT,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 596, 300));
        // Title bar drag area & window control buttons (Min/Max/Close) are NOT stolen by top rim
        assertEquals(DesktopSession.EDGE_NONE,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 300, 120));
        assertEquals(DesktopSession.EDGE_NONE,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 580, 118));
        assertEquals(DesktopSession.EDGE_NONE,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 540, 103));
        // Inner content & maximized state never trigger resize
        assertEquals(DesktopSession.EDGE_NONE,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, false, 300, 300));
        assertEquals(DesktopSession.EDGE_NONE,
                DesktopModeController.resizeMaskFor(left, contentTop, width, height, titleH, btnW, dp, true, 596, 530));
    }

    @Test public void syntheticCancelFromTopEdgePullDoesNotResetClaimedTitleBar() {
        DesktopSession desk = new DesktopSession();
        desk.viewport(1280, 844, 1);
        DesktopSession.Window win = desk.add("a");
        desk.toggleMax(win);
        // Simulate letterboxed top margin (insetY > 0) so initial DOWN hits Frame MARGIN.
        win.fitCanvas(2560, 1000);
        assertTrue(win.insetY > 0f);
        assertTrue(win.inMargin(400f, 10f));

        DesktopModeController controller = new DesktopModeController(null, desk, new TestHost());
        DesktopMaxTitleBar bar = controller.maxTitleBarForTest();
        bar.syncTarget(win.id);
        bar.onTouchDown(400f, 10f, false, 1280f, 844f, desk.titleHeight(), 1f, 8f, 1000L);
        assertEquals(DesktopMaxTitleBar.TouchDecision.CLAIM_NOW, bar.onTouchMove(400f, 32f));
        assertTrue(bar.isTouchClaimed());
        float claimedProgress = bar.progressFor(win.id);
        assertTrue(claimedProgress > 0.5f);

        controller.cancelWindowGesture();
        assertTrue(bar.isTouchClaimed());
        assertEquals(claimedProgress, bar.progressFor(win.id), 0.0001f);

        // Full controller.cancel() (pause/rotation) still clears the overlay state.
        controller.cancel();
        assertFalse(bar.isTouchClaimed());
        assertEquals(0f, bar.progressFor(win.id), 0f);
    }
}
