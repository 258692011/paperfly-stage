package cn.paperfly.workbench;
import cn.paperfly.workbench.model.WorkspaceMode;
import org.junit.Test;
import static org.junit.Assert.*;
public class WindowCanvasPolicyTest {
    @Test public void onlyExplicitlyLiveLocalSinglePreviewsFollowStageRotation(){
        for(WorkspaceMode mode:WorkspaceMode.values()){
            assertEquals(mode==WorkspaceMode.STAGE,WindowCanvasPolicy.fitRotatedRail(mode,false,false,1,true,false));
        }
        assertFalse(WindowCanvasPolicy.fitRotatedRail(WorkspaceMode.STAGE,true,false,1,true,false));
        assertFalse(WindowCanvasPolicy.fitRotatedRail(WorkspaceMode.STAGE,false,true,1,true,false));
        assertFalse(WindowCanvasPolicy.fitRotatedRail(WorkspaceMode.STAGE,false,false,2,true,false));
        assertFalse(WindowCanvasPolicy.fitRotatedRail(WorkspaceMode.STAGE,false,false,1,false,false));
        assertFalse(WindowCanvasPolicy.fitRotatedRail(WorkspaceMode.STAGE,false,false,1,true,true));
    }
    @Test public void deferredFullscreenFitProtectsOnlyTheChangedLocalStageAndOneStepPane(){
        assertTrue(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.STAGE,false,true,1));
        assertTrue(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.ONE_STEP,false,true,1));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.STAGE,false,false,1));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.STAGE,false,true,2));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.STAGE,true,true,1));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.ONE_STEP,true,true,1));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.ONE_STEP,false,false,1));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.ONE_STEP,false,true,2));
        assertFalse(WindowCanvasPolicy.holdDeferredStageFit(WorkspaceMode.PARALLEL,false,true,1));
    }
    @Test public void stageSplitTransitionAppliesOnlyToLocalTiledPrimaryCards(){
        for(WorkspaceMode mode:WorkspaceMode.values()){
            assertEquals(mode==WorkspaceMode.STAGE,
                    WindowCanvasPolicy.useStageSplitTransition(mode,false,true,false,true,false));
        }
        assertFalse(WindowCanvasPolicy.useStageSplitTransition(WorkspaceMode.STAGE,true,true,false,true,false));
        assertFalse(WindowCanvasPolicy.useStageSplitTransition(WorkspaceMode.STAGE,false,false,false,true,false));
        assertFalse(WindowCanvasPolicy.useStageSplitTransition(WorkspaceMode.STAGE,false,true,true,true,false));
        assertFalse(WindowCanvasPolicy.useStageSplitTransition(WorkspaceMode.STAGE,false,true,false,false,false));
        assertFalse(WindowCanvasPolicy.useStageSplitTransition(WorkspaceMode.STAGE,false,true,false,true,true));
        assertTrue(WindowCanvasPolicy.stageSplitCover(false));
        assertFalse(WindowCanvasPolicy.stageSplitCover(true));
    }
    @Test public void stageSplitPartialFailureDoesNotRollbackSucceedingSiblingCommit(){
        // Entering split sets stageSplit=true while fullscreenToggle, outer sceneResize and splitExit are false.
        boolean stageSplit=WindowCanvasPolicy.useStageSplitTransition(WorkspaceMode.STAGE,false,true,false,true,false);
        assertTrue(stageSplit);
        assertFalse(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(false,false,stageSplit));
        CanvasCommitQueue siblingQueue=new CanvasCommitQueue();
        CanvasSize splitSize=CanvasSize.nativeDisplay(952,3200,420);
        siblingQueue.add(splitSize,1_000L);
        assertNull(siblingQueue.ready(999L));
        assertSame(splitSize,siblingQueue.ready(1_200L));
    }
    @Test public void honorSplitChecksForEndOfCompositedFrameBurst(){
        assertTrue(WindowCanvasPolicy.needsSplitFrameCheck("Honor",37));
        assertFalse(WindowCanvasPolicy.needsSplitFrameCheck("Honor",36));
        assertFalse(WindowCanvasPolicy.needsSplitFrameCheck("other",37));
        assertTrue(WindowCanvasPolicy.alignSplitPreviewBottom(true,"com.hihonor.calculator"));
        assertFalse(WindowCanvasPolicy.alignSplitPreviewBottom(true,"com.android.settings"));
        assertFalse(WindowCanvasPolicy.alignSplitPreviewBottom(false,"com.hihonor.calculator"));
        WindowCanvasPolicy.SplitFrames burst=new WindowCanvasPolicy.SplitFrames();
        for(int i=0;i<3;i++)assertFalse(burst.settled(0));
        assertTrue(burst.settled(0));
        for(int frame:new int[]{8,9,10,10,10,11,11,11})assertFalse(burst.settled(frame));
        assertTrue(burst.settled(11));
    }
    @Test public void stageSplitSettleSeparatesNoFrameTimeoutFromLateFirstFrameAndStaticApp(){
        // Late first frame right before the 640ms no-frame timeout gets full 180ms settle + bounded fallback.
        WindowCanvasPolicy.SplitSettle late=new WindowCanvasPolicy.SplitSettle();
        late.start(640_000_000L);
        assertTrue(late.waitingForFrame());
        long lateReveal=late.onFirstFrame(280_000_000L,600_000_000L,25L);
        assertEquals(780_000_000L,lateReveal);
        assertFalse(late.waitingForFrame());
        assertEquals(205L,late.fallbackDelayMs(600_000_000L));

        // Early first frame (e.g. static app or slow relayout) keeps full original 640ms bounded fallback.
        WindowCanvasPolicy.SplitSettle earlyStatic=new WindowCanvasPolicy.SplitSettle();
        earlyStatic.start(640_000_000L);
        long earlyReveal=earlyStatic.onFirstFrame(280_000_000L,70_000_000L,25L);
        assertEquals(280_000_000L,earlyReveal);
        assertFalse(earlyStatic.waitingForFrame());
        assertEquals(570L,earlyStatic.fallbackDelayMs(70_000_000L));

        // Stalled app with zero frames remains owned by the original no-frame timeout.
        WindowCanvasPolicy.SplitSettle stalled=new WindowCanvasPolicy.SplitSettle();
        stalled.start(640_000_000L);
        assertTrue(stalled.waitingForFrame());
    }
    @Test public void localOneStepRotationWaitsForMatchingPixelsEvenInImmersiveMode(){
        boolean flipped=WindowCanvasPolicy.axesFlipped(2340,1080,1080,2340);
        boolean hold=WindowCanvasPolicy.holdOneStepRotation(WorkspaceMode.ONE_STEP,false,flipped);
        assertTrue(WindowCanvasPolicy.awaitFrame(false,hold,true,true,true));
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize target=CanvasSize.nativeDisplay(806,2134,420);
        queue.add(target,500);
        assertNull(queue.ready(499));
        assertTrue(queue.deferInteraction());
        StageLayout.Bounds old=StageLayout.fitCanvas(new StageLayout.Bounds(0,0,806,2134),1756,970);
        assertEquals(1756f/970,old.width()/old.height(),.0001f);
        assertEquals(806,old.width(),.01f);
        assertSame(target,queue.ready(500));
    }
    @Test public void lateRotationFrameGetsItsOwnTransitionWithoutShorteningAnExistingHold(){
        SecureWindowPolicy.Tracker protection=new SecureWindowPolicy.Tracker();
        WindowCanvasPolicy.RotationPreview late=new WindowCanvasPolicy.RotationPreview(protection);
        WindowCanvasPolicy.RotationPreview noFrame=new WindowCanvasPolicy.RotationPreview(protection);
        long deadline=late.onFirstFrame(240_000_000L,500_000_000L,280);
        assertEquals(780_000_000L,deadline);
        // Both original timeouts run at 600 ms. Only the window without a frame can clear.
        assertTrue(deadline>600_000_000L);
        assertFalse(late.waitingForFrame());
        assertTrue(noFrame.waitingForFrame());
        WindowCanvasPolicy.RotationPreview reverse=new WindowCanvasPolicy.RotationPreview(protection);
        assertEquals(720_000_000L,reverse.onFirstFrame(720_000_000L,20_000_000L,280));
    }
    @Test public void pendingRotationCopyRejectsChangedPrimaryCancelledRequestAndProtectionChange(){
        SecureWindowPolicy.Tracker protection=new SecureWindowPolicy.Tracker();
        WindowCanvasPolicy.RotationPreview preview=new WindowCanvasPolicy.RotationPreview(protection);
        assertTrue(preview.acceptsCopy(true,true,protection));
        assertFalse(preview.acceptsCopy(false,true,protection));
        assertFalse(preview.acceptsCopy(true,false,protection));
        protection.observe(SecureWindowPolicy.KIND_APP_WINDOW,"app");
        assertFalse(preview.acceptsCopy(true,true,protection));
        protection.observe(SecureWindowPolicy.KIND_NONE,"app");
        assertFalse(preview.acceptsCopy(true,true,protection));
        assertTrue(new WindowCanvasPolicy.RotationPreview(protection).acceptsCopy(true,true,protection));
    }
    @Test public void onlyLocalOneStepWithStaleOrientationGatesTheFirstSwap(){
        for(WorkspaceMode mode:WorkspaceMode.values()){
            assertEquals(mode==WorkspaceMode.ONE_STEP,WindowCanvasPolicy.holdOneStepRotation(mode,false,true));
            assertFalse(WindowCanvasPolicy.holdOneStepRotation(mode,true,true));
            assertFalse(WindowCanvasPolicy.holdOneStepRotation(mode,false,false));
        }
    }
    @Test public void enteringLocalOneStepCanChangePaneOrientationWithoutRotatingTheDevice(){
        for(WorkspaceMode mode:WorkspaceMode.values()){
            assertEquals(mode==WorkspaceMode.ONE_STEP,WindowCanvasPolicy.holdOneStepLayout(mode,false,false,true,false));
            assertFalse(WindowCanvasPolicy.holdOneStepLayout(mode,true,false,true,false));
            assertFalse(WindowCanvasPolicy.holdOneStepLayout(mode,false,false,false,false));
            assertFalse(WindowCanvasPolicy.holdOneStepLayout(mode,false,false,true,true));
        }
        assertTrue(WindowCanvasPolicy.holdOneStepLayout(WorkspaceMode.ONE_STEP,false,true,false,true));
    }
    @Test public void sceneRotationRequiresTwoValidOppositeAxes(){
        assertTrue(WindowCanvasPolicy.axesFlipped(1800,2448,2560,1688));
        assertTrue(WindowCanvasPolicy.axesFlipped(2560,1800,1800,2560));
        assertFalse(WindowCanvasPolicy.axesFlipped(1800,2448,1800,2560));
        assertFalse(WindowCanvasPolicy.axesFlipped(2560,1800,2560,1688));
        assertFalse(WindowCanvasPolicy.axesFlipped(0,1200,2560,1800));
        assertFalse(WindowCanvasPolicy.axesFlipped(2560,1800,0,1200));
        assertFalse(WindowCanvasPolicy.axesFlipped(1200,1200,1800,1200));
    }
    @Test public void fullscreenOnlyPreparesNewRailDisplaysThatWillActuallyOpen(){
        assertTrue(WindowCanvasPolicy.useFullscreenCanvas(true,false,false,-1,false,true));
        assertFalse(WindowCanvasPolicy.useFullscreenCanvas(true,false,false,-1,false,false));
        assertFalse(WindowCanvasPolicy.useFullscreenCanvas(true,false,false,-1,true,true));
        assertFalse(WindowCanvasPolicy.useFullscreenCanvas(true,false,false,7,false,true));
        assertFalse(WindowCanvasPolicy.useFullscreenCanvas(true,false,true,-1,false,true));
        assertFalse(WindowCanvasPolicy.useFullscreenCanvas(false,false,false,-1,false,true));
        assertTrue(WindowCanvasPolicy.useFullscreenCanvas(true,true,false,7,true,true));
        assertFalse(WindowCanvasPolicy.useFullscreenCanvas(false,true,false,7,true,true));
    }
    @Test public void panelSwitchWaitsForDismissalAndResetsWhenReturningToTheOriginalPanel(){
        WindowCanvasPolicy.ImeResize pane=new WindowCanvasPolicy.ImeResize();
        pane.defer(1080,1080);
        pane.defer(0,2112);
        assertFalse(pane.panelChanged());
        pane.defer(1080,2112);
        pane.defer(1080,0);
        assertTrue(pane.panelChanged());
        assertFalse(pane.ready(true,true));
        assertTrue(pane.ready(true,false));
        pane.defer(1080,1080);
        assertFalse(pane.panelChanged());
        pane.defer(2112,1080);
        assertTrue(pane.panelChanged());
        pane.clear();
        assertFalse(pane.panelChanged());
    }

    @Test public void deferredResizeRequiresConfirmedDismissalAndIsPerWindow(){
        WindowCanvasPolicy.ImeResize first=new WindowCanvasPolicy.ImeResize();
        WindowCanvasPolicy.ImeResize second=new WindowCanvasPolicy.ImeResize();
        first.defer(0,0);
        first.defer(0,0);
        assertFalse(second.needsProbe());
        assertTrue(first.needsProbe());
        assertFalse(first.ready(false,false));
        assertFalse(first.ready(true,true));
        assertTrue(first.ready(true,false));
        first.clear();
        assertFalse(first.ready(true,false));
        assertFalse(first.needsProbe());
    }
    @Test public void normalSceneWaitsForNewFrameOnlyOnLiveAttachedResize(){
        assertTrue(WindowCanvasPolicy.awaitFrame(false,true,true,true,true));
        assertTrue(WindowCanvasPolicy.awaitFrame(true,false,true,true,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,false,true,true,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,true,false,true,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,true,true,false,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,true,true,true,false));
    }
    @Test public void interactiveSplitAndParallelResizeAwaitFrameWhenReadyAndAttached(){
        assertTrue(WindowCanvasPolicy.awaitFrame(false,false,true,true,true,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,false,false,true,true,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,false,true,false,true,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,false,true,true,false,true));
        assertFalse(WindowCanvasPolicy.awaitFrame(false,false,true,true,true,false));
    }
    @Test public void partialFailureRollbackSkipsInteractiveFullscreenAndSceneResizes(){
        assertTrue(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(false,false,false));
        assertFalse(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(true,false,false));
        assertFalse(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(false,true,false));
        assertFalse(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(false,false,true));
    }
    @Test public void staticCanvasFallbackRequiresPostResizeFrameForSceneResizeAndPreservesLateCommit(){
        // Zero new frames since resize dispatch: do not prematurely expose an unrendered buffer.
        assertFalse(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.STAGE,false,true,true,false));
        assertFalse(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.ONE_STEP,false,true,true,false));

        // At least one frame arrived after resize dispatch (even if earlier than timestamp fence): allow fit.
        assertTrue(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.STAGE,false,true,true,true));
        assertTrue(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.ONE_STEP,false,true,true,true));

        // Explicit stageAspectChange and tiled modes keep existing fallback rules; side cards are skipped.
        assertTrue(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.STAGE,true,false,true,false));
        assertTrue(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.ONE_STEP,true,false,true,false));
        assertFalse(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.STAGE,false,false,true,true));
        assertFalse(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.ONE_STEP,false,false,true,true));
        assertFalse(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.STAGE,false,true,false,true));
        assertFalse(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.ONE_STEP,false,true,false,true));
        assertTrue(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.PARALLEL,false,false,false,false));
        assertTrue(WindowCanvasPolicy.shouldFitStaticCanvas(WorkspaceMode.WORKBENCH_WINDOWS,false,false,false,false));

        // Back-to-back size + density changes clear superseded commits, and a late real frame still commits after timeout.
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize first=CanvasSize.nativeDisplay(1448,1856,420);
        CanvasSize second=CanvasSize.nativeDisplay(1448,1856,360);
        queue.add(first,1_000L);
        queue.clear();
        queue.add(second,2_000L);
        assertNull(queue.ready(1_500L));
        assertTrue(queue.deferInteraction());
        assertSame(second,queue.ready(2_500L));
    }
    private final CanvasSize pane=CanvasSize.pane(1766,1104,360);
    @Test public void honorWechatUsesNativeBoundsAndDensity(){CanvasSize s=WindowCanvasPolicy.resolve("HONOR","com.tencent.mm/.ui.LauncherUI",pane,2304,1440,360);assertEquals(2304,s.width);assertEquals(1440,s.height);assertEquals(360,s.density);}
    @Test public void portraitFollowsDeviceRatherThanCard(){CanvasSize s=WindowCanvasPolicy.resolve("honor","com.tencent.mm/.ui.LauncherUI",pane,1440,2304,360);assertEquals(1440,s.width);assertEquals(2304,s.height);}
    @Test public void honorWechatWorkspaceFullscreenKeepsNativeCanvasAndRequiresAspectFit(){CanvasSize s=WindowCanvasPolicy.resolve("HONOR","com.tencent.mm/.ui.LauncherUI",pane,2304,1440,360);assertEquals(2304,s.width);assertEquals(1440,s.height);assertTrue(WindowCanvasPolicy.requiresNativeCanvas("HONOR","com.tencent.mm/.ui.LauncherUI"));}
    @Test public void unrelatedAppsDoNotRequireNativeAspectFit(){assertFalse(WindowCanvasPolicy.requiresNativeCanvas("HONOR","tv.danmaku.bili/.MainActivityV2"));assertFalse(WindowCanvasPolicy.requiresNativeCanvas("vivo","com.tencent.mm/.ui.LauncherUI"));}
    @Test public void stageFullCoverSideAppliesOnlyToNormalSingleStageAndOneStepCards(){
        assertTrue(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.STAGE,false,false,1));
        assertTrue(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.ONE_STEP,false,false,1));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.PARALLEL,false,false,1));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.STAGE,true,false,1));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.ONE_STEP,true,false,1));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.STAGE,false,true,1));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.ONE_STEP,false,true,1));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.STAGE,false,false,2));
        assertFalse(WindowCanvasPolicy.useStageFullCoverSide(WorkspaceMode.ONE_STEP,false,false,2));
    }
    @Test public void oneStepPrimaryFillsOnlyWhenCanvasAspectMatchesAndNotImeClamped(){
        // Matching One Step portrait pane (e.g. 808x2040 canvas in 808x2040 pane): fills edge-to-edge.
        assertTrue(WindowCanvasPolicy.fillOneStepPrimary(false,false,false,false,808f,2040f,808,2040));
        // 1px rounding difference still fills seamlessly.
        assertTrue(WindowCanvasPolicy.fillOneStepPrimary(false,false,false,false,809f,2040f,808,2040));
        // Mismatched wider canvas (e.g. stale Stage portrait 1064x1680 or IME-clamped canvas) must fit proportionally.
        assertFalse(WindowCanvasPolicy.fillOneStepPrimary(false,false,false,false,808f,2040f,1064,1680));
        assertFalse(WindowCanvasPolicy.fillOneStepPrimary(false,false,false,true,808f,2040f,808,2040));
        assertFalse(WindowCanvasPolicy.fillOneStepPrimary(true,false,false,false,808f,2040f,808,2040));
        assertFalse(WindowCanvasPolicy.fillOneStepPrimary(false,true,false,false,808f,2040f,808,2040));
        assertFalse(WindowCanvasPolicy.fillOneStepPrimary(false,false,true,false,808f,2040f,808,2040));
    }
    @Test public void directRotationTransitionAppliesOnlyToLocalStageAndOneStepAxisFlip(){
        for(WorkspaceMode mode:WorkspaceMode.values()){
            boolean expected=mode==WorkspaceMode.STAGE||mode==WorkspaceMode.ONE_STEP;
            assertEquals(expected,WindowCanvasPolicy.useDirectRotationTransition(
                    mode,false,true,false,true,false,1080,2340,2340,1080));
        }
        assertFalse(WindowCanvasPolicy.useDirectRotationTransition(
                WorkspaceMode.STAGE,true,true,false,true,false,1080,2340,2340,1080));
        assertFalse(WindowCanvasPolicy.useDirectRotationTransition(
                WorkspaceMode.STAGE,false,false,false,true,false,1080,2340,2340,1080));
        assertFalse(WindowCanvasPolicy.useDirectRotationTransition(
                WorkspaceMode.STAGE,false,true,true,true,false,1080,2340,2340,1080));
        assertFalse(WindowCanvasPolicy.useDirectRotationTransition(
                WorkspaceMode.STAGE,false,true,false,false,false,1080,2340,2340,1080));
        // Paused side-card rotationWake stays mutually exclusive with DirectRotation.
        assertFalse(WindowCanvasPolicy.useDirectRotationTransition(
                WorkspaceMode.STAGE,false,true,false,true,true,1080,2340,2340,1080));
        assertFalse(WindowCanvasPolicy.useDirectRotationTransition(
                WorkspaceMode.ONE_STEP,false,true,false,true,false,1080,2340,1080,2200));
    }
    @Test public void primaryCoverCropProtectsFullscreenAndCollapsedOneStepDuringRotationSpring(){
        // Normal uncollapsed layout preserves existing single/cropped/stale behavior.
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,false,false,false,true,false,false));
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,false,false,false,false,false,false));
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(false,false,false,false,false,true,false,false,false));

        // Fullscreen and collapsed One Step stay uncropped at rest (and during non-rotation animations),
        // but cover-crop while waiting for or springing out of a direct rotation.
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,true,false,false,true,false,false));
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,false,true,false,true,false,false));
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,true,false,false,true,true,false));
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,true,false,false,true,false,true));
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,false,false,true,false,true,true,false));

        // Fullscreen toggle content hold and Honor WeChat native canvas stay excluded.
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(true,false,true,true,false,false,true,true,false));
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(true,true,false,true,false,false,true,true,false));
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(false,false,false,true,false,true,true,true,true));
    }
    @Test public void directRotationStateSurvivesTouchTimeoutTracksSpringAndHandlesReverseRotation(){
        WindowCanvasPolicy.DirectRotation rotation=new WindowCanvasPolicy.DirectRotation();
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize landscape=CanvasSize.nativeDisplay(2340,1080,420);
        rotation.begin(landscape,true);
        queue.add(landscape,1_000L);
        assertTrue(rotation.awaiting(landscape,queue.fitted(landscape)));
        assertTrue(rotation.blocksSideRailFit(landscape,queue.fitted(landscape),queue.interactionDeferred(),true));
        assertFalse(rotation.blocksSideRailFit(landscape,queue.fitted(landscape),queue.interactionDeferred(),false));

        // Exceeding 1200ms defers interaction without clearing requestedCanvas or pending rotation wait,
        // and immediately unblocks active side cards from refitting in fitResumedRail().
        assertTrue(queue.deferInteraction());
        assertTrue(rotation.awaiting(landscape,queue.fitted(landscape)));
        assertFalse(rotation.blocksSideRailFit(landscape,queue.fitted(landscape),queue.interactionDeferred(),true));
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(
                true,false,false,false,true,false,true,rotation.springing(),
                rotation.awaiting(landscape,queue.fitted(landscape))));

        // Late real frame commits, exits waiting state, and enters rotation spring (active while bounds move).
        assertSame(landscape,queue.ready(1_200L));
        assertTrue(rotation.complete(landscape,true));
        assertFalse(rotation.awaiting(null,false));
        assertFalse(rotation.blocksSideRailFit(null,false,false,true));
        assertTrue(rotation.springing());
        assertTrue(WindowCanvasPolicy.allowPrimaryCoverCrop(
                true,false,false,false,true,false,true,rotation.springing(),false));

        // While animateFrame steps bounds (animating=false, frameMoving=true), spring stays active;
        // once bounds settle, cover-crop turns off to restore collapsed One Step bottom protection.
        rotation.updateSpring(true);
        assertTrue(rotation.springing());
        rotation.updateSpring(false);
        assertFalse(rotation.springing());
        assertFalse(WindowCanvasPolicy.allowPrimaryCoverCrop(
                true,false,false,false,true,false,true,rotation.springing(),false));

        // Reverse rotation replaces previous pending target cleanly; stale completion is ignored.
        CanvasSize portrait=CanvasSize.nativeDisplay(1080,2340,420);
        rotation.begin(landscape,true);
        rotation.begin(portrait,true);
        assertFalse(rotation.matches(landscape));
        assertFalse(rotation.complete(landscape,true));
        assertTrue(rotation.matches(portrait));
        assertTrue(rotation.awaiting(portrait,false));

        // Static fitNative clears waiting state immediately without waiting for late frameAfter.
        queue.clear();
        queue.add(portrait,5_000L);
        assertTrue(queue.fitNative(portrait,0,4_000L,4_200L));
        assertFalse(rotation.awaiting(portrait,queue.fitted(portrait)));
        assertTrue(rotation.complete(portrait,true));
        assertTrue(rotation.springing());
        rotation.clear();
        assertFalse(rotation.springing());
        assertFalse(rotation.awaiting(portrait,false));
    }
    @Test public void unrelatedAppsAndManufacturersKeepPaneSize(){assertSame(pane,WindowCanvasPolicy.resolve("HONOR","com.tencent.mm.fake/.Main",pane,2304,1440,360));assertSame(pane,WindowCanvasPolicy.resolve("vivo","com.tencent.mm/.Main",pane,2304,1440,360));}
    @Test public void unsupportedNativeDimensionsKeepValidPane(){assertSame(pane,WindowCanvasPolicy.resolve("HONOR","com.tencent.mm/.Main",pane,4096,2560,360));}

    @Test public void pendingOrdinaryOutputIsSizedBeforeHyperOsReattach() {
        assertTrue(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"Xiaomi",37));
        assertTrue(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"Redmi",36));
        assertTrue(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"OnePlus",30));
        assertTrue(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"Other",29));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(false,false,false,0,"Xiaomi",37));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(false,false,false,0,"OnePlus",30));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"Xiaomi",35));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"Other",31));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(false,false,true,0,"Other",37));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(true,true,true,3200,"Xiaomi",37));
        assertFalse(WindowCanvasPolicy.prepareOutputSize(true,true,true,3200,"OnePlus",30));
        assertTrue(WindowCanvasPolicy.prepareOutputSize(true,false,true,0,"Other",36));
        assertTrue(WindowCanvasPolicy.prepareOutputSize(false,true,true,0,"Other",36));
    }
}
