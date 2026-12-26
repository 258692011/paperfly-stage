package cn.paperfly.workbench.external;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ExternalCanvasPlanTest {
    private static DisplayInfo signal(int id, int w, int h) {
        return new DisplayInfo(id, "Panel", w, h, w, h, 200, 60f, 42, 0, Collections.emptyList());
    }

    @Test public void frameworkCorrectionsWorkOnBothAxesAndWithEvenDimensions() {
        for (int[] size : new int[][]{{3408,2272,3943,2272}, {1920,1200,1920,1440},
                {2880,1440,3360,1440}, {1200,1920,1200,2133}, {2560,1600,2844,1600}}) {
            int w = size[0], h = size[1], x = size[2], y = size[3];
            DisplayInfo nativeMode = signal(9, w, h);
            ExternalCanvasPlan fit = ExternalCanvasPlan.from(nativeMode, w, h, x, y);
            assertNotNull(fit);
            assertFalse(fit.reset);
            assertArrayEquals(size, fit.preview());
            ExternalCanvasPlan undo = ExternalCanvasPlan.from(nativeMode, x, y, x, y);
            assertTrue(undo.reset);
            assertEquals(w, undo.width);
            assertEquals(h, undo.height);
            for (ExternalCanvasPlan p : new ExternalCanvasPlan[]{fit, undo}) {
                ExternalCanvasPlan decoded = ExternalCanvasPlan.read(9, 42, p.preview());
                assertEquals(p.reset, decoded.reset);
                assertArrayEquals(p.preview(), decoded.preview());
            }
        }
    }

    @Test public void olderDevicesRequireIndependentEvidenceForMaskedOrUnequalDpi() {
        DisplayModeInfo actual = new DisplayModeInfo(42, 3408, 2272, 60f);
        DisplayModeInfo ordinary = new DisplayModeInfo(43, 1920, 1080, 60f);
        DisplayModeInfo corrected = new DisplayModeInfo(44, 3943, 2272, 60f);
        for (DisplayInfo s : new DisplayInfo[]{
                DisplayInfo.detected(6, "A", 3408, 2272, 3408, 2272, 180, 60f, 42,
                        Arrays.asList(actual, ordinary), 146.71729f, 169.73177f),
                DisplayInfo.detected(8, "B", 3408, 2272, 3408, 2272, 200, 60f, 42,
                        Arrays.asList(actual, ordinary, corrected), 160, 160)}) {
            assertEquals("3943×2272", ExternalCanvasPlan.from(s, 3408, 2272, 0, 0).label());
        }
        DisplayInfo ambiguous = DisplayInfo.detected(8, "C", 3408, 2272, 3408, 2272, 200, 60f, 42,
                Arrays.asList(actual, ordinary), 160, 160);
        assertNull(ExternalCanvasPlan.from(ambiguous, 3408, 2272, 0, 0));
    }

    @Test public void rejectDefaultDisplayCustomOverridesAndUnboundedOrUnrelatedModes() {
        DisplayInfo s = signal(4, 1920, 1200);
        assertNull(ExternalCanvasPlan.from(signal(0, 1920, 1200), 1920, 1200, 2133, 1200));
        assertNull(ExternalCanvasPlan.from(s, 1600, 1000, 2133, 1200));
        assertNull(ExternalCanvasPlan.from(s, 1920, 1200, 0, 0));
        assertNull(ExternalCanvasPlan.from(s, 1920, 1200, 2560, 1440));
        assertNull(ExternalCanvasPlan.from(s, 1920, 1200, 2880, 1200));
        assertNull(ExternalCanvasPlan.from(signal(3, 7680, 4320), 7680, 4320, 8000, 4320));
        assertNull(ExternalCanvasPlan.read(3, 0, new int[]{1920, 1200, 2133, 1200}));
        assertNull(ExternalCanvasPlan.read(3, 1, new int[]{1}));
    }

    @Test public void editedCanvasOrNewSignalCannotReuseAnEarlierPreview() {
        ExternalCanvasPlan a = ExternalCanvasPlan.from(signal(9, 1920, 1200), 1920, 1200, 2133, 1200);
        assertTrue(a.matches(ExternalCanvasPlan.read(9, 42, a.preview())));
        assertFalse(a.matches(ExternalCanvasPlan.read(10, 42, a.preview())));
        assertFalse(a.matches(ExternalCanvasPlan.read(9, 43, a.preview())));
        assertFalse(a.matches(ExternalCanvasPlan.from(signal(9, 1920, 1200), 1920, 1200, 2140, 1200)));
        assertFalse(a.matches(ExternalCanvasPlan.from(signal(9, 1920, 1200), 2133, 1200, 2133, 1200)));
    }

    @Test public void rotatedDisplayKeepsAdjustedCanvasButPlainRotationIsNotACorrection() {
        DisplayInfo mode = signal(6, 1920, 1200);
        assertFalse(mode.hasAdjustedCanvas());
        assertFalse(mode.withWindowSize(1200, 1920).hasAdjustedCanvas());
        assertFalse(mode.withWindowSize(960, 600).hasAdjustedCanvas());
        assertTrue(mode.withWindowSize(2133, 1200).hasAdjustedCanvas());
        assertTrue(mode.withWindowSize(1200, 2133).hasAdjustedCanvas());
    }
}
