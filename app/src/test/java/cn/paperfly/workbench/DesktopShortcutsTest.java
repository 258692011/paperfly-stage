package cn.paperfly.workbench;

import cn.paperfly.workbench.DesktopShortcutLayer.GridSize;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.DesktopShortcuts;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class DesktopShortcutsTest {
    @Test public void emptyMeasurementsDoNotSeedASinglePixelGrid() {
        assertNull(GridSize.measure(null, 0, 240, 86, 84));
        assertNull(GridSize.measure(null, 80, -1, 86, 84));
        assertNull(GridSize.measure(null, 80, 240, 0, 0));
        assertEquals(new GridSize(1, 3, 80, 80), GridSize.measure(null, 80, 240, 86, 84));
    }

    @Test public void remeasureUpdatesCellDimensionsEvenWithTheSameRowsAndColumns() {
        GridSize tiny = GridSize.measure(null, 1, 3, 86, 84);
        GridSize wider = GridSize.measure(tiny, 78, 3, 86, 84);
        assertEquals(new GridSize(1, 3, 78, 1), wider);
        GridSize taller = GridSize.measure(wider, 78, 201, 86, 84);
        assertEquals(new GridSize(1, 3, 78, 67), taller);
        assertSame(taller, GridSize.measure(taller, 78, 202, 86, 84));
        GridSize normal = GridSize.measure(taller, 168, 270, 86, 84);
        assertEquals(new GridSize(1, 3, 86, 84), normal);
        assertSame(normal, GridSize.measure(normal, 160, 300, 86, 84));
    }

    @Test public void hidingAddUsesLastCellAndStillAllowsAddingFromMenu() {
        AppTarget c = new AppTarget("c/.Main"), d = new AppTarget("d/.Main");
        DesktopShortcuts full = initial.new Grid(3, 1).add(Collections.singletonList(c));
        assertEquals(2, full.new Grid(3, 1).pageCount);
        DesktopShortcuts.Grid hidden = full.new Grid(3, 1, false);
        assertEquals(1, hidden.pageCount);
        assertEquals(c, hidden.at(2).app);
        DesktopShortcuts more = hidden.add(Collections.singletonList(d));
        assertEquals(4, more.pins.size());
        assertEquals(2, more.new Grid(3, 1, false).pageCount);
        assertEquals(d, more.new Grid(3, 1, false).at(3).app);
    }

    private final AppTarget a = new AppTarget("a/.Main"), b = new AppTarget("b/.Main");
    private final DesktopShortcuts initial = DesktopShortcuts.EMPTY.new Grid(6, 3).add(Arrays.asList(a, b));

    @Test public void rotateAndReturnPreservesPositionsAndGaps() {
        DesktopShortcuts moved = initial.new Grid(6, 3).move(0, 16);
        assertEquals(a, moved.new Grid(3, 6).at(0).app);
        assertEquals(a, moved.new Grid(6, 3).at(16).app);
        assertEquals(b, moved.new Grid(3, 6).at(1).app);
        assertEquals(2, moved.new Grid(3, 6).addCell);
        DesktopShortcuts swapped = moved.new Grid(3, 6).move(0, 1);
        assertEquals(a, swapped.new Grid(3, 6).at(1).app);
        assertEquals(b, swapped.new Grid(3, 6).at(0).app);
        assertEquals(0, swapped.remove(swapped.pins.get(1)).new Grid(3, 6).addCell);
    }

    @Test public void menuResolvesLivePinAfterReflowWithoutConfusingClonesOrAliases() {
        AppTarget clone = new AppTarget("a/.Main", 10);
        DesktopShortcuts pinned = initial.new Grid(6, 3).add(Collections.singletonList(clone));
        AppTarget target = pinned.new Grid(6, 3).at(2).app;
        DesktopShortcuts moved = pinned.new Grid(3, 6).move(2, 7);
        assertSame(moved.new Grid(3, 6).at(7), moved.find(target));
        assertEquals(clone, moved.find(new AppTarget("a/.NewIcon", 10)).app);
        DesktopShortcuts removed = moved.remove(moved.find(target));
        assertNull(removed.find(target));
        assertEquals(a, removed.find(a).app);
    }

    @Test public void overflowAlwaysKeepsAnAddCellAndAllAppsReachable() {
        DesktopShortcuts more = initial.new Grid(2, 2).add(Arrays.asList(new AppTarget("c/.Main"),
                new AppTarget("d/.Main"), new AppTarget("e/.Main"), new AppTarget("f/.Main")));
        DesktopShortcuts.Grid grid = more.new Grid(2, 2);
        assertEquals(3, grid.pageCount);
        assertEquals(6, grid.addCell);
        for (int i = 0; i < 6; i++) assertSame(more.pins.get(i), grid.at(i));
        assertSame(more, grid.add(Collections.singletonList(new AppTarget("a/.Alias"))));
        assertEquals(a, grid.move(0, 5).new Grid(2, 2).at(5).app);
    }
}
