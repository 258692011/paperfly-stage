package cn.paperfly.workbench;

import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import org.junit.Test;
import static org.junit.Assert.*;

public class PreviewCopyTest {
    private static final class Copy extends PreviewCopy<String, String> {
        int releases, recycles, deliveries;
        boolean failAllocate, failRequest, cancelWhenAllocated;
        Consumer<Boolean> callback;
        @Override String allocate() {
            if (failAllocate) throw new OutOfMemoryError();
            if (cancelWhenAllocated) cancel();
            return "frame";
        }
        @Override void request(String source, String image, Consumer<Boolean> done) {
            if (failRequest) throw new IllegalArgumentException();
            callback = done;
        }
        @Override void release(String source) { assertEquals("surface", source); releases++; }
        @Override void recycle(String image) { assertEquals("frame", image); recycles++; }
        @Override void deliver(String image) { assertEquals("frame", image); deliveries++; }
        void check(int released, int recycled, int delivered) {
            assertEquals(released, releases);
            assertEquals(recycled, recycles);
            assertEquals(delivered, deliveries);
        }
    }

    @Test public void cancelledQueueAndRejectedExecutorReleaseSourceExactlyOnce() {
        Copy queued = new Copy();
        queued.submit(job -> {}, "surface");
        queued.cancel();
        queued.run();
        queued.cancel();
        queued.check(1, 0, 0);
        Copy rejected = new Copy();
        rejected.submit(job -> { throw new RejectedExecutionException(); }, "surface");
        rejected.cancel();
        rejected.check(1, 0, 0);
    }

    @Test public void allocationOrRequestFailureReleasesOnlyAcquiredResources() {
        Copy oom = new Copy();
        oom.failAllocate = true;
        oom.submit(Runnable::run, "surface");
        oom.check(1, 0, 0);
        Copy failed = new Copy();
        failed.failRequest = true;
        failed.submit(Runnable::run, "surface");
        failed.check(1, 1, 0);
        Copy aborted = new Copy();
        aborted.cancelWhenAllocated = true;
        aborted.submit(Runnable::run, "surface");
        assertNull(aborted.callback);
        aborted.check(1, 1, 0);
    }

    @Test public void cancelWhileInFlightWaitsForCopyBeforeRecycling() {
        Copy copy = new Copy();
        copy.submit(Runnable::run, "surface");
        copy.cancel();
        copy.check(0, 0, 0);
        copy.callback.accept(true);
        copy.cancel();
        copy.check(1, 1, 0);
    }

    @Test public void onlySuccessfulLiveCopyTransfersOwnership() {
        for (boolean success : new boolean[]{true, false}) {
            Copy copy = new Copy();
            copy.submit(Runnable::run, "surface");
            copy.callback.accept(success);
            copy.cancel();
            copy.check(1, success ? 0 : 1, success ? 1 : 0);
        }
    }
}
