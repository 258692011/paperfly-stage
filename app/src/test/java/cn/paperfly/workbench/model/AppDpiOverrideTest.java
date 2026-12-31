package cn.paperfly.workbench.model;

import org.junit.Test;
import static org.junit.Assert.*;

public final class AppDpiOverrideTest {
    @Test public void defaultsAndPresetsStayMutuallyExclusiveWithCustomDpi() {
        assertTrue(AppDpiOverride.DEFAULT.isDefault());
        assertFalse(AppDpiOverride.DEFAULT.hasCustomDpi());
        assertEquals(AppDpiOverride.Preset.AUTO, AppDpiOverride.DEFAULT.preset);
        assertEquals(AppDpiOverride.UNSET_DPI, AppDpiOverride.DEFAULT.customDpi);

        assertSame(AppDpiOverride.DEFAULT, AppDpiOverride.ofPreset(null));
        assertSame(AppDpiOverride.DEFAULT, AppDpiOverride.ofPreset(AppDpiOverride.Preset.AUTO));
        assertSame(AppDpiOverride.DEFAULT, AppDpiOverride.ofCustomDpi(AppDpiOverride.UNSET_DPI));

        AppDpiOverride smaller = AppDpiOverride.ofPreset(AppDpiOverride.Preset.SMALLER);
        assertFalse(smaller.isDefault());
        assertFalse(smaller.hasCustomDpi());
        assertEquals(AppDpiOverride.Preset.SMALLER, smaller.preset);
        assertEquals(AppDpiOverride.UNSET_DPI, smaller.customDpi);

        AppDpiOverride custom = AppDpiOverride.ofCustomDpi(260);
        assertFalse(custom.isDefault());
        assertTrue(custom.hasCustomDpi());
        assertEquals(AppDpiOverride.Preset.AUTO, custom.preset);
        assertEquals(260, custom.customDpi);

        assertEquals(AppDpiOverride.ofCustomDpi(260), custom);
        assertEquals(AppDpiOverride.ofCustomDpi(260).hashCode(), custom.hashCode());
        assertNotEquals(smaller, custom);
    }

    @Test public void rejectsOutOfRangeCustomDpiAndUnknownPresetKeys() {
        assertThrows(IllegalArgumentException.class, () -> AppDpiOverride.ofCustomDpi(99));
        assertThrows(IllegalArgumentException.class, () -> AppDpiOverride.ofCustomDpi(641));
        assertThrows(IllegalArgumentException.class, () -> AppDpiOverride.ofCustomDpi(-160));
        assertEquals(100, AppDpiOverride.ofCustomDpi(AppDpiOverride.MIN_DPI).customDpi);
        assertEquals(640, AppDpiOverride.ofCustomDpi(AppDpiOverride.MAX_DPI).customDpi);

        assertEquals(AppDpiOverride.Preset.AUTO, AppDpiOverride.Preset.fromKey("auto"));
        assertEquals(AppDpiOverride.Preset.SMALLER, AppDpiOverride.Preset.fromKey("smaller"));
        assertEquals(AppDpiOverride.Preset.LARGER, AppDpiOverride.Preset.fromKey("larger"));
        assertNull(AppDpiOverride.Preset.fromKey("unknown"));
        assertNull(AppDpiOverride.Preset.fromKey(null));
    }
}
