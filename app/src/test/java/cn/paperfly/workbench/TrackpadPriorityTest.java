package cn.paperfly.workbench;

import cn.paperfly.workbench.model.TrackpadConfig;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrackpadPriorityTest {
    private static final TrackpadConfig MAC = TrackpadConfig.DEFAULT.with(TrackpadConfig.Option.DRAG_PRIORITY, true);
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    private final List<Integer> requests = new ArrayList<>(), failures = new ArrayList<>();
    private int response = ThreeFingerLease.PAUSED;
    private final TrackpadPriority control = new TrackpadPriority(queue::add, Runnable::run, Runnable::run,
            display -> { requests.add(display); return response; }, failures::add);

    @Before public void openInitialSession() { assertTrue(control.attachSession()); }

    private void flush() {
        while (!queue.isEmpty()) queue.removeFirst().run();
    }

    private void show() { control.update(17, MAC, true, true, false); }

    @Test public void onlyAnOptedInForegroundMacPadRequestsAccess() {
        control.update(17, TrackpadConfig.DEFAULT, true, true, false);
        control.update(17, MAC.withPreset(TrackpadConfig.Preset.COMPATIBLE), true, true, false);
        control.update(17, MAC.withPreset(TrackpadConfig.Preset.CLASSIC), true, true, false);
        control.update(0, MAC, true, true, false);
        control.update(17, MAC, true, false, false);
        control.update(17, MAC, false, true, false);
        control.update(17, MAC, true, true, true);
        assertTrue(queue.isEmpty());
        show();
        show();
        flush();
        assertEquals(Arrays.asList(17), requests);
    }

    @Test public void allExitPathsReleaseAndReenterWithoutPolling() {
        for (int i = 0; i < 6; i++) {
            show();
            flush();
            control.update(i == 0 ? 0 : 17, i == 1 ? TrackpadConfig.DEFAULT
                    : i == 2 ? MAC.withPreset(TrackpadConfig.Preset.CLASSIC) : MAC, i != 3, i != 4, i == 5);
            flush();
        }
        assertEquals(Arrays.asList(17,0,17,0,17,0,17,0,17,0,17,0), requests);
        assertTrue(failures.isEmpty());
    }

    @Test public void staleRequestsNeverDisableAfterALeaveOrRestoreOverANewSession() {
        show();
        control.update(0, MAC, false, false, false);
        flush();
        assertEquals(Arrays.asList(0), requests);
        show();
        flush();
        control.update(0, MAC, false, false, false);
        control.update(23, MAC, true, true, false);
        flush();
        assertEquals(Arrays.asList(0, 17, 0, 23), requests);
    }

    @Test public void replacingAWorkspaceWaitsForItsFirstWindowOnTheSameMonitor() {
        show();
        flush();
        control.update(17, MAC, true, true, true);
        flush();
        show(); // Dismissal can post a pause just before the switch starts.
        control.detachSession();
        show();
        flush();
        assertFalse(control.requested());
        assertEquals(Arrays.asList(17, 0, 0), requests);
        assertTrue(control.attachSession());
        show();
        assertFalse(control.attachSession());
        show();
        flush();
        assertEquals(Arrays.asList(17, 0, 0, 17), requests);
    }

    @Test public void aVerifiedSessionCanResumeAfterFailedHandoffWithoutOpeningANewWindow() {
        show();
        flush();
        control.detachSession();
        flush();
        show();
        assertTrue(queue.isEmpty());
        assertTrue(control.attachSession());
        show();
        flush();
        assertEquals(Arrays.asList(17, 0, 17), requests);
    }

    @Test public void screenHandoffCancelsTheDeferredPauseButNeverDefersRelease() {
        ArrayDeque<Runnable> navigation = new ArrayDeque<>();
        TrackpadPriority deferred = new TrackpadPriority(queue::add, Runnable::run, navigation::add,
                display -> { requests.add(display); return response; }, failures::add);
        deferred.attachSession();
        deferred.update(17, MAC, true, true, false);
        assertTrue(queue.isEmpty());
        deferred.update(17, MAC, true, true, true);
        flush();
        assertEquals(Arrays.asList(0), requests);
        navigation.remove().run();
        assertTrue(queue.isEmpty());
    }

    @Test public void unavailableReportsOnceAndAlreadyOffIsSuccess() {
        response = ThreeFingerLease.UNAVAILABLE;
        show();
        flush();
        show();
        flush();
        control.update(0, MAC, false, false, false);
        response = ThreeFingerLease.ALREADY_OFF;
        show();
        flush();
        assertEquals(Arrays.asList(ThreeFingerLease.UNAVAILABLE), failures);
    }
}
