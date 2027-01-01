package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class HyperRibbonSessionTest {

    private static final float W = 3200f;
    private static final float H = 2136f;
    private static final float D = 2.75f;

    @Test public void replaceInPairPreservesCustomRatioFocusAndCachedGeometry() {
        HyperRibbonSession s = new HyperRibbonSession();
        s.sync(Arrays.asList("a", "b"), true);
        assertTrue(s.setWindowWidth("a", 2f / 3));
        s.focus("a");
        HyperRibbonSession.LayoutSnapshot before = s.layout(W, H, D, false);
        assertFalse(s.replaceWindow("a", "b"));
        assertFalse(s.replaceWindow("gone", "c"));
        assertSame(before, s.layout(W, H, D, false));
        assertTrue(s.replaceWindow("a", "c"));
        assertFalse(s.sync(Arrays.asList("b", "c"), true));
        HyperRibbonSession.LayoutSnapshot after = s.layout(W, H, D, false);
        assertEquals(Arrays.asList("c", "b"), after.order);
        assertEquals("c", s.focusedWindowId());
        assertNull(after.boundsOf("a"));
        assertEquals(before.boundsOf("a").width(), after.boundsOf("c").width(), 0f);
        assertEquals(before.boundsOf("b").left, after.boundsOf("b").left, 0f);
    }

    @Test public void replacementFollowsReorderedPaneThroughZoomAndRestore() {
        HyperRibbonSession s = new HyperRibbonSession();
        s.sync(Arrays.asList("a", "b", "c", "d"), true);
        s.moveToIndex("c", 1);
        s.setWindowWidth("c", HyperRibbonSession.PRESET_WIDE);
        s.setScrollX(200, W, H, D, false);
        s.focus("c");
        HyperRibbonSession.LayoutSnapshot before = s.layout(W, H, D, false);
        assertTrue(s.enlarge("c", s.position(before, "c")));
        assertTrue(s.replaceWindow("c", "new"));
        assertTrue(s.enlarged());
        assertTrue(s.layout(W, H, D, false).isOnScreen("new"));
        assertTrue(s.restore(W, H, D, false));
        assertEquals(Arrays.asList("a", "new", "b", "d"), s.order());
        assertEquals("new", s.focusedWindowId());
        assertEquals(HyperRibbonSession.PRESET_WIDE, s.widthFraction("new"), 0f);
        assertEquals(before.scrollX, s.layout(W, H, D, false).scrollX, .01f);
    }

    @Test public void replacingEnlargedPaneRestoresFocusToTheOtherPane() {
        HyperRibbonSession s = new HyperRibbonSession();
        s.sync(Arrays.asList("a", "b"), true);
        s.focus("b");
        HyperRibbonSession.Position origin = s.position(s.layout(H, W, D, true), "b");
        assertTrue(s.enlarge("a", origin));
        assertTrue(s.replaceWindow("a", "c"));
        assertEquals("c", s.focusedWindowId());
        assertTrue(s.restore(H, W, D, true));
        assertEquals(Arrays.asList("c", "b"), s.order());
        assertEquals("b", s.focusedWindowId());
    }

    @Test public void pairGripUsesTheLogicalSeamForLetterboxedContentAndFollowsMovingEdges() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot pair = session.layout(W, H, D, false);
        HyperRibbonSession.DividerHandle handle = pair.handles.get(0);
        float gap = pair.gapPx;
        StageLayout.Bounds left = StageLayout.fitPortraitCanvas(pair.boundsOf("a"), 960, 1920, true);
        StageLayout.Bounds right = pair.boundsOf("b");
        assertTrue(right.left - left.right > gap + 3f);
        assertEquals(1600f, handle.pairGripX(left.right, right.left, gap), 0f);
        assertEquals(1600f, handle.pairGripX(1594.25f, 1840f, gap), 0f);
        assertEquals(1600f, handle.pairGripX(1260f, 1900f, gap), 0f);
        assertEquals(1710f, handle.pairGripX(1703f, 1717f, gap), 0f);
        assertTrue(Float.isNaN(handle.pairGripX(Float.NaN, right.left, gap)));
        assertTrue(Float.isNaN(handle.pairGripX(1900f, 1180f, gap)));
        assertTrue(Float.isNaN(handle.pairGripX(1830f, 2020f, gap)));
    }

    @Test public void fourPaneDividerRevealsThePeekInBothDirectionsAndPreservesInnerMenus() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c", "d"), true);
        for (boolean full : new boolean[]{false, true}) {
            HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, full);
            assertNull(start.dividerPeekTarget("b", "c", start.handles.get(2).screenX));
            String right = start.dividerPeekTarget("c", "d", start.boundsOf("d").left + 18);
            assertEquals("d", right);
            assertTrue(session.scrollToReveal(right, W, H, D, full));
            HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, full);
            assertNull(end.dividerPeekTarget("c", "d", end.handles.get(3).screenX));
            String left = end.dividerPeekTarget("a", "b", end.boundsOf("a").right - 18);
            assertEquals("a", left);
            assertTrue(session.scrollToReveal(left, W, H, D, full));
            assertEquals(start.scrollX, session.layout(W, H, D, full).scrollX, .01f);
        }
    }

    @Test public void dividerBetweenTwoClippedWindowsRespectsThePressedSide() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c", "d"), false);
        session.setWindowWidth("a", HyperRibbonSession.PRESET_WIDE);
        session.setWindowWidth("b", HyperRibbonSession.PRESET_WIDE);
        HyperRibbonSession.LayoutSnapshot start = session.layout(H, W, D, false);
        session.setScrollX(start.handles.get(1).screenX - H / 2, H, W, D, false);
        HyperRibbonSession.LayoutSnapshot snap = session.layout(H, W, D, false);
        assertEquals("a", snap.dividerPeekTarget("a", "b", H / 2 - 1));
        assertEquals("b", snap.dividerPeekTarget("a", "b", H / 2 + 1));
        assertNull(snap.dividerPeekTarget("c", "d", H));
    }

    @Test public void temporaryZoomPreservesWidthsFocusAndProportionalScrollAcrossRotation() {
        HyperRibbonSession session = new HyperRibbonSession();
        List<String> order = Arrays.asList("a", "b", "c", "d", "e");
        session.sync(order, true);
        session.setWindowWidth("b", HyperRibbonSession.PRESET_WIDE);
        session.focus("b");
        float max = session.layout(W, H, D, false).maxScroll;
        assertTrue(max > 0);
        session.setScrollX(.4f * max, W, H, D, false);
        HyperRibbonSession.Position origin = session.position(session.layout(W, H, D, false), "b");
        // Opening the dots menu can reveal and focus the target before committing the action.
        session.focus("c");
        session.scrollToReveal("c", W, H, D, false);
        assertTrue(session.enlarge("c", origin));
        assertFalse(session.enlarge("d", origin));
        HyperRibbonSession.LayoutSnapshot view = session.layout(H, W, D, true);
        assertSame(view, session.layout(H, W, D, true));
        assertEquals(order, view.order);
        assertTrue(view.handles.isEmpty());
        assertFalse(view.scrollable);
        assertFalse(session.scrollBy(150, H, W, D, true));
        assertEquals(H - 2f * view.outerMarginPx, view.boundsOf("c").width(), .01f);
        for (String id : order) assertEquals(id.equals("c"), view.isOnScreen(id));
        assertTrue(session.restore(H, W, D, true));
        assertFalse(session.restore(H, W, D, true));
        HyperRibbonSession.LayoutSnapshot restored = session.layout(H, W, D, true);
        assertEquals(order, restored.order);
        assertEquals("b", session.focusedWindowId());
        assertEquals(HyperRibbonSession.PRESET_WIDE, session.widthFraction("b"), 0f);
        assertEquals(.4f * restored.maxScroll, restored.scrollX, .01f);
        assertEquals(order.size() + 1, restored.handles.size());
    }

    @Test public void zoomNeverRecreatesAClosedMemberOrOverridesADockSelection() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        session.focus("b");
        assertTrue(session.enlarge("a", session.position(session.layout(W, H, D, false), "b")));
        session.sync(Arrays.asList("a", "c"), true);
        assertTrue(session.restore(W, H, D, false));
        assertEquals(Arrays.asList("a", "c"), session.order());
        assertEquals("a", session.focusedWindowId());
        assertTrue(session.enlarge("a", session.position(session.layout(W, H, D, false), "a")));
        assertTrue(session.focus("c"));
        assertFalse(session.enlarged());
        assertTrue(session.layout(W, H, D, false).isOnScreen("c"));
        assertTrue(session.enlarge("a", session.position(session.layout(W, H, D, false), "c")));
        session.sync(Collections.singletonList("c"), true);
        assertFalse(session.enlarged());
        assertEquals("c", session.focusedWindowId());
        assertFalse(session.enlarge("c", session.position(session.layout(W, H, D, false), "c")));
    }

    @Test public void returningAfterManualPanDoesNotRevealAnOldOffscreenSelection() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c", "d", "e", "f"), true);
        session.focus("a");
        session.setScrollX(Float.MAX_VALUE, W, H, D, false);
        HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, false);
        assertFalse(end.isOnScreen("a"));
        assertTrue(session.enlarge("f", session.position(end, "e")));
        assertTrue(session.restore(W, H, D, false));
        assertEquals("e", session.focusedWindowId());
        assertEquals(end.maxScroll, session.layout(W, H, D, false).scrollX, .01f);
    }

    @Test public void sameSlimSeamCentresGripsAcrossPaneCountsAndScreenDensities() {
        for (float[] screen : new float[][]{{2560, 1800, 2, 8}, {3200, 2136, 2.75f, 12},
                {1080, 2400, 3, 12}, {1441, 2209, 2.5f, 10}}) {
            float w = screen[0], h = screen[1], density = screen[2], gap = screen[3];
            HyperRibbonSession session = new HyperRibbonSession();
            for (int count = 1; count <= 4; count++) {
                session.sync(Arrays.asList("a", "b", "c", "d").subList(0, count), w >= h);
                for (boolean full : new boolean[]{false, true}) {
                    HyperRibbonSession.LayoutSnapshot row = session.layout(w, h, density, full);
                    assertEquals(gap, row.gapPx, 0f);
                    if (count == 1) assertEquals(gap, row.addSlot.left - row.boundsOf("a").right, 0f);
                    for (HyperRibbonSession.DividerHandle handle : row.handles) {
                        if (!handle.isInner()) continue;
                        float left = row.boundsOf(row.order.get(handle.leftWindowIndex)).right;
                        float right = row.boundsOf(row.order.get(handle.rightWindowIndex)).left;
                        assertEquals(gap, right - left, 0f);
                        assertEquals((left + right) / 2f, handle.screenX, 0f);
                    }
                }
            }
        }
    }

    @Test public void fitThreeLeavesRemainderAtMarginsWithoutSpuriousScrolling() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        // 2562 - two 108 px margins - two 8 px seams leaves 2330 px.
        assertTrue(session.fitEvenly(2562f, 2f, true));
        HyperRibbonSession.LayoutSnapshot row = session.layout(2562f, 1800f, 2f, false);
        assertFalse(row.scrollable);
        assertEquals(776f, row.boundsOf("b").width(), 0f);
        assertEquals(row.boundsOf("a").left, 2562f - row.boundsOf("c").right, 0f);
    }

    private static void assertFullSceneHeight(HyperRibbonSession.LayoutSnapshot layout) {
        assertEquals(0f, layout.top, 0f);
        assertEquals(layout.viewportHeight, layout.bottom, 0f);
        for (StageLayout.Bounds b : layout.bounds.values()) {
            assertEquals(0f, b.top, 0f);
            assertEquals(layout.viewportHeight, b.bottom, 0f);
        }
        for (HyperRibbonSession.DividerHandle h : layout.handles) {
            assertEquals(0f, h.top, 0f);
            assertEquals(layout.viewportHeight, h.bottom, 0f);
        }
        if (layout.addSlot != null) {
            assertEquals(0f, layout.addSlot.top, 0f);
            assertEquals(layout.viewportHeight, layout.addSlot.bottom, 0f);
        }
    }

    @Test public void allPaneCountsAndPreviewsUseTheSameSafeHeight() {
        List<String> ids = Arrays.asList("a", "b", "c", "d", "e");
        for (boolean full : new boolean[] {false, true}) {
            for (float[] size : new float[][] {{3200, 2002}, {1800, 2448}, {2400, 1080}, {710, 85}}) {
                HyperRibbonSession session = new HyperRibbonSession();
                float w = size[0], h = size[1];
                for (int n = 0; n <= ids.size(); n++) {
                    session.sync(ids.subList(0, n), w >= h);
                    assertFullSceneHeight(session.layout(w, h, D, full));
                }
                assertFullSceneHeight(session.layoutWithPreview(w, h, D, full, 1, .61f, 125));
                assertTrue(session.scrollBy(120f, w, h, D, full));
                HyperRibbonSession.LayoutSnapshot panned = session.layout(w, h, D, full);
                assertFullSceneHeight(panned);
                assertTrue(session.enlarge("b", session.position(panned, "a")));
                assertFullSceneHeight(session.layout(w, h, D, full));
                assertTrue(session.restore(w, h, D, full));
                assertFullSceneHeight(session.layout(w, h, D, full));
            }
        }
    }

    @Test public void onlyClippedPanesAndExposedSideMarginsCanStartPanning() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        HyperRibbonSession.LayoutSnapshot fit = session.layout(W, H, D, false);
        assertNull(fit.peekAt(50));
        assertFalse(fit.inOuterMargin(50));
        session.setWindowWidth("a", HyperRibbonSession.PRESET_HALF);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        assertTrue(start.inOuterMargin(50));
        assertFalse(start.inOuterMargin(W - 50));
        assertNull(start.peekAt(50));
        assertNull(start.peekAt(200));
        assertNull(start.peekAt(start.handles.get(1).screenX));
        assertNull(start.peekAt(W / 2f));
        assertEquals("c", start.peekAt(W - 50));
        assertTrue(session.scrollBy(Float.MAX_VALUE, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, false);
        assertEquals("a", end.peekAt(50));
        assertNull(end.peekAt(W - 200));
        assertTrue(end.inOuterMargin(W - 50));
        assertFalse(end.inOuterMargin(50));
    }

    @Test public void sideSwipesBeatExtendedResizeTargetsButRespectGripsAndTopDots() {
        float density = 2f;
        float dotsBottom = (HyperFloatingDots.TOUCH_HEIGHT_DP + 2) * density;
        for (boolean portrait : new boolean[]{false, true}) {
            float w = portrait ? 1800 : 2560, h = portrait ? 2448 : 1688;
            HyperRibbonSession session = new HyperRibbonSession();
            session.sync(Arrays.asList("a", "b", "c"), false);
            HyperRibbonSession.LayoutSnapshot start = session.layout(w, h, density, false);
            float margin = start.boundsOf("a").left - 6;
            float peek = start.boundsOf("c").left + 10;
            assertTrue(Math.abs(margin - start.handles.get(0).screenX) < 20 * density);
            assertTrue(Math.abs(peek - start.handles.get(2).screenX) < 20 * density);
            assertEquals("c", start.peekAt(peek));
            for (float x : new float[]{margin, peek}) {
                assertTrue(start.prefersPan(x, dotsBottom, dotsBottom, false, start.peekAt(x)));
                assertFalse(start.prefersPan(x, dotsBottom - 1, dotsBottom, false, start.peekAt(x)));
                assertFalse(start.prefersPan(x, h / 2, dotsBottom, true, start.peekAt(x)));
            }
            float app = start.boundsOf("a").left + 100;
            assertFalse(start.prefersPan(app, h - 1, dotsBottom, false, start.peekAt(app)));
            session.setScrollX(Float.MAX_VALUE, w, h, density, false);
            HyperRibbonSession.LayoutSnapshot end = session.layout(w, h, density, false);
            float right = end.boundsOf("c").right + 6;
            assertTrue(Math.abs(right - end.handles.get(3).screenX) < 20 * density);
            assertTrue(end.prefersPan(right, h - 1, dotsBottom, false, end.peekAt(right)));
            assertFalse(end.prefersPan(right, h / 2, dotsBottom, true, end.peekAt(right)));
        }
    }

    @Test public void threeUpCentersSymmetricallyLikeHyperOsMultipleSplit() {
        HyperRibbonSession session = new HyperRibbonSession();
        assertTrue(session.sync(Arrays.asList("a", "b", "c"), true));
        HyperRibbonSession.LayoutSnapshot snap = session.layout(W, H, D, false);

        assertFalse(snap.scrollable);
        assertEquals(0f, snap.maxScroll, 0.01f);
        assertEquals(3, snap.order.size());
        assertEquals(4, snap.handles.size());
        assertEquals(-1, snap.handles.get(0).leftWindowIndex);
        assertEquals(0, snap.handles.get(0).rightWindowIndex);
        assertEquals(0, snap.handles.get(1).leftWindowIndex);
        assertEquals(1, snap.handles.get(1).rightWindowIndex);
        assertEquals(1, snap.handles.get(2).leftWindowIndex);
        assertEquals(2, snap.handles.get(2).rightWindowIndex);
        assertEquals(2, snap.handles.get(3).leftWindowIndex);
        assertEquals(-1, snap.handles.get(3).rightWindowIndex);

        StageLayout.Bounds a = snap.boundsOf("a");
        StageLayout.Bounds b = snap.boundsOf("b");
        StageLayout.Bounds c = snap.boundsOf("c");
        assertEquals(960f, a.width(), 1f);
        assertEquals(960f, b.width(), 1f);
        assertEquals(960f, c.width(), 1f);
        assertEquals(a.top, b.top, 0.01f);
        assertEquals(a.bottom, c.bottom, 0.01f);
        assertEquals(snap.gapPx, b.left - a.right, 0.01f);
        assertEquals(snap.gapPx, c.left - b.right, 0.01f);
        // Symmetric left and right margins when centered.
        assertEquals(a.left, W - c.right, 1.5f);
        assertTrue(snap.isOnScreen("a") && snap.isOnScreen("b") && snap.isOnScreen("c"));
        assertFalse(snap.isPartiallyOffScreen("a"));
        assertFalse(snap.isPartiallyOffScreen("b"));
        assertFalse(snap.isPartiallyOffScreen("c"));
    }

    @Test public void expandingMiddleWindowExtendsTrailingWindowOffRightWithoutSqueezingSiblings() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);

        // Expand middle window B to 66%; A and C must keep their exact 30% widths.
        assertTrue(session.setWindowWidth("b", HyperRibbonSession.PRESET_WIDE));
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("a"), 0.001f);
        assertEquals(HyperRibbonSession.PRESET_WIDE, session.widthFraction("b"), 0.001f);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("c"), 0.001f);

        HyperRibbonSession.LayoutSnapshot snap = session.layout(W, H, D, false);
        assertTrue(snap.scrollable);
        assertTrue(snap.maxScroll > 0f);
        StageLayout.Bounds a = snap.boundsOf("a");
        StageLayout.Bounds b = snap.boundsOf("b");
        StageLayout.Bounds c = snap.boundsOf("c");
        assertEquals(960f, a.width(), 1f);
        assertEquals(Math.round(W * HyperRibbonSession.PRESET_WIDE), b.width(), 1f);
        assertEquals(960f, c.width(), 1f);
        assertTrue("Trailing window C must shift past right edge of viewport", c.right > W);

        // Expand B even further to 92% so C moves completely off screen to the right.
        assertTrue(session.setWindowWidth("b", HyperRibbonSession.PRESET_FULL));
        HyperRibbonSession.LayoutSnapshot wideSnap = session.layout(W, H, D, false);
        assertFalse("C should be completely off screen to the right", wideSnap.isOnScreen("c"));
        assertTrue(wideSnap.boundsOf("c").left > W);

        // Scrolling to reveal C glides it cleanly into the viewport.
        assertTrue(session.scrollToReveal("c", W, H, D, false));
        HyperRibbonSession.LayoutSnapshot revealed = session.layout(W, H, D, false);
        assertTrue(revealed.isOnScreen("c"));
        assertFalse(revealed.isPartiallyOffScreen("c"));
        assertTrue(revealed.boundsOf("c").right <= W - revealed.outerMarginPx + 1f);
    }

    @Test public void firstFlingStepUsesActualTimeSinceReleaseAtEachRefreshRate() {
        HyperRibbonSession.Fling fling = new HyperRibbonSession.Fling();
        for (int hz : new int[] {60, 90, 120, 144}) {
            long interval = 1_000_000_000L / hz;
            assertTrue(fling.start(-3000f, 1000));
            float first = fling.step(1_000_000_000L + interval);
            float second = fling.step(1_000_000_000L + 2 * interval);
            assertEquals(3000f / hz, first, 0.001f);
            assertEquals(first * Math.pow(0.06, 1d / hz), second, 0.001);
        }
    }

    @Test public void earlyFramesKeepUnconsumedTimeAndNeverForceAMinimumJump() {
        HyperRibbonSession.Fling fling = new HyperRibbonSession.Fling();
        assertTrue(fling.start(220f, 1000));
        assertEquals(0f, fling.step(999_000_000L), 0f);
        assertEquals(0f, fling.step(1_000_000_000L), 0f);
        assertEquals(0f, fling.step(1_001_000_000L), 0f);
        assertTrue(fling.running());
        assertEquals(-0.44f, fling.step(1_002_000_000L), 0.0001f);
        assertEquals(0f, fling.step(1_002_000_000L), 0f);
    }

    @Test public void farFutureReleaseRebasesWithoutJumpingOrPostingIdleFrames() {
        HyperRibbonSession.Fling fling = new HyperRibbonSession.Fling();
        assertTrue(fling.start(-1000f, 61_000));
        assertEquals(0f, fling.step(1_000_000_000L), 0f);
        assertEquals(8f, fling.step(1_008_000_000L), .001f);
        for (int i = 2; i <= 200 && fling.running(); i++) {
            assertTrue(fling.step(1_000_000_000L + i * 8_000_000L) > 0f);
        }
        assertFalse(fling.running());
    }

    @Test public void ordinaryEarlyFrameDoesNotChangeReleaseTime() {
        HyperRibbonSession.Fling fling = new HyperRibbonSession.Fling();
        assertTrue(fling.start(-1000f, 1000));
        assertEquals(0f, fling.step(984_000_000L), 0f);
        assertEquals(2f, fling.step(1_002_000_000L), .001f);
    }

    @Test public void cancelledFlingDoesNotLeakVelocityOrTimeIntoNextGesture() {
        HyperRibbonSession.Fling fling = new HyperRibbonSession.Fling();
        assertFalse(fling.start(219f, 1000));
        assertTrue(fling.start(1000f, 1100));
        assertEquals(-32f, fling.step(1_200_000_000L), 0.0001f);
        fling.stop();
        assertEquals(0f, fling.step(1_250_000_000L), 0f);
        assertTrue(fling.start(-1000f, 1300));
        assertEquals(5f, fling.step(1_305_000_000L), 0.0001f);
        assertFalse(fling.start(0f, 0L));
        assertFalse(fling.running());
    }

    @Test public void unlimitedWindowCountPreservesCustomWidthsAndSupportsSmoothPanning() {
        HyperRibbonSession session = new HyperRibbonSession();
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 10; i++) ids.add("w" + i);
        assertTrue(session.sync(ids, true));
        assertEquals(10, session.size());
        assertEquals("w10", session.focusedWindowId());

        // Customize window 2 width; syncing with an 11th window preserves it.
        session.setWindowWidth("w2", 0.55f);
        ids.add("w11");
        assertTrue(session.sync(ids, true));
        assertEquals(11, session.size());
        assertEquals(0.55f, session.widthFraction("w2"), 0.001f);

        HyperRibbonSession.LayoutSnapshot snapStart = session.layout(W, H, D, false);
        assertTrue(snapStart.scrollable);
        assertTrue(snapStart.isOnScreen("w1"));
        assertFalse(snapStart.isOnScreen("w11"));

        // Pan forward and back, bounded cleanly by [0, maxScroll].
        assertTrue(session.scrollBy(snapStart.maxScroll + 5000f, W, H, D, false));
        assertEquals(snapStart.maxScroll, session.scrollX(), 0.5f);
        HyperRibbonSession.LayoutSnapshot snapEnd = session.layout(W, H, D, false);
        assertFalse(snapEnd.isOnScreen("w1"));
        assertTrue(snapEnd.isOnScreen("w11"));

        assertTrue(session.scrollBy(-99999f, W, H, D, false));
        assertEquals(0f, session.scrollX(), 0.5f);
    }

    @Test public void previewResizeDoesNotMutateSessionState() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        float before = session.widthFraction("b");
        HyperRibbonSession.LayoutSnapshot preview = session.layoutWithPreview(W, H, D, false, 1, 0.70f, 0f);
        assertEquals(Math.round(W * 0.70f), preview.boundsOf("b").width(), 1f);
        assertEquals(before, session.widthFraction("b"), 0.0001f);
    }

    @Test public void oneRealWindowReservesExactlyTheSecondPaneAcrossSizesAndRotation() {
        for (float[] screen : new float[][]{{3200, 2136, 2.75f}, {1800, 2560, 2},
                {1080, 2400, 3}, {2772, 1280, 3.25f}, {2560, 1800, 2}}) {
            float w = screen[0], h = screen[1], d = screen[2];
            for (boolean full : new boolean[]{false, true}) {
                HyperRibbonSession session = new HyperRibbonSession();
                assertTrue(session.layout(w, h, d, full).bounds.isEmpty());
                assertTrue(session.sync(Collections.singletonList("a"), w >= h));
                HyperRibbonSession.LayoutSnapshot one = session.layout(w, h, d, full);
                assertEquals(Collections.singletonList("a"), one.order);
                assertEquals("a", session.focusedWindowId());
                assertEquals(1, one.bounds.size());
                assertTrue(one.handles.isEmpty());
                assertFalse(one.scrollable);
                assertTrue(session.sync(Arrays.asList("a", "b"), w >= h));
                HyperRibbonSession.LayoutSnapshot pair = session.layout(w, h, d, full);
                assertNull(pair.addSlot);
                assertFalse(pair.scrollable);
                assertEquals(0f, pair.scrollX, 0f);
                StageLayout.Bounds a = pair.boundsOf("a"), b = pair.boundsOf("b");
                assertEquals(one.boundsOf("a").left, a.left, 0f);
                assertEquals(one.boundsOf("a").right, a.right, 0f);
                assertEquals(one.addSlot.left, b.left, 0f);
                assertEquals(one.addSlot.right, b.right, 0f);
                assertEquals(a.width(), b.width(), 0f);
                assertEquals(a.top, b.top, 0f);
                assertEquals(a.bottom, b.bottom, 0f);
                assertEquals(a.right + pair.gapPx, b.left, 0f);
                assertEquals(0f, a.left, 0f);
                assertEquals(w, b.right, 0f);
                assertEquals(0f, a.top, 0f);
                assertEquals(h, a.bottom, 0f);
                assertEquals(a.top, one.addSlot.top, 0f);
                assertEquals(b.bottom, one.addSlot.bottom, 0f);
                assertEquals(1, pair.handles.size());
                assertTrue(pair.handles.get(0).matches(0, 1));
                assertEquals(w / 2, pair.handles.get(0).screenX, 0f);
                assertFalse(session.scrollBy(200f, w, h, d, full));
                assertFalse(session.scrollToReveal("b", w, h, d, full));
                assertEquals("b", session.focusedWindowId());
            }
        }
    }

    @Test public void addingThirdThenClosingRestoresEqualPairAndEmptySlotWithoutLosingOrder() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        session.moveWindow("b", -1);
        assertTrue(session.setWindowWidth("b", 1f / 3f));
        session.sync(Arrays.asList("a", "b", "c"), true);
        assertEquals(Arrays.asList("b", "a", "c"), session.order());
        for (String id : session.order()) {
            assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction(id), 0f);
        }
        assertEquals("c", session.focusedWindowId());
        session.setWindowWidth("a", HyperRibbonSession.PRESET_FULL);
        assertTrue(session.scrollToReveal("c", W, H, D, false));
        session.sync(Arrays.asList("a", "b"), true);
        assertEquals(Arrays.asList("b", "a"), session.order());
        assertEquals(0.5f, session.widthFraction("a"), 0f);
        assertEquals(0.5f, session.widthFraction("b"), 0f);
        assertFalse(session.layout(H, W, D, true).scrollable);
        session.sync(Collections.singletonList("a"), false);
        assertEquals("a", session.focusedWindowId());
        assertTrue(session.layout(H, W, D, true).addSlot.left > H / 2);
    }

    @Test public void syncPreservesManualWidthUntilExplicitReentryAndThirdAppIsReachable() {
        HyperRibbonSession session = new HyperRibbonSession();
        List<String> pair = Arrays.asList("a", "b");
        session.sync(pair, false);
        assertFalse(session.layout(H, W, D, false).scrollable);
        session.setWindowWidth("a", HyperRibbonSession.PRESET_WIDE);
        assertFalse(session.sync(pair, false));
        assertEquals(2f / 3f, session.widthFraction("a"), 0f);
        assertEquals(1f / 3f, session.widthFraction("b"), 0f);
        assertFalse(session.layout(H, W, D, false).isPartiallyOffScreen("b"));
        session.resetOpeningSplit();
        assertEquals(.5f, session.widthFraction("b"), 0f);
        assertFalse(session.layout(H, W, D, false).scrollable);
        session.sync(Arrays.asList("a", "b", "c"), false);
        assertTrue(session.scrollToReveal("c", H, W, D, false));
        HyperRibbonSession.LayoutSnapshot end = session.layout(H, W, D, false);
        assertTrue(end.isOnScreen("c"));
        assertFalse(end.isPartiallyOffScreen("c"));
        assertEquals(HyperRibbonSession.PRESET_HALF, session.widthFraction("b"), 0f);
    }

    @Test public void singleWindowCannotBeResizedOverTheAddButton() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Collections.singletonList("only"), false);
        assertFalse(session.setWindowWidth("only", HyperRibbonSession.MAX_WIDTH_FRAC));
        HyperRibbonSession.LayoutSnapshot snap = session.layout(1080f, 1920f, 3f, false);
        assertTrue(snap.isOnScreen("only"));
        assertFalse(snap.isPartiallyOffScreen("only"));
        assertEquals(snap.viewportWidth, snap.addSlot.right, 0f);
        assertNull(session.resolveDividerDrag(-1, 0, 40f, snap, false));
        assertNull(session.resolveEdgeDrag(0, false, 100f, snap, false));
    }

    @Test public void fullWidthWindowIsNeverFlaggedAsPartiallyOffScreenWhenItFits() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("wide", "other", "third"), false);
        session.setWindowWidth("wide", HyperRibbonSession.MAX_WIDTH_FRAC);
        HyperRibbonSession.LayoutSnapshot snap = session.layout(1080f, 1920f, 3f, false);
        assertTrue(snap.isOnScreen("wide"));
        assertFalse(snap.isPartiallyOffScreen("wide"));
    }

    @Test public void reorderFitEvenlyResetAndRemoveWorkConsistently() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);

        assertTrue(session.moveWindow("c", -1));
        assertEquals(Arrays.asList("a", "c", "b"), session.order());
        assertFalse(session.moveWindow("a", -1));

        assertTrue(session.setWindowWidth("a", 0.75f));
        assertTrue(session.fitEvenly(W, D, true));
        assertEquals(session.widthFraction("a"), session.widthFraction("b"), 0.001f);
        assertEquals(0f, session.scrollX(), 0.01f);

        assertTrue(session.setWindowWidth("a", HyperRibbonSession.PRESET_WIDE));
        assertTrue(session.resetToUniformColumns(true));
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("a"), 0.001f);

        assertTrue(session.sync(Arrays.asList("a", "b"), true));
        assertEquals(Arrays.asList("a", "b"), session.order());

        assertTrue(session.sync(Collections.emptyList(), true));
        assertEquals(0, session.size());
        assertNull(session.focusedWindowId());
    }

    @Test public void discreteWidthTiersSnapCleanlyInLandscapeAndPortrait() {
        // Landscape matches Xiaomi HyperOS 4 mValidWidths: 30% / 45.4% / 60.8% / 91.5%.
        assertEquals(4, HyperRibbonSession.widthTiers(true).size());
        assertEquals(HyperRibbonSession.PRESET_COMPACT, HyperRibbonSession.snapWidth(0.34f, true), 0.0001f);
        assertEquals(HyperRibbonSession.PRESET_HALF, HyperRibbonSession.snapWidth(0.44f, true), 0.0001f);
        assertEquals(HyperRibbonSession.PRESET_WIDE, HyperRibbonSession.snapWidth(0.60f, true), 0.0001f);
        assertEquals(HyperRibbonSession.PRESET_FULL, HyperRibbonSession.snapWidth(0.84f, true), 0.0001f);

        // Portrait avoids overly narrow 30% columns and offers 3 tiers: 45% / 61% / 92%.
        assertEquals(3, HyperRibbonSession.widthTiers(false).size());
        assertEquals(HyperRibbonSession.PRESET_HALF, HyperRibbonSession.snapWidth(0.32f, false), 0.0001f);
        assertEquals(HyperRibbonSession.PRESET_WIDE, HyperRibbonSession.snapWidth(0.62f, false), 0.0001f);
        assertEquals(HyperRibbonSession.PRESET_FULL, HyperRibbonSession.snapWidth(0.85f, false), 0.0001f);

        // Rubber-band clamp resists over-drag past first/last tier without exceeding hard bounds.
        float under = HyperRibbonSession.clampDragWidth(0.10f, true);
        assertTrue(under >= HyperRibbonSession.MIN_WIDTH_FRAC && under < HyperRibbonSession.PRESET_COMPACT);
        float over = HyperRibbonSession.clampDragWidth(1.20f, true);
        assertTrue(over <= HyperRibbonSession.MAX_WIDTH_FRAC && over > HyperRibbonSession.PRESET_FULL);
    }

    @Test public void lockedLeftEdgeOnlyResizesTargetWindowAndNeverExpandsLeftNeighbor() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        session.setWindowWidth("b", HyperRibbonSession.PRESET_WIDE);
        session.scrollToReveal("c", W, H, D, false);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);

        // Pulling C's left edge LEFT widens ONLY C; A (30%) and B (66%) keep exact widths and shift left.
        HyperRibbonSession.DragResolution expandC = session.resolveEdgeDrag(2, true, -1150f, start, true);
        assertEquals(2, expandC.windowIndex);
        assertTrue(expandC.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_WIDE, expandC.snappedTier.fraction, 0.0001f);
        assertTrue("Leading windows must shift left as C expands", expandC.previewScrollX > start.scrollX);

        assertTrue(session.commitResizedWidth(expandC.windowIndex, expandC.fromLeftEdge,
                expandC.snappedTier.fraction, start, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot afterExpand = session.layout(W, H, D, false);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("a"), 0.001f);
        assertEquals(HyperRibbonSession.PRESET_WIDE, session.widthFraction("b"), 0.001f);
        assertEquals(HyperRibbonSession.PRESET_WIDE, session.widthFraction("c"), 0.001f);

        // Pushing C's left edge RIGHT shrinks ONLY C back to 30% and never expands B.
        HyperRibbonSession.DragResolution shrinkC = session.resolveEdgeDrag(2, true, 1150f, afterExpand, true);
        assertEquals(2, shrinkC.windowIndex);
        assertTrue(shrinkC.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, shrinkC.snappedTier.fraction, 0.0001f);

        assertTrue(session.commitResizedWidth(shrinkC.windowIndex, shrinkC.fromLeftEdge,
                shrinkC.snappedTier.fraction, afterExpand, W, H, D, false));
        assertEquals(HyperRibbonSession.PRESET_WIDE, session.widthFraction("b"), 0.001f);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("c"), 0.001f);

        // Even when C is already at minTier (30%), pushing C's left edge further RIGHT still stays
        // strictly locked to C (clamped at 30%) and NEVER switches to or expands B!
        HyperRibbonSession.LayoutSnapshot atMin = session.layout(W, H, D, false);
        HyperRibbonSession.DragResolution overShrinkC = session.resolveEdgeDrag(2, true, 800f, atMin, true);
        assertEquals(2, overShrinkC.windowIndex);
        assertTrue(overShrinkC.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, overShrinkC.snappedTier.fraction, 0.0001f);
    }

    @Test public void lockedRightEdgeOnlyResizesTargetWindowAndNeverExpandsRightNeighbor() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);

        // Pulling B's right edge LEFT while B is already at 30% stays strictly on B (never widens C).
        HyperRibbonSession.DragResolution overShrinkB = session.resolveEdgeDrag(1, false, -800f, start, true);
        assertEquals(1, overShrinkB.windowIndex);
        assertFalse(overShrinkB.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, overShrinkB.snappedTier.fraction, 0.0001f);

        // Pulling B's right edge RIGHT widens ONLY B to 66%, pushing C off right edge.
        HyperRibbonSession.DragResolution expandB = session.resolveEdgeDrag(1, false, 1150f, start, true);
        assertEquals(1, expandB.windowIndex);
        assertFalse(expandB.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_WIDE, expandB.snappedTier.fraction, 0.0001f);

        assertTrue(session.commitResizedWidth(expandB.windowIndex, expandB.fromLeftEdge,
                expandB.snappedTier.fraction, start, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot expanded = session.layout(W, H, D, false);
        assertTrue(expanded.boundsOf("c").right > W);

        // Pulling B's right edge back LEFT shrinks ONLY B back to 30%.
        HyperRibbonSession.DragResolution shrinkB = session.resolveEdgeDrag(1, false, -1150f, expanded, true);
        assertEquals(1, shrinkB.windowIndex);
        assertFalse(shrinkB.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, shrinkB.snappedTier.fraction, 0.0001f);
    }

    @Test public void spatialDividerOwnershipExpandsLeftWhenMiddleIsWideAndShrinksAnchoredRight() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("duokan", "files", "browser"), true);
        HyperRibbonSession.LayoutSnapshot threeUp = session.layout(W, H, D, false);

        // 1. All at minTier (30%): inner divider waits for direction -> left widens browser, right widens files.
        HyperRibbonSession.DragResolution widenBrowser = session.resolveDividerDrag(1, 2, -1100f, threeUp, true);
        assertEquals(2, widenBrowser.windowIndex);
        assertTrue(widenBrowser.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_WIDE, widenBrowser.snappedTier.fraction, 0.0001f);

        HyperRibbonSession.DragResolution widenFiles = session.resolveDividerDrag(1, 2, 600f, threeUp, true);
        assertEquals(1, widenFiles.windowIndex);
        assertFalse(widenFiles.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_HALF, widenFiles.snappedTier.fraction, 0.0001f);

        // 2. When middle ("files") is 48% wide (even if focused!) and duokan is 30% on the left,
        //    dragging the divider LEFT of middle (0|1) RIGHT must expand duokan while files & browser stay unchanged!
        session.setWindowWidth("duokan", HyperRibbonSession.PRESET_COMPACT);
        session.setWindowWidth("files", HyperRibbonSession.PRESET_HALF);
        session.setWindowWidth("browser", HyperRibbonSession.PRESET_COMPACT);
        session.focus("files");
        HyperRibbonSession.LayoutSnapshot middleWide = session.layout(W, H, D, false);

        HyperRibbonSession.DragResolution expandLeftmost = session.resolveDividerDrag(0, 1, 600f, middleWide, true);
        assertEquals(0, expandLeftmost.windowIndex);
        assertFalse(expandLeftmost.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_HALF, expandLeftmost.snappedTier.fraction, 0.0001f);

        // Dragging that same 0|1 divider LEFT widens middle ("files") leftward since duokan is at 30%.
        HyperRibbonSession.DragResolution widenMiddleLeft = session.resolveDividerDrag(0, 1, -600f, middleWide, true);
        assertEquals(1, widenMiddleLeft.windowIndex);
        assertTrue(widenMiddleLeft.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_WIDE, widenMiddleLeft.snappedTier.fraction, 0.0001f);

        // 3. When rightmost ("browser") is expanded leftward to 66%, dragging 1|2 RIGHT shrinks browser
        //    back to 30% (pulling duokan & files back on-screen without expanding files).
        session.setWindowWidth("duokan", HyperRibbonSession.PRESET_COMPACT);
        session.setWindowWidth("files", HyperRibbonSession.PRESET_COMPACT);
        assertTrue(session.commitResizedWidth(2, true, HyperRibbonSession.PRESET_WIDE,
                threeUp, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot rightWide = session.layout(W, H, D, false);

        HyperRibbonSession.DragResolution shrinkRightmost = session.resolveDividerDrag(1, 2, 1100f, rightWide, true);
        assertEquals(2, shrinkRightmost.windowIndex);
        assertTrue(shrinkRightmost.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, shrinkRightmost.snappedTier.fraction, 0.0001f);

        // 4. Off-screen left window always keeps a generous ~40dp (~109px on 3200px) peek strip
        //    outside Android's edge-back gesture zone, matching HyperOS 4's 110px peek!
        assertTrue("Leading off-screen window must keep >= 95px peeking on left",
                rightWide.boundsOf("duokan").right >= 95f);
    }

    @Test public void flickVelocityAdvancesTierAndTierMagnetismIsStrictlyMonotonic() {
        // Brisk flick from 30% moving just 4% (below midpoint 37.7%) still advances cleanly to 45.4%.
        HyperRibbonSession.WidthTier flickedUp = HyperRibbonSession.snapTierWithVelocity(
                0.34f, HyperRibbonSession.PRESET_COMPACT, 0.55f, true);
        assertEquals(HyperRibbonSession.PRESET_HALF, flickedUp.fraction, 0.0001f);

        // Slow drag to the exact same 34% stays at 30%.
        HyperRibbonSession.WidthTier slowDrag = HyperRibbonSession.snapTierWithVelocity(
                0.34f, HyperRibbonSession.PRESET_COMPACT, 0.05f, true);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, slowDrag.fraction, 0.0001f);

        // Brisk flick down from 60.8% moving -4% retreats cleanly to 45.4%.
        HyperRibbonSession.WidthTier flickedDown = HyperRibbonSession.snapTierWithVelocity(
                0.568f, HyperRibbonSession.PRESET_WIDE, -0.55f, true);
        assertEquals(HyperRibbonSession.PRESET_HALF, flickedDown.fraction, 0.0001f);

        // Magnetic detent near tiers must remain strictly monotonic with zero jump or dead-zone.
        float prev = HyperRibbonSession.clampDragWidth(0.30f, true);
        for (int i = 301; i <= 915; i++) {
            float cur = HyperRibbonSession.clampDragWidth(i / 1000f, true);
            assertTrue("clampDragWidth must be strictly increasing at " + (i / 1000f), cur > prev);
            prev = cur;
        }
    }

    private static HyperRibbonSession.LayoutSnapshot preview(HyperRibbonSession session,
            HyperRibbonSession.LayoutSnapshot start, HyperRibbonSession.DragResolution drag, float density) {
        return session.layoutWithPreview(start.viewportWidth, start.viewportHeight, density, false, drag);
    }

    private static HyperRibbonSession wideMiddle(boolean reveal) {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        session.focus("b");
        session.setWindowWidth("b", HyperRibbonSession.PRESET_HALF);
        if (reveal) {
            session.focus("c");
            assertTrue(session.scrollToReveal("c", W, H, D, false));
        }
        return session;
    }

    @Test public void selectedRightExpandsTwiceWithoutTakingWidthFromTheMiddle() {
        HyperRibbonSession session = wideMiddle(true);
        for (float tier : new float[]{HyperRibbonSession.PRESET_HALF, HyperRibbonSession.PRESET_WIDE}) {
            HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
            HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(1, 2, -310, start, true);
            assertEquals(2, drag.windowIndex);
            assertTrue(drag.fromLeftEdge);
            assertEquals(-1, drag.fillIndex);
            assertEquals(tier, drag.snappedTier.fraction, 0f);
            HyperRibbonSession.LayoutSnapshot live = preview(session, start, drag, D);
            for (String sibling : Arrays.asList("a", "b")) {
                assertEquals(start.boundsOf(sibling).width(), live.boundsOf(sibling).width(), 0f);
                assertEquals(start.boundsOf(sibling).left - 310f, live.boundsOf(sibling).left, 1f);
            }
            assertEquals(start.boundsOf("c").right, live.boundsOf("c").right, 0f);
            assertSame(start, session.layout(W, H, D, false));
            assertTrue(session.commitResizedWidth(2, true, tier, start, W, H, D, false));
            HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, false);
            assertEquals(start.boundsOf("c").right, end.boundsOf("c").right, 1f);
            assertEquals(start.boundsOf("b").width(), end.boundsOf("b").width(), 0f);
            assertEquals(end.maxScroll, end.scrollX, 0f);
        }
    }

    @Test public void focusChangesTheSameSeamWithoutInvalidatingItsGeometry() {
        HyperRibbonSession session = wideMiddle(true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        assertEquals(2, session.resolveDividerDrag(1, 2, -310, start, true).windowIndex);
        session.focus("b");
        assertSame(start, session.layout(W, H, D, false));
        HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(1, 2, -310, start, true);
        assertEquals(1, drag.windowIndex);
        assertFalse(drag.fromLeftEdge);
        assertEquals(2, drag.fillIndex);
        HyperRibbonSession.LayoutSnapshot live = preview(session, start, drag, D);
        assertEquals(start.boundsOf("b").left, live.boundsOf("b").left, 0f);
        assertEquals(start.boundsOf("b").right - 310, live.boundsOf("b").right, 1f);
        assertEquals(start.boundsOf("c").right, live.boundsOf("c").right, 1f);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("c"), 0f);
        assertTrue(session.commitResizedWidth(1, false, drag.snappedTier.fraction, start, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, false);
        assertEquals(start.boundsOf("b").left, end.boundsOf("b").left, 0f);
        assertEquals(start.boundsOf("c").right, end.boundsOf("c").right, 0f);
        assertEquals(HyperRibbonSession.PRESET_HALF, session.widthFraction("c"), 0.0001f);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("b"), 0f);
        assertEquals("b", session.focusedWindowId());
        assertEquals(1, session.resolveDividerDrag(1, 2, 310, end, true).windowIndex);
    }

    @Test public void sharedResizeUsesTheReleaseTierInsteadOfTheLastPreview() {
        HyperRibbonSession session = wideMiddle(true);
        session.focus("b");
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        HyperRibbonSession.DragResolution shortDrag = session.resolveDividerDrag(1, 2, -100, start, true);
        assertEquals(2, shortDrag.fillIndex);
        assertEquals(HyperRibbonSession.PRESET_HALF, shortDrag.snappedTier.fraction, 0f);
        assertEquals(-1, session.fillIndex(1, false, shortDrag.snappedTier.fraction, start));
        assertFalse(session.commitResizedWidth(1, false, shortDrag.snappedTier.fraction, start, W, H, D, false));
        assertSame(start, session.layout(W, H, D, false));

        // The finger can cross the starting seam between the last preview and UP.
        HyperRibbonSession.DragResolution lastMove = session.resolveDividerDrag(1, 2, 100, start, true);
        assertEquals(-1, lastMove.fillIndex);
        HyperRibbonSession.DragResolution flick = session.resolveEdgeDrag(lastMove.windowIndex,
                lastMove.fromLeftEdge, -100, -1600, start, true, lastMove.snappedTier);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, flick.snappedTier.fraction, 0f);
        assertEquals(2, session.fillIndex(1, false, flick.snappedTier.fraction, start));
        assertTrue(session.commitResizedWidth(1, false, flick.snappedTier.fraction, start, W, H, D, false));
        assertEquals(HyperRibbonSession.PRESET_HALF, session.widthFraction("c"), 0.0001f);
        assertEquals(start.boundsOf("c").right, session.layout(W, H, D, false).boundsOf("c").right, 1f);
    }

    @Test public void clippedMiddleDoesNotTransferWidthToThePinnedLastPane() {
        HyperRibbonSession session = wideMiddle(false);
        session.setWindowWidth("c", HyperRibbonSession.PRESET_WIDE);
        session.scrollToReveal("c", W, H, D, false);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        assertEquals(start.maxScroll, start.scrollX, 0f);
        assertTrue(start.isPartiallyOffScreen("b"));
        HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(1, 2, -310, start, true);
        assertEquals(1, drag.windowIndex);
        assertEquals(-1, drag.fillIndex);
        assertEquals(start.boundsOf("c").width(), preview(session, start, drag, D).boundsOf("c").width(), 0f);
        assertTrue(session.commitResizedWidth(1, false, drag.snappedTier.fraction, start, W, H, D, false));
        assertEquals(HyperRibbonSession.PRESET_WIDE, session.widthFraction("c"), 0f);
    }

    @Test public void onlyTheLastInnerDividerSharesWidthInAFourPaneRibbon() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c", "d"), true);
        // All three trailing panes must fit to isolate position from clipping.
        session.setWindowWidth("b", HyperRibbonSession.PRESET_HALF);
        session.setWindowWidth("c", HyperRibbonSession.MIN_WIDTH_FRAC);
        session.setWindowWidth("d", HyperRibbonSession.MIN_WIDTH_FRAC);
        session.scrollToReveal("d", W, H, D, false);
        session.focus("b");
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        assertEquals(start.maxScroll, start.scrollX, 0f);
        assertFalse(start.isPartiallyOffScreen("b"));
        HyperRibbonSession.DragResolution inner = session.resolveDividerDrag(1, 2, -310, start, true);
        assertEquals(1, inner.windowIndex);
        assertEquals(-1, inner.fillIndex);
        assertEquals(start.boundsOf("c").width(), preview(session, start, inner, D).boundsOf("c").width(), 0f);

        session.setWindowWidth("c", HyperRibbonSession.PRESET_HALF);
        session.scrollToReveal("d", W, H, D, false);
        session.focus("c");
        start = session.layout(W, H, D, false);
        HyperRibbonSession.DragResolution last = session.resolveDividerDrag(2, 3, -310, start, true);
        assertEquals(3, last.fillIndex);
        assertEquals(start.boundsOf("d").right, preview(session, start, last, D).boundsOf("d").right, 1f);
        assertTrue(session.commitResizedWidth(2, false, last.snappedTier.fraction, start, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, false);
        assertEquals(start.boundsOf("d").right, end.boundsOf("d").right, 1f);
        assertEquals(start.boundsOf("b").width(), end.boundsOf("b").width(), 0f);
        assertTrue(end.boundsOf("d").width() > start.boundsOf("d").width());
    }

    @Test public void pullingBackBeforeRevealRestoresEqualWidths() {
        HyperRibbonSession session = wideMiddle(false);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        assertTrue(start.isPartiallyOffScreen("c"));
        HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(1, 2, -310, start, true);
        assertEquals(1, drag.windowIndex);
        assertEquals(-1, drag.fillIndex);
        assertEquals(start.boundsOf("c").width(), preview(session, start, drag, D).boundsOf("c").width(), 0f);
        assertTrue(session.commitResizedWidth(1, false, drag.snappedTier.fraction, start, W, H, D, false));
        assertFalse(session.layout(W, H, D, false).scrollable);
        for (String id : session.order()) assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction(id), 0f);
    }

    @Test public void reversingOrCancellingTheSharedDragDoesNotCommitThePreview() {
        HyperRibbonSession session = wideMiddle(true);
        session.focus("b");
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        HyperRibbonSession.DragResolution first = session.resolveDividerDrag(1, 2, -310, start, true);
        assertEquals(2, first.fillIndex);
        HyperRibbonSession.DragResolution reverse = session.resolveEdgeDrag(first.windowIndex,
                first.fromLeftEdge, 120, start, true);
        assertEquals(-1, reverse.fillIndex);
        assertEquals(start.boundsOf("c").width(), preview(session, start, reverse, D).boundsOf("c").width(), 0f);
        assertFalse(session.commitResizedWidth(1, false, first.snappedTier.fraction, start, H, W, D, false));
        assertSame(start, session.layout(W, H, D, false));
        session.moveWindow("a", 1);
        assertFalse(session.commitResizedWidth(1, false, first.snappedTier.fraction, start, W, H, D, false));
        assertEquals(HyperRibbonSession.PRESET_HALF, session.widthFraction("b"), 0f);
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("c"), 0f);
    }

    @Test public void sharedSeamMovesBothPanesWithoutChangingOuterEdgesOrCommittedLayout() {
        for (float[] screen : new float[][]{{3200, 2136, 2.75f}, {2560, 1688, 2}, {1441, 2209, 2.5f}}) {
            float w = screen[0], h = screen[1], d = screen[2];
            HyperRibbonSession session = new HyperRibbonSession();
            session.sync(Arrays.asList("a", "b"), w >= h);
            HyperRibbonSession.LayoutSnapshot start = session.layout(w, h, d, false);
            assertNull(session.resolveDividerDrag(-1, 0, -90, start, w >= h));
            assertNull(session.resolveDividerDrag(1, -1, 90, start, w >= h));
            HyperRibbonSession.DragResolution first = session.resolveDividerDrag(0, 1, 80, start, w >= h);
            for (float dx : new float[]{0.14f * w, 0.01f * w, 0f, -0.01f * w, -0.14f * w}) {
                HyperRibbonSession.DragResolution drag = session.resolveEdgeDrag(
                        first.windowIndex, first.fromLeftEdge, dx, start, w >= h);
                HyperRibbonSession.LayoutSnapshot live = preview(session, start, drag, d);
                assertFalse(live.scrollable);
                assertEquals(0f, live.boundsOf("a").left, 0f);
                assertEquals(w, live.boundsOf("b").right, 0f);
                assertEquals(start.handles.get(0).screenX + dx, live.handles.get(0).screenX, .51f);
                assertEquals(start.boundsOf("a").width() + dx, live.boundsOf("a").width(), .51f);
                assertEquals(start.boundsOf("b").width() - dx, live.boundsOf("b").width(), .51f);
                assertEquals(start.gapPx, live.boundsOf("b").left - live.boundsOf("a").right, 0f);
                assertSame(start, session.layout(w, h, d, false));
            }
            assertFalse(session.commitResizedWidth(0, false, 2f / 3f, start, h, w, d, false));
            assertSame(start, session.layout(w, h, d, false));
        }
    }

    @Test public void threeWindowsSwitchToAnInsertedColumnAndReorderById() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("c", "b"), true);
        session.setWindowWidth("c", 1f / 3f);
        List<String> ids = Arrays.asList("c", "b", "a");
        assertTrue(session.sync(ids, true));
        assertTrue(session.moveToIndex("a", 1));
        assertFalse(session.sync(ids, true));
        assertEquals(Arrays.asList("c", "a", "b"), session.order());
        HyperRibbonSession.LayoutSnapshot three = session.layout(W, H, D, false);
        for (String id : ids) assertEquals(960f, three.boundsOf(id).width(), 0f);
        session.setWindowWidth("a", HyperRibbonSession.PRESET_HALF);
        HyperRibbonSession.LayoutSnapshot wide = session.layout(W, H, D, false);
        assertTrue(session.moveToIndex("a", 0));
        assertEquals("a", session.focusedWindowId());
        assertEquals(Arrays.asList("a", "c", "b"), session.order());
        assertEquals(Arrays.asList("c", "a", "b"), wide.order);
        HyperRibbonSession.LayoutSnapshot reordered = session.layout(W, H, D, false);
        for (String id : ids) assertEquals(wide.boundsOf(id).width(), reordered.boundsOf(id).width(), 0f);
        assertFalse(session.moveToIndex("missing", 1));
        assertFalse(session.moveToIndex("a", -1));
        assertFalse(session.moveToIndex("a", 3));
        assertFalse(session.moveToIndex("a", 0));
        assertSame(reordered, session.layout(W, H, D, false));
        assertTrue(session.moveToIndex("a", 2));
        assertEquals(ids, session.order());
    }

    @Test public void pairKeepsSlimSeamAtPad8ProStopsWithoutSwitchingFocus() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        assertEquals("b", session.focusedWindowId());
        assertEquals(12f, session.layout(W, H, D, false).gapPx, 0f);
        int[][] cases = {{310, 2128, 1060}, {-310, 1594, 1594}, {-340, 1060, 2128}, {310, 1594, 1594}};
        for (int[] step : cases) {
            HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
            HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(0, 1, step[0], start, true);
            assertTrue(session.commitResizedWidth(drag.windowIndex, drag.fromLeftEdge,
                    drag.snappedTier.fraction, start, W, H, D, false));
            HyperRibbonSession.LayoutSnapshot after = session.layout(W, H, D, false);
            assertEquals(step[1], after.boundsOf("a").width(), 0f);
            assertEquals(step[2], after.boundsOf("b").width(), 0f);
            assertEquals(step[1] + 6f, after.handles.get(0).screenX, 0f);
            assertEquals("b", session.focusedWindowId());
            assertFalse(after.scrollable);
        }
    }

    @Test public void asymmetricStopsLeaveNoExtraPixelsBetweenNativeCanvases() {
        for (int width : new int[]{2560, 1800, 3200, 2562}) {
            HyperRibbonSession session = new HyperRibbonSession();
            session.sync(Arrays.asList("a", "b"), true);
            for (float ratio : new float[]{1f / 3f, 2f / 3f}) {
                session.setWindowWidth("a", ratio);
                HyperRibbonSession.LayoutSnapshot snap = session.layout(width, 1688f, 2f, false);
                int pixels = 0;
                for (String id : snap.order) {
                    int pane = Math.round(snap.boundsOf(id).width());
                    pixels += CanvasSize.nativePaneWithin(pane, 1688, 320, width, 1688).width;
                }
                assertEquals(8, width - pixels);
                assertEquals(width * ratio, snap.handles.get(0).screenX, 1f);
            }
        }
    }

    @Test public void pairPresetsSurviveZoomRotationAndSwapWithoutResizingTheApps() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), false);
        assertTrue(session.setWindowWidth("b", 2f / 3f));
        assertFalse(session.setWindowWidth("a", 1f / 3f));
        HyperRibbonSession.LayoutSnapshot start = session.layout(H, W, D, false);
        assertEquals(706f, start.boundsOf("a").width(), 0f);
        assertTrue(session.enlarge("a", session.position(start, "b")));
        HyperRibbonSession.LayoutSnapshot zoom = session.layout(W, H, D, true);
        assertEquals(W, zoom.boundsOf("a").width(), 0f);
        assertFalse(zoom.isOnScreen("b"));
        assertEquals(2128f, zoom.boundsOf("b").width(), 0f);
        assertNull(session.resolveDividerDrag(0, 1, 400, zoom, true));
        assertTrue(session.restore(W, H, D, true));
        assertEquals("b", session.focusedWindowId());
        HyperRibbonSession.LayoutSnapshot restored = session.layout(W, H, D, true);
        assertEquals(1060f, restored.boundsOf("a").width(), 0f);
        assertTrue(session.moveToIndex("b", 0));
        assertEquals(1060f, session.layout(W, H, D, true).boundsOf("a").width(), 0f);
        assertFalse(session.commitResizedWidth(0, false, 0.5f, restored, W, H, D, true));
        assertTrue(session.fitEvenly(W, D, true));
        assertEquals(0.5f, session.widthFraction("b"), 0f);
    }

    @Test public void pairCannotCommitAStaleDragAfterReplacementOrOnItsOuterHandles() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        assertFalse(session.commitResizedWidth(0, true, 2f / 3f, start, W, H, D, false));
        assertFalse(session.commitResizedWidth(1, false, 2f / 3f, start, W, H, D, false));
        session.sync(Arrays.asList("a", "c"), true);
        assertFalse(session.commitResizedWidth(0, false, 2f / 3f, start, W, H, D, false));
        assertEquals(.5f, session.widthFraction("a"), 0f);
        assertEquals(.5f, session.widthFraction("c"), 0f);
        assertFalse(session.setWindowWidth("a", Float.NaN));
        for (int w : new int[]{1, 3, 5, 20, 1921}) {
            HyperRibbonSession.LayoutSnapshot view = session.layoutWithPreview(w, H, D, false, 0, 0.1f, 80f);
            assertTrue(view.boundsOf("a").width() > 0f);
            assertTrue(view.boundsOf("c").width() > 0f);
            assertEquals(0f, view.scrollX, 0f);
        }
    }

    @Test public void pairOverdragHysteresisAndFlickOnlySnapToComplementaryStops() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        List<HyperRibbonSession.WidthTier> tiers = HyperRibbonSession.widthTiers(true, 2);
        assertEquals(3, tiers.size());
        assertSame(tiers, HyperRibbonSession.widthTiers(false, 2));
        assertSame(tiers.get(1), HyperRibbonSession.snapTier(.5f, true, 2));
        for (int dir : new int[]{-1, 1}) {
            HyperRibbonSession.WidthTier target = tiers.get(1 + dir);
            assertSame(tiers.get(1), session.resolveEdgeDrag(0, false, dir * 270, 0,
                    start, true, tiers.get(1)).snappedTier);
            assertSame(target, session.resolveEdgeDrag(0, false, dir * 250, 0,
                    start, true, target).snappedTier);
            assertSame(tiers.get(1), session.resolveDividerDrag(0, 1, dir * 50, dir * 1600, start, true).snappedTier);
            assertSame(target, session.resolveDividerDrag(0, 1, dir * 90, dir * 1600, start, true).snappedTier);
            HyperRibbonSession.DragResolution over = session.resolveDividerDrag(0, 1, dir * W, start, true);
            assertSame(target, over.snappedTier);
            HyperRibbonSession.LayoutSnapshot end = preview(session, start, over, D);
            for (String id : session.order()) {
                assertTrue(end.boundsOf(id).width() >= W * HyperRibbonSession.MIN_WIDTH_FRAC - end.gapPx * .5f);
            }
            assertSame(start, session.layout(W, H, D, false));
        }
    }

    @Test public void growingCompactPanesCrossTheScrollingBoundaryWithoutHalvingTravel() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        session.setWindowWidth("c", HyperRibbonSession.MIN_WIDTH_FRAC);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        for (int dx = -960; dx <= 960; dx += 20) {
            HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(0, 1, dx, start, true);
            HyperRibbonSession.LayoutSnapshot live = preview(session, start, drag, D);
            assertEquals("dx " + dx, start.handles.get(1).screenX + dx, live.handles.get(1).screenX, 6f);
        }
    }

    @Test public void shrinkingBackToCentreKeepsTravelOnEitherSideOfTheDivider() {
        for (boolean fromLeft : new boolean[]{false, true}) {
            HyperRibbonSession session = new HyperRibbonSession();
            session.sync(Arrays.asList("a", "b", "c"), true);
            int target = fromLeft ? 2 : 0;
            int handle = fromLeft ? 2 : 1;
            String id = fromLeft ? "c" : "a";
            session.setWindowWidth(id, 0.5f);
            session.scrollToReveal(id, W, H, D, false);
            HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
            assertTrue(start.scrollable);
            // Once centred, only half of each further width change moves the grip.
            // At 3200 px the 612 px overflow plus 14 px of centred travel reaches 30%.
            int toCompact = Math.round((start.maxScroll + start.boundsOf(id).width()
                    - W * HyperRibbonSession.PRESET_COMPACT) / 2f);
            assertEquals(626, toCompact);
            for (int travel = 0; travel <= 640; travel += 16) {
                float dx = fromLeft ? travel : -travel;
                HyperRibbonSession.DragResolution drag = session.resolveEdgeDrag(target, fromLeft, dx, start, true);
                HyperRibbonSession.LayoutSnapshot live = preview(session, start, drag, D);
                float moved = Math.abs(live.handles.get(handle).screenX - start.handles.get(handle).screenX);
                if (travel <= toCompact) {
                    assertEquals(start.handles.get(handle).screenX + dx, live.handles.get(handle).screenX, 6f);
                } else {
                    assertFalse(live.scrollable);
                    assertTrue("past compact the grip resists overdrag", moved > toCompact && moved < travel);
                }
            }
            assertTrue(session.commitResizedWidth(target, fromLeft, HyperRibbonSession.PRESET_COMPACT,
                    start, W, H, D, false));
            HyperRibbonSession.LayoutSnapshot end = session.layout(W, H, D, false);
            assertFalse(end.scrollable);
            assertEquals(end.boundsOf("a").left, W - end.boundsOf("c").right, 1f);
        }
    }

    @Test public void rightClippedPaneStaysAnchoredAndReversingCanClearTheIndicatedTier() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c", "d"), true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(H, W, D, false);
        assertTrue(start.isPartiallyOffScreen("d"));
        HyperRibbonSession.DragResolution expand = session.resolveDividerDrag(2, 3, -230, start, false);
        assertTrue(expand.fromLeftEdge);
        assertEquals(HyperRibbonSession.PRESET_HALF, expand.snappedTier.fraction, 0f);
        HyperRibbonSession.LayoutSnapshot live = preview(session, start, expand, D);
        assertEquals(start.boundsOf("d").right, live.boundsOf("d").right, 1f);
        assertEquals(start.handles.get(3).screenX - 230, live.handles.get(3).screenX, 2f);
        HyperRibbonSession.DragResolution back = session.resolveEdgeDrag(3, true, -80, 0, start, false, expand.snappedTier);
        assertNull(back.snappedTier);
        assertEquals(start.handles.get(3).screenX - 80, preview(session, start, back, D).handles.get(3).screenX, 2f);
        assertSame(start, session.layout(H, W, D, false));
    }

    @Test public void clippedPaneDoesNotRevealItselfWhenGrippedOrReleasedAtTheSameTier() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c", "d", "e", "f"), false);
        session.setScrollX(300, 1440, 2209, 2.5f, false);
        HyperRibbonSession.LayoutSnapshot start = session.layout(1440, 2209, 2.5f, false);
        HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(0, 1, 40, start, false);
        HyperRibbonSession.LayoutSnapshot live = preview(session, start, drag, 2.5f);
        assertEquals(start.handles.get(1).screenX + 40f, live.handles.get(1).screenX, 2f);
        assertEquals(start.boundsOf("a").left, live.boundsOf("a").left, 0f);
        assertFalse(session.commitResizedWidth(0, false, drag.snappedTier.fraction, start, 1440, 2209, 2.5f, false));
        assertEquals(300f, session.scrollX(), 0f);
        assertTrue(session.commitResizedWidth(0, false, HyperRibbonSession.PRESET_WIDE, start, 1440, 2209, 2.5f, false));
        assertEquals(300f, session.scrollX(), 0f);
    }

    @Test public void magneticMidpointHasHysteresisButAFlickStillAdvances() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        session.setWindowWidth("a", HyperRibbonSession.PRESET_HALF);
        HyperRibbonSession.LayoutSnapshot start = session.layout(W, H, D, false);
        HyperRibbonSession.WidthTier half = HyperRibbonSession.snapTier(0.454f, true);
        HyperRibbonSession.WidthTier compact = HyperRibbonSession.snapTier(0.30f, true);
        assertSame(half, session.resolveEdgeDrag(0, false, -250, 0, start, true, half).snappedTier);
        assertSame(compact, session.resolveEdgeDrag(0, false, -240, 0, start, true, compact).snappedTier);
        assertSame(compact, session.resolveEdgeDrag(0, false, -282, 0, start, true, half).snappedTier);
        assertSame(half, session.resolveEdgeDrag(0, false, -50, -1600, start, true, half).snappedTier);
        assertSame(compact, session.resolveEdgeDrag(0, false, -82, -1600, start, true, half).snappedTier);
    }

    @Test public void rotationKeepsCompactStartingWidthAndStaleCommitCannotTargetAnotherPane() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(H, W, D, false);
        HyperRibbonSession.DragResolution drag = session.resolveDividerDrag(0, 1, 30, start, false);
        assertNull(drag.snappedTier);
        assertEquals(start.handles.get(1).screenX + 30, preview(session, start, drag, D).handles.get(1).screenX, 1f);
        session.moveWindow("a", 1);
        assertFalse(session.commitResizedWidth(0, false, HyperRibbonSession.PRESET_FULL, start, H, W, D, false));
        assertEquals(HyperRibbonSession.PRESET_COMPACT, session.widthFraction("b"), 0f);
    }

    @Test public void sharedLayoutSurvivesFocusAndPreviewButNotMutations() {
        HyperRibbonSession session = new HyperRibbonSession();
        List<String> ids = Arrays.asList("a", "b", "c", "d", "e");
        session.sync(ids, true);
        HyperRibbonSession.LayoutSnapshot initial = session.layout(W, H, D, false);
        session.focus("a");
        session.sync(ids, true);
        assertSame(initial, session.layout(W, H, D, false));
        session.layoutWithPreview(W, H, D, false, 1, 0.7f, 80f);
        assertSame(initial, session.layout(W, H, D, false));
        assertTrue(session.scrollBy(120f, W, H, D, false));
        HyperRibbonSession.LayoutSnapshot scrolled = session.layout(W, H, D, false);
        assertNotSame(initial, scrolled);
        assertEquals(120f, scrolled.scrollX, 0.01f);
        session.setWindowWidth("a", 0.7f);
        HyperRibbonSession.LayoutSnapshot wider = session.layout(W, H, D, false);
        assertTrue(wider.boundsOf("a").width() > scrolled.boundsOf("a").width());
        session.moveWindow("a", 1);
        assertEquals("b", session.layout(W, H, D, false).order.get(0));
        assertEquals("a", wider.order.get(0));
        session.sync(Arrays.asList("a", "c"), true);
        assertNull(session.layout(W, H, D, false).boundsOf("b"));
        session.clear();
        assertTrue(session.layout(W, H, D, false).order.isEmpty());
    }

    @Test public void sharedLayoutTracksDensityRotationAndFullscreen() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), true);
        HyperRibbonSession.LayoutSnapshot base = session.layout(W, H, D, false);
        HyperRibbonSession.LayoutSnapshot full = session.layout(W, H, D, true);
        assertNotSame(base, full);
        HyperRibbonSession.LayoutSnapshot rotated = session.layout(H, W, D, true);
        assertNotSame(full, rotated);
        assertNotSame(rotated, session.layout(H, W, 1f, true));
    }

    @Test public void phonePortraitUsesLargeMainPaneAndSidePeekInsteadOfFiftyFiftyPair() {
        float pw = 1272f, ph = 2573f, pd = 3.5f; // ~363dp portrait phone
        HyperRibbonSession session = new HyperRibbonSession();
        // 1 app: 84% main on left + compact add slot on right
        session.sync(Collections.singletonList("a"), false, true);
        HyperRibbonSession.LayoutSnapshot single = session.layout(pw, ph, pd, false);
        assertTrue(single.compactPortrait);
        assertFalse(single.pairSplit);
        assertNotNull(single.addSlot);
        assertEquals(Math.round(pw * HyperRibbonSession.PHONE_PORTRAIT_MAIN), single.boundsOf("a").width(), 1f);
        assertTrue(single.addSlot.left > single.boundsOf("a").right);
        assertTrue(single.addSlot.width() > 30f * pd);

        // 2 apps: both keep 84% main width, scrollable ribbon with 2nd app peeking on side edge
        session.sync(Arrays.asList("a", "b"), false, true);
        HyperRibbonSession.LayoutSnapshot pair = session.layout(pw, ph, pd, false);
        assertTrue(pair.compactPortrait);
        assertFalse(pair.pairSplit);
        assertTrue(pair.scrollable);
        assertNull(pair.addSlot);
        assertEquals(Math.round(pw * HyperRibbonSession.PHONE_PORTRAIT_MAIN), pair.boundsOf("a").width(), 1f);
        assertEquals(Math.round(pw * HyperRibbonSession.PHONE_PORTRAIT_MAIN), pair.boundsOf("b").width(), 1f);
        assertTrue(pair.isOnScreen("a"));
        assertFalse(pair.isPartiallyOffScreen("a"));
        assertTrue(pair.isOnScreen("b"));
        assertTrue(pair.isPartiallyOffScreen("b"));
        float peekWidthDp = (pw - pair.boundsOf("b").left) / pd;
        assertTrue("Second app peek should be clearly visible and tappable: " + peekWidthDp,
                peekWidthDp >= 38f && peekWidthDp <= 64f);
        assertEquals("b", pair.peekAt(pw - 10f * pd));

        // Tapping peek reveals B as main pane and moves A into left peek with zero width resize
        assertTrue(session.scrollToReveal("b", pw, ph, pd, false));
        HyperRibbonSession.LayoutSnapshot revealedB = session.layout(pw, ph, pd, false);
        assertEquals(pair.boundsOf("a").width(), revealedB.boundsOf("a").width(), 0f);
        assertEquals(pair.boundsOf("b").width(), revealedB.boundsOf("b").width(), 0f);
        assertFalse(revealedB.isPartiallyOffScreen("b"));
        assertTrue(revealedB.isPartiallyOffScreen("a"));
        assertEquals("a", revealedB.peekAt(10f * pd));

        // 3 apps: middle app centers so both left and right neighbours peek
        session.sync(Arrays.asList("a", "b", "c"), false, true);
        assertTrue(session.scrollToReveal("b", pw, ph, pd, false));
        HyperRibbonSession.LayoutSnapshot middle = session.layout(pw, ph, pd, false);
        assertTrue(middle.isOnScreen("a") && middle.isPartiallyOffScreen("a"));
        assertTrue(middle.isOnScreen("b") && !middle.isPartiallyOffScreen("b"));
        assertTrue(middle.isOnScreen("c") && middle.isPartiallyOffScreen("c"));
    }

    @Test public void phonePortraitToLandscapeRotationTransitionsBetweenMainPeekAndPairSplit() {
        float pw = 1272f, ph = 2573f, pd = 3.5f;
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), false, true);
        assertEquals(HyperRibbonSession.PHONE_PORTRAIT_MAIN, session.widthFraction("a"), 0.001f);
        assertFalse(session.usesPairSplit());

        // Phone portrait tiers allow independent resizing without pairing coupling
        assertEquals(4, HyperRibbonSession.widthTiers(false, 2, true).size());
        assertTrue(session.setWindowWidth("a", HyperRibbonSession.PHONE_PORTRAIT_WIDE));
        assertEquals(HyperRibbonSession.PHONE_PORTRAIT_WIDE, session.widthFraction("a"), 0.001f);
        assertEquals(HyperRibbonSession.PHONE_PORTRAIT_MAIN, session.widthFraction("b"), 0.001f);

        // Rotate to landscape -> switches back to normal 50/50 side-by-side pair split
        assertTrue(session.sync(Arrays.asList("a", "b"), true, false));
        assertTrue(session.usesPairSplit());
        assertEquals(0.5f, session.widthFraction("a"), 0.001f);
        assertEquals(0.5f, session.widthFraction("b"), 0.001f);
        HyperRibbonSession.LayoutSnapshot land = session.layout(ph, pw, pd, false);
        assertTrue(land.pairSplit);
        assertFalse(land.compactPortrait);
        assertFalse(land.scrollable);
    }

    @Test public void phonePortraitSnapReduceToSingleAndRotateRestoreWorkCleanly() {
        float pw = 1272f, ph = 2573f, pd = 3.5f;
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), false, true);
        HyperRibbonSession.LayoutSnapshot start = session.layout(pw, ph, pd, false);
        float startW = start.boundsOf("b").width();

        // 1. Slow pan past midpoint snaps to nearest full main pane (b) and updates focus with zero resize
        assertTrue(session.scrollBy(pw * 0.55f, pw, ph, pd, false));
        assertEquals("b", session.snapToNearestMainWindow(pw, ph, pd, false));
        assertEquals("b", session.focusedWindowId());
        HyperRibbonSession.LayoutSnapshot snappedMid = session.layout(pw, ph, pd, false);
        assertEquals(startW, snappedMid.boundsOf("b").width(), 0f);
        assertFalse(snappedMid.isPartiallyOffScreen("b"));
        assertTrue(snappedMid.isPartiallyOffScreen("a"));
        assertTrue(snappedMid.isPartiallyOffScreen("c"));

        // Pan all the way toward c -> snaps to c
        assertTrue(session.scrollBy(pw * 0.7f, pw, ph, pd, false));
        assertEquals("c", session.snapToNearestMainWindow(pw, ph, pd, false));
        assertEquals("c", session.focusedWindowId());
        assertFalse(session.layout(pw, ph, pd, false).isPartiallyOffScreen("c"));

        // 2. Reducing from custom-width multi-pane to single window restores 84% main + valid add slot
        session.sync(Arrays.asList("a", "b"), false, true);
        assertTrue(session.setWindowWidth("a", HyperRibbonSession.PHONE_PORTRAIT_HALF));
        assertTrue(session.sync(Collections.singletonList("a"), false, true));
        assertEquals(HyperRibbonSession.PHONE_PORTRAIT_MAIN, session.widthFraction("a"), 0.001f);
        HyperRibbonSession.LayoutSnapshot single = session.layout(pw, ph, pd, false);
        assertEquals(Math.round(pw * HyperRibbonSession.PHONE_PORTRAIT_MAIN), single.boundsOf("a").width(), 1f);
        assertNotNull(single.addSlot);

        // 3. Enlarged 2nd window in landscape pair, rotated to phone portrait, then restored reveals 2nd window as full main
        HyperRibbonSession rot = new HyperRibbonSession();
        rot.sync(Arrays.asList("a", "b"), true, false);
        rot.focus("b");
        HyperRibbonSession.Position origin = rot.position(rot.layout(ph, pw, pd, false), "b");
        assertTrue(rot.enlarge("b", origin));
        rot.sync(Arrays.asList("a", "b"), false, true);
        assertTrue(rot.restore(pw, ph, pd, false));
        HyperRibbonSession.LayoutSnapshot afterRestore = rot.layout(pw, ph, pd, false);
        assertEquals("b", rot.focusedWindowId());
        assertFalse("Restored focused window must be full main, not clipped peek", afterRestore.isPartiallyOffScreen("b"));
        assertTrue(afterRestore.isPartiallyOffScreen("a"));
    }

    @Test public void moveAfterPlacesNewOrExistingWindowImmediatelyRightOfAnchor() {
        HyperRibbonSession s = new HyperRibbonSession();
        s.sync(Arrays.asList("a", "b", "c"), false, true);
        // Move trailing window right after first window
        assertTrue(s.moveAfter("c", "a"));
        assertEquals(Arrays.asList("a", "c", "b"), s.order());
        // Already immediately right -> no-op
        assertFalse(s.moveAfter("c", "a"));
        // Move leading window right after middle window
        assertTrue(s.moveAfter("a", "c"));
        assertEquals(Arrays.asList("c", "a", "b"), s.order());
        // Self or unknown anchor -> no-op
        assertFalse(s.moveAfter("a", "a"));
        assertFalse(s.moveAfter("a", "missing"));
        assertFalse(s.moveAfter("missing", "a"));
        // Sequential batch insertion right of c: [c, a, b, d, e] -> [c, d, e, a, b]
        s.sync(Arrays.asList("c", "a", "b", "d", "e"), false, true);
        assertTrue(s.moveAfter("d", "c"));
        assertTrue(s.moveAfter("e", "d"));
        assertEquals(Arrays.asList("c", "d", "e", "a", "b"), s.order());

        // Moving an existing window right of anchor followed by focus+reveal keeps widths intact and reveals it
        float pw = 1272f, ph = 2573f, pd = 3.5f;
        float widthBefore = s.widthFraction("b");
        assertTrue(s.moveAfter("b", "c"));
        assertEquals(Arrays.asList("c", "b", "d", "e", "a"), s.order());
        assertEquals(widthBefore, s.widthFraction("b"), 0f);
        s.focus("b");
        s.scrollToReveal("b", pw, ph, pd, false);
        HyperRibbonSession.LayoutSnapshot after = s.layout(pw, ph, pd, false);
        assertFalse(after.isPartiallyOffScreen("b"));
        assertTrue(after.boundsOf("c").right < after.boundsOf("b").left);
    }

    @Test public void landscapeVerticalRibbonProvidesFullWidthMainAndTopBottomPeeks() {
        float lw = 2400f, lh = 1080f, ld = 3f;
        HyperRibbonSession session = new HyperRibbonSession();

        // 1 window: full width, 84% height anchored at top margin with bottom add slot
        assertTrue(session.sync(Collections.singletonList("game1"), true, false, true));
        assertTrue(session.vertical());
        assertTrue(session.snapsToMainWindow());
        assertFalse(session.usesPairSplit());
        HyperRibbonSession.LayoutSnapshot single = session.layout(lw, lh, ld, false);
        assertTrue(single.vertical);
        StageLayout.Bounds g1Single = single.boundsOf("game1");
        assertEquals(0f, g1Single.left, 0f);
        assertEquals(lw, g1Single.right, 0f);
        assertEquals(Math.round(lh * HyperRibbonSession.VERTICAL_MAIN), g1Single.height(), 1f);
        assertNotNull(single.addSlot);
        assertTrue(single.addSlot.top > g1Single.bottom);

        // 2 windows (dual games): keeps 84% main + edge peek instead of 50/50 split
        assertTrue(session.sync(Arrays.asList("game1", "game2"), true, false, true));
        assertFalse(session.usesPairSplit());
        session.focus("game1");
        session.scrollToReveal("game1", lw, lh, ld, false);
        HyperRibbonSession.LayoutSnapshot pair = session.layout(lw, lh, ld, false);
        assertTrue(pair.scrollable);
        assertFalse(pair.isPartiallyOffScreen("game1"));
        assertTrue(pair.isOnScreen("game2"));
        assertTrue(pair.isPartiallyOffScreen("game2"));
        // Tapping bottom exposed peek reveals game2
        float bottomPeekY = lh - 10f;
        assertEquals("game2", pair.peekAt(lw * 0.2f, bottomPeekY));
        assertTrue(pair.prefersPan(lw * 0.2f, bottomPeekY, 80f, false, "game2"));
        assertTrue(session.scrollToReveal("game2", lw, lh, ld, false));
        HyperRibbonSession.LayoutSnapshot onG2 = session.layout(lw, lh, ld, false);
        assertFalse(onG2.isPartiallyOffScreen("game2"));
        assertTrue(onG2.isPartiallyOffScreen("game1"));
        // Tapping top exposed peek reveals game1
        assertEquals("game1", onG2.peekAt(lw * 0.8f, 10f));

        // 3 windows: middle window centers vertically so both top and bottom edges peek
        assertTrue(session.sync(Arrays.asList("game1", "game2", "game3"), true, false, true));
        session.focus("game2");
        session.scrollToReveal("game2", lw, lh, ld, false);
        HyperRibbonSession.LayoutSnapshot mid = session.layout(lw, lh, ld, false);
        assertFalse(mid.isPartiallyOffScreen("game2"));
        assertTrue(mid.isOnScreen("game1") && mid.isPartiallyOffScreen("game1"));
        assertTrue(mid.isOnScreen("game3") && mid.isPartiallyOffScreen("game3"));
        assertEquals(lh * 0.5f, (mid.boundsOf("game2").top + mid.boundsOf("game2").bottom) * 0.5f, 1f);
        assertEquals("game1", mid.peekAt(lw * 0.3f, 8f));
        assertEquals("game3", mid.peekAt(lw * 0.3f, lh - 8f));
        assertEquals("game1", mid.dividerPeekTarget("game1", "game2", mid.boundsOf("game1").bottom - 4f));
        assertEquals("game3", mid.dividerPeekTarget("game2", "game3", mid.boundsOf("game3").top + 4f));

        // Portrait rotation disables vertical mode automatically; returning to landscape restores it
        assertTrue(session.sync(Arrays.asList("game1", "game2", "game3"), false, true, true));
        assertFalse(session.vertical());
        assertTrue(session.compactPortrait());
        assertTrue(session.sync(Arrays.asList("game1", "game2", "game3"), true, false, true));
        assertTrue(session.vertical());
        assertFalse(session.compactPortrait());
    }

    @Test public void landscapeVerticalSnapResizeEnlargeAndFitEvenlyWorkAlongVerticalAxis() {
        float lw = 3200f, lh = 2136f, ld = 2.75f;
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b", "c"), true, false, true);
        session.focus("a");
        session.scrollToReveal("a", lw, lh, ld, false);

        // Scroll past midpoint and snap to nearest main window (b)
        assertTrue(session.scrollBy(lh * 0.65f, lw, lh, ld, false));
        assertEquals("b", session.snapToNearestMainWindow(lw, lh, ld, false));
        assertEquals("b", session.focusedWindowId());
        assertFalse(session.layout(lw, lh, ld, false).isPartiallyOffScreen("b"));

        // Dragging bottom divider of b upward shrinks b to 68% tier
        HyperRibbonSession.LayoutSnapshot beforeDrag = session.layout(lw, lh, ld, false);
        HyperRibbonSession.DragResolution res = session.resolveDividerDrag(1, 2, -lh * 0.16f, beforeDrag, true);
        assertNotNull(res);
        assertEquals(1, res.windowIndex);
        assertEquals(HyperRibbonSession.VERTICAL_WIDE, res.snappedTier.fraction, 0.001f);
        assertTrue(session.commitResizedWidth(res.windowIndex, res.fromLeftEdge, res.snappedTier.fraction,
                beforeDrag, lw, lh, ld, false));
        assertEquals(HyperRibbonSession.VERTICAL_WIDE, session.widthFraction("b"), 0.001f);

        // Enlarge and restore preserves vertical bounds and custom height
        HyperRibbonSession.Position origin = session.position(session.layout(lw, lh, ld, false), "b");
        assertTrue(session.enlarge("b", origin));
        HyperRibbonSession.LayoutSnapshot enlarged = session.layout(lw, lh, ld, false);
        assertTrue(enlarged.vertical);
        assertEquals(lw, enlarged.boundsOf("b").width(), 0f);
        assertTrue(enlarged.isOnScreen("b"));
        assertFalse(enlarged.isOnScreen("a"));
        assertFalse(enlarged.isOnScreen("c"));
        assertTrue(session.restore(lw, lh, ld, false));
        assertEquals(HyperRibbonSession.VERTICAL_WIDE, session.widthFraction("b"), 0.001f);

        // Fit evenly stacks all 3 windows inside viewport height with zero overflow
        assertTrue(session.fitEvenly(lh, ld, true));
        HyperRibbonSession.LayoutSnapshot even = session.layout(lw, lh, ld, false);
        assertFalse(even.scrollable);
        for (String id : even.order) {
            assertTrue(even.isOnScreen(id));
            assertFalse(even.isPartiallyOffScreen(id));
        }
    }

    @Test public void verticalResizeExpansionRevealsFullPaneAndFourPanePhoneFitEvenlyHasZeroOverflow() {
        float pw = 2400f, ph = 1080f, pd = 3f;

        // 1. Expanding middle pane from 50% to 84% or 92% via bottom or top divider keeps it unclipped
        for (float targetFrac : new float[]{HyperRibbonSession.VERTICAL_MAIN, HyperRibbonSession.PRESET_FULL}) {
            for (boolean fromTop : new boolean[]{false, true}) {
                HyperRibbonSession s = new HyperRibbonSession();
                s.sync(Arrays.asList("a", "b", "c"), true, false, true);
                s.setWindowWidth("a", HyperRibbonSession.VERTICAL_HALF);
                s.setWindowWidth("b", HyperRibbonSession.VERTICAL_HALF);
                s.setWindowWidth("c", HyperRibbonSession.VERTICAL_HALF);
                s.focus("b");
                s.scrollToReveal("b", pw, ph, pd, false);
                HyperRibbonSession.LayoutSnapshot start = s.layout(pw, ph, pd, false);
                assertTrue(s.commitResizedWidth(1, fromTop, targetFrac, start, pw, ph, pd, false));
                HyperRibbonSession.LayoutSnapshot after = s.layout(pw, ph, pd, false);
                assertEquals(targetFrac, s.widthFraction("b"), 0.001f);
                assertTrue(after.isOnScreen("b"));
                assertFalse("Expanded vertical pane must remain fully visible, not clipped",
                        after.isPartiallyOffScreen("b"));
            }
        }

        // 2. Four panes fit evenly into 360dp-tall phone landscape with zero scroll overflow
        HyperRibbonSession four = new HyperRibbonSession();
        four.sync(Arrays.asList("g1", "g2", "g3", "g4"), true, false, true);
        assertTrue(four.fitEvenly(ph, pd, true));
        HyperRibbonSession.LayoutSnapshot even4 = four.layout(pw, ph, pd, false);
        assertEquals(0f, even4.maxScroll, 0.01f);
        assertFalse(even4.scrollable);
        for (String id : even4.order) {
            assertTrue(even4.isOnScreen(id));
            assertFalse(even4.isPartiallyOffScreen(id));
        }

        // 3. Tablet 5-pane trailing focus survives landscape-vertical -> portrait-horizontal -> landscape-vertical
        HyperRibbonSession tablet = new HyperRibbonSession();
        List<String> five = Arrays.asList("w1", "w2", "w3", "w4", "w5");
        tablet.sync(five, true, false, true);
        tablet.focus("w5");
        tablet.scrollToReveal("w5", W, H, D, false);
        assertTrue(tablet.sync(five, false, false, true));
        assertFalse(tablet.vertical());
        assertEquals("w5", tablet.focusedWindowId());
        assertTrue(tablet.scrollToReveal("w5", H, W, D, false));
        HyperRibbonSession.LayoutSnapshot portraitSnap = tablet.layout(H, W, D, false);
        assertTrue(portraitSnap.isOnScreen("w5"));
        assertFalse(portraitSnap.isPartiallyOffScreen("w5"));
        assertTrue(tablet.sync(five, true, false, true));
        assertTrue(tablet.vertical());
        assertTrue(tablet.scrollToReveal("w5", W, H, D, false));
        assertFalse(tablet.layout(W, H, D, false).isPartiallyOffScreen("w5"));
    }

    @Test public void menuHasFourDistinctPairWidthsAndDoubleTapRestoresEqualPanes() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a","b"), true);
        float previous = 0;
        for(float width : new float[]{.5f, 2f/3f, .8f, HyperRibbonSession.PRESET_FULL}) {
            session.setMenuWidth("a", width);
            float pixels = session.layout(W,H,D,false).boundsOf("a").width();
            assertTrue(pixels > previous);
            assertEquals(1f, session.widthFraction("a") + session.widthFraction("b"), .001f);
            previous = pixels;
        }
        assertTrue(session.equalizePair("a","b"));
        assertEquals(.5f, session.widthFraction("a"), .001f);
        assertEquals(.5f, session.widthFraction("b"), .001f);
    }
}
