package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AppCatalogCloneTest {
    private final AppCatalog.Entry owner = entry("app", 0);
    private final AppCatalog.Entry clone = entry("app", 128);

    private static AppCatalog.Entry entry(String pkg, int user) {
        return new AppCatalog.Entry(pkg, pkg + "/.Main", pkg, pkg, user);
    }

    @Test public void failedQueryKeepsPriorClonesButUsesCurrentOwnerDirectory() {
        List<AppCatalog.Entry> entries = new ArrayList<>(List.of(owner, entry("partial", 128)));
        AppCatalog.restoreUnavailableClones(entries, List.of(entry("old", 0), clone), null);
        assertEquals(List.of(owner, clone), entries);
    }

    @Test public void partialFailureRetainsOnlyFailedProfilesAndRespectsOtherRemovals() {
        AppCatalog.Entry updated = entry("new", 129);
        List<AppCatalog.Entry> entries = new ArrayList<>(List.of(owner, updated, entry("partial", 128)));
        List<AppCatalog.Entry> old = List.of(clone, entry("old", 129), entry("removed", 130));
        AppCatalog.restoreUnavailableClones(entries, old, List.of(128));
        assertEquals(List.of(owner, updated, clone), entries);
    }

    @Test public void successfulEmptyCloneQueryDropsOldClonesAndStaysCached() {
        List<AppCatalog.Entry> entries = new ArrayList<>(List.of(owner));
        AppCatalog.restoreUnavailableClones(entries, List.of(clone), List.of());
        assertEquals(List.of(owner), entries);
        assertTrue(AppCatalog.sameClones(entries, List.of()));
    }

    @Test public void removedProfileCannotReturnThroughFailedRefresh() {
        AppCatalog.Entry sibling = entry("app", 129);
        AppCatalog.Snapshot ready = new AppCatalog.Snapshot(List.of(owner, clone, sibling), AppCatalog.State.READY, true);
        AppCatalog.Snapshot loading = ready.withoutClones();
        assertEquals(AppCatalog.State.LOADING, loading.state);
        assertEquals(List.of(owner), loading.entries);
        List<AppCatalog.Entry> entries = new ArrayList<>(List.of(owner));
        AppCatalog.restoreUnavailableClones(entries, loading.entries, null);
        assertEquals(List.of(owner), entries);
    }

    private static AppCatalog.Snapshot ready(AppCatalog.Entry... entries) {
        return new AppCatalog.Snapshot(List.of(entries), AppCatalog.State.READY, false);
    }

    @Test public void lateServiceResultCannotReplaceNewDirectoryOrCancelNewCheck() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        queries.reload(ready(owner), new Object());
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, false);
        AppCatalog.Snapshot old = ready(owner, clone);
        AppCatalog.RefreshPlan oldPlan = queries.beginRefresh(old, true, 3_000L);
        assertNotNull(oldPlan);
        assertEquals(AppCatalog.RefreshScope.OWNERS_AND_CLONES, oldPlan.scope);

        AppCatalog.Snapshot loading = queries.reload(old, new Object());
        assertEquals(List.of(owner), loading.entries);
        queries.markFullLoadFinished(queries.generation(), 3_100L, true, false);
        AppCatalog.Snapshot current = ready(owner, entry("current", 129));
        AppCatalog.RefreshPlan newPlan = queries.beginRefresh(current, true, 5_000L);
        assertNotNull(newPlan);
        assertNull(queries.finishRefresh(oldPlan, current, true, null, true, List.of(clone), 5_050L).updated);
        assertNull(queries.beginRefresh(current, true, 5_100L));
        AppCatalog.Entry updated = entry("updated", 129);
        AppCatalog.RefreshOutcome finished = queries.finishRefresh(
                newPlan, current, true, null, true, List.of(updated), 5_100L);
        assertNotNull(finished.updated);
        assertEquals(List.of(owner, updated), finished.updated.entries);
    }

    @Test public void removalInvalidatesQueuedResultEvenWhenReloadIsDeferred() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        Object service = new Object();
        queries.reload(ready(owner), service);
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, false);
        AppCatalog.Snapshot current = ready(owner, clone);
        AppCatalog.RefreshPlan queued = queries.beginRefresh(current, true, 3_000L);
        assertNotNull(queued);
        AppCatalog.Snapshot removed = queries.profileRemoved(current);
        assertEquals(List.of(owner), removed.entries);
        assertNull(queries.finishRefresh(queued, removed, true, null, true, List.of(clone), 3_050L).updated);
        assertNull(queries.beginRefresh(removed, true, 3_100L));
        assertEquals(List.of(owner), queries.reload(removed, service).entries);
        queries.markFullLoadFinished(queries.generation(), 3_200L, true, false);
        assertNotNull(queries.beginRefresh(ready(owner), true, 5_000L));
    }

    @Test public void failedCheckReleasesGateAndRetriesOnNextClonePickerOpen() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        queries.reload(ready(owner), new Object());
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, false);
        AppCatalog.Snapshot current = ready(owner);
        // Within cooldown: non-clone observer is throttled; past cooldown: non-clone refreshes owners only.
        assertNull(queries.beginRefresh(current, false, 1_500L));
        AppCatalog.RefreshPlan plan = queries.beginRefresh(current, true, 3_000L);
        assertNotNull(plan);
        assertEquals(AppCatalog.RefreshScope.OWNERS_AND_CLONES, plan.scope);
        assertNull(queries.beginRefresh(current, true, 3_050L));
        List<AppCatalog.Entry> failed = new ArrayList<>();
        AppCatalog.restoreUnavailableClones(failed, current.entries, null);
        assertTrue(AppCatalog.sameClones(current.entries, failed));
        AppCatalog.RefreshOutcome failedOutcome = queries.finishRefresh(
                plan, current, true, null, false, null, 3_100L);
        assertNull(failedOutcome.updated);

        // Immediately on next clone-picker open (still within owner cooldown), clones retry without re-querying owner.
        AppCatalog.RefreshPlan retryPlan = queries.beginRefresh(current, true, 3_200L);
        assertNotNull(retryPlan);
        assertEquals(AppCatalog.RefreshScope.CLONES_ONLY, retryPlan.scope);
        AppCatalog.RefreshOutcome recovered = queries.finishRefresh(
                retryPlan, current, false, null, true, List.of(clone), 3_250L);
        assertNotNull(recovered.updated);
        assertEquals(List.of(owner, clone), recovered.updated.entries);
    }

    @Test public void compareLaunchIdentitiesAndLabelsIgnoringOwnerAndPinyin() {
        List<AppCatalog.Entry> previous = List.of(owner, clone);
        assertTrue(AppCatalog.sameClones(previous, List.of(
                new AppCatalog.Entry(clone.name, clone.component, clone.packageName, "new index", clone.userId))));
        assertFalse(AppCatalog.sameClones(previous, List.of()));
        assertFalse(AppCatalog.sameClones(previous, List.of(entry("app", 129))));
        assertFalse(AppCatalog.sameClones(previous, List.of(
                new AppCatalog.Entry("other", clone.component, clone.packageName, "other", clone.userId))));
        assertFalse(AppCatalog.sameClones(previous, List.of(clone, entry("added", 128))));
    }
}
