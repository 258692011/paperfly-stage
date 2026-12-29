package cn.paperfly.workbench.activation;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AdbPrerequisitesTest {
    @Test public void pairingRequiresTheMainSpaceEvenWhenWirelessDebuggingExists(){
        assertTrue(AdbPrerequisites.wirelessSupported(true,true));
        assertFalse(AdbPrerequisites.wirelessSupported(false,true));
        assertFalse(AdbPrerequisites.wirelessSupported(true,false));
        assertFalse(AdbPrerequisites.wirelessSupported(false,false));
    }
    @Test public void pairingAloneOverridesAnEarlierWirelessOffFailure(){
        assertTrue(AdbPrerequisites.showWirelessOff(true,false,0,0));
        assertFalse(AdbPrerequisites.showWirelessOff(true,false,37001,0));
        assertFalse(AdbPrerequisites.showWirelessOff(true,false,0,37002));
        assertFalse(AdbPrerequisites.showWirelessOff(true,true,0,0));
        assertFalse(AdbPrerequisites.showWirelessOff(false,false,0,0));
    }

    @Test public void noPairingRecordUsesTheActualFirstUseActions(){
        String hint=AdbPrerequisites.connectionHint("Google",1,0,1,false);
        assertTrue(hint.contains("开始首次配对"));
        assertTrue(hint.contains("已配对过？直接连接"));
        assertFalse(hint.contains("连接并继续"));
        assertFalse(AdbPrerequisites.connectionHint("Google",1,-1,1,false).contains("配对信息已保留"));
    }
    @Test public void earlySettingsHintRequiresAnExplicitOffStateWithoutConnectionEvidence(){
        assertTrue(AdbPrerequisites.waitingForWireless(0,false,0,false));
        assertFalse(AdbPrerequisites.waitingForWireless(-1,false,0,false));
        assertFalse(AdbPrerequisites.waitingForWireless(1,false,0,false));
        assertFalse(AdbPrerequisites.waitingForWireless(0,true,0,false));
        assertFalse(AdbPrerequisites.waitingForWireless(0,false,1,false));
        assertFalse(AdbPrerequisites.waitingForWireless(0,false,0,true));
    }
    @Test public void honorDisabledAdbNeedsChargingSettingGuidance(){
        assertTrue(AdbPrerequisites.connectionHint("HONOR",0,1,-1,true).contains("仅充电"));
        assertTrue(AdbPrerequisites.connectionHint("HONOR",1,1,0,true).contains("仅充电"));
    }
    @Test public void missingVendorKeyDoesNotClaimItIsDisabled(){
        assertFalse(AdbPrerequisites.connectionHint("HONOR",1,1,-1,true).contains("仅充电"));
    }
    @Test public void otherDevicesDoNotRequireUsbDebuggingForWirelessConnection(){
        assertFalse(AdbPrerequisites.connectionHint("Google",0,1,0,true).contains("仅充电"));
        assertFalse(AdbPrerequisites.needsChargingGuide("vivo"));
    }
    @Test public void wirelessOffIsReportedBeforeDiscoveryFailure(){
        assertTrue(AdbPrerequisites.connectionHint("HONOR",1,0,1,true).contains("无线调试已关闭"));
    }
    @Test public void xiaomiNeedsSecuritySettingsGuidance(){
        assertTrue(AdbPrerequisites.needsXiaomiSecurityGuide("Xiaomi"));
        assertTrue(AdbPrerequisites.needsXiaomiSecurityGuide("Redmi"));
        assertTrue(AdbPrerequisites.needsXiaomiSecurityGuide("POCO"));
        assertFalse(AdbPrerequisites.needsXiaomiSecurityGuide("HONOR"));
        assertFalse(AdbPrerequisites.needsXiaomiSecurityGuide("samsung"));
        assertTrue(AdbPrerequisites.connectionHint("Xiaomi",1,1,-1,true).contains("USB 调试（安全设置）"));
    }
    @Test public void xiaomiUsersSeeSecureInputGuidanceBeforeActivation(){
        assertTrue(AdbPrerequisites.needsSecureInputGuide("Xiaomi"));
        assertTrue(AdbPrerequisites.needsSecureInputGuide("xiaomi"));
        assertTrue(AdbPrerequisites.needsSecureInputGuide("Redmi"));
        assertFalse(AdbPrerequisites.needsSecureInputGuide("HONOR"));
        assertFalse(AdbPrerequisites.needsSecureInputGuide("Google"));
    }
    @Test public void launchFailureHintDistinguishesRootAdbNonPrimaryUserAndMissingBinary(){
        String rootHint=AdbPrerequisites.launchFailureHint(41,"Use a standard ADB shell for this activation (uid=0)",true);
        assertNotNull(rootHint);
        assertTrue(rootHint.contains("UID 0"));
        assertTrue(rootHint.contains("Root 调试"));

        String nonShellHint=AdbPrerequisites.launchFailureHint(41,"Use a standard ADB shell for this activation (uid=1000)",true);
        assertNotNull(nonShellHint);
        assertFalse(nonShellHint.contains("UID 0"));
        assertTrue(nonShellHint.contains("UID 2000"));

        String secondaryUserHint=AdbPrerequisites.launchFailureHint(42,"OpenWorkbench is not installed",false);
        assertNotNull(secondaryUserHint);
        assertTrue(secondaryUserHint.contains("手机分身"));

        String missingApkHint=AdbPrerequisites.launchFailureHint(42,"OpenWorkbench is not installed",true);
        assertNotNull(missingApkHint);
        assertTrue(missingApkHint.contains("未找到纸飞工作台2.0安装包"));

        String missingBinaryHint=AdbPrerequisites.launchFailureHint(43,"app_process is unavailable",true);
        assertNotNull(missingBinaryHint);
        assertTrue(missingBinaryHint.contains("app_process"));

        assertNull(AdbPrerequisites.launchFailureHint(1,"unexpected error",true));
    }
}
