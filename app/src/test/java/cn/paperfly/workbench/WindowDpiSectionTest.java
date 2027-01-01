package cn.paperfly.workbench;

import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.AppDpiOverride;
import org.junit.Test;
import static org.junit.Assert.*;

public final class WindowDpiSectionTest {
    @Test public void mapsLocalAndExternalPresetsBidirectionally() {
        assertEquals(ExternalDisplayPolicy.AppScalePreset.AUTO,
                WindowDpiSection.toScalePreset(AppDpiOverride.Preset.AUTO));
        assertEquals(ExternalDisplayPolicy.AppScalePreset.DESKTOP,
                WindowDpiSection.toScalePreset(AppDpiOverride.Preset.SMALLER));
        assertEquals(ExternalDisplayPolicy.AppScalePreset.LARGE,
                WindowDpiSection.toScalePreset(AppDpiOverride.Preset.LARGER));
        assertEquals(ExternalDisplayPolicy.AppScalePreset.AUTO,
                WindowDpiSection.toScalePreset(null));

        assertEquals(AppDpiOverride.Preset.AUTO,
                WindowDpiSection.toLocalPreset(ExternalDisplayPolicy.AppScalePreset.AUTO));
        assertEquals(AppDpiOverride.Preset.SMALLER,
                WindowDpiSection.toLocalPreset(ExternalDisplayPolicy.AppScalePreset.DESKTOP));
        assertEquals(AppDpiOverride.Preset.LARGER,
                WindowDpiSection.toLocalPreset(ExternalDisplayPolicy.AppScalePreset.LARGE));
        assertEquals(AppDpiOverride.Preset.AUTO,
                WindowDpiSection.toLocalPreset(ExternalDisplayPolicy.AppScalePreset.PHONE));
        assertEquals(AppDpiOverride.Preset.AUTO,
                WindowDpiSection.toLocalPreset(null));
    }

    @Test public void portraitCompatibilityCanvasScaledByDpiFillsPaneHeightWithoutShrinkingBox() {
        StageLayout.Bounds pane = new StageLayout.Bounds(0, 0, 1600, 1280);
        // Native 9:16 portrait canvas inside a landscape pane is 720x1280 @ 320 DPI.
        ExternalDisplayPolicy.ScaledCanvas larger = ExternalDisplayPolicy.applyAppDpiCanvas(
                720, 1280, 320, 0, ExternalDisplayPolicy.AppScalePreset.LARGE, true, 3200, 40_000_000L);
        assertTrue(larger.width() < 720 && larger.height() < 1280);

        // Passing nativePixels=false when canvasDpiPixelScaled=true prevents fitPortraitCanvas
        // from centering the reduced buffer at 1:1 with top/bottom borders.
        StageLayout.Bounds presentedLarger = StageLayout.fitPortraitCanvas(
                pane, larger.width(), larger.height(), false);
        assertEquals(1280f, presentedLarger.height(), 1f);
        assertEquals(720f, presentedLarger.width(), 2f);

        // Lowering DPI supersamples pixels up; fitPortraitCanvas still fits cleanly to the pane height.
        ExternalDisplayPolicy.ScaledCanvas smaller = ExternalDisplayPolicy.applyAppDpiCanvas(
                720, 1280, 320, 240, ExternalDisplayPolicy.AppScalePreset.AUTO, true, 3200, 40_000_000L);
        assertTrue(smaller.width() > 720 && smaller.height() > 1280);
        StageLayout.Bounds presentedSmaller = StageLayout.fitPortraitCanvas(
                pane, smaller.width(), smaller.height(), false);
        assertEquals(1280f, presentedSmaller.height(), 1f);
        assertEquals(720f, presentedSmaller.width(), 2f);
    }

    @Test public void localSmallWindowDpiScalingRespectsLocalEdgeAndSessionPixelBudget() {
        CanvasBudget budget = new CanvasBudget(40_000_000L);
        assertTrue(budget.reserve(1, 540L * 960L, 540L * 960L));

        // Phone small window 540x960 @ 420 DPI lowered to 280 DPI supersamples 1.5x to ~810x1440
        // so both standard apps and Display-0-density apps (like WeChat) render more compactly.
        ExternalDisplayPolicy.ScaledCanvas compact = ExternalDisplayPolicy.applyAppDpiCanvas(
                540, 960, 420, 280, ExternalDisplayPolicy.AppScalePreset.AUTO,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertTrue(compact.width() > 540 && compact.height() > 960);
        assertTrue(Math.max(compact.width(), compact.height()) <= CanvasSize.DEFAULT_MAX_EDGE);
        assertEquals(540 * 160f / 280f, compact.width() * 160f / compact.density(), 2f);

        // Restoring default returns exact 1:1 original pixels and density.
        ExternalDisplayPolicy.ScaledCanvas restored = ExternalDisplayPolicy.applyAppDpiCanvas(
                540, 960, 420, 0, ExternalDisplayPolicy.AppScalePreset.AUTO,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertEquals(540, restored.width());
        assertEquals(960, restored.height());
        assertEquals(420, restored.density());
    }

    @Test public void compactPhoneSplitUsesDefaultSupersampledCanvasAsMonotonicDpiBaseline() {
        // Reproduce the narrow phone split from ViewportPlannerTest (612x1270 @ 272 -> 1170x2428 @ 520).
        AppCapabilitySignals signals = AppCapabilitySignals.unknown("com.tencent.mm", ".ui.LauncherUI");
        ViewportPlanner.Plan plan = ViewportPlanner.plan(
                612, 1270, 612, 1270, 1260, 2800, 520, true, false,
                "Xiaomi", "houji", 35, signals, AppDisplayProfile.DEFAULT, null, CanvasSize.DEFAULT_MAX_EDGE, true);
        CanvasSize defaultCanvas = ViewportPlanner.compactPhonePane(
                plan, AppDisplayProfile.DEFAULT, true, true,
                612, 1270, 1260, 2800, 520, 520, false);
        assertEquals(1170, defaultCanvas.width);
        assertEquals(2428, defaultCanvas.height);
        assertEquals(520, defaultCanvas.density);
        float defaultLogicalWidth = defaultCanvas.width * 160f / defaultCanvas.density;

        CanvasBudget budget = new CanvasBudget(40_000_000L);
        assertTrue(budget.reserve(1, (long) defaultCanvas.width * defaultCanvas.height, 1920L * 1080L));

        // Smaller preset must strictly increase buffer pixels (so WeChat shrinks) AND increase logical width.
        ExternalDisplayPolicy.ScaledCanvas smaller = ExternalDisplayPolicy.applyAppDpiCanvas(
                defaultCanvas.width, defaultCanvas.height, defaultCanvas.density,
                0, ExternalDisplayPolicy.AppScalePreset.DESKTOP,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertTrue("Smaller preset must widen buffer pixels for Display-0-density apps",
                smaller.width() > defaultCanvas.width && smaller.height() > defaultCanvas.height);
        assertTrue(Math.max(smaller.width(), smaller.height()) <= CanvasSize.DEFAULT_MAX_EDGE);
        assertTrue(smaller.width() * 160f / smaller.density() > defaultLogicalWidth + 40f);

        // Larger preset must strictly decrease buffer pixels AND decrease logical width.
        ExternalDisplayPolicy.ScaledCanvas larger = ExternalDisplayPolicy.applyAppDpiCanvas(
                defaultCanvas.width, defaultCanvas.height, defaultCanvas.density,
                0, ExternalDisplayPolicy.AppScalePreset.LARGE,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertTrue("Larger preset must narrow buffer pixels for Display-0-density apps",
                larger.width() < defaultCanvas.width && larger.height() < defaultCanvas.height);
        assertTrue(larger.width() * 160f / larger.density() < defaultLogicalWidth - 40f);

        // Custom DPI equal to the displayed default (520) produces zero jump.
        ExternalDisplayPolicy.ScaledCanvas sameCustom = ExternalDisplayPolicy.applyAppDpiCanvas(
                defaultCanvas.width, defaultCanvas.height, defaultCanvas.density,
                520, ExternalDisplayPolicy.AppScalePreset.AUTO,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertEquals(defaultCanvas.width, sameCustom.width());
        assertEquals(defaultCanvas.height, sameCustom.height());
        assertEquals(defaultCanvas.density, sameCustom.density());

        // Custom DPI lower/higher than 520 moves monotonically in the expected direction.
        ExternalDisplayPolicy.ScaledCanvas customSmaller = ExternalDisplayPolicy.applyAppDpiCanvas(
                defaultCanvas.width, defaultCanvas.height, defaultCanvas.density,
                440, ExternalDisplayPolicy.AppScalePreset.AUTO,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertTrue(customSmaller.width() > defaultCanvas.width);
        assertTrue(customSmaller.width() * 160f / customSmaller.density() > defaultLogicalWidth + 40f);

        ExternalDisplayPolicy.ScaledCanvas customLarger = ExternalDisplayPolicy.applyAppDpiCanvas(
                defaultCanvas.width, defaultCanvas.height, defaultCanvas.density,
                600, ExternalDisplayPolicy.AppScalePreset.AUTO,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertTrue(customLarger.width() < defaultCanvas.width);
        assertTrue(customLarger.width() * 160f / customLarger.density() < defaultLogicalWidth - 30f);

        // Restoring default returns the exact compactPhonePane canvas.
        ExternalDisplayPolicy.ScaledCanvas restored = ExternalDisplayPolicy.applyAppDpiCanvas(
                defaultCanvas.width, defaultCanvas.height, defaultCanvas.density,
                0, ExternalDisplayPolicy.AppScalePreset.AUTO,
                true, CanvasSize.DEFAULT_MAX_EDGE, budget.availablePixels(1));
        assertEquals(defaultCanvas.width, restored.width());
        assertEquals(defaultCanvas.height, restored.height());
        assertEquals(defaultCanvas.density, restored.density());
    }

    @Test public void nonDefaultContentScaleProfilesKeepStableBaselineWithoutJumpOnNarrowPhoneSplit() {
        AppCapabilitySignals signals = AppCapabilitySignals.unknown("com.tencent.mm", ".ui.LauncherUI");
        for (AppDisplayProfile.Scale existingScale : new AppDisplayProfile.Scale[]{
                AppDisplayProfile.Scale.COMPACT, AppDisplayProfile.Scale.LARGE}) {
            AppDisplayProfile profile = AppDisplayProfile.DEFAULT.withScale(existingScale);
            ViewportPlanner.Plan plan = ViewportPlanner.plan(
                    612, 1270, 612, 1270, 1260, 2800, 520, true, false,
                    "Xiaomi", "houji", 35, signals, profile, null, CanvasSize.DEFAULT_MAX_EDGE, true);
            CanvasSize baseline = ViewportPlanner.compactPhonePane(
                    plan, profile, true, true,
                    612, 1270, 1260, 2800, 520, 520, false);
            // Non-default displayProfile does not activate compactPhonePane; keeping the exact profile
            // ensures entering custom DPI with the displayed density produces zero jump.
            assertSame(plan.canvas(), baseline);
            float baseLogicalWidth = baseline.width * 160f / baseline.density;

            ExternalDisplayPolicy.ScaledCanvas same = ExternalDisplayPolicy.applyAppDpiCanvas(
                    baseline.width, baseline.height, baseline.density,
                    baseline.density, ExternalDisplayPolicy.AppScalePreset.AUTO,
                    true, CanvasSize.DEFAULT_MAX_EDGE, 40_000_000L);
            assertEquals(baseline.width, same.width());
            assertEquals(baseline.height, same.height());
            assertEquals(baseline.density, same.density());

            ExternalDisplayPolicy.ScaledCanvas smaller = ExternalDisplayPolicy.applyAppDpiCanvas(
                    baseline.width, baseline.height, baseline.density,
                    0, ExternalDisplayPolicy.AppScalePreset.DESKTOP,
                    true, CanvasSize.DEFAULT_MAX_EDGE, 40_000_000L);
            assertTrue(smaller.width() > baseline.width);
            assertTrue(smaller.width() * 160f / smaller.density() > baseLogicalWidth + 40f);

            ExternalDisplayPolicy.ScaledCanvas larger = ExternalDisplayPolicy.applyAppDpiCanvas(
                    baseline.width, baseline.height, baseline.density,
                    0, ExternalDisplayPolicy.AppScalePreset.LARGE,
                    true, CanvasSize.DEFAULT_MAX_EDGE, 40_000_000L);
            assertTrue(larger.width() < baseline.width);
            assertTrue(larger.width() * 160f / larger.density() < baseLogicalWidth - 40f);
        }
    }
}
