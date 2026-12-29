package cn.paperfly.workbench;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AppCatalogAutoRecoveryTest {
    private static AppCatalog.Entry owner(String pkg, String label, String romanized) {
        return new AppCatalog.Entry(label, pkg + "/.Main", pkg, romanized, 0);
    }

    private static AppCatalog.Entry cloneEntry(String pkg, String label, String romanized, int userId) {
        return new AppCatalog.Entry(label, pkg + "/.Main", pkg, romanized, userId);
    }

    private static AppCatalog.Snapshot ready(AppCatalog.Entry... entries) {
        return new AppCatalog.Snapshot(List.of(entries), AppCatalog.State.READY, false);
    }

    @Test public void partialFirstOwnerLoadRecoversOnReopenWithIncrementalIndexing() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        AppCatalog.Entry firstIndexed = owner("com.one", "微信", "WEI XIN");
        queries.reload(new AppCatalog.Snapshot(List.of(), AppCatalog.State.LOADING, false), null);
        queries.markFullLoadFinished(queries.generation(), 1_000L, false, false);
        AppCatalog.Snapshot partial = ready(firstIndexed);

        // Reopen past cooldown triggers owner-only background refresh (no service connected).
        AppCatalog.RefreshPlan plan = queries.beginRefresh(partial, true, 2_600L);
        assertNotNull(plan);
        assertEquals(AppCatalog.RefreshScope.OWNERS_ONLY, plan.scope);

        List<AppCatalog.Entry> freshRaw = List.of(
                owner("com.one", "微信", "微信"),
                owner("com.two", "哔哩哔哩", "哔哩哔哩"),
                owner("com.three", "浏览器", "浏览器"));
        assertFalse(AppCatalog.sameEntries(partial.entries, freshRaw, false));

        AtomicInteger indexedCount = new AtomicInteger();
        List<AppCatalog.Entry> merged = AppCatalog.mergeIndexed(partial.entries, freshRaw, false, raw -> {
            indexedCount.incrementAndGet();
            return new AppCatalog.Entry(raw.name, raw.component, raw.packageName, "PINYIN_" + raw.packageName, raw.userId);
        });
        assertNotNull(merged);
        // Existing entry reused without re-indexing; only the 2 newly recovered entries are indexed.
        assertEquals(2, indexedCount.get());
        assertSame(firstIndexed, merged.get(0));
        assertEquals("PINYIN_COM.TWO", merged.get(1).nameKey);
        assertEquals("PINYIN_COM.THREE", merged.get(2).nameKey);

        AppCatalog.RefreshOutcome outcome = queries.finishRefresh(plan, partial, true, merged, false, null, 2_650L);
        assertNotNull(outcome.updated);
        assertEquals(AppCatalog.State.READY, outcome.updated.state);
        assertFalse(outcome.updated.indexing);
        assertEquals(3, outcome.updated.entries.size());
    }

    @Test public void unchangedReorderedOwnerDirectorySkipsReindexAndPublish() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        AppCatalog.Entry b = owner("com.b", "Beta", "BETA");
        queries.reload(ready(), null);
        queries.markFullLoadFinished(queries.generation(), 1_000L, false, false);
        AppCatalog.Snapshot current = ready(a, b);
        int genBefore = queries.generation();

        AppCatalog.RefreshPlan plan = queries.beginRefresh(current, false, 3_000L);
        assertNotNull(plan);

        // System returned the exact same apps in reverse order.
        List<AppCatalog.Entry> freshReordered = List.of(
                owner("com.b", "Beta", "raw-b"),
                owner("com.a", "Alpha", "raw-a"));
        assertTrue(AppCatalog.sameEntries(current.entries, freshReordered, false));

        AppCatalog.RefreshOutcome outcome = queries.finishRefresh(plan, current, true, null, false, null, 3_040L);
        assertNull(outcome.updated);
        assertEquals(genBefore, queries.generation());
    }

    @Test public void throttleBlocksRapidBurstAndReportsRemainingCooldown() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        queries.reload(ready(), null);
        queries.markFullLoadFinished(queries.generation(), 1_000L, false, false);
        AppCatalog.Snapshot current = ready(a);

        assertNull(queries.beginRefresh(current, false, 1_200L));
        assertEquals(1_300L, queries.remainingOwnerCooldownMs(current, 1_200L));
        assertNull(queries.beginRefresh(current, false, 2_499L));
        assertEquals(1L, queries.remainingOwnerCooldownMs(current, 2_499L));

        assertEquals(0L, queries.remainingOwnerCooldownMs(current, 2_500L));
        AppCatalog.RefreshPlan plan = queries.beginRefresh(current, false, 2_500L);
        assertNotNull(plan);
        // While owner refresh is in flight, no second refresh starts and no cooldown timer is needed.
        assertNull(queries.beginRefresh(current, false, 2_600L));
        assertEquals(0L, queries.remainingOwnerCooldownMs(current, 2_600L));
    }

    @Test public void failedOwnerRefreshPreservesCacheAndAllowsImmediateRetry() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        AppCatalog.Entry b = owner("com.b", "Beta", "BETA");
        queries.reload(ready(), null);
        queries.markFullLoadFinished(queries.generation(), 1_000L, false, false);
        AppCatalog.Snapshot current = ready(a);

        AppCatalog.RefreshPlan first = queries.beginRefresh(current, false, 3_000L);
        assertNotNull(first);
        AppCatalog.RefreshOutcome failed = queries.finishRefresh(first, current, false, null, false, null, 3_020L);
        assertNull(failed.updated);

        // Cooldown is cleared on failure so next opportunity retries immediately.
        assertEquals(0L, queries.remainingOwnerCooldownMs(current, 3_030L));
        AppCatalog.RefreshPlan retry = queries.beginRefresh(current, false, 3_030L);
        assertNotNull(retry);
        AppCatalog.RefreshOutcome recovered = queries.finishRefresh(
                retry, current, true, List.of(a, b), false, null, 3_060L);
        assertNotNull(recovered.updated);
        assertEquals(List.of(a, b), recovered.updated.entries);
    }

    @Test public void uninstalledOrDisabledAppsAreRemovedWithoutReindexingSurvivors() {
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        AppCatalog.Entry b = owner("com.b", "Beta", "BETA");
        AppCatalog.Entry c = owner("com.c", "Gamma", "GAMMA");
        List<AppCatalog.Entry> previous = List.of(a, b, c);
        List<AppCatalog.Entry> freshWithoutB = List.of(
                owner("com.a", "Alpha", "Alpha"),
                owner("com.c", "Gamma", "Gamma"));
        assertFalse(AppCatalog.sameEntries(previous, freshWithoutB, false));

        AtomicInteger indexedCount = new AtomicInteger();
        List<AppCatalog.Entry> merged = AppCatalog.mergeIndexed(previous, freshWithoutB, false, raw -> {
            indexedCount.incrementAndGet();
            return raw;
        });
        assertEquals(0, indexedCount.get());
        assertEquals(List.of(a, c), merged);
        assertSame(a, merged.get(0));
        assertSame(c, merged.get(1));
    }

    @Test public void authoritativeEmptyOwnerResultDropsStaleOwnersWithoutFabricating() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        queries.reload(ready(), null);
        queries.markFullLoadFinished(queries.generation(), 1_000L, false, false);
        AppCatalog.Snapshot current = ready(a);

        AppCatalog.RefreshPlan plan = queries.beginRefresh(current, false, 3_000L);
        assertNotNull(plan);
        assertFalse(AppCatalog.sameEntries(current.entries, List.of(), false));

        AppCatalog.RefreshOutcome outcome = queries.finishRefresh(plan, current, true, List.of(), false, null, 3_050L);
        assertNotNull(outcome.updated);
        assertTrue(outcome.updated.entries.isEmpty());
    }

    @Test public void nonCloneObserverPreservesClonesAndTriggersFollowUpWhenClonePickerOpens() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        Object service = new Object();
        AppCatalog.Entry owner1 = owner("com.a", "Alpha", "ALPHA");
        AppCatalog.Entry owner2 = owner("com.b", "Beta", "BETA");
        AppCatalog.Entry clone1 = cloneEntry("com.a", "Alpha · 分身", "ALPHA", 128);
        queries.reload(ready(), service);
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, false);
        AppCatalog.Snapshot current = ready(owner1, clone1);

        // Non-clone observer starts OWNERS_ONLY refresh.
        AppCatalog.RefreshPlan ownerPlan = queries.beginRefresh(current, false, 3_000L);
        assertNotNull(ownerPlan);
        assertEquals(AppCatalog.RefreshScope.OWNERS_ONLY, ownerPlan.scope);

        // Clone-capable picker opens while owner-only refresh is in flight.
        assertNull(queries.beginRefresh(current, true, 3_010L));

        AppCatalog.RefreshOutcome ownerDone = queries.finishRefresh(
                ownerPlan, current, true, List.of(owner1, owner2), false, null, 3_050L);
        assertNotNull(ownerDone.updated);
        // Existing clone preserved untouched alongside recovered owners.
        assertEquals(List.of(owner1, owner2, clone1), ownerDone.updated.entries);
        assertTrue(ownerDone.followUpClones);

        // Follow-up checks clones ONLY because owners were just refreshed.
        AppCatalog.RefreshPlan cloneFollowUp = queries.beginRefresh(ownerDone.updated, true, 3_060L);
        assertNotNull(cloneFollowUp);
        assertEquals(AppCatalog.RefreshScope.CLONES_ONLY, cloneFollowUp.scope);
    }

    @Test public void ownerRecoverySucceedsEvenWhenCloneQueryFailsInCombinedRefresh() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        Object service = new Object();
        AppCatalog.Entry owner1 = owner("com.a", "Alpha", "ALPHA");
        AppCatalog.Entry owner2 = owner("com.b", "Beta", "BETA");
        AppCatalog.Entry clone1 = cloneEntry("com.a", "Alpha · 分身", "ALPHA", 128);
        queries.reload(ready(), service);
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, false);
        AppCatalog.Snapshot current = ready(owner1, clone1);

        AppCatalog.RefreshPlan plan = queries.beginRefresh(current, true, 3_000L);
        assertNotNull(plan);
        assertEquals(AppCatalog.RefreshScope.OWNERS_AND_CLONES, plan.scope);

        // Clone query failed -> restoreUnavailableClones keeps clone1, so changedClones is null.
        List<AppCatalog.Entry> clones = new ArrayList<>();
        AppCatalog.restoreUnavailableClones(clones, current.entries, null);
        assertTrue(AppCatalog.sameEntries(current.entries, clones, true));

        AppCatalog.RefreshOutcome outcome = queries.finishRefresh(
                plan, current, true, List.of(owner1, owner2), false, null, 3_050L);
        assertNotNull(outcome.updated);
        assertEquals(List.of(owner1, owner2, clone1), outcome.updated.entries);

        // Immediate next clone picker open retries clones ONLY.
        AppCatalog.RefreshPlan cloneRetry = queries.beginRefresh(outcome.updated, true, 3_100L);
        assertNotNull(cloneRetry);
        assertEquals(AppCatalog.RefreshScope.CLONES_ONLY, cloneRetry.scope);
    }

    @Test public void indexingInFlightBlocksBackgroundRefresh() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        queries.reload(ready(), null);
        queries.markFullLoadFinished(queries.generation(), 1_000L, false, false);
        AppCatalog.Snapshot indexing = new AppCatalog.Snapshot(List.of(a), AppCatalog.State.READY, true);

        assertNull(queries.beginRefresh(indexing, false, 5_000L));
        assertEquals(0L, queries.remainingOwnerCooldownMs(indexing, 5_000L));
    }

    @Test public void renamedEntryReindexesOnlyRenamedAppAndReportsChangedKeys() {
        AppCatalog.Entry a = owner("com.a", "Alpha", "ALPHA");
        AppCatalog.Entry b = owner("com.b", "Old Name", "OLD NAME");
        AppCatalog.Entry bRenamed = owner("com.b", "New Name", "New Name");
        AppCatalog.Entry cAdded = owner("com.c", "Gamma", "Gamma");

        List<AppCatalog.Entry> previous = List.of(a, b);
        List<AppCatalog.Entry> fresh = List.of(owner("com.a", "Alpha", "Alpha"), bRenamed, cAdded);
        assertFalse(AppCatalog.sameEntries(previous, fresh, false));

        AtomicInteger indexedCount = new AtomicInteger();
        List<AppCatalog.Entry> merged = AppCatalog.mergeIndexed(previous, fresh, false, raw -> {
            indexedCount.incrementAndGet();
            return new AppCatalog.Entry(raw.name, raw.component, raw.packageName, "IDX_" + raw.name, raw.userId);
        });
        assertEquals(2, indexedCount.get());
        assertSame(a, merged.get(0));
        assertEquals("IDX_NEW NAME", merged.get(1).nameKey);
        assertEquals("IDX_GAMMA", merged.get(2).nameKey);

        Set<String> changedKeys = AppCatalog.changedOrAddedKeys(previous, merged);
        assertEquals(Set.of(bRenamed.key, cAdded.key), changedKeys);
    }

    @Test public void clonesOnlyRefreshDoesNotSwallowOwnerCooldownAndQueuesDueOwnerFollowUp() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        Object service = new Object();
        AppCatalog.Entry partialOwner = owner("com.one", "One", "ONE");
        AppCatalog.Entry recoveredOwner = owner("com.two", "Two", "TWO");
        // Initial load returned partial owner and failed clone query at t=1000.
        queries.reload(ready(), service);
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, true);
        AppCatalog.Snapshot current = ready(partialOwner);

        // At t=1400 (inside owner cooldown), zero-match search triggers CLONES_ONLY, NOT owner refresh.
        AppCatalog.RefreshPlan clonePlan = queries.beginRefresh(current, true, 1_400L);
        assertNotNull(clonePlan);
        assertEquals(AppCatalog.RefreshScope.CLONES_ONLY, clonePlan.scope);
        assertFalse(clonePlan.refreshOwners());
        // Remaining owner cooldown is still 1100ms so AppPanel schedules its single deferred owner recovery.
        assertEquals(1_100L, queries.remainingOwnerCooldownMs(current, 1_400L));

        // Scenario A: CLONES_ONLY is STILL in flight when owner cooldown expires at t=2500.
        assertNull(queries.beginRefresh(current, true, 2_500L));
        // Pending owner follow-up is now recorded, so no second timer is needed.
        assertEquals(0L, queries.remainingOwnerCooldownMs(current, 2_500L));

        // When CLONES_ONLY finishes at t=2600, finishRefresh requests followUpOwners (and not followUpClones).
        AppCatalog.RefreshOutcome cloneDone = queries.finishRefresh(
                clonePlan, current, false, null, true, null, 2_600L);
        assertNull(cloneDone.updated);
        assertTrue(cloneDone.followUpOwners);
        assertFalse(cloneDone.followUpClones);

        // Follow-up runs OWNERS_ONLY exactly once and recovers the missing owner app.
        AppCatalog.RefreshPlan ownerFollowUp = queries.beginRefresh(current, false, 2_600L);
        assertNotNull(ownerFollowUp);
        assertEquals(AppCatalog.RefreshScope.OWNERS_ONLY, ownerFollowUp.scope);
        AppCatalog.RefreshOutcome ownerDone = queries.finishRefresh(
                ownerFollowUp, current, true, List.of(partialOwner, recoveredOwner), false, null, 2_640L);
        assertNotNull(ownerDone.updated);
        assertEquals(List.of(partialOwner, recoveredOwner), ownerDone.updated.entries);
        assertFalse(ownerDone.followUpOwners);
        assertFalse(ownerDone.followUpClones);
        // No further immediate refresh after recovery completes.
        assertNull(queries.beginRefresh(ownerDone.updated, true, 2_700L));
    }

    @Test public void clonesOnlyCompletingBeforeCooldownStillAllowsDeferredOwnerRefresh() {
        AppCatalog.DirectoryQueries queries = new AppCatalog.DirectoryQueries(1_500L);
        Object service = new Object();
        AppCatalog.Entry partialOwner = owner("com.one", "One", "ONE");
        AppCatalog.Entry recoveredOwner = owner("com.two", "Two", "TWO");
        queries.reload(ready(), service);
        queries.markFullLoadFinished(queries.generation(), 1_000L, true, true);
        AppCatalog.Snapshot current = ready(partialOwner);

        // At t=1400, CLONES_ONLY starts and finishes at t=1450 while owner is still in cooldown.
        AppCatalog.RefreshPlan clonePlan = queries.beginRefresh(current, true, 1_400L);
        assertNotNull(clonePlan);
        assertEquals(AppCatalog.RefreshScope.CLONES_ONLY, clonePlan.scope);
        assertEquals(1_100L, queries.remainingOwnerCooldownMs(current, 1_400L));
        AppCatalog.RefreshOutcome cloneDone = queries.finishRefresh(
                clonePlan, current, false, null, true, null, 1_450L);
        assertFalse(cloneDone.followUpOwners);
        assertEquals(1_050L, queries.remainingOwnerCooldownMs(current, 1_450L));

        // At t=2500 (when deferred searchRecovery fires), owner refresh starts cleanly (clones still in cooldown).
        AppCatalog.RefreshPlan ownerPlan = queries.beginRefresh(current, true, 2_500L);
        assertNotNull(ownerPlan);
        assertEquals(AppCatalog.RefreshScope.OWNERS_ONLY, ownerPlan.scope);
        AppCatalog.RefreshOutcome ownerDone = queries.finishRefresh(
                ownerPlan, current, true, List.of(partialOwner, recoveredOwner), false, null, 2_550L);
        assertNotNull(ownerDone.updated);
        assertEquals(List.of(partialOwner, recoveredOwner), ownerDone.updated.entries);
    }

    @Test public void inFlightIconTaskForRecoveredAppIsInvalidatedAndRejectedWhenLate() {
        java.util.Map<String, Integer> pending = new java.util.HashMap<>();
        String key = "0:com.recovered/.Main";
        int staleTaskId = 7;
        pending.put(key, staleTaskId);
        boolean[] cacheRemoved = {false};

        // Directory recovers while task 7 is still in flight (not yet in icons cache -> cachedMissing=false).
        assertTrue(AppCatalog.evictUnavailableIconKey(key, false, pending, () -> cacheRemoved[0] = true));
        assertFalse(cacheRemoved[0]);
        assertFalse(pending.containsKey(key));

        // Stale task 7 completes late -> rejected, cannot write null/MISSING bitmap into cache.
        assertFalse(AppCatalog.acceptCompletedIconTask(1, 1, staleTaskId, key, pending));

        // Fresh icon task 8 started after directory recovery succeeds cleanly.
        int freshTaskId = 8;
        pending.put(key, freshTaskId);
        assertFalse(AppCatalog.acceptCompletedIconTask(1, 1, staleTaskId, key, pending));
        assertTrue(AppCatalog.acceptCompletedIconTask(1, 1, freshTaskId, key, pending));
        assertFalse(pending.containsKey(key));

        // Valid cached icon with no pending task is NOT evicted.
        assertFalse(AppCatalog.evictUnavailableIconKey(key, false, pending, () -> cacheRemoved[0] = true));
        assertFalse(cacheRemoved[0]);
    }
}
