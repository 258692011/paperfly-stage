package cn.paperfly.workbench.external;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayScale;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.PointerSensitivity;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ExternalDisplayPolicyTest {
    @Test public void touchpadSensitivityMapsStoredValuesWithTiesAtStandard() {
        assertEquals(PointerSensitivity.FINE, PointerSensitivity.fromTouchpad(.5f));
        assertEquals(PointerSensitivity.FINE, PointerSensitivity.fromTouchpad(.85f));
        assertEquals(PointerSensitivity.FINE, PointerSensitivity.fromTouchpad(.99f));
        assertEquals(PointerSensitivity.STANDARD, PointerSensitivity.fromTouchpad(1f));
        assertEquals(PointerSensitivity.STANDARD, PointerSensitivity.fromTouchpad(1.15f));
        assertEquals(PointerSensitivity.STANDARD, PointerSensitivity.fromTouchpad(1.35f));
        assertEquals(PointerSensitivity.FAST, PointerSensitivity.fromTouchpad(1.36f));
        assertEquals(PointerSensitivity.FAST, PointerSensitivity.fromTouchpad(1.55f));
        assertEquals(PointerSensitivity.FAST, PointerSensitivity.fromTouchpad(2f));
        assertEquals(PointerSensitivity.STANDARD, PointerSensitivity.fromTouchpad(Float.NaN));
    }

    @Test public void screenshotUsesCorrectedAspectAndIsIndependentOfAppResolutionCap() {
        ExternalDisplayPolicy.ViewportSpec viewport = ExternalDisplayPolicy.computeViewport(
                3408, 2272, 3840, 2160, ExternalDisplayPolicy.AspectMode.AUTO);
        assertEquals(new ExternalDisplayPolicy.ScreenshotSize(3840, 2160),
                ExternalDisplayPolicy.screenshotSize(viewport.stageWidth, viewport.stageHeight));
        assertEquals(new ExternalDisplayPolicy.ScreenshotSize(1080, 1920),
                ExternalDisplayPolicy.screenshotSize(1080, 1920));
    }

    @Test public void oversizedScreenshotsScaleOnceWithoutOverflow() {
        assertEquals(new ExternalDisplayPolicy.ScreenshotSize(3840, 2160),
                ExternalDisplayPolicy.screenshotSize(7680, 4320));
        assertEquals(new ExternalDisplayPolicy.ScreenshotSize(2160, 3840),
                ExternalDisplayPolicy.screenshotSize(4320, 7680));
        assertEquals(new ExternalDisplayPolicy.ScreenshotSize(8192, 1),
                ExternalDisplayPolicy.screenshotSize(Integer.MAX_VALUE, 240));
        ExternalDisplayPolicy.ScreenshotSize square =
                ExternalDisplayPolicy.screenshotSize(Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(2880, square.width());
        assertEquals(square.width(), square.height());
        assertThrows(IllegalArgumentException.class, () -> ExternalDisplayPolicy.screenshotSize(0, 1080));
    }

    @Test public void rejectsDefaultPrivateAndOwnedVirtualDisplays() {
        Set<Integer> owned = new HashSet<>(Collections.singletonList(42));
        int flags = ExternalDisplayPolicy.FLAG_PRESENTATION;
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(0, "Built-in", flags, 2560, 1600, true, owned));
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(7, "OpenWorkbench com.tencent.mm", flags, 1920, 1080, true, Collections.emptySet()));
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(42, "HDMI Monitor", flags, 1920, 1080, true, owned));
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(9, "Private Screen", flags | ExternalDisplayPolicy.FLAG_PRIVATE, 1920, 1080, true, owned));
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(10, "Non-Presentation", 0, 1920, 1080, true, owned));
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(11, "Off Screen", flags, 1920, 1080, false, owned));
        assertFalse(ExternalDisplayPolicy.isCandidateDisplay(12, "Tiny", flags, 200, 200, true, owned));
        assertTrue(ExternalDisplayPolicy.isCandidateDisplay(15, "HDMI Monitor", flags, 1920, 1080, true, owned));
        assertTrue(ExternalDisplayPolicy.isCandidateDisplay(16, "Overlay #1", flags, 1920, 1080, true, owned));
    }

    @Test public void choosesPreferredOrLargestCandidate() {
        ExternalDisplayPolicy.DisplayInfo fhd = new ExternalDisplayPolicy.DisplayInfo(5, "HDMI-1", 1920, 1080, 160, 60f);
        ExternalDisplayPolicy.DisplayInfo qhd = new ExternalDisplayPolicy.DisplayInfo(8, "DP-1", 2560, 1440, 160, 120f);
        assertEquals(qhd, ExternalDisplayPolicy.choosePreferredDisplay(Arrays.asList(fhd, qhd), -1));
        assertEquals(fhd, ExternalDisplayPolicy.choosePreferredDisplay(Arrays.asList(fhd, qhd), 5));
        assertNull(ExternalDisplayPolicy.choosePreferredDisplay(Collections.emptyList(), -1));
    }

    @Test public void fullHdUsesCalibratedDensityInBothOrientations() {
        assertEquals(181, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, null));
        assertEquals(181, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 240, DisplayScale.fromKey("standard")));
        assertEquals(181, ExternalDisplayPolicy.effectiveDensityDpi(1080, 1920, 320, DisplayScale.STANDARD));
        assertEquals(160, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 240, DisplayScale.fromKey("compact")));
        assertEquals(160, ExternalDisplayPolicy.effectiveDensityDpi(1080, 1920, 160, DisplayScale.COMPACT));
        assertEquals(266, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, DisplayScale.COMFORTABLE));
        assertEquals(320, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, DisplayScale.LARGE));
    }

    @Test public void scaleLabelsFollowCorrectedViewportAndUseTheSameDpiAsTheStage() {
        ExternalDisplayPolicy.ViewportSpec corrected = ExternalDisplayPolicy.computeViewport(
                1440, 1080, 1920, 1080, ExternalDisplayPolicy.AspectMode.AUTO);
        assertTrue(ExternalDisplayPolicy.isFullHdViewport(corrected.stageWidth, corrected.stageHeight));
        for (DisplayScale scale : DisplayScale.values()) {
            int dpi = ExternalDisplayPolicy.effectiveDensityDpi(corrected.stageWidth, corrected.stageHeight, 160, scale);
            assertEquals(scale.label + " " + dpi, scale.optionLabel(true));
        }
        ExternalDisplayPolicy.ViewportSpec wide = ExternalDisplayPolicy.computeViewport(
                1920, 1080, 1920, 1080, ExternalDisplayPolicy.AspectMode.RATIO_21_9);
        assertFalse(ExternalDisplayPolicy.isFullHdViewport(wide.stageWidth, wide.stageHeight));
        assertEquals(280, ExternalDisplayPolicy.effectiveDensityDpi(wide.stageWidth, wide.stageHeight, 160, null));
        assertEquals("小 85%", DisplayScale.COMPACT.optionLabel(false));
        assertEquals("标准 100%", DisplayScale.STANDARD.optionLabel(false));
    }

    @Test public void effectiveDensityScalesComfortablyAcrossMonitorResolutions() {
        assertEquals(213, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1200, 160, DisplayScale.STANDARD));
        assertEquals(181, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1200, 160, DisplayScale.COMPACT));
        assertEquals(213, ExternalDisplayPolicy.effectiveDensityDpi(1600, 900, 160, DisplayScale.STANDARD));
        assertEquals(160, ExternalDisplayPolicy.effectiveDensityDpi(1280, 720, 160, DisplayScale.STANDARD));
        assertEquals(280, ExternalDisplayPolicy.effectiveDensityDpi(2560, 1440, 160, ExternalDisplayPolicy.DisplayScale.STANDARD));
        assertEquals(280, ExternalDisplayPolicy.effectiveDensityDpi(3440, 1440, 160, ExternalDisplayPolicy.DisplayScale.STANDARD));
        assertEquals(384, ExternalDisplayPolicy.effectiveDensityDpi(3840, 2160, 320, ExternalDisplayPolicy.DisplayScale.STANDARD));
    }

    @Test public void customGlobalDpiOverridesPresetAndClampsBounds() {
        assertEquals(0, ExternalDisplayPolicy.clampCustomDpi(0));
        assertEquals(0, ExternalDisplayPolicy.clampCustomDpi(-50));
        assertEquals(ExternalDisplayPolicy.MIN_CUSTOM_DPI, ExternalDisplayPolicy.clampCustomDpi(80));
        assertEquals(ExternalDisplayPolicy.MAX_CUSTOM_DPI, ExternalDisplayPolicy.clampCustomDpi(640));
        assertEquals(140, ExternalDisplayPolicy.clampCustomDpi(140));

        assertEquals(181, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, DisplayScale.STANDARD, 0));
        assertEquals(160, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, DisplayScale.COMPACT, -1));
        assertEquals(140, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, DisplayScale.STANDARD, 140));
        assertEquals(120, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, DisplayScale.LARGE, 90));
        assertEquals(160, ExternalDisplayPolicy.effectiveDensityDpi(2560, 1440, 160, DisplayScale.STANDARD, 160));
        assertEquals(240, ExternalDisplayPolicy.effectiveDensityDpi(3840, 2160, 320, DisplayScale.STANDARD, 240));
        assertEquals(480, ExternalDisplayPolicy.effectiveDensityDpi(3840, 2160, 320, DisplayScale.COMPACT, 520));
    }

    @Test public void quickDpiOptionsOfferSmallerDesktopStepsAndIncludeDefault() {
        int[][] viewports = new int[][] {
                { 1280, 720 }, { 1920, 1080 }, { 1080, 1920 }, { 1920, 1200 },
                { 2560, 1440 }, { 3440, 1440 }, { 3840, 2160 }
        };
        for (int[] vp : viewports) {
            int[] opts = ExternalDisplayPolicy.quickDpiOptions(vp[0], vp[1]);
            int def = ExternalDisplayPolicy.defaultDensityDpi(vp[0], vp[1]);
            assertEquals(5, opts.length);
            boolean hasDefault = false;
            int smallerCount = 0;
            for (int i = 0; i < opts.length; i++) {
                assertTrue(opts[i] >= ExternalDisplayPolicy.MIN_CUSTOM_DPI);
                assertTrue(opts[i] <= ExternalDisplayPolicy.MAX_CUSTOM_DPI);
                if (i > 0) assertTrue(opts[i] > opts[i - 1]);
                if (opts[i] == def) hasDefault = true;
                if (opts[i] < def) smallerCount++;
            }
            assertTrue("Missing default DPI " + def + " for " + vp[0] + "x" + vp[1], hasDefault);
            assertTrue("Expected at least two smaller DPI steps for " + vp[0] + "x" + vp[1], smallerCount >= 2);
        }
    }

    @Test public void stepAndSliderConversionMoveCleanlyAcrossRange() {
        assertEquals(171, ExternalDisplayPolicy.stepCustomDpi(181, -10));
        assertEquals(191, ExternalDisplayPolicy.stepCustomDpi(181, 10));
        assertEquals(181, ExternalDisplayPolicy.stepCustomDpi(ExternalDisplayPolicy.stepCustomDpi(181, 10), -10));
        assertEquals(203, ExternalDisplayPolicy.stepCustomDpi(213, -10));
        assertEquals(256, ExternalDisplayPolicy.stepCustomDpi(266, -10));
        assertEquals(374, ExternalDisplayPolicy.stepCustomDpi(384, -10));
        assertEquals(170, ExternalDisplayPolicy.stepCustomDpi(180, -10));
        assertEquals(190, ExternalDisplayPolicy.stepCustomDpi(180, 10));
        assertEquals(120, ExternalDisplayPolicy.stepCustomDpi(120, -10));
        assertEquals(120, ExternalDisplayPolicy.stepCustomDpi(121, -10));
        assertEquals(480, ExternalDisplayPolicy.stepCustomDpi(480, 10));
        assertEquals(480, ExternalDisplayPolicy.stepCustomDpi(479, 10));

        assertEquals(0, ExternalDisplayPolicy.customDpiToProgress(120));
        assertEquals(ExternalDisplayPolicy.customDpiSliderMax(), ExternalDisplayPolicy.customDpiToProgress(480));
        assertEquals(120, ExternalDisplayPolicy.customDpiFromProgress(0));
        assertEquals(120, ExternalDisplayPolicy.customDpiFromProgress(-5));
        assertEquals(480, ExternalDisplayPolicy.customDpiFromProgress(ExternalDisplayPolicy.customDpiSliderMax()));
        assertEquals(480, ExternalDisplayPolicy.customDpiFromProgress(999));
        assertEquals(180, ExternalDisplayPolicy.customDpiFromProgress(ExternalDisplayPolicy.customDpiToProgress(181)));
        assertEquals(240, ExternalDisplayPolicy.customDpiFromProgress(ExternalDisplayPolicy.customDpiToProgress(240)));
    }

    @Test public void fourKCanvasCapLimitsUltraHighResWhileKeepingTwoKNative() {
        assertEquals(1920, ExternalDisplayPolicy.canvasMaxEdge(1920, 1080, true));
        assertEquals(2560, ExternalDisplayPolicy.canvasMaxEdge(2560, 1440, true));
        assertEquals(2560, ExternalDisplayPolicy.canvasMaxEdge(3840, 2160, true));
        assertEquals(3840, ExternalDisplayPolicy.canvasMaxEdge(3840, 2160, false));
        assertTrue(ExternalDisplayPolicy.isFourKOrHigher(3840, 2160));
        assertFalse(ExternalDisplayPolicy.isFourKOrHigher(2560, 1440));
    }

    @Test public void aspectLabelsCoverCommonMonitorRatios() {
        assertEquals("16:9", ExternalDisplayPolicy.aspectLabel(1920, 1080));
        assertEquals("16:9", ExternalDisplayPolicy.aspectLabel(2560, 1440));
        assertEquals("16:10", ExternalDisplayPolicy.aspectLabel(2560, 1600));
        assertEquals("21:9", ExternalDisplayPolicy.aspectLabel(3440, 1440));
        assertEquals("9:16", ExternalDisplayPolicy.aspectLabel(1080, 1920));
    }

    @Test public void selectsNativeSquarePixelModeWhenOemNegotiatesAnisotropicMirrorTiming() {
        // Reproduces OPPO Pad Mini + MI DISPLAY: active mode 216 is 3408x2272 (3:2) with
        // anisotropy correction to 3943x2272, while mode 220 is native 2560x1440 @ 120Hz (16:9).
        java.util.List<ExternalDisplayPolicy.DisplayModeInfo> modes = Arrays.asList(
                new ExternalDisplayPolicy.DisplayModeInfo(216, 3408, 2272, 60f),
                new ExternalDisplayPolicy.DisplayModeInfo(217, 3408, 2272, 120f),
                new ExternalDisplayPolicy.DisplayModeInfo(220, 2560, 1440, 120f),
                new ExternalDisplayPolicy.DisplayModeInfo(221, 2560, 1440, 60f),
                new ExternalDisplayPolicy.DisplayModeInfo(222, 1920, 1080, 60f),
                new ExternalDisplayPolicy.DisplayModeInfo(234, 3943, 2272, 60f)
        );
        ExternalDisplayPolicy.DisplayInfo initial = new ExternalDisplayPolicy.DisplayInfo(
                4, "HDMI", 3943, 2272, 3408, 2272, 384, 60f, 216, modes);
        ExternalOutput output = new ExternalOutput(initial);
        assertEquals(220, output.modeId());
        assertEquals(5, output.modes().size());
        assertEquals("3408×2272 · 60 Hz", initial.summary());
        ExternalDisplayPolicy.DisplayInfo square = new ExternalDisplayPolicy.DisplayInfo(
                4, "HDMI", 2560, 1440, 2560, 1440, 280, 120f, 220, modes);
        output.updateModes(square);
        assertEquals(220, output.modeId());
        assertTrue(output.matches(square));
        ExternalDisplayPolicy.DisplayInfo rotated = new ExternalDisplayPolicy.DisplayInfo(
                4, "HDMI", 2272, 3943, 3408, 2272, 384, 60f, 216, modes);
        assertEquals(220, new ExternalOutput(rotated).modeId());
    }

    @Test public void portraitPresentationUsesRotatedModeAndFillsEveryPixel() {
        for (ExternalDisplayPolicy.AspectMode mode : ExternalDisplayPolicy.AspectMode.values()) {
            ExternalDisplayPolicy.ViewportSpec spec = ExternalDisplayPolicy.computeViewport(
                    1440, 2560, 2560, 1440, mode);
            assertTrue(spec.stageHeight > spec.stageWidth);
            assertEquals(1440, spec.stageWidth * spec.scaleX, 0.01f);
            assertEquals(2560, spec.stageHeight * spec.scaleY, 0.01f);
            if (mode == ExternalDisplayPolicy.AspectMode.AUTO) assertFalse(spec.compensated);
        }
    }

    @Test public void xiaomi18FindsNativeHighRefreshEvenWhenLogicalSizeEqualsSignal() {
        DisplayModeInfo active = new DisplayModeInfo(202, 3408, 2272, 60.000004f);
        DisplayModeInfo qhd = new DisplayModeInfo(203, 2560, 1440, 120.00001f);
        DisplayModeInfo qhd60 = new DisplayModeInfo(204, 2560, 1440, 60f);
        DisplayModeInfo hd = new DisplayModeInfo(213, 1280, 720, 120f);
        DisplayModeInfo svga = new DisplayModeInfo(216, 800, 600, 60f);
        DisplayInfo info = DisplayInfo.detected(5, "Monitor", 3408, 2272, 3408, 2272, 232, 60f, 202,
                Arrays.asList(active, hd, qhd60, qhd, svga,
                        new DisplayModeInfo(217, 3943, 2272, 60f),
                        new DisplayModeInfo(219, 1041, 600, 60f)), 146.71729f, 169.73177f);
        assertEquals(qhd.modeId, info.recommendedModeId);
        assertEquals(qhd, ExternalDisplayPolicy.chooseOutputMode(info, false));
        assertEquals(qhd, ExternalDisplayPolicy.chooseOutputMode(info, true));
        assertEquals(Arrays.asList(active, qhd, qhd60, hd, svga), ExternalDisplayPolicy.outputModes(info));

        DisplayInfo relayout = info.withWindowSize(1680, 1050);
        assertEquals(1680, relayout.width);
        assertEquals(3408, relayout.signalWidth);
        assertEquals(202, relayout.activeModeId);
        assertEquals(qhd, ExternalDisplayPolicy.chooseOutputMode(relayout, false));
        assertEquals(info, relayout.withWindowSize(3408, 2272));
    }

    @Test public void maskedDpiRequiresBothCorrespondingSiblingAndRealAlternative() {
        DisplayModeInfo active = new DisplayModeInfo(202, 3408, 2272, 60f);
        DisplayModeInfo derivative = new DisplayModeInfo(217, 3943, 2272, 60f);
        DisplayModeInfo qhd = new DisplayModeInfo(203, 2560, 1440, 120f);
        for (float dpi : new float[]{0f, 160f}) {
            DisplayInfo masked = new DisplayInfo(5, "Monitor", 3408, 2272, 3408, 2272, 232, 60f, 202, 0,
                    Arrays.asList(active, derivative, qhd), dpi, dpi);
            assertEquals(qhd, ExternalDisplayPolicy.chooseOutputMode(masked, false));
            assertEquals(qhd, ExternalDisplayPolicy.chooseOutputMode(masked, true));
            assertEquals(Arrays.asList(active, qhd), ExternalDisplayPolicy.outputModes(masked));
        }
        assertEquals(qhd.modeId, ExternalDisplayPolicy.chooseSquarePixelMode(202, 3408, 2272, 3408, 2272,
                Arrays.asList(active, derivative, qhd)));
        DisplayInfo missing = new DisplayInfo(5, "Monitor", 3408, 2272, 3408, 2272, 232, 60f, 202, 0,
                Arrays.asList(active, derivative));
        assertEquals(active, ExternalDisplayPolicy.chooseOutputMode(missing, false));
        assertEquals(Collections.singletonList(active), ExternalDisplayPolicy.outputModes(missing));
        DisplayInfo otherRate = new DisplayInfo(5, "Monitor", 3408, 2272, 3408, 2272, 232, 60f, 202, 0,
                Arrays.asList(active, new DisplayModeInfo(217, 3943, 2272, 120f), qhd));
        assertEquals(active, ExternalDisplayPolicy.chooseOutputMode(otherRate, true));
    }

    @Test public void nativeThreeByTwoAndUltrawideDoNotGetReplacedByFasterWidescreen() {
        DisplayModeInfo wide = new DisplayModeInfo(1, 2560, 1440, 165f);
        DisplayModeInfo threeByTwo = new DisplayModeInfo(2, 3408, 2272, 60f);
        DisplayModeInfo ultrawide = new DisplayModeInfo(3, 3440, 1440, 100f);
        DisplayModeInfo ultraFast = new DisplayModeInfo(4, 3440, 1440, 120f);
        DisplayInfo nativePanel = new DisplayInfo(6, "Monitor", 3408, 2272, 3408, 2272, 220, 60f,
                2, 0, Arrays.asList(wide, threeByTwo), 160f, 160f);
        assertEquals(threeByTwo, ExternalDisplayPolicy.chooseOutputMode(nativePanel, false));
        assertEquals(threeByTwo, ExternalDisplayPolicy.chooseOutputMode(nativePanel, true));

        DisplayInfo rotated = new DisplayInfo(6, "Monitor", 1440, 3440, 3440, 1440, 160, 100f,
                3, 0, Arrays.asList(wide, ultrawide, ultraFast), Float.NaN, Float.POSITIVE_INFINITY);
        assertEquals(ultraFast, ExternalDisplayPolicy.chooseOutputMode(rotated, false));
        assertEquals(ultraFast, ExternalDisplayPolicy.chooseOutputMode(rotated, true));
        assertEquals(Arrays.asList(ultraFast, ultrawide, wide), ExternalDisplayPolicy.outputModes(rotated));
    }

    @Test public void highRefreshTradesResolutionWithinAspectAndKeepsFullHdFloor() {
        DisplayModeInfo uhd = new DisplayModeInfo(7, 3840, 2160, 60f);
        DisplayModeInfo qhd = new DisplayModeInfo(8, 2560, 1440, 119.88f);
        DisplayModeInfo fhd = new DisplayModeInfo(9, 1920, 1080, 120f);
        DisplayModeInfo hd = new DisplayModeInfo(10, 1280, 720, 240f);
        DisplayInfo info = new DisplayInfo(2, "HDMI", 3840, 2160, 3840, 2160, 160, 60f, 7, 0,
                Arrays.asList(fhd, hd, uhd, qhd, new DisplayModeInfo(11, 2560, 1600, 165f)));
        assertEquals(uhd, ExternalDisplayPolicy.chooseOutputMode(info, false));
        assertEquals(qhd, ExternalDisplayPolicy.chooseOutputMode(info, true));
    }

    @Test public void automaticStaysAtNegotiatedResolutionAndFiltersBadAndDuplicateRows() {
        DisplayModeInfo current = new DisplayModeInfo(7, 1920, 1080, 59.94f);
        DisplayModeInfo uhd = new DisplayModeInfo(8, 3840, 2160, 60f);
        DisplayInfo info = new DisplayInfo(5, "Monitor", 1920, 1080, 1920, 1080, 160, 59.94f, 7, 0,
                Arrays.asList(uhd, new DisplayModeInfo(9, 1920, 1080, 60f), current,
                        null, new DisplayModeInfo(0, 1920, 1080, 120f),
                        new DisplayModeInfo(10, 0, 1440, 90f),
                        new DisplayModeInfo(11, 2560, 1440, Float.NaN),
                        new DisplayModeInfo(12, 2560, 1440, Float.POSITIVE_INFINITY)), 122f, 38f);
        DisplayModeInfo integer = new DisplayModeInfo(9, 1920, 1080, 60f);
        assertEquals(Arrays.asList(uhd, integer, current), ExternalDisplayPolicy.outputModes(info));
        assertEquals(integer, ExternalDisplayPolicy.chooseOutputMode(info, false));
        assertEquals("1920×1080 · 59.94 Hz", info.signalLabel());
        assertNull(ExternalDisplayPolicy.chooseOutputMode(new DisplayInfo(2, "HDMI", 1280, 720, 160, 60f), true));
        assertNull(ExternalDisplayPolicy.chooseOutputMode(null, false));
        assertTrue(ExternalDisplayPolicy.outputModes(null).isEmpty());
    }

    @Test public void computeViewportHandlesSquareAnisotropicAndUltrawideMonitorsUniversally() {
        // 1. Standard 16:9 square-pixel monitor: no compensation needed.
        ExternalDisplayPolicy.ViewportSpec fhd = ExternalDisplayPolicy.computeViewport(
                1920, 1080, 1920, 1080, ExternalDisplayPolicy.AspectMode.AUTO);
        assertFalse(fhd.compensated);
        assertEquals(1920, fhd.stageWidth);
        assertEquals(1080, fhd.stageHeight);
        assertEquals(1f, fhd.scaleX, 0.001f);

        // 2. Anisotropic OEM signal (logical 3943x2272 squished into 3408x2272 HDMI):
        // AUTO cancels SurfaceFlinger's 0.8643x horizontal squish cleanly.
        ExternalDisplayPolicy.ViewportSpec autoFix = ExternalDisplayPolicy.computeViewport(
                3943, 2272, 3408, 2272, ExternalDisplayPolicy.AspectMode.AUTO);
        assertTrue(autoFix.compensated);
        assertEquals(3408, autoFix.stageWidth);
        assertEquals(2272, autoFix.stageHeight);
        assertEquals(3943f / 3408f, autoFix.scaleX, 0.001f);
        assertEquals(1f, autoFix.scaleY, 0.001f);

        // 3. Explicit 21:9 ultrawide stretched over a 1920x1080 HDMI signal:
        ExternalDisplayPolicy.ViewportSpec ultrawide = ExternalDisplayPolicy.computeViewport(
                1920, 1080, 1920, 1080, ExternalDisplayPolicy.AspectMode.RATIO_21_9);
        assertTrue(ultrawide.compensated);
        assertEquals(2520, ultrawide.stageWidth);
        assertEquals(1080, ultrawide.stageHeight);
        assertEquals(1920f / 2520f, ultrawide.scaleX, 0.001f);
    }

    @Test public void perAppScalePresetAndExternalWorkspaceModeResolveSafely() {
        assertEquals(213, ExternalDisplayPolicy.applyAppScaleDpi(213, ExternalDisplayPolicy.AppScalePreset.AUTO));
        assertEquals(170, ExternalDisplayPolicy.applyAppScaleDpi(213, ExternalDisplayPolicy.AppScalePreset.DESKTOP));
        assertEquals(266, ExternalDisplayPolicy.applyAppScaleDpi(213, ExternalDisplayPolicy.AppScalePreset.LARGE));
        assertEquals(320, ExternalDisplayPolicy.applyAppScaleDpi(213, ExternalDisplayPolicy.AppScalePreset.PHONE));
        assertEquals(100, ExternalDisplayPolicy.applyAppScaleDpi(110, ExternalDisplayPolicy.AppScalePreset.DESKTOP));
        assertEquals(640, ExternalDisplayPolicy.applyAppScaleDpi(520, ExternalDisplayPolicy.AppScalePreset.PHONE));

        assertEquals(WorkspaceMode.PC_DESKTOP, ExternalDisplayPolicy.resolveExternalWorkspaceMode(null));
        assertEquals(WorkspaceMode.PC_DESKTOP, ExternalDisplayPolicy.resolveExternalWorkspaceMode("unknown_future_mode"));
        assertNull(ExternalDisplayPolicy.resolveExternalWorkspaceMode(ExternalDisplayPolicy.FOLLOW_PHONE_MODE_KEY));
        assertEquals(ExternalDisplayPolicy.FOLLOW_PHONE_MODE_KEY, ExternalDisplayPolicy.workspaceModeKey(null));
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            assertEquals(mode, ExternalDisplayPolicy.resolveExternalWorkspaceMode(
                    ExternalDisplayPolicy.workspaceModeKey(mode)));
        }
    }

    @Test public void perAppCustomDpiClampsSnapsStepsAndOverridesScalePreset() {
        assertEquals(100, ExternalDisplayPolicy.clampAppDpi(60));
        assertEquals(640, ExternalDisplayPolicy.clampAppDpi(900));
        assertEquals(240, ExternalDisplayPolicy.clampAppDpi(240));

        assertEquals(180, ExternalDisplayPolicy.snapAppDpi(181));
        assertEquals(190, ExternalDisplayPolicy.snapAppDpi(186));
        assertEquals(100, ExternalDisplayPolicy.snapAppDpi(80));
        assertEquals(640, ExternalDisplayPolicy.snapAppDpi(645));

        assertEquals(190, ExternalDisplayPolicy.stepAppDpi(181, 1));
        assertEquals(170, ExternalDisplayPolicy.stepAppDpi(181, -1));
        assertEquals(100, ExternalDisplayPolicy.stepAppDpi(100, -1));
        assertEquals(640, ExternalDisplayPolicy.stepAppDpi(640, 1));
        assertEquals(240, ExternalDisplayPolicy.stepAppDpi(240, 0));

        assertEquals(280, ExternalDisplayPolicy.resolveAppDpi(181, 280, ExternalDisplayPolicy.AppScalePreset.LARGE));
        assertEquals(226, ExternalDisplayPolicy.resolveAppDpi(181, 0, ExternalDisplayPolicy.AppScalePreset.LARGE));
        assertEquals(181, ExternalDisplayPolicy.resolveAppDpi(181, 0, ExternalDisplayPolicy.AppScalePreset.AUTO));
        assertEquals(181, ExternalDisplayPolicy.resolveAppDpi(181, 99, ExternalDisplayPolicy.AppScalePreset.AUTO));
        assertEquals(181, ExternalDisplayPolicy.resolveAppDpi(181, 641, ExternalDisplayPolicy.AppScalePreset.AUTO));

        // WeChat-style portrait window (824x1316 @ 280 dpi) scales pixels inversely so apps reading
        // Display-0 density also change visual scale while standard apps keep identical logical dp.
        ExternalDisplayPolicy.ScaledCanvas smaller = ExternalDisplayPolicy.applyAppDpiCanvas(
                824, 1316, 280, 0, ExternalDisplayPolicy.AppScalePreset.DESKTOP, true, 2560, 40_000_000L);
        assertEquals(1030, smaller.width());
        assertEquals(1644, smaller.height());
        assertEquals(280, smaller.density());

        ExternalDisplayPolicy.ScaledCanvas custom140 = ExternalDisplayPolicy.applyAppDpiCanvas(
                824, 1316, 280, 140, ExternalDisplayPolicy.AppScalePreset.AUTO, true, 2560, 40_000_000L);
        assertEquals(1602, custom140.width());
        assertEquals(2560, custom140.height());
        assertEquals(272, custom140.density());
        // Logical dp matches 824 * 160 / 140 = 941.7 dp within 1dp.
        assertEquals(942f, custom140.width() * 160f / custom140.density(), 1.5f);

        ExternalDisplayPolicy.ScaledCanvas larger = ExternalDisplayPolicy.applyAppDpiCanvas(
                824, 1316, 280, 0, ExternalDisplayPolicy.AppScalePreset.LARGE, true, 2560, 40_000_000L);
        assertEquals(660, larger.width());
        assertEquals(1054, larger.height());
        assertEquals(280, larger.density());

        // Extreme high DPI clamps short edge at 320px and spills remainder into density.
        ExternalDisplayPolicy.ScaledCanvas tinyFloor = ExternalDisplayPolicy.applyAppDpiCanvas(
                540, 960, 180, 600, ExternalDisplayPolicy.AppScalePreset.AUTO, true, 2560, 40_000_000L);
        assertEquals(320, tinyFloor.width());
        assertTrue(tinyFloor.height() >= 320);
        assertTrue(tinyFloor.density() > 180);
        assertEquals(540 * 160f / 600f, tinyFloor.width() * 160f / tinyFloor.density(), 2f);

        // Tight pixel budget caps pixel growth and spills remainder into density without exceeding budget.
        ExternalDisplayPolicy.ScaledCanvas budgetCapped = ExternalDisplayPolicy.applyAppDpiCanvas(
                1000, 1000, 280, 140, ExternalDisplayPolicy.AppScalePreset.AUTO, true, 2560, 1_500_000L);
        assertTrue((long) budgetCapped.width() * budgetCapped.height() <= 1_500_000L);
        assertEquals(1000 * 160f / 140f, budgetCapped.width() * 160f / budgetCapped.density(), 3f);

        // Square buffers within 3200px follow the session budget instead of capping at UHD 8.29MP.
        ExternalDisplayPolicy.ScaledCanvas squareWithin3200 = ExternalDisplayPolicy.applyAppDpiCanvas(
                2400, 2400, 280, 210, ExternalDisplayPolicy.AppScalePreset.AUTO, true, 3200, 20_000_000L);
        assertEquals(3200, squareWithin3200.width());
        assertEquals(3200, squareWithin3200.height());
        assertEquals(280, squareWithin3200.density());

        // SPECIAL_NATIVE (allowPixelScale=false) keeps pixel dimensions untouched.
        ExternalDisplayPolicy.ScaledCanvas noPixelScale = ExternalDisplayPolicy.applyAppDpiCanvas(
                824, 1316, 280, 140, ExternalDisplayPolicy.AppScalePreset.AUTO, false, 2560, 40_000_000L);
        assertEquals(824, noPixelScale.width());
        assertEquals(1316, noPixelScale.height());
        assertEquals(140, noPixelScale.density());
    }

    @Test public void effectiveRefreshRatePrefersConnectedExternalMonitorRate() {
        ExternalDisplayPolicy.DisplayInfo monitor60 = new ExternalDisplayPolicy.DisplayInfo(5, "HDMI", 1920, 1080, 160, 60f);
        ExternalDisplayPolicy.DisplayInfo monitor144 = new ExternalDisplayPolicy.DisplayInfo(6, "DP", 2560, 1440, 240, 144f);
        ExternalDisplayPolicy.DisplayInfo unknownRate = new ExternalDisplayPolicy.DisplayInfo(7, "HDMI", 1920, 1080, 160, 0f);
        assertEquals(60f, ExternalDisplayPolicy.effectiveRefreshRate(monitor60, 120f), 0.01f);
        assertEquals(144f, ExternalDisplayPolicy.effectiveRefreshRate(monitor144, 120f), 0.01f);
        assertEquals(120f, ExternalDisplayPolicy.effectiveRefreshRate(unknownRate, 120f), 0.01f);
        assertEquals(90f, ExternalDisplayPolicy.effectiveRefreshRate(null, 90f), 0.01f);
    }
}
