package cn.paperfly.workbench;

import java.util.ArrayDeque;
import java.util.ArrayList;
import org.junit.Test;

import static org.junit.Assert.*;
import static cn.paperfly.workbench.StageScrollLink.Support.*;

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
        link.toggle(left, right, PairSync.SCROLL, () -> AVAILABLE, () -> eligible);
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
        link.toggle(b, a, PairSync.SCROLL, () -> REACTIVATE, () -> false);
        assertSame(left, a.cancelledVia);
        assertSame(right, b.cancelledVia);
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertSame(StageScrollLink.DIRECT, b.sender);
        assertTrue(worker.isEmpty());
        assertEquals(2, changes);
    }

    @Test public void olderHelperAndInvalidDisplayNeverConsumeInput() {
        link.toggle(a, b, PairSync.SCROLL, () -> REACTIVATE, () -> true);
        worker.remove().run();
        main.remove().run();
        assertTrue(notice.contains("重新激活"));
        assertSame(StageScrollLink.DIRECT, a.sender);
        assertSame(StageScrollLink.DIRECT, b.sender);
        b.display = a.display;
        link.toggle(a, b, PairSync.SCROLL, () -> AVAILABLE, () -> true);
        b.display = 0;
        link.toggle(a, b, PairSync.SCROLL, () -> AVAILABLE, () -> true);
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

    @Test public void gesturesToggleIndependentlyAndTapNeverTransfersToANewPair() {
        link.toggle(a, b, PairSync.TAP, () -> AVAILABLE, () -> true);
        worker.remove().run();
        main.remove().run();
        assertEquals(PairSync.TAP, link.mode(b, a));
        enable(b, a);
        main.remove().run();
        assertEquals(PairSync.BOTH, link.mode(a, b));
        link.toggle(a, b, PairSync.SCROLL, () -> REACTIVATE, () -> false);
        assertEquals(PairSync.TAP, link.mode(a, b));
        enable(b, c);
        main.remove().run();
        assertEquals(PairSync.OFF, link.mode(a, b));
        assertEquals(PairSync.SCROLL, link.mode(b, c));
        link.toggle(c, b, PairSync.TAP, () -> REACTIVATE, () -> true);
        worker.remove().run();
        main.remove().run();
        assertEquals(PairSync.SCROLL, link.mode(b, c));
        assertTrue(notice.contains("重新激活"));
    }

    @Test public void unsupportedKeyboardDetectionDoesNotArmTaps() {
        link.toggle(a, b, PairSync.TAP, () -> IME_UNKNOWN, () -> true);
        worker.remove().run();
        main.remove().run();
        assertEquals(PairSync.OFF, link.mode(a, b));
        assertTrue(notice.contains("软键盘"));
    }

    @Test public void switchRefreshesFromConfirmedStateOnRefusalSuccessAndDisable() {
        ArrayList<PairSync> updates = new ArrayList<>();
        Runnable refresh = () -> updates.add(link.mode(a,b));
        link.toggle(a,b,PairSync.SCROLL,()->REACTIVATE,()->eligible,refresh);
        assertTrue(updates.isEmpty());
        worker.remove().run();
        main.remove().run();
        assertEquals(PairSync.OFF, updates.get(0));
        link.toggle(a,b,PairSync.SCROLL,()->AVAILABLE,()->eligible,refresh);
        worker.remove().run();
        main.remove().run();
        assertEquals(PairSync.SCROLL, updates.get(1));
        link.toggle(a,b,PairSync.SCROLL,()->AVAILABLE,()->eligible,refresh);
        assertEquals(PairSync.OFF, updates.get(2));
    }
}
