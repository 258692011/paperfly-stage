package cn.paperfly.workbench;

import cn.paperfly.workbench.LiveTaskHandoffTest.FakeRootTaskInfo;
import cn.paperfly.workbench.LiveTaskHandoffTest.ScriptedTaskManager;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LiveDisplayTransferTest implements LiveDisplayTransfer.Visibility, LiveTaskTransaction.Logger {
    private final ScriptedTaskManager manager = new ScriptedTaskManager();
    private final LiveTaskCompat tasks = new LiveTaskCompat(manager, 36);
    private final Object token = new Object();
    private final FakeRootTaskInfo source = new FakeRootTaskInfo(41, 7, 10, token, "notes");
    private final FakeRootTaskInfo destination = new FakeRootTaskInfo(41, 9, 10, token, "notes");
    private int hides, shows, showFailures, warnings;

    @Override public void hide() { hides++; }
    @Override public void show() throws Exception {
        shows++;
        manager.moveError = null; // Inject a move failure only on the outgoing call.
        if (showFailures-- > 0) throw new Exception("show failed");
    }
    @Override public void info(String message) {}
    @Override public void warn(String message, Throwable error) { warnings++; }

    private LiveDisplayTransfer prepare() throws Exception {
        manager.enqueue(source);
        return new LiveDisplayTransfer(tasks, tasks.rootsOnDisplay(7).get(0), 9, this);
    }

    @Test public void successfulTransferDoesNotRepeatTheMoveWhenRevealRetries() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.enqueue(destination);
        showFailures = 1;
        assertEquals(9, transfer.run(this).displayId);
        assertEquals(List.of("41->9"), manager.moved);
        assertEquals(2, shows);
        assertEquals(1, hides);
    }

    @Test public void staleTaskAfterSurfaceWaitCannotMove() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(new FakeRootTaskInfo(41, 7, 10, new Object(), "notes"));
        assertThrows(IllegalStateException.class, () -> transfer.run(this));
        assertTrue(manager.moved.isEmpty());
        assertEquals(0, hides);
        assertEquals(0, shows);
    }

    @Test public void additionalTaskOnSourcePreventsReplacingItsDisplay() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source, new FakeRootTaskInfo(42, 7, 10, new Object(), "other"));
        assertThrows(IllegalStateException.class, () -> transfer.run(this));
        assertEquals(0, hides);
        assertTrue(manager.moved.isEmpty());
    }

    @Test public void changedOwnershipDuringHideCancelsMoveAndReveals() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueueEmpty();
        assertThrows(IllegalStateException.class, () -> transfer.run(this));
        assertTrue(manager.moved.isEmpty());
        assertEquals(1, hides);
        assertEquals(1, shows);
    }

    @Test public void moveThrowingAfterTheSystemAppliedItStillTriggersRollback() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.moveError = new IllegalStateException("binder failure");
        manager.enqueue(destination);
        manager.enqueue(destination);
        manager.enqueue(source);
        assertThrows(ReflectiveOperationException.class, () -> transfer.run(this));
        // The fake only logs moves that return normally. The first move threw.
        assertEquals(List.of("41->7"), manager.moved);
        assertEquals(2, shows);
        assertEquals(0, warnings);
    }

    @Test public void missingFirstArrivalSnapshotRollsBackOnlyAfterFreshVerification() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.enqueueEmpty();
        manager.enqueue(destination);
        manager.enqueue(destination);
        manager.enqueue(source);
        assertThrows(IllegalStateException.class, () -> transfer.run(this));
        assertEquals(List.of("41->9", "41->7"), manager.moved);
        assertEquals(2, shows);
        assertEquals(0, warnings);
    }

    @Test public void failedRevealReturnsTaskAndShowsOnOriginalDisplay() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.enqueue(destination);
        manager.enqueue(destination);
        manager.enqueue(destination);
        manager.enqueue(source);
        showFailures = 2;
        assertEquals("show failed", assertThrows(Exception.class, () -> transfer.run(this)).getMessage());
        assertEquals(List.of("41->9", "41->7"), manager.moved);
        assertEquals(3, shows);
        assertEquals(0, warnings);
    }

    @Test public void failedRevealAndTransientRollbackReadStillMoveBackAndShow() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.enqueue(destination);
        manager.enqueueError(new IllegalStateException("transient lookup failure"));
        manager.enqueue(destination);
        manager.enqueue(destination);
        manager.enqueue(source);
        showFailures = 2;
        assertEquals("show failed", assertThrows(Exception.class, () -> transfer.run(this)).getMessage());
        assertEquals(List.of("41->9", "41->7"), manager.moved);
        assertEquals(2, hides);
        assertEquals(3, shows);
    }

    @Test public void retryNeverSubstitutesAnUnrelatedTask() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.enqueue(destination);
        manager.enqueueError(new IllegalStateException("transient lookup failure"));
        manager.enqueue(new FakeRootTaskInfo(41, 9, 10, new Object(), "notes"));
        showFailures = 2;
        assertThrows(Exception.class, () -> transfer.run(this));
        assertEquals(List.of("41->9"), manager.moved);
        assertEquals(1, hides);
        assertEquals(2, shows);
    }

    @Test public void retainedDestinationIsRevealedAfterBothRollbackShowsFail() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.fallbackRoots = List.of(destination);
        showFailures = 4;
        assertEquals(9, transfer.run(this).displayId);
        assertEquals(List.of("41->9", "41->7"), manager.moved);
        assertEquals(5, shows);
    }

    @Test public void failedRollbackKeepsVerifiedDestinationInsteadOfReleasingIt() throws Exception {
        LiveDisplayTransfer transfer = prepare();
        manager.enqueue(source);
        manager.enqueue(source);
        manager.fallbackRoots = List.of(destination);
        showFailures = 2;
        assertEquals(9, transfer.run(this).displayId);
        assertEquals(List.of("41->9", "41->7"), manager.moved);
        assertEquals(1, warnings);
    }

    @Test public void samePackageOrIdIsInsufficientForRollback() throws Exception {
        for (FakeRootTaskInfo other : List.of(
                new FakeRootTaskInfo(42, 9, 10, token, "notes"),
                new FakeRootTaskInfo(41, 9, 0, token, "notes"),
                new FakeRootTaskInfo(41, 9, 10, new Object(), "notes"),
                new FakeRootTaskInfo(41, 9, 10, null, "notes"),
                new FakeRootTaskInfo(41, 8, 10, token, "notes"))) {
            manager.moved.clear();
            LiveDisplayTransfer transfer = prepare();
            manager.enqueue(source);
            manager.enqueue(source);
            manager.enqueueError(new IllegalStateException("read failed"));
            manager.fallbackRoots = List.of(other);
            assertThrows(Exception.class, () -> transfer.run(this));
            assertEquals(List.of("41->9"), manager.moved);
        }
    }
}
