package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WorkspaceShortcutIconTest {
    private static WorkspaceDefinition saved(WorkspaceCard... cards) {
        return new WorkspaceDefinition("saved", "学习", Arrays.asList(cards), WorkspaceStyle.DEFAULT);
    }

    @Test public void includesSplitMembersInSavedOrderAndLeavesPublisherBadgeFree() {
        AppTarget a = new AppTarget("browser/.Main");
        AppTarget b = new AppTarget("notes/.Main");
        AppTarget c = new AppTarget("clock/.Main");
        AppTarget d = new AppTarget("calendar/.Main");
        WorkspaceCard split = new WorkspaceCard("pair", Arrays.asList(a, b), b.id);
        WorkspaceDefinition set = saved(split, WorkspaceCard.single("third", c), WorkspaceCard.single("fourth", d));
        List<AppTarget> queried = new ArrayList<>();
        assertEquals(Arrays.asList(a, b, c), WorkspaceShortcutIcon.members(set, target -> {
            queried.add(target);
            return target;
        }));
        assertEquals(Arrays.asList(a, b, c), queried);
        assertEquals(Arrays.asList(a, b), set.cards.get(0).apps);
        assertEquals(b.id, set.cards.get(0).focusedWindowId);
    }

    @Test public void skipsUnavailableEntriesAndRepeatedWindowsButKeepsClone() {
        AppTarget missing = new AppTarget("absent/.Main");
        AppTarget a = new AppTarget("notes/.Main");
        AppTarget second = new AppTarget("acf36513-48f5-405e-8879-d1f18932458a", "notes/.Alias");
        AppTarget clone = new AppTarget("notes/.Main", 10);
        AppTarget clock = new AppTarget("clock/.Main");
        WorkspaceDefinition set = saved(WorkspaceCard.single("missing", missing),
                WorkspaceCard.single("notes", a), WorkspaceCard.single("extra", second),
                WorkspaceCard.single("clone", clone), WorkspaceCard.single("clock", clock));
        assertEquals(Arrays.asList(a, clone, clock), WorkspaceShortcutIcon.members(set,
                target -> target == missing ? null : target));
        assertEquals(Collections.singletonList(missing), set.cards.get(0).apps);
    }

    @Test public void triesAnAlternateEntryIfTheFirstIconIsUnavailable() {
        AppTarget retired = new AppTarget("notes/.Old");
        AppTarget working = new AppTarget("acf36513-48f5-405e-8879-d1f18932458a", "notes/.New");
        WorkspaceDefinition set = saved(WorkspaceCard.single("old", retired), WorkspaceCard.single("new", working));
        assertEquals(Collections.singletonList(working), WorkspaceShortcutIcon.members(set,
                target -> target == retired ? null : target));
    }

    @Test public void pendingPinsAreIsolatedAndCannotOutliveDeletionOrReplacement() {
        WorkspaceShortcuts.PendingPins pins = new WorkspaceShortcuts.PendingPins();
        Object first = pins.begin("a");
        Object deleted = pins.begin("b");
        pins.cancel("b");
        assertFalse(pins.finish("b", deleted));
        assertTrue(pins.finish("a", first));
        assertFalse(pins.finish("a", first));
        Object stale = pins.begin("a");
        Object latest = pins.begin("a");
        assertFalse(pins.finish("a", stale));
        assertTrue(pins.finish("a", latest));
    }

    @Test public void emptyOrUnavailableCombinationCanUseFallback() {
        assertTrue(WorkspaceShortcutIcon.members(saved(), target -> target).isEmpty());
        WorkspaceDefinition missing = saved(WorkspaceCard.single("card", new AppTarget("absent/.Main")));
        assertTrue(WorkspaceShortcutIcon.members(missing, target -> null).isEmpty());
    }
}
