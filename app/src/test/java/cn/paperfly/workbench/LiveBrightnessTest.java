package cn.paperfly.workbench;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LiveBrightnessTest {
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    private final List<Float> values = new ArrayList<>();
    private final LiveBrightness listener = new LiveBrightness(new IStageSession.Default() {
        @Override public void onPlayerBrightness(int displayId, float brightness) {
            assertEquals(6, displayId);
            values.add(brightness);
        }
    }, queue::add);
    private float target;
    private int reads;

    private void sample(float value) {
        listener.changed(value);
        queue.remove().run();
    }

    @Test public void sendsDestinationOnceAndReversesBeforeTheRampCatchesUp() {
        listener.bind(6, () -> target);
        target = .85f;
        sample(.054f);
        sample(.065f);
        sample(.12f);
        assertEquals(Arrays.asList(.85f), values);
        target = .05f;
        sample(.14f);
        sample(.05f);
        assertEquals(Arrays.asList(.85f, .05f), values);
    }

    @Test public void releaseDoesNotWaitForTheVirtualBacklightToReachZero() {
        listener.bind(6, () -> target);
        target = .7f;
        sample(.24f);
        target = 0f;
        sample(.55f);
        sample(.4f);
        assertEquals(Arrays.asList(.7f, 0f), values);
    }

    @Test public void readsOnlyOnWorkerAndCoalescesPendingSamplesWithoutLosingReset() {
        listener.changed(.123f);
        assertTrue(queue.isEmpty());
        listener.bind(6, () -> { reads++; return Float.NaN; });
        listener.changed(.2f);
        listener.changed(0f);
        listener.changed(.3f);
        listener.changed(.4f);
        assertEquals(0, reads);
        assertEquals(1, queue.size());
        queue.remove().run();
        assertEquals(1, reads);
        assertEquals(Arrays.asList(0f, .4f), values);
    }

    @Test public void brokenApiFallsBackOnTheSameSampleWithoutRepeatedExceptions() {
        listener.bind(6, () -> { reads++; throw new SecurityException("vendor"); });
        sample(.3f);
        sample(.4f);
        sample(0f);
        assertEquals(1, reads);
        assertEquals(Arrays.asList(.3f, .4f, 0f), values);
    }

    @Test public void invalidDestinationsUseSamplesAndExplicitResetWinsOverStaleTarget() {
        listener.bind(6, () -> { reads++; return target; });
        target = 1.1f;
        sample(.25f);
        target = Float.NaN;
        sample(.35f);
        target = .8f;
        sample(.45f);
        sample(0f);
        assertEquals(3, reads);
        assertEquals(Arrays.asList(.25f, .35f, .8f, 0f), values);
    }

    @Test public void vendorReturningOnlyDefaultsDoesNotDisableSwipes() {
        listener.bind(6, () -> 0f);
        sample(.2f);
        sample(.5f);
        sample(0f);
        assertEquals(Arrays.asList(.2f, .5f, 0f), values);
    }

    @Test public void resetDuringSystemReadSupersedesItsResult() {
        listener.bind(6, () -> {
            listener.changed(0f);
            return .85f;
        });
        sample(.25f);
        assertTrue(values.isEmpty());
        queue.remove().run();
        assertEquals(Arrays.asList(0f), values);
    }

    @Test public void missingApiStillForwardsTheLegacyRamp() {
        listener.bind(6, null);
        sample(.25f);
        sample(.4f);
        sample(.5f);
        sample(0f);
        assertEquals(Arrays.asList(.25f, .4f, .5f, 0f), values);
    }
}
