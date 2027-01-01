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
        assertEquals(130, DesktopModeController.handleCenter(100, 600, 40, 1280, 1), 0);
        assertEquals(30, DesktopModeController.handleCenter(0, 238, 40, 1280, 1), 0);
        assertEquals(24, DesktopModeController.handleCenter(-432, 600, 40, 1280, 1), 0);
        assertEquals(1254, DesktopModeController.handleCenter(1224, 600, 40, 1280, 1), 0);
    }

    @Test public void externalDpiBadgeAndSliderMappingCoverDefaultPresetAndCustomValues() {
        for (var preset : cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.values()) {
            var control = new WindowDpiSection.DpiControl(181, 0, preset, ignored -> {}, ignored -> {});
            assertEquals(switch (preset) {
                case AUTO -> "默认";
                case DESKTOP -> "较小";
                case LARGE -> "较大";
                default -> preset.label;
            }, WindowDpiSection.summary(control));
        }
        assertEquals(54, WindowDpiSection.dpiMaxProgress());
        assertEquals(0, WindowDpiSection.dpiProgress(100));
        assertEquals(8, WindowDpiSection.dpiProgress(181));
        assertEquals(54, WindowDpiSection.dpiProgress(640));
        assertEquals(100, WindowDpiSection.dpiFromProgress(0));
        assertEquals(240, WindowDpiSection.dpiFromProgress(14));
        assertEquals(640, WindowDpiSection.dpiFromProgress(54));
        assertEquals(100, WindowDpiSection.dpiFromProgress(-5));
        assertEquals(640, WindowDpiSection.dpiFromProgress(99));
    }

    @Test public void fixedExternalDpiSurvivesBudgetFallbackRecoveryAndResizeStabilization() {
        // Fill budget so a 4K window falls back to 1920x1080 in CanvasBudget.fitExternal.
        CanvasBudget budget = new CanvasBudget(4_000_000L);
        assertTrue(budget.reserve(1, 3_500_000L, 1_500_000L));
        assertFalse(budget.reserve(2, 8_294_400L, 2_073_600L));

        CanvasSize planned4k = CanvasSize.nativeDisplay(3840, 2160, 384);
        CanvasSize afterBudget = budget.fitExternal(2, planned4k);
        assertEquals(1920, afterBudget.width);
        assertEquals(1080, afterBudget.height);

        // Fixed custom DPI applies after pixel budget so effective logical dp stays at 320 DPI
        // (scaling pixels down within validLiveBounds so Display-0-density apps also scale).
        cn.paperfly.workbench.external.ExternalDisplayPolicy.ScaledCanvas fixedScaled =
                cn.paperfly.workbench.external.ExternalDisplayPolicy.applyAppDpiCanvas(
                        afterBudget.width, afterBudget.height, afterBudget.density, 320,
                        cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.AUTO,
                        true, 1920, budget.availablePixels(2));
        assertTrue(CanvasSize.validLiveBounds(fixedScaled.width(), fixedScaled.height()));
        CanvasSize fixedCanvas = CanvasSize.nativeDisplay(fixedScaled.width(), fixedScaled.height(), fixedScaled.density());
        assertEquals(afterBudget.width * 160f / 320f, fixedCanvas.width * 160f / fixedCanvas.density, 2f);

        // Percentage preset still scales proportionally relative to the budget-adjusted base density.
        cn.paperfly.workbench.external.ExternalDisplayPolicy.ScaledCanvas largePreset =
                cn.paperfly.workbench.external.ExternalDisplayPolicy.applyAppDpiCanvas(
                        afterBudget.width, afterBudget.height, afterBudget.density, 0,
                        cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.LARGE,
                        true, 1920, budget.availablePixels(2));
        assertTrue(CanvasSize.validLiveBounds(largePreset.width(), largePreset.height()));
        assertEquals(afterBudget.width * 160f / 240f, largePreset.width() * 160f / largePreset.density(), 2f);

        // Density stabilization must honor the planned density when an external override is active.
        CanvasSize stabilized = ViewportPlanner.stabilizeDensity(fixedCanvas, 160, true, true, 3840, 2160, 384, false);
        assertEquals(fixedCanvas.density, stabilized.density);

        // After budget recovery (window 1 released, window 2 resized), effective DPI remains 320.
        budget.release(1);
        CanvasSize recovered = CanvasSize.nativeDisplay(2560, 1440, 280);
        cn.paperfly.workbench.external.ExternalDisplayPolicy.ScaledCanvas recoveredScaled =
                cn.paperfly.workbench.external.ExternalDisplayPolicy.applyAppDpiCanvas(
                        recovered.width, recovered.height, recovered.density, 320,
                        cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.AUTO,
                        true, 2560, budget.availablePixels(2));
        assertEquals(recovered.width * 160f / 320f, recoveredScaled.width() * 160f / recoveredScaled.density(), 2f);
    }

    @Test public void fallbackWindowDpiScalingRespectsRemainingSessionBudgetAcrossRepeatedChanges() {
        // Session has 40M total: window 1 holds 38.8M, fallback window 2 holds 1.0M (0.2M free).
        CanvasBudget budget = new CanvasBudget(40_000_000L);
        assertTrue(budget.reserve(1, 38_800_000L, 1_500_000L));
        assertFalse(budget.reserve(2, 4_000_000L, 1_000_000L));
        assertEquals(1_200_000L, budget.availablePixels(2));

        // Lowering DPI on fallback window 2 must not push total session usage above 40M.
        cn.paperfly.workbench.external.ExternalDisplayPolicy.ScaledCanvas step1 =
                cn.paperfly.workbench.external.ExternalDisplayPolicy.applyAppDpiCanvas(
                        1000, 1000, 280, 140, cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.AUTO,
                        true, 1920, budget.availablePixels(2));
        long pixels1 = (long) step1.width() * step1.height();
        assertTrue(pixels1 <= 1_200_000L);
        budget.updatePixels(2, pixels1);
        assertEquals(1_200_000L, budget.availablePixels(2));

        // Repeated adjustment (140 -> 180 -> default) stays within budget and releases pixels cleanly.
        cn.paperfly.workbench.external.ExternalDisplayPolicy.ScaledCanvas step2 =
                cn.paperfly.workbench.external.ExternalDisplayPolicy.applyAppDpiCanvas(
                        1000, 1000, 280, 180, cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.AUTO,
                        true, 1920, budget.availablePixels(2));
        assertTrue((long) step2.width() * step2.height() <= 1_200_000L);
        budget.updatePixels(2, (long) step2.width() * step2.height());

        cn.paperfly.workbench.external.ExternalDisplayPolicy.ScaledCanvas restored =
                cn.paperfly.workbench.external.ExternalDisplayPolicy.applyAppDpiCanvas(
                        1000, 1000, 280, 0, cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.AUTO,
                        true, 1920, budget.availablePixels(2));
        assertEquals(1000, restored.width());
        assertEquals(1000, restored.height());
        assertEquals(280, restored.density());
        budget.updatePixels(2, 1_000_000L);
        assertEquals(1_200_000L, budget.availablePixels(2));
    }

    @Test public void replacementKeepsGeometryAndCoveredWindowsResumeWhenRevealed() {
        DesktopSession desk = new DesktopSession();
        desk.viewport(1280, 844, 1);
        DesktopSession.Window a = desk.add("a"), b = desk.add("b");
        desk.toggleMax(b);
        assertFalse(desk.needsLiveFrame("a"));
        assertTrue(desk.needsLiveFrame("b"));
        desk.togglePin(a);
        assertTrue(desk.needsLiveFrame("a"));
        desk.togglePin(a);
        desk.minimize(b);
        assertTrue(desk.needsLiveFrame("a"));
        assertFalse(desk.needsLiveFrame("b"));
        float x = a.left, width = a.width;
        desk.replaceWindow("a", "c");
        assertSame(a, desk.get("c"));
        assertEquals(x, a.left, 0f);
        assertEquals(width, a.width, 0f);
        assertFalse(desk.visible("a"));
    }

    @Test public void repeatedDpiStepsUpdateSummaryAndAllowReturningToInitialValue() {
        java.util.List<Integer> applied = new java.util.ArrayList<>();
        var control = new WindowDpiSection.DpiControl(320, 320, null, preset -> applied.add(0), applied::add);
        control.commitCustom(330);
        control.commitCustom(330);
        assertEquals("330", WindowDpiSection.summary(control));
        control.commitCustom(320);
        control.commitPreset(cn.paperfly.workbench.external.ExternalDisplayPolicy.AppScalePreset.AUTO);
        assertEquals("默认", WindowDpiSection.summary(control));
        assertEquals(java.util.List.of(330, 320, 0), applied);
    }
}
