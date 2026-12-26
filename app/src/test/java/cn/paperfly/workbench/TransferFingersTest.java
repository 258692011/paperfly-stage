package cn.paperfly.workbench;

import org.junit.Test;

import static cn.paperfly.workbench.TransferFingers.Route.*;
import static org.junit.Assert.*;

public class TransferFingersTest {
    private final TransferFingers pair = new TransferFingers();

    private void join() {
        pair.join(7, 3, 20, 60, 120, 90);
    }

    @Test public void eitherFingerCanStartAPinchBeforeTheHold() {
        join();
        assertEquals(WAIT, pair.route(false, false, true, false, 23, 64, 116, 87, 25));
        assertEquals(REPLAY, pair.route(false, false, true, false, 20, 60, 114, 90, 25));
        assertFalse(pair.active());
        join();
        assertEquals(REPLAY, pair.route(false, false, true, false, 26, 60, 120, 90, 25));
        assertFalse(pair.active());
    }

    @Test public void shortTapAndExtraFingerBeforeTakeoverFollowOriginalGesture() {
        join();
        assertEquals(REPLAY, pair.route(false, false, true, true, 20, 60, 120, 90, 25));
        assertFalse(pair.active());
        join();
        assertEquals(REPLAY, pair.route(false, false, false, false, 0, 0, 0, 0, 25));
        assertFalse(pair.active());
    }

    @Test public void claimedPairTracksOriginalIdsThenDropsOnlyOnce() {
        join();
        pair.claim();
        assertTrue(pair.dragging());
        assertEquals(7, pair.primaryId());
        assertEquals(3, pair.helperId());
        assertEquals(MOVE, pair.route(false, false, true, false, 320, 480, 0, 20, 25));
        assertEquals(DROP, pair.route(false, false, true, true, 330, 482, 0, 20, 25));
        assertEquals(SWALLOW, pair.route(false, false, false, false, 0, 0, 0, 0, 25));
        assertEquals(SWALLOW, pair.route(true, false, false, false, 0, 0, 0, 0, 25));
        assertFalse(pair.active());
    }

    @Test public void cancelLostPointerOrThirdFingerNeverDrops() {
        join();
        assertEquals(CANCEL, pair.route(true, true, true, false, 20, 60, 120, 90, 25));
        assertFalse(pair.active());
        join();
        pair.claim();
        assertEquals(CANCEL, pair.route(false, true, true, true, 20, 60, 120, 90, 25));
        assertEquals(SWALLOW, pair.route(true, false, false, false, 0, 0, 0, 0, 25));
        join();
        pair.claim();
        assertEquals(CANCEL, pair.route(false, false, false, false, 0, 0, 0, 0, 25));
        assertEquals(SWALLOW, pair.route(false, false, true, true, 20, 60, 120, 90, 25));
        pair.reset();
        assertFalse(pair.active());
    }
}
