package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class OpenCanvasLayoutTest {
    private static final int W = 2520;
    private static final int H = 1680;
    private static final float D = 2.625f; // Exact OPPO OPD2515 (420dpi) reference!

    @Test public void pairFollowsFingerAcrossBothEdgesWithOnlyLightMagneticStops() {
        for (boolean stacked : new boolean[]{false, true}) {
            OpenCanvasSession session = pair();
            session.setPairAxis(stacked ? OpenCanvasPair.Axis.STACKED : OpenCanvasPair.Axis.SIDE_BY_SIDE);
            OpenCanvasLayout base = session.layout(W, H, D);
            assertEquals(1, base.dividerCount());
            assertEquals(!stacked, base.divider(0).verticalBar);
            float gap = Math.round(D * OpenCanvasLayout.GAP_DP);
            float space = (stacked ? H : W) - gap;
            float previous = 0f;
            for (int step = 0; step <= 1000; step++) {
                float raw = step / 1000f;
                float coord = gap / 2 + raw * space;
                OpenCanvasLayout.DividerDragOutcome drag = base.resolveDividerDrag(0, coord);
                float pos = drag.pairPosition;
                assertEquals(OpenCanvasLayout.DragAction.SET_PAIR_POSITION, drag.action);
                assertTrue(pos >= previous && pos - previous < .002f || step == 0);
                previous = pos;
                if (raw >= .05f && raw <= .95f) assertEquals(raw, pos, .0081f);
                if (raw < .05f) assertEquals(.05f, pos, 0f);
                if (raw > .95f) assertEquals(.95f, pos, 0f);
                if (step == 303 || step == 496 || step == 707) {
                    assertNotNull(drag.hintText);
                    assertEquals(Math.round(raw * 10) / 10f, pos, 0f);
                }
                if (step == 620 || step == 810) assertNull(drag.hintText);
                StageLayout.Bounds a = drag.previewRects[0], b = drag.previewRects[1];
                assertEquals(drag.dividerCoord, (stacked ? a.bottom : a.right) + gap / 2, .001f);
                assertEquals(gap, stacked ? b.top - a.bottom : b.left - a.right, .001f);
                assertEquals(space * Math.max(.25f, pos), stacked ? a.height() : a.width(), .001f);
                assertEquals(space * Math.max(.25f, 1f - pos), stacked ? b.height() : b.width(), .001f);
            }
            // A preview alone (including a cancelled drag) never changes the session.
            assertEquals(0, session.expandedCount());
            assertEquals(.5f, session.pair().split(), 0f);
        }
    }

    private static OpenCanvasSession pair() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(java.util.Arrays.asList("a", "b"));
        return session;
    }

    @Test public void pairCommitsExactSeamAndKeepsRealCanvasesWhenSwitchingFocusOrOverview() {
        for (OpenCanvasPair.Axis axis : OpenCanvasPair.Axis.values()) {
            for (int width : new int[]{W, H}) {
                int height = width == W ? H : W;
                OpenCanvasSession s = pair();
                s.setPairAxis(axis);
                boolean stacked = axis == OpenCanvasPair.Axis.STACKED || axis == OpenCanvasPair.Axis.AUTO && height > width;
                float gap = Math.round(D * OpenCanvasLayout.GAP_DP);
                float space = (stacked ? height : width) - gap;
                for (float pos : new float[]{.65f, .9f, .8f, .76f, .75f, .35f, .05f, .22f, .25f, .5f}) {
                    OpenCanvasLayout base = s.layout(width, height, D);
                    OpenCanvasLayout.DividerDragOutcome drag = base.resolveDividerDrag(0, pos * space + gap / 2);
                    s.setDividerPosition(drag.pairPosition);
                    OpenCanvasLayout layout = s.layout(width, height, D);
                    StageLayout.Bounds a = layout.visibleSlice(0), b = layout.visibleSlice(1);
                    assertEquals(pos * space, stacked ? a.height() : a.width(), .001f);
                    assertEquals((1f - pos) * space, stacked ? b.height() : b.width(), .001f);
                    boolean over = pos < .25f || pos > .75f;
                    assertEquals(over ? 1 : 0, s.expandedCount());
                    assertEquals(over, layout.isPeeking(1 - s.focusedSlot()));
                    assertFalse(layout.isPeeking(s.focusedSlot()));
                    OpenCanvasLayout other = layout.focusedOn(1 - s.focusedSlot());
                    if (over) {
                        assertTrue(other.isPeeking(s.focusedSlot()));
                        StageLayout.Bounds remembered = other.visibleSlice(1 - s.focusedSlot());
                        assertEquals(.35f * space, stacked ? remembered.height() : remembered.width(), .001f);
                    }
                    s.setOverview(true);
                    OpenCanvasLayout overview = s.layout(width, height, D);
                    for (int i = 0; i < 2; i++) {
                        StageLayout.Bounds screen = layout.screenBounds(i);
                        assertEquals(stacked ? width : height, stacked ? screen.width() : screen.height(), 0f);
                        for (OpenCanvasLayout view : new OpenCanvasLayout[]{layout, other, overview}) {
                            assertEquals(screen.width(), view.canvasPane(i).width(), .001f);
                            assertEquals(screen.height(), view.canvasPane(i).height(), .001f);
                        }
                    }
                    s.setOverview(false);
                }
            }
        }
    }

    @Test public void pickingUpASeamDoesNotRecenterAPartiallyClippedApp() {
        for (int width : new int[]{W, H}) {
            for (float p : new float[]{.91f, .09f}) {
                OpenCanvasSession s = pair();
                s.setDividerPosition(.63f);
                s.setDividerPosition(p);
                for (int focus = 0; focus < 2; focus++) {
                    s.focusSlot(focus);
                    OpenCanvasLayout base = s.layout(width, width == W ? H : W, D);
                    OpenCanvasLayout.DividerSpec seam = base.divider(0);
                    float center = seam.verticalBar ? (seam.bounds.left + seam.bounds.right) / 2f
                            : (seam.bounds.top + seam.bounds.bottom) / 2f;
                    StageLayout.Bounds[] panes = base.resolveDividerDrag(0, center).previewRects;
                    for (int i = 0; i < 2; i++) {
                        StageLayout.Bounds prior = base.screenBounds(i);
                        assertEquals(prior.left, panes[i].left, .001f);
                        assertEquals(prior.right, panes[i].right, .001f);
                        assertEquals(prior.top, panes[i].top, .001f);
                        assertEquals(prior.bottom, panes[i].bottom, .001f);
                    }
                }
            }
        }
    }

    @Test
    public void threeAppZeroExpandedIsThreeEqualColumnsWithNonSquishingDividerDrag() {
        OpenCanvasLayout cols = new OpenCanvasLayout(W, H, D, 3, 0, false,
                new boolean[]{false, false, false}, OpenCanvasPair.DEFAULT);
        assertEquals(2, cols.dividerCount());
        assertEquals(OpenCanvasLayout.DividerRole.TRI_COLUMN, cols.divider(0).role);
        assertEquals(OpenCanvasLayout.DividerRole.TRI_COLUMN, cols.divider(1).role);

        float colW = cols.screenBounds(0).width();
        assertEquals(colW, cols.screenBounds(1).width(), 1f);
        assertEquals(colW, cols.screenBounds(2).width(), 1f);
        assertEquals(H, cols.screenBounds(0).height(), 1f);

        // Dragging divider 0 rightward grows slot 0 while pushing slot 1 & slot 2 off-screen at exact 1/3 width!
        OpenCanvasLayout.DividerDragOutcome expand0 = cols.resolveDividerDrag(0, W * 0.72f);
        assertEquals(OpenCanvasLayout.DragAction.EXPAND_SLOT, expand0.action);
        assertEquals(0, expand0.targetSlot);
        assertEquals("松手放大窗口", expand0.hintText);
        assertEquals(colW, expand0.previewRects[1].width(), 1f);
        assertEquals(colW, expand0.previewRects[2].width(), 1f);
        assertTrue(expand0.previewRects[2].left > W);

        // Dragging divider 1 leftward grows slot 2 while pushing slot 1 & slot 0 off-screen left at exact 1/3 width!
        OpenCanvasLayout.DividerDragOutcome expand2 = cols.resolveDividerDrag(1, W * 0.25f);
        assertEquals(OpenCanvasLayout.DragAction.EXPAND_SLOT, expand2.action);
        assertEquals(2, expand2.targetSlot);
        assertEquals(colW, expand2.previewRects[0].width(), 1f);
        assertEquals(colW, expand2.previewRects[1].width(), 1f);
        assertTrue(expand2.previewRects[0].right < 0f);
    }

    @Test
    public void threeAppOneExpandedFormsTwoPlusOneTStackWithZeroResizePan() {
        boolean[] oneExp = new boolean[]{false, false, true};
        OpenCanvasLayout focusTop = new OpenCanvasLayout(W, H, D, 3, 0, false,
                oneExp, OpenCanvasPair.DEFAULT);
        OpenCanvasLayout focusBot = new OpenCanvasLayout(W, H, D, 3, 2, false,
                oneExp, OpenCanvasPair.DEFAULT);

        // ZERO VirtualDisplay resize between top row & bottom row focus!
        for (int i = 0; i < 3; i++) {
            assertEquals(focusTop.canvasPane(i).width(), focusBot.canvasPane(i).width(), 0.01f);
            assertEquals(focusTop.canvasPane(i).height(), focusBot.canvasPane(i).height(), 0.01f);
        }
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusTop.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusTop.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.BOTTOM, focusTop.peekEdge(2));
        assertEquals(2, focusTop.dividerCount());
        assertEquals(OpenCanvasLayout.DividerRole.TSTACK_TOP_PAIR, focusTop.divider(0).role);
        assertEquals(OpenCanvasLayout.DividerRole.TSTACK_ROW, focusTop.divider(1).role);

        assertEquals(OpenCanvasLayout.PeekEdge.TOP, focusBot.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.TOP, focusBot.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusBot.peekEdge(2));

        // Dragging top-pair divider past 70% expands slot 0 into 2-expanded (左二右一)!
        OpenCanvasLayout.DividerDragOutcome toTwoExp = focusTop.resolveDividerDrag(0, W * 0.78f);
        assertEquals(OpenCanvasLayout.DragAction.EXPAND_SLOT, toTwoExp.action);
        assertEquals(0, toTwoExp.targetSlot);
        assertEquals("松手放大窗口", toTwoExp.hintText);
    }

    @Test
    public void threeAppTwoExpandedZoomsOutAllThreeWhenFocusingHalfRight() {
        boolean[] twoExp = new boolean[]{true, true, false};
        OpenCanvasLayout focusLeftTop = new OpenCanvasLayout(W, H, D, 3, 0, false,
                twoExp, OpenCanvasPair.DEFAULT);
        OpenCanvasLayout focusRightHalf = new OpenCanvasLayout(W, H, D, 3, 2, false,
                twoExp, OpenCanvasPair.DEFAULT);

        // ZERO VirtualDisplay resize between 24a (zoomed on left-top) and 24b (all 3 live)!
        for (int i = 0; i < 3; i++) {
            assertEquals(focusLeftTop.canvasPane(i).width(), focusRightHalf.canvasPane(i).width(), 0.01f);
            assertEquals(focusLeftTop.canvasPane(i).height(), focusRightHalf.canvasPane(i).height(), 0.01f);
        }

        // In 24a: slot 0 focused, slot 1 peeks bottom, slot 2 peeks right!
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusLeftTop.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.BOTTOM, focusLeftTop.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.RIGHT, focusLeftTop.peekEdge(2));

        // In 24b: ALL THREE fit cleanly on screen, with left 2 marked as live thumbnails!
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusRightHalf.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusRightHalf.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, focusRightHalf.peekEdge(2));
        assertTrue(focusRightHalf.isThumbnail(0));
        assertTrue(focusRightHalf.isThumbnail(1));
        assertFalse(focusRightHalf.isThumbnail(2));
    }

    @Test
    public void threeAppAllExpandedAlwaysPeeksBothOtherAppsSimultaneously() {
        boolean[] allExp = new boolean[]{true, true, true};
        OpenCanvasLayout f0 = new OpenCanvasLayout(W, H, D, 3, 0, false, allExp, OpenCanvasPair.DEFAULT);
        OpenCanvasLayout f1 = new OpenCanvasLayout(W, H, D, 3, 1, false, allExp, OpenCanvasPair.DEFAULT);
        OpenCanvasLayout f2 = new OpenCanvasLayout(W, H, D, 3, 2, false, allExp, OpenCanvasPair.DEFAULT);
        OpenCanvasLayout ov = new OpenCanvasLayout(W, H, D, 3, 0, true, allExp, OpenCanvasPair.DEFAULT);

        // ZERO VirtualDisplay resize across all 3 focus states & Overview!
        for (int i = 0; i < 3; i++) {
            assertEquals(W, f0.canvasPane(i).width(), 0.01f);
            assertEquals(f0.canvasPane(i).width(), f1.canvasPane(i).width(), 0.01f);
            assertEquals(f0.canvasPane(i).width(), f2.canvasPane(i).width(), 0.01f);
            assertEquals(f0.canvasPane(i).width(), ov.canvasPane(i).width(), 0.01f);
        }

        // Focus 0 (top-left): 1 peeks right, 2 peeks bottom!
        assertEquals(OpenCanvasLayout.PeekEdge.RIGHT, f0.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.BOTTOM, f0.peekEdge(2));
        // Focus 1 (top-right): 0 peeks left, 2 peeks bottom!
        assertEquals(OpenCanvasLayout.PeekEdge.LEFT, f1.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.BOTTOM, f1.peekEdge(2));
        // Focus 2 (bottom): BOTH 0 and 1 peek top simultaneously!
        assertEquals(OpenCanvasLayout.PeekEdge.TOP, f2.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.TOP, f2.peekEdge(1));

        // Overview shows all 3 inside screen bounds with no dividers!
        assertEquals(0, ov.dividerCount());
        for (int i = 0; i < 3; i++) {
            StageLayout.Bounds b = ov.screenBounds(i);
            assertNotNull(b);
            assertTrue(b.left >= 0f && b.right <= W);
            assertTrue(b.top >= 0f && b.bottom <= H);
        }
    }

    @Test public void emptySessionHasNoDividersOrHitTargets() {
        for (int width : new int[]{0, W, H}) {
            OpenCanvasLayout empty = new OpenCanvasLayout(width, width == W ? H : W, D,
                    0, -1, true, new boolean[0], OpenCanvasPair.DEFAULT);
            assertEquals(0, empty.dividerCount());
            assertEquals(-1, empty.slotAt(10f, 10f));
        }
    }
}
