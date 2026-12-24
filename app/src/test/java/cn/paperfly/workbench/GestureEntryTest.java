package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.DraftReloadFilter;
import cn.paperfly.workbench.model.ReloadAppPolicy;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceDraft;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class GestureEntryTest {
    private final AppTarget current = new AppTarget("feed/.Launcher");
    private final AppTarget clock = new AppTarget("clock/.Launcher");
    private final WorkspaceCard previous = WorkspaceCard.single("clock", clock);
    private final CardSession session = new CardSession();

    private static WorkspaceDefinition workspace(WorkspaceCard... cards) {
        return new WorkspaceDefinition("current", "draft", Arrays.asList(cards), WorkspaceStyle.DEFAULT);
    }

    @Test public void onlyTheLatestTicketCanBeUsedAndOnlyOnce() {
        GestureEntry entry = new GestureEntry();
        String old = entry.prepare(clock.component, 1);
        String next = entry.prepare(current.component, 3);
        assertNull(entry.take(old, 4));
        assertNull(entry.take(null, 4));
        assertNull(entry.take("other/.Activity", 4));
        assertEquals(current, entry.take(next, 1200));
        assertNull(entry.take(next, 1201));
    }

    @Test public void delayedOrInterruptedLaunchDoesNotApplyToTheNextVisit() {
        GestureEntry entry = new GestureEntry();
        String ticket = entry.prepare(current.component, 20);
        assertNull(entry.take(ticket, 10021));
        assertNull(entry.take(ticket, 30));
        String retry = entry.prepare(current.component, 11000);
        assertNotEquals(ticket, retry);
        assertNull(entry.take(retry, 10999));
    }

    @Test public void desktopOrUnlaunchableSourceCancelsAnUnconsumedApp() {
        GestureEntry entry = new GestureEntry();
        String previous = entry.prepare(current.component, 1);
        assertNull(entry.prepare(null, 2));
        assertNull(entry.take(previous, 3));
    }

    @Test public void gestureAddsTheCurrentAppAfterEachStartupPolicy() {
        WorkspaceDefinition original = workspace(previous);
        for (ReloadAppPolicy policy : ReloadAppPolicy.values()) {
            WorkspaceDraft draft = new WorkspaceDraft(DraftReloadFilter.apply(original, policy,
                    Collections.singleton(DraftReloadFilter.appKey(clock))));
            session.bind(draft);
            session.preparePrimary(current);
            WorkspaceDefinition opened = draft.snapshot();
            assertEquals(current.id, opened.cards.get(0).focusedWindowId);
            if (policy == ReloadAppPolicy.START_EMPTY) assertEquals(1, opened.cards.size());
            else assertSame(previous, opened.cards.get(1));
            session.preparePrimary(current);
            assertSame(opened, draft.snapshot());
        }
        assertEquals(Collections.singletonList(previous), original.cards);
    }

    @Test public void existingSplitMovesAsOneAndFocusesItsOriginalMemberBeforeLoading() {
        AppTarget alias = new AppTarget("feed/.PreviousIcon");
        AppTarget notes = new AppTarget("notes/.Main");
        WorkspaceCard group = new WorkspaceCard("split", Arrays.asList(notes, alias), notes.id)
                .withSplit(Arrays.asList(.25f, .75f), 2);
        WorkspaceCard other = WorkspaceCard.single("offline", new AppTarget("offline/.Unavailable"));
        WorkspaceDefinition saved = workspace(previous, other, group);
        WorkspaceDraft draft = new WorkspaceDraft(saved);
        session.bind(draft);
        session.preparePrimary(current);
        session.add(1, notes);
        session.add(2, alias);
        session.add(3, clock);
        assertEquals(2, session.primary());
        assertSame(session.card(1), session.card(2));
        assertEquals(group.id, session.card(2).id);
        assertEquals(group.apps, session.card(2).apps);
        assertEquals(group.paneWeights, session.card(2).paneWeights);
        assertEquals(group.placements, session.card(2).placements);
        assertEquals(2, session.card(2).axis);
        assertSame(other, draft.snapshot().cards.get(1));
        assertSame(previous, draft.snapshot().cards.get(2));
        assertSame(previous, saved.cards.get(0));
        assertEquals(notes.id, saved.cards.get(2).focusedWindowId);
    }

    @Test public void cloneIsNotTheSourceAndTheDefaultWindowWinsOverAnExtraInstance() {
        AppTarget clone = new AppTarget(current.component, 999);
        AppTarget extra = new AppTarget("00000000-0000-0000-0000-000000000001", current.component);
        WorkspaceCard cloned = WorkspaceCard.single("clone", clone);
        WorkspaceDraft draft = new WorkspaceDraft(workspace(cloned));
        session.bind(draft);
        session.preparePrimary(current);
        assertEquals(current.id, draft.snapshot().cards.get(0).focusedWindowId);
        assertSame(cloned, draft.snapshot().cards.get(1));
        WorkspaceCard secondary = WorkspaceCard.single("extra", extra);
        draft.replace(workspace(cloned, secondary, WorkspaceCard.single("default", current)));
        assertSame(current, session.entryMember(new AppTarget("feed/.NewIcon")));
        draft.replace(workspace(cloned, secondary));
        assertSame(extra, session.entryMember(current));
    }
}
