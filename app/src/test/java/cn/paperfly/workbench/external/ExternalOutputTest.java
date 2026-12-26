package cn.paperfly.workbench.external;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.external.ExternalOutput.Preset;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalOutputTest {
    private static final DisplayModeInfo FHD = new DisplayModeInfo(1, 1920, 1080, 60f);
    private static final DisplayModeInfo QHD120 = new DisplayModeInfo(2, 2560, 1440, 120f);
    private static final DisplayModeInfo UHD60 = new DisplayModeInfo(3, 3840, 2160, 60f);
    private static final DisplayModeInfo UHD120 = new DisplayModeInfo(4, 3840, 2160, 120f);

    private static DisplayInfo screen(DisplayModeInfo active, DisplayModeInfo... modes) {
        return new DisplayInfo(3, "DP", active.width, active.height, active.width, active.height,
                280, active.refreshRate, active.modeId, Arrays.asList(modes));
    }

    @Test public void autoSelectsUhd120OnlyWhenOfferedAndReportsTheActualSignal() {
        DisplayInfo initial = screen(UHD60, QHD120, UHD60, UHD120, FHD);
        ExternalOutput output = new ExternalOutput(initial);
        assertEquals(Preset.AUTO, output.preset());
        assertEquals(UHD120, output.target());
        assertFalse(output.matches(initial));
        assertEquals("3840×2160 · 60 Hz", initial.summary());
        assertTrue(output.matches(screen(UHD120, UHD120)));
        assertTrue(output.select(Preset.FAST, null));
        assertEquals(UHD120, output.target());
        assertEquals(2560, output.canvasLimit(true));
        assertEquals(3840, output.canvasLimit(false));
    }

    @Test public void presetsAndManualSelectionNeverMixDifferentTimings() {
        ExternalOutput output = new ExternalOutput(screen(FHD, QHD120, FHD, UHD60));
        assertEquals(UHD60, output.target());
        assertTrue(output.select(Preset.FAST, null));
        assertEquals(QHD120, output.target());
        assertFalse(output.select(Preset.MANUAL, UHD120));
        assertEquals(QHD120, output.target());
        assertTrue(output.select(Preset.ECO, null));
        assertEquals(FHD, output.target());
        assertEquals(1920, output.canvasLimit(false));
        assertTrue(output.select(Preset.MANUAL, UHD60));
        assertEquals(UHD60, output.target());
        assertEquals(3840, output.canvasLimit(false));
        assertTrue(output.select(Preset.SYSTEM, null));
        assertEquals(0, output.modeId());
        assertNull(output.target());
        output.updateModes(screen(FHD, FHD));
        assertEquals(Preset.SYSTEM, output.preset());
    }

    @Test public void correctedUhd60SiblingDoesNotHideRealUhd120InEitherOrientation() {
        DisplayModeInfo source = new DisplayModeInfo(7, 3240, 2160, 60.000004f);
        for (boolean rotated : new boolean[] {false, true}) {
            DisplayInfo initial = new DisplayInfo(3, "DP", rotated ? 2160 : 3840, rotated ? 3840 : 2160,
                    source.width, source.height, 384, source.refreshRate, source.modeId,
                    Arrays.asList(source, UHD60, QHD120, UHD120));
            ExternalOutput output = new ExternalOutput(initial);
            assertFalse(output.modes().contains(UHD60));
            assertEquals(UHD120, output.target());
            assertTrue(output.select(Preset.FAST, null));
            assertEquals(UHD120, output.target());
            assertTrue(output.select(Preset.MANUAL, UHD120));
            output.updateModes(screen(UHD120, source, UHD60, UHD120));
            assertTrue(output.matches(screen(UHD120, UHD120)));
            assertFalse(output.select(Preset.MANUAL, UHD60));
        }
    }

    @Test public void manualTracksSignalAcrossIdChangesAndFallsBackWhenRemoved() {
        ExternalOutput output = new ExternalOutput(screen(UHD60, UHD60, QHD120, FHD));
        assertTrue(output.select(Preset.MANUAL, QHD120));
        DisplayModeInfo moved = new DisplayModeInfo(19, 2560, 1440, 120.00001f);
        output.updateModes(screen(UHD60, UHD60, moved));
        assertEquals(Preset.MANUAL, output.preset());
        assertEquals(19, output.modeId());
        output.updateModes(screen(FHD, FHD, UHD60));
        assertEquals(Preset.AUTO, output.preset());
        assertEquals(UHD60, output.target());
        assertFalse(output.highRefreshAvailable());
        assertFalse(output.select(Preset.FAST, null));
        assertEquals(UHD60, output.target());
    }

    @Test public void ecoUsesTheLowestAvailableRateWhenAllChoicesAreHighRefresh() {
        DisplayModeInfo fhd120 = new DisplayModeInfo(11, 1920, 1080, 120f);
        DisplayModeInfo qhd144 = new DisplayModeInfo(12, 2560, 1440, 144f);
        ExternalOutput output = new ExternalOutput(screen(UHD120, qhd144, UHD120, fhd120));
        assertTrue(output.select(Preset.ECO, null));
        assertEquals(fhd120, output.target());
        assertEquals(1920, output.canvasLimit(false));
    }

    @Test public void distinctFractionalRatesRemainSelectableAndDuplicatePrefersActiveId() {
        DisplayModeInfo fractional = new DisplayModeInfo(5, 3840, 2160, 59.94f);
        DisplayModeInfo active = new DisplayModeInfo(6, 3840, 2160, 60.000004f);
        ExternalOutput output = new ExternalOutput(screen(active, fractional, UHD60, active, null,
                new DisplayModeInfo(0, 1920, 1080, 144f), new DisplayModeInfo(7, 1, 1, 120f),
                new DisplayModeInfo(8, 3840, 2160, Float.NaN)));
        assertEquals(Arrays.asList(active, fractional), output.modes());
        assertEquals("3840×2160 · 59.94 Hz", fractional.label());
        assertTrue(output.select(Preset.MANUAL, fractional));
        assertFalse(output.matches(screen(active, fractional, active)));
        output.updateModes(screen(FHD));
        assertEquals(0, output.modeId());
        assertTrue(output.modes().isEmpty());
        assertFalse(output.select(Preset.MANUAL, fractional));
    }

    @Test public void autoRetainsTheOriginalPanelAspectAndFastPrefersDetailWithinOneRateClass() {
        DisplayModeInfo wide = new DisplayModeInfo(7, 3440, 1440, 100f);
        DisplayModeInfo ntsc = new DisplayModeInfo(8, 3840, 2160, 119.88f);
        ExternalOutput output = new ExternalOutput(screen(wide, wide, ntsc, QHD120));
        assertEquals(wide, output.target());
        assertTrue(output.select(Preset.FAST, null));
        assertEquals(ntsc, output.target());
        output.updateModes(screen(ntsc, wide, ntsc, QHD120));
        assertTrue(output.select(Preset.AUTO, null));
        assertEquals(wide, output.target());
    }
}
