package cn.paperfly.workbench;

import static org.junit.Assert.*;

import org.junit.Test;

public final class WindowHandleRendererTest {
    @Test
    public void dotsKeepGenerousOpticalSpacingWithoutColliding() {
        float focusedGap = WindowHandleRenderer.DOT_SPACING_DP
                - WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP * 2f;
        float pressedGap = WindowHandleRenderer.DOT_SPACING_PRESSED_DP
                - WindowHandleRenderer.DOT_RADIUS_PRESSED_DP * 2f;
        assertTrue("Focused dots must keep at least 2.5dp clear gap", focusedGap >= 2.5f);
        assertTrue("Pressed dots must keep at least 2.5dp clear gap", pressedGap >= 2.5f);
        assertTrue(WindowHandleRenderer.DOT_RADIUS_UNFOCUSED_DP < WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP);
        assertTrue(WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP < WindowHandleRenderer.DOT_RADIUS_PRESSED_DP);
    }

    @Test
    public void bareDotsAndPinnedIconFitAllCallerBounds() {
        float pressedWidth = WindowHandleRenderer.DOT_SPACING_PRESSED_DP * 2f
                + WindowHandleRenderer.DOT_RADIUS_PRESSED_DP * 2f;
        float pressedHalfH = WindowHandleRenderer.DOT_RADIUS_PRESSED_DP;
        float pressedPinHalf = WindowHandleRenderer.PRESSED_PIN_HALF_SIZE_DP;

        // TopRailHandle (68dp x 28dp, cy = 14dp)
        assertFitsCenter("TopRailHandle", 14f, pressedHalfH, TopRailHandle.TOUCH_HEIGHT_DP);
        assertTrue(pressedWidth < TopRailHandle.TOUCH_WIDTH_DP);
        // HyperFloatingDots (52dp x 24dp, cy = 8.5dp)
        assertFitsCenter("HyperFloatingDots", 8.5f, pressedHalfH, HyperFloatingDots.TOUCH_HEIGHT_DP);
        assertTrue(pressedWidth < HyperFloatingDots.TOUCH_WIDTH_DP);
        // ParallelWindowControls.GrabberBar (56dp x 26dp, cy = 9dp; pinned target 44dp x 20dp)
        assertFitsCenter("ParallelGrabber", 9f, pressedHalfH, 26f);
        assertFitsCenter("ParallelPinned", 9f, pressedPinHalf, 20f);
        assertTrue(pressedPinHalf * 2f < 44f);
        // OpenCanvasOverlay.GrabberPill (64dp x 30dp, cy = 8.5dp)
        assertFitsCenter("OpenCanvasGrabber", 8.5f, pressedHalfH, 30f);
        // SpatialCanvasController minimum tile (36dp x 24dp, cy = 8dp)
        assertTrue(pressedWidth < 36f);
        assertFitsCenter("SpatialMinTile", 8f, pressedHalfH, 24f);
    }

    private static void assertFitsCenter(String label, float centerY, float halfH, float containerH) {
        assertTrue(label + " top edge must not clip", centerY - halfH > 0f);
        assertTrue(label + " bottom edge must not clip", centerY + halfH < containerH);
    }
}
