package cn.paperfly.workbench;

import cn.paperfly.workbench.model.NotificationTargets.Target;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Main-thread, session-only index. One shortcut per app/user, no message bodies or launch intents. */
final class NotificationRoutes {
    record Window(int id, int display, String name) {}
    record Route(Target target, Window window, String key, long posted, String token) {
        boolean matches(Window current) {
            return current != null && current.id == window.id && current.display == window.display;
        }
    }
    /** A selection can finish before its window has entered the viewport or resumed. */
    static final class Opening {
        private enum Phase { WAITING_FOR_HOST, SELECTING, WAITING_FOR_FOCUS, RESOLVING }
        final Route route;
        private Phase phase = Phase.WAITING_FOR_HOST;

        Opening(Route route) { this.route = route; }

        boolean beginSelection() {
            if (phase != Phase.WAITING_FOR_HOST) return false;
            phase = Phase.SELECTING;
            return true;
        }

        void selected() {
            if (phase == Phase.SELECTING) phase = Phase.WAITING_FOR_FOCUS;
        }

        boolean beginResolve(int focusedId, int display) {
            if (phase != Phase.WAITING_FOR_FOCUS || route.window.id != focusedId
                    || route.window.display != display) return false;
            phase = Phase.RESOLVING;
            return true;
        }
    }

    private final Map<Target, Route> routes = new HashMap<>();

    Route offer(Target target, Window window, String key, long posted) {
        Route route = new Route(target, window, key, posted, UUID.randomUUID().toString());
        routes.put(target, route);
        return route;
    }

    Route find(String token) {
        for (Route route : routes.values()) if (route.token.equals(token)) return route;
        return null;
    }

    boolean remove(Route route) {
        return routes.remove(route.target, route);
    }

    void withdraw(Predicate<Route> condition, Consumer<Route> cancel) {
        routes.values().removeIf(route -> {
            if (!condition.test(route)) return false;
            cancel.accept(route);
            return true;
        });
    }

    boolean isEmpty() { return routes.isEmpty(); }
}
