package cn.paperfly.workbench;

/**
 * Pure-Java eligibility and caching policy for the low-latency SurfaceControl display mirror
 * fast-path on settled flat windows.
 *
 * <p>All virtual displays keep their TextureView surface attached for animations, 3D rail
 * perspective, previews, and fallback. When a flat non-overlapping window is completely settled
 * on Android 13+, mirroring its virtual display directly into Display 0's SurfaceFlinger scene
 * bypasses host drawing. The virtual display still has an output surface.
 */
final class LiveMirrorPolicy {
    static final int MIN_SDK = 33;
    static final float RADIUS_TOLERANCE_PX = 0.5f;
    static final float SCALE_ISOTROPY_TOLERANCE = 0.02f;

    private LiveMirrorPolicy() {}

    static final class Inputs {
        final int sdkInt;
        final boolean mirrorSupported;
        final int displayId;
        final boolean windowReady;
        final boolean windowInteractive;
        final boolean coverVisible;
        final boolean hasOverlayPreview;
        final boolean pendingResize;
        final boolean surfaceBlocked;
        final boolean hostSettled;
        final boolean textureBackdropActive;
        final boolean flatNonOverlapping;
        final boolean cropApplied;
        final boolean clipApplied;
        final float tiltDegrees;
        final float alpha;
        final int canvasWidth;
        final int canvasHeight;
        final float scaleX;
        final float scaleY;
        final float cornerRadiusPx;

        Inputs(int sdkInt, boolean mirrorSupported, int displayId,
                boolean windowReady, boolean windowInteractive,
                boolean coverVisible, boolean hasOverlayPreview,
                boolean pendingResize, boolean surfaceBlocked,
                boolean hostSettled, boolean textureBackdropActive,
                boolean flatNonOverlapping, boolean cropApplied, boolean clipApplied,
                float tiltDegrees, float alpha,
                int canvasWidth, int canvasHeight,
                float scaleX, float scaleY, float cornerRadiusPx) {
            this.sdkInt = sdkInt;
            this.mirrorSupported = mirrorSupported;
            this.displayId = displayId;
            this.windowReady = windowReady;
            this.windowInteractive = windowInteractive;
            this.coverVisible = coverVisible;
            this.hasOverlayPreview = hasOverlayPreview;
            this.pendingResize = pendingResize;
            this.surfaceBlocked = surfaceBlocked;
            this.hostSettled = hostSettled;
            this.textureBackdropActive = textureBackdropActive;
            this.flatNonOverlapping = flatNonOverlapping;
            this.cropApplied = cropApplied;
            this.clipApplied = clipApplied;
            this.tiltDegrees = tiltDegrees;
            this.alpha = alpha;
            this.canvasWidth = canvasWidth;
            this.canvasHeight = canvasHeight;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
            this.cornerRadiusPx = cornerRadiusPx;
        }
    }

    // A stationary long press opens the radial menu without moving any app window.
    static boolean railInMotion(boolean tracking, boolean dragArmed, int axis) {
        return dragArmed || (tracking && axis != RailGesture.NONE);
    }

    // Side cards can scroll, spring back or fly out while the primary stays put. Check
    // targets as well as the current pose: a newly retargeted swap hasn't stepped yet,
    // and a finger-tracked offset can be snapped to a non-zero value with zero velocity.
    static boolean stationaryPose(StageMotion x, StageMotion y, StageMotion width, StageMotion height,
            StageMotion tilt, StageMotion sweep, StageMotion sweepY) {
        return !x.moving() && !y.moving() && !width.moving() && !height.moving()
                && !tilt.moving() && tilt.value == 0
                && !sweep.moving() && sweep.value == 0
                && !sweepY.moving() && sweepY.value == 0;
    }

    static boolean coversTexture(boolean attachedAndActive, boolean waitingForMirror, boolean screenshot) {
        return attachedAndActive && !waitingForMirror && !screenshot;
    }

    // Restrict suppression to the measured, fully visible ribbon path. Other
    // modes keep their existing TextureView pacing, including during swaps.
    static boolean suppressTexture(boolean covered, boolean ribbon, boolean needsCadence,
            boolean protectedContent, boolean readySurface, boolean reclaiming, boolean waking,
            boolean requestedCanvas, boolean resizingInput, boolean pendingCommit) {
        return covered && ribbon && !needsCadence && !protectedContent && readySurface
                && !reclaiming && !waking && !requestedCanvas && !resizingInput && !pendingCommit;
    }

    static boolean shouldMirror(Inputs in) {
        if (in == null) return false;
        if (in.sdkInt < MIN_SDK || !in.mirrorSupported) return false;
        if (in.displayId <= 0) return false;
        if (!in.windowReady || !in.windowInteractive) return false;
        if (in.coverVisible || in.hasOverlayPreview || in.pendingResize || in.surfaceBlocked) return false;
        if (!in.hostSettled || in.textureBackdropActive) return false;
        if (!in.flatNonOverlapping || in.cropApplied || in.clipApplied) return false;
        if (Math.abs(in.tiltDegrees) >= 0.01f) return false;
        if (in.alpha < 0.999f) return false;
        if (in.canvasWidth <= 0 || in.canvasHeight <= 0) return false;
        if (in.scaleX <= 0.05f || in.scaleY <= 0.05f) return false;
        if (in.cornerRadiusPx < 0f) return false;
        if (in.cornerRadiusPx > 0.01f && Math.abs(in.scaleX - in.scaleY) > SCALE_ISOTROPY_TOLERANCE) {
            return false;
        }
        return true;
    }

    static float localCornerRadiusPx(float screenCornerRadiusPx, float scaleX, float scaleY) {
        if (screenCornerRadiusPx <= 0.01f) return 0f;
        float scale = Math.max(0.05f, (scaleX + scaleY) * 0.5f);
        return Math.max(0f, screenCornerRadiusPx / scale);
    }

    static boolean cornerRadiusChanged(float appliedRadiusPx, float desiredRadiusPx) {
        if (appliedRadiusPx < 0f) return true;
        return Math.abs(appliedRadiusPx - desiredRadiusPx) > RADIUS_TOLERANCE_PX;
    }

    static boolean needsMirrorFetch(int cachedDisplayId, int desiredDisplayId,
            float cachedRadiusPx, float desiredRadiusPx, boolean hasValidControl) {
        if (desiredDisplayId <= 0) return false;
        if (!hasValidControl || cachedDisplayId != desiredDisplayId) return true;
        return cornerRadiusChanged(cachedRadiusPx, desiredRadiusPx);
    }
}
