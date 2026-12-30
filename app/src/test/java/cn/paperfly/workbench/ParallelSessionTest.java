package cn.paperfly.workbench;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class ParallelSessionTest {
    @Test public void immutableGridSnapshotSurvivesZoomButDoesNotLeakChangesBetweenFrames() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        List<String> before = session.visibleCardIds();
        assertSame(before, session.visibleCardIds());
        assertTrue(session.enlarge("b", 2));
        assertEquals(List.of("b"), session.visibleCardIds());
        session.restore();
        assertSame(before, session.visibleCardIds());
        assertTrue(session.place("e", "c"));
        assertEquals(List.of("a", "b", "e", "d"), session.visibleCardIds());
        assertEquals(List.of("a", "b", "c", "d"), before);
        session.sync(List.of("a", "b", "d"));
        assertSlots(session, "a", "b", "d");
        session.clear();
        assertTrue(session.visibleCardIds().isEmpty());
    }

    @Test public void firstFourCardsAreVisibleAndRevealUsesTheFocusedSlot() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e", "f"));
        assertSlots(session, "a", "b", "c", "d");
        assertEquals(-1, session.indexOf("e"));
        assertEquals(-1, session.indexOf("f"));

        assertTrue(reveal(session, "e", "b"));
        assertSlots(session, "a", "e", "c", "d");
        assertEquals(-1, session.indexOf("b"));
        assertFalse(reveal(session, "e", "a"));
        assertFalse(reveal(session, "unknown", "e"));
        assertSlots(session, "a", "e", "c", "d");

        assertFalse(reveal(session, "f", "b"));
        assertSlots(session, "a", "e", "c", "d");
        assertEquals("a", session.replacementTarget("b"));
        assertTrue(reveal(session, "b", session.replacementTarget("e")));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void syncFillsVacanciesWithoutMovingSurvivorsOrRevealingHiddenCards() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e", "f"));
        reveal(session, "f", "b");

        session.sync(List.of("e", "b", "c", "d", "f"));
        assertSlots(session, "f", "c", "d");
        assertEquals(-1, session.indexOf("a"));
        assertEquals(-1, session.indexOf("b"));
        assertEquals(-1, session.indexOf("e"));
        assertFalse(reveal(session, "a", "f"));

        assertTrue(reveal(session, "e", "f"));
        assertSlots(session, "e", "f", "c", "d");
        session.sync(List.of("e", "c"));
        assertSlots(session, "e", "c");
    }

    @Test public void syncAddsNewCardsBeforePreviouslyHiddenCards() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("b", "c", "e", "f"));
        assertSlots(session, "f", "b", "c");
        assertEquals(-1, session.indexOf("e"));
    }

    @Test public void closingTheLastVisibleCardContinuesWithAHiddenCard() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("a", "e"));
        assertSlots(session, "a");
        session.sync(List.of("e"));
        assertSlots(session, "e");
    }

    @Test public void placeSwapsVisibleCardsAndLeavesOtherTilesInOrder() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));

        assertTrue(session.place("a", "d"));
        assertSlots(session, "d", "b", "c", "a");
    }

    @Test public void placeReplacesTheHitTileWithAHiddenCard() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));

        assertTrue(session.place("e", "b"));
        assertSlots(session, "a", "e", "c", "d");
        assertEquals(-1, session.indexOf("b"));
        assertTrue(reveal(session, "b", "e"));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void placeMovesAnAutomaticallyAddedCardToTheHitTile() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c"));
        session.sync(List.of("a", "b", "c", "d"));

        assertTrue(session.place("d", "b"));
        assertSlots(session, "a", "d", "c", "b");
    }

    @Test public void placeRejectsMissingHiddenOrSameTargetsWithoutMutation() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));

        assertFalse(session.place("missing", "b"));
        assertFalse(session.place("a", "missing"));
        assertFalse(session.place("a", "e"));
        assertFalse(session.place("a", "a"));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void canonicalReorderingKeepsSessionTilesUntilCleared() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        reveal(session, "e", "b");
        List<String> reordered = List.of("b", "e", "c", "d", "a");

        session.sync(reordered);
        assertSlots(session, "a", "e", "c", "d");
        session.clear();
        assertEquals(-1, session.indexOf("a"));
        assertFalse(reveal(session, "e", "a"));

        session.sync(reordered);
        assertSlots(session, "b", "e", "c", "d");
    }

    @Test public void fullSessionRequiresAnExplicitTargetOnlyForHiddenCards() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        assertTrue(session.needsReplacementTarget("e"));
        assertTrue(session.needsReplacementTarget("new"));
        assertFalse(session.needsReplacementTarget("a"));

        session.sync(List.of("a", "b", "c", "e"));
        assertFalse(session.needsReplacementTarget("e"));
        assertFalse(session.needsReplacementTarget("new"));
    }

    @Test public void visibleCardIdsFollowSlotsAndCannotBeMutatedByThePicker() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        reveal(session, "e", "b");
        assertEquals(List.of("a", "e", "c", "d"), session.visibleCardIds());
        boolean rejected = false;
        try { session.visibleCardIds().clear(); } catch (UnsupportedOperationException expected) { rejected = true; }
        assertTrue(rejected);
        assertSlots(session, "a", "e", "c", "d");
    }

    @Test public void addZoneAddsHiddenCardAndVisibleCardsStillSwap() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("a", "b", "c", "e"));
        assertTrue(drop(session, "e", ParallelSession.ADD_NEW));
        assertSlots(session, "a", "b", "c", "e");

        assertTrue(drop(session, "a", "b"));
        assertSlots(session, "b", "a", "c", "e");
    }

    @Test public void existingTileIsReplacedEvenWhenSpaceIsAvailable() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("a", "b", "c", "e"));
        assertTrue(drop(session, "e", "a"));
        assertSlots(session, "e", "b", "c");

        session.sync(List.of("e", "b", "c", "d", "a"));
        assertTrue(drop(session, "a", "b"));
        assertSlots(session, "e", "a", "c", "d");
    }

    @Test public void pendingAdditionDoesNotClaimAVisibleSlotBeforeCommit() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c"));
        session.sync(List.of("a", "b", "c", "d"), "d");
        session.sync(List.of("a", "b", "c", "d"));
        assertSlots(session, "a", "b", "c");
        assertTrue(drop(session, "d", "a"));
        assertSlots(session, "d", "b", "c");
    }

    @Test public void edgeInsertionAddsHiddenCardAtThePreviewedSlot() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c"));
        session.sync(List.of("a", "b", "c", "new"), "new");
        assertTrue(drop(session, "new", ParallelSession.insertionTarget(1)));
        assertSlots(session, "a", "new", "b", "c");
    }

    @Test public void edgeInsertionRejectsVisibleFullMissingAndInvalidSlots() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        assertFalse(drop(session, "a", ParallelSession.insertionTarget(1)));
        assertFalse(drop(session, "e", ParallelSession.insertionTarget(4)));
        assertFalse(drop(session, "missing", ParallelSession.insertionTarget(1)));
        assertFalse(drop(session, "e", ParallelSession.insertionTarget(-1)));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void previewSlotsShiftExistingCardsAndHideOverflowingNewCard() {
        assertEquals(0, ParallelSession.displayedSlot(0, 1, 4));
        assertEquals(2, ParallelSession.displayedSlot(1, 1, 4));
        assertEquals(3, ParallelSession.displayedSlot(2, 1, 4));
        assertEquals(-1, ParallelSession.displayedSlot(3, 1, 4));
        assertEquals(2, ParallelSession.displayedSlot(2, -1, 3));
    }

    @Test public void dockRotatesOnlyTheOtherTileEvenWhenThereIsRoom() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("video", "notes"));
        assertTrue(session.setPinned("video", true));
        assertEquals("notes", session.rotationTarget());
        assertTrue(session.needsReplacementTarget(null));
        session.sync(List.of("video", "notes", "chat"), "chat");
        assertSlots(session, "video", "notes");
        assertTrue(reveal(session, "chat", "video"));
        assertSlots(session, "video", "chat");
        assertEquals(CardPlacement.Action.FOCUS, session.select("video", "chat").action());
        assertTrue(session.commit(session.select("video", "chat")));
        assertTrue(reveal(session, "notes", "video"));
        assertSlots(session, "video", "notes");
    }

    @Test public void onlyAnExplicitlySelectedUnfixedCardIsEligibleInAnAmbiguousGrid() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "new"));
        assertTrue(session.setPinned("a", true));
        assertEquals(null, session.rotationTarget());
        assertFalse(reveal(session, "new", "b"));
        session.focused("c");
        session.focused("a");
        assertEquals("c", session.rotationTarget());
        assertTrue(reveal(session, "new", "a"));
        assertSlots(session, "a", "b", "new", "d");
        session.focused("new");
        assertTrue(session.setPinned("new", true));
        assertEquals(null, session.rotationTarget());
        assertTrue(session.setPinned("b", true));
        assertEquals("d", session.rotationTarget());
        assertTrue(session.setPinned("d", true));
        assertTrue(session.allPinned());
        assertFalse(reveal(session, "c", "a"));
        assertTrue(session.commit(session.select("b", "a")));
        assertTrue(session.setPinned("new", false));
        assertTrue(reveal(session, "c", "b"));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void pinProtectsBothSidesOfDragAndRechecksPendingReplacement() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("split", "pinned", "chat"));
        session.sync(List.of("split", "pinned", "chat", "late"), "late");
        CardPlacement pending = session.replace("late", "pinned");
        CardPlacement swap = session.replace("pinned", "split");
        CardPlacement insertion = session.planDrop("late", ParallelSession.insertionTarget(0));
        assertTrue(session.setPinned("pinned", true));
        assertFalse(session.commit(pending));
        assertFalse(session.commit(swap));
        assertFalse(session.commit(insertion));
        assertFalse(session.acceptsDrop(null, "pinned"));
        assertFalse(session.acceptsDrop("pinned", "chat"));
        assertFalse(session.place("split", "pinned"));
        assertFalse(session.acceptsDrop("late", ParallelSession.insertionTarget(0)));
        assertTrue(drop(session, "late", ParallelSession.ADD_NEW));
        assertSlots(session, "split", "pinned", "chat", "late");
    }

    @Test public void pinFollowsIdentityAndNeverTransfersToAReplacementOrAnotherSession() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d"));
        assertFalse(session.setPinned("absent", true));
        assertTrue(session.setPinned("b", true));
        session.focused("c");
        session.sync(List.of("d", "b", "c"));
        assertTrue(session.pinned("b"));
        assertEquals("c", session.rotationTarget());
        session.sync(List.of("d", "c"));
        assertFalse(session.hasPins());
        assertTrue(session.setPinned("c", true));
        session.sync(List.of("c"));
        assertFalse(session.hasPins());
        session.sync(List.of("c", "d"));
        assertTrue(session.setPinned("d", true));
        session.clear();
        session.sync(List.of("c", "d"));
        assertFalse(session.hasPins());
        assertFalse(session.needsReplacementTarget("next"));
    }

    @Test public void enlargementKeepsTheGridAndFocusSeparateFromThePresentation() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("video", "notes", "chat", "web", "hidden"));
        assertTrue(session.setPinned("video", true));
        session.focused("notes");
        CardPlacement pending = session.replace("hidden", "chat");
        assertFalse(session.enlarge("hidden", 9));
        assertTrue(session.enlarge("chat", 9));
        assertSlots(session, "chat");
        assertFalse(session.enlarge("video", 11));
        assertFalse(session.commit(pending));
        assertFalse(session.place("web", "chat"));
        assertFalse(session.setPinned("chat", true));
        session.focused("chat");
        session.sync(List.of("chat", "notes", "video", "hidden"));
        assertSlots(session, "chat");
        assertEquals(9, session.restore());
        assertEquals(-1, session.restore());
        assertSlots(session, "video", "notes", "chat");
        assertTrue(session.pinned("video"));
        assertEquals("notes", session.rotationTarget());
    }

    @Test public void losingTheInspectedTileOrResettingTheSessionExitsEnlargement() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c"));
        assertTrue(session.enlarge("b", 5));
        session.sync(List.of("a", "c"));
        assertFalse(session.enlarged());
        assertSlots(session, "a", "c");
        assertTrue(session.enlarge("a", 6));
        session.clear();
        assertFalse(session.enlarged());
        assertEquals(-1, session.restore());
        session.sync(List.of("c"));
        assertTrue(session.enlarge("c", 8));
        assertEquals(8, session.restore());
    }

    private static boolean reveal(ParallelSession session, String source, String preferred) {
        CardPlacement plan = session.select(source, preferred);
        return session.commit(plan) && plan.action() != CardPlacement.Action.FOCUS;
    }

    private static boolean drop(ParallelSession session, String source, String target) {
        return session.commit(session.planDrop(source, target));
    }

    @Test public void dividerSwapProtectsPinnedSlotsAndEnlargementKeepsTheFullGrid() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("first", "second", "third"));
        List<String> before = session.visibleCardIds();
        assertTrue(session.setPinned("first", true));
        assertFalse(session.reorderVisible(List.of("second", "first", "third")));
        assertTrue(session.reorderVisible(List.of("first", "third", "second")));
        assertEquals(List.of("first", "second", "third"), before);
        assertEquals(List.of("first", "third", "second"), session.visibleCardIds());
        assertTrue(session.enlarge("third", 4));
        assertEquals(List.of("third"), session.visibleCardIds());
        assertEquals(List.of("first", "third", "second"), session.gridCardIds());
        assertFalse(session.reorderVisible(before));
        assertEquals(4, session.restore());
        assertEquals(List.of("first", "third", "second"), session.visibleCardIds());
    }

    @Test public void reorderVisibleSwapsExactlyCurrentSetAndRejectsStaleLists() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));

        assertTrue(session.reorderVisible(List.of("b", "a", "d", "c")));
        assertSlots(session, "b", "a", "d", "c");
        assertFalse(session.reorderVisible(List.of("b", "a", "d", "c")));
        assertFalse(session.reorderVisible(List.of("b", "a", "d", "e")));
        assertFalse(session.reorderVisible(List.of("b", "a", "d")));
        assertSlots(session, "b", "a", "d", "c");
    }

    @Test public void reentryFillsUpToFourEvenWhenOnlyOneCardWasSaved() {
        List<String> cards = List.of("a", "b", "c", "d", "e");
        for (int count = 0; count <= cards.size(); count++) {
            ParallelSession session = new ParallelSession();
            session.beginRestore(List.of("a"));
            session.sync(cards.subList(0, count));
            session.finishRestore();
            assertEquals(cards.subList(0, Math.min(count, 4)), session.visibleCardIds());
        }
    }

    @Test public void incrementalRestoreReservesSavedOrderThenFillsFromWorkspace() {
        ParallelSession session = new ParallelSession();
        session.beginRestore(List.of("e", "gone", "b"));
        session.sync(List.of("a", "b", "c", "d"));
        assertSlots(session, "b");
        session.sync(List.of("a", "b", "c", "d", "e"));
        assertEquals(List.of("e", "b"), session.visibleCardIds());
        session.finishRestore();
        assertEquals(List.of("e", "b", "a", "c"), session.visibleCardIds());
    }

    @Test public void closingLeavesRoomUntilReentryAndFullGridKeepsItsOrder() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("a", "b", "c", "e"));
        assertSlots(session, "a", "b", "c");
        List<String> saved = session.visibleCardIds();
        session.clear();
        session.beginRestore(saved);
        session.sync(List.of("e", "a", "b", "c"));
        session.finishRestore();
        assertSlots(session, "a", "b", "c", "e");
        session.sync(List.of("e", "a", "b", "c", "f"));
        assertSlots(session, "a", "b", "c", "e");
        saved = session.visibleCardIds();
        session.clear();
        session.beginRestore(saved);
        session.sync(List.of("f", "e", "a", "b", "c"));
        session.finishRestore();
        assertSlots(session, "a", "b", "c", "e");
    }

    @Test public void missingSavedCardsFallBackToAvailableCards() {
        // If all saved visible cards were removed elsewhere, finishRestore falls back to available cards.
        ParallelSession fallback = new ParallelSession();
        fallback.beginRestore(List.of("gone1", "gone2"));
        fallback.sync(List.of("e", "f"));
        fallback.finishRestore();
        assertSlots(fallback, "e", "f");
    }

    @Test public void staleSingleTileRestoresOtherCardsInWorkspaceOrder() {
        ParallelSession session = new ParallelSession();
        session.beginRestore(List.of("b"));
        session.sync(List.of("a", "b", "c"));
        session.finishRestore();
        assertSlots(session, "b", "a", "c");
        session.clear();
        session.beginRestore(List.of("d"));
        session.sync(List.of("a"));
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.finishRestore();
        assertSlots(session, "d", "a", "b", "c");
    }

    @Test public void tappingAndDroppingIntoHolesKeepPinsAndIgnoreStaleDrops() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a"), null, 3);
        assertEquals(8, session.occupiedSlots());
        session.sync(List.of("a", "b"), null, 1);
        assertSlots(session, "b", "a");
        assertTrue(session.setPinned("a", true));
        assertFalse(session.place("a", ParallelSession.emptyTarget(2)));
        CardPlacement pending = session.planDrop("b", ParallelSession.emptyTarget(2));
        session.sync(List.of("a", "b", "c"), null, 2);
        assertFalse(session.commit(pending));
        assertTrue(session.place("b", ParallelSession.emptyTarget(0)));
        assertEquals(13, session.occupiedSlots());
        assertSlots(session, "b", "c", "a");
        session.sync(List.of("a", "b", "c", "d"));
        assertSlots(session, "b", "d", "c", "a");
        assertEquals(15, session.occupiedSlots());
    }

    @Test public void trailingEdgePacksInPreviewOrderButOrdinaryAddUsesFirstHole() {
        for (boolean edge : new boolean[]{true, false}) {
            ParallelSession session = new ParallelSession();
            session.sync(List.of("a", "b", "c", "d", "new"));
            session.sync(List.of("b", "c", "d", "new"));
            assertEquals(0b1110, session.occupiedSlots());
            assertTrue(drop(session, "new", edge ? ParallelSession.insertionTarget(3) : ParallelSession.ADD_NEW));
            assertEquals(0b1111, session.occupiedSlots());
            if (edge) assertSlots(session, "b", "c", "d", "new");
            else assertSlots(session, "new", "b", "c", "d");
        }
    }

    @Test public void trailingEdgeCannotCompactAPinOrCommitAfterCountChanges() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "new"));
        session.sync(List.of("b", "c", "d", "new"));
        CardPlacement pending = session.planDrop("new", ParallelSession.insertionTarget(3));
        assertTrue(session.setPinned("b", true));
        assertFalse(session.acceptsDrop("new", ParallelSession.insertionTarget(3)));
        assertFalse(session.commit(pending));
        assertEquals(0b1110, session.occupiedSlots());
        assertTrue(session.setPinned("b", false));
        session.sync(List.of("b", "c", "new"));
        assertFalse(session.commit(pending));
        assertSlots(session, "b", "c");
    }

    @Test public void allSparseGridsKeepGeometryAndAdjacentCardIndicesInSync() {
        for (int mask = 0; mask < 16; mask++) {
            ParallelLayout layout = new ParallelLayout(400, 800, 1, 4, .5f, .5f, .5f, 0).withGridSlots(mask);
            int live = 0;
            int[] indices = new int[4];
            for (int slot = 0; slot < 4; slot++) {
                boolean occupied = (mask & (1 << slot)) != 0;
                int empty = layout.emptyIndex(slot);
                assertEquals(occupied, empty == -1);
                int index = indices[slot] = occupied ? live++ : empty;
                assertEquals(slot % 2 == 1, layout.tile(index).left > 200);
                assertEquals(slot > 1, layout.tile(index).top > 400);
            }
            int[] lower = layout.adjacentTilesAt(ParallelLayout.Axis.COLUMNS, 200, 600);
            assertEquals(indices[2], lower[0]);
            assertEquals(indices[3], lower[1]);
        }
    }

    @Test public void gridDefaultsRespectEnlargementScenesPresetsAndCustomRatios() {
        StagePresentation p = new StagePresentation();
        for (int i = 0; i < 4; i++) {
            assertTrue(p.useDefaultGrid(i, true, false, false));
            assertTrue(p.useDefaultGrid(i, false, false, false));
        }
        assertFalse(p.useDefaultGrid(1, true, true, false));
        assertFalse(p.useDefaultGrid(2, false, false, true));
        p.setParallelPreset(2, ParallelLayout.Preset.PAIR_LEFT_RIGHT);
        assertFalse(p.useDefaultGrid(2, true, false, false));
        p.setParallelFraction(ParallelLayout.Preset.THREE_TOP_MAIN, ParallelLayout.Axis.ROWS, .42f);
        assertFalse(p.useDefaultGrid(3, true, false, false));
    }

    private static void assertSlots(ParallelSession session, String... names) {
        assertEquals(names.length, session.size());
        for (int index = 0; index < names.length; index++) {
            assertEquals(index, session.indexOf(names[index]));
        }
    }

    @org.junit.Test public void scenePinsSurviveDockRotationWithoutFillingUnusedSlots() {
        ParallelSession tiles = new ParallelSession();
        java.util.List<String> all = java.util.Arrays.asList("a","b","c","d");
        assertTrue(tiles.configureScene(all, all.subList(0,2), true));
        assertEquals("b",tiles.rotationTarget());
        assertTrue(tiles.commit(tiles.select("d","a")));
        tiles.sync(all);
        assertEquals(java.util.Arrays.asList("a","d"),tiles.visibleCardIds());
        assertTrue(tiles.configureScene(all,all.subList(0,3),false));
        assertEquals("a",tiles.rotationTarget());
        assertTrue(tiles.commit(tiles.select("d","b")));
        assertEquals(java.util.Arrays.asList("d","b","c"),tiles.visibleCardIds());
        assertFalse(tiles.configureScene(all,java.util.Arrays.asList("b","gone"),false));
        assertEquals(java.util.Arrays.asList("d","b","c"),tiles.visibleCardIds());
    }

    @Test public void shrinkingToTwoSplitPreservesPinsAndFocusAndStaysTwoSplitUntilExpanded() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d"));
        assertTrue(session.setPinned("b", true));
        assertTrue(session.applyTileCount(2, "d", false));
        assertEquals(2, session.visibleLimit());
        assertSlots(session, "b", "d");
        assertEquals(0b11, session.occupiedSlots());

        // Hidden and new cards require replacement while in explicit 2-split.
        assertTrue(session.needsReplacementTarget("c"));
        assertTrue(session.needsReplacementTarget(null));
        assertFalse(session.needsReplacementTarget("b"));
        session.sync(List.of("a", "b", "c", "d", "e"));
        assertSlots(session, "b", "d");

        // Rotating with one pin replaces only the unpinned tile.
        assertTrue(session.commit(session.select("c", "b")));
        assertSlots(session, "b", "c");

        // Without pins, select still replaces instead of growing into 3-split.
        assertTrue(session.setPinned("b", false));
        assertTrue(session.needsReplacementTarget("a"));
        assertTrue(session.commit(session.select("a", "c")));
        assertSlots(session, "b", "a");

        // Explicit edge insertion expands past the 2-split limit cleanly.
        assertTrue(drop(session, "d", ParallelSession.insertionTarget(1)));
        assertSlots(session, "b", "d", "a");
        assertEquals(3, session.visibleLimit());

        // Expanding back to 4-split pulls the remaining available card back in.
        assertTrue(session.applyTileCount(4, "b", false));
        assertEquals(4, session.visibleLimit());
        assertEquals(4, session.size());
        assertTrue(session.visibleCardIds().containsAll(List.of("a", "b", "c", "d")));
    }

    @Test public void shrinkingRefusesWhenMoreCardsArePinnedThanTargetWithoutMutatingEnlargeState() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d"));
        assertTrue(session.setPinned("a", true));
        assertTrue(session.setPinned("b", true));
        assertTrue(session.setPinned("c", true));
        assertTrue(session.enlarge("d", 42));
        assertFalse(session.applyTileCount(2, "d", false));
        assertTrue(session.enlarged());
        assertEquals(List.of("d"), session.visibleCardIds());
        assertEquals(List.of("a", "b", "c", "d"), session.gridCardIds());
        assertEquals(4, session.visibleLimit());
        assertEquals(42, session.restore());
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void closingVisibleCardInExplicitTwoSplitBackfillsFromHiddenAndSurvivesRestore() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d"));
        assertTrue(session.setPinned("a", true));
        assertTrue(session.applyTileCount(2, "b", false));
        assertSlots(session, "a", "b");

        // Closing b pulls c into the vacated slot while keeping a pinned in slot 0.
        session.sync(List.of("a", "c", "d"));
        assertSlots(session, "a", "c");
        assertTrue(session.pinned("a"));
        assertEquals(2, session.visibleLimit());

        // Mode switch / restart with the saved 2-card visible list stays 2-split instead of growing to 3.
        List<String> saved = session.gridCardIds();
        ParallelSession restored = new ParallelSession();
        restored.beginRestore(saved, saved.size());
        restored.sync(List.of("a", "c", "d"));
        restored.finishRestore();
        assertEquals(2, restored.visibleLimit());
        assertSlots(restored, "a", "c");
    }

    @Test public void shrinkingFromThreeTileSceneToTwoSplitKeepsTwoTilesAcrossRestore() {
        ParallelSession session = new ParallelSession();
        List<String> all = List.of("a", "b", "c", "d");
        assertTrue(session.configureScene(all, List.of("a", "b", "c"), false));
        assertTrue(session.applyTileCount(2, "a", false));
        assertEquals(2, session.visibleLimit());
        assertSlots(session, "b", "c");

        List<String> saved = session.gridCardIds();
        ParallelSession restored = new ParallelSession();
        restored.beginRestore(saved, 2);
        restored.sync(all);
        restored.finishRestore();
        assertEquals(2, restored.visibleLimit());
        assertSlots(restored, "b", "c");
    }

    @Test public void restoreRespectsExplicitTwoSplitLimitAndDefaultFourGridReset() {
        ParallelSession session = new ParallelSession();
        session.beginRestore(List.of("b", "d"), 2);
        session.sync(List.of("a", "b", "c", "d"));
        session.finishRestore();
        assertEquals(2, session.visibleLimit());
        assertSlots(session, "b", "d");

        // If one saved card disappeared, backfill only up to the restored limit (2).
        ParallelSession missing = new ParallelSession();
        missing.beginRestore(List.of("b", "gone"), 2);
        missing.sync(List.of("a", "b", "c", "d"));
        missing.finishRestore();
        assertEquals(2, missing.visibleLimit());
        assertSlots(missing, "b", "a");

        // Resetting back to default 4-grid with 2 total cards restores limit 4 for future adds.
        ParallelSession pairOnly = new ParallelSession();
        pairOnly.sync(List.of("a", "b"));
        assertTrue(pairOnly.applyTileCount(2, "a", false));
        assertEquals(2, pairOnly.visibleLimit());
        assertTrue(pairOnly.applyTileCount(4, "a", true));
        assertEquals(4, pairOnly.visibleLimit());
        assertSlots(pairOnly, "a", "b");
        pairOnly.sync(List.of("a", "b", "c"));
        assertSlots(pairOnly, "a", "b", "c");
    }
}
