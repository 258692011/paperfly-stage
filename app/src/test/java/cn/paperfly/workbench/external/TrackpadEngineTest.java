package cn.paperfly.workbench.external;

import android.view.MotionEvent;

import cn.paperfly.workbench.model.TrackpadConfig;
import cn.paperfly.workbench.model.TrackpadConfig.SwipeDirection;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TrackpadEngineTest {
    @Test public void displayOpeningAndRotationDoNotSynthesizeMouseMotion() {
        RecordingListener listener = new RecordingListener();
        TrackpadEngine pad = new TrackpadEngine(8, 1, listener);
        pad.setDisplaySize(1600, 900);
        pad.setDisplaySize(900, 1600);
        assertEquals(0f, listener.lastX, 0f);
        assertEquals(0f, listener.lastY, 0f);
        pad.triggerPrimaryClick();
        assertEquals(450f, listener.lastX, 0f);
        assertEquals(800f, listener.lastY, 0f);
    }

    @Test public void physicalMouseSharesStageCoordinatesWithTouchpad() {
        RecordingListener listener = new RecordingListener();
        TrackpadEngine pad = new TrackpadEngine(8, 1, listener);
        pad.setDisplaySize(3408, 2272);
        assertFalse(pad.positionMouse(0, 0, 0, 0, 0, 10));
        assertTrue(pad.positionMouse(2435, 1119, 0, 0, 2436, 1120));
        assertEquals(3407, pad.cursorX(), 0);
        assertEquals(2271, pad.cursorY(), 0);
        assertTrue(pad.positionMouse(-1, 501, 0, 0, 501, 1003));
        pad.onDown(10, 10, 1, 100);
        assertFalse(pad.positionMouse(400, 0, 0, 0, 501, 1003));
        pad.onUp(140);
        assertEquals(0, listener.lastX, 0);
        assertEquals(1135.5f, listener.lastY, 0);
        assertTrue(listener.events.contains("CLICK"));
    }

    @Test public void mouseReachesExternalEdgesWithoutEnteringThePhoneStatusBarOrKeyboard() {
        TrackpadEngine pad = new TrackpadEngine(8, 1, new RecordingListener());
        pad.setDisplaySize(1920, 1080);
        assertTrue(pad.positionMouse(32, 97, 32, 97, 1000, 1512));
        assertEquals(0f, pad.cursorX(), 0f);
        assertEquals(0f, pad.cursorY(), 0f);
        assertTrue(pad.positionMouse(1031, 1608, 32, 97, 1000, 1512));
        assertEquals(1919f, pad.cursorX(), 0f);
        assertEquals(1079f, pad.cursorY(), 0f);
        assertTrue(pad.positionMouse(0, 2012, 32, 97, 1000, 1512));
        assertEquals(0f, pad.cursorX(), 0f);
        assertEquals(1079f, pad.cursorY(), 0f);
        assertFalse(pad.positionMouse(42, 53, 32, 97, 1000, 1));
        assertEquals(1079f, pad.cursorY(), 0f);
    }

    @Test public void mouseSpeedSurvivesResizeAndChangingFingerSensitivity() {
        TrackpadEngine pad = new TrackpadEngine(8, 1, new RecordingListener());
        assertEquals(1.15f, pad.sensitivity(), 0);
        pad.setMouseSpeed(25);
        pad.setSensitivity(.85f);
        pad.setDisplaySize(3840, 2160);
        assertEquals(.85f, pad.sensitivity(), 0);
        pad.beginMouse(3).sample(3, 500, 300, 16, -12, 800, 600, MotionEvent.ACTION_HOVER_MOVE);
        pad.finishMouse();
        assertEquals(1922, pad.cursorX(), 0);
        assertEquals(1078.5f, pad.cursorY(), 0);
        pad.setSensitivity(1.55f);
        assertEquals(1.55f, pad.sensitivity(), 0);
        pad.beginMouse(3).sample(3, 516, 288, 16, -12, 800, 600, MotionEvent.ACTION_HOVER_MOVE);
        pad.finishMouse();
        assertEquals(1924, pad.cursorX(), 0);
        assertEquals(1077, pad.cursorY(), 0);
        pad.setMouseSpeed(100);
        assertEquals(1.55f, pad.sensitivity(), 0);
        pad.beginMouse(3).sample(3, 532, 276, 16, -12, 800, 600, MotionEvent.ACTION_MOVE);
        pad.finishMouse();
        assertEquals(1932, pad.cursorX(), 0);
        assertEquals(1071, pad.cursorY(), 0);
    }

    @Test public void desktopMouseSharesCoordinatesAndDefersToAnActiveFinger() {
        RecordingListener listener = new RecordingListener();
        TrackpadEngine pad = new TrackpadEngine(8, 1, listener);
        pad.setDisplaySize(1920, 1080);
        pad.beginMouse(3).sample(3, 500, 300, 16, -12, 800, 600, MotionEvent.ACTION_HOVER_MOVE);
        pad.finishMouse();
        pad.onDown(10, 10, 1, 100);
        assertNull(pad.beginMouse(3));
        pad.onUp(140);
        assertEquals(964, listener.lastX, 0);
        assertEquals(537, listener.lastY, 0);
        assertTrue(listener.events.contains("CLICK"));
    }

    @Test public void switchingFromPcToParallelModeKeepsMouseAnchoredWithoutTeleport() {
        RecordingListener listener = new RecordingListener();
        TrackpadEngine pad = new TrackpadEngine(8, 1, listener);
        pad.setDisplaySize(1920, 1080);
        pad.setMouseSpeed(50);

        // Move in PC mode so external cursor sits near center while hidden phone pointer is pinned at edge.
        MousePointer pointer = pad.beginMouse(7);
        pointer.sample(7, 1079, 2399, 40, -20, 1080, 2400, MotionEvent.ACTION_HOVER_MOVE);
        pad.finishMouse();
        assertEquals(970f, pad.cursorX(), 0f);
        assertEquals(535f, pad.cursorY(), 0f);

        // Click switches to PARALLEL mode; post-click HOVER_ENTER arrives at the pinned phone edge.
        pad.onMouseHoverExit();
        pointer = pad.beginMouse(7);
        pointer.sample(7, 1079, 2399, 0, 0, 1080, 2400, MotionEvent.ACTION_HOVER_ENTER);
        pad.finishMouse();
        assertEquals(970f, pad.cursorX(), 0f);
        assertEquals(535f, pad.cursorY(), 0f);

        // Subsequent travel and drag in PARALLEL stay isotropic at configured MouseSpeed.
        pointer = pad.beginMouse(7);
        pointer.sample(7, 1079, 2399, -20, 12, 1080, 2400, MotionEvent.ACTION_HOVER_MOVE);
        pad.finishMouse();
        assertEquals(965f, pad.cursorX(), 0f);
        assertEquals(538f, pad.cursorY(), 0f);
    }

    @Test public void touchpadMoveFollowedByMouseContinuesFromTouchpadCursorWithoutJump() {
        RecordingListener listener = new RecordingListener();
        TrackpadEngine pad = new TrackpadEngine(8, 1, listener);
        pad.setDisplaySize(1920, 1080);
        pad.setPadSize(1080, 800);
        pad.setMouseSpeed(50);

        // Move cursor with touchpad finger (resets mouse anchor on finger down).
        pad.resetMouse();
        pad.onDown(200, 200, 1, 100);
        pad.onMove(260, 240, 1, 120);
        pad.onUp(140);
        float afterPadX = pad.cursorX();
        float afterPadY = pad.cursorY();
        assertTrue(afterPadX > 960f);
        assertTrue(afterPadY > 540f);

        // Mouse re-engages at an unrelated phone coordinate: no teleport back to phone origin.
        MousePointer pointer = pad.beginMouse(7);
        pointer.sample(7, 10, 10, 0, 0, 1080, 2400, MotionEvent.ACTION_HOVER_ENTER);
        pad.finishMouse();
        assertEquals(afterPadX, pad.cursorX(), 0f);
        assertEquals(afterPadY, pad.cursorY(), 0f);

        pointer = pad.beginMouse(7);
        pointer.sample(7, 18, 14, 8, 4, 1080, 2400, MotionEvent.ACTION_HOVER_MOVE);
        pad.finishMouse();
        assertEquals(afterPadX + 2f, pad.cursorX(), 0.001f);
        assertEquals(afterPadY + 1f, pad.cursorY(), 0.001f);
    }

    private static final class RecordingListener implements TrackpadEngine.Listener {
        final List<String> events = new ArrayList<>();
        float lastX, lastY, secondaryX;
        float scrollX, scrollY;
        int scrollEnds;
        boolean nativeMomentum;
        final List<Boolean> scrollEndCancels = new ArrayList<>();
        @Override public boolean handlesScrollMomentum() { return nativeMomentum; }
        @Override public void onScrollEnd(boolean cancel) {
            scrollEnds++;
            scrollEndCancels.add(cancel);
        }
        SwipeDirection swipe;
        int frames;
        long wakeup;
        float pinchScale;

        @Override public void onRequestFrame() { frames++; }
        @Override public void onRequestWakeup(long uptimeMs) { wakeup = uptimeMs; }
        @Override public void onPinch(float x, float y, float scale, int phase) {
            events.add("PINCH_" + phase);
            pinchScale = scale;
        }
        @Override public void onSmartZoom(float x, float y) { events.add("ZOOM"); }

        @Override public void onCursorMoved(float x, float y, boolean dragging) { lastX = x; lastY = y; }
        @Override public void onPrimaryClick(float x, float y) { lastX = x; lastY = y; events.add("CLICK"); }
        @Override public void onPrimaryDragStart(float x, float y) { events.add("DRAG_START"); }
        @Override public void onPrimaryDragMove(float x, float y) { events.add("DRAG_MOVE"); }
        @Override public void onPrimaryDragEnd(float x, float y, boolean cancel) { events.add(cancel ? "DRAG_CANCEL" : "DRAG_END"); }
        @Override public void onSecondaryClick(float x, float y) {
            secondaryX = lastX = x;
            lastY = y;
            events.add("RIGHT_CLICK");
        }
        @Override public void onScroll(float x, float y, float h, float v) { scrollX += h; scrollY += v; events.add("SCROLL"); }
        @Override public void onShortcutSwipe(SwipeDirection direction) { swipe = direction; events.add("SWIPE_" + direction); }
    }

    @Test public void firstLiftPreservesVelocityButAPlantedFingerOrPauseDoesNot() {
        for (int gap : new int[] { 0, 105, 250 }) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(12, 3, r);
            e.onDown(100, 500, 1, 100);
            e.onPointerCountChanged(200, 500, 2, 120);
            e.onMove(200, 410, 2, 150);
            e.onMove(200, 320, 2, 180);
            float atLift = r.scrollY;
            e.onPointerCountChanged(70, 325, 1, 188);
            assertEquals(1, r.frames);
            if (gap == 0) e.onUp(188);
            else e.onMove(70, 330, 1, 202);
            e.onFrame(204);
            assertTrue(r.scrollY < atLift);
            for (int t = 220; t < 188 + gap; t += 16) e.onFrame(t);
            int requested = r.frames;
            if (gap > 0) e.onUp(188 + gap);
            assertEquals("final lift must not restart momentum", requested, r.frames);
            float afterLift = r.scrollY;
            e.onFrame(220 + gap);
            assertEquals(0f, r.scrollX, 0f);
            if (gap > 160) assertEquals(afterLift, r.scrollY, 0f);
            else assertTrue(r.scrollY < afterLift);
        }
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 3, r);
        e.onDown(200, 500, 2, 100);
        e.onMove(200, 300, 2, 155);
        e.onPointerCountChanged(70, 300, 1, 275);
        e.onUp(284);
        assertEquals(0, r.frames);
    }

    @Test public void sameTravelFasterReleaseGlidesFartherAndDoesNotDependOnFrameRate() {
        float medium = glideDistance(120, 16);
        float fast = glideDistance(40, 16);
        assertEquals(0, glideDistance(480, 16), 0f);
        assertTrue(medium > 0 && fast > 2 * medium);
        assertEquals(fast, glideDistance(40, 8), 0.04f);
        assertEquals(fast, glideDistance(40, 33), 0.04f);
        assertTrue(glideDistance(4, 16) <= 32.01f);
    }

    private static float glideDistance(int dragMs, int frameMs) {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 3, r);
        long lift = 100 + dragMs;
        e.onDown(200, 500, 2, 100);
        e.onMove(200, 320, 2, lift);
        e.onUp(lift);
        float atLift = r.scrollY;
        assertTrue(atLift < 0);
        for (int i = 1; i <= r.frames; i++) {
            assertTrue("frame loop must terminate", i * frameMs < 1300);
            float before = r.scrollY;
            e.onFrame(lift + (long) i * frameMs);
            assertTrue(r.scrollY <= before);
        }
        return atLift - r.scrollY;
    }

    @Test public void reversedNaturalDirectionAndPanoramicWindowSwitches() {
        for (boolean horizontal : new boolean[] { false, true }) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(10, 2, r);
            e.setNaturalScroll(false);
            e.setHorizontalMomentum(horizontal);
            e.onDown(200, 200, 2, 100);
            e.onMove(300, 200, 2, 145);
            e.onUp(150);
            float atLift = r.scrollX;
            assertTrue(atLift < 0f);
            e.onFrame(166);
            assertEquals(horizontal, r.scrollX < atLift);
            e.onDown(200, 200, 2, 200);
            e.onMove(208, 300, 2, 245);
            e.onUp(250);
            float vertical = r.scrollY, cross = r.scrollX;
            e.onFrame(266);
            assertTrue(r.scrollY < vertical);
            assertEquals(cross, r.scrollX, 0f);
        }
    }

    @Test public void brakingConsumesTheTapAndLaterFramesCannotRestartScroll() {
        for (int fingers : new int[] { 1, 2 }) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(10, 2, r);
            e.onDown(100, 100, 2, 100);
            e.onMove(100, 200, 2, 140);
            e.onUp(150);
            assertEquals(1, r.frames);
            float atLift = r.scrollY;
            e.onFrame(166);
            float step = r.scrollY - atLift;
            assertTrue(step > 0f);
            e.onFrame(182);
            assertTrue(r.scrollY - atLift - step < step);
            r.events.clear();
            e.onDown(100, 100, 1, 190);
            if (fingers == 2) e.onPointerCountChanged(150, 100, 2, 200);
            e.onUp(225);
            e.onFrame(500);
            assertTrue(r.events.isEmpty());
            e.onDown(100, 100, 1, 560);
            e.onUp(620);
            assertEquals("[CLICK]", r.events.toString());
        }
    }

    @Test public void cancellationResizeDirectionChangeOrLateFrameStopsPendingTravel() {
        for (int interrupt = 0; interrupt < 4; interrupt++) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(10, 2, r);
            e.onDown(100, 100, 2, 100);
            e.onMove(100, 200, 2, 140);
            e.onUp(150);
            float atLift = r.scrollY;
            if (interrupt == 0) e.onCancel();
            if (interrupt == 1) e.setDisplaySize(800, 600);
            if (interrupt == 2) e.setNaturalScroll(false);
            e.onFrame(interrupt == 3 ? 350 : 166);
            e.onFrame(366);
            assertEquals(1, r.frames);
            assertEquals(atLift, r.scrollY, 0f);
        }
    }

    @Test public void addingAFingerBackOrCancellingWhileLiftingBrakesImmediately() {
        for (boolean cancel : new boolean[] { false, true }) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(10, 2, r);
            e.onDown(100, 100, 2, 100);
            e.onMove(100, 200, 2, 140);
            e.onPointerCountChanged(50, 200, 1, 145);
            e.onFrame(160);
            float before = r.scrollY;
            if (cancel) e.onCancel();
            else e.onPointerCountChanged(100, 200, 2, 162);
            e.onFrame(176);
            e.onUp(184);
            e.onFrame(192);
            assertEquals(before, r.scrollY, 0f);
        }
    }

    @Test public void smallLiftJitterDoesNotEraseAFastStroke() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 3, r);
        e.onDown(200, 500, 2, 100);
        e.onMove(200, 350, 2, 155);
        e.onMove(200, 351, 2, 163);
        e.onPointerCountChanged(130, 350, 1, 168);
        float atLift = r.scrollY;
        e.onFrame(184);
        assertTrue(r.scrollY < atLift);
    }

    @Test public void changingDirectionBeforeReleaseDoesNotFlingBack() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(10, 2, r);
        e.onDown(100, 100, 2, 100);
        e.onMove(100, 280, 2, 140);
        e.onMove(100, 250, 2, 152);
        e.onUp(160);
        float atLift = r.scrollY;
        e.onFrame(176);
        assertTrue(r.scrollY < atLift);
    }

    @Test public void singleFingerTapTriggersPrimaryClickWithoutMovingCursor() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(12f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.onDown(200f, 200f, 1, 100L);
        engine.onUp(180L);
        assertEquals(1, rec.events.size());
        assertEquals("CLICK", rec.events.get(0));
        assertEquals(960f, engine.cursorX(), 0.01f);
        assertEquals(540f, engine.cursorY(), 0.01f);
    }

    @Test public void doubleTapAndHoldEntersDragAndReleasesOnUp() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.onDown(200f, 200f, 1, 100L);
        engine.onUp(150L);
        engine.onDown(200f, 200f, 1, 250L);
        assertFalse(engine.isDragging());
        engine.onMove(250f, 220f, 1, 280L);
        assertTrue(engine.isDragging());
        engine.onUp(320L);
        assertFalse(engine.isDragging());
        assertTrue(rec.events.contains("DRAG_START"));
        assertTrue(rec.events.contains("DRAG_MOVE"));
        assertTrue(rec.events.contains("DRAG_END"));
    }

    @Test public void twoFingerTapEmitsSecondaryClickAndTwoFingerDragEmitsScroll() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);

        engine.onDown(300f, 300f, 2, 100L);
        engine.onUp(190L);
        engine.onFrame(450L);
        assertEquals("RIGHT_CLICK", rec.events.get(0));

        rec.events.clear();
        engine.onDown(300f, 300f, 2, 500L);
        engine.onMove(300f, 240f, 2, 540L);
        engine.onUp(580L);
        assertTrue(rec.events.contains("SCROLL"));
        assertTrue(rec.scrollY < 0f);
    }

    @Test public void threeFingerSwipeTriggersDirectionalGesture() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.setConfig(new TrackpadConfig(TrackpadConfig.Preset.CLASSIC));
        engine.onDown(400f, 400f, 3, 100L);
        engine.onMove(620f, 410f, 3, 160L);
        engine.onUp(200L);
        assertEquals(SwipeDirection.RIGHT, rec.swipe);
    }

    @Test public void cursorMovementClampsWithinExternalDisplayBounds() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.onDown(0f, 0f, 1, 100L);
        engine.onMove(5000f, 5000f, 1, 120L);
        engine.onUp(150L);
        assertEquals(1919f, engine.cursorX(), 0.01f);
        assertEquals(1079f, engine.cursorY(), 0.01f);
    }

    @Test public void inputCodecClassifiesAsciiVsUnicodeCorrectly() {
        assertEquals(ExternalInputCodec.RelayStrategy.EMPTY, ExternalInputCodec.classifyRelayText(""));
        assertEquals(ExternalInputCodec.RelayStrategy.DIRECT_ASCII_KEYS, ExternalInputCodec.classifyRelayText("hello 123"));
        assertEquals(ExternalInputCodec.RelayStrategy.CLIPBOARD_PASTE_RELAY, ExternalInputCodec.classifyRelayText("你好世界"));
        assertEquals(ExternalInputCodec.RelayStrategy.CLIPBOARD_PASTE_RELAY, ExternalInputCodec.classifyRelayText("line1\nline2"));
        assertEquals(ExternalInputCodec.KEYCODE_A, ExternalInputCodec.keyCodeForAscii('a'));
        assertEquals(ExternalInputCodec.KEYCODE_A, ExternalInputCodec.keyCodeForAscii('A'));
    }

    private static void threeDown(TrackpadEngine e, long t) {
        e.onDown(100, 250, 1, t);
        e.onPointerCountChanged(150, 250, 2, t + 9, 100);
        e.onPointerCountChanged(200, 250, 3, t + 18);
    }

    @Test public void threeFingerDragCanRegripWithoutDropOrCursorJump() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        threeDown(e, 100);
        e.onMove(205, 252, 3, 130);
        assertTrue(r.events.isEmpty());
        e.onMove(245, 250, 3, 160);
        float atEdge = e.cursorX();
        e.onPointerCountChanged(295, 250, 2, 210);
        e.onMove(375, 250, 2, 220);
        e.onPointerCountChanged(305, 250, 1, 240);
        e.onUp(250);
        assertTrue(e.isDragging());
        assertEquals(600, r.wakeup);
        assertEquals(0, r.frames);
        threeDown(e, 480);
        e.onFrame(600);
        assertEquals(atEdge, e.cursorX(), 0f);
        e.onMove(214, 250, 3, 640);
        assertTrue(e.cursorX() > atEdge);
        e.onUp(670);
        e.onFrame(1019);
        assertTrue(e.isDragging());
        e.onFrame(1020);
        assertFalse(e.isDragging());
        assertEquals("[DRAG_START, DRAG_MOVE, DRAG_MOVE, DRAG_END]", r.events.toString());
    }

    @Test public void tapDuringGraceDropsWithoutClickEvenWhenTimerFiresDuringTap() {
        for (long drop : new long[] { 280, 620 }) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(12, 2, r);
            threeDown(e, 100);
            e.onMove(250, 250, 3, 160);
            e.onUp(250);
            e.onDown(100, 250, 1, drop - 25);
            if (drop == 620) e.onFrame(600);
            e.onUp(drop);
            e.onFrame(900);
            assertEquals("[DRAG_START, DRAG_MOVE, DRAG_END]", r.events.toString());
        }
    }

    @Test public void aFourthFingerCancelsAnActiveDragWithoutSwitchingApps() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        threeDown(e, 100);
        e.onMove(250, 250, 3, 160);
        e.onPointerCountChanged(240, 250, 4, 170);
        e.onMove(500, 250, 4, 230);
        e.onUp(250);
        assertEquals("[DRAG_START, DRAG_MOVE, DRAG_CANCEL]", r.events.toString());
    }

    @Test public void macAndCompatibleReserveFourFingersForShortcuts() {
        for (TrackpadConfig.Preset preset : new TrackpadConfig.Preset[] {
                TrackpadConfig.Preset.MAC, TrackpadConfig.Preset.COMPATIBLE }) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(12, 2, r);
            e.setConfig(new TrackpadConfig(preset));
            threeDown(e, 20);
            e.onPointerCountChanged(260, 250, 4, 60);
            e.onMove(260, 95, 4, 150);
            e.onMove(600, 250, 4, 180);
            e.onPointerCountChanged(200, 100, 3, 200);
            e.onMove(450, 100, 3, 220);
            e.onUp(280);
            assertEquals("[SWIPE_UP]", r.events.toString());
            if (preset == TrackpadConfig.Preset.COMPATIBLE) {
                threeDown(e, 300);
                e.onMove(420, 250, 3, 375);
                e.onUp(390);
                assertEquals("[SWIPE_UP]", r.events.toString());
            }
        }
    }

    @Test public void doubleTapClicksTwiceButSecondHoldArmsDragEvenWithAnEarlyWakeup() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        e.onDown(100, 40, 1, 100);
        e.onMove(102, 41, 1, 120);
        e.onUp(130);
        e.onDown(100, 40, 1, 180);
        e.onUp(230);
        e.onFrame(410);
        assertEquals("[CLICK, CLICK]", r.events.toString());
        e.onDown(100, 40, 1, 430);
        e.onUp(455);
        e.onDown(100, 40, 1, 530);
        e.onFrame(600);
        assertEquals(760, r.wakeup);
        e.onFrame(760);
        assertTrue(e.isDragging());
        e.onUp(790);
        assertEquals("[CLICK, CLICK, CLICK, DRAG_START, DRAG_END]", r.events.toString());
    }

    @Test public void twoFingerDoubleTapSuppressesBothSecondaryClicksEvenWithOppositeLiftOrder() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        for (int i = 0; i < 2; i++) {
            long t = 100 + 145L * i;
            e.onDown(100, 250, 1, t);
            e.onPointerCountChanged(200, 250, 2, t + 8, 200);
            e.onPointerCountChanged(i == 0 ? 100 : 300, 250, 1, t + 40);
            e.onUp(t + 55);
        }
        e.onFrame(1000);
        assertEquals("[ZOOM]", r.events.toString());
        e.setConfig(TrackpadConfig.DEFAULT.with(TrackpadConfig.Option.SMART_ZOOM, false));
        e.onDown(220, 250, 2, 1100);
        e.onUp(1150);
        assertEquals("[ZOOM, RIGHT_CLICK]", r.events.toString());
    }

    @Test public void lateWakeupDuringLongSecondTouchDoesNotLeakClickIntoNextSequence() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        e.onDown(200, 250, 2, 100);
        e.onUp(140);
        e.onDown(200, 250, 2, 300);
        e.onFrame(400);
        e.onUp(900);
        assertEquals("[RIGHT_CLICK]", r.events.toString());
        e.onDown(200, 250, 1, 1000);
        e.onUp(1030);
        assertEquals("[RIGHT_CLICK, CLICK]", r.events.toString());
    }

    @Test public void pinchUsesCumulativeSpanAndNeverFallsBackToScrollOrSecondaryClick() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(10, 2, r);
        e.onDown(100, 250, 1, 100);
        e.onPointerCountChanged(150, 250, 2, 109, 100);
        e.onMove(150, 250, 2, 130, 120);
        e.onMove(200, 350, 2, 180, 180);
        e.onPointerCountChanged(100, 250, 1, 210);
        assertEquals("PINCH_2", r.events.get(r.events.size() - 1));
        e.onMove(300, 250, 1, 230);
        e.onUp(250);
        e.onFrame(700);
        assertEquals("[PINCH_0, PINCH_1, PINCH_1, PINCH_2]", r.events.toString());
        assertEquals(1.8f, r.pinchScale, .001f);
        assertEquals(960, e.cursorX(), 0f);
    }

    @Test public void pinchCancellationAndDisabledPinchDoNotCommitAnAction() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(10, 2, r);
        e.onDown(100, 250, 1, 100);
        e.onPointerCountChanged(150, 250, 2, 109, 100);
        e.onMove(150, 250, 2, 130, 70);
        e.onPointerCountChanged(200, 250, 3, 170);
        e.onCancel();
        assertEquals("[PINCH_0, PINCH_1, PINCH_3]", r.events.toString());
        r.events.clear();
        e.setConfig(TrackpadConfig.DEFAULT.with(TrackpadConfig.Option.PINCH, false));
        e.onDown(100, 250, 1, 200);
        e.onPointerCountChanged(150, 250, 2, 209, 100);
        e.onMove(150, 250, 2, 230, 70);
        e.onUp(250);
        e.onFrame(550);
        assertTrue(r.events.isEmpty());
    }

    @Test public void momentumDecaysAndStopsImmediatelyOnNewContact() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        e.onDown(100, 100, 2, 50);
        e.onMove(100, 160, 2, 90, 100);
        e.onMove(100, 200, 2, 120, 160);
        e.onUp(140);
        assertEquals(1, r.frames);
        float atLift = r.scrollY;
        e.onFrame(156);
        float initial = r.scrollY - atLift;
        assertTrue(initial > 0f);
        e.onFrame(172);
        assertTrue(r.scrollY - initial - atLift < initial);
        float before = r.scrollY;
        e.onDown(350, 150, 1, 182);
        e.onFrame(188);
        e.onUp(218);
        assertFalse(r.events.contains("CLICK"));
        assertEquals(before, r.scrollY, 0f);
        assertFalse(r.events.contains("PINCH_0"));
        e.setNaturalScroll(false);
        e.onDown(100, 100, 2, 250);
        e.onMove(170, 100, 2, 300);
        e.onUp(310);
        for (int i = 1; i <= 56; i++) e.onFrame(310 + i * 16);
        int frames = r.frames;
        e.onFrame(1250);
        assertTrue(r.scrollX < 0f);
        assertEquals(frames, r.frames);
    }

    @Test public void staleOrDisabledMomentumNeverRequestsFrames() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        e.onDown(100, 100, 2, 100);
        e.onMove(100, 180, 2, 140);
        e.onUp(310);
        e.setConfig(TrackpadConfig.DEFAULT.with(TrackpadConfig.Option.INERTIA, false));
        e.onDown(100, 100, 2, 350);
        e.onMove(100, 180, 2, 390);
        e.onUp(420);
        assertEquals(0, r.frames);
    }

    @Test public void lockedDragAndPendingReleaseAreCancelledExactlyOnceOnRotationOrInterruption() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        e.setDragLocked(true);
        e.onDown(100, 100, 1, 100);
        e.onMove(200, 100, 1, 170);
        e.onUp(200);
        assertTrue(e.isDragLocked());
        e.setPadSize(1200, 800);
        e.onCancel();
        assertFalse(e.isDragging());
        threeDown(e, 230);
        e.onMove(300, 250, 3, 300);
        e.onUp(330);
        e.setDisplaySize(3408, 2272);
        e.cancelAll();
        e.onFrame(750);
        assertEquals("[DRAG_START, DRAG_MOVE, DRAG_CANCEL, DRAG_START, DRAG_MOVE, DRAG_CANCEL]", r.events.toString());
    }

    @Test public void smallerPadsIncreaseReachButDraggingStaysPrecise() {
        TrackpadEngine e = new TrackpadEngine(12, 2, null);
        e.setPadSize(1920, 1080);
        e.onDown(200, 250, 1, 100);
        e.onMove(300, 250, 1, 200);
        float full = e.cursorX() - 960;
        e.onUp(250);
        e.setPadSize(720, 1080);
        float start = e.cursorX();
        e.onDown(200, 250, 1, 300);
        e.onMove(300, 250, 1, 400);
        float compact = e.cursorX() - start;
        e.onUp(450);
        start = e.cursorX();
        e.onDown(200, 250, 3, 500);
        e.onMove(300, 250, 3, 600);
        assertTrue(compact > full);
        assertTrue(e.cursorX() - start < compact);
    }

    @Test public void staggeredMacFingersPromoteSmallMovementWithoutTapOrFling() {
        for (boolean scroll : new boolean[] {false, true}) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(12, 2, r);
            e.onDown(100, 250, 1, 100);
            e.onMove(111, 250, 1, 133);
            e.onPointerCountChanged(155, 250, 2, 145, 100);
            if (scroll) e.onMove(170, 250, 2, 176, 100);
            float cursor = e.cursorX();
            e.onPointerCountChanged(211, 250, 3, 201);
            assertEquals(cursor, e.cursorX(), 0f);
            e.onMove(254, 250, 3, 241);
            e.onUp(300);
            e.onFrame(652);
            assertEquals((scroll ? "[SCROLL, " : "[") + "DRAG_START, DRAG_MOVE, DRAG_END]", r.events.toString());
            assertEquals(0, r.frames);
        }
    }

    @Test public void extraFingerDuringEstablishedScrollCannotStartDrag() {
        for (boolean late : new boolean[] {false, true}) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = new TrackpadEngine(12, 2, r);
            e.onDown(100, 250, 1, 100);
            e.onPointerCountChanged(150, 250, 2, 130, 100);
            e.onMove(150, late ? 269 : 322, 2, 163, 100);
            e.onPointerCountChanged(200, 250, 3, late ? 510 : 178);
            e.onMove(270, 250, 3, 565);
            e.onUp(610);
            e.onFrame(1000);
            assertEquals("[SCROLL]", r.events.toString());
        }
    }

    @Test public void cancelledThreeFingerDragReportsOnceAndNeverClicksOrDrops() {
        RecordingListener r = new RecordingListener();
        TrackpadEngine e = new TrackpadEngine(12, 2, r);
        threeDown(e, 100);
        assertTrue(e.interruptedThreeFingerDrag());
        e.onMove(250, 250, 3, 160);
        assertTrue(e.interruptedThreeFingerDrag());
        e.onCancel();
        assertFalse(e.interruptedThreeFingerDrag());
        e.onUp(200);
        e.onFrame(900);
        assertEquals("[DRAG_START, DRAG_MOVE, DRAG_CANCEL]", r.events.toString());
        e.onDown(100, 100, 2, 1000);
        assertFalse(e.interruptedThreeFingerDrag());
    }

    @Test public void scrollEndsOnceOnCancelOrJoiningThirdFingerAndNeverOnTap() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10, 2, rec);
        engine.onDown(100, 200, 2, 10);
        engine.onUp(40);
        assertEquals(0, rec.scrollEnds);
        engine.onDown(100, 200, 2, 500);
        engine.onMove(100, 160, 2, 550);
        engine.onCancel();
        assertEquals(1, rec.scrollEnds);
        engine.onDown(100, 200, 2, 1000);
        engine.onMove(100, 170, 2, 1040);
        engine.onPointerCountChanged(120, 160, 3, 1060);
        assertEquals(2, rec.scrollEnds);
        engine.onUp(1110);
        assertEquals(2, rec.scrollEnds);
    }

    @Test public void momentumAndBrakingCloseOneStrokeWithoutClicking() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10, 2, rec);
        engine.onDown(100, 200, 2, 100);
        engine.onMove(100, 130, 2, 150);
        engine.onUp(160);
        engine.onFrame(176);
        assertEquals(0, rec.scrollEnds);
        engine.onDown(100, 130, 1, 190);
        engine.onUp(240);
        assertEquals(1, rec.scrollEnds);
        assertFalse(rec.events.contains("CLICK"));
        engine.onDown(100, 200, 2, 500);
        engine.onMove(100, 280, 2, 550);
        engine.onUp(560);
        for (int t = 576; t < 2100; t += 16) engine.onFrame(t);
        assertEquals(2, rec.scrollEnds);
        engine.setConfig(TrackpadConfig.DEFAULT.with(TrackpadConfig.Option.INERTIA, false));
        engine.onDown(100, 200, 2, 2200);
        engine.onMove(100, 250, 2, 2250);
        engine.onUp(2260);
        assertEquals(3, rec.scrollEnds);
    }

    private static TrackpadEngine phone(RecordingListener recorder, float density, int width) {
        TrackpadEngine engine = new TrackpadEngine(8f * density, density, recorder);
        engine.setPadSize(360f * density, 400f * density);
        engine.setDisplaySize(width, width * 9f / 16f);
        return engine;
    }

    @Test public void isolatedTapJitterAndAnUnsteadyLiftNeverMoveTheClickTarget() {
        for (int excursion : new int[] { 1, 5, 8, 9, 10, 12 }) {
            RecordingListener rec = new RecordingListener();
            TrackpadEngine e = phone(rec, 3f, 1920);
            e.onDown(400, 400, 1, 100);
            e.onMove(400 + excursion, 400, 1, 108);
            e.onMove(400 + excursion - 0.5f, 400, 1, 116);
            e.onMove(400 + excursion - 0.4f, 400, 1, 125);
            assertEquals(960f, e.cursorX(), 0f);
            e.onMove(400, 400, 1, 140);
            e.onUp(188);
            assertEquals("[CLICK]", rec.events.toString());
            assertEquals(960f, e.cursorX(), 0f);
        }
    }

    @Test public void deliberateSmallStepsStartEarlyAndStopWithoutClickingOrCoasting() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine e = phone(rec, 3f, 1920);
        e.onDown(400, 400, 1, 100);
        e.onMove(401, 400, 1, 110);
        assertEquals(960f, e.cursorX(), 0f);
        e.onMove(402, 400, 1, 120);
        assertTrue(e.cursorX() > 960f && e.cursorX() <= 962f);
        float x = e.cursorX();
        e.onMove(403, 400, 1, 130);
        assertTrue(e.cursorX() > x && e.cursorX() - x < 1f);
        e.onMove(402, 400, 1, 140);
        assertEquals(x, e.cursorX(), 0.001f);
        e.onUp(150);
        e.onFrame(300);
        assertEquals(x, e.cursorX(), 0.001f);
        assertEquals(0, rec.frames);
        assertTrue(rec.events.isEmpty());
    }

    private static float stroke(int interval, float density, int width, float distanceDp) {
        TrackpadEngine e = phone(null, density, width);
        e.onDown(200, 300, 1, 100);
        for (int ms = interval; ms < 160; ms += interval) {
            e.onMove(200 + distanceDp * density * ms / 160f, 300, 1, 100 + ms);
        }
        e.onMove(200 + distanceDp * density, 300, 1, 260);
        e.onUp(270);
        return (e.cursorX() - width * 0.5f) / width;
    }

    @Test public void sameFingerTravelAcrossSampleRatesPhonesAndMonitors() {
        float fraction = stroke(8, 3, 1920, 160f / 3f);
        assertTrue(fraction > 0.14f && fraction < 0.18f);
        for (int width : new int[] { 1920, 2560, 3840 }) {
            for (float density : new float[] { 2f, 2.625f, 3f, 4f }) {
                for (int ms : new int[] { 1, 2, 4, 8, 11, 16, 20 }) {
                    assertEquals(fraction, stroke(ms, density, width, 160f / 3f), 0.0001f);
                }
            }
        }
        assertTrue(stroke(8, 3, 3840, 104f) > 0.45f);
        assertTrue(stroke(8, 3, 3840, 8f) * 3840f < 27f);
    }

    @Test public void directionReversalSlowApproachAndNewGestureDiscardFastGain() {
        TrackpadEngine e = phone(null, 3, 3840);
        e.onDown(100, 150, 1, 100);
        e.onMove(160, 180, 1, 132);
        float fastX = e.cursorX(), fastY = e.cursorY();
        assertEquals(fastX - 1920f, 2f * (fastY - 1080f), 0.001f);
        e.onMove(159, 180, 1, 144);
        assertTrue(e.cursorX() < fastX && e.cursorX() >= fastX - 1.1f);
        assertEquals(fastY, e.cursorY(), 0f);
        e.onMove(119, 180, 1, 160);
        float before = e.cursorX();
        e.onMove(118, 180, 1, 172);
        assertTrue(e.cursorX() < before && e.cursorX() >= before - 1.1f);
        e.onMove(60, 180, 1, 190);
        float stopped = e.cursorX();
        e.onCancel();
        e.onDown(200, 150, 1, 200);
        e.onMove(199, 150, 1, 210);
        e.onMove(198, 150, 1, 220);
        assertEquals(stopped - 2f, e.cursorX(), 0.1f);
    }

    @Test public void earlyMotionCanJoinScrollAndGlideClosesOneCompatibilityStroke() {
        for (int delay : new int[] { 40, 180 }) {
            RecordingListener rec = new RecordingListener();
            TrackpadEngine e = phone(rec, 3, 1920);
            e.onDown(300, 480, 1, 100);
            e.onMove(301, 480, 1, 110);
            e.onMove(302, 480, 1, 120);
            float x = e.cursorX();
            e.onPointerCountChanged(380, 480, 2, 145, 156);
            e.onMove(380, 390, 2, 185, 156);
            e.onPointerCountChanged(300, 390, 1, 190);
            e.onFrame(206);
            assertEquals(0, rec.scrollEnds);
            e.onUp(190 + delay);
            if (delay > 160) assertEquals(1, rec.scrollEnds);
            else assertEquals(0, rec.scrollEnds);
            for (int i = 1; i < 80; i++) e.onFrame(190 + delay + i * 16L);
            e.cancelAll();
            assertEquals(1, rec.scrollEnds);
            assertEquals(x, e.cursorX(), 0f);
            assertTrue(rec.scrollY < 0);
            assertFalse(rec.events.contains("CLICK"));
        }
    }

    @Test public void repeatedTimestampDoesNotBoostTheFirstStepBackOrDropIt() {
        TrackpadEngine e = phone(null, 3, 1920);
        e.onDown(20, 30, 1, 100);
        e.onMove(72, 30, 1, 125);
        float before = e.cursorX();
        e.onMove(71, 30, 1, 125);
        assertTrue(e.cursorX() < before && e.cursorX() >= before - 1f);
    }

    @Test public void slowMotionWithSubPixelSamplesKeepsWorkingAfterPointerResets() {
        TrackpadEngine e = phone(null, 3f, 1920);
        e.onDown(150, 100, 1, 0);
        e.onMove(151, 100, 1, 10);
        e.onCancel();
        e.onDown(400, 300, 1, 80);
        e.onMove(402, 300, 1, 100);
        assertEquals(960f, e.cursorX(), 0f);
        e.onCancel();
        e.onDown(400, 300, 1, 150);
        for (int i = 1; i <= 12; i++) e.onMove(400 + i * 0.2f, 300, 1, 150 + i * 2);
        assertTrue(e.cursorX() > 961f && e.cursorX() < 962f);
    }

    @Test public void glideInterceptsOnlyTheTapThatActuallyStopsIt() {
        for (boolean brake : new boolean[] { true, false }) {
            RecordingListener rec = new RecordingListener();
            TrackpadEngine e = phone(rec, 2.625f, 1920);
            e.onDown(300, 600, 2, 100);
            e.onMove(300, 322, 2, 374);
            e.onPointerCountChanged(246, 322, 1, 374);
            e.onUp(384);
            int delay = brake ? 160 : 480;
            for (int dt = 16; dt <= delay; dt += 16) e.onFrame(374 + dt);
            e.onDown(520, 500, 1, 375 + delay);
            e.onUp(450 + delay);
            assertEquals(1, rec.scrollEnds);
            assertEquals(!brake, rec.events.contains("CLICK"));
        }
    }

    @Test public void reversingTapJitterIsNotASecondForwardStep() {
        for (int[] axis : new int[][] { {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1} }) {
            for (int[] trace : new int[][] { {8, 6, 7, 0}, {8, 6, 5, 3, 0}, {8, 6, 7, 8, 0} }) {
                RecordingListener r = new RecordingListener();
                TrackpadEngine e = phone(r, 3, 1920);
                e.onDown(400, 400, 1, 100);
                for (int i = 0; i < trace.length; i++) {
                    e.onMove(400 + axis[0] * trace[i], 400 + axis[1] * trace[i], 1, 108 + i * 8);
                    assertEquals(960f, e.cursorX(), 0f);
                    assertEquals(540f, e.cursorY(), 0f);
                }
                e.onUp(188);
                assertEquals("[CLICK]", r.events.toString());
            }
        }
    }

    private static void staggeredTap(TrackpadEngine e, long t) {
        e.onDown(100, 250, 1, t);
        e.onMove(101, 250, 1, t + 10);
        e.onMove(102, 250, 1, t + 20);
        e.onPointerCountChanged(200, 250, 2, t + 45, 196);
        e.onPointerCountChanged(102, 250, 1, t + 77);
        e.onUp(t + 90);
    }

    @Test public void earlyMicroMovementPreservesStaggeredSecondaryTapInAllPresets() {
        for (TrackpadConfig.Preset preset : TrackpadConfig.Preset.values()) {
            for (boolean smartZoom : new boolean[] { false, true }) {
                RecordingListener r = new RecordingListener();
                TrackpadEngine e = phone(r, 3, 1920);
                e.setConfig(new TrackpadConfig(preset).with(TrackpadConfig.Option.SMART_ZOOM, smartZoom));
                staggeredTap(e, 100);
                e.onFrame(480);
                assertEquals(preset.name(), "[RIGHT_CLICK]", r.events.toString());
                assertEquals(960f, e.cursorX(), 0f);
            }
        }
    }

    @Test public void earlyMicroMovementPreservesStaggeredTwoFingerDoubleTap() {
        for (TrackpadConfig.Preset preset : TrackpadConfig.Preset.values()) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = phone(r, 3, 1920);
            e.setConfig(new TrackpadConfig(preset));
            staggeredTap(e, 100);
            staggeredTap(e, 261);
            e.onFrame(740);
            assertEquals(preset.name(), "[ZOOM]", r.events.toString());
            assertEquals(960f, e.cursorX(), 0f);
        }
    }

    @Test public void realStrokeLateJoinAndBrakingCannotBecomeTwoFingerClicks() {
        for (TrackpadConfig.Preset preset : TrackpadConfig.Preset.values()) {
            RecordingListener r = new RecordingListener();
            TrackpadEngine e = phone(r, 3, 1920);
            e.setConfig(new TrackpadConfig(preset));
            for (boolean late : new boolean[] { false, true }) {
                long t = late ? 600 : 100;
                e.onDown(100, 250, 1, t);
                e.onMove(101, 250, 1, t + 10);
                e.onMove(102, 250, 1, t + 20);
                if (!late) {
                    e.onMove(115, 250, 1, t + 31);
                    e.onMove(102, 250, 1, t + 40);
                }
                e.onPointerCountChanged(200, 250, 2, t + (late ? 188 : 48), 196);
                e.onUp(t + 219);
                e.onFrame(t + 490);
                assertTrue(r.events.isEmpty());
            }
            e.onDown(200, 450, 2, 1200);
            e.onMove(200, 240, 2, 1300);
            e.onUp(1310);
            staggeredTap(e, 1340);
            e.onFrame(1790);
            assertEquals("[SCROLL]", r.events.toString());
            assertEquals(1, r.scrollEnds);
        }
    }

    @Test public void deferredSecondaryTargetsTheTapAndLeavesThePointerAtTheNewPosition() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine e = phone(rec, 3, 1920);
        e.onDown(200, 300, 2, 100);
        e.onUp(160);
        e.onDown(300, 290, 1, 230);
        e.onMove(301, 290, 1, 240);
        e.onMove(302, 290, 1, 250);
        float position = e.cursorX();
        assertTrue(position > 960f);
        e.onUp(268);
        e.onFrame(460);
        assertEquals("[RIGHT_CLICK]", rec.events.toString());
        assertEquals(960f, rec.secondaryX, 0f);
        assertEquals(position, rec.lastX, 0f);
        assertEquals(position, e.cursorX(), 0f);
    }

    @Test public void nativeMomentumReceiverSkipsSyntheticWheelInertiaAndSignalsLiftVsCancel() {
        RecordingListener rec = new RecordingListener();
        rec.nativeMomentum = true;
        TrackpadEngine e = phone(rec, 3, 1920);

        // Staggered fast flick: first finger lift finishes with cancel=false and zero inertia frames.
        e.onDown(200, 500, 1, 100);
        e.onPointerCountChanged(260, 500, 2, 110);
        e.onMove(260, 410, 2, 130);
        e.onMove(260, 320, 2, 150);
        float atLift = rec.scrollY;
        e.onPointerCountChanged(200, 320, 1, 158);
        assertEquals(0, rec.frames);
        assertEquals(List.of(false), rec.scrollEndCancels);
        e.onMove(200, 300, 1, 166);
        e.onUp(175);
        e.onFrame(200);
        assertEquals(atLift, rec.scrollY, 0f);
        assertEquals(0, rec.frames);
        assertEquals(List.of(false), rec.scrollEndCancels);

        // Simultaneous lift also finishes cleanly without wheel inertia.
        e.onDown(200, 500, 2, 300);
        e.onMove(200, 350, 2, 340);
        e.onUp(350);
        assertEquals(0, rec.frames);
        assertEquals(List.of(false, false), rec.scrollEndCancels);

        // Joining a third finger or cancelling signals cancel=true.
        e.onDown(200, 500, 2, 500);
        e.onMove(200, 380, 2, 540);
        e.onPointerCountChanged(240, 380, 3, 550);
        e.onUp(590);
        e.onDown(200, 500, 2, 700);
        e.onMove(200, 380, 2, 740);
        e.onCancel();
        assertEquals(0, rec.frames);
        assertEquals(List.of(false, false, true, true), rec.scrollEndCancels);
    }

    @Test public void disabledDoubleTapDragSuppressesMoveAndHoldDragWhilePreservingDoubleClickAndPointer() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        assertTrue(engine.doubleTapDragEnabled());

        // Disable double-tap-and-hold drag: second press + move moves cursor instead of dragging.
        engine.setDoubleTapDragEnabled(false);
        assertFalse(engine.doubleTapDragEnabled());
        float startX = engine.cursorX();
        engine.onDown(200f, 200f, 1, 100L);
        engine.onUp(140L);
        rec.wakeup = 0L;
        engine.onDown(200f, 200f, 1, 220L);
        assertEquals(0L, rec.wakeup);
        engine.onMove(260f, 220f, 1, 260L);
        assertFalse(engine.isDragging());
        assertTrue(engine.cursorX() > startX);
        engine.onUp(300L);
        assertEquals("[CLICK]", rec.events.toString());

        // Second press held past TAP_MS does not arm drag.
        rec.events.clear();
        engine.onDown(200f, 200f, 1, 500L);
        engine.onUp(540L);
        engine.onDown(200f, 200f, 1, 620L);
        assertEquals(0L, rec.wakeup);
        engine.onFrame(900L);
        assertFalse(engine.isDragging());
        engine.onUp(920L);
        assertEquals("[CLICK]", rec.events.toString());

        // Rapid double-tap and triple-tap still emit normal primary clicks.
        rec.events.clear();
        engine.onDown(200f, 200f, 1, 1100L);
        engine.onUp(1140L);
        engine.onDown(200f, 200f, 1, 1200L);
        engine.onUp(1240L);
        engine.onDown(200f, 200f, 1, 1300L);
        engine.onUp(1340L);
        engine.onFrame(1700L);
        assertFalse(engine.isDragging());
        assertEquals("[CLICK, CLICK, CLICK]", rec.events.toString());

        // Re-enabling restores double-tap-and-hold drag; disabling mid-drag cancels cleanly.
        rec.events.clear();
        engine.setDoubleTapDragEnabled(true);
        engine.onDown(200f, 200f, 1, 2000L);
        engine.onUp(2040L);
        engine.onDown(200f, 200f, 1, 2120L);
        engine.onMove(250f, 220f, 1, 2160L);
        assertTrue(engine.isDragging());
        engine.setDoubleTapDragEnabled(false);
        assertFalse(engine.isDragging());
        assertEquals("[CLICK, DRAG_START, DRAG_MOVE, DRAG_CANCEL]", rec.events.toString());
    }

    @Test public void disabledDoubleTapDragKeepsThreeFingerDragAndTwoFingerGesturesIntact() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(12f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.setDoubleTapDragEnabled(false);

        // Three-finger drag with regrip still works in Mac preset.
        threeDown(engine, 100L);
        engine.onMove(250f, 250f, 3, 160L);
        assertTrue(engine.isDragging());
        engine.onUp(220L);
        engine.onFrame(570L);
        assertFalse(engine.isDragging());
        assertEquals("[DRAG_START, DRAG_MOVE, DRAG_END]", rec.events.toString());

        // Two-finger right click and two-finger scroll still work.
        rec.events.clear();
        engine.onDown(300f, 300f, 2, 700L);
        engine.onUp(760L);
        engine.onFrame(1050L);
        assertEquals("[RIGHT_CLICK]", rec.events.toString());

        rec.events.clear();
        engine.onDown(300f, 300f, 2, 1200L);
        engine.onMove(300f, 240f, 2, 1240L);
        engine.onUp(1280L);
        assertTrue(rec.events.contains("SCROLL"));
        assertTrue(rec.scrollY < 0f);

        // Explicit drag lock remains unaffected.
        rec.events.clear();
        engine.setDragLocked(true);
        assertTrue(engine.isDragLocked());
        engine.onDown(200f, 200f, 1, 1500L);
        engine.onMove(250f, 200f, 1, 1550L);
        engine.onUp(1600L);
        engine.setDragLocked(false);
        assertEquals("[DRAG_START, DRAG_MOVE, DRAG_END]", rec.events.toString());
    }

    @Test public void disabledDoubleTapDragPreservesSecondTapJitterTolerance() {
        for (boolean enabled : new boolean[]{true, false}) {
            RecordingListener rec = new RecordingListener();
            TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
            engine.setDisplaySize(1920f, 1080f);
            engine.setDoubleTapDragEnabled(enabled);
            float startX = engine.cursorX();

            // Single 9px jitter on second tap (< slop=10) still clicks twice without moving cursor.
            engine.onDown(200f, 200f, 1, 100L);
            engine.onUp(130L);
            engine.onDown(200f, 200f, 1, 190L);
            engine.onMove(209f, 200f, 1, 210L);
            engine.onUp(230L);
            assertEquals("[CLICK, CLICK]", rec.events.toString());
            assertEquals(startX, engine.cursorX(), 0f);

            // Multiple tiny consecutive jitters staying within slop (total 9px < 10) still click twice.
            rec.events.clear();
            engine.onDown(200f, 200f, 1, 600L);
            engine.onUp(630L);
            engine.onDown(200f, 200f, 1, 690L);
            engine.onMove(203f, 200f, 1, 702L);
            engine.onMove(206f, 200f, 1, 714L);
            engine.onMove(209f, 200f, 1, 726L);
            engine.onUp(740L);
            assertEquals("[CLICK, CLICK]", rec.events.toString());
            assertEquals(startX, engine.cursorX(), 0f);
        }

        // Deliberate movement past slop on second tap moves pointer (no drag) when disabled.
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.setDoubleTapDragEnabled(false);
        float startX = engine.cursorX();
        engine.onDown(200f, 200f, 1, 100L);
        engine.onUp(130L);
        engine.onDown(200f, 200f, 1, 190L);
        engine.onMove(215f, 200f, 1, 220L);
        engine.onUp(260L);
        assertFalse(engine.isDragging());
        assertTrue(engine.cursorX() > startX);
        assertEquals("[CLICK]", rec.events.toString());
    }
}
