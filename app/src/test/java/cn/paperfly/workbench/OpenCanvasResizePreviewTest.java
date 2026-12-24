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
