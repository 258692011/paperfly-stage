package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class TransferImagePreviewTest {
    private final TransferImagePreview<String> image = new TransferImagePreview<>();

    @Test public void failedOriginalRevokesAlreadyDisplayedFrameAndRequiresANewPress() {
        image.begin(10);
        assertTrue(image.publish(10, "A"));
        List<String> selection = new ArrayList<>();
        selection.add(image.thumbnail());
        image.observe(() -> selection.add(image.thumbnail()));
        assertTrue(image.finish(10, false));
        assertTrue(image.failed());
        assertFalse(image.pending());
        assertNull(image.thumbnail());
        assertEquals(2, selection.size());
        assertNull(selection.get(1));

        // A changed source cannot be captured or committed by the failed operation.
        assertFalse(image.publish(10, "B"));
        assertFalse(image.finish(10, true));
        assertTrue(image.failed());
        image.begin(11);
        assertTrue(image.publish(11, "B"));
        assertTrue(image.finish(11, true));
        assertEquals("B", image.thumbnail());
        assertEquals(2, selection.size());
    }

    @Test public void selectionOpenedBeforePreviewAlsoReceivesRevocation() {
        image.begin(20);
        List<String> changes = new ArrayList<>();
        image.observe(() -> changes.add(image.thumbnail()));
        assertTrue(image.publish(20, "photo"));
        assertTrue(image.finish(20, false));
        assertEquals(2, changes.size());
        assertEquals("photo", changes.get(0));
        assertNull(changes.get(1));
    }

    @Test public void savedOriginalWithoutThumbnailReplacesLoadingInEitherDragPhase() {
        image.begin(24);
        assertFalse(image.needsSummary(TransferPolicy.State.GRAB_READY));
        List<Boolean> pending = new ArrayList<>();
        image.observe(() -> pending.add(image.pending()));
        assertTrue(image.finish(24, true));
        assertEquals(List.of(false), pending);
        assertFalse(image.failed());
        assertTrue(image.needsSummary(TransferPolicy.State.GRAB_READY));
        assertTrue(image.needsSummary(TransferPolicy.State.DRAGGING));
        assertFalse(image.needsSummary(TransferPolicy.State.SELECTION_BOX));
        image.begin(25);
        image.publish(25, "photo");
        image.finish(25, true);
        assertFalse(image.needsSummary(TransferPolicy.State.GRAB_READY));
    }

    @Test public void cancellationDropsLatePreviewsAndCompletions() {
        image.begin(30);
        image.observe(() -> fail("cancelled selection was notified"));
        image.clear();
        assertFalse(image.publish(30, "late"));
        assertFalse(image.finish(30, true));
        assertNull(image.thumbnail());
    }

    @Test public void newDragAfterStashingCannotInheritPreviousPictureOrFailure() {
        image.begin(40);
        image.publish(40, "stored");
        assertTrue(image.finish(40, true));
        image.clear();
        image.begin(41);
        assertNull(image.thumbnail());
        assertTrue(image.publish(41, "new"));
        assertFalse(image.publish(40, "stored"));
        assertFalse(image.finish(40, false));
        assertTrue(image.pending());
        assertEquals("new", image.thumbnail());
        assertTrue(image.finish(41, true));
        assertFalse(image.failed());
    }
}
