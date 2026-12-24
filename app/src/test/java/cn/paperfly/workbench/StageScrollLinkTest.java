package cn.paperfly.workbench;

import java.util.ArrayDeque;
import org.junit.Test;

import static org.junit.Assert.*;

public final class StageScrollLinkTest {
    private static final class Window implements StageScrollLink.Endpoint {
        int display;
        StageScrollLink.Sender sender = StageScrollLink.DIRECT;
        StageScrollLink.Sender cancelledVia;

        Window(int display) { this.display = display; }
        @Override public int scrollDisplay() { return display; }
        @Override public int scrollSlop() { return 12; }
        @Override public void routeTouch(StageScrollLink.Sender newRoute) { sender = newRoute; }
        @Override public void cancelTouch() { cancelledVia = sender; }
    }

    private final ArrayDeque<Runnable> worker = new ArrayDeque<>(), main = new ArrayDeque<>();
    private final Window a = new Window(2), b = new Window(3), c = new Window(4);
    private int changes;
    private boolean eligible = true;
    private String notice;
    private final StageScrollLink<Window> link = new StageScrollLink<>(
            worker::add, main::add, () -> changes++, text -> notice = text);

    private void enable(Window left, Window right) {
        link.toggle(left, right, () -> true, () -> eligible);
        worker.remove().run();
    }

    @Test public void directUntilConfirmedAndCancelViaOldRoutesBeforeTurningOff() {
        enable(a, b);
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertSame(StageScrollLink.DIRECT, b.sender);
        main.remove().run();
        assertTrue(link.matches(b, a));
        StageScrollLink.Sender left = a.sender, right = b.sender;
        assertNotSame(StageScrollLink.DIRECT, left);
        assertNotSame(StageScrollLink.DIRECT, right);
        link.toggle(b, a, () -> false, () -> false);
        assertSame(left, a.cancelledVia);
        assertSame(right, b.cancelledVia);
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertSame(StageScrollLink.DIRECT, b.sender);
        assertTrue(worker.isEmpty());
        assertEquals(2, changes);
    }

    @Test public void olderHelperAndInvalidDisplayNeverConsumeInput() {
        link.toggle(a, b, () -> false, () -> true);
        worker.remove().run();
        main.remove().run();
        assertTrue(notice.contains("重新激活"));
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertSame(StageScrollLink.DIRECT, b.sender);
        b.display = a.display;
        link.toggle(a, b, () -> true, () -> true);
        b.display = 0;
        link.toggle(a, b, () -> true, () -> true);
        assertTrue(worker.isEmpty());
        assertEquals(0, changes);
    }

    @Test public void supersededResponseCannotRelinkAFormerPair() {
        enable(a, b);
        enable(b, c);
        main.removeLast().run();
        main.remove().run();
        assertTrue(link.matches(b, c));
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertEquals(1, changes);
        enable(a, b);
        link.clear();
        main.remove().run();
        assertNull(link.first());
        assertSame(StageScrollLink.DIRECT, c.sender);
        assertEquals(2, changes);
    }

    @Test public void checkingForSupportDoesNotAuthorizeAChangedLayoutOrReusedDisplay() {
        enable(a, b);
        b.display = 5;
        main.remove().run();
        enable(a, b);
        eligible = false;
        main.remove().run();
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertSame(StageScrollLink.DIRECT, b.sender);
        assertNull(link.first());
        assertEquals(0, changes);
    }
}
