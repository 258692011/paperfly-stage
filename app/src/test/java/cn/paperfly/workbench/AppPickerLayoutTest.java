package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppPickerPreferences;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceStyle;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class AppPickerLayoutTest {
    private static final class Entry {
        final String key, pkg, section;
        Entry(String key, String pkg, String section) {
            this.key = key;
            this.pkg = pkg;
            this.section = section;
        }
    }

    private static List<Entry> sampleEntries() {
        return Arrays.asList(
                new Entry("0:com.a1/.Main", "com.a1", "A"),
                new Entry("0:com.a2/.Main", "com.a2", "A"),
                new Entry("0:com.b1/.Main", "com.b1", "B"),
                new Entry("0:com.b2/.Main", "com.b2", "B"),
                new Entry("0:com.b3/.Main", "com.b3", "B"),
                new Entry("0:com.b4/.Main", "com.b4", "B"),
                new Entry("0:com.b5/.Main", "com.b5", "B"),
                new Entry("0:com.c1/.Main", "com.c1", "C")
        );
    }

    private static WorkspaceDefinition combo(String id, String name) {
        return new WorkspaceDefinition(id, name,
                Collections.singletonList(WorkspaceCard.single("card-" + id, new AppTarget("com.a1/.Main"))),
                WorkspaceStyle.DEFAULT);
    }

    @Test public void flatDefaultPacksAppsContinuouslyWithCompactCombosAndRecents() {
        List<Entry> entries = sampleEntries();
        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Arrays.asList("com.b2/.Main", "com.c1/.Main"),
                Arrays.asList(combo("1", "双游"), combo("2", "办公")),
                AppPickerPreferences.DEFAULT,
                4, "", false, true);

        assertEquals(AppPickerLayout.RowKind.COMBO_CHIPS, plan.rows.get(0).kind);
        assertEquals(AppPickerLayout.RowKind.RECENT_STRIP, plan.rows.get(1).kind);
        assertEquals(2, plan.rows.get(1).items.size());
        assertEquals("0:com.b2/.Main", plan.rows.get(1).items.get(0).key);
        assertEquals(AppPickerLayout.RowKind.DIVIDER, plan.rows.get(2).kind);
        // 8 entries packed continuously into 2 full rows of 4 (zero trailing letter gaps).
        assertEquals(AppPickerLayout.RowKind.GRID_ROW, plan.rows.get(3).kind);
        assertFalse(plan.rows.get(3).showGutter);
        assertEquals(4, plan.rows.get(3).items.size());
        assertEquals(4, plan.rows.get(4).items.size());
        assertEquals(5, plan.rows.size());
        assertTrue(plan.showFastIndex);
        assertEquals(entries.subList(0, 2), plan.rowsFor("A").get(0).items);
        assertEquals(2, plan.rowsFor("B").size());
        assertEquals(entries.subList(2, 6), plan.rowsFor("B").get(0).items);
        assertEquals(entries.subList(6, 7), plan.rowsFor("B").get(1).items);
        assertEquals(entries.subList(7, 8), plan.rowsFor("C").get(0).items);
        assertSame(plan.rows, plan.rowsFor(""));
        assertSame(plan.rows, plan.rowsFor("Z"));
    }

    @Test public void changingColumnsKeepsRecentsAtTopAndGridAnchorsInGrid() {
        List<Entry> entries = sampleEntries();
        List<String> recent = Collections.singletonList("com.b3/.Main");
        AppPickerLayout.Plan<Entry> before = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section, recent, Collections.emptyList(),
                AppPickerPreferences.DEFAULT, 4, "", false, true);
        AppPickerLayout.Plan<Entry> after = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section, recent, Collections.emptyList(),
                AppPickerPreferences.DEFAULT, 2, "", false, true);

        assertEquals(AppPickerLayout.RowKind.RECENT_STRIP, before.rows.get(0).kind);
        assertSame(before.rows.get(0).items.get(0), before.rows.get(3).items.get(0));
        assertEquals(0, after.restoreRow(before.rows.get(0), e -> e.key));
        assertEquals(4, after.restoreRow(before.rows.get(3), e -> e.key));
        assertEquals(2, after.restoreRow("B", before.rowsFor("B").get(1), e -> e.key));
        assertEquals(0, after.restoreRow("C", before.rowsFor("B").get(1), e -> e.key));
        assertEquals(0, after.restoreRow(null, e -> e.key));
    }

    @Test public void alphaSectionsWrapPerLetterAndPlaceFavoritesWithStarGutter() {
        List<Entry> entries = sampleEntries();
        AppPickerPreferences prefs = AppPickerPreferences.DEFAULT
                .withComboStyle(AppPickerPreferences.ComboStyle.CARD)
                .withLibraryLayout(AppPickerPreferences.LibraryLayout.ALPHA_SECTIONS)
                .toggleFavorite("0:com.c1/.Main")
                .toggleFavorite("0:com.missing/.Main");

        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.emptyList(),
                Collections.singletonList(combo("1", "双游")),
                prefs,
                4, "", false, true);

        assertEquals(AppPickerLayout.RowKind.COMBO_CARDS, plan.rows.get(0).kind);
        // Favorites row uses star gutter, unavailable favorite skipped in display only.
        assertEquals(AppPickerLayout.RowKind.GRID_ROW, plan.rows.get(1).kind);
        assertEquals("★", plan.rows.get(1).label);
        assertTrue(plan.rows.get(1).showGutter);
        assertEquals(1, plan.rows.get(1).items.size());
        assertEquals("0:com.c1/.Main", plan.rows.get(1).items.get(0).key);
        assertEquals(AppPickerLayout.RowKind.DIVIDER, plan.rows.get(2).kind);
        // A: 2 items in 1 row; B: 5 items wrapped into 2 rows (4 + 1); C: 1 item in 1 row.
        assertEquals("A", plan.rows.get(3).label);
        assertEquals(2, plan.rows.get(3).items.size());
        assertEquals("B", plan.rows.get(4).label);
        assertEquals(4, plan.rows.get(4).items.size());
        assertEquals("", plan.rows.get(5).label);
        assertEquals(1, plan.rows.get(5).items.size());
        assertEquals("C", plan.rows.get(6).label);
        assertEquals(plan.rows.subList(1, 2), plan.rowsFor("★"));
        assertEquals(plan.rows.subList(4, 6), plan.rowsFor("B"));
        assertTrue(plan.showFastIndex);
    }

    @Test public void searchHidesTopCardsAndMatchesSavedCombos() {
        List<Entry> entries = Collections.singletonList(new Entry("0:com.b1/.Main", "com.b1", "B"));
        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.singletonList("com.a1/.Main"),
                Arrays.asList(combo("1", "B站笔记"), combo("2", "双游")),
                AppPickerPreferences.DEFAULT,
                4, "b", false, true);

        assertEquals(AppPickerLayout.RowKind.SECTION_HEADER, plan.rows.get(0).kind);
        assertEquals(AppPickerLayout.RowKind.COMBO_CHIPS, plan.rows.get(1).kind);
        assertEquals(1, plan.rows.get(1).combos.size());
        assertEquals("B站笔记", plan.rows.get(1).combos.get(0).name);
        assertEquals(AppPickerLayout.RowKind.SECTION_HEADER, plan.rows.get(2).kind);
        assertEquals(AppPickerLayout.RowKind.GRID_ROW, plan.rows.get(3).kind);
        assertFalse(plan.showFastIndex);
        assertSame(plan.rows, plan.rowsFor("B"));
    }

    @Test public void hiddenIndexNeverFiltersOutRows() {
        for (AppPickerPreferences.SortOrder order : AppPickerPreferences.SortOrder.values()) {
            // For NAME, use only the two apps starting with A. Other orders have multiple initials.
            List<Entry> entries = order == AppPickerPreferences.SortOrder.NAME
                    ? sampleEntries().subList(0, 2) : sampleEntries();
            AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                    entries, e -> e.key, e -> e.pkg, e -> e.section,
                    Collections.singletonList("com.a1/.Main"), Collections.emptyList(),
                    AppPickerPreferences.DEFAULT.withSortOrder(order), 4, "", false, true);
            assertFalse(order.name(), plan.showFastIndex);
            assertSame(order.name(), plan.rows, plan.rowsFor("A"));
            assertEquals(AppPickerLayout.RowKind.RECENT_STRIP, plan.rows.get(0).kind);
        }
    }

    @Test public void filtersKeepCloneIdentitiesAndSeparateFavoritesFromInitials() {
        List<Entry> entries = Arrays.asList(
                new Entry("0:com.a/.Main", "com.a", "A"),
                new Entry("999:com.a/.Main", "com.a", "A"),
                new Entry("0:com.num/.Main", "com.num", "#"));
        AppPickerPreferences prefs = AppPickerPreferences.DEFAULT.toggleFavorite("999:com.a/.Main");
        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.emptyList(), Collections.emptyList(), prefs, 4, "", true, true);
        assertEquals(entries.subList(0, 2), plan.rowsFor("A").get(0).items);
        assertEquals(entries.subList(1, 2), plan.rowsFor("★").get(0).items);
        assertEquals(entries.subList(2, 3), plan.rowsFor("#").get(0).items);
        assertSame(plan.rowsFor("A"), plan.rowsFor("A"));
    }

    @Test public void flatGridCanKeepItsCellsWhileLettersUseFreshIndexOrder() {
        List<Entry> entries = Arrays.asList(new Entry("0:y/.Main", "y", "Y"),
                new Entry("0:num/.Main", "num", "#"), new Entry("0:g/.Main", "g", "G"));
        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.emptyList(), Collections.emptyList(), AppPickerPreferences.DEFAULT, 4, "", true, true);
        assertEquals(entries, plan.rows.get(0).items);
        assertEquals(Arrays.asList("G", "Y", "#"), new java.util.ArrayList<>(plan.sections.keySet()));
        assertSame(entries.get(2), plan.rowsFor("G").get(0).items.get(0));
    }

    @Test public void multiSelectAndEmptyCombosCollapseComboSection() {
        List<Entry> entries = sampleEntries();
        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.emptyList(),
                Collections.singletonList(combo("1", "双游")),
                AppPickerPreferences.DEFAULT,
                5, "", true, true);

        assertEquals(AppPickerLayout.RowKind.GRID_ROW, plan.rows.get(0).kind);
        assertEquals(5, plan.rows.get(0).items.size());
        assertEquals(3, plan.rows.get(1).items.size());
    }

    @Test public void recentsPreferExactComponentAndNeverCrossMatchCloneUsers() {
        List<Entry> entries = Arrays.asList(
                new Entry("999:com.chat/.Main", "com.chat", "C"),
                new Entry("0:com.chat/.AltEntry", "com.chat", "C"),
                new Entry("0:com.chat/.Main", "com.chat", "C"),
                new Entry("999:com.onlyclone/.Main", "com.onlyclone", "O")
        );
        AppPickerLayout.Plan<Entry> plan = AppPickerLayout.build(
                entries, e -> e.key, e -> e.pkg, e -> e.section,
                Arrays.asList("com.chat/.Main", "com.onlyclone/.Main"),
                Collections.emptyList(),
                AppPickerPreferences.DEFAULT,
                4, "", false, true);

        assertEquals(AppPickerLayout.RowKind.RECENT_STRIP, plan.rows.get(0).kind);
        // Must pick exact primary user component 0:com.chat/.Main (not clone 999 or AltEntry),
        // and must NOT fall back to clone user 999 for legacy user-less com.onlyclone/.Main.
        assertEquals(1, plan.rows.get(0).items.size());
        assertEquals("0:com.chat/.Main", plan.rows.get(0).items.get(0).key);
    }

    @Test public void restoreRowFallsBackToRemainingItemWhenFirstAnchorItemDisappears() {
        List<Entry> beforeEntries = sampleEntries();
        AppPickerLayout.Plan<Entry> before = AppPickerLayout.build(
                beforeEntries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.emptyList(), Collections.emptyList(),
                AppPickerPreferences.DEFAULT, 4, "", true, true);
        // Row 1 holds [b3, b4, b5, c1]. Remove b3 (the first item in row 1) and add a new leading app.
        List<Entry> afterEntries = new java.util.ArrayList<>();
        afterEntries.add(new Entry("0:com.a0/.Main", "com.a0", "A"));
        for (Entry entry : beforeEntries) {
            if (!"0:com.b3/.Main".equals(entry.key)) afterEntries.add(entry);
        }
        AppPickerLayout.Plan<Entry> after = AppPickerLayout.build(
                afterEntries, e -> e.key, e -> e.pkg, e -> e.section,
                Collections.emptyList(), Collections.emptyList(),
                AppPickerPreferences.DEFAULT, 4, "", true, true);

        // Even though b3 was removed, restoreRow matches surviving b4 in the same row instead of jumping to 0.
        assertEquals(1, after.restoreRow(before.rows.get(1), e -> e.key));
    }
}
