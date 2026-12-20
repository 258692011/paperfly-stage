package cn.paperfly.workbench;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ParallelSessionTest {
    @Test public void targetedReplacementAfterRestoreKeepsTheOtherSlotsAndHiddenCards() {
        ParallelSession session = new ParallelSession();
        session.beginRestore(List.of("b", "a"));
        session.sync(List.of("a", "b", "hidden"));
        session.finishRestore();
        assertSlots(session, "b", "a");

        session.sync(List.of("a", "b", "hidden", "new"), "new");
        assertSlots(session, "b", "a");
        assertTrue(session.drop("new", "b"));
        assertSlots(session, "new", "a");

        List<String> saved = session.visibleCardIds();
        session.clear();
        session.beginRestore(saved);
        session.sync(List.of("hidden", "b", "a", "new"));
        session.finishRestore();
        assertSlots(session, "new", "a");
        assertTrue(session.drop("b", "a"));
        assertSlots(session, "new", "b");
    }

    @Test public void firstFourCardsAreVisibleAndRevealUsesTheFocusedSlot() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e", "f"));
        assertSlots(session, "a", "b", "c", "d");
        assertEquals(-1, session.indexOf("e"));
        assertEquals(-1, session.indexOf("f"));

        assertTrue(session.reveal("e", "b"));
        assertSlots(session, "a", "e", "c", "d");
        assertEquals(-1, session.indexOf("b"));
        assertFalse(session.reveal("e", "a"));
        assertFalse(session.reveal("unknown", "e"));
        assertSlots(session, "a", "e", "c", "d");

        assertFalse(session.reveal("f", "b"));
        assertSlots(session, "a", "e", "c", "d");
        assertEquals("a", session.replacementTarget("b"));
        assertTrue(session.reveal("b", session.replacementTarget("e")));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void syncCompactsVisibleTilesAndDoesNotRevealPreviouslyHiddenCards() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e", "f"));
        session.reveal("f", "b");

        session.sync(List.of("e", "b", "c", "d", "f"));
        assertSlots(session, "f", "c", "d");
        assertEquals(-1, session.indexOf("a"));
        assertEquals(-1, session.indexOf("b"));
        assertEquals(-1, session.indexOf("e"));
        assertFalse(session.reveal("a", "f"));

        assertTrue(session.reveal("e", "f"));
        assertSlots(session, "f", "c", "d", "e");
        session.sync(List.of("e", "c"));
        assertSlots(session, "c", "e");
    }

    @Test public void syncAddsNewCardsBeforePreviouslyHiddenCards() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("b", "c", "e", "f"));
        assertSlots(session, "b", "c", "f");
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
        assertTrue(session.reveal("b", "e"));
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
        session.reveal("e", "b");
        List<String> reordered = List.of("b", "e", "c", "d", "a");

        session.sync(reordered);
        assertSlots(session, "a", "e", "c", "d");
        session.clear();
        assertEquals(-1, session.indexOf("a"));
        assertFalse(session.reveal("e", "a"));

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
        session.reveal("e", "b");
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
        assertTrue(session.drop("e", ParallelSession.ADD_NEW));
        assertSlots(session, "a", "b", "c", "e");

        assertTrue(session.drop("a", "b"));
        assertSlots(session, "b", "a", "c", "e");
    }

    @Test public void existingTileIsReplacedEvenWhenSpaceIsAvailable() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        session.sync(List.of("a", "b", "c", "e"));
        assertTrue(session.drop("e", "a"));
        assertSlots(session, "e", "b", "c");

        session.sync(List.of("e", "b", "c", "d", "a"));
        assertTrue(session.drop("a", "b"));
        assertSlots(session, "e", "a", "c", "d");
    }

    @Test public void concealLetsANewCardReplaceItsDropTargetInsteadOfAppending() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c"));
        session.sync(List.of("a", "b", "c", "d"));
        assertSlots(session, "a", "b", "c", "d");
        session.conceal("d");
        assertSlots(session, "a", "b", "c");
        assertTrue(session.drop("d", "a"));
        assertSlots(session, "d", "b", "c");
    }

    @Test public void edgeInsertionAddsHiddenCardAtThePreviewedSlot() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "new"));
        session.conceal("new");
        assertTrue(session.drop("new", ParallelSession.insertionTarget(1)));
        assertSlots(session, "a", "new", "b", "c");
    }

    @Test public void edgeInsertionRejectsVisibleFullMissingAndInvalidSlots() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        assertFalse(session.drop("a", ParallelSession.insertionTarget(1)));
        assertFalse(session.drop("e", ParallelSession.insertionTarget(4)));
        assertFalse(session.drop("missing", ParallelSession.insertionTarget(1)));
        assertFalse(session.drop("e", ParallelSession.insertionTarget(-1)));
        assertSlots(session, "a", "b", "c", "d");
    }

    @Test public void previewSlotsShiftExistingCardsAndHideOverflowingNewCard() {
        assertEquals(0, ParallelSession.displayedSlot(0, 1, 4));
        assertEquals(2, ParallelSession.displayedSlot(1, 1, 4));
        assertEquals(3, ParallelSession.displayedSlot(2, 1, 4));
        assertEquals(-1, ParallelSession.displayedSlot(3, 1, 4));
        assertEquals(2, ParallelSession.displayedSlot(2, -1, 3));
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

    @Test public void restorePreservesHiddenCardsAcrossCloseAddModeSwitchAndRestart() {
        // Start with 5 cards (a, b, c, d, e): a..d visible, e hidden.
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a", "b", "c", "d", "e"));
        assertSlots(session, "a", "b", "c", "d");

        // Close d -> visible shrinks to 3 (a, b, c); e stays hidden.
        session.sync(List.of("a", "b", "c", "e"));
        assertSlots(session, "a", "b", "c");
        List<String> persistedVisible = session.visibleCardIds();
        assertTrue(session.matchesVisible(persistedVisible));

        // Restart with incremental window restore: e must NOT jump into slot 4.
        ParallelSession restarted = new ParallelSession();
        restarted.beginRestore(persistedVisible);
        restarted.sync(List.of("a"));
        restarted.sync(List.of("a", "b"));
        restarted.sync(List.of("a", "b", "c"));
        restarted.sync(List.of("a", "b", "c", "e"));
        restarted.finishRestore();
        assertSlots(restarted, "a", "b", "c");
        assertEquals(-1, restarted.indexOf("e"));

        // Add f after restore completes: f appears in slot 4 while e stays hidden.
        restarted.sync(List.of("a", "b", "c", "e", "f"));
        assertSlots(restarted, "a", "b", "c", "f");
        assertEquals(-1, restarted.indexOf("e"));
        List<String> afterAdd = restarted.visibleCardIds();

        // Switch out of parallel mode and back in, then restart again: f stays visible, e stays hidden.
        restarted.clear();
        restarted.beginRestore(afterAdd);
        restarted.sync(List.of("a", "b", "c", "f", "e"));
        restarted.finishRestore();
        assertSlots(restarted, "a", "b", "c", "f");
        assertEquals(-1, restarted.indexOf("e"));

        // If all saved visible cards were removed elsewhere, finishRestore falls back to available cards.
        ParallelSession fallback = new ParallelSession();
        fallback.beginRestore(List.of("gone1", "gone2"));
        fallback.sync(List.of("e", "f"));
        fallback.finishRestore();
        assertSlots(fallback, "e", "f");
    }

    private static void assertSlots(ParallelSession session, String... names) {
        assertEquals(names.length, session.size());
        for (int index = 0; index < names.length; index++) {
            assertEquals(index, session.indexOf(names[index]));
        }
    }

    @Test public void targetedPickerWaitsForLoadAndReplacesWithoutAllocatingAnExtraTile() {
        for (int count=1; count<=4; count++) {
            ParallelSession session = new ParallelSession();
            List<String> original = List.of("a","b","c","d").subList(0,count);
            List<String> available = new java.util.ArrayList<>(original);
            session.sync(original);
            available.add("incoming");
            session.sync(available, "incoming");
            session.sync(available); // arrange while loading, or a failed open
            assertEquals(original, session.visibleCardIds());
            String last = original.get(count-1);
            assertTrue(session.drop("incoming", last));
            assertEquals(count,session.size());
            assertEquals(count-1,session.indexOf("incoming"));
            assertEquals(-1,session.indexOf(last));
            assertTrue(session.drop(last, "incoming")); // already open but hidden
            assertEquals(original,session.visibleCardIds());
        }
    }

    @Test public void staleTargetDoesNotReplaceAnotherCard() {
        ParallelSession session = new ParallelSession();
        session.sync(List.of("a","b"));
        session.sync(List.of("a","b","c"),"c");
        session.sync(List.of("a","c"));
        assertFalse(session.drop("c","b"));
        assertSlots(session,"a");
        assertTrue(session.reveal("c",null));
        assertSlots(session,"a","c");
    }
}
