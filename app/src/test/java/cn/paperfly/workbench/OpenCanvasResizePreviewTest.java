package cn.paperfly.workbench;

import static org.junit.Assert.*;
import org.junit.Test;

public final class OpenCanvasResizePreviewTest {
    @Test public void lateFirstFrameGetsTransitionTimeWithoutPenalizingFastCommits() {
        assertEquals(280_000_000L, OpenCanvasResizePreview.pairRevealTime(280_000_000L, 40_000_000L));
        assertEquals(580_000_000L, OpenCanvasResizePreview.pairRevealTime(280_000_000L, 400_000_000L));
    }

    @Test public void wideningAndRestoringPreserveTextHeight() {
        checkFit(1272, 1688, 2560, 1688, true);
        checkFit(2560, 1688, 1272, 1688, true);
    }

    @Test public void verticalExpansionAndRestorePreserveLineWidth() {
        checkFit(1800, 1216, 1800, 2448, false);
        checkFit(1800, 2448, 1800, 1216, false);
    }

    @Test public void narrowingStagePreviewKeepsEntireAppBarAcrossDensityChange() {
        CanvasSize narrow = CanvasSize.nativeDisplay(952, 3200, 420);
        boolean keepHeight = OpenCanvasResizePreview.keepsHeightForAspect(1170, 1944, narrow);
        assertFalse(keepHeight);
        float factor = OpenCanvasResizePreview.changingAxisScale(keepHeight, 1170f / 1944, 952f / 3200);
        assertEquals(952f * 1944 / 1170, 3200 * factor, .001f);
    }

    @Test public void stageSplitAspectKeepsHeightEvenWhenNarrowSplitScalesUpDensity() {
        // Honor portrait: narrow split scales to 952x3200 (higher density) -> standalone 1170x1944.
        CanvasSize honorSingle = CanvasSize.nativeDisplay(1170, 1944, 420);
        assertFalse(OpenCanvasResizePreview.keepsHeight(952, 3200, honorSingle));
        assertTrue(OpenCanvasResizePreview.keepsHeightForAspect(952, 3200, honorSingle));

        // vivo portrait: narrow split ~696x1724 -> standalone 1400x1724.
        CanvasSize vivoSingle = CanvasSize.nativeDisplay(1400, 1724, 420);
        assertTrue(OpenCanvasResizePreview.keepsHeightForAspect(696, 1724, vivoSingle));

        // Top/bottom split exit: wider/shorter pane -> taller standalone pane keeps width.
        assertFalse(OpenCanvasResizePreview.keepsHeightForAspect(1170, 968, honorSingle));

        // Landscape horizontal vs vertical split exit.
        CanvasSize landscapeSingle = CanvasSize.nativeDisplay(2160, 1500, 320);
        assertTrue(OpenCanvasResizePreview.keepsHeightForAspect(1080, 1500, landscapeSingle));
        assertFalse(OpenCanvasResizePreview.keepsHeightForAspect(2160, 746, landscapeSingle));
    }

    private void checkFit(int w, int h, int newW, int newH, boolean keepHeight) {
        CanvasSize target = CanvasSize.nativeDisplay(newW, newH, 320);
        assertEquals(keepHeight, OpenCanvasResizePreview.keepsHeight(w, h, target));
        for (float progress : new float[]{0f, .4f, 1f}) {
            float width = w + progress * (newW - w);
            float height = h + progress * (newH - h);
            float scale = OpenCanvasResizePreview.changingAxisScale(keepHeight,
                    (float) w / h, width / height);
            assertEquals(w, keepHeight ? width * scale : width, .001f);
            assertEquals(h, keepHeight ? height : height * scale, .001f);
        }
    }
}
