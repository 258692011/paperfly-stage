package cn.paperfly.workbench.activation;

import static org.junit.Assert.*;
import org.junit.Test;

public final class ActivationPresentationTest {
    @Test public void connectedPrimaryActionOpensWorkbenchDirectly(){
        assertEquals(ActivationPresentation.PrimaryAction.ENTER_WORKBENCH,
                ActivationPresentation.primaryAction(true));
    }

    @Test public void disconnectedPrimaryActionStartsConnection(){
        assertEquals(ActivationPresentation.PrimaryAction.CONNECT,
                ActivationPresentation.primaryAction(false));
    }

    @Test public void firstPairingOnlyWhenNeverPairedAndNotConnected(){
        assertTrue(ActivationPresentation.firstPairing(false,false));
        assertFalse(ActivationPresentation.firstPairing(true,false));
        assertFalse(ActivationPresentation.firstPairing(false,true));
        assertFalse(ActivationPresentation.firstPairing(true,true));
    }

    @Test public void discoveringConnectionPortAloneDoesNotImplyPairing(){
        String hint=ActivationPresentation.discoveredHint(false,false);
        assertTrue(hint.contains("开始首次配对"));
        assertTrue(hint.contains("已配对过可直接连接"));
        assertEquals("已发现连接端口，可以直接连接。",ActivationPresentation.discoveredHint(false,true));
    }

    @Test public void discoveringPairingPortStillPromptsForCode(){
        for(boolean paired:new boolean[]{false,true})
            assertEquals("已发现配对端口，请在通知中输入配对码。",ActivationPresentation.discoveredHint(true,paired));
    }
}
