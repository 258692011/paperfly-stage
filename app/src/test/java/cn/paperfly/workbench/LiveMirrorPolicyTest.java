package cn.paperfly.workbench;

import org.junit.Test;
import cn.paperfly.workbench.model.WorkspaceStyle;
import static org.junit.Assert.*;

public class LiveMirrorPolicyTest {
    @Test public void hostClippingRequiresOpaqueRibbonBackdropAtBothRequestAndDelivery() {
        WorkspaceStyle gradient = new WorkspaceStyle(0xff001122, 0xff243649, 0xff2a4157, 80, 80, .25f);
        assertTrue(LiveMirrorPolicy.hostClipsCorners(true, true, gradient));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(true, false, gradient));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(false, true, gradient));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(true, true, null));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(true, true,
                gradient.withBackground(-1, -1, -1, "", true)));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(true, true,
                gradient.withBackground(-1, -1, -1, "content://test/background", false)));
        for (int i = 0; i < 3; i++) {
            int[] colors = gradient.backgroundColors();
            colors[i] &= 0xfeffffff;
            assertFalse(LiveMirrorPolicy.hostClipsCorners(true, true,
                    gradient.withBackground(colors[0], colors[1], colors[2], "", false)));
        }
        assertTrue(LiveMirrorPolicy.needsMirrorFetch(8, 8, 12f, 0f, true));
        assertTrue(LiveMirrorPolicy.needsMirrorFetch(8, 8, 0f, 12f, true));
    }

    @Test public void desktopHostClippingAndBottomOnlyCornerGate() {
        WorkspaceStyle gradient = new WorkspaceStyle(0xff001122, 0xff243649, 0xff2a4157, 80, 80, .25f);
        WorkspaceStyle wallpaper = gradient.withBackground(-1, -1, -1, "", true);
        WorkspaceStyle image = gradient.withBackground(-1, -1, -1, "content://test/bg", false);

        // ExternalStagePresentation is always opaque even if local style uses wallpaper or image.
        assertTrue(LiveMirrorPolicy.hostClipsCorners(false, true, true, true, wallpaper));
        assertTrue(LiveMirrorPolicy.hostClipsCorners(false, true, true, true, image));
        assertTrue(LiveMirrorPolicy.hostClipsCorners(false, true, true, true, null));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(false, true, true, false, gradient));

        // Local desktop follows the same opaque-gradient requirement as local ribbon.
        assertTrue(LiveMirrorPolicy.hostClipsCorners(false, true, false, true, gradient));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(false, true, false, true, wallpaper));
        assertFalse(LiveMirrorPolicy.hostClipsCorners(false, true, false, true, image));

        // Bottom-only desktop outlines require zero mirror corner radius (host-clipped or maximized).
        assertTrue(LiveMirrorPolicy.supportsCornerClipping(false, 12f));
        assertTrue(LiveMirrorPolicy.supportsCornerClipping(true, 0f));
        assertFalse(LiveMirrorPolicy.supportsCornerClipping(true, 12f));
    }

    private static LiveMirrorPolicy.Inputs settled(
            int sdkInt, boolean supported, int displayId,
            boolean ready, boolean interactive,
            boolean coverVisible, boolean overlayPreview,
            boolean pendingResize, boolean surfaceBlocked,
            boolean hostSettled, boolean textureBackdrop,
            boolean flatNonOverlapping, boolean cropApplied, boolean clipApplied,
            float tilt, float alpha,
            int width, int height,
            float scaleX, float scaleY, float cornerRadiusPx) {
        return new LiveMirrorPolicy.Inputs(
                sdkInt, supported, displayId,
                ready, interactive,
                coverVisible, overlayPreview,
                pendingResize, surfaceBlocked,
                hostSettled, textureBackdrop,
                flatNonOverlapping, cropApplied, clipApplied,
                tilt, alpha,
                width, height,
                scaleX, scaleY, cornerRadiusPx);
    }

    private static LiveMirrorPolicy.Inputs baseline() {
        return settled(34, true, 12,
                true, true,
                false, false,
                false, false,
                true, false,
                true, false, false,
                0f, 1f,
                1200, 2200,
                1f, 1f, 48f);
    }

    @Test public void textureRemainsLiveUntilAttachmentAndDuringCaptureOrHandoff() {
        assertFalse(LiveMirrorPolicy.coversTexture(false, false, false));
        assertFalse(LiveMirrorPolicy.coversTexture(true, true, false));
        assertTrue(LiveMirrorPolicy.coversTexture(true, false, false));
        assertFalse(LiveMirrorPolicy.coversTexture(true, false, true));
        assertFalse(LiveMirrorPolicy.coversTexture(true, true, true));
    }

    @Test public void onlyReadyCoveredRibbonCanSkipTextureDraw() {
        assertTrue(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(false,true,false,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,false,false,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,true,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,true,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,false,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,true,true,false,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,true,false,true,false,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,true,false,false,true,false,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,true,false,false,false,true,false));
        assertFalse(LiveMirrorPolicy.canSkipTextureDraw(true,true,false,false,true,false,false,false,false,true));
    }

    @Test public void unknownAndHighEffectiveRatesKeepDrawing() {
        for (float hz : new float[]{0f, -1f, Float.NaN, 65f, 90f, 120f, 144f}) {
            assertFalse(LiveMirrorPolicy.canSampleAtRate(hz));
        }
        for (float hz : new float[]{30f, 59.94f, 60.000004f}) {
            assertTrue(LiveMirrorPolicy.canSampleAtRate(hz));
        }
    }

    private static final class TestBacking extends LiveMirrorPolicy.RibbonBacking {
        float hz = 60f;
        int reads;
        @Override float currentRateHz() { reads++; return hz; }
    }

    @Test public void idleRibbonRespondsToDisplayChangesWithoutTouchOrRepeatedRateReads() {
        TestBacking state = new TestBacking();
        state.hz = 120f;
        assertFalse(state.onHostChanged(true,false,0f,false));
        assertFalse(state.onHostChanged(true,false,0f,false));
        assertEquals(1, state.reads);
        state.hz = 60f;
        assertTrue(state.onDefaultDisplayChanged());
        assertTrue(state.sampling());
        assertFalse(state.onDefaultDisplayChanged());
        state.hz = 120f;
        assertTrue(state.onDefaultDisplayChanged());
        assertFalse(state.sampling());
        state.hz = 60f;
        assertTrue(state.onDefaultDisplayChanged());
        assertTrue(state.sampling());
    }

    @Test public void pauseAndExternalOutputDiscardSamplingUntilLocalAutoRefreshReturns() {
        TestBacking state = new TestBacking();
        assertTrue(state.onHostChanged(true,false,0f,false));
        assertTrue(state.onHostChanged(false,false,0f,false));
        assertFalse(state.sampling());
        assertFalse(state.onDefaultDisplayChanged());
        assertFalse(state.onHostChanged(true,false,120f,false)); // Resume boost.
        assertEquals(1, state.reads);
        assertTrue(state.onHostChanged(true,false,0f,false));
        assertTrue(state.onHostChanged(true,true,0f,false));
        assertFalse(state.sampling());
        assertFalse(state.onDefaultDisplayChanged());
        assertEquals(2, state.reads);
        assertTrue(state.onHostChanged(true,false,0f,false));
        assertTrue(state.sampling());
        assertEquals(3, state.reads);
    }

    @Test public void touchAndContentVotesBlockSamplingEvenIfTheDisplayReportsSixty() {
        TestBacking state = new TestBacking();
        assertTrue(state.onHostChanged(true,false,0f,false));
        assertTrue(state.onHostChanged(true,false,120f,true));
        assertTrue(state.touchBoost());
        assertFalse(state.sampling());
        assertFalse(state.onDefaultDisplayChanged());
        assertTrue(state.onHostChanged(true,false,120f,false));
        assertFalse(state.touchBoost());
        assertFalse(state.sampling());
        assertFalse(state.onHostChanged(true,false,60f,false));
        assertEquals(1, state.reads);
        assertTrue(state.onHostChanged(true,false,0f,false));
        assertTrue(state.onHostChanged(true,false,120f,false)); // Autonomous content.
        assertFalse(state.onDefaultDisplayChanged());
        assertFalse(state.sampling());
        assertEquals(2, state.reads);
    }

    @Test public void onlyIdleRibbonAtStandardSpeedSkipsDrawingWhileConsumingFrames() {
        assertEquals(LiveMirrorPolicy.TextureMode.SAMPLE_ONLY, LiveMirrorPolicy.textureMode(true,true,false,false,true));
        assertEquals(LiveMirrorPolicy.TextureMode.HIDDEN, LiveMirrorPolicy.textureMode(true,true,true,false,false));
        assertEquals(LiveMirrorPolicy.TextureMode.DRAW, LiveMirrorPolicy.textureMode(true,true,true,true,false));
        assertEquals(LiveMirrorPolicy.TextureMode.DRAW, LiveMirrorPolicy.textureMode(true,true,false,true,true));
        // The final part of the boost has no touch suppression and still needs drawing.
        assertEquals(LiveMirrorPolicy.TextureMode.DRAW, LiveMirrorPolicy.textureMode(true,true,false,false,false));
    }

    @Test public void handoffCaptureAndIneligibleWindowsRestoreTextureEvenDuringBoost() {
        for (boolean boost : new boolean[]{false, true}) {
            for (boolean high : new boolean[]{false, true}) {
                assertEquals(LiveMirrorPolicy.TextureMode.DRAW, LiveMirrorPolicy.textureMode(false,high,boost,false,false));
                assertEquals(LiveMirrorPolicy.TextureMode.DRAW, LiveMirrorPolicy.textureMode(false,high,boost,true,false));
                assertEquals(LiveMirrorPolicy.TextureMode.DRAW, LiveMirrorPolicy.textureMode(false,high,boost,false,true));
            }
        }
    }

    @Test public void standardRefreshAndExternalMirrorsKeepTheirPreviousPaths() {
        for (boolean boost : new boolean[]{false, true}) {
            for (boolean scroll : new boolean[]{false, true}) {
                assertEquals(LiveMirrorPolicy.TextureMode.HIDDEN,
                        LiveMirrorPolicy.textureMode(true,false,boost,scroll,true));
                assertEquals(boost && !scroll ? LiveMirrorPolicy.TextureMode.HIDDEN : LiveMirrorPolicy.TextureMode.DRAW,
                        LiveMirrorPolicy.textureMode(true,true,boost,scroll,false));
            }
        }
    }

    @Test public void railMotionDefersNewMirrorsButNotAStationaryHold() {
        assertFalse(LiveMirrorPolicy.railInMotion(true, false, RailGesture.NONE));
        assertTrue(LiveMirrorPolicy.railInMotion(true, true, RailGesture.NONE));
        assertTrue(LiveMirrorPolicy.railInMotion(true, false, RailGesture.HORIZONTAL));
        assertTrue(LiveMirrorPolicy.railInMotion(true, false, RailGesture.VERTICAL));
        assertFalse(LiveMirrorPolicy.railInMotion(false, false, RailGesture.VERTICAL));
    }

    @Test public void stationaryPrimaryCanKeepItsMirrorThroughoutSideCardMotion() {
        StageMotion x = new StageMotion(396), y = new StageMotion(0);
        StageMotion width = new StageMotion(2164), height = new StageMotion(1800);
        StageMotion tilt = new StageMotion(0), dx = new StageMotion(0), dy = new StageMotion(0);
        assertTrue(LiveMirrorPolicy.stationaryPose(x, y, width, height, tilt, dx, dy));
        // Even before the first animation tick, a primary swap or resize must fall back.
        for (StageMotion axis : new StageMotion[] {x, y, width, height, tilt, dx, dy}) {
            axis.target(axis.value + 1);
            assertFalse(LiveMirrorPolicy.stationaryPose(x, y, width, height, tilt, dx, dy));
            axis.target(axis.value);
            axis.velocity = -1;
            assertFalse(LiveMirrorPolicy.stationaryPose(x, y, width, height, tilt, dx, dy));
            axis.snap(axis.value);
        }
        assertTrue(LiveMirrorPolicy.stationaryPose(x, y, width, height, tilt, dx, dy));
    }

    @Test public void draggedOrTiltedCardIsNotStationaryEvenWithNoSpringMotion() {
        StageMotion atRest = new StageMotion(0), offset = new StageMotion(0);
        offset.snap(45);
        assertFalse(offset.moving());
        assertFalse(LiveMirrorPolicy.stationaryPose(atRest, atRest, atRest, atRest, offset, atRest, atRest));
        assertFalse(LiveMirrorPolicy.stationaryPose(atRest, atRest, atRest, atRest, atRest, offset, atRest));
        assertFalse(LiveMirrorPolicy.stationaryPose(atRest, atRest, atRest, atRest, atRest, atRest, offset));
    }

    @Test public void allowsSettledFlatPrimaryWindowOnApi33Plus() {
        assertTrue(LiveMirrorPolicy.shouldMirror(baseline()));
        assertTrue(LiveMirrorPolicy.shouldMirror(settled(33, true, 5,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 1f, 1080, 1920, 0.85f, 0.85f, 36f)));
    }

    @Test public void rejectsPreApi33OrUnsupportedOrInvalidDisplay() {
        assertFalse(LiveMirrorPolicy.shouldMirror(null));
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(32, true, 12,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, false, 12,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 0,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
    }

    @Test public void rejectsAnimationsBackdropsCoversFreeformTiltsCropsAndClips() {
        // Cover visible
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, true, false, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // Rail/fullscreen preview active
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, true, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // Pending resize
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, true, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // Host not settled (animating/dragging)
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, false, false,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // A local blur already sampling the TextureView blocks new mirrors
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, true,
                true, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // Freeform / side rail
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                false, false, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // Cover crop or clipBounds active
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                true, true, false, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                true, false, true, 0f, 1f, 1200, 2200, 1f, 1f, 48f)));
        // 3D tilt or translucency
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                true, false, false, 5f, 1f, 1200, 2200, 1f, 1f, 48f)));
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 0.85f, 1200, 2200, 1f, 1f, 48f)));
    }

    @Test public void rejectsAnisotropicScaleWithRoundedCornersButAllowsZeroRadiusFullscreen() {
        assertFalse(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1.0f, 0.90f, 48f)));
        assertTrue(LiveMirrorPolicy.shouldMirror(settled(36, true, 12,
                true, true, false, false, false, false, true, false,
                true, false, false, 0f, 1f, 1200, 2200, 1.0f, 0.90f, 0f)));
    }

    @Test public void computesLocalCornerRadiusAndDetectsFetchTriggers() {
        assertEquals(0f, LiveMirrorPolicy.localCornerRadiusPx(0f, 1f, 1f), 0.001f);
        assertEquals(60f, LiveMirrorPolicy.localCornerRadiusPx(48f, 0.8f, 0.8f), 0.01f);

        assertFalse(LiveMirrorPolicy.needsMirrorFetch(12, 12, 48f, 48.2f, true));
        assertTrue(LiveMirrorPolicy.needsMirrorFetch(12, 12, 48f, 0f, true));
        assertTrue(LiveMirrorPolicy.needsMirrorFetch(12, 13, 48f, 48f, true));
        assertTrue(LiveMirrorPolicy.needsMirrorFetch(12, 12, 48f, 48f, false));
        assertFalse(LiveMirrorPolicy.needsMirrorFetch(-1, 0, -1f, 0f, false));
    }
}
