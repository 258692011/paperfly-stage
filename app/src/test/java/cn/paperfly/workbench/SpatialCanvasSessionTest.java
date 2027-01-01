package cn.paperfly.workbench;

import cn.paperfly.workbench.model.CropRegion;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SpatialCanvasSessionTest {
    @Test public void firstEntryFramesAClippedPrimaryWithoutRearrangingOrResettingAPannedCamera() {
        s.viewport(1920, 1180);
        SpatialCanvasSession.Tile a = s.put("a", "A", 1620, 1148);
        SpatialCanvasSession.Tile b = s.put("b", "B", 1620, 1148);
        s.project(false);
        assertTrue(b.visible && b.right > 1920);
        s.enter("b");
        assertEquals(b.x, s.centerX(), .01);
        assertTrue(b.left >= 0 && b.right <= 1920);
        assertEquals(0, a.x, 0);
        s.fly(0, 0, 1, false);
        s.project(false);
        s.enter("b");
        assertEquals(0, s.centerX(), 0);
        assertEquals("b", s.focusedId());
        s.reset();
        s.put("a", "A", 1620, 1148);
        b = s.put("b", "B", 1620, 1148);
        s.project(false);
        s.enter("b");
        assertEquals(b.x, s.centerX(), .01);
    }

    @Test public void fiveWindowsUseThreeAlignedColumnsAndOnlyExplicitReflowClosesGaps() {
        s.viewport(1200, 800);
        for (String id : new String[]{"a", "b", "c", "d", "e"}) s.put(id, id, 1200, 800);
        SpatialCanvasSession.Tile a = s.get("a"), b = s.get("b"), c = s.get("c"), d = s.get("d"), e = s.get("e");
        assertEquals(a.y, c.y, 0);
        assertEquals(a.x, d.x, 0);
        assertEquals(b.x, e.x, 0);
        assertEquals(d.y, e.y, 0);
        s.focus("b");
        s.drag(d, 133, 70, false);
        float offset = d.x;
        s.remove("a");
        s.put("d", "D", 800, 1200);
        assertEquals(offset, d.x, 0);
        b.resize(1400, 1f);
        s.arrangeGrid();
        assertEquals("b", s.focusedId());
        assertSame(b, s.at(s.size() - 1));
        assertEquals(1400, b.edge(), 0);
        assertEquals(785, d.edge(), .1f);
        assertTrue(d.height > d.width);
        assertEquals(0, b.x, 0);
        assertTrue(c.x - b.x > b.edge());
        assertEquals(b.x, e.x, 0);
        assertEquals(b.y, d.y, 0);
        SpatialCanvasSession.Tile next = s.put("f", "F", 800, 1200);
        assertEquals(c.x, next.x, 0);
        assertEquals(e.y, next.y, 0);
    }

    private final SpatialCanvasSession s = new SpatialCanvasSession();

    @Test public void sliceBoundsTrackTheSelectionAndRestoreWithoutMovingTheTile() {
        s.viewport(1500, 1000);
        SpatialCanvasSession.Tile tile = s.put("a", "A", 1600, 800);
        s.drag(tile, 60, 80, false);
        s.project(false);
        float left = tile.left, top = tile.top, edge = tile.edge();
        assertSame(tile, s.put("a", "A", 1600, 800, new CropRegion(.25f, 0f, .75f, 1f)));
        s.project(false);
        assertEquals(edge, tile.edge(), .001f);
        assertEquals(tile.right - tile.left, tile.bottom - tile.top, .001f);
        assertTrue(tile.hit(tile.right - 1, tile.bottom - 1));
        assertFalse(tile.hit(tile.right + 1, tile.bottom - 1));
        s.put("a", "A", 1600, 800, null);
        s.project(false);
        assertEquals(left, tile.left, .001f);
        assertEquals(top, tile.top, .001f);
        assertEquals(edge / 2, tile.height, .001f);
    }

    @Test public void alignedTileRefitsOnPortraitSliceAndLandscapeRestore() {
        s.viewport(1600, 900);
        SpatialCanvasSession.Tile tile = s.put("a", "A", 1600, 800);
        s.align("a", false);
        s.project(false);
        float fullWidth = tile.right - tile.left;
        s.put("a", "A", 1600, 800, new CropRegion(.375f, 0f, .625f, 1f));
        s.project(false);
        assertTrue(tile.top > 0 && tile.bottom < s.height);
        assertEquals(s.height * .83f, tile.bottom - tile.top, .01f);
        s.put("a", "A", 1600, 800, null);
        s.project(false);
        assertEquals(fullWidth, tile.right - tile.left, .01f);
        assertTrue(tile.left > 0 && tile.right < s.width);
    }

    @Test public void sliceChangeLeavesManualCameraAndOtherAlignedTilesAlone() {
        s.viewport(1600, 900);
        s.put("a", "A", 1600, 800);
        s.put("b", "B", 1600, 800);
        s.align("b", false);
        float x = s.centerX(), z = s.zoom();
        s.put("a", "A", 1600, 800, new CropRegion(.375f, 0f, .625f, 1f));
        assertEquals("b", s.focusedId());
        assertEquals(x, s.centerX(), .001f);
        assertEquals(z, s.zoom(), .001f);
        s.gesture(800, 450, 700, 530, .75f);
        x = s.centerX();
        float y = s.centerY();
        z = s.zoom();
        s.put("b", "B", 1600, 800, new CropRegion(.375f, 0f, .625f, 1f));
        assertEquals(x, s.centerX(), .001f);
        assertEquals(y, s.centerY(), .001f);
        assertEquals(z, s.zoom(), .001f);
    }

    @Test public void mapNeedsBothAProjectedViewportAndRoomInsideItsPadding() {
        assertEquals(0f, s.mapScale(180, 120), 0f);
        s.viewport(1400, 1000);
        s.project(false);
        assertEquals(.1f, s.mapScale(140, 120), .0001f);
        assertEquals(0f, s.mapScale(0, 120), 0f);
        assertEquals(0f, s.mapScale(180, -2), 0f);
        s.mapBottom = s.mapTop;
        assertEquals(0f, s.mapScale(180, 120), 0f);
    }
    private void settle() {
        int frames = 0;
        while (s.step(.016)) assertTrue(++frames < 120);
        s.project(false);
    }

    @Test public void temporaryZoomPreservesManualViewAndNeverRestoresClosedTiles() {
        s.viewport(1500, 900);
        s.put("a", "a", 1600, 900);
        s.put("b", "b", 1600, 900);
        s.fly(260, 50, .82f, false);
        s.rememberView(false);
        s.align("b", true);
        settle();
        assertTrue(s.canRestore());
        s.rememberView(true);
        s.remove("b");
        s.viewport(900, 1500);
        assertFalse(s.restoreView(true));
        settle();
        assertEquals("a", s.focusedId());
        assertEquals(260, s.centerX(), .01);
        assertEquals(50, s.centerY(), .01);
        assertEquals(.82, s.zoom(), .001);
        assertEquals(1, s.size());
        assertFalse(s.canRestore());
        s.rememberView(false);
        s.reset();
        assertFalse(s.canRestore());
    }

    @Test public void temporaryZoomRecomputesAutomaticFitOnRotationAndHandlesMissingFocus() {
        s.viewport(1500, 900);
        s.put("a", "a", 1600, 900);
        s.put("b", "b", 900, 1600);
        s.align("a", false);
        s.rememberView(false);
        s.align("b", false);
        s.viewport(900, 1500);
        assertFalse(s.restoreView(false));
        s.project(false);
        assertTrue(s.get("a").hit(450, 750));
        assertEquals(819, s.get("a").right - s.get("a").left, .1);
        s.rememberView(false);
        s.remove("a");
        assertTrue(s.restoreView(false));
        assertNull(s.get("a"));
        assertEquals("b", s.focusedId());
    }

    @Test public void panAndPinchPreserveTheWorldPointEvenWhenClamped() {
        s.viewport(1280, 800);
        float x = s.worldX(226), y = s.worldY(626);
        s.gesture(226, 626, 178, 300, 25);
        assertEquals(SpatialCanvasSession.MAX_ZOOM, s.zoom(), .001);
        assertEquals(x, s.worldX(178), .001);
        assertEquals(y, s.worldY(300), .001);
        s.gesture(178, 300, 400, 500, .0001f);
        assertEquals(SpatialCanvasSession.MIN_ZOOM, s.zoom(), .001);
        assertEquals(x, s.worldX(400), .001);
        assertEquals(y, s.worldY(500), .001);
        s.gesture(0, 0, 1, 1, Float.NaN);
        assertTrue(Float.isFinite(s.centerX()));
    }

    @Test public void prepareNearEdgeButSleepAfterSettlingAndDebounceBirdsEye() {
        s.viewport(1000, 1000);
        s.put("a", "a", 1000, 900);
        s.put("b", "b", 1000, 900);
        assertTrue(s.project(false));
        assertFalse(s.project(false));
        assertTrue(s.isVisible("a"));
        assertFalse(s.active("b"));
        assertTrue(s.project(true));
        assertTrue(s.active("b"));
        assertFalse(s.isVisible("b"));
        assertTrue(s.project(false));
        assertFalse(s.active("b"));
        s.fly(0, 0, .4f, false);
        s.project(false);
        assertTrue(s.isVisible("b"));
        assertFalse(s.active("a"));
        assertFalse(s.active("b"));
        s.fly(0, 0, .5f, false);
        s.project(true);
        assertTrue(s.preview());
        s.fly(0, 0, .6f, false);
        s.project(true);
        assertFalse(s.preview());
        assertTrue(s.active("a"));
    }

    @Test public void dragAndResizeAreCameraRelativeAndKeepAspectAndOrigin() {
        s.viewport(1000, 2000);
        SpatialCanvasSession.Tile a = s.put("a", "a", 810, 1080);
        s.fly(0, 0, 1.25f, false);
        s.project(false);
        float left = a.left, top = a.top;
        s.drag(a, -203, 402, false);
        s.drag(a, 70, 80, true);
        s.project(false);
        assertEquals(left - 203, a.left, .001);
        assertEquals(top + 402, a.top, .001);
        assertEquals(.75, a.width / a.height, .0001);
        s.drag(a, -9999, -9999, true);
        assertTrue(a.width > 0 && a.height > 0);
        assertSame(a, s.put("a", "new", 300, 400));
        assertEquals("new", a.title);
    }

    @Test public void dozensOfAppsReorderRecenterAndRecoverAfterRotation() {
        s.viewport(1800, 1000);
        for (int i = 0; i < 42; i++) s.put("a" + i, "", 2400, 1080);
        s.fitBoard();
        settle();
        assertTrue(s.preview());
        for (int i = 0; i < s.size(); i++) {
            assertTrue(s.at(i).visible);
            assertFalse(s.at(i).active);
        }
        s.align("a37", true);
        settle();
        assertEquals("a37", s.at(41).id);
        assertTrue(s.active("a37"));
        assertFalse(s.active("a0"));
        s.viewport(1000, 1800);
        s.project(false);
        assertTrue(s.get("a37").hit(500, 900));
        assertTrue(s.get("a37").left >= 0 && s.get("a37").right <= 1000);
        s.remove("a37");
        assertNotEquals("a37", s.focusedId());
        assertEquals(41, s.size());
        for (int i = 0; i < s.size(); i++) assertEquals(i, s.at(i).z);
        s.reset();
        s.put("new", "new", 400, 600);
        s.project(false);
        assertTrue(s.active("new"));
    }

    @Test public void birdViewFitsAcrossRotationAndManualPanIsPreserved() {
        s.viewport(1800, 1000);
        for (int i = 0; i < 5; i++) s.put("w" + i, "", 1600, 900);
        s.fitBoard();
        settle();
        s.viewport(1000, 1800);
        s.project(false);
        for (int i = 0; i < s.size(); i++) {
            SpatialCanvasSession.Tile tile = s.at(i);
            assertTrue(tile.left >= 0 && tile.right <= 1000 && tile.top >= 0 && tile.bottom <= 1800);
            assertFalse(tile.active);
        }
        s.gesture(280, 430, 500, 630, 1.1f);
        float x = s.centerX(), y = s.centerY(), zoom = s.zoom();
        s.viewport(1800, 1000);
        assertEquals(x, s.centerX(), .001);
        assertEquals(y, s.centerY(), .001);
        assertEquals(zoom, s.zoom(), .001);
    }

    @Test public void birdViewCanIncludeDistantClusters() {
        s.viewport(1000, 1000);
        s.put("here", "", 1000, 1000);
        s.put("distant", "", 1000, 1000);
        s.place("distant", 55000, -130000);
        s.fitBoard();
        settle();
        assertTrue(s.preview());
        assertTrue(s.isVisible("here") && s.isVisible("distant"));
        assertFalse(s.active("here") || s.active("distant"));
    }

    @Test public void mapDragInsideViewportPreservesHandleAndStaysLinearPastEdge() {
        s.viewport(1400, 1000);
        for (int i = 0; i < 4; i++) s.put("w" + i, "", 1600, 900);
        s.fly(-200, 100, 1f, false);
        s.project(false);
        float scale = s.mapScale(200, 120);
        assertTrue(scale > 0f);
        float originX = 1100f - scale * (s.mapLeft + s.mapRight) * .5f;
        float originY = 100f - scale * (s.mapTop + s.mapBottom) * .5f;

        // Grab inside the viewport rectangle, slightly off its center.
        float startX = originX + (s.centerX() + 180f) * scale;
        float startY = originY + (s.centerY() - 90f) * scale;
        assertTrue(s.beginMapDrag(startX, startY, originX, originY, scale));

        // Drag far beyond the minimap bounds while live projection expands mapRight/mapBottom.
        assertTrue(s.dragMap(startX + 400f, startY - 250f));
        s.project(true);
        assertEquals(-200f + 400f / scale, s.centerX(), .01f);
        assertEquals(100f - 250f / scale, s.centerY(), .01f);
        assertEquals(1f, s.zoom(), .0001f);

        // Continue dragging further without runaway feedback from updated map bounds.
        assertTrue(s.dragMap(startX + 600f, startY - 250f));
        s.project(true);
        assertEquals(-200f + 600f / scale, s.centerX(), .01f);

        // Returning to the starting pointer coordinate returns to the exact starting camera.
        assertTrue(s.dragMap(startX, startY));
        assertEquals(-200f, s.centerX(), .01f);
        assertEquals(100f, s.centerY(), .01f);

        s.endMapDrag();
        assertFalse(s.dragMap(startX + 50f, startY));
    }

    @Test public void mapDragOutsideViewportPansSmoothlyWithoutJumpAndGuardsInvalidState() {
        s.viewport(1400, 1000);
        for (int i = 0; i < 5; i++) s.put("w" + i, "", 1600, 900);
        s.fly(-940, 0, .9f, false);
        s.project(false);
        float scale = s.mapScale(200, 120);
        float originX = 1100f - scale * (s.mapLeft + s.mapRight) * .5f;
        float originY = 100f - scale * (s.mapTop + s.mapBottom) * .5f;

        // Invalid scales or non-finite inputs never arm a drag.
        assertFalse(s.beginMapDrag(1100, 100, originX, originY, 0f));
        assertFalse(s.beginMapDrag(1100, 100, originX, originY, Float.NaN));
        assertFalse(s.dragMap(1120, 100));

        // Starting outside the current viewport frame pans strictly along the drag vector without jumping.
        float startX = originX + 940f * scale;
        float startY = originY + 940f * scale;
        assertTrue(s.beginMapDrag(startX, startY, originX, originY, scale));
        assertTrue(s.dragMap(startX - 30f, startY + 15f));
        assertEquals(-940f - 30f / scale, s.centerX(), .01f);
        assertEquals(0f + 15f / scale, s.centerY(), .01f);
        assertEquals(.9f, s.zoom(), .0001f);
        assertFalse(s.dragMap(Float.NaN, startY));

        // Viewport size changes (e.g. rotation) and reset invalidate any active minimap drag or tap.
        s.viewport(1000, 1400);
        assertFalse(s.dragMap(startX + 40f, startY));
        assertFalse(s.tapMap(startX, startY));
        assertTrue(s.beginMapDrag(startX, startY, originX, originY, scale));
        s.reset();
        assertFalse(s.dragMap(startX + 40f, startY));
        assertFalse(s.tapMap(startX, startY));
    }

    @Test public void mapTapSpringsToFrozenProjectionAndRejectsStaleTouchAfterResize() {
        s.viewport(1400, 1000);
        for (int i = 0; i < 4; i++) s.put("w" + i, "", 1600, 900);
        s.fly(-300, -100, .8f, false);
        s.project(false);
        float scale = s.mapScale(200, 120);
        float originX = 1100f - scale * (s.mapLeft + s.mapRight) * .5f;
        float originY = 100f - scale * (s.mapTop + s.mapBottom) * .5f;

        // Normal tap: DOWN freezes projection, UP springs smoothly to tapped world coordinate.
        float tapX = originX + 520f * scale;
        float tapY = originY + 310f * scale;
        assertTrue(s.beginMapDrag(tapX, tapY, originX, originY, scale));
        assertTrue(s.tapMap(tapX, tapY));
        s.endMapDrag();
        settle();
        assertEquals(520f, s.centerX(), .1f);
        assertEquals(310f, s.centerY(), .1f);
        assertEquals(.8f, s.zoom(), .0001f);

        // Stale tap across orientation/size change: DOWN -> viewport resize -> UP must not jump.
        assertTrue(s.beginMapDrag(tapX - 80f, tapY - 40f, originX, originY, scale));
        s.viewport(1000, 1400);
        assertFalse(s.tapMap(tapX - 80f, tapY - 40f));
        assertEquals(520f, s.centerX(), .1f);
        assertEquals(310f, s.centerY(), .1f);
    }

    @Test public void replacingFocusedTileRetainsLocationAndFocus() {
        s.viewport(1920, 1180);
        var tile = s.put("a", "A", 1620, 1148);
        s.enter("a");
        float x = tile.x, y = tile.y;
        s.replaceWindow("a", "b");
        assertSame(tile, s.get("b"));
        assertNull(s.get("a"));
        assertEquals("b", s.focusedId());
        assertEquals(x, tile.x, 0f);
        assertEquals(y, tile.y, 0f);
    }
}
