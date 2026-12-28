package cn.paperfly.workbench.external;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalReconnectTest {
    private static DisplayInfo panel(int id, String name, int hz) {
        return new DisplayInfo(id, name, 1920, 1080, 1920, 1080, 160, hz, id + 1, 0,
                Collections.singletonList(new DisplayModeInfo(id + 1, 1920, 1080, hz)));
    }

    private final DisplayInfo original = panel(3, "Panel", 60);
    private final ExternalReconnect lost = new ExternalReconnect(original, 100);

    @Test public void pendingEntryUsesNewestMetricsOfAnUninterruptedConnection() {
        ExternalReconnect.Connection connection = new ExternalReconnect.Connection();
        int tap = connection.generation();
        DisplayInfo faster = panel(3, "Panel", 120);
        assertFalse(connection.replaced(original, faster));
        assertSame(faster, connection.resolve(tap, faster));
        DisplayInfo resized = new DisplayInfo(3, "Panel", 2560, 1440, 240, 120);
        assertFalse(connection.replaced(faster, resized));
        assertSame(resized, connection.resolve(tap, resized));
    }

    @Test public void disconnectInvalidatesPendingEntryEvenWhenIdAndNameAreReused() {
        ExternalReconnect.Connection connection = new ExternalReconnect.Connection();
        int tap = connection.generation();
        assertTrue(connection.replaced(original, null));
        DisplayInfo replugged = panel(3, "Panel", 60);
        assertFalse(connection.replaced(null, replugged));
        assertNull(connection.resolve(tap, replugged));
        assertSame(replugged, connection.resolve(connection.generation(), replugged));
    }

    @Test public void replacementOutputCannotInheritAQueuedEntry() {
        for (DisplayInfo next : Arrays.asList(panel(7, "Panel", 60), panel(3, "Other", 60))) {
            ExternalReconnect.Connection connection = new ExternalReconnect.Connection();
            int tap = connection.generation();
            assertTrue(connection.replaced(original, next));
            assertNull(connection.resolve(tap, next));
            assertTrue(connection.replaced(next, original));
            assertNull(connection.resolve(tap, original));
        }
    }

    @Test public void onlyOriginalConnectionReattachesAutomaticallyWithinDeadline() {
        DisplayInfo current = panel(3, "Panel", 120);
        assertSame(current, lost.target(Arrays.asList(panel(1, "Other", 60), current), 500, null));
        assertNull(lost.target(Collections.singletonList(panel(3, "Other", 60)), 500, null));
        assertNull(lost.target(Collections.emptyList(), 200, null));
        assertSame(original, lost.target(Collections.singletonList(original), 5099, null));
        assertNull(lost.target(Collections.singletonList(original), 5100, null));
        assertTrue(lost.expired(5100));
    }

    @Test public void evenAnIdenticalPanelWithNewIdRequiresPhoneConfirmation() {
        DisplayInfo replacement = panel(7, "Panel", 60);
        assertEquals(ExternalDisplayPreferences.profileKey(original), ExternalDisplayPreferences.profileKey(replacement));
        assertNull(lost.target(Collections.singletonList(replacement), 500, null));
        assertSame(replacement, lost.target(Collections.singletonList(replacement), 500, replacement));
        assertNull(lost.target(Collections.singletonList(replacement), 5100, null));
        assertSame(replacement, lost.target(Collections.singletonList(replacement), 5300, replacement));
    }

    @Test public void staleTapCannotAuthorizeAnotherConnectionOrAmbiguousList() {
        DisplayInfo offered = panel(7, "Panel", 60);
        DisplayInfo replacement = panel(8, "Panel", 60);
        assertNull(lost.target(Collections.emptyList(), 500, offered));
        assertNull(lost.target(Arrays.asList(offered, replacement), 500, offered));
        assertNull(lost.target(Collections.singletonList(replacement), 500, offered));
        assertNull(lost.target(Collections.singletonList(panel(7, "Panel", 60)), 500, offered));
        assertNull(lost.target(Collections.singletonList(panel(7, "Other", 60)), 500, null));
    }

    @Test public void secondStopSchedulesOneWakeupBeforeDeadlineWithoutDisplayEvents() {
        ExternalReconnect.Reopens attempts = new ExternalReconnect.Reopens();
        assertEquals(0, attempts.delayMillis(1000));
        attempts.record(1000);
        ExternalReconnect second = new ExternalReconnect(original, 1010);
        long checkAt = 1010 + ExternalReconnect.SETTLE_MS;
        long delay = attempts.delayMillis(checkAt);
        assertTrue(delay > 0);
        long wakeAt = checkAt + delay;
        assertFalse(second.expired(wakeAt));
        assertEquals(0, attempts.delayMillis(wakeAt));
        assertSame(original, second.target(Collections.singletonList(original), wakeAt, null));
        attempts.record(wakeAt);
        assertTrue(attempts.delayMillis(wakeAt + 500) < 0);
        assertEquals(0, attempts.delayMillis(wakeAt + ExternalReconnect.GRACE_MS));
    }

    @Test public void deliberateNewSessionClearsTheRetryLimit() {
        ExternalReconnect.Reopens attempts = new ExternalReconnect.Reopens();
        attempts.record(1000);
        attempts.record(3000);
        assertTrue(attempts.delayMillis(4000) < 0);
        attempts.reset();
        assertEquals(0, attempts.delayMillis(4000));
    }
}
