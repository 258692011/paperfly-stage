package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.WorkspaceMode;

/** Per-app display compatibility, independent of card geometry, storage and shell privileges. */
final class WindowCanvasPolicy {
    private WindowCanvasPolicy(){}

    // A detached output can otherwise be reconnected with its old projection even
    // after WM has acknowledged the new size. Fixed square buffers never change.
    static boolean prepareOutputSize(boolean awaitFrame,boolean veil,boolean pending,
                                     int bufferEdge,String manufacturer,int sdk){
        return bufferEdge==0&&(awaitFrame||veil
                ||pending&&LiveCanvasPolicy.needsSurfaceDetachForResize(manufacturer,sdk));
    }

    static boolean videoRotationDelay(boolean rotating,boolean video,String manufacturer,int sdk){
        return rotating&&video&&LiveCanvasPolicy.needsSurfaceDetachForResize(manufacturer,sdk);
    }

    // Insets and the first layout must not trigger a rotation capture.
    static boolean axesFlipped(int oldWidth,int oldHeight,int width,int height){
        return oldWidth>0&&oldHeight>0&&width>0&&height>0
                &&(oldWidth<oldHeight&&width>height||oldWidth>oldHeight&&width<height);
    }

    // The same handoff is needed when a side app first becomes primary after rotation.
    static boolean holdOneStepRotation(WorkspaceMode mode,boolean external,boolean orientationChanged){
        return mode==WorkspaceMode.ONE_STEP&&!external&&orientationChanged;
    }

    // Switching fullscreen defers the rail's size change until that pane is first
    // selected. WM can combine its old and new buffers even without an axis flip.
    static boolean holdDeferredStageFit(WorkspaceMode mode,boolean external,boolean stale,int members){
        return mode==WorkspaceMode.STAGE&&!external&&stale&&members==1;
    }

    // Match stable window IDs, including additional instances of the same app.
    static boolean detachedPreview(WorkspaceCard before,WorkspaceCard after,boolean primary){
        return !primary&&before.apps.size()>1&&after!=null&&after.apps.size()==1
                &&before.paneWeights.containsKey(after.apps.get(0).id);
    }

    // Local Stage tiled split entry and exit animate panes directly to their new geometry
    // while keeping proportional previews over the asynchronous VirtualDisplay resize.
    static boolean useStageSplitTransition(WorkspaceMode mode,boolean external,boolean splitTransition,
                                           boolean splitCommitting,boolean primaryCard,boolean freeform){
        return mode==WorkspaceMode.STAGE&&!external&&splitTransition&&!splitCommitting&&primaryCard&&!freeform;
    }

    // Only the live fallback without an image preview needs cover-cropping on entry.
    static boolean stageSplitCover(boolean separatingSplit){
        return !separatingSplit;
    }

    // Stage side cards fill their rotated slot without letterboxing so paused previews
    // never expose dark margins after an orientation change.
    static boolean useStageFullCoverSide(WorkspaceMode mode,boolean portraitCanvas,boolean freeform,int members){
        return mode==WorkspaceMode.STAGE&&!portraitCanvas&&!freeform&&members==1;
    }

    // Local Stage rotation fills the target primary pane with a cover-cropped preview
    // until the new orientation commits, except for aspect-locked or native-only windows.
    static boolean useStageRotationCover(WorkspaceMode mode,boolean external,boolean stageRotation,
                                         boolean stageSplit,boolean primaryCard,boolean portraitCanvas,
                                         boolean targetPortraitCanvas,boolean freeform,
                                         boolean nativeCanvasOnly,boolean landscape16_9,
                                         boolean imeHeightClamped){
        return mode==WorkspaceMode.STAGE&&!external&&stageRotation&&!stageSplit&&primaryCard
                &&!portraitCanvas&&!targetPortraitCanvas&&!freeform&&!nativeCanvasOnly
                &&!landscape16_9&&!imeHeightClamped;
    }

    /** Tracks a local Stage rotation cover request independently of the input-defer timeout. */
    static final class RotationCover {
        private CanvasSize pendingSize;
        private int pendingRevision=-1;

        void arm(CanvasSize size,int revision){
            pendingSize=size;
            pendingRevision=size==null?-1:revision;
        }
        boolean active(CanvasSize requestedCanvas,int revision,boolean fitted){
            return pendingSize!=null&&pendingSize==requestedCanvas&&pendingRevision==revision&&!fitted;
        }
        void clearIf(CanvasSize size){
            if(pendingSize==size)clear();
        }
        void clear(){
            pendingSize=null;
            pendingRevision=-1;
        }
    }

    // MagicOS can composite its old layout over correctly sized VD frames. Keep the
    // complete old image (including the edges of Settings) until that burst ends.
    static boolean needsSplitFrameCheck(String manufacturer,int sdk){
        return sdk==37&&"HONOR".equalsIgnoreCase(manufacturer);
    }

    // The keypad stays against the bottom edge when this calculator reflows.
    static boolean alignSplitPreviewBottom(boolean honorSplit,String packageName){
        return honorSplit&&"com.hihonor.calculator".equals(packageName);
    }

    static final class SplitFrames {
        private int previous=-1,unchanged;
        boolean settled(int frames){
            if(previous!=frames){
                previous=frames;
                unchanged=0;
            }else unchanged++;
            return unchanged>=3;
        }
    }

    /** One local Stage split preview. Keeps the no-frame fallback distinct from post-first-frame settle. */
    static final class SplitSettle {
        private boolean committed;
        private long fallbackDeadlineNanos;

        void start(long fallbackDeadlineNanos){
            this.fallbackDeadlineNanos=fallbackDeadlineNanos;
        }
        boolean waitingForFrame(){return !committed;}
        long onFirstFrame(long scheduledRevealNanos,long firstFrameNanos,long lateGraceMs){
            committed=true;
            long reveal=OpenCanvasResizePreview.pairRevealTime(scheduledRevealNanos,firstFrameNanos);
            fallbackDeadlineNanos=Math.max(fallbackDeadlineNanos,reveal+lateGraceMs*1_000_000L);
            return reveal;
        }
        long fallbackDelayMs(long nowNanos){
            return Math.max(0L,(fallbackDeadlineNanos-nowNanos)/1_000_000L);
        }
    }

    // A rotated preview can catch up once the user keeps it live. Leave paused
    // buffers, split layouts and the separate fullscreen canvas alone.
    static boolean fitRotatedRail(WorkspaceMode mode,boolean external,boolean fullscreen,int members,
                                  boolean keptActive,boolean inactive){
        return mode==WorkspaceMode.STAGE&&!external&&!fullscreen&&members==1&&keptActive&&!inactive;
    }

    // The device can stay portrait while switching from a wide Stage pane to a tall
    // One Step pane. Set the buffer size before resizing the display in both cases.
    static boolean holdOneStepLayout(WorkspaceMode mode,boolean external,boolean axesChanged,
                                     boolean modeChanged,boolean videoPinned){
        return holdOneStepRotation(mode,external,axesChanged||modeChanged&&!videoPinned);
    }

    /** One local rotation. The no-frame timeout owns the preview only until the first commit. */
    static final class RotationPreview {
        private final long ticket;
        private boolean committed;

        RotationPreview(SecureWindowPolicy.Tracker protection){
            ticket=protection.previewTicket();
        }
        boolean acceptsCopy(boolean primary,boolean currentRequest,SecureWindowPolicy.Tracker protection){
            return primary&&currentRequest&&protection.permitsPreview(ticket);
        }
        long onFirstFrame(long scheduledNanos,long firstFrameNanos,long settleMs){
            committed=true;
            return Math.max(scheduledNanos,firstFrameNanos+settleMs*1_000_000L);
        }
        boolean waitingForFrame(){return !committed;}
    }

    // An app opening in fullscreen can start at its eventual primary size. An existing rail
    // display keeps its canvas until the selection settles, even across fullscreen toggles.
    static boolean useFullscreenCanvas(boolean fullscreen,boolean primary,boolean parallel,
                                       int displayId,boolean requested,boolean willLoad){
        return fullscreen&&(primary||(!parallel&&displayId<0&&!requested&&willLoad));
    }

    /** A deferred resize belongs to one live window. Replan from current bounds after IME dismissal. */
    static final class ImeResize {
        private boolean pending,panelChanged;
        // A fold can change display width without flipping axes. Keep the editor
        // alive until dismissal. IME insets alone never change the display width.
        void defer(int priorWidth,int currentWidth){
            pending=true;
            if(priorWidth>0&&currentWidth>0)panelChanged=priorWidth!=currentWidth;
        }
        boolean panelChanged(){return panelChanged;}
        void clear(){pending=false;panelChanged=false;}
        boolean needsProbe(){return pending;}
        boolean ready(boolean known,boolean visible){return pending&&known&&!visible;}
    }

    static boolean awaitFrame(boolean fullscreenToggle,boolean sceneResize,boolean ready,
                              boolean requested,boolean attached){
        return awaitFrame(fullscreenToggle,sceneResize,false,ready,requested,attached);
    }
    static boolean awaitFrame(boolean fullscreenToggle,boolean sceneResize,boolean interactiveResize,
                              boolean ready,boolean requested,boolean attached){
        return (fullscreenToggle||sceneResize||interactiveResize)&&ready&&requested&&attached;
    }
    /**
     * Full-scene orientation resizes roll back logical dimensions when any window fails;
     * fullscreen toggles, scene resizes, and interactive split/parallel resizes handle failures
     * per window so succeeding windows keep their frame fence and deferred-interaction cleanup.
     */
    static boolean shouldRollbackBatchOnPartialFailure(
            boolean fullscreenToggle,boolean sceneResize,boolean interactiveResize){
        return !fullscreenToggle&&!sceneResize&&!interactiveResize;
    }

    /**
     * Allows a confirmed ordinary VirtualDisplay resize to align the host View when a static app
     * misses the post-resize frame timestamp fence. Scene resizes on Stage/One Step require proof
     * that at least one frame arrived after resize dispatch so stalled/recreating displays never
     * expose half-drawn transparent voids early.
     */
    static boolean shouldFitStaticCanvas(WorkspaceMode mode,boolean stageAspectChange,
                                         boolean sceneResize,boolean primaryCard,
                                         boolean receivedFrameSinceResize){
        if(mode==WorkspaceMode.STAGE){
            if(!primaryCard)return false;
            if(stageAspectChange)return true;
            return sceneResize&&receivedFrameSinceResize;
        }
        if(mode==WorkspaceMode.ONE_STEP)return primaryCard&&sceneResize&&receivedFrameSinceResize;
        return true;
    }
    static CanvasSize resolve(String manufacturer,String component,CanvasSize pane,int width,int height,int density){
        if(requiresNativeCanvas(manufacturer,component)&&width>=320&&height>=320&&width<=3200&&height<=3200&&density>=100&&density<=640)
            return CanvasSize.nativeDisplay(width,height,density);
        return pane;
    }
    static boolean requiresNativeCanvas(String manufacturer,String component){
        // Honor's WeChat embedding must keep native coordinates across every presentation change.
        return "HONOR".equalsIgnoreCase(manufacturer)&&component!=null&&component.startsWith("com.tencent.mm/");
    }
}
