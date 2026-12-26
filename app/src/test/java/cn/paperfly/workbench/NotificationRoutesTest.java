package cn.paperfly.workbench;

import cn.paperfly.workbench.NotificationRoutes.Route;
import cn.paperfly.workbench.NotificationRoutes.Window;
import cn.paperfly.workbench.model.NotificationTargets;
import cn.paperfly.workbench.model.NotificationTargets.Target;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class NotificationRoutesTest {
    private final Target owner = new Target("example.chat", 0);
    private final Target clone = new Target("example.chat", 10);
    private final Window first = new Window(0, 3, "Chat");
    private final Window second = new Window(1, 4, "Chat");
    private final NotificationRoutes routes = new NotificationRoutes();

    @Test public void optInIsIndependentForOwnerCloneAndOtherPackages() {
        NotificationTargets choices = NotificationTargets.NONE.with(owner, true);
        assertNull(NotificationTargets.NONE.find("example.chat", 0));
        assertEquals(owner, choices.find("example.chat", 0));
        assertNull(choices.find("example.chat", 10));
        assertNull(choices.find("another.chat", 0));
        choices = choices.with(clone, true).with(owner, false);
        assertNull(choices.find("example.chat", 0));
        assertEquals(clone, choices.find("example.chat", 10));
        assertThrows(UnsupportedOperationException.class, () -> NotificationTargets.NONE.enabled().add(clone));
    }

    @Test public void newerMessageInvalidatesOldClickAndLateDismissCannotRemoveReplacement() {
        Route old = routes.offer(owner, first, "same", 10);
        Route next = routes.offer(owner, first, "same", 11);
        assertNull(routes.find(old.token()));
        assertFalse(routes.remove(old));
        assertSame(next, routes.find(next.token()));
        assertTrue(routes.remove(next));
        assertFalse(routes.remove(next));
        assertNull(routes.find(next.token()));
    }

    @Test public void dismissalAndSessionEndOnlyCancelLiveEntries() {
        routes.offer(owner, first, "old", 4);
        Route main = routes.offer(owner, first, "new", 5);
        Route other = routes.offer(clone, second, "other", 5);
        List<Route> removed = new ArrayList<>();
        routes.withdraw(route -> route.key().equals("old"), removed::add);
        assertTrue(removed.isEmpty());
        routes.withdraw(route -> route.target().equals(owner), removed::add);
        assertEquals(1, removed.size());
        assertSame(main, removed.get(0));
        assertNull(routes.find(main.token()));
        assertSame(other, routes.find(other.token()));
        routes.withdraw(route -> true, removed::add);
        assertEquals(2, removed.size());
        assertTrue(routes.isEmpty());
    }

    @Test public void deliveryWaitsForSelectionAndMatchingFocusAndResolvesOnlyOnce() {
        Route route = routes.offer(owner, first, "source", 1);
        NotificationRoutes.Opening opening = new NotificationRoutes.Opening(route);
        assertFalse(opening.beginResolve(0, 3));
        assertTrue(opening.beginSelection());
        assertFalse(opening.beginSelection());
        assertFalse(opening.beginResolve(0, 3));
        opening.selected();
        assertFalse(opening.beginResolve(1, 3));
        assertFalse(opening.beginResolve(0, 4));
        assertTrue(opening.beginResolve(0, 3));
        opening.selected();
        assertFalse(opening.beginResolve(0, 3));
        assertFalse(opening.beginSelection());
    }

    @Test public void displayChangeOrFailureWithdrawsOnlyTheAffectedShortcut() {
        Route main = routes.offer(owner, first, "owner", 4);
        Route other = routes.offer(clone, second, "clone", 5);
        List<Route> cancelled = new ArrayList<>();
        Window replacement = new Window(first.id(), 8, first.name());
        routes.withdraw(route -> !route.matches(route.target().equals(owner) ? replacement : second), cancelled::add);
        assertEquals(Collections.singletonList(main), cancelled);
        assertNull(routes.find(main.token()));
        assertSame(other, routes.find(other.token()));
        routes.withdraw(route -> !route.matches(null), cancelled::add);
        assertEquals(2, cancelled.size());
        assertTrue(routes.isEmpty());
    }

    @Test public void recreatedWindowOrReallocatedDisplayCannotInheritClick() {
        Route route = routes.offer(owner, first, "source", 1);
        assertTrue(route.matches(new Window(0, 3, "New name")));
        assertFalse(route.matches(new Window(1, 3, "Chat")));
        assertFalse(route.matches(new Window(0, 5, "Chat")));
        assertFalse(route.matches(null));
    }

    @Test public void interruptedSelectionCanRetryBoundedAndHostPausePreservesWaiting() {
        Route route = routes.offer(owner, first, "source", 1);
        NotificationRoutes.Opening opening = new NotificationRoutes.Opening(route);
        assertTrue(opening.isWaitingForHost());
        // Pausing while waiting does not consume retry budget.
        assertTrue(opening.onHostPaused());
        assertTrue(opening.onHostPaused());
        assertTrue(opening.isWaitingForHost());

        assertTrue(opening.beginSelection());
        assertFalse(opening.isWaitingForHost());
        assertTrue(opening.onHostPaused());
        assertTrue(opening.isWaitingForHost());

        // Second interruption still retries; third exhausts retry bound.
        assertTrue(opening.beginSelection());
        assertTrue(opening.resetSelection());
        assertTrue(opening.beginSelection());
        assertFalse(opening.resetSelection());
        assertFalse(opening.onHostPaused());

        // Once selected/resolving, resetSelection is a no-op and does not allow double resolve.
        NotificationRoutes.Opening settled = new NotificationRoutes.Opening(route);
        assertTrue(settled.beginSelection());
        settled.selected();
        assertFalse(settled.resetSelection());
        assertTrue(settled.onHostPaused());
        assertTrue(settled.beginResolve(0, 3));
        assertFalse(settled.resetSelection());
    }

    @Test public void prefetchCancelAfterCompletionReleasesCacheAndAllowsFreshRetry() {
        Route route = routes.offer(owner, first, "source", 1);
        NotificationRoutes.PrefetchStore<String> store = new NotificationRoutes.PrefetchStore<>();
        NotificationRoutes.PrefetchStore.Ticket<String> firstTicket = store.begin(route);
        assertNotNull(firstTicket);
        assertNull(store.begin(route));
        store.complete(firstTicket, "intent-v1", r -> routes.find(r.token()) == r, routes::remove);
        assertFalse(store.isEmpty());

        // Cancelling the opening drops the cached prefetch but keeps the route alive.
        store.cancel(route);
        assertTrue(store.isEmpty());
        assertSame(route, routes.find(route.token()));

        // A second tap on the same shortcut performs a fresh prefetch and resolves cleanly.
        NotificationRoutes.PrefetchStore.Ticket<String> secondTicket = store.begin(route);
        assertNotNull(secondTicket);
        assertNotSame(firstTicket, secondTicket);
        store.complete(secondTicket, "intent-v2", r -> routes.find(r.token()) == r, routes::remove);
        List<String> delivered = new ArrayList<>();
        assertTrue(store.resolve(route, delivered::add, routes::remove));
        assertEquals(Collections.singletonList("intent-v2"), delivered);
        assertTrue(store.isEmpty());
        assertNull(routes.find(route.token()));
    }

    @Test public void prefetchCancelInFlightDiscardsLateCompletionAndNotifiesWaiter() {
        Route route = routes.offer(owner, first, "source", 1);
        NotificationRoutes.PrefetchStore<String> store = new NotificationRoutes.PrefetchStore<>();
        NotificationRoutes.PrefetchStore.Ticket<String> ticket = store.begin(route);
        assertNotNull(ticket);
        List<String> delivered = new ArrayList<>();
        assertTrue(store.resolve(route, delivered::add, routes::remove));
        assertTrue(delivered.isEmpty());

        store.cancel(route);
        assertEquals(Collections.singletonList((String) null), delivered);
        assertTrue(store.isEmpty());
        assertSame(route, routes.find(route.token()));

        // Late IO completion from the cancelled ticket must not repopulate the cache or deliver again.
        store.complete(ticket, "stale-intent", r -> routes.find(r.token()) == r, routes::remove);
        assertTrue(store.isEmpty());
        assertEquals(1, delivered.size());
        assertSame(route, routes.find(route.token()));
    }

    @Test public void prefetchInFlightCompletionDeliversToWaiterAndConsumesRouteOnce() {
        Route route = routes.offer(owner, first, "source", 1);
        NotificationRoutes.PrefetchStore<String> store = new NotificationRoutes.PrefetchStore<>();
        NotificationRoutes.PrefetchStore.Ticket<String> ticket = store.begin(route);
        List<String> delivered = new ArrayList<>();
        assertTrue(store.resolve(route, delivered::add, routes::remove));
        store.complete(ticket, "live-intent", r -> routes.find(r.token()) == r, routes::remove);
        assertEquals(Collections.singletonList("live-intent"), delivered);
        assertTrue(store.isEmpty());
        assertNull(routes.find(route.token()));
        assertFalse(store.resolve(route, delivered::add, routes::remove));
    }

    @Test public void consecutiveOpeningsForSameWindowRemainDistinctByIdentity() {
        Route firstRoute = routes.offer(owner, first, "source", 1);
        NotificationRoutes.Opening firstOpening = new NotificationRoutes.Opening(firstRoute);
        Route secondRoute = routes.offer(owner, first, "source", 2);
        NotificationRoutes.Opening secondOpening = new NotificationRoutes.Opening(secondRoute);
        assertNotSame(firstOpening, secondOpening);
        assertEquals(firstOpening.route.window().id(), secondOpening.route.window().id());
        assertNotEquals(firstOpening.route.token(), secondOpening.route.token());
    }

    @Test public void sameOpeningRetryInvalidatesStaleAttemptGeneration() {
        Route route = routes.offer(owner, first, "source", 1);
        NotificationRoutes.Opening opening = new NotificationRoutes.Opening(route);
        assertFalse(opening.matchesSelectionAttempt(0));
        assertTrue(opening.beginSelection());
        int firstAttempt = opening.selectionAttempt();
        assertTrue(opening.matchesSelectionAttempt(firstAttempt));

        // Retry on the same Opening advances attempt generation so late callbacks from attempt 1 cannot cancel attempt 2.
        assertTrue(opening.resetSelection());
        assertTrue(opening.beginSelection());
        int secondAttempt = opening.selectionAttempt();
        assertNotEquals(firstAttempt, secondAttempt);
        assertFalse(opening.matchesSelectionAttempt(firstAttempt));
        assertTrue(opening.matchesSelectionAttempt(secondAttempt));
    }
}
