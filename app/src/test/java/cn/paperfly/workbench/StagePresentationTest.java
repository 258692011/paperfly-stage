package cn.paperfly.workbench;

import cn.paperfly.workbench.model.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class StagePresentationTest {
    @Test public void batchCloseOffersOnePickerAndStaleRequestsCannotReopenIt(){
        int offers=0;
        for(int remaining=3;remaining>=0;remaining--){
            if(StagePresentation.needsPickerAfterClose(WorkspaceMode.STAGE,remaining,false))offers++;
        }
        assertEquals(1,offers);
        StagePresentation.ClosePicker request=new StagePresentation.ClosePicker(2,4);
        assertTrue(request.consume(2,4));
        assertFalse(request.consume(2,4));
        assertFalse(new StagePresentation.ClosePicker(2,4).consume(3,4));
        assertFalse(new StagePresentation.ClosePicker(2,4).consume(2,5));
    }

    @Test public void lastCloseOnlyPicksOnAnOtherwiseBlankWorkspace(){
        for(WorkspaceMode mode:WorkspaceMode.values()){
            assertFalse(StagePresentation.needsPickerAfterClose(mode,1,false));
            boolean blank=mode==WorkspaceMode.STAGE
                    ||mode==WorkspaceMode.SPATIAL_CANVAS;
            assertEquals(mode.name(),blank,StagePresentation.needsPickerAfterClose(mode,0,true));
            assertEquals(mode.name(),blank||mode==WorkspaceMode.ONE_STEP,
                    StagePresentation.needsPickerAfterClose(mode,0,false));
        }
    }

    @Test public void pictureExitFrameStopsOnFailureRotationStopOrTimeout(){
        assertTrue(StagePresentation.retainExitFrame(true,false,false,0));
        assertTrue(StagePresentation.retainExitFrame(true,false,false,349));
        assertFalse(StagePresentation.retainExitFrame(true,false,false,350));
        assertFalse(StagePresentation.retainExitFrame(false,false,false,20));
        assertFalse(StagePresentation.retainExitFrame(true,true,false,20));
        assertFalse(StagePresentation.retainExitFrame(true,false,true,20));
    }

    @Test public void switchingFromVideoSkipsOutgoingAxisAndOnlyRetriesAnIgnoredRotation(){
        StagePresentation p=new StagePresentation();
        p.setWorkspaceFullscreen(true);
        p.deferPrimaryCanvas(false,true);
        int first=p.awaitPrimaryRotation();
        assertFalse(p.takePrimaryCanvasRequest());
        p.clearPrimaryCanvasRequest(); // scene resized, no delayed fit
        assertFalse(p.resumeIfRotationIgnored(first));
        int second=p.awaitPrimaryRotation();
        p.deferPrimaryCanvas(false,false); // different selection
        assertFalse(p.resumeIfRotationIgnored(second));
        int third=p.awaitPrimaryRotation();
        assertFalse(p.takePrimaryCanvasRequest());
        assertTrue(p.resumeIfRotationIgnored(third));
        assertTrue(p.takePrimaryCanvasRequest());
        assertFalse(p.resumeIfRotationIgnored(third));
        assertFalse(p.takePrimaryCanvasRequest());
    }

    @Test public void redrawLoadingContentOnlyWhenTheHostChangesAspect(){
        assertFalse(StagePresentation.loadingAspectChanged(1f,1f,.4f,.4f));
        assertFalse(StagePresentation.loadingAspectChanged(.8f,.25f,1.6f,.501f));
        assertTrue(StagePresentation.loadingAspectChanged(.8f,.25f,1f,1f));
        assertTrue(StagePresentation.loadingAspectChanged(.2f,.5f,.5f,.2f));
        assertFalse(StagePresentation.loadingAspectChanged(.2f,.5f,0f,0f));
        assertTrue(StagePresentation.loadingAspectChanged(0f,0f,.2f,.5f));
    }

    @Test public void dismissingStagePillNeverRestoresTheLayoutOrHidesTheNextReturn(){
        StagePresentation p=new StagePresentation();
        p.setWorkspaceMode(WorkspaceMode.STAGE);
        assertFalse(p.dismissStageRestorePill());
        assertTrue(p.setStageEnlarged(true));
        assertTrue(p.dismissStageRestorePill());
        assertTrue(p.stageEnlarged());
        assertTrue(p.restorePillDismissed());
        assertTrue(p.setStageEnlarged(false));
        assertTrue(p.setStageEnlarged(true));
        assertFalse(p.restorePillDismissed());
        assertTrue(p.dismissStageRestorePill());
        p.setWorkspaceMode(WorkspaceMode.PARALLEL);
        assertFalse(p.restorePillDismissed());
        assertFalse(p.dismissStageRestorePill());
        p.setWorkspaceMode(WorkspaceMode.STAGE);
        assertTrue(p.setStageEnlarged(true));
        assertFalse(p.restorePillDismissed());
    }

    @Test public void windowMenusStayIndependentOfDockAndNeverAppearInStageMode() {
        StagePresentation p=new StagePresentation();
        assertTrue(p.parallelMenusPinned());
        assertEquals(StagePresentation.WindowMenus.HIDDEN,p.windowMenus());
        p.setParallelMode(true);
        assertEquals(StagePresentation.WindowMenus.PINNED,p.windowMenus());
        assertFalse(p.parallelControlsVisible());
        p.setWorkspaceFullscreen(true);
        assertEquals(StagePresentation.WindowMenus.PINNED,p.windowMenus());
        p.setParallelControlsVisible(true);
        assertEquals(StagePresentation.WindowMenus.WITH_DOCK,p.windowMenus());
        p.setParallelMenusPinned(false);
        assertEquals(StagePresentation.WindowMenus.WITH_DOCK,p.windowMenus());
        p.setParallelControlsVisible(false);
        assertEquals(StagePresentation.WindowMenus.HIDDEN,p.windowMenus());
        p.setParallelMode(false);
        p.setParallelMode(true);
        assertEquals(StagePresentation.WindowMenus.HIDDEN,p.windowMenus());
        p.setParallelMenusPinned(true);
        assertEquals(StagePresentation.WindowMenus.PINNED,p.windowMenus());
        p.setParallelMode(false);
        assertEquals(StagePresentation.WindowMenus.HIDDEN,p.windowMenus());
    }

    @Test public void backgroundSurfaceParkingMatchesTheVerifiedZuxosDevice() {
        assertTrue(StagePresentation.parkBackgroundSurfaces("LENOVO","TB322FC",36));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo","TB323FU",36));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo","TB710FU",35));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Xiaomi","piano",37));
        assertFalse(StagePresentation.parkBackgroundSurfaces("HONOR","HES-W00",37));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo","TB322FC",35));
        assertFalse(StagePresentation.parkBackgroundSurfaces("Lenovo",null,36));
    }

    @Test public void taskReclaimAfterStopIsDeviceIndependentUnlessEndingOrRotating() {
        assertTrue(StagePresentation.reclaimTasksAfterStop(false,true,false));
        assertFalse(StagePresentation.reclaimTasksAfterStop(true,true,false));
        assertFalse(StagePresentation.reclaimTasksAfterStop(false,false,false));
        assertFalse(StagePresentation.reclaimTasksAfterStop(false,true,true));
    }

    @Test public void workspaceFullscreenIsTheOnlyImmersiveModeAndTransitionsAreIdempotent() {
        StagePresentation p=new StagePresentation();
        assertFalse(p.workspaceFullscreen());assertFalse(p.immersive());assertTrue(p.showsDock());
        assertTrue(p.setWorkspaceFullscreen(true));assertTrue(p.workspaceFullscreen());assertTrue(p.immersive());
        assertFalse(p.setWorkspaceFullscreen(true));assertTrue(p.immersive());
        assertTrue(p.setWorkspaceFullscreen(false));assertFalse(p.immersive());assertTrue(p.showsDock());
        assertFalse(p.setWorkspaceFullscreen(false));assertFalse(p.immersive());
    }

    @Test public void workspaceFullscreenDoesNotChangeSplitOwnershipOrderOrSavedSnapshot() {
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main");
        WorkspaceCard split=new WorkspaceCard("split",Arrays.asList(a,b),b.component,.65f,2);
        WorkspaceDefinition saved=new WorkspaceDefinition("saved","Video",Arrays.asList(split,WorkspaceCard.single("side",new AppTarget("c/.Main"))),WorkspaceStyle.DEFAULT);
        WorkspaceDraft draft=new WorkspaceDraft(saved);CardSession session=new CardSession();session.bind(draft);
        session.add(10,"a/.Main");session.add(11,"b/.Main");session.add(12,"c/.Main");
        WorkspaceDefinition before=draft.snapshot();StagePresentation p=new StagePresentation();
        assertTrue(p.setWorkspaceFullscreen(true));assertSame(before,draft.snapshot());
        assertSame(split,session.card(10));assertSame(split,session.card(11));
        assertTrue(p.setWorkspaceFullscreen(false));assertSame(before,draft.snapshot());assertSame(split,saved.cards.get(0));
        assertEquals(11,session.primary());assertEquals(0,session.slotOf(10));assertEquals(1,session.slotOf(12));
        session.select(12);assertEquals(1,session.slotOf(10));assertEquals(1,session.slotOf(11));
        assertEquals("split",saved.cards.get(0).id);assertEquals(b.component,saved.cards.get(0).focusedWindowId);
    }

    @Test public void freshSessionDoesNotRestoreTransientWorkspaceFullscreen() {
        StagePresentation old=new StagePresentation();old.setWorkspaceFullscreen(true);
        StagePresentation fresh=new StagePresentation();assertFalse(fresh.immersive());assertTrue(fresh.showsDock());
    }

    @Test public void workspaceFullscreenAloneCollapsesDockAndExitRestoresItsAvailability() {
        StagePresentation p=new StagePresentation();assertTrue(p.showsDock());
        p.setWorkspaceFullscreen(true);assertFalse(p.showsDock());
        p.setWorkspaceFullscreen(false);assertTrue(p.showsDock());
    }

    @Test public void switchingToOneStepShowsPausedSidePanesWithoutChangingStageIconPreference() {
        StagePresentation p=new StagePresentation();
        assertFalse(p.showsRailPreview(true,false));
        assertTrue(p.showsRailPreview(false,false));
        p.setWorkspaceMode(WorkspaceMode.ONE_STEP);
        assertTrue(p.showsRailPreview(true,false));
        assertTrue(p.showsRailPreview(false,false));
        assertFalse(p.showsRailPreview(true,true));
        p.setWorkspaceMode(WorkspaceMode.STAGE);
        assertFalse(p.showsRailPreview(true,false));
        assertFalse(p.showsRailPreview(false,true));
    }

    @Test public void otherModesOwnTheirPreviewPolicy() {
        StagePresentation p=new StagePresentation();
        for(WorkspaceMode mode:WorkspaceMode.values()){
            p.setWorkspaceMode(mode);
            if(p.workspaceMode()==WorkspaceMode.STAGE||p.oneStepMode())continue;
            assertFalse(p.showsRailPreview(false,false));
            assertFalse(p.showsRailPreview(true,false));
        }
    }

    @Test public void pausedStandardRailPreviewKeepsTheLastFrameVisible() {
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,false),0);
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,true),0);
    }

    @Test public void iconOnlyCardsKeepTheirPreviewHiddenWithoutMinimizedOrAppFullscreenState() {
        assertEquals(0,StagePresentation.previewAlpha(.73f,true,true,false),0);
        assertEquals(0,StagePresentation.previewAlpha(.73f,true,true,true),0);
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,false),0);
        assertEquals(.73f,StagePresentation.previewAlpha(.73f,true,false,true),0);
    }

    @Test public void pauseDescriptionAppliesToVisibleStandardPausedRailCards() {
        assertTrue(StagePresentation.describesRailPause(true,true,false,true));
        assertFalse(StagePresentation.describesRailPause(false,true,false,true));
        assertFalse(StagePresentation.describesRailPause(true,true,false,false));
        assertFalse(StagePresentation.describesRailPause(true,false,false,true));
        assertFalse(StagePresentation.describesRailPause(true,true,true,true));
    }

    @Test public void workspaceFullscreenCoalescesPrimarySwapsWithoutQueuingFocusChanges() {
        StagePresentation presentation=new StagePresentation();
        presentation.deferPrimaryCanvas(false);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.setWorkspaceFullscreen(true);
        presentation.deferPrimaryCanvas(true);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.deferPrimaryCanvas(false);
        presentation.deferPrimaryCanvas(false);
        presentation.deferPrimaryCanvas(true);
        assertTrue(presentation.takePrimaryCanvasRequest());
        assertFalse(presentation.takePrimaryCanvasRequest());
    }

    @Test public void leavingFullscreenClearsAnUnsettledSwap() {
        StagePresentation presentation=new StagePresentation();
        presentation.setWorkspaceFullscreen(true);
        presentation.deferPrimaryCanvas(false);
        presentation.setWorkspaceFullscreen(false);
        presentation.setWorkspaceFullscreen(true);
        assertFalse(presentation.takePrimaryCanvasRequest());
    }

    @Test public void homeTransitionAndMinimizedDesktopUseTheSameCancellableGrace() {
        assertTrue(StagePresentation.deferUserLeaveHandoff(36,false));
        assertTrue(StagePresentation.deferUserLeaveHandoff(35,true));
        assertFalse(StagePresentation.deferUserLeaveHandoff(35,false));
        assertFalse(StagePresentation.deferUserLeaveHandoff(37,false));
    }

    @Test public void userLeavePreparesBackgroundHandoffOnlyWhenLeavingOrdinaryStage() {
        assertTrue(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(true, true, false, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, false, false, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, true, false, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, true, false, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, false, true, false));
        assertFalse(StagePresentation.shouldPrepareBackgroundHandoff(false, true, false, false, false, true));
    }

    @Test public void screenOffPausesInPlaceWithoutTaskMigrationAndExternalPickerSkipsBoth() {
        assertTrue(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, false, false));
        assertFalse(StagePresentation.shouldSnapshotOnStop(false, true, false, false, false, false, false));

        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, false, true));
        assertTrue(StagePresentation.shouldSnapshotOnStop(false, true, false, false, false, false, true));

        // External picker (image picker / developer settings) skips both screen-off pause and handoff.
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, true, false, false, false));
        assertFalse(StagePresentation.shouldSnapshotOnStop(false, true, false, true, false, false, true));

        // Already prepared in onUserLeaveHint or Y700 parkSurfaces skips both.
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, true, false, false));
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, true, false));

        // Interactive screen showing Keyguard (e.g. brief wake before onStop) still pauses in place
        // instead of migrating tasks to Display 0.
        assertTrue(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, false, true, true));
        assertFalse(StagePresentation.shouldSnapshotOnStop(false, true, false, false, false, false, true, true));
        assertFalse(StagePresentation.shouldPauseForScreenOff(false, true, false, false, false, false, true, false));
        assertTrue(StagePresentation.shouldSnapshotOnStop(false, true, false, false, false, false, true, false));

        // Unlock into another app then lock again within 350ms: re-arm listener instead of handing off.
        assertEquals(StagePresentation.DeferredUnlockAction.REARM_UNLOCK_LISTENER,
                StagePresentation.deferredUnlockAction(true, false, true, false, false, false));
        assertEquals(StagePresentation.DeferredUnlockAction.REARM_UNLOCK_LISTENER,
                StagePresentation.deferredUnlockAction(true, false, true, false, true, true));
        // Still unlocked and stopped after 350ms: hand off to background and release lock.
        assertEquals(StagePresentation.DeferredUnlockAction.HANDOFF_TO_BACKGROUND,
                StagePresentation.deferredUnlockAction(true, false, true, false, true, false));
        // Already restarting into StageActivity (onStart ran) or not screen-off paused: no-op.
        assertEquals(StagePresentation.DeferredUnlockAction.NONE,
                StagePresentation.deferredUnlockAction(true, true, true, false, true, false));
        assertEquals(StagePresentation.DeferredUnlockAction.NONE,
                StagePresentation.deferredUnlockAction(false, false, true, false, true, false));
        assertEquals(StagePresentation.DeferredUnlockAction.NONE,
                StagePresentation.deferredUnlockAction(true, false, false, false, true, false));
        assertEquals(StagePresentation.DeferredUnlockAction.NONE,
                StagePresentation.deferredUnlockAction(true, false, true, true, true, false));
    }

    @Test public void localSoftKeyboardReducesCardCornerRadiusWithoutAlteringFullscreenOrSideCards() {
        assertEquals(18, StagePresentation.cardCornerRadiusDp(false, false, true, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(false, false, true, true));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(false, true, true, true));
        assertEquals(14, StagePresentation.cardCornerRadiusDp(false, false, false, false));
        assertEquals(14, StagePresentation.cardCornerRadiusDp(false, false, false, true));
        assertEquals(10, StagePresentation.cardCornerRadiusDp(true, false, false, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(true, false, false, true));
        assertEquals(12, StagePresentation.cardCornerRadiusDp(WorkspaceMode.WORKBENCH_WINDOWS, false, false, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(WorkspaceMode.WORKBENCH_WINDOWS, false, false, true));
        assertEquals(16, StagePresentation.cardCornerRadiusDp(WorkspaceMode.OPEN_CANVAS, false, false, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(WorkspaceMode.OPEN_CANVAS, false, false, true));
    }

    @Test public void workspaceModeTransitionsAreIdempotentAndClearTransientControls() {
        StagePresentation p = new StagePresentation();
        assertEquals(WorkspaceMode.STAGE, p.workspaceMode());
        assertFalse(p.parallelMode());
        assertFalse(p.setWorkspaceMode(WorkspaceMode.STAGE));
        assertTrue(p.setWorkspaceMode(WorkspaceMode.PARALLEL));
        assertEquals(WorkspaceMode.PARALLEL, p.workspaceMode());
        assertTrue(p.parallelMode());
        assertTrue(p.setParallelControlsVisible(true));
        assertTrue(p.parallelControlsVisible());
        assertTrue(p.setWorkspaceMode(WorkspaceMode.WORKBENCH_WINDOWS));
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS, p.workspaceMode());
        assertFalse(p.parallelMode());
        assertTrue(p.usesFloatingControls());
        assertTrue(p.setParallelControlsVisible(true));
        assertTrue(p.parallelControlsVisible());
        assertTrue(p.setWorkspaceMode(WorkspaceMode.STAGE));
        assertFalse(p.parallelControlsVisible());
        // Implemented HyperOS and Open Canvas modes activate cleanly and support shared floating controls.
        assertTrue(p.setWorkspaceMode(WorkspaceMode.WORKBENCH_WINDOWS));
        assertTrue(p.usesFloatingControls());
        assertTrue(p.setFloatingControlsVisible(true));
        assertTrue(p.floatingControlsVisible());
        assertTrue(p.setWorkspaceMode(WorkspaceMode.OPEN_CANVAS));
        assertTrue(p.openCanvasMode());
        assertTrue(p.usesFloatingControls());
        assertTrue(p.setFloatingControlsVisible(true));
        assertTrue(p.floatingControlsVisible());
        assertTrue(p.setWorkspaceMode(WorkspaceMode.STAGE));
        assertFalse(p.floatingControlsVisible());
        assertEquals(WorkspaceMode.STAGE, p.workspaceMode());
    }

    @Test public void desktopClearsTransientToolsAndIsImmersiveByDefaultWithoutAlteringPreference() {
        StagePresentation p = new StagePresentation();
        p.setWorkspaceMode(WorkspaceMode.PARALLEL);
        assertFalse(p.workspaceFullscreen());
        assertFalse(p.immersive());
        p.setFloatingControlsVisible(true);
        assertTrue(p.setWorkspaceMode(WorkspaceMode.PC_DESKTOP));
        assertFalse(p.workspaceFullscreen());
        assertTrue(p.immersive());
        assertFalse(p.floatingControlsVisible());
        // PC Desktop uses its dedicated taskbar and does not participate in the unified floating Dock.
        assertFalse(p.usesUnifiedDock());
        assertFalse(p.setFloatingControlsVisible(true));
        assertFalse(p.setWorkspaceMode(WorkspaceMode.PC_DESKTOP));
        assertEquals(DesktopSession.CORNER_DP, StagePresentation.cardCornerRadiusDp(p.workspaceMode(), true, true, false));
        assertEquals(4, StagePresentation.cardCornerRadiusDp(p.workspaceMode(), true, false, true));
        assertTrue(p.setWorkspaceMode(WorkspaceMode.STAGE));
        assertFalse(p.immersive());
        assertFalse(p.floatingControlsVisible());

        // Leaving PC mode preserves an explicit fullscreen preference.
        p.setWorkspaceFullscreen(true);
        p.setWorkspaceMode(WorkspaceMode.PC_DESKTOP);
        assertTrue(p.immersive());
        p.setWorkspaceMode(WorkspaceMode.STAGE);
        assertTrue(p.workspaceFullscreen());
        assertTrue(p.immersive());
    }

    @Test public void oneStepClearsParallelControlsAndKeepsItsFullscreenPrimaryCorners() {
        StagePresentation p = new StagePresentation();
        assertFalse(p.oneStepMode());
        p.setWorkspaceMode(WorkspaceMode.PARALLEL);
        p.setParallelControlsVisible(true);
        assertTrue(p.setWorkspaceMode(WorkspaceMode.ONE_STEP));
        assertTrue(p.oneStepMode());
        assertFalse(p.dockSupportedByMode());
        assertFalse(p.showsDock());
        assertFalse(p.parallelMode());
        assertFalse(p.parallelControlsVisible());
        assertFalse(p.usesFloatingControls());
        assertFalse(p.setWorkspaceMode(WorkspaceMode.ONE_STEP));
        assertTrue(p.setWorkspaceMode(WorkspaceMode.STAGE));
        assertTrue(p.dockSupportedByMode());
        assertTrue(p.showsDock());
        assertTrue(p.setWorkspaceFullscreen(true));
        // Fullscreen hides Dock without revoking mode Dock support (preserving fullscreen fade transitions).
        assertTrue(p.dockSupportedByMode());
        assertFalse(p.showsDock());
        assertTrue(p.setWorkspaceFullscreen(false));
        assertTrue(p.showsDock());
        assertTrue(p.setWorkspaceMode(WorkspaceMode.ONE_STEP));

        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.ONE_STEP, false, true, false));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.ONE_STEP, true, false, false));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.ONE_STEP, false, true, true));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.ONE_STEP, true, false, true));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.ONE_STEP, true, true, false));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.ONE_STEP, true, true, true));
    }

    @Test public void ordinaryModeDefersPrimaryCanvasOnlyWhenPromotedCardIsStale() {
        StagePresentation presentation = new StagePresentation();
        presentation.deferPrimaryCanvas(false, false);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.deferPrimaryCanvas(true, true);
        assertFalse(presentation.takePrimaryCanvasRequest());
        presentation.deferPrimaryCanvas(false, true);
        assertTrue(presentation.takePrimaryCanvasRequest());
        assertFalse(presentation.takePrimaryCanvasRequest());
    }

    @Test public void portraitGameSlotsUseSecondarySplitIndependentlyOfMainPane() {
        StagePresentation p = new StagePresentation();
        p.setSceneFraction(ParallelLayout.Axis.COLUMNS,.70f);
        p.setSceneFraction(ParallelLayout.Axis.ROWS,.70f);
        for (boolean portrait : new boolean[]{true,false,true}) {
            ParallelLayout.Axis main = portrait ? ParallelLayout.Axis.ROWS : ParallelLayout.Axis.COLUMNS;
            ParallelLayout.Axis pair = portrait ? ParallelLayout.Axis.COLUMNS : ParallelLayout.Axis.TRAILING_ROWS;
            assertEquals(.70f,p.sceneFraction(StagePresentation.sceneAxis(main,portrait,3)),.001f);
            assertEquals(.50f,p.sceneFraction(StagePresentation.sceneAxis(pair,portrait,3)),.001f);
            assertEquals(main,StagePresentation.sceneAxis(main,portrait,2));
        }
        p.setSceneFraction(StagePresentation.sceneAxis(ParallelLayout.Axis.COLUMNS,true,3),.42f);
        assertEquals(.42f,p.sceneFraction(ParallelLayout.Axis.TRAILING_ROWS),.001f);
        assertEquals(.70f,p.sceneFraction(ParallelLayout.Axis.COLUMNS),.001f);
    }

    @Test public void parallelFractionsStayIsolatedPerPresetAndRoundTripThroughPreferences() {
        StagePresentation presentation = new StagePresentation();
        assertTrue(presentation.setParallelPreset(3, ParallelLayout.Preset.THREE_BOTTOM_MAIN));
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.THREE_BOTTOM_MAIN, ParallelLayout.Axis.ROWS, 0.31f));
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.THREE_BOTTOM_MAIN, ParallelLayout.Axis.COLUMNS, 0.42f));

        assertTrue(presentation.setParallelPreset(4, ParallelLayout.Preset.FOUR_GRID));
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.FOUR_GRID, ParallelLayout.Axis.ROWS, 0.64f));
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.FOUR_GRID, ParallelLayout.Axis.TRAILING_ROWS, 0.36f));

        // Switching 3-tile preset and switching back keeps the custom fractions for THREE_BOTTOM_MAIN.
        assertTrue(presentation.setParallelPreset(3, ParallelLayout.Preset.THREE_LEFT_MAIN));
        assertEquals(0.5f, presentation.parallelFraction(ParallelLayout.Preset.THREE_LEFT_MAIN, ParallelLayout.Axis.COLUMNS), 0.0001f);
        assertTrue(presentation.setParallelPreset(3, ParallelLayout.Preset.THREE_BOTTOM_MAIN));
        assertEquals(0.31f, presentation.parallelFraction(ParallelLayout.Preset.THREE_BOTTOM_MAIN, ParallelLayout.Axis.ROWS), 0.0001f);
        assertEquals(0.42f, presentation.parallelFraction(ParallelLayout.Preset.THREE_BOTTOM_MAIN, ParallelLayout.Axis.COLUMNS), 0.0001f);

        // Tri-column first divider keeps second divider valid (>= first + 0.18).
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.COLUMNS, 0.54f));
        assertTrue(presentation.parallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.SECOND_COLUMNS) >= 0.72f - 0.0001f);

        // Round-trip into a brand-new StagePresentation (simulating exit + reopen).
        ParallelLayoutPreferences snapshot = presentation.parallelLayoutPreferences();
        StagePresentation reopened = new StagePresentation();
        reopened.restoreParallelLayouts(snapshot);
        assertEquals(ParallelLayout.Preset.THREE_BOTTOM_MAIN, reopened.parallelPreset(3));
        assertEquals(ParallelLayout.Preset.FOUR_GRID, reopened.parallelPreset(4));
        assertEquals(0.31f, reopened.parallelFraction(ParallelLayout.Preset.THREE_BOTTOM_MAIN, ParallelLayout.Axis.ROWS), 0.0001f);
        assertEquals(0.42f, reopened.parallelFraction(ParallelLayout.Preset.THREE_BOTTOM_MAIN, ParallelLayout.Axis.COLUMNS), 0.0001f);
        assertEquals(0.64f, reopened.parallelFraction(ParallelLayout.Preset.FOUR_GRID, ParallelLayout.Axis.ROWS), 0.0001f);
        assertEquals(0.36f, reopened.parallelFraction(ParallelLayout.Preset.FOUR_GRID, ParallelLayout.Axis.TRAILING_ROWS), 0.0001f);
        assertEquals(snapshot, reopened.parallelLayoutPreferences());
    }

    @Test public void resetParallelAxisRestoresFullTriGroupEvenFromExtremeFirstDivider() {
        StagePresentation presentation = new StagePresentation();
        // Extreme tri-columns: first at 0.56 forces second to 0.74.
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.COLUMNS, 0.56f));
        assertEquals(0.56f, presentation.parallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.COLUMNS), 0.0001f);
        assertEquals(0.74f, presentation.parallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.SECOND_COLUMNS), 0.0001f);
        assertTrue(presentation.resetParallelAxis(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.SECOND_COLUMNS));
        assertEquals(1f / 3f, presentation.parallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.COLUMNS), 0.0001f);
        assertEquals(2f / 3f, presentation.parallelFraction(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.SECOND_COLUMNS), 0.0001f);
        assertFalse(presentation.resetParallelAxis(ParallelLayout.Preset.THREE_COLUMNS, ParallelLayout.Axis.SECOND_COLUMNS));

        // Extreme tri-rows on FOUR_LEFT_MAIN: resetting SECOND_ROWS restores tri-rows while preserving COLUMNS.
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.COLUMNS, 0.40f));
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.TRAILING_ROWS, 0.56f));
        assertEquals(0.74f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.SECOND_ROWS), 0.0001f);
        assertTrue(presentation.resetParallelAxis(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.SECOND_ROWS));
        assertEquals(0.40f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.COLUMNS), 0.0001f);
        assertEquals(1f / 3f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.TRAILING_ROWS), 0.0001f);
        assertEquals(2f / 3f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.SECOND_ROWS), 0.0001f);
        assertFalse(presentation.resetParallelAxis(ParallelLayout.Preset.FOUR_LEFT_MAIN, ParallelLayout.Axis.SECOND_ROWS));

        // Extreme tri-rows on FOUR_RIGHT_MAIN: resetting SECOND_ROWS restores ROWS + SECOND_ROWS while preserving COLUMNS.
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.COLUMNS, 0.62f));
        assertTrue(presentation.setParallelFraction(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.ROWS, 0.56f));
        assertEquals(0.74f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.SECOND_ROWS), 0.0001f);
        assertTrue(presentation.resetParallelAxis(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.SECOND_ROWS));
        assertEquals(0.62f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.COLUMNS), 0.0001f);
        assertEquals(1f / 3f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.ROWS), 0.0001f);
        assertEquals(2f / 3f, presentation.parallelFraction(ParallelLayout.Preset.FOUR_RIGHT_MAIN, ParallelLayout.Axis.SECOND_ROWS), 0.0001f);
    }

    @Test public void stageTemporaryEnlargeHidesDockIsTransientAndClearsOnModeSwitch() {
        StagePresentation p = new StagePresentation();
        assertFalse(p.stageEnlarged());
        assertTrue(p.showsDock());
        assertFalse(p.immersive());

        // Enter temporary enlarge: hides Dock without entering immersive system-bar fullscreen.
        assertTrue(p.setStageEnlarged(true));
        assertFalse(p.setStageEnlarged(true));
        assertTrue(p.stageEnlarged());
        assertFalse(p.showsDock());
        assertFalse(p.immersive());

        // Enlarged primary card uses 0dp corners while side cards stay rounded.
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.STAGE, false, true, false, true));
        assertEquals(0, StagePresentation.cardCornerRadiusDp(WorkspaceMode.STAGE, false, true, true, true));
        assertEquals(14, StagePresentation.cardCornerRadiusDp(WorkspaceMode.STAGE, false, false, false, true));

        // Card swap while enlarged requests primary canvas adaptation.
        p.deferPrimaryCanvas(true, false);
        assertFalse(p.takePrimaryCanvasRequest());
        p.deferPrimaryCanvas(false, false);
        assertTrue(p.takePrimaryCanvasRequest());
        assertFalse(p.takePrimaryCanvasRequest());

        // Orthogonal to workspaceFullscreen: toggling fullscreen preserves stageEnlarged.
        assertTrue(p.setWorkspaceFullscreen(true));
        assertTrue(p.stageEnlarged());
        assertFalse(p.showsDock());
        assertTrue(p.setWorkspaceFullscreen(false));
        assertTrue(p.stageEnlarged());
        assertFalse(p.showsDock());

        // Exiting stageEnlarged restores Dock availability.
        assertTrue(p.setStageEnlarged(false));
        assertFalse(p.setStageEnlarged(false));
        assertFalse(p.stageEnlarged());
        assertTrue(p.showsDock());

        // Switching workspace mode clears stageEnlarged and ignores enlarge requests in non-STAGE modes.
        assertTrue(p.setStageEnlarged(true));
        assertTrue(p.setWorkspaceMode(WorkspaceMode.PARALLEL));
        assertFalse(p.stageEnlarged());
        assertFalse(p.setStageEnlarged(true));
        assertTrue(p.setWorkspaceMode(WorkspaceMode.STAGE));
        assertFalse(p.stageEnlarged());
        assertTrue(p.showsDock());

        // Fresh presentation never restores transient stageEnlarged.
        assertFalse(new StagePresentation().stageEnlarged());
    }

    @Test public void dockShortcutExitsStageEnlargeWithoutMutatingPersistedDockPreference() {
        WorkspaceOptions[] initialDockConfigs = new WorkspaceOptions[]{
                WorkspaceOptions.DEFAULT.visible(true).autoHide(false),
                WorkspaceOptions.DEFAULT.visible(true).autoHide(true),
                WorkspaceOptions.DEFAULT.visible(false).autoHide(false)
        };
        for (WorkspaceOptions options : initialDockConfigs) {
            WorkspaceDefinition def = new WorkspaceDefinition(
                    WorkspaceDefinition.CURRENT_ID, "当前",
                    java.util.Collections.singletonList(WorkspaceCard.single("c1", new AppTarget("a/.Main"))),
                    WorkspaceStyle.DEFAULT, options);
            WorkspaceDraft draft = new WorkspaceDraft(def);
            StagePresentation p = new StagePresentation();
            assertEquals(StagePresentation.DockShortcutOutcome.TOGGLE_PERSISTED_DOCK, p.dockShortcutOutcome());

            assertTrue(p.setStageEnlarged(true));
            assertEquals(StagePresentation.DockShortcutOutcome.EXIT_STAGE_ENLARGE, p.dockShortcutOutcome());
            assertFalse(p.showsDock());
            StageLayout enlargedLayout = new StageLayout(2400, 1600, 2f, false, 2, WorkspaceStyle.DEFAULT, true, true);
            assertFalse(enlargedLayout.reservesDockCanvas(options.dockVisible, options.dockAutoHide));

            // Exiting temporary enlarge via Ctrl+Alt+D never calls draft.options(...) and restores Dock availability.
            assertTrue(p.setStageEnlarged(false));
            assertEquals(StagePresentation.DockShortcutOutcome.TOGGLE_PERSISTED_DOCK, p.dockShortcutOutcome());
            assertTrue(p.showsDock());
            assertSame(options, draft.snapshot().options);
            StageLayout restoredLayout = new StageLayout(2400, 1600, 2f, false, 2, WorkspaceStyle.DEFAULT, true, false);
            assertEquals(options.dockDisplayMode() == WorkspaceOptions.DockDisplayMode.ALWAYS,
                    restoredLayout.reservesDockCanvas(options.dockVisible, options.dockAutoHide));
        }

        // Unified persistent Dock applies across Stage, Parallel, Ribbon, Open Canvas and Spatial modes,
        // and suspends cleanly in fullscreen while allowing floating Dock overlay without exiting fullscreen.
        for (WorkspaceMode mode : new WorkspaceMode[]{
                WorkspaceMode.STAGE, WorkspaceMode.PARALLEL, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.SPATIAL_CANVAS}) {
            StagePresentation unified = new StagePresentation();
            unified.setWorkspaceMode(mode);
            assertTrue(unified.usesUnifiedDock());
            assertTrue(unified.persistentDockActive(WorkspaceOptions.DockDisplayMode.ALWAYS));
            assertFalse(unified.persistentDockActive(WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE));
            assertFalse(unified.persistentDockActive(WorkspaceOptions.DockDisplayMode.OFF));
            assertTrue(unified.setWorkspaceFullscreen(true));
            assertFalse(unified.persistentDockActive(WorkspaceOptions.DockDisplayMode.ALWAYS));
            assertTrue(unified.setFloatingControlsVisible(true));
            assertTrue(unified.floatingControlsVisible());
            assertTrue(unified.workspaceFullscreen());
            assertTrue(unified.setWorkspaceFullscreen(false));
            assertFalse(unified.floatingControlsVisible());
        }

        // Even when workspaceFullscreen is also active, stageEnlarged still takes EXIT_STAGE_ENLARGE first.
        StagePresentation combined = new StagePresentation();
        combined.setWorkspaceFullscreen(true);
        combined.setStageEnlarged(true);
        assertEquals(StagePresentation.DockShortcutOutcome.EXIT_STAGE_ENLARGE, combined.dockShortcutOutcome());

        // Floating-controls modes continue toggling floating controls instead of persisted Dock.
        StagePresentation parallel = new StagePresentation();
        parallel.setWorkspaceMode(WorkspaceMode.PARALLEL);
        assertEquals(StagePresentation.DockShortcutOutcome.TOGGLE_FLOATING_CONTROLS, parallel.dockShortcutOutcome());
    }
}
