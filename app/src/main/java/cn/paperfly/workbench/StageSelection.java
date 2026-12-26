package cn.paperfly.workbench;

/**
 * A single UI-thread selection for the current Stage. Window ids are local to this
 * session. A new intent supersedes both the previous target and its continuation.
 * Opening a display is independent of choosing it: a late open can still supply a
 * frame, but only a current request may promote that window.
 */
final class StageSelection {
    private enum Phase { RECLAIM, RETRY_SELECT, RETRY_TOUCH, RESUME, OPEN }

    static final class Request {
        final int windowId;
        final Runnable after;
        private final Phase phase;

        boolean retryingSurface() {
            return phase == Phase.RETRY_SELECT || phase == Phase.RETRY_TOUCH;
        }

        boolean explicitlySelected() {
            return phase == Phase.RETRY_SELECT || phase == Phase.RECLAIM;
        }

        private Request(int windowId, Runnable after, Phase phase) {
            this.windowId = windowId;
            this.after = after;
            this.phase = phase;
        }
    }

    private Request current;

    void defer(int windowId, Runnable after) {
        current = new Request(windowId, after, Phase.RECLAIM);
    }

    void retrySurface(int windowId, Runnable after) {
        current = new Request(windowId, after, Phase.RETRY_SELECT);
    }

    void retryTouch(int windowId) {
        current = new Request(windowId, null, Phase.RETRY_TOUCH);
    }

    Request takeDeferred() {
        return current != null && (in(Phase.RECLAIM) || current.retryingSurface()) ? take() : null;
    }

    void onBackground() {
        // An app lock may temporarily send Stage to the background during launch.
        if (!awaitingOpen()) clear();
        else if (current.after != null) awaitOpen(current.windowId, null);
    }

    Request beginResume(int windowId, Runnable after) {
        current = new Request(windowId, after, Phase.RESUME);
        return current;
    }

    // Different resume requests can target the same window. Only the exact request
    // that started this rail operation may complete or cancel it.
    boolean finishResume(Request request) {
        if (current != request || !in(Phase.RESUME)) return false;
        current = null;
        return true;
    }

    // Never replay a drop, paste or other continuation against a new task.
    boolean canRecoverPaused(int windowId) {
        return in(Phase.RESUME) && current.windowId == windowId && current.after == null;
    }

    void awaitOpen(int windowId, Runnable after) {
        current = new Request(windowId, after, Phase.OPEN);
    }

    boolean awaitingOpen() {
        return in(Phase.OPEN);
    }

    boolean awaitingOpen(int windowId) {
        return awaitingOpen() && current.windowId == windowId;
    }

    int awaitingOpenWindowId() {
        return awaitingOpen() ? current.windowId : -1;
    }

    Request takeOpened(int windowId) {
        return awaitingOpen(windowId) ? take() : null;
    }

    Request takeOpenedIf(java.util.function.IntPredicate matches) {
        return awaitingOpen() && matches != null && matches.test(current.windowId) ? take() : null;
    }

    void openFailed(int windowId, boolean waitingForUnlock) {
        if (!awaitingOpen(windowId)) return;
        // Unlock can retry the window, but must not replay an old interaction.
        if (waitingForUnlock) awaitOpen(windowId, null);
        else clear();
    }

    void cancelContinuation(Runnable after) {
        if (after != null && current != null && current.after == after) clear();
    }

    void cancel(int windowId) {
        if (current != null && current.windowId == windowId) clear();
    }

    void clear() {
        current = null;
    }

    private boolean in(Phase phase) {
        return current != null && current.phase == phase;
    }

    private Request take() {
        Request request = current;
        current = null;
        return request;
    }
}
