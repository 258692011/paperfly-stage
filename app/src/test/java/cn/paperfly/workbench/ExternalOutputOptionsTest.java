package cn.paperfly.workbench;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalOutput;
import cn.paperfly.workbench.external.ExternalOutput.Preset;
import cn.paperfly.workbench.model.OutputChoice;
import cn.paperfly.workbench.ExternalOutputOptions.SystemAction;
import static cn.paperfly.workbench.ExternalOutputOptions.systemAction;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalOutputOptionsTest {
    private final DisplayModeInfo uhd = new DisplayModeInfo(3, 3840, 2160, 60f);
    private final DisplayModeInfo fast = new DisplayModeInfo(4, 3840, 2160, 120f);
    private final DisplayModeInfo qhd = new DisplayModeInfo(5, 2560, 1440, 60f);
    private final DisplayModeInfo fhd = new DisplayModeInfo(6, 1920, 1080, 60f);
    private final ExternalOutputOptions evidence = new ExternalOutputOptions();

    private DisplayInfo monitor(DisplayModeInfo current, DisplayModeInfo... list) {
        return new DisplayInfo(7, "Monitor", current.width, current.height, current.width, current.height,
                240, current.refreshRate, current.modeId, 0, Arrays.asList(list));
    }

    @Test public void firstConnectionDoesNotOfferCurrentDuplicatesOrOnlyOneResolution() {
        DisplayModeInfo duplicate = new DisplayModeInfo(7, 2560, 1440, 60.000004f);
        DisplayModeInfo slow = new DisplayModeInfo(8, 3840, 2160, 30f);
        DisplayInfo initial = monitor(fhd, fhd, uhd, fast, qhd, duplicate, slow);
        evidence.observe(initial);
        ExternalOutput output = new ExternalOutput(initial);
        assertTrue(output.select(Preset.SYSTEM, null));
        ExternalOutputOptions.Choices list = evidence.choices(initial, output);
        assertTrue(list.hasAlternatives());
        assertEquals(2, list.common.size());
        assertEquals(fast, list.common.get(0));
        assertTrue(ExternalOutput.sameSignal(qhd, list.common.get(1)));
        assertEquals(Arrays.asList(uhd, slow), list.more);
        assertTrue(list.verified.isEmpty());
        assertEquals(fast, output.suggestion(Preset.AUTO));
        assertEquals(fhd, output.suggestion(Preset.ECO));
        assertEquals(Preset.SYSTEM, output.preset());
        assertNull(output.target());
    }

    @Test public void failedModeIsSeparatedUntilObservedAgainOrRenegotiated() {
        DisplayInfo initial = monitor(fhd, fhd, uhd, qhd);
        DisplayInfo changed = monitor(uhd, fhd, uhd, qhd);
        ExternalOutput output = new ExternalOutput(initial);
        evidence.observe(initial);
        evidence.observe(changed);
        assertEquals(Collections.singletonList(fhd), evidence.choices(changed, output).verified);
        evidence.rejected(uhd);
        evidence.rejected(uhd);
        ExternalOutputOptions.Choices declined = evidence.choices(initial, output);
        assertEquals(Collections.singletonList(uhd), declined.failed);
        assertTrue(declined.verified.isEmpty());
        assertEquals(Collections.singletonList(qhd), declined.common);
        evidence.observe(changed);
        assertTrue(evidence.choices(initial, output).failed.isEmpty());
        assertEquals(Collections.singletonList(uhd), evidence.choices(initial, output).verified);
        evidence.rejected(qhd);
        evidence.renegotiated();
        assertTrue(evidence.choices(initial, output).verified.isEmpty());
        assertTrue(evidence.choices(initial, output).failed.isEmpty());
    }

    @Test public void correctedLogicalCopyAndSingleModeCannotBecomeExtraChoices() {
        DisplayModeInfo source = new DisplayModeInfo(11, 3240, 2160, 60.000004f);
        DisplayInfo wide = new DisplayInfo(7, "Monitor", 3840, 2160, source.width, source.height,
                384, source.refreshRate, source.modeId, Arrays.asList(source, uhd, fast));
        ExternalOutputOptions.Choices choices = evidence.choices(wide, new ExternalOutput(wide));
        assertEquals(Collections.singletonList(fast), choices.common);
        assertTrue(choices.more.isEmpty());
        DisplayInfo single = monitor(fhd, fhd);
        choices = evidence.choices(single, new ExternalOutput(single));
        assertFalse(choices.hasAlternatives());
        assertTrue(choices.common.isEmpty());
        assertTrue(choices.more.isEmpty());
    }

    @Test public void failedRestoreCanClearTheStoredChoiceWithoutSwitchingTheSignal() {
        DisplayInfo initial = monitor(fhd, fhd, qhd);
        ExternalOutput active = new ExternalOutput(initial);
        active.select(OutputChoice.SYSTEM);
        assertEquals(SystemAction.NONE, systemAction(active.preset(), null, false));
        OutputChoice saved = OutputChoice.manual(qhd.width, qhd.height, qhd.refreshRate);
        assertTrue(ExternalOutputOptions.hasSavedMode(saved));
        ExternalOutputTrial trial = new ExternalOutputTrial(initial, initial, saved, true, 0);
        assertEquals(ExternalOutputTrial.State.RESTORE,
                trial.observe(initial, ExternalOutputTrial.APPLY_MS, false));
        assertEquals(SystemAction.FOLLOW_ON_RECONNECT, systemAction(active.preset(), saved, false));
        assertEquals(SystemAction.RESTORE, systemAction(active.preset(), saved, true));
        assertFalse(ExternalOutputOptions.hasSavedMode(OutputChoice.SYSTEM));
        assertEquals(SystemAction.NONE, systemAction(active.preset(), OutputChoice.SYSTEM, false));
        active.select(saved);
        assertEquals(SystemAction.RESTORE, systemAction(active.preset(), saved, false));
    }
}
