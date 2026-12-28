package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class StageRefreshRatePolicyTest {
    @Test public void mirrorResumesSamplingInTimeForContentToRenewTheVote() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120);
        policy.onInteraction(0); // resume without input
        assertEquals(0, policy.mirrorQuietRemainingMs(0));
        policy.onInput(500, false);
        assertTrue(policy.mirrorQuietRemainingMs(500) > 0);
        policy.onInput(1100, false);
        long resume = 1100 + policy.mirrorQuietRemainingMs(1100);
        assertEquals(0, policy.mirrorQuietRemainingMs(resume));
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("animation");
        for (int f = 8; f <= 48; f += 8)
            policy.observeFrames(sample, resume + 16 + f * 1000L / 68, f, true);
        assertEquals(120f, policy.targetRefreshRate(1100 + StageRefreshRatePolicy.TOUCH_BOOST_MS, false), 0f);
        assertEquals(0, policy.mirrorQuietRemainingMs(resume + 800));
        assertEquals(0f, policy.targetRefreshRate(resume + 2200, false), 0f);
        policy.onInput(5000, false);
        policy.reset();
        assertEquals(0, policy.mirrorQuietRemainingMs(5001));
    }

    @Test public void wheelAndMoveShareShortBoostAndReleaseItAfterIdle() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        assertTrue(policy.onInput(0, true));
        assertFalse(policy.onInput(249, true));
        assertTrue(policy.onInput(250, true));
        assertEquals(120f, policy.targetRefreshRate(2049, false), 0f);
        assertEquals(0f, policy.targetRefreshRate(2050, false), 0f);
        assertTrue(policy.onInput(2100, false));
        assertTrue(policy.onInput(2101, false));
        assertFalse(policy.onInput(2102, true));
        policy.reset();
        assertTrue(policy.onInput(2103, true));
    }

    @Test public void hiddenContentCannotRenewBoostAndVisibleSamplesStartFresh() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120);
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("game");
        sample.setVisibility(false,true);
        assertTrue(sample.visible());
        policy.observeFrames(sample,0,0,sample.visible());
        assertTrue(policy.observeFrames(sample,500,60,sample.visible()));
        sample.setVisibility(false,false);
        assertFalse(sample.visible());
        for(int i=2;i<=6;i++)assertFalse(policy.observeFrames(sample,i*500,i*60,sample.visible()));
        assertEquals(0f,policy.targetRefreshRate(3000,false),0f);
        sample.setVisibility(true,false);
        assertFalse(policy.observeFrames(sample,3100,380,sample.visible()));
        assertTrue(policy.observeFrames(sample,3600,440,sample.visible()));
        StageRefreshRatePolicy.FrameSample video = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        video.setVisibility(false,true);
        assertFalse(video.visible());
        video.setVisibility(true,false);
        assertTrue(video.visible());
    }

    @Test public void onlyKnownVideoClientsOptIn() {
        assertTrue(StageRefreshRatePolicy.isVideoClient("tv.danmaku.bili"));
        assertTrue(StageRefreshRatePolicy.isVideoClient("tv.danmaku.bilibilihd"));
        assertTrue(StageRefreshRatePolicy.isVideoClient("com.ss.android.ugc.aweme"));
        assertFalse(StageRefreshRatePolicy.isVideoClient("tv.danmaku.bili.other"));
        assertFalse(StageRefreshRatePolicy.isVideoClient(null));
    }

    @Test public void steadyVideoUsesSixtyAfterTouchExpiresAndRelaxesAfterPlaybackStops() {
        for (int fps : new int[]{24, 30, 60, 90, 120}) {
            StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
            policy.setMaxRefreshRate(120f);
            policy.onInteraction(0);
            StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
            int requests = 0;
            long now = 0;
            // Same stride as onSurfaceTextureUpdated, including the first eight frames.
            for (int frames = 8; frames <= fps * 12; frames += 8) {
                now = frames * 1000L / fps;
                if (policy.observeFrames(sample, now, frames, true)) requests++;
                assertEquals(now < StageRefreshRatePolicy.TOUCH_BOOST_MS ? 120f : 60f,
                        policy.targetRefreshRate(now, false), 0f);
            }
            assertEquals(1, requests);
            long expiry = now + policy.nextRelaxDelayMs(now, false);
            assertTrue(expiry <= now + StageRefreshRatePolicy.CONTENT_HOLD_MS);
            assertEquals(0f, policy.targetRefreshRate(expiry, false), 0f);
            assertEquals(-1L, policy.nextRelaxDelayMs(expiry, false));
        }
    }

    @Test public void videoCanRequestSixtyWithoutTouchButBurstsAndRailSamplesDoNotQualify() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(144f);
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        assertFalse(policy.observeFrames(sample, 0, 0, true));
        assertFalse(policy.observeFrames(sample, 500, 24, true));
        assertFalse(policy.observeFrames(sample, 1000, 48, false));
        assertFalse(policy.observeFrames(sample, 1500, 72, true));
        assertFalse(policy.observeFrames(sample, 2000, 80, true));
        assertFalse(policy.observeFrames(sample, 2500, 104, true));
        assertEquals(0f, policy.targetRefreshRate(2500, false), 0f);
        assertTrue(policy.observeFrames(sample, 3000, 128, true));
        assertEquals(60f, policy.targetRefreshRate(3000, false), 0f);
        assertFalse(policy.observeFrames(sample, 3600, 160, false));
        assertFalse(policy.observeFrames(sample, 4200, 192, false));
        assertEquals(0f, policy.targetRefreshRate(4200, false), 0f);
    }

    @Test public void touchAndMotionOverrideVideoOnlyWhileActive() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(144f);
        StageRefreshRatePolicy.FrameSample video = new StageRefreshRatePolicy.FrameSample("com.ss.android.ugc.aweme");
        policy.onInteraction(0);
        assertFalse(policy.observeFrames(video, 0, 0, true));
        assertFalse(policy.observeFrames(video, 500, 60, true));
        assertTrue(policy.observeFrames(video, 1000, 120, true));
        assertEquals(800L, policy.nextRelaxDelayMs(1000, false));
        assertEquals(144f, policy.targetRefreshRate(1799, false), 0f);
        assertEquals(60f, policy.targetRefreshRate(1800, false), 0f);
        assertEquals(400L, policy.nextRelaxDelayMs(1800, false));
        assertEquals(144f, policy.targetRefreshRate(1900, true), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(1900, true));
        assertEquals(60f, policy.targetRefreshRate(2000, false), 0f);
        assertEquals(0f, policy.targetRefreshRate(2200, false), 0f);
    }

    @Test public void touchingPlayingVideoThenPausingDoesNotLeaveAStaleRequest() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample video = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        assertFalse(policy.observeFrames(video, 0, 0, true));
        assertFalse(policy.observeFrames(video, 500, 16, true));
        assertTrue(policy.observeFrames(video, 1000, 32, true));
        assertEquals(60f, policy.targetRefreshRate(1000, false), 0f);

        policy.onInteraction(1100);
        assertEquals(120f, policy.targetRefreshRate(1100, false), 0f);
        assertEquals(1800L, policy.nextRelaxDelayMs(1100, false));
        assertFalse(policy.observeFrames(video, 1500, 80, true));
        assertEquals(120f, policy.targetRefreshRate(2899, false), 0f);
        assertEquals(0f, policy.targetRefreshRate(2900, false), 0f);
        assertEquals(-1L, policy.nextRelaxDelayMs(2900, false));
    }

    @Test public void anotherHighFpsWindowTakesPriorityThenFallsBackToVideo() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample video = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bilibilihd");
        StageRefreshRatePolicy.FrameSample game = new StageRefreshRatePolicy.FrameSample("other.app");
        assertFalse(policy.observeFrames(video, 0, 0, true));
        assertFalse(policy.observeFrames(video, 500, 16, true));
        assertTrue(policy.observeFrames(video, 1000, 32, true));
        assertEquals(60f, policy.targetRefreshRate(1000, false), 0f);
        assertFalse(policy.observeFrames(game, 1000, 0, true));
        assertTrue(policy.observeFrames(game, 1500, 48, true));
        assertFalse(policy.observeFrames(video, 1500, 48, true));
        assertFalse(policy.observeFrames(video, 2000, 64, true));
        assertEquals(120f, policy.targetRefreshRate(2000, false), 0f);
        assertEquals(700L, policy.nextRelaxDelayMs(2000, false));
        assertEquals(60f, policy.targetRefreshRate(2700, false), 0f);
        assertEquals(500L, policy.nextRelaxDelayMs(2700, false));
        assertEquals(0f, policy.targetRefreshRate(3200, false), 0f);
    }

    @Test public void fastVideoOnRailCannotVoteOrSeedForegroundPlayback() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample video = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        assertFalse(policy.observeFrames(video, 0, 0, true));
        assertFalse(policy.observeFrames(video, 500, 60, true));
        assertFalse(policy.observeFrames(video, 1000, 120, false));
        assertFalse(policy.observeFrames(video, 1500, 180, false));
        assertFalse(policy.observeFrames(video, 2000, 240, true));
        assertFalse(policy.observeFrames(video, 2500, 300, true));
        assertEquals(0f, policy.targetRefreshRate(2500, false), 0f);
        assertTrue(policy.observeFrames(video, 3000, 360, true));
        assertEquals(60f, policy.targetRefreshRate(3000, false), 0f);
    }

    @Test public void longGapBreaksVideoCadenceEvenWhenAverageFrameRateQualifies() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        assertFalse(policy.observeFrames(sample, 0, 0, true));
        assertFalse(policy.observeFrames(sample, 500, 24, true));
        // 32 frames in 1300 ms average 24.6 fps, but the interval is too long.
        assertFalse(policy.observeFrames(sample, 1800, 56, true));
        assertFalse(policy.observeFrames(sample, 2300, 80, true));
        assertEquals(0f, policy.targetRefreshRate(2300, false), 0f);
        // An interval of exactly 1200 ms still counts as the second fresh sample.
        assertTrue(policy.observeFrames(sample, 3500, 112, true));
        assertEquals(60f, policy.targetRefreshRate(3500, false), 0f);
    }

    @Test public void wakeAndSurfaceReplacementRequireFreshSamplesFromOneWindow() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample first = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        StageRefreshRatePolicy.FrameSample second = new StageRefreshRatePolicy.FrameSample("tv.danmaku.bili");
        for (StageRefreshRatePolicy.FrameSample sample : new StageRefreshRatePolicy.FrameSample[]{first, second}) {
            assertFalse(policy.observeFrames(sample, 0, 0, true));
            assertFalse(policy.observeFrames(sample, 500, 24, true));
        }
        first.reset();
        assertFalse(policy.observeFrames(first, 1000, 48, true));
        assertFalse(policy.observeFrames(first, 1500, 72, true));
        assertTrue(policy.observeFrames(first, 2000, 96, true));
        policy.reset();
        policy.setMaxRefreshRate(90f);
        assertEquals(0f, policy.targetRefreshRate(2000, false), 0f);
        assertFalse(policy.observeFrames(second, 2100, 120, true));
        assertFalse(policy.observeFrames(second, 2600, 144, true));
        assertTrue(policy.observeFrames(second, 3100, 168, true));
        assertEquals(60f, policy.targetRefreshRate(3100, false), 0f);
        policy.setMaxRefreshRate(60f);
        assertEquals(0f, policy.targetRefreshRate(3200, true), 0f);
    }

    @Test public void replacementSurfaceStartsFreshEvenWhenFrameCountsMatch() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("other.app");
        assertFalse(policy.observeFrames(sample, 0, 8, true));
        sample.reset();
        assertFalse(policy.observeFrames(sample, 450, 8, true));
        assertFalse(policy.observeFrames(sample, 550, 24, true));
        assertTrue(policy.observeFrames(sample, 950, 56, true));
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

    @Test public void pinchAfterStationaryHoldRestartsBoostAndExistingTimerSeesLaterMoves() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(144f);
        policy.onInteraction(1000L);
        long pinch = 3100L;
        assertEquals(0f, policy.targetRefreshRate(pinch, false), 0f);
        policy.onInteraction(pinch);
        assertEquals(144f, policy.targetRefreshRate(pinch, false), 0f);
        long scheduled = pinch + policy.nextRelaxDelayMs(pinch, false);
        policy.onInteraction(pinch + 250L);
        assertEquals(144f, policy.targetRefreshRate(scheduled, false), 0f);
        assertEquals(250L, policy.nextRelaxDelayMs(scheduled, false));
        assertEquals(0f, policy.targetRefreshRate(scheduled + 250L, false), 0f);
    }

    @Test public void standardVideoRelaxesWhileHighFpsContentKeepsHighRefresh() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);

        // 60 fps video over 500 ms -> 30 frames (<= 66 fps) stays in auto/LTPO mode.
        StageRefreshRatePolicy.FrameSample sample = new StageRefreshRatePolicy.FrameSample("other.app");
        assertFalse(policy.observeFrames(sample, 1000L, 100, true));
        assertFalse(policy.observeFrames(sample, 1500L, 130, true));
        assertEquals(0f, policy.targetRefreshRate(1500L, false), 0f);

        // 90 fps game / fling over 500 ms -> 45 frames (> 66 fps) engages high refresh.
        assertTrue(policy.observeFrames(sample, 2000L, 175, true));
        assertEquals(120f, policy.targetRefreshRate(2000L, false), 0f);
        assertEquals(StageRefreshRatePolicy.CONTENT_HOLD_MS, policy.nextRelaxDelayMs(2000L, false));
        assertEquals(120f, policy.targetRefreshRate(3199L, false), 0f);
        assertEquals(0f, policy.targetRefreshRate(3200L, false), 0f);
    }

    @Test public void twoStandardVideosDoNotCombineIntoOneHighFpsStream() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample first = new StageRefreshRatePolicy.FrameSample("other.app");
        StageRefreshRatePolicy.FrameSample second = new StageRefreshRatePolicy.FrameSample("other.app");
        for (int step = 0; step <= 7200; step++) {
            long now = step * 1000L;
            assertFalse(policy.observeFrames(first, now, step * 60, true));
            assertFalse(policy.observeFrames(second, now, step * 30, true));
            assertEquals(0f, policy.targetRefreshRate(now, false), 0f);
        }
    }

    @Test public void independentStreamsExtendOneBoostAndResetAcrossPauseOrSurfaceLoss() {
        StageRefreshRatePolicy policy = new StageRefreshRatePolicy();
        policy.setMaxRefreshRate(120f);
        StageRefreshRatePolicy.FrameSample first = new StageRefreshRatePolicy.FrameSample("other.app");
        StageRefreshRatePolicy.FrameSample second = new StageRefreshRatePolicy.FrameSample("other.app");
        assertFalse(policy.observeFrames(first, 0, 8, true));
        assertFalse(policy.observeFrames(second, 0, 8, true));
        assertTrue(policy.observeFrames(first, 500, 56, true));
        assertFalse(policy.observeFrames(second, 1000, 104, true));
        assertEquals(500L, policy.nextRelaxDelayMs(1700, false));
        assertEquals(0f, policy.targetRefreshRate(2200, false), 0f);
        assertFalse(policy.observeFrames(second, 2200, 8, true));
        assertTrue(policy.observeFrames(second, 2700, 56, true));
        policy.reset();
        assertFalse(policy.observeFrames(first, 3300, 800, true));
        assertFalse(policy.observeFrames(second, 3300, 400, true));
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
