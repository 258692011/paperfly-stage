package cn.paperfly.workbench;

import org.junit.Test;

import cn.paperfly.workbench.model.AppDisplayProfile;

import static org.junit.Assert.*;

public class PortraitCompatibilityTest {
    private static final String HOME = "example.app/.Home";
    private static final StageLayout.Bounds LANDSCAPE = new StageLayout.Bounds(524, 27, 2594, 835);

    @Test public void narrowFixedPortraitUsesItsActualWidthAndKeepsMemoryThroughResize() {
        PortraitCompatibility.Window window = new PortraitCompatibility.Window();
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, true, 704, 0, 1366, 808),
                2070, 808));
        assertTrue(window.isNarrowLetterbox(2070, 808, 520));
        assertTrue(window.hasLetterboxMargin(2070, 808));
        StageLayout.Bounds content = window.content(LANDSCAPE, 2070, 808);
        assertEquals(1228f, content.left, .01f);
        assertEquals(1890f, content.right, .01f);
        CanvasSize size = window.canvas(LANDSCAPE, 520, true);
        assertNotNull(size);
        assertTrue(size.portraitCompatibility);
        assertEquals(808, size.height);
        assertTrue(size.width >= 660 && size.width <= 662);
        assertTrue(size.width * 160 / size.density >= 360);
        assertFalse(window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, false, 0, 0, 0, 0),
                size.width, size.height));
        assertNotNull(window.canvas(LANDSCAPE, 520, true));
        assertFalse(window.observe(new PortraitCompatibility.ActivityLayout("example.app/.Search", true, false, 0, 0, 0, 0),
                size.width, size.height));
        assertNotNull(window.canvas(LANDSCAPE, 520, true));
        assertTrue(PortraitCompatibility.needsMoreHeight(size.width, 520));
        assertNull(window.canvas(new StageLayout.Bounds(0, 0, 2218, 1280), 520, true));
        assertNull(window.canvas(new StageLayout.Bounds(0, 0, 984, 2300), 520, true));
    }

    @Test public void landscapePageAndUnprovenBoundsRespectTheExistingLayout() {
        PortraitCompatibility.Window window = new PortraitCompatibility.Window();
        window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, true, 704, 0, 1366, 808), 2070, 808);
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout("example.app/.Video", false, false, 0, 0, 0, 0),
                662, 808));
        assertNull(window.canvas(LANDSCAPE, 520, true));
        window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, true, -1, 0, 400, 808), 2070, 808);
        assertFalse(window.isNarrowLetterbox(2070, 808, 520));
        assertNull(window.canvas(LANDSCAPE, 520, true));
    }

    @Test public void landscapeLetterboxClearsPortraitEvenWithAnUnchangedDeclaration() {
        PortraitCompatibility.Window window = new PortraitCompatibility.Window();
        window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, true, 704, 0, 1366, 808), 2070, 808);
        assertNotNull(window.canvas(LANDSCAPE, 520, true));
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, true, 0, 218, 662, 590),
                662, 808));
        assertNull(window.canvas(LANDSCAPE, 520, true));
    }

    @Test public void portraitDisplayFitsWithoutStretchInWideCardOrSmallerPreview() {
        StageLayout.Bounds normal = StageLayout.fitPortraitCanvas(LANDSCAPE, 662, 808, true);
        assertEquals(662f, normal.width(), .01f);
        assertEquals(808f, normal.height(), .01f);
        StageLayout.Bounds preview = StageLayout.fitPortraitCanvas(new StageLayout.Bounds(0, 0, 200, 200),
                662, 808, true);
        assertEquals(662f/808, preview.width()/preview.height(), .001f);
    }

    @Test public void dynamicLandscapeRequestClearsStalePortraitCanvasWithoutLetterboxBounds() {
        PortraitCompatibility.Window window = new PortraitCompatibility.Window();
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout(HOME, true, true, 704, 0, 1366, 808),
                2070, 808));
        assertNotNull(window.canvas(LANDSCAPE, 520, true));

        // Same manifest-portrait Activity dynamically switches to landscape (e.g. Douyin live stream)
        // without reporting letterbox bounds: effective fixedPortrait becomes false and clears portraitAspect.
        boolean effectiveFixedPortrait = AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE);
        assertFalse(effectiveFixedPortrait);
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout(HOME, effectiveFixedPortrait, false, 0, 0, 0, 0),
                662, 808));
        assertNull(window.canvas(LANDSCAPE, 520, true));

        // Exiting landscape live stream back to portrait-letterboxed home re-recognizes portrait canvas.
        boolean restoredFixedPortrait = AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT);
        assertTrue(restoredFixedPortrait);
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout(HOME, restoredFixedPortrait, true, 704, 0, 1366, 808),
                2070, 808));
        assertNotNull(window.canvas(LANDSCAPE, 520, true));

        // Clearing runtime portraitAspect on dynamic landscape never overrides explicit manual PORTRAIT/MODERATE preferences.
        assertTrue(window.observe(new PortraitCompatibility.ActivityLayout(HOME, false, false, 0, 0, 0, 0),
                662, 808));
        assertNull(window.canvas(LANDSCAPE, 520, true));
        AppCapabilitySignals signals = new AppCapabilitySignals(
                "example.app", HOME, true, false, true, false, false, 35, 0f);
        ViewportPlanner.Plan manualPortrait = ViewportPlanner.plan(
                2070, 808, 2070, 808, 2400, 1080, 420, true, false,
                "Generic", "Phone", 35, signals,
                new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.STANDARD), window);
        assertEquals(ViewportPlanner.Shape.PORTRAIT_9_16, manualPortrait.shape());
        ViewportPlanner.Plan manualModerate = ViewportPlanner.plan(
                2070, 808, 2070, 808, 2400, 1080, 420, true, false,
                "Generic", "Phone", 35, signals,
                new AppDisplayProfile(AppDisplayProfile.Mode.MODERATE, AppDisplayProfile.Scale.STANDARD), window);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, manualModerate.shape());
    }
}
