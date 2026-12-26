package cn.paperfly.workbench;

import cn.paperfly.workbench.model.CropRegion;
import org.junit.Test;

import static org.junit.Assert.*;

public final class OneStepVideoTest {
    @Test public void pinUsesOriginalPlayerCoordinatesAndFocusDoesNotMoveIt() {
        OneStepVideo video = new OneStepVideo();
        assertFalse(video.owns(-1));
        video.pin(22, 800, 1800);
        assertEquals(new CropRegion(0, 0, 1, .25f), video.region());
        assertEquals(9f / 16, video.heightRatio(), .001f);
        video.focus(true);
        video.resize(.3f);
        assertTrue(video.focused());
        assertTrue(video.owns(22));
        assertEquals(.25f, video.region().bottom, 0);
        video.frame(new CropRegion(.1f, .3f, .9f, .5f), 800, 1800);
        assertEquals(9f / 16, video.heightRatio(), .001f);
        video.clear();
        video.focus(true);
        video.resize(.4f);
        assertFalse(video.active());
        assertFalse(video.focused());
        assertNull(video.region());
        assertEquals(0f, video.heightRatio(), 0f);
    }

    @Test public void resumedAndExternallySelectedVideoOnlyTakesFocusFromLowerCard() {
        OneStepVideo video = new OneStepVideo();
        StageSlots slots = new StageSlots();
        slots.add(10);
        slots.add(20);
        video.pin(20, 800, 1800);
        StageSelection selection = new StageSelection();
        StageSelection.Request request = selection.beginResume(20, null);
        assertTrue(selection.finishResume(request));
        assertTrue(video.focusIfPinned(20));
        assertTrue(video.focused());
        video.focus(false);
        if (!video.focusIfPinned(20)) slots.select(20);
        assertEquals(10, slots.primary());
        assertTrue(video.focused());
        assertFalse(video.focusIfPinned(10));
        video.clear();
        assertFalse(video.focusIfPinned(20));
    }

    @Test public void widePlayerFitsWithoutLosingEdgesAndLetterboxesRejectTouch() {
        OneStepVideo video = new OneStepVideo();
        video.pin(9, 1920, 900);
        assertEquals(OneStepVideo.FULL, video.region());
        SliceGeometry.Transform tx = new SliceGeometry.Transform(video.region());
        tx.update(1920, 900, 800, 200);
        assertFalse(tx.contains(0, 450));
        assertTrue(tx.contains(960, 450));
        assertEquals(960, (960 - tx.translateX) / tx.scaleX, .1);
        assertEquals(450, (450 - tx.translateY) / tx.scaleY, .1);
    }

    @Test public void selectedRegionUsesItsOwnCentreForInputEvenWhenHeightChanges() {
        SliceGeometry.Transform tx = new SliceGeometry.Transform(new CropRegion(.1f, .1f, .9f, .3f));
        for (int height : new int[]{400, 250, 720}) {
            tx.update(800, 1800, 900, height);
            assertEquals(360f, (900 - tx.translateY) / tx.scaleY, .1f);
            assertEquals(400f, (400 - tx.translateX) / tx.scaleX, .1f);
        }
    }

    @Test public void pinnedCardDoesNotUseASideSlotOrLeaveAHole() {
        for (int pin = -1; pin <= 5; pin++) {
            int visible = 0;
            for (int slot = 0; slot <= 5; slot++) {
                int mapped = OneStepVideo.visibleSlot(slot, pin);
                if (slot == pin) assertEquals(-1, mapped);
                else if (slot == 0) assertEquals(0, mapped);
                else assertEquals(++visible, mapped);
            }
        }
    }

    @Test public void shortLandscapeSupportsDraggingAndBothTapHeights() {
        for (int dp : new int[]{320, 360}) for (int density : new int[]{1, 3}) {
            int width = (dp == 320 ? 720 : 780) * density;
            int height = dp * density;
            OneStepLayout expanded = new OneStepLayout(width, height, density, false, false, 3, 0, 9f / 16);
            int min = expanded.videoHeight(.01f), max = expanded.videoHeight(1);
            assertTrue(max - min > 20 * density);
            assertEquals(max - 10 * density, expanded.videoHeight((float) (max - 10 * density) / width));
            assertEquals(min + 10 * density, expanded.videoHeight((float) (min + 10 * density) / width));
            OneStepLayout compact = new OneStepLayout(width, height, density, false, false, 3, 0,
                    expanded.toggledVideoRatio());
            assertEquals(min, compact.videoBounds(1).height(), 0);
            assertEquals(max, compact.videoHeight(compact.toggledVideoRatio()));
            assertTrue(compact.primaryBounds().height() > expanded.primaryBounds().height());
        }
    }

    @Test public void cancelRestoresCommittedGeometryWithoutResizingTheCanvas() {
        OneStepVideo video = new OneStepVideo();
        video.pin(1, 800, 1800);
        OneStepLayout before = new OneStepLayout(1080, 2340, 3, false, false, 3, 0, video.heightRatio());
        video.preview(.27f);
        assertEquals(.27f, video.heightRatio(), 0);
        assertEquals(9f / 16, video.canvasRatio(), 0);
        assertTrue(video.cancelPreview());
        assertFalse(video.cancelPreview());
        OneStepLayout after = new OneStepLayout(1080, 2340, 3, false, false, 3, 0, video.heightRatio());
        assertEquals(before.primaryBounds().top, after.primaryBounds().top, 0);
        assertEquals(before.sideSlotBounds(2).height(), after.sideSlotBounds(2).height(), 0);
        video.preview(.32f);
        video.resize(.35f);
        assertFalse(video.cancelPreview());
        assertEquals(.35f, video.canvasRatio(), 0);
    }

    @Test public void lowerTaskReopenFailureOrReselectionDoesNotOwnThePin() {
        OneStepVideo video = new OneStepVideo();
        StageSelection lower = new StageSelection();
        video.pin(1, 800, 1800);
        // The lower app can be recovered as a plain selection, with no gesture to replay.
        StageSelection.Request paused = lower.beginResume(2, null);
        assertTrue(lower.canRecoverPaused(2));
        lower.awaitOpen(2, null);
        assertFalse(lower.finishResume(paused));
        assertNull(lower.takeOpened(2).after);
        assertTrue(video.owns(1));
        lower.awaitOpen(2, null);
        lower.openFailed(2, false);
        assertFalse(lower.awaitingOpen());
        assertTrue(video.owns(1));
        lower.awaitOpen(2, null);
        StageSelection.Request replacement = lower.beginResume(3, null);
        assertNull(lower.takeOpened(2));
        assertTrue(lower.finishResume(replacement));
        assertTrue(video.owns(1));
    }

    @Test public void barAndWindowRowsStaySeparateWithRotationCollapseAndFullscreen() {
        for (boolean left : new boolean[]{true, false})
            for (boolean full : new boolean[]{true, false})
                for (int width : new int[]{1080, 2340})
                    for (float ratio : new float[]{.01f, .5625f, 3f}) {
                        int height = 3420 - width;
                        OneStepLayout layout = new OneStepLayout(width, height, 3f, full, left, 4, 0, ratio);
                        for (float progress : new float[]{0, .4f, 1f}) {
                            StageLayout.Bounds strip = layout.videoBounds(progress);
                            assertEquals(width, strip.width(), 0);
                            assertTrue(strip.height() > 0);
                            assertEquals(strip.bottom + 3 * OneStepVideo.BAR_DP, layout.primaryBounds(progress).top, .01);
                            assertTrue(layout.primaryBounds(progress).height() > 0);
                            assertTrue(layout.sideSlotBounds(0, progress).top >= layout.primaryBounds(progress).top);
                        }
                        assertEquals(layout.primaryBounds().top, layout.sideColumnBounds().top, .01);
                        assertEquals(height, layout.sideSlotBounds(3).bottom, .01);
                    }
    }
}
