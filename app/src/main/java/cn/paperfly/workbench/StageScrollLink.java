package cn.paperfly.workbench;

import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.InputDevice;
import android.view.MotionEvent;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One opt-in pair of live window instances. Never persists a display or pairs a replacement. */
final class StageScrollLink<T extends StageScrollLink.Endpoint> {
    static final int HIGHLIGHT = 0xff62ebcd;
    interface Sender {
        void send(IWorkbenchService remote, int display, MotionEvent event, IBinder session) throws RemoteException;
    }
    static final Sender DIRECT = IWorkbenchService::liveTouch;

    interface Endpoint {
        int scrollDisplay();
        int scrollSlop();
        void routeTouch(Sender sender);
        void cancelTouch();
    }

    private final Executor worker, main;
    private final Runnable changed;
    private final Consumer<String> notice;
    private T first, second;
    private int generation;

    StageScrollLink(Executor worker, Executor main, Runnable changed, Consumer<String> notice) {
        this.worker = worker;
        this.main = main;
        this.changed = changed;
        this.notice = notice;
    }

    T first() { return first; }
    T second() { return second; }
    boolean contains(T window) { return window != null && (window == first || window == second); }
    boolean matches(T a, T b) { return a != b && contains(a) && contains(b); }

    void clear() {
        generation++;
        if (first == null) return;
        first.cancelTouch();
        second.cancelTouch();
        first.routeTouch(DIRECT);
        second.routeTouch(DIRECT);
        first = second = null;
        changed.run();
    }

    void toggle(T a, T b, BooleanSupplier capability, BooleanSupplier eligible) {
        if (matches(a, b)) {
            clear();
            notice.accept("已关闭同步滑动");
            return;
        }
        if (a == null || b == null || a == b || a.scrollDisplay() <= 0 || b.scrollDisplay() <= 0
                || a.scrollDisplay() == b.scrollDisplay() || !eligible.getAsBoolean()) {
            notice.accept("请等待两个窗口都可操作后重试");
            return;
        }
        int left = a.scrollDisplay(), right = b.scrollDisplay();
        int request = ++generation;
        // An older USB helper silently ignores unknown oneway calls. Keep the default input
        // route until the current session explicitly confirms support, off the UI thread.
        worker.execute(() -> {
            boolean supported = capability.getAsBoolean();
            main.execute(() -> {
                if (request != generation || a.scrollDisplay() != left || b.scrollDisplay() != right
                        || !eligible.getAsBoolean()) return;
                if (!supported) {
                    notice.accept("请重新激活工作台后再开启同步滑动");
                    return;
                }
                clear();
                a.cancelTouch();
                b.cancelTouch();
                first = a;
                second = b;
                a.routeTouch(new Route(a, b, left, right, eligible));
                b.routeTouch(new Route(b, a, right, left, eligible));
                changed.run();
                notice.accept("已开启上下同步滑动，双指可单独调整");
            });
        });
    }

    static boolean supportsLink(IWorkbenchService remote, IBinder session) {
        try {
            Bundle windows = remote.liveStageWindows(session);
            return windows != null && windows.getBoolean("sessionActive") && windows.getBoolean("linkedScroll");
        } catch (RemoteException | RuntimeException failure) {
            return false;
        }
    }

    private static final class Route implements Sender {
        final Endpoint source, peer;
        final int from, to;
        final BooleanSupplier eligible;
        private boolean linked;
        private int slop;

        Route(Endpoint source, Endpoint peer, int from, int to, BooleanSupplier eligible) {
            this.source = source;
            this.peer = peer;
            this.from = from;
            this.to = to;
            this.eligible = eligible;
        }

        @Override public void send(IWorkbenchService remote, int display, MotionEvent event, IBinder session)
                throws RemoteException {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                linked = display == from && peer.scrollDisplay() == to && eligible.getAsBoolean()
                        && event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                        && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER;
                if (linked) slop = source.scrollSlop();
            }
            boolean mirror = linked;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) linked = false;
            if (mirror) remote.liveLinkedTouch(display, to, slop, event, session);
            else remote.liveTouch(display, event, session);
        }
    }
}
