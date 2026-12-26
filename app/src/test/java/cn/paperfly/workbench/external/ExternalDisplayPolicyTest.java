package cn.paperfly.workbench.external;

import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ExternalDisplayPolicyTest {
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

    @Test public void effectiveDensityScalesComfortablyAcrossMonitorResolutions() {
        assertEquals(213, ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, ExternalDisplayPolicy.DisplayScale.STANDARD));
        assertEquals(280, ExternalDisplayPolicy.effectiveDensityDpi(2560, 1440, 160, ExternalDisplayPolicy.DisplayScale.STANDARD));
        assertEquals(280, ExternalDisplayPolicy.effectiveDensityDpi(3440, 1440, 160, ExternalDisplayPolicy.DisplayScale.STANDARD));
        assertEquals(384, ExternalDisplayPolicy.effectiveDensityDpi(3840, 2160, 320, ExternalDisplayPolicy.DisplayScale.STANDARD));
        assertTrue(ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, ExternalDisplayPolicy.DisplayScale.COMFORTABLE) > 213);
        assertTrue(ExternalDisplayPolicy.effectiveDensityDpi(1920, 1080, 160, ExternalDisplayPolicy.DisplayScale.COMPACT) < 213);
    }

    @Test public void fourKCanvasCapLimitsUltraHighResWhileKeepingTwoKNative() {
        assertEquals(1920, ExternalDisplayPolicy.canvasMaxEdge(1920, 1080, true));
        assertEquals(2560, ExternalDisplayPolicy.canvasMaxEdge(2560, 1440, true));
        assertEquals(2560, ExternalDisplayPolicy.canvasMaxEdge(3840, 2160, true));
        assertEquals(3200, ExternalDisplayPolicy.canvasMaxEdge(3840, 2160, false));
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
        assertEquals(220, ExternalDisplayPolicy.chooseSquarePixelMode(216, 3408, 2272, 3943, 2272, modes));
        // When already in native 2560x1440 (square pixels), no switch is needed.
        assertEquals(0, ExternalDisplayPolicy.chooseSquarePixelMode(220, 2560, 1440, 2560, 1440, modes));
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
