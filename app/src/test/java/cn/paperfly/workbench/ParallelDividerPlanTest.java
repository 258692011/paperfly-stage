package cn.paperfly.workbench;

import cn.paperfly.workbench.ParallelLayout.Axis;
import cn.paperfly.workbench.ParallelLayout.Preset;
import cn.paperfly.workbench.model.ParallelLayoutPreferences;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ParallelDividerPlanTest {
    @Test public void everyPresetMatchesModelValidationOneToOne() {
        for (Preset preset : Preset.values()) {
            assertEquals(preset.tileCount, ParallelLayoutPreferences.tileCountForPreset(preset.name()));
            assertEquals(preset.usesTriColumns(), ParallelLayoutPreferences.usesTriColumns(preset.name()));
            assertEquals(preset.usesTriRows(), ParallelLayoutPreferences.usesTriRows(preset.name()));
            float[] modelDefaults = ParallelLayoutPreferences.defaultFractions(preset.name());
            for (Axis axis : Axis.values()) {
                assertEquals(ParallelLayout.defaultFraction(preset, axis), modelDefaults[axis.ordinal()], 0.0001f);
            }
        }
    }

    @Test public void everyActiveDividerProducesAnExactInvolutionSwapPlan() {
        for (Preset preset : Preset.values()) {
            List<String> cards = cardsFor(preset.tileCount);
            List<String> names = namesFor(preset.tileCount);
            float[] custom = customFractionsFor(preset);
            ParallelLayout layout = new ParallelLayout(1200, 800, 2f, preset.tileCount, custom,
                    ParallelLayout.PAIR_AUTO, preset);

            for (Axis axis : Axis.values()) {
                boolean active = layout.divider(axis) != null;
                ParallelDividerPlan first = ParallelDividerPlan.build(preset, axis, cards, names, custom);
                if (!active) {
                    assertNull("Inactive axis " + axis + " on " + preset, first);
                    continue;
                }
                assertNotNull("Active axis " + axis + " on " + preset, first);
                assertNotNull(first.swap);
                assertFalse("Layout switches missing on " + preset, first.layoutSwitches.isEmpty());
                assertEquals(preset.tileCount >= 3, first.showMoreLayouts);

                // Applying the same divider swap twice must return exact original order, preset, and fractions.
                ParallelDividerPlan second = ParallelDividerPlan.build(
                        first.swap.targetPreset, axis, first.swap.reorderedCardIds, names, first.swap.targetFractions);
                assertNotNull("Reverse swap missing for " + preset + "/" + axis, second);
                assertEquals("Preset involution failed for " + preset + "/" + axis, preset, second.swap.targetPreset);
                assertEquals("Order involution failed for " + preset + "/" + axis, cards, second.swap.reorderedCardIds);
                assertArrayEquals("Fraction involution failed for " + preset + "/" + axis,
                        custom, second.swap.targetFractions, 0.0001f);
            }
        }
    }

    @Test public void threeBottomMainDividersOfferPairSwapGroupFlipAndLeftRightSwitch() {
        List<String> cards = Arrays.asList("acrobat", "activity", "finance");
        List<String> names = Arrays.asList("Adobe Acrobat", "Activity Manager", "21财经");
        float[] fractions = new float[]{0.45f, 0.32f, 0.5f, 2f / 3f, 2f / 3f};

        ParallelDividerPlan colPlan = ParallelDividerPlan.build(
                Preset.THREE_BOTTOM_MAIN, Axis.COLUMNS, cards, names, fractions);
        assertNotNull(colPlan);
        assertEquals("对调应用", colPlan.swap.label);
        assertEquals("Adobe Acrobat ⇄ Activity Manager", colPlan.swap.detail);
        assertEquals(Preset.THREE_BOTTOM_MAIN, colPlan.swap.targetPreset);
        assertEquals(Arrays.asList("activity", "acrobat", "finance"), colPlan.swap.reorderedCardIds);
        assertEquals("左右布局", colPlan.layoutSwitches.get(0).label);
        assertEquals(Preset.THREE_RIGHT_MAIN, colPlan.layoutSwitches.get(0).targetPreset);
        assertTrue(colPlan.showMoreLayouts);
        assertTrue(colPlan.canResetFraction);

        ParallelDividerPlan rowPlan = ParallelDividerPlan.build(
                Preset.THREE_BOTTOM_MAIN, Axis.ROWS, cards, names, fractions);
        assertNotNull(rowPlan);
        assertEquals("上下对调", rowPlan.swap.label);
        assertEquals(Preset.THREE_TOP_MAIN, rowPlan.swap.targetPreset);
        assertEquals(Arrays.asList("finance", "acrobat", "activity"), rowPlan.swap.reorderedCardIds);
        assertEquals(0.68f, rowPlan.swap.targetFractions[Axis.ROWS.ordinal()], 0.0001f);
        assertEquals(0.45f, rowPlan.swap.targetFractions[Axis.COLUMNS.ordinal()], 0.0001f);
    }

    @Test public void fourGridDividersOfferPairSwapColumnSwapAndTopBottomLeftRightSwitches() {
        List<String> cards = Arrays.asList("tl", "tr", "bl", "br");
        List<String> names = Arrays.asList("Acrobat", "Activity", "爱范儿", "21财经");
        float[] fractions = new float[]{0.42f, 0.60f, 0.35f, 2f / 3f, 2f / 3f};

        ParallelDividerPlan leftRow = ParallelDividerPlan.build(Preset.FOUR_GRID, Axis.ROWS, cards, names, fractions);
        assertNotNull(leftRow);
        assertEquals("对调应用", leftRow.swap.label);
        assertEquals("Acrobat ⇄ 爱范儿", leftRow.swap.detail);
        assertEquals(Arrays.asList("bl", "tr", "tl", "br"), leftRow.swap.reorderedCardIds);
        assertEquals(2, leftRow.layoutSwitches.size());
        assertEquals("上下布局", leftRow.layoutSwitches.get(0).label);
        assertEquals("左右布局", leftRow.layoutSwitches.get(1).label);

        ParallelDividerPlan rightRow = ParallelDividerPlan.build(Preset.FOUR_GRID, Axis.TRAILING_ROWS, cards, names, fractions);
        assertNotNull(rightRow);
        assertEquals("Activity ⇄ 21财经", rightRow.swap.detail);
        assertEquals(Arrays.asList("tl", "br", "bl", "tr"), rightRow.swap.reorderedCardIds);

        ParallelDividerPlan centerCol = ParallelDividerPlan.build(Preset.FOUR_GRID, Axis.COLUMNS, cards, names, fractions);
        assertNotNull(centerCol);
        assertEquals("左右对调", centerCol.swap.label);
        assertEquals(Arrays.asList("tr", "tl", "br", "bl"), centerCol.swap.reorderedCardIds);
        assertEquals(0.58f, centerCol.swap.targetFractions[Axis.COLUMNS.ordinal()], 0.0001f);
        assertEquals(0.35f, centerCol.swap.targetFractions[Axis.ROWS.ordinal()], 0.0001f);
        assertEquals(0.60f, centerCol.swap.targetFractions[Axis.TRAILING_ROWS.ordinal()], 0.0001f);
    }

    @Test public void defaultFractionsHideResetOption() {
        float[] defaults = ParallelLayoutPreferences.defaultFractions(Preset.PAIR_LEFT_RIGHT.name());
        ParallelDividerPlan plan = ParallelDividerPlan.build(
                Preset.PAIR_LEFT_RIGHT, Axis.COLUMNS, Arrays.asList("a", "b"), Arrays.asList("A", "B"), defaults);
        assertNotNull(plan);
        assertFalse(plan.canResetFraction);
        assertFalse(plan.showMoreLayouts);
        assertEquals("上下布局", plan.layoutSwitches.get(0).label);

        // Any deviation persisted by ParallelLayoutPreferences (> FRACTION_EPSILON) must also offer reset.
        float[] slight = ParallelLayoutPreferences.defaultFractions(Preset.PAIR_LEFT_RIGHT.name());
        slight[Axis.COLUMNS.ordinal()] = 0.505f;
        assertFalse(ParallelLayoutPreferences.DEFAULT.withFractions(Preset.PAIR_LEFT_RIGHT.name(), slight).isDefault());
        ParallelDividerPlan slightPlan = ParallelDividerPlan.build(
                Preset.PAIR_LEFT_RIGHT, Axis.COLUMNS, Arrays.asList("a", "b"), Arrays.asList("A", "B"), slight);
        assertNotNull(slightPlan);
        assertTrue(slightPlan.canResetFraction);
    }

    @Test public void triGroupExtremeResetClearsCanResetOnSecondDivider() {
        StagePresentation presentation = new StagePresentation();
        presentation.setParallelFraction(Preset.THREE_COLUMNS, Axis.COLUMNS, 0.56f);
        float[] cur = new float[Axis.values().length];
        presentation.copyParallelFractions(Preset.THREE_COLUMNS, cur);
        ParallelDividerPlan before = ParallelDividerPlan.build(
                Preset.THREE_COLUMNS, Axis.SECOND_COLUMNS, cardsFor(3), namesFor(3), cur);
        assertNotNull(before);
        assertTrue(before.canResetFraction);

        assertTrue(presentation.resetParallelAxis(Preset.THREE_COLUMNS, Axis.SECOND_COLUMNS));
        presentation.copyParallelFractions(Preset.THREE_COLUMNS, cur);
        ParallelDividerPlan after = ParallelDividerPlan.build(
                Preset.THREE_COLUMNS, Axis.SECOND_COLUMNS, cardsFor(3), namesFor(3), cur);
        assertNotNull(after);
        assertFalse(after.canResetFraction);
    }

    private static List<String> cardsFor(int count) {
        return Arrays.asList("c0", "c1", "c2", "c3").subList(0, count);
    }

    private static List<String> namesFor(int count) {
        return Arrays.asList("App0", "App1", "App2", "App3").subList(0, count);
    }

    private static float[] customFractionsFor(Preset preset) {
        float[] f = ParallelLayoutPreferences.defaultFractions(preset.name());
        if (preset.usesTriColumns()) {
            f[Axis.COLUMNS.ordinal()] = 0.24f;
            f[Axis.SECOND_COLUMNS.ordinal()] = 0.70f;
            if (preset != Preset.THREE_COLUMNS) f[Axis.ROWS.ordinal()] = 0.34f;
        } else if (preset == Preset.FOUR_LEFT_MAIN) {
            f[Axis.COLUMNS.ordinal()] = 0.42f;
            f[Axis.TRAILING_ROWS.ordinal()] = 0.25f;
            f[Axis.SECOND_ROWS.ordinal()] = 0.72f;
        } else if (preset == Preset.FOUR_RIGHT_MAIN) {
            f[Axis.COLUMNS.ordinal()] = 0.62f;
            f[Axis.ROWS.ordinal()] = 0.26f;
            f[Axis.SECOND_ROWS.ordinal()] = 0.74f;
        } else if (preset == Preset.THREE_LEFT_MAIN) {
            f[Axis.COLUMNS.ordinal()] = 0.40f;
            f[Axis.TRAILING_ROWS.ordinal()] = 0.36f;
        } else if (preset == Preset.THREE_RIGHT_MAIN) {
            f[Axis.COLUMNS.ordinal()] = 0.60f;
            f[Axis.ROWS.ordinal()] = 0.36f;
        } else if (preset == Preset.THREE_TOP_MAIN || preset == Preset.THREE_BOTTOM_MAIN) {
            f[Axis.ROWS.ordinal()] = 0.33f;
            f[Axis.COLUMNS.ordinal()] = 0.44f;
        } else if (preset == Preset.FOUR_GRID) {
            f[Axis.COLUMNS.ordinal()] = 0.41f;
            f[Axis.ROWS.ordinal()] = 0.62f;
            f[Axis.TRAILING_ROWS.ordinal()] = 0.35f;
        } else if (preset == Preset.PAIR_LEFT_RIGHT) {
            f[Axis.COLUMNS.ordinal()] = 0.38f;
        } else if (preset == Preset.PAIR_TOP_BOTTOM) {
            f[Axis.ROWS.ordinal()] = 0.64f;
        }
        return f;
    }
}
