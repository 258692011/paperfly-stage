package cn.paperfly.workbench;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

import static org.junit.Assert.*;

public class ScreenshotRequestTest {
    private final Queue<Runnable> worker = new ArrayDeque<>();
    private final Queue<Runnable> main = new ArrayDeque<>();
    private boolean busy, drawingTextures;
    private String notice;

    private class Shot extends ScreenshotRequest<String, String> {
        int inserted, published, discarded, recycled, restored, finished;

        Shot() {
            assertFalse(busy);
            busy = true;
            prepareFrame();
        }

        @Override void setScreenshotFrame(boolean enabled) {
            assertNotEquals(drawingTextures, enabled);
            drawingTextures = enabled;
            if (!enabled) restored++;
        }
        @Override void onFinished(String message) {
            assertTrue(busy);
            assertFalse(drawingTextures);
            busy = false;
            finished++;
            notice = message;
        }
        @Override void recycle(String frame) { recycled++; }
        @Override String insertPending() { inserted++; return "row"; }
        @Override boolean write(String image, String frame) throws IOException { return true; }
        @Override boolean publish(String image) { published++; return true; }
        @Override void discard(String image) { assertEquals("row", image); discarded++; }

        void copy() {
            assertTrue(frameCommitted());
            copied("frame", null, worker::add, main::add);
            assertFalse(drawingTextures);
            assertTrue(busy);
        }

        void checkFinished(String message, int frames) {
            assertFalse(busy);
            assertFalse(drawingTextures);
            assertEquals(message, notice);
            assertEquals(1, restored);
            assertEquals(1, finished);
            assertEquals(frames, recycled);
            assertTrue(worker.isEmpty());
            assertTrue(main.isEmpty());
        }
    }

    @Test public void timeoutOrEarlyCancelIgnoresLateCommitWithoutDisturbingRetry() {
        for (boolean cancel : new boolean[]{false, true}) {
            Shot first = new Shot();
            if (cancel) first.cancel(); else first.frameTimeout();
            first.checkFinished(cancel ? null : ScreenshotRequest.UNAVAILABLE, 0);
            Shot retry = new Shot();
            assertFalse(first.frameCommitted());
            first.frameTimeout();
            first.cancel();
            assertTrue(drawingTextures);
            retry.copy();
            worker.remove().run();
            main.remove().run();
            retry.checkFinished(ScreenshotRequest.SAVED, 1);
        }
    }

    @Test public void copyFailureOrLateCopyAfterCancellationNeverWrites() {
        for (boolean cancel : new boolean[]{false, true}) {
            Shot shot = new Shot();
            assertTrue(shot.frameCommitted());
            shot.frameTimeout();
            assertTrue(drawingTextures);
            if (cancel) {
                shot.cancel();
                assertFalse(drawingTextures);
                assertTrue(busy);
            }
            String error = cancel ? null : ScreenshotRequest.UNAVAILABLE;
            shot.copied("frame", error, worker::add, main::add);
            shot.checkFinished(error, 1);
            assertEquals(0, shot.inserted);
        }
    }

    @Test public void failedWriteAndFailedPublishDiscardExactlyOneRow() {
        for (boolean writeFails : new boolean[]{false, true}) {
            Shot shot = new Shot() {
                @Override boolean write(String image, String frame) throws IOException {
                    if (writeFails) throw new IOException("full");
                    return true;
                }
                @Override boolean publish(String image) { published++; return false; }
            };
            shot.copy();
            worker.remove().run();
            main.remove().run();
            shot.checkFinished(ScreenshotRequest.SAVE_FAILED, 1);
            assertEquals(writeFails ? 0 : 1, shot.published);
            assertEquals(1, shot.discarded);
        }
    }

    @Test public void rejectedOrCancelledSaveReleasesFrameWithoutInserting() {
        Shot rejected = new Shot();
        assertTrue(rejected.frameCommitted());
        rejected.copied("frame", null, job -> { throw new RejectedExecutionException(); }, main::add);
        rejected.checkFinished(ScreenshotRequest.SAVE_FAILED, 1);
        Shot queued = new Shot();
        queued.copy();
        queued.cancel();
        worker.remove().run();
        main.remove().run();
        queued.checkFinished(null, 1);
        assertEquals(0, queued.inserted);
    }

    @Test public void cancelDuringPublishDiscardsEvenWhenProviderReturnsSuccess() throws Exception {
        CountDownLatch publishing = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        Shot shot = new Shot() {
            @Override boolean publish(String image) {
                publishing.countDown();
                try {
                    assertTrue(resume.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                return super.publish(image);
            }
        };
        shot.copy();
        FutureTask<Void> save = new FutureTask<>(worker.remove(), null);
        new Thread(save).start();
        try {
            assertTrue(publishing.await(5, TimeUnit.SECONDS));
            shot.cancel();
            assertTrue(busy);
        } finally {
            resume.countDown();
        }
        save.get(5, TimeUnit.SECONDS);
        main.remove().run();
        shot.checkFinished(null, 1);
        assertEquals(1, shot.published);
        assertEquals(1, shot.discarded);
    }

    @Test public void cancellationAfterSaveKeepsImageAndSuccessNotice() {
        Shot shot = new Shot();
        shot.copy();
        worker.remove().run();
        shot.cancel(); // Storage has committed, but the UI callback is still queued.
        main.remove().run();
        shot.checkFinished(ScreenshotRequest.SAVED, 1);
        assertEquals(1, shot.published);
        assertEquals(0, shot.discarded);
    }
}
