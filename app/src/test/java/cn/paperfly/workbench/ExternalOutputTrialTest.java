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
        assertEquals(APPLYING,trial.observe(info(uhd),700,false));
        assertEquals(CONFIRMING,trial.observe(nowAt(replacement, hd),800,false));
        assertEquals(hd,trial.restoreMode(info(uhd)));
        ExternalOutputTrial manual = new ExternalOutputTrial(info(uhd),now,
                OutputChoice.manual(2560,1440,120f),false,0);
        assertFalse(manual.available());
    }

    @Test public void unchangedSignalAndSystemRelease() {
        ExternalOutputTrial same = new ExternalOutputTrial(info(uhd),info(qhd),
                OutputChoice.manual(2560,1440,120.00001f),false,0);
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

    private DisplayInfo nowAt(DisplayModeInfo active, DisplayModeInfo alternate) {
        return new DisplayInfo(5, "Test", active.width, active.height, active.width, active.height,
                240, active.refreshRate, active.modeId, Arrays.asList(active, alternate));
    }

    @Test public void fractionalManualTimingRequiresTheExactSignalAndCannotReuseAReassignedId() {
        DisplayModeInfo fractional = new DisplayModeInfo(24, 2560, 1440, 119.88f);
        DisplayInfo actual = nowAt(qhd, fractional);
        OutputChoice manual = OutputChoice.manual(2560, 1440, 119.88f);
        ExternalOutputTrial trial = new ExternalOutputTrial(actual, actual, manual, false, 0);
        assertEquals(fractional, trial.target);
        assertEquals(APPLYING, trial.observe(actual, 500, true));
        ExternalOutputTrial reassigned = new ExternalOutputTrial(actual, actual, manual, false, 0);
        assertFalse(reassigned.refreshModes(nowAt(qhd, new DisplayModeInfo(24, 2560, 1440, 120f))));
        assertFalse(new ExternalOutputTrial(actual, info(qhd), manual, false, 0).available());
        assertEquals(CONFIRMING, trial.observe(nowAt(fractional, qhd), 1100, false));
        assertEquals(RESTORE, trial.observe(actual, 1150, true));
        assertEquals(qhd, trial.restoreMode(actual));
        assertNull(trial.restoreMode(nowAt(fractional, hd)));
    }

    @Test public void ecoSharesTheTrialAndRollbackPathEvenWhenItChangesOnlyTheCanvasLimit() {
        DisplayModeInfo fhd = new DisplayModeInfo(26, 1920, 1080, 60f);
        DisplayInfo before = nowAt(uhd, fhd), after = nowAt(fhd, uhd);
        ExternalOutputTrial eco = new ExternalOutputTrial(before, before, OutputChoice.ECO, false, 0);
        assertEquals(fhd, eco.target);
        assertEquals(1920, eco.request.canvasLimit(false));
        assertEquals(CONFIRMING, eco.observe(after, 200, false));
        assertEquals(RESTORE, eco.observe(after, 15200, false));
        assertEquals(uhd, eco.restoreMode(after));
        ExternalOutputTrial same = new ExternalOutputTrial(before, after, OutputChoice.ECO, false, 0);
        assertEquals(KEEP, same.observe(after, 100, false));
        assertEquals(uhd, new ExternalOutputTrial(before, after, OutputChoice.AUTO, false, 0).target);
    }

    @Test public void firstAutomaticUpgradeStillRequiresConfirmationAndCannotSelectAnUnlistedTiming() {
        DisplayModeInfo fhd = new DisplayModeInfo(26, 1920, 1080, 60f);
        DisplayInfo before = nowAt(fhd, uhd);
        ExternalOutputTrial auto = new ExternalOutputTrial(before, before, OutputChoice.AUTO, false, 0);
        assertEquals(uhd, auto.target);
        assertEquals(APPLYING, auto.observe(before, 300, false));
        assertEquals(CONFIRMING, auto.observe(nowAt(uhd, fhd), 900, false));
        assertEquals(fhd, auto.restoreMode(nowAt(uhd, fhd)));
        assertFalse(new ExternalOutputTrial(before, before, OutputChoice.HIGH_REFRESH, false, 0).available());
    }

    @Test public void tableChangesDuringConfirmationCannotReplaceThePendingSignal() {
        DisplayInfo start = nowAt(hd, qhd);
        ExternalOutputTrial auto = new ExternalOutputTrial(start, start, OutputChoice.AUTO, false, 0);
        assertEquals(CONFIRMING, auto.observe(nowAt(qhd, hd), 200, false));
        assertFalse(auto.refreshModes(info(qhd))); // The new table recommends UHD instead.
        assertEquals(hd, auto.restoreMode(info(qhd)));
        ExternalOutputTrial manual = new ExternalOutputTrial(start, start,
                OutputChoice.manual(2560, 1440, 120f), false, 0);
        assertTrue(manual.refreshModes(info(qhd)));
        assertTrue(manual.request.modes().contains(uhd));
        assertEquals(qhd, manual.request.target());
        ExternalOutputTrial system = new ExternalOutputTrial(start, start, OutputChoice.SYSTEM, false, 0);
        assertTrue(system.refreshModes(info(qhd)));
        assertNull(system.request.target());
        assertFalse(system.refreshModes(null));
    }

    @Test public void retryOnlyAnUnacknowledgedWindowRequestOnTheSameUnchangedDisplay() {
        ExternalOutputTrial trial = request(false);
        assertTrue(trial.canRetry(info(uhd), 1200));
        assertFalse(trial.canRetry(info(qhd), 1200));
        assertFalse(trial.canRetry(info(hd), 1200));
        assertFalse(trial.canRetry(null, 1200));
        assertFalse(trial.canRetry(info(uhd), ExternalOutputTrial.APPLY_MS));
        assertEquals(CONFIRMING, trial.observe(info(qhd), 1234, false));
        assertFalse(trial.canRetry(info(uhd), 1300));
        assertFalse(new ExternalOutputTrial(info(uhd), info(qhd), OutputChoice.SYSTEM, false, 0)
                .canRetry(info(qhd), 1200));
    }

    @Test public void logicalBoundsWithoutAnActiveModeAreNotSignalEvidence() {
        ExternalOutputTrial trial = request(false);
        DisplayInfo unknown = new DisplayInfo(5, "Test", qhd.width, qhd.height, 240, qhd.refreshRate);
        assertEquals(APPLYING, trial.observe(unknown, 850, true));
        assertFalse(trial.canRetry(unknown, 1200));
        DisplayModeInfo reassigned = new DisplayModeInfo(uhd.modeId, 1920, 1080, 60f);
        assertFalse(trial.canRetry(info(reassigned), 1300));
        assertEquals(RESTORE, trial.observe(unknown, ExternalOutputTrial.APPLY_MS, true));
    }
}
