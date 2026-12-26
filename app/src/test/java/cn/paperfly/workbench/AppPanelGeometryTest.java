package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppPickerPreferences;
import org.junit.Test;
import static org.junit.Assert.*;

public class AppPanelGeometryTest {
    @Test public void monitorSortMenuAlignsWithButtonInLogicalStageCoordinates() {
        assertEquals(1095, AppPanelGeometry.dropdownStart(1260, 1340, 245, 1600, 11, false));
        assertEquals(1095, AppPanelGeometry.dropdownStart(260, 340, 245, 1600, 11, true));
        assertEquals(11, AppPanelGeometry.dropdownStart(32, 112, 245, 1600, 11, false));
        assertEquals(1344, AppPanelGeometry.dropdownStart(1520, 1600, 245, 1600, 11, false));
    }

    @Test public void monitorSortMenuFitsBelowAboveOrWithinAShortStage() {
        assertEquals(226, AppPanelGeometry.dropdownTop(180, 220, 152, 1000, 6, 8));
        assertEquals(752, AppPanelGeometry.dropdownTop(910, 950, 152, 1000, 6, 8));
        assertEquals(8, AppPanelGeometry.dropdownTop(80, 120, 224, 240, 6, 8));
    }

    @Test public void landscapePickerIsCappedInsteadOfFillingTheScreen() {
        assertEquals(2205, AppPanelGeometry.width(3200, 2052, 2205));
        assertEquals(1539, AppPanelGeometry.height(2052, 2052, 0));
    }

    @Test public void portraitPickerUsesMostButNotAllOfTheWidth() {
        assertEquals(1922, AppPanelGeometry.width(2136, 3114, 2205));
        assertEquals(2336, AppPanelGeometry.height(3114, 3114, 0));
    }

    @Test public void keyboardAndMarginsReducePickerHeight() {
        assertEquals(900, AppPanelGeometry.height(2052, 950, 50));
        assertEquals(1, AppPanelGeometry.height(2052, 20, 50));
    }

    @Test public void phonePortraitUsesSlightlyWiderAndTallerSheetWithFourColumns() {
        // REDMI K80 Ultra portrait: 1280x2772 @ 520 dpi (density 3.25 -> ~394dp wide)
        float density = 3.25f;
        assertTrue(AppPanelGeometry.isPhonePortrait(1280, 2600, density));
        int panelWidth = AppPanelGeometry.width(1280, 2600, Math.round(840 * density), density);
        assertEquals(1178, panelWidth);
        assertTrue(AppPanelGeometry.isCompactWidth(panelWidth, density));
        int panelHeight = AppPanelGeometry.height(2600, 2600, Math.round(16 * density), true);
        assertEquals(2028, panelHeight);
        // Inner width: 1178 - 28dp*3.25 = 1087px (~334dp) -> 4 columns
        assertEquals(4, AppPanelGeometry.columns(1087, density, true));
        // Smaller 360dp phone: panelWidth ~331dp, inner ~303dp -> still 4 columns
        assertEquals(4, AppPanelGeometry.columns(Math.round(303 * 3f), 3f, true));
    }

    @Test public void landscapePhoneFitsThreeRowsAndRespectsKeyboard() {
        // 800 x 360 dp with 24 dp bars above and below.
        assertTrue(AppPanelGeometry.isPhoneLandscape(2400, 1080, 3f));
        int width = AppPanelGeometry.width(2400, 936, 2520, 3f);
        assertTrue(AppPanelGeometry.fitsInlineSearch(width, 3f, 1f));
        int height = AppPanelGeometry.landscapePhoneHeight(936, 48);
        assertEquals(888, height);
        int gridDp = height / 3 - 12 - 40 - 8 - 8; // padding, heading, gap and grid padding
        assertTrue(gridDp >= 3 * 70 + 2 * 4);
        assertEquals(372, AppPanelGeometry.landscapePhoneHeight(420, 48));
        assertEquals(1, AppPanelGeometry.landscapePhoneHeight(12, 48));
    }

    @Test public void landscapeUsesHostHeightAndWrapsControlsWhenSpaceIsLimited() {
        assertFalse(AppPanelGeometry.isPhoneLandscape(1080, 2400, 3f));
        assertFalse(AppPanelGeometry.isPhoneLandscape(2400, 1500, 3f));
        assertFalse(AppPanelGeometry.isPhoneLandscape(1080, 1080, 3f));
        assertFalse(AppPanelGeometry.isPhoneLandscape(2400, 1080, 0f));
        assertFalse(AppPanelGeometry.fitsInlineSearch(1320, 0f, 1f));
        assertFalse(AppPanelGeometry.fitsInlineSearch(1320, 3f, 1f));
        assertFalse(AppPanelGeometry.fitsInlineSearch(1560, 3f, 1.5f));
    }

    @Test public void tabletLayoutRetainsOriginalFractionsAndHigherColumnCaps() {
        // Tablet portrait: 2136x3114 @ 400 dpi (density 2.5 -> ~854dp wide)
        float density = 2.5f;
        assertFalse(AppPanelGeometry.isPhonePortrait(2136, 3114, density));
        assertEquals(1922, AppPanelGeometry.width(2136, 3114, 2205, density));
        assertEquals(2336, AppPanelGeometry.height(3114, 3114, 0, false));
        assertEquals(6, AppPanelGeometry.columns(Math.round(736 * density), density, true));
        assertEquals(8, AppPanelGeometry.columns(Math.round(808 * density), density, false));
    }

    @Test public void compactDensityIncreasesColumnCountAndHeaderEditAdaptsToWidth() {
        assertEquals(5, AppPanelGeometry.columns(Math.round(334 * 3.25f), 3.25f, true,
                AppPickerPreferences.GridDensity.COMPACT));
        assertEquals(5, AppPanelGeometry.columns(Math.round(303 * 3f), 3f, true,
                AppPickerPreferences.GridDensity.COMPACT));
        assertEquals(7, AppPanelGeometry.columns(Math.round(736 * 2.5f), 2.5f, true,
                AppPickerPreferences.GridDensity.COMPACT));
        assertEquals(10, AppPanelGeometry.columns(Math.round(808 * 2.5f), 2.5f, false,
                AppPickerPreferences.GridDensity.COMPACT));
        assertTrue(AppPanelGeometry.fitsHeaderEditLabel(Math.round(370 * 3f), 3f, 1f));
        assertFalse(AppPanelGeometry.fitsHeaderEditLabel(Math.round(330 * 3f), 3f, 1f));
        assertFalse(AppPanelGeometry.fitsHeaderEditLabel(Math.round(380 * 3f), 3f, 1.3f));
    }
}
