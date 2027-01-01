package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import cn.paperfly.workbench.model.WindowPreferences.ScreenOrientation;
import cn.paperfly.workbench.model.WorkspaceMode;

public class AppOrientationPolicyTest {
    @Test public void manualDirectionOnlyAppliesOnUnconstrainedPhonesAndKeepsTheLandscapeSide(){
        assertTrue(AppOrientationPolicy.directionAvailable(true,false,false));
        assertFalse(AppOrientationPolicy.directionAvailable(false,false,false));
        assertFalse(AppOrientationPolicy.directionAvailable(true,true,false));
        assertFalse(AppOrientationPolicy.directionAvailable(true,false,true));
        for(boolean nativeWide:new boolean[]{false,true})for(int rotation=0;rotation<4;rotation++){
            assertEquals(-1,AppOrientationPolicy.Direction.AUTO.target(nativeWide,rotation));
            int tall=AppOrientationPolicy.Direction.PORTRAIT.target(nativeWide,rotation);
            assertFalse(AppOrientationPolicy.isLandscapeSurfaceRotation(nativeWide,tall));
            int wide=AppOrientationPolicy.Direction.LANDSCAPE.target(nativeWide,rotation);
            assertTrue(AppOrientationPolicy.isLandscapeSurfaceRotation(nativeWide,wide));
            if(AppOrientationPolicy.isLandscapeSurfaceRotation(nativeWide,rotation))assertEquals(rotation,wide);
        }
    }

    @Test public void anAxisSwitchExcludesHalfTurnsAndUnknownRestoreTargets(){
        assertTrue(AppOrientationPolicy.changesAxis(0,1));
        assertTrue(AppOrientationPolicy.changesAxis(3,2));
        assertFalse(AppOrientationPolicy.changesAxis(1,3));
        assertFalse(AppOrientationPolicy.changesAxis(0,2));
        assertFalse(AppOrientationPolicy.changesAxis(0,-1));
        assertFalse(AppOrientationPolicy.changesAxis(-1,0));
    }

    @Test public void manualRotationKeepsEitherSideAndRespectsSystemWindowLimits() {
        for (boolean naturalLandscape : new boolean[]{false, true}) {
            for (int rotation = 0; rotation < 4; rotation++) {
                boolean landscape = naturalLandscape == (rotation % 2 == 0);
                assertEquals(landscape ? rotation : naturalLandscape ? 0 : 1, AppOrientationPolicy.manualRotation(
                        ScreenOrientation.LANDSCAPE, naturalLandscape, rotation, false, false));
                assertEquals(!landscape ? rotation : naturalLandscape ? 3 : 0, AppOrientationPolicy.manualRotation(
                        ScreenOrientation.PORTRAIT, naturalLandscape, rotation, false, false));
                assertEquals(-1, AppOrientationPolicy.manualRotation(
                        ScreenOrientation.AUTO, naturalLandscape, rotation, false, false));
                for (ScreenOrientation choice : ScreenOrientation.values()) {
                    assertEquals(-1, AppOrientationPolicy.manualRotation(choice, naturalLandscape, rotation, true, false));
                    assertEquals(-1, AppOrientationPolicy.manualRotation(choice, naturalLandscape, rotation, false, true));
                }
            }
        }
    }

    @Test
    public void classifiesStandardScreenOrientationConstants() {
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.REVERSE_LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_REVERSE_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_USER_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.PORTRAIT,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.PORTRAIT,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.PORTRAIT,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_USER_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.LOCKED,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_LOCKED));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.classify(AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.classify(4)); // SCREEN_ORIENTATION_SENSOR
    }

    @Test
    public void distinguishesAppBrandSlotsFromOtherPortraitActivities() {
        String base = "com.tencent.mm/.plugin.appbrand.ui.AppBrandUI";
        for (String suffix : new String[]{"", "0", "00", "12"}) {
            assertTrue(AppOrientationPolicy.isMiniProgram("com.tencent.mm", base + suffix));
        }
        assertFalse(AppOrientationPolicy.isMiniProgram("other", base + "00"));
        for (String other : new String[]{null, "com.tencent.mm/.ui.LauncherUI", base + "Proxy",
                base + "02Preview", "other/.plugin.appbrand.ui.AppBrandUI00"}) {
            assertFalse(AppOrientationPolicy.isMiniProgram("com.tencent.mm", other));
        }
    }

    @Test
    public void miniProgramOverrideRequiresCompactUnconstrainedScreen() {
        AppOrientationPolicy.Request mini = AppOrientationPolicy.Request.MINI_PROGRAM_PORTRAIT;
        for (int shortSide : new int[]{1120, 1799, 1800, 2140}) {
            boolean phone = RotationHysteresisPolicy.isCompactPhoneDisplay(2436, shortSide, 3f, 3f);
            assertEquals(shortSide < 1800, AppOrientationPolicy.shouldApplyAppOverride(phone, false, false, mini));
        }
        boolean zoomedTablet = RotationHysteresisPolicy.isCompactPhoneDisplay(1904, 3040, 3.375f, 2.75f);
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(zoomedTablet, false, false, mini));
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(true, true, false, mini));
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(true, false, true, mini));
    }

    @Test
    public void miniProgramReturnsToPortraitFromEitherSideAndYieldsToNextActivity() {
        AppOrientationPolicy.Request mini = AppOrientationPolicy.Request.MINI_PROGRAM_PORTRAIT;
        for (int side : new int[]{RotationHysteresisPolicy.ROTATION_90, RotationHysteresisPolicy.ROTATION_270}) {
            assertEquals(RotationHysteresisPolicy.ROTATION_0,
                    AppOrientationPolicy.targetOverrideRotation(false, mini, side));
            assertFalse(AppOrientationPolicy.allowsSensorTarget(false, mini, side));
        }
        assertEquals(RotationHysteresisPolicy.ROTATION_270, AppOrientationPolicy.targetOverrideRotation(
                true, mini, RotationHysteresisPolicy.ROTATION_0));
        AppOrientationPolicy.Request next = AppOrientationPolicy.resolveRequestTransition(
                mini, true, AppOrientationPolicy.Request.PORTRAIT, false, RotationHysteresisPolicy.ROTATION_0);
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(true, false, false, next));
        assertTrue(AppOrientationPolicy.allowsSensorTarget(false, next, RotationHysteresisPolicy.ROTATION_90));
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE, AppOrientationPolicy.resolveRequestTransition(
                mini, false, AppOrientationPolicy.Request.LANDSCAPE, false, RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void lockedOrientationPreservesActiveLandscapeSideAndIgnoresCrossWindowOrPortraitLock() {
        // Same window: Landscape -> LOCKED at ROTATION_90 locks to fixed LANDSCAPE.
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_90));
        // Same window: Landscape -> LOCKED at ROTATION_270 locks to fixed REVERSE_LANDSCAPE.
        assertEquals(AppOrientationPolicy.Request.REVERSE_LANDSCAPE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_270));
        // Same window: sensor-driven landscape (previous=NONE, current=ROTATION_270) -> LOCKED locks REVERSE_LANDSCAPE.
        assertEquals(AppOrientationPolicy.Request.REVERSE_LANDSCAPE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.NONE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_270));
        // Different card switching from landscape A to card B with cached LOCKED must NOT inherit A's landscape.
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.LANDSCAPE,
                        false,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_90));
        // Same window in portrait -> LOCKED stays NONE (does not enter landscape).
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.NONE,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_0));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveRequestTransition(
                        AppOrientationPolicy.Request.PORTRAIT,
                        true,
                        AppOrientationPolicy.Request.LOCKED,
                        false,
                        RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void appliesLandscapeOverrideOnlyOnCompactNonLetterboxedSingleWindowPhone() {
        assertTrue(AppOrientationPolicy.shouldApplyAppOverride(
                true, false, false, AppOrientationPolicy.Request.LANDSCAPE));
        assertTrue(AppOrientationPolicy.shouldApplyAppOverride(
                true, false, false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE));
        assertTrue(AppOrientationPolicy.shouldApplyAppOverride(
                true, false, false, AppOrientationPolicy.Request.REVERSE_LANDSCAPE));

        // Ordinary apps requesting portrait still follow normal host rotation.
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(
                true, false, false, AppOrientationPolicy.Request.NONE));
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(
                true, false, false, AppOrientationPolicy.Request.PORTRAIT));

        // Tablets, multi-window, and orientation-letterboxed hosts must never lock orientation.
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(
                false, false, false, AppOrientationPolicy.Request.LANDSCAPE));
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(
                true, true, false, AppOrientationPolicy.Request.LANDSCAPE));
        assertFalse(AppOrientationPolicy.shouldApplyAppOverride(
                true, false, true, AppOrientationPolicy.Request.LANDSCAPE));
    }

    @Test
    public void resolvesTargetLandscapeRotationForNaturalPortraitPhone() {
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                AppOrientationPolicy.targetOverrideRotation(
                        false, AppOrientationPolicy.Request.LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                AppOrientationPolicy.targetOverrideRotation(
                        false, AppOrientationPolicy.Request.REVERSE_LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        // SENSOR_LANDSCAPE preserves ROTATION_270 when already rotated clockwise.
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                AppOrientationPolicy.targetOverrideRotation(
                        false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_270));
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                AppOrientationPolicy.targetOverrideRotation(
                        false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void sensorTargetFilterBlocksPortraitBounceDuringLandscapeOverride() {
        // Fixed landscape rejects all sensor switches.
        assertFalse(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        assertFalse(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.LANDSCAPE, RotationHysteresisPolicy.ROTATION_270));

        // Sensor landscape blocks portrait (0/180) but allows flipping between 90 and 270.
        assertFalse(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_0));
        assertTrue(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_90));
        assertTrue(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.SENSOR_LANDSCAPE, RotationHysteresisPolicy.ROTATION_270));

        // No override allows all targets.
        assertTrue(AppOrientationPolicy.allowsSensorTarget(
                false, AppOrientationPolicy.Request.NONE, RotationHysteresisPolicy.ROTATION_0));
    }

    @Test
    public void leavingMiniProgramKeepsUprightHoldInsteadOfReplayingOldLandscape() {
        int portrait = RotationHysteresisPolicy.ROTATION_0;
        for (int side : new int[]{RotationHysteresisPolicy.ROTATION_90, RotationHysteresisPolicy.ROTATION_270}) {
            assertEquals(portrait, AppOrientationPolicy.rotationAfterOverrideCleared(
                    false, AppOrientationPolicy.Request.NONE, side, portrait, portrait));
            assertEquals(side, AppOrientationPolicy.rotationAfterOverrideCleared(
                    false, AppOrientationPolicy.Request.NONE, side, portrait, -1));
            assertEquals(side, AppOrientationPolicy.rotationAfterOverrideCleared(
                    false, AppOrientationPolicy.Request.NONE, side, portrait, side));
        }
    }

    @Test
    public void playerReleasingLandscapeDoesNotRotateAnAlreadyHorizontalPhoneTwice() {
        int upright = RotationHysteresisPolicy.ROTATION_0;
        for (int side : new int[]{RotationHysteresisPolicy.ROTATION_90, RotationHysteresisPolicy.ROTATION_270}) {
            // An in-place player can request portrait on exit, then landscape again on re-creation.
            assertEquals(side, AppOrientationPolicy.rotationAfterOverrideCleared(
                    false, AppOrientationPolicy.Request.PORTRAIT, side, side, side));
            assertEquals(upright, AppOrientationPolicy.rotationAfterOverrideCleared(
                    false, AppOrientationPolicy.Request.PORTRAIT, side, side, upright));
            assertEquals(upright, AppOrientationPolicy.rotationAfterOverrideCleared(
                    false, AppOrientationPolicy.Request.PORTRAIT, side, side, -1));
        }
    }

    @Test
    public void fixedPlayerAndPhysicalHoldCanUseOppositeLandscapeSides() {
        int left = RotationHysteresisPolicy.ROTATION_90;
        int right = RotationHysteresisPolicy.ROTATION_270;
        assertEquals(left, AppOrientationPolicy.rotationAfterOverrideCleared(
                false, AppOrientationPolicy.Request.PORTRAIT, right, left, right));
        assertEquals(left, AppOrientationPolicy.rotationAfterOverrideCleared(
                false, AppOrientationPolicy.Request.PORTRAIT, left, left, right));
        assertFalse(AppOrientationPolicy.isLandscapeSurfaceRotation(true, -1));
        assertFalse(AppOrientationPolicy.isLandscapeSurfaceRotation(true, 4));
    }

    @Test
    public void clearsOverrideBackToPortraitOrHonorsPhysicalLandscapeHold() {
        // When the player rotated a portrait workspace, its explicit exit restores portrait.
        assertEquals(RotationHysteresisPolicy.ROTATION_0,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, AppOrientationPolicy.Request.PORTRAIT,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_90,
                        RotationHysteresisPolicy.ROTATION_90));

        // UNSPECIFIED while phone is still held upright restores pre-override portrait.
        assertEquals(RotationHysteresisPolicy.ROTATION_0,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, AppOrientationPolicy.Request.NONE,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_90,
                        RotationHysteresisPolicy.ROTATION_0));

        // UNSPECIFIED when user physically rotated phone to landscape keeps landscape.
        assertEquals(RotationHysteresisPolicy.ROTATION_270,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, AppOrientationPolicy.Request.NONE,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_270,
                        RotationHysteresisPolicy.ROTATION_270));
    }

    @Test
    public void taskTrackerHandlesCrossPackageReturnAndTransitions() {
        // 1. Cross-package overlay (share/payment/auth) temporarily clears landscape,
        //    and returning to the player restores its dynamic landscape without a new callback.
        AppOrientationPolicy.TaskTracker crossPkg = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                crossPkg.observe("tv.danmaku.bili/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        // Player enters fullscreen landscape.
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                crossPkg.observe("tv.danmaku.bili/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));
        // Foreign share sheet opens on top (sameTopPackage=false).
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                crossPkg.observe("com.android.intentresolver/.ChooserActivity", false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));
        // Share sheet closes and returns to VideoActivity (no new orientation callback).
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                crossPkg.observe("tv.danmaku.bili/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));
        // VideoActivity finishes back to in-package MainActivity -> clears dynamic landscape.
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                crossPkg.observe("tv.danmaku.bili/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, false));

        // 2. Outgoing MainActivity requested PORTRAIT right before launching a
        //    manifest-landscape PlayerActivity -> honors manifest landscape.
        AppOrientationPolicy.TaskTracker oldPortraitRace = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                oldPortraitRace.observe("com.example/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                oldPortraitRace.observe("com.example/.LandscapePlayerActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT, 2L, false));

        // 3. New manifest-portrait Activity immediately calls setRequestedOrientation(LANDSCAPE)
        //    in onCreate() -> always adopts LANDSCAPE regardless of system stack-change timing.
        AppOrientationPolicy.TaskTracker onCreateLandscape = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                onCreateLandscape.observe("com.example/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                onCreateLandscape.observe("com.example/.PortraitManifestPlayerActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 3L, false));

        // 4. Task-level callback (fromTaskLevel=true) is honored when updated.
        AppOrientationPolicy.TaskTracker taskLevel = new AppOrientationPolicy.TaskTracker();
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                taskLevel.observe("com.example/.MainActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        false, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED, 0L, false));
        assertEquals(AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                taskLevel.observe("com.example/.VideoActivity", true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT,
                        true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE, 2L, true));
    }

    @Test
    public void syncGuardPreservesInFlightSwitchDuringAppOverrideWhenAutoRotateOff() {
        RotationHysteresisPolicy.SyncGuard guard = new RotationHysteresisPolicy.SyncGuard();
        // Compact phone 1116x2484 @ 3.0 density (372 dp), auto-rotate OFF.
        assertEquals(-1, guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 1000L,
                1116, 2484, 1116, 2484, 3.0f, 3.0f,
                false, false, true, false, false, false));
        assertTrue(guard.compactPhone);
        assertFalse(guard.naturalLandscape);

        // App requests landscape -> mark in-flight to ROTATION_90.
        guard.markInFlight(RotationHysteresisPolicy.ROTATION_90, 1100L);
        // Mid-rotation callback with mismatched bounds must not corrupt naturalLandscape or clear in-flight.
        int effective = guard.sync(
                RotationHysteresisPolicy.ROTATION_0, 1200L,
                2484, 1116, 1116, 2484, 3.0f, 3.0f,
                false, false, true, true, true, false);
        assertEquals(RotationHysteresisPolicy.ROTATION_90, effective);
        assertFalse(guard.naturalLandscape);
        assertFalse(guard.letterboxDetected);

        // Rotation settles at ROTATION_90.
        assertEquals(RotationHysteresisPolicy.ROTATION_90, guard.sync(
                RotationHysteresisPolicy.ROTATION_90, 1300L,
                2484, 1116, 2484, 1116, 3.0f, 3.0f,
                false, false, true, true, true, false));
        assertFalse(guard.naturalLandscape);
    }

    @Test
    public void multiWindowStageWithVisibleRailBlocksAppLandscapeOverride() {
        for (int orientation : new int[]{
                AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE,
                AppOrientationPolicy.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
                AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                AppOrientationPolicy.SCREEN_ORIENTATION_USER_LANDSCAPE,
                AppOrientationPolicy.SCREEN_ORIENTATION_LOCKED}) {
            assertFalse(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                    WorkspaceMode.STAGE, false, true, 1, 2, false, false, false));
            assertEquals(AppOrientationPolicy.Request.NONE,
                    AppOrientationPolicy.resolveWorkbenchAppRequest(
                            WorkspaceMode.STAGE, false, true, 1, 2, false, false, false, orientation));
            assertEquals(AppOrientationPolicy.Request.NONE,
                    AppOrientationPolicy.resolveWorkbenchAppRequest(
                            WorkspaceMode.STAGE, false, true, 1, 4, false, false, false, orientation));
        }
    }

    @Test
    public void singleCardOrHiddenRailStageHonorsLandscapeAndClearsWhenRailReturns() {
        // Single card in Stage (no other mini-windows in top/side rail) allows video fullscreen rotation.
        assertTrue(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                WorkspaceMode.STAGE, false, true, 1, 1, false, false, false));
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, false, true, 1, 1, false, false, false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));

        // Multi-window Stage with enlarged primary or hidden rail also honors landscape override.
        assertTrue(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                WorkspaceMode.STAGE, false, true, 1, 3, true, false, false));
        assertEquals(AppOrientationPolicy.Request.SENSOR_LANDSCAPE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, false, true, 1, 3, true, false, false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));

        // Exiting enlarge / showing the rail with 2+ cards immediately clears the app override
        // and restores portrait when the phone is upright (or keeps physical landscape hold).
        AppOrientationPolicy.Request cleared = AppOrientationPolicy.resolveWorkbenchAppRequest(
                WorkspaceMode.STAGE, false, true, 1, 3, false, false, false,
                AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        assertEquals(AppOrientationPolicy.Request.NONE, cleared);
        assertEquals(RotationHysteresisPolicy.ROTATION_0,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, cleared,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_90,
                        RotationHysteresisPolicy.ROTATION_0));
        assertEquals(RotationHysteresisPolicy.ROTATION_90,
                AppOrientationPolicy.rotationAfterOverrideCleared(
                        false, cleared,
                        RotationHysteresisPolicy.ROTATION_0,
                        RotationHysteresisPolicy.ROTATION_90,
                        RotationHysteresisPolicy.ROTATION_90));
    }

    @Test
    public void splitOneStepFloatingModesExternalAndInvalidPrimaryNeverRotateHostToLandscape() {
        // Split / freeform multi-app card in Stage (even alone or rail-hidden).
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, false, true, 2, 1, true, false, false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));

        // One Step with or without pinned top video blocks landscape override.
        for (boolean videoPinned : new boolean[]{false, true}) {
            for (int cards : new int[]{1, 3}) {
                assertFalse(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                        WorkspaceMode.ONE_STEP, false, true, 1, cards, false, videoPinned, false));
                assertEquals(AppOrientationPolicy.Request.NONE,
                        AppOrientationPolicy.resolveWorkbenchAppRequest(
                                WorkspaceMode.ONE_STEP, false, true, 1, cards, false, videoPinned, false,
                                AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
            }
        }
        // Pinned One Step top video also suppresses WeChat mini-program auto-rotation.
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.ONE_STEP, false, true, 1, 2, false, true, true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
        // Without a pinned top video, One Step still honors mini-program upright protection.
        assertEquals(AppOrientationPolicy.Request.MINI_PROGRAM_PORTRAIT,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.ONE_STEP, false, true, 1, 2, false, false, true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));

        // All floating-control multi-window modes never drive host rotation.
        for (WorkspaceMode mode : new WorkspaceMode[]{
                WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.PC_DESKTOP, WorkspaceMode.SPATIAL_CANVAS}) {
            assertEquals(AppOrientationPolicy.Request.NONE,
                    AppOrientationPolicy.resolveWorkbenchAppRequest(
                            mode, false, true, 1, 1, true, false, false,
                            AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
            assertEquals(AppOrientationPolicy.Request.NONE,
                    AppOrientationPolicy.resolveWorkbenchAppRequest(
                            mode, false, true, 1, 1, true, false, true,
                            AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
        }

        // External stage session and invalid/unready primary windows never rotate the local host.
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, true, true, 1, 1, true, false, false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, true, true, 1, 1, true, false, true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
        assertEquals(AppOrientationPolicy.Request.NONE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, false, false, 1, 1, true, false, false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));

        // Extended session recovering from background (hasExtendedSession=true before Presentation rebuilds)
        // keeps host untracked; disconnecting back to local (hasExtendedSession=false) restores tracking.
        assertFalse(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                WorkspaceMode.STAGE, true, true, 1, 1, false, false, false));
        assertTrue(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                WorkspaceMode.STAGE, false, true, 1, 1, false, false, false));
        assertEquals(AppOrientationPolicy.Request.LANDSCAPE,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, false, true, 1, 1, false, false, false,
                        AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
    }

    @Test
    public void miniProgramPortraitRemainsActiveInMultiWindowStage() {
        assertTrue(AppOrientationPolicy.tracksWorkbenchAppOrientation(
                WorkspaceMode.STAGE, false, true, 1, 3, false, false, true));
        assertEquals(AppOrientationPolicy.Request.MINI_PROGRAM_PORTRAIT,
                AppOrientationPolicy.resolveWorkbenchAppRequest(
                        WorkspaceMode.STAGE, false, true, 1, 3, false, false, true,
                        AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
    }

    @Test
    public void dynamicLandscapeOverridesStaticManifestFixedPortrait() {
        assertTrue(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_UNSPECIFIED));
        assertTrue(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
        assertTrue(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_LOCKED));
        assertFalse(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_LANDSCAPE));
        assertFalse(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_REVERSE_LANDSCAPE));
        assertFalse(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        assertFalse(AppOrientationPolicy.isEffectiveFixedPortrait(
                true, AppOrientationPolicy.SCREEN_ORIENTATION_USER_LANDSCAPE));
        assertFalse(AppOrientationPolicy.isEffectiveFixedPortrait(
                false, AppOrientationPolicy.SCREEN_ORIENTATION_PORTRAIT));
    }
}
