package cn.paperfly.workbench;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class RecentEntryTest {
    @Test public void leavingBeforeTimeoutInvalidatesDeliveryButReaderStaysBusyUntilReturn() throws Exception {
        RecentEntry.Reads reads = new RecentEntry.Reads();
        int request = reads.generation();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService reader = Executors.newSingleThreadExecutor();
        try {
            Future<?> pending = reader.submit(() -> reads.runIfCurrent(request, () -> {
                started.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
            }));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            reads.cancel();
            assertTrue(reads.blockRetry(true));
            assertFalse(reads.blockRetry(false)); // Dock and URI callers have no timeout.
            assertNotEquals(request, reads.generation());
            release.countDown();
            pending.get(5, TimeUnit.SECONDS);
            assertFalse(reads.blockRetry(true));
            assertNotEquals(request, reads.generation());
            reads.runIfCurrent(reads.generation(), () -> assertTrue(reads.blockRetry(true)));
            assertFalse(reads.blockRetry(true));
        } finally {
            release.countDown();
            reader.shutdownNow();
        }
    }

    @Test public void cancelledQueuedRequestDoesNotBlockOrSupersedeTheNextRead() {
        RecentEntry.Reads reads = new RecentEntry.Reads();
        int queued = reads.generation();
        reads.cancel();
        reads.runIfCurrent(queued, () -> fail("stale read"));
        assertFalse(reads.blockRetry(true));
        int next = reads.generation();
        assertThrows(IllegalStateException.class, () -> reads.runIfCurrent(next, () -> {
            throw new IllegalStateException("service unavailable");
        }));
        assertFalse(reads.blockRetry(true));
        assertEquals(next, reads.generation());
    }
}
