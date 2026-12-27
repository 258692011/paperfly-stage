package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.OneStepTheme;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class OneStepLayoutTest {
    @Test public void landscapeNativeCanvasReachesOuterEdgeAndBottomOnEitherSide() {
        for (boolean sideLeft : new boolean[]{false, true}) {
            for (int slots : new int[]{3, 4}) {
                OneStepLayout layout = new OneStepLayout(2400, 1005, 2.625f, false, sideLeft, slots, 0);
                StageLayout.Bounds pane = layout.primaryCanvasBounds();
                StageLayout.Bounds nativePane = StageLayout.fitCanvasAtNativeScale(pane,
                        ((int) pane.width()) & ~1, ((int) pane.height()) & ~1);
                if (sideLeft) assertEquals(2400, nativePane.right, 0f);
                else assertEquals(0, nativePane.left, 0f);
                assertEquals(1005, nativePane.bottom, 0f);
                assertEquals(1005, layout.sideSlotBounds(slots - 1).bottom, 0f);
            }
        }
    }

    @Test public void retainedSidePreviewKeepsEveryEdgeWhenRotationChangesItsSlot() {
        StageLayout.CoverCrop result = new StageLayout.CoverCrop();
        for (int count = 3; count <= 5; count++) {
            for (boolean left : new boolean[]{true, false}) {
                for (int width : new int[]{1600, 1000}) {
                    OneStepLayout layout = new OneStepLayout(width, 2600 - width, 1.25f, false, left, count, 0);
                    StageLayout.Bounds slot = layout.sideSlotBounds(count - 1);
                    int cw = width == 1600 ? 800 : 1280;
                    int ch = width == 1600 ? 1380 : 840;
                    OneStepLayout.fitSidePreview(slot.width(), slot.height(), cw, ch, result);
                    assertFalse(result.opaque);
                    assertEquals(slot.width() * result.scaleX / cw, slot.height() * result.scaleY / ch, .0001f);
                    assertTrue(result.translateX >= 0 && result.translateY >= 0);
                    assertEquals(cw, 2 * result.translateX + cw * result.scaleX, .001f);
                    assertEquals(ch, 2 * result.translateY + ch * result.scaleY, .001f);
                    assertEquals(layout.primaryBounds().bottom, slot.bottom, .001f);
                }
            }
        }
        OneStepLayout.fitSidePreview(400, 250, 1600, 1000, result);
        assertTrue(result.isIdentity());
    }

    @Test public void allCraftThemesHaveAnUnambiguousStoredName() {
        for (OneStepCraftUi.Theme theme : OneStepCraftUi.Theme.values())
            assertSame(theme, OneStepCraftUi.Theme.valueOf(OneStepTheme.valueOf(theme.name()).name()));
        assertEquals(OneStepCraftUi.Theme.values().length, OneStepTheme.values().length);
    }

    @Test public void splitHandleIsCenteredInThePresentedGapAcrossBothOrientations() {
        for (int width : new int[]{1800, 2560}) for (boolean left : new boolean[]{true, false}) {
            OneStepLayout layout = new OneStepLayout(width, 4360 - width, 2, false, left, 3, 0);
            StageLayout.Bounds area = layout.primaryBounds(1f);
            int gap = 2 * OneStepLayout.SLOT_GAP_DP;
            List<Float> weights = List.of(.7f, .3f);
            for (int axis = 0; axis <= 2; axis++) {
                boolean across = PaneLayout.horizontal(area, axis);
                StageLayout.Bounds a = PaneLayout.member(area, 0, weights, axis, gap);
                StageLayout.Bounds b = PaneLayout.member(area, 1, weights, axis, gap);
                float center = PaneLayout.divider(area, weights, 0, across, gap);
                assertEquals(across ? a.right : a.bottom, center - gap / 2f, .01f);
                assertEquals(across ? b.left : b.top, center + gap / 2f, .01f);
                assertEquals(axis == 1 || axis == 0 && width > 1800, across);
            }
        }
    }

    @Test public void tabletLandscapeUsesCompactSingleRowHeaderAndAspectLockedThreeToFiveSideSlots() {
        OneStepLayout layout = new OneStepLayout(2560, 1600, 2f, false, false, 3, 0);
        assertEquals(OneStepLayout.FormFactor.TABLET_LANDSCAPE, layout.formFactor());
        assertTrue(layout.compactHeader());
        assertFalse(layout.sideLeft());
        assertEquals(3, layout.sideSlotCount());
        assertEquals(5, layout.maxSideSlots());
        assertBounds(layout.headerBounds(), 0, 0, 2560, 92);
        // Content area owns > 94% of landscape height!
        assertTrue(layout.primaryBounds().height() / 1600f > 0.94f);
        assertEquals(0f, layout.primaryBounds().left, 0f);
        assertEquals(92f, layout.primaryBounds().top, 0f);
        assertEquals(1600f, layout.primaryBounds().bottom, 0f);
        assertEquals(2560f, layout.sideColumnBounds().right, 0f);
        assertEquals(3, layout.sideSlotBounds().size());
        assertEquals(92f, layout.sideSlotBounds(0).top, 0f);
        assertEquals(1600f, layout.sideSlotBounds(2).bottom, 0f);

        // Primary and every side slot match aspect ratio within 1% for 3, 4 and 5 slots.
        for (int n : new int[]{3, 4, 5}) {
            OneStepLayout l = new OneStepLayout(2560, 1600, 2f, false, false, n, 0);
            float primaryAspect = l.primaryBounds().width() / l.primaryBounds().height();
            float sideAspect = l.sideSlotBounds(0).width() / l.sideSlotBounds(0).height();
            assertEquals("Aspect ratio locked for N=" + n, primaryAspect, sideAspect, 0.02f);
        }

        // More slots narrow the side column proportionally, enlarging the primary window.
        OneStepLayout three = new OneStepLayout(2560, 1600, 2f, false, false, 3, 0);
        OneStepLayout four = new OneStepLayout(2560, 1600, 2f, false, false, 4, 0);
        OneStepLayout five = new OneStepLayout(2560, 1600, 2f, false, false, 5, 0);
        assertTrue(five.primaryBounds().width() > four.primaryBounds().width());
        assertTrue(four.primaryBounds().width() > three.primaryBounds().width());

        OneStepLayout clampedMax = new OneStepLayout(2560, 1600, 2f, false, false, 99, 0);
        assertEquals(5, clampedMax.sideSlotCount());
        assertEquals(5, clampedMax.sideSlotBounds().size());

        OneStepLayout clampedMin = new OneStepLayout(2560, 1600, 2f, false, false, 1, 0);
        assertEquals(3, clampedMin.sideSlotCount());
    }

    @Test public void portraitClampsToFourSlotsMatchesAspectAndMirrorsLeftRightCleanly() {
        OneStepLayout rightSide = new OneStepLayout(1080, 2400, 2.5f, false, false, 3, 0);
        OneStepLayout leftSide = new OneStepLayout(1080, 2400, 2.5f, false, true, 3, 0);
        assertEquals(OneStepLayout.FormFactor.PHONE_PORTRAIT, rightSide.formFactor());
        assertFalse(rightSide.compactHeader());
        assertEquals(4, rightSide.maxSideSlots());
        assertEquals(195f, rightSide.headerBounds().height(), 0f);
        assertBounds(leftSide.primaryBounds(),
                1080 - rightSide.primaryBounds().right, rightSide.primaryBounds().top,
                1080 - rightSide.primaryBounds().left, rightSide.primaryBounds().bottom);
        assertBounds(leftSide.sideColumnBounds(),
                1080 - rightSide.sideColumnBounds().right, rightSide.sideColumnBounds().top,
                1080 - rightSide.sideColumnBounds().left, rightSide.sideColumnBounds().bottom);

        for (int n : new int[]{3, 4}) {
            OneStepLayout phone = new OneStepLayout(1080, 2400, 2.5f, false, false, n, 0);
            float primaryAspect = phone.primaryBounds().width() / phone.primaryBounds().height();
            float sideAspect = phone.sideSlotBounds(0).width() / phone.sideSlotBounds(0).height();
            assertEquals("Phone portrait aspect locked for N=" + n, primaryAspect, sideAspect, 0.01f);
        }

        OneStepLayout clampedPhone = new OneStepLayout(1080, 2400, 2.5f, false, false, 5, 0);
        assertEquals(4, clampedPhone.sideSlotCount());
        assertTrue(clampedPhone.matches(1080, 2400, 2.5f, false, false, 5, 0, 0));
    }

    @Test public void openProgressAndCollapsedEdgeHandleStayWithinBounds() {
        OneStepLayout layout = new OneStepLayout(2400, 1600, 2f, false, false, 4, 0);
        assertBounds(layout.primaryBounds(0f), 0, 0, 2400, 1600);
        assertBounds(layout.primaryBounds(1f),
                layout.primaryBounds().left, layout.primaryBounds().top,
                layout.primaryBounds().right, layout.primaryBounds().bottom);
        StageLayout.Bounds mid = layout.primaryBounds(0.5f);
        assertEquals(layout.headerBounds().bottom * 0.5f, mid.top, 0.01f);

        StageLayout.Bounds hiddenSide = layout.sideSlotBounds(0, 0f);
        assertEquals(2400f, hiddenSide.left, 0.01f);
        StageLayout.Bounds visibleSide = layout.sideSlotBounds(0, 1f);
        assertEquals(layout.sideColumnBounds().left, visibleSide.left, 0.01f);

        StageLayout.Bounds handle = layout.edgeHandleBounds();
        assertEquals(2400f, handle.right, 0.01f);
        assertTrue(handle.width() > 0 && handle.height() <= 196 * 2f);
        assertEquals(1, layout.gestureExclusionBounds(true).size());
        assertEquals(handle.top, layout.gestureExclusionBounds(true).get(0).top, 0.01f);

        OneStepLayout leftLayout = new OneStepLayout(2400, 1600, 2f, false, true, 4, 0);
        assertEquals(0f, leftLayout.edgeHandleBounds().left, 0.01f);
    }

    @Test public void validScenesNeverProduceOverlappingPrimaryAndSideSlots() {
        for (int[] scene : new int[][] {{0, 0}, {3200, 2136}, {2136, 3200}, {1080, 2400}, {2400, 1080}}) {
            for (boolean sideLeft : new boolean[] {false, true}) {
                for (int slots : new int[] {3, 4, 5, 6}) {
                    OneStepLayout layout = new OneStepLayout(scene[0], scene[1], 2f, false, sideLeft, slots, 0);
                    StageLayout.Bounds primary = layout.primaryBounds();
                    List<StageLayout.Bounds> side = layout.sideSlotBounds();
                    assertEquals(layout.sideSlotCount(), side.size());
                    for (int i = 0; i < side.size(); i++) {
                        assertFalse(overlaps(primary, side.get(i)));
                        if (i > 0) assertFalse(overlaps(side.get(i - 1), side.get(i)));
                    }
                }
            }
        }
    }

    @Test public void aspectRatioStaysLockedAcrossNarrowUltrawideAnd600dpBoundaries() {
        int[][] scenes = new int[][] {
                {640, 1440},   // 320x720dp narrow phone @ 2.0
                {1198, 1920},  // 599x960dp just below tablet threshold @ 2.0
                {1200, 1920},  // 600x960dp tablet portrait boundary @ 2.0
                {3840, 1600},  // 1920x800dp ultrawide @ 2.0
                {2400, 1080},  // 960x432dp phone landscape @ 2.5
        };
        float[] densities = new float[] {2f, 2f, 2f, 2f, 2.5f};
        for (int s = 0; s < scenes.length; s++) {
            int w = scenes[s][0], h = scenes[s][1];
            float d = densities[s];
            for (int slots : new int[] {3, 4, 5}) {
                OneStepLayout layout = new OneStepLayout(w, h, d, false, false, slots, 0);
                float primaryAspect = layout.primaryBounds().width() / layout.primaryBounds().height();
                for (int i = 0; i < layout.sideSlotCount(); i++) {
                    StageLayout.Bounds slot = layout.sideSlotBounds(i);
                    float sideAspect = slot.width() / slot.height();
                    float relErr = Math.abs(sideAspect - primaryAspect) / primaryAspect;
                    assertTrue("Relative aspect error too high (" + relErr + ") for "
                            + w + "x" + h + "@" + d + " slots=" + slots, relErr < 0.015f);
                }
            }
        }
    }

    @Test public void ratioSummaryMatchesSlotCount() {
        assertEquals("75:25", OneStepLayout.ratioSummary(3));
        assertEquals("80:20", OneStepLayout.ratioSummary(4));
        assertEquals("83:17", OneStepLayout.ratioSummary(5));
    }

    @Test public void fullscreenCameraClearanceMovesControlsAndPanesTogether() {
        for (boolean left : new boolean[]{false, true}) {
            OneStepLayout open = new OneStepLayout(1280, 2772, 3.25f, true, left, 4, 0, 0, 152);
            assertEquals(152, open.headerInset());
            assertBounds(open.headerBounds(), 0, 0, 1280, 406);
            assertEquals(406, open.primaryCanvasBounds().top, 0f);
            assertEquals(406, open.sideSlotBounds(0).top, 0f);
            assertEquals(2772, open.sideSlotBounds(3).bottom, 0f);
            assertBounds(open.primaryBounds(0), 0, 0, 1280, 2772);
            assertTrue(open.matches(1280, 2772, 3.25f, true, left, 4, 0, 152));
            assertFalse(open.matches(1280, 2772, 3.25f, true, left, 4, 0, 0));
            OneStepLayout pinned = new OneStepLayout(1280, 2772, 3.25f, true, left, 4, 0, .5f, 152);
            assertEquals(406, pinned.videoBounds(1).top, 0f);
            assertTrue(pinned.primaryBounds().top > pinned.videoBounds(1).bottom);
        }
    }

    @Test public void normalSceneDoesNotCountCameraInsetTwice() {
        OneStepLayout normal = new OneStepLayout(1280, 2554, 3.25f, false, false, 4, 0, 0, 152);
        assertEquals(0, normal.headerInset());
        assertEquals(254, normal.primaryBounds().top, 0f);
        assertTrue(normal.matches(1280, 2554, 3.25f, false, false, 4, 0, 152));
    }

    @Test public void rejectsInvalidDimensionsAndMatchesChecksAllFields() {
        assertThrows(IllegalArgumentException.class,
                () -> new OneStepLayout(-1, 800, 2f, false, false, 3, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new OneStepLayout(1000, 800, 0f, false, false, 3, 0));
        OneStepLayout layout = new OneStepLayout(2400, 1600, 2f, false, false, 3, 0);
        assertTrue(layout.matches(2400, 1600, 2f, false, false, 3, 0, 0));
        assertFalse(layout.matches(2400, 1600, 2f, false, true, 3, 0, 0));
        assertFalse(layout.matches(2400, 1600, 2f, false, false, 4, 0, 0));
    }

    private static boolean overlaps(StageLayout.Bounds first, StageLayout.Bounds second) {
        return Math.max(first.left, second.left) < Math.min(first.right, second.right)
                && Math.max(first.top, second.top) < Math.min(first.bottom, second.bottom);
    }

    private static void assertBounds(StageLayout.Bounds bounds, float left, float top, float right, float bottom) {
        assertEquals(left, bounds.left, 0.01f);
        assertEquals(top, bounds.top, 0.01f);
        assertEquals(right, bounds.right, 0.01f);
        assertEquals(bottom, bounds.bottom, 0.01f);
    }
}
