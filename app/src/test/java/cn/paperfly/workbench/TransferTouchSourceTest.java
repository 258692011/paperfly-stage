package cn.paperfly.workbench;

import cn.paperfly.workbench.model.DeepPressDragConfig;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static cn.paperfly.workbench.TransferTouchSource.NativeDrag.*;
import static org.junit.Assert.*;

public final class TransferTouchSourceTest {
    @Test public void appOverrideProtectsSingleHoldAndKeepsFileAndPairGestures() {
        source.begin(DeepPressDragConfig.DEFAULT, true, false, true);
        assertFalse(source.probeEnabled());
        assertEquals(SINGLE, source.nativeDrag("app", 1));
        source.begin(pair, true, false, true);
        assertTrue(source.probeEnabled());
        assertTrue(source.pairRequired());
        assertEquals(WAIT_FOR_SECOND, source.nativeDrag("app", 1));
        source.begin(pair, false, false, true);
        assertFalse(source.probeEnabled());
        source.begin(DeepPressDragConfig.DEFAULT, true, false, false);
        assertTrue(source.probeEnabled());
    }

    private final DeepPressDragConfig pair = DeepPressDragConfig.DEFAULT.withTwoFingerDrag(true);
    private final List<String> events = new ArrayList<>();
    private final TransferTouchSource<String> source = new TransferTouchSource<>(e -> events.add("recycle " + e));

    @Test public void linkedWindowsHonorFileGestureWithoutProbingContent() {
        source.begin(pair, true, true);
        assertTrue(source.pairRequired());
        assertFalse(source.probeEnabled());
        assertEquals(WAIT_FOR_SECOND, source.nativeDrag("app", 5));
        source.begin(pair, true, false);
        assertTrue(source.probeEnabled());
        source.begin(pair.withEnabled(false), true, false);
        assertFalse(source.probeEnabled());
        assertTrue(source.pairRequired());
        source.begin(pair, false, true);
        assertEquals(SINGLE, source.nativeDrag("app", 5));
        assertFalse(source.probeEnabled());
        source.begin(DeepPressDragConfig.DEFAULT, true, true);
        assertEquals(SINGLE, source.nativeDrag("app", 5));
        assertFalse(source.probeEnabled());
    }

    @Test public void nativeFileCanStartBeforeOrAfterSecondFinger() {
        source.begin(pair, true, true);
        assertEquals(WAIT_FOR_SECOND, source.nativeDrag("app", 5));
        assertTrue(source.pairRequired());
        source.reset();
        source.begin(pair, true, true);
        source.defer("app", 5, "second");
        assertEquals(IGNORE, source.nativeDrag("other", 5));
        assertEquals(IGNORE, source.nativeDrag("app", 4));
        assertEquals(CAPTURE, source.nativeDrag("app", 5));
        source.clearDeferred();
        assertFalse(source.replay(5, events::add));
        assertEquals(List.of("recycle second"), events);
    }

    @Test public void independentScrollReplaysPointerDownOnceBeforeMoveEvenIfUnhandled() {
        source.begin(pair, true, true);
        events.add("down");
        source.defer("app", 5, "pointer down");
        assertTrue(source.replay(5, e -> {
            events.add(e);
            assertFalse(source.replay(5, events::add));
            return false;
        }));
        events.add("move");
        assertFalse(source.replay(5, events::add));
        source.reset();
        assertEquals(List.of("down", "pointer down", "recycle pointer down", "move"), events);
    }

    @Test public void lostSourceCannotReplayOntoAnotherWindow() {
        source.begin(pair, true, false);
        source.defer("app", 5, "second");
        assertFalse(source.replay(8, events::add));
        assertTrue(source.owns("app"));
        assertFalse(source.owns("other"));
        source.clearDeferred();
        assertFalse(source.owns("app"));
        assertFalse(source.replay(5, events::add));
        source.reset();
        assertEquals(List.of("recycle second"), events);
    }
}
