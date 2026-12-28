package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class WallpaperBackdropTest {
    @Test public void onlyLightScrimsWithWhiteIconsNeedSystemContrastProtection(){
        assertTrue(WallpaperBackdrop.protectStatusIcons(WallpaperBackdrop.SUBTLE_SCRIM,false));
        assertTrue(WallpaperBackdrop.protectStatusIcons(WallpaperBackdrop.LIGHT_SCRIM,false));
        assertFalse(WallpaperBackdrop.protectStatusIcons(WallpaperBackdrop.SUBTLE_SCRIM,true));
        assertFalse(WallpaperBackdrop.protectStatusIcons(WallpaperBackdrop.HEAVY_SCRIM,false));
        assertFalse(WallpaperBackdrop.protectStatusIcons(WallpaperBackdrop.LEGACY_SCRIM,false));
    }
    @Test public void lighterWallpaperDoesNotMakeStatusIconsUnreadable() {
        assertTrue(WallpaperBackdrop.darkStatusIcons(WallpaperBackdrop.SUBTLE_SCRIM, true));
        assertFalse(WallpaperBackdrop.darkStatusIcons(WallpaperBackdrop.SUBTLE_SCRIM, false));
        assertTrue((WallpaperBackdrop.SUBTLE_SCRIM >>> 24) < (WallpaperBackdrop.LIGHT_SCRIM >>> 24));
    }

    @Test public void heavyScrimsKeepStatusIconsLightEvenOverWhiteWallpaper() {
        assertFalse(WallpaperBackdrop.darkStatusIcons(WallpaperBackdrop.HEAVY_SCRIM,true));
        assertFalse(WallpaperBackdrop.darkStatusIcons(WallpaperBackdrop.LEGACY_SCRIM,true));
    }

    @Test public void lightScrimFollowsWallpaperHint() {
        assertFalse(WallpaperBackdrop.darkStatusIcons(WallpaperBackdrop.LIGHT_SCRIM,false));
        assertTrue(WallpaperBackdrop.darkStatusIcons(WallpaperBackdrop.LIGHT_SCRIM,true));
    }

    @Test public void liveStageDoesNotRequestContinuousCrossWindowBlur() {
        assertEquals(0,WallpaperBackdrop.blurBehindRadius(3.25f,false));
        assertEquals(0,WallpaperBackdrop.blurBehindRadius(1f,false));
    }

    @Test public void pickerKeepsItsExistingBoundedBlur() {
        assertEquals(150,WallpaperBackdrop.blurBehindRadius(3.25f,true));
        assertEquals(60,WallpaperBackdrop.blurBehindRadius(1f,true));
    }
}
