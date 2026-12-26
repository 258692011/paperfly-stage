package cn.paperfly.workbench;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class CardPlacementTest {
    @Test public void explicitDestinationBeatsSpareCapacityInBothModes() {
        ParallelSession tiled = new ParallelSession();
        OpenCanvasSession canvas = new OpenCanvasSession();
        List<String> pair = List.of("a", "b");
        List<String> all = List.of("a", "b", "new");
        tiled.sync(pair);
        canvas.sync(pair);
        tiled.sync(all, "new");
        canvas.sync(all, "new");
        assertEquals(pair, tiled.visibleCardIds());
        assertEquals(pair, canvas.visibleCardIds());
        assertNull(canvas.dropTarget("new", "a"));
        assertEquals("a", canvas.dropTarget("b", "a"));
        assertTrue(tiled.commit(tiled.replace("new", "b")));
        assertTrue(canvas.replaceSlot("new", "b"));
        assertEquals(List.of("a", "new"), tiled.visibleCardIds());
        assertEquals(tiled.visibleCardIds(), canvas.visibleCardIds());
        assertEquals("new", canvas.focusedCardId());
        assertTrue(tiled.commit(tiled.replace("a", "new")));
        assertTrue(canvas.replaceSlot("a", "new"));
        assertEquals(List.of("new", "a"), tiled.visibleCardIds());
        assertEquals(tiled.visibleCardIds(), canvas.visibleCardIds());
        assertEquals("a", canvas.focusedCardId());
    }

    @Test public void dropPreviewCanPrecedeRegistrationButCommitRequiresARealSource() {
        List<String> visible = List.of("a", "b");
        assertTrue(CardPlacement.needsTarget(visible, 2, null));
        assertTrue(CardPlacement.acceptsDrop(visible, 2, null, "a"));
        assertFalse(CardPlacement.acceptsDrop(visible, 2, null, null));
        assertTrue(CardPlacement.acceptsDrop(visible, 3, null, null));
        assertNull(CardPlacement.insert(visible, 3, null, 1));
        assertNull(CardPlacement.select(visible, 3, null, "a", true));
    }

    @Test public void capacityAndMissingDestinationNeverGuessWhichCardToEvict() {
        ParallelSession tiled = new ParallelSession();
        OpenCanvasSession canvas = new OpenCanvasSession();
        List<String> all = List.of("a", "b", "c", "d", "e");
        tiled.sync(all);
        canvas.sync(all);
        assertFalse(tiled.acceptsDrop(null, null));
        assertFalse(tiled.acceptsDrop(null, ParallelSession.ADD_NEW));
        assertFalse(canvas.acceptsDrop(null, null));
        assertFalse(canvas.replaceSlot("d", "gone"));
        assertFalse(tiled.commit(tiled.replace("e", "gone")));
        assertFalse(tiled.commit(tiled.select("e", null)));
        assertEquals(all.subList(0, 4), tiled.visibleCardIds());
        assertEquals(all.subList(0, 3), canvas.visibleCardIds());
    }

    @Test public void closeDuringOpenCannotReplaceAnUnrelatedTileOrAppend() {
        for (String closed : List.of("a", "e")) {
            ParallelSession s = new ParallelSession();
            List<String> all = List.of("a", "b", "c", "d", "e");
            s.sync(all);
            CardPlacement request = s.replace("e", "a");
            java.util.ArrayList<String> retained = new java.util.ArrayList<>(all);
            retained.remove(closed);
            s.sync(retained);
            List<String> before = s.visibleCardIds();
            assertFalse(s.commit(request));
            assertEquals(before, s.visibleCardIds());
        }
    }

    @Test public void queuedSwapCannotTurnIntoReplacementOrViceVersa() {
        ParallelSession s = new ParallelSession();
        s.sync(List.of("a", "b", "c", "d", "e"));
        CardPlacement swap = s.replace("a", "b");
        CardPlacement replace = s.replace("e", "b");
        assertTrue(s.place("e", "a"));
        assertFalse(s.commit(swap));
        assertFalse(s.commit(replace));
        assertEquals(List.of("e", "b", "c", "d"), s.visibleCardIds());
    }

    @Test public void insertionTracksAnchorAcrossCompactionAndRejectsMissingAnchor() {
        ParallelSession s = new ParallelSession();
        s.sync(List.of("a", "b", "c", "pending"), "pending");
        CardPlacement insert = s.planDrop("pending", ParallelSession.insertionTarget(2));
        s.sync(List.of("b", "c", "pending"));
        assertTrue(s.commit(insert));
        assertEquals(List.of("b", "pending", "c"), s.visibleCardIds());
        s.sync(List.of("b", "pending", "c", "later"), "later");
        CardPlacement later = s.planDrop("later", ParallelSession.insertionTarget(2));
        s.sync(List.of("b", "pending", "later"));
        assertFalse(s.commit(later));
        assertEquals(List.of("b", "pending"), s.visibleCardIds());
    }

    @Test public void ordinaryRevealWithSpaceAndFocusOnlyDoNotExchangeCards() {
        ParallelSession s = new ParallelSession();
        s.sync(List.of("a", "b", "c"), "c");
        assertTrue(s.commit(s.select("c", "a")));
        assertTrue(s.commit(s.select("b", "a")));
        assertEquals(List.of("a", "b", "c"), s.visibleCardIds());
    }
}
