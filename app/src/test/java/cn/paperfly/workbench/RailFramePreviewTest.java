package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RailFramePreviewTest {
    @Test public void detachedPreviewRecognizesBlackAndLetterboxedTransitionBuffers() {
        assertTrue(RailFramePreview.hasTransitionBars(100, 200, (x,y) -> 0xff000000));
        assertTrue(RailFramePreview.hasTransitionBars(100, 200, (x,y) -> x < 25 || x >= 75 ? 0 : -1));
        assertTrue(RailFramePreview.hasTransitionBars(100, 200, (x,y) -> y < 50 || y >= 150 ? 0 : -1));
        assertFalse(RailFramePreview.hasTransitionBars(100, 200, (x,y) -> 0xff101010));
        assertFalse(RailFramePreview.hasTransitionBars(100, 200, (x,y) -> x < 25 ? 0 : -1));
    }

    @Test public void prefetchSkipsInvalidAndRecentlyUpdatedFrames(){
        assertFalse(RailFramePreview.stationary(0L,100_000_000L));
        assertFalse(RailFramePreview.stationary(101_000_000L,100_000_000L));
        assertFalse(RailFramePreview.stationary(31_000_000L,100_000_000L));
        assertTrue(RailFramePreview.stationary(30_000_000L,100_000_000L));
    }

    @Test public void allZeroTransparentReadbackIsRejected() {
        assertFalse(RailFramePreview.hasReadablePixels(240, 512, (x, y) -> 0));
    }

    @Test public void videoCenterPunchHoleWithOpaqueUiBarsIsAccepted() {
        // Simulates a video player SurfaceView whose center rect is 0x00000000 while top/bottom UI is opaque.
        assertTrue(RailFramePreview.hasReadablePixels(240, 512, (x, y) -> {
            if (y < 60 || y > 450) return 0xFF181818;
            return 0x00000000;
        }));
    }

    @Test public void rgbxZeroAlphaVideoPixelsAreAccepted() {
        assertTrue(RailFramePreview.hasReadablePixels(240, 512, (x, y) -> 0x00224466));
    }

    @Test public void tinyOneByOneBoundsAreHandled() {
        assertTrue(RailFramePreview.hasReadablePixels(1, 1, (x, y) -> 0xFF000000));
        assertFalse(RailFramePreview.hasReadablePixels(1, 1, (x, y) -> 0));
    }

    @Test public void invalidBoundsOrSamplerReturnFalse() {
        assertFalse(RailFramePreview.hasReadablePixels(0, 100, (x, y) -> 0xFFFFFFFF));
        assertFalse(RailFramePreview.hasReadablePixels(100, 0, (x, y) -> 0xFFFFFFFF));
        assertFalse(RailFramePreview.hasReadablePixels(100, 100, null));
    }

    @Test public void ribbonRejectsClearedBuffersButKeepsDarkAndRgbxFrames() {
        assertFalse(RailFramePreview.hasRibbonContent(300, 512, (x, y) -> 0));
        assertFalse(RailFramePreview.hasRibbonContent(300, 512, (x, y) -> 0xff000000));
        assertTrue(RailFramePreview.hasRibbonContent(300, 512, (x, y) -> 0xff010101));
        assertTrue(RailFramePreview.hasRibbonContent(300, 512, (x, y) -> y < 60 ? 0x00001234 : 0));
        assertTrue(RailFramePreview.hasReadablePixels(300, 512, (x, y) -> 0xff000000));
    }
}
