package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class ColdCardHandoffTest {
    @Test public void singleStaticFrameWithContentRevealsWithoutWaitingForAnotherFrame() {
        ColdCardHandoff gate = new ColdCardHandoff();
        assertFalse(gate.beginProbe(0));
        assertFalse(gate.started());
        assertFalse(gate.expire(0));
        assertTrue(gate.beginProbe(1));
        assertTrue(gate.finishProbe(true));
        assertFalse(gate.waiting());
        assertFalse(gate.expire(1));
        assertFalse(gate.replacedFallback(2));
        assertFalse(gate.beginProbe(2));
    }

    @Test public void blankFirstBufferKeepsCoverAndRechecksNewFrameThatArrivedDuringCopy() {
        ColdCardHandoff gate = new ColdCardHandoff();
        assertTrue(gate.beginProbe(1));
        assertFalse(gate.beginProbe(2));
        assertFalse(gate.finishProbe(false));
        assertTrue(gate.waiting());
        assertFalse(gate.beginProbe(1));
        assertTrue(gate.beginProbe(2));
        assertTrue(gate.finishProbe(true));
        assertFalse(gate.waiting());
    }

    @Test public void noPollingAndBoundedWorkEvenWhenAnAppContinuouslyDrawsBlack() {
        ColdCardHandoff gate = new ColdCardHandoff();
        for (int frame = 1; frame <= ColdCardHandoff.MAX_PROBES; frame++) {
            assertTrue(gate.beginProbe(frame));
            assertFalse(gate.finishProbe(false));
            assertFalse(gate.beginProbe(frame));
        }
        assertFalse(gate.beginProbe(60));
        assertTrue(gate.expire(60));
        assertFalse(gate.waiting());
        assertFalse(gate.replacedFallback(60));
        assertTrue(gate.replacedFallback(61));
    }

    @Test public void timeoutRetainsBlendingAndLateCopyCannotAffectReplacement() {
        ColdCardHandoff first = new ColdCardHandoff();
        assertTrue(first.beginProbe(1));
        assertTrue(first.expire(2));
        ColdCardHandoff second = new ColdCardHandoff();
        assertTrue(second.beginProbe(1));
        assertFalse(first.finishProbe(true));
        assertFalse(first.expire(3));
        assertFalse(first.replacedFallback(2));
        assertTrue(second.waiting());
        assertTrue(second.finishProbe(true));
    }

    @Test public void protectedStaticFrameCancelsCopyWithoutEnteringTimeoutFallback() {
        for (int kind : new int[]{SecureWindowPolicy.KIND_APP_WINDOW, SecureWindowPolicy.KIND_SECURE_IME}) {
            SecureWindowPolicy.Tracker secure = new SecureWindowPolicy.Tracker();
            ColdCardHandoff gate = new ColdCardHandoff();
            long ticket = secure.previewTicket();
            assertTrue(gate.beginProbe(1));
            secure.observe(kind, "protected");
            assertFalse(secure.permitsPreview(ticket));
            gate.cancel();
            assertFalse(gate.waiting());
            assertFalse(gate.expire(1));
            assertFalse(gate.replacedFallback(2));
            secure.observe(SecureWindowPolicy.KIND_NONE, "ordinary");
            assertFalse(secure.permitsPreview(ticket));
            assertFalse(gate.finishProbe(true));
        }
    }

    @Test public void failureOrSurfaceLossRevokesQueuedProbeAndItsDeadline() {
        ColdCardHandoff gate = new ColdCardHandoff();
        assertTrue(gate.beginProbe(1));
        gate.cancel();
        assertFalse(gate.waiting());
        assertFalse(gate.finishProbe(true));
        assertFalse(gate.expire(2));
        assertFalse(gate.beginProbe(3));
        assertFalse(gate.replacedFallback(3));
    }
}
