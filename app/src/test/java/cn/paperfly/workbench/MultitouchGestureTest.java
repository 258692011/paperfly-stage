package cn.paperfly.workbench;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
public class MultitouchGestureTest {
    private int gesture(float x,float y,float r){MultitouchGesture g=new MultitouchGesture(64);g.begin(400,400,200);return g.finish(x,y,r);}
    @Test public void directionRequiresDistanceAndDominance(){assertEquals(MultitouchGesture.NEXT,gesture(300,405,200));assertEquals(MultitouchGesture.PREVIOUS,gesture(500,405,200));assertEquals(MultitouchGesture.NONE,gesture(400,300,200));assertEquals(MultitouchGesture.NONE,gesture(420,400,200));assertEquals(MultitouchGesture.NONE,gesture(300,300,200));assertEquals(MultitouchGesture.NONE,gesture(400,500,200));}
    @Test public void pinchIsDistinctFromSwipe(){assertEquals(MultitouchGesture.HOME,gesture(400,400,90));assertEquals(MultitouchGesture.NONE,gesture(400,400,150));}
    @Test public void cancelAndFinishCannotRepeat(){MultitouchGesture g=new MultitouchGesture(64);g.begin(100,100,200);g.cancel();assertEquals(0,g.finish(0,100,200));g.begin(100,100,200);assertEquals(1,g.finish(0,100,200));assertEquals(0,g.finish(0,100,200));}

    @Test public void penOrPalmAfterClaimConsumesTheRestWithoutACommand() {
        for(int tool:new int[]{StylusInputPolicy.TOOL_TYPE_STYLUS, StylusInputPolicy.TOOL_TYPE_ERASER,
                StylusInputPolicy.TOOL_TYPE_PALM}) {
            MultitouchGesture g=new MultitouchGesture(64);
            assertEquals(MultitouchGesture.Route.PASS, g.route(StylusInputPolicy.ACTION_DOWN,1,false));
            assertEquals(MultitouchGesture.Route.CLAIM, g.route(StylusInputPolicy.ACTION_POINTER_DOWN,4,false));
            g.begin(300,100,200);
            boolean blocked=StylusInputPolicy.isStylusOrPalmPointer(tool, InputPolicy.SOURCE_TOUCHSCREEN);
            assertEquals(MultitouchGesture.Route.CONSUME, g.route(StylusInputPolicy.ACTION_POINTER_DOWN,5,blocked));
            assertFalse(g.needsCheck(StylusInputPolicy.ACTION_MOVE));
            assertTrue(g.needsCheck(StylusInputPolicy.ACTION_DOWN));
            assertEquals(MultitouchGesture.Route.CONSUME, g.route(StylusInputPolicy.ACTION_POINTER_UP,5,false));
            assertEquals(MultitouchGesture.NONE, g.finish(100,100,50));
            assertEquals(MultitouchGesture.Route.CONSUME, g.route(StylusInputPolicy.ACTION_UP,1,false));
            assertEquals(MultitouchGesture.Route.PASS, g.route(StylusInputPolicy.ACTION_DOWN,1,false));
            assertEquals(MultitouchGesture.Route.CLAIM, g.route(StylusInputPolicy.ACTION_POINTER_DOWN,4,false));
            assertEquals(MultitouchGesture.Route.RESTART, g.route(StylusInputPolicy.ACTION_POINTER_DOWN,5,false));
            assertEquals(MultitouchGesture.Route.FINISH, g.route(StylusInputPolicy.ACTION_POINTER_UP,5,false));
            assertEquals(MultitouchGesture.Route.CONSUME, g.route(StylusInputPolicy.ACTION_POINTER_UP,4,false));
        }
    }

    @Test public void unclaimedPalmGesturePassesThroughEvenAfterPalmLifts() {
        MultitouchGesture g=new MultitouchGesture(64);
        assertEquals(MultitouchGesture.Route.PASS, g.route(StylusInputPolicy.ACTION_DOWN,1,true));
        assertEquals(MultitouchGesture.Route.PASS, g.route(StylusInputPolicy.ACTION_POINTER_DOWN,4,false));
        assertEquals(MultitouchGesture.Route.PASS, g.route(StylusInputPolicy.ACTION_CANCEL,4,false));
    }

    private static final class Harness {
        boolean blocked, globalEnabled = true, tapBackEnabled = true;
        int downstreamForwarded, downstreamCanceled, appCancelTouches;
        final List<Integer> commands = new ArrayList<>();
        final StageTouchGestures dispatcher = new StageTouchGestures(1f,
                () -> blocked, () -> globalEnabled, () -> tapBackEnabled,
                () -> appCancelTouches++, commands::add);
        final StageTouchGestures.DownstreamSink sink = new StageTouchGestures.DownstreamSink() {
            @Override public boolean forward() { downstreamForwarded++; return true; }
            @Override public void cancel() { downstreamCanceled++; }
        };

        boolean send(int action, long time, int flags, float... xy) {
            int n = xy.length / 2;
            int[] ids = new int[n];
            int[] tools = new int[n];
            for (int i = 0; i < n; i++) {
                ids[i] = i;
                tools[i] = StylusInputPolicy.TOOL_TYPE_FINGER;
            }
            return sendWith(action, time, flags, ids, tools, xy);
        }

        boolean sendWith(int action, long time, int flags, int[] ids, int[] tools, float... xy) {
            StageTouchGestures.TouchEventView ev = new StageTouchGestures.TouchEventView() {
                @Override public int actionMasked() { return action; }
                @Override public int pointerCount() { return ids.length; }
                @Override public long eventTime() { return time; }
                @Override public int flags() { return flags; }
                @Override public int source() { return InputPolicy.SOURCE_TOUCHSCREEN; }
                @Override public int pointerId(int index) { return ids[index]; }
                @Override public int findPointerIndex(int pointerId) {
                    for (int i = 0; i < ids.length; i++) if (ids[i] == pointerId) return i;
                    return -1;
                }
                @Override public float x(int index) { return xy[index * 2]; }
                @Override public float y(int index) { return xy[index * 2 + 1]; }
                @Override public int toolType(int index) { return tools[index]; }
            };
            return dispatcher.dispatchEvent(ev, sink);
        }
    }

    @Test public void dispatchQuickFourFingerTapTriggersBackOnceAndCancelsAppOnce() {
        Harness h = new Harness();
        h.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
        assertEquals(3, h.downstreamForwarded);
        assertEquals(0, h.downstreamCanceled);

        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 102, 101, 201, 99, 299, 102, 400, 100);
        assertEquals(1, h.downstreamCanceled);
        assertEquals(1, h.appCancelTouches);
        h.send(StylusInputPolicy.ACTION_MOVE, 1090L, 0, 106, 104, 204, 103, 302, 105, 405, 104);
        h.send(StylusInputPolicy.ACTION_POINTER_UP, 1140L, 0, 105, 103, 203, 102, 301, 103, 404, 102);
        h.send(StylusInputPolicy.ACTION_POINTER_UP, 1160L, 0, 105, 103, 203, 102, 301, 103);
        h.send(StylusInputPolicy.ACTION_POINTER_UP, 1175L, 0, 105, 103, 203, 102);
        h.send(StylusInputPolicy.ACTION_UP, 1190L, 0, 105, 103);

        assertEquals(List.of(MultitouchGesture.BACK), h.commands);
        assertEquals(3, h.downstreamForwarded);
        assertEquals(1, h.downstreamCanceled);
        assertEquals(1, h.appCancelTouches);
    }

    @Test public void dispatchRejectsDisabledTapAndWorksWhenGlobalGesturesAreOff() {
        Harness disabled = new Harness();
        disabled.tapBackEnabled = false;
        disabled.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        disabled.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1020L, 0, 100, 100, 200, 100);
        disabled.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1040L, 0, 100, 100, 200, 100, 300, 100);
        disabled.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1060L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        disabled.send(StylusInputPolicy.ACTION_POINTER_UP, 1150L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        disabled.send(StylusInputPolicy.ACTION_UP, 1200L, 0, 100, 100);
        assertTrue(disabled.commands.isEmpty());

        Harness tapOnly = new Harness();
        tapOnly.globalEnabled = false;
        tapOnly.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1020L, 0, 100, 100, 200, 100);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1035L, 0, 100, 100, 200, 100, 300, 100);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1050L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_UP, 1140L, 0, 103, 102, 202, 101, 301, 103, 402, 101);
        tapOnly.send(StylusInputPolicy.ACTION_UP, 1180L, 0, 103, 102);
        assertEquals(List.of(MultitouchGesture.BACK), tapOnly.commands);

        // With global gestures off, a 4-finger swipe emits neither NEXT nor BACK.
        tapOnly.commands.clear();
        tapOnly.send(StylusInputPolicy.ACTION_DOWN, 2000L, 0, 400, 400);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2015L, 0, 400, 400, 500, 400);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2030L, 0, 400, 400, 500, 400, 600, 400);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2045L, 0, 400, 400, 500, 400, 600, 400, 700, 400);
        tapOnly.send(StylusInputPolicy.ACTION_MOVE, 2100L, 0, 300, 400, 400, 400, 500, 400, 600, 400);
        tapOnly.send(StylusInputPolicy.ACTION_POINTER_UP, 2140L, 0, 280, 400, 380, 400, 480, 400, 580, 400);
        tapOnly.send(StylusInputPolicy.ACTION_UP, 2180L, 0, 280, 400);
        assertTrue(tapOnly.commands.isEmpty());
    }

    @Test public void preClaimSecondFingerDragOrTimeoutPassesThroughWithoutCancelWhenGlobalOff() {
        // Second finger drags during MOVE before 4th finger lands.
        Harness dragMove = new Harness();
        dragMove.globalEnabled = false;
        dragMove.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        dragMove.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1020L, 0, 100, 100, 200, 100);
        dragMove.send(StylusInputPolicy.ACTION_MOVE, 1040L, 0, 100, 100, 240, 100);
        dragMove.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1060L, 0, 100, 100, 240, 100, 300, 100);
        dragMove.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1080L, 0, 100, 100, 240, 100, 300, 100, 400, 100);
        dragMove.send(StylusInputPolicy.ACTION_POINTER_UP, 1140L, 0, 100, 100, 240, 100, 300, 100, 400, 100);
        dragMove.send(StylusInputPolicy.ACTION_UP, 1180L, 0, 100, 100);
        assertEquals(0, dragMove.downstreamCanceled);
        assertEquals(0, dragMove.appCancelTouches);
        assertEquals(7, dragMove.downstreamForwarded);
        assertTrue(dragMove.commands.isEmpty());

        // Existing finger exceeds slop only on the 4th POINTER_DOWN event itself.
        Harness jumpOnFourth = new Harness();
        jumpOnFourth.globalEnabled = false;
        jumpOnFourth.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        jumpOnFourth.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1020L, 0, 100, 100, 200, 100);
        jumpOnFourth.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1040L, 0, 100, 100, 200, 100, 300, 100);
        jumpOnFourth.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1060L, 0, 100, 100, 235, 100, 300, 100, 400, 100);
        jumpOnFourth.send(StylusInputPolicy.ACTION_POINTER_UP, 1120L, 0, 100, 100, 235, 100, 300, 100, 400, 100);
        jumpOnFourth.send(StylusInputPolicy.ACTION_UP, 1160L, 0, 100, 100);
        assertEquals(0, jumpOnFourth.downstreamCanceled);
        assertEquals(0, jumpOnFourth.appCancelTouches);
        assertEquals(6, jumpOnFourth.downstreamForwarded);
        assertTrue(jumpOnFourth.commands.isEmpty());

        // Fourth finger lands after MAX_TAP_TOTAL_MS with global gestures off -> passes through cleanly.
        Harness lateFourth = new Harness();
        lateFourth.globalEnabled = false;
        lateFourth.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        lateFourth.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1050L, 0, 100, 100, 200, 100);
        lateFourth.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1100L, 0, 100, 100, 200, 100, 300, 100);
        lateFourth.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1500L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        lateFourth.send(StylusInputPolicy.ACTION_POINTER_UP, 1560L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        lateFourth.send(StylusInputPolicy.ACTION_UP, 1600L, 0, 100, 100);
        assertEquals(0, lateFourth.downstreamCanceled);
        assertEquals(0, lateFourth.appCancelTouches);
        assertEquals(6, lateFourth.downstreamForwarded);
        assertTrue(lateFourth.commands.isEmpty());
    }

    @Test public void dispatchRejectsRotationSingleFingerDragOutAndBackSlowHoldAndFiveFingers() {
        // 1. 4-finger rotation around (200, 200): center (200,200) and radius (100) stay constant, each finger moves > 20px.
        Harness rotate = new Harness();
        rotate.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 300, 200);
        rotate.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 300, 200, 200, 300);
        rotate.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 300, 200, 200, 300, 100, 200);
        rotate.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 300, 200, 200, 300, 100, 200, 200, 100);
        // Rotate by ~30 degrees (cos=0.866, sin=0.5): each pointer travels ~51.8px while center & radius remain identical.
        rotate.send(StylusInputPolicy.ACTION_MOVE, 1090L, 0, 286.6f, 250f, 150f, 286.6f, 113.4f, 150f, 250f, 113.4f);
        rotate.send(StylusInputPolicy.ACTION_POINTER_UP, 1130L, 0, 286.6f, 250f, 150f, 286.6f, 113.4f, 150f, 250f, 113.4f);
        rotate.send(StylusInputPolicy.ACTION_UP, 1170L, 0, 286.6f, 250f);
        assertTrue(rotate.commands.isEmpty());

        // 2. Single finger drags 50px (centroid moves only 12.5px < 20px) -> must NOT fire BACK.
        Harness singleDrag = new Harness();
        singleDrag.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        singleDrag.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
        singleDrag.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
        singleDrag.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        singleDrag.send(StylusInputPolicy.ACTION_MOVE, 1090L, 0, 150, 100, 200, 100, 300, 100, 400, 100);
        singleDrag.send(StylusInputPolicy.ACTION_POINTER_UP, 1130L, 0, 150, 100, 200, 100, 300, 100, 400, 100);
        singleDrag.send(StylusInputPolicy.ACTION_UP, 1170L, 0, 150, 100);
        assertTrue(singleDrag.commands.isEmpty());

        // 3. Single finger moves out past 20px then returns to start -> must NOT fire BACK.
        Harness outAndBack = new Harness();
        outAndBack.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        outAndBack.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
        outAndBack.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
        outAndBack.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        outAndBack.send(StylusInputPolicy.ACTION_MOVE, 1085L, 0, 130, 100, 200, 100, 300, 100, 400, 100);
        outAndBack.send(StylusInputPolicy.ACTION_POINTER_UP, 1125L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        outAndBack.send(StylusInputPolicy.ACTION_UP, 1165L, 0, 100, 100);
        assertTrue(outAndBack.commands.isEmpty());

        // 4. Slow hold (> MAX_TAP_HOLD_MS) -> must NOT fire BACK.
        Harness slowHold = new Harness();
        slowHold.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        slowHold.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
        slowHold.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
        slowHold.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        slowHold.send(StylusInputPolicy.ACTION_POINTER_UP, 1045L + MultitouchGesture.MAX_TAP_HOLD_MS + 20L, 0,
                100, 100, 200, 100, 300, 100, 400, 100);
        slowHold.send(StylusInputPolicy.ACTION_UP, 1400L, 0, 100, 100);
        assertTrue(slowHold.commands.isEmpty());

        // 5. Fifth finger joins -> invalidates 4-finger tap.
        Harness fiveFingers = new Harness();
        fiveFingers.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        fiveFingers.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
        fiveFingers.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
        fiveFingers.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        fiveFingers.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1060L, 0, 100, 100, 200, 100, 300, 100, 400, 100, 500, 100);
        fiveFingers.send(StylusInputPolicy.ACTION_POINTER_UP, 1120L, 0, 100, 100, 200, 100, 300, 100, 400, 100, 500, 100);
        fiveFingers.send(StylusInputPolicy.ACTION_UP, 1160L, 0, 100, 100);
        assertTrue(fiveFingers.commands.isEmpty());

        // 6. Single finger jumps past slop ONLY on ACTION_POINTER_UP (no intermediate MOVE), both global on & off.
        for (boolean global : new boolean[]{true, false}) {
            Harness jumpOnLift = new Harness();
            jumpOnLift.globalEnabled = global;
            jumpOnLift.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
            jumpOnLift.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
            jumpOnLift.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
            jumpOnLift.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
            jumpOnLift.send(StylusInputPolicy.ACTION_POINTER_UP, 1120L, 0, 150, 100, 200, 100, 300, 100, 400, 100);
            jumpOnLift.send(StylusInputPolicy.ACTION_UP, 1160L, 0, 150, 100);
            assertTrue("Expected no BACK when pointer jumps on lift (global=" + global + ")", jumpOnLift.commands.isEmpty());
        }
    }

    @Test public void dispatchIgnoresFlagCanceledPointerUpAndConsumesRemainingStream() {
        Harness h = new Harness();
        h.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 100, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 100, 100, 200, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 100, 100, 200, 100, 300, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        assertEquals(3, h.downstreamForwarded);
        assertEquals(1, h.downstreamCanceled);

        // First pointer lift carries FLAG_CANCELED: must emit NO command and keep consuming until UP.
        assertTrue(h.send(StylusInputPolicy.ACTION_POINTER_UP, 1120L, MultitouchGesture.FLAG_CANCELED,
                100, 100, 200, 100, 300, 100, 400, 100));
        assertTrue(h.send(StylusInputPolicy.ACTION_POINTER_UP, 1140L, 0, 100, 100, 200, 100, 300, 100));
        assertTrue(h.send(StylusInputPolicy.ACTION_UP, 1160L, 0, 100, 100));
        assertTrue(h.commands.isEmpty());
        assertEquals(3, h.downstreamForwarded);

        // Next clean stream recovers normally.
        h.send(StylusInputPolicy.ACTION_DOWN, 2000L, 0, 100, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2015L, 0, 100, 100, 200, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2030L, 0, 100, 100, 200, 100, 300, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2045L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        h.send(StylusInputPolicy.ACTION_POINTER_UP, 2120L, 0, 100, 100, 200, 100, 300, 100, 400, 100);
        h.send(StylusInputPolicy.ACTION_UP, 2160L, 0, 100, 100);
        assertEquals(List.of(MultitouchGesture.BACK), h.commands);
    }

    @Test public void dispatchPreservesSwipeAndPinchWhenGlobalGesturesEnabled() {
        Harness h = new Harness();
        h.send(StylusInputPolicy.ACTION_DOWN, 1000L, 0, 400, 300);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1015L, 0, 400, 300, 500, 300);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1030L, 0, 400, 300, 500, 300, 400, 500);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 1045L, 0, 400, 300, 500, 300, 400, 500, 500, 500);
        h.send(StylusInputPolicy.ACTION_MOVE, 1100L, 0, 300, 300, 400, 300, 300, 500, 400, 500);
        h.send(StylusInputPolicy.ACTION_POINTER_UP, 1140L, 0, 280, 300, 380, 300, 280, 500, 380, 500);
        h.send(StylusInputPolicy.ACTION_UP, 1180L, 0, 280, 300);
        assertEquals(List.of(MultitouchGesture.NEXT), h.commands);

        h.commands.clear();
        h.send(StylusInputPolicy.ACTION_DOWN, 2000L, 0, 200, 200);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2015L, 0, 200, 200, 600, 200);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2030L, 0, 200, 200, 600, 200, 200, 600);
        h.send(StylusInputPolicy.ACTION_POINTER_DOWN, 2045L, 0, 200, 200, 600, 200, 200, 600, 600, 600);
        h.send(StylusInputPolicy.ACTION_POINTER_UP, 2140L, 0, 380, 380, 420, 380, 380, 420, 420, 420);
        h.send(StylusInputPolicy.ACTION_UP, 2180L, 0, 380, 380);
        assertEquals(List.of(MultitouchGesture.HOME), h.commands);
    }
}
