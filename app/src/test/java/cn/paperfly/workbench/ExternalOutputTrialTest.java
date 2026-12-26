package cn.paperfly.workbench;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.model.OutputChoice;
import java.util.Arrays;
import org.junit.Test;

import static cn.paperfly.workbench.ExternalOutputTrial.State.*;
import static org.junit.Assert.*;

public class ExternalOutputTrialTest {
    private final DisplayModeInfo uhd = new DisplayModeInfo(21,3840,2160,60f);
    private final DisplayModeInfo qhd = new DisplayModeInfo(22,2560,1440,120f);
    private final DisplayModeInfo hd = new DisplayModeInfo(23,1280,720,60f);

    private DisplayInfo info(DisplayModeInfo m) {
        return new DisplayInfo(5,"Test",m.width,m.height,m.width,m.height,240,m.refreshRate,
                m.modeId,0,Arrays.asList(uhd,qhd,hd));
    }

    private ExternalOutputTrial request(boolean confirmed) {
        return new ExternalOutputTrial(info(uhd),info(uhd),OutputChoice.HIGH_REFRESH,confirmed,0);
    }

    @Test public void waitForActualSignalThenRequireExplicitConfirmation() {
        ExternalOutputTrial trial = request(false);
        assertEquals(qhd,trial.target);
        assertEquals(APPLYING,trial.observe(info(uhd),450,true));
        assertEquals(CONFIRMING,trial.observe(info(qhd),1700,false));
        assertEquals(CONFIRMING,trial.observe(info(qhd),4000,false));
        assertEquals(12700,trial.remaining(4000));
        assertEquals(KEEP,trial.observe(info(qhd),4050,true));
        assertEquals(KEEP,trial.observe(info(uhd),24000,false));
    }

    @Test public void timeoutDuringApplyOrCountdownCannotKeepALateResponse() {
        ExternalOutputTrial ignored = request(false);
        assertEquals(RESTORE,ignored.observe(info(uhd),6000,false));
        assertEquals(RESTORE,ignored.observe(info(qhd),6100,true));
        ExternalOutputTrial countdown = request(false);
        assertEquals(CONFIRMING,countdown.observe(info(qhd),1000,false));
        assertEquals(RESTORE,countdown.observe(info(qhd),16000,true));
        assertEquals(uhd,countdown.restoreMode(info(qhd)));
    }

    @Test public void reportOfDifferentHzOrDisconnectInvalidatesConfirmation() {
        ExternalOutputTrial trial = request(false);
        assertEquals(CONFIRMING,trial.observe(info(qhd),200,false));
        DisplayModeInfo downclocked = new DisplayModeInfo(qhd.modeId,2560,1440,60f);
        assertEquals(RESTORE,trial.observe(info(downclocked),750,true));
        assertEquals(RESTORE,request(false).observe(null,100,false));
        DisplayInfo other = new DisplayInfo(6,"Other",2560,1440,200,120f);
        assertEquals(RESTORE,request(false).observe(other,500,true));
        assertNull(trial.restoreMode(other));
    }

    @Test public void savedTimingStillNeedsDeviceAcknowledgement() {
        ExternalOutputTrial saved = request(true);
        assertEquals(APPLYING,saved.observe(info(uhd),100,false));
        assertEquals(KEEP,saved.observe(info(qhd),900,false));
        assertEquals(RESTORE,request(true).observe(info(uhd),6100,false));
    }

    @Test public void autoUsesOriginalResolutionAndLiveModeIdsAfterManualDownshift() {
        DisplayModeInfo replacement = new DisplayModeInfo(54,3840,2160,59.94f);
        DisplayInfo now = new DisplayInfo(5,"Test",1280,720,1280,720,160,60f,
                hd.modeId,0,Arrays.asList(hd,replacement));
        ExternalOutputTrial trial = new ExternalOutputTrial(info(uhd),now,OutputChoice.AUTO,false,0);
        assertEquals(replacement,trial.target);
        assertEquals(CONFIRMING,trial.observe(info(uhd),700,false));
        assertEquals(hd,trial.restoreMode(info(uhd)));
        ExternalOutputTrial manual = new ExternalOutputTrial(info(uhd),now,
                OutputChoice.manual(2560,1440,120f),false,0);
        assertFalse(manual.available());
    }

    @Test public void unchangedSignalAndSystemRelease() {
        ExternalOutputTrial same = new ExternalOutputTrial(info(uhd),info(qhd),
                OutputChoice.manual(2560,1440,119.88f),false,0);
        assertEquals(KEEP,same.observe(info(qhd),0,false));
        ExternalOutputTrial system = new ExternalOutputTrial(info(uhd),info(qhd),OutputChoice.SYSTEM,false,0);
        assertTrue(system.available());
        assertNull(system.target);
        assertEquals(CONFIRMING,system.observe(info(uhd),750,false));
        assertEquals(qhd,system.restoreMode(info(uhd)));
    }

    @Test public void reportedLabelUsesSignalNotCompensatedWorkspace() {
        assertEquals("2560×1440 · 120 Hz",info(qhd).withWindowSize(1680,1050).signalLabel());
    }
}
