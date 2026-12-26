package cn.paperfly.workbench;

import cn.paperfly.workbench.model.CropRegion;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class SliceGeometryTest {
    private static final float EPS = .0001f;

    @Test public void invalidSavedBoundsFailClosed() {
        assertThrows(IllegalArgumentException.class, () -> new CropRegion(0, 0, Float.NaN, 1));
        assertThrows(IllegalArgumentException.class, () -> new CropRegion(0, 0, 1, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new CropRegion(0, 0, 1.1f, 1));
        assertThrows(IllegalArgumentException.class, () -> new CropRegion(.5f, 0, .5f, 1));
        assertThrows(IllegalArgumentException.class, () -> new CropRegion(0, .6f, 1, .3f));
        assertThrows(IllegalArgumentException.class, () -> new CropRegion(-.01f, 0, 1, 1));
    }

    @Test public void inverseTouchMatchesCropAndRejectsLetterbox() {
        CropRegion region = new CropRegion(.1f, .2f, .9f, .425f);
        SliceGeometry.Transform frame = new SliceGeometry.Transform(region);
        assertTrue(frame.update(1000, 2000, 500, 1000));
        // A 16:9 video inside a portrait tile.
        assertEquals(0, frame.left);
        assertEquals(1000, frame.right);
        assertEquals(562.5f, frame.bottom - frame.top, 1f);
        assertFalse(frame.contains(20, 60));
        assertTrue(frame.contains(500, 1000));
        assertFalse(frame.contains(100, frame.bottom));
        assertEquals(500f, (500 - frame.translateX) / frame.scaleX, EPS);
        assertEquals(625f, (1000 - frame.translateY) / frame.scaleY, EPS);
        assertEquals(401f, (frame.top - frame.translateY) / frame.scaleY, .5f);
        assertFalse(frame.update(1000, 2000, 250, 500));
        assertTrue(frame.update(1000, 2000, 1300, 500));
        assertEquals(0, frame.top);
        assertTrue(frame.left > 0);
        assertEquals(frame.scaleX * 1300 / 1000, frame.scaleY * 500 / 2000, EPS);
    }

    @Test public void thinStatusStripDoesNotLoseItsEndsToTheEdgeInset() {
        SliceGeometry.Transform strip = new SliceGeometry.Transform(new CropRegion(0f, .1f, 1f, .15f));
        strip.update(2000,1000,1000,500);
        assertEquals(2f, (strip.left - strip.translateX) / strip.scaleX, EPS);
        assertEquals(101f, (strip.top - strip.translateY) / strip.scaleY, .5f);
    }

    @Test public void handlesStayOnTheChosenSideAndMovementClampsWithoutSqueezing() {
        CropRegion box = new CropRegion(.2f, .3f, .6f, .8f);
        assertEquals(SliceGeometry.LEFT, SliceGeometry.hit(box, .19f, .5f, .03f, .03f));
        assertEquals(SliceGeometry.TOP | SliceGeometry.RIGHT, SliceGeometry.hit(box, .6f, .3f, .03f, .03f));
        assertEquals(SliceGeometry.DRAW, SliceGeometry.hit(box, .7f, .3f, .03f, .03f));
        assertEquals(SliceGeometry.MOVE, SliceGeometry.hit(box, .4f, .55f, .03f, .03f));
        CropRegion right = SliceGeometry.drag(box, SliceGeometry.RIGHT, .6f, .5f, .7f, .6f, 0);
        assertEquals(.7f, right.right, EPS);
        assertEquals(box.top, right.top, EPS);
        assertEquals(box.left, right.left, EPS);
        CropRegion moved = SliceGeometry.drag(box, SliceGeometry.MOVE, .4f, .5f, 1, 1, 0);
        assertEquals(.6f, moved.left, EPS);
        assertEquals(.5f, moved.top, EPS);
        assertEquals(1, moved.bottom, EPS);
        CropRegion reverse = SliceGeometry.drag(box, SliceGeometry.DRAW, .8f, .9f, .1f, .1f, 0);
        assertEquals(.1f, reverse.left, EPS);
        assertEquals(.8f, reverse.right, EPS);
    }

    @Test public void ratioLockAndPinchSurviveExtremeAspectRatiosAndEdges() {
        Random random = new Random(17);
        for (float canvas : new float[]{.1f, .6f, 1f, 2f, 10f}) {
            for (float ratio : new float[]{1, 4f / 3, 16f / 9}) {
                CropRegion r = SliceGeometry.fit(SliceGeometry.DEFAULT, ratio / canvas);
                for (int i = 0; i < 100; i++) {
                    r = SliceGeometry.drag(r, 1 << random.nextInt(6), .3f, .5f,
                            random.nextFloat(), random.nextFloat(), ratio / canvas);
                    r = SliceGeometry.pinch(r, random.nextFloat(), random.nextFloat(), random.nextFloat() * 3);
                    assertEquals(ratio, canvas * (r.right - r.left) / (r.bottom - r.top), EPS);
                }
            }
        }
    }

    @Test public void videoLayerWinsOverOverlappingControls() {
        int[] layers = {0,0,0,1000,1000, 0,450,100,550,300, 1,50,0,950,500};
        assertEquals(new CropRegion(.05f, 0, .95f, .5f), SliceSnap.layerAt(layers,1000,1000,.5f,.2f));
        assertNull(SliceSnap.layerAt(layers, 1000,1000,.5f,.8f));
        assertNull(SliceSnap.layerAt(new int[]{1,-10,0,950,450}, 1000,1000,.5f,.2f));
        assertNull(SliceSnap.layerAt(null, 1000,1000,.5f,.2f));
    }

    @Test public void imageFallbackOnlyPullsTheEditedEdgeAndFindsSolidBarsOnTap() {
        int[] pixels = new int[200 * 160];
        Arrays.fill(pixels, 200 * 20, 200 * 120, 0xffa48e32);
        SliceSnap snap = new SliceSnap(pixels, 200, 160);
        CropRegion near = new CropRegion(.1f, .14f, .8f, .74f);
        CropRegion adjusted = snap.release(near, SliceGeometry.BOTTOM, .5f, .74f, false);
        assertEquals(.75f, adjusted.bottom, EPS);
        assertEquals(near.top, adjusted.top, EPS);
        assertEquals(new CropRegion(0, .125f, 1, .75f), snap.release(near, 0, .5f, .4f, true));
        Arrays.fill(pixels, 0xffa48e32);
        assertEquals(near, snap.release(near, 0, .5f, .4f, true));
        for (int i = 0; i < 160; i++) pixels[i * 200 + 20] = 0xff111111;
        assertEquals(.1f, snap.release(new CropRegion(.09f,.2f,.9f,.8f),
                SliceGeometry.LEFT,.09f,.5f,false).left, EPS);
    }
}
