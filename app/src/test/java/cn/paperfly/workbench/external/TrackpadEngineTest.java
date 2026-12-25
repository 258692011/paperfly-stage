package cn.paperfly.workbench.external;

import cn.paperfly.workbench.model.TrackpadConfig;
import cn.paperfly.workbench.model.TrackpadConfig.SwipeDirection;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TrackpadEngineTest {
    private static final class RecordingListener implements TrackpadEngine.Listener {
        final List<String> events = new ArrayList<>();
        float lastX, lastY;
        float scrollX, scrollY;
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
        @Override public void onPrimaryClick(float x, float y) { events.add("CLICK"); }
        @Override public void onPrimaryDragStart(float x, float y) { events.add("DRAG_START"); }
        @Override public void onPrimaryDragMove(float x, float y) { events.add("DRAG_MOVE"); }
        @Override public void onPrimaryDragEnd(float x, float y, boolean cancel) { events.add(cancel ? "DRAG_CANCEL" : "DRAG_END"); }
        @Override public void onSecondaryClick(float x, float y) { events.add("RIGHT_CLICK"); }
        @Override public void onScroll(float x, float y, float h, float v) { scrollX += h; scrollY += v; events.add("SCROLL"); }
        @Override public void onShortcutSwipe(SwipeDirection direction) { swipe = direction; events.add("SWIPE_" + direction); }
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
}
