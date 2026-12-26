package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class InputFocusGateTest {
    @Test public void phonePadKeepsSharedFocusButLocalEditorsAndDialogsCanAcquireIt() {
        assertTrue(InputFocusGate.proxyTouch(true, true, true, true, false));
        assertFalse(InputFocusGate.proxyTouch(true, true, true, false, false));
        assertFalse(InputFocusGate.proxyTouch(true, true, true, true, true));
        assertFalse(InputFocusGate.proxyTouch(false, true, true, true, false));
        assertFalse(InputFocusGate.proxyTouch(true, true, false, true, false));
        assertTrue(InputFocusGate.proxyTouch(true, false, false, false, false));
        assertFalse(InputFocusGate.proxyTouch(false, false, false, false, false));
    }

    @Test public void initialOrInvalidDisplayRequiresFocusOnTouch() {
        InputFocusGate gate = new InputFocusGate();
        assertEquals(-1, gate.currentDisplay());
        assertTrue(gate.shouldRequestFocusOnTouch(42));
        assertTrue(gate.shouldRequestFocusOnTouch(0));
        assertTrue(gate.shouldRequestFocusOnTouch(-1));
    }

    @Test public void consecutiveTouchesOnFocusedDisplaySkipRedundantFocusRequests() {
        InputFocusGate gate = new InputFocusGate();
        gate.recordFocusRequested(42);
        assertFalse(gate.shouldRequestFocusOnTouch(42));
        assertFalse(gate.shouldRequestFocusOnTouch(42));
        assertTrue(gate.shouldRequestFocusOnTouch(43));
    }

    @Test public void hostFocusOrInvalidationRearmsNextAppTouchFocus() {
        InputFocusGate gate = new InputFocusGate();
        gate.recordFocusRequested(42);
        gate.recordFocusRequested(0);
        assertEquals(0, gate.currentDisplay());
        assertTrue(gate.shouldRequestFocusOnTouch(42));

        gate.recordFocusRequested(42);
        gate.invalidate();
        assertEquals(-1, gate.currentDisplay());
        assertTrue(gate.shouldRequestFocusOnTouch(42));
    }

    @Test public void expectedHostLossKeepsOnlyTheRequestedDisplayOnce() {
        InputFocusGate gate = new InputFocusGate();
        gate.requestFromHost(42, 100);
        gate.hostFocusChanged(false, 120);
        assertFalse(gate.shouldRequestFocusOnTouch(42));
        assertTrue(gate.shouldRequestFocusOnTouch(43));
        gate.hostFocusChanged(false, 130);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
    }

    @Test public void hostRegainUnexpectedLossOrStaleRequestRequiresRefocus() {
        InputFocusGate gate = new InputFocusGate();
        gate.requestFromHost(42, 100);
        gate.hostFocusChanged(true, 120);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
        gate.recordFocusRequested(42);
        gate.hostFocusChanged(false, 140);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
        gate.requestFromHost(42, 200);
        gate.hostFocusChanged(false, 701);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
        gate.requestFromHost(42, 800);
        gate.hostFocusChanged(false, 799);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
    }

    @Test public void replacementOrPauseRevokesExpectedHandoff() {
        InputFocusGate gate = new InputFocusGate();
        gate.requestFromHost(42, 100);
        gate.recordFocusRequested(43);
        gate.hostFocusChanged(false, 120);
        assertTrue(gate.shouldRequestFocusOnTouch(43));
        gate.requestFromHost(42, 130);
        gate.invalidate();
        gate.hostFocusChanged(false, 140);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
        gate.requestFromHost(42, 150);
        gate.recordFocusRequested(0);
        gate.hostFocusChanged(false, 160);
        assertTrue(gate.shouldRequestFocusOnTouch(42));
    }
}
