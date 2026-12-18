package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class StageRefreshRatePolicyTest {
    @Test public void replacementSurfaceStartsFreshEvenWhenFrameCountsMatch() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample();
        assertFalse(policy.observeFrames(sample, 0, 8));
        sample.reset();
        assertFalse(policy.observeFrames(sample, 450, 8));
        assertFalse(policy.observeFrames(sample, 550, 24));
        assertTrue(policy.observeFrames(sample, 950, 56));
    }

    @Test public void relaxesToAutoWhenIdleAndBoostsImmediatelyOnTouch() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        assertEquals(0f, policy.targetRefreshRate(1000L, false), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(1000L, false));

        policy.onInteraction(1000L);
        assertEquals(120f, policy.targetRefreshRate(1000L, false), 0f);
        assertEquals(StageRefreshRatePolicy.TOUCH_BOOST_MS, policy.nextRelaxDelayMs(1000L, false));
        assertEquals(120f, policy.targetRefreshRate(2799L, false), 0f);
        assertEquals(1L, policy.nextRelaxDelayMs(2799L, false));

        assertEquals(0f, policy.targetRefreshRate(2800L, false), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(2800L, false));
    }

    @Test public void activeMotionHoldsHighRefreshUntilSettled() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(144f);
        assertEquals(144f, policy.targetRefreshRate(5000L, true), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(5000L, true));
        assertEquals(0f, policy.targetRefreshRate(5000L, false), 0f);
    }

    @Test public void standardVideoRelaxesWhileHighFpsContentKeepsHighRefresh() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);

        // 60 fps video over 500 ms -> 30 frames (<= 66 fps) stays in auto/LTPO mode.
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample();
        assertFalse(policy.observeFrames(sample, 1000L, 100));
        assertFalse(policy.observeFrames(sample, 1500L, 130));
        assertEquals(0f, policy.targetRefreshRate(1500L, false), 0f);

        // 90 fps game / fling over 500 ms -> 45 frames (> 66 fps) engages high refresh.
        assertTrue(policy.observeFrames(sample, 2000L, 175));
        assertEquals(120f, policy.targetRefreshRate(2000L, false), 0f);
        assertEquals(StageRefreshRatePolicy.HIGH_FPS_HOLD_MS, policy.nextRelaxDelayMs(2000L, false));
        assertEquals(120f, policy.targetRefreshRate(3199L, false), 0f);
        assertEquals(0f, policy.targetRefreshRate(3200L, false), 0f);
    }

    @Test public void twoStandardVideosDoNotCombineIntoOneHighFpsStream() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample first = new StageRefreshRatePolicy.FrameSample();
        StageRefreshRatePolicy.FrameSample second = new StageRefreshRatePolicy.FrameSample();
        for (int step = 0; step <= 7200; step++) {
            long now = step * 1000L;
            assertFalse(policy.observeFrames(first, now, step * 60));
            assertFalse(policy.observeFrames(second, now, step * 30));
            assertEquals(0f, policy.targetRefreshRate(now, false), 0f);
        }
    }

    @Test public void independentStreamsExtendOneBoostAndResetAcrossPauseOrSurfaceLoss() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample first = new StageRefreshRatePolicy.FrameSample();
        StageRefreshRatePolicy.FrameSample second = new StageRefreshRatePolicy.FrameSample();
        assertFalse(policy.observeFrames(first, 0, 8));
        assertFalse(policy.observeFrames(second, 0, 8));
        assertTrue(policy.observeFrames(first, 500, 56));
        assertFalse(policy.observeFrames(second, 1000, 104));
        assertEquals(500L, policy.nextRelaxDelayMs(1700, false));
        assertEquals(0f, policy.targetRefreshRate(2200, false), 0f);
        assertFalse(policy.observeFrames(second, 2200, 8));
        assertTrue(policy.observeFrames(second, 2700, 56));
        policy.reset();
        assertFalse(policy.observeFrames(first, 3300, 800));
        assertFalse(policy.observeFrames(second, 3300, 400));
        assertEquals(0f, policy.targetRefreshRate(3300, false), 0f);
    }

    @Test public void sixtyHzDisplayAlwaysUsesSystemAuto() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(60f);
        policy.onInteraction(1000L);
        assertEquals(0f, policy.targetRefreshRate(1000L, true), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(1000L, false));
    }

    @Test public void resetClearsTransientBoostsImmediately() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        policy.onInteraction(1000L);
        assertEquals(120f, policy.targetRefreshRate(1100L, false), 0f);
        policy.reset();
        assertEquals(0f, policy.targetRefreshRate(1100L, false), 0f);
    }
}
