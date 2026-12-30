package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class LiveTouchQueueTest {
    @Test public void linkedMovesAreBoundedButNeverCrossATransitionOrFocusChange() {
        LiveTouchQueue queue = new LiveTouchQueue(1);
        Object session = new Object();
        LiveTouchQueue.LinkedTouch down = new LiveTouchQueue.LinkedTouch(7, 9, 15, false, 1, "down", session);
        LiveTouchQueue.LinkedTouch first = new LiveTouchQueue.LinkedTouch(7, 9, 15, true, 1, "move", session);
        LiveTouchQueue.LinkedTouch last = new LiveTouchQueue.LinkedTouch(7, 9, 15, true, 1, "next", session);
        LiveTouchQueue.Item focus = LiveTouchQueue.Item.focus(9, session);
        LiveTouchQueue.LinkedTouch up = new LiveTouchQueue.LinkedTouch(7, 9, 15, false, 1, "up", session);
        queue.enqueue(down);
        queue.enqueue(first);
        assertSame(first, queue.enqueue(last));
        queue.enqueue(up);
        queue.enqueue(focus);
        queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "ordinary", session));
        assertSame(down, queue.poll());
        assertSame(last, queue.poll());
        assertEquals(9, last.peerDisplayId);
        assertEquals(15, last.touchSlop);
        assertSame(session, last.token);
        assertSame(up, queue.poll());
        assertSame(focus, queue.poll());
        assertEquals("ordinary", queue.poll().payload);
        assertNull(queue.poll());
    }

    @Test public void preservesFifoOrderForFocusKeysAndNonMoveTouches() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, false, 0, () -> executed.add("focus:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("down:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("move1:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("move2:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("up:7"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 0, () -> executed.add("key:7"), null));

        drain(queue);

        assertEquals(List.of("focus:7", "down:7", "move1:7", "move2:7", "up:7", "key:7"), executed);
    }

    @Test public void shedsOldestQueuedMoveBeyondLimitAndInvokesDropCallback() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("down"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m1"), () -> dropped.add("m1")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m2"), () -> dropped.add("m2")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m3"), () -> dropped.add("m3")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("m4"), () -> dropped.add("m4")));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 1, () -> executed.add("up"), null));

        drain(queue);

        assertEquals(List.of("m1", "m2"), dropped);
        assertEquals(List.of("down", "m3", "m4", "up"), executed);
    }

    @Test public void doesNotShedMovesAcrossPointerCountOrNonMoveBoundaries() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("1p-a"), () -> dropped.add("1p-a")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("1p-b"), () -> dropped.add("1p-b")));
        queue.enqueue(new LiveTouchQueue.Item(7, false, 2, () -> executed.add("ptr-down"), null));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 2, () -> executed.add("2p-a"), () -> dropped.add("2p-a")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 2, () -> executed.add("2p-b"), () -> dropped.add("2p-b")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 2, () -> executed.add("2p-c"), () -> dropped.add("2p-c")));

        drain(queue);

        assertEquals(List.of("2p-a"), dropped);
        assertEquals(List.of("1p-a", "1p-b", "ptr-down", "2p-b", "2p-c"), executed);
    }

    @Test public void isolatesMoveBacklogPerDisplay() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        List<String> executed = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("d7-1"), () -> dropped.add("d7-1")));
        queue.enqueue(new LiveTouchQueue.Item(8, true, 1, () -> executed.add("d8-1"), () -> dropped.add("d8-1")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("d7-2"), () -> dropped.add("d7-2")));
        queue.enqueue(new LiveTouchQueue.Item(8, true, 1, () -> executed.add("d8-2"), () -> dropped.add("d8-2")));
        queue.enqueue(new LiveTouchQueue.Item(7, true, 1, () -> executed.add("d7-3"), () -> dropped.add("d7-3")));

        drain(queue);

        assertEquals(List.of("d7-1"), dropped);
        assertEquals(List.of("d8-1", "d7-2", "d8-2", "d7-3"), executed);
    }

    @Test public void typedTouchItemsCoalesceAndReturnDroppedEvent() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        Object token = new Object();
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "m1", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "m2", token)));
        LiveTouchQueue.Item dropped = queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "m3", token));
        assertNotNull(dropped);
        assertEquals(LiveTouchQueue.KIND_TOUCH, dropped.kind);
        assertEquals("m1", dropped.payload);
        assertSame(token, dropped.token);
        assertEquals(2, queue.size());
        assertEquals("m2", queue.poll().payload);
        assertEquals("m3", queue.poll().payload);
    }

    @Test public void stylusMovesAllowDeeperBacklogWhileHoverMovesKeepOnlyLatest() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        Object token = new Object();
        // Hover moves cap at 1 so rapid hover never stalls a subsequent ACTION_DOWN.
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE,
                LiveTouchQueue.HOVER_MAX_QUEUED_MOVES, 1, "h1", token)));
        LiveTouchQueue.Item droppedHover = queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE,
                LiveTouchQueue.HOVER_MAX_QUEUED_MOVES, 1, "h2", token));
        assertNotNull(droppedHover);
        assertEquals("h1", droppedHover.payload);

        // Stylus moves keep up to STYLUS_MAX_QUEUED_MOVES (8) without dropping.
        for (int i = 1; i <= LiveTouchQueue.STYLUS_MAX_QUEUED_MOVES; i++) {
            assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_STYLUS_MOVE,
                    LiveTouchQueue.STYLUS_MAX_QUEUED_MOVES, 1, "s" + i, token)));
        }
        LiveTouchQueue.Item droppedStylus = queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_STYLUS_MOVE,
                LiveTouchQueue.STYLUS_MAX_QUEUED_MOVES, 1, "s9", token));
        assertNotNull(droppedStylus);
        assertEquals("s1", droppedStylus.payload);
        // Hover item sits before stylus moves and is never mixed with stylus coalescing group.
        assertEquals("h2", queue.poll().payload);
        assertEquals("s2", queue.poll().payload);
    }

    @Test public void interleavedHoverAndMoveStayBoundedAndReturnAllDropped() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        Object token = new Object();
        List<Object> dropped = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            LiveTouchQueue.Item d1 = queue.enqueue(LiveTouchQueue.Item.touch(7,
                    LiveTouchQueue.COALESCE_MOVE, LiveTouchQueue.DEFAULT_MAX_QUEUED_MOVES, 1, "m" + i, token));
            if (d1 != null) dropped.add(d1.payload);
            LiveTouchQueue.Item d2 = queue.enqueue(LiveTouchQueue.Item.touch(7,
                    LiveTouchQueue.COALESCE_HOVER_MOVE, LiveTouchQueue.HOVER_MAX_QUEUED_MOVES, 1, "h" + i, token));
            if (d2 != null) dropped.add(d2.payload);
            // At most 2 MOVE + 1 HOVER_MOVE queued at any time.
            assertEquals(true, queue.size() <= 3);
        }
        assertEquals(3, queue.size());
        assertEquals(37, dropped.size());
        assertEquals("m18", queue.poll().payload);
        assertEquals("m19", queue.poll().payload);
        assertEquals("h19", queue.poll().payload);
    }

    @Test public void mixedCoalescableGroupsRespectPerDisplayTotalCapAndEvictHoverFirst() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        Object token = new Object();
        // Fill 1 hover + 8 stylus moves (= 9 = MAX_TOTAL_COALESCABLE_PER_DISPLAY).
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE,
                LiveTouchQueue.HOVER_MAX_QUEUED_MOVES, 1, "h1", token)));
        for (int i = 1; i <= LiveTouchQueue.STYLUS_MAX_QUEUED_MOVES; i++) {
            assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_STYLUS_MOVE,
                    LiveTouchQueue.STYLUS_MAX_QUEUED_MOVES, 1, "s" + i, token)));
        }
        assertEquals(LiveTouchQueue.MAX_TOTAL_COALESCABLE_PER_DISPLAY, queue.size());
        // Adding a normal MOVE exceeds the total display cap and must evict the hover item first.
        LiveTouchQueue.Item dropped = queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_MOVE,
                LiveTouchQueue.DEFAULT_MAX_QUEUED_MOVES, 1, "m1", token));
        assertNotNull(dropped);
        assertEquals("h1", dropped.payload);
        assertEquals(LiveTouchQueue.MAX_TOTAL_COALESCABLE_PER_DISPLAY, queue.size());
    }

    @Test public void interleavedCoalescingStillStopsAtNonCoalescableBarrier() {
        LiveTouchQueue queue = new LiveTouchQueue(2);
        Object token = new Object();
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_MOVE, 2, 1, "pre-m1", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE, 1, 1, "pre-h1", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, false, 1, "down", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_MOVE, 2, 1, "post-m1", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE, 1, 1, "post-h1", token)));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_MOVE, 2, 1, "post-m2", token)));
        LiveTouchQueue.Item droppedHover = queue.enqueue(LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE, 1, 1, "post-h2", token));
        assertNotNull(droppedHover);
        assertEquals("post-h1", droppedHover.payload);
        // Pre-barrier items remain intact.
        assertEquals("pre-m1", queue.poll().payload);
        assertEquals("pre-h1", queue.poll().payload);
        assertEquals("down", queue.poll().payload);
    }

    private static void drain(LiveTouchQueue queue) {
        LiveTouchQueue.Item item;
        while ((item = queue.poll()) != null) {
            item.run.run();
        }
    }

    @Test public void blockedMoveCountsAgainstTheLimitUntilInjection() throws InterruptedException {
        for (boolean alreadyQueued : new boolean[]{false, true}) {
            LiveTouchQueue queue = new LiveTouchQueue();
            Object token = new Object();
            queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "first", token));
            LiveTouchQueue.Item next = LiveTouchQueue.Item.touch(7, true, 1, "next", token);
            if (alreadyQueued) queue.enqueue(next);
            LiveTouchQueue.Item blocked = queue.take();
            if (!alreadyQueued) queue.enqueue(next);
            assertFalse(blocked.superseded());
            assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "latest", token)));
            assertTrue(blocked.superseded());
            assertSame(next, queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "last", token)));
            queue.enqueue(LiveTouchQueue.Item.touch(7, false, 1, "up", token));
            assertEquals("latest", queue.take().payload);
            assertEquals("last", queue.take().payload);
            assertEquals("up", queue.take().payload);
            assertEquals(0, queue.size());
        }
    }

    @Test public void queuedMovesFromOtherSessionsCannotEvictCurrentSamples() {
        Object token = new Object();
        LiveTouchQueue queue = new LiveTouchQueue();
        LiveTouchQueue.Item first = LiveTouchQueue.Item.touch(7, true, 1, "first", token);
        queue.enqueue(first);
        queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "second", token));
        assertNull(queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "other", new Object())));
        assertSame(first, queue.poll());
    }

    @Test public void neverSupersedeAcrossAnInterveningEvent() throws InterruptedException {
        Object token = new Object();
        for (LiveTouchQueue.Item barrier : List.of(
                LiveTouchQueue.Item.key(7, "key", token),
                LiveTouchQueue.Item.focus(7, token),
                LiveTouchQueue.Item.touch(7, false, 1, "up or cancel", token),
                LiveTouchQueue.Item.touch(7, true, 2, "two", token),
                LiveTouchQueue.Item.touch(7, true, 1, "another session", new Object()),
                LiveTouchQueue.Item.touch(8, true, 1, "another display", token),
                LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_STYLUS_MOVE, 8, 1, "pen", token),
                LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE, 1, 1, "hover", token))) {
            for (boolean alreadyQueued : new boolean[]{false, true}) {
                LiveTouchQueue queue = new LiveTouchQueue();
                queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "first", token));
                if (alreadyQueued) queue.enqueue(barrier);
                LiveTouchQueue.Item first = queue.take();
                if (!alreadyQueued) queue.enqueue(barrier);
                queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "a", token));
                queue.enqueue(LiveTouchQueue.Item.touch(7, true, 1, "b", token));
                assertFalse(first.superseded());
            }
        }
    }

    @Test public void stylusMultitouchAndTransitionsKeepTheirOwnBacklogRules() throws InterruptedException {
        Object token = new Object();
        for (LiveTouchQueue.Item first : List.of(
                LiveTouchQueue.Item.touch(7, false, 1, "down", token),
                LiveTouchQueue.Item.touch(7, true, 2, "two", token),
                LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_STYLUS_MOVE, 8, 1, "pen", token),
                LiveTouchQueue.Item.touch(7, LiveTouchQueue.COALESCE_HOVER_MOVE, 1, 1, "hover", token))) {
            LiveTouchQueue queue = new LiveTouchQueue();
            queue.enqueue(first);
            assertSame(first, queue.take());
            for (int i = 0; i < 10; i++) {
                queue.enqueue(LiveTouchQueue.Item.touch(7, first.coalesceGroup, first.maxQueued,
                        first.pointerCount, i, token));
            }
            assertFalse(first.superseded());
        }
    }

    @Test(timeout = 3000) public void nextInputEndsIdleWaitWithoutReordering() throws Exception {
        LiveTouchQueue queue = new LiveTouchQueue();
        Object session = new Object();
        LiveTouchQueue.Item key = LiveTouchQueue.Item.key(7, "key", session);
        LiveTouchQueue.Item focus = LiveTouchQueue.Item.focus(9, session);
        Thread consumer = new Thread(() -> queue.yieldIfIdle(10000));
        consumer.start();
        try {
            while (consumer.getState() != Thread.State.TIMED_WAITING) {
                assertTrue(consumer.isAlive());
                Thread.sleep(1);
            }
            queue.enqueue(key);
            consumer.join();
            queue.enqueue(focus);
            queue.yieldIfIdle(10000);
            assertSame(key, queue.take());
            assertSame(focus, queue.take());
        } finally {
            consumer.interrupt();
        }
    }

    @Test(timeout = 3000) public void anotherDownOrFocusWakesTapWaitAndStaysQueued() throws Exception {
        LiveTouchQueue queue = new LiveTouchQueue();
        Object session = new Object();
        for (LiveTouchQueue.Item next : new LiveTouchQueue.Item[]{
                LiveTouchQueue.Item.touch(4, false, 1, "down", session),
                LiveTouchQueue.Item.focus(5, session)}) {
            Thread consumer = new Thread(() -> queue.yieldIfIdle(10000));
            consumer.start();
            try {
                while (consumer.getState() != Thread.State.TIMED_WAITING) {
                    assertTrue(consumer.isAlive());
                    Thread.sleep(1);
                }
                queue.enqueue(next);
                consumer.join();
                assertSame(next, queue.take());
            } finally {
                consumer.interrupt();
            }
        }
    }

    @Test(timeout = 3000) public void matchingPostClickHoverDoesNotEndWaitButNewInputDoes() throws Exception {
        Object session = new Object();
        LiveTouchQueue queue = new LiveTouchQueue();
        LiveTouchQueue.Item hover = new LiveTouchQueue.HoverEnter(7, 3, 102, "hover", session);
        LiveTouchQueue.Item key = LiveTouchQueue.Item.key(7, "key", session);
        queue.enqueue(hover);
        Thread worker = new Thread(() -> queue.yieldForMouseUp(10000, 7, 3, 102, session));
        worker.start();
        try {
            while (worker.getState() != Thread.State.TIMED_WAITING) {
                assertTrue(worker.isAlive());
                Thread.sleep(1);
            }
            queue.enqueue(key);
            worker.join();
            assertSame(hover, queue.take());
            assertSame(key, queue.take());
        } finally {
            worker.interrupt();
        }
    }

    @Test(timeout = 1500) public void aDifferentHoverOrNewInputNeverWaitsOnMouseUp() {
        Object session = new Object();
        LiveTouchQueue queue = new LiveTouchQueue();
        queue.enqueue(new LiveTouchQueue.HoverEnter(7, 3, 102, "hover", session));
        queue.yieldForMouseUp(10000, 8, 3, 102, session);
        queue.yieldForMouseUp(10000, 7, 4, 102, session);
        queue.yieldForMouseUp(10000, 7, 3, 103, session);
        queue.yieldForMouseUp(10000, 7, 3, 102, new Object());
        queue.enqueue(LiveTouchQueue.Item.focus(8, session));
        queue.yieldForMouseUp(10000, 7, 3, 102, session);
        assertEquals(2, queue.size());
    }
}
