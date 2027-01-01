package cn.paperfly.workbench;

import org.junit.Test;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class RailActivityPolicyTest {
    @Test public void rotationWakeHoldsOutgoingDisplayOnlyUntilReadyOrBoundedExpiry(){
        var gate=new RailActivityPolicy.PreviewGate();
        int ordinary=gate.await(1L);
        assertFalse(gate.deferSidePause());
        int turn=gate.await(300L,true);
        assertFalse(gate.expire(ordinary));
        assertTrue(gate.deferSidePause());
        assertFalse(gate.canReveal(turn,299L,true));
        assertTrue(gate.canReveal(turn,301L,true));
        gate.reset();
        assertFalse(gate.deferSidePause());
        int next=gate.await(600L,true);
        assertFalse(gate.expire(turn));
        assertTrue(gate.deferSidePause());
        assertTrue(gate.expire(next));
        assertFalse(gate.deferSidePause());
        assertTrue(gate.canReveal(next,0L,true));
        gate.await(700L,true);
        gate.await(800L);
        assertFalse(gate.deferSidePause());
    }

    @Test public void failedPreviewCopiesWaitForWholeCardAndDispatchOnce(){
        var gate=new RailActivityPolicy.CopyGate();
        gate.add();
        gate.add();
        assertFalse(gate.received());
        assertFalse(gate.finished());
        assertTrue(gate.received());
        assertTrue(gate.finish());
        assertFalse(gate.finish());
    }

    @Test public void previewTimeoutIgnoresLateImageAndCannotPauseNewSelection(){
        var policy=new RailActivityPolicy();
        var side=card("side",false,true,11);
        var pause=policy.sync(cards(side),true);
        var gate=new RailActivityPolicy.CopyGate();
        gate.add();
        assertTrue(policy.pendingPause(pause,11));
        var wake=policy.resume(side);
        assertTrue(gate.finish());
        assertFalse(policy.pendingPause(pause,11));
        policy.cancelUndispatchedPause(pause);
        complete(policy,wake);
        assertTrue(gate.finished());
        assertFalse(gate.received());
        assertFalse(gate.finish());
        assertFalse(policy.inactive(11));
    }


    @Test public void desktopResumesMinimizedWindowsAndPreservesStagePreferences(){
        RailActivityPolicy p=new RailActivityPolicy();
        p.setKeepActive(true);
        p.setCardOverride("a",RailActivityPolicy.CardOverride.PAUSE);
        var windows=cards(card("a",false,true,10),card("b",false,true,20));
        var pause=p.sync(windows,true);
        assertArrayEquals(new int[]{10},pause.displays());
        p.setWorkspaceMode(WorkspaceMode.PC_DESKTOP);
        assertFalse(p.finish(pause,true).current());
        var wake=p.sync(windows,false);
        assertTrue(wake.active());
        complete(p,wake);
        p.setKeepActive(false);
        assertNull(p.sync(windows,true));
        p.setWorkspaceMode(WorkspaceMode.STAGE);
        p.finishDefinitionSwitch(false);
        assertEquals(RailActivityPolicy.CardOverride.PAUSE,p.cardOverride("a"));
        assertFalse(p.sync(windows,true).active());
        p.finishDefinitionSwitch(true);
        assertEquals(RailActivityPolicy.CardOverride.DEFAULT,p.cardOverride("a"));
    }

    @Test public void rolledBackPauseMustSleepButAlreadyPausedOrFailedWakeMustNot(){
        RailActivityPolicy policy=new RailActivityPolicy();
        RailActivityPolicy.Card side=card("side",false,true,20);
        RailActivityPolicy.Request pause=policy.sync(cards(side),true);
        assertFalse(policy.needsScreenOffPause(20));
        policy.finish(pause,false);
        assertTrue(policy.inactive(20));
        assertTrue(policy.needsScreenOffPause(20));
        complete(policy,policy.resume(side));
        complete(policy,policy.sync(cards(side),true));
        assertFalse(policy.needsScreenOffPause(20));
        policy.finish(policy.resume(side),false);
        assertFalse(policy.needsScreenOffPause(20));
    }

    @Test public void screenOffWakeFailureMarksPrimaryForAutomaticAndTapResume(){
        RailActivityPolicy policy=new RailActivityPolicy();
        RailActivityPolicy.Card main=card("main",true,true,10);
        assertFalse(policy.needsResume(main));
        policy.markResumeRequired(10);
        assertTrue(policy.needsResume(main));
        assertTrue(policy.inactive(10));
        assertFalse(policy.isPaused(10));
        assertTrue("失败唤醒的主卡再次息屏时仍需纳入息屏周期",policy.needsScreenOffPause(10));
        RailActivityPolicy.Request recovery=policy.sync(cards(main),false);
        assertNotNull("主卡需要立即自动恢复，不等待动画静止",recovery);
        assertTrue(recovery.active());
        assertArrayEquals(new int[]{10},recovery.displays());
        assertTrue(policy.finish(recovery,true).current());
        assertFalse(policy.needsResume(main));
        policy.markResumeRequired(10);
        policy.resumed(10);
        assertFalse(policy.needsResume(main));
    }

    @Test public void splitCardWithFailedSiblingStillResumesSurvivingReadyMemberWithoutAutoPausing(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("split",false,true,20,21);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        // Resume fails because sibling 21 is empty; 21 is forgotten and marked unready while 20 stays ready.
        RailActivityPolicy.Request failed=policy.resume(side);
        assertTrue(policy.finish(failed,false).current());
        policy.forget(21);

        RailActivityPolicy.Card partialPrimary=new RailActivityPolicy.Card(
                "split",true,false,false,new int[]{20,21},new int[]{20});
        assertTrue(policy.needsResume(partialPrimary));
        RailActivityPolicy.Request syncResume=policy.sync(cards(partialPrimary),false);
        assertNotNull("存活且就绪的成员必须能独立恢复，不能被失败的同卡成员永久锁死",syncResume);
        assertTrue(syncResume.active());
        assertArrayEquals(new int[]{20},syncResume.displays());
        assertTrue(policy.finish(syncResume,true).current());
        assertFalse(policy.needsResume(partialPrimary));

        // Half-ready side card must never be auto-paused, yet explicit resume targets only ready sibling.
        policy.markResumeRequired(20);
        RailActivityPolicy.Card partialSide=new RailActivityPolicy.Card(
                "split",false,false,false,new int[]{20,21},new int[]{20});
        RailActivityPolicy.Request tapResume=policy.resume(partialSide);
        assertNotNull(tapResume);
        assertTrue(tapResume.active());
        assertArrayEquals(new int[]{20},tapResume.displays());
        assertTrue(policy.finish(tapResume,true).current());
        assertNull("半就绪侧卡不能触发自动暂停",policy.sync(cards(card("main",true,true,10),partialSide),true));
    }

    private static RailActivityPolicy.Card card(String id,boolean primary,boolean ready,int... displays){
        return card(id,primary,ready,ready,displays);
    }
    private static RailActivityPolicy.Card card(String id,boolean primary,boolean ready,boolean pauseReady,int... displays){
        return new RailActivityPolicy.Card(id,primary,ready,pauseReady,displays);
    }
    private static List<RailActivityPolicy.Card> cards(RailActivityPolicy.Card... cards){
        return Arrays.asList(cards);
    }
    private static void complete(RailActivityPolicy policy,RailActivityPolicy.Request request){
        assertNotNull(request);
        assertTrue(policy.complete(request,true));
    }

    @Test public void previewRevealsMatchingFrameWithoutTimeout(){
        var gate=new RailActivityPolicy.PreviewGate();
        int wake=gate.await(200L);
        assertFalse(gate.canReveal(wake,199L,true));
        assertTrue(gate.canReveal(wake,200L,true));
        assertFalse(gate.canReveal(wake,201L,false));
    }

    @Test public void splitResizeRejectsWakeFramesAndStaleTimeoutUntilItsOwnFrameOrTimeout(){
        var gate=new RailActivityPolicy.PreviewGate();
        int wake=gate.await(100L);
        assertTrue(gate.canReveal(wake,110L,true));
        int resize=gate.await(300L);
        assertFalse(gate.expire(wake));
        assertFalse(gate.expired());
        assertFalse(gate.canReveal(wake,310L,true));
        assertFalse(gate.canReveal(resize,299L,true));
        assertTrue(gate.canReveal(resize,300L,true));
        assertTrue(gate.expire(resize));
        assertTrue(gate.expired());
        assertTrue(gate.canReveal(resize,110L,true));
        assertFalse(gate.canReveal(resize,300L,false));
        gate.reset();
        assertFalse(gate.expired());
    }

    @Test public void previewTimeoutHandlesZeroDifferentClocksAndStaticFrames(){
        for(long timestamp:new long[]{0L,99L,100L+StageReenterPolicy.MAX_CLOCK_DRIFT_NANOS}){
            var gate=new RailActivityPolicy.PreviewGate();
            int wake=gate.await(100L);
            assertFalse(gate.canReveal(wake,timestamp,true));
            assertTrue(gate.expire(wake));
            assertFalse(gate.canReveal(wake,timestamp,false));
            assertTrue(gate.canReveal(wake,timestamp,true));
        }
    }

    @Test public void repeatedWakeWithoutHelperThresholdOnlyHonorsLatestTimeout(){
        var gate=new RailActivityPolicy.PreviewGate();
        int first=gate.await(100L);
        int latest=gate.await(0L);
        assertFalse(gate.expire(first));
        assertFalse(gate.canReveal(first,200L,true));
        assertFalse(gate.canReveal(latest,200L,true));
        assertTrue(gate.expire(latest));
        assertTrue(gate.canReveal(latest,200L,true));
    }

    @Test public void oldTimeoutAndPostedClearCannotRemoveRepausedOrReplacementPreview(){
        var gate=new RailActivityPolicy.PreviewGate();
        int old=gate.await(100L);
        gate.reset();
        assertFalse(gate.expire(old));
        assertFalse(gate.canReveal(old,200L,true));
        int current=gate.await(100L);
        assertFalse(gate.expire(old));
        assertFalse(gate.canReveal(old,200L,true));
        assertFalse(gate.canReveal(current,0L,true));
    }

    @Test public void temporaryResizeWakeKeepsPreviewUntilPromoted(){
        var gate=new RailActivityPolicy.PreviewGate();
        int wake=gate.await(100L);
        gate.holdForResize(300L);
        assertFalse(gate.expire(wake));
        assertTrue(gate.held());
        assertFalse(gate.canReveal(gate.generation(),400L,true));
        int promoted=gate.await(gate.threshold());
        assertFalse(gate.held());
        assertFalse(gate.canReveal(promoted,299L,true));
        assertTrue(gate.canReveal(promoted,300L,true));
    }

    @Test public void sideWithoutFirstFrameStaysLive(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        RailActivityPolicy.Card side=card("side",false,true,gate.pauseReady(0),20);
        assertNull(policy.sync(cards(card("main",true,true,10),side),true));
        assertFalse(policy.isPaused(20));
    }

    @Test public void skippedPauseKeepsTheWholeCardLiveWhenItsPreviewCannotBeRead(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card side=card("side",false,true,20,21);
        RailActivityPolicy.Request pending=policy.sync(cards(main,side),true);
        assertTrue(policy.inactive(20));
        assertTrue(policy.inactive(21));

        policy.cancelUndispatchedPause(pending);

        assertFalse(policy.inactive(20));
        assertFalse(policy.inactive(21));
        assertNull(policy.sync(cards(main,card("side",false,true,false,20,21)),true));
        assertNotNull(policy.sync(cards(main,side),true));
    }

    @Test public void pausedSurfaceWithZeroFramesCanResume(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        RailActivityPolicy.Card main=card("main",true,true,10);
        complete(policy,policy.sync(cards(main,card("side",false,true,gate.pauseReady(1),20)),true));
        RailActivityPolicy.Card rebuilt=card("side",false,true,gate.pauseReady(0),20);
        RailActivityPolicy.Request resume=policy.resume(rebuilt);
        assertNotNull("pauseReady 只限制自动暂停，不能阻断 Surface 重建后的主动恢复",resume);
        assertTrue(resume.active());assertArrayEquals(new int[]{20},resume.displays());
        assertTrue(policy.complete(resume,true));assertFalse(policy.isPaused(20));
    }

    @Test public void detachedSnapshotWaitsForCurrentTransitionAndDoesNotReplaceTheFrameFence(){
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        int stale=gate.holdSnapshot(100);
        int current=gate.holdSnapshot(100);
        assertFalse(gate.releaseSnapshot(stale));
        assertFalse(gate.pauseReady(8));
        gate.resizeResumed(8,8);
        assertTrue(gate.releaseSnapshot(current));
        assertFalse(gate.pauseReady(8));
        assertTrue(gate.onFrame(9));
        assertTrue(gate.pauseReady(9));
        int moving=gate.holdSnapshot(100);
        assertFalse(gate.onFrame(10,99));
        assertFalse(gate.pauseReady(10));
        assertTrue(gate.onFrame(11,100));
        assertTrue(gate.pauseReady(11));
        assertFalse(gate.releaseSnapshot(moving));
        int beforeRebind=gate.holdSnapshot(100);
        gate.reset();
        assertFalse(gate.releaseSnapshot(beforeRebind));
        assertTrue(gate.pauseReady(1));
    }

    @Test public void frameGateResetAllowsAutomaticPauseAfterSurfaceRebind(){
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        gate.resizeResumed(12,12);
        assertFalse(gate.pauseReady(1));
        gate.reset();
        assertFalse(gate.pauseReady(0));
        assertTrue(gate.pauseReady(1));
    }

    @Test public void resizeFrameArrivalAllowsOneAutomaticPauseSync(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        RailActivityPolicy.Card main=card("main",true,true,10);
        gate.resizeResumed(12,12);
        RailActivityPolicy.Card waiting=card("side",false,true,gate.pauseReady(12),20);
        assertNull("本次 resize 后没有新帧时保持实时",policy.sync(cards(main,waiting),true));
        assertTrue("首个有效新帧只请求一次策略同步",gate.onFrame(13));
        RailActivityPolicy.Card arrived=card("side",false,true,gate.pauseReady(13),20);
        RailActivityPolicy.Request pause=policy.sync(cards(main,arrived),true);
        assertNotNull(pause);assertFalse(pause.active());
        assertFalse("后续普通帧不能重复触发暂停 Binder",gate.onFrame(14));
    }

    @Test public void frameBeforeResizeCallbackAllowsPauseWithoutAnotherFrame(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        gate.resizeResumed(12,13);
        assertTrue("回调前已经到达的新帧必须满足本次门槛",gate.pauseReady(13));
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),card("side",false,true,gate.pauseReady(13),20)),true);
        assertNotNull("不能重复等待下一帧",pause);assertFalse(pause.active());
        assertFalse("没有待帧门槛时不产生额外同步",gate.onFrame(14));
    }

    @Test public void staticWindowAfterResizeRemainsLive(){
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        gate.resizeResumed(8,8);
        assertFalse(gate.pauseReady(8));
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        assertNull(policy.sync(cards(card("main",true,true,10),card("side",false,true,gate.pauseReady(8),20)),true));
    }

    @Test public void defaultPausesSettledSideCardsAndKeepActiveRestoresLive(){
        RailActivityPolicy policy=new RailActivityPolicy();
        assertFalse(policy.keepActive());
        List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),card("side",false,true,20));
        RailActivityPolicy.Request pause=policy.sync(state,true);
        assertNotNull(pause);assertFalse(pause.active());
        policy.setKeepActive(true);
        assertTrue(policy.keepActive());
        RailActivityPolicy.Request resume=policy.sync(state,true);
        assertNotNull(resume);assertTrue(resume.active());
        complete(policy,resume);
        assertNull(policy.sync(state,true));
    }

    @Test public void settledSideCardPausesAsOneWholeCardDisplayArray(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        assertNull(policy.sync(cards(card("main",true,true,10,11),card("side",false,true,20,21)),false));
        RailActivityPolicy.Request request=policy.sync(cards(card("main",true,true,10,11),card("side",false,true,20,21)),true);
        assertNotNull(request);assertFalse(request.active());assertArrayEquals(new int[]{20,21},request.displays());
        complete(policy,request);
        assertTrue(policy.isPaused(20));assertTrue(policy.isPaused(21));
        assertFalse(policy.isPaused(10));assertFalse(policy.isPaused(11));
        assertNull(policy.sync(cards(card("main",true,true,10,11),card("side",false,true,20,21)),true));
    }

    @Test public void pausedCardThatBecomesPrimaryResumesBeforeOldPrimaryPauses(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card oldMain=card("old",true,true,10,11),newMain=card("new",false,true,20,21);
        complete(policy,policy.sync(cards(oldMain,newMain),true));
        RailActivityPolicy.Request resume=policy.sync(cards(card("new",true,true,20,21),card("old",false,true,10,11)),true);
        assertNotNull(resume);assertTrue(resume.active());assertArrayEquals(new int[]{20,21},resume.displays());
        complete(policy,resume);
        RailActivityPolicy.Request pause=policy.sync(cards(card("new",true,true,20,21),card("old",false,true,10,11)),true);
        assertNotNull(pause);assertFalse(pause.active());assertArrayEquals(new int[]{10,11},pause.displays());
        complete(policy,pause);
        assertFalse(policy.isPaused(20));assertFalse(policy.isPaused(21));
    }

    @Test public void selectionResumesWholeCardBeforeOriginalSelectCanRun(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20,21);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Request resume=policy.resume(side);
        assertNotNull(resume);assertTrue(resume.active());assertArrayEquals(new int[]{20,21},resume.displays());
        assertTrue(policy.complete(resume,true));
        assertFalse(policy.isPaused(20));assertFalse(policy.isPaused(21));
    }

    @Test public void selectingSideDuringInflightPauseStillQueuesResume(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),side),true);
        RailActivityPolicy.Request resume=policy.resume(side);
        assertNotNull(resume);assertTrue(resume.active());
        assertFalse(policy.complete(pause,true));
        assertTrue(policy.complete(resume,true));assertFalse(policy.isPaused(20));
    }

    @Test public void rapidSelectionAndImmediateNewerActionRejectLateContinuation(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card first=card("first",false,true,20),second=card("second",false,true,30),main=card("main",true,true,10);
        complete(policy,policy.sync(cards(main,first,second),true));
        RailActivityPolicy.Request old=policy.resume(first);
        assertNull(policy.resume(main));
        assertFalse(policy.complete(old,true));
        RailActivityPolicy.Request newer=policy.resume(second);
        RailActivityPolicy.Request latest=policy.resume(first);
        assertFalse(policy.complete(newer,true));
        assertTrue(policy.complete(latest,true));
    }

    @Test public void structuralChangeInvalidatesLateSelectionOrMerge(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Request pending=policy.resume(side);
        policy.invalidate();
        assertFalse(policy.complete(pending,true));
    }

    @Test public void failedResumeKeepsPausedStateSoExistingPrimaryStaysUsable(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Request resume=policy.resume(side);
        assertTrue(policy.complete(resume,false));assertTrue(policy.isPaused(20));
    }

    @Test public void rejectedPauseDoesNotStarveOtherCardsOrFloodNotices(){
        RailActivityPolicy policy=new RailActivityPolicy();
        RailActivityPolicy.Card first=card("video",false,true,20);
        RailActivityPolicy.Card second=card("browser",false,true,30);
        var state=cards(card("main",true,true,10),first,second);
        var failed=policy.sync(state,true);
        assertTrue(policy.finish(failed,false).current());
        assertTrue(policy.reportFailure(failed));
        // A newly ready sibling must not cause another pause of the uncertain display.
        var joined=cards(card("main",true,true,10),card("video",false,true,20,21),second);
        var next=policy.sync(joined,true);
        assertArrayEquals(new int[]{30},next.displays());
        complete(policy,next);
        assertNull(policy.sync(joined,true));
        assertTrue(policy.inactive(20));
        complete(policy,policy.resume(first));
        var again=policy.sync(state,true);
        assertTrue(policy.finish(again,false).current());
        assertFalse(policy.reportFailure(again));
        var wake=policy.resume(first);
        assertTrue(policy.reportFailure(wake));
        complete(policy,wake);
        complete(policy,policy.sync(state,true));
        complete(policy,policy.resume(first));
        var newFailure=policy.sync(state,true);
        policy.finish(newFailure,false);
        assertTrue(policy.reportFailure(newFailure));
        policy.forgetCard("video");
        assertTrue(policy.reportFailure(newFailure));
    }

    @Test public void failedPauseDoesNotHideCardOrClaimPaused(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),card("side",false,true,20)),true);
        assertTrue(policy.complete(pause,false));assertFalse(policy.isPaused(20));
    }

    @Test public void dragIntoPrimaryUsesSameWholeCardResumeBarrier(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card dragged=card("dragged",false,true,20,21);
        complete(policy,policy.sync(cards(card("main",true,true,10),dragged),true));
        RailActivityPolicy.Request beforeMerge=policy.resume(dragged);
        assertNotNull(beforeMerge);assertTrue(beforeMerge.active());assertArrayEquals(new int[]{20,21},beforeMerge.displays());
        assertTrue(policy.complete(beforeMerge,true));
    }

    @Test public void unreadyCardWaitsForReadyBeforePauseDecision(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        assertNull(policy.sync(cards(card("main",true,true,10),card("side",false,false,20)),true));
        assertFalse(policy.isPaused(20));
        RailActivityPolicy.Request ready=policy.sync(cards(card("main",true,true,10),card("side",false,true,20)),true);
        assertNotNull(ready);assertFalse(ready.active());
    }

    @Test public void enablingKeepActiveResumesPreviouslyPausedCards(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),card("side",false,true,20));
        complete(policy,policy.sync(state,true));policy.setKeepActive(true);
        RailActivityPolicy.Request resume=policy.sync(state,true);
        assertNotNull(resume);assertTrue(resume.active());assertArrayEquals(new int[]{20},resume.displays());
        complete(policy,resume);assertNull(policy.sync(state,true));
    }

    @Test public void resizeResumeClearsOnlyThatDisplayAndRemovalForgetsState(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        complete(policy,policy.sync(cards(card("main",true,true,10),card("side",false,true,20,21)),true));
        policy.resumed(20);assertFalse(policy.isPaused(20));assertTrue(policy.isPaused(21));
        policy.forget(21);assertFalse(policy.isPaused(21));
    }

    @Test public void stalePauseSuccessRefreshesVisualsWithoutRunningContinuation(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10),side=card("side",false,true,20);
        List<RailActivityPolicy.Card> state=cards(main,side);
        RailActivityPolicy.Request pause=policy.sync(state,true);assertNotNull(pause);
        assertNull(policy.resume(main));
        RailActivityPolicy.Completion completion=policy.finish(pause,true);
        assertFalse(completion.current());
        assertTrue("过期暂停成功也必须按 policy 刷新假实时画面",completion.refreshVisuals());
        assertTrue(policy.isPaused(20));
        assertNull("后续 sync 不再产生请求，不能依赖它修复视觉",policy.sync(state,true));
    }

    @Test public void pausedPromotionResumesBeforeSettledAndBlocksInputUntilSuccess(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Card promoted=card("side",true,true,20);
        assertTrue(policy.inactive(20));assertTrue(policy.needsResume(promoted));
        RailActivityPolicy.Request resume=policy.sync(cards(promoted),false);
        assertNotNull("主卡提升不能等待动画 settled",resume);assertTrue(resume.active());
        assertTrue("恢复成功前继续阻断焦点和输入",policy.needsResume(promoted));
        assertTrue(policy.finish(resume,true).current());
        assertFalse(policy.needsResume(promoted));assertFalse(policy.inactive(20));
    }

    @Test public void pausingPromotionResumesImmediatelyAndTapCanRetryFailure(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),side),true);
        assertNotNull(pause);RailActivityPolicy.Card promoted=card("side",true,true,20);
        assertTrue("pausing 同样是不活动状态",policy.inactive(20));assertTrue(policy.needsResume(promoted));
        RailActivityPolicy.Request resume=policy.sync(cards(promoted),false);
        assertNotNull("暂停中的新主卡必须立即建立恢复屏障",resume);assertTrue(resume.active());
        assertFalse(policy.finish(pause,true).current());assertTrue(policy.needsResume(promoted));
        assertTrue(policy.finish(resume,false).current());
        assertTrue("失败保留新主卡现场且继续禁止输入",policy.needsResume(promoted));
        RailActivityPolicy.Request retry=policy.resume(promoted);
        assertNotNull("下一次点按显式重试",retry);assertTrue(retry.active());
        assertTrue(policy.finish(retry,true).current());assertFalse(policy.needsResume(promoted));
    }

    @Test public void pauseFailureRequiresRecoveryEvenWithKeepActiveAndFailureIsNotSuccess(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),side);
        RailActivityPolicy.Request pause=policy.sync(state,true);assertNotNull(pause);
        RailActivityPolicy.Completion failed=policy.finish(pause,false);
        assertTrue(failed.current());assertFalse(failed.refreshVisuals());
        policy.setKeepActive(true);
        RailActivityPolicy.Request recovery=policy.sync(state,true);
        assertNotNull("暂停结果未知时即使 keepActive=true 也必须主动恢复",recovery);assertTrue(recovery.active());
        assertTrue(policy.needsResume(side));assertTrue(policy.inactive(20));
        assertTrue("当前恢复失败由 UI 失败闩锁阻止自动重试",policy.finish(recovery,false).current());
        assertTrue("失败不能清除未知态",policy.needsResume(side));
        RailActivityPolicy.Request retry=policy.resume(side);assertNotNull(retry);assertTrue(retry.active());
        assertTrue(policy.finish(retry,true).current());
        assertFalse(policy.needsResume(side));assertFalse(policy.inactive(20));
        assertNull(policy.sync(state,true));
    }

    @Test public void escapeGuardIgnoresInFlightFramesAndCapsRepauseAttempts(){
        RailActivityPolicy.EscapeGuard guard=new RailActivityPolicy.EscapeGuard();
        assertFalse(guard.onFrame(5000L));
        guard.onPaused(1000L);
        assertFalse("暂停后刚到达的在途帧不能误判逃逸",guard.onFrame(1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS-1L));
        assertTrue("稳定期后仍有新帧必须触发重暂停",guard.onFrame(1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS));
        assertFalse("冷却期内不能连续触发",guard.onFrame(1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS+RailActivityPolicy.EscapeGuard.COOLDOWN_MS-1L));
        long second=1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS+RailActivityPolicy.EscapeGuard.COOLDOWN_MS;
        assertTrue(guard.onFrame(second));
        long third=second+RailActivityPolicy.EscapeGuard.COOLDOWN_MS;
        assertTrue(guard.onFrame(third));
        assertFalse("超过最大重暂停次数后必须停手，防止循环",guard.onFrame(third+RailActivityPolicy.EscapeGuard.COOLDOWN_MS*2));
        guard.onResumedOrReset();
        guard.onPaused(50000L);
        assertTrue("恢复后再次进入暂停必须重置预算",guard.onFrame(50000L+RailActivityPolicy.EscapeGuard.SETTLE_MS));
    }

    @Test public void unsupportedPlatformKeepsSideCardsLiveWithoutMutatingUserPreference(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        policy.setSupported(false);
        assertFalse("不能篡改用户持久化的 keepActive 偏好",policy.keepActive());
        assertTrue("不支持暂停事务的系统必须保持侧栏有效活跃",policy.effectiveKeepActive());
        List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),card("side",false,true,20));
        assertNull("不能对不支持暂停的系统发起暂停事务",policy.sync(state,true));
        assertNull(policy.resume(card("side",false,true,20)));
        assertFalse(policy.isPaused(20));
    }

    @Test public void singleSideCardPinnedActiveStaysLiveWhileSiblingCardPauses(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card pinned=card("pinned",false,true,20);
        RailActivityPolicy.Card sibling=card("sibling",false,true,30);
        List<RailActivityPolicy.Card> state=cards(main,pinned,sibling);

        assertTrue(policy.toggleCardActive("pinned"));
        assertTrue(policy.isCardKeptActive("pinned"));
        assertTrue(policy.hasCardPinnedActive("pinned"));
        assertFalse(policy.isCardKeptActive("sibling"));
        assertFalse(policy.hasCardPinnedActive("sibling"));

        RailActivityPolicy.Request pauseSibling=policy.sync(state,true);
        assertNotNull(pauseSibling);
        assertFalse(pauseSibling.active());
        assertArrayEquals(new int[]{30},pauseSibling.displays());
        complete(policy,pauseSibling);

        assertFalse("单独保活的卡片不得被暂停",policy.isPaused(20));
        assertTrue("未保活的其他侧卡继续正常暂停",policy.isPaused(30));
        assertNull("其余状态已收敛",policy.sync(state,true));

        assertFalse("再次切换恢复默认自动暂停",policy.toggleCardActive("pinned"));
        assertFalse(policy.hasCardPinnedActive("pinned"));
        RailActivityPolicy.Request pauseUnpinned=policy.sync(state,true);
        assertNotNull(pauseUnpinned);
        assertFalse(pauseUnpinned.active());
        assertArrayEquals(new int[]{20},pauseUnpinned.displays());
        complete(policy,pauseUnpinned);
        assertTrue(policy.isPaused(20));
    }

    @Test public void pinningPausedCardImmediatelyResumesOnlyThatCard(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card sideA=card("sideA",false,true,20,21);
        RailActivityPolicy.Card sideB=card("sideB",false,true,30);
        List<RailActivityPolicy.Card> state=cards(main,sideA,sideB);

        complete(policy,policy.sync(state,true));
        complete(policy,policy.sync(state,true));
        assertTrue(policy.isPaused(20));
        assertTrue(policy.isPaused(21));
        assertTrue(policy.isPaused(30));

        assertTrue(policy.toggleCardActive("sideA"));
        RailActivityPolicy.Request resumeA=policy.sync(state,true);
        assertNotNull(resumeA);
        assertTrue(resumeA.active());
        assertArrayEquals(new int[]{20,21},resumeA.displays());
        complete(policy,resumeA);

        assertFalse(policy.isPaused(20));
        assertFalse(policy.isPaused(21));
        assertTrue(policy.isPaused(30));
        assertNull("保活中的卡切主前无需额外恢复请求",policy.resume(sideA));
    }

    @Test public void globalKeepActiveStillAllowsSingleCardPauseAndHidesPinnedIndicator(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(true);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card side=card("side",false,true,20);
        List<RailActivityPolicy.Card> state=cards(main,side);

        assertFalse("全局开启时不显示单卡保活角标点",policy.hasCardPinnedActive("side"));
        assertFalse(policy.toggleCardActive("side"));
        assertEquals(RailActivityPolicy.CardOverride.PAUSE,policy.cardOverride("side"));
        assertFalse(policy.isCardKeptActive("side"));

        RailActivityPolicy.Request pause=policy.sync(state,true);
        assertNotNull(pause);
        assertFalse(pause.active());
        assertArrayEquals(new int[]{20},pause.displays());
        complete(policy,pause);
        assertTrue(policy.isPaused(20));

        assertTrue(policy.toggleCardActive("side"));
        assertEquals(RailActivityPolicy.CardOverride.DEFAULT,policy.cardOverride("side"));
        RailActivityPolicy.Request resume=policy.sync(state,true);
        assertNotNull(resume);
        assertTrue(resume.active());
        complete(policy,resume);
        assertFalse(policy.isPaused(20));
    }

    @Test public void forgetCardAndSuccessfulSwitchRemoveStaleCardPolicies(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        policy.toggleCardActive("c1");
        policy.toggleCardActive("c2");
        assertTrue(policy.hasCardPinnedActive("c1"));
        assertTrue(policy.hasCardPinnedActive("c2"));

        policy.forgetCard("c1");
        assertEquals(RailActivityPolicy.CardOverride.DEFAULT,policy.cardOverride("c1"));
        assertTrue(policy.hasCardPinnedActive("c2"));

        policy.finishDefinitionSwitch(true);
        assertEquals(RailActivityPolicy.CardOverride.DEFAULT,policy.cardOverride("c2"));
        assertFalse(policy.hasCardPinnedActive("c2"));
    }

    @Test public void ribbonPausesOffscreenAndResumesOnRevealOrModeSwitch(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setInteractive(WorkspaceModeSpec.of(WorkspaceMode.WORKBENCH_WINDOWS).requiresAllDisplaysActive());
        List<RailActivityPolicy.Card> off=cards(card("A",false,true,10),card("B",true,true,20));
        assertNull(policy.sync(off,false));
        RailActivityPolicy.Request pause=policy.sync(off,true);
        assertFalse(pause.active());
        assertArrayEquals(new int[]{10},pause.displays());
        complete(policy,pause);
        RailActivityPolicy.Request resume=policy.sync(cards(card("A",true,true,10),card("B",true,true,20)),true);
        assertTrue(resume.active());
        complete(policy,resume);
        complete(policy,policy.sync(off,true));
        policy.setWorkspaceMode(WorkspaceMode.OPEN_CANVAS);
        assertFalse(policy.effectiveKeepActive());
        assertNull(policy.sync(off,true));
        policy.setKeepActive(true);
        assertTrue(policy.sync(off,true).active());
        assertTrue(WorkspaceModeSpec.of(WorkspaceMode.PARALLEL).requiresAllDisplaysActive());
        assertFalse(WorkspaceModeSpec.of(WorkspaceMode.ONE_STEP).requiresAllDisplaysActive());
        assertFalse(WorkspaceModeSpec.of(WorkspaceMode.STAGE).requiresAllDisplaysActive());
    }

    @Test public void viewportSuspensionOverridesRailPreferencesOnlyWhileBoardIsOpen(){
        RailActivityPolicy p=new RailActivityPolicy();
        p.setKeepActive(true);
        p.setCardOverride("a",RailActivityPolicy.CardOverride.KEEP_ACTIVE);
        p.setViewportOnly(true);
        assertFalse(p.effectiveKeepActive());
        RailActivityPolicy.Request pause=p.sync(java.util.Collections.singletonList(
                new RailActivityPolicy.Card("a",false,true,10)),true);
        assertFalse(pause.active());
        p.complete(pause,true);
        RailActivityPolicy.Request wake=p.sync(java.util.Collections.singletonList(
                new RailActivityPolicy.Card("a",true,true,10)),false);
        assertTrue(wake.active());
        p.complete(wake,true);
        p.setSupported(false);
        assertTrue(p.isCardKeptActive("a"));
        p.setSupported(true);
        p.setViewportOnly(false);
        assertTrue(p.keepActive());
        assertTrue(p.isCardKeptActive("a"));
    }

    @Test public void offscreenCopyCannotPauseAfterReselectionOrDisplayReplacement(){
        RailActivityPolicy policy=new RailActivityPolicy();
        var hidden=card("pane",false,true,31);
        var pause=policy.sync(cards(hidden),true);
        assertTrue(policy.pendingPause(pause,31));
        assertFalse(policy.pendingPause(pause,32));
        var selected=policy.resume(card("pane",true,true,31));
        assertFalse(policy.pendingPause(pause,31));
        policy.cancelUndispatchedPause(pause);
        complete(policy,selected);
        assertNull(policy.sync(cards(hidden),false));
        var next=policy.sync(cards(hidden),true);
        assertTrue(policy.pendingPause(next,31));
        policy.forget(31);
        assertFalse(policy.pendingPause(next,31));
    }

    @Test public void wakeGateClearsImmediatelyOnVerifiedPostWakeFrame(){
        RailActivityPolicy.WakeGate gate=new RailActivityPolicy.WakeGate();
        int ticket=gate.begin(1000L,5);
        assertTrue(gate.pending());
        assertFalse(gate.tryComplete(999L,5,true));
        assertFalse(gate.tryComplete(1000L,6,false));
        assertTrue(gate.tryComplete(1000L,6,true));
        assertFalse(gate.pending());
        assertFalse(gate.onSoftGrace(ticket));
        assertFalse(gate.shouldRecover(ticket,6));
    }

    @Test public void wakeGateSoftGraceRequiresActualPostWakeFrameAndEscalatesStall(){
        RailActivityPolicy.WakeGate gate=new RailActivityPolicy.WakeGate();
        int ticket=gate.begin(1000L,5);
        // Zero-timestamp frame that never arrived (frames still 5) must NOT clear on soft grace.
        assertTrue(gate.onSoftGrace(ticket));
        assertFalse(gate.tryComplete(0L,5,true));
        assertTrue(gate.pending());
        // Escalates once each: recovery -> stall cover -> tap retry.
        assertTrue(gate.shouldRecover(ticket,5));
        assertFalse(gate.shouldRecover(ticket,5));
        assertTrue(gate.shouldShowStallCover(ticket,5));
        assertTrue(gate.stallCovered());
        assertFalse(gate.shouldShowStallCover(ticket,5));
        assertTrue(gate.shouldOfferRetry(ticket,5));
        assertTrue(gate.retryOffered());
        assertFalse(gate.shouldOfferRetry(ticket,5));
        // Once a frame finally arrives (even zero-timestamp after soft grace), gate completes cleanly.
        assertTrue(gate.tryComplete(0L,6,true));
        assertFalse(gate.pending());
        assertFalse(gate.retryOffered());
    }

    @Test public void wakeGateSoftGraceClearsZeroTimestampFrameWhenFrameCountIncreased(){
        RailActivityPolicy.WakeGate gate=new RailActivityPolicy.WakeGate();
        int ticket=gate.begin(1000L,5);
        assertFalse(gate.tryComplete(0L,6,true));
        assertTrue(gate.onSoftGrace(ticket));
        assertTrue(gate.tryComplete(0L,6,true));
        assertFalse(gate.pending());
    }

    @Test public void wakeGateStaleTicketCannotAffectNewWakeOrReset(){
        RailActivityPolicy.WakeGate gate=new RailActivityPolicy.WakeGate();
        int first=gate.begin(1000L,5);
        int second=gate.begin(2000L,6);
        assertFalse(gate.onSoftGrace(first));
        assertFalse(gate.shouldRecover(first,6));
        assertFalse(gate.shouldShowStallCover(first,6));
        assertFalse(gate.shouldOfferRetry(first,6));
        gate.reset();
        assertFalse(gate.pending());
        assertFalse(gate.onSoftGrace(second));
        assertFalse(gate.shouldRecover(second,6));
    }

    @Test public void wakeGateStaticFallbackReleasesHealthyUnchangedStaticTexture(){
        RailActivityPolicy.WakeGate gate=new RailActivityPolicy.WakeGate();
        int ticket=gate.begin(1000L,5);
        assertTrue(gate.onSoftGrace(ticket));
        assertFalse(gate.tryComplete(0L,5,true));
        assertFalse(gate.completeStaticFallback(ticket,false));
        assertTrue(gate.completeStaticFallback(ticket,true));
        assertFalse(gate.pending());
        assertFalse(gate.shouldRecover(ticket,5));
        assertFalse(gate.shouldShowStallCover(ticket,5));
    }

    @Test public void wakeGateExposesSoftExpiredForPostPauseReprobe(){
        RailActivityPolicy.WakeGate gate=new RailActivityPolicy.WakeGate();
        int ticket=gate.begin(1000L,5);
        assertFalse(gate.softExpired());
        assertTrue(gate.onSoftGrace(ticket));
        assertTrue(gate.softExpired());
        gate.reset();
        assertFalse(gate.softExpired());
    }

    @Test public void forgetQuietlyPreservesNewerInFlightSelectionGeneration(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card first=card("first",false,true,20);
        RailActivityPolicy.Card second=card("second",false,true,30);
        complete(policy,policy.sync(cards(main,first,second),true));
        complete(policy,policy.sync(cards(main,first,second),true));

        RailActivityPolicy.Request staleA=policy.resume(first);
        RailActivityPolicy.Request newerB=policy.resume(second);
        assertFalse(policy.finish(staleA,false).current());
        policy.forgetQuietly(20);
        assertFalse(policy.inactive(20));
        assertTrue("过期清理不能破坏更新中的 B 选择代次",policy.finish(newerB,true).current());
        assertFalse(policy.isPaused(30));
    }

    @Test public void remapDisplayPreservesPausedStateAcrossDisplayRecreation(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(main,side),true));
        assertTrue(policy.isPaused(20));

        policy.remapDisplay(20,55);
        assertFalse(policy.isPaused(20));
        assertTrue("重映射后的新显示器应保持已暂停状态",policy.isPaused(55));
        assertNull("同卡新显示器仍已暂停，sync 不应重复发暂停请求",
                policy.sync(cards(card("main",true,true,10),card("side",false,true,55)),true));
        RailActivityPolicy.Request promote=policy.resume(card("side",false,true,55));
        assertNotNull("重映射后的暂停侧栏升为主窗时必须生成恢复请求",promote);
        assertTrue(promote.active());
        assertArrayEquals(new int[]{55},promote.displays());
    }

    @Test public void remapDisplayClearsInFlightPausingSoNextSyncConvergesCleanly(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card side=card("side",false,true,20);
        RailActivityPolicy.Request inFlightPause=policy.sync(cards(main,side),true);
        assertNotNull(inFlightPause);
        assertTrue(policy.pendingPause(inFlightPause,20));

        policy.remapDisplay(20,66);
        assertFalse("旧在途暂停请求代次应失效",policy.pendingPause(inFlightPause,20));
        assertFalse("不能将无对应请求的新显示器遗留在 pausing 集合中",policy.inactive(66));

        // Regardless of whether the stale old-display request finishes (success/fail) or cancels,
        // newDisplay 66 is never stuck and sync() cleanly issues a fresh pause request for 66.
        assertFalse(policy.finish(inFlightPause,false).current());
        policy.cancelUndispatchedPause(inFlightPause);
        assertFalse(policy.inactive(66));

        RailActivityPolicy.Request freshPause=policy.sync(cards(card("main",true,true,10),card("side",false,true,66)),true);
        assertNotNull("重映射后的侧栏新显示器应能重新发起暂停",freshPause);
        assertFalse(freshPause.active());
        assertArrayEquals(new int[]{66},freshPause.displays());
        complete(policy,freshPause);
        assertTrue(policy.isPaused(66));
    }

    @Test public void ribbonPerWindowOverridesIsolateSiblingsAndClearOnForget(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setWorkspaceMode(WorkspaceMode.WORKBENCH_WINDOWS);
        policy.setKeepActive(false);

        // Two independent windows (even from the same split card) have distinct windowIds.
        assertTrue(policy.toggleCardActive("win-a"));
        assertTrue(policy.isCardKeptActive("win-a"));
        assertFalse(policy.isCardKeptActive("win-b"));

        List<RailActivityPolicy.Card> state=cards(
                card("win-main",true,true,10),
                card("win-a",false,true,20),
                card("win-b",false,true,30));
        RailActivityPolicy.Request pause=policy.sync(state,true);
        assertNotNull(pause);
        assertFalse(pause.active());
        assertArrayEquals(new int[]{30},pause.displays());
        complete(policy,pause);
        assertFalse(policy.isPaused(20));
        assertTrue(policy.isPaused(30));

        // Removing win-a clears only win-a's override without disturbing another pinned window.
        assertTrue(policy.toggleCardActive("win-c"));
        policy.forgetCard("win-a");
        assertFalse(policy.isCardKeptActive("win-a"));
        assertTrue(policy.isCardKeptActive("win-c"));
    }

    @Test public void ribbonGlobalKeepActiveAllowsPerWindowPauseAndIgnoresUnopenedOffscreen(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setWorkspaceMode(WorkspaceMode.WORKBENCH_WINDOWS);
        policy.setKeepActive(true);

        // Toggle one window off while global keep-active is enabled.
        assertFalse(policy.toggleCardActive("win-off"));
        assertFalse(policy.isCardKeptActive("win-off"));
        assertTrue(policy.isCardKeptActive("win-keep"));

        // Unopened off-screen window (ready=false, no display) is never paused or resumed.
        RailActivityPolicy.Card unopened=new RailActivityPolicy.Card("win-lazy",false,false,false,new int[0],new int[0]);
        List<RailActivityPolicy.Card> state=cards(
                card("win-main",true,true,10),
                card("win-keep",false,true,20),
                card("win-off",false,true,30),
                unopened);
        RailActivityPolicy.Request pause=policy.sync(state,true);
        assertNotNull(pause);
        assertFalse(pause.active());
        assertArrayEquals(new int[]{30},pause.displays());
        complete(policy,pause);
        assertTrue(policy.isPaused(30));
        assertFalse(policy.isPaused(20));
        assertNull(policy.sync(state,true));

        // In ribbon mode, unopened off-screen windows stay lazy-deferred even when global keepActive is on.
        assertFalse(RailLazyLoadPolicy.shouldAutoLoad(false,false,false,false,true,false,true));
        assertTrue(RailLazyLoadPolicy.shouldAutoLoad(false,true,false,false,true,false,true));
    }
}
