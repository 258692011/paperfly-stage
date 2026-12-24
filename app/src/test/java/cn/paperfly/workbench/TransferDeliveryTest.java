package cn.paperfly.workbench;

import android.view.KeyEvent;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TransferDeliveryTest {
    @Test public void pasteUsesTheNarrowCommandPathRatherThanGeneralKeyboardForwarding() {
        assertTrue(LiveWindowEngine.supportsKeyPair(KeyEvent.KEYCODE_PASTE));
        assertTrue(LiveWindowEngine.supportsKeyPair(KeyEvent.KEYCODE_BACK));
        assertFalse(LiveWindowEngine.supportsKeyPair(KeyEvent.KEYCODE_CUT));
        assertFalse(LiveWindowEngine.supportsKeyPair(KeyEvent.KEYCODE_HOME));
        assertFalse(LiveWindowEngine.supportsKeyPair(KeyEvent.KEYCODE_POWER));
        assertFalse(InputPolicy.allowedKey(KeyEvent.KEYCODE_PASTE));
    }

    private static TransferDelivery request(int display) {
        return new TransferDelivery(new TransferPolicy.DropTarget(17,
                display > 0 ? TransferPolicy.DropTarget.Kind.LIVE_WINDOW : TransferPolicy.DropTarget.Kind.LAZY_RAIL,
                "window", "example.app", 10, display, "App", 0, 0, 10, 10));
    }

    @Test public void cannotPrepareAnIdenticallyNamedReplacementOrClone() {
        TransferDelivery d = request(5);
        assertTrue(d.matches(17, "window", "example.app", 10, 5));
        assertFalse(d.matches(18, "window", "example.app", 10, 5));
        assertFalse(d.matches(17, "another", "example.app", 10, 5));
        assertFalse(d.matches(17, "window", "different", 10, 5));
        assertFalse(d.matches(17, "window", "example.app", 0, 5));
        assertFalse(d.matches(17, "window", "example.app", 10, 6));
        assertFalse(d.ready(6));
        assertFalse(d.claim());
    }

    @Test public void unboundDockAppCannotStandInForAnOpenWindow() {
        TransferDelivery d = new TransferDelivery(new TransferPolicy.DropTarget(17,
                TransferPolicy.DropTarget.Kind.DOCK_APP, null, "example.app", 10, -1, "App", 0, 0, 10, 10));
        assertFalse(d.matches(17, "window", "example.app", 10, 7));
        assertFalse(d.matches(17, null, "example.app", 10, 7));
    }

    @Test public void lazyTargetBindsExactlyOnePositiveDisplay() {
        TransferDelivery d = request(-1);
        assertTrue(d.matches(17, "window", "example.app", 10, -1));
        assertFalse(d.ready(0));
        assertTrue(d.ready(7));
        assertFalse(d.ready(8));
        assertFalse(d.matches(17, "window", "example.app", 10, 8));
        assertEquals(7, d.displayId());
        assertTrue(d.claim());
        assertFalse(d.claim());
        assertTrue(d.close());
        assertFalse(d.active());
        assertFalse(d.close());
    }

    @Test public void lateOpenCannotCompleteNewRequestToSameWindow() {
        TransferDelivery first = request(-1);
        assertTrue(first.close());
        TransferDelivery second = request(-1);
        assertFalse(first.ready(9));
        assertFalse(first.claim());
        assertTrue(second.waiting());
        assertTrue(second.ready(9));
        assertTrue(second.claim());
    }

    @Test public void cancellationWhileWaitingForPasteOrWorkerPreventsDispatch() {
        TransferDelivery d = request(8);
        assertTrue(d.ready(8));
        assertTrue(d.close());
        assertFalse(d.claim());
        assertFalse(d.active());
    }

    @Test public void cancellingAQueuedSelectionOnlyClearsItsOwnCallback() {
        StageSelection selection = new StageSelection();
        Runnable transfer = () -> {};
        Runnable newer = () -> {};
        selection.awaitOpen(2, transfer);
        selection.cancelContinuation(transfer);
        selection.openFailed(2, true);
        selection.onBackground();
        assertNull(selection.takeOpened(2));
        selection.awaitOpen(2, newer);
        selection.cancelContinuation(transfer);
        assertSame(newer, selection.takeOpened(2).after);
        StageSelection.Request resume = selection.beginResume(2, transfer);
        selection.cancelContinuation(transfer);
        assertFalse(selection.finishResume(resume));
        selection.defer(2, transfer);
        selection.cancelContinuation(transfer);
        assertNull(selection.takeDeferred());
        selection.awaitOpen(2, null);
        selection.cancelContinuation(null);
        assertTrue(selection.awaitingOpen(2));
    }
}
