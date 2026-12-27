package cn.paperfly.workbench.activation;

import static org.junit.Assert.*;
import cn.paperfly.workbench.activation.ActivationPresentation.Method;
import org.junit.Test;

public final class ActivationPresentationTest {
    @Test public void wirelessFirstUnlessUnsupportedOrUsbGuideWasRequested(){
        assertEquals(Method.WIRELESS,ActivationPresentation.initialMethod(null,false,true,null));
        assertEquals(Method.USB,ActivationPresentation.initialMethod(null,false,false,null));
        assertEquals(Method.USB,ActivationPresentation.initialMethod(null,true,true,null));
    }

    @Test public void rotationKeepsAllFourChoicesEvenWhenActivationIsUnavailable(){
        for(Method method:Method.values()){
            assertEquals(method,ActivationPresentation.initialMethod(method.name(),true,false,null));
        }
        assertEquals(Method.USB,ActivationPresentation.initialMethod("invalid",false,false,null));
    }

    @Test public void connectedMethodIsSelectedUnlessExplicitlyOverridden(){
        assertEquals(Method.SHIZUKU,ActivationPresentation.initialMethod(null,false,false,Method.SHIZUKU));
        assertEquals(Method.ROOT,ActivationPresentation.initialMethod(null,false,true,Method.ROOT));
        assertEquals(Method.USB,ActivationPresentation.initialMethod(null,true,true,Method.ROOT));
        assertEquals(Method.WIRELESS,ActivationPresentation.initialMethod("WIRELESS",false,true,Method.SHIZUKU));
    }

    @Test public void onlySupportedUnconnectedWirelessPanelRequestsDiscovery(){
        Method usbGuide=ActivationPresentation.initialMethod(null,true,true,null);
        assertFalse(ActivationPresentation.needsDiscovery(usbGuide,true,false));
        assertFalse(ActivationPresentation.needsDiscovery(Method.SHIZUKU,true,false));
        assertFalse(ActivationPresentation.needsDiscovery(Method.ROOT,true,false));
        assertFalse(ActivationPresentation.needsDiscovery(Method.WIRELESS,false,false));
        assertFalse(ActivationPresentation.needsDiscovery(Method.WIRELESS,true,true));
        assertTrue(ActivationPresentation.needsDiscovery(Method.WIRELESS,true,false));
    }

    @Test public void firstPairingOnlyWhenNeverPairedAndNotConnected(){
        assertTrue(ActivationPresentation.firstPairing(false,false));
        assertFalse(ActivationPresentation.firstPairing(true,false));
        assertFalse(ActivationPresentation.firstPairing(false,true));
        assertFalse(ActivationPresentation.firstPairing(true,true));
    }
}
