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
        assertTrue("Focused dots must keep at least 2dp clear gap", focusedGap >= 2.0f);
        assertTrue("Pressed dots must keep at least 2dp clear gap", pressedGap >= 2.0f);
        assertTrue(WindowHandleRenderer.DOT_RADIUS_UNFOCUSED_DP < WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP);
        assertTrue(WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP < WindowHandleRenderer.DOT_RADIUS_PRESSED_DP);
    }

    @Test
    public void pillFramesDotsWithBalancedPaddingAndFitsAllCallers() {
        float restingDotSpan = WindowHandleRenderer.DOT_SPACING_DP * 2f
                + WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP * 2f;
        float restingHorizontalPad = (WindowHandleRenderer.PILL_WIDTH_DP - restingDotSpan) * 0.5f;
        float restingVerticalPad = (WindowHandleRenderer.PILL_HEIGHT_DP
                - WindowHandleRenderer.DOT_RADIUS_FOCUSED_DP * 2f) * 0.5f;
        assertTrue("Resting pill needs clear horizontal breathing room", restingHorizontalPad >= 4.0f);
        assertTrue("Resting pill needs clear vertical breathing room", restingVerticalPad >= 2.0f);

        float pressedDotSpan = WindowHandleRenderer.DOT_SPACING_PRESSED_DP * 2f
                + WindowHandleRenderer.DOT_RADIUS_PRESSED_DP * 2f;
        assertTrue(WindowHandleRenderer.PRESSED_PILL_WIDTH_DP >= pressedDotSpan + 8.0f);
        assertTrue(WindowHandleRenderer.PRESSED_PILL_HEIGHT_DP >= WindowHandleRenderer.DOT_RADIUS_PRESSED_DP * 2f + 5.0f);

        float pressedHalfH = WindowHandleRenderer.PRESSED_PILL_HEIGHT_DP * 0.5f;
        // TopRailHandle (68dp x 28dp, cy = 14dp)
        assertFitsCenter("TopRailHandle", 14f, pressedHalfH, TopRailHandle.TOUCH_HEIGHT_DP);
        assertTrue(WindowHandleRenderer.PRESSED_PILL_WIDTH_DP < TopRailHandle.TOUCH_WIDTH_DP);
        // HyperFloatingDots (52dp x 24dp, cy = 8.5dp)
        assertFitsCenter("HyperFloatingDots", 8.5f, pressedHalfH, HyperFloatingDots.TOUCH_HEIGHT_DP);
        assertTrue(WindowHandleRenderer.PRESSED_PILL_WIDTH_DP < HyperFloatingDots.TOUCH_WIDTH_DP);
        // ParallelWindowControls.GrabberBar (56dp x 26dp, cy = 9dp; pinned target 44dp x 20dp)
        assertFitsCenter("ParallelGrabber", 9f, pressedHalfH, 26f);
        assertFitsCenter("ParallelPinned", 9f, WindowHandleRenderer.PRESSED_PINNED_HEIGHT_DP * 0.5f, 20f);
        assertTrue(WindowHandleRenderer.PRESSED_PINNED_WIDTH_DP < 44f);
        // OpenCanvasOverlay.GrabberPill (64dp x 30dp, cy = 8.5dp)
        assertFitsCenter("OpenCanvasGrabber", 8.5f, pressedHalfH, 30f);
        // SpatialCanvasController minimum tile (36dp x 24dp, cy = 8dp)
        assertTrue(WindowHandleRenderer.PRESSED_PILL_WIDTH_DP < 36f);
        assertFitsCenter("SpatialMinTile", 8f, pressedHalfH, 24f);
    }

    private static void assertFitsCenter(String label, float centerY, float halfH, float containerH) {
        assertTrue(label + " top edge must not clip", centerY - halfH > 0f);
        assertTrue(label + " bottom edge must not clip", centerY + halfH < containerH);
    }
}
