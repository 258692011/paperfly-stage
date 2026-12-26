package cn.paperfly.workbench.model;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import static org.junit.Assert.*;

public class AppPickerPreferencesTest {
    @Test public void defaultsPrioritizeHighDensityWithoutDuplicateRecents() {
        AppPickerPreferences prefs = AppPickerPreferences.DEFAULT;
        assertEquals(Arrays.asList(
                AppPickerPreferences.Section.COMBOS,
                AppPickerPreferences.Section.RECENT,
                AppPickerPreferences.Section.FAVORITES), prefs.sectionOrder);
        assertTrue(prefs.isSectionEnabled(AppPickerPreferences.Section.COMBOS));
        assertTrue(prefs.isSectionEnabled(AppPickerPreferences.Section.RECENT));
        assertFalse(prefs.isSectionEnabled(AppPickerPreferences.Section.FAVORITES));
        assertEquals(AppPickerPreferences.ComboStyle.CHIP, prefs.comboStyle);
        assertEquals(AppPickerPreferences.LibraryLayout.FLAT, prefs.libraryLayout);
        assertEquals(AppPickerPreferences.GridDensity.STANDARD, prefs.gridDensity);
        assertEquals(AppPickerPreferences.SortOrder.NAME, prefs.sortOrder);
        assertTrue(prefs.favoriteApps.isEmpty());
    }

    @Test public void sectionOrderingAndTogglesPreserveImmutability() {
        AppPickerPreferences base = AppPickerPreferences.DEFAULT;
        AppPickerPreferences moved = base.moveSection(AppPickerPreferences.Section.RECENT, -1);
        assertEquals(Arrays.asList(
                AppPickerPreferences.Section.RECENT,
                AppPickerPreferences.Section.COMBOS,
                AppPickerPreferences.Section.FAVORITES), moved.sectionOrder);
        assertEquals(AppPickerPreferences.Section.COMBOS, base.sectionOrder.get(0));
        assertSame(moved, moved.moveSection(AppPickerPreferences.Section.RECENT, -1));
        assertSame(moved, moved.moveSection(AppPickerPreferences.Section.FAVORITES, 1));

        AppPickerPreferences toggled = moved.withSectionEnabled(AppPickerPreferences.Section.RECENT, false);
        assertFalse(toggled.isSectionEnabled(AppPickerPreferences.Section.RECENT));
        assertTrue(moved.isSectionEnabled(AppPickerPreferences.Section.RECENT));
    }

    @Test public void togglingFavoriteAutoEnablesSectionAndSupportsCloneUsers() {
        String mainKey = AppPickerPreferences.favoriteKey(0, "com.example.app/.Main");
        String cloneKey = AppPickerPreferences.favoriteKey(999, "com.example.app/.Main");
        AppPickerPreferences added = AppPickerPreferences.DEFAULT.toggleFavorite(mainKey).toggleFavorite(cloneKey);
        assertTrue(added.isSectionEnabled(AppPickerPreferences.Section.FAVORITES));
        assertTrue(added.isFavorite(mainKey));
        assertTrue(added.isFavorite(cloneKey));
        assertEquals(Arrays.asList(mainKey, cloneKey), added.favoriteApps);

        AppPickerPreferences removed = added.toggleFavorite(mainKey);
        assertFalse(removed.isFavorite(mainKey));
        assertTrue(removed.isFavorite(cloneKey));

        // Dynamic launcher activity change on same user+package matches and cleanly removes old key without duplicating.
        String renamedMain = AppPickerPreferences.favoriteKey(0, "com.example.app/.HolidayIcon");
        AppPickerPreferences withOld = AppPickerPreferences.DEFAULT.toggleFavorite(mainKey);
        assertTrue(withOld.isFavorite(renamedMain));
        assertEquals(mainKey, withOld.matchingFavoriteKey(renamedMain));
        AppPickerPreferences cleared = withOld.toggleFavorite(renamedMain);
        assertTrue(cleared.favoriteApps.isEmpty());
        // Clone user of the same package stays isolated from user 0.
        assertFalse(withOld.isFavorite(cloneKey));
    }

    @Test public void resetLayoutKeepsPersistedFavoritesIntact() {
        String fav = AppPickerPreferences.favoriteKey(0, "com.example.kept/.Main");
        AppPickerPreferences customized = AppPickerPreferences.DEFAULT
                .withComboStyle(AppPickerPreferences.ComboStyle.CARD)
                .withLibraryLayout(AppPickerPreferences.LibraryLayout.ALPHA_SECTIONS)
                .withGridDensity(AppPickerPreferences.GridDensity.COMPACT)
                .toggleFavorite(fav);
        AppPickerPreferences reset = customized.resetLayoutKeepingFavorites();
        assertEquals(AppPickerPreferences.ComboStyle.CHIP, reset.comboStyle);
        assertEquals(AppPickerPreferences.LibraryLayout.FLAT, reset.libraryLayout);
        assertEquals(AppPickerPreferences.GridDensity.STANDARD, reset.gridDensity);
        assertEquals(Collections.singletonList(fav), reset.favoriteApps);
    }

    @Test public void effectiveSortOrderForcesNameWhenAlphaSectionsActive() {
        AppPickerPreferences installed = AppPickerPreferences.DEFAULT.withSortOrder(AppPickerPreferences.SortOrder.INSTALLED);
        assertEquals(AppPickerPreferences.SortOrder.INSTALLED, installed.effectiveSortOrder());
        AppPickerPreferences alpha = installed.withLibraryLayout(AppPickerPreferences.LibraryLayout.ALPHA_SECTIONS);
        assertEquals(AppPickerPreferences.SortOrder.NAME, alpha.effectiveSortOrder());
    }

    @Test public void rejectsInvalidSectionOrderAndFavorites() {
        assertThrows(IllegalArgumentException.class, () -> new AppPickerPreferences(
                Arrays.asList(AppPickerPreferences.Section.COMBOS, AppPickerPreferences.Section.RECENT),
                EnumSet.of(AppPickerPreferences.Section.COMBOS),
                AppPickerPreferences.ComboStyle.CHIP,
                AppPickerPreferences.LibraryLayout.FLAT,
                AppPickerPreferences.GridDensity.STANDARD,
                AppPickerPreferences.SortOrder.NAME,
                Collections.emptyList()));
        assertThrows(IllegalArgumentException.class, () -> new AppPickerPreferences(
                AppPickerPreferences.DEFAULT_SECTION_ORDER,
                EnumSet.noneOf(AppPickerPreferences.class.getDeclaringClass() == null ? AppPickerPreferences.Section.class : AppPickerPreferences.Section.class),
                AppPickerPreferences.ComboStyle.CHIP,
                AppPickerPreferences.LibraryLayout.FLAT,
                AppPickerPreferences.GridDensity.STANDARD,
                AppPickerPreferences.SortOrder.NAME,
                Collections.singletonList("bad-key")));
        assertThrows(IllegalArgumentException.class, () -> AppPickerPreferences.favoriteKey(-1, "com.a/.Main"));

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i <= AppPickerPreferences.MAX_FAVORITES; i++) {
            tooMany.add(AppPickerPreferences.favoriteKey(0, "com.app" + i + "/.Main"));
        }
        assertThrows(IllegalArgumentException.class, () -> AppPickerPreferences.DEFAULT.withFavoriteApps(tooMany));
    }
}
