package cn.paperfly.workbench;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalModeRequestsTest {
    private final ArrayDeque<Runnable> worker = new ArrayDeque<>();
    private final ArrayDeque<Runnable> main = new ArrayDeque<>();
    private final ExternalModeRequests requests = new ExternalModeRequests(worker::add, main::add);
    private final List<Boolean> replies = new ArrayList<>();
    private final List<Boolean> operations = new ArrayList<>();

    private void submit(boolean apply, boolean supported) {
        requests.submit(apply, () -> {
            operations.add(apply);
            return supported;
        }, replies::add);
    }

    private void drain() {
        while (!worker.isEmpty()) worker.remove().run();
        while (!main.isEmpty()) main.remove().run();
        assertFalse(requests.pending());
    }

    @Test public void cancelBeforeWorkerStartsCannotPinAnOldHelper() {
        submit(true, false);
        assertTrue(requests.pending());
        assertFalse(requests.held());
        submit(false, false);
        drain();
        assertFalse(requests.held());
        assertTrue(operations.isEmpty());
        assertEquals(Collections.singletonList(true), replies);
        // The next window vote starts with no outstanding preference.
        submit(true, true);
        drain();
        assertTrue(requests.held());
        assertEquals(Collections.singletonList(true), operations);
    }

    @Test public void unsupportedApplyWithAnUndeliveredReplyNeverSendsRelease() {
        submit(true, false);
        worker.remove().run();
        submit(false, false);
        drain();
        assertFalse(requests.held());
        assertEquals(Collections.singletonList(true), operations);
        assertEquals(Collections.singletonList(true), replies);
    }

    @Test public void lateSuccessfulApplyStillRequiresExactlyOneRelease() {
        submit(true, true);
        worker.remove().run();
        assertTrue(requests.held());
        assertTrue(requests.pending());
        submit(false, true);
        submit(false, true);
        main.remove().run();
        assertTrue(requests.pending());
        assertTrue(replies.isEmpty());
        drain();
        assertFalse(requests.held());
        assertEquals(java.util.Arrays.asList(true, false), operations);
        assertEquals(Collections.singletonList(true), replies);
    }

    @Test public void failedUpdateAndReleasePreserveOnlyConfirmedOwnership() {
        submit(true, true);
        drain();
        submit(true, false);
        drain();
        assertTrue(requests.held());
        submit(false, false);
        drain();
        assertTrue(requests.held());
        submit(false, true);
        drain();
        assertFalse(requests.held());
        assertEquals(java.util.Arrays.asList(true, false, false, true), replies);
    }
}
