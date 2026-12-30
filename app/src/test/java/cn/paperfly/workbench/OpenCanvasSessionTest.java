package cn.paperfly.workbench;

import cn.paperfly.workbench.model.OpenCanvasPair;
import cn.paperfly.workbench.model.OpenCanvasPreferences;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class OpenCanvasSessionTest {

    @Test public void equalSizeChangesSurviveSnapshotAndModeReentry() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        assertTrue(s.setPairAxis(OpenCanvasPair.Axis.AUTO));
        OpenCanvasPreferences original = s.snapshot(OpenCanvasPreferences.DEFAULT);
        float width = s.layout(2400, 1800, 2f).canvasPane(0).width();
        assertTrue(s.setPairAxis(OpenCanvasPair.Axis.SIDE_BY_SIDE));
        assertTrue(s.swapSlots(0, 1));
        assertEquals(width, s.layout(2400, 1800, 2f).canvasPane(0).width(), 0f);
        OpenCanvasPreferences saved = s.snapshot(original);
        s.clear();
        s.restore(Arrays.asList("a", "b"), saved);
        assertEquals(OpenCanvasPair.Axis.SIDE_BY_SIDE, s.pair().axis());
        assertEquals(Arrays.asList("b", "a"), s.visibleCardIds());
    }

    @Test public void firstArrangementDropsRejectedCardFromRestoredSlotsAndFocus() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "rejected", "b"));
        s.focusCard("rejected");
        OpenCanvasPreferences saved = s.snapshot(OpenCanvasPreferences.DEFAULT);
        s.restore(Arrays.asList("a", "rejected", "b"), saved);
        s.sync(Arrays.asList("a", "b"));
        assertEquals(Arrays.asList("a", "b"), s.visibleCardIds());
        assertTrue(s.visibleCardIds().contains(s.focusedCardId()));
        assertFalse(s.snapshot(saved).slots().contains("rejected"));
    }

    @Test public void reopeningRestoresExactSplitAfterSwapAndIgnoresTemporaryZoom() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b"));
        session.setPairAxis(OpenCanvasPair.Axis.STACKED);
        session.setDividerPosition(.632f);
        session.swapSlots(0, 1);
        OpenCanvasPreferences saved = session.snapshot(OpenCanvasPreferences.DEFAULT);
        assertTrue(session.expandTemporarily("b", "member"));
        assertSame(saved, session.snapshot(saved));
        session.restore(Arrays.asList("a", "b"), saved);
        assertTrue(session.isPairMode());
        assertEquals(Arrays.asList("b", "a"), session.visibleCardIds());
        assertEquals("a", session.focusedCardId());
        assertFalse(session.canRestoreExpansion());
        assertEquals(0, session.expandedCount());
        assertEquals(.368f, session.pair().split(), .000001f);
        assertFalse(session.layout(2400, 1800, 2f).divider(0).verticalBar);
        assertSame(saved, session.snapshot(saved));
    }

    @Test public void reopeningAnExpandedPairKeepsBothPeeksAndTheUnderlyingFreeSplit() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        s.setDividerPosition(.413f);
        s.setDividerPosition(.95f);
        s.setDividerPosition(.08f);
        s.sync(Arrays.asList("a", "b", "c"), "c");
        s.replaceSlot("c", "b");
        s.setOverview(true);
        OpenCanvasPreferences saved = s.snapshot(OpenCanvasPreferences.DEFAULT);
        s.restore(Arrays.asList("a", "b", "c"), saved);
        assertFalse(s.isOverview());
        assertEquals(Arrays.asList("a", "c"), s.visibleCardIds());
        assertEquals("c", s.focusedCardId());
        assertEquals(2, s.expandedCount());
        assertEquals(.95f, s.pair().firstLarge(), 0f);
        assertEquals(.92f, s.pair().secondLarge(), 0f);
        assertEquals(.413f, s.pair().split(), 0f);
        s.enterPanoramicTrio();
        s.swapSlots(1, 2);
        s.restore(Arrays.asList("a", "b", "c"), s.snapshot(saved));
        assertTrue(s.isPanoramicTrio());
        assertTrue(s.isSlotEmpty(1));
        assertEquals("c", s.cardAtSlot(2));
    }

    @Test public void allTrioLayoutsRestoreExactSlotsAndIgnorePhoneZoom() {
        for (int large = 0; large <= 3; large++) {
            OpenCanvasSession s = new OpenCanvasSession();
            s.sync(Arrays.asList("a", "b", "c"));
            s.focusCard("c");
            s.applyExpandedCount(large);
            s.swapSlots(0, 2);
            boolean[] expanded = s.expandedSnapshot();
            if (large < 3) assertTrue(s.zoomPhoneGrid("b", null));
            s.restore(Arrays.asList("a", "b", "c"), s.snapshot(OpenCanvasPreferences.DEFAULT));
            assertEquals(Arrays.asList("c", "b", "a"), s.visibleCardIds());
            assertArrayEquals(expanded, s.expandedSnapshot());
            assertEquals("c", s.focusedCardId());
            assertFalse(s.canRestoreExpansion());
        }
    }

    @Test public void closingThirdWindowAfterRestartRestoresOnlyTheOriginalPair() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        s.setPairAxis(OpenCanvasPair.Axis.STACKED);
        s.setDividerPosition(.626f);
        OpenCanvasPreferences pair = s.snapshot(OpenCanvasPreferences.DEFAULT);
        s.sync(Arrays.asList("a", "b", "c"));
        s.applyExpandedCount(2);
        s.focusCard("b");
        OpenCanvasPreferences trio = s.snapshot(pair);
        s.restore(Arrays.asList("a", "b", "c"), trio);
        s.sync(Arrays.asList("a", "b"));
        assertEquals("b", s.focusedCardId());
        assertEquals(0, s.expandedCount());
        assertEquals(pair.pair(), s.pair());
        s.restore(Arrays.asList("a", "b", "c"), trio);
        s.swapSlots(0, 1);
        s.sync(Arrays.asList("a", "b"));
        assertEquals(pair.pair().swapped(), s.pair());
        s.restore(Arrays.asList("a", "b", "c"), trio);
        s.sync(Arrays.asList("a", "c"));
        assertEquals(.5f, s.pair().split(), 0f);
    }

    @Test public void emptyReloadRetainsBothChoicesAndDoesNotBringBackRemovedCards() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        s.setDividerPosition(.622f);
        OpenCanvasPreferences pair = s.snapshot(OpenCanvasPreferences.DEFAULT);
        s.sync(Arrays.asList("a", "b", "c"));
        s.applyExpandedCount(2);
        OpenCanvasPreferences layouts = s.snapshot(pair).retain(Collections.emptySet());
        s.restore(Collections.emptyList(), layouts);
        s.sync(Arrays.asList("x", "y"), "y");
        assertTrue(s.placeInSlot("y", 2));
        assertEquals(Arrays.asList("x", "y"), s.visibleCardIds());
        assertEquals("y", s.focusedCardId());
        assertEquals(.622f, s.pair().split(), 0f);
        assertTrue(s.isPairMode());
        s.sync(Arrays.asList("x", "y", "z"));
        assertEquals("左二右一", s.layoutSummary());
    }

    @Test public void windowMenuRestoresSplitRatioFocusAndCameraAfterRotation() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        s.setSplitRatio(OpenCanvasSession.SplitRatio.LEFT_WIDE);
        s.focusCard("b");
        OpenCanvasLayout original = s.layout(1200, 1900, 2f);
        assertTrue(s.expandTemporarily("a", "member-b2"));
        assertTrue(s.restoresExpansion("a"));
        assertFalse(s.restoresExpansion("b"));
        assertEquals("a", s.focusedCardId());
        assertFalse(s.expandTemporarily("a", "member-a"));
        s.layout(1900, 1200, 2f);
        assertEquals("member-b2", s.returnMember());
        assertTrue(s.restoreExpansion());
        assertNull(s.returnMember());
        assertFalse(s.restoreExpansion());
        assertEquals("b", s.focusedCardId());
        assertEquals(OpenCanvasSession.SplitRatio.LEFT_WIDE.fraction, s.pair().split(), .0001f);
        OpenCanvasLayout restored = s.layout(1200, 1900, 2f);
        assertEquals(original.canvasPane(0).width(), restored.canvasPane(0).width(), 0f);
        assertEquals(0, s.expandedCount());
    }

    @Test public void phoneGridReturnsToTheSameSlotsAfterReplacingTheEnlargedApp() {
        for (String focus : Arrays.asList("a", "b")) {
            OpenCanvasSession s = new OpenCanvasSession();
            s.sync(Arrays.asList("a", "b", "c"));
            s.applyExpandedCount(2);
            boolean[] grid = s.expandedSnapshot();
            s.focusCard(focus);
            assertTrue(s.zoomPhoneGrid("a", "member-" + focus));
            s.sync(Arrays.asList("a", "b", "c", "d"), "d");
            assertTrue(s.replaceSlot("d", "a"));
            s.sync(Arrays.asList("d", "b", "c"));
            assertTrue(s.restoresExpansion("d"));
            assertFalse(s.restoresExpansion("a"));
            assertEquals(focus.equals("a") ? null : "member-b", s.returnMember());
            assertTrue(s.restoreExpansion());
            assertEquals(focus.equals("a") ? "d" : "b", s.focusedCardId());
            assertEquals(Arrays.asList("d", "b", "c"), s.visibleCardIds());
            assertArrayEquals(grid, s.expandedSnapshot());
        }
    }

    @Test public void phoneGridDoesNotSurviveAnImplicitEvictionOrReorder() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b", "c", "d"));
        s.shrinkAll();
        assertTrue(s.zoomPhoneGrid("a", "member-a"));
        assertTrue(s.reveal("d", "a"));
        assertFalse(s.restoreExpansion());
        s.shrinkAll();
        assertTrue(s.zoomPhoneGrid("d", null));
        assertTrue(s.swapSlots(0, 1));
        assertFalse(s.restoreExpansion());
    }

    @Test public void restoreOnlyUndoesTheMenuExpansionAndRespectsMoreRecentEdits() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b", "c", "d"));
        s.applyExpandedCount(1);
        assertTrue(s.expandTemporarily("c", null));
        s.sync(Arrays.asList("a", "c", "d"));
        assertTrue(s.restoreExpansion());
        assertEquals(Arrays.asList("a", "c"), s.visibleCardIds());
        assertArrayEquals(new boolean[]{true, false}, s.expandedSnapshot());
        assertEquals("a", s.focusedCardId());
        assertTrue(s.expandTemporarily("c", "member-a"));
        assertTrue(s.replaceSlot("d", "c"));
        assertFalse(s.canRestoreExpansion());
        assertFalse(s.restoreExpansion());
        s.shrinkAll();
        assertTrue(s.expandTemporarily("a", null));
        s.setSplitRatio(OpenCanvasSession.SplitRatio.LEFT_NARROW);
        assertFalse(s.restoreExpansion());
        assertEquals(OpenCanvasSession.SplitRatio.LEFT_NARROW.fraction, s.pair().split(), .0001f);
        assertTrue(s.expandTemporarily("a", null));
        s.swapSlots(0, 1);
        assertFalse(s.canRestoreExpansion());
        assertTrue(s.expandTemporarily("d", "member-a"));
        s.clear();
        assertFalse(s.restoreExpansion());
    }

    @Test
    public void syncPopulatesUpToThreeSlotsInPanoramicPoseAndPreservesManualExpandedState() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b", "c", "d"));
        assertEquals(Arrays.asList("a", "b", "c"), session.visibleCardIds());
        assertEquals(0, session.focusedSlot());
        assertTrue(session.isPanoramicTrio());
        assertEquals(3, session.expandedCount());
        assertEquals("三大窗全景", session.layoutSummary());

        // Switching to manual 3-column and expanding slot 1 forms 2+1 T-stack.
        assertTrue(session.shrinkAll());
        assertEquals(0, session.expandedCount());
        assertEquals("三窗等分", session.layoutSummary());
        assertTrue(session.setExpanded(1, true));
        assertTrue(session.isExpanded(1));
        assertEquals(1, session.focusedSlot());
        assertEquals("品字 2+1", session.layoutSummary());

        // Removing slot 0 preserves card "b"'s expanded state at its new slot index 0.
        session.sync(Arrays.asList("b", "c", "d"));
        assertEquals(Arrays.asList("b", "c"), session.visibleCardIds());
        assertTrue(session.isExpanded(0));
        assertFalse(session.isExpanded(1));
        assertEquals(0, session.focusedSlot());
        assertEquals("单窗展开", session.layoutSummary());
    }

    @Test
    public void presetsAndCustomSplitSurviveExpansion() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b"));
        assertTrue(session.isPanoramicTrio());
        assertEquals("全景三格（2/3）", session.layoutSummary());

        assertTrue(session.setSplitRatio(OpenCanvasSession.SplitRatio.EQUAL));
        assertFalse(session.isPanoramicTrio());
        assertEquals(OpenCanvasSession.SplitRatio.EQUAL.fraction, session.pair().split(), .0001f);
        assertEquals("5:5 等分", session.layoutSummary());

        assertTrue(session.setDividerPosition(0.70f));
        assertEquals(OpenCanvasSession.SplitRatio.LEFT_WIDE.fraction, session.pair().split(), .0001f);
        assertEquals("7:3 分屏", session.layoutSummary());

        assertTrue(session.setDividerPosition(0.30f));
        assertEquals(OpenCanvasSession.SplitRatio.LEFT_NARROW.fraction, session.pair().split(), .0001f);
        assertEquals("3:7 分屏", session.layoutSummary());

        assertTrue(session.setDividerPosition(.632f));
        assertTrue(session.setExpanded(0, true));
        assertEquals(1, session.expandedCount());
        assertTrue(session.setExpanded(0, false));
        assertEquals(.632f, session.pair().split(), .0001f);
    }

    @Test public void axisChoiceAndCustomExtentsFollowCardsOnSwapAndClearResetsTheSession() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        assertFalse(s.setDividerPosition(Float.NaN));
        s.setDividerPosition(.65f);
        s.setDividerPosition(.89f);
        s.setDividerPosition(.08f);
        assertEquals(2, s.expandedCount());
        OpenCanvasLayout before = s.layout(2400, 1800, 2f);
        assertTrue(s.setPairAxis(OpenCanvasPair.Axis.STACKED));
        assertFalse(s.layout(2400, 1800, 2f).divider(0).verticalBar);
        assertTrue(before.divider(0).verticalBar);
        assertTrue(s.swapSlots(0, 1));
        assertEquals("b", s.focusedCardId());
        assertEquals(.92f, s.pair().firstLarge(), .0001f);
        assertEquals(.89f, s.pair().secondLarge(), .0001f);
        assertEquals(.35f, s.pair().split(), .0001f);
        assertTrue(s.setPairAxis(OpenCanvasPair.Axis.SIDE_BY_SIDE));
        assertTrue(s.layout(1800, 2400, 2f).divider(0).verticalBar);
        assertEquals(before.canvasPane(0).width(), s.layout(2400, 1800, 2f).canvasPane(1).width(), 0f);
        assertTrue(s.setSplitRatio(OpenCanvasSession.SplitRatio.LEFT_WIDE));
        assertEquals(0, s.expandedCount());
        assertTrue(s.expandTemporarily("a", null));
        assertTrue(s.setDividerPosition(.82f));
        assertFalse(s.restoreExpansion());
        s.clear();
        assertEquals(OpenCanvasPair.DEFAULT, s.pair());
    }

    @Test public void pinningAutomaticDirectionFromOverviewRestoresInputWithoutResizing() {
        for (boolean portrait : new boolean[]{false, true}) {
            OpenCanvasSession s = new OpenCanvasSession();
            s.sync(Arrays.asList("a", "b"));
            s.setDividerPosition(.38f);
            s.focusCard("b");
            s.setOverview(true);
            assertFalse(s.acceptsInput("b"));
            int w = portrait ? 1800 : 2400, h = portrait ? 2400 : 1800;
            OpenCanvasLayout before = s.layout(w, h, 2f);
            assertTrue(s.setPairAxis(portrait ? OpenCanvasPair.Axis.STACKED : OpenCanvasPair.Axis.SIDE_BY_SIDE));
            assertFalse(s.isOverview());
            assertTrue(s.acceptsInput("b"));
            assertFalse(s.acceptsInput("a"));
            OpenCanvasLayout after = s.layout(w, h, 2f);
            for (int i = 0; i < 2; i++) {
                assertEquals(before.canvasPane(i).width(), after.canvasPane(i).width(), 0f);
                assertEquals(before.canvasPane(i).height(), after.canvasPane(i).height(), 0f);
            }
        }
    }

    @Test public void mixedMembershipDoesNotTransferPairWidthsToAnUnrelatedPairOrTrio() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        s.setPairAxis(OpenCanvasPair.Axis.STACKED);
        s.setDividerPosition(.62f);
        s.sync(Arrays.asList("a", "b", "c"));
        assertTrue(s.layout(2400, 1800, 2f).divider(0).verticalBar);
        assertFalse(s.setDividerPosition(.9f));
        assertFalse(s.setPairAxis(OpenCanvasPair.Axis.SIDE_BY_SIDE));
        s.sync(Arrays.asList("b", "c"));
        assertFalse(s.layout(2400, 1800, 2f).divider(0).verticalBar);
        assertEquals(.5f, s.pair().split(), 0f);
    }

    @Test
    public void threeAppExpandedCountPresetsDriveAllFourOppoStates() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b", "c"));
        session.focusSlot(1);

        assertTrue(session.applyExpandedCount(1));
        assertArrayEquals(new boolean[]{false, true, false}, session.expandedSnapshot());
        assertEquals("品字 2+1", session.layoutSummary());

        assertTrue(session.applyExpandedCount(2));
        assertEquals(2, session.expandedCount());
        assertTrue(session.isExpanded(1));
        assertEquals("左二右一", session.layoutSummary());

        assertTrue(session.expandAll());
        assertArrayEquals(new boolean[]{true, true, true}, session.expandedSnapshot());
        assertEquals("三大窗全景", session.layoutSummary());

        assertTrue(session.shrinkAll());
        assertArrayEquals(new boolean[]{false, false, false}, session.expandedSnapshot());
        assertEquals("三窗等分", session.layoutSummary());
    }

    @Test
    public void swapSlotsPreservesSizeInTwoAppAndSwapsPositionsInThreeApp2D() {
        OpenCanvasSession two = new OpenCanvasSession();
        two.sync(Arrays.asList("a", "b"));
        two.applyExpandedCount(1);
        assertTrue(two.swapSlots(0, 1));
        assertEquals(Arrays.asList("b", "a"), two.visibleCardIds());
        assertFalse(two.isExpanded(0));
        assertTrue(two.isExpanded(1));
        assertEquals(1, two.focusedSlot());

        OpenCanvasSession three = new OpenCanvasSession();
        three.sync(Arrays.asList("a", "b", "c"));
        three.applyExpandedCount(1);
        assertTrue(three.swapSlots(0, 2));
        assertEquals(Arrays.asList("c", "b", "a"), three.visibleCardIds());
        // In 3-app 2D mode, slot 0 stays the expanded slot so "c" genuinely moves into the expanded position!
        assertTrue(three.isExpanded(0));
        assertFalse(three.isExpanded(2));
        assertEquals(2, three.focusedSlot());
    }

    @Test
    public void overviewSupportsSingleAppInPanoramicTrioAndClearsOnSelect() {
        OpenCanvasSession session = new OpenCanvasSession();
        assertFalse(session.setOverview(true));

        session.sync(Collections.singletonList("a"));
        assertTrue(session.canOverview());
        assertTrue(session.setOverview(true));
        assertTrue(session.isOverview());
        assertFalse(session.selectFromOverview(1)); // empty "+" slot cannot be focused
        assertTrue(session.selectFromOverview(0));
        assertFalse(session.isOverview());
        assertEquals(0, session.focusedSlot());

        session.sync(Arrays.asList("a", "b"));
        assertTrue(session.setOverview(true));
        assertTrue(session.isOverview());
        assertTrue(session.selectFromOverview(1));
        assertFalse(session.isOverview());
        assertEquals(1, session.focusedSlot());
    }

    @Test public void replacingNewCardBeforeCapacityDoesNotAutoFillOrLoseExpansion() {
        for (int count=1;count<=3;count++) {
            OpenCanvasSession s=new OpenCanvasSession();
            java.util.List<String> ids=new java.util.ArrayList<>(Arrays.asList("A","B","D").subList(0,count));
            s.sync(ids);
            if(count>1)s.applyExpandedCount(1);
            ids.add("C");
            s.sync(ids,"C");
            s.sync(ids);
            assertEquals(-1,s.indexOf("C"));
            assertTrue(s.replaceSlot("C","A"));
            assertEquals(count,s.size());
            assertEquals(-1,s.indexOf("A"));
            assertEquals(0,s.indexOf("C"));
            assertTrue(s.isExpanded(0));
            assertTrue(s.acceptsInput("C"));
            assertFalse(s.acceptsInput("A"));
        }
    }

    @Test public void dockAndGrabberHaveDifferentFocusSemanticsAndValidateBeforeAdding() {
        OpenCanvasSession s=new OpenCanvasSession();
        s.sync(Arrays.asList("A","B"));
        assertTrue(s.acceptsDrop(null,null));
        assertFalse(s.acceptsDrop("B",null));
        s.sync(Arrays.asList("A","B","C"));
        assertFalse(s.acceptsDrop(null,null));
        assertFalse(s.acceptsDrop("A","A"));
        assertFalse(s.acceptsDrop(null,"gone"));
        assertTrue(s.acceptsDrop("B","C"));
        s.replaceSlot("B","C");
        assertTrue(s.acceptsInput("B"));
        s.swapSlots(0,2);
        assertTrue(s.acceptsInput("B"));
        s.shrinkAll();
        s.setExpanded(1,true);
        assertFalse(s.acceptsInput("B"));
        assertTrue(s.acceptsInput("C"));
        s.setOverview(true);
        assertFalse(s.acceptsInput("C"));
    }

    @Test public void defaultPanoramicSkeletonTracksEmptySlotsAndDirectPlacement() {
        OpenCanvasSession s = new OpenCanvasSession();
        assertTrue(s.isPanoramicTrio());
        assertEquals(3, s.displaySlotCount());
        assertEquals(0, s.size());
        assertEquals("全景空画布", s.layoutSummary());
        assertTrue(s.isSlotEmpty(0) && s.isSlotEmpty(1) && s.isSlotEmpty(2));

        s.sync(Collections.singletonList("a"));
        assertEquals(1, s.size());
        assertEquals("a", s.cardAtSlot(0));
        assertNull(s.cardAtSlot(1));
        assertNull(s.cardAtSlot(2));
        assertEquals("全景三格（1/3）", s.layoutSummary());

        // Tapping bottom "+" (slot 2) places "b" directly into slot 2 without shifting slot 0.
        s.sync(Arrays.asList("a", "b"), "b");
        assertTrue(s.placeInSlot("b", 2));
        assertEquals(2, s.size());
        assertEquals("a", s.cardAtSlot(0));
        assertNull(s.cardAtSlot(1));
        assertEquals("b", s.cardAtSlot(2));
        assertEquals(2, s.indexOf("b"));
        assertEquals(2, s.focusedSlot());
        assertEquals("全景三格（2/3）", s.layoutSummary());

        // Empty slot 1 cannot be focused and is skipped by focus cycling / wheel stepping.
        assertFalse(s.focusSlot(1));
        assertEquals(0, s.stepOccupiedSlot(-1));
        assertEquals(-1, s.stepOccupiedSlot(1));
        assertTrue(s.cycleFocus(false));
        assertEquals(0, s.focusedSlot());
        assertEquals(2, s.stepOccupiedSlot(1));

        // Tapping right "+" (slot 1) fills the 3rd slot.
        s.sync(Arrays.asList("a", "b", "c"), "c");
        assertTrue(s.placeInSlot("c", 1));
        assertEquals(3, s.size());
        assertEquals("c", s.cardAtSlot(1));
        assertEquals("三大窗全景", s.layoutSummary());

        // Closing slot 1 leaves slot 0 ("a") and slot 2 ("b") anchored in place.
        s.sync(Arrays.asList("a", "b"));
        assertEquals("a", s.cardAtSlot(0));
        assertNull(s.cardAtSlot(1));
        assertEquals("b", s.cardAtSlot(2));
        assertEquals(0, s.focusedSlot());
    }

    @Test public void swappingCardIntoEmptySlotAndGrowingFromPairRestoresPanoramicPose() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Collections.singletonList("a"));
        assertTrue(s.swapSlots(0, 1));
        assertNull(s.cardAtSlot(0));
        assertEquals("a", s.cardAtSlot(1));
        assertEquals(1, s.focusedSlot());

        // Switch 2 apps to manual 5:5 split, then adding a 3rd app enters panoramic trio (never 3 equal strips).
        s.sync(Arrays.asList("a", "b"));
        assertTrue(s.setSplitRatio(OpenCanvasSession.SplitRatio.EQUAL));
        assertTrue(s.isPairMode());
        s.sync(Arrays.asList("a", "b", "c"));
        assertTrue(s.isPanoramicTrio());
        assertEquals(3, s.expandedCount());
        assertEquals("三大窗全景", s.layoutSummary());

        // Dropping back to 1 app from a manual 2-app pair restores the panoramic 3-slot skeleton.
        s.sync(Arrays.asList("a", "b"));
        assertTrue(s.setSplitRatio(OpenCanvasSession.SplitRatio.EQUAL));
        assertTrue(s.isPairMode());
        s.sync(Collections.singletonList("a"));
        assertTrue(s.isPanoramicTrio());
        assertEquals(3, s.displaySlotCount());
        assertEquals("全景三格（1/3）", s.layoutSummary());
    }

    @Test public void enterPanoramicTrioReturnsFromManualLayoutsCleanly() {
        OpenCanvasSession s = new OpenCanvasSession();
        s.sync(Arrays.asList("a", "b"));
        assertTrue(s.setSplitRatio(OpenCanvasSession.SplitRatio.LEFT_WIDE));
        assertFalse(s.isPanoramicTrio());
        assertTrue(s.enterPanoramicTrio());
        assertTrue(s.isPanoramicTrio());
        assertEquals(3, s.displaySlotCount());
        assertTrue(s.isSlotEmpty(2));

        s.sync(Arrays.asList("a", "b", "c"));
        assertTrue(s.shrinkAll());
        assertFalse(s.isPanoramicTrio());
        assertEquals("三窗等分", s.layoutSummary());
        assertTrue(s.enterPanoramicTrio());
        assertTrue(s.isPanoramicTrio());
        assertEquals("三大窗全景", s.layoutSummary());
    }

    @Test public void batchAddFromEmptyCanvasKeepsPrimaryAtTappedSlot() {
        // Batch-adding A, B after tapping Slot 0 on an empty canvas keeps A in Slot 0 and B in Slot 1.
        OpenCanvasSession s0 = new OpenCanvasSession();
        s0.sync(Collections.singletonList("a"), "a");
        s0.sync(Arrays.asList("a", "b"), "b");
        assertEquals(0, s0.indexOf("a"));
        assertEquals(-1, s0.indexOf("b"));
        assertFalse(s0.placeInSlot("a", 0)); // already at target slot 0, stays in place
        int empty0 = s0.firstEmptySlot();
        assertEquals(1, empty0);
        assertTrue(s0.placeInSlot("b", empty0));
        assertEquals("a", s0.cardAtSlot(0));
        assertEquals("b", s0.cardAtSlot(1));
        assertNull(s0.cardAtSlot(2));

        // Batch-adding A, B after tapping Slot 2 on an empty canvas moves A to Slot 2 and puts B in Slot 0.
        OpenCanvasSession s2 = new OpenCanvasSession();
        s2.sync(Collections.singletonList("a"), "a");
        s2.sync(Arrays.asList("a", "b"), "b");
        assertTrue(s2.isSlotEmpty(2));
        assertTrue(s2.placeInSlot("a", 2));
        int empty2 = s2.firstEmptySlot();
        assertEquals(0, empty2);
        assertTrue(s2.placeInSlot("b", empty2));
        assertEquals("b", s2.cardAtSlot(0));
        assertNull(s2.cardAtSlot(1));
        assertEquals("a", s2.cardAtSlot(2));
    }

    @Test public void cachedGeometryTracksViewportAndSessionState() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b"));
        OpenCanvasLayout base = session.layout(1800, 1000, 2f);
        assertSame(base, session.layout(1800, 1000, 2f));
        session.setSplitRatio(OpenCanvasSession.SplitRatio.LEFT_WIDE);
        OpenCanvasLayout wide = session.layout(1800, 1000, 2f);
        assertNotSame(base, wide);
        session.setExpanded(0, true);
        OpenCanvasLayout expanded = session.layout(1800, 1000, 2f);
        assertNotSame(wide, expanded);
        session.focusSlot(1);
        OpenCanvasLayout focused = session.layout(1800, 1000, 2f);
        assertNotSame(expanded, focused);
        session.setOverview(true);
        OpenCanvasLayout overview = session.layout(1800, 1000, 2f);
        assertNotSame(focused, overview);
        OpenCanvasLayout portrait = session.layout(1000, 1800, 2f);
        assertNotSame(overview, portrait);
        OpenCanvasLayout denser = session.layout(1000, 1800, 3f);
        assertNotSame(portrait, denser);
        session.clear();
        assertNotSame(denser, session.layout(1000, 1800, 3f));
    }

    @Test public void peekAndReorderPreserveEarlierSnapshots() {
        OpenCanvasSession session = new OpenCanvasSession();
        session.sync(Arrays.asList("a", "b"));
        session.expandAll();
        OpenCanvasLayout base = session.layout(1800, 1000, 2f);
        OpenCanvasLayout target = base.focusedOn(1);
        assertNotSame(base, target);
        assertSame(base, session.layout(1800, 1000, 2f));
        assertEquals(0, session.focusedSlot());
        assertEquals(1, target.focusedSlot());
        java.util.List<String> ids = session.visibleCardIds();
        assertSame(ids, session.visibleCardIds());
        session.swapSlots(0, 1);
        assertEquals(Arrays.asList("b", "a"), session.visibleCardIds());
        assertEquals(Arrays.asList("a", "b"), ids);
    }
}
