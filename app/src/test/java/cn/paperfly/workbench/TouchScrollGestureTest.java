package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TouchScrollGestureTest {
    private static final class Trace implements TouchScrollGesture.Sink {
        final List<Float> positions = new ArrayList<>();
        String events = "";
        boolean failed, pressed;
        int display = 7;
        public int down(float y) {
            assertFalse(pressed);
            if (display <= 0) return -1;
            pressed = true;
            events += "D";
            positions.add(y);
            return display;
        }
        public boolean move(float y) {
            assertTrue(pressed);
            events += "M";
            positions.add(y);
            return !failed;
        }
        public void up(float y) {
            assertTrue(pressed);
            pressed = false;
            events += "U";
            positions.add(y);
        }
        public void cancel(float y) {
            assertTrue(pressed);
            pressed = false;
            events += "C";
            positions.add(y);
        }
    }

    private final Trace trace = new Trace();
    private final TouchScrollGesture stroke = new TouchScrollGesture(trace);

    @Test public void synchronousEndDuringWheelDispatchDoesNotBlockNextAcquisition() {
        assertTrue(stroke.beginWheel(0, 1));
        stroke.end(false); // A focus change inside the dispatch callback.
        assertTrue(stroke.beginWheel(0, 1));
        assertFalse(stroke.beginWheel(0, 1));
        stroke.end(false);
        assertFalse(stroke.beginWheel(1, 0));
        assertFalse(stroke.beginWheel(0, 1));
        stroke.end(false);
        assertTrue(stroke.beginWheel(0, -1));
    }

    @Test public void firstTickClearsSlopThenMovesReversesAndLiftsWithSingleUp() {
        assertTrue(stroke.start(400, 0, 800, 320));
        assertTrue(stroke.advance(-.125f));
        assertTrue(stroke.advance(.25f));
        assertEquals(7, stroke.end(false));
        assertEquals(-1, stroke.end(false));
        assertEquals("DMMMU", trace.events);
        assertEquals(List.of(400f, 380f, 368f, 392f, 392f), trace.positions);
    }

    @Test public void bothEdgesAndLongTravelStaySingleStrokeInsideClippedPane() {
        assertTrue(stroke.start(100, 100, 301, 160, true));
        assertTrue(stroke.advance(-1));
        assertTrue(stroke.advance(-1));
        assertTrue(stroke.advance(-5)); // Already clamped at min: no duplicate DOWN or extra MOVE.
        assertTrue(stroke.advance(30)); // Reverse all the way to max within the same stroke.
        assertTrue(stroke.advance(1));  // Already clamped at max: stays single stroke.
        assertEquals(7, stroke.end(false));
        assertEquals("DMMMMU", trace.events);
        for (float y : trace.positions) assertTrue(y > 100 && y < 301);
        assertTrue(trace.positions.get(2) < trace.positions.get(0));
        assertEquals(101f, trace.positions.get(3), 0f);
        assertEquals(299f, trace.positions.get(4), 0f);
        assertEquals(299f, trace.positions.get(5), 0f);
    }

    @Test public void coverSafeCancelModeReanchorsAtEdgesAndNeverEmitsUp() {
        assertTrue(stroke.start(100, 100, 301, 160, false));
        assertTrue(stroke.advance(-1));
        assertTrue(stroke.advance(-1));
        assertTrue(stroke.advance(30));
        assertTrue(stroke.advance(1));
        assertEquals(7, stroke.end(false));
        assertEquals("DMMCDMMCDMMCDMMC", trace.events);
        for (float y : trace.positions) assertTrue(y > 100 && y < 301);
        assertTrue(trace.positions.get(2) < trace.positions.get(0));
        assertTrue(trace.positions.get(14) > trace.positions.get(12));
    }

    @Test public void singleStrokeIdleInterruptLocksRemainderAndStaleTargetDowngradesUpToCancel() {
        assertTrue(stroke.start(400, 0, 800, 320, true));
        assertTrue(stroke.advance(-.5f));
        stroke.interrupt(); // Motionless timeout in single-stroke mode locks out any second DOWN.
        assertFalse(stroke.advance(-.5f));
        assertFalse(stroke.advance(.5f));
        assertEquals(7, stroke.end(false));
        assertEquals("DMMC", trace.events);

        // If the canvas generation becomes invalid between the last MOVE and lift, send CANCEL.
        assertTrue(stroke.start(400, 0, 800, 320, true));
        assertTrue(stroke.advance(-.5f));
        assertEquals(7, stroke.end(false, false));
        assertEquals("DMMCDMMC", trace.events);
    }

    @Test public void idleCancelPreventsLaterUpAndFailedMoveClosesImmediately() {
        assertTrue(stroke.start(200, 130, 300, 160));
        assertTrue(stroke.advance(-.5f));
        stroke.cancel();
        assertEquals(7, stroke.end(false));
        assertEquals("DMMC", trace.events);

        assertTrue(stroke.start(200, 130, 300, 160));
        assertTrue(stroke.advance(-.5f));
        stroke.cancel();
        trace.failed = true;
        assertFalse(stroke.advance(.5f));
        stroke.cancel();
        assertEquals("DMMCDMMCDMC", trace.events);
        assertFalse(trace.pressed);
    }

    @Test public void interruptedBackgroundScrollRestoresFocusOnceAndNeverEmitsUp() {
        assertTrue(stroke.start(400, 0, 800, 320));
        assertTrue(stroke.advance(-.5f));
        stroke.interrupt();
        trace.display = 9; // A replacement window is now under the cursor.
        assertTrue(stroke.interrupted());
        assertFalse(stroke.start(400, 0, 800, 320));
        assertFalse(stroke.advance(-.5f));
        assertEquals("DMMC", trace.events);
        assertEquals(7, stroke.end(false));
        assertEquals(-1, stroke.end(false));
        assertFalse(stroke.interrupted());
        assertTrue(stroke.start(400, 0, 800, 320));
        assertTrue(stroke.advance(-.5f));
        assertEquals(9, stroke.end(false));
        assertEquals("DMMCDMMU", trace.events);
    }

    @Test public void onlySuccessfulDownNeedsFocusRestoredEvenAfterIdleOrFailedRestart() {
        assertTrue(stroke.start(400, 0, 800, 320));
        trace.display = -1;
        assertFalse(stroke.advance(.5f));
        assertEquals(-1, stroke.end(false));

        trace.display = 8;
        assertTrue(stroke.start(400, 0, 800, 320));
        assertTrue(stroke.advance(.5f));
        stroke.cancel(); // The motionless guard released the finger.
        trace.display = -1;
        assertFalse(stroke.advance(.5f));
        stroke.interrupt();
        assertEquals(8, stroke.end());
        assertEquals("DMMC", trace.events);
    }

    @Test public void invalidBoundsAndZeroTravelNeverPress() {
        assertFalse(stroke.start(42, 42, 62, 320));
        assertFalse(stroke.start(19, 20, 320, 240));
        assertFalse(stroke.start(320, 20, 320, 240));
        assertFalse(stroke.start(Float.NaN, 20, 320, 240));
        assertTrue(stroke.start(100, 20, 320, 240));
        assertFalse(stroke.advance(Float.NaN));
        assertTrue(stroke.advance(0));
        stroke.end(false);
        assertEquals("", trace.events);
    }
}
