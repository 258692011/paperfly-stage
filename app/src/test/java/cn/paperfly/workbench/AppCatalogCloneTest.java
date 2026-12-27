package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries();
        queries.reload(ready(owner), new Object());
        AppCatalog.Snapshot old = ready(owner, clone);
        assertTrue(queries.beginCloneRefresh(old, true));
        int oldRequest = queries.generation();

        AppCatalog.Snapshot loading = queries.reload(old, new Object());
        assertEquals(List.of(owner), loading.entries);
        AppCatalog.Snapshot current = ready(owner, entry("current", 129));
        assertTrue(queries.beginCloneRefresh(current, true));
        int newRequest = queries.generation();
        assertNull(queries.finishCloneRefresh(oldRequest, current, List.of(clone)));
        assertFalse(queries.beginCloneRefresh(current, true));
        AppCatalog.Entry updated = entry("updated", 129);
        assertEquals(List.of(owner, updated),
                queries.finishCloneRefresh(newRequest, current, List.of(updated)).entries);
    }

    @Test public void removalInvalidatesQueuedResultEvenWhenReloadIsDeferred() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries();
        Object service = new Object();
        queries.reload(ready(owner), service);
        AppCatalog.Snapshot current = ready(owner, clone);
        assertTrue(queries.beginCloneRefresh(current, true));
        int queued = queries.generation();
        AppCatalog.Snapshot removed = queries.profileRemoved(current);
        assertEquals(List.of(owner), removed.entries);
        assertNull(queries.finishCloneRefresh(queued, removed, List.of(clone)));
        assertFalse(queries.beginCloneRefresh(removed, true));
        assertEquals(List.of(owner), queries.reload(removed, service).entries);
        assertTrue(queries.beginCloneRefresh(ready(owner), true));
    }

    @Test public void failedCheckReleasesGateAndRetriesOnNextClonePickerOpen() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries();
        queries.reload(ready(owner), new Object());
        AppCatalog.Snapshot current = ready(owner);
        assertFalse(queries.beginCloneRefresh(current, false));
        assertTrue(queries.beginCloneRefresh(current, true));
        assertFalse(queries.beginCloneRefresh(current, true));
        List<AppCatalog.Entry> failed = new ArrayList<>();
        AppCatalog.restoreUnavailableClones(failed, current.entries, null);
        assertTrue(AppCatalog.sameClones(current.entries, failed));
        assertNull(queries.finishCloneRefresh(queries.generation(), current, null));

        assertTrue(queries.beginCloneRefresh(current, true));
        AppCatalog.Snapshot recovered = queries.finishCloneRefresh(queries.generation(), current, List.of(clone));
        assertEquals(List.of(owner, clone), recovered.entries);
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
