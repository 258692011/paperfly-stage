package cn.paperfly.workbench;

import cn.paperfly.workbench.StageMenuCustomization.Candidate;
import cn.paperfly.workbench.StageMenuCustomization.SlotTarget;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class StageMenuCustomizationTest {
    @Test public void heroSlotAssignmentSwapsAutomaticallyAndAllowsDualEmpty() {
        MenuSlots initial = MenuSlots.DEFAULT;
        assertEquals(MenuSlotAction.OPEN_ON_PHYSICAL, initial.stageHeroLeft);
        assertEquals(MenuSlotAction.RAIL_ACTIVITY, initial.stageHeroRight);

        // Assigning sibling action to slot 0 swaps slots 0 and 1.
        MenuSlots swapped = initial.withStageHero(0, MenuSlotAction.RAIL_ACTIVITY);
        assertEquals(MenuSlotAction.RAIL_ACTIVITY, swapped.stageHeroLeft);
        assertEquals(MenuSlotAction.OPEN_ON_PHYSICAL, swapped.stageHeroRight);
        assertEquals(initial.parallelHeroLeft, swapped.parallelHeroLeft);
        assertEquals(initial.phoneSideAction, swapped.phoneSideAction);

        // Assigning sibling action to parallel slot 1 swaps parallel slots without touching stage slots.
        MenuSlots parallelSwapped = swapped.withParallelHero(1, MenuSlotAction.WORKSPACE_FULLSCREEN);
        assertEquals(MenuSlotAction.PIN_PARALLEL_MENUS, parallelSwapped.parallelHeroLeft);
        assertEquals(MenuSlotAction.WORKSPACE_FULLSCREEN, parallelSwapped.parallelHeroRight);
        assertEquals(MenuSlotAction.RAIL_ACTIVITY, parallelSwapped.stageHeroLeft);

        // Both hero slots may be EMPTY simultaneously.
        MenuSlots emptyBoth = initial.withStageHero(0, MenuSlotAction.EMPTY).withStageHero(1, MenuSlotAction.EMPTY);
        assertEquals(MenuSlotAction.EMPTY, emptyBoth.stageHeroLeft);
        assertEquals(MenuSlotAction.EMPTY, emptyBoth.stageHeroRight);

        // Reset restores only the requested section.
        MenuSlots customAll = emptyBoth
                .withParallelHero(0, MenuSlotAction.DOCK_VISIBLE)
                .withPhoneSideAction(MenuSlotAction.BACK_APP);
        MenuSlots resetStage = customAll.resetStageHeroes();
        assertEquals(MenuSlots.DEFAULT.stageHeroLeft, resetStage.stageHeroLeft);
        assertEquals(MenuSlots.DEFAULT.stageHeroRight, resetStage.stageHeroRight);
        assertEquals(MenuSlotAction.DOCK_VISIBLE, resetStage.parallelHeroLeft);
        assertEquals(MenuSlotAction.BACK_APP, resetStage.phoneSideAction);
    }

    @Test public void constructorRejectsDuplicatesAndModeIncompatibleActions() {
        assertThrows(IllegalArgumentException.class, () -> new MenuSlots(
                MenuSlotAction.RAIL_ACTIVITY, MenuSlotAction.RAIL_ACTIVITY,
                MenuSlotAction.WORKSPACE_FULLSCREEN, MenuSlotAction.PIN_PARALLEL_MENUS,
                MenuSlotAction.OPEN_ON_PHYSICAL));
        assertThrows(IllegalArgumentException.class, () -> new MenuSlots(
                MenuSlotAction.OPEN_ON_PHYSICAL, MenuSlotAction.RAIL_ACTIVITY,
                MenuSlotAction.POWER_OVERLAY, MenuSlotAction.POWER_OVERLAY,
                MenuSlotAction.OPEN_ON_PHYSICAL));
        assertThrows(IllegalArgumentException.class, () -> MenuSlots.DEFAULT.withStageHero(0, MenuSlotAction.PIN_PARALLEL_MENUS));
        assertThrows(IllegalArgumentException.class, () -> MenuSlots.DEFAULT.withStageHero(0, MenuSlotAction.BACK_APP));
        assertThrows(IllegalArgumentException.class, () -> MenuSlots.DEFAULT.withParallelHero(0, MenuSlotAction.RAIL_ACTIVITY));
        assertThrows(IllegalArgumentException.class, () -> MenuSlots.DEFAULT.withPhoneSideAction(MenuSlotAction.PIN_PARALLEL_MENUS));
    }

    @Test public void candidatesExposeSelectionSiblingSwapAndSdkSupport() {
        List<Candidate> stageLeft = StageMenuCustomization.candidatesFor(
                SlotTarget.STAGE_HERO_LEFT, MenuSlots.DEFAULT, PlatformCapabilities.ANDROID_11);
        assertNull(find(stageLeft, MenuSlotAction.OPEN_ON_PHYSICAL));
        assertNull(find(stageLeft, MenuSlotAction.NEW_WINDOW));
        assertNull(find(stageLeft, MenuSlotAction.SPLIT_OR_LAYOUT));
        assertTrue(find(stageLeft, MenuSlotAction.RAIL_ACTIVITY).selected);
        Candidate dock = find(stageLeft, MenuSlotAction.DOCK_VISIBLE);
        assertTrue(dock.swapWithSibling);
        assertEquals("右卡", dock.siblingLabel);

        // Android 10 excludes OPEN_ON_PHYSICAL and non-editable RAIL_ACTIVITY from phone side candidates,
        // while allowing non-physical phone side bindings such as BACK_APP or WORKSPACE_FULLSCREEN.
        List<Candidate> legacyPhoneSide = StageMenuCustomization.candidatesFor(
                SlotTarget.PHONE_SIDE, MenuSlots.DEFAULT, PlatformCapabilities.ANDROID_10);
        assertNull(find(legacyPhoneSide, MenuSlotAction.OPEN_ON_PHYSICAL));
        assertNull(find(legacyPhoneSide, MenuSlotAction.RAIL_ACTIVITY));
        assertNotNull(find(legacyPhoneSide, MenuSlotAction.BACK_APP));
        assertFalse(StageMenuCustomization.isSideSecondaryVisible(MenuSlotAction.OPEN_ON_PHYSICAL, PlatformCapabilities.ANDROID_10));
        assertFalse(StageMenuCustomization.isSideSecondaryVisible(MenuSlotAction.RAIL_ACTIVITY, PlatformCapabilities.ANDROID_10));
        assertTrue(StageMenuCustomization.isSideSecondaryVisible(MenuSlotAction.OPEN_ON_PHYSICAL, PlatformCapabilities.ANDROID_11));
        assertTrue(StageMenuCustomization.isSideSecondaryVisible(MenuSlotAction.RAIL_ACTIVITY, PlatformCapabilities.ANDROID_11));
        assertTrue(StageMenuCustomization.isSideSecondaryVisible(MenuSlotAction.BACK_APP, PlatformCapabilities.ANDROID_10));
        assertFalse(StageMenuCustomization.isSideSecondaryVisible(MenuSlotAction.EMPTY, PlatformCapabilities.ANDROID_11));

        // On Android 10 stage hero slots, RAIL_ACTIVITY stays listed only if already bound to that slot.
        List<Candidate> legacyStageRight = StageMenuCustomization.candidatesFor(
                SlotTarget.STAGE_HERO_RIGHT, MenuSlots.DEFAULT, PlatformCapabilities.ANDROID_10);
        assertNull(find(legacyStageRight, MenuSlotAction.RAIL_ACTIVITY));
        List<Candidate> legacyStageLeft = StageMenuCustomization.candidatesFor(
                SlotTarget.STAGE_HERO_LEFT, MenuSlots.DEFAULT, PlatformCapabilities.ANDROID_10);
        assertNotNull(find(legacyStageLeft, MenuSlotAction.RAIL_ACTIVITY));
        assertTrue(find(legacyStageLeft, MenuSlotAction.RAIL_ACTIVITY).selected);
    }

    private static Candidate find(List<Candidate> list, MenuSlotAction action) {
        for (Candidate c : list) if (c.action == action) return c;
        return null;
    }
}
