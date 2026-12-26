package cn.paperfly.workbench;

import static org.junit.Assert.*;
import org.junit.Test;

public final class HomeLayoutTest {
    @Test
    public void phonePortraitUsesCompactSingleColumnAndVerticalActions() {
        // 1080x2400 @ 440dpi (~392.7dp x 872.7dp)
        HomeLayout layout = HomeLayout.measure(1080, 2400, 2.75f);
        assertEquals(HomeLayout.SizeClass.COMPACT, layout.sizeClass);
        assertEquals(1080, layout.panelWidthPx);
        assertEquals(16, layout.horizontalPaddingDp);
        assertTrue(layout.showTagline);
        assertFalse(layout.showWorkspacePreview);
        assertTrue(layout.heroActionsVertical);
        assertFalse(layout.sectionHeadingStacked);
        assertEquals(1, layout.setColumns);
        assertTrue(layout.compactSetCard);
        assertTrue(layout.emptyCardVertical);
        // 392.7 - 32 - 36 - 30 = 294.7dp -> 6 slots of (36+8) = 256dp fits cleanly with overflow badge
        assertEquals(6, layout.heroIconSlots);
        assertEquals(6, layout.setIconSlots);
    }

    @Test
    public void narrowPhonePortrait350DpReservesOverflowBadgeWithoutClipping() {
        // 350dp x 780dp
        HomeLayout layout = HomeLayout.measure(1050, 2340, 3.0f);
        assertEquals(HomeLayout.SizeClass.COMPACT, layout.sizeClass);
        assertEquals(16, layout.horizontalPaddingDp);
        assertTrue(layout.showTagline);
        // Hero inner tray: 350 - 32 - 36 - 30 = 252dp -> 5 total slots (4 icons + "+N" when >5 apps)
        assertEquals(5, layout.heroIconSlots);
        assertEquals(4, HomeLayout.visibleIcons(7, layout.heroIconSlots));
        assertEquals(3, HomeLayout.overflowCount(7, 4));
        assertEquals(5, HomeLayout.visibleIcons(5, layout.heroIconSlots));
        assertEquals(0, HomeLayout.overflowCount(5, 5));
    }

    @Test
    public void narrowPhonePortrait320DpStacksHeadingAndFitsIcons() {
        // 320dp x 720dp
        HomeLayout layout = HomeLayout.measure(960, 2160, 3.0f);
        assertEquals(HomeLayout.SizeClass.COMPACT, layout.sizeClass);
        assertEquals(14, layout.horizontalPaddingDp);
        assertTrue(layout.sectionHeadingStacked);
        assertEquals(5, layout.heroIconSlots);
        assertTrue(layout.compactSetCard);
    }

    @Test
    public void medium560DpTwoColumnGridReservesOverflowSlotWithinTileWidth() {
        // 560dp x 900dp
        HomeLayout layout = HomeLayout.measure(1120, 1800, 2.0f);
        assertEquals(HomeLayout.SizeClass.MEDIUM, layout.sizeClass);
        assertEquals(2, layout.setColumns);
        assertFalse(layout.compactSetCard);
        // Tile width = (512 - 14) / 2 = 249dp; strip inner = 249 - 40 - 24 = 185dp -> 4 slots (3 icons + "+N" when >4)
        assertEquals(4, layout.setIconSlots);
        assertEquals(3, HomeLayout.visibleIcons(6, layout.setIconSlots));
        assertEquals(3, HomeLayout.overflowCount(6, 3));
        // 4 slots * 34dp + 3 gaps * 8dp = 160dp <= 185dp
        assertTrue(layout.setIconSlots * layout.setIconSizeDp + (layout.setIconSlots - 1) * 8 <= 185);
    }

    @Test
    public void tabletPortraitUsesMediumTwoColumnWithoutLandscapePreview() {
        // 1600x2560 @ 2.5x (640dp x 1024dp)
        HomeLayout layout = HomeLayout.measure(1600, 2560, 2.5f);
        assertEquals(HomeLayout.SizeClass.MEDIUM, layout.sizeClass);
        assertTrue(layout.showTagline);
        assertFalse(layout.showWorkspacePreview);
        assertFalse(layout.heroActionsVertical);
        assertFalse(layout.sectionHeadingStacked);
        assertEquals(2, layout.setColumns);
        assertFalse(layout.compactSetCard);
        assertFalse(layout.emptyCardVertical);
        assertEquals(5, layout.setIconSlots);
    }

    @Test
    public void largeTabletPortraitStillHidesLandscapePreview() {
        // 900dp x 1350dp portrait
        HomeLayout layout = HomeLayout.measure(1800, 2700, 2.0f);
        assertEquals(HomeLayout.SizeClass.EXPANDED, layout.sizeClass);
        assertFalse(layout.showWorkspacePreview);
        assertFalse(layout.heroActionsVertical);
        assertEquals(2, layout.setColumns);
    }

    @Test
    public void phoneLandscapeUsesShortLandscapeCompactMetricsWithPreview() {
        // 2400x1080 @ 2.75x (~872.7dp x 392.7dp)
        HomeLayout layout = HomeLayout.measure(2400, 1080, 2.75f);
        assertEquals(HomeLayout.SizeClass.EXPANDED, layout.sizeClass);
        assertTrue(layout.showTagline);
        assertTrue(layout.showWorkspacePreview);
        assertEquals(174, layout.previewHeightDp);
        assertFalse(layout.heroActionsVertical);
        assertEquals(2, layout.setColumns);
        assertFalse(layout.compactSetCard);
    }

    @Test
    public void tabletLandscapeCapsPanelWidthAndShowsThreeColumns() {
        // 2880x1800 @ 2.25x (1280dp x 800dp)
        HomeLayout layout = HomeLayout.measure(2880, 1800, 2.25f);
        assertEquals(HomeLayout.SizeClass.EXPANDED, layout.sizeClass);
        assertEquals(Math.round(HomeLayout.MAX_PANEL_WIDTH_DP * 2.25f), layout.panelWidthPx);
        assertTrue(layout.showTagline);
        assertTrue(layout.showWorkspacePreview);
        assertEquals(204, layout.previewHeightDp);
        assertEquals(3, layout.setColumns);
        assertFalse(layout.compactSetCard);
        assertFalse(layout.heroActionsVertical);
    }

    @Test
    public void largeFontScaleStacksSectionHeadingAndHeroActionsWhenSpaceTight() {
        // 393dp phone with 200% font scale
        HomeLayout phone = HomeLayout.measure(1080, 2400, 2.75f, 2.0f);
        assertTrue(phone.sectionHeadingStacked);
        assertTrue(phone.heroActionsVertical);
        assertTrue(phone.emptyCardVertical);

        // 800dp landscape preview with 160% font scale stacks Hero actions to avoid clipping
        HomeLayout landscape = HomeLayout.measure(1600, 900, 2.0f, 1.6f);
        assertTrue(landscape.showWorkspacePreview);
        assertTrue(landscape.heroActionsVertical);
    }

    @Test
    public void heightOnlyChangesKeepLayoutEqualWhenPolicyUnchanged() {
        HomeLayout a = HomeLayout.measure(1080, 2400, 2.75f, 1.0f);
        HomeLayout b = HomeLayout.measure(1080, 2100, 2.75f, 1.0f);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    public void nonPositiveInputsAreClampedSafely() {
        HomeLayout layout = HomeLayout.measure(0, -100, 0f, -1f);
        assertEquals(HomeLayout.SizeClass.COMPACT, layout.sizeClass);
        assertEquals(1, layout.panelWidthPx);
        assertEquals(1, layout.setColumns);
        assertEquals(1, layout.heroIconSlots);
    }

    @Test
    public void visibleIconsAndOverflowCountHandleAllBoundaries() {
        assertEquals(0, HomeLayout.visibleIcons(0, 5));
        assertEquals(5, HomeLayout.visibleIcons(5, 5));
        assertEquals(4, HomeLayout.visibleIcons(6, 5));
        assertEquals(1, HomeLayout.visibleIcons(3, 1));
        assertEquals(0, HomeLayout.overflowCount(0, 0));
        assertEquals(0, HomeLayout.overflowCount(5, 5));
        assertEquals(2, HomeLayout.overflowCount(6, 4));
    }

    @Test
    public void taglineYieldsToTheTitleAndActionsWhenSpaceIsTight() {
        assertFalse(HomeLayout.measure(320, 720, 1f).showTagline);
        assertTrue(HomeLayout.measure(360, 800, 1f).showTagline);
        assertFalse(HomeLayout.measure(360, 800, 1f, 1.7f).showTagline);
        assertTrue(HomeLayout.measure(720, 1024, 1f, 1.7f).showTagline);
    }

    @Test
    public void narrowHeaderPrioritizesTheTitleOverTheMarkAtLargeFontSizes() {
        HomeLayout phone = HomeLayout.measure(1080, 2400, 3f, 1f);
        HomeLayout large = HomeLayout.measure(1080, 2400, 3f, 1.7f);
        HomeLayout veryNarrow = HomeLayout.measure(960, 2160, 3f, 2f);
        assertEquals(34, phone.brandIconDp);
        assertEquals(0, large.brandIconDp);
        assertFalse(large.stackHeaderStatus);
        assertTrue(large.brandTitleSp <= phone.brandTitleSp);
        assertEquals(0, veryNarrow.brandIconDp);
        assertTrue(veryNarrow.stackHeaderStatus);
        assertFalse(veryNarrow.showTagline);
        assertTrue(veryNarrow.brandTitleSp >= 14 && veryNarrow.brandTitleSp < large.brandTitleSp);
        assertNotEquals(phone, large);
    }

    @Test
    public void statusMovesBelowTheTitleOnlyWhenTheMinimumTitleSizeCannotFit() {
        HomeLayout inline = HomeLayout.measure(350, 800, 1f, 1.9f);
        HomeLayout stacked = HomeLayout.measure(350, 800, 1f, 2f);
        assertEquals(14, inline.brandTitleSp);
        assertEquals(14, stacked.brandTitleSp);
        assertFalse(inline.stackHeaderStatus);
        assertTrue(stacked.stackHeaderStatus);
        assertNotEquals(inline, stacked);
    }
}
