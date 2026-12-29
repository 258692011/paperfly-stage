package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class CanvasCommitQueueTest {
    @Test public void preResizePixelsNeverReleaseWakeOrChangeGeometryAtTimeout(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize target=CanvasSize.nativeDisplay(1350,632,240);
        queue.add(target,300);
        assertFalse(queue.fitNative(target,0,200,0));
        assertTrue(queue.deferInteraction());
        assertFalse(queue.fitNative(target,0,200,199));
        assertTrue(queue.blocksPresentation(target));
        assertFalse(queue.fitted(target));
        assertNull(queue.ready(299));
        assertSame(target,queue.ready(300));
        assertFalse(queue.interactionDeferred());
    }
    @Test public void detachedStaticFrameNeedsVerifiedPixelsAndRetainsLateCommit(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize side=CanvasSize.nativeDisplay(940,2030,420);
        queue.add(side,300);
        assertTrue(queue.deferInteraction());
        assertFalse(queue.fitNative(side,0,200,0));
        assertFalse(queue.fitNative(side,0,200,199));
        assertFalse(queue.fitNative(side,3200,200,250));
        assertTrue(queue.blocksPresentation(side));
        assertTrue(queue.fitNative(side,0,200,250));
        assertTrue(queue.fitted(side));
        assertNull(queue.ready(299));
        assertSame(side,queue.ready(300));
        assertFalse(queue.fitted(side));
    }

    @Test public void splitExitFailureKeepsSuccessfulSiblingCommitInEitherOrder(){
        for(boolean failedPrimary:new boolean[]{true,false}){
            CanvasSize primary=CanvasSize.nativeDisplay(948,2340,420);
            CanvasSize side=CanvasSize.nativeDisplay(940,2030,420);
            CanvasSize successful=failedPrimary?side:primary;
            CanvasCommitQueue queue=new CanvasCommitQueue();
            queue.add(successful,300);
            assertFalse(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(false,false,true));
            assertTrue(queue.blocksPresentation(successful));
            assertNull(queue.ready(299));
            assertSame(successful,queue.ready(300));
        }
    }

    @Test public void staticWakeReleasesCoverBeforeInputAndKeepsLateFrameFence(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize nativePane=CanvasSize.nativeDisplay(948,672,240);
        RailActivityPolicy.WakeGate wake=new RailActivityPolicy.WakeGate();
        int ticket=wake.begin(200,5);
        queue.add(nativePane,300);
        assertTrue(wake.onSoftGrace(ticket));
        assertTrue(queue.deferInteraction());
        assertFalse(wake.completeStaticFallback(ticket,!queue.blocksPresentation(nativePane)));
        assertTrue(wake.blocksInput(true,true));
        assertTrue(queue.fitNative(nativePane,0,100,110));
        assertTrue(wake.completeStaticFallback(ticket,!queue.blocksPresentation(nativePane)));
        assertFalse(wake.pending());
        assertTrue(StageReenterPolicy.canRevealCover(true,true,false,5,false,
                queue.blocksPresentation(nativePane),false,wake.pending()));
        // Fade still covers the pane after the wake completes.
        assertTrue(wake.blocksInput(true,true));
        assertFalse(wake.blocksInput(false,false));
        assertNull(queue.ready(299));
        assertFalse(queue.blocksPresentation(nativePane));
        assertSame(nativePane,queue.ready(300));
        assertFalse(queue.blocksPresentation(null));
        assertFalse(wake.shouldOfferRetry(ticket,5));
    }

    @Test public void fittingNeverBypassesFirstFrameSurfaceOrStableBufferChecks(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize size=CanvasSize.nativeDisplay(720,1280,320);
        queue.add(size,500);
        assertFalse(queue.fitNative(size,1350,100,110));
        assertTrue(queue.blocksPresentation(size));
        assertTrue(queue.fitNative(size,0,100,110));
        assertTrue(queue.blocksPresentation(CanvasSize.nativeDisplay(720,1280,320)));
        assertFalse(StageReenterPolicy.canRevealCover(true,true,false,0,false,
                queue.blocksPresentation(size),false,false));
        assertFalse(StageReenterPolicy.canRevealCover(true,true,false,1,false,
                queue.blocksPresentation(size),true,false));
        assertFalse(StageReenterPolicy.canRevealCover(true,true,false,1,false,
                queue.blocksPresentation(size),false,true));
    }

    @Test public void staticPaneCanMatchOnlyTheOneConfirmedNativeRequestWithoutConsumingItsFence(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize before=CanvasSize.nativeDisplay(576,1350,240);
        CanvasSize after=CanvasSize.nativeDisplay(948,672,240);
        assertFalse(queue.fitNative(after,0,100,110));
        queue.add(before,120);
        queue.add(after,300);
        assertFalse(queue.fitNative(after,0,100,110));
        assertSame(before,queue.ready(275));
        assertFalse(queue.fitNative(before,0,100,110));
        assertFalse(queue.fitNative(CanvasSize.nativeDisplay(948,672,240),0,100,110));
        assertFalse(queue.fitNative(after,1350,100,110));
        assertTrue(queue.fitNative(after,0,100,110));
        assertFalse(queue.fitNative(after,0,100,110));
        assertTrue(queue.deferInteraction());
        assertNull(queue.ready(299));
        assertTrue(queue.fitted(after));
        assertSame(after,queue.ready(300));
        assertFalse(queue.fitted(after));
        assertFalse(queue.fitNative(after,0,100,110));
    }
    @Test public void newRequestAndRecoveryNeverInheritFittedPreview(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize a=CanvasSize.nativeDisplay(720,1440,280);
        CanvasSize b=CanvasSize.nativeDisplay(960,640,240);
        queue.add(a,300);
        assertTrue(queue.fitNative(a,0,100,110));
        queue.add(b,400);
        assertFalse(queue.fitted(a));
        assertFalse(queue.fitted(b));
        assertSame(a,queue.ready(320));
        assertTrue(queue.fitNative(b,0,100,110));
        assertTrue(queue.cancelForRecovery(false,false));
        assertFalse(queue.fitted(b));
        assertFalse(queue.fitted(null));
    }

    @Test public void failedCloseCancelsUnansweredResizeAndAlreadyCommittedPreview(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        assertTrue(queue.cancelForRecovery(true,false));
        assertTrue(queue.cancelForRecovery(false,true));
        assertFalse(queue.cancelForRecovery(false,false));
    }
    @Test public void lateRotationKeepsOldAspectBeyondPreviewAndInputTimeout(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize portrait=CanvasSize.nativeDisplay(1628,2560,320);
        queue.add(portrait,500);
        assertTrue(queue.deferInteraction());
        assertNull(queue.ready(499));
        assertFalse(queue.isEmpty());
        StageLayout.Bounds fitted=StageLayout.fitCanvas(new StageLayout.Bounds(0,0,1628,2560),2270,1800);
        assertEquals(2270f/1800,fitted.width()/fitted.height(),.0001f);
        assertEquals(1280,(fitted.top+fitted.bottom)/2,.01f);
        assertSame(portrait,queue.ready(500));
        assertTrue(queue.isEmpty());
    }
    @Test public void oldFramesKeepTheirGeometryUntilResizeHasDrawn(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize wide=CanvasSize.nativeDisplay(1600,1200,300);
        queue.add(wide,200);
        assertNull(queue.ready(150));assertNull(queue.ready(199));
        assertSame(wide,queue.ready(200));assertNull(queue.ready(201));
    }
    @Test public void consecutiveClosesCommitEachMatchingFrame(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize two=CanvasSize.nativeDisplay(1200,1500,300),one=CanvasSize.nativeDisplay(1920,1200,240);
        queue.add(two,200);queue.add(one,300);
        assertSame(two,queue.ready(250));assertNull(queue.ready(299));assertSame(one,queue.ready(310));
    }
    @Test public void consumerMaySkipAnIntermediateFrame(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize latest=CanvasSize.nativeDisplay(1920,1200,240);
        queue.add(CanvasSize.nativeDisplay(1200,1500,300),200);queue.add(latest,300);
        assertSame(latest,queue.ready(350));assertNull(queue.ready(400));
    }
    @Test public void callbackCanArriveAfterItsFrame(){
        CanvasCommitQueue queue=new CanvasCommitQueue();CanvasSize size=CanvasSize.nativeDisplay(600,1200,200);
        assertNull(queue.ready(500));queue.add(size,400);assertSame(size,queue.ready(500));
    }
    @Test public void newerRequestDropsGeometryFromAnObsoleteFrame(){
        CanvasCommitQueue queue=new CanvasCommitQueue();CanvasSize latest=CanvasSize.nativeDisplay(1000,1400,300);
        queue.add(CanvasSize.nativeDisplay(1400,1000,300),200);queue.clear();queue.add(latest,300);
        assertNull(queue.ready(250));assertSame(latest,queue.ready(300));
    }
    @Test public void deferringInteractionKeepsTheRealFrameFence(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize size=CanvasSize.nativeDisplay(800,1200,200);
        assertFalse(queue.deferInteraction());
        queue.add(size,200);
        assertFalse(queue.interactionDeferred());
        assertTrue(queue.deferInteraction());
        assertFalse(queue.deferInteraction());
        assertNull(queue.ready(199));
        assertTrue(queue.interactionDeferred());
        assertSame(size,queue.ready(200));
        assertFalse(queue.interactionDeferred());
    }
    @Test public void newRequestHasItsOwnInteractionWait(){
        CanvasCommitQueue queue=new CanvasCommitQueue();
        CanvasSize first=CanvasSize.nativeDisplay(800,1200,200),second=CanvasSize.nativeDisplay(900,1200,200);
        queue.add(first,200);
        queue.deferInteraction();
        queue.clear();
        queue.add(second,300);
        assertFalse(queue.interactionDeferred());
        assertNull(queue.ready(250));
        assertSame(second,queue.ready(300));
    }
}
