package cn.paperfly.workbench.external;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TrackpadEngineTest {
    private static final class RecordingListener implements TrackpadEngine.Listener {
        final List<String> events = new ArrayList<>();
        float lastX, lastY;
        float scrollX, scrollY;
        TrackpadEngine.SwipeDirection swipe;

        @Override public void onCursorMoved(float x, float y, boolean dragging) { lastX = x; lastY = y; }
        @Override public void onPrimaryClick(float x, float y) { events.add("CLICK"); }
        @Override public void onPrimaryDragStart(float x, float y) { events.add("DRAG_START"); }
        @Override public void onPrimaryDragMove(float x, float y) { events.add("DRAG_MOVE"); }
        @Override public void onPrimaryDragEnd(float x, float y, boolean cancel) { events.add(cancel ? "DRAG_CANCEL" : "DRAG_END"); }
        @Override public void onSecondaryClick(float x, float y) { events.add("RIGHT_CLICK"); }
        @Override public void onScroll(float x, float y, float h, float v) { scrollX += h; scrollY += v; events.add("SCROLL"); }
        @Override public void onThreeFingerSwipe(TrackpadEngine.SwipeDirection direction) { swipe = direction; events.add("SWIPE_" + direction); }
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
        assertTrue(engine.isDragging());
        engine.onMove(250f, 220f, 1, 280L);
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
        assertEquals("RIGHT_CLICK", rec.events.get(0));

        rec.events.clear();
        engine.onDown(300f, 300f, 2, 400L);
        engine.onMove(300f, 240f, 2, 440L);
        engine.onUp(480L);
        assertTrue(rec.events.contains("SCROLL"));
        assertTrue(rec.scrollY < 0f);
    }

    @Test public void threeFingerSwipeTriggersDirectionalGesture() {
        RecordingListener rec = new RecordingListener();
        TrackpadEngine engine = new TrackpadEngine(10f, 2f, rec);
        engine.setDisplaySize(1920f, 1080f);
        engine.onDown(400f, 400f, 3, 100L);
        engine.onMove(620f, 410f, 3, 160L);
        engine.onUp(200L);
        assertEquals(TrackpadEngine.SwipeDirection.RIGHT, rec.swipe);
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
}
