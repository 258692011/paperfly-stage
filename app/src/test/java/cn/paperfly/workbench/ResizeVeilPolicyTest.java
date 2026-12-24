package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ResizeVeilPolicyTest {

    @Test public void activeDragShowsVeilOnceWindowDistortsBeyondThreshold() {
        // Barely moved (< 2%): keep live content crisp without flashing veil on accidental touch.
        assertFalse(ResizeVeilPolicy.shouldShowVeil(true, false, false, 968f, 1896f, 960, 1896));
        // Horizontally stretched during divider drag (> 2%): show frosted veil + centered icon.
        assertTrue(ResizeVeilPolicy.shouldShowVeil(true, false, false, 1120f, 1896f, 960, 1896));
        // Narrowed during divider drag: show veil.
        assertTrue(ResizeVeilPolicy.shouldShowVeil(true, false, false, 840f, 1896f, 960, 1896));
        // Uniformly scaled during corner resize (both W and H grow 15%): size threshold triggers veil.
        assertTrue(ResizeVeilPolicy.shouldShowVeil(true, false, false, 1104f, 2180f, 960, 1896));
    }

    @Test public void awaitingCommitHoldsVeilUntilSettledEvenWhenSizeMatchesTarget() {
        // After commitCanvasFrame updates canvasWidth to match displayedWidth, veil stays held
        // across the settle window while awaitingCommit is true.
        assertTrue(ResizeVeilPolicy.shouldShowVeil(false, true, false, 1520f, 1896f, 1520, 1896));
    }

    @Test public void unchangedSiblingsUniformZoomAndCloseRefillNeverShowVeil() {
        // Unchanged sibling during HyperOS or Parallel drag (not actively resizing, not awaiting commit).
        assertFalse(ResizeVeilPolicy.shouldShowVeil(false, false, false, 960f, 1896f, 960, 1896));
        // Uniform display-ratio zoom or side-rail preview while not resizing.
        assertFalse(ResizeVeilPolicy.shouldShowVeil(false, false, false, 480f, 948f, 960, 1896));
        // Close-refill must preserve live frames even if remaining member changes size.
        assertFalse(ResizeVeilPolicy.shouldShowVeil(true, true, true, 1600f, 1896f, 960, 1896));
        // Invalid dimensions never trigger veil.
        assertFalse(ResizeVeilPolicy.shouldShowVeil(true, true, false, 0f, 1896f, 960, 1896));
        assertFalse(ResizeVeilPolicy.shouldShowVeil(true, true, false, 960f, 1896f, 0, 1896));
    }
}
