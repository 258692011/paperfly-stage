package cn.paperfly.workbench;

import cn.paperfly.workbench.model.OpenCanvasPair;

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

    @Test public void foldedLeftPairKeepsBothDividersAndTargetsTheActualNeighbors() {
        for (int right = 0; right < 3; right++) {
            boolean[] expanded = {true, true, true};
            expanded[right] = false;
            int top = right == 0 ? 1 : 0;
            int bottom = right == 2 ? 1 : 2;
            for (int width : new int[]{W, H}) {
                int height = width == W ? H : W;
                OpenCanvasLayout folded = new OpenCanvasLayout(width, height, D, 3, right, false,
                        expanded, OpenCanvasPair.DEFAULT);
                assertEquals(2, folded.dividerCount());
                assertTrue(folded.divider(0).verticalBar);
                assertEquals(right, folded.divider(0).secondSlot);
                OpenCanvasLayout.DividerSpec row = folded.divider(1);
                assertFalse(row.verticalBar);
                assertEquals(top, row.firstSlot);
                assertEquals(bottom, row.secondSlot);
                StageLayout.Bounds a = folded.screenBounds(top), b = folded.screenBounds(bottom);
                assertEquals(a.left, row.bounds.left, .01f);
                assertEquals(a.right, row.bounds.right, .01f);
                assertEquals(a.bottom, row.bounds.top, .01f);
                assertEquals(b.top, row.bounds.bottom, .01f);
                assertTrue(row.bounds.right < folded.divider(0).bounds.left + .01f);
                for (int focus : new int[]{top, bottom}) {
                    OpenCanvasLayout zoom = folded.focusedOn(focus);
                    assertEquals(top, zoom.divider(1).firstSlot);
                    assertEquals(bottom, zoom.divider(1).secondSlot);
                    assertEquals(height / 2f, (zoom.divider(0).bounds.top + zoom.divider(0).bounds.bottom) / 2f, .01f);
                }
                assertEquals(0, new OpenCanvasLayout(width, height, D, 3, right, true,
                        expanded, OpenCanvasPair.DEFAULT).dividerCount());
            }
        }
    }

    @Test public void foldedLeftDividerZoomsEitherWayAndCanReturnToCenter() {
        for (int side = 0; side < 3; side++) {
            boolean[] expanded = {true, true, true};
            expanded[side] = false;
            OpenCanvasLayout folded = new OpenCanvasLayout(W, H, D, 3, side, false, expanded, OpenCanvasPair.DEFAULT);
            checkFoldedDrag(folded, side == 0 ? 1 : 0, side == 2 ? 1 : 2);
        }
    }

    private static void checkFoldedDrag(OpenCanvasLayout folded, int top, int bottom) {
        OpenCanvasLayout.DividerDragResult drag = new OpenCanvasLayout.DividerDragResult();
        for (int target : new int[]{top, bottom}) {
            float direction = target == top ? 1f : -1f;
            folded.resolveDividerDragInto(1, H * (.5f + direction * .08f), drag);
            assertEquals(OpenCanvasLayout.DragAction.NONE, drag.action);
            assertEquals(H * (.5f + direction * .08f), drag.dividerCoord, .01f);
            assertEquals(drag.dividerCoord, (drag.bottom[top] + drag.top[bottom]) / 2f, .01f);
            assertEquals(W / (float) H, (drag.right[top] - drag.left[top]) / (drag.bottom[top] - drag.top[top]), .001f);

            float threshold = H * (target == top ? .7f : .3f);
            folded.resolveDividerDragInto(1, threshold - direction, drag);
            assertEquals(OpenCanvasLayout.DragAction.NONE, drag.action);
            folded.resolveDividerDragInto(1, threshold, drag);
            assertEquals(OpenCanvasLayout.DragAction.FOCUS_SLOT, drag.action);
            assertEquals(target, drag.targetSlot);

            folded.resolveDividerDragInto(1, H * (.5f + direction * .5f), drag);
            assertEquals(OpenCanvasLayout.DragAction.FOCUS_SLOT, drag.action);
            assertEquals(target, drag.targetSlot);
            OpenCanvasLayout zoom = folded.focusedOn(target);
            for (int i = 0; i < 3; i++) {
                StageLayout.Bounds end = zoom.screenBounds(i);
                assertEquals(end.left, drag.left[i], .01f);
                assertEquals(end.right, drag.right[i], .01f);
                assertEquals(end.top, drag.top[i], .01f);
                assertEquals(end.bottom, drag.bottom[i], .01f);
                assertEquals(folded.canvasPane(i).width(), zoom.canvasPane(i).width(), .01f);
                assertEquals(folded.canvasPane(i).height(), zoom.canvasPane(i).height(), .01f);
            }
            folded.resolveDividerDragInto(1, H * .5f, drag);
            assertEquals(OpenCanvasLayout.DragAction.NONE, drag.action);
            assertEquals(-1, drag.targetSlot);
            assertNull(drag.hintText);
            assertEquals(folded.screenBounds(top).bottom, drag.bottom[top], .01f);
        }
    }

    @Test public void movingStackGripsUseSlotCentersEvenWithDifferentCanvasRatios() {
        OpenCanvasLayout folded = new OpenCanvasLayout(W, H, D, 3, 2, false,
                new boolean[]{true, true, false}, OpenCanvasPair.DEFAULT);
        OpenCanvasLayout.StackGrips grips = new OpenCanvasLayout.StackGrips();
        OpenCanvasLayout.DividerDragResult drag = new OpenCanvasLayout.DividerDragResult();
        for (float fraction : new float[]{.2f, .5f, .8f}) {
            folded.resolveDividerDragInto(1, fraction * H, drag);
            float cx = (drag.left[0] + drag.right[0]) * .5f;
            float columnX = drag.left[2] - folded.divider(0).bounds.width() * .5f;
            // A portrait app above a letterboxed landscape app.
            for (int i = 0; i < 2; i++) {
                StageLayout.Bounds slot = new StageLayout.Bounds(drag.left[i], drag.top[i], drag.right[i], drag.bottom[i]);
                StageLayout.Bounds content = i == 0 ? StageLayout.fitPortraitCanvas(slot, 900, 1600, true)
                        : StageLayout.fitCanvas(slot, 1920, 900);
                drag.setRect(i, content.left, content.top, content.right, content.bottom);
            }
            assertTrue(folded.trackLeftStack(drag.left, drag.top, drag.right, drag.bottom, grips));
            assertEquals(cx, grips.rowX, .5f);
            assertEquals(drag.dividerCoord, grips.rowY, .5f);
            assertEquals(columnX, grips.columnX, .01f);
            drag.top[1] = drag.bottom[0] - 2f;
            assertFalse(folded.trackLeftStack(drag.left, drag.top, drag.right, drag.bottom, grips));
        }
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

    @Test public void compactPhonePortraitUsesCrispOneToOnePanoramicTrioWithSafePeekStrips() {
        int pw = 1080, ph = 2400;
        float pd = 2.625f;
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(java.util.Collections.singletonList("a"));
        OpenCanvasLayout oneApp = session.layout(pw, ph, pd);
        assertTrue(oneApp.isCompactPhone());
        assertTrue(oneApp.isTrioPanoramic());
        assertEquals(3, oneApp.slotCount());
        assertEquals(0, oneApp.dividerCount());

        // Main window renders 1:1 with its logical canvas and leaves comfortable side/bottom peeks.
        assertEquals(oneApp.canvasPane(0).width(), oneApp.screenBounds(0).width(), 0.01f);
        assertEquals(oneApp.canvasPane(0).height(), oneApp.screenBounds(0).height(), 0.01f);
        assertEquals(OpenCanvasLayout.PeekEdge.RIGHT, oneApp.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.BOTTOM, oneApp.peekEdge(2));
        float rightPeekDp = oneApp.visibleSlice(1).width() / pd;
        float bottomPeekDp = oneApp.visibleSlice(2).height() / pd;
        assertTrue("Expected >= 40dp side peek, got " + rightPeekDp, rightPeekDp >= 40f);
        assertTrue("Expected >= 48dp bottom peek, got " + bottomPeekDp, bottomPeekDp >= 48f);

        // Adding 2nd and 3rd apps NEVER resizes existing windows' logical canvas.
        session.sync(java.util.Arrays.asList("a", "b", "c"));
        OpenCanvasLayout f0 = session.layout(pw, ph, pd);
        OpenCanvasLayout f1 = f0.focusedOn(1);
        OpenCanvasLayout f2 = f0.focusedOn(2);
        for (int i = 0; i < 3; i++) {
            assertEquals(oneApp.canvasPane(0).width(), f0.canvasPane(i).width(), 0.01f);
            assertEquals(oneApp.canvasPane(0).height(), f0.canvasPane(i).height(), 0.01f);
            assertEquals(f0.canvasPane(i).width(), f1.canvasPane(i).width(), 0.01f);
            assertEquals(f0.canvasPane(i).height(), f2.canvasPane(i).height(), 0.01f);
        }
        assertEquals(f0.canvasPane(0).width(), f0.screenBounds(0).width(), 0.01f);
        assertEquals(f1.canvasPane(1).width(), f1.screenBounds(1).width(), 0.01f);
        assertEquals(f2.canvasPane(2).width(), f2.screenBounds(2).width(), 0.01f);
        assertEquals(f2.canvasPane(2).height(), f2.screenBounds(2).height(), 0.01f);
        assertEquals(OpenCanvasLayout.PeekEdge.TOP, f2.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.TOP, f2.peekEdge(1));

        // Dragging the default panoramic seam translates panes without squishing.
        session.focusSlot(0);
        OpenCanvasLayout guarded = session.layout(pw, ph, pd);
        assertTrue(guarded.isTrioPanoramic());
        assertTrue(session.isPanoramicTrio());
        assertEquals(guarded, session.layout(pw, ph, pd));
        OpenCanvasLayout.DividerDragResult scratch = new OpenCanvasLayout.DividerDragResult();
        for (float frac : new float[]{0.80f, 0.50f, 0.20f}) {
            OpenCanvasLayout.DividerDragOutcome drag = guarded.resolveDividerDrag(0, pw * frac);
            guarded.resolveDividerDragInto(0, pw * frac, scratch);
            assertEquals(drag.action, scratch.action);
            assertEquals(drag.targetSlot, scratch.targetSlot);
            for (int i = 0; i < 3; i++) {
                assertEquals(guarded.screenBounds(i).width(), drag.previewRects[i].width(), 0.01f);
                assertEquals(guarded.screenBounds(i).height(), drag.previewRects[i].height(), 0.01f);
                assertEquals(drag.previewRects[i].left, scratch.left[i], 0.01f);
                assertEquals(drag.previewRects[i].right, scratch.right[i], 0.01f);
            }
        }
        OpenCanvasLayout.DividerDragOutcome dragMid = guarded.resolveDividerDrag(0, pw * 0.50f);
        assertEquals(OpenCanvasLayout.DragAction.FOCUS_SLOT, dragMid.action);
        assertEquals(1, dragMid.targetSlot);
    }

    @Test public void dockDropTargetsPhoneBottomEmptySlotOnceDockHides() {
        int pw = 1080, ph = 2400;
        float pd = 2.625f;
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(java.util.Collections.singletonList("a"));
        OpenCanvasLayout layout = session.layout(pw, ph, pd);
        StageLayout.Bounds bottomSlice = layout.visibleSlice(2);
        float dropX = (bottomSlice.left + bottomSlice.right) * 0.5f;
        float dropY = (bottomSlice.top + bottomSlice.bottom) * 0.5f;
        // While finger is still inside visible Dock, drop is rejected; once Dock hides, bottom slot 2 hits.
        assertEquals(-1, layout.dockDropSlot(dropX, dropY, true));
        int slot = layout.dockDropSlot(dropX, dropY, false);
        assertEquals(2, slot);
        assertTrue(session.isSlotEmpty(slot));
        session.sync(java.util.Arrays.asList("a", "b"), "b");
        assertTrue(session.placeInSlot("b", slot));
        assertEquals("a", session.cardAtSlot(0));
        assertNull(session.cardAtSlot(1));
        assertEquals("b", session.cardAtSlot(2));
    }

    @Test public void foldingPreservesManualGridAndDefaultPanoramaKeepsEmptySlots() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(java.util.Arrays.asList("a", "b", "c"));
        assertTrue(session.shrinkAll());
        assertFalse(session.isPanoramicTrio());
        assertEquals("三窗等分", session.layoutSummary());

        assertFalse(session.layout(W, H, D).isTrioPanoramic());
        assertFalse(session.layout(1080, 2400, 2.625f).isTrioPanoramic());
        assertEquals(0, session.expandedCount());
        assertTrue(session.enterPanoramicTrio());
        OpenCanvasLayout phoneLayout = session.layout(1080, 2400, 2.625f);
        StageLayout.Bounds canvasA = phoneLayout.canvasPane(0);
        StageLayout.Bounds canvasC = phoneLayout.canvasPane(2);

        // Closing middle app "b" keeps sparse panoramic skeleton [a, null, c] with zero resize!
        session.sync(java.util.Arrays.asList("a", "c"));
        assertTrue(session.isPanoramicTrio());
        assertEquals("a", session.cardAtSlot(0));
        assertNull(session.cardAtSlot(1));
        assertEquals("c", session.cardAtSlot(2));
        assertEquals("全景三格（2/3）", session.layoutSummary());
        OpenCanvasLayout afterClose = session.layout(1080, 2400, 2.625f);
        assertEquals(canvasA.width(), afterClose.canvasPane(0).width(), 0.01f);
        assertEquals(canvasA.height(), afterClose.canvasPane(0).height(), 0.01f);
        assertEquals(canvasC.width(), afterClose.canvasPane(2).width(), 0.01f);
        assertEquals(canvasC.height(), afterClose.canvasPane(2).height(), 0.01f);

        // Adding "d" back into empty slot 1 preserves "a" and "c" canvases untouched.
        session.sync(java.util.Arrays.asList("a", "c", "d"), "d");
        assertTrue(session.placeInSlot("d", 1));
        assertEquals("d", session.cardAtSlot(1));
        assertEquals(1, session.focusedSlot());
        OpenCanvasLayout afterAdd = session.layout(1080, 2400, 2.625f);
        assertEquals(canvasA.width(), afterAdd.canvasPane(0).width(), 0.01f);
        assertEquals(canvasC.height(), afterAdd.canvasPane(2).height(), 0.01f);

        // Folding to compact phone while in Overview preserves overview state cleanly.
        assertTrue(session.shrinkAll());
        assertTrue(session.setOverview(true));
        OpenCanvasLayout foldedOverview = session.layout(1080, 2400, 2.625f);
        assertFalse(session.isPanoramicTrio());
        assertTrue(session.isOverview());
        assertTrue(foldedOverview.isOverview());
    }

    @Test public void phoneGridsFitThreeInteractivePanesAndRestoreAfterZoomAndRotation() {
        for (int preset = 0; preset < 3; preset++) {
            for (int slot = 0; slot < 3; slot++) {
                OpenCanvasSession s = new OpenCanvasSession();
                s.sync(java.util.Arrays.asList("a", "b", "c"));
                s.focusSlot(2);
                assertTrue(s.applyExpandedCount(preset));
                boolean[] flags = s.expandedSnapshot();
                for (int w : new int[]{720, 1500}) {
                    int h = 2220 - w;
                    OpenCanvasLayout grid = s.layout(w, h, 2f);
                    assertTrue(s.isPhoneGrid(grid.isCompactPhone()));
                    assertFalse(grid.isTrioPanoramic());
                    for (int i = 0; i < 3; i++) {
                        StageLayout.Bounds r = grid.screenBounds(i);
                        assertFalse(grid.isPeeking(i));
                        assertFalse(grid.isThumbnail(i));
                        assertTrue(r.left >= 0 && r.top >= 0 && r.right <= w && r.bottom <= h);
                        assertEquals(r.width(), grid.canvasPane(i).width(), .01f);
                        assertEquals(r.height(), grid.canvasPane(i).height(), .01f);
                        for (int j = 0; j < i; j++) {
                            StageLayout.Bounds other = grid.screenBounds(j);
                            assertTrue(r.left > other.right || r.right < other.left
                                    || r.top > other.bottom || r.bottom < other.top);
                        }
                    }
                    assertEquals(preset == 0 ? 2 : 0, grid.dividerCount());
                    // Phone grids never own the tablet's collapsing left-stack grips.
                    float[] edges = new float[3];
                    assertFalse(grid.trackLeftStack(edges, edges, edges, edges, new OpenCanvasLayout.StackGrips()));
                    assertEquals(preset == 1 || (preset == 0 && w < h) ? w
                            : preset == 0 ? (w - 32f) / 3f : (w - 16f) / 2f, grid.screenBounds(2).width(), .01f);
                    s.setOverview(true);
                    assertTrue(s.layout(w, h, 2f).isOverview());
                    s.setOverview(false);
                    assertTrue(s.zoomPhoneGrid(s.cardAtSlot(slot), "member-c"));
                    assertEquals(slot, s.focusedSlot());
                    assertTrue(s.layout(h, w, 2f).isTrioPanoramic());
                    s.focusSlot((slot + 1) % 3);
                    assertTrue(s.restoresExpansion(s.focusedCardId()));
                    assertTrue(s.restoreExpansion());
                    assertEquals("c", s.focusedCardId());
                    org.junit.Assert.assertArrayEquals(flags, s.expandedSnapshot());
                }
            }
        }
    }

    @Test public void phoneZoomDoesNotReplayAnObsoleteGrid() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(java.util.Arrays.asList("a", "b", "c"));
        s.shrinkAll();
        assertTrue(s.zoomPhoneGrid("a", null));
        s.applyExpandedCount(2);
        assertFalse(s.restoreExpansion());
        assertTrue(s.zoomPhoneGrid("c", null));
        s.sync(java.util.Arrays.asList("a", "c"));
        assertFalse(s.restoreExpansion());
        assertNull(s.cardAtSlot(1));
        assertEquals("c", s.cardAtSlot(2));
    }

    @Test public void compactPhoneLandscapeUsesOneToOnePanoramicTrioAndLocksPairAxis() {
        int lw = 2400, lh = 1080;
        float pd = 2.625f;
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(java.util.Arrays.asList("a", "b", "c"));
        OpenCanvasLayout land = session.layout(lw, lh, pd);
        assertTrue(land.isCompactPhone());
        assertTrue(land.isTrioPanoramic());
        assertEquals(land.canvasPane(0).width(), land.screenBounds(0).width(), 0.01f);
        assertEquals(land.canvasPane(0).height(), land.screenBounds(0).height(), 0.01f);
        assertTrue(land.visibleSlice(1).width() / pd >= 40f);
        assertTrue(land.visibleSlice(2).height() / pd >= 42f);
        OpenCanvasLayout.DividerDragOutcome landDrag = land.resolveDividerDrag(0, lw * 0.50f);
        assertEquals(OpenCanvasLayout.DragAction.FOCUS_SLOT, landDrag.action);
        for (int i = 0; i < 3; i++) {
            assertEquals(land.screenBounds(i).width(), landDrag.previewRects[i].width(), 0.01f);
            assertEquals(land.screenBounds(i).height(), landDrag.previewRects[i].height(), 0.01f);
        }

        // Compact phone pair splits follow orientation axis (no stacked splits on short landscape,
        // no side-by-side splits on narrow portrait).
        OpenCanvasSession two = new OpenCanvasSession();
        two.sync(java.util.Arrays.asList("a", "b"));
        two.setPairAxis(OpenCanvasPair.Axis.STACKED);
        assertTrue(two.layout(lw, lh, pd).divider(0).verticalBar);
        two.setPairAxis(OpenCanvasPair.Axis.SIDE_BY_SIDE);
        assertFalse(two.layout(lh, lw, pd).divider(0).verticalBar);
    }

    @Test public void emptySlotsSuppressDividersTargetOccupiedTopAndFitInOverview() {
        OpenCanvasSession session = new OpenCanvasSession();
        // 0 apps -> 3 empty panoramic slots, 0 dividers, Slot 0 hero + right/bottom peeks.
        OpenCanvasLayout zero = session.layout(1080, 2400, 2.625f);
        assertEquals(3, zero.slotCount());
        assertEquals(0, zero.dividerCount());
        assertEquals(OpenCanvasLayout.PeekEdge.NONE, zero.peekEdge(0));
        assertEquals(OpenCanvasLayout.PeekEdge.RIGHT, zero.peekEdge(1));
        assertEquals(OpenCanvasLayout.PeekEdge.BOTTOM, zero.peekEdge(2));

        // 2 sparse apps: Slot 0 empty, Slot 1 & Slot 2 occupied.
        session.sync(java.util.Arrays.asList("a", "b"));
        session.swapSlots(0, 2); // slots = [null, "b", "a"], focus = 2 ("a")
        OpenCanvasLayout focusBottom = session.layout(W, H, D);
        assertTrue(focusBottom.isSlotEmpty(0));
        assertTrue(focusBottom.isSlotOccupied(1));
        assertTrue(focusBottom.isSlotOccupied(2));
        assertEquals(1, focusBottom.dividerCount());
        assertEquals(1, focusBottom.divider(0).firstSlot);
        assertEquals(2, focusBottom.divider(0).secondSlot);

        // Overview shows all 3 slots (including empty Slot 0) inside screen bounds.
        assertTrue(session.setOverview(true));
        OpenCanvasLayout ov = session.layout(W, H, D);
        assertEquals(3, ov.slotCount());
        assertEquals(0, ov.dividerCount());
        for (int i = 0; i < 3; i++) {
            StageLayout.Bounds b = ov.screenBounds(i);
            assertTrue(b.left >= 0f && b.right <= W);
            assertTrue(b.top >= 0f && b.bottom <= H);
        }
    }

    @Test public void tabletDefaultsToPanoramicTrioAndKeepsZeroResizeFromOneToThreeApps() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(java.util.Collections.singletonList("a"));
        OpenCanvasLayout one = session.layout(W, H, D);
        assertFalse(one.isCompactPhone());
        assertTrue(one.isTrioPanoramic());
        assertEquals(W, one.canvasPane(0).width(), 0.01f);
        assertEquals(H, one.canvasPane(0).height(), 0.01f);

        session.sync(java.util.Arrays.asList("a", "b"));
        OpenCanvasLayout two = session.layout(W, H, D);
        assertEquals(one.canvasPane(0).width(), two.canvasPane(0).width(), 0.01f);
        assertEquals(one.canvasPane(0).height(), two.canvasPane(0).height(), 0.01f);

        session.sync(java.util.Arrays.asList("a", "b", "c"));
        OpenCanvasLayout three = session.layout(W, H, D);
        assertEquals(one.canvasPane(0).width(), three.canvasPane(0).width(), 0.01f);
        assertEquals(one.canvasPane(0).height(), three.canvasPane(0).height(), 0.01f);
    }

    @Test public void effectiveViewportWithDockInsetKeepsCompactAndAxisDecisionsConsistent() {
        float density = 2f;
        int dockInsetPx = Math.round(StageLayout.DOCK_INSET_DP * density); // 62dp = 124px

        // 1. Crossing 500dp threshold: 960dp x 540dp is tablet without Dock, but 960dp x 478dp with persistent Dock is compact.
        int w1 = Math.round(960 * density);
        int h1Raw = Math.round(540 * density);
        int h1Effective = h1Raw - dockInsetPx;
        assertFalse(OpenCanvasLayout.isCompactPhone(w1, h1Raw, density));
        assertTrue(OpenCanvasLayout.isCompactPhone(w1, h1Effective, density));
        OpenCanvasSession trio = new OpenCanvasSession();
        trio.sync(java.util.Arrays.asList("a", "b", "c"));
        OpenCanvasLayout layout1 = trio.layout(w1, h1Effective, density);
        assertEquals(OpenCanvasLayout.isCompactPhone(w1, h1Effective, density), layout1.isCompactPhone());
        assertTrue(layout1.screenBounds(0).bottom <= h1Effective + 0.01f);

        // 2. Near-square viewport: 540dp x 560dp (portrait raw) -> 540dp x 498dp (landscape + compact effective).
        int w2 = Math.round(540 * density);
        int h2Raw = Math.round(560 * density);
        int h2Effective = h2Raw - dockInsetPx;
        OpenCanvasSession pair = new OpenCanvasSession();
        pair.sync(java.util.Arrays.asList("a", "b"));
        OpenCanvasLayout layout2 = pair.layout(w2, h2Effective, density);
        boolean compact = OpenCanvasLayout.isCompactPhone(w2, h2Effective, density);
        boolean stacked = compact ? h2Effective > w2 : pair.pair().stacked(w2, h2Effective);
        assertTrue(compact);
        assertFalse(stacked);
        // Side-by-side split uses a vertical divider bar when effective viewport is landscape.
        assertTrue(layout2.divider(0).verticalBar);
    }
}
