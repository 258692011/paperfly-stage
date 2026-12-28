package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveMirrorPolicyTest {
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

    @Test public void onlyReadyRibbonWithoutFrameConsumersCanSuppressDrawing() {
        assertTrue(LiveMirrorPolicy.suppressTexture(true,true,false,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(false,true,false,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,false,false,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,true,false,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,true,true,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,false,false,false,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,false,true,true,false,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,false,true,false,true,false,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,false,true,false,false,true,false,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,false,true,false,false,false,true,false));
        assertFalse(LiveMirrorPolicy.suppressTexture(true,true,false,false,true,false,false,false,false,true));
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
