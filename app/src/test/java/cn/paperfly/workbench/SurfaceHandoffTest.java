package cn.paperfly.workbench;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SurfaceHandoffTest {
    @Test public void exhaustedBudgetDoesNotEnterWait() {
        Object service = new Object();
        SurfaceHandoff gate = new SurfaceHandoff(service, () -> { throw new AssertionError(); });
        synchronized (service) {
            gate.pause(7, 100);
            gate.awaitIdle();
        }
    }

    @Test(timeout = 8000) public void onlyConflictingCallsWaitForPublication() throws Exception {
        Object service = new Object();
        AtomicLong clock = new AtomicLong();
        SurfaceHandoff gate = new SurfaceHandoff(service, clock::get);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch competing = new CountDownLatch(2);
        CountDownLatch published = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            Future<?> transfer = pool.submit(() -> {
                synchronized (service) {
                    started.countDown();
                    gate.pause(7, 0);
                    published.countDown();
                }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Future<?> same = pool.submit(() -> {
                synchronized (service) {
                    competing.countDown();
                    Thread.currentThread().interrupt();
                    gate.awaitIdle(new int[]{9, 7});
                    assertTrue(Thread.interrupted());
                    assertEquals(0, published.getCount());
                }
            });
            Future<?> session = pool.submit(() -> {
                synchronized (service) {
                    competing.countDown();
                    gate.awaitIdle();
                    assertEquals(0, published.getCount());
                }
            });
            assertTrue(competing.await(2, TimeUnit.SECONDS));
            synchronized (service) {
                gate.awaitIdle(new int[]{9});
                assertEquals(1, published.getCount());
                assertFalse(same.isDone());
                assertFalse(session.isDone());
            }
            synchronized (service) {
                clock.set(TimeUnit.MILLISECONDS.toNanos(100));
                service.notifyAll();
            }
            transfer.get(2, TimeUnit.SECONDS);
            same.get(2, TimeUnit.SECONDS);
            session.get(2, TimeUnit.SECONDS);
        } finally {
            clock.set(TimeUnit.MILLISECONDS.toNanos(100));
            synchronized (service) { service.notifyAll(); }
            pool.shutdownNow();
        }
    }
}
