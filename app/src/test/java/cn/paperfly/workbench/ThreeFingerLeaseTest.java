package cn.paperfly.workbench;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.NonWritableChannelException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static cn.paperfly.workbench.ThreeFingerLease.*;

public class ThreeFingerLeaseTest {
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    private String value = "1", up = "memory";
    private boolean pending, failMark, denyRestore, lostReply, rejectWrite;
    private final List<String> writes = new ArrayList<>();
    private final Switch settings = new Switch() {
        @Override public String read(String key) {
            if (MASTER.equals(key)) return value;
            if ("three_gesture_up".equals(key)) return up;
            return "none";
        }

        @Override public void writeMaster(String next) {
            assertTrue(pending);
            writes.add(next);
            if (denyRestore && next.equals("1")) throw new SecurityException();
            if (!rejectWrite) value = next;
            if (lostReply && next.equals("0")) throw new IllegalStateException();
        }
    };
    private final Journal journal = new Journal() {
        @Override public boolean pending() { return pending; }
        @Override public void mark(boolean next) throws IOException {
            if (failMark) throw new IOException();
            pending = next;
        }
    };
    private final ThreeFingerLease lease = new ThreeFingerLease(settings, journal);

    @Test public void existingDisabledOrUnrecognizedSettingsAreNeverWritten() {
        for (String original : new String[]{"0", "false", "-1", "", null}) {
            value = original;
            assertEquals("0".equals(original) ? ALREADY_OFF : UNAVAILABLE, lease.pause());
            assertTrue(lease.restore());
            assertEquals(original, value);
        }
        value = "1";
        up = "none";
        assertEquals(UNAVAILABLE, lease.pause());
        assertFalse(pending);
        assertTrue(writes.isEmpty());
    }

    @Test public void activeBindingOtherThanScreenshotIsEnoughAndReadsDoNotWrite() {
        assertEquals(ENABLED, lease.inspect());
        assertTrue(writes.isEmpty());
        assertEquals(PAUSED, lease.pause());
        assertEquals(PAUSED, lease.inspect());
        assertEquals(PAUSED, lease.pause());
        assertTrue(lease.restore());
        assertTrue(lease.restore());
        assertEquals(Arrays.asList("0", "1"), writes);
        assertFalse(pending);
    }

    @Test public void noWriteWithoutRecoveryAndRejectedWritesLeaveNoClaim() {
        failMark = true;
        assertEquals(UNAVAILABLE, lease.pause());
        assertTrue(writes.isEmpty());
        failMark = false;
        rejectWrite = true;
        assertEquals(UNAVAILABLE, lease.pause());
        assertFalse(pending);
        assertEquals("1", value);
        assertEquals(Arrays.asList("0"), writes);
    }

    @Test public void ambiguousWriteIsRolledBackAndFailuresRetainTheMarkerForRecovery() {
        lostReply = true;
        assertEquals(UNAVAILABLE, lease.pause());
        assertFalse(pending);
        assertEquals("1", value);
        denyRestore = true;
        assertEquals(RESTORE_PENDING, lease.pause());
        assertEquals("0", value);
        assertTrue(pending);
        denyRestore = false;
        assertTrue(new ThreeFingerLease(settings, journal).recover());
        assertEquals("1", value);
        assertFalse(pending);
    }

    @Test public void interruptedSessionIsRecoveredOnceAndOnlyWhenMarked() {
        value = "0";
        assertTrue(lease.recover());
        assertTrue(writes.isEmpty());
        value = "1";
        assertEquals(PAUSED, lease.pause());
        assertTrue(new ThreeFingerLease(settings, journal).recover());
        assertTrue(new ThreeFingerLease(settings, journal).recover());
        assertEquals(Arrays.asList("0", "1"), writes);
    }

    @Test public void neverOverwriteAnExternalChangeOrMistakeReadFailureForRestoration() {
        assertEquals(PAUSED, lease.pause());
        value = null;
        assertFalse(lease.restore());
        assertTrue(pending);
        value = "vendor-value";
        assertTrue(lease.restore());
        assertEquals(Arrays.asList("0"), writes);
        assertFalse(pending);
    }

    @Test public void interruptedPreflightClearsOnlyTheMarkerEvenIfCleanupNeedsARetry() {
        ThreeFingerLease interrupted = new ThreeFingerLease(settings, new Journal() {
            @Override public boolean pending() { return pending; }
            @Override public void mark(boolean state) throws IOException {
                if (state) {
                    value = "0"; // An outside change during the write-ahead flush.
                    failMark = true;
                    pending = true;
                } else {
                    journal.mark(false);
                }
            }
        });
        assertEquals(RESTORE_PENDING, interrupted.pause());
        assertTrue(pending);
        assertEquals(ALREADY_OFF, interrupted.inspect());
        failMark = false;
        assertTrue(interrupted.restore());
        assertFalse(pending);
        assertTrue(writes.isEmpty());
        assertEquals("0", value);
    }

    @Test public void failedCleanupAfterRestoreNeverReenablesAUserDisabledSwitch() {
        assertEquals(PAUSED, lease.pause());
        failMark = true;
        assertFalse(lease.restore());
        assertEquals("1", value);
        value = "0";
        failMark = false;
        assertTrue(lease.restore());
        assertEquals("0", value);
        assertEquals(Arrays.asList("0", "1"), writes);
        assertFalse(pending);
    }

    @Test public void failedTruncationReleasesTheChannelAndFileLock() throws Exception {
        Path path = tmp.newFile().toPath();
        Files.write(path, new byte[]{1});
        FileChannel reader = FileChannel.open(path);
        FileLock lock = reader.lock(0L, Long.MAX_VALUE, true);
        try {
            ThreeFingerJournal.clearAndClose(reader);
            fail("read-only channel cannot truncate");
        } catch (NonWritableChannelException expected) {
            assertFalse(reader.isOpen());
            assertFalse(lock.isValid());
        }
        ThreeFingerJournal retry = new ThreeFingerJournal(path);
        retry.mark(false);
        assertFalse(retry.pending());
        retry.mark(true);
        retry.mark(false);
        assertEquals(0L, Files.size(path));
    }

    @Test public void aTransientFailureReadingTheJournalRetriesRecovery() {
        ThreeFingerLease recovered = new ThreeFingerLease(settings, new Journal() {
            boolean fail = true;
            @Override public boolean pending() throws IOException {
                if (fail) {
                    fail = false;
                    throw new IOException();
                }
                return pending;
            }
            @Override public void mark(boolean state) { pending = state; }
        });
        value = "0";
        pending = true;
        assertFalse(recovered.recover());
        assertTrue(recovered.restore());
        assertEquals("1", value);
        assertFalse(pending);
    }

    @Test public void rejectedMarkDoesNotOverwriteThePreviousHelpersRecovery() throws Exception {
        Path path = tmp.newFile().toPath();
        Files.write(path, new byte[]{1});
        ThreeFingerJournal fresh = new ThreeFingerJournal(path);
        try {
            fresh.mark(true);
            fail("a pending marker must be recovered first");
        } catch (IOException expected) {
            assertArrayEquals(new byte[]{1}, Files.readAllBytes(path));
        }
        assertTrue(fresh.pending());
        fresh.mark(false);
        assertFalse(fresh.pending());
    }

    @Test public void malformedRecoveryFilesAndOverlappingHelpersCannotClaimTheSwitch() throws Exception {
        Path path = tmp.getRoot().toPath().resolve("marker");
        ThreeFingerJournal first = new ThreeFingerJournal(path);
        assertFalse(first.pending());
        assertFalse(Files.exists(path));
        Files.write(path, new byte[]{3});
        assertFalse(first.pending());
        Files.delete(path);
        first.mark(true);
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(path));
        ThreeFingerLease contender = new ThreeFingerLease(settings, new ThreeFingerJournal(path));
        assertFalse(contender.recover());
        assertEquals(RESTORE_PENDING, contender.pause());
        assertTrue(writes.isEmpty());
        first.mark(false);
        assertEquals(0, Files.size(path));
        assertTrue(contender.restore()); // Retry a failed startup read after the previous holder exits.
        Files.write(path, new byte[]{1});
        assertTrue(first.pending());
        first.mark(false);
        assertFalse(first.pending());
    }
}
