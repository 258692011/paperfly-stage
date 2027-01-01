package cn.paperfly.workbench;

import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.model.OpenCanvasPair;
import cn.paperfly.workbench.model.WindowPreferences.ScreenOrientation;

import android.app.Activity;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import cn.paperfly.workbench.model.WorkspaceCard;
import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.AppPickerPreferences;
import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.CropRegion;
import cn.paperfly.workbench.model.DeepPressDragConfig;
import cn.paperfly.workbench.model.SceneLibrary;
import cn.paperfly.workbench.model.ScenePreset;
import cn.paperfly.workbench.model.DockEntry;
import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceOptions;
import cn.paperfly.workbench.model.WindowPlacement;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Choreographer;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import cn.paperfly.workbench.ParallelLayout.Axis;
import cn.paperfly.workbench.external.ExternalPointerTarget;
import cn.paperfly.workbench.data.LocalAppDpiPreferences;
import cn.paperfly.workbench.data.WorkspacePersistence;
import cn.paperfly.workbench.model.AppDpiOverride;
import cn.paperfly.workbench.model.MenuPreferences;
import cn.paperfly.workbench.model.WindowPreferences;
import cn.paperfly.workbench.model.WindowPreferences.Option;
import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.NotificationTargets;
import cn.paperfly.workbench.model.NotificationTargets.Target;
import cn.paperfly.workbench.model.WorkspaceDraft;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceLibrary;
import cn.paperfly.workbench.model.WorkspaceLibrary.PortraitChoice;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Persistent live surfaces share one scene. A swap never restores an OEM freeform task. */
public final class StageActivity extends Activity {
    static final String EXTRA_GESTURE_APP="workbench_gesture_app";
    private static final long INTERACTION_FRAME_GRACE_MS=1200;
    private static final long PORTRAIT_PROBE_INTERVAL_MS=1000;
    private static final long LEGACY_FULLSCREEN_SETTLE_MS=240;
    private static final long LEGACY_FULLSCREEN_REVERSE_SETTLE_MS=720;
    private static final long LEGACY_FULLSCREEN_PREVIEW_GRACE_MS=360;
    // Even after the first matching buffer, the display may briefly letterbox the app.
    private static final long TILED_RESIZE_SETTLE_MS=180;
    // On HyperOS a valid resized buffer can still contain the task's slide-in for ~270 ms.
    // Resizing several tiled or Open Canvas panes together can also delay the final app layout.
    private static final long TILED_SLOW_RESIZE_SETTLE_MS=280;
    private static final long RIBBON_RESIZE_PREVIEW_GRACE_MS=280;
    private static java.lang.ref.WeakReference<StageActivity> active=new java.lang.ref.WeakReference<>(null);
    // A translucent launcher sheet may pause us indefinitely. Only a real stop
    // should hand off the tasks. Some launchers show no sheet at all.
    private boolean launcherPinPending;
    private final Runnable pinFocusTimeout=()->{
        clearLauncherPin();
        if(!this.paused&&!this.stopped&&!this.ending&&!this.switchingDefinition&&!isDestroyed()){
            syncRailActivity();focusCurrent();
        }
    };
    void holdForPin(){
        main.removeCallbacks(pinFocusTimeout);
        launcherPinPending=true;externalPicker=true;
        main.postDelayed(pinFocusTimeout,1500);
    }
    private void clearLauncherPin(){
        if(!launcherPinPending)return;
        main.removeCallbacks(pinFocusTimeout);
        launcherPinPending=false;
        if(!imagePicking)externalPicker=false;
    }
    private static volatile String queuedUriToken;
    static boolean hasRetained(){
        StageActivity current=active.get();
        return current!=null&&!current.ending&&!current.isFinishing();
    }
    static boolean isForegroundRetained(){
        StageActivity current=active.get();
        return current!=null&&!current.ending&&!current.isFinishing()&&!current.stopped;
    }
    static void queueUriToken(String token){
        if(token==null||token.isEmpty())return;
        queuedUriToken=token;
        StageActivity current=active.get();
        if(current!=null&&!current.ending&&!current.isFinishing()&&!current.paused&&!current.stopped&&current.started){
            current.main.post(current::consumePendingUriCommand);
        }
    }
    static void cancelDeferredBackgroundHandoff(){
        StageActivity current=active.get();
        if(current!=null)current.main.removeCallbacks(current.deferredBackgroundHandoff);
    }
    static boolean resumeRetained(android.content.Context from){
        if(!hasRetained())return false;
        cancelDeferredBackgroundHandoff();
        from.startActivity(new Intent(from,StageActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));return true;
    }
    static void closeForLaunch(){StageActivity current=active.get();if(current!=null&&!current.ending)current.leave();}
    private final PlayerBrightness playerBrightness=new PlayerBrightness();
    private int touchSlop;
    private int[] screenOnDisplays=ScreenOnPolicy.NONE;
    private final IBinder session=new IStageSession.Stub(){
        @Override public void onGestureReturn(int display){
            main.post(()->{
                if(ending||isDestroyed()||switchingDefinition||display<=0)return;
                for(AppWindow w:windows)if(w.display==display&&!w.removed&&!w.closing){
                    gestureApp=null;
                    gestureWindow=w;
                    if(applyGestureEntry())arrange(false);
                    return;
                }
            });
        }
        @Override public void onPlayerBrightness(int display,float value){
            long receivedAt=SystemClock.uptimeMillis();
            main.post(()->{
                if(!ending&&!isDestroyed()&&playerBrightness.update(display,value,receivedAt))
                    syncPlayerBrightness();
            });
        }
        @Override public void onScreenOnRequests(int[] ids){
            main.post(()->{
                if(ending||isDestroyed())return;
                screenOnDisplays=ids==null?ScreenOnPolicy.NONE:ids;
                syncKeepScreenOn();
            });
        }
        @Override public void onExternalWindowActivated(int display,String windowId,boolean resumed,long frameAfterNanos){
            main.post(()->handleExternalWindowActivated(display,windowId,resumed,frameAfterNanos));
        }
    };
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService sampler=Executors.newSingleThreadExecutor();
    private final ExecutorService icons=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final StageScrollLink<AppWindow> scrollLink=new StageScrollLink<>(worker,main::post,this::updateScrollIndicators,this::notice);
    private final Set<Integer> stageSurfaceFailures=new HashSet<>();
    private int stageSurfaceGeneration;
    private boolean stageSurfacesParked,stageSurfaceResumePending,stageReclaimPending,stageReclaimRunning,stageBackgroundPrepared;
    private final StageSelection selection=new StageSelection();
    private final CardSession slots=new CardSession();
    private final List<AppWindow> windows=new ArrayList<>();
    private final WindowLoadQueue<LoadRequest> loads=new WindowLoadQueue<>();
    private final Runnable loadTick=this::advanceLoads;
    private boolean restoring;
    private final Runnable bridgeListener=this::connect;
    private IWorkbenchService service;
    private boolean reconnectingStage;
    private FrameLayout localRoot;
    private StageEntryStatus entryStatus;
    private FrameLayout scene;
    private InsetBackdropHost backdropHost;
    private boolean gestureBarHidden;
    private StageExternalPresenter externalPresenter;
    private boolean externalScreenshotFrame;
    private FrameLayout addCard,addBadge;
    private GradientDrawable addCardBackground,addBadgeBackground;
    private View addBadgeIcon;
    private SplitDivider splitDivider;
    private StageCornerGrips cornerGrips;
    private final float[] primaryGripBounds=new float[4];
    private final ParallelSession parallelTiles=new ParallelSession();
    private final ParallelEmptySlots parallelEmptySlots=new ParallelEmptySlots(this::pickParallelSlot);
    private ParallelDividers parallelDividers;
    private float parallelResizePreview,parallelResizePending;
    private Axis parallelResizeAxis;
    private ParallelLayout.Preset parallelResizePreset;
    private static final Axis[] PARALLEL_AXES=Axis.values();
    private final float[] parallelFractionScratch=new float[PARALLEL_AXES.length];
    private boolean adaptiveScene;
    private boolean parallelResizeFramePending;
    private final Choreographer.FrameCallback parallelResizeFrame=time->{
        parallelResizeFramePending=false;
        if(parallelResizeAxis!=null){
            parallelResizePreview=parallelResizePending;
            applyParallelResizePreview();
        }
    };
    private ValueAnimator parallelResizeReturn;
    private WorkspaceCard splitPreview;
    private SplitEmphasis emphasis;
    private SplitDrop railSplitDrop,dockSplitDrop;
    private boolean splitCommitting;
    private boolean stageSplitTransition;
    private WorkspaceCard separatingSplit;
    // Retain the displayed rectangle across a close and its asynchronous canvas commit.
    private boolean liveReflow;
    private final StageCardPose addCardPose=new StageCardPose();
    private final android.graphics.Rect addCardClip=new android.graphics.Rect();
    private boolean addCardClipApplied;
    private MenuPreferences.DockPosition parallelDockPosition=MenuPreferences.DockPosition.DEFAULT;
    private MenuSlots menuSlots=MenuSlots.DEFAULT;
    private NotificationTargets notificationTargets=NotificationTargets.NONE;
    private NotificationSettingsPanel notificationSettings;
    private NotificationRoutes.Opening pendingNotification;
    private static final long NOTIFICATION_USER_LEAVE_GUARD_MS=600L;
    private long suppressUserLeaveUntilUptimeMs;
    private final Runnable notificationTimeout=()->finishNotification("窗口未就绪，请重新点通知");
    private boolean sideSecondaryActionVisible=StageMenuCustomization.isSideSecondaryVisible(MenuSlots.DEFAULT.phoneSideAction,Build.VERSION.SDK_INT);
    private boolean stylePreviewing,styleResizeFillPending;
    private WorkspaceStyle styleBeforePreview;
    private boolean physicalHandoffPending;
    private final boolean checkSplitFrames=WindowCanvasPolicy.needsSplitFrameCheck(Build.MANUFACTURER,Build.VERSION.SDK_INT);
    private final boolean physicalSupported=PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT);
    private WorkbenchFloatingHub floatingHub;
    private FloatingHubConfig floatingHubConfig=FloatingHubConfig.DEFAULT;
    private AppPickerPreferences appPickerPreferences=AppPickerPreferences.DEFAULT;
    private WorkspaceMode defaultWorkspaceMode=null;
    private DeepPressDragConfig deepPressDragConfig=DeepPressDragConfig.DEFAULT;
    private WorkspaceMode restoredSessionWorkspaceMode=null;
    private static final String PROCESS_SESSION_ID=java.util.UUID.randomUUID().toString();
    private static final String STATE_SESSION_WORKSPACE_MODE="session_workspace_mode";
    private static final String STATE_SESSION_PROCESS_ID="session_process_id";
    private static final String STATE_RECONNECTING="session_reconnecting";
    private List<WorkspaceDefinition> savedWorkspaces=Collections.emptyList();
    private boolean hubTouchSequence, dockTouchSequence;
    private final android.graphics.Rect hubExclusionRect=new android.graphics.Rect();
    private ParallelWindowControls parallelWindowControls;
    private final DesktopSession desktop=new DesktopSession();
    private DesktopModeController desktopController;
    private final DesktopMouse<AppWindow> desktopMouse=new DesktopMouse<>(this::sendDesktopMouse);
    private final int[] desktopHoverLoc=new int[2];
    private int desktopBottomInset;
    private boolean applyingTaskbarHeight;
    private boolean externalDesktopFullscreen;
    private String desktopPowerSummary="";
    private DesktopTrayMonitor desktopTrayMonitor;
    private DesktopTrayPopup desktopTrayPopup;
    private static final long DESKTOP_TRAY_MEMORY_INTERVAL_MS=5000L;
    private final Runnable desktopTrayMemoryTick=new Runnable(){
        @Override public void run(){
            if(!desktopTrayMemoryActive())return;
            refreshDesktopTrayMemory();
            if(!powerMonitoringActive())main.postDelayed(this,DESKTOP_TRAY_MEMORY_INTERVAL_MS);
        }
    };
    private final SpatialCanvasSession spatial=new SpatialCanvasSession();
    private SpatialCanvasController board;
    private StageExternalDisplay externalDisplay;
    private final OpenCanvasSession openCanvas=new OpenCanvasSession();
    private OpenCanvasOverlay openCanvasOverlay;
    private OpenCanvasModeController canvasController;
    private boolean openCanvasOverviewBeforePick;
    private OpenCanvasLayout openCanvasDragBase;
    private OpenCanvasLayout presentedOpenCanvas;
    private int openCanvasGrabberSlot=-1;
    private AppWindow openCanvasFocus;
    private final float[] openCanvasLefts=new float[OpenCanvasSession.MAX_VISIBLE];
    private final float[] openCanvasTops=new float[OpenCanvasSession.MAX_VISIBLE];
    private final float[] openCanvasRights=new float[OpenCanvasSession.MAX_VISIBLE];
    private final float[] openCanvasBottoms=new float[OpenCanvasSession.MAX_VISIBLE];
    private final OpenCanvasLayout.PeekEdge[] openCanvasPeeks=new OpenCanvasLayout.PeekEdge[OpenCanvasSession.MAX_VISIBLE];
    private final String[] openCanvasSlotIds=new String[OpenCanvasSession.MAX_VISIBLE];
    private final String[] openCanvasSlotNames=new String[OpenCanvasSession.MAX_VISIBLE];
    private final StageMotion[] openCanvasEmptyX=new StageMotion[]{new StageMotion(0),new StageMotion(0),new StageMotion(0)};
    private final StageMotion[] openCanvasEmptyY=new StageMotion[]{new StageMotion(0),new StageMotion(0),new StageMotion(0)};
    private final StageMotion[] openCanvasEmptyW=new StageMotion[]{new StageMotion(0),new StageMotion(0),new StageMotion(0)};
    private final StageMotion[] openCanvasEmptyH=new StageMotion[]{new StageMotion(0),new StageMotion(0),new StageMotion(0)};
    private final OpenCanvasPeekGesture.Path[] openCanvasEmptyPeek=new OpenCanvasPeekGesture.Path[OpenCanvasSession.MAX_VISIBLE];
    private final OpenCanvasLayout.DividerDragResult openCanvasDragOutcome=new OpenCanvasLayout.DividerDragResult();
    private final int[] controlLocation=new int[2];
    private final StageControlHit controlHit=this::hitsControl;
    private AppPanel appPanel;
    private android.app.Dialog activeDialog,memoryDialog,stageMenuDialog,spatialWindowMenu,desktopWindowMenu,windowActionMenu;
    private LocalAppDpiPreferences localAppDpiPreferences;
    private int dialogNavGeneration;
    private Runnable backgroundPickReturn;
    private LinearLayout memoryRows,powerRows;
    private StageControls toolbar;
    private StageDock dock;
    private int dockExternalDensityDpi;
    private int chromeDensityDpi;
    private DockDragOverlay dockDragOverlay;
    private StageDock.Item activeDockDragItem;
    private final HyperDockInsert hyperDrop=new HyperDockInsert();
    private DockPopover dockPopover;
    private RailRadialMenu railRadialMenu;
    private AppMetadataReader metadataReader;
    private PortraitLayoutHint portraitHint;
    private SecureWindowBanner secureWindowBanner;
    private ImeCompatBanner imeCompatBanner;
    private Map<String,PortraitChoice> portraitChoices=Collections.emptyMap();
    private Map<String,AppDisplayProfile> displayProfiles=Collections.emptyMap();
    private final Set<String> savingPortraitChoices=new HashSet<>();
    private final Set<String> savingImeCompatPackages=new HashSet<>();
    private boolean portraitProbePending;
    private long lastTouchUpAt;
    private final ActivityProbePolicy activityProbe=new ActivityProbePolicy();
    private final Runnable portraitTick=this::checkPortraitCompatibility;
    private final Runnable checkInputStatusTask=this::checkInputStatus;
    private final java.util.function.Predicate<MotionEvent> dispatchAfterTransferFingersRef=this::dispatchAfterTransferFingers;
    private final java.util.function.Predicate<MotionEvent> dispatchStageTouchRef=this::dispatchStageTouch;
    private final java.util.function.Predicate<MotionEvent> dispatchBackTouchRef=this::dispatchBackTouch;
    private final java.util.function.Predicate<MotionEvent> superDispatchTouchRef=super::dispatchTouchEvent;
    private DockFolderEditor dockFolders;
    private DockCatalog dockCatalog;
    private PackageEvents packageEvents;
    private final CanvasMotionMapper canvasMotion = new CanvasMotionMapper();
    private final StylusInputPolicy.DispatchGuard stylusGuard = new StylusInputPolicy.DispatchGuard();
    private StageTouchGestures touchGestures;private boolean touchGesturesEnabled=true;
    private final RecentEntry dockRecents=new RecentEntry();
    private final RecentEntry uriRecents=new RecentEntry();
    private int uriCommandGeneration;
    private int pendingUriLookup=-1;
    private int pendingCombinationActivations;
    private final List<String> recentDockApps=new ArrayList<>();
    private int appliedFloatingDockInset;

    private boolean dockShown=true,railDragArmed,railDragDirect,dockDragging,railReordering,railReorderChanged,railMenuHolding;
    private float railMenuHoldX,railMenuHoldY;
    private int railReorderSlot=-1;
    private final Runnable armRailDrag=()->{if(this.trackingRail&&this.touchedSide!=null&&this.railGesture.tap()){openRailRadialMenuFromHold();}};
    private AppWindow movingWindow;
    private boolean movingWindowResizing,freeformResizeCommitting;
    private WindowPlacement dragOriginal;
    private float dragX,dragY;

    private boolean resizing,replanAfterClose;
    private final RailActivityPolicy railActivity=new RailActivityPolicy();
    private int railActivityCalls;
    private final StagePresentation presentation=new StagePresentation();
    private int hostImeBottom;
    private final HyperRibbonSession hyperSession=new HyperRibbonSession();
    private boolean hyperLandscapeVertical;
    private HyperRibbonModeController ribbon;
    private HyperRibbonDividers hyperDividers;
    private final HyperRibbonLift hyperLift=new HyperRibbonLift();
    private String settlingRibbonPane;
    private boolean ribbonRebalancing;
    private String typingResizeWindow;
    private final HyperResizeGate hyperResize=new HyperResizeGate(main,worker);
    private ResizeVeilOverlay resizeVeil;
    private final java.util.Map<WorkspaceMode,StageModeController> modeControllers=new java.util.EnumMap<>(WorkspaceMode.class);
    private StageModeController activeModeController;
    private OneStepModeController oneStepController;
    private final OneStepVideo oneStepVideo=new OneStepVideo();
    private boolean changingVideoLayout;
    private TransferDragController transferController;
    private final int[] transferSceneLoc=new int[2];
    private int transferEdgeScrollDir;
    private final Runnable transferEdgeScrollTick=new Runnable(){
        @Override public void run(){
            if(ending||paused||transferEdgeScrollDir==0||!hyperMode()||transferController==null||!transferController.isActiveOverlay()){
                transferEdgeScrollDir=0;
                return;
            }
            ribbon.onScrollBy(transferEdgeScrollDir*dp(12));
            main.postDelayed(this,16L);
        }
    };
    private final StageFullscreenMotion fullscreenMotion=new StageFullscreenMotion();
    private final android.view.ViewTreeObserver.OnPreDrawListener fullscreenLayout=this::layoutFullscreenFrame;
    private android.graphics.Insets fullscreenInsets=android.graphics.Insets.NONE;
    private boolean applyingFullscreenLayout;
    private String fullscreenContentCard;
    private final StageKeyboard keyboard=new StageKeyboard();
    private final InputFocusGate focusGate=new InputFocusGate();
    private boolean touchForwardedDown;
    private AppWindow parallelFocus;
    private ParallelSelection parallelSelection;
    private record ParallelSelection(AppWindow window,CardPlacement placement,boolean drop,Runnable after) {}
    private String parallelDropTarget,parallelDropSourceId,parallelDropLabel,parallelDropDebug="";
    private AppWindow parallelDragWindow;
    private String parallelDragCardId;
    private float parallelDragStartX,parallelDragStartY;
    private StageLayout.Bounds parallelDragOrigin;
    private int parallelInsertPreviewSlot=-1;
    private boolean parallelLayoutChanged;
    private boolean returningFromTiles;
    private int canvasGeneration;
    private Bundle memoryReport;
    private boolean sampling;
    private int memoryGeneration;
    private final MemorySamplingPolicy memorySampling=new MemorySamplingPolicy();
    private final Runnable memoryTick=this::sampleMemory;
    private final PowerMonitorPolicy powerMonitor=new PowerMonitorPolicy();
    private final Runnable powerTick=this::samplePower;
    private ExecutorService powerSampler;
    private int powerSampleGeneration;
    private boolean powerSampling,powerOverlayEnabled;
    private PowerOverlayView powerOverlay;
    private RailGesture railGesture;
    private TopRailHandle topRailHandle;
    private StageChromePolicy.GlobalControl presentedControl=StageChromePolicy.GlobalControl.NONE;
    private int menuCutoutLeft,menuCutoutTop,menuCutoutRight,menuCutoutBottom;
    private int lastDockSafeBottom,lastFloatingSideInset;
    private AppWindow touchedSide;
    private boolean trackingRail,touchedAddCard,railDismissReady;
    private final int[] railOrigin=new int[2];
    private float railOffset,gestureOffset,gestureWidth,gestureHeight,gestureWindowLeft,gestureWindowRight,gestureWindowEdgeY;
    private boolean animating,frameMoving;
    private long lastFrameNanos;
    private int animationFrames;
    private final StageMotion.Frame motionFrame=new StageMotion.Frame();
    private final Choreographer.FrameCallback animation=this::animateFrame;
    private final SceneDiagnosticsQueue sceneDiagnostics=BuildConfig.DEBUG
            ?new SceneDiagnosticsQueue(main::post,main::removeCallbacks,()->animating,this::writeSceneDiagnostics):null;
    private int logicalWidth,logicalHeight,density,nextId,lastSceneWidth,lastSceneHeight,lastSceneDensityDpi;
    private ScreenOnMode screenOnMode=ScreenOnMode.PRIMARY;
    private boolean ending,started,stopped,keepScreenOnApplied,switchingDefinition;
    private AppTarget[] initial;
    private AppTarget gestureApp;
    private AppWindow gestureWindow;
    private WorkspacePersistence persistence;
    private final CanvasBudget canvasBudget=new CanvasBudget();
    private WorkspaceDraft draft;
    private WorkspaceDefinition lastQueuedDraft;
    private cn.paperfly.workbench.model.ParallelLayoutPreferences lastQueuedParallelLayouts;
    private boolean pendingJointParallelCommit;
    private MenuPreferences lastQueuedMenuPreferences;
    private WindowPreferences windowPreferences=WindowPreferences.DEFAULT;
    private WorkspaceStyle style=WorkspaceStyle.DEFAULT;
    private StageLayout geometry;
    private boolean geometryDockVisible,geometryDockAutoHide;
    private final StageLayout.NormalScene normalScene=new StageLayout.NormalScene();
    private StageLayout normalCanvasGeometry,fullscreenCanvasGeometry,enlargedCanvasGeometry,enlargedFullscreenCanvasGeometry;
    private WorkspaceDefinition namingDefinition;
    private int namingCount=-1;
    private final java.util.Map<String,String> cardNames=new java.util.HashMap<>();
    private boolean saveErrorShown,externalPicker,layoutDirty,imagePicking,paused;
    private String pendingAppLockWindowId;
    private final WorkspaceBackground background=new WorkspaceBackground();
    private StageBackGesture backGesture;
    private StageRotationController rotationController;
    private int miniProgramDisplay=-1;
    private ParallelEdgeGesture parallelEdgeGesture;
    private float parallelEdgeProgress;
    private HostImeLayer imeLayer;
    private int imeRouteGeneration;
    private final boolean recoverPhoneIme=PhoneImeRecovery.supported(android.os.Build.VERSION.SDK_INT);
    private record PhoneImeTap(AppWindow target,int display,int input,int dialogs,int route,
                               long uptimeMs,long elapsedMs,long wallMs,boolean last,boolean hide) {
        long delay(){return hide?PhoneImeRecovery.HIDE_PROBE_DELAY_MS
                :(last?PhoneImeRecovery.FINAL_PROBE_MS:PhoneImeRecovery.PROBE_DELAY_MS);}
        PhoneImeTap finalCheck(){
            return new PhoneImeTap(target,display,input,dialogs,route,uptimeMs,elapsedMs,wallMs,true,false);
        }
    }
    private PhoneImeTap phoneImeTap,showingImeTap;
    private boolean dismissingExternalIme;
    private boolean retryLocalImeOnResume;
    private HostTouchLayer touchLayer;
    private List<android.graphics.Rect> appliedSceneExclusionRects=Collections.emptyList();
    private final int[] gestureExclusionOrigin=new int[2];
    private final StageRefreshRatePolicy refreshRatePolicy=new StageRefreshRatePolicy();
    private float appliedRefreshRate=-1f;
    private final Runnable relaxRefreshRate=()->syncHostRefreshRate(false);
    private boolean screenOffPaused,restartingFromStop;
    private ScreenOffPolicy screenOffCycle;
    private android.content.BroadcastReceiver screenOffUnlockReceiver;
    private final Runnable deferredScreenOffHandoff=()->{
        StagePresentation.DeferredUnlockAction action=StagePresentation.deferredUnlockAction(
                stopped,restartingFromStop,screenOffPaused,ending,isDeviceInteractive(),isKeyguardLocked());
        if(action==StagePresentation.DeferredUnlockAction.REARM_UNLOCK_LISTENER){
            registerScreenOffUnlockReceiver();
        }else if(action==StagePresentation.DeferredUnlockAction.HANDOFF_TO_BACKGROUND){
            screenOffPaused=false;
            if(rotationController!=null)rotationController.onStop(false,false);
            // A background handoff must not erase the service's temporary screen-off pauses.
            snapshotStageTasks();
        }
    };
    private final java.util.LinkedHashSet<String> pendingPackageChanges=new java.util.LinkedHashSet<>();
    private boolean pendingFullPackageRefresh;
    private int backRequests;
    private String activeDefaultIme="";
    private int activeImeGeneration;
    private int imeBannerDisplay = -1;
    private final ImeCanvasCompat.HeightNotice imeHeightNotice = new ImeCanvasCompat.HeightNotice();
    private java.util.Map<String,cn.paperfly.workbench.model.ImeWidthCompatChoice> imeWidthCompatOverrides=Collections.emptyMap();
    private final java.util.Set<String> runtimeOverflowImes=new java.util.HashSet<>();
    private android.database.ContentObserver defaultImeObserver;
    private boolean applyingImeCompatResize,applyingStyleLayout,pendingImeCompatResize;
    private final Runnable flushPendingImeCompat=this::flushPendingImeCompatResize;
    private boolean mirrorDisplaySupported=android.os.Build.VERSION.SDK_INT>=LiveMirrorPolicy.MIN_SDK;
    private int mirrorFailureCount;
    private boolean anyDisplayMirrorActive;

    // Only MainActivity can forward the helper's validated launcher to this private activity.
    private void receiveGestureEntry(Intent intent){
        String component=intent.getStringExtra(EXTRA_GESTURE_APP);
        intent.removeExtra(EXTRA_GESTURE_APP);
        gestureApp=component==null?null:new AppTarget(component);
        gestureWindow=null;
        if(gestureApp!=null&&appPanel!=null)appPanel.dismiss();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        receiveGestureEntry(intent);
        receiveNotificationIntent(intent);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        WorkbenchNotificationListener.clear();
        // A shortcut only belongs to a retained instance. Never attach a bridge or load a draft for it.
        if(WorkbenchNotificationListener.token(getIntent())!=null){
            WorkbenchNotificationListener.clearOrphans(this);
            notice("原工作台已结束，请点应用原通知");
            ending=true;
            finish();
            return;
        }
        active=new java.lang.ref.WeakReference<>(this);
        if(state==null){
            if((getIntent().getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0)
                receiveGestureEntry(getIntent());
            captureUriTokenFromIntent(getIntent());
        }else{
            String savedProcess=state.getString(STATE_SESSION_PROCESS_ID);
            // The system can move a member to the phone when the old display owner
            // dies. Keep the restored host in its own task until the user returns.
            paused=state.getBoolean(STATE_RECONNECTING);
            String savedMode=PROCESS_SESSION_ID.equals(savedProcess)?state.getString(STATE_SESSION_WORKSPACE_MODE):null;
            if(savedMode!=null){
                try{restoredSessionWorkspaceMode=WorkspaceMode.valueOf(savedMode);}
                catch(IllegalArgumentException ignored){restoredSessionWorkspaceMode=null;}
            }
        }
        // Keep a focused host for physical-display navigation; live apps retain input ownership.
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        persistence=WorkspacePersistence.get(this);
        localAppDpiPreferences=LocalAppDpiPreferences.get(this);
        localAppDpiPreferences.preload(()->{
            if(ending||externalStageActive())return;
            boolean updated=false;
            for(AppWindow w:windows){
                if(!w.removed&&!localAppDpiOverride(w.preferenceKey).isDefault()){
                    w.explicitDensityChange=true;
                    if(w.requested)w.reflowAfterOpen=true;
                    updated=true;
                }
            }
            if(updated){layoutDirty=true;relayout(false);}
        });
        railActivity.setSupported(PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT));
        metadataReader=new AppMetadataReader(this);
        rotationController=new StageRotationController(this);
        activeDefaultIme=readDefaultInputMethod();
        android.graphics.Rect bounds=WindowCompat.maximumWindowBounds(this);
        CanvasSize initialSize=CanvasSize.from(bounds.width(),bounds.height(),getResources().getDisplayMetrics().densityDpi);
        logicalWidth=initialSize.width;logicalHeight=initialSize.height;density=initialSize.density;
        touchSlop=android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        railGesture=new RailGesture(touchSlop);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setStatusBarContrastEnforced(false);getWindow().setNavigationBarContrastEnforced(false);
        getWindow().setNavigationBarDividerColor(Color.TRANSPARENT);
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        backdropHost=new InsetBackdropHost(this);
        backdropHost.setOnSceneLayoutSettled(this::onSceneBoundsSettled);
        backdropHost.setOnNormalInsetsChanged(localCutoutTopChanged->{
            normalScene.invalidate();
            if(presentation.immersive()){
                // In fullscreen a changed camera inset can move the header without resizing the scene.
                if(oneStepMode()&&localCutoutTopChanged)layoutDirty=true;
                geometry=null;
                scene.post(()->{
                    if(started&&!ending&&presentation.immersive()&&!fullscreenMotion.waitingForLayout()){
                        if(oneStepMode()&&layoutDirty)relayout();
                        else arrange(true);
                    }
                });
            }
        });
        scene=backdropHost.scene;scene.setClipChildren(false);
        backdropHost.scene.setMirrorActiveCheck(()->anyDisplayMirrorActive);
        portraitHint=new PortraitLayoutHint(this);
        scene.addView(portraitHint,new FrameLayout.LayoutParams(0,0));
        secureWindowBanner=new SecureWindowBanner(this);
        scene.addView(secureWindowBanner,new FrameLayout.LayoutParams(0,0));
        imeCompatBanner=new ImeCompatBanner(this);
        scene.addView(imeCompatBanner,new FrameLayout.LayoutParams(0,0));
        backdropHost.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                style.backgroundColors()));
        localRoot=new FrameLayout(this){
            @Override public android.view.PointerIcon onResolvePointerIcon(MotionEvent event,int index){
                android.view.PointerIcon icon=externalStageActive()?externalPresenter.companionPointerIcon(event):null;
                return icon!=null?icon:super.onResolvePointerIcon(event,index);
            }
        };
        entryStatus=new StageEntryStatus(localRoot,main);
        localRoot.addView(backdropHost,new FrameLayout.LayoutParams(-1,-1));
        setContentView(localRoot);
        externalPresenter=createExternalPresenter();
        externalPresenter.start();
        imeLayer=new HostImeLayer(this,()->{
            phoneImeTap=null;
            if(localBlackoutActive()){
                main.post(()->{
                    if(!ending&&!paused&&!stopped&&imeLayer!=null&&externalPresenter!=null
                            &&cn.paperfly.workbench.external.BlackoutWakeGesture.shouldDismissPhoneImeOnShown(
                                    localBlackoutActive(),imeLayer.rebinding(),externalStageActive(),
                                    phoneImeVisible(),externalPresenter.editingCompanionText())){
                        dismissExternalPhoneIme(true);
                    }
                });
            }
        });
        touchLayer=new HostTouchLayer(this,new HostTouchLayer.Target(){
            @Override public boolean dispatchTouch(MotionEvent event){return StageActivity.this.dispatchTouchEvent(event);}
            @Override public boolean dispatchGenericMotion(MotionEvent event){return StageActivity.this.dispatchGenericMotionEvent(event);}
            @Override public android.view.PointerIcon companionPointerIcon(MotionEvent event){
                return externalStageActive()?externalPresenter.companionPointerIcon(event):null;
            }
        });
        configureFullscreenWindow();
        WindowCompat.setSystemBarsAppearance(getWindow(),false,false);
        toolbar=new StageControls(this,this::handleFloatingHubAction,this::showFloatingHubEditor);
        toolbar.setVisibility(View.INVISIBLE);
        scene.addView(toolbar,new FrameLayout.LayoutParams(dp(190),dp(48),Gravity.TOP|Gravity.LEFT));
        topRailHandle=new TopRailHandle(this,()->showPrimaryWindowMenu(primary(),topRailHandle));
        topRailHandle.setVisibility(View.GONE);
        scene.addView(topRailHandle,new FrameLayout.LayoutParams(dp(TopRailHandle.TOUCH_WIDTH_DP),dp(TopRailHandle.TOUCH_HEIGHT_DP),Gravity.TOP|Gravity.LEFT));
        powerOverlay=new PowerOverlayView(this,this::showMemory);
        powerOverlay.setVisibility(View.GONE);
        scene.addView(powerOverlay,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT));
        addCard=new FrameLayout(this);
        addCardBackground=new GradientDrawable();addCardBackground.setColor(0x9616181d);addCardBackground.setCornerRadius(dp(18));
        addCardBackground.setStroke(Math.max(1,dp(1)),0x44ffffff,dp(6),dp(4));addCard.setBackground(addCardBackground);
        addBadge=new FrameLayout(this);addBadgeBackground=WorkbenchUi.shape(this,0x24ffffff,20);addBadge.setBackground(addBadgeBackground);
        addBadgeIcon=WorkbenchUi.icon(this,WorkbenchIcon.Kind.PLUS,WorkbenchUi.ACCENT);
        addBadge.addView(addBadgeIcon,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        addCard.addView(addBadge,new FrameLayout.LayoutParams(dp(38),dp(38),Gravity.CENTER));
        addCard.setContentDescription("添加应用卡片");addCard.setOnClickListener(v->pickApp());
        addCard.setOnTouchListener((v,e)->{handleRailTouch(null,e,true);return true;});
        addCard.setVisibility(View.INVISIBLE);
        scene.addView(addCard,atOrigin(dp(140),dp(100)));
        parallelDividers=new ParallelDividers(this,new ParallelDividers.Listener(){
            @Override public boolean insideKeyboard(float x,float y){
                AppWindow w=parallelFocus;
                if(w==null||!w.ready||w.removed||w.closing||w.bufferEdge!=0||!w.portraitImeKnown
                        ||!w.portraitImeVisible||!(w.imeInsetTop>0f&&w.imeInsetTop<1f))return false;
                float localX=x-w.getX(),localY=y-w.getY(),height=w.getHeight()*w.getScaleY();
                return localX>=0f&&localX<w.getWidth()*w.getScaleX()&&localY>=height*w.imeInsetTop&&localY<height;
            }
            public boolean begin(Axis axis){return beginParallelResize(axis);}
            public void move(Axis axis,float coordinate){previewParallelResize(axis,coordinate);}
            public void end(boolean commit){finishParallelResize(commit);}
            public void step(Axis axis,int direction){
                if(!resizing&&canResizeParallel()){
                    ParallelLayout current=parallelLayout(false);
                    float next=current.constrainedFraction(axis,parallelFraction(current.preset(),axis)+direction*.02f);
                    applyParallelFraction(current.preset(),axis,next,true);
                }
            }
            public void reset(Axis axis){
                if(resizing||!canResizeParallel())return;
                ParallelLayout current=parallelLayout(false);
                if(current.divider(axis)!=null)applyParallelFraction(current.preset(),axis,current.equalFraction(axis),true);
            }
        });
        scene.addView(parallelDividers,new FrameLayout.LayoutParams(-1,-1));
        floatingHub=new WorkbenchFloatingHub(this,new WorkbenchFloatingHub.Listener(){
            @Override public void onAction(FloatingHubConfig.Action action,View anchor){
                handleFloatingHubAction(action,anchor);
            }
            @Override public void onExpandInput(){
                expandHyperInput();
            }
            @Override public void onOpenEditor(View anchor){
                showFloatingHubEditor(anchor);
            }
            @Override public void onPositionChanged(boolean dockedRight,float verticalFraction){
                floatingHubConfig=floatingHubConfig.withPosition(dockedRight,verticalFraction);
                positionPowerOverlay();
                saveMenuPreferences();
                syncSystemGestureExclusion();
            }
            @Override public void onExpandedChanged(boolean expanded){
                if(!dockDragging&&linksCapsuleToFloatingDock()){
                    setFloatingControlsVisible(expanded);
                }
                syncFloatingHubAndDockBounds();
                syncSystemGestureExclusion();
            }
            @Override public void onBoundsChanged(){
                if(!fullscreenMotion.active())syncSystemGestureExclusion();
            }
            @Override public void onPillWidthChanged(){
                syncFloatingHubAndDockBounds();
                positionPowerOverlay();
            }
        });
        floatingHub.applyConfig(floatingHubConfig);
        floatingHub.setVisibility(View.GONE);
        scene.addView(floatingHub,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT));
        ribbon=new HyperRibbonModeController(scene,presentation,hyperSession,new HyperRibbonModeController.Host(){
            public void beginInteraction(){
                settlingRibbonPane=null;
                stopAnimation();
                for(AppWindow w:windows)w.cancelTouch();
            }
            public void syncWindows(){syncHyperSession();}
            public void tick(){hyperDividers.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);}
            public void preview(HyperRibbonSession.LayoutSnapshot snapshot){
                for(AppWindow w:windows){
                    StageLayout.Bounds b=snapshot.boundsOf(w.windowId);
                    if(b==null)continue;
                    w.x.snap(b.left);w.y.snap(b.top);w.width.snap(b.width());w.height.snap(b.height());
                }
                applyHyperFrame(snapshot);
            }
            public void setResizeOcclusion(boolean covered){
                // Only skip drawing under the opaque drag cards. Keep surfaces
                // attached and restore drawing before resize, cancellation or exit.
                for(AppWindow w:windows){
                    if(!covered||resizeVeil.covering(w.id))w.texture.setAlpha(covered?0f:1f);
                }
            }
            public void finishResize(String targetId,String fillId,boolean changed){
                settlingRibbonPane=targetId;
                if(changed){
                    // An exact snap draws synchronously in arrange(). Hand the active veil
                    // to the canvas request first, even when no spring needs to run.
                    liveReflow=true;
                    resizeHyperPanes(byWindowId(targetId),byWindowId(fillId));
                }
                arrange(true);
                if(changed){
                    refreshDock();
                    enqueueDeferredWindows();
                    syncRailActivity();
                }
                focusCurrent();
            }
            public void settle(){
                if(hyperSession.snapsToMainWindow()&&!hyperSession.enlarged()&&scene!=null&&scene.getWidth()>0){
                    String snapped=hyperSession.snapToNearestMainWindow(scene.getWidth(),hyperViewportHeight(),
                            stageDensity(),presentation.workspaceFullscreen());
                    AppWindow focused=byWindowId(snapped);
                    if(focused!=null)focusHyperWindow(focused,false);
                }
                validateScrollPair();
                enqueueDeferredWindows();
                // A pane the user stopped on need not wait for the touch idle timeout.
                // Never advance a launch for a window that just passed through the viewport.
                for(AppWindow w:windows){
                    if(w.load!=null&&!w.removed&&!w.closing&&isHyperWindowOnScreen(w.windowId)
                            &&loads.expediteVisible(w.load)){
                        scheduleLoads();
                        break;
                    }
                }
                resizeHyperRebalancedWindows();
                arrange(true);
                refreshDock();
                focusCurrent();
                syncRailActivity();
            }
        });
        registerModeController(ribbon);
        hyperDividers=new HyperRibbonDividers(this,ribbon,this::tapHyperDivider,this::revealHyperPeek,
                this::pickApp,this::hyperImeTouch);
        hyperDividers.setVisibility(View.GONE);
        scene.addView(hyperDividers,new FrameLayout.LayoutParams(-1,-1));
        resizeVeil=new ResizeVeilOverlay(this);
        resizeVeil.setTranslationZ(dp(23));
        scene.addView(resizeVeil,new FrameLayout.LayoutParams(-1,-1));
        parallelWindowControls=new ParallelWindowControls(this,parallelTiles,new ParallelWindowControls.Actions(){
            public void menu(String cardId,View anchor){showParallelTileMenu(cardId,anchor);}
            public void dragStart(String cardId,float rawX,float rawY){beginParallelTileDrag(cardId,rawX,rawY);}
            public void dragMove(float rawX,float rawY){moveParallelTileDrag(rawX,rawY);}
            public void dragEnd(float rawX,float rawY,boolean commit){endParallelTileDrag(rawX,rawY,commit);}
        });
        scene.addView(parallelWindowControls,new FrameLayout.LayoutParams(-1,-1));
        canvasController=new OpenCanvasModeController(scene,openCanvas,new OpenCanvasModeController.Host(){
            public void syncWindows(){syncOpenCanvas();}
            public void syncRefreshRate(){syncHostRefreshRate(false);}
            public StageLayout.Bounds beginPeek(int slot,OpenCanvasLayout target){
                stopAnimation();
                for(AppWindow item:windows){
                    if(openCanvasSlot(item)<0)continue;
                    float x=(float)item.x.value,y=(float)item.y.value;
                    StageLayout.Bounds from=new StageLayout.Bounds(x,y,x+(float)item.width.value,y+(float)item.height.value);
                    item.peekPath=new OpenCanvasPeekGesture.Path(from,windowTarget(item,null,target));
                }
                int slotCount=Math.min(OpenCanvasSession.MAX_VISIBLE,target.slotCount());
                for(int i=0;i<OpenCanvasSession.MAX_VISIBLE;i++){
                    if(i<slotCount&&openCanvas.isSlotEmpty(i)){
                        StageLayout.Bounds from=Float.isFinite(openCanvasLefts[i])
                                ?new StageLayout.Bounds(openCanvasLefts[i],openCanvasTops[i],openCanvasRights[i],openCanvasBottoms[i])
                                :target.screenBounds(i);
                        openCanvasEmptyPeek[i]=new OpenCanvasPeekGesture.Path(from,target.screenBounds(i));
                    }else{
                        openCanvasEmptyPeek[i]=null;
                    }
                }
                return new StageLayout.Bounds(openCanvasLefts[slot],openCanvasTops[slot],
                        openCanvasRights[slot],openCanvasBottoms[slot]);
            }
            public void preview(float progress,float rate){
                for(AppWindow item:windows){
                    if(item.peekPath!=null&&openCanvasSlot(item)>=0)
                        item.peekPath.apply(item.x,item.y,item.width,item.height,progress,rate);
                }
                for(int i=0;i<OpenCanvasSession.MAX_VISIBLE;i++){
                    if(openCanvasEmptyPeek[i]!=null){
                        openCanvasEmptyPeek[i].apply(openCanvasEmptyX[i],openCanvasEmptyY[i],
                                openCanvasEmptyW[i],openCanvasEmptyH[i],progress,rate);
                    }
                }
                applyOpenCanvasFrame();
            }
            public void endPeek(){
                for(AppWindow item:windows)item.peekPath=null;
                java.util.Arrays.fill(openCanvasEmptyPeek,null);
            }
            public void focusSlot(int slot){focusOpenCanvasSlot(slot,true);}
            public void arrange(){StageActivity.this.arrange(true);}
            public void claimPinch(){
                cancelOpenCanvasPeek();
                if(openCanvasOverlay!=null)openCanvasOverlay.cancelInteractions();
                for(AppWindow w:windows)w.cancelTouch();
            }
            public void setOverview(boolean overview){setOpenCanvasOverview(overview);}
        });
        registerModeController(canvasController);
        openCanvasOverlay=new OpenCanvasOverlay(this,new OpenCanvasOverlay.Actions(){
            public void openWindowMenu(String cardId,View anchor){showOpenCanvasWindowMenu(cardId,anchor);}
            public void onEmptySlotTap(int slot){pickAppForOpenCanvasSlot(slot);}
            public void selectOverviewSlot(int slot){selectOpenCanvasOverviewSlot(slot);}
            public void closeSlot(String cardId){closeParallelCard(cardId);}
            public void exitOverview(){setOpenCanvasOverview(false);}
            public void openLayoutPicker(View anchor){showOpenCanvasLayoutPicker(anchor);}
            public void onDividerTap(int dividerIndex,View anchor){
                showOpenCanvasDividerMenu(dividerIndex,anchor);
            }
            public void onDividerDragStart(int dividerIndex){
                stopAnimation();
                for(AppWindow w:windows)w.cancelTouch();
                openCanvasDragBase=canvasController.layout();
                syncHostRefreshRate(false);
            }
            public void onDividerDragMove(int dividerIndex,float localCoord){
                if(openCanvasDragBase==null)return;
                openCanvasDragBase.resolveDividerDragInto(dividerIndex,localCoord,openCanvasDragOutcome);
                for(AppWindow item:windows){
                    int slot=openCanvasSlot(item);
                    if(slot<0||slot>=openCanvasDragOutcome.count)continue;
                    StageLayout.Bounds b=openCanvasMemberBounds(item,
                            openCanvasDragOutcome.left[slot],openCanvasDragOutcome.top[slot],
                            openCanvasDragOutcome.right[slot],openCanvasDragOutcome.bottom[slot]);
                    item.x.snap(b.left);item.y.snap(b.top);item.width.snap(b.width());item.height.snap(b.height());
                }
                for(int i=0;i<openCanvasDragOutcome.count&&i<OpenCanvasSession.MAX_VISIBLE;i++){
                    if(openCanvas.isSlotEmpty(i)){
                        float l=openCanvasDragOutcome.left[i],t=openCanvasDragOutcome.top[i];
                        openCanvasEmptyX[i].snap(l);openCanvasEmptyY[i].snap(t);
                        openCanvasEmptyW[i].snap(openCanvasDragOutcome.right[i]-l);
                        openCanvasEmptyH[i].snap(openCanvasDragOutcome.bottom[i]-t);
                    }
                }
                openCanvasOverlay.setDragFeedback(dividerIndex,openCanvasDragOutcome.dividerCoord,
                        openCanvasDragOutcome.hintText,openCanvasDragOutcome.highlighted());
                applyOpenCanvasFrame();
            }
            public void onDividerDragEnd(int dividerIndex,float localCoord,boolean commit){
                OpenCanvasLayout base=openCanvasDragBase;
                openCanvasDragBase=null;
                syncHostRefreshRate(false);
                if(!commit||base==null||base!=canvasController.layout()){arrange(true);return;}
                base.resolveDividerDragInto(dividerIndex,localCoord,openCanvasDragOutcome);
                switch(openCanvasDragOutcome.action){
                    case EXPAND_SLOT:
                        setOpenCanvasSlotExpanded(openCanvasDragOutcome.targetSlot,true);
                        break;
                    case SHRINK_SLOT:
                        setOpenCanvasSlotExpanded(openCanvasDragOutcome.targetSlot,false);
                        break;
                    case FOCUS_SLOT:
                        focusOpenCanvasSlot(openCanvasDragOutcome.targetSlot,true);
                        break;
                    case SET_PAIR_POSITION:
                        if(openCanvas.setDividerPosition(openCanvasDragOutcome.pairPosition)){
                            if(openCanvas.expandedCount()>0){
                                scrollLink.clear();
                                activateOpenCanvasFocus();
                                focusCurrent();
                            }
                            liveReflow=true;layoutDirty=true;relayout(true);
                        }else{
                            arrange(true);
                        }
                        break;
                    case NONE:
                    default:
                        arrange(true);
                        break;
                }
            }
            public void onGrabberDragStart(int slot){
                stopAnimation();
                for(AppWindow w:windows)w.cancelTouch();
                openCanvasDragBase=canvasController.layout();
                openCanvasGrabberSlot=slot;
                syncHostRefreshRate(false);
            }
            public void onGrabberDragMove(int slot,float rawX,float rawY){
                if(openCanvasDragBase==null||openCanvasGrabberSlot!=slot)return;
                scene.getLocationOnScreen(controlLocation);
                float lx=rawX-controlLocation[0],ly=rawY-controlLocation[1];
                StageLayout.Bounds orig=openCanvasDragBase.screenBounds(slot);
                float dragW=orig.width()*0.66f,dragH=orig.height()*0.66f;
                float fl=lx-dragW/2f,ft=ly-dp(14);
                StageLayout.Bounds floating=new StageLayout.Bounds(fl,ft,fl+dragW,ft+dragH);
                for(AppWindow item:windows){
                    if(openCanvasSlot(item)!=slot)continue;
                    StageLayout.Bounds b=openCanvasMemberBounds(item,floating);
                    item.x.snap(b.left);item.y.snap(b.top);item.width.snap(b.width());item.height.snap(b.height());
                }
                int target=openCanvasDragBase.slotAt(lx,ly);
                if(target==slot)target=-1;
                String hint=null;
                if(target>=0){
                    String targetCardId=openCanvas.cardAtSlot(target);
                    if(targetCardId==null){
                        hint="松手移至空位";
                    }else{
                        syncCardNames();
                        String targetName=cardNames.getOrDefault(targetCardId,targetCardId);
                        hint="松手与「"+targetName+"」交换位置";
                    }
                }
                openCanvasOverlay.setGrabberDropTarget(target,hint);
                applyOpenCanvasFrame();
            }
            public void onGrabberDragEnd(int slot,float rawX,float rawY,boolean commit){
                OpenCanvasLayout base=openCanvasDragBase;
                openCanvasDragBase=null;
                openCanvasGrabberSlot=-1;
                syncHostRefreshRate(false);
                if(commit&&base!=null){
                    scene.getLocationOnScreen(controlLocation);
                    int target=base.slotAt(rawX-controlLocation[0],rawY-controlLocation[1]);
                    if(target>=0&&target!=slot&&openCanvas.swapSlots(slot,target)){
                        relayoutOpenCanvasSwap();
                        return;
                    }
                }
                arrange(true);
            }
        });
        scene.addView(openCanvasOverlay,new FrameLayout.LayoutParams(-1,-1));
        externalDisplay=new StageExternalDisplay(this);
        board=new SpatialCanvasController(this,spatial,new SpatialCanvasController.Host(){
            @Override public void sync(){syncSpatialWindows();}
            @Override public void drawWindows(){if(spatialMode()&&!ending)drawSpatialWindows();}
            @Override public void updateActivity(boolean settled){
                if(!spatialMode()||ending||paused||switchingDefinition)return;
                if(settled){
                    AppWindow focus=byWindowId(spatial.focusedId());
                    if(focus!=null&&spatial.isVisible(focus.windowId)&&!spatial.preview())focusSpatial(focus);
                    enqueueDeferredWindows(true);
                    if(board.navigating())keyboard.release(service,session);
                    focusCurrent();
                    refreshDock();
                    saveState();
                }
                syncRailActivity();
            }
            @Override public void select(String id){
                AppWindow w=byWindowId(id);
                if(w!=null)StageActivity.this.select(w);
            }
            @Override public boolean tiltBlocked(){
                if(resizing||dockDragging||screenOffPaused||externalStageActive()
                        ||(dockPopover!=null&&dockPopover.isShowing())
                        ||(transferController!=null&&transferController.isArmedOrActive())
                        ||WindowCompat.isImeVisible(localRoot.getRootWindowInsets()))return true;
                if(board.navigating()||spatial.preview())return false;
                // A tap may open a virtual display's keyboard. Give the existing 220 ms
                // IME probe time to arrive, then use only its cached result while typing.
                if(lastTouchUpAt!=0&&SystemClock.uptimeMillis()-lastTouchUpAt<350)return true;
                AppWindow focus=byWindowId(spatial.focusedId());
                return focus!=null&&focus.portraitImeVisible;
            }
            @Override public void windowMenu(String id){showSpatialWindowMenu(id);}
            @Override public void onMapBoundsChanged(){syncSystemGestureExclusion();positionPowerOverlay();}
        });
        scene.addView(board,new FrameLayout.LayoutParams(-1,-1));
        registerModeController(board);
        desktopController=new DesktopModeController(scene,desktop,new DesktopModeController.Host(){
            public void sync(){syncDesktopWindows();}
            public void select(String id){
                AppWindow w=byWindowId(id);
                if(desktopMode()&&w!=null&&!paused)StageActivity.this.select(w);
            }
            public void openShortcut(StageDock.Item item){
                if(!desktopMode()||ending||paused||switchingDefinition||!pinnedInDock(item.component))return;
                if(item.available)addApp(item.component);
                else notice("应用暂不可用");
            }
            public void taskMenu(String id,StageDock.Item shortcut,View anchor){
                if(!desktopMenuReady())return;
                AppWindow w=shortcut==null?byWindowId(id):null;
                DesktopSession.Window target=w==null?null:desktop.get(w.windowId);
                if(shortcut==null&&(dockCard(w)==null||target==null))return;
                String component=w==null?shortcut.component:w.component;
                boolean canOpenOnPhysical=w!=null&&PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)
                        &&w.display>0&&w.ready&&!w.removed&&!w.closing;
                boolean canPinToTaskbar=w==null||w.userId==0;
                List<DesktopTaskbarRightClick.TaskAction> spec=DesktopTaskbarRightClick.taskActions(
                        w!=null,shortcut!=null&&shortcut.available,
                        target!=null&&target.minimized,
                        target!=null&&target==desktop.front(),
                        target!=null&&target.maximized(),
                        target!=null&&desktop.pinned(target),
                        canOpenOnPhysical,canPinToTaskbar);
                List<DockPopover.Action> actions=new ArrayList<>(spec.size());
                for(DesktopTaskbarRightClick.TaskAction item:spec){
                    switch(item){
                        case OPEN_APP->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPS,item.label,false,
                                ()->openShortcut(shortcut)));
                        case RESTORE_WINDOW,BRING_TO_FRONT->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PC_DESKTOP,item.label,false,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->StageActivity.this.select(win))));
                        case MINIMIZE->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.COLLAPSE,item.label,false,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->{
                                    if(!deskWin.minimized){
                                        desktop.minimize(deskWin);
                                        commitDesktopChange(win.windowId,false);
                                    }
                                })));
                        case MAXIMIZE,RESTORE_SIZE->actions.add(new DockPopover.Action(
                                item==DesktopTaskbarRightClick.TaskAction.RESTORE_SIZE?WorkbenchIcon.Kind.RESET:WorkbenchIcon.Kind.FULLSCREEN,
                                item.label,false,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->{
                                    if(!deskWin.minimized){
                                        desktop.toggleMax(deskWin);
                                        rememberDesktopRatio(win,deskWin);
                                        commitDesktopChange(win.windowId,true);
                                    }
                                })));
                        case PIN_TOP,UNPIN_TOP->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PIN,item.label,false,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->{
                                    if(!deskWin.minimized){
                                        desktop.togglePin(deskWin);
                                        drawDesktopWindows();
                                        syncDisplayMirrors();
                                        refreshDock();
                                    }
                                })));
                        case NEW_WINDOW->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PLUS,item.label,false,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->newInstance(win))));
                        case OPEN_ON_PHYSICAL->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PHYSICAL_SCREEN,
                                getString(R.string.dock_open_on_physical),false,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->openOnPhysicalDisplay(win))));
                        case TOGGLE_TASKBAR_PIN->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CHECK,
                                desktopPinLabel(component),false,()->{
                                    if(desktopMenuReady())editDockPin(component);
                                }));
                        case CLOSE->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CLOSE,item.label,true,
                                ()->withDesktopTaskWindow(w.id,(win,deskWin)->remove(win))));
                    }
                }
                presentDockMenu(anchor,w==null?shortcut.name:w.name,w==null?shortcut.icon:w.badge.icon.getDrawable(),actions);
            }
            public void taskbarMenu(View anchor){showDesktopTaskbarMenu(anchor);}
            public void rememberRatio(DesktopSession.Window target){
                AppWindow w=byWindowId(target.id);
                if(w!=null&&desktop.get(target.id)==target)rememberDesktopRatio(w,target);
            }
            public void desktopMenu(DesktopSession.Window target,View anchor){
                AppWindow w=byWindowId(target.id);
                if(!desktopMode()||ending||paused||switchingDefinition||activeDialog!=null
                        ||w==null||w.removed||w.closing||target.minimized||desktop.get(target.id)!=target)return;
                if(desktop.front()!=target)StageActivity.this.select(w);
                java.util.function.BooleanSupplier validTarget=()->desktopMode()&&!ending&&!paused&&!stopped
                        &&!switchingDefinition&&!w.removed&&!w.closing&&!target.minimized
                        &&desktop.get(target.id)==target&&byWindowId(target.id)==w;
                desktopWindowMenu=WindowActionMenu.create(StageActivity.this,anchor,w.name,w.badge.icon.getDrawable(),
                        windowSpec(w,target.maximized(),desktop.pinned(target)),null,new WindowCommands(w){
                    public void toggleEnlarge(){desktop.toggleMax(target);commitDesktopChange(target.id,true);}
                    public boolean togglePin(){
                        desktop.togglePin(target);
                        drawDesktopWindows();syncDisplayMirrors();
                        return desktop.pinned(target);
                    }
                    public void minimize(){desktop.minimize(target);commitDesktopChange(target.id,false);}
                    public void reload(){reloadDesktop(w);}
                    public String desktopRatio(){
                        for(var preset:DesktopWindowMenu.Preset.values())if(preset.matches(target))return preset.label;
                        return "自动";
                    }
                    public void desktopRatios(WorkbenchDialog menu,LinearLayout group){
                        DesktopWindowMenu.ratios(menu,group,desktop,target,validTarget,
                                ()->rememberDesktopRatio(w,target),changed->commitDesktopChange(target.id,changed));
                    }
                },validTarget,buildWindowDpiControl(w));
                showWorkbenchDialog(desktopWindowMenu);
                desktopController.setWindowMenuOpen(true);
            }
            public void taskbarSelect(String id){
                if(!desktopMode()||ending||paused||switchingDefinition)return;
                AppWindow w=byWindowId(id);
                DesktopSession.Window target=desktop.get(id);
                if(w==null||target==null)return;
                if(!target.minimized&&target==desktop.front()){
                    desktop.minimize(target);
                    commitDesktopChange(id,false);
                }else{
                    StageActivity.this.select(w);
                }
            }
            public void preview(String id){
                if(!desktopMode()||ending)return;
                secureWindowBanner.hide();
                imeCompatBanner.hide();
                if(anyDisplayMirrorActive&&desktop.moving())syncDisplayMirrors();
                AppWindow w=byWindowId(id);
                if(w!=null){
                    positionDesktopWindow(w,desktop.get(id));
                    if(desktop.resizing(id)||desktopController.hasActiveVeil())syncResizeVeil();
                }
                if(!desktop.moving())syncDisplayMirrors();
            }
            public void changed(String id,boolean sizeChanged){commitDesktopChange(id,sizeChanged);}
            public void close(String id){
                AppWindow w=byWindowId(id);
                if(desktopMode()&&w!=null&&!ending&&!paused&&!switchingDefinition)remove(w);
            }
            public void arrange(){showDesktopSettings();}
            public void add(){pickApp();}
            public void startMenu(){showDesktopStart();}
            public void workspaceMenu(){
                if(desktopMode()&&!ending&&!paused&&!switchingDefinition)windowMenu();
            }
            public void showDesktop(){toggleDesktopShowDesktop();}
            public void openSystemPanel(DesktopModeController.PanelRequest request){
                if(!desktopMode()||ending||paused||stopped||switchingDefinition){
                    desktopController.releasePanelFocus();
                    return;
                }
                IWorkbenchService remote=service;
                if(remote==null){desktopController.releasePanelFocus();notice("请先激活工作台");return;}
                keyboard.release(remote,session);
                focusGate.invalidate();
                worker.execute(()->{
                    if(!request.claim())return;
                    try{
                        if(remote.expandSystemPanel(request.panel==DesktopModeController.SystemPanel.QUICK_SETTINGS,session))return;
                    }catch(android.os.RemoteException|RuntimeException unavailable){
                        android.util.Log.w("WorkbenchScene","System panel request failed",unavailable);
                    }
                    main.post(()->{
                        if(!desktopController.onPanelFailure(request))return;
                        if(!desktopMode()||ending||paused||stopped||switchingDefinition)return;
                        focusCurrent();
                        notice("无法打开"+request.panel.label+"，请从屏幕顶部下拉或重新激活工作台");
                    });
                });
            }
            public void onTrayToggle(View anchor){toggleDesktopTrayPopup(anchor);}
            public void onTrayBluetooth(){openBluetoothSettings();}
            public void onTrayScreenshot(){triggerDesktopTrayScreenshot();}
            public void onTrayCustomize(){showDesktopAppearance();}
            public void onTrayCollapseChanged(boolean collapsed){syncDesktopTrayMonitors();}
            public void onTrayVisibilityChanged(boolean visible){syncDesktopTrayMonitors();}
            public void onVeilSettled(){if(desktopMode()&&!ending)syncDisplayMirrors();}
        });
        registerModeController(desktopController);
        parallelEdgeGesture=new ParallelEdgeGesture(scene,()->setFloatingControlsVisible(true),this::previewParallelEdge);
        scene.setOnApplyWindowInsetsListener((v,insets)->{
            hostImeBottom=WindowCompat.isImeVisible(insets)?WindowCompat.imeInsets(insets).bottom:0;
            if(gestureBarHidden!=backdropHost.underGestureBar())syncSystemBars();
            positionRestore(insets);
            FrameLayout.LayoutParams margins=(FrameLayout.LayoutParams)v.getLayoutParams();
            parallelWindowControls.setTopCutout(insets.getDisplayCutout(),margins.leftMargin,margins.topMargin);
            if(oneStepMode())oneStepController.setHeaderCutout(externalStageActive()?null:insets.getDisplayCutout(),margins);
            if(desktopController!=null){
                if(externalStageActive())desktopController.setMaxTitleTopInsets(0,0);
                else{
                    android.graphics.Insets bars=WindowCompat.systemBarsAndCutoutInsetsIgnoringVisibility(insets);
                    android.graphics.Insets cutout=WindowCompat.displayCutoutInsetsIgnoringVisibility(insets);
                    desktopController.setMaxTitleTopInsets(cutout.top,bars.top);
                }
            }
            return insets;
        });
        scene.setOnTouchListener((v,e)->{
            if(floatingControlsMode()||railHidden()||oneStepMode())return false;
            AppWindow fallback=null;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                float x=e.getX(),y=e.getY();
                if(horizontalRail()){
                    if(x<railLeft()||x>railRight()||!layout().inHorizontalRail(y,dp(12)))return false;
                }else if((style.railRight?x<scene.getWidth()-railWidth()-dp(20):x>railWidth()+dp(20))||y<railTop()||y>railBottom())return false;
                fallback=sideWindowAt(x,y);
            }
            return handleRailTouch(fallback,e);
        });
        scene.setOnDragListener((v,event)->handleDockDrag(event));
        // Display size settings can change dp chrome and usable content without
        // changing a single pixel of the scene's outer bounds.
        scene.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(StageReenterPolicy.sceneChanged(or-ol,ob-ot,lastSceneDensityDpi,r-l,b-t,chromeDensityDpi)
                    ||(started&&layoutDirty&&!fullscreenMotion.waitingForLayout())){
                if(!started&&draft!=null&&service!=null&&backdropHost.isSceneReady()){relayout();connect();}
                else if(started&&externalStageActive())externalPresenter.onSceneResized();
                else if(started&&deferSceneRelayout())layoutDirty=true;
                else relayout();
            }
        });
        backGesture=new StageBackGesture(this,scene,this::backFromGesture,()->{cancelCornerDrag();for(AppWindow w:windows)w.cancelTouch();},
                ()->ending||resizing||externalPicker||hubTouchSequence||desktopController.gripPressed()||(spatialMode()&&board!=null&&board.holdingMap()),()->stylusGuard.active(SystemClock.uptimeMillis()),
                this::desktopMode,this::oneStepMode,event->{if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("last_back_event",event).apply();});
        BridgeState.add(bridgeListener);
        persistence.library(library->{
            if(ending||isFinishing()||isDestroyed())return;
            WorkspaceDefinition definition=library.current;
            savedWorkspaces=library.saved;
            scenes=library.scenes;
            portraitChoices=library.portraitChoices;
            displayProfiles=library.displayProfiles;
            imeWidthCompatOverrides=library.imeWidthCompat;
            try{draft=new WorkspaceDraft(definition);}catch(IllegalArgumentException error){configurationFailed(error.getMessage());return;}
            slots.bind(draft);lastQueuedDraft=definition;style=definition.style;initial=draft.targets();
            desktopController.setShortcutLayer(new DesktopShortcutLayer(this, library.desktopShortcuts,
                    this::showShortcutPicker, this::openDesktopShortcut, this::showWorkbenchDialog, this::notice,
                    this::showDesktopAppearance,this::desktopPinLabel,this::editDockPin));
            applyLoadedParallelLayouts(library.parallelLayouts);
            applyLoadedMenuPreferences(library.menuPreferences);
            applyWorkspaceBackground();
            relayout();connect();
        },this::configurationFailed);
        dockCatalog=new DockCatalog(this);
        dockPopover=new DockPopover(backdropHost.scene,()->{updateDockHold();updateSecureWindowBanner();syncDisplayMirrors();});
        railRadialMenu=new RailRadialMenu(backdropHost.scene,()->{applyFrame();updateDockHold();updateSecureWindowBanner();if(!railRadialMenu.isShowing())syncRailActivity();});
        dockFolders=new DockFolderEditor(this,()->draft.snapshot().options,this::updateOptions,
                this::showWorkbenchDialog,this::dockAppLabel,this::recentAppsForPicker);
        installDock(0);
        dockDragOverlay=new DockDragOverlay(this);
        scene.addView(dockDragOverlay,new FrameLayout.LayoutParams(-1,-1));
        oneStepController=new OneStepModeController(createOneStepHost());
        registerModeController(oneStepController);
        transferController=new TransferDragController(this,backdropHost.scene,createTransferSceneAdapter());
        transferController.setDeepPressConfig(deepPressDragConfig);
        transferController.setShelfListener(()->{if(oneStepController!=null)oneStepController.syncShelfCount();});
        refreshDock();
        cornerGrips=new StageCornerGrips(this,new CornerHost());
        scene.addView(cornerGrips,new FrameLayout.LayoutParams(-1,-1));
        splitDivider=new SplitDivider(this,new SplitDivider.Actions(){
            public void begin(WorkspaceCard card){
                liveReflow=false;
                splitCommitting=splitCommitting&&sameSplitPreview(card);
                splitPreview=card;
                for(AppWindow w:windows)w.cancelTouch();
                focusPicker();refreshDock();
            }
            public void preview(WorkspaceCard card,List<Float> weights){splitPreview=card.withSplit(weights,card.axis);arrange(false);}
            public void end(WorkspaceCard card,List<Float> weights,boolean commit){
                AppWindow w=primary();WorkspaceCard current=w==null?null:slots.card(w.id);
                if(commit&&current!=null&&current.id.equals(card.id)&&presentedSplit(current).weights.equals(card.weights)&&!weights.equals(card.weights)){
                    if(emphasis!=null&&emphasis.applies(current))emphasis=null;
                    slots.splitOptions(weights,card.axis);
                    splitCommitting=true;splitPreview=slots.card(w.id);
                    groupChanged();
                }else{
                    // A later canceled drag returns to the most recent saved split. It can
                    // still be using the last matched pixels while a static window catches up.
                    if(splitCommitting&&sameSplitPreview(current)){
                        splitPreview=current;
                        finishSplitPreview();
                    }else{
                        splitCommitting=false;splitPreview=null;
                    }
                    arrange(true);focusCurrent();
                }
                refreshDock();
            }
            public void releaseTap(){finishSplitPreview();}
            public void edit(WorkspaceCard card,int boundary,boolean horizontal,View anchor){splitWindowActions(card,boundary,horizontal,anchor);}
            public void swap(WorkspaceCard card,int boundary){swapSplitPair(card,boundary);}
            public void paneMenu(WorkspaceCard card,String windowId,View anchor){showSplitPaneMenu(card,windowId,anchor);}
            public String paneName(String windowId){
                AppWindow w=byWindowId(windowId);
                return w==null?"应用":w.name;
            }
        });
        scene.addView(splitDivider,new FrameLayout.LayoutParams(-1,-1));splitDivider.setVisibility(View.GONE);
        syncChromeDensity();
        touchGestures=new StageTouchGestures(getResources().getDisplayMetrics().density,touchSlop,ribbon,
                ()->hyperMode()&&!externalStageActive()&&!dockTouchSequence&&!dockDragging&&!hyperLift.active()
                        &&!resizing&&!fullscreenMotion.active()
                        &&(appPanel==null||!appPanel.isShowing())&&!transferController.isActiveOverlay(),
                ()->ending||paused||externalPicker||hubTouchSequence||dockPopover.isShowing()||railRadialMenu!=null&&railRadialMenu.isShowing()||activeDialog!=null&&activeDialog.isShowing()||stylusGuard.active(SystemClock.uptimeMillis()),
                ()->touchGesturesEnabled,
                ()->desktopMode()&&!desktop.moving()&&windowPreferences.enabled(Option.PC_FOUR_FINGER_BACK),
                ()->{for(AppWindow w:windows)w.cancelTouch();},
                command->{
            if(command==MultitouchGesture.NEXT)cycleWindow(false);
            else if(command==MultitouchGesture.PREVIOUS)cycleWindow(true);
            else if(command==MultitouchGesture.HOME)moveTaskToBack(true);
            else if(command==MultitouchGesture.BACK&&desktopMode()&&windowPreferences.enabled(Option.PC_FOUR_FINGER_BACK)){
                boolean externalIme=externalStageActive()&&localRoot!=null
                        &&WindowCompat.isImeVisible(localRoot.getRootWindowInsets(),localRoot);
                AppWindow target=inputTarget();
                boolean canBackWindow=target!=null&&!target.removed&&!target.closing&&target.ready&&!stageSurfaceBlocksInput(target)&&!railNeedsResume(target)&&service!=null;
                if(externalIme||canBackWindow){
                    if(scene!=null)scene.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    sendBack();
                }
            }
        });
        packageEvents=new PackageEvents(this,this::packageChanged);StageValidation.attach(this);ParityValidation.attach(this);TabletValidation.attach(this);SplitValidation.attach(this);DockValidation.attach(this);WindowCloseValidation.attach(this);RailMergeValidation.attach(this);
    }
    private boolean deferSceneRelayout(){
        return StageReenterPolicy.shouldDeferSceneRelayout(
                stopped,screenOffPaused,stageReclaimPending,stageReclaimRunning,
                stageSurfacesParked,stageSurfaceResumePending);
    }
    private void onSceneBoundsSettled(){
        if(ending)return;
        if(!started&&draft!=null&&service!=null&&backdropHost.isSceneReady()){relayout();connect();}
        else if(started&&layoutDirty&&(!deferSceneRelayout()||externalStageActive()))relayout();
    }
    private final Runnable startupTimeout=this::checkStartup;
    private void checkStartup(){
        if(started||ending||paused||stopped||isFinishing()||isDestroyed()||draft==null)return;
        if(BridgeState.service()!=null&&backdropHost.isSceneReady()){connect();return;}
        String message=BridgeState.service()==null?"工作台服务未连接，请在首页重新连接"
                :"工作台画面尚未就绪，请返回首页重试";
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();
        returnHome();
    }
    private boolean recoverInterruptedStage(){
        if(service==null||paused||stopped||switchingDefinition||externalPicker||screenOffPaused
                ||externalStageActive()||isChangingConfigurations()||!isDeviceInteractive()
                ||externalPresenter!=null&&externalPresenter.mayNeedGestureRecovery())return false;
        java.lang.ref.WeakReference<StageActivity> owner=new java.lang.ref.WeakReference<>(this);
        if(!cn.paperfly.workbench.activation.ShizukuActivation.recoverInterrupted(service.asBinder(),ok->{
            StageActivity stage=owner.get();
            if(stage!=null)stage.finishStageRecovery(ok);
        }))return false;
        // The dead process owned the displays. Save the session, retire its input and
        // surfaces, and never pass these display ids or its session token to a new helper.
        reconnectingStage=true;
        ending=true;
        syncTouchLayer();
        release();
        entryStatus.reconnecting();
        return true;
    }
    private void finishStageRecovery(boolean connected){
        if(!reconnectingStage||isFinishing()||isDestroyed())return;
        if(connected){
            // Rebuild in place. Never bring a background task to the foreground.
            recreate();
            return;
        }
        reconnectingStage=false;
        if(!paused&&!stopped&&isDeviceInteractive()){
            notice("Shizuku 连接中断，请返回首页重新激活");
        }
        finish();
    }
    private void connect(){
        if(ending||isFinishing()||isDestroyed())return;
        IWorkbenchService connected=BridgeState.service();
        if(started&&(connected==null||service==null||service.asBinder()!=connected.asBinder())){
            if(connected==null&&recoverInterruptedStage())return;
            String message=externalPresenter!=null&&externalPresenter.mayNeedGestureRecovery()
                    ?"连接中断，系统三指手势可能仍暂停，请用 USB 或无线调试重新激活以恢复"
                    :"连接已断开，请返回首页重新激活";
            Toast.makeText(this,message,Toast.LENGTH_LONG).show();
            leave();
            return;
        }
        // Before any window has launched, a helper handoff can briefly publish no Binder.
        // Bridge and scene listeners drive recovery. Never spin on the UI queue while waiting.
        if(!started){
            if(paused||stopped)return;
            if(draft!=null&&(connected==null||!backdropHost.isSceneReady())&&!main.hasCallbacks(startupTimeout)){
                if(!externalStageActive())entryStatus.awaitingScene();
                main.postDelayed(startupTimeout,5000);
            }
            if(connected==null){service=null;return;}
        }
        if(service!=connected){
            if(service==null||service.asBinder()!=connected.asBinder())externalPresenter.setServiceCanvasEdge(0);
            focusGate.invalidate();inputStatusVerified=false;liveSurfaceRefresh=null;
            mirrorDisplaySupported=android.os.Build.VERSION.SDK_INT>=LiveMirrorPolicy.MIN_SDK;
            mirrorFailureCount=0;
            releaseAllDisplayMirrors();
        }
        service=connected;
        if(draft==null)return;
        if(!started&&!backdropHost.isSceneReady())return;
        checkInputStatus();
        if(!started){
            main.removeCallbacks(startupTimeout);
            entryStatus.clear();
            started=true;restoring=true;
            if(externalStageActive())setExternalImeOnPhone(phoneKeyboardRequested(),false,false);
            lastSceneWidth=scene.getWidth();lastSceneHeight=scene.getHeight();lastSceneDensityDpi=stageDensityDpi();
            if(gestureApp!=null&&workspaceMode()==WorkspaceMode.STAGE){
                slots.preparePrimary(gestureApp);
                initial=draft.targets();
                gestureApp=null;
            }
            if(parallelMode())parallelTiles.beginRestore(draft.snapshot().options.parallelVisibleCards,
                    restoredParallelVisibleLimit(draft.snapshot().options.parallelVisibleCards));
            if(openCanvasMode()){
                List<String> ids=new ArrayList<>();
                for(WorkspaceCard card:draft.snapshot().cards)ids.add(card.id);
                openCanvas.restore(ids,draft.snapshot().options.openCanvas);
            }
            try{if(initial!=null)for(AppTarget c:initial)addTarget(c);}
            finally{restoring=false;initial=null;parallelTiles.finishRestore();}
            restoreSceneLayout();
            if(desktopMode()&&primary()!=null)desktop.raise(desktopWindow(primary()));
            applyGestureEntry();
            loadDockRecents();arrange(false);changed();
            WorkbenchUriDispatch.Pending pendingUri=peekPendingUriCommand();
            boolean suppressEmptyPicker=gestureApp!=null||(pendingUri!=null&&pendingUri.command.suppressesEmptyColdPicker());
            if(windows.isEmpty()&&!suppressEmptyPicker&&!desktopMode()&&!parallelMode())pickApp();
            main.post(this::consumePendingUriCommand);}
        flushPendingImeCompatResize();
    }
    // Reclaim can span several frames. Position the card before the first draw, but leave
    // display wake, retries and input focus to select() after the existing reclaim gate.
    private void prepareRetainedGestureLayout(){
        if(gestureApp==null||!started||ending||workspaceMode()!=WorkspaceMode.STAGE
                ||presentation.workspaceFullscreen()||stageSurfacesParked||resizing||splitPreview!=null)return;
        AppTarget member=slots.entryMember(gestureApp);
        AppWindow target=byWindowId(member.id);
        if(target==null)target=addTarget(member,true,false);
        else if(!target.ready||target.removed||target.closing||target.returningToSystem
                ||target.closeAfterOpen||cardHasStaleCanvas(target.id)||!slots.select(target.id))return;
        gestureApp=null;
        gestureWindow=target;
        if(target!=null)arrange(false);
    }
    // Use the normal wake/selection gates. Snap only if the new primary is already selected,
    // so the first scene doesn't animate in from the previous visit's card positions.
    private boolean applyGestureEntry(){
        if((gestureApp==null&&gestureWindow==null)||!started||paused||stopped||ending||switchingDefinition)return false;
        AppWindow target=gestureWindow;
        gestureWindow=null;
        if(gestureApp!=null){
            AppTarget member=slots.entryMember(gestureApp);
            gestureApp=null;
            target=byWindowId(member.id);
            if(target==null){
                if(parallelMode()&&parallelTiles.allPinned()){
                    notice("所有格位已固定，请点窗口顶部取消固定");
                    return false;
                }
                target=addTarget(member,workspaceMode()==WorkspaceMode.STAGE,false);
            }
        }
        if(target==null||target.removed||target.closing)return false;
        select(target);
        if(workspaceMode()!=WorkspaceMode.STAGE||!slots.primaryCard(target.id))return false;
        if(target.ready&&slots.card(target.id).apps.size()>1)ensureCardLoading(target,true);
        // Fullscreen adapts only the settled primary canvas after the usual swap motion.
        return !presentation.workspaceFullscreen();
    }
    private void addApp(String component){
        addApp(component,0,null);
    }
    private void addApp(String component,String targetCardId){
        addApp(component,0,targetCardId);
    }
    private void addApp(String component,int userId,String targetCardId){
        addApp(component,userId,targetCardId,-1);
    }
    private void addApp(String component,int userId,String targetCardId,int insertAt){
        AppTarget requested=new AppTarget(component,userId);
        for(AppWindow w:windows)if(w.userId==userId&&w.packageName.equals(requested.packageName)){selectFromPicker(w,targetCardId);return;}
        if(parallelMode()){
            restoreParallelGrid();
            if(targetCardId==null&&parallelTiles.needsReplacementTarget(null)){
                chooseParallelSlot(dockAppLabel(component),target->addApp(component,userId,target));return;
            }
            if(parallelTiles.pinned(targetCardId)){notice("请先取消固定此格");return;}
        }
        if(openCanvasMode()&&targetCardId==null&&openCanvas.size()>=OpenCanvasSession.MAX_VISIBLE){
            showOpenCanvasSlotPicker(null,component,userId);return;
        }
        if(targetCardId!=null&&(parallelMode()&&parallelTiles.indexOf(targetCardId)<0
                ||openCanvasMode()&&openCanvas.indexOf(targetCardId)<0))return;
        // Only Stage promotes the loading card immediately. One Step commits via select() after open.
        AppWindow added=addTarget(requested,workspaceMode()==WorkspaceMode.STAGE,targetCardId!=null,insertAt);
        if(added!=null)selectFromPicker(added,targetCardId);
    }
    private int hyperInsertIndexAfter(String anchorWindowId){
        if(!hyperMode()||anchorWindowId==null)return -1;
        syncHyperSession();
        int idx=hyperSession.order().indexOf(anchorWindowId);
        return idx>=0?idx+1:-1;
    }
    private void selectAfterHyperWindow(AppWindow w,String anchorWindowId){
        if(w==null)return;
        if(hyperMode()&&anchorWindowId!=null&&!w.windowId.equals(anchorWindowId)){
            syncHyperSession();
            if(hyperSession.moveAfter(w.windowId,anchorWindowId))changed();
        }
        selectFromPicker(w,null);
    }
    private void addAppAfterHyperWindow(String component,int userId,String anchorWindowId){
        if(!hyperMode()||anchorWindowId==null){addApp(component,userId,null);return;}
        AppTarget requested=new AppTarget(component,userId);
        for(AppWindow existing:windows){
            if(existing.userId==userId&&existing.packageName.equals(requested.packageName)){
                selectAfterHyperWindow(existing,anchorWindowId);
                return;
            }
        }
        addApp(component,userId,null,hyperInsertIndexAfter(anchorWindowId));
    }
    private void pickParallelSlot(int slot){
        if(!parallelMode()||ending||resizing||dockDragging||!parallelTiles.vacant(slot))return;
        if(parallelLayout(false).emptyIndex(slot)>=0)pickApp(null,null,null,slot);
    }
    private void addAppForParallelSlot(String component,int userId,int slot){
        if(!parallelTiles.vacant(slot))return;
        AppTarget requested=new AppTarget(component,userId);
        for(AppWindow w:windows)if(w.userId==userId&&w.packageName.equals(requested.packageName)){
            selectForParallelSlot(w,slot);
            return;
        }
        AppWindow added=addTarget(requested,false,false,slot);
        if(added!=null)selectFromPicker(added,null);
    }
    private void selectForParallelSlot(AppWindow w,int slot){
        WorkspaceCard card=slots.card(w.id);
        if(card==null||!parallelTiles.vacant(slot))return;
        if(parallelTiles.pinned(card.id)){notice("请先取消固定此格");return;}
        requestParallelSelection(w,parallelTiles.planDrop(card.id,ParallelSession.emptyTarget(slot)),false,null);
    }
    private void addAppForOpenCanvasSlot(String component,int userId,int targetSlot){
        if(!openCanvasMode()||targetSlot<0||targetSlot>=openCanvas.displaySlotCount()){
            addApp(component,userId,null);return;
        }
        AppTarget requested=new AppTarget(component,userId);
        for(AppWindow w:windows){
            if(w.userId==userId&&w.packageName.equals(requested.packageName)){
                selectOpenCanvasWindowToSlot(w,targetSlot);return;
            }
        }
        AppWindow added=addTarget(requested,false,true,-1);
        if(added!=null)selectOpenCanvasWindowToSlot(added,targetSlot);
    }
    private void addAppsBatch(List<AppTarget> targets){
        addAppsBatch(targets,null,-1);
    }
    private void addAppsBatch(List<AppTarget> targets,String hyperInsertAfterId){
        addAppsBatch(targets,hyperInsertAfterId,-1);
    }
    private void addAppsBatch(List<AppTarget> targets,String hyperInsertAfterId,int targetSlot){
        if(ending||targets==null||targets.isEmpty())return;
        if(targets.size()==1){
            AppTarget single=targets.get(0);
            if(hyperInsertAfterId!=null&&hyperMode())addAppAfterHyperWindow(single.component,single.userId,hyperInsertAfterId);
            else if(targetSlot>=0&&parallelMode())addAppForParallelSlot(single.component,single.userId,targetSlot);
            else if(targetSlot>=0&&openCanvasMode())addAppForOpenCanvasSlot(single.component,single.userId,targetSlot);
            else addApp(single.component,single.userId,null);
            return;
        }
        AppWindow firstAdded=null;
        List<AppWindow> createdWindows=new ArrayList<>();
        List<String> createdIds=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(AppWindow w:windows)seen.add(w.userId+":"+w.packageName);
        restoring=true;
        try{
            for(AppTarget target:targets){
                if(target==null)continue;
                String pkgKey=target.userId+":"+target.packageName;
                if(!seen.add(pkgKey))continue;
                boolean deferForOpenCanvas=openCanvasMode()&&targetSlot>=0;
                AppWindow created=addTarget(new AppTarget(target.component,target.userId),false,deferForOpenCanvas,parallelMode()&&firstAdded==null?targetSlot:-1);
                if(created!=null){
                    createdWindows.add(created);
                    createdIds.add(created.windowId);
                    if(firstAdded==null)firstAdded=created;
                }
            }
            if(firstAdded!=null&&workspaceMode()==WorkspaceMode.STAGE){
                slots.select(firstAdded.id);
            }
        }finally{
            restoring=false;
        }
        if(hyperMode()&&hyperInsertAfterId!=null&&!createdIds.isEmpty()){
            syncHyperSession();
            String anchor=hyperInsertAfterId;
            for(String id:createdIds){
                hyperSession.moveAfter(id,anchor);
                anchor=id;
            }
            if(scene!=null&&scene.getWidth()>0){
                hyperSession.scrollToReveal(firstAdded.windowId,scene.getWidth(),hyperViewportHeight(),
                        stageDensity(),presentation.workspaceFullscreen());
            }
        }
        if(openCanvasMode()&&targetSlot>=0&&!createdWindows.isEmpty()){
            syncOpenCanvas();
            for(int i=0;i<createdWindows.size();i++){
                WorkspaceCard card=slots.card(createdWindows.get(i).id);
                if(card==null)continue;
                int existing=openCanvas.indexOf(card.id);
                if(i==0&&targetSlot<openCanvas.displaySlotCount()
                        &&(openCanvas.isSlotEmpty(targetSlot)||existing==targetSlot)){
                    openCanvas.placeInSlot(card.id,targetSlot);
                }else if(existing<0){
                    int empty=openCanvas.firstEmptySlot();
                    if(empty>=0)openCanvas.placeInSlot(card.id,empty);
                }
            }
            WorkspaceCard firstCard=slots.card(firstAdded.id);
            if(firstCard!=null)openCanvas.focusCard(firstCard.id);
            layoutDirty=true;
        }
        arrange(true);
        changed();
        if(firstAdded==null)return;
        if(parallelMode()){
            WorkspaceCard card=slots.card(firstAdded.id);
            if(card!=null&&!parallelTiles.needsReplacementTarget(card.id)){
                selectFromPicker(firstAdded,null);
            }else{
                scheduleLoads();
                syncRailActivity();
            }
        }else if(openCanvasMode()){
            WorkspaceCard card=slots.card(firstAdded.id);
            if(card!=null&&openCanvas.indexOf(card.id)>=0){
                selectOpenCanvasWindow(firstAdded,null);
            }else if(card!=null&&!openCanvas.needsReplacementTarget(card.id)){
                selectFromPicker(firstAdded,null);
            }else{
                scheduleLoads();
                syncRailActivity();
            }
        }else{
            selectFromPicker(firstAdded,null);
        }
    }
    private void openCombinationFromPicker(WorkspaceDefinition definition){
        if(ending||switchingDefinition||definition==null)return;
        activateCombination(definition.id,this::applyDefinition,this::saveFailed);
    }
    private void activateCombination(String id,java.util.function.Consumer<WorkspaceDefinition> done,
                                     java.util.function.Consumer<String> failed){
        pendingCombinationActivations++;
        persistence.activate(id,definition->{
            pendingCombinationActivations--;
            done.accept(definition);
        },message->{
            pendingCombinationActivations--;
            failed.accept(message);
        });
    }
    private void selectFromPicker(AppWindow w,String targetCardId){
        if(parallelMode()){
            WorkspaceCard card=slots.card(w.id);
            if(card==null)return;
            if(parallelTiles.indexOf(card.id)<0)restoreParallelGrid();
            if(targetCardId==null&&parallelTiles.needsReplacementTarget(card.id)){
                chooseParallelSlot(cardName(w),target->selectFromPicker(w,target));return;
            }
            if(parallelTiles.pinned(card.id))targetCardId=null;
            CardPlacement placement=targetCardId==null?parallelTiles.select(card.id,null):parallelTiles.replace(card.id,targetCardId);
            requestParallelSelection(w,placement,false,null);
        }else if(openCanvasMode()){
            WorkspaceCard card=slots.card(w.id);
            if(targetCardId==null&&card!=null&&openCanvas.needsReplacementTarget(card.id)){
                showOpenCanvasSlotPicker(w,null);return;
            }
            selectOpenCanvasWindow(w,targetCardId);
        }
        else select(w);
    }
    private void chooseParallelSlot(String incoming,java.util.function.Consumer<String> onChosen){
        if(parallelTiles.allPinned()){
            setParallelControlsVisible(true);
            notice("所有格位已固定，请点窗口顶部取消固定");
            return;
        }
        String automatic=parallelTiles.rotationTarget();
        if(automatic!=null){onChosen.accept(automatic);return;}
        setParallelControlsVisible(false);
        parallelWindowControls.startSlotPick(incoming,target->{
            previewParallelEdge(0);
            if(parallelMode()&&parallelTiles.indexOf(target)>=0&&!parallelTiles.pinned(target))onChosen.accept(target);
        },()->previewParallelEdge(0));
        previewParallelEdge(0);
    }
    private AppWindow parallelWindowForCard(String cardId){
        for(AppWindow w:windows){WorkspaceCard c=slots.card(w.id);if(c!=null&&c.id.equals(cardId))return w;}
        return null;
    }
    private WindowActionSpec windowSpec(AppWindow w,boolean enlarged,boolean pinned){
        WorkspaceCard card=slots.card(w.id);
        return new WindowActionSpec(workspaceMode(),enlarged,isWindowKeptActive(w),
                PlatformCapabilities.supportsRailPause(Build.VERSION.SDK_INT),
                PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)&&w.display>0&&w.ready,
                pinned,card!=null&&card.apps.size()>1,slots.directedTarget(w.id)==w.id,w.region!=null);
    }
    private abstract class WindowCommands implements WindowActionMenu.Callbacks {
        private final AppWindow target;
        private final WorkspaceMode mode=workspaceMode();
        WindowCommands(AppWindow target){this.target=target;}
        boolean valid(){return mode==workspaceMode()&&!ending&&!paused&&!stopped&&!switchingDefinition
                &&!target.removed&&!target.closing&&byWindowId(target.windowId)==target;}
        public boolean toggleBackgroundActivity(){return valid()&&toggleWindowKeepActive(target);}
        public boolean requiresNativeCanvas(){return WindowCanvasPolicy.requiresNativeCanvas(Build.MANUFACTURER,target.component);}
        public AppDisplayProfile.Mode displayMode(){return target.displayProfile.mode;}
        public void setDisplayMode(AppDisplayProfile.Mode next){
            if(valid())saveDisplayProfile(target.packageName,target.displayProfile.withMode(next),target);
        }
        public void openOnPhysical(){openOnPhysicalDisplay(target);}
        public void replaceTile(){pickApp(null,target);}
        public void closeWindow(){remove(target);}
        public void merge(){editGroup();}
    }
    private void showParallelTileMenu(String cardId,View anchor){
        AppWindow focused=inputTarget();
        WorkspaceCard focusedCard=focused==null?null:slots.card(focused.id);
        AppWindow w=focusedCard!=null&&focusedCard.id.equals(cardId)?focused:parallelWindowForCard(cardId);
        if(w==null)return;
        boolean pinned=parallelTiles.pinned(cardId);
        boolean enlarged=parallelTiles.enlarged();
        boolean multi=parallelTiles.size()>=2;
        AppWindow peer=multi&&parallelTiles.size()==2?otherTile(cardId,parallelTiles.visibleCardIds()):null;
        boolean canScroll=peer!=null&&scrollNeighbors(w,peer);
        WorkbenchDialog d=WindowActionMenu.create(this,anchor,w.name,w.badge.icon.getDrawable(),
                windowSpec(w,enlarged,pinned),null,new WindowCommands(w){
            public void toggleEnlarge(){
                if(enlarged)restoreParallelGrid(); else enlargeParallelCard(cardId);
            }
            public boolean togglePin(){
                if(valid()&&parallelTiles.setPinned(cardId,!parallelTiles.pinned(cardId))){
                    cancelParallelSelection();
                    applyParallelFrame();
                }
                return parallelTiles.pinned(cardId);
            }
            public void replaceTile(){if(!parallelTiles.pinned(cardId))pickApp(cardId);}
            public PairSync sync(){return canScroll?scrollLink.mode(w,peer):null;}
            public void toggleSync(PairSync action,Runnable done){toggleScrollPair(w,peer,action,done);}
        },()->canAdaptParallelWindow(w)&&!w.removed,buildWindowDpiControl(w));
        windowActionMenu=d;
        showWorkbenchDialog(d);
    }
    private boolean canAdaptParallelWindow(AppWindow w){
        return parallelMode()&&!ending&&!paused&&!stopped&&!switchingDefinition&&!w.closing&&byWindowId(w.windowId)==w;
    }
    private void enlargeParallelCard(String cardId){
        if(!parallelMode()||ending||paused||switchingDefinition||dockDragging||parallelResizeAxis!=null)return;
        AppWindow before=inputTarget();
        WorkspaceCard current=before==null?null:slots.card(before.id);
        AppWindow target=current!=null&&current.id.equals(cardId)?before:parallelWindowForCard(cardId);
        if(!parallelInputReady(target)||!parallelTiles.enlarge(cardId,before==null?-1:before.id))return;
        cancelParallelSelection();
        focusParallelWindow(target);
        applyTemporaryLayout(true);
    }
    private void restoreParallelGrid(){
        if(!parallelMode()||!parallelTiles.enlarged())return;
        AppWindow before=byId(parallelTiles.restore());
        if(parallelInputReady(before))focusParallelWindow(before);
        applyTemporaryLayout(false);
    }
    private void restoreTemporaryLayout(){
        if(ending||paused||switchingDefinition||dockDragging)return;
        if(parallelMode())restoreParallelGrid();
        else if(spatialMode()){
            board.restoreView();
            previewParallelEdge(0);
        }
        else if(hyperMode()){
            boolean typing=hyperSession.expandedForInput();
            if(!ribbon.restoreLayout())return;
            cancelHyperDrag();
            focusHyperWindow(byWindowId(hyperSession.focusedWindowId()),false);
            applyTemporaryLayout(false,typing);
        }else if(openCanvasMode()){
            AppWindow before=byWindowId(openCanvas.returnMember());
            if(!openCanvas.restoreExpansion())return;
            cancelOpenCanvasPeek();
            if(openCanvasInputReady(before)&&openCanvasSlot(before)==openCanvas.focusedSlot())
                focusOpenCanvasWindow(before);
            else activateOpenCanvasFocus();
            applyTemporaryLayout(false);
        }
    }
    private void applyTemporaryLayout(boolean enlarging){
        applyTemporaryLayout(enlarging,false);
    }
    private void applyTemporaryLayout(boolean enlarging,boolean typing){
        scrollLink.clear();
        for(AppWindow window:windows)window.cancelTouch();
        if(parallelMode()){
            applyParallelMenuLayout();
            focusCurrent();
            return;
        }
        if(enlarging)setFloatingControlsVisible(false);
        if(hyperMode()){
            typingResizeWindow=typing?hyperSession.focusedWindowId():null;
            beginRibbonRebalance();
        }
        liveReflow=true;layoutDirty=true;relayout(true);focusCurrent();
    }
    private void beginParallelTileDrag(String cardId,float rawX,float rawY){
        AppWindow w=parallelWindowForCard(cardId);
        if(w==null||!parallelMode()||parallelTiles.pinned(cardId)||parallelTiles.enlarged()||resizing||scene.getWidth()==0)return;
        for(AppWindow item:windows)item.cancelTouch();
        ParallelLayout geometry=parallelLayout(false);
        StageLayout.Bounds origin=windowTarget(w,geometry);
        if(origin==null)return;
        // A pinned handle also starts drags with the Dock collapsed and mirrors active.
        deactivateAllDisplayMirrors();
        parallelDragWindow=w;
        parallelDragCardId=cardId;
        parallelDragStartX=rawX;
        parallelDragStartY=rawY;
        parallelDragOrigin=origin;
        parallelDropSourceId=cardId;
        dockDragging=true;
        if(presentation.parallelControlsVisible())setParallelControlsVisible(false);
        else previewParallelEdge(0);
        w.setTranslationZ(dp(52));
        w.setAlpha(.94f);
        moveParallelTileDrag(rawX,rawY);
    }
    private void moveParallelTileDrag(float rawX,float rawY){
        AppWindow w=parallelDragWindow;
        if(w==null||parallelDragOrigin==null)return;
        float scale=.92f;
        float scaledW=parallelDragOrigin.width()*scale,scaledH=parallelDragOrigin.height()*scale;
        float insetX=(parallelDragOrigin.width()-scaledW)/2f,insetY=(parallelDragOrigin.height()-scaledH)/2f;
        float dx=rawX-parallelDragStartX,dy=rawY-parallelDragStartY;
        w.x.snap(parallelDragOrigin.left+insetX+dx);
        w.y.snap(parallelDragOrigin.top+insetY+dy);
        w.width.snap(scaledW);
        w.height.snap(scaledH);
        applyParallelWindowPose(w);
        scene.getLocationOnScreen(controlLocation);
        float sx=rawX-controlLocation[0],sy=rawY-controlLocation[1];
        String target=parallelDropCardAt(sx,sy);
        if(target!=null&&target.equals(parallelDragCardId))target=null;
        setParallelDropTarget(target);
    }
    private void endParallelTileDrag(float rawX,float rawY,boolean commit){
        AppWindow w=parallelDragWindow;
        String sourceCardId=parallelDragCardId;
        String destination=parallelDropTarget;
        parallelDragCardId=null;
        parallelDragOrigin=null;
        parallelDropSourceId=null;
        dockDragging=false;
        activeDockDragItem=null;
        if(dock!=null)dock.setDragHidden(false);
        if(dockDragOverlay!=null)dockDragOverlay.clearImmediate();
        // Reset the drop preview while the dragged tile is still excluded from layout.
        setParallelDropTarget(null);
        parallelDragWindow=null;
        if(w!=null)w.setAlpha(1f);
        previewParallelEdge(0);
        if(commit&&sourceCardId!=null&&destination!=null&&!destination.equals(sourceCardId)
                &&parallelTiles.place(sourceCardId,destination)){
            syncParallelVisibleToDraft();
            queueWorkspaceSave();
            liveReflow=true;
            layoutDirty=true;
            relayout(true);
            return;
        }
        arrange(true);
    }
    private List<String> visibleCardNames(List<String> ids){
        if(ids.isEmpty())return Collections.emptyList();
        syncCardNames();
        if(ids!=namedSlotIds){
            List<String> names=new ArrayList<>(ids.size());
            for(int i=0;i<ids.size();i++)names.add(cardNames.getOrDefault(ids.get(i),ids.get(i)));
            namedSlotIds=ids;
            slotNames=names;
        }
        return slotNames;
    }
    private void showOpenCanvasSlotPicker(AppWindow existing,String component){
        showOpenCanvasSlotPicker(existing,component,0);
    }
    private void showOpenCanvasSlotPicker(AppWindow existing,String component,int userId){
        String incoming=existing!=null?cardName(existing):dockAppLabel(component);
        chooseOpenCanvasSlot(incoming,target->{
            if(existing!=null)selectOpenCanvasWindow(existing,target);
            else addApp(component,userId,target);
        });
    }
    private void chooseOpenCanvasSlot(String incoming,java.util.function.Consumer<String> onChosen){
        setFloatingControlsVisible(false);
        openCanvasOverviewBeforePick=openCanvas.isOverview();
        if(!openCanvas.isOverview()&&openCanvas.size()>=2){
            openCanvas.setOverview(true);
            arrange(true);
        }
        openCanvasOverlay.startSlotPick(incoming,target->{
            openCanvas.setOverview(false);
            previewParallelEdge(0);
            if(openCanvasMode()&&openCanvas.indexOf(target)>=0)onChosen.accept(target);
        },()->{
            if(!openCanvasOverviewBeforePick&&openCanvas.isOverview()){
                openCanvas.setOverview(false);
                arrange(true);
            }
            previewParallelEdge(0);
        });
        previewParallelEdge(0);
    }
    private void showOpenCanvasWindowMenu(String cardId,View anchor){
        AppWindow w=parallelWindowForCard(cardId);if(w==null)return;
        int slot=openCanvas.indexOf(cardId);
        boolean multi=openCanvas.size()>=2&&slot>=0;
        boolean inTrio=openCanvas.isPanoramicTrio();
        boolean restores=openCanvas.restoresExpansion(cardId);
        boolean phoneGrid=openCanvas.isPhoneGrid(isOpenCanvasCompactPhone());
        boolean canShrinkNonTrio=!inTrio&&multi&&!phoneGrid&&openCanvas.isExpanded(slot);
        boolean canEnlarge=!inTrio&&multi&&!canShrinkNonTrio;
        boolean enlarged=restores||canShrinkNonTrio;
        float fraction=openCanvas.isExpanded(slot)?1f:openCanvas.size()!=2?.5f:
                slot==0?openCanvas.pair().split():1f-openCanvas.pair().split();
        var width=new WindowActionMenu.Width(fraction,slot>0,slot+1<openCanvas.size(),false,openCanvas.size()==2);
        WorkbenchDialog d=WindowActionMenu.create(this,anchor,w.name,w.badge.icon.getDrawable(),
                windowSpec(w,enlarged,false),width,new WindowCommands(w){
            public void toggleEnlarge(){
                if(restores)restoreTemporaryLayout();
                else if(canShrinkNonTrio)setOpenCanvasSlotExpanded(slot,false);
                else if(canEnlarge)enlargeOpenCanvasWindow(cardId);
                else setOpenCanvasSlotExpanded(slot,true);
            }
            public void setWidth(float value){
                if(openCanvas.size()==2&&openCanvas.setDividerPosition(slot==0?value:1f-value)){
                    activateOpenCanvasFocus();
                    applyOpenCanvasArrangement(true,false);
                }else if(openCanvas.size()!=2)setOpenCanvasSlotExpanded(slot,value>.5f);
            }
            public void move(int delta){
                if(openCanvas.swapSlots(slot,slot+delta))relayoutOpenCanvasSwap();
            }
            public void replaceTile(){pickApp(cardId);}
        },()->openCanvasMode()&&!ending&&!paused&&!stopped&&!switchingDefinition&&openCanvas.indexOf(cardId)==slot
                &&!w.removed&&!w.closing&&byWindowId(w.windowId)==w,buildWindowDpiControl(w));
        windowActionMenu=d;
        showWorkbenchDialog(d);
    }
    private AppWindow addTarget(AppTarget target){return addTarget(target,false,false);}
    private AppWindow addTarget(AppTarget target,boolean selectAsPrimary,boolean deferPlacement){
        return addTarget(target,selectAsPrimary,deferPlacement,-1);
    }
    private AppWindow addTarget(AppTarget target,boolean selectAsPrimary,boolean deferPlacement,int insertAt){
        String component=target.component;
        ComponentName name=ComponentName.unflattenFromString(component);if(name==null||name.getPackageName().equals(getPackageName())||TaskTerminationPolicy.isProtectedWorkbenchPackage(name.getPackageName()))return null;
        for(AppWindow w:windows)if(w.windowId.equals(target.id)){select(w);return null;}
        PackageManager packages=getPackageManager();
        ActivityInfo info=AppLaunchEntries.find(packages,name);
        String label=info==null?name.getPackageName()+" · 暂不可用":AppLaunchEntries.label(packages,info);
        AppWindow w=new AppWindow(nextId++,target,label,info);windows.add(w);draft.addInstance(target);slots.add(w.id,target);
        WorkbenchNotificationListener.prune(this);
        if(selectAsPrimary&&!parallelMode())slots.select(w.id);
        if(hyperMode()&&insertAt>=0){
            // Place the new ID before its first canvas and initial motion are computed.
            syncHyperSession();
            hyperSession.moveToIndex(w.windowId,insertAt);
            hyperSession.scrollToReveal(w.windowId,scene.getWidth(),hyperViewportHeight(),
                    stageDensity(),presentation.workspaceFullscreen());
        }
        if(parallelMode()){
            parallelTiles.sync(slots.activeCardIds(),deferPlacement?slots.card(w.id).id:null,insertAt);
            layoutDirty=true;
        }
        else if(openCanvasMode()){
            // Cold restoration has already sized every slot from the complete draft.
            if(!restoring||initial==null)openCanvas.sync(slots.activeCardIds(),deferPlacement?slots.card(w.id).id:null);
            layoutDirty=true;
        }
        if(restoring&&workspaceMode()==WorkspaceMode.STAGE&&(info!=null||w.userId!=0))
            w.cover.preview(ColdCardFrames.cache.read(frameKey(w)));
        attachWindow(w,info);
        if(!restoring){
            arrangeAfterMembershipChange(!hyperSession.snapsToMainWindow()&&windows.size()==3);
            changed();
        }
        return w;
    }
    // StageLayout translations and buffer crops are measured from the physical
    // top left. Keep the views' own text and controls in the user's direction.
    @android.annotation.SuppressLint("RtlHardcoded")
    private static FrameLayout.LayoutParams atOrigin(int width,int height){
        return new FrameLayout.LayoutParams(width,height,Gravity.TOP|Gravity.LEFT);
    }
    private void attachWindow(AppWindow w,ActivityInfo info){
        w.addView(w.cover,new FrameLayout.LayoutParams(-1,-1));
        w.available=info!=null||w.userId!=0;
        w.region=savedCrop(w);
        resizeSurface(w,false,presentation.workspaceFullscreen());
        scene.addView(w,atOrigin(w.canvasWidth,w.canvasHeight));
        scene.addView(w.badge,atOrigin(dp(30),dp(30)));
        scene.addView(w.chrome,atOrigin(1,1));
        if(info!=null){
            if(desktopMode()&&w.userId==0&&dockCatalog!=null){
                Drawable cached=dockCatalog.cachedIcon(w.component);
                if(cached!=null){
                    w.applyAppIcon(cached);
                    return;
                }
            }
            int generation=w.metadataGeneration;
            icons.execute(()->{
                Drawable icon=loadAppIcon(info);
                main.post(()->{if(!ending&&!w.removed&&generation==w.metadataGeneration&&icon!=null){
                    w.applyAppIcon(icon);if(desktopMode())drawDesktopWindows();refreshDock();
                }});
            });
        }
    }
    private final class AppWindow extends FrameLayout implements TextureView.SurfaceTextureListener,StageTouchScroll.Target,StageScrollLink.Endpoint,ExternalPointerTarget.App {
        private StageScrollLink.Sender touchSender=StageScrollLink.DIRECT;
        @Override public long scrollGeneration(android.graphics.Rect area){
            return touching?-1:zoomGeneration(area);
        }
        @Override public boolean sendScrollTouch(int expectedDisplay,MotionEvent event){
            return display==expectedDisplay&&service!=null&&sendLocalMotion(this,event);
        }
        @Override public int scrollDisplay(){return display;}
        @Override public void routeTouch(StageScrollLink.Sender sender){touchSender=sender;}
        @Override public int scrollSlop(){
            float scale=Math.min(Math.abs(getScaleX()),Math.abs(getScaleY()));
            return (int)Math.ceil(ViewConfiguration.get(getContext()).getScaledTouchSlop()/Math.max(.01f,scale));
        }
        final WindowPreferences.AppKey preferenceKey;
        boolean preserveSingleHold;
        final int id,userId;final String component,windowId,packageName;String name;final boolean additionalInstance;TextureView texture;LiveDisplayMirror mirror;final StageLoadingView cover;final RailAppBadge badge;final WindowChrome chrome;HyperFloatingDots hyperDots;
        OpenCanvasPeekGesture.Path peekPath;
        SurfaceTexture activeSurface;
        boolean desktopRebinding,desktopMirrorRefreshing;
        int canvasWidth=logicalWidth,canvasHeight=logicalHeight,canvasDensity=density;
        int appEffectiveDpi;
        int bufferEdge,plannedBufferEdge,canvasRevision;
        boolean qualityChosen,nativePixels;
        final PortraitCompatibility.Window portraitLayout=new PortraitCompatibility.Window();
        final SecureWindowPolicy.Tracker secureWindow=new SecureWindowPolicy.Tracker();
        boolean pictureRestoreAvailable,pictureRestorePending;
        AppCapabilitySignals capabilitySignals;
        AppDisplayProfile displayProfile=AppDisplayProfile.DEFAULT;
        ViewportPlanner.Shape plannedShape=ViewportPlanner.Shape.FULL_PANE;
        AppCapabilityProfiler.Tier appTier=AppCapabilityProfiler.Tier.UNIVERSAL_ADAPTIVE;
        PortraitChoice portraitChoice;
        long portraitProbedAt;
        int portraitInputGeneration;
        boolean portraitSourceValid,portraitChoiceChanged,explicitDensityChange,portraitCanvas,portraitFullscreenHintDismissed;
        boolean plannedIgnoreRestrictions,openedIgnoreRestrictions,expandHintDismissed;
        boolean portraitImeKnown,portraitImeVisible;
        float imeInsetTop=1f;
        final WindowCanvasPolicy.ImeResize imeResize=new WindowCanvasPolicy.ImeResize();
        int imeDisplayWidth,imeDisplayHeight,imeDisplayDensity;
        int requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        CanvasSize requestedCanvas,detachedCanvas;
        int checkDetachedFrame=-1,retryDetachedFrame=-1;
        CanvasUpdate inputResize;
        // The IME's scale guard and its reminder both use the original, unscaled pane.
        CanvasSize phonePaneBase,requestedPhonePaneBase;
        boolean fullscreenCanvasFailed,canvasStale,railRotationPending,canvasImeAligned,requestedImeAligned,canvasImeHeightClamped,requestedImeHeightClamped,canvasDpiPixelScaled,requestedDpiPixelScaled,canvasHasAppDpiOverride,requestedHasAppDpiOverride,pendingPhysicalReturn;
        ImageView fullscreenPreview;
        CanvasUpdate fullscreenPreviewUpdate;
        long fullscreenPreviewAfter;
        CanvasUpdate resizeVeilUpdate;
        long resizeVeilAfter;
        RailFramePreview railPreview;
        boolean describingPausedIdentity;
        final RailActivityPolicy.PreviewGate railPreviewGate=new RailActivityPolicy.PreviewGate();
        final RailActivityPolicy.WakeGate wakeGate=new RailActivityPolicy.WakeGate();
        ColdCardHandoff coldHandoff;
        PreviewCopy<Surface,Bitmap> wakePixelProbe;
        boolean railPreviewClearPosted,wakeCoverShown,frameTimedOut,asyncRailCapture;
        int earlyFrameRecoveryGeneration;
        final CanvasCommitQueue canvasCommits=new CanvasCommitQueue();
        final WindowCanvasPolicy.DirectRotation directRotation=new WindowCanvasPolicy.DirectRotation();
        final RailActivityPolicy.FrameGate pauseFrameGate=new RailActivityPolicy.FrameGate();
        final RailActivityPolicy.EscapeGuard pauseEscapeGuard=new RailActivityPolicy.EscapeGuard();
        final StageMotion x=new StageMotion(0),y=new StageMotion(0),width=new StageMotion(0),height=new StageMotion(0),sweep=new StageMotion(0),sweepY=new StageMotion(0),tilt=new StageMotion(0);
        final float[] badgeAnchor=new float[2];
        final StageCardPose pose=new StageCardPose();
        final StageRefreshRatePolicy.FrameSample refreshSample;
        void cancelColdHandoff(){
            if(coldHandoff!=null)coldHandoff.cancel();
            coldHandoff=null;
        }
        void showSurfaceFailure(){
            pendingPhysicalReturn=false;
            if(cover.hasPreview()||coldHandoff!=null)discardExitFrame(this);
            cover.showStatus("画面未接续 · 点按重试");
            syncTextureOpacity();
        }
        void resetFrameCount(){
            frames=0;
            // An armed tap survives the launch's counter reset. A sampled buffer
            // belongs exclusively to the old Surface and must never do so.
            if(coldHandoff!=null&&coldHandoff.started())cancelColdHandoff();
            refreshSample.reset();
        }
        final android.graphics.Rect cachedClip=new android.graphics.Rect();
        final android.graphics.Path outlinePath=new android.graphics.Path();
        final android.graphics.Matrix contentCropMatrix=new android.graphics.Matrix();
        final android.graphics.Matrix inverseCropMatrix=new android.graphics.Matrix();
        float cropScaleX=1f,cropScaleY=1f,cropTranslateX=0f,cropTranslateY=0f;
        boolean cropApplied,cropOnView,cropOpaque=true,textureOpaque=true,postReclaimPending,sawDeferredZeroTimestampFrame;
        long minValidFrameNanos,lastFrameTimestampNanos,postReclaimFrameAfterNanos;
        int backingProtectionGeneration;
        final boolean supportsPlayerBrightness;
        boolean returningToSystem,closeAfterOpen;
        int display=-1,pendingCloseDisplay=-1,frames,metadataGeneration,outlineWidth,outlineHeight;float outlineRadiusX=-1f,outlineRadiusY=-1f,touchDownX,touchDownY;boolean outlineUsedPath,outlineBottomOnly,clipApplied,available=true,requested,launchAuthorized,ready,touching,touchMovedBeyondSlop,removed,failed,emptyReleaseOnly,closing,retrying,railDragging,activityPaused,parallelHidden,reflowAfterOpen;MotionEvent lastTouch;long lastTouchSnapshotAt,touchDownElapsedMs,touchDownWallMs;
        void syncTextureOpacity(){
            if(texture==null)return;
            boolean coverVisible=cover!=null&&cover.getVisibility()==View.VISIBLE;
            if(coldHandoff!=null&&coldHandoff.replacedFallback(frames)){
                coldHandoff=null;
                if(!coverVisible)main.post(()->syncDisplayMirror(this));
            }
            boolean desired=StageReenterPolicy.shouldUseOpaqueTexture(
                    cropOpaque,ready,frames,coverVisible,
                    stageBackgroundPrepared||stageSurfacesParked,
                    stageReclaimPending||stageReclaimRunning||stageSurfaceResumePending,
                    postReclaimPending,wakeGate.pending()||coldHandoff!=null);
            if(textureOpaque!=desired){
                textureOpaque=desired;
                texture.setOpaque(desired);
            }
        }
        void finishReclaimFrame(boolean verified){
            postReclaimPending=false;postReclaimFrameAfterNanos=0L;backingProtectionGeneration++;
            if(pendingPhysicalReturn){
                if(verified)main.post(()->settlePhysicalReturn(this));
                else pendingPhysicalReturn=false;
            }
            main.post(()->syncDisplayMirror(this));
        }
        void markPostReclaimPending(long frameAfterNanos){
            if(activityPaused||removed||closing){pendingPhysicalReturn=false;return;}
            if(StageReenterPolicy.shouldClearPostReclaimOnFrame(true,lastFrameTimestampNanos,frameAfterNanos)){
                finishReclaimFrame(true);
                syncTextureOpacity();
                return;
            }
            postReclaimPending=true;
            postReclaimFrameAfterNanos=frameAfterNanos;
            int generation=++backingProtectionGeneration;
            syncTextureOpacity();
            main.postDelayed(()->{
                if(ending||removed||generation!=backingProtectionGeneration)return;
                finishReclaimFrame(false);
                syncTextureOpacity();
            },StageReenterPolicy.POST_RECLAIM_OPAQUE_FALLBACK_MS);
        }
        CropRegion region;
        SliceGeometry.Transform slice;
        void setRegion(CropRegion next){
            if(java.util.Objects.equals(next,region))return;
            if(scrollLink.contains(this))scrollLink.clear();
            cancelTouch();
            clearSliceTransform();
            region=next;
            if(next!=null)deactivateMirror();
            // A scene can end as a side-effect of removing another card, after the layout pass.
            // Reset both drawing and inverse input coordinates before the next touch can arrive.
            syncContentCrop(false,0f,0f);
            invalidateOutline();
        }
        private void clearSliceTransform(){
            if(slice==null)return;
            slice=null;
            invalidateOutline();
        }
        private void clearTextureCrop(){
            if(cropOnView)texture.setAnimationMatrix(null);
            else texture.setTransform(null);
            cropApplied=false;
        }
        final StageLayout.CoverCrop cropScratch=new StageLayout.CoverCrop();
        void syncContentCrop(boolean allowCrop,float targetWidth,float targetHeight){
            syncContentCrop(allowCrop,targetWidth,targetHeight,false,false,false);
        }
        void syncContentCrop(boolean allowCrop,float targetWidth,float targetHeight,
                             boolean fitSide,boolean fullCover,boolean onView){
            if(region!=null&&ready&&frames>0){
                if(slice==null){
                    slice=new SliceGeometry.Transform(region);
                }
                if(slice.update(canvasWidth,canvasHeight,
                        targetWidth>0?targetWidth:(float)width.value,
                        targetHeight>0?targetHeight:(float)height.value))invalidateOutline();
                applyCrop(slice.scaleX,slice.scaleY,slice.translateX,slice.translateY,true,true);
                return;
            }
            if(slice!=null)clearSliceTransform();
            if(allowCrop&&fitSide){
                StageLayout.fitSidePreview(targetWidth,targetHeight,canvasWidth,canvasHeight,cropScratch);
            }else if(allowCrop&&fullCover){
                StageLayout.computeFullCoverCrop(targetWidth,targetHeight,canvasWidth,canvasHeight,cropScratch);
            }else if(allowCrop){
                StageLayout.computeCoverCrop(targetWidth,targetHeight,canvasWidth,canvasHeight,cropScratch);
            }else{
                cropScratch.setIdentity();
            }
            if(cropScratch.isIdentity()){
                if(cropApplied){
                    clearTextureCrop();
                    cropScaleX=1f;cropScaleY=1f;cropTranslateX=0f;cropTranslateY=0f;
                    inverseCropMatrix.reset();
                    if(!cropOpaque){cropOpaque=true;syncTextureOpacity();}
                    applyRailPreviewCrop();
                }
                return;
            }
            applyCrop(cropScratch.scaleX,cropScratch.scaleY,cropScratch.translateX,cropScratch.translateY,cropScratch.opaque,onView);
        }
        private void applyCrop(float sx,float sy,float tx,float ty,boolean opaque,boolean onView){
            if(cropApplied&&cropOnView!=onView)clearTextureCrop();
            float scaleTolerance=slice!=null?.0001f:.002f;
            float offsetTolerance=slice!=null?.1f:.5f;
            if(cropApplied&&cropOpaque==opaque
                    &&Math.abs(cropScaleX-sx)<=scaleTolerance
                    &&Math.abs(cropScaleY-sy)<=scaleTolerance
                    &&Math.abs(cropTranslateX-tx)<=offsetTolerance
                    &&Math.abs(cropTranslateY-ty)<=offsetTolerance){
                applyRailPreviewCrop();
                return;
            }
            cropApplied=true;cropOnView=onView;cropScaleX=sx;cropScaleY=sy;
            cropTranslateX=tx;cropTranslateY=ty;
            if(cropOpaque!=opaque){cropOpaque=opaque;syncTextureOpacity();}
            contentCropMatrix.setScale(cropScaleX,cropScaleY);
            contentCropMatrix.postTranslate(cropTranslateX,cropTranslateY);
            if(!contentCropMatrix.invert(inverseCropMatrix))inverseCropMatrix.reset();
            applyTextureCrop();
            applyRailPreviewCrop();
        }
        private void applyTextureCrop(){
            // A paused pane or a static slice may not publish another buffer. Move its
            // existing frame immediately, with the same matrix used for inverse input.
            if(cropOnView)texture.setAnimationMatrix(contentCropMatrix);
            else texture.setTransform(contentCropMatrix);
        }
        boolean pairPreview;
        void syncPairPreview(boolean active){
            // Scale the View itself so static app frames follow the drag as well.
            if(active&&region==null&&ready&&bufferEdge==0&&canvasWidth>0&&canvasHeight>0&&width.value>0&&height.value>0){
                float sx=(float)width.value/canvasWidth,sy=(float)height.value/canvasHeight;
                float scale=Math.max(sx,sy);
                texture.setScaleX(scale/sx);
                texture.setScaleY(scale/sy);
                texture.setTranslationY(canvasHeight*(scale/sy-1f)*.5f);
                pairPreview=true;
            }else if(pairPreview){
                texture.setScaleX(1f);
                texture.setScaleY(1f);
                texture.setTranslationY(0f);
                pairPreview=false;
            }
        }
        void applyRailPreviewCrop(){
            // Both snapshot paths read the texture before its view-level slice.
            if(railPreview==null)return;
            railPreview.setPivotX(0f);railPreview.setPivotY(0f);
            if(railPreview.hasCanvasPreview()){
                railPreview.setScaleX(1f);railPreview.setScaleY(1f);
                railPreview.setTranslationX(0f);railPreview.setTranslationY(0f);
                return;
            }
            railPreview.setScaleX(cropScaleX);railPreview.setScaleY(cropScaleY);
            railPreview.setTranslationX(cropTranslateX);railPreview.setTranslationY(cropTranslateY);
        }
        void syncClipBounds(boolean active,int left,int top,int right,int bottom){
            if(!active){
                if(clipApplied){clipApplied=false;setClipBounds(null);}
                return;
            }
            if(clipApplied&&cachedClip.left==left&&cachedClip.top==top&&cachedClip.right==right&&cachedClip.bottom==bottom)return;
            cachedClip.set(left,top,right,bottom);
            clipApplied=true;
            setClipBounds(cachedClip);
        }
        float effectiveCornerRadiusPx(){
            if(slice!=null)return oneStepVideo.owns(id)?0f:dp(14);
            if(desktopMode()&&desktop.fillsWorkArea(desktop.get(windowId)))return 0f;
            boolean primaryCard=slots.primaryCard(id);
            if(hyperMode()&&hyperSession.usesPairSplitOrSingle())return dp(HyperRibbonSession.PAIR_CORNER_RADIUS_DP);
            float radius=dp(StagePresentation.cardCornerRadiusDp(
                    workspaceMode(),presentation.immersive(),primaryCard,
                    portraitImeVisible&&bufferEdge==0,presentation.stageEnlarged()));
            if(!primaryCard&&workspaceMode()==WorkspaceMode.STAGE){
                float shownMin=Math.min(canvasWidth*Math.max(.05f,getScaleX()),canvasHeight*Math.max(.05f,getScaleY()));
                radius=Math.min(radius,shownMin*.28f);
            }
            return radius;
        }
        float effectiveOutlineRadiusX(){
            return Math.min(canvasWidth*.5f,effectiveCornerRadiusPx()/Math.max(.05f,getScaleX()));
        }
        float effectiveOutlineRadiusY(){
            return Math.min(canvasHeight*.5f,effectiveCornerRadiusPx()/Math.max(.05f,getScaleY()));
        }
        boolean shouldUseAnisotropicOutlinePath(float rx,float ry){
            if(slice!=null||frameMoving||animating||railDragging||trackingRail||spatialMode()||desktopMode()
                    ||parallelResizeAxis!=null||(splitDivider!=null&&splitDivider.resizing())
                    ||ribbon!=null&&ribbon.resizingWindow()!=null)return false;
            float max=Math.max(rx,ry);
            return max>0f&&Math.abs(rx-ry)>max*.05f;
        }
        boolean bottomOnlyOutline(){
            return slice==null&&desktopMode();
        }
        void syncOutline(){
            if(cover.getVisibility()==VISIBLE)cover.syncHostScale(getScaleX(),getScaleY());
            float rx=effectiveOutlineRadiusX(),ry=effectiveOutlineRadiusY();
            boolean bottomOnly=bottomOnlyOutline();
            boolean usePath=shouldUseAnisotropicOutlinePath(rx,ry);
            float storedX=usePath?rx:(float)Math.sqrt(rx*ry);
            float storedY=usePath?ry:storedX;
            float tolerance=usePath?.5f:1f;
            if(outlineWidth==canvasWidth&&outlineHeight==canvasHeight&&outlineUsedPath==usePath
                    &&outlineBottomOnly==bottomOnly
                    &&Math.abs(outlineRadiusX-storedX)<=tolerance&&Math.abs(outlineRadiusY-storedY)<=tolerance)return;
            outlineWidth=canvasWidth;outlineHeight=canvasHeight;outlineUsedPath=usePath;
            outlineBottomOnly=bottomOnly;
            outlineRadiusX=storedX;outlineRadiusY=storedY;
            invalidateOutline();
        }
        void setLiveDisplay(int next){
            if(display!=next)desktopMouse.forget(this);
            if(display!=next&&externalPresenter!=null)externalPresenter.interruptTouchScroll(this);
            int previous=display;
            display=next;
            if(previous>0&&previous!=next)WorkbenchNotificationListener.prune(StageActivity.this);
        }
        AppWindow(int id,AppTarget target,String name,ActivityInfo resolvedInfo){
            super(StageActivity.this);this.id=id;this.userId=target.userId;this.component=target.component;this.windowId=target.id;this.additionalInstance=target.additionalInstance();this.name=name+(userId!=0?" · 分身":"")+(additionalInstance?" · 新窗口":"");
            packageName=target.packageName;
            preferenceKey=WindowPreferences.AppKey.forTarget(target);
            preserveSingleHold=preferenceKey!=null&&windowPreferences.preserveLongPress.contains(preferenceKey);
            supportsPlayerBrightness=PlayerBrightness.supported(android.os.Build.VERSION.SDK_INT,packageName);
            refreshSample=new StageRefreshRatePolicy.FrameSample(packageName);
            capabilitySignals=metadataReader.read(component,userId,resolvedInfo);
            displayProfile=displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
            portraitChoice=displayProfile.toPortraitChoice();
            setPivotX(0);setPivotY(0);setClipToOutline(true);setBackgroundColor(Color.rgb(39,48,61));
            setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){
                float rx=effectiveOutlineRadiusX(),ry=effectiveOutlineRadiusY();
                if(slice!=null){
                    o.setRoundRect(slice.left,slice.top,slice.right,slice.bottom,(float)Math.sqrt(rx*ry));
                }else if(bottomOnlyOutline()){
                    float r=Math.min(Math.min(canvasWidth*.5f,canvasHeight),(float)Math.sqrt(rx*ry));
                    o.setRoundRect(0,DesktopSession.bottomOnlyOutlineTop(r),canvasWidth,canvasHeight,r);
                }else if(!shouldUseAnisotropicOutlinePath(rx,ry)){
                    o.setRoundRect(0,0,canvasWidth,canvasHeight,(float)Math.sqrt(rx*ry));
                }else{
                    outlinePath.rewind();
                    outlinePath.addRoundRect(0f,0f,canvasWidth,canvasHeight,rx,ry,android.graphics.Path.Direction.CW);
                    WindowCompat.setOutlinePath(o,outlinePath,canvasWidth,canvasHeight,rx,ry);
                }
                o.setAlpha(0f);}});
            texture=new TextureView(StageActivity.this);texture.setOpaque(false);textureOpaque=false;texture.setSurfaceTextureListener(this);
            addView(texture,new FrameLayout.LayoutParams(-1,-1));
            cover=new StageLoadingView(StageActivity.this,name,hyperMode());
            badge=new RailAppBadge(StageActivity.this);badge.describe(name,1);badge.setOnClickListener(v->selectRailWindow(this));badge.setOnTouchListener((v,e)->handleRailTouch(this,e));
            badge.setOnContextClickListener(v->showRailRadialMenu(this));
            chrome=new WindowChrome(StageActivity.this,name,new WindowChrome.Actions(){
                public void focus(){select(AppWindow.this);}public void close(){remove(AppWindow.this);}
                public void drag(MotionEvent event,boolean resize){dragWindow(AppWindow.this,event,resize);}
            });chrome.setVisibility(View.GONE);
            setOnGenericMotionListener((v,e)->genericMotion(AppWindow.this,e));
            setOnHoverListener((v,e)->genericMotion(AppWindow.this,e));
            setContentDescription("应用窗口："+name);setOnClickListener(v->selectRailWindow(this));setOnTouchListener((v,event)->handleTouch(this,event));
            setOnContextClickListener(v->!parallelMode()&&!slots.primaryCard(id)&&!railHidden()&&showRailRadialMenu(this));
        }
        @Override public ExternalPointerTarget.Shape pointerShape(float localX,float localY){
            return ExternalPointerTarget.Shape.ARROW;
        }
        @Override public android.view.PointerIcon onResolvePointerIcon(MotionEvent event,int pointerIndex){
            android.view.PointerIcon child=super.onResolvePointerIcon(event,pointerIndex);
            return child!=null?child:HostPointerIcons.arrow(getContext());
        }

        @Override public long zoomGeneration(android.graphics.Rect area){
            if(ending||paused||stopped||externalPicker||!externalStageActive()||activeDialog!=null
                    ||dockDragging||resizing||removed||closing||returningToSystem||closeAfterOpen
                    ||(dockPopover!=null&&dockPopover.isShowing())||!isShown()||!scrollReady(this)
                    ||(transferController!=null&&transferController.isArmedOrActive())
                    ||!acceptsGenericMotion(this)||frameTimedOut||wakeGate.pending()
                    ||(hyperMode()&&ribbon.layout(false).isPartiallyOffScreen(windowId))
                    ||(openCanvasMode()&&openCanvasOverlay!=null&&openCanvasOverlay.isPickingSlot()))return -1;
            if(area!=null){
                area.set(0,0,getWidth(),getHeight());
                if(clipApplied&&!area.intersect(cachedClip))return -1;
                if(slice!=null&&!area.intersect(slice.left,slice.top,slice.right,slice.bottom))return -1;
            }
            return ((long)display<<32)|(canvasRevision&0xffffffffL);
        }

        @Override public boolean dispatchZoom(long generation,MotionEvent event){
            boolean down=event.getActionMasked()==MotionEvent.ACTION_DOWN;
            if(down?touching:(!touching||lastTouch==null||lastTouch.getDownTime()!=event.getDownTime()))return false;
            if(generation!=zoomGeneration(null)||event.getActionMasked()==MotionEvent.ACTION_CANCEL){
                if(!down)cancelTouch();
                return false;
            }
            // Use this window's regular input, crop, focus and service checks. Two points must
            // never be split by the scene into distinct windows or invoke workspace shortcuts.
            return dispatchTouchEvent(event)&&(touching||event.getActionMasked()==MotionEvent.ACTION_UP);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            return super.dispatchTouchEvent(e);
        }
        LoadRequest load;
        @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int width,int height){
            activeSurface=st;resetFrameCount();lastFrameTimestampNanos=0L;minValidFrameNanos=0L;postReclaimPending=false;postReclaimFrameAfterNanos=0L;sawDeferredZeroTimestampFrame=false;backingProtectionGeneration++;pauseFrameGate.reset();resetWakeState();wakeCoverShown=false;frameTimedOut=false;earlyFrameRecoveryGeneration++;
            syncTextureOpacity();
            st.setDefaultBufferSize(bufferEdge>0?bufferEdge:canvasWidth,bufferEdge>0?bufferEdge:canvasHeight);if(service==null||ending)return;
            if(load!=null){loads.cancel(load,android.os.SystemClock.uptimeMillis());load=null;}
            boolean autoLoad=shouldAutoLoad(this);
            if(!autoLoad){
                cover.showStatus(RailLazyLoadPolicy.waitingStatus(available,false));
                return;
            }
            launchAuthorized=true;
            load=new LoadRequest(this,st);loads.add(load);
            if(slots.primary()==id||selection.awaitingOpen(id)||parallelSelection!=null&&parallelSelection.window()==this)loads.prioritize(load);
            cover.showStatus(RailLazyLoadPolicy.waitingStatus(available,true));scheduleLoads();
        }
        void cancelWakeProbe(){
            if(wakePixelProbe!=null){wakePixelProbe.cancel();wakePixelProbe=null;}
        }
        void resetWakeState(){
            cancelWakeProbe();
            wakeGate.reset();
        }
        boolean waitingForResizePixels(){
            return bufferEdge==0&&canvasCommits.interactionDeferred()&&canvasCommits.blocksPresentation(requestedCanvas);
        }
        int wakeProgressFrames(){
            // Unusable callbacks must not suppress recovery or the retry affordance.
            return waitingForResizePixels()?0:frames;
        }
        boolean wakeBlocksInput(){
            return ready&&(cover.hasPreview()||coldHandoff!=null&&coldHandoff.waiting())
                    ||wakeGate.blocksInput(wakeCoverShown,cover.getVisibility()==View.VISIBLE)
                    ||wakeGate.pending()&&waitingForResizePixels();
        }
        boolean canPresentWakeFrame(){
            return ready&&frames>0&&activeSurface!=null&&!canvasCommits.blocksPresentation(requestedCanvas)
                    &&!removed&&!closing&&!ending&&!switchingDefinition&&!paused&&!stopped
                    &&!stageSurfaceBlocksInput(this)&&!railActivity.isPaused(display);
        }
        void beginWakeTransition(long frameAfterNanos,int preWakeFrames,boolean showCoverIfNoPreview){
            if(removed||closing||ending||!ready||activeSurface==null)return;
            if(StageReenterPolicy.isVerifiedPostThresholdFrame(lastFrameTimestampNanos,frameAfterNanos)){
                resetWakeState();
                if(wakeCoverShown)showFrame();
                if(railPreview!=null)awaitRailFrame(frameAfterNanos);
                syncTextureOpacity();
                syncDisplayMirror(this);
                return;
            }
            cancelWakeProbe();
            int ticket=wakeGate.begin(frameAfterNanos,preWakeFrames);
            if(railPreview!=null){
                awaitRailFrame(frameAfterNanos);
            }else if(showCoverIfNoPreview&&cover.getVisibility()!=View.VISIBLE){
                wakeCoverShown=true;
                cover.showStatus("正在恢复画面");
            }
            syncTextureOpacity();
            syncDisplayMirror(this);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.onSoftGrace(ticket))return;
                completeWakeIfReady();
            },RailActivityPolicy.WakeGate.SOFT_GRACE_MS);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.shouldRecover(ticket,wakeProgressFrames()))return;
                recoverWindowFrame(AppWindow.this,false);
            },RailActivityPolicy.WakeGate.RECOVERY_MS);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.shouldShowStallCover(ticket,wakeProgressFrames()))return;
                // Protected/DRM surfaces cannot be sampled by PixelCopy; release gracefully after
                // recovery had a chance so a static protected window is never trapped behind cover.
                if(SecureWindowPolicy.isProtected(secureWindow.kind())
                        &&wakeGate.completeStaticFallback(ticket,canPresentWakeFrame())){
                    finishWakeVisuals();
                    return;
                }
                if(railPreview!=null)clearRailFrame();
                if(cover.getVisibility()!=View.VISIBLE){
                    wakeCoverShown=true;
                    cover.showStatus("正在恢复画面");
                }
                syncTextureOpacity();
                syncDisplayMirror(AppWindow.this);
            },RailActivityPolicy.WakeGate.STALL_COVER_MS);
            main.postDelayed(()->{
                if(ending||removed||closing||!wakeGate.shouldOfferRetry(ticket,wakeProgressFrames()))return;
                if(railPreview!=null)clearRailFrame();
                wakeCoverShown=true;
                cover.showStatus("画面未响应 · 点按重试");
                syncTextureOpacity();
                syncDisplayMirror(AppWindow.this);
            },RailActivityPolicy.WakeGate.RETRY_READY_MS);
        }
        void maybeProbeStaticWake(){
            if(!wakeGate.softExpired()||wakePixelProbe!=null
                    ||SecureWindowPolicy.isProtected(secureWindow.kind())
                    ||activeSurface==null||!canPresentWakeFrame())return;
            int ticket=wakeGate.generation();
            // Zero post-wake frame callbacks arrived. Probe the TextureView asynchronously
            // (16x16 GPU PixelCopy off main thread) to distinguish a healthy static app
            // whose buffer stayed intact from a cleared/blank VirtualDisplay.
            wakePixelProbe=RailFramePreview.probeReadable(activeSurface,main,icons,readable->{
                wakePixelProbe=null;
                if(ending||removed||closing||wakeGate.generation()!=ticket)return;
                if(readable&&wakeGate.completeStaticFallback(ticket,canPresentWakeFrame())){
                    finishWakeVisuals();
                }
            });
        }
        void completeWakeIfReady(){
            if(!wakeGate.pending())return;
            if(!wakeGate.tryComplete(lastFrameTimestampNanos,frames,canPresentWakeFrame())){
                maybeProbeStaticWake();
                return;
            }
            finishWakeVisuals();
        }
        void finishWakeVisuals(){
            cancelWakeProbe();
            if(railPreview!=null){
                if(railPreviewGate.waiting())revealRailFrame();
                else clearRailFrame();
            }
            showFrame();
            syncDisplayMirror(this);
            main.post(StageActivity.this::syncRailActivity);
        }
        // The last frame may be static. Revocation must not depend on another
        // buffer or on a queued copy getting to run before the fallback deadline.
        void revokeColdProbe(ColdCardHandoff gate){
            if(gate==null||coldHandoff!=gate||!gate.waiting())return;
            cancelColdHandoff();
            if(!ending&&!removed&&!closing)showFrame();
        }
        boolean waitForColdPixels(){
            ColdCardHandoff gate=coldHandoff;
            if(gate==null||!gate.waiting())return false;
            long ticket=secureWindow.previewTicket();
            if(ticket<0||activeSurface==null||workspaceMode()!=WorkspaceMode.STAGE
                    ||!slots.primaryCard(id)||railPresentationBlocked()||icons.isShutdown()){
                cancelColdHandoff();
                return false;
            }
            boolean first=!gate.started();
            if(!gate.beginProbe(frames))return true;
            if(first)main.postDelayed(()->{
                if(coldHandoff!=gate||ending||removed||closing||!gate.expire(frames))return;
                showFrame();
            },ColdCardHandoff.TIMEOUT_MS);
            SurfaceTexture surface=activeSurface;
            int source=display,revision=canvasRevision,width=canvasWidth,height=canvasHeight;
            int generation=stageSurfaceGeneration;
            icons.execute(()->{
                if(!gate.waiting())return;
                if(!secureWindow.permitsPreview(ticket)){
                    main.post(()->revokeColdProbe(gate));
                    return;
                }
                StageFrameCopy.copy(surface,width,height,ColdCardHandoff.PROBE_EDGE,main,image->{
                    boolean valid=coldHandoff==gate&&gate.waiting()&&generation==stageSurfaceGeneration&&activeSurface==surface
                            &&display==source&&canvasRevision==revision&&secureWindow.permitsPreview(ticket);
                    boolean content=valid&&image!=null&&RailFramePreview.hasRibbonContent(
                            image.getWidth(),image.getHeight(),image::getPixel);
                    if(image!=null)image.recycle();
                    if(coldHandoff!=gate||!gate.waiting()||ending||removed||closing)return;
                    if(gate.finishProbe(content))coldHandoff=null;
                    showFrame();
                });
            });
            return true;
        }
        void showFrame(){
            if(region!=null&&slice==null&&ready&&frames>0){
                syncContentCrop(false,0f,0f);
                syncOutline();
            }
            // Also recheck an icon-only wake when a canvas or surface block clears.
            revealRailFrame();
            boolean loadInFlight=load!=null&&!load.opened;
            boolean surfaceFailed=!stageSurfaceFailures.isEmpty()&&stageSurfaceFailures.contains(display);
            if(StageReenterPolicy.canRevealCover(cover.getVisibility()==View.VISIBLE,ready,loadInFlight,
                    frames,resizing,canvasCommits.blocksPresentation(requestedCanvas),surfaceFailed,wakeGate.pending())){
                if(waitForColdPixels())return;
                OneStepReplacement replacement=oneStepReplacement;
                if(selection.needsFirstFrame(id)){
                    // The old occupant is still visible. Finish the exchange after
                    // TextureView dispatches the first usable frame, off the draw stack.
                    cover.revealImmediately();
                    wakeCoverShown=false;
                    main.post(()->{
                        if(selection.needsFirstFrame(id))finishLoadedSelection(this,null);
                    });
                }else if(replacement!=null&&replacement.incoming==id){
                    cover.reveal(()->{
                        wakeCoverShown=false;
                        syncTextureOpacity();
                        finishOneStepReplacement(replacement,this);syncDisplayMirror(this);
                    });
                }else cover.reveal(()->{wakeCoverShown=false;syncTextureOpacity();syncDisplayMirror(this);});
            }
            syncTextureOpacity();
        }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture st){
            if(st!=activeSurface)return;
            long timestamp=st.getTimestamp();
            if(StageReenterPolicy.isDeferredZeroTimestampFrame(requested,display,timestamp,minValidFrameNanos)){
                sawDeferredZeroTimestampFrame=true;
                return;
            }
            if(!StageReenterPolicy.acceptsFrame(requested,display,timestamp,minValidFrameNanos))return;
            sawDeferredZeroTimestampFrame=false;
            lastFrameTimestampNanos=timestamp;
            if(StageReenterPolicy.shouldClearPostReclaimOnFrame(postReclaimPending,timestamp,postReclaimFrameAfterNanos)){
                finishReclaimFrame(true);
                syncTextureOpacity();
            }
            if(load!=null&&!load.opened){
                frames=Math.max(frames,1);
                return;
            }
            if(ready&&minValidFrameNanos!=0L)minValidFrameNanos=0L;
            frames++;
            frameTimedOut=false;
            if(wakeGate.pending())completeWakeIfReady();
            backdropHost.scene.invalidateFolderBackdrop();
            if(refreshRatePolicy.maxRefreshRate()>0f&&(frames&7)==0&&!paused&&!stopped&&!ending){
                boolean eligible=ready&&!activityPaused&&!removed&&!closing&&refreshSample.visible();
                if(refreshRatePolicy.observeFrames(refreshSample,SystemClock.uptimeMillis(),frames,eligible))
                    syncHostRefreshRate(false);
            }
            boolean pauseFrameArrived=pauseFrameGate.onFrame(frames,timestamp);
            // TextureView is drawing inside this window. Changing the parent scale here
            // would expose one frame with the old child bounds and the new canvas scale.
            if(!canvasCommits.isEmpty()){
                boolean localRotation=(oneStepMode()||workspaceMode()==WorkspaceMode.STAGE)&&!externalStageActive()
                        &&requestedCanvas!=null
                        &&WindowCanvasPolicy.axesFlipped(canvasWidth,canvasHeight,requestedCanvas.width,requestedCanvas.height);
                if(localRotation||openCanvasMode()||spatialMode()
                        ||fullscreenPreviewUpdate!=null&&(fullscreenPreviewUpdate.stageFrame!=null||fullscreenPreviewUpdate.stageSplit)
                        ||inputResize!=null&&inputResize.stageSplit)
                    main.post(this::commitCanvasFrame);
                else commitCanvasFrame(timestamp);
            }
            revealFullscreenFrame(timestamp);
            revealResizeVeil(timestamp);
            if(frames==1){
                android.util.Log.i("WorkbenchLoad","FRAME id="+id+" "+component);
                syncDisplayMirror(this);
                if(!paused&&!stopped&&!ending){
                    main.removeCallbacks(portraitTick);
                    main.postDelayed(portraitTick,PORTRAIT_PROBE_INTERVAL_MS);
                }
            }
            if(load!=null){
                loads.frame(load,android.os.SystemClock.uptimeMillis());
                if(ready)load=null;
                scheduleLoads();
            }
            showFrame();
            if(frames==1||pauseFrameArrived){
                // TextureView delivers this callback while drawing. Capture afterwards.
                main.post(StageActivity.this::syncRailActivity);
            }else if(activityPaused&&!isWindowKeptActive(AppWindow.this)&&(individualActivityMode()||!slots.primaryCard(id))
                    &&!railPreviewGate.held()&&railActivityCalls==0&&!paused&&!stopped&&!ending
                    &&display>0&&pauseEscapeGuard.onFrame(android.os.SystemClock.uptimeMillis())){
                main.post(()->reapplyPausedRailWindow(AppWindow.this));
            }
        }
        void describePausedIdentity(boolean pausedIcon){
            if(pausedIcon){
                if(getContentDescription()!=badge.getContentDescription())setContentDescription(badge.getContentDescription());
            }else if(describingPausedIdentity)setContentDescription("应用窗口："+name);
            describingPausedIdentity=pausedIcon;
        }
        void applyAppIcon(Drawable icon){
            badge.icon.setImageDrawable(icon);
            cover.icon(icon);
            if(railPreview!=null)railPreview.updateFallbackIcon(icon);
        }
        void setRailFrame(RailFramePreview frame){
            if(frame.hasImage())describePausedIdentity(false);
            if(railPreview!=null)removeView(railPreview);
            railPreview=frame;
            addView(frame,indexOfChild(cover),new FrameLayout.LayoutParams(-1,-1));
            applyRailPreviewCrop();
        }
        RailFramePreview captureRailFrame(){
            boolean copyOffThread=asyncRailCapture;
            asyncRailCapture=false;
            deactivateMirror();
            if(SecureWindowPolicy.isProtected(secureWindow.kind()))return null;
            if(railPreview!=null&&railPreview.hasImage()&&!railPreviewClearPosted)return railPreview;
            RailFramePreview frame=takePreparedFrame(this);
            // A cold swap can still miss the prefetch (e.g. a playing video).
            // Like the icon rail, use RailPauseRetry instead of getBitmap.
            if(frame==null&&(iconRail()||copyOffThread))return null;
            if(frame==null)frame=RailFramePreview.capture(texture,canvasWidth,canvasHeight);
            if(frame!=null)return frame;
            android.util.Log.w("WorkbenchScene","RAIL_PREVIEW_UNAVAILABLE id="+id+" display="+display+" pkg="+packageName);
            return railPreview!=null&&railPreview.hasImage()?railPreview:null;
        }
        void retainRailFrame(RailFramePreview frame){
            resetWakeState();
            // Invalidate a posted reveal even if both copies failed.
            railPreviewGate.reset();
            railPreviewClearPosted=false;
            if(frame==null||SecureWindowPolicy.isProtected(secureWindow.kind()))
                frame=RailFramePreview.identity(texture,badge.icon.getDrawable());
            if(railPreview!=frame)setRailFrame(frame);
        }
        void awaitRailFrame(long frameAfter){awaitRailFrame(frameAfter,false);}
        void awaitRailFrame(long frameAfter,boolean rotation){
            // A failed/blocked copy uses the shared icon veil. Keep it through the same
            // first-frame gate as an image, even when the resume RPC has already returned.
            if(railPreview==null&&!(hyperMode()&&activityPaused&&ready))return;
            railPreviewClearPosted=false;
            int ticket=railPreviewGate.await(frameAfter,rotation);
            revealRailFrame();
            // Even an immediately posted clear can be overtaken by a resize or pause.
            main.postDelayed(()->{
                if(railPreviewGate.expire(ticket)){
                    revealRailFrame();
                    if(rotation)syncRailActivity();
                }
            },RailActivityPolicy.PreviewGate.GRACE_MS);
        }
        void resumeRailFrameForResize(long frameAfter){
            if(railPreview==null)return;
            // A temporary wake can submit a cleared buffer while the app changes orientation.
            // Keep the frame the user last saw if the card will return to its paused state.
            if(!isWindowKeptActive(AppWindow.this)&&!railPrimary(this)){
                railPreviewClearPosted=false;
                railPreviewGate.holdForResize(frameAfter);
            }else awaitRailFrame(frameAfter);
        }
        boolean canRevealRailFrame(int ticket){
            return (inputResize==null||!inputResize.rotationWake||inputResize.obsolete||inputResize.rotationAcknowledged)
                    &&!wakeGate.pending()&&railPreviewGate.canReveal(ticket,lastFrameTimestampNanos,
                    ready&&frames>0&&activeSurface!=null&&!canvasCommits.blocksPresentation(requestedCanvas)
                    &&!removed&&!closing&&!ending&&!switchingDefinition&&!paused&&!stopped)
                    &&!stageSurfaceBlocksInput(this)&&!railActivity.isPaused(display);
        }
        // Check only while a split preview is eligible to clear. Its original timeout
        // still wins for video/continuous producers. Never remove children in dispatchDraw.
        void afterSplitBurst(java.util.function.BooleanSupplier checking,Runnable reveal){
            main.post(new Runnable(){
                final WindowCanvasPolicy.SplitFrames burst=new WindowCanvasPolicy.SplitFrames();
                @Override public void run(){
                    // Both reveal callbacks revalidate ownership, even on expiry or cancellation.
                    if(!checking.getAsBoolean()||burst.settled(frames))reveal.run();
                    else scene.postOnAnimation(this);
                }
            });
        }
        void revealRailFrame(){
            if(!railPreviewGate.waiting()||railPreviewClearPosted)return;
            int ticket=railPreviewGate.generation();
            if(!canRevealRailFrame(ticket))return;
            railPreviewClearPosted=true;
            // Texture callbacks run inside dispatchDraw. Recheck after layout/lifecycle changes.
            Runnable reveal=()->{
                if(railPreviewGate.generation()!=ticket)return;
                railPreviewClearPosted=false;
                if(canRevealRailFrame(ticket)){
                    boolean resumePauses=railPreviewGate.deferSidePause();
                    boolean iconVeil=hyperMode()&&railPreview==null;
                    clearRailFrame();
                    if(iconVeil)syncResizeVeil();
                    if(resumePauses)syncRailActivity();
                }
            };
            if(checkSplitFrames&&railPreview!=null&&railPreview.hasCanvasPreview()
                    &&workspaceMode()==WorkspaceMode.STAGE&&!railPreviewGate.expired())
                afterSplitBurst(()->railPreviewGate.generation()==ticket&&!railPreviewGate.expired(),reveal);
            else main.post(reveal);
        }
        void clearRailFrame(){
            railPreviewGate.reset();
            railPreviewClearPosted=false;
            boolean hadPreview=railPreview!=null;
            if(hadPreview)removeView(railPreview);
            describePausedIdentity(false);
            railPreview=null;
            if(hadPreview&&!removed&&!ending)syncDisplayMirror(this);
        }
        void retainFullscreenFrame(CanvasUpdate update){retainFullscreenFrame(update,false);}
        void retainFullscreenFrame(CanvasUpdate update,boolean fillBounds){
            deactivateMirror();
            if(fullscreenPreview==null&&frames>0&&texture.isAvailable()){
                float scale=Math.min(1f,960f/Math.max(canvasWidth,canvasHeight));
                Bitmap image=texture.getBitmap(Math.max(1,Math.round(canvasWidth*scale)),Math.max(1,Math.round(canvasHeight*scale)));
                if(image!=null){
                    showResizePreview(update,image,fillBounds);
                }
            }else if(fullscreenPreview!=null&&fillBounds){
                fullscreenPreview.setScaleType(ImageView.ScaleType.FIT_XY);
                fullscreenPreview.setBackgroundColor(Color.TRANSPARENT);
            }
            if(fullscreenPreview!=null){fullscreenPreviewUpdate=update;fullscreenPreviewAfter=0;}
        }
        void showResizePreview(CanvasUpdate update,Bitmap image,boolean fillBounds){
            if(update.stageSplit)deactivateMirror();
            fullscreenPreview=new ImageView(StageActivity.this);
            fullscreenPreview.setScaleType(fillBounds?ImageView.ScaleType.FIT_XY:ImageView.ScaleType.FIT_CENTER);
            fullscreenPreview.setBackgroundColor(fillBounds?Color.TRANSPARENT:Color.rgb(39,48,61));
            if(fillBounds&&update.stageSplit){
                OpenCanvasResizePreview preview=OpenCanvasResizePreview.forStageSplit(
                        image,canvasWidth,canvasHeight,update.size,update.bottomAligned);
                preview.setPaneSize((float)width.value,(float)height.value);
                fullscreenPreview.setImageDrawable(preview);
            }else if(fillBounds&&(openCanvasMode()||hyperMode()&&!externalStageActive()||workspaceMode()==WorkspaceMode.STAGE&&externalStageActive())){
                OpenCanvasResizePreview preview=new OpenCanvasResizePreview(image,canvasWidth,canvasHeight,update.size,pairPreview);
                preview.setPaneSize((float)width.value,(float)height.value);
                fullscreenPreview.setImageDrawable(preview);
            }else fullscreenPreview.setImageBitmap(image);
            addView(fullscreenPreview,indexOfChild(cover),new FrameLayout.LayoutParams(-1,-1));
            fullscreenPreviewUpdate=update;
            fullscreenPreviewAfter=0;
        }
        boolean canPreviewResize(){return canPreviewResize(false);}
        boolean canPreviewResize(boolean allowRailCrop){
            return ready&&frames>0&&!removed&&!closing&&!activityPaused&&activeSurface!=null
                    &&railPreview==null&&fullscreenPreview==null&&region==null&&(!cropApplied||allowRailCrop)
                    &&secureWindow.kind()==SecureWindowPolicy.KIND_NONE&&cover.getVisibility()!=VISIBLE;
        }
        void revealFullscreenFrame(){
            if(fullscreenPreviewUpdate!=null&&fullscreenPreviewAfter>0&&activeSurface!=null)
                revealFullscreenFrame(activeSurface.getTimestamp());
        }
        void revealFullscreenFrame(long timestamp){
            if(fullscreenPreviewUpdate!=null&&requestedCanvas!=fullscreenPreviewUpdate.size&&activeSurface!=null
                    &&fullscreenPreviewAfter>0&&timestamp>=fullscreenPreviewAfter)postClearFullscreenPreview();
        }
        void postClearFullscreenPreview(){
            CanvasUpdate update=fullscreenPreviewUpdate;
            if(update==null)return;
            fullscreenPreviewAfter=0;
            if(checkSplitFrames&&update.stageSplit&&activeSurface!=null){
                afterSplitBurst(()->fullscreenPreviewUpdate==update,()->{
                    if(fullscreenPreviewUpdate==update)clearFullscreenPreview();
                });
                return;
            }
            // TextureView delivers its frame callback while its parent is drawing its children.
            // A queued display change can first deliver a WM transition snapshot.
            // Keep its preview through one more transition, without blocking focus-only changes.
            main.postDelayed(()->{if(fullscreenPreviewUpdate==update)clearFullscreenPreview();},
                    update.settleTrioResize?TILED_RESIZE_SETTLE_MS:0L);
        }
        void clearFullscreenPreview(){
            if(fullscreenPreview==null)return;
            boolean restoreSpatial=fullscreenPreviewUpdate!=null&&fullscreenPreviewUpdate.spatialPreview
                    &&spatialMode()&&!removed&&!closing&&!ending;
            boolean restorePose=fullscreenPreviewUpdate!=null&&fullscreenPreviewUpdate.stageFrame!=null
                    &&fullscreenPreviewUpdate.revision==canvasRevision&&!removed&&!ending&&!closing;
            if(fullscreenPreviewUpdate!=null)fullscreenPreviewUpdate.stageFrame=null;
            removeView(fullscreenPreview);
            fullscreenPreview.setImageDrawable(null);
            fullscreenPreview=null;fullscreenPreviewUpdate=null;
            // A stationary scene will not get another animation callback after the reveal.
            if(restorePose)applyFrame();
            if(restoreSpatial){syncSpatialWindows();drawSpatialWindows();}
            if(!ending&&!removed){
                updateSplitDivider();syncRailActivity();
                if(!restoreRibbonMirrorsAfterResize())syncDisplayMirror(this);
            }
        }
        void holdResizeVeil(CanvasUpdate update){
            resizeVeilUpdate=update;
            resizeVeilAfter=0;
            syncResizeVeil();
        }
        void revealResizeVeil(){
            if(resizeVeilUpdate!=null&&resizeVeilAfter>0&&activeSurface!=null)
                revealResizeVeil(activeSurface.getTimestamp());
        }
        void revealResizeVeil(long timestamp){
            if(resizeVeilUpdate!=null&&requestedCanvas!=resizeVeilUpdate.size&&activeSurface!=null
                    &&resizeVeilAfter>0&&timestamp>=resizeVeilAfter)postClearResizeVeil();
        }
        void postClearResizeVeil(){
            CanvasUpdate update=resizeVeilUpdate;
            if(update==null)return;
            resizeVeilAfter=0;
            main.post(()->{if(resizeVeilUpdate==update)clearResizeVeil(update);});
        }
        void clearResizeVeil(CanvasUpdate expected){
            if(resizeVeilUpdate==null||(expected!=null&&resizeVeilUpdate!=expected))return;
            resizeVeilUpdate=null;resizeVeilAfter=0;
            if(!ending&&!removed){
                syncResizeVeil();updateSplitDivider();syncRailActivity();
                if(expected!=null)restoreRibbonMirrorsAfterResize();
            }
        }
        boolean railCanvasReady(){
            return requestedCanvas==null||requestedCanvas==detachedCanvas&&canvasCommits.fitted(requestedCanvas);
        }
        void waitForDetachedFrame(){
            int ticket=pauseFrameGate.holdSnapshot(System.nanoTime()+TILED_SLOW_RESIZE_SETTLE_MS*1_000_000L);
            main.postDelayed(()->{
                if(pauseFrameGate.releaseSnapshot(ticket)&&!removed&&!ending)syncRailActivity();
            },INTERACTION_FRAME_GRACE_MS);
        }
        void commitCanvasFrame(){
            if(!canvasCommits.isEmpty()&&activeSurface!=null)commitCanvasFrame(activeSurface.getTimestamp());
        }
        void commitCanvasFrame(long timestamp){
            if(canvasCommits.isEmpty()||activeSurface==null||frames==0||removed||ending||fullscreenMotion.waitingForLayout())return;
            boolean fitted=canvasCommits.fitted(requestedCanvas);
            CanvasSize size=canvasCommits.ready(timestamp);if(size==null)return;
            // An editor may produce its first late frame in response to the very first tap.
            // If the pane was already fitted at timeout its input coordinates have not changed.
            boolean alreadyFitted=fitted&&bufferEdge==0&&requestedCanvas==size
                    &&size.matches(canvasWidth,canvasHeight,canvasDensity,portraitCanvas);
            if(!alreadyFitted)cancelTouch();
            boolean returning=inputResize!=null&&inputResize.fromTiles&&inputResize.size==size;
            if(detachedCanvas==size){
                detachedCanvas=null;
                // WM can composite the old split snapshot into the first correctly sized
                // buffer. Keep only this pane live through that transition before capture.
                if(!alreadyFitted&&!slots.primaryCard(id)&&!isWindowKeptActive(this)){
                    checkDetachedFrame=canvasRevision;
                    waitForDetachedFrame();
                }
            }
            if(!alreadyFitted)layoutCanvas(size);
            if(requestedCanvas==size)requestedCanvas=null;
            if(inputResize!=null&&(inputResize.awaitFrame||inputResize.veilResize)&&inputResize.size==size)inputResize=null;
            // Retarget from the current pane as matching pixels and canvas dimensions arrive.
            boolean dragging=splitDivider.dragging()||parallelDividers.dragging()||(hyperDividers!=null&&hyperDividers.dragging());
            directRotation.complete(size,!alreadyFitted&&!dragging&&!paused&&!stopped);
            if(returning&&!dragging)fitReturningPane();
            // A delayed frame from a previous resize must not retarget a live drag.
            if(openCanvasDragging())applyOpenCanvasFrame();
            else{
                arrange(!dragging&&!paused&&!stopped);
                if(!dragging)applyFrame();
            }
            // A static app may submit only this one frame. After a deferred commit,
            // recheck its resize preview here. showFrame also rechecks the rail preview.
            if(fullscreenPreviewUpdate!=null&&fullscreenPreviewUpdate.size==size){
                CanvasUpdate update=fullscreenPreviewUpdate;
                if(update.stageFrame!=null&&(update.stageAspectChange||!update.sceneResize&&presentation.workspaceFullscreen())){
                    // During expansion or an app orientation change WM can still composite its old snapshot after
                    // the first buffer. Let a later frame reveal the app, or use the existing
                    // bounded fallback in canvasResized if a static app draws no more frames.
                    fullscreenPreviewAfter=Math.max(fullscreenPreviewAfter,
                            System.nanoTime()+TILED_SLOW_RESIZE_SETTLE_MS*1_000_000L);
                }else if(update.rotationPreview!=null||update.pairResize||update.stageSplit||update.stageFrame!=null){
                    // The first frame after a late resize can still be a transition snapshot.
                    long now=System.nanoTime();
                    if(update.rotationPreview!=null){
                        fullscreenPreviewAfter=update.rotationPreview.onFirstFrame(fullscreenPreviewAfter,now,TILED_SLOW_RESIZE_SETTLE_MS);
                        main.postDelayed(()->{
                            if(fullscreenPreviewUpdate==update)clearFullscreenPreview();
                        },(fullscreenPreviewAfter-now)/1_000_000L+25L);
                    }else if(update.splitSettle!=null){
                        fullscreenPreviewAfter=update.splitSettle.onFirstFrame(fullscreenPreviewAfter,now,25L);
                        main.postDelayed(()->{
                            if(fullscreenPreviewUpdate==update)clearFullscreenPreview();
                        },update.splitSettle.fallbackDelayMs(now));
                    }else{
                        fullscreenPreviewAfter=OpenCanvasResizePreview.pairRevealTime(fullscreenPreviewAfter,now);
                        main.postDelayed(()->{
                            if(fullscreenPreviewUpdate==update)clearFullscreenPreview();
                        },(fullscreenPreviewAfter-now)/1_000_000L+25L);
                    }
                }
                revealFullscreenFrame();
            }
            if(wakeGate.pending())completeWakeIfReady();
            showFrame();finishSplitPreview();
            main.post(StageActivity.this::syncRailActivity);
        }
        void fitReturningPane(){
            // Only this pane changed aspect. Keep the other windows' motion intact.
            if(workspaceMode()!=WorkspaceMode.STAGE||!slots.primaryCard(id)||removed||closing||movingWindow!=null)return;
            StageLayout.Bounds pane=windowTarget(this);
            x.snap(pane.left);y.snap(pane.top);
            width.snap(pane.width());height.snap(pane.height());
        }
        void layoutCanvas(CanvasSize size){
            applyCanvasSize(size);
            if(bufferEdge==0)measure(View.MeasureSpec.makeMeasureSpec(canvasWidth,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(canvasHeight,View.MeasureSpec.EXACTLY));
            layout(getLeft(),getTop(),getLeft()+canvasWidth,getTop()+canvasHeight);
        }
        void applyCanvasSize(CanvasSize size){
            if(requestedCanvas==size){
                phonePaneBase=requestedPhonePaneBase;
                canvasImeAligned=requestedImeAligned;
                canvasImeHeightClamped=requestedImeHeightClamped;
                canvasDpiPixelScaled=requestedDpiPixelScaled;
                canvasHasAppDpiOverride=requestedHasAppDpiOverride;
            }
            fullscreenCanvasFailed=false;
            canvasWidth=size.width;canvasHeight=size.height;canvasDensity=size.density;
            portraitCanvas=size.portraitCompatibility;
            setLayoutParams(atOrigin(canvasWidth,canvasHeight));sizeRenderTarget();
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){}
        void sizeRenderTarget(){
            FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)texture.getLayoutParams();
            int edge=bufferEdge>0?bufferEdge:FrameLayout.LayoutParams.MATCH_PARENT;
            if(params.width!=edge||params.height!=edge)texture.setLayoutParams(atOrigin(edge,edge));
            SurfaceTexture surface=texture.getSurfaceTexture();
            if(surface!=null)surface.setDefaultBufferSize(bufferEdge>0?bufferEdge:canvasWidth,bufferEdge>0?bufferEdge:canvasHeight);
        }
        // Keep consuming through the fling. On high-refresh panels, starving
        // the scrolling producer's queue increased its presentation latency.
        boolean ribbonScroll;
        void setTextureCovered(boolean covered){
            boolean requiresPixels=refreshSample.videoClient||capabilitySignals==null||capabilitySignals.isGame();
            boolean canSkipDraw=LiveMirrorPolicy.canSkipTextureDraw(covered,hyperMode()||desktopMode(),requiresPixels,
                    secureWindow.kind()!=SecureWindowPolicy.KIND_NONE,activeSurface!=null&&ready,
                    postReclaimPending,wakeGate.pending(),requestedCanvas!=null,inputResize!=null,!canvasCommits.isEmpty());
            LiveMirrorPolicy.TextureMode mode=LiveMirrorPolicy.textureMode(canSkipDraw,
                    refreshRatePolicy.maxRefreshRate()>0f,ribbonBacking.touchBoost(),ribbonScroll,ribbonBacking.sampling());
            // Keep TextureView visible for buffer consumption and cadence. HWUI can
            // skip empty damage under the mirror. Resize veils own the normal alpha.
            float alpha=mode==LiveMirrorPolicy.TextureMode.SAMPLE_ONLY?0f:1f;
            if(texture.getTransitionAlpha()!=alpha)texture.setTransitionAlpha(alpha);
            int visibility=mode==LiveMirrorPolicy.TextureMode.HIDDEN?View.INVISIBLE:View.VISIBLE;
            if(texture.getVisibility()==visibility)return;
            // Leave the surface attached. TextureView latches the latest buffer on
            // return. Never let the gap count as a slow content sample.
            refreshSample.reset();
            texture.setVisibility(visibility);
        }
        void deactivateMirror(){
            if(mirror==null)return;
            if((oneStepMode()||hyperMode()||openCanvasMode()||parallelMode()||desktopMode()||returningFromTiles)&&!paused&&!stopped&&!ending)mirror.handOffToTexture();
            else mirror.deactivate();
        }
        void releaseMirror(){if(mirror!=null)mirror.releaseControl();}
        void destroyMirror(){if(mirror!=null){mirror.destroy();mirror=null;}}
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){if(st==activeSurface){discardPreparedFrame(this);if(scrollLink.contains(this))scrollLink.clear();pendingPhysicalReturn=false;releaseMirror();if(load!=null){loads.cancel(load,android.os.SystemClock.uptimeMillis());load=null;}activeSurface=null;syncKeepScreenOn();postClearFullscreenPreview();postClearResizeVeil();android.util.Log.i("WorkbenchScene","SURFACE_DESTROY "+name);cancelTouch();ready=false;resetFrameCount();lastFrameTimestampNanos=0L;minValidFrameNanos=0L;postReclaimPending=false;postReclaimFrameAfterNanos=0L;sawDeferredZeroTimestampFrame=false;backingProtectionGeneration++;pauseFrameGate.reset();resetWakeState();wakeCoverShown=false;frameTimedOut=false;earlyFrameRecoveryGeneration++;cover.showStatus("正在接续");syncTextureOpacity();}return true;}
        void renewRenderTarget(){
            discardPreparedFrame(this);
            if(scrollLink.contains(this))scrollLink.clear();
            // Some OEMs leave an off-screen consumer with a stale queue after canvas resize.
            // Replace only its render target, keeping the app task and display alive.
            pendingPhysicalReturn=false;releaseMirror();
            cancelTouch();ready=false;resetFrameCount();lastFrameTimestampNanos=0L;minValidFrameNanos=0L;postReclaimPending=false;postReclaimFrameAfterNanos=0L;sawDeferredZeroTimestampFrame=false;backingProtectionGeneration++;pauseFrameGate.reset();resetWakeState();wakeCoverShown=false;frameTimedOut=false;earlyFrameRecoveryGeneration++;activeSurface=null;cover.showStatus("正在接续");
            removeView(texture);texture=new TextureView(StageActivity.this);texture.setOpaque(false);textureOpaque=false;texture.setSurfaceTextureListener(this);
            if(cropApplied)applyTextureCrop();
            addView(texture,0,atOrigin(bufferEdge>0?bufferEdge:-1,bufferEdge>0?bufferEdge:-1));
        }
        @Override public void cancelTouch(){
            if(externalPresenter!=null)externalPresenter.interruptTouchScroll(this);
            if(supportsPlayerBrightness)playerBrightness.cancel(display);
            if(touching&&lastTouch!=null){
                MotionEvent cancel=obtainCancelEvent(lastTouch);
                if(cancel!=null){forwardVerified(this,cancel);cancel.recycle();}
            }
            finishTouch();
        }
        void finishTouch(){
            desktopMouse.release(this);
            touching=false;
            touchMovedBeyondSlop=false;
            stylusGuard.finish(id);
            lastTouchSnapshotAt=0;
            touchDownElapsedMs=0;
            touchDownWallMs=0;
            if(lastTouch!=null){lastTouch.recycle();lastTouch=null;}
        }
    }
    private final class LoadRequest {
        final AppWindow window;final SurfaceTexture texture;int metadataGeneration;
        boolean reusedTask,opened;
        LoadRequest(AppWindow window,SurfaceTexture texture){this.window=window;this.texture=texture;}
        void start(){
            AppWindow w=window;
            if(ending||w.removed||w.activeSurface!=texture||w.load!=this||w.returningToSystem){
                if(w.load==this)w.load=null;
                loads.failed(this,SystemClock.uptimeMillis());
                return;
            }
            metadataGeneration=w.metadataGeneration;
            if(!w.available){
                w.failed=true;w.ready=false;w.launchAuthorized=false;
                if(w.load==this)w.load=null;
                w.cover.showStatus("应用暂不可用 · 配置已保留");failWindowSelection(w,false);loads.failed(this,SystemClock.uptimeMillis());syncRailActivity();return;
            }
            boolean rebind=w.requested;
            opened=false;
            w.failed=false;w.ready=false;
            if(!rebind&&w.display<0&&resizeSurface(w,false,presentation.workspaceFullscreen())
                    &&workspaceMode()==WorkspaceMode.STAGE&&slots.primaryCard(w.id)&&(w.cover.hasPreview()||w.coldHandoff!=null)
                    &&!animating&&!resizing&&w.width.value>0&&w.height.value>0){
                // A cold launch can replace the provisional rail canvas after the slot
                // has settled. Keep the cover in its pane through that layout pass.
                w.pose.applyBounds(w,(float)w.x.value,(float)w.y.value,(float)w.width.value,
                        (float)w.height.value,w.canvasWidth,w.canvasHeight);
            }
            w.requested=true;
            w.resetFrameCount();w.lastFrameTimestampNanos=0L;w.minValidFrameNanos=System.nanoTime();w.postReclaimPending=false;w.postReclaimFrameAfterNanos=0L;w.sawDeferredZeroTimestampFrame=false;w.backingProtectionGeneration++;w.pauseFrameGate.reset();
            w.cover.showStatus("正在接续");w.syncTextureOpacity();
            Surface surface=new Surface(texture);IWorkbenchService remote=service;
            int width=w.canvasWidth,height=w.canvasHeight,dpi=w.canvasDensity,bufferEdge=w.plannedBufferEdge;
            boolean ignoreRestrictions=w.plannedIgnoreRestrictions;
            float outputHz=!rebind&&Build.VERSION.SDK_INT>=34&&externalStageActive()?externalPresenter.outputRefreshRate():0f;
            android.util.Log.i("WorkbenchLoad","START id="+w.id+" rebind="+rebind+" "+w.component);
            worker.execute(()->{
                Bundle response;
                try{
                    if(rebind)response=remote.rebindInstanceSurface(w.windowId,surface,session);
                    else response=openConfiguredLiveWindow(remote,w,surface,width,height,dpi,bufferEdge,ignoreRestrictions,outputHz);
                }
                catch(Exception error){response=new Bundle();response.putString("detail",error.toString());}
                finally{surface.release();}
                Bundle result=response==null?Bundle.EMPTY:response;main.post(()->{
                    long now=android.os.SystemClock.uptimeMillis();
                    reusedTask = result.getBoolean("reusedTask");
                    long frameAfterNanos = result.getLong("frameAfterNanos", 0L);
                    if(result.getBoolean("success")){
                        opened=true;
                        int openedDisplayId=result.getInt("displayId");
                        if(w.activeSurface==texture){
                            if(frameAfterNanos>0L){
                                w.minValidFrameNanos=frameAfterNanos;
                                if(w.frames>0&&!StageReenterPolicy.acceptsFrame(true,openedDisplayId,w.lastFrameTimestampNanos,frameAfterNanos)){
                                    w.resetFrameCount();
                                }
                                if(w.frames>0){w.minValidFrameNanos=0L;w.sawDeferredZeroTimestampFrame=false;}
                            }else{
                                w.minValidFrameNanos=0L;
                            }
                        }
                        loads.opened(this,now,reusedTask);
                        activityProbe.markActive(now);
                        if(w.activeSurface==texture&&w.frames>0){
                            w.pauseFrameGate.onFrame(w.frames);
                            loads.frame(this,now);
                            if(w.load==this)w.load=null;
                            main.post(StageActivity.this::syncRailActivity);
                        }else if(w.activeSurface==texture&&w.sawDeferredZeroTimestampFrame){
                            main.postDelayed(()->{
                                if(ending||w.removed||w.activeSurface!=texture||w.load!=this||!w.ready||w.frames>0||!w.sawDeferredZeroTimestampFrame)return;
                                w.sawDeferredZeroTimestampFrame=false;
                                w.minValidFrameNanos=0L;
                                w.frames=1;
                                w.pauseFrameGate.onFrame(1);
                                loads.frame(this,android.os.SystemClock.uptimeMillis());
                                w.load=null;
                                scheduleLoads();
                                w.showFrame();
                                main.post(StageActivity.this::syncRailActivity);
                            },StageReenterPolicy.ZERO_TIMESTAMP_REVEAL_FALLBACK_MS);
                        }
                    }else{
                        loads.failed(this,now);
                        if(w.load==this)w.load=null;
                    }
                    android.util.Log.i("WorkbenchLoad","OPENED id="+w.id+" ok="+result.getBoolean("success")+" reused="+result.getBoolean("reusedTask")+" frames="+w.frames);
                    if(ending||switchingDefinition)return;
                    if(w.removed){if(result.getBoolean("success"))worker.execute(()->{try{remote.closeLiveWindow(result.getInt("displayId"),session);}catch(Exception ignored){}});scheduleLoads();return;}
                    if(result.getBoolean("success")){
                        if(externalPresenter!=null)externalPresenter.onSessionReady();
                        if(!rebind)w.openedIgnoreRestrictions=ignoreRestrictions;
                        int openedDisplay=result.getInt("displayId");
                        boolean displayChanged=w.display!=openedDisplay;
                        int previousDisplay=w.display;
                        if(displayChanged){
                            focusGate.invalidate();
                            if(rebind&&previousDisplay>0){
                                railActivity.remapDisplay(previousDisplay,openedDisplay);
                                w.activityPaused=railActivity.isPaused(openedDisplay);
                                if(w.supportsPlayerBrightness)playerBrightness.cancel(previousDisplay);
                            }else{
                                railActivity.forget(previousDisplay);railActivity.forget(openedDisplay);w.activityPaused=false;w.pauseEscapeGuard.onResumedOrReset();railActivityFailed=false;
                            }
                            w.clearRailFrame();
                            w.portraitLayout.reset();w.portraitSourceValid=false;w.portraitImeKnown=false;
                            w.portraitImeVisible=false;w.portraitProbedAt=0;
                            w.secureWindow.reset();
                        }
                        w.setLiveDisplay(openedDisplay);
                        if(displayChanged&&rebind){
                            syncPlayerBrightness();
                            syncTransferCatchers();
                        }
                        w.pendingCloseDisplay=-1;
                        w.emptyReleaseOnly=false;
                        if(screenOffPaused)reconcileScreenOffDisplays();
                        w.bufferEdge=result.getInt("bufferEdge");w.sizeRenderTarget();
                        if(result.getBoolean("phoneImeFailed")&&phoneKeyboardRequested())noticePhoneImeFailure();
                        if(rebind&&w.frames==0&&railActivity.inactive(openedDisplay)&&!w.closeAfterOpen){
                            w.pauseFrameGate.resizeResumed(0,0);
                            resumeRailCard(w,StageActivity.this::syncRailActivity,null);
                        }
                        if(w.closeAfterOpen){
                            w.closeAfterOpen=false;
                            if(w.activeSurface==texture&&w.available&&metadataGeneration==w.metadataGeneration){
                                w.ready=true;
                                w.showFrame();
                                syncKeepScreenOn();
                            }
                            closeDesktopWindow(w,openedDisplay);
                            scheduleLoads();
                            return;
                        }
                        if(w.reflowAfterOpen){w.reflowAfterOpen=false;layoutDirty=true;}
                        if(!w.available||metadataGeneration!=w.metadataGeneration){
                            w.failed=true;w.ready=false;
                            if(w.available)retryWindow(w);
                            else{
                                w.launchAuthorized=false;
                                failWindowSelection(w,false);syncRailActivity();
                            }
                            scheduleLoads();return;
                        }
                        if(w.windowId.equals(pendingAppLockWindowId))pendingAppLockWindowId=null;
                        if(w.activeSurface==texture){
                            w.ready=true;
                            if(!rebind&&w.coldHandoff==null&&w.cover.hasPreview()&&workspaceMode()==WorkspaceMode.STAGE&&slots.primaryCard(w.id))
                                w.coldHandoff=new ColdCardHandoff();
                            w.showFrame();syncKeepScreenOn();
                            if(w.frames==0){
                                int recoveryGen=++w.earlyFrameRecoveryGeneration;
                                main.postDelayed(()->{
                                    if(!ending&&!w.removed&&!w.closing&&w.earlyFrameRecoveryGeneration==recoveryGen&&w.ready&&w.frames==0){
                                        recoverWindowFrame(w,true);
                                    }
                                },StageReenterPolicy.EARLY_FRAME_RECOVERY_MS);
                            }
                            boolean choosing=finishLoadedSelection(w,null);
                            refreshPrimaryGrips(w);
                            updateTitle();
                            if(!choosing)focusCurrent();
                            if(oneStepMode()&&oneStepController!=null)oneStepController.syncWindows();
                        }
                    }else{
                        if(w.closeAfterOpen){
                            w.closeAfterOpen=false;
                            w.requested=false;
                            int displayToClose=w.display>0?w.display:w.pendingCloseDisplay;
                            if(displayToClose>0){
                                closeDesktopWindow(w,displayToClose);
                            }else{
                                detachWindow(w,true);
                            }
                            scheduleLoads();
                            return;
                        }
                        w.requested=false;w.failed=true;w.reflowAfterOpen=false;w.minValidFrameNanos=0L;w.postReclaimPending=false;w.postReclaimFrameAfterNanos=0L;w.sawDeferredZeroTimestampFrame=false;w.syncTextureOpacity();
                        if(!rebind&&w.display<0){canvasBudget.release(w.id);w.qualityChosen=false;w.plannedBufferEdge=0;}
                        boolean waitingForUnlock=result.getBoolean("appLockPending");
                        failWindowSelection(w,waitingForUnlock);
                        if(waitingForUnlock)pendingAppLockWindowId=w.windowId;
                        else{
                            w.launchAuthorized=false;
                            if(w.windowId.equals(pendingAppLockWindowId))pendingAppLockWindowId=null;
                        }
                        if(w.activeSurface==texture){
                            w.ready=false;
                            String status=result.getString("userMessage");
                            if(status==null||status.isEmpty()){
                                status=LiveLaunchPolicy.userMessageForFailure(result.getString("detail"));
                            }
                            w.cover.showStatus(status);
                            // After the picker closes, a rejected launch has no editor to take
                            // over its pending IME request. Only the selected failure owns this handoff.
                            if(!waitingForUnlock&&!rebind&&!externalStageActive()&&w.display<0
                                    &&hasWindowFocus()&&w==inputTarget()&&!selection.awaitingOpen()){
                                rebindLiveIme(imeRouteGeneration);
                            }
                        }
                        // A rejected launch may have moved system focus back to the host.
                        // Resolve the current selection, including a later side-card tap.
                        if(oneStepMode()&&pendingAppLockWindowId==null&&!selection.awaitingOpen())focusCurrent();
                    }
                    getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("last_stage_report",result.getString("detail")).apply();
                    changed();scheduleLoads();
                });
            });
        }
    }
    private Bundle openConfiguredLiveWindow(IWorkbenchService remote,AppWindow w,Surface surface,
            int width,int height,int dpi,int bufferEdge,boolean ignoreRestrictions,float outputHz)throws RemoteException{
        if(outputHz>0f){
            try{
                Bundle result=remote.openLiveInstanceForOutput(w.windowId,w.component,w.userId,surface,
                        width,height,dpi,getTaskId(),bufferEdge,ignoreRestrictions,outputHz,session);
                if(result!=null)return result;
            }catch(RemoteException ignored){
                // A helper from before external mode selection still supports the configured call.
            }
        }
        try{
            Bundle configured=remote.openLiveInstanceConfigured(
                    w.windowId,w.component,w.userId,surface,width,height,dpi,getTaskId(),bufferEdge,ignoreRestrictions,session);
            if(configured!=null)return configured;
        }catch(RemoteException ignored){
            // Fall back cleanly if connected to a pre-update helper before re-activation.
        }
        return w.userId==0
                ?remote.openLiveInstanceWithBuffer(w.windowId,w.component,surface,width,height,dpi,getTaskId(),bufferEdge,session)
                :remote.openLiveInstanceForUser(w.windowId,w.component,w.userId,surface,width,height,dpi,getTaskId(),bufferEdge,session);
    }
    private String railActivityKey(AppWindow w){
        if(w==null)return null;
        if(individualActivityMode())return w.windowId;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        return card==null?null:card.id;
    }
    private boolean isWindowKeptActive(AppWindow w){
        String key=railActivityKey(w);
        return key!=null?railActivity.isCardKeptActive(key):railActivity.effectiveKeepActive();
    }
    private boolean isHyperBackgroundActiveShown(AppWindow w){
        if(w==null||w.removed||w.closing||!PlatformCapabilities.supportsRailPause(Build.VERSION.SDK_INT))return false;
        return isWindowKeptActive(w)&&(w.ready||w.requested||w.display>0);
    }
    private boolean shouldAutoLoad(AppWindow w){
        if(w==null||w.removed||w.closing)return false;
        boolean primaryCard=slots.primaryCard(w.id);
        boolean alreadyOpened=w.requested||w.display>=0;
        boolean pendingSelected=selection.awaitingOpen(w.id)||(parallelSelection!=null&&parallelSelection.window()==w);
        if(desktopMode())return RailLazyLoadPolicy.shouldAutoLoad(false,alreadyOpened,false,
                pendingSelected,true,desktop.visible(w.windowId)||isWindowKeptActive(w),false);
        if(spatialMode())return RailLazyLoadPolicy.shouldAutoLoad(false,alreadyOpened,false,
                pendingSelected,true,spatial.active(w.windowId)||isWindowKeptActive(w),false);
        boolean parallel=parallelMode();
        boolean hyper=hyperMode();
        boolean openCanvasActive=openCanvasMode();
        boolean oneStep=oneStepMode()&&oneStepController!=null;
        boolean nonStageTiled=parallel||hyper||openCanvasActive||oneStep;
        int slot=oneStep?oneStepSlot(w):slots.slotOf(w.id);
        boolean visibleTile=(parallel&&parallelTile(w)>=0)
                ||(hyper&&isHyperWindowOnScreen(w.windowId))
                ||(openCanvasActive&&openCanvasSlot(w)>=0)
                ||(oneStep&&(oneStepVideo.owns(w.id)||slot>=1&&slot<=oneStepController.sideSlotCount()));
        String activityKey=railActivityKey(w);
        boolean keepCardActive=activityKey!=null?railActivity.isCardKeptActive(activityKey):railActivity.keepActive();
        if(nonStageTiled&&keepCardActive)visibleTile=true;
        return RailLazyLoadPolicy.shouldAutoLoad(
                primaryCard,alreadyOpened,w.launchAuthorized,pendingSelected,nonStageTiled,visibleTile,keepCardActive);
    }
    private void ensureWindowLoading(AppWindow w,boolean prioritize){
        ensureWindowLoading(w,prioritize,false);
    }
    private void ensureWindowLoading(AppWindow w,boolean prioritize,boolean explicitUserRetry){
        if(ending||w==null||w.removed||w.closing)return;
        if(!w.available){
            w.failed=true;w.ready=false;w.launchAuthorized=false;
            w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(false,false));
            failWindowSelection(w,false);syncRailActivity();
            return;
        }
        w.launchAuthorized=true;
        if(w.ready||service==null)return;
        if(w.failed){
            retryWindow(w,prioritize,explicitUserRetry);
            return;
        }
        if(w.load==null&&w.activeSurface!=null){
            w.load=new LoadRequest(w,w.activeSurface);
            loads.add(w.load);
            w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,true));
        }
        if(w.load!=null&&prioritize)loads.prioritize(w.load);
        scheduleLoads();
    }
    private void ensureCardLoading(AppWindow target,boolean prioritize){
        ensureCardLoading(target,prioritize,false);
    }
    private void ensureCardLoading(AppWindow target,boolean prioritize,boolean explicitUserRetry){
        if(target==null)return;
        // Prioritization prepends. Queue siblings in reverse order and promote the target last.
        List<AppWindow> members=cardMembers(target);
        if(!prioritize)ensureWindowLoading(target,false,explicitUserRetry);
        for(int i=0;i<members.size();i++){
            AppWindow member=members.get(prioritize?members.size()-1-i:i);
            if(member!=target)ensureWindowLoading(member,prioritize,explicitUserRetry);
        }
        if(prioritize)ensureWindowLoading(target,true,explicitUserRetry);
    }
    private void ensurePrimaryCardLoading(){
        AppWindow p=primary();
        if(p!=null)ensureCardLoading(p,true);
    }
    private void enqueueDeferredWindows(){enqueueDeferredWindows(false);}
    private void enqueueDeferredWindows(boolean unopenedOnly){
        if(ending||switchingDefinition||service==null)return;
        for(AppWindow w:windows){
            if(unopenedOnly&&(w.failed||w.requested))continue;
            if(!w.ready&&!w.removed&&!w.closing&&w.load==null&&shouldAutoLoad(w)){
                ensureWindowLoading(w,slots.primaryCard(w.id));
            }
        }
    }
    private void scheduleLoads(){
        main.removeCallbacks(loadTick);
        if(ending||switchingDefinition||stopped||stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning||!loads.busy())return;
        long delay=loads.nextDelayMs(android.os.SystemClock.uptimeMillis());
        if(delay<0)return;
        if(delay==0&&(paused||resizing||externalPicker||(activeDialog!=null&&activeDialog.isShowing())))return;
        main.postDelayed(loadTick,delay);
    }
    private void advanceLoads(){
        if(ending||switchingDefinition||stopped||stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning)return;long now=android.os.SystemClock.uptimeMillis();LoadRequest expired=loads.expire(now);
        if(expired!=null){
            if(expired.window.load==expired)expired.window.load=null;
            if(!expired.window.removed&&expired.window.frames==0){
                if(oneStepReplacement!=null&&oneStepReplacement.incoming==expired.window.id)cancelOneStepReplacement();
                if(selection.needsFirstFrame(expired.window.id)){
                    selection.cancel(expired.window.id);
                    notice("应用暂未显示，已保留原窗口");
                    focusCurrent();syncRailActivity();
                }
                discardExitFrame(expired.window);
                expired.window.frameTimedOut=true;
                expired.window.cover.showStatus("画面未响应 · 点按重试");
                android.util.Log.w("WorkbenchLoad","FRAME_TIMEOUT "+expired.window.component);
                recoverFirstFrame(expired);
            }
        }
        if(!paused&&!resizing&&!externalPicker&&(activeDialog==null||!activeDialog.isShowing())){
            LoadRequest next=loads.next(now);if(next!=null)next.start();
        }
        scheduleLoads();
    }
    private void retryUnresponsiveWindow(AppWindow w){
        w.frameTimedOut=false;
        w.resetWakeState();
        w.wakeCoverShown=false;
        w.failed=true;
        w.ready=false;
        retryWindow(w,true,true);
    }
    private void recoverFirstFrame(LoadRequest request) {
        if (request == null || request.window.activeSurface != request.texture) return;
        recoverWindowFrame(request.window, true);
    }
    private void recoverWindowFrame(AppWindow window, boolean requireZeroFrames) {
        if (ending || window == null || window.removed || window.closing || !window.ready
                || window.display <= 0 || window.bufferEdge != 0 || paused || stopped || externalPicker
                || (activeDialog != null && activeDialog.isShowing()) || service == null) return;
        if (requireZeroFrames && window.frames > 0) return;
        IWorkbenchService remote = service;
        int display = window.display;
        worker.execute(() -> {
            try {
                if (remote.recoverLiveWindowFrame(display, session)) main.post(this::focusCurrent);
            } catch (RemoteException | RuntimeException failure) {
                android.util.Log.w("WorkbenchLoad", "Unable to recover the window frame", failure);
            }
        });
    }

    private static boolean hasRemainingStylusPointer(MotionEvent event,int action){
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)return false;
        int skipIndex=action==MotionEvent.ACTION_POINTER_UP?event.getActionIndex():-1;
        int count=event.getPointerCount();
        int source=event.getSource();
        for(int i=0;i<count;i++){
            if(i==skipIndex)continue;
            if(StylusInputPolicy.isStylusPointer(event.getToolType(i),source))return true;
        }
        return false;
    }
    private boolean handleTouch(AppWindow w,MotionEvent event){
        int action=event.getActionMasked();
        boolean down=action==MotionEvent.ACTION_DOWN;
        long eventTime=event.getEventTime();
        boolean penRemains=hasRemainingStylusPointer(event,action);
        // A split POINTER_DOWN may become a local DOWN in a different pane.
        if(down&&!penRemains&&stylusGuard.ownedByOther(w.id,eventTime))return true;
        if(down){portraitHint.hide();w.portraitInputGeneration++;w.portraitSourceValid=false;}
        if(ending||w.closing||w.removed){if(w.touching)w.cancelTouch();return false;}
        boolean parallel=parallelMode();
        boolean hyper=hyperMode();
        boolean openCanvasActive=openCanvasMode();
        if(w.returningToSystem||w.closeAfterOpen)return true;
        if(desktopMode()&&!desktop.visible(w.windowId)){if(w.touching)w.cancelTouch();return false;}
        // Side-card gestures belong to the workspace, even when the app surface needs recovery.
        if(!floatingControlsMode()&&!slots.primaryCard(w.id)&&!oneStepVideo.owns(w.id)){if(w.touching)w.cancelTouch();return !railHidden()&&handleRailTouch(w,event);}
        if(openCanvasActive){
            if(openCanvas.isOverview()||(openCanvasOverlay!=null&&openCanvasOverlay.isPickingSlot())){
                if(w.touching)w.cancelTouch();
                return false;
            }
            int slot=openCanvasSlot(w);
            if(slot<0){if(w.touching)w.cancelTouch();return false;}
            if(canvasController.handlesPeek(slot,down)){
                if(w.touching)w.cancelTouch();
                if(down&&resizing)return true;
                return canvasController.handlePeek(slot,event);
            }
        }
        if(stageSurfaceBlocksInput(w)){
            if(w.touching)w.cancelTouch();
            if(down)retryStageWindow(w,false,null,-1);
            return true;
        }
        if(parallel&&(parallelTile(w)<0||parallelResizeAxis!=null)){if(w.touching)w.cancelTouch();return false;}
        if(spatialMode()&&(!spatial.isVisible(w.windowId)||spatial.preview())){
            if(w.touching)w.cancelTouch();
            return false;
        }
        if(hyper&&(dockDragging||hyperLift.active()||ribbon.dragging()||!isHyperWindowOnScreen(w.windowId))){if(w.touching)w.cancelTouch();return false;}
        if(hyper&&hyperSession.expandedForInput()&&!w.windowId.equals(hyperSession.focusedWindowId())){
            // A tap on the exposed neighbour restores the split, never click through the peek.
            if(down&&!resizing&&!animating&&!canvasSettling())restoreTemporaryLayout();
            return true;
        }
        // Keep the rest of the stage interactive while another window changes its canvas.
        if(w.inputResize!=null||w.desktopRebinding||w.fullscreenPreview!=null||w.resizeVeilUpdate!=null
                ||hyper&&resizeVeil.covering(w.id)){
            if(w.touching)w.cancelTouch();
            return true;
        }
        if(w.frameTimedOut||w.wakeGate.retryOffered()){
            if(w.touching)w.cancelTouch();
            if(down)retryUnresponsiveWindow(w);
            return true;
        }
        if(w.wakeBlocksInput()){
            if(w.touching)w.cancelTouch();
            return true;
        }
        if(w.ready&&railNeedsResume(w)){
            if(w.touching)w.cancelTouch();
            if(down){
                if(floatingControlsMode()){railActivityFailed=false;syncRailActivity();}
                else resumeRailCard(w,this::focusCurrent,null,w,false);
            }
            return true;
        }
        boolean switched=false;
        boolean stageSwitch=false;
        if(down){
            if(desktopMode()){
                if(!w.ready){select(w);return true;}
                if(desktop.front()!=desktop.get(w.windowId)||slots.primary()!=w.id){
                    switched=true;
                    focusDesktop(w);
                    // Content taps switch windows without rebuilding the Dock.
                    desktopController.syncTaskbar();
                    drawDesktopWindows();
                    syncDisplayMirrors();
                    main.post(this::saveState);
                }
            }else if(spatialMode()){
                if(!w.ready){select(w);return true;}
                if(board.enterApp()||!w.windowId.equals(spatial.focusedId())||slots.primary()!=w.id){
                    switched=true;
                    focusSpatial(w);
                    drawSpatialWindows();
                    main.post(this::saveState);
                }
            }else if(parallel){
                cancelParallelSelection();
                if(!w.ready){if(w.touching)w.cancelTouch();select(w);return true;}
                selection.clear();
                if(parallelFocus!=w){
                    switched=true;
                    focusParallelWindow(w,false);
                    applyParallelFrame();
                }
            }else if(hyper){
                if(!w.ready){if(w.touching)w.cancelTouch();ensureWindowLoading(w,true);focusHyperWindow(w,true);return true;}
                selection.clear();
                HyperRibbonSession.LayoutSnapshot snap=ribbon.layout(false);
                boolean peeking=snap.isPartiallyOffScreen(w.windowId);
                if(peeking){
                    focusHyperWindow(w,true);
                    arrange(true);
                    enqueueDeferredWindows();
                    resizeHyperRebalancedWindows();
                    focusCurrent();refreshDock();syncRailActivity();
                    return true;
                }
                if(!w.windowId.equals(hyperSession.focusedWindowId())){
                    switched=true;
                    AppWindow previous=byWindowId(hyperSession.focusedWindowId());
                    boolean switchingEditor=hyperKeyboardVisible(previous);
                    focusHyperWindow(w,false);
                    updateHandleActions();
                    applyHyperFrame();
                    main.post(this::saveState);
                }
            }else if(openCanvasActive){
                if(!w.ready){if(w.touching)w.cancelTouch();select(w);return true;}
                selection.clear();
                int slot=openCanvasSlot(w);
                boolean slotChanged=slot>=0&&openCanvas.focusSlot(slot);
                if(openCanvasFocus!=w||slotChanged){
                    switched=true;
                    focusOpenCanvasWindow(w);
                    if(slotChanged)arrange(true);
                    else applyOpenCanvasFrame();
                    refreshDock();
                    main.post(this::saveState);
                }
            }else if(oneStepVideo.owns(w.id)){
                if(!oneStepVideo.focused()){
                    keyboard.release(service,session);
                    oneStepVideo.focus(true);
                    syncFocusedScreenOn();
                    switched=true;
                }
            }else if(slots.primary()!=w.id){
                oneStepVideo.focus(false);
                selection.clear();
                cancelOneStepReplacement();
                switched=true;
                stageSwitch=true;
                keyboard.release(service,session);slots.select(w.id);
                syncFocusedScreenOn();
                draft.options(draft.snapshot().options.remember(w.component));
                // arrange already updates the title. Keep geometry and input mapping synchronous.
                arrange(false);
            }else if(oneStepVideo.focused()){
                keyboard.release(service,session);
                oneStepVideo.focus(false);
                syncFocusedScreenOn();
                switched=true;
            }
            // Touches delivered via the non-focusable HostTouchLayer do not steal focus to display 0,
            // avoiding the per-touch focusTopTask + syncInputTransactions stall. Direct host
            // touches and target switches still require a focus request ahead of DOWN.
            // Only reuse an acknowledged, still-current phone-proxy focus. A native
            // monitor press can focus Presentation even without changing the root task.
            boolean proxied=touchLayer!=null&&touchLayer.isDispatching();
            boolean keep=proxied&&(!externalStageActive()
                    ||focusGate.canKeepFocus(w.display,true,hasWindowFocus()));
            if(!keep||switched||focusGate.shouldRequestFocusOnTouch(w.display)){
                focusCurrent();
            }
        }
        if(!w.ready){
            if(stageSwitch){saveState();refreshDock();}
            if(w.touching)w.cancelTouch();
            if(down&&(w.failed||(w.load==null&&!w.retrying)))select(w);
            return true;
        }
        if(w.slice!=null&&action!=MotionEvent.ACTION_CANCEL){
            for(int i=0;i<event.getPointerCount();i++)if(!w.slice.contains(event.getX(i),event.getY(i))){
                w.cancelTouch();
                return true;
            }
        }
        if(down){
            requestUnbufferedTouch(w,event);
            w.cancelTouch();w.touching=true;
            if(ExternalPointerTarget.isMouse(event))desktopMouse.down(w,w.display,event);
            touchForwardedDown=true;
        }
        if(!w.touching)return true;
        if(penRemains)stylusGuard.pen(w.id,event.getDeviceId(),event.getDownTime(),eventTime);
        else if(action==MotionEvent.ACTION_POINTER_UP)stylusGuard.finish(w.id);
        if(action==MotionEvent.ACTION_CANCEL&&w.lastTouch!=null){
            // ViewGroup may deliver ACTION_CANCEL without re-applying child inverse matrix;
            // cancel using the last verified app-local snapshot to avoid physical-screen jumps.
            w.cancelTouch();
            adaptFullscreenPrimary();
            return true;
        }
        MotionEvent mapped=w.cropApplied?obtainUncroppedMotionEvent(w,event):normalizedMouseCopy(event);
        if(mapped!=null&&w.cropApplied&&needsMouseSourceNormalization(mapped))mapped.setSource(InputPolicy.SOURCE_MOUSE);
        MotionEvent toForward=mapped!=null?mapped:event;
        try{
            if(w.supportsPlayerBrightness){
                if(down)playerBrightness.down(w.display,toForward.getX(),toForward.getY(),w.canvasWidth);
                else if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_CANCEL)
                    playerBrightness.cancel(w.display);
                else if(action==MotionEvent.ACTION_MOVE)
                    playerBrightness.move(w.display,toForward.getX(),toForward.getY(),touchSlop,eventTime);
            }
            if(down){
                if(recoverPhoneIme&&externalStageActive()&&externalPresenter!=null
                        &&externalPresenter.canRecoverPhoneIme()){
                    w.touchDownX=toForward.getX();
                    w.touchDownY=toForward.getY();
                    w.touchDownElapsedMs=SystemClock.elapsedRealtime();
                    w.touchDownWallMs=System.currentTimeMillis();
                    w.touchMovedBeyondSlop=!LiveFocusPolicy.ImeHandoff.isSupportedPointer(
                            event.getPointerCount(),event.getToolType(0),event.getButtonState());
                }else{
                    w.touchDownElapsedMs=0;
                    w.touchDownWallMs=0;
                    w.touchMovedBeyondSlop=true;
                }
            }else if(w.touchDownElapsedMs>0){
                if(action==MotionEvent.ACTION_POINTER_DOWN||event.getPointerCount()>1){
                    w.touchMovedBeyondSlop=true;
                }else if((action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP)&&!w.touchMovedBeyondSlop){
                    float dx=toForward.getX()-w.touchDownX,dy=toForward.getY()-w.touchDownY;
                    if(dx*dx+dy*dy>(float)touchSlop*touchSlop)w.touchMovedBeyondSlop=true;
                }
            }
            forwardVerified(w,toForward);
            if(hyperMode()&&(down&&w.ribbonScroll||action==MotionEvent.ACTION_MOVE&&!w.ribbonScroll)){
                w.ribbonScroll=!down;
                if(w.mirror!=null)w.mirror.syncBacking();
            }
            if(transferController!=null){
                if(down&&event.getPointerCount()==1&&!(desktopMode()&&ExternalPointerTarget.isMouse(event))){
                    boolean local=!externalStageActive();
                    if(local&&scene!=null)scene.getLocationOnScreen(transferSceneLoc);
                    float sx=windowTouchSceneX(w,event),sy=windowTouchSceneY(w,event);
                    transferController.onWindowTouchDown(w.display,w.windowId,w.packageName,sx,sy,
                            Math.round(toForward.getX()),Math.round(toForward.getY()),event,local,scrollLink.contains(w),w.preserveSingleHold);
                }else if(action==MotionEvent.ACTION_MOVE){
                    if(event.getPointerCount()>1)transferController.onWindowTouchEnd();
                    else transferController.onWindowTouchMove(windowTouchSceneX(w,event),windowTouchSceneY(w,event));
                }else if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    transferController.onWindowTouchEnd();
                }
            }
            // Keep the focus RPC and DOWN adjacent. The Dock and draft do not affect hit testing.
            if(stageSwitch||(switched&&parallel)){
                if(parallel)main.post(this::saveState);else saveState();
                refreshDock();
            }
            if(down&&!inputGuideShown&&!inputStatusVerified){
                main.removeCallbacks(checkInputStatusTask);
                main.postDelayed(checkInputStatusTask,120);
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                boolean imeTap=recoverPhoneIme&&action==MotionEvent.ACTION_UP&&!w.touchMovedBeyondSlop
                        &&w.touchDownElapsedMs>0&&(event.getFlags()&MotionEvent.FLAG_CANCELED)==0
                        &&eventTime-event.getDownTime()<=ViewConfiguration.getLongPressTimeout()
                        &&canRecoverPhoneIme(w);
                boolean wantHideProbe=imeTap&&phoneImeVisible()&&(imeLayer==null||!imeLayer.hidePending());
                long tapElapsed=w.touchDownElapsedMs,tapWall=w.touchDownWallMs;
                w.finishTouch();
                adaptFullscreenPrimary();
                if(action==MotionEvent.ACTION_UP){
                    long now=SystemClock.uptimeMillis();
                    lastTouchUpAt=now;
                    activityProbe.markActive(now);
                    if(imeTap)phoneImeTap=new PhoneImeTap(w,w.display,w.portraitInputGeneration,
                            dialogNavGeneration,imeRouteGeneration,now,tapElapsed,tapWall,false,wantHideProbe);
                    scheduleImeProbe(w,imeTap?phoneImeTap.delay():220);
                }
            }else{
                if(action!=MotionEvent.ACTION_MOVE||w.lastTouch==null||eventTime-w.lastTouchSnapshotAt>=32L){
                    if(w.lastTouch!=null)w.lastTouch.recycle();
                    w.lastTouch=MotionEvent.obtainNoHistory(toForward);
                    w.lastTouchSnapshotAt=eventTime;
                }
            }
        }finally{
            if(mapped!=null)mapped.recycle();
        }
        return true;
    }
    private void requestUnbufferedTouch(AppWindow w,MotionEvent event){
        if(touchLayer!=null&&touchLayer.isDispatching())touchLayer.requestUnbufferedDispatch(event);
        else w.requestUnbufferedDispatch(event);
    }
    private MotionEvent obtainUncroppedMotionEvent(AppWindow w,MotionEvent event){
        return canvasMotion.obtain(event,w.inverseCropMatrix,w.canvasWidth,w.canvasHeight);
    }
    private static MotionEvent obtainCancelEvent(MotionEvent snapshot){
        if(snapshot==null)return null;
        int action=snapshot.getActionMasked();
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)return null;
        // Preserve the native down time, including sub-millisecond precision, when the
        // snapshot already contains exactly the pointers that are still touching.
        if(action!=MotionEvent.ACTION_POINTER_UP){
            MotionEvent cancel=MotionEvent.obtainNoHistory(snapshot);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            return cancel;
        }
        int[] indices=LiveTouchTracker.cancelIndicesForSnapshot(
                action,snapshot.getPointerCount(),snapshot.getActionIndex());
        if(indices.length==0)return null;
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[indices.length];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[indices.length];
        for(int i=0;i<indices.length;i++){
            MotionEvent.PointerProperties p=new MotionEvent.PointerProperties();
            MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();
            snapshot.getPointerProperties(indices[i],p);
            snapshot.getPointerCoords(indices[i],c);
            props[i]=p;
            coords[i]=c;
        }
        long downTime=LiveTouchTracker.rebuiltCancelDownTime(snapshot.getDownTime());
        return MotionEvent.obtain(downTime,Math.max(downTime,snapshot.getEventTime()),MotionEvent.ACTION_CANCEL,
                indices.length,props,coords,snapshot.getMetaState(),snapshot.getButtonState(),
                snapshot.getXPrecision(),snapshot.getYPrecision(),snapshot.getDeviceId(),
                snapshot.getEdgeFlags(),snapshot.getSource(),snapshot.getFlags());
    }
    private void forwardVerified(AppWindow w,MotionEvent event){
        try{if(service!=null&&w.display>=0)w.touchSender.send(service,w.display,event,session);}
        catch(Exception e){focusGate.invalidate();notice("输入连接中断");}
    }
    private boolean railActivityFailed;
    private boolean individualActivityMode(){return RailActivityPolicy.individual(workspaceMode());}
    private boolean railPrimary(AppWindow w){
        if(oneStepVideo.owns(w.id))return true;
        if(parallelMode())return parallelTile(w)>=0;
        if(desktopMode())return desktop.needsLiveFrame(w.windowId);
        if(spatialMode())return spatial.active(w.windowId);
        if(openCanvasMode())return openCanvasSlot(w)>=0;
        return hyperMode()?isHyperWindowOnScreen(w.windowId):slots.primaryCard(w.id);
    }
    private RailActivityPolicy.Card railCard(AppWindow w){
        WorkspaceCard card=w==null?null:slots.card(w.id);if(card==null)return null;
        if(individualActivityMode()){
            boolean ready=w.ready&&!w.removed&&!w.closing&&w.display>0;
            boolean pauseReady=ready&&w.requestedCanvas==null&&!w.wakeGate.pending()&&w.pauseFrameGate.pauseReady(w.frames);
            int[] displays=w.display>0?new int[]{w.display}:new int[0];
            int[] readyDisplays=ready?displays:new int[0];
            return new RailActivityPolicy.Card(w.windowId,railPrimary(w),ready,pauseReady,displays,readyDisplays);
        }
        List<AppWindow> members=cardMembers(w);
        int[] displays=new int[members.size()];
        int[] readyDisplays=new int[members.size()];
        int count=0,readyCount=0;
        boolean ready=true,pauseReady=true;
        for(AppWindow member:members){
            boolean memberReady=member.ready&&!member.removed&&!member.closing&&member.display>0;
            ready&=memberReady;
            pauseReady&=member.railCanvasReady()&&!member.wakeGate.pending()&&member.pauseFrameGate.pauseReady(member.frames);
            if(member.display>0)displays[count++]=member.display;
            if(memberReady)readyDisplays[readyCount++]=member.display;
        }
        boolean cardReady=ready&&count==members.size();
        return new RailActivityPolicy.Card(card.id,railPrimary(w),cardReady,cardReady&&pauseReady,
                java.util.Arrays.copyOf(displays,count),java.util.Arrays.copyOf(readyDisplays,readyCount));
    }
    private boolean railNeedsResume(AppWindow w){
        if(!railActivity.hasInactive())return false;
        if(individualActivityMode())return w!=null&&w.ready&&railActivity.inactive(w.display);
        WorkspaceCard card=w==null?null:slots.card(w.id);if(card==null)return false;
        if(card.apps.size()<=1)return w.ready&&railActivity.inactive(w.display);
        for(AppWindow member:windows)if(slots.card(member.id)==card&&member.ready&&railActivity.inactive(member.display))return true;
        return false;
    }
    private List<RailActivityPolicy.Card> railCards(){
        List<RailActivityPolicy.Card> result=new ArrayList<>();
        if(individualActivityMode()){
            for(AppWindow w:windows){
                RailActivityPolicy.Card card=railCard(w);
                if(card!=null)result.add(card);
            }
            return result;
        }
        for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i&&slots.representative(w.id)==w.id){RailActivityPolicy.Card card=railCard(w);if(card!=null)result.add(card);}
        return result;
    }
    private boolean railActivitySettled(){
        return started&&!ending&&!paused&&!stopped&&!externalPicker&&!restoring&&!animating&&lastFrameNanos==0&&!resizing&&!canvasSettling()
                &&!layoutDirty&&!railDragArmed&&!trackingRail&&!dockDragging&&!hyperLift.active()&&!ribbon.moving()&&!canvasController.peekDragging()&&(!spatialMode()||!board.moving())&&!desktop.moving()&&!selection.awaitingOpen()&&!selection.awaitingHandoff()
                &&(transferController==null||!transferController.isActiveOverlay())
                &&(splitPreview==null||splitCommitting&&!splitDivider.dragging())
                &&(railRadialMenu==null||!railRadialMenu.isShowing())
                &&(activeDialog==null||!activeDialog.isShowing());
    }
    private boolean railPresentationBlocked(){
        return paused||stopped||screenOffPaused||ending||switchingDefinition
                ||stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning
                ||screenOffCycle!=null&&screenOffCycle.wakeInFlight();
    }
    private void syncRailActivity(){
        if(screenOnDisplays.length>0)syncKeepScreenOn();
        else if(appliedBrightness!=PlayerBrightness.SYSTEM)syncPlayerBrightness();
        if(railActivityFailed||railActivityCalls!=0||railPresentationBlocked()||service==null||draft==null)return;
        if(floatingControlsMode()&&(!started||externalPicker))return;
        boolean showRailPreview=presentation.showsRailPreview(iconRail(),railHidden());
        boolean pendingRotation=false,deferSidePause=false;
        for(AppWindow w:windows){
            if(w.mirror!=null&&w.mirror.awaitingMove()&&!slots.primaryCard(w.id))return;
            if(w.wakeGate.pending())w.completeWakeIfReady();
            // A card paused in the hidden or icon-only rail has no readable live buffer.
            if(w.activityPaused&&w.railPreview==null&&w.ready&&!w.removed&&!w.closing
                    &&showRailPreview&&!railPrimary(w)&&railActivity.isPaused(w.display))w.retainRailFrame(null);
            if(w.railPreview!=null||w.railPreviewGate.waiting()){
                if(w.railPreviewGate.held()&&!railActivity.inactive(w.display)
                        &&(isWindowKeptActive(w)||railPrimary(w)))
                    w.awaitRailFrame(w.railPreviewGate.threshold());
                else w.revealRailFrame();
            }
            if(w.railRotationPending&&!w.activityPaused)pendingRotation=true;
            if(w.railPreviewGate.deferSidePause()&&railPrimary(w))deferSidePause=true;
        }
        boolean settled=!deferSidePause&&railActivitySettled();
        RailActivityPolicy.Request request=railActivity.sync(railCards(),settled);
        if(request==null){
            if(pendingRotation&&settled&&showRailPreview&&!presentation.workspaceFullscreen()
                    &&!fullscreenMotion.active()&&!applyingFullscreenLayout)fitResumedRail();
            return;
        }
        if((spatialMode()||hyperMode())&&!request.active()){
            AppWindow w=byWindowId(request.cardId);
            if(w!=null&&w.activeSurface!=null&&w.railPreview==null&&w.secureWindow.kind()==SecureWindowPolicy.KIND_NONE){
                captureOffscreenPreview(w,request);
                return;
            }
        }
        if(!request.active()&&showRailPreview&&prepareRailPause(request))return;
        Runnable afterFocus=(request.active()||desktopMode())?()->{if(!resumeLoadedSelection(null))focusCurrent();}:null;
        enqueueRailActivity(request,afterFocus,desktopMode()?this::focusCurrent:null,null,null,false);
    }
    // A rotation during pause or fullscreen is applied only on a live,
    // normal rail, with current geometry rather than captured dimensions.
    private void fitResumedRail(){
        for(AppWindow w:windows)if(w.directRotation.blocksSideRailFit(
                w.requestedCanvas,w.canvasCommits.fitted(w.requestedCanvas),
                w.canvasCommits.interactionDeferred(),slots.primaryCard(w.id)))return;
        List<AppWindow> rotated=null;
        for(AppWindow w:windows)if(w.railRotationPending&&w.canvasStale&&canFitRotatedRail(w)){
            if(rotated==null)rotated=new ArrayList<>();
            rotated.add(w);
        }
        if(rotated!=null)resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),
                true,false,false,rotated,true);
    }
    private boolean canFitRotatedRail(AppWindow w){
        if(!w.ready||w.removed||w.closing||w.display<=0||w.activeSurface==null
                ||w.requestedCanvas!=null||w.bufferEdge!=0||w.returningToSystem||w.closeAfterOpen
                ||stylePreviewing||presentation.stageEnlarged()||slots.primaryCard(w.id))return false;
        WorkspaceCard card=slots.card(w.id);
        return card!=null&&WindowCanvasPolicy.fitRotatedRail(workspaceMode(),externalStageActive(),
                presentation.workspaceFullscreen(),card.apps.size(),
                (railActivity.keepActive()||railActivity.hasCardPinnedActive(card.id))&&railActivity.isCardKeptActive(card.id),
                w.activityPaused||railActivity.inactive(w.display));
    }
    // Keep the usual single-window pause synchronous when the last frame is available.
    // On a failed read, keep the whole card live until the copies finish or time out.
    private boolean prepareRailPause(RailActivityPolicy.Request pause){
        if(pause.singleDisplay()>0){
            AppWindow w=windowForDisplay(pause.singleDisplay());
            if(w==null||w.activityPaused)return false;
            boolean retry=w.retryDetachedFrame==w.canvasRevision;
            w.retryDetachedFrame=-1;
            RailFramePreview frame=retry?null:w.captureRailFrame();
            if(w.checkDetachedFrame==w.canvasRevision){
                w.checkDetachedFrame=-1;
                // A slow task can still be letterboxed by WM. Retry once via the existing
                // asynchronous copy, never loop on a genuinely dark video or static app.
                if(frame!=null&&frame.hasTransitionBars()&&!SecureWindowPolicy.isProtected(w.secureWindow.kind())){
                    w.retryDetachedFrame=w.canvasRevision;
                    w.waitForDetachedFrame();
                    railActivity.cancelUndispatchedPause(pause);
                    return true;
                }
            }
            if(frame!=null||w.activeSurface==null||SecureWindowPolicy.isProtected(w.secureWindow.kind())){
                w.retainRailFrame(frame);
                return false;
            }
            new RailPauseRetry(pause,pause.displays(),new RailFramePreview[1]).copy(w,0);
            return true;
        }
        int[] displays=pause.displays();
        RailFramePreview[] frames=new RailFramePreview[displays.length];
        RailPauseRetry retry=null;
        for(int i=0;i<displays.length;i++){
            AppWindow w=windowForDisplay(displays[i]);
            if(w==null||w.activityPaused)continue;
            frames[i]=w.captureRailFrame();
            if(frames[i]==null&&w.activeSurface!=null&&!SecureWindowPolicy.isProtected(w.secureWindow.kind())){
                if(retry==null)retry=new RailPauseRetry(pause,displays,frames);
                retry.copy(w,i);
            }
        }
        if(retry!=null)return true;
        retainRailFrames(displays,frames);
        return false;
    }
    private void retainRailFrames(int[] displays,RailFramePreview[] frames){
        for(int i=0;i<displays.length;i++){
            AppWindow w=windowForDisplay(displays[i]);
            if(w!=null&&!w.activityPaused)w.retainRailFrame(frames[i]);
        }
    }
    private final class RailPauseRetry implements Runnable {
        final RailActivityPolicy.Request pause;
        final int[] displays;
        final RailFramePreview[] frames;
        final RailActivityPolicy.CopyGate copies=new RailActivityPolicy.CopyGate();
        final WorkspaceMode mode=workspaceMode();
        final AppWindow[] members;
        final SurfaceTexture[] surfaces;
        final int[] revisions;
        final long[] previewTickets;
        RailPauseRetry(RailActivityPolicy.Request pause,int[] displays,RailFramePreview[] frames){
            this.pause=pause;this.displays=displays;this.frames=frames;
            members=new AppWindow[displays.length];
            surfaces=new SurfaceTexture[displays.length];
            revisions=new int[displays.length];
            previewTickets=new long[displays.length];
            for(int i=0;i<displays.length;i++){
                AppWindow w=members[i]=windowForDisplay(displays[i]);
                if(w!=null){
                    surfaces[i]=w.activeSurface;
                    revisions[i]=w.canvasRevision;
                    previewTickets[i]=w.secureWindow.previewTicket();
                }
            }
            railActivityCalls++;
            main.postDelayed(this,RailActivityPolicy.CopyGate.TIMEOUT_MS);
        }
        void copy(AppWindow w,int i){
            int width=w.canvasWidth,height=w.canvasHeight;
            SecureWindowPolicy.Tracker protection=w.secureWindow;
            copies.add();
            worker.execute(()->{
                if(copies.finished())return;
                if(!protection.permitsPreview(previewTickets[i])){
                    main.post(this::copyFinished);
                    return;
                }
                StageFrameCopy.copy(surfaces[i],width,height,RailFramePreview.MAX_BUFFER_EDGE,main,image->{
                    if(image!=null){
                        if(!copies.finished()&&current(w,i)&&protection.permitsPreview(previewTickets[i])
                                &&RailFramePreview.hasRibbonContent(image.getWidth(),image.getHeight(),image::getPixel)){
                            frames[i]=RailFramePreview.bufferFrame(w.texture,image,width,height);
                        }else image.recycle();
                    }
                    copyFinished();
                });
            });
        }
        private void copyFinished(){
            if(copies.received())run();
        }
        boolean current(AppWindow w,int i){
            return w!=null&&w.ready&&!w.removed&&!w.closing&&w.display==displays[i]
                    &&w.activeSurface==surfaces[i]&&w.canvasRevision==revisions[i]&&w.railCanvasReady()
                    &&!railPrimary(w)&&railActivity.pendingPause(pause,displays[i]);
        }
        @Override public void run(){
            if(!copies.finish())return;
            main.removeCallbacks(this);
            railActivityCalls--;
            boolean valid=service!=null&&mode==workspaceMode()&&!railPresentationBlocked()&&railActivitySettled();
            for(int i=0;valid&&i<members.length;i++)valid=current(members[i],i);
            if(!valid){
                railActivity.cancelUndispatchedPause(pause);
                if(screenOffPaused)reconcileScreenOffDisplays();
                syncRailActivity();
                return;
            }
            // A sibling can still be waiting after this member delivered its frame.
            for(int i=0;i<members.length;i++){
                if(!members[i].secureWindow.permitsPreview(previewTickets[i]))frames[i]=null;
            }
            retainRailFrames(displays,frames);
            enqueueRailActivity(pause,null,null);
        }
    }
    private void captureOffscreenPreview(AppWindow w,RailActivityPolicy.Request request){
        WorkspaceMode mode=workspaceMode();
        boolean hyper=mode==WorkspaceMode.WORKBENCH_WINDOWS;
        int maxEdge=hyper?RailFramePreview.MAX_BUFFER_EDGE:960;
        int width=w.canvasWidth,height=w.canvasHeight,display=w.display;
        SurfaceTexture texture=w.activeSurface;
        railActivityCalls++;
        worker.execute(()->StageFrameCopy.copy(texture,width,height,maxEdge,main,image->{
            railActivityCalls--;
            // A reversal, mode change or replacement can overtake the worker. Do not hide
            // the incoming pane or attach a frame from its previous surface in that case.
            if(mode!=workspaceMode()||ending||switchingDefinition||w.removed||w.closing||!w.ready
                    ||w.display!=display||w.activeSurface!=texture||w.canvasWidth!=width||w.canvasHeight!=height
                    ||w.requestedCanvas!=null||railPrimary(w)||!railActivitySettled()
                    ||!railActivity.pendingPause(request,display)){
                if(image!=null)image.recycle();
                railActivity.cancelUndispatchedPause(request);
                syncRailActivity();
                return;
            }
            if(image!=null){
                if(w.railPreview==null&&w.secureWindow.kind()==SecureWindowPolicy.KIND_NONE
                        &&(!hyper||RailFramePreview.hasRibbonContent(image.getWidth(),image.getHeight(),image::getPixel))){
                    w.setRailFrame(RailFramePreview.bufferFrame(w.texture,image,width,height));
                }else image.recycle();
            }
            enqueueRailActivity(request,null,null);
        }));
    }
    private void onWorkspaceModeChanged(WorkspaceMode previous,WorkspaceMode current){
        if(previous==WorkspaceMode.ONE_STEP&&oneStepVideo.active()){
            if(activeDialog instanceof SliceEditor)activeDialog.dismiss();
            clearOneStepVideo();
        }
        // Stage sets visibility directly. Match the new mode's initially closed floating Dock
        // even when the previous reveal target was already false.
        dock.resetReveal();
        dock.setRevealDirection(false,false,false);
        if(previous==WorkspaceMode.WORKBENCH_WINDOWS||current==WorkspaceMode.WORKBENCH_WINDOWS){
            for(AppWindow w:windows)w.cover.setSplitStyle(current==WorkspaceMode.WORKBENCH_WINDOWS);
        }
        if(previous==WorkspaceMode.SPATIAL_CANVAS||current==WorkspaceMode.SPATIAL_CANVAS){
            dismissDockInteraction();
            if(activeDialog!=null&&(activeDialog instanceof SliceEditor||activeDialog==spatialWindowMenu
                    ||activeDialog==stageMenuDialog))activeDialog.dismiss();
            refreshWindowCrops();
        }
        hyperResize.cancel();
        emphasis=null;
        scrollLink.clear();
        TransferRelayHub.invalidate(transferController);
        cancelOneStepReplacement();
        selection.clear();
        parallelSelection=null;
        parallelDropTarget=null;parallelDropSourceId=null;parallelInsertPreviewSlot=-1;
        parallelFocus=null;
        adaptiveScene=false;
        parallelTiles.clear();
        cancelHyperDrag();
        if(previous==WorkspaceMode.WORKBENCH_WINDOWS){
            dismissDockInteraction();
            for(AppWindow w:windows)if(w.hyperDots!=null)w.hyperDots.setVisibility(View.GONE);
            if(hyperDividers!=null)hyperDividers.update(null);
        }
        if(previous==WorkspaceMode.PC_DESKTOP){
            if(desktopWindowMenu!=null)desktopWindowMenu.dismiss();
            externalDesktopFullscreen=false;
        }
        if(previous==WorkspaceMode.OPEN_CANVAS)
            for(AppWindow w:windows){
                w.syncPairPreview(false);
                if(w.railPreview!=null)w.railPreview.endOpenCanvasResize();
            }
        openCanvasFocus=null;
        cancelOpenCanvasPeek();
        resetOpenCanvasEmptyMotion();
        if(openCanvasOverlay!=null)openCanvasOverlay.hide();
        if(current==WorkspaceMode.OPEN_CANVAS&&draft!=null){
            openCanvas.restore(slots.activeCardIds(),draft.snapshot().options.openCanvas);
        }else{
            openCanvas.clear();
            if(activeModeController!=null)activeModeController.syncWindows();
        }
        if(current==WorkspaceMode.PARALLEL){
            if(started&&draft!=null){
                parallelTiles.beginRestore(draft.snapshot().options.parallelVisibleCards,
                        restoredParallelVisibleLimit(draft.snapshot().options.parallelVisibleCards));
                parallelTiles.sync(slots.activeCardIds());
                parallelTiles.finishRestore();
            }
            restoreSceneLayout();
            notice("轻点边缘把手打开菜单，向内拉展开快捷键");
        }else if(current==WorkspaceMode.WORKBENCH_WINDOWS){
            syncHyperSession();
            hyperSession.resetOpeningSplit();
            AppWindow currentWindow=primary();
            if(currentWindow!=null&&(hyperSession.size()<=2||hyperSession.snapsToMainWindow())){
                hyperSession.focus(currentWindow.windowId);
                if(hyperSession.snapsToMainWindow()&&scene!=null&&scene.getWidth()>0){
                    hyperSession.scrollToReveal(currentWindow.windowId,scene.getWidth(),hyperViewportHeight(),
                            stageDensity(),presentation.workspaceFullscreen());
                }
            }
            if(previous==WorkspaceMode.STAGE)prepareSplitEntry(currentWindow);
        }else if(current==WorkspaceMode.OPEN_CANVAS){
            AppWindow cur=primary();
            if(cur!=null&&slots.card(cur.id)!=null&&openCanvas.acceptsInput(slots.card(cur.id).id))
                openCanvasFocus=cur;
            notice("全景屏：轻点或拉动露边切换，点 + 添入应用");
        }else if(current==WorkspaceMode.PC_DESKTOP){
            AppWindow chosen=primary();
            if(chosen!=null)desktop.raise(desktopWindow(chosen));
            notice("左侧打开工作台菜单 · 开始键打开应用");
        }else if(current==WorkspaceMode.SPATIAL_CANVAS){
            AppWindow chosen=primary();
            if(chosen!=null)spatial.enter(chosen.windowId);
            notice("轻点窗口顶边三点可拼装，拖动可移动");
        }else if(current==WorkspaceMode.ONE_STEP){
            // Top machined rail & recessed empty slots self-explain without obscuring app bottom bars.
        }
        if(transferController!=null)transferController.setOneStepTheme(current==WorkspaceMode.ONE_STEP);
        keyboard.release(service,session);
        if(transferController!=null)transferController.cancel();
        if(toolbar!=null)toolbar.cancelActiveTouch();
        if(floatingHub!=null)floatingHub.cancelDrag();
        uriCommandGeneration++;uriRecents.cancel();
        cancelPresentationTouches();
        railActivityFailed=false;
        railActivity.setWorkspaceMode(current);
        enqueueDeferredWindows();
        focusCurrent();
        syncRailActivity();
    }
    private void updateRailPausedVisuals(){
        long nowMs=android.os.SystemClock.uptimeMillis();
        for(AppWindow w:windows){
            boolean pausedNow=railActivity.isPaused(w.display);
            w.activityPaused=pausedNow;
            if(pausedNow)w.pauseEscapeGuard.onPaused(nowMs);
            else w.pauseEscapeGuard.onResumedOrReset();
        }
        syncPlayerBrightness();
        applyFrame();
        if(oneStepMode()&&oneStepController!=null)oneStepController.syncWindows();
        syncTransferCatchers();
    }
    private void reapplyPausedRailWindow(AppWindow w){
        IWorkbenchService remote=service;
        if(remote==null||w==null||w.removed||w.closing||w.display<=0||ending||paused||stopped
                ||railActivityCalls!=0||isWindowKeptActive(w)
                ||railPrimary(w)||!railActivity.isPaused(w.display))return;
        int display=w.display;
        worker.execute(()->{
            try{remote.setLiveWindowsActive(new int[]{display},false,session);}
            catch(Exception ignored){}
        });
    }
    private AppWindow windowForDisplay(int display){
        if(display<=0)return null;
        for(AppWindow w:windows)if(w.display==display)return w;
        return null;
    }
    private static int[] extractEmptyDisplays(Bundle response,int[] requestedDisplays){
        if(response==null||requestedDisplays==null||requestedDisplays.length==0)return new int[0];
        return LiveWindowActivity.resolveEmptyDisplays(
                response.getIntArray("emptyDisplays"),
                response.getIntArray("missingDisplays"),
                response.getString("detail"),
                requestedDisplays);
    }
    private static int[] extractMissingDisplays(Bundle response,int[] requestedDisplays,int[] emptyDisplays){
        if(response==null||requestedDisplays==null||requestedDisplays.length==0)return emptyDisplays==null?new int[0]:emptyDisplays;
        int[] explicit=response.getIntArray("missingDisplays");
        if(explicit==null||explicit.length==0)return emptyDisplays==null?new int[0]:emptyDisplays;
        int[] merged=new int[requestedDisplays.length];
        int count=0;
        if(emptyDisplays!=null)for(int id:emptyDisplays){
            if(id>0&&containsDisplay(requestedDisplays,id)&&!containsDisplayCount(merged,count,id))merged[count++]=id;
        }
        for(int id:explicit){
            if(id>0&&containsDisplay(requestedDisplays,id)&&!containsDisplayCount(merged,count,id))merged[count++]=id;
        }
        return count==merged.length?merged:java.util.Arrays.copyOf(merged,count);
    }
    private static boolean containsDisplayCount(int[] displays,int count,int display){
        for(int i=0;i<count;i++)if(displays[i]==display)return true;
        return false;
    }
    private boolean sameCardWindow(AppWindow a,AppWindow b){
        if(a==null||b==null)return false;
        if(a==b)return true;
        WorkspaceCard card=slots.card(a.id);
        return card!=null&&card==slots.card(b.id);
    }
    private boolean isWindowActivelyWanted(AppWindow w){
        if(w==null||w.removed||w.closing)return false;
        if(railPrimary(w)||desktopMode())return true;
        if(parallelMode()){
            if(parallelTile(w)>=0)return true;
            return parallelSelection!=null&&sameCardWindow(parallelSelection.window(),w);
        }
        if(openCanvasMode())return openCanvasSlot(w)>=0;
        int pendingId=selection.awaitingOpenWindowId();
        if(pendingId==w.id)return true;
        if(pendingId!=-1){
            AppWindow target=byId(pendingId);
            if(sameCardWindow(target,w))return true;
        }
        return false;
    }
    private ParallelSelection preserveParallelSelectionForReopen(List<AppWindow> emptyWindows){
        if(!parallelMode()||parallelSelection==null)return null;
        ParallelSelection selected=parallelSelection;
        AppWindow target=selected.window();
        if(target==null||target.removed||target.closing)return null;
        boolean matches=false;
        for(AppWindow ew:emptyWindows)if(sameCardWindow(target,ew)){matches=true;break;}
        if(!matches)return null;
        Runnable staleAfter=selected.after();
        if(staleAfter!=null){
            parallelSelection=new ParallelSelection(target,selected.placement(),selected.drop(),null);
            TransferPreparation pending=transferPreparation;
            if(pending!=null&&pending.selected==staleAfter){
                pending.onFailed.accept("目标窗口已关闭，正在重新打开");
            }
        }
        return parallelSelection;
    }
    private boolean prepareEmptyWindowForReopen(AppWindow w,int display,boolean quietForget,String status){
        if(w==null||w.removed||w.closing||w.display!=display)return false;
        if(quietForget)railActivity.forgetQuietly(display);
        else railActivity.forget(display);
        w.activityPaused=false;
        w.pauseEscapeGuard.onResumedOrReset();
        w.resetWakeState();
        w.wakeCoverShown=false;
        w.frameTimedOut=false;
        w.clearRailFrame();
        w.deactivateMirror();
        w.emptyReleaseOnly=true;
        w.failed=true;
        w.ready=false;
        WorkbenchNotificationListener.prune(this);
        if(status!=null)w.cover.showStatus(status);
        w.syncTextureOpacity();
        syncDisplayMirror(w);
        return true;
    }
    private void onActivityFailure(RailActivityPolicy.Request request,List<AppWindow> members){
        // Failed wakes still need a deliberate retry. Failed pauses are blocked per display.
        railActivityFailed=request.active();
        if(!railActivity.reportFailure(request))return;
        boolean primaryCard=!members.isEmpty()&&railPrimary(members.get(0));
        showActivityFailure(request.active(),primaryCard);
    }
    private void showActivityFailure(boolean resume,boolean primaryCard){
        if(resume)notice(primaryCard||desktopMode()?"恢复窗口失败，请重试":"恢复侧栏失败，请重试");
        else notice(desktopMode()?"暂停窗口失败，已保留当前画面":"暂停侧栏失败，已保留当前画面");
    }
    private void enqueueRailActivity(RailActivityPolicy.Request request,Runnable resumed,Runnable cancelled){
        enqueueRailActivity(request,resumed,cancelled,null,null,false);
    }
    private void enqueueRailActivity(RailActivityPolicy.Request request,Runnable resumed,Runnable cancelled,
            String recoverWindow,AppWindow requestedTarget,boolean selectOnMissing){
        IWorkbenchService remote=service;
        if(remote==null){boolean current=railActivity.complete(request,false);if(current){railActivityFailed=true;notice(desktopMode()?"恢复窗口失败，请重试":"恢复侧栏失败，请重试");if(cancelled!=null)cancelled.run();}return;}
        int[] displays=request.displays();
        List<AppWindow> members=new ArrayList<>();
        int[] preWakeFrames=new int[displays.length];
        for(int display:displays){
            AppWindow w=windowForDisplay(display);
            if(w!=null){preWakeFrames[members.size()]=w.frames;members.add(w);}
        }
        if(!request.active()&&(spatialMode()||hyperMode())){
            // Both modes use asynchronous copies regardless of the Stage rail style.
            // A rapid re-pause may overtake the previous resume's posted preview removal.
            for(AppWindow w:members){
                w.railPreviewGate.reset();
                w.railPreviewClearPosted=false;
            }
        }
        railActivityCalls++;worker.execute(()->{
            long requestedAt=System.nanoTime();
            Bundle result;
            try{
                result=recoverWindow==null?remote.setLiveWindowsActive(displays,request.active(),session)
                        :remote.recoverPausedLiveWindow(displays[0],recoverWindow,session);
                if(result==null)result=new Bundle();
            }
            catch(Exception error){result=new Bundle();result.putString("detail",error.toString());}
            Bundle response=result;main.post(()->{
                boolean success=response.getBoolean("success");
                int[] emptyDisplays=success?new int[0]:extractEmptyDisplays(response,displays);
                int[] missingDisplays=success?new int[0]:extractMissingDisplays(response,displays,emptyDisplays);
                boolean hasMissing=!success&&missingDisplays.length>0;
                RailActivityPolicy.Completion completion=railActivity.finish(request,success);
                boolean current=completion.current();railActivityCalls--;
                if(ending)return;
                // A successful resume or a rolled-back pause can start producing real frames again.
                boolean mayBeLive=request.active()?success:(!success&&!hasMissing);
                boolean stateChanged=response.getBoolean("stateChanged",true);
                int[] changedDisplays=request.active()&&success?response.getIntArray("changedDisplays"):null;
                if(mayBeLive){
                    for(int i=0;i<members.size();i++){
                        AppWindow w=members.get(i);
                        if(w.removed)continue;
                        boolean displayChanged=changedDisplays!=null?containsDisplay(changedDisplays,w.display):stateChanged;
                        if(request.active()&&!displayChanged){
                            if(w.railPreview!=null&&!w.railPreviewGate.waiting()&&!w.wakeGate.pending())w.clearRailFrame();
                            continue;
                        }
                        int startFrames=i<preWakeFrames.length?preWakeFrames[i]:w.frames;
                        w.beginWakeTransition(requestedAt,startFrames,request.active()&&w.railPreview==null);
                    }
                }else if(!request.active()&&success){
                    for(AppWindow w:members)if(!w.removed)w.resetWakeState();
                }
                if(completion.refreshVisuals())updateRailPausedVisuals();
                if(screenOffPaused){
                    if(mayBeLive)reconcileScreenOffDisplays(displays);
                    else reconcileScreenOffDisplays();
                }
                if(current&&success){
                    if(resumed!=null)resumed.run();
                }else if(current&&!success){
                    String empty=response.getString("emptyWindowId");
                    if(recoverWindow==null&&empty!=null&&request.active()&&members.size()==1&&service==remote
                            &&canRecoverPausedTask(members.get(0),displays[0],request.cardId,empty)){
                        enqueueRailActivity(request,resumed,cancelled,empty,requestedTarget,selectOnMissing);
                        return;
                    }
                    if(hasMissing){
                        android.util.Log.w("WorkbenchScene","RAIL_ACTIVITY_EMPTY active="+request.active()
                                +" empty="+java.util.Arrays.toString(emptyDisplays)
                                +" missing="+java.util.Arrays.toString(missingDisplays)
                                +" detail="+response.getString("detail"));
                        handleEmptyRailDisplays(request,members,emptyDisplays,missingDisplays,true,resumed,cancelled,requestedTarget,selectOnMissing);
                    }else{
                        android.util.Log.w("WorkbenchScene","RAIL_ACTIVITY_FAILED active="+request.active()
                                +" displays="+java.util.Arrays.toString(displays)
                                +" detail="+response.getString("detail"));
                        onActivityFailure(request,members);
                        if(cancelled!=null)cancelled.run();
                    }
                }else if(hasMissing){
                    handleEmptyRailDisplays(request,members,emptyDisplays,missingDisplays,false,resumed,cancelled,requestedTarget,selectOnMissing);
                }else{
                    if(cancelled!=null)cancelled.run();
                    if(recoverWindow!=null&&!paused&&!stopped&&!switchingDefinition)focusCurrent();
                }
                if(desktopMode()&&completion.refreshVisuals()){focusCurrent();saveState();}
                if(railActivityCalls==0)syncRailActivity();
            });
        });
    }
    private void handleEmptyRailDisplays(RailActivityPolicy.Request request,List<AppWindow> members,
            int[] emptyDisplays,int[] missingDisplays,boolean current,Runnable resumed,Runnable cancelled,
            AppWindow requestedTarget,boolean selectOnMissing){
        boolean foreground=!paused&&!stopped&&!ending&&!switchingDefinition&&!screenOffPaused;
        List<AppWindow> emptyWindows=new ArrayList<>();
        String status=current&&request.active()&&foreground?"正在重新打开":"应用已结束 · 点按重新打开";
        // Only displays verified to have zero root tasks may be auto-released non-destructively.
        // Non-empty displays whose topActivity is temporarily absent remain pending for revalidation.
        for(int display:emptyDisplays){
            AppWindow w=windowForDisplay(display);
            if(prepareEmptyWindowForReopen(w,display,!current,status))emptyWindows.add(w);
        }
        if(emptyWindows.isEmpty()){
            if(current){
                onActivityFailure(request,members);
                if(cancelled!=null)cancelled.run();
            }else if(cancelled!=null)cancelled.run();
            return;
        }
        railActivityFailed=false;
        updateRailPausedVisuals();
        if(!request.active()){
            // The pause transaction rejected atomically before hiding any surviving member.
            for(AppWindow member:members){
                if(!member.removed&&!member.closing&&!emptyWindows.contains(member)&&!member.activityPaused){
                    railActivity.resumed(member.display);
                }
            }
            if(cancelled!=null)cancelled.run();
            return;
        }
        boolean hasSurvivingPaused=false;
        for(AppWindow member:members){
            if(!member.removed&&!member.closing&&!emptyWindows.contains(member)&&member.ready&&railActivity.inactive(member.display)){
                hasSurvivingPaused=true;
                break;
            }
        }
        ParallelSelection preservedParallel=preserveParallelSelectionForReopen(emptyWindows);
        if(!current||!foreground){
            // Never discard a still-valid parallelSelection on a stale or backgrounded callback.
            if(preservedParallel==null&&!parallelMode()&&cancelled!=null)cancelled.run();
            if(foreground){
                for(AppWindow ew:emptyWindows){
                    if(ew.failed&&!ew.retrying&&ew.load==null&&isWindowActivelyWanted(ew)){
                        retryWindow(ew,railPrimary(ew)||preservedParallel!=null,false);
                    }
                }
            }
            return;
        }
        boolean explicitUserAction=requestedTarget!=null;
        if(!hasSurvivingPaused){
            if(preservedParallel!=null){
                notice("正在重新打开 "+preservedParallel.window().name);
            }else if(selectOnMissing&&!floatingControlsMode()){
                AppWindow selectionTarget=requestedTarget!=null&&emptyWindows.contains(requestedTarget)
                        ?requestedTarget:emptyWindows.get(0);
                if(selection.reopen(selectionTarget.id))notice("正在重新打开 "+selectionTarget.name);
            }else if(cancelled!=null){
                cancelled.run();
            }
            for(AppWindow ew:emptyWindows){
                if(ew.failed&&!ew.retrying&&ew.load==null&&(selectOnMissing||isWindowActivelyWanted(ew))){
                    retryWindow(ew,railPrimary(ew)||selection.awaitingOpen(ew.id)||selectOnMissing||preservedParallel!=null,explicitUserAction);
                }
            }
            return;
        }
        // Mixed multi-member card: at least one sibling is still alive and paused while another is empty.
        if(preservedParallel!=null){
            notice("正在重新打开 "+preservedParallel.window().name);
        }else if(selectOnMissing&&requestedTarget!=null&&!requestedTarget.removed&&!requestedTarget.closing
                &&!floatingControlsMode()&&!slots.primaryCard(requestedTarget.id)){
            if(selection.reopen(requestedTarget.id))notice("正在重新打开 "+requestedTarget.name);
        }
        if(preservedParallel==null&&(!selectOnMissing||!parallelMode())&&cancelled!=null)cancelled.run();
        for(AppWindow ew:emptyWindows){
            if(ew.failed&&!ew.retrying&&ew.load==null&&(selectOnMissing||isWindowActivelyWanted(ew))){
                retryWindow(ew,true,explicitUserAction);
            }
        }
    }
    // One speculative bitmap per stage. Never wait for a copy or delay the pause transaction.
    private PreparedFrame preparedFrame;
    private final class PreparedFrame implements Runnable {
        final AppWindow window;
        final SurfaceTexture surface;
        final int display,revision,generation,width,height;
        int frames;
        long timestamp;
        PreviewCopy<Surface,Bitmap> job;
        Bitmap bitmap;

        PreparedFrame(AppWindow w){
            window=w;surface=w.activeSurface;display=w.display;
            revision=w.canvasRevision;generation=w.backingProtectionGeneration;
            width=w.canvasWidth;height=w.canvasHeight;
        }
        boolean current(){
            AppWindow w=window;
            return preparedFrame==this&&!paused&&!stopped&&!ending&&!switchingDefinition
                    &&!floatingControlsMode()&&!iconRail()&&!railHidden()&&!slots.primaryCard(w.id)
                    &&w.ready&&!w.removed&&!w.closing&&!w.activityPaused&&!isWindowKeptActive(w)
                    &&w.railPreview==null&&w.requestedCanvas==null&&w.bufferEdge==0&&w.region==null
                    &&w.activeSurface==surface&&w.display==display&&w.canvasRevision==revision
                    &&w.backingProtectionGeneration==generation&&w.lastFrameTimestampNanos==timestamp
                    &&w.frames==frames&&w.canvasWidth==width&&w.canvasHeight==height
                    &&w.texture.getWidth()==width&&w.texture.getHeight()==height
                    &&!SecureWindowPolicy.isProtected(w.secureWindow.kind());
        }
        @Override public void run(){
            frames=window.frames;
            timestamp=window.lastFrameTimestampNanos;
            if(!current()||!animating||!RailFramePreview.stationary(timestamp,System.nanoTime()))return;
            job=RailFramePreview.prepare(surface,width,height,main,icons,image->{
                if(current())bitmap=image;
                else image.recycle();
            });
        }
    }
    private void discardPreparedFrame(AppWindow w){
        if(preparedFrame!=null&&preparedFrame.window==w)discardPreparedFrame();
    }
    private void discardPreparedFrame(){
        PreparedFrame old=preparedFrame;
        if(old==null)return;
        preparedFrame=null;
        if(old.job!=null)old.job.cancel();
        main.removeCallbacks(old);
        if(old.bitmap!=null)old.bitmap.recycle();
    }
    private void prepareOutgoingFrame(AppWindow previous){
        discardPreparedFrame();
        if(paused||stopped||ending||floatingControlsMode()||previous==null||previous.activeSurface==null||previous.frames<=0
                ||!animating||previous.refreshSample.videoClient||previous.bufferEdge!=0||previous.region!=null
                ||iconRail()||railHidden()||slots.primaryCard(previous.id)||isWindowKeptActive(previous))return;
        preparedFrame=new PreparedFrame(previous);
        // Let focus changes settle. Any new frame between the copy and pause invalidates it.
        main.postDelayed(preparedFrame,300);
    }
    private RailFramePreview takePreparedFrame(AppWindow w){
        PreparedFrame copy=preparedFrame;
        if(copy==null||copy.window!=w||copy.bitmap==null||!copy.current())return null;
        Bitmap image=copy.bitmap;
        copy.bitmap=null;
        return RailFramePreview.fromBitmap(w.texture,image,w.canvasWidth,w.canvasHeight);
    }
    private boolean canRecoverPausedTask(AppWindow w,int display,String cardId,String emptyWindow){
        if(!emptyWindow.equals(w.windowId)||w.display!=display||!selection.canRecoverPaused(w.id)
                ||paused||stopped||switchingDefinition||floatingControlsMode()||stageSurfaceBlocksInput(w)
                ||w.removed||w.closing||w.retrying||!w.ready||!w.available||w.activeSurface==null)return false;
        WorkspaceCard card=slots.card(w.id);
        return card!=null&&card.id.equals(cardId)&&cardMembers(w).size()==1;
    }
    private void resumeRailCard(AppWindow w,Runnable resumed,Runnable cancelled){
        resumeRailCard(w,resumed,cancelled,null,false);
    }
    private void resumeRailCard(AppWindow w,Runnable resumed,Runnable cancelled,AppWindow requestedTarget,boolean selectOnMissing){
        railActivityFailed=false;RailActivityPolicy.Request request=railActivity.resume(railCard(w));
        if(request==null)resumed.run();else enqueueRailActivity(request,resumed,cancelled,null,requestedTarget,selectOnMissing);
    }
    // Opening may finish after onPause. Keep the original selection token until foreground
    // presentation is possible, so a cancellation or a newer tap can still supersede it.
    private boolean finishLoadedSelection(AppWindow w,int[] awakened){
        if(w==null||!w.ready||w.removed||w.closing||railPresentationBlocked())return false;
        ParallelSelection selected=parallelSelection;
        if(selected!=null&&parallelMode()){
            AppWindow target=selected.window();
            boolean sameCard=sameCardWindow(target,w);
            if(sameCard&&target!=null&&target.ready&&!target.removed&&!target.closing&&!stageSurfaceBlocksInput(target)){
                if(railNeedsResume(target)){
                    resumeRailCard(target,()->{
                        if(parallelSelection==selected&&parallelMode())commitParallelSelection(selected);
                    },()->{if(parallelSelection==selected)cancelParallelSelection();},target,false);
                }else{
                    commitParallelSelection(selected);
                }
                return true;
            }
            return false;
        }
        int awaitingId=selection.awaitingOpenWindowId();
        if(awaitingId==-1)return false;
        AppWindow target=byId(awaitingId);
        if(target==null||target.removed||target.closing)return false;
        boolean sameCard=target==w||(slots.card(target.id)!=null&&slots.card(target.id)==slots.card(w.id));
        if(!sameCard||!target.ready)return false;
        if(target.frames==0&&target.load!=null&&!target.frameTimedOut&&workspaceMode()==WorkspaceMode.STAGE
                &&slots.slotOf(target.id)>0&&slots.card(target.id)!=null&&slots.card(target.id).apps.size()==1
                &&target.cover.getVisibility()==View.VISIBLE&&target.isShown()&&target.getAlpha()>0f
                &&!iconRail()&&!railHidden()&&primary()!=null&&primary().ready&&primary().frames>0
                &&selection.awaitRailFrame(target.id))return true;
        StageSelection.Request openedSelection=selection.takeOpenedIf(id->id==target.id);
        if(openedSelection==null)return false;
        // A confirmed single-window wake already performed the visibility transaction.
        if(target==w&&awakened!=null&&railActivityCalls==0&&!floatingControlsMode()&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)
                &&slots.card(w.id)!=null&&slots.card(w.id).apps.size()==1){
            for(int id:awakened)if(id==w.display){
                railActivityFailed=false;
                selectNow(w,openedSelection.after,openedSelection.directedTarget);
                return true;
            }
        }
        select(target,openedSelection.after,null,0,openedSelection.directedTarget);
        return true;
    }
    private boolean resumeLoadedSelection(int[] awakened){
        if(parallelSelection!=null&&parallelMode())return finishLoadedSelection(parallelSelection.window(),awakened);
        int awaitingId=selection.awaitingOpenWindowId();
        return awaitingId!=-1&&finishLoadedSelection(byId(awaitingId),awakened);
    }
    private void selectRailWindow(AppWindow w){
        int target=-1;
        if(workspaceMode()==WorkspaceMode.STAGE&&slots.slotOf(w.id)>0&&slots.card(w.id).apps.size()==1)
            target=slots.directedTarget(slots.primary());
        // Commit the slot on the tap. A late launch must never promote this card a second time.
        if(target<0&&workspaceMode()==WorkspaceMode.STAGE&&slots.slotOf(w.id)>0&&!w.ready&&w.available
                &&!w.failed&&!railPresentationBlocked()&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)){
            if(!prepareSelection(w,null))return;
            selectNow(w,null,target,false,true);
            if(w.load!=null){loads.confirmTap(w.load);scheduleLoads();}
            return;
        }
        selectTappedWindow(w,null,target);
    }
    private void selectTappedWindow(AppWindow w,Runnable after,int directedTarget){
        select(w,after,null,0,directedTarget);
        // Unopened cards have no active displays to resume. Defer to the normal path if the
        // selection was blocked, a surface is missing or a previous launch is still in flight.
        if(!ending&&!w.removed&&!w.closing&&!w.ready&&w.load!=null&&selection.awaitingOpen(w.id)
                &&!floatingControlsMode()&&!stageSurfaceBlocksInput(w)){
            loads.confirmTap(w.load);
            scheduleLoads();
        }
    }
    private void select(AppWindow w){select(w,null,null,0);}
    private void select(AppWindow w,Runnable after){select(w,after,null,0);}
    private boolean prepareSelection(AppWindow w,NotificationRoutes.Opening notificationOpening){
        if(ending||switchingDefinition||w.removed||w.closing||w.returningToSystem||w.closeAfterOpen)return false;
        if(notificationOpening==null&&pendingNotification!=null&&pendingNotification.route.window().id()!=w.id)
            finishNotification(null);
        if(transferController!=null)transferController.onSelection(w.id);
        if(oneStepReplacement!=null&&oneStepReplacement.incoming!=w.id)cancelOneStepReplacement();
        return true;
    }
    private void select(AppWindow w,Runnable after,NotificationRoutes.Opening notificationOpening,int notificationAttempt){
        select(w,after,notificationOpening,notificationAttempt,-1);
    }
    private void select(AppWindow w,Runnable after,NotificationRoutes.Opening notificationOpening,int notificationAttempt,int directedTarget){
        if(directedTarget>=0&&workspaceMode()!=WorkspaceMode.STAGE)return;
        if(!prepareSelection(w,notificationOpening))return;
        if(oneStepVideo.owns(w.id)&&w.ready&&!railNeedsResume(w)&&!stageSurfaceBlocksInput(w)){
            selectNow(w,after);
            return;
        }
        if(stageSurfaceBlocksInput(w)){
            if(stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning)selection.defer(w.id,after,directedTarget);
            else retryStageWindow(w,true,after,directedTarget);
            return;
        }
        if(desktopMode()){
            focusDesktop(w);
            railActivityFailed=false;
            ensureWindowLoading(w,true);
            drawDesktopWindows();
            syncRailActivity();
            focusCurrent();
            refreshDock();
            saveState();
            if(after!=null)after.run();
            return;
        }
        if(spatialMode()){
            syncSpatialWindows();
            focusSpatial(w);
            railActivityFailed=false;
            board.align(w.windowId);
            ensureWindowLoading(w,true);
            if(after!=null)after.run();
            return;
        }
        if(parallelMode()){selectParallelWindow(w,after,notificationOpening,notificationAttempt);return;}
        if(hyperMode()){
            boolean focusChanged=focusHyperWindow(w,true);
            ensureWindowLoading(w,true);
            Runnable show=()->{
                if(!hyperMode()||w.removed||w.closing||!w.windowId.equals(hyperSession.focusedWindowId())){
                    onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
                    return;
                }
                arrange(true);
                resizeHyperRebalancedWindows();
                enqueueDeferredWindows(true);
                focusCurrent();
                refreshDock();
                if(after!=null)after.run();
                // A Dock selection can move focus without starting a layout animation.
                if(focusChanged&&!animating&&!resizing)main.post(this::saveState);
            };
            if(railNeedsResume(w))resumeRailCard(w,show,()->handleNotificationResumeCancelled(notificationOpening,notificationAttempt,w));
            else show.run();
            syncRailActivity();
            return;
        }
        if(openCanvasMode()){selectOpenCanvasWindow(w,null,after,notificationOpening,notificationAttempt);return;}
        if(w.ready&&railPresentationBlocked()){selection.awaitOpen(w.id,after,directedTarget);return;}
        if(w.ready&&w.frames==0&&w.load!=null&&!w.frameTimedOut&&notificationOpening==null
                &&workspaceMode()==WorkspaceMode.STAGE&&selection.keepRailWait(w.id,after,directedTarget))return;
        StageSelection.Request request=selection.beginResume(w.id,after,directedTarget);
        resumeRailCard(w,()->{
            if(selection.finishResume(request)){
                if(!floatingControlsMode())selectNow(w,request.after,request.directedTarget);
                else onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
            }else{
                onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
            }
        },()->{
            if(selection.finishResume(request)){
                if(oneStepReplacement!=null&&oneStepReplacement.incoming==w.id)cancelOneStepReplacement();
                handleNotificationResumeCancelled(notificationOpening,notificationAttempt,w);
            }else{
                onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
            }
        },w,true);
    }
    private void selectNow(AppWindow w,Runnable after){selectNow(w,after,-1);}
    private void selectNow(AppWindow w,Runnable after,int directedTarget){
        selectNow(w,after,directedTarget,false);
    }
    private void selectNow(AppWindow w,Runnable after,int directedTarget,boolean handedOff){
        selectNow(w,after,directedTarget,handedOff,false);
    }
    private void selectNow(AppWindow w,Runnable after,int directedTarget,boolean handedOff,boolean coldTap){
        if(ending||w.removed||w.closing)return;
        if(w.ready&&railPresentationBlocked()){selection.awaitOpen(w.id,after,directedTarget);return;}
        if(directedTarget>=0&&w.ready){
            if(workspaceMode()!=WorkspaceMode.STAGE||slots.directedTarget(slots.primary())!=directedTarget){
                focusCurrent();syncRailActivity();return;
            }
            StageSelection.FirstFrame frame=selection.checkFirstFrame(w.id,after,directedTarget,w.frames,w.frameTimedOut);
            if(frame!=StageSelection.FirstFrame.PROCEED){
                if(frame==StageSelection.FirstFrame.RETRY)retryUnresponsiveWindow(w);
                return;
            }
            AppWindow outgoing=byId(directedTarget);
            if(!handedOff&&outgoing!=null&&outgoing.mirror!=null&&outgoing.mirror.isActive()){
                StageSelection.Request move=selection.beginHandoff(w.id,after,directedTarget);
                outgoing.mirror.beforeMove(()->{
                    if(selection.finishHandoff(move))selectNow(w,move.after,move.directedTarget,true);
                });
                return;
            }
        }
        keyboard.release(service,session);
        if(w.ready&&oneStepVideo.focusIfPinned(w.id)){
            selection.clear();
            syncFocusedScreenOn();
            focusCurrent();
            if(after!=null)after.run();
            return;
        }
        if(draft!=null&&!oneStepVideo.owns(w.id))draft.options(draft.snapshot().options.remember(w.component));
        if(!w.ready&&!coldTap){
            selection.awaitOpen(w.id,after,directedTarget);
            saveState();arrange(true);refreshDock();
            boolean wasFailed=w.failed;
            ensureCardLoading(w,true,true);
            if(!wasFailed&&w.available){notice("正在打开 "+w.name);syncRailActivity();}
            return;
        }
        selection.clear();
        for(AppWindow other:windows)other.cancelTouch();
        AppWindow previous=directedTarget<0?primary():byId(directedTarget);
        oneStepVideo.focus(false);
        boolean wasPrimary=slots.primaryCard(w.id);
        boolean selected;
        if(directedTarget>=0){
            if(!exchangeDirected(w,previous)){focusCurrent();syncRailActivity();return;}
            selected=true;
        }else selected=slots.select(w.id);
        if(selected&&oneStepVideo.active())oneStepController.syncWindows();
        if(selected){
            if(coldTap){
                // An open result can post a fullscreen relayout mid-flight. Retarget
                // the current springs instead of snapping both cards to rest.
                liveReflow=true;
                for(AppWindow member:cardMembers(w)){
                    if(!member.ready&&member.display<0&&member.available&&!member.failed)
                        member.coldHandoff=new ColdCardHandoff();
                }
            }
            if(!wasPrimary&&previous!=null){
                for(AppWindow outgoing:cardMembers(previous)){
                    outgoing.asyncRailCapture=coldTap;
                    // Keep the old SurfaceView hole backed through the first draw
                    // of the moving texture. Selection and launch do not wait for it.
                    if(outgoing.mirror!=null&&outgoing.mirror.isActive()){
                        outgoing.mirror.beforeMove(()->{
                            if(ending||outgoing.removed)return;
                            syncDisplayMirror(outgoing);
                            syncRailActivity();
                        });
                    }
                    if(outgoing.wakeGate.pending()){
                        outgoing.resetWakeState();
                        if(outgoing.wakeCoverShown)outgoing.showFrame();
                    }
                }
            }
            boolean orientationChanged=false;
            if(directedTarget>=0&&!resizing&&!layoutDirty){
                // The pane stays in place, so there is no card flight to wait for.
                // Start fitting before drawing the resumed rail buffer at its new bounds.
                resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                        presentation.workspaceFullscreen(),true,Collections.singletonList(w));
                if(w.requestedCanvas!=null)holdPrimaryAspect();
            }else{
                boolean stale=cardHasStaleCanvas(w.id);
                orientationChanged=directedTarget<0&&!wasPrimary&&stale&&cardHasOrientationMismatch(w.id);
                if(orientationChanged&&workspaceMode()==WorkspaceMode.STAGE)presentation.clearPrimaryCanvasRequest();
                else presentation.deferPrimaryCanvas(wasPrimary,stale&&!orientationChanged);
            }
            int turn=orientationChanged?rotationController.appAxisChangeVersion():0;
            // Move the cover with the same springs as a live card, starting on
            // the tap. Only a recovered first lower pane has no app to move away.
            arrange(previous==null||!oneStepVideo.owns(previous.id));
            if(!wasPrimary)finishSplitPreview();
            if(orientationChanged&&workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive()
                    &&turn!=rotationController.appAxisChangeVersion()){
                // The incoming card already fits the returning axis. Fitting to the outgoing
                // player's orientation here would restart the app twice. The next scene layout
                // consumes this request. Only retry if Android ignored the orientation change.
                holdPrimaryAspect();
                int version=presentation.awaitPrimaryRotation();
                main.postDelayed(()->{
                    if(!ending&&!paused&&!stopped&&w==primary()&&!w.closing&&!w.removed&&w.canvasStale
                            &&presentation.resumeIfRotationIgnored(version))adaptFullscreenPrimary();
                },2*RotationHysteresisPolicy.SyncGuard.IN_FLIGHT_SWITCH_TIMEOUT_MS);
            }else if(orientationChanged){
                // A deferred side canvas may still have the previous orientation. Keep the
                // existing swap animation and wait for pixels instead of just the resize reply.
                boolean oneStepRotation=WindowCanvasPolicy.holdOneStepRotation(workspaceMode(),externalStageActive(),orientationChanged);
                resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                        presentation.workspaceFullscreen(),true,null,oneStepRotation);
            }
            ensureCardLoading(w,true);
            if(!wasPrimary)prepareOutgoingFrame(previous);
            android.util.Log.i("WorkbenchScene","SELECT id="+w.id+" display="+w.display+" at="+SystemClock.uptimeMillis());
        }
        focusCurrent();updateTitle();refreshDock();saveState();if(appPanel!=null)appPanel.refresh();
        activityProbe.markActive(SystemClock.uptimeMillis());
        if(after!=null)after.run();syncRailActivity();
    }
    private boolean exchangeDirected(AppWindow incoming,AppWindow outgoing){
        if(workspaceMode()!=WorkspaceMode.STAGE||outgoing==null||outgoing.removed||outgoing.closing
                ||outgoing.returningToSystem||outgoing.closeAfterOpen||incoming.returningToSystem
                ||incoming.closeAfterOpen||splitDivider.dragging())return false;
        WorkspaceCard before=slots.card(outgoing.id);
        if(!slots.exchangeDirected(incoming.id,outgoing.id))return false;
        if(emphasis!=null&&emphasis.applies(before))emphasis=emphasis.afterExchange(slots.card(incoming.id));
        splitCommitting=false;splitPreview=null;
        // Inherit each slot's current pose. Sending two windows across the
        // intervening panes would cover live content and expose the wallpaper.
        incoming.x.swapWith(outgoing.x);
        incoming.y.swapWith(outgoing.y);
        incoming.width.swapWith(outgoing.width);
        incoming.height.swapWith(outgoing.height);
        incoming.tilt.swapWith(outgoing.tilt);
        // Fit only when needed. A task returning to the rail keeps its buffer.
        incoming.canvasStale=true;
        outgoing.canvasStale=true;
        if(!outgoing.width.moving()&&!outgoing.height.moving()){
            StageLayout.Bounds rail=windowTarget(outgoing);
            outgoing.x.snap(rail.left);outgoing.y.snap(rail.top);
            outgoing.width.snap(rail.width());outgoing.height.snap(rail.height());
        }
        return true;
    }
    private String focusedParallelCardId(){
        WorkspaceCard card=slots.card(parallelFocus==null?slots.primary():parallelFocus.id);
        return parallelTiles.replacementTarget(card==null?null:card.id);
    }
    private int focusedParallelTile(){return parallelTiles.indexOf(focusedParallelCardId());}
    private void selectParallelWindow(AppWindow w,Runnable after,
                                      NotificationRoutes.Opening notificationOpening,int notificationAttempt){
        WorkspaceCard card=slots.card(w.id);
        if(card==null)return;
        if(parallelTiles.indexOf(card.id)<0)restoreParallelGrid();
        CardPlacement placement=parallelTiles.select(card.id,focusedParallelCardId());
        if(placement==null&&parallelTiles.hasPins()){
            TransferPreparation pending=transferPreparation;
            if(pending!=null&&pending.selected==after){
                pending.onFailed.accept("请先将接收应用放入未固定的格位");return;
            }
            chooseParallelSlot(cardName(w),target->requestParallelSelection(w,parallelTiles.replace(card.id,target),false,after,notificationOpening,notificationAttempt));
            return;
        }
        requestParallelSelection(w,placement,false,after,notificationOpening,notificationAttempt);
    }
    private void cancelParallelSelection(){
        if(parallelSelection==null)return;
        parallelSelection=null;
        if(parallelInsertPreviewSlot>=0){parallelInsertPreviewSlot=-1;applyParallelResizePreview();}
    }
    private void requestParallelSelection(AppWindow w,CardPlacement placement,boolean drop,Runnable after){
        requestParallelSelection(w,placement,drop,after,null,0);
    }
    private void requestParallelSelection(AppWindow w,CardPlacement placement,boolean drop,Runnable after,
                                          NotificationRoutes.Opening notificationOpening,int notificationAttempt){
        if(ending||switchingDefinition||w.removed||w.closing||placement==null)return;
        cancelParallelSelection();
        ParallelSelection selected=new ParallelSelection(w,placement,drop,after);
        parallelSelection=selected;
        resumeRailCard(w,()->{
            if(parallelSelection!=selected){
                onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
                return;
            }
            if(w.ready){commitParallelSelection(selected);return;}
            if(!drop&&parallelTile(w)>=0){focusParallelWindow(w);applyParallelFrame();focusCurrent();}
            boolean wasFailed=w.failed;
            ensureCardLoading(w,true,true);
            if(!wasFailed&&w.available)notice("正在打开 "+w.name);
        },()->{
            if(parallelSelection==selected){
                cancelParallelSelection();
                handleNotificationResumeCancelled(notificationOpening,notificationAttempt,w);
            }else{
                onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
            }
        },w,false);
    }
    private void failWindowSelection(AppWindow w,boolean waitingForUnlock){
        WorkbenchNotificationListener.prune(this);
        // Cancel the transfer before openFailed drops its continuation for unlock.
        TransferPreparation pending=transferPreparation;
        if(pending!=null&&pending.delivery.target.instance==w.id&&pending.delivery.waiting())
            pending.onFailed.accept("目标窗口已关闭或打开失败");
        // A lock prompt revokes permission to close the old card. The selection
        // itself can survive until unlock, unless another request supersedes it.
        if(oneStepReplacement!=null&&oneStepReplacement.incoming==w.id)oneStepReplacement=null;
        if(waitingForUnlock){w.cancelColdHandoff();discardProtectedFrames(w);}
        else discardExitFrame(w);
        selection.openFailed(w.id,waitingForUnlock);
        if(parallelSelection==null||!sameCardWindow(parallelSelection.window(),w))return;
        cancelParallelSelection();
        notice("暂时无法打开 "+w.name);
    }
    private void commitParallelSelection(ParallelSelection selected){
        if(parallelSelection!=selected||!parallelMode()||railPresentationBlocked())return;
        AppWindow w=selected.window();
        syncParallelTiles();
        WorkspaceCard card=slots.card(w.id);
        CardPlacement placement=selected.placement();
        if(w.removed||w.closing||!w.ready||card==null||!card.id.equals(placement.source())
                ||!parallelTiles.commit(placement)){
            cancelParallelSelection();
            return;
        }
        parallelSelection=null;
        parallelInsertPreviewSlot=-1;
        boolean revealed=placement.action()!=CardPlacement.Action.FOCUS;
        focusParallelWindow(w);
        if(revealed){syncParallelVisibleToDraft();setParallelControlsVisible(false);}
        if(revealed||layoutDirty){liveReflow=true;layoutDirty=true;relayout(true);}
        else applyParallelFrame();
        focusCurrent();refreshDock();saveState();
        if(appPanel!=null)appPanel.refresh();
        if(selected.after()!=null&&!paused&&!stopped)selected.after().run();
        syncRailActivity();
    }
    private void focusParallelWindow(AppWindow w){focusParallelWindow(w,true);}
    private void focusParallelWindow(AppWindow w,boolean updateDock){
        WorkspaceCard card=slots.card(w.id);
        if(card!=null)parallelTiles.focused(card.id);
        if(parallelFocus==w)return;
        AppWindow previous=parallelFocus==null?inputTarget():parallelFocus;
        keyboard.release(service,session);
        if(previous!=null&&previous!=w)previous.cancelTouch();
        parallelFocus=w;
        syncFocusedScreenOn();
        if(updateDock)refreshDock();
    }
    private void notice(String message){if(!ending)Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    private void updateTitle(){
        for(AppWindow w:windows)if(w.id==slots.primary()){
            String name=cardName(w);
            toolbar.appName(name);
            if(topRailHandle!=null)topRailHandle.appName(name);
            if(externalPresenter!=null)externalPresenter.updateActiveApp(name,w.packageName,w.userId);
        }
    }
    private WorkspaceMode workspaceMode(){return presentation.workspaceMode();}
    private WorkspaceModeSpec modeSpec(){return presentation.modeSpec();}
    private boolean parallelMode(){return presentation.parallelMode();}
    private boolean desktopMode(){return workspaceMode()==WorkspaceMode.PC_DESKTOP;}
    private DesktopSession.Window desktopWindow(AppWindow w){
        DesktopSession.Window existing=desktop.get(w.windowId);
        if(existing!=null)return existing;
        return desktop.add(w.windowId,w.preferenceKey==null?null:windowPreferences.desktopRatios.get(w.preferenceKey));
    }
    private void rememberDesktopRatio(AppWindow w,DesktopSession.Window window){
        if(w.preferenceKey!=null)updateWindowPreferences(windowPreferences.withRatio(w.preferenceKey,window.ratio()));
    }
    private void updateWindowPreferences(WindowPreferences next){
        if(windowPreferences.equals(next))return;
        windowPreferences=next;
        saveMenuPreferences();
    }
    private void updateDesktopViewport(){
        desktop.viewport(scene.getWidth(),scene.getHeight()-desktopBottomInset,stageDensity(),
                externalDesktopFullscreen&&externalStageActive(),
                windowPreferences.enabled(Option.AUTO_HIDE_TASKBAR),
                windowPreferences.enabled(Option.COMPACT_DESKTOP_TITLE),
                windowPreferences.taskbarHeight);
    }
    private void syncDesktopWindows(){
        updateDesktopViewport();
        for(AppWindow w:windows)if(!w.removed)desktopWindow(w);
    }
    private void focusDesktop(AppWindow w){
        desktop.raise(desktopWindow(w));
        focusIndependentWindow(w);
    }
    private void commitDesktopChange(String id,boolean sizeChanged){
        if(!desktopMode()||ending||switchingDefinition||paused)return;
        AppWindow changed=byWindowId(id);
        if(changed==null)return;
        changed.cancelTouch();
        DesktopSession.Window front=desktop.front();
        if(front!=null)focusIndependentWindow(byWindowId(front.id));
        else keyboard.release(service,session);
        if(sizeChanged){
            liveReflow=true;
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                    presentation.workspaceFullscreen(),false,Collections.singletonList(changed));
        }
        arrange(false);
        focusCurrent();
        railActivityFailed=false;
        syncRailActivity();
        saveState();
        refreshDock();
    }
    private String desktopPinLabel(String component){
        DockEntry location=draft.snapshot().options.dockLocation(component);
        return location==null?"固定到任务栏":location.isFolder()?"从文件夹移到任务栏":"从任务栏取消固定";
    }
    private boolean desktopMenuReady(){
        return desktopMode()&&!ending&&!paused&&!switchingDefinition&&activeDialog==null&&draft!=null;
    }
    private void showTaskbarPins(){
        if(!desktopMenuReady())return;
        new DockPreferencesPanel(this,()->draft.snapshot().options,this::updateOptions,
                this::showWorkbenchDialog,this::dockAppLabel,dockFolders,true).pickPins(null);
    }
    private void showDesktopStart(){
        if(!desktopMenuReady())return;
        appPanel=DesktopPanels.start(this,desktopController.startAnchor(),new AppPanel.Host(){
            public List<AppPanel.Item> selected(){
                List<AppPanel.Item> result=new ArrayList<>();
                for(int i=0;i<desktop.size();i++){
                    AppWindow w=byWindowId(desktop.recentId(i));
                    if(w!=null&&!w.removed&&!w.closing)
                        result.add(new AppPanel.Item(w.id,w.component,w.name,i==0,w.ready,w.failed,i,desktop.size(),w.userId));
                }
                return result;
            }
            public boolean supportsClones(){return true;}
            public void add(String component){add(component,0);}
            public void add(String component,int userId){openDesktopShortcut(new AppTarget(component,userId));}
            public void select(int id){
                AppWindow w=byId(id);
                if(desktopMode()&&!ending&&!paused&&!switchingDefinition&&w!=null&&!w.removed&&!w.closing)
                    StageActivity.this.select(w);
            }
            public void remove(int id){}
            public void move(int id,int delta){}
        },this::recentAppsForPicker,savedWorkspaces,this::openCombinationFromPicker);
        showAppPanel(appPanel,true);
    }
    private void withDesktopTaskWindow(int id,java.util.function.BiConsumer<AppWindow,DesktopSession.Window> action){
        if(!desktopMode()||ending||paused||switchingDefinition)return;
        AppWindow w=byId(id);
        if(dockCard(w)==null)return;
        DesktopSession.Window target=desktop.get(w.windowId);
        if(target!=null)action.accept(w,target);
    }
    private void applyDesktopAppearance(WindowPreferences next){
        if(!desktopMode()||ending||paused||switchingDefinition||draft==null)return;
        boolean heightChanged=next.taskbarHeight!=windowPreferences.taskbarHeight;
        boolean autoHideChanged=next.enabled(Option.AUTO_HIDE_TASKBAR)!=desktop.autoHideTaskbar();
        updateWindowPreferences(next);
        desktopController.configureAppearance(next);
        syncDesktopTrayMonitors();
        if(heightChanged||autoHideChanged||next.enabled(Option.COMPACT_DESKTOP_TITLE)!=desktop.compactTitle()){
            liveReflow=true;
            layoutDirty=true;
            applyingTaskbarHeight=heightChanged||autoHideChanged;
            try{relayout(true);}finally{applyingTaskbarHeight=false;}
        }
    }
    private void showDesktopTaskbarMenu(View anchor){
        if(!desktopMenuReady())return;
        List<DesktopTaskbarRightClick.BarAction> spec=DesktopTaskbarRightClick.barActions(
                desktop.size()>0,desktop.front()!=null);
        List<DockPopover.Action> actions=new ArrayList<>(spec.size());
        for(DesktopTaskbarRightClick.BarAction item:spec){
            switch(item){
                case TILE->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.LAYOUT_GRID,item.label,false,
                        ()->arrangeDesktop(true)));
                case CASCADE->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PC_DESKTOP,item.label,false,
                        ()->arrangeDesktop(false)));
                case RELOAD->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.REFRESH,item.label,false,
                        this::reloadDesktop));
                case SHOW_DESKTOP->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.COLLAPSE,item.label,false,
                        this::toggleDesktopShowDesktop));
                case RESTORE_WINDOWS->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.RESET,item.label,false,
                        this::toggleDesktopShowDesktop));
                case TASKBAR_HEIGHT->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.SLIDERS,
                        DesktopTaskbarRightClick.heightEntryLabel(windowPreferences.taskbarHeight),false,false,
                        ()->showDesktopTaskbarHeightMenu(anchor)));
                case AUTO_HIDE_TASKBAR->{
                    boolean enabled=windowPreferences.enabled(Option.AUTO_HIDE_TASKBAR);
                    actions.add(new DockPopover.Action(
                            enabled?WorkbenchIcon.Kind.CHECK:WorkbenchIcon.Kind.COLLAPSE,
                            DesktopTaskbarRightClick.autoHideLabel(enabled),false,
                            ()->applyDesktopAppearance(windowPreferences.with(Option.AUTO_HIDE_TASKBAR,!enabled))));
                }
                case PIN_APPS->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PIN,item.label,false,
                        this::showTaskbarPins));
                case DESKTOP_SETTINGS->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPEARANCE,item.label,false,
                        this::showDesktopAppearance));
                case WORKSPACE_MENU->actions.add(new DockPopover.Action(WorkbenchIcon.Kind.MENU,item.label,false,
                        ()->{if(desktopMenuReady())windowMenu();}));
            }
        }
        presentDockMenu(anchor,"任务栏",new WorkbenchIcon(WorkbenchIcon.Kind.PC_DESKTOP,WorkbenchUi.MUTED),actions);
    }
    private void showDesktopTaskbarHeightMenu(View anchor){
        if(!desktopMenuReady())return;
        WindowPreferences.TaskbarHeight current=windowPreferences.taskbarHeight;
        List<DockPopover.Action> actions=new ArrayList<>(WindowPreferences.TaskbarHeight.values().length);
        for(WindowPreferences.TaskbarHeight height:WindowPreferences.TaskbarHeight.values()){
            actions.add(new DockPopover.Action(
                    height==current?WorkbenchIcon.Kind.CHECK:WorkbenchIcon.Kind.SLIDERS,
                    DesktopTaskbarRightClick.heightLabel(height),false,
                    ()->applyDesktopAppearance(windowPreferences.withTaskbarHeight(height))));
        }
        presentDockMenu(anchor,"任务栏高度",new WorkbenchIcon(WorkbenchIcon.Kind.SLIDERS,WorkbenchUi.MUTED),actions);
    }
    private void showDesktopAppearance(){showDesktopAppearance(null);}
    private void showDesktopAppearance(StageMenuNavigator.Parent parent){
        if(!desktopMenuReady())return;
        showWorkbenchDialog(DesktopPanels.settings(this,()->windowPreferences,desktopController::addShortcuts,
                this::showTaskbarPins,()->editStyle(null,()->showDesktopAppearance(parent),"桌面设置"),
                this::applyDesktopAppearance).backTo(parent));
    }
    private DesktopTrayMonitor ensureDesktopTrayMonitor(){
        if(desktopTrayMonitor==null){
            desktopTrayMonitor=new DesktopTrayMonitor(this,new DesktopTrayMonitor.Listener(){
                @Override public void onVolumeChanged(int percent,boolean muted){
                    if(ending)return;
                    if(desktopController!=null)desktopController.updateTrayVolume(percent,muted);
                    if(desktopTrayPopup!=null)desktopTrayPopup.updateVolume(percent,muted);
                }
                @Override public void onBluetoothChanged(DesktopTrayPolicy.BluetoothState state){
                    if(ending)return;
                    if(desktopController!=null)desktopController.updateTrayBluetooth(state);
                    if(desktopTrayPopup!=null)desktopTrayPopup.updateBluetooth(state);
                }
            });
        }
        return desktopTrayMonitor;
    }
    private boolean desktopTrayVisible(){
        return desktopMode()&&desktopController!=null&&desktopController.isTaskbarVisible()&&!paused&&!stopped&&!ending;
    }
    private boolean desktopTrayPowerActive(){
        return desktopTrayVisible()
                &&DesktopTrayPolicy.needsPowerSampling(windowPreferences.desktopTray,
                desktopTrayPopup!=null,desktopController.isTrayBarCollapsed());
    }
    private boolean desktopTrayMemoryActive(){
        return desktopTrayVisible()
                &&DesktopTrayPolicy.needsMemorySampling(windowPreferences.desktopTray,
                desktopTrayPopup!=null,desktopController.isTrayBarCollapsed());
    }
    private void scheduleDesktopTrayMemory(){
        main.removeCallbacks(desktopTrayMemoryTick);
        if(desktopTrayMemoryActive()&&!powerMonitoringActive()){
            main.postDelayed(desktopTrayMemoryTick,DESKTOP_TRAY_MEMORY_INTERVAL_MS);
        }
    }
    private void refreshDesktopTrayMemory(){
        if(!desktopTrayVisible())return;
        long[] kb=systemMemoryKb();
        DesktopTrayPolicy.MemoryBrief brief=DesktopTrayPolicy.formatMemory(kb[0],kb[1]);
        desktopController.updateTrayMemory(brief);
        if(desktopTrayPopup!=null)desktopTrayPopup.updateMemory(brief);
    }
    private void syncDesktopTrayMonitors(){
        if(ending)return;
        boolean active=desktopTrayVisible();
        boolean popupOpen=desktopTrayPopup!=null;
        boolean collapsed=desktopController==null||desktopController.isTrayBarCollapsed();
        if(desktopController!=null){
            desktopController.setTrayExternalActive(externalStageActive());
        }
        boolean listenBt=active&&DesktopTrayPolicy.needsBluetoothMonitor(windowPreferences.desktopTray,popupOpen,collapsed);
        boolean listenVol=active&&DesktopTrayPolicy.needsVolumeMonitor(windowPreferences.desktopTray,popupOpen,collapsed);
        if(listenBt||listenVol||desktopTrayMonitor!=null){
            DesktopTrayMonitor monitor=ensureDesktopTrayMonitor();
            monitor.setListening(listenBt,listenVol);
            if(active&&desktopController!=null){
                if(listenBt)desktopController.updateTrayBluetooth(monitor.bluetoothState());
                if(listenVol)desktopController.updateTrayVolume(monitor.volumePercent(),monitor.muted());
            }
        }
        if(desktopTrayMemoryActive())refreshDesktopTrayMemory();
        if(powerMonitoringActive())schedulePower(true);
        else stopPowerSampling();
        scheduleDesktopTrayMemory();
    }
    private void toggleDesktopTrayPopup(View anchor){
        if(desktopTrayPopup!=null){
            desktopTrayPopup.dialog.dismiss();
            return;
        }
        if(!desktopMenuReady()||desktopController==null||!desktopController.isTaskbarVisible()
                ||!DesktopTrayPolicy.showChevron(windowPreferences.desktopTray))return;
        cn.paperfly.workbench.model.DesktopTrayPreferences trayPrefs=windowPreferences.desktopTray;
        boolean needBt=trayPrefs.placement(cn.paperfly.workbench.model.DesktopTrayPreferences.Item.BLUETOOTH)
                !=cn.paperfly.workbench.model.DesktopTrayPreferences.Placement.HIDDEN;
        boolean needVol=trayPrefs.placement(cn.paperfly.workbench.model.DesktopTrayPreferences.Item.VOLUME)
                !=cn.paperfly.workbench.model.DesktopTrayPreferences.Placement.HIDDEN;
        boolean needPower=trayPrefs.placement(cn.paperfly.workbench.model.DesktopTrayPreferences.Item.POWER)
                !=cn.paperfly.workbench.model.DesktopTrayPreferences.Placement.HIDDEN;
        boolean needMem=trayPrefs.placement(cn.paperfly.workbench.model.DesktopTrayPreferences.Item.MEMORY)
                !=cn.paperfly.workbench.model.DesktopTrayPreferences.Placement.HIDDEN;
        DesktopTrayMonitor monitor=(needBt||needVol)?ensureDesktopTrayMonitor():null;
        if(monitor!=null)monitor.setListening(needBt,needVol);
        DesktopTrayPolicy.BluetoothState bt=needBt?monitor.bluetoothState():DesktopTrayPolicy.BluetoothState.NONE;
        int volPct=needVol?monitor.volumePercent():0;
        boolean volMuted=!needVol||monitor.muted();
        DesktopTrayPolicy.PowerBrief powerBrief=needPower
                ?DesktopTrayPolicy.formatPower(powerMonitor.latest())
                :DesktopTrayPolicy.PowerBrief.UNAVAILABLE;
        DesktopTrayPolicy.MemoryBrief memoryBrief;
        if(needMem){
            long[] kb=systemMemoryKb();
            memoryBrief=DesktopTrayPolicy.formatMemory(kb[0],kb[1]);
            desktopController.updateTrayMemory(memoryBrief);
        }else{
            memoryBrief=DesktopTrayPolicy.MemoryBrief.UNAVAILABLE;
        }
        View effectiveAnchor=anchor!=null?anchor:desktopController.trayAnchor();
        DesktopTrayPopup popup=new DesktopTrayPopup(this,effectiveAnchor,trayPrefs,
                externalStageActive(),volPct,volMuted,bt,powerBrief,memoryBrief,new DesktopTrayPopup.Actions(){
            @Override public void onVolumeSeek(int percent){if(monitor!=null)monitor.setMediaVolumePercent(percent);}
            @Override public void onVolumeSeekDone(){if(monitor!=null)monitor.syncVolumeNow();}
            @Override public void onToggleMute(){if(monitor!=null)monitor.toggleMute();}
            @Override public void onOpenBluetooth(){openBluetoothSettings();}
            @Override public void onOpenPower(){showMemory(desktopController.trayAnchor(),null);}
            @Override public void onOpenMemory(){showMemory(desktopController.trayAnchor(),null);}
            @Override public void onScreenshot(){triggerDesktopTrayScreenshot();}
            @Override public void onOpenSettings(){showDesktopAppearance();}
        });
        desktopTrayPopup=popup;
        desktopController.setTrayPopupOpen(true);
        showWorkbenchDialog(popup.dialog);
        if(powerMonitoringActive())schedulePower(true);
        else stopPowerSampling();
        scheduleDesktopTrayMemory();
    }
    private void openBluetoothSettings(){
        if(ending||paused||stopped||switchingDefinition)return;
        try{
            startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
        }catch(Exception unavailable){
            notice("无法打开系统蓝牙设置");
        }
    }
    private void triggerDesktopTrayScreenshot(){
        if(ending||paused||stopped||switchingDefinition)return;
        if(externalStageActive()&&externalPresenter!=null){
            externalPresenter.takeScreenshot();
        }else{
            notice("连接外接显示器后可使用外屏截图");
        }
    }
    private void showDesktopSettings(){showDesktopSettings(null);}
    private void showDesktopSettings(StageMenuNavigator.Parent parent){
        if(!desktopMode()||ending||paused||switchingDefinition||activeDialog!=null)return;
        setFloatingControlsVisible(false);
        WorkbenchDialog menu=new WorkbenchDialog(this,"排列窗口",null,300).panelSurface().backTo(parent);
        menu.row(WorkbenchIcon.Kind.LAYOUT_GRID,"平铺窗口","并排显示，互不遮挡",false,false,()->arrangeDesktop(true));
        menu.row(WorkbenchIcon.Kind.PC_DESKTOP,"层叠窗口","恢复默认尺寸，依次错开",false,false,()->arrangeDesktop(false));
        menu.row(WorkbenchIcon.Kind.REFRESH,"重载画面","按当前窗口大小重新适配，保留布局",false,false,this::reloadDesktop);
        menu.row(WorkbenchIcon.Kind.APPEARANCE,"桌面设置","任务栏、图标与标题栏",true,false,
                ()->showDesktopAppearance(new StageMenuNavigator.Parent("排列窗口",()->showDesktopSettings(parent))));
        showWorkbenchDialog(menu);
    }
    private void probeDesktopRefresh(IWorkbenchService remote,AppWindow only){
        if(refreshProbeRunning)return;
        refreshProbeRunning=true;
        DesktopSession.Window front=desktop.front();
        worker.execute(()->{
            Bundle result=null;
            try{result=remote.liveInputStatus(session);}
            catch(Exception error){android.util.Log.w("WorkbenchScene","Desktop refresh status failed",error);}
            Bundle status=result;
            main.post(()->{
                refreshProbeRunning=false;
                if(ending||service!=remote)return;
                if(status!=null)liveSurfaceRefresh=status.getBoolean(WorkbenchService.LIVE_SURFACE_REFRESH);
                if(!desktopMode()||paused||stopped||switchingDefinition||desktop.front()!=front||activeDialog!=null)return;
                if(liveSurfaceRefresh==null)notice("未能确认服务状态，请重试");
                else reloadDesktop(only);
            });
        });
    }
    private void reloadDesktop(){reloadDesktop(null);}
    private void reloadDesktop(AppWindow only){
        if(!desktopMode()||ending||paused||stopped||switchingDefinition)return;
        if(desktop.front()==null){notice("请先从任务栏打开窗口");return;}
        IWorkbenchService remote=service;
        if(remote==null||desktop.moving()||resizing||!stageChromeReady()){
            notice("窗口尚未就绪，请稍后重试");return;
        }
        if(liveSurfaceRefresh==null){probeDesktopRefresh(remote,only);return;}
        List<AppWindow> targets=new ArrayList<>();
        for(AppWindow w:windows){
            if(only!=null&&only!=w)continue;
            if(!desktop.visible(w.windowId)||w.removed||w.closing||w.returningToSystem||w.closeAfterOpen
                    ||!w.ready||w.display<=0||w.activeSurface==null||w.activityPaused||stageSurfaceBlocksInput(w)
                    ||w.load!=null||w.inputResize!=null||w.desktopRebinding||w.desktopMirrorRefreshing)continue;
            w.cancelTouch();
            targets.add(w);
        }
        if(targets.isEmpty()){notice("窗口尚未就绪，请稍后重试");return;}
        // Preserve the density chosen when the user last resized each window.
        liveReflow=true;
        resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                presentation.workspaceFullscreen(),false,targets);
        // Changed canvases already have a producer update and a matching-frame fence.
        // Even when dimensions match, reconnect the existing queue to refresh stale output.
        for(AppWindow w:targets)if(w.inputResize==null)refreshDesktopSurface(w,remote);
        arrange(false);
        notice("正在重载画面");
    }
    private void refreshDesktopSurface(AppWindow w,IWorkbenchService remote){
        SurfaceTexture texture=w.activeSurface;
        int display=w.display,revision=w.canvasRevision;
        String id=w.windowId;
        // A static app may still be waiting for the frame of a previous resize.
        CanvasSize pending=w.requestedCanvas;
        if(pending==null||w.bufferEdge>0)w.sizeRenderTarget();
        else texture.setDefaultBufferSize(pending.width,pending.height);
        // Older helpers cancel active pointers on rebind. Keep new drags out of
        // that path until it returns. Direct replacements leave input connected.
        boolean direct=liveSurfaceRefresh;
        w.desktopRebinding=!direct;
        w.desktopMirrorRefreshing=true;
        Runnable dispatchRefresh=()->{
            if(ending||w.removed||w.closing||service!=remote||w.activeSurface!=texture
                    ||w.display!=display||w.canvasRevision!=revision){
                w.desktopRebinding=false;
                w.desktopMirrorRefreshing=false;
                if(!ending&&!w.removed&&!w.closing)syncDisplayMirror(w);
                return;
            }
            if(w.mirror!=null)w.mirror.releaseControl();
            worker.execute(()->{
                boolean success=false;
                try{
                    Surface surface=new Surface(texture);
                    try{
                        if(direct)success=remote.refreshLiveSurface(display,id,surface,session);
                        else{
                            Bundle result=remote.rebindInstanceSurface(id,surface,session);
                            success=result!=null&&result.getBoolean("success")&&result.getInt("displayId")==display;
                        }
                    }finally{surface.release();}
                }catch(Exception error){android.util.Log.w("WorkbenchScene","Desktop surface refresh failed",error);}
                boolean rebound=success;
                main.post(()->{
                    w.desktopRebinding=false;
                    w.desktopMirrorRefreshing=false;
                    if(!rebound&&!ending&&!paused&&!stopped&&!switchingDefinition&&desktopMode()&&service==remote
                            &&byWindowId(id)==w&&desktop.visible(id)&&w.display==display
                            &&w.activeSurface==texture&&w.canvasRevision==revision)notice("画面未能重载，请重试");
                    if(!ending&&!w.removed&&!w.closing)syncDisplayMirror(w);
                });
            });
        };
        if(w.mirror!=null&&w.mirror.isActive())w.mirror.beforeMove(dispatchRefresh);
        else dispatchRefresh.run();
    }
    private void arrangeDesktop(boolean tile){
        if(!desktopMode()||ending||paused||switchingDefinition)return;
        if(desktop.front()==null){notice("请先从任务栏打开窗口");return;}
        if(!desktop.arrange(tile)){notice("空间不足，请先最小化部分窗口");return;}
        liveReflow=true;
        layoutDirty=true;
        relayout(true);
    }
    private void toggleDesktopShowDesktop(){
        if(!desktopMode()||ending||switchingDefinition||paused)return;
        if(!desktop.toggleShowDesktop())return;
        for(AppWindow w:windows)w.cancelTouch();
        DesktopSession.Window front=desktop.front();
        if(front!=null)focusIndependentWindow(byWindowId(front.id));
        else keyboard.release(service,session);
        arrange(false);
        focusCurrent();
        railActivityFailed=false;
        syncRailActivity();
        refreshDock();
    }
    private void drawDesktopWindows(){
        float step=dp(15)/(2f*Math.max(1,desktop.size()));
        DesktopSession.Window front=desktop.front();
        int total=0,visibleCount=0;
        for(int i=0;i<windows.size();i++){
            AppWindow w=windows.get(i);
            DesktopSession.Window window=desktop.get(w.windowId);
            if(window==null)continue;
            total++;
            if(!window.minimized)visibleCount++;
            w.badge.setVisibility(View.INVISIBLE);
            w.chrome.setVisibility(View.GONE);
            w.parallelHidden=window.minimized;
            w.setImportantForAccessibility(window.minimized?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            float z=dp(4)+2*step*window.z;
            w.setTranslationZ(z);
            w.setAlpha(window.minimized?0:1);
            positionDesktopWindow(w,window);
            desktopController.update(window,w.name,w.badge.icon.getDrawable(),window==front,z+step,w.effectiveCornerRadiusPx());
        }
        desktopController.updateStatus(total,visibleCount,desktopPowerSummary);
    }
    private void positionDesktopWindow(AppWindow w,DesktopSession.Window window){
        if(window==null)return;
        // Keep the live TextureView attached. Alpha alone would leave a hidden touch target.
        window.fitCanvas(w.canvasWidth,w.canvasHeight);
        float left=window.minimized?-window.width-dp(32):window.left+window.insetX;
        float top=window.top+window.insetY,width=window.width-2*window.insetX,height=window.height-2*window.insetY;
        w.x.snap(left);w.y.snap(top);w.width.snap(width);w.height.snap(height);w.tilt.snap(0);
        w.pose.applyBounds(w,left,top,width,height,w.canvasWidth,w.canvasHeight);
        w.syncClipBounds(false,0,0,0,0);
        w.syncContentCrop(false,width,height);
        w.syncOutline();
    }
    private boolean spatialMode(){return workspaceMode()==WorkspaceMode.SPATIAL_CANVAS;}
    private void showSpatialSettings(){
        showSpatialSettings(null,null);
    }
    private void showSpatialSettings(View anchor,Runnable onBack){
        if(!spatialMode()||ending||paused||switchingDefinition||activeDialog!=null)return;
        showWorkbenchDialog(SpatialDisplayPanel.create(this,anchor,board,spatial,externalDisplay,
                ()->showExternalDisplaySettings(false,anchor,new StageMenuNavigator.Parent(WorkspaceModeSpec.SPATIAL_LABEL,
                        ()->showSpatialSettings(anchor,onBack))),onBack,()->{
                    if(!spatialMode()||ending||paused||stopped||switchingDefinition||activeDialog!=null)return;
                    AppWindow focused=byWindowId(spatial.focusedId());
                    if(focused!=null&&!focused.removed&&!focused.closing)slots.select(focused.id);
                    switchWorkspaceMode(WorkspaceMode.STAGE);
                }));
    }
    private void showSpatialWindowMenu(String id){
        if(!spatialMode()||ending||paused||switchingDefinition||activeDialog!=null)return;
        AppWindow window=byWindowId(id);
        if(window==null)return;
        WorkbenchDialog menu=WindowActionMenu.create(this,null,window.name,window.badge.icon.getDrawable(),
                windowSpec(window,spatial.canRestore(),false),null,new WindowCommands(window){
            @Override public void toggleEnlarge(){
                if(spatial.canRestore()){restoreTemporaryLayout();return;}
                if(!spatialMode()||ending||paused||switchingDefinition||byWindowId(id)!=window)return;
                spatial.rememberView(board.navigating());
                setFloatingControlsVisible(false);
                previewParallelEdge(0);
                select(window);
            }
            @Override public boolean sliceReady(){return StageActivity.this.sliceReady(window);}
            @Override public void adjustSlice(){editSlice(window);}
            @Override public void toggleSlice(){
                if(window.region==null)editSlice(window); else restoreSlice(window);
            }
        },()->canAdaptSpatialWindow(window)&&!window.removed,buildWindowDpiControl(window));
        spatialWindowMenu=menu;
        windowActionMenu=menu;
        showWorkbenchDialog(menu);
    }
    private boolean canAdaptSpatialWindow(AppWindow w){
        return spatialMode()&&!ending&&!paused&&!stopped&&!switchingDefinition&&!w.closing&&byWindowId(w.windowId)==w;
    }
    private void focusSpatial(AppWindow w){
        spatial.focus(w.windowId);
        focusIndependentWindow(w);
    }
    private void focusIndependentWindow(AppWindow w){
        selection.clear();
        if(slots.primary()==w.id)return;
        keyboard.release(service,session);
        slots.select(w.id);
        if(draft!=null)draft.options(draft.snapshot().options.remember(w.component));
        updateTitle();
        syncFocusedScreenOn();
    }
    private void syncSpatialWindows(){
        if(scene==null||scene.getWidth()<=0||scene.getHeight()<=0)return;
        spatial.viewport(scene.getWidth(),Math.max(1,scene.getHeight()-persistentDockInsetPx()));
        for(AppWindow w:windows)if(!w.removed){
            // The old proportional image, hit area and minimap must agree until reveal.
            if(w.fullscreenPreviewUpdate!=null&&w.fullscreenPreviewUpdate.spatialPreview)continue;
            spatial.put(w.windowId,w.name,w.canvasWidth,w.canvasHeight,w.region);
        }
        spatial.project(board!=null&&board.moving());
    }
    private void applyOverlappingFrame(){
        backdropHost.scene.setRailOverMirror(false);
        for(AppWindow w:windows){
            w.refreshSample.setVisibility(desktopMode()?desktop.visible(w.windowId):spatial.isVisible(w.windowId),false);
        }
        if(hyperDividers!=null)hyperDividers.update(null);
        if(openCanvasOverlay!=null)openCanvasOverlay.hide();
        addCard.setVisibility(View.INVISIBLE);
        parallelDividers.showDropTarget(null,null);
        parallelDividers.showAddTarget(null);
        parallelDividers.update(null,.5f,.5f,.5f);
        parallelWindowControls.update(null,Collections.emptyList(),Collections.emptyList(),StagePresentation.WindowMenus.HIDDEN,-1);
        if(desktopMode())drawDesktopWindows();
        else drawSpatialWindows();
        updateSplitDivider();
        syncResizeVeil();
        syncDisplayMirrors();
    }
    // The camera updates the existing app views in place. No metrics, IPC or canvas resizes here.
    private void drawSpatialWindows(){
        if(board.moving()){
            secureWindowBanner.hide();
            imeCompatBanner.hide();
        }
        float zStep=dp(14)/(float)Math.max(1,spatial.size());
        for(int i=0;i<windows.size();i++){
            AppWindow w=windows.get(i);
            SpatialCanvasSession.Tile tile=spatial.get(w.windowId);
            if(tile==null)continue;
            float width=tile.right-tile.left,height=tile.bottom-tile.top;
            w.x.snap(tile.left);w.y.snap(tile.top);w.width.snap(width);w.height.snap(height);w.tilt.snap(0);
            if(!tile.visible&&w.parallelHidden&&board.moving()&&w.getAlpha()==0f)continue;
            w.badge.setVisibility(View.INVISIBLE);
            w.chrome.setVisibility(View.GONE);
            w.parallelHidden=!tile.visible;
            w.setImportantForAccessibility(tile.visible&&!spatial.preview()?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            w.setTranslationZ(dp(4)+zStep*tile.z);
            w.setAlpha(tile.visible?1:0);
            // Alpha zero views remain attached and can still receive touches. Keep their actual
            // geometry outside the hit region as well as culling the draw.
            w.pose.applyBounds(w,tile.left,tile.top,width,height,w.canvasWidth,w.canvasHeight);
            if(!tile.visible)continue;
            w.syncClipBounds(false,0,0,0,0);
            w.syncContentCrop(false,width,height);
            w.syncOutline();
        }
        board.invalidate();
    }
    private boolean hyperMode(){return workspaceMode()==WorkspaceMode.WORKBENCH_WINDOWS;}
    private void prepareSplitEntry(AppWindow current){
        if(current==null||current.width.value<=0||hyperSession.size()!=2)return;
        HyperRibbonSession.LayoutSnapshot split=ribbon.layout(false);
        boolean first=current.windowId.equals(split.order.get(0));
        AppWindow neighbor=byWindowId(split.order.get(first?1:0));
        if(neighbor==null||slots.primaryCard(neighbor.id))return;
        // Don't fly a sidebar thumbnail or its loading cover across the live pane.
        // Start from the adjacent edge and let both springs reveal the new split.
        if(split.vertical){
            float height=split.boundsOf(neighbor.windowId).height();
            neighbor.x.snap(current.x.value);
            neighbor.y.snap(first?current.y.value+current.height.value+split.gapPx
                    :current.y.value-height-split.gapPx);
            neighbor.width.snap(current.width.value);
            neighbor.height.snap(height);
        }else{
            float width=split.boundsOf(neighbor.windowId).width();
            neighbor.x.snap(first?current.x.value+current.width.value+split.gapPx
                    :current.x.value-width-split.gapPx);
            neighbor.y.snap(current.y.value);
            neighbor.width.snap(width);
            neighbor.height.snap(current.height.value);
        }
    }
    private boolean isHorizontalRailFast(){
        if(oneStepMode()||railHidden())return false;
        return style.edgeFor(isPhonePortraitNow())!=WorkspaceStyle.RailEdge.SIDE;
    }
    private StageChromePolicy.GlobalControl globalControl(){
        return globalControlFor(isHorizontalRailFast());
    }
    private StageChromePolicy.GlobalControl globalControlFor(boolean isHorizontalRail){
        FloatingHubConfig.Placement placement=floatingHubConfig!=null
                ?floatingHubConfig.placement:FloatingHubConfig.DEFAULT_PLACEMENT;
        return StageChromePolicy.globalControl(workspaceMode(),presentation.workspaceFullscreen(),
                isHorizontalRail,railHidden(),style.railRight,placement,stageChromeReady());
    }
    private boolean cancelHyperHandles(){
        boolean consumed=false;
        for(AppWindow item:windows)if(item.hyperDots!=null)consumed|=item.hyperDots.cancelGesture();
        return consumed;
    }
    private boolean cancelHyperDrag(){
        if(touchGestures!=null)touchGestures.interruptRibbonPan();
        boolean displaced=hyperLift.active()||(ribbon!=null&&ribbon.resizingWindow()!=null);
        hyperLift.clear();
        cancelHyperHandles();
        settlingRibbonPane=null;
        ribbonRebalancing=false;
        typingResizeWindow=null;
        if(ribbon!=null)ribbon.cancel();
        if(hyperDividers!=null)hyperDividers.cancel();
        return displaced;
    }
    private boolean isHyperWindowOnScreen(String windowId){
        if(scene==null||scene.getWidth()==0)return true;
        return ribbon.layout(false).isOnScreen(windowId);
    }
    private void syncHyperSession(){
        List<String> ids=new ArrayList<>(windows.size());
        for(AppWindow w:windows)if(!w.removed&&!w.closing)ids.add(w.windowId);
        if(restoring&&initial!=null){
            for(AppTarget target:initial)if(target!=null&&target.id!=null&&!ids.contains(target.id))ids.add(target.id);
        }
        boolean landscape=scene==null||scene.getWidth()>=scene.getHeight();
        boolean compactPortrait=isPhonePortraitNow();
        boolean vertical=landscape&&!compactPortrait&&hyperLandscapeVertical;
        boolean orientationModeChanged=hyperSession.compactPortrait()!=compactPortrait
                ||hyperSession.vertical()!=vertical;
        hyperSession.sync(ids,landscape,compactPortrait,vertical);
        if(orientationModeChanged&&scene!=null&&scene.getWidth()>0){
            String focus=hyperSession.focusedWindowId();
            if(focus!=null)hyperSession.scrollToReveal(focus,scene.getWidth(),hyperViewportHeight(),
                    stageDensity(),presentation.workspaceFullscreen());
        }
    }
    private AppWindow byWindowId(String windowId){
        if(windowId==null)return null;
        for(int i=0;i<windows.size();i++){
            AppWindow w=windows.get(i);
            if(!w.removed&&windowId.equals(w.windowId))return w;
        }
        return null;
    }
    private HyperFloatingDots ensureHyperDots(AppWindow w){
        if(w.hyperDots!=null)return w.hyperDots;
        HyperFloatingDots dots=new HyperFloatingDots(this,w.name,new HyperFloatingDots.Actions(){
            @Override public void onTap(View anchor){
                if(!hyperMode()||w.removed)return;
                AppWindow before=inputTarget();
                HyperRibbonSession.Position origin=hyperSession.position(ribbon.layout(false),
                        before==null?null:before.windowId);
                focusHyperWindow(w,false);
                applyHyperFrame();
                showHyperWindowMenu(w,anchor,origin);
            }
            @Override public boolean onLiftStart(){
                if(!hyperMode()||ending||paused||switchingDefinition||restoring||w.removed||w.closing
                        ||hyperSession.enlarged()||ribbon.dragging()||dockDragging||resizing||canvasSettling()
                        ||(animating&&!hyperLift.showing()))return false;
                ribbon.cancel(); // stop an existing fling
                if(!hyperLift.begin(ribbon.layout(false),w.windowId,w.x,w.y))return false;
                settlingRibbonPane=null;
                for(AppWindow item:windows)item.cancelTouch();
                return true;
            }
            @Override public void onLiftMove(float dx,float dy){
                if(!hyperLift.active()||!hyperLift.raised(w.windowId))return;
                if(hyperLift.move(dx,dy)){
                    for(AppWindow item:windows)hyperLift.shiftSibling(item.windowId,item.x,item.y);
                    startAnimation();
                }
                if(!animating)applyHyperFrame();
            }
            @Override public void onLiftEnd(boolean commit){
                if(!hyperLift.active()||!hyperLift.raised(w.windowId))return;
                boolean moved=hyperLift.finish(hyperSession,ribbon.layout(false),commit&&!ending&&!paused
                        &&!switchingDefinition&&hyperMode()&&!w.removed&&!w.closing);
                if(ending||switchingDefinition||!hyperMode())return;
                if(moved)focusHyperWindow(w,true);
                arrange(true);
                if(moved){
                    if(!animating)saveState();
                    refreshDock();
                    enqueueDeferredWindows();focusCurrent();syncRailActivity();
                }
            }
        });
        dots.setVisibility(View.GONE);
        w.hyperDots=dots;
        scene.addView(dots,new FrameLayout.LayoutParams(dp(HyperFloatingDots.TOUCH_WIDTH_DP),dp(HyperFloatingDots.TOUCH_HEIGHT_DP)));
        return dots;
    }
    private boolean focusHyperWindow(AppWindow w,boolean reveal){
        if(w==null||w.removed||w.closing)return false;
        syncHyperSession();
        // Stable canvases aren't re-probed in the background. Discard stale keyboard
        // geometry on return, including reports still in flight from the last focus.
        if(w.bufferEdge!=0&&w.id!=slots.primary()){
            w.imeInsetTop=1f;
            w.portraitInputGeneration++;
        }
        boolean changed=hyperSession.focus(w.windowId);
        if(reveal&&scene!=null&&scene.getWidth()>0){
            ribbon.stopHyperFling();
            changed|=hyperSession.scrollToReveal(w.windowId,scene.getWidth(),hyperViewportHeight(),
                    getResources().getDisplayMetrics().density,presentation.workspaceFullscreen());
        }
        slots.select(w.id);
        if(draft!=null)draft.options(draft.snapshot().options.remember(w.component));
        updateTitle();
        return changed;
    }
    private void showHyperWindowMenu(AppWindow w,View anchor,HyperRibbonSession.Position origin){
        if(ending||w==null||w.removed||!hyperMode())return;
        syncHyperSession();
        List<String> order=hyperSession.order();
        int idx=order.indexOf(w.windowId);
        boolean landscape=scene==null||scene.getWidth()>=scene.getHeight();
        boolean enlarged=hyperSession.enlarged();
        boolean canMoveLeft=idx>0,canMoveRight=idx>=0&&idx<order.size()-1;
        var width=new WindowActionMenu.Width(hyperSession.widthFraction(w.windowId),
                canMoveLeft,canMoveRight,hyperSession.vertical(),hyperSession.usesPairSplit());
        WorkbenchDialog menu=WindowActionMenu.create(this,anchor,w.name,w.badge.icon.getDrawable(),
                windowSpec(w,enlarged,false),width,new WindowCommands(w){
            @Override public void toggleEnlarge(){
                if(!hyperMode()||ending||paused||switchingDefinition)return;
                if(enlarged){
                    if(!w.removed&&w.windowId.equals(hyperSession.focusedWindowId()))restoreTemporaryLayout();
                    return;
                }
                if(!hyperInputReady(w))return;
                cancelHyperDrag();
                if(hyperSession.enlarge(w.windowId,origin))applyTemporaryLayout(true);
            }
            @Override public void openOnPhysical(){StageActivity.this.openOnPhysicalDisplay(w);}
            @Override public void setWidth(float widthFraction){
                if(hyperSession.setMenuWidth(w.windowId,widthFraction)){
                    hyperSession.scrollToReveal(w.windowId,scene.getWidth(),hyperViewportHeight(),
                            stageDensity(),presentation.workspaceFullscreen());
                    settlingRibbonPane=w.windowId;
                    syncResizeVeil();
                    liveReflow=true;resizeHyperPanes(w,null);arrange(true);
                    refreshDock();enqueueDeferredWindows();focusCurrent();syncRailActivity();
                }
            }
            @Override public void move(int delta){
                if(hyperSession.moveWindow(w.windowId,delta)){
                    hyperSession.scrollToReveal(w.windowId,scene.getWidth(),hyperViewportHeight(),
                            stageDensity(),presentation.workspaceFullscreen());
                    arrange(true);refreshDock();enqueueDeferredWindows();focusCurrent();syncRailActivity();
                }
            }
        },()->hyperMode()&&!ending&&!paused&&!stopped&&!switchingDefinition
                &&!w.removed&&!w.closing&&byWindowId(w.windowId)==w,buildWindowDpiControl(w));
        windowActionMenu=menu;
        showWorkbenchDialog(menu);
    }
    private void replaceAppWindow(AppWindow previous,AppTarget target){
        if(ending||paused||stopped||switchingDefinition||restoring
                ||previous.removed||previous.closing||previous.returningToSystem||previous.closeAfterOpen
                ||byWindowId(previous.windowId)!=previous||hyperMode()&&!hyperSession.order().contains(previous.windowId))return;
        ComponentName name=ComponentName.unflattenFromString(target.component);
        if(name==null||target.packageName.equals(getPackageName())
                ||TaskTerminationPolicy.isProtectedWorkbenchPackage(target.packageName))return;
        PackageManager packages=getPackageManager();
        ActivityInfo info=AppLaunchEntries.find(packages,name);
        if(info==null&&target.userId==0){notice("应用暂不可用，已保留原窗口");return;}
        if(!slots.canReplaceWindow(previous.id,target)){
            notice("应用已在工作台中，请选择其他应用");return;
        }
        int display=previous.display>0?previous.display:previous.pendingCloseDisplay;
        if(previous.retrying||display<=0&&previous.requested){
            notice("原应用正在启动，请稍后再替换");return;
        }
        String label=info==null?target.packageName:AppLaunchEntries.label(packages,info);
        AppWindow incoming=new AppWindow(nextId++,target,label,info);
        WorkspaceMode mode=workspaceMode();
        Runnable commit=()->commitWindowReplacement(previous,incoming,target,info,mode);
        if(display>0)returnWindowToSystem(previous,display,incoming.cover,commit);
        else commit.run();
    }
    private void commitWindowReplacement(AppWindow previous,AppWindow incoming,AppTarget target,ActivityInfo info,WorkspaceMode mode){
        // Commit both identities before sizing the first surface. A remove/add layout would
        // reset the split ratio and briefly resize every other pane.
        if(ending||switchingDefinition||previous.removed||byWindowId(previous.windowId)!=previous)return;
        if(workspaceMode()!=mode||hyperMode()&&(!hyperSession.order().contains(previous.windowId)
                ||hyperSession.order().contains(target.id))||!slots.replaceWindow(previous.id,incoming.id,target)){
            // A mode switch or another selection overtook the handoff. The old display
            // is gone, so let the original member reconnect to its background task.
            reconnectReleasedWindow(previous);
            return;
        }
        if(hyperMode())hyperSession.replaceWindow(previous.windowId,incoming.windowId);
        if(spatialMode())spatial.replaceWindow(previous.windowId,incoming.windowId);
        if(desktopMode())desktop.replaceWindow(previous.windowId,incoming.windowId);
        railActivity.forgetCard(previous.windowId);
        windows.set(windows.indexOf(previous),incoming);
        releaseWindow(previous,true);
        attachWindow(incoming,info);
        if(hyperMode())focusHyperWindow(incoming,false);
        else if(spatialMode()||desktopMode())focusIndependentWindow(incoming);
        arrange(false);
        changed();
        focusCurrent();
    }
    private void showHyperArrangeMenu(View anchor){showHyperArrangeMenu(anchor,null);}
    private void showHyperArrangeMenu(View anchor,StageMenuNavigator.Parent parent){
        if(ending||!hyperMode())return;
        if(hyperSession.enlarged())restoreTemporaryLayout();
        syncHyperSession();
        HyperRibbonSession.LayoutSnapshot snap=ribbon.layout(false);
        int onScreen=0;
        for(String id:snap.order)if(snap.isOnScreen(id))onScreen++;
        boolean landscape=scene.getWidth()>=scene.getHeight();
        showWorkbenchDialog(HyperArrangePanel.arrangeMenu(this,anchor,snap.order.size(),onScreen,
                landscape,hyperLandscapeVertical,ribbonActions(landscape)).backTo(parent));
    }
    private HyperArrangePanel.RibbonActions ribbonActions(boolean landscape){
        return new HyperArrangePanel.RibbonActions(){
            private void prepare(){
                if(hyperSession.enlarged())restoreTemporaryLayout();
                syncHyperSession();
            }
            @Override public void resetUniformColumns(){
                prepare();
                if(hyperSession.resetToUniformColumns(landscape)){
                    String focus=hyperSession.focusedWindowId();
                    if(hyperSession.snapsToMainWindow()&&focus!=null&&scene!=null&&scene.getWidth()>0){
                        hyperSession.scrollToReveal(focus,scene.getWidth(),hyperViewportHeight(),
                                stageDensity(),presentation.workspaceFullscreen());
                    }
                    liveReflow=true;layoutDirty=true;relayout(true);refreshDock();
                }
            }
            @Override public void fitEvenly(){
                prepare();
                float extent=hyperSession.vertical()?hyperViewportHeight():scene.getWidth();
                if(hyperSession.fitEvenly(extent,stageDensity(),landscape)){
                    liveReflow=true;layoutDirty=true;relayout(true);refreshDock();
                }
            }
            @Override public void addApp(){pickApp();}
            @Override public void setLandscapeVertical(boolean vertical){
                if(hyperLandscapeVertical==vertical)return;
                prepare();
                hyperLandscapeVertical=vertical;
                saveMenuPreferences();
                if(hyperMode()){
                    cancelHyperDrag();
                    syncHyperSession();
                    String focus=hyperSession.focusedWindowId();
                    if(focus!=null&&scene!=null&&scene.getWidth()>0){
                        hyperSession.scrollToReveal(focus,scene.getWidth(),hyperViewportHeight(),
                                stageDensity(),presentation.workspaceFullscreen());
                    }
                    beginRibbonRebalance();
                    liveReflow=true;layoutDirty=true;relayout(true);refreshDock();
                    focusCurrent();
                    if(stageMenuDialog==null)notice(vertical?"已切为上下连排 · 点上下边缘快速切换":"已切为左右连排");
                }
            }
        };
    }
    private void arrangeAfterMembershipChange(boolean crossesPairBoundary){
        arrange(true);
        if(crossesPairBoundary&&hyperMode()&&animating)beginRibbonRebalance();
    }

    private void beginRibbonRebalance(){
        // Both switching between two and three panes and temporary enlargement
        // change native canvas sizes. Cover the old pixels before relayout.
        ribbonRebalancing=true;
        syncResizeVeil();
    }

    private void resizeHyperPanes(AppWindow w,AppWindow fill){
        if(ending||w==null||w.removed||w.closing||!hyperMode())return;
        // Both changed surfaces share a generation and stay covered until
        // the last matching frame arrives. Translating siblings keep their canvas.
        List<AppWindow> panes=hyperSession.usesPairSplit()?windows:
                fill==null?Collections.singletonList(w):java.util.Arrays.asList(w,fill);
        resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,false,false,panes);
    }
    private void resizeHyperRebalancedWindows(){
        if(ending||!hyperMode()||scene==null||scene.getWidth()<=0||scene.getHeight()<=0)return;
        HyperRibbonSession.LayoutSnapshot snap=ribbon.layout(false);
        List<AppWindow> changed=new ArrayList<>();
        for(AppWindow other:windows){
            if(other.removed||other.closing)continue;
            if(!snap.isOnScreen(other.windowId))continue;
            StageLayout.Bounds b=snap.boundsOf(other.windowId);
            if(b==null)continue;
            int tw=Math.max(1,Math.round(b.width())),th=Math.max(1,Math.round(b.height()));
            if(Math.abs(tw-other.canvasWidth)>4||Math.abs(th-other.canvasHeight)>4){
                if(other.display>0)changed.add(other);
                else resizeSurface(other,false,false);
            }
        }
        if(!changed.isEmpty()){
            liveReflow=true;
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,false,false,changed);
        }
    }
    private void applyHyperFrame(){
        applyHyperFrame(ribbon.layout(ribbon.resizingWindow()!=null));
    }
    private void applyHyperFrame(HyperRibbonSession.LayoutSnapshot snap){
        backdropHost.scene.setRailOverMirror(false);
        if(!frameMoving&&!animating){
            settlingRibbonPane=null;
            ribbonRebalancing=false;
            hyperLift.settled();
        }
        boolean hideDividers=hyperLift.showing()||hyperDrop.previewing();
        if(hyperDividers!=null)hyperDividers.update(hideDividers?null:snap);
        String focusedId=hyperSession.focusedWindowId();
        for(AppWindow w:windows){
            w.syncContentCrop(false,0f,0f);
            w.badge.setVisibility(View.INVISIBLE);
            w.chrome.setVisibility(View.GONE);
            w.parallelHidden=false;
            boolean onScreen=snap.isOnScreen(w.windowId);
            w.refreshSample.setVisibility(onScreen,false);
            HyperFloatingDots dots=ensureHyperDots(w);
            w.setImportantForAccessibility(onScreen?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            boolean raised=hyperLift.raised(w.windowId);
            w.setTranslationZ(raised?dp(26):dp(4));
            w.syncClipBounds(false,0,0,0,0);
            float wx=(float)w.x.value,wy=(float)w.y.value,ww=(float)w.width.value,wh=(float)w.height.value;
            if(!hideDividers&&hyperDividers!=null){
                float axisStart=snap.vertical?wy:wx;
                float axisEnd=snap.vertical?wy+wh:wx+ww;
                if(snap.pairSplit)hyperDividers.trackPair(w.windowId,wx,wx+ww);
                else if(!snap.order.isEmpty())hyperDividers.trackPane(w.windowId,axisStart,axisEnd);
            }
            boolean visualOnScreen=ww>0&&wh>0&&wx+ww>1f&&wx<snap.viewportWidth-1f
                    &&wy+wh>1f&&wy<snap.viewportHeight-1f;
            w.setAlpha(visualOnScreen?1f:0f);
            if(ww>0&&wh>0){
                w.pose.applyBounds(w,wx,wy,ww,wh,w.canvasWidth,w.canvasHeight);
                if(w.fullscreenPreview!=null&&w.fullscreenPreview.getDrawable() instanceof OpenCanvasResizePreview preview)
                    preview.setPaneSize(ww,wh);
                w.syncOutline();
            }
            float dotCx=wx+ww*0.5f;
            boolean verticalDotsClear=!snap.vertical||(!snap.isPartiallyOffScreen(w.windowId)
                    &&wy>=-dp(4)&&wy+dp(HyperFloatingDots.TOUCH_HEIGHT_DP)<snap.viewportHeight);
            if((!hyperSession.expandedForInput()||w.windowId.equals(focusedId))
                    &&!hyperDrop.previewing()&&ribbon.resizingWindow()==null&&visualOnScreen&&verticalDotsClear
                    &&ww>dp(64)&&wh>dp(64)&&dotCx>dp(20)&&dotCx<snap.viewportWidth-dp(20)){
                dots.setVerticalDrag(snap.vertical);
                dots.setFocusedStyle(w.windowId.equals(focusedId));
                dots.setBackgroundActive(PlatformCapabilities.supportsRailPause(Build.VERSION.SDK_INT)&&isWindowKeptActive(w));
                dots.setVisibility(View.VISIBLE);
                dots.position(wx,wy,ww,raised?dp(27):dp(22));
            }else{
                dots.setVisibility(View.GONE);
            }
        }
        addCard.setVisibility(View.INVISIBLE);
        parallelDividers.showDropTarget(null,null);
        parallelDividers.showAddTarget(null);
        parallelDividers.update(null,.5f,.5f,.5f);
        parallelWindowControls.update(null,Collections.emptyList(),Collections.emptyList(),StagePresentation.WindowMenus.HIDDEN,-1);
        syncResizeVeil();
        updateSplitDivider();
        syncDisplayMirrors();
    }
    private void syncResizeVeil(){
        if(resizeVeil==null)return;
        if(desktopMode()){
            resizeVeil.clearImmediate();
            if(desktopController==null)return;
            desktopController.beginVeilSync();
            for(int i=0,n=windows.size();i<n;i++){
                AppWindow w=windows.get(i);
                if(w.removed||w.closing||w.getAlpha()<=0.05f||!desktop.visible(w.windowId))continue;
                float ww=(float)w.width.value,wh=(float)w.height.value;
                if(ww<=2f||wh<=2f)continue;
                boolean activelyResizing=desktop.resizing(w.windowId);
                boolean awaitingCommit=w.resizeVeilUpdate!=null;
                boolean show=ResizeVeilPolicy.shouldShowVeil(
                        activelyResizing,awaitingCommit,false,ww,wh,w.canvasWidth,w.canvasHeight);
                boolean instant=awaitingCommit||desktop.unsnapping(w.windowId);
                desktopController.setVeil(w.windowId,show,instant);
            }
            desktopController.endVeilSync();
            return;
        }
        if(desktopController!=null&&desktopController.hasActiveVeil())desktopController.clearVeilsImmediate();
        boolean hyper=hyperMode();
        boolean parallel=parallelMode();
        boolean inserting=hyper&&hyperDrop.covering(frameMoving||animating);
        boolean stripPreview=hyper&&(ribbon.resizingWindow()!=null||settlingRibbonPane!=null||inserting||ribbonRebalancing);
        if(hyper&&!stripPreview){
            for(AppWindow pane:windows){
                if(!pane.removed&&!pane.closing&&pane.resizeVeilUpdate!=null){
                    stripPreview=true;
                    break;
                }
            }
        }
        boolean pair=stripPreview&&hyperSession.usesPairSplit()&&!hyperSession.enlarged()&&!inserting;
        if(!stripPreview||inserting||ribbon.resizingWindow()!=null)typingResizeWindow=null;
        String leftPane=pair?ribbon.layout(false).order.get(0):null;
        boolean coverStagePrimary=false;
        resizeVeil.beginSync();
        for(AppWindow w:windows){
            if(w.removed||w.closing||w.getAlpha()<=0.05f)continue;
            float wx=(float)w.x.value,wy=(float)w.y.value,ww=(float)w.width.value,wh=(float)w.height.value;
            if(ww<=2f||wh<=2f)continue;
            float radius=w.effectiveCornerRadiusPx();
            boolean activelyResizing;
            String badge=null;
            if(hyper){
                // A translated neighbour can be downsampled even without any resize.
                activelyResizing=stripPreview&&(typingResizeWindow==null||typingResizeWindow.equals(w.windowId));
                if(pair)badge=w.windowId.equals(leftPane)?"左分屏":"右分屏";
            }else if(parallel){
                activelyResizing=parallelResizeAxis!=null&&parallelTile(w)>=0&&w!=parallelDragWindow;
            }else{
                boolean splitDragging=splitDivider!=null&&splitDivider.dragging()&&previewingMember(w);
                boolean freeResizing=movingWindow==w&&movingWindowResizing;
                activelyResizing=splitDragging||freeResizing;
            }
            boolean awaitingCommit=w.resizeVeilUpdate!=null;
            // Protected buffers, failed copies and windows paused before entering this mode
            // can have no usable image. Never pan a transparent texture over the wallpaper.
            boolean pausedWithoutFrame=hyper&&w.railPreview==null&&w.ready
                    &&(w.activityPaused||w.railPreviewGate.waiting());
            boolean show=(hyper&&activelyResizing)||pausedWithoutFrame||ResizeVeilPolicy.shouldShowVeil(
                    activelyResizing,awaitingCommit,false,ww,wh,w.canvasWidth,w.canvasHeight);
            if(show){
                boolean fromTiles=awaitingCommit&&w.resizeVeilUpdate.fromTiles;
                coverStagePrimary|=fromTiles;
                resizeVeil.show(w.id,wx,wy,wx+ww,wy+wh,radius,w.badge.icon.getDrawable(),badge,hyper||parallel||fromTiles,parallel);
            }else{
                resizeVeil.trackBoundsIfActive(w.id,wx,wy,wx+ww,wy+wh,radius);
            }
        }
        resizeVeil.endSync();
        // The focused Stage window is at 40dp, above the usual 23dp resize layer.
        if(resizeVeil.getVisibility()==View.VISIBLE)resizeVeil.setTranslationZ(dp(coverStagePrimary?42:23));
    }
    private boolean openCanvasMode(){return presentation.openCanvasMode();}
    private boolean floatingControlsMode(){return presentation.usesFloatingControls();}
    private void syncOpenCanvas(){
        openCanvas.sync(slots.activeCardIds());
    }
    private int openCanvasSlot(AppWindow w){
        WorkspaceCard card=w==null?null:slots.card(w.id);
        return card==null?-1:openCanvas.indexOf(card.id);
    }
    private void relayoutOpenCanvasSwap(){
        // A pair trades places at its existing sizes. Crossing two panes in
        // flight exposes the wallpaper on both sides of the seam.
        liveReflow=true;layoutDirty=true;relayout(!openCanvas.isPairMode());
    }
    private void resetOpenCanvasEmptyMotion(){
        for(int i=0;i<OpenCanvasSession.MAX_VISIBLE;i++){
            openCanvasEmptyW[i].snap(0);
            openCanvasEmptyH[i].snap(0);
            openCanvasEmptyPeek[i]=null;
        }
    }
    private boolean isOpenCanvasCompactPhone(){
        if(canvasController!=null&&scene!=null&&scene.getWidth()>0&&scene.getHeight()>0){
            return canvasController.isCompactPhone();
        }
        int w=scene!=null&&scene.getWidth()>0?scene.getWidth():stageBounds().width();
        int h=Math.max(1,(scene!=null&&scene.getHeight()>0?scene.getHeight():stageBounds().height())-persistentDockInsetPx());
        return OpenCanvasLayout.isCompactPhone(w,h,stageDensity());
    }
    private void enlargeOpenCanvasWindow(String cardId){
        AppWindow before=inputTarget();
        String member=before==null?null:before.windowId;
        if(openCanvas.isPhoneGrid(isOpenCanvasCompactPhone())
                ?openCanvas.zoomPhoneGrid(cardId,member):openCanvas.expandTemporarily(cardId,member)){
            activateOpenCanvasFocus();
            applyTemporaryLayout(true);
        }
    }
    private void setOpenCanvasSlotExpanded(int slot,boolean expanded){
        if(expanded&&openCanvasMode()&&openCanvas.isPhoneGrid(isOpenCanvasCompactPhone())){
            enlargeOpenCanvasWindow(openCanvas.cardAtSlot(slot));
            return;
        }
        if(!openCanvasMode())return;
        if(openCanvas.setExpanded(slot,expanded)){
            if(expanded)scrollLink.clear();
            if(expanded){activateOpenCanvasFocus();focusCurrent();}
            setFloatingControlsVisible(false);
            liveReflow=true;
            layoutDirty=true;
            relayout(true);
        }else{
            arrange(true);
        }
    }
    private void focusOpenCanvasWindow(AppWindow w){
        if(openCanvasFocus==w)return;
        AppWindow previous=openCanvasFocus==null?inputTarget():openCanvasFocus;
        keyboard.release(service,session);
        if(previous!=null&&previous!=w)previous.cancelTouch();
        openCanvasFocus=w;
    }
    private void activateOpenCanvasFocus(){
        AppWindow target=openCanvasFocusedMember();
        if(target==null)return;
        focusOpenCanvasWindow(target);
        ensureCardLoading(target,true);
    }
    private AppWindow openCanvasFocusedMember(){
        if(openCanvas.isOverview())return null;
        WorkspaceCard cached=openCanvasFocus==null?null:slots.card(openCanvasFocus.id);
        if(cached!=null&&openCanvas.acceptsInput(cached.id))return openCanvasFocus;
        String cardId=openCanvas.focusedCardId();
        if(cardId==null)return null;
        AppWindow first=parallelWindowForCard(cardId);
        if(first==null)return null;
        AppWindow preferred=byWindowId(slots.card(first.id).focusedWindowId);
        return preferred==null?first:preferred;
    }
    private void focusOpenCanvasSlot(int slot,boolean animate){
        if(!openCanvasMode()||slot<0||slot>=openCanvas.displaySlotCount()||openCanvas.isSlotEmpty(slot))return;
        openCanvas.setOverview(false);
        openCanvas.focusSlot(slot);
        activateOpenCanvasFocus();
        arrange(animate);
        focusCurrent();
        refreshDock();
        saveState();
        syncRailActivity();
    }
    private void selectOpenCanvasOverviewSlot(int slot){
        if(!openCanvasMode())return;
        if(openCanvas.selectFromOverview(slot)){
            focusOpenCanvasSlot(openCanvas.focusedSlot(),true);
        }
    }
    private void setOpenCanvasOverview(boolean enabled){
        if(!openCanvasMode())return;
        cancelOpenCanvasPeek();
        setFloatingControlsVisible(false);
        if(openCanvas.setOverview(enabled)){
            keyboard.release(service,session);
            for(AppWindow w:windows)w.cancelTouch();
            arrange(true);
            focusCurrent();
            refreshDock();
            saveState();
        }
    }
    private void toggleOpenCanvasOverview(){
        if(!openCanvasMode())return;
        if(!openCanvas.canOverview()){
            notice("请先添加应用再使用全景总览");
            return;
        }
        setOpenCanvasOverview(!openCanvas.isOverview());
    }
    private void pickAppForOpenCanvasSlot(int slot){
        if(ending||paused||!openCanvasMode())return;
        if(slot<0||slot>=openCanvas.displaySlotCount())return;
        if(!openCanvas.isSlotEmpty(slot)){
            focusOpenCanvasSlot(slot,true);
            return;
        }
        pickApp(null,null,null,slot);
    }
    private void selectOpenCanvasWindowToSlot(AppWindow w,int targetSlot){
        if(ending||w==null||w.removed||w.closing||!openCanvasMode())return;
        syncOpenCanvas();
        WorkspaceCard card=slots.card(w.id);
        if(card==null)return;
        if(targetSlot<0||targetSlot>=openCanvas.displaySlotCount()){
            selectOpenCanvasWindow(w,null);return;
        }
        boolean membershipChanged=openCanvas.placeInSlot(card.id,targetSlot);
        setFloatingControlsVisible(false);
        focusOpenCanvasWindow(w);
        ensureCardLoading(w,true);
        if(membershipChanged||layoutDirty){
            liveReflow=true;
            layoutDirty=true;
            relayout(true);
        }else{
            arrange(true);
        }
        focusCurrent();
        refreshDock();
        saveState();
        if(appPanel!=null)appPanel.refresh();
        syncRailActivity();
    }
    private void selectOpenCanvasWindow(AppWindow w,String targetCardId){
        selectOpenCanvasWindow(w,targetCardId,null,null,0);
    }
    private void selectOpenCanvasWindow(AppWindow w,String targetCardId,Runnable after,
                                        NotificationRoutes.Opening notificationOpening,int notificationAttempt){
        if(ending||w==null||w.removed||w.closing||!openCanvasMode())return;
        syncOpenCanvas();
        WorkspaceCard card=slots.card(w.id);
        if(card==null)return;
        boolean swappingPair=targetCardId!=null&&openCanvas.isPairMode()&&openCanvas.indexOf(card.id)>=0;
        boolean membershipChanged;
        if(targetCardId!=null){
            if(openCanvas.indexOf(targetCardId)<0)return;
            membershipChanged=openCanvas.replaceSlot(card.id,targetCardId);
            if(!membershipChanged&&openCanvas.indexOf(card.id)<0)return;
        }else{
            membershipChanged=openCanvas.reveal(card.id,openCanvas.focusedCardId());
        }
        setFloatingControlsVisible(false);
        focusOpenCanvasWindow(w);
        ensureCardLoading(w,true);
        Runnable finish=()->{
            if(ending||w.removed||w.closing||!openCanvasMode()
                    ||(openCanvasFocus!=null&&openCanvasFocus!=w)){
                onNotificationSelectionSuperseded(notificationOpening,notificationAttempt);
                return;
            }
            if(membershipChanged&&swappingPair){
                relayoutOpenCanvasSwap();
            }else if(membershipChanged||layoutDirty){
                liveReflow=true;
                layoutDirty=true;
                relayout(true);
            }else{
                arrange(true);
            }
            focusCurrent();
            refreshDock();
            saveState();
            if(appPanel!=null)appPanel.refresh();
            if(after!=null)after.run();
            syncRailActivity();
        };
        if(railNeedsResume(w))resumeRailCard(w,finish,()->handleNotificationResumeCancelled(notificationOpening,notificationAttempt,w));
        else finish.run();
    }
    private boolean openCanvasDragging(){
        return openCanvasMode()&&(openCanvasDragBase!=null||canvasController!=null&&canvasController.peekDragging());
    }
    private void cancelOpenCanvasPeek(){
        if(canvasController!=null)canvasController.cancelPeek();
        openCanvasDragBase=null;
        openCanvasGrabberSlot=-1;
    }
    private boolean oneStepMode(){return presentation.oneStepMode();}
    private void registerModeController(StageModeController controller){
        if(controller!=null)modeControllers.put(controller.mode(),controller);
    }
    private void showModePicker(View anchor){
        showModePicker(anchor,null);
    }
    private void showModePicker(View anchor,Runnable onBack){
        if(ending)return;
        showWorkbenchDialog(StageModePanel.create(this,anchor,workspaceMode(),defaultWorkspaceMode,
                this::switchWorkspaceMode,this::setDefaultWorkspaceMode,onBack));
    }
    private void setDefaultWorkspaceMode(WorkspaceMode target){
        if(ending)return;
        WorkspaceMode resolved=WorkspaceModeSpec.resolveAvailableOrNull(target);
        if(defaultWorkspaceMode==resolved&&lastQueuedMenuPreferences!=null)return;
        defaultWorkspaceMode=resolved;
        saveMenuPreferences();
    }
    private void switchWorkspaceMode(WorkspaceMode target){
        if(ending||target==null)return;
        applyAppearance(style,target);
    }
    private void quickSwitchWorkspaceMode(){
        if(ending)return;
        FloatingHubConfig cfg=floatingHubConfig!=null?floatingHubConfig:FloatingHubConfig.DEFAULT;
        WorkspaceMode current=WorkspaceModeSpec.resolveAvailable(workspaceMode());
        WorkspaceMode target=WorkspaceModeSpec.nextQuickSwitchMode(cfg,current);
        if(target==null||target==current)return;
        switchWorkspaceMode(target);
        notice("已切换至 "+WorkspaceModeSpec.of(target).label);
    }
    private boolean iconRail(){return style.cardMode==WorkspaceStyle.CARDS_ICONS;}
    private boolean railHidden(){return style.railHidden||presentation.stageEnlarged();}
    private boolean topRail(){return !oneStepMode()&&layout().topRail();}
    private boolean horizontalRail(){return !oneStepMode()&&layout().horizontalRail();}
    private boolean bottomRail(){return !oneStepMode()&&layout().bottomRail();}
    private float sideTilt(){return oneStepMode()?0f:layout().sideTilt();}
    private void syncParallelTiles(){
        parallelTiles.sync(slots.activeCardIds());
        syncParallelVisibleToDraft();
    }
    private void syncParallelVisibleToDraft(){
        if(draft==null||!started||restoring||!parallelMode()||switchingDefinition)return;
        WorkspaceDefinition current=draft.snapshot();
        List<String> grid=parallelTiles.gridCardIds();
        if(grid.isEmpty())return;
        if(!cardsStartWith(current.cards,grid))slots.orderCardsFront(grid);
        if(!parallelTiles.matchesVisible(current.options.parallelVisibleCards))
            draft.options(draft.snapshot().options.parallelVisibleCards(grid));
    }
    private static boolean cardsStartWith(List<WorkspaceCard> cards,List<String> prefix){
        if(cards.size()<prefix.size())return false;
        for(int i=0;i<prefix.size();i++)if(!cards.get(i).id.equals(prefix.get(i)))return false;
        return true;
    }
    private int parallelTile(AppWindow w){
        WorkspaceCard card=slots.card(w.id);int actual=card==null?-1:parallelTiles.indexOf(card.id);
        int count=Math.min(ParallelSession.MAX_VISIBLE,parallelTiles.size()+(parallelInsertPreviewSlot>=0?1:0));
        return ParallelSession.displayedSlot(actual,parallelInsertPreviewSlot,count);
    }
    private StageLayout layout(){
        float uiDensity=stageDensity();
        boolean dockVisible=draft==null||draft.snapshot().options.dockVisible;
        boolean dockAutoHide=draft!=null&&draft.snapshot().options.dockAutoHide;
        boolean dockAlways=dockDisplayMode()==WorkspaceOptions.DockDisplayMode.ALWAYS;
        boolean stageEnlarged=presentation.stageEnlarged();
        if(geometry==null||!geometry.matches(scene.getWidth(),scene.getHeight(),uiDensity,presentation.workspaceFullscreen(),slots.size(),style,sideSecondaryActionVisible,stageEnlarged)
                ||geometryDockVisible!=dockVisible||geometryDockAutoHide!=dockAutoHide){
            geometry=new StageLayout(scene.getWidth(),scene.getHeight(),uiDensity,presentation.workspaceFullscreen(),slots.size(),style,sideSecondaryActionVisible,stageEnlarged);
            geometry.configureRailAdd(windowPreferences.enabled(Option.HIDE_RAIL_ADD),dockAlways);
            StageLayout normalCanvas=canvasLayout();
            StageLayout.Bounds normalPrimary=normalCanvas.canvasTarget(0,0);
            geometry.railAspectRatio=normalPrimary.width()/normalPrimary.height();
            geometry.railReferenceHeight=normalCanvas.railHeight();
            geometryDockVisible=dockVisible;
            geometryDockAutoHide=dockAutoHide;
        }
        geometry.dockInset=persistentDockActive()?dp(geometry.dockInsetDp()):0;
        geometry.dockRevealWidth=0;
        int topReserve=0,bottomReserve=0;
        int controlSlot=StageLayout.RAIL_CONTROL_NONE;
        if(workspaceMode()==WorkspaceMode.STAGE&&!geometry.horizontalRail()&&!railHidden()&&toolbar!=null){
            StageChromePolicy.GlobalControl ctrl=globalControlFor(false);
            if(ctrl==StageChromePolicy.GlobalControl.STAGE_BAR){
                int barHeight=toolbar.desiredHeightPx(Math.round(geometry.railWidth()));
                controlSlot=StageLayout.RAIL_CONTROL_TOP;
                int toolbarTop=presentation.immersive()?Math.max(dp(4),menuCutoutTop):0;
                topReserve=toolbarTop+barHeight+dp(6);
            }
        }else if(workspaceMode()!=WorkspaceMode.STAGE||geometry.horizontalRail()||railHidden()){
            controlSlot=StageLayout.RAIL_CONTROL_TOP;
        }
        geometry.railControlSlot=controlSlot;
        geometry.topControlReservePx=topReserve;
        geometry.bottomControlReservePx=bottomReserve;
        return geometry;
    }
    private StageLayout canvasLayout(){return canvasLayout(false,false);}
    private StageLayout canvasLayout(boolean fullscreen){return canvasLayout(fullscreen,false);}
    private StageLayout canvasLayout(boolean fullscreen,boolean enlarged){
        // The laid-out scene is authoritative: WindowMetrics can report different bar insets.
        // A fullscreen cold start or rotation has no measured normal rail reference yet.
        float uiDensity=stageDensity();
        int width,height;
        if(fullscreen||externalStageActive()){
            width=Math.max(1,externalStageActive()&&scene.getWidth()<=1?externalPresenter.stageWidth():scene.getWidth());
            height=Math.max(1,externalStageActive()&&scene.getHeight()<=1?externalPresenter.stageHeight():scene.getHeight());
        }
        else if(normalScene.resolve(backdropHost.getWidth(),backdropHost.getHeight(),uiDensity,
                presentation.immersive(),scene.getWidth(),scene.getHeight())){
            width=normalScene.width();height=normalScene.height();
        }else{
            android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
            WindowInsets metricsInsets=backdropHost.getRootWindowInsets();
            if(metricsInsets==null)metricsInsets=WindowCompat.currentWindowInsets(this,backdropHost);
            android.graphics.Insets safe=metricsInsets!=null
                    ?backdropHost.safeInsets(metricsInsets,bounds.width(),bounds.height(),uiDensity)
                    :android.graphics.Insets.NONE;
            width=Math.max(1,bounds.width()-safe.left-safe.right);height=Math.max(1,bounds.height()-safe.top-safe.bottom);
        }
        StageLayout cached=enlarged
                ?(fullscreen?enlargedFullscreenCanvasGeometry:enlargedCanvasGeometry)
                :(fullscreen?fullscreenCanvasGeometry:normalCanvasGeometry);
        if(cached==null||!cached.matches(width,height,uiDensity,fullscreen,slots.size(),style,sideSecondaryActionVisible,enlarged)){
            cached=new StageLayout(width,height,uiDensity,fullscreen,slots.size(),style,sideSecondaryActionVisible,enlarged);
            if(enlarged){
                if(fullscreen)enlargedFullscreenCanvasGeometry=cached;else enlargedCanvasGeometry=cached;
            }else{
                if(fullscreen)fullscreenCanvasGeometry=cached;else normalCanvasGeometry=cached;
            }
        }
        cached.dockInset=reservesDockCanvas(cached)?dp(cached.dockInsetDp()):0;
        return cached;
    }
    private boolean reservesDockCanvas(StageLayout targetLayout){
        if(oneStepMode()||targetLayout.enlarged)return false;
        if(draft==null)return targetLayout.reservesDockCanvas(true,false);
        WorkspaceOptions options=draft.snapshot().options;
        return targetLayout.reservesDockCanvas(options.dockVisible,options.dockAutoHide);
    }
    private float railLeft(){return layout().railLeft();}
    private float railRight(){return layout().railRight();}
    private float railTop(){return layout().railTop();}
    private int sceneGap(){return layout().gap();}
    private float railBottom(){return layout().railBottom();}
    private float railWidth(){return layout().railWidth();}
    private int railEntries(){return layout().railEntries();}
    private void clampRail(){railOffset=layout().clampOffset(railOffset);}
    private void scrollRailTo(float offset){
        float next=layout().clampOffset(offset);
        // A gesture can take over a still-moving card even at the edge.
        if(next==railOffset&&!animating&&lastFrameNanos==0&&!layoutDirty&&!resizing)return;
        railOffset=next;
        arrange(false);
    }
    private StageLayout.Bounds target(int slot){return layout().target(slot,railOffset);}
    private StageLayout.Bounds visualTarget(int slot){return layout().target(slot,railOffset,true);}
    private StageLayout.Bounds cardTarget(AppWindow w){
        WorkspaceCard card=slots.card(w.id);
        return layout().target(slots.slotOf(w.id),railOffset,card!=null&&card.effectiveFreeform());
    }
    private boolean canResizeParallel(){
        return parallelMode()&&scene.getWidth()>0&&!ending&&!paused&&!stopped&&!externalPicker
                &&parallelResizeAxis==null&&!animating&&!trackingRail&&!dockDragging
                &&(activeDialog==null||!activeDialog.isShowing())&&(splitDivider==null||!splitDivider.dragging());
    }
    private boolean beginParallelResize(Axis axis){
        if(!canResizeParallel())return false;
        for(AppWindow w:windows)w.cancelTouch();
        parallelResizePreset=parallelLayout(false).preset();
        if(parallelResizePreset==null)return false;
        parallelResizeAxis=axis;
        parallelResizePending=parallelResizePreview=parallelFraction(parallelResizePreset,axis);
        return true;
    }
    private boolean usesSceneFractions(ParallelLayout.Preset preset){
        return adaptiveScene&&scenes.active!=null&&preset!=null&&preset.tileCount==scenes.active.slots;
    }
    private Axis sceneAxis(Axis axis){
        return StagePresentation.sceneAxis(axis,scene.getHeight()>scene.getWidth(),scenes.active.slots);
    }
    private float parallelFraction(ParallelLayout.Preset preset,Axis axis){
        return usesSceneFractions(preset)?presentation.sceneFraction(sceneAxis(axis)):presentation.parallelFraction(preset,axis);
    }
    private float[] displayedFractions(ParallelLayout.Preset preset,boolean preview){
        for(Axis axis:PARALLEL_AXES){
            parallelFractionScratch[axis.ordinal()]=preview&&parallelResizePreset==preset&&parallelResizeAxis==axis
                    ?parallelResizePreview:parallelFraction(preset,axis);
        }
        return parallelFractionScratch;
    }
    private ParallelLayout parallelLayout(boolean preview){
        return parallelLayout(preview,parallelInsertPreviewSlot);
    }
    private ParallelLayout parallelLayout(boolean preview,int insertion){
        int count=Math.min(ParallelSession.MAX_VISIBLE,parallelTiles.size()+(insertion>=0?1:0));
        boolean portrait=scene.getHeight()>scene.getWidth();
        int availableHeight=Math.max(1,scene.getHeight()-persistentDockInsetPx());
        boolean adaptive=adaptiveScene&&scenes.active!=null&&count==scenes.active.slots;
        boolean grid=presentation.useDefaultGrid(count,portrait,
                parallelTiles.enlarged(),adaptive);
        if(grid)return new ParallelLayout(scene.getWidth(),availableHeight,stageDensity(),ParallelSession.MAX_VISIBLE,
                displayedFractions(ParallelLayout.Preset.FOUR_GRID,preview),ParallelLayout.PAIR_AUTO,ParallelLayout.Preset.FOUR_GRID)
                .withGridSlots(insertion<0?parallelTiles.occupiedSlots():(1<<count)-1);
        int pairAxis=adaptive?ParallelLayout.PAIR_AUTO:presentation.parallelPairAxis();
        ParallelLayout.Preset preset=ParallelLayout.resolvePreset(count,portrait,
                pairAxis,adaptive?null:presentation.parallelPreset(count));
        return new ParallelLayout(scene.getWidth(),availableHeight,stageDensity(),count,
                displayedFractions(preset,preview),pairAxis,preset);
    }
    private void previewParallelResize(Axis axis,float coordinate){
        ParallelLayout committed=parallelLayout(false);
        float next=committed.constrainedFraction(axis,committed.fractionFor(axis,coordinate));
        if(next==parallelResizePending)return;
        parallelResizePending=next;
        if(parallelResizeFramePending)return;
        parallelResizeFramePending=true;
        Choreographer.getInstance().postFrameCallback(parallelResizeFrame);
    }
    private void applyParallelResizePreview(){
        ParallelLayout geometry=parallelLayout(true);
        for(AppWindow w:windows){
            if(w==parallelDragWindow||parallelTile(w)<0)continue;
            StageLayout.Bounds pane=windowTarget(w,geometry);
            if(w.x.value==pane.left&&w.y.value==pane.top&&w.width.value==pane.width()
                    &&w.height.value==pane.height())continue;
            w.x.snap(pane.left);w.y.snap(pane.top);w.width.snap(pane.width());w.height.snap(pane.height());
            applyParallelWindowPose(w);
        }
        if(parallelMode())parallelEmptySlots.update(scene,geometry);
        updateParallelDividers(geometry);
        syncResizeVeil();
    }
    private void stopParallelResizeFrame(){
        if(!parallelResizeFramePending)return;
        Choreographer.getInstance().removeFrameCallback(parallelResizeFrame);
        parallelResizeFramePending=false;
    }
    private void finishParallelResize(boolean commit){
        stopParallelResizeFrame();
        Axis axis=parallelResizeAxis;
        if(axis==null)return;
        ParallelLayout.Preset preset=parallelResizePreset;
        float saved=parallelFraction(preset,axis);
        if(commit){
            parallelResizeAxis=null;parallelResizePreset=null;
            if(!applyParallelFraction(preset,axis,parallelResizePending,false)&&parallelResizePreview!=saved)
                applyParallelResizePreview();
        }else if(parallelResizePreview==saved){
            parallelResizeAxis=null;parallelResizePreset=null;
        }else{
            parallelResizeReturn=ValueAnimator.ofFloat(parallelResizePreview,saved);
            parallelResizeReturn.setDuration(160);
            parallelResizeReturn.setInterpolator(new android.view.animation.DecelerateInterpolator());
            parallelResizeReturn.addUpdateListener(animation->{
                parallelResizePreview=(float)animation.getAnimatedValue();
                applyParallelResizePreview();
            });
            parallelResizeReturn.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator animation){
                    parallelResizeReturn=null;parallelResizeAxis=null;parallelResizePreset=null;
                }
            });
            parallelResizeReturn.start();
        }
    }
    private void cancelParallelResize(){
        parallelDividers.cancel();
        if(parallelResizeReturn==null)return;
        parallelResizeReturn.cancel();
        applyParallelResizePreview();
    }
    private boolean applyParallelFraction(ParallelLayout.Preset preset,Axis axis,float fraction,boolean animate){
        if(usesSceneFractions(preset)){
            if(!presentation.setSceneFraction(sceneAxis(axis),fraction))return false;
        }else{
            if(!presentation.setParallelFraction(preset,axis,fraction))return false;
            saveParallelLayouts();
        }
        liveReflow=true;
        layoutDirty=true;
        relayout(animate);
        return true;
    }
    private void arrange(boolean animate){
        if(scene==null||scene.getWidth()==0)return;
        boolean parallel=parallelMode();
        boolean hyper=hyperMode();
        boolean openCanvasActive=openCanvasMode();
        if(desktopMode()){
            desktopController.syncWindows();
            animate=false;
        }else if(spatialMode()){
            syncSpatialWindows();
            animate=false;
        }
        if(parallel){
            syncParallelTiles();
            if(parallelResizeAxis!=null)animate=false;
        }else if(hyper){
            if(hyperLift.active()){
                hyperLift.clear();
                cancelHyperHandles();
            }
            syncHyperSession();
            validateScrollPair();
            if(ribbon.dragging())animate=false;
        }else if(openCanvasActive){
            syncOpenCanvas();
        }
        clampRail();if(!animate)stopAnimation();
        ParallelLayout tiles=parallel?parallelLayout(true):null;
        parallelEmptySlots.update(scene,tiles);
        OpenCanvasLayout ocLayout=openCanvasActive?canvasController.layout():null;
        boolean moving=false;
        for(AppWindow w:windows){
            StageLayout.Bounds to=hyper?hyperDrop.presentation(w.windowId):null;
            if(to==null)to=windowTarget(w,tiles,ocLayout);
            WorkspaceCard card=slots.card(w.id);
            if(w.width.value==0){w.x.snap(to.left);w.y.snap(to.top+dp(12));w.width.snap(to.width()*.96f);w.height.snap(to.height()*.96f);}
            boolean flatGroup=card.effectiveFreeform();
            float tilt=floatingControlsMode()||oneStepMode()||slots.primaryCard(w.id)||flatGroup?0:sideTilt();
            boolean hiddenFree=(parallel||openCanvasActive)&&w.parallelHidden;
            if(animate&&!hiddenFree){w.x.target(to.left);w.y.target(to.top);w.width.target(to.width());w.height.target(to.height());w.tilt.target(tilt);}
            else{w.x.snap(to.left);w.y.snap(to.top);w.width.snap(to.width());w.height.snap(to.height());w.tilt.snap(tilt);}
            if(animate)moving|=w.x.moving()||w.y.moving()||w.width.moving()||w.height.moving()
                    ||w.tilt.moving()||w.sweep.moving()||w.sweepY.moving();
            if(!hyper)w.setTranslationZ(slots.primaryCard(w.id)?dp(12):dp(4));
            w.badge.setTranslationZ(dp(20));
            if(!floatingControlsMode())w.badge.describe(cardName(w),card.apps.size());
        }
        if(openCanvasActive&&ocLayout!=null){
            int ocCount=Math.min(OpenCanvasSession.MAX_VISIBLE,ocLayout.slotCount());
            for(int i=0;i<OpenCanvasSession.MAX_VISIBLE;i++){
                if(i<ocCount&&openCanvas.isSlotEmpty(i)){
                    StageLayout.Bounds to=ocLayout.screenBounds(i);
                    if(!animate||openCanvasEmptyW[i].value<=0){
                        openCanvasEmptyX[i].snap(to.left);openCanvasEmptyY[i].snap(to.top);
                        openCanvasEmptyW[i].snap(to.width());openCanvasEmptyH[i].snap(to.height());
                    }else{
                        openCanvasEmptyX[i].target(to.left);openCanvasEmptyY[i].target(to.top);
                        openCanvasEmptyW[i].target(to.width());openCanvasEmptyH[i].target(to.height());
                        moving|=openCanvasEmptyX[i].moving()||openCanvasEmptyY[i].moving()
                                ||openCanvasEmptyW[i].moving()||openCanvasEmptyH[i].moving();
                    }
                }else{
                    openCanvasEmptyW[i].snap(0);
                    openCanvasEmptyH[i].snap(0);
                }
            }
        }
        updateTitle();
        syncAppRequestedOrientation();
        syncSystemGestureExclusion();
        if(!animate||(!moving&&!animating&&!fullscreenMotion.active())){
            if(!resizing&&!canvasSettling()){liveReflow=false;styleResizeFillPending=false;}
            for(AppWindow w:windows){
                if(!railDragArmed)w.railDragging=false;
                w.directRotation.clearSpring();
            }
            finishFullscreenContent();
            applyFrame();adaptFullscreenPrimary();return;
        }
        startAnimation();
    }
    private void startAnimation(){
        if(animating||ending)return;
        // Subsequent frames have already checked the mirrors in applyFrame().
        if(lastFrameNanos==0)retainStationaryPrimaryMirrors();
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        if(lastFrameNanos==0)animationFrames=0;
        animating=true;
        if(lastFrameNanos==0||appliedRefreshRate!=refreshRatePolicy.maxRefreshRate())syncHostRefreshRate(false);
        Choreographer.getInstance().postFrameCallback(animation);
    }
    private void animateFrame(long time){
        if(!animating||ending)return;animating=false;
        // A commit that stalls the first frame must not advance the spring by the whole stall:
        // the first frame after startAnimation only presents the current pose.
        double dt=lastFrameNanos==0?0:(time-lastFrameNanos)/1e9;lastFrameNanos=time;boolean moving=false;animationFrames++;
        motionFrame.prepare(dt);
        List<AppWindow> finished=null;
        for(AppWindow w:windows){
            boolean windowMoving=w.x.step(motionFrame);windowMoving|=w.y.step(motionFrame);boolean resizingBounds=w.width.step(motionFrame);resizingBounds|=w.height.step(motionFrame);windowMoving|=resizingBounds;windowMoving|=w.tilt.step(motionFrame);
            w.directRotation.updateSpring(resizingBounds);
            boolean swiping=w.sweep.step(motionFrame)|w.sweepY.step(motionFrame);windowMoving|=swiping;moving|=windowMoving;
            if(w.railDragging&&!windowMoving&&!railDragArmed)w.railDragging=false;
            if(w.closing&&(!swiping||closingCardExited(w))){if(finished==null)finished=new ArrayList<>();finished.add(w);}
        }
        if(openCanvasMode()){
            int ocCount=Math.min(OpenCanvasSession.MAX_VISIBLE,openCanvas.displaySlotCount());
            for(int i=0;i<ocCount;i++){
                if(openCanvas.isSlotEmpty(i)&&openCanvasEmptyW[i].value>0){
                    moving|=openCanvasEmptyX[i].step(motionFrame)|openCanvasEmptyY[i].step(motionFrame)
                            |openCanvasEmptyW[i].step(motionFrame)|openCanvasEmptyH[i].step(motionFrame);
                }
            }
        }
        moving|=stepFullscreenChrome(dt);
        if(!moving)finishFullscreenContent();
        frameMoving=moving;
        try{applyFrame();}finally{frameMoving=false;}
        if(finished!=null)for(AppWindow w:finished)remove(w);
        if(moving)startAnimation();
        else if(!animating){
            lastFrameNanos=0;
            if(!resizing&&!canvasSettling()){liveReflow=false;styleResizeFillPending=false;}
            adaptFullscreenPrimary();
            if(parallelMode())applyParallelFrame();
            else if(hyperMode())applyHyperFrame();
            else if(openCanvasMode())applyOpenCanvasFrame();
            else updateSplitDivider();
            // Neighbours can finish making room before the pointer is released.
            // This pose is not the session order or a stable diagnostic scene.
            if(!hyperLift.active()&&!hyperDrop.previewing())saveState();
            syncRailActivity();discardPreparedFrame();
            syncHostRefreshRate(false);updateSecureWindowBanner();syncDisplayMirrors();
        }
    }
    private void stopAnimation(){
        discardPreparedFrame();
        for(AppWindow w:windows)w.directRotation.clearSpring();
        animating=false;lastFrameNanos=0;finishFullscreenChrome();Choreographer.getInstance().removeFrameCallback(animation);syncHostRefreshRate(false);syncDisplayMirrors();
        // A cancelled spring has no final animateFrame() to request the settled snapshot.
        if(sceneDiagnostics!=null)sceneDiagnostics.scheduleIfIdle();
    }
    private void applyFrame(){
        backdropHost.scene.invalidateFolderBackdrop();
        if(splitPreview!=null||trackingRail||movingWindow!=null||floatingControlsMode())portraitHint.hide();
        if(splitPreview!=null||trackingRail||movingWindow!=null){secureWindowBanner.hide();imeCompatBanner.hide();}
        if(cornerGrips!=null&&floatingControlsMode())cornerGrips.hide();
        if(spatialMode()||desktopMode()){applyOverlappingFrame();return;}
        if(parallelMode()){if(openCanvasOverlay!=null)openCanvasOverlay.hide();if(hyperDividers!=null)hyperDividers.update(null);applyParallelFrame();return;}
        if(hyperMode()){if(openCanvasOverlay!=null)openCanvasOverlay.hide();applyHyperFrame();return;}
        if(openCanvasMode()){if(hyperDividers!=null)hyperDividers.update(null);applyOpenCanvasFrame();return;}
        if(hyperDividers!=null)hyperDividers.update(null);
        if(openCanvasOverlay!=null)openCanvasOverlay.hide();
        boolean oneStep=oneStepMode()&&oneStepController!=null;
        boolean railHiddenMode=railHidden();
        int oneStepMaxSide=oneStep?oneStepController.sideSlotCount():0;
        int videoSlot=oneStepVideo.active()?slots.slotOf(oneStepVideo.window()):-1;
        float oneStepProgress=oneStep?oneStepController.openProgress():1f;
        if(oneStep)oneStepController.sideBadgesView().beginFrame();
        StageLayout frameLayout=layout();
        boolean horizontalRailMode=!oneStep&&frameLayout.horizontalRail();
        // The toolbar reserve, clipping edges and perspective plane are identical for
        // every member during this frame. Resolve them again on the next animation tick.
        float frameTop=fullscreenMotion.railTop(frameLayout.railTop());
        float frameBottom=fullscreenMotion.railBottom(frameLayout.railBottom());
        float frameHorizon=(frameTop+frameBottom)*.5f;
        float frameLeft=horizontalRailMode?frameLayout.railLeft():0;
        float frameRight=horizontalRailMode?frameLayout.railRight():0;
        boolean iconRailMode=!oneStep&&iconRail();
        boolean hidePreviewBadges=!oneStep&&windowPreferences.enabled(Option.HIDE_RAIL_BADGES);
        float dismissDirection=(horizontalRailMode?frameLayout.bottomRail():style.railRight)?1f:-1f;
        boolean railOverMirror=false;
        WorkspaceCard measuredCard=null;
        StageLayout.Bounds measuredBounds=null;
        WorkspaceCard touchedCard=trackingRail&&touchedSide!=null?slots.card(touchedSide.id):null;
        for(AppWindow w:windows){
            w.parallelHidden=false;
            if(w.hyperDots!=null)w.hyperDots.setVisibility(View.GONE);
            WorkspaceCard card=slots.card(w.id);
            int windowSlot=slots.slotOf(w.id);
            boolean side=windowSlot!=0&&!oneStepVideo.owns(w.id),iconCard=side&&iconRailMode;
            int slotIndex=OneStepVideo.visibleSlot(windowSlot,videoSlot);
            boolean oneStepHiddenSide=oneStep&&side&&!ScreenOnPolicy.isOneStepSideVisible(slotIndex,oneStepMaxSide,oneStepProgress);
            boolean railHiddenSide=side&&(railHiddenMode||oneStepHiddenSide);
            boolean sharedSplit=side&&!railHiddenMode&&!oneStep&&card.apps.size()>1&&!card.effectiveFreeform()&&!iconCard;
            if(side&&!railHiddenMode&&!oneStep&&!iconCard&&card.apps.size()>1&&measuredCard!=card){
                measuredBounds=currentCardBounds(card);
                measuredCard=card;
            }
            StageLayout.Bounds groupBounds=measuredCard==card?measuredBounds:null;
            boolean visible=!railHiddenSide;
            // Icon-only and hidden rail cards still need frame callbacks for loading and wake.
            boolean radialHighlighted=side&&railRadialMenu!=null&&railRadialMenu.isHighlighting(card.id);
            float baseZ=!side?dp(12)+dp(24)*card.placements.get(w.windowId).order/Math.max(1,card.apps.size()):dp(4);
            if(slots.primary()==w.id)baseZ=dp(40);
            if(oneStepVideo.owns(w.id))baseZ=dp(45);
            if(radialHighlighted)baseZ=dp(RailRadialMenu.FOCUSED_CARD_Z_DP);
            else if(w.railDragging)baseZ=dp(44);
            else if(side&&(w.closing||(touchedCard==card&&(Math.abs(w.sweep.value)>.5||Math.abs(w.sweepY.value)>.5))))baseZ=dp(22);
            if(w.getTranslationZ()!=baseZ)w.setTranslationZ(baseZ);
            float badgeZ=radialHighlighted?dp(RailRadialMenu.FOCUSED_BADGE_Z_DP):dp(20);
            if(w.badge.getTranslationZ()!=badgeZ)w.badge.setTranslationZ(badgeZ);
            boolean chromeVisible=!side&&card.effectiveFreeform();
            w.chrome.setVisibility(chromeVisible?View.VISIBLE:View.GONE);
            if(chromeVisible)w.chrome.position((float)(w.x.value+w.sweep.value),(float)(w.y.value+w.sweepY.value),(float)w.width.value,(float)w.height.value,baseZ+dp(1));
            boolean identityCard=side&&!oneStep&&!iconCard&&(hidePreviewBadges
                    ||w.railPreview!=null&&!w.railPreview.hasImage()&&card.apps.size()==1);
            w.setImportantForAccessibility(!railHiddenSide&&!iconCard&&(!(side&&w.activityPaused)||identityCard)
                    ?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            float width=(float)w.width.value,height=(float)w.height.value;
            if(width<=0||height<=0)continue;
            float x=(float)(w.x.value+w.sweep.value),y=(float)(w.y.value+w.sweepY.value);
            CanvasUpdate held=w.fullscreenPreviewUpdate;
            if(held==null)held=w.inputResize;
            boolean holdingStageFrame=held!=null&&held.stageFrame!=null&&!side&&!previewing(w);
            if(holdingStageFrame){
                // Keep the old visible rectangle until the same draw that uncovers the new
                // buffer. In particular, never paint its lower-edge pixel over the new area.
                StageLayout.Bounds content=held.stageFrame;
                x=content.left;y=content.top;width=content.width();height=content.height();
            }else if((card.id.equals(fullscreenContentCard)
                    ||held!=null&&held.stageSplit&&held.splitExit&&!side
                    &&w.fullscreenPreview==null&&w.railPreview==null)&&!previewing(w)){
                // The pane follows the layout spring. Its live image still has the aspect ratio
                // of the last committed buffer until the new one is presented.
                float fit=StageLayout.fitScale(width,height,w.canvasWidth,w.canvasHeight);
                float fittedWidth=w.canvasWidth*fit,fittedHeight=w.canvasHeight*fit;
                x+=(width-fittedWidth)*.5f;y+=(height-fittedHeight)*.5f;
                width=fittedWidth;height=fittedHeight;
            }
            if(w.fullscreenPreview!=null&&w.fullscreenPreview.getDrawable() instanceof OpenCanvasResizePreview preview)
                preview.setPaneSize(width,height);
            if(w.railPreview!=null)w.railPreview.setPaneSize(width,height);
            if(previewing(w))w.pose.applyBounds(w,x,y,width,height,w.canvasWidth,w.canvasHeight);
            else if(horizontalRailMode){
                if(sharedSplit)w.pose.applyHorizontalWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,frameLayout.perspectiveCenterX(),groupBounds.height(),frameLayout.bottomRail()?groupBounds.bottom:groupBounds.top);
                else w.pose.applyHorizontalWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,frameLayout.perspectiveCenterX());
            }else if(sharedSplit)w.pose.applyWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,frameHorizon,groupBounds.width(),style.railRight?groupBounds.right:groupBounds.left);
            else w.pose.applyWindow(w,x,y,width,height,w.canvasWidth,w.canvasHeight,(float)w.tilt.value,frameHorizon);
            boolean coverCropEligible=!w.portraitCanvas&&!card.effectiveFreeform();
            boolean stageFullCoverSide=side&&WindowCanvasPolicy.useStageFullCoverSide(
                    workspaceMode(),w.portraitCanvas,card.effectiveFreeform(),card.apps.size());
            boolean fitRailFrame=side&&oneStep&&!horizontalRailMode&&!stageFullCoverSide;
            boolean holdingSplitPreview=w.fullscreenPreviewUpdate!=null&&w.fullscreenPreviewUpdate.stageSplit
                    ||w.railPreview!=null&&w.railPreview.hasCanvasPreview();
            boolean liveSplitCover=!side&&!holdingSplitPreview&&coverCropEligible
                    &&w.inputResize!=null&&w.inputResize.stageSplit&&w.inputResize.splitCover;
            // The overlay owns the old aspect. Cropping the new static buffer
            // to that rectangle can leave it zoomed after the overlay clears.
            boolean allowPrimaryCover=!side&&WindowCanvasPolicy.allowPrimaryCoverCrop(
                    coverCropEligible,
                    WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component),
                    card.id.equals(fullscreenContentCard),
                    presentation.workspaceFullscreen(),
                    oneStep&&oneStepProgress<1f,
                    w.canvasStale,
                    card.apps.size()==1||w.cropApplied,
                    w.directRotation.springing()&&(animating||frameMoving),
                    isAwaitingRotationFrame(w));
            boolean allowCoverCrop=!holdingStageFrame&&!holdingSplitPreview&&!previewing(w)&&!iconCard&&!railHiddenSide
                    &&((side&&(fitRailFrame||stageFullCoverSide||horizontalRailMode)&&(w.canvasStale||coverCropEligible))
                       ||liveSplitCover
                       ||allowPrimaryCover);
            if(w.railPreview!=null)w.railPreview.fillOneStepPane(oneStep&&!side&&oneStepVideo.active()
                    &&!oneStepVideo.owns(w.id));
            boolean cropOnView=fitRailFrame||stageFullCoverSide;
            w.syncContentCrop(allowCoverCrop,width,height,fitRailFrame,stageFullCoverSide,cropOnView);
            w.syncOutline();
            boolean settledSide=side&&!railHiddenMode&&!oneStep&&!w.railDragging&&!radialHighlighted&&Math.abs(w.width.value-windowTarget(w).width())<1;
            if(settledSide){
                if(horizontalRailMode){
                    float scaleX=width/w.canvasWidth;
                    int clipLeft=Math.max(0,Math.min(w.canvasWidth,(int)Math.ceil((frameLeft-x)/scaleX)));
                    int clipRight=Math.max(clipLeft,Math.min(w.canvasWidth,(int)Math.floor((frameRight-x)/scaleX)));
                    w.syncClipBounds(true,clipLeft,0,clipRight,w.canvasHeight);
                }else{
                    float scaleY=height/w.canvasHeight;
                    int top=Math.max(0,Math.min(w.canvasHeight,(int)Math.ceil((frameTop-y)/scaleY)));
                    int bottom=Math.max(top,Math.min(w.canvasHeight,(int)Math.floor((frameBottom-y)/scaleY)));
                    w.syncClipBounds(true,0,top,w.canvasWidth,bottom);
                }
            }
            else w.syncClipBounds(false,0,0,0,0);
            w.refreshSample.setVisibility(!side,side&&!railHiddenSide&&!iconCard
                    &&(!w.clipApplied||!w.cachedClip.isEmpty()));
            float outward=dismissDirection*(float)(horizontalRailMode?w.sweepY.value:w.sweep.value);
            // The card may still be lifted while an async resume is pending, or move inward
            // after an outward swipe locked the gesture. Follow the rendered pose until rest.
            if(w.railDragging||(side&&outward<0f))railOverMirror=true;
            float dismissOffset=horizontalRailMode?Math.max(0f,outward):Math.abs(outward);
            float dismissExtent=horizontalRailMode?Math.max(dp(40),(float)w.height.value*.85f+dp(12)):Math.max(dp(40),(float)w.width.value*.85f+dp(12));
            float alpha=(w.railDragging||radialHighlighted?1:1-Math.min(.96f,dismissOffset/dismissExtent))*(oneStep&&side?oneStepProgress:1f);
            // Share the cue with the badge and keep it through fly-out, including split cards.
            if(w.closing||(railDismissReady&&touchedCard==card))alpha*=.64f;
            w.setAlpha(StagePresentation.previewAlpha(alpha,visible,iconCard,side&&w.activityPaused));
            boolean describePause=StagePresentation.describesRailPause(visible,side,iconCard,w.activityPaused);
            w.badge.setPausedDescription(describePause);
            w.badge.setDeferredDescription(RailLazyLoadPolicy.describesDeferred(
                    visible,side,w.ready||w.requested||w.display>=0||w.load!=null||w.failed,w.available));
            w.badge.setPinnedActive(visible&&side&&railActivity.hasCardPinnedActive(card.id));
            if(identityCard||w.describingPausedIdentity)w.describePausedIdentity(identityCard&&describePause);
            boolean representative=slots.representative(w.id)==w.id;
            if(oneStep){
                if(w.badge.getVisibility()!=View.INVISIBLE)w.badge.setVisibility(View.INVISIBLE);
                if(representative&&side&&!railHiddenSide&&slotIndex>=1&&slotIndex<=oneStepMaxSide){
                    boolean deferred=!(w.ready||w.requested||w.display>=0||w.load!=null||w.failed);
                    boolean live=!deferred&&!w.activityPaused&&w.ready&&w.display>0;
                    float bx=x,by=y,bw=width,bh=height;
                    if(card.apps.size()>1&&fillCardBounds(card,oneStepCardBounds)){
                        bx=oneStepCardBounds[0];by=oneStepCardBounds[1];
                        bw=oneStepCardBounds[2]-bx;bh=oneStepCardBounds[3]-by;
                    }
                    oneStepController.sideBadgesView().place(
                            slotIndex-1,bx,by,bw,bh,alpha,
                            w.badge.icon.getDrawable(),cardName(w),card.apps.size(),
                            live,deferred,oneStepMaxSide>=5);
                }
                continue;
            }
            if(!representative||!side||railHiddenMode||identityCard){
                if(w.badge.getVisibility()!=View.INVISIBLE)w.badge.setVisibility(View.INVISIBLE);
                continue;
            }
            float maxTilt=horizontalRailMode?StageLayout.HORIZONTAL_PITCH:StageLayout.SIDE_YAW;
            w.badge.setAlpha(iconCard||style.flatRail||card.effectiveFreeform()?alpha:alpha*Math.min(1,Math.abs((float)w.tilt.value)/maxTilt));
            boolean split=card.apps.size()>1;
            int badgeSize=iconCard?Math.round(frameLayout.railBadgeSize())
                    :StageLayout.railPreviewBadgeSize(frameLayout.railBadgeSize(),stageDensity(),horizontalRailMode);
            FrameLayout.LayoutParams badgeLayout=(FrameLayout.LayoutParams)w.badge.getLayoutParams();
            if(badgeLayout.width!=badgeSize||badgeLayout.height!=badgeSize){badgeLayout.width=badgeSize;badgeLayout.height=badgeSize;w.badge.setLayoutParams(badgeLayout);}
            float badgeX,badgeY;
            if(iconCard&&split){
                StageLayout.Bounds badgeBounds=frameLayout.target(windowSlot,railOffset);
                badgeX=badgeBounds.left+(badgeBounds.width()-badgeSize)/2;
                badgeY=badgeBounds.top+(badgeBounds.height()-badgeSize)/2;
            }
            else if(horizontalRailMode&&!iconCard){
                if(Math.abs((float)w.tilt.value)<.01f){
                    float cardLeft=split?groupBounds.left:x;
                    float cardTop=split?groupBounds.top:y;
                    badgeX=cardLeft+dp(4);
                    badgeY=cardTop+dp(4);
                }else{
                    if(split){
                        float scale=width/w.canvasWidth,scaleY=height/w.canvasHeight;
                        w.badgeAnchor[0]=(groupBounds.left-x)/scale;
                        w.badgeAnchor[1]=(groupBounds.top-y)/scaleY;
                        w.badge.setAlpha(alpha);
                    }else{
                        w.badgeAnchor[0]=0;
                        w.badgeAnchor[1]=0;
                    }
                    w.getMatrix().mapPoints(w.badgeAnchor);
                    badgeX=w.getLeft()+w.badgeAnchor[0]+dp(4);
                    badgeY=w.getTop()+w.badgeAnchor[1]+dp(4);
                }
            }
            else{
                if(split){
                    float scale=width/w.canvasWidth,scaleY=height/w.canvasHeight;
                    w.badgeAnchor[0]=(groupBounds.left-x)/scale;w.badgeAnchor[1]=(groupBounds.bottom-y)/scaleY;w.badge.setAlpha(alpha);
                }else{
                    w.badgeAnchor[0]=iconCard?w.canvasWidth/2f:0;w.badgeAnchor[1]=iconCard?w.canvasHeight/2f:w.canvasHeight;
                }
                w.getMatrix().mapPoints(w.badgeAnchor);badgeX=w.getLeft()+w.badgeAnchor[0]+dp(2);badgeY=w.getTop()+w.badgeAnchor[1]-badgeSize;
                if(iconCard){badgeX=w.getLeft()+w.badgeAnchor[0]-badgeSize/2f;badgeY=w.getTop()+w.badgeAnchor[1]-badgeSize/2f;}
            }
            boolean badgeInBounds=horizontalRailMode
                    ?badgeX>=frameLeft-1&&badgeX+badgeSize<=frameRight+1
                    :badgeY>=frameTop&&badgeY+badgeSize<=frameBottom;
            w.badge.setVisibility(badgeInBounds?View.VISIBLE:View.INVISIBLE);
            w.badge.setTranslationX(badgeX);w.badge.setTranslationY(badgeY);
        }
        if(oneStep)oneStepController.sideBadgesView().endFrame();
        if(!stageChromeReady()){
            if(addCard.getVisibility()!=View.INVISIBLE)addCard.setVisibility(View.INVISIBLE);
        }else if(railHiddenMode||oneStep||!frameLayout.showsRailAdd()){
            if(addCard.getVisibility()!=View.GONE)addCard.setVisibility(View.GONE);
        }else{
            StageLayout.Bounds card=frameLayout.target(Math.max(1,slots.size()),railOffset);
            FrameLayout.LayoutParams layout=(FrameLayout.LayoutParams)addCard.getLayoutParams();int width=Math.max(1,Math.round(card.width())),height=Math.max(1,Math.round(card.height()));
            if(layout.width!=width||layout.height!=height){
                layout.width=width;layout.height=height;addCard.setLayoutParams(layout);
                syncAddCardChrome(width,height);
            }
            if(horizontalRailMode){
                addCardPose.applyHorizontal(addCard,card.left,card.top,1,height,sideTilt(),frameLayout.perspectiveCenterX());
            }else{
                addCardPose.apply(addCard,card.left,card.top,1,width,sideTilt(),frameHorizon);
            }
            if(horizontalRailMode){
                int clipLeft=Math.max(0,Math.min(width,(int)Math.ceil(frameLeft-card.left))),clipRight=Math.max(clipLeft,Math.min(width,(int)Math.floor(frameRight-card.left)));
                if(!addCardClipApplied||addCardClip.left!=clipLeft||addCardClip.top!=0||addCardClip.right!=clipRight||addCardClip.bottom!=height){
                    addCardClip.set(clipLeft,0,clipRight,height);
                    addCardClipApplied=true;
                    addCard.setClipBounds(addCardClip);
                }
                addCard.setVisibility(clipRight>clipLeft?View.VISIBLE:View.INVISIBLE);
            }else{
                int top=Math.max(0,Math.min(height,(int)Math.ceil(frameTop-card.top))),bottom=Math.max(top,Math.min(height,(int)Math.floor(frameBottom-card.top)));
                if(!addCardClipApplied||addCardClip.left!=0||addCardClip.top!=top||addCardClip.right!=width||addCardClip.bottom!=bottom){
                    addCardClip.set(0,top,width,bottom);
                    addCardClipApplied=true;
                    addCard.setClipBounds(addCardClip);
                }
                addCard.setVisibility(bottom>top?View.VISIBLE:View.INVISIBLE);
            }
        }
        parallelDividers.showDropTarget(null,null);
        parallelDividers.showAddTarget(null);
        parallelDividers.update(null,.5f,.5f,.5f);
        parallelWindowControls.update(null,java.util.Collections.emptyList(),java.util.Collections.emptyList(),StagePresentation.WindowMenus.HIDDEN,-1);
        syncResizeVeil();
        updateSplitDivider();
        syncDisplayMirrors();
        backdropHost.scene.setRailOverMirror(railOverMirror&&anyDisplayMirrorActive);
    }
    private void syncAddCardChrome(int width,int height){
        float uiDensity=stageDensity();
        if(addCardBackground!=null){
            addCardBackground.setCornerRadius(StageLayout.addCardCornerRadiusPx(width,height,uiDensity));
        }
        int badgeSize=StageLayout.addCardBadgeSizePx(width,height,uiDensity);
        if(addBadge!=null){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)addBadge.getLayoutParams();
            if(lp.width!=badgeSize||lp.height!=badgeSize){lp.width=badgeSize;lp.height=badgeSize;addBadge.setLayoutParams(lp);}
        }
        if(addBadgeBackground!=null)addBadgeBackground.setCornerRadius(badgeSize*.5f);
        if(addBadgeIcon!=null){
            int iconSize=Math.max(1,Math.round(badgeSize*(20f/38f)));
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)addBadgeIcon.getLayoutParams();
            if(lp.width!=iconSize||lp.height!=iconSize){lp.width=iconSize;lp.height=iconSize;addBadgeIcon.setLayoutParams(lp);}
        }
    }
    private void applyParallelFrame(){
        backdropHost.scene.setRailOverMirror(false);
        for(AppWindow w:windows){
            w.syncContentCrop(false,0f,0f);
            w.badge.setVisibility(View.INVISIBLE);
            w.chrome.setVisibility(View.GONE);
            if(w.hyperDots!=null)w.hyperDots.setVisibility(View.GONE);
            w.parallelHidden=parallelTile(w)<0;
            w.refreshSample.setVisibility(!w.parallelHidden,false);
            w.setImportantForAccessibility(w.parallelHidden?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            if(w==parallelDragWindow){
                applyParallelWindowPose(w);
                continue;
            }
            boolean hoverDim=dockDragging&&parallelDropTarget!=null
                    &&!ParallelSession.isInsertionTarget(parallelDropTarget)
                    &&!ParallelSession.ADD_NEW.equals(parallelDropTarget)
                    &&slots.card(w.id)!=null&&parallelDropTarget.equals(slots.card(w.id).id);
            w.setAlpha(w.parallelHidden?0:hoverDim?.82f:1f);
            if(w.parallelHidden){
                // TextureView keeps its attached buffer while another card occupies the tile.
                w.setTranslationX(-scene.getWidth()-w.canvasWidth);
                continue;
            }
            w.setTranslationZ(dp(4));
            w.syncClipBounds(false,0,0,0,0);
            applyParallelWindowPose(w);
        }
        addCard.setVisibility(View.INVISIBLE);
        if(hyperDividers!=null)hyperDividers.update(null);
        updateParallelDividers(lastFrameNanos==0?parallelLayout(true):null);
        syncResizeVeil();
        updateSplitDivider();
        syncDisplayMirrors();
    }
    private void applyOpenCanvasFrame(){
        backdropHost.scene.setRailOverMirror(false);
        OpenCanvasLayout ocLayout=canvasController.layout();
        int count=Math.min(OpenCanvasSession.MAX_VISIBLE,ocLayout.slotCount());
        syncCardNames();
        for(int i=0;i<OpenCanvasSession.MAX_VISIBLE;i++){
            openCanvasLefts[i]=Float.POSITIVE_INFINITY;
            openCanvasTops[i]=Float.POSITIVE_INFINITY;
            openCanvasRights[i]=Float.NEGATIVE_INFINITY;
            openCanvasBottoms[i]=Float.NEGATIVE_INFINITY;
            if(i<count){
                openCanvasPeeks[i]=ocLayout.peekEdge(i);
                String cid=openCanvas.cardAtSlot(i);
                openCanvasSlotIds[i]=cid;
                openCanvasSlotNames[i]=cid==null?null:cardNames.getOrDefault(cid,cid);
            }else{
                openCanvasPeeks[i]=OpenCanvasLayout.PeekEdge.NONE;
                openCanvasSlotIds[i]=null;
                openCanvasSlotNames[i]=null;
            }
        }
        int focusedSlot=openCanvas.focusedSlot();
        boolean pairMode=openCanvas.isPairMode();
        boolean phoneGrid=ocLayout.isCompactPhone()&&count==OpenCanvasSession.MAX_VISIBLE&&!ocLayout.isTrioPanoramic();
        boolean previewDrag=(pairMode||phoneGrid)&&openCanvasOverlay.isDividerDragging();
        for(AppWindow w:windows){
            w.syncContentCrop(false,0f,0f);
            w.badge.setVisibility(View.INVISIBLE);
            w.chrome.setVisibility(View.GONE);
            int slot=openCanvasSlot(w);
            w.parallelHidden=slot<0;
            w.refreshSample.setVisibility(!w.parallelHidden,false);
            w.syncPairPreview(slot>=0&&(pairMode||phoneGrid)&&(previewDrag||w.requestedCanvas!=null||w.pairPreview&&frameMoving));
            w.setImportantForAccessibility(w.parallelHidden?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            if(w.parallelHidden){
                w.setAlpha(0f);
                w.setTranslationX(-scene.getWidth()-w.canvasWidth);
                continue;
            }
            w.setAlpha(1f);
            w.setTranslationZ(slot==openCanvasGrabberSlot?dp(18):slot==focusedSlot?dp(8):dp(4));
            w.syncClipBounds(false,0,0,0,0);
            applyParallelWindowPose(w);
            if(w.fullscreenPreview!=null&&w.fullscreenPreview.getDrawable() instanceof OpenCanvasResizePreview preview)
                preview.setPaneSize((float)w.width.value,(float)w.height.value);
            if(w.railPreview!=null)w.railPreview.setPaneSize((float)w.width.value,(float)w.height.value);
            if(slot<count){
                float l=(float)w.x.value,t=(float)w.y.value;
                float r=l+(float)w.width.value,b=t+(float)w.height.value;
                if(l<openCanvasLefts[slot])openCanvasLefts[slot]=l;
                if(t<openCanvasTops[slot])openCanvasTops[slot]=t;
                if(r>openCanvasRights[slot])openCanvasRights[slot]=r;
                if(b>openCanvasBottoms[slot])openCanvasBottoms[slot]=b;
            }
        }
        for(int i=0;i<count;i++){
            if(openCanvasSlotIds[i]==null&&openCanvasEmptyW[i].value>0&&openCanvasEmptyH[i].value>0){
                float l=(float)openCanvasEmptyX[i].value,t=(float)openCanvasEmptyY[i].value;
                openCanvasLefts[i]=l;openCanvasTops[i]=t;
                openCanvasRights[i]=l+(float)openCanvasEmptyW[i].value;
                openCanvasBottoms[i]=t+(float)openCanvasEmptyH[i].value;
            }else if(!Float.isFinite(openCanvasLefts[i])){
                StageLayout.Bounds fallback=ocLayout.screenBounds(i);
                openCanvasLefts[i]=fallback.left;openCanvasTops[i]=fallback.top;
                openCanvasRights[i]=fallback.right;openCanvasBottoms[i]=fallback.bottom;
            }
        }
        addCard.setVisibility(View.INVISIBLE);
        parallelDividers.showDropTarget(null,null);
        parallelDividers.showAddTarget(null);
        parallelDividers.update(null,.5f,.5f,.5f);
        parallelWindowControls.update(null,java.util.Collections.emptyList(),java.util.Collections.emptyList(),StagePresentation.WindowMenus.HIDDEN,-1);
        if(openCanvasOverlay!=null){
            openCanvasOverlay.render(ocLayout,count,openCanvasLefts,openCanvasTops,openCanvasRights,openCanvasBottoms,
                    openCanvasPeeks,openCanvasSlotIds,openCanvasSlotNames,
                    focusedSlot,openCanvas.isOverview(),openCanvas.layoutSummary(),
                    lastFrameNanos==0&&!canvasController.peekDragging()&&!openCanvasOverlay.isDividerDragging()&&!openCanvasOverlay.isGrabberDragging());
        }
        updateSplitDivider();
        presentedOpenCanvas=ocLayout;
        syncDisplayMirrors();
    }
    private void applyParallelWindowPose(AppWindow w){
        if(w.width.value>0&&w.height.value>0)w.pose.applyBounds(w,(float)w.x.value,(float)w.y.value,
                (float)w.width.value,(float)w.height.value,w.canvasWidth,w.canvasHeight);
        w.syncOutline();
    }
    private void updateParallelDividers(ParallelLayout geometry){
        updateParallelDropHighlight(geometry);
        parallelDividers.update(geometry,displayedFractions(geometry==null?null:geometry.preset(),true));
    }
    private void updateParallelDropHighlight(ParallelLayout geometry){
        int insertion=ParallelSession.insertionSlot(parallelDropTarget);
        int drop=parallelDropIndex(geometry,parallelDropTarget,insertion);
        StageLayout.Bounds dropBounds=ParallelSession.ADD_NEW.equals(parallelDropTarget)?parallelDropAddBounds()
                :(geometry==null||drop<0?null:geometry.tile(drop));
        StageLayout.Bounds addBounds=parallelDropSourceId==null||insertion>=0?null:parallelDropAddBounds();
        if(dockDragOverlay!=null&&dockDragOverlay.isActive()){
            parallelDividers.showDropTarget(null,null);
            parallelDividers.showAddTarget(null);
            dockDragOverlay.setDropTarget(dropBounds,parallelDropLabel);
            dockDragOverlay.setAddTarget(ParallelSession.ADD_NEW.equals(parallelDropTarget)?null:addBounds);
        }else{
            parallelDividers.showDropTarget(geometry==null||drop<0?null:geometry.tile(drop),parallelDropLabel);
            parallelDividers.showAddTarget(addBounds);
        }
        List<String> ids=parallelTiles.visibleCardIds();
        boolean showParallelHandles=parallelMode()&&!dockDragging&&!parallelDividers.dragging()
                &&lastFrameNanos==0&&insertion<0;
        parallelWindowControls.update(insertion>=0?null:geometry,ids,visibleCardNames(ids),
                showParallelHandles?StagePresentation.WindowMenus.PINNED:StagePresentation.WindowMenus.HIDDEN,
                focusedParallelTile());
    }
    private final class CornerHost implements StageCornerGrips.Host {
        private float initialRailOffset;
        private String cardId;
        private int windowId;
        private boolean single;

        @Override public StageCornerGesture begin(boolean right,float width,float height){
            AppWindow w=primary();
            if(!cornerInteractive(w)||stylePreviewing)return null;
            WorkspaceCard card=slots.card(w.id);
            cardId=card.id;
            windowId=w.id;
            single=card.apps.size()==1;
            StageLayout l=layout();
            boolean rail=right==(!l.horizontalRail()&&style.railRight);
            float density=stageDensity();
            boolean canPull=single&&StageCornerGesture.enoughTravel(l.viewportHeight(),
                    (primaryGripBounds[1]+primaryGripBounds[3])*.5f,height*density,style.primaryScale,density);
            initialRailOffset=railOffset;
            return new StageCornerGesture(style,rail,canPull,width,height,l,density);
        }

        @Override public boolean valid(){
            AppWindow w=primary();
            return cornerInteractive(w)&&cardId.equals(slots.card(w.id).id)&&(!single||w.id==windowId);
        }

        @Override public void preview(WorkspaceStyle value){
            // Clamp against the starting position, even after a narrower preview fit all cards.
            railOffset=initialRailOffset;
            previewStyle(value);
        }
        @Override public void finish(WorkspaceStyle result,boolean toScreen){
            railOffset=initialRailOffset;
            if(result!=null)commitStylePreview(result);
            else cancelStylePreview();
            if(toScreen&&valid()&&single&&slots.card(primary().id).apps.size()==1)openOnPhysicalDisplay(primary());
        }
        @Override public void holdDock(){updateDockHold();}
        @Override public void exclusionsChanged(){syncSystemGestureExclusion();}
    }

    private boolean cornerInteractive(AppWindow w){
        return w!=null&&w.ready&&!w.removed&&!w.closing&&!stageSurfaceBlocksInput(w)&&!physicalHandoffPending
                &&!ending&&!paused&&!stopped&&!switchingDefinition&&!externalPicker&&!externalStageActive()
                &&workspaceMode()==WorkspaceMode.STAGE&&!presentation.workspaceFullscreen()&&!presentation.stageEnlarged()
                &&!railHidden()&&!slots.card(w.id).effectiveFreeform()&&!resizing&&!animating&&!trackingRail
                &&!dockDragging&&!hubTouchSequence&&activeDialog==null&&!dockPopover.isShowing()
                &&!splitDivider.dragging()&&!fullscreenMotion.active()&&!w.portraitImeVisible;
    }

    private void cancelCornerDrag(){if(cornerGrips!=null)cornerGrips.cancel();}

    private void refreshPrimaryGrips(AppWindow w){
        if(workspaceMode()==WorkspaceMode.STAGE&&w==primary())updateCornerGrips(w,slots.card(w.id));
    }

    private void updateCornerGrips(AppWindow w,WorkspaceCard card){
        if(cornerGrips==null)return;
        if(workspaceMode()!=WorkspaceMode.STAGE||card==null||card.effectiveFreeform()||w.closing||w.removed
                ||presentation.workspaceFullscreen()||presentation.stageEnlarged()||railHidden()||externalStageActive()
                ||w.portraitImeVisible||lastFrameNanos!=0||resizing||fullscreenMotion.active()
                ||!w.ready||!fillCardBounds(card,primaryGripBounds)){
            cornerGrips.hide();
            return;
        }
        cornerGrips.place(primaryGripBounds,layout(),stageDensity(),dock);
    }

    private void updateSplitDivider(){
        if(splitDivider==null)return;AppWindow w=primary();WorkspaceCard card=w==null?null:presentedSplit(slots.card(w.id));
        updateCornerGrips(w,card);
        boolean splitCard=card!=null&&card.apps.size()>1&&!card.effectiveFreeform();
        if(topRailHandle!=null)positionTopRailHandle();
        boolean visible=!floatingControlsMode()&&splitCard&&!resizing&&!canvasSettling()&&lastFrameNanos==0;
        if(!visible){splitDivider.setVisibility(View.GONE);splitDivider.cancel();return;}
        if(oneStepMode()&&oneStepController!=null){
            StageLayout.Bounds area=oneStepController.presentedPrimaryBounds();
            splitDivider.configure(card,area,PaneLayout.horizontal(area,card.axis),oneStepPaneGap(),workspaceMode());
            splitDivider.setVisibility(View.VISIBLE);
            return;
        }
        StageLayout.SplitArea split=primarySplitArea(card);
        splitDivider.configure(card,split.bounds(),split.horizontal(),split.gap(),workspaceMode());
        if(workspaceMode()==WorkspaceMode.STAGE){
            int target=slots.directedTarget(w.id);
            AppWindow directed=target<0?null:byId(target);
            splitDivider.showPaneMenus(split,directed==null?null:directed.windowId,
                    presentation.immersive()?menuCutoutTop:0,topRailHandle);
        }
        splitDivider.setVisibility(View.VISIBLE);
    }
    private StageLayout.SplitArea primarySplitArea(WorkspaceCard card){
        return canvasLayout(presentation.workspaceFullscreen(),presentation.stageEnlarged()).splitArea(target(0),card.axis);
    }
    private SplitDrop planSplitDrop(WorkspaceCard railSource){
        if(workspaceMode()!=WorkspaceMode.STAGE)return null;
        WorkspaceCard card=slots.card(slots.primary());
        // A single member can still carry a saved freeform layout for its next merge.
        if(card==null||card.freeform)return null;
        return new SplitDrop(card,presentedSplit(card).weights,railSource,primarySplitArea(card));
    }
    private RailSplitPreview railSplitPreview;
    private void clearRailSplitPreview(){
        railSplitDrop=null;
        if(railSplitPreview!=null){
            railSplitPreview.clear();
            scene.removeView(railSplitPreview);
            railSplitPreview=null;
        }
    }
    private boolean insideRailDrop(StageLayout geometry,float x,float y){
        if(geometry==null)return false;
        return geometry.horizontalRail()?geometry.insideMainFromRail(y)
                :style.railRight?x<geometry.railLeft():x>geometry.railRight();
    }
    private void beginRailDrag(boolean direct){
        beginRailDrag(direct,true);
    }
    private void beginRailDrag(boolean direct,boolean longPressHaptic){
        if(!trackingRail||touchedSide==null||railDragArmed)return;
        clearRailSplitPreview();
        railDragArmed=true;railDragDirect=direct;main.removeCallbacks(armRailDrag);
        railReorderSlot=!direct&&railReorderEnabled()?slots.slotOf(touchedSide.id):-1;
        WorkspaceCard source=slots.card(touchedSide.id);
        railSplitDrop=source==null?null:planSplitDrop(source);
        if(railSplitDrop!=null){
            int cornerDp=StagePresentation.cardCornerRadiusDp(workspaceMode(),presentation.workspaceFullscreen(),true,false,presentation.stageEnlarged());
            railSplitPreview=new RailSplitPreview(this,railSplitDrop,splitDivider,stageDensity(),cornerDp);
            // Above the main card (40 dp), below the moving rail card (44 dp).
            railSplitPreview.setTranslationZ(dp(42));
            scene.addView(railSplitPreview,new FrameLayout.LayoutParams(-1,-1));
            scene.getLocationOnScreen(railOrigin);
        }
        for(AppWindow member:cardMembers(touchedSide))member.railDragging=true;
        touchedSide.performHapticFeedback(longPressHaptic
                ?android.view.HapticFeedbackConstants.LONG_PRESS
                :android.view.HapticFeedbackConstants.CLOCK_TICK);
    }
    private void openRailRadialMenuFromHold(){
        if(!trackingRail||touchedSide==null||railDragArmed)return;
        AppWindow target=touchedSide;
        if(!showRailRadialMenu(target)){
            beginRailDrag(false);
            notice(railReorderEnabled()
                    ?(horizontalRail()?"左右拖动调整顺序 · 纵向拖入主区域合并":"上下拖动调整顺序 · 横向拖入主区域合并")
                    :"拖到主区域加入当前组");
            return;
        }
        railMenuHolding=true;
        railMenuHoldX=railGesture.dx+railMenuDownX;
        railMenuHoldY=railGesture.dy+railMenuDownY;
        target.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
    }
    private float railMenuDownX,railMenuDownY;
    private AppWindow physicalTargetForCard(AppWindow w){
        if(w==null)return null;
        if(w.display>0&&w.ready&&!w.removed&&!w.closing)return w;
        for(AppWindow member:cardMembers(w)){
            if(member.display>0&&member.ready&&!member.removed&&!member.closing)return member;
        }
        return null;
    }
    private StageLayout.Bounds cardBoundsForRadialMenu(AppWindow w,WorkspaceCard card){
        if(iconRail()&&w.badge.getVisibility()==View.VISIBLE&&w.badge.getWidth()>0&&w.badge.getHeight()>0){
            float l=w.badge.getTranslationX(),t=w.badge.getTranslationY();
            return new StageLayout.Bounds(l,t,l+w.badge.getWidth(),t+w.badge.getHeight());
        }
        StageLayout.Bounds b=card.apps.size()>1
                ?currentCardBounds(card)
                :new StageLayout.Bounds(
                        (float)(w.x.value+w.sweep.value),
                        (float)(w.y.value+w.sweepY.value),
                        (float)(w.x.value+w.sweep.value+w.width.value),
                        (float)(w.y.value+w.sweepY.value+w.height.value));
        if(horizontalRail()){
            float l=Math.max(railLeft(),b.left),r=Math.min(railRight(),b.right);
            if(r>l)return new StageLayout.Bounds(l,b.top,r,b.bottom);
        }else{
            float t=Math.max(presentedRailTop(),b.top),bt=Math.min(presentedRailBottom(),b.bottom);
            if(bt>t)return new StageLayout.Bounds(b.left,t,b.right,bt);
        }
        return b;
    }
    private boolean showRailRadialMenu(AppWindow w){
        if(ending||paused||floatingControlsMode()||oneStepMode()||railHidden()||railRadialMenu==null||w==null||w.removed||w.closing)return false;
        if(activeDialog!=null&&activeDialog.isShowing())return false;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        if(card==null||slots.primaryCard(w.id))return false;
        AppWindow rep=byId(slots.representative(w.id));
        if(rep==null||rep.removed||rep.closing)rep=w;
        AppWindow target=rep;
        String cardId=card.id;
        String title=cardName(target);
        List<RailRadialMenu.Action> actions=new ArrayList<>();
        if(PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT)){
            boolean active=railActivity.isCardKeptActive(cardId);
            boolean globalKeep=railActivity.keepActive();
            WorkbenchIcon.Kind icon=WorkbenchIcon.Kind.LIVE;
            String desc=active
                    ?(globalKeep?"点击单独暂停 "+title:"已保持 "+title+" 活跃，点击恢复自动暂停")
                    :(globalKeep?"已单独暂停 "+title+"，点击恢复活跃":"保持 "+title+" 在侧栏活跃");
            actions.add(new RailRadialMenu.Action(icon,desc,active,false,()->toggleWindowKeepActive(target)));
        }
        AppWindow physicalTarget=PlatformCapabilities.supportsWindowTransactions(android.os.Build.VERSION.SDK_INT)
                ?physicalTargetForCard(target):null;
        if(physicalTarget!=null){
            actions.add(new RailRadialMenu.Action(
                    WorkbenchIcon.Kind.PHYSICAL_SCREEN,
                    "在系统原屏幕打开 "+physicalTarget.name,
                    false,false,
                    ()->openOnPhysicalDisplay(physicalTarget)));
        }
        actions.add(new RailRadialMenu.Action(
                WorkbenchIcon.Kind.CLOSE,
                "关闭 "+title,
                false,true,
                ()->closeRailCard(target)));
        if(actions.isEmpty())return false;
        if(dockPopover!=null)dockPopover.dismiss();
        portraitHint.hide();
        secureWindowBanner.hide();
        keyboard.release(service,session);
        StageLayout.Bounds bounds=cardBoundsForRadialMenu(target,card);
        float safeBottom=scene.getHeight();
        if(dock!=null&&dock.getVisibility()==View.VISIBLE&&dockShown&&presentation.showsDock()&&dock.getTop()>0){
            safeBottom=Math.min(safeBottom,dock.getTop());
        }
        RailRadialMenuLayout.Placement placement=horizontalRail()
                ?(bottomRail()?RailRadialMenuLayout.Placement.BOTTOM_RAIL:RailRadialMenuLayout.Placement.TOP_RAIL)
                :(style.railRight?RailRadialMenuLayout.Placement.RIGHT_RAIL:RailRadialMenuLayout.Placement.LEFT_RAIL);
        railRadialMenu.show(cardId,bounds.left,bounds.top,bounds.right,bounds.bottom,
                0f,0f,scene.getWidth(),safeBottom,placement,actions);
        return railRadialMenu.isShowing();
    }
    private boolean toggleWindowKeepActive(AppWindow w){
        if(ending||w==null||w.removed||w.closing||byWindowId(w.windowId)!=w)return false;
        if(!PlatformCapabilities.supportsRailPause(Build.VERSION.SDK_INT))return true;
        String key=railActivityKey(w);
        if(key==null)return false;
        boolean active=railActivity.toggleCardActive(key);
        railActivityFailed=false;
        if(active){
            if(individualActivityMode())ensureWindowLoading(w,false);
            else ensureCardLoading(w,false);
        }
        applyFrame();
        refreshDock();
        syncRailActivity();
        return active;
    }
    private void closeRailCard(AppWindow w){
        if(ending||w==null||w.removed)return;
        List<AppWindow> members=new ArrayList<>(cardMembers(w));
        for(AppWindow member:members){
            if(!member.removed)remove(member);
        }
    }
    private AppWindow sideWindowAt(float localX,float localY){
        if(slots==null||windows.isEmpty())return null;
        boolean horizontalRailMode=horizontalRail();
        float pad=Math.min(dp(4),layout().railGap()*.35f);
        if(horizontalRailMode){
            if(localY<railTop()-pad||localY>railBottom()+dp(8))return null;
        }else{
            if(style.railRight?localX<scene.getWidth()-railWidth()-dp(8):localX>railWidth()+dp(8))return null;
        }
        for(AppWindow w:windows){
            if(w.removed||w.closing||slots.primaryCard(w.id)||slots.representative(w.id)!=w.id)continue;
            StageLayout.Bounds b=visualTarget(slots.slotOf(w.id));
            if(horizontalRailMode){
                if(localX>=b.left-pad&&localX<=b.right+pad)return w;
            }else{
                if(localY>=b.top-pad&&localY<=b.bottom+pad)return w;
            }
        }
        return null;
    }
    private boolean closingCardExited(AppWindow w){
        WorkspaceCard card=slots.card(w.id);
        for(AppWindow other:windows){
            if(other.removed||!other.closing)continue;
            if(card!=null?slots.card(other.id)!=card:other!=w)continue;
            if(!closingWindowExited(other))return false;
        }
        return true;
    }
    private boolean closingWindowExited(AppWindow w){
        if(!w.sweep.moving()&&!w.sweepY.moving())return true;
        if(horizontalRail())return bottomRail()?w.y.value+w.sweepY.value>=scene.getHeight()+dp(4)
                :w.y.value+w.sweepY.value+w.height.value<=-dp(4);
        if(w.sweep.target<0)return w.x.value+w.sweep.value+w.width.value<=-dp(4);
        if(w.sweep.target>0&&scene!=null)return w.x.value+w.sweep.value>=scene.getWidth()+dp(4);
        return false;
    }
    private void launchRailDismiss(List<AppWindow> members,boolean horizontalRailMode,boolean clearDrag,boolean alreadyConfirmed){
        if(!alreadyConfirmed)confirmRailDismiss(members.get(0));
        boolean dismissRight=oneStepMode()?!oneStepSideLeft:style.railRight;
        float exitDir=horizontalRailMode?(bottomRail()?1f:-1f):(railGesture.dx!=0f?Math.signum(railGesture.dx):(dismissRight?1f:-1f));
        double rawVel=horizontalRailMode?railGesture.velocityY():railGesture.velocityX();
        double speed=rawVel*exitDir>0?Math.max(dp(900),Math.min(dp(3200),Math.abs(rawVel))):dp(900);
        double exitVel=exitDir*speed;
        for(AppWindow member:members){
            if(clearDrag)member.railDragging=false;
            if(transferController!=null)transferController.onWindowRemoved(member.id,member.windowId);
            member.closing=true;
            if(horizontalRailMode){
                member.sweep.target(0);
                member.sweepY.velocity=exitVel;
                member.sweepY.target(exitDir*(gestureHeight+dp(48)+(bottomRail()?layout().dockInset:0)));
            }else{
                member.sweep.velocity=exitVel;
                member.sweep.target(exitDir*(gestureWidth+dp(48)));
                member.sweepY.target(0);
            }
        }
        startAnimation();
    }
    private static void confirmRailDismiss(View card){
        card.performHapticFeedback(android.os.Build.VERSION.SDK_INT>=30
                ?android.view.HapticFeedbackConstants.CONFIRM:android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }
    private void updateRailDismissFeedback(boolean horizontalRailMode){
        boolean railRightSide=oneStepMode()?!oneStepSideLeft:style.railRight;
        boolean pastThreshold=horizontalRailMode
                ?railGesture.pastDismissVertical(gestureHeight,dp(32),gestureWindowEdgeY)
                :railGesture.outward(railRightSide)&&railGesture.pastDismiss(gestureWidth,dp(32),gestureWindowLeft,gestureWindowRight);
        if(pastThreshold&&!railDismissReady&&touchedSide!=null){
            railDismissReady=true;
            confirmRailDismiss(touchedSide);
        }else if(!pastThreshold&&railDismissReady){
            railDismissReady=false;
        }
    }
    private static double clampVelocity(float velocity,float limit){
        return Math.max(-limit,Math.min(limit,velocity));
    }
    /** All rail edges in every card style: a long press followed by a drag along the rail reorders the stack. */
    private boolean railReorderEnabled(){
        return !railHidden()&&!floatingControlsMode()&&!oneStepMode()&&slots!=null&&slots.size()>2;
    }
    private void reorderRailCard(AppWindow window,float delta,boolean horizontalRailMode){
        float unit=layout().railItem();
        if(unit<=0f||railReorderSlot<=0){applyFrame();return;}
        clearRailSplitPreview();
        railReordering=true;
        int last=Math.max(1,slots.size()-1);
        int target=Math.max(1,Math.min(last,Math.round(railReorderSlot+delta/unit)));
        int current=slots.slotOf(window.id);
        boolean moved=false;
        while(current>0&&current!=target){
            int next=current+(target>current?1:-1);
            if(!slots.moveToSlot(window.id,next))break;
            current=next;moved=true;
        }
        float follow=delta-(current-railReorderSlot)*unit;
        if(moved){
            railReorderChanged=true;
            window.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            arrange(true);
            for(AppWindow member:cardMembers(window)){
                StageLayout.Bounds to=windowTarget(member);
                member.x.snap(to.left);member.y.snap(to.top);
                member.width.snap(to.width());member.height.snap(to.height());
                member.sweep.snap(horizontalRailMode?follow:0);
                member.sweepY.snap(horizontalRailMode?0:follow);
            }
            applyFrame();
        }else{
            // Keep the dragged card under the finger while the rest of the stack holds its slots.
            for(AppWindow member:cardMembers(window)){
                member.sweep.snap(horizontalRailMode?follow:0);
                member.sweepY.snap(horizontalRailMode?0:follow);
            }
            applyFrame();
        }
    }
    private int sceneScreenX,sceneScreenY;
    private boolean handleRailTouch(AppWindow window,MotionEvent event){
        return handleRailTouch(window,event,false);
    }
    private boolean handleRailTouch(AppWindow window,MotionEvent event,boolean adding){
        boolean oneStep=oneStepMode()&&oneStepController!=null;
        if(ending||resizing||railHidden()||(oneStep&&(!oneStepController.isOpen()||adding)))return false;
        boolean horizontalRailMode=horizontalRail();
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(window!=null&&(window.closing||slots.primaryCard(window.id)))return false;
            if(oneStep&&window!=null){
                int slot=oneStepSlot(window);
                if(slot<1||slot>oneStepController.sideSlotCount())return false;
            }
            if(!oneStep&&window!=null&&(event.getButtonState()&MotionEvent.BUTTON_SECONDARY)!=0){
                return showRailRadialMenu(window);
            }
            scene.getLocationOnScreen(railOrigin);
            float localX=event.getRawX()-railOrigin[0],localY=event.getRawY()-railOrigin[1];
            if(oneStep){
                sceneScreenX=railOrigin[0];sceneScreenY=railOrigin[1];
                StageLayout.Bounds col=oneStepController.layout().sideColumnBounds();
                if(localX<col.left||localX>col.right||localY<col.top||localY>col.bottom)return false;
            }else{
                if(localY<railTop()||localY>railBottom())return false;
                if(horizontalRailMode&&(localX<railLeft()||localX>railRight()))return false;
            }
            touchedSide=window;touchedAddCard=adding;trackingRail=true;gestureOffset=railOffset;railDismissReady=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;railMenuHolding=false;
            railMenuDownX=event.getRawX();railMenuDownY=event.getRawY();
            StageLayout.Bounds cardBounds=window==null?null
                    :(oneStep?oneStepController.presentedSideBounds(Math.max(0,oneStepSlot(window)-1)):visualTarget(slots.slotOf(window.id)));
            gestureWidth=cardBounds==null?0:cardBounds.width();
            gestureHeight=cardBounds==null?0:cardBounds.height();
            View decor=getWindow().getDecorView();
            decor.getLocationOnScreen(controlLocation);
            gestureWindowLeft=controlLocation[0];
            gestureWindowRight=gestureWindowLeft+decor.getWidth();
            gestureWindowEdgeY=railOrigin[1]+(bottomRail()?decor.getHeight():0);
            railGesture.begin(event.getRawX(),event.getRawY(),event.getEventTime(),bottomRail());
            railDragArmed=false;railDragDirect=false;main.removeCallbacks(armRailDrag);
            if(window!=null&&!oneStep){
                // The trackpad already crossed drag slop. No long press or radial menu is needed.
                if(externalStageActive()&&ExternalPointerTarget.isSyntheticTrackpadRailDrag(
                        externalPresenter.isSyntheticTrackpadDragging(),
                        event.getSource(),event.getButtonState(),event.getDeviceId())){
                    beginRailDrag(false,false);
                }else main.postDelayed(armRailDrag,450);
            }
            return true;
        }
        if(!trackingRail)return true;
        if(action==MotionEvent.ACTION_POINTER_DOWN)action=MotionEvent.ACTION_CANCEL;
        StageLayout railLayout=oneStep?null:layout();
        boolean canScroll=railLayout!=null&&railLayout.railScrollable();
        if(action==MotionEvent.ACTION_MOVE){
            if(railMenuHolding){
                float moved=(float)Math.hypot(event.getRawX()-railMenuHoldX,event.getRawY()-railMenuHoldY);
                float dragThreshold=Math.max(dp(10),android.view.ViewConfiguration.get(this).getScaledTouchSlop());
                if(moved<dragThreshold)return true;
                railMenuHolding=false;
                if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
                railGesture.begin(railMenuHoldX,railMenuHoldY,event.getEventTime(),bottomRail());
                railGesture.move(event.getRawX(),event.getRawY(),event.getEventTime(),canScroll,horizontalRailMode);
                beginRailDrag(false,false);
            }
            int history=event.getHistorySize();
            if(history>0){
                float rawOffsetX=event.getRawX()-event.getX(),rawOffsetY=event.getRawY()-event.getY();
                for(int i=0;i<history;i++){
                    railGesture.sample(event.getHistoricalX(i)+rawOffsetX,event.getHistoricalY(i)+rawOffsetY,event.getHistoricalEventTime(i));
                }
            }
        }
        railGesture.move(event.getRawX(),event.getRawY(),event.getEventTime(),canScroll,horizontalRailMode);
        if(oneStep&&touchedSide!=null&&!oneStepVideo.active()&&railGesture.axis==RailGesture.VERTICAL
                &&slots.card(touchedSide.id)!=null&&slots.card(touchedSide.id).apps.size()==1
                &&(railGesture.dy<0||touchedSide.railDragging)){
            AppWindow dragged=touchedSide;
            float x=event.getRawX()-sceneScreenX,y=event.getRawY()-sceneScreenY;
            boolean overHeader=x>=0&&x<scene.getWidth()&&y>=0&&y<oneStepController.layout().headerBounds().bottom;
            if(action==MotionEvent.ACTION_MOVE){
                dragged.railDragging=true;
                dragged.sweep.snap(railGesture.dx);
                dragged.sweepY.snap(railGesture.dy);
                oneStepController.showVideoDrop(overHeader);
                applyFrame();
            }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                trackingRail=false;touchedSide=null;
                dragged.railDragging=false;
                dragged.sweep.target(0);dragged.sweepY.target(0);
                oneStepController.showVideoDrop(false);
                arrange(true);
                if(action==MotionEvent.ACTION_UP&&overHeader)pinOneStepVideo(dragged);
            }
            return true;
        }
        boolean railRightSide=oneStep?!oneStepSideLeft:style.railRight;
        boolean towardMain=horizontalRailMode?railGesture.towardMainVertical():railGesture.towardMain(railRightSide);
        if(!oneStep&&action==MotionEvent.ACTION_MOVE&&!railDragArmed&&!railMenuHolding&&touchedSide!=null&&towardMain)beginRailDrag(true);
        if(action==MotionEvent.ACTION_MOVE){
            boolean alongRail=horizontalRailMode?railGesture.axis==RailGesture.HORIZONTAL:railGesture.axis==RailGesture.VERTICAL;
            if(railDragArmed&&touchedSide!=null&&railReorderSlot>0&&alongRail){
                clearRailSplitPreview();
                reorderRailCard(touchedSide,horizontalRailMode?railGesture.dx:railGesture.dy,horizontalRailMode);return true;
            }
            if(railDragArmed&&touchedSide!=null){
                float progress=horizontalRailMode?railGesture.mergeProgressVertical(layout().railHeight()):railGesture.mergeProgress(railWidth(),railRightSide);
                for(AppWindow member:cardMembers(touchedSide)){
                    member.sweep.snap(railGesture.dx);member.sweepY.snap(railGesture.dy);
                    WorkspaceCard card=slots.card(member.id);boolean flatGroup=card.effectiveFreeform();
                    float tilt=flatGroup?0:sideTilt();
                    member.tilt.snap(tilt*(1-progress));
                }
                if(railSplitPreview!=null){
                    float x=event.getRawX()-railOrigin[0],y=event.getRawY()-railOrigin[1];
                    railSplitPreview.show(insideRailDrop(railLayout,x,y)?railSplitDrop.railAt(x,y):null);
                }
                updateRailDismissFeedback(horizontalRailMode);
                applyFrame();return true;
            }
            if(!railGesture.tap())main.removeCallbacks(armRailDrag);
            if(horizontalRailMode){
                if(railGesture.axis==RailGesture.HORIZONTAL){scrollRailTo(gestureOffset-railGesture.dragDx());}
                else if(railGesture.axis==RailGesture.VERTICAL&&railGesture.lockedOutwardVertical()&&touchedSide!=null){
                    float drag=railGesture.dragDy();
                    float display=(bottomRail()?drag<0f:drag>0f)?drag*.2f:drag;
                    for(AppWindow member:cardMembers(touchedSide))member.sweepY.snap(display);
                    updateRailDismissFeedback(true);
                    applyFrame();
                }
            }else{
                if(!oneStep&&railGesture.axis==RailGesture.VERTICAL){scrollRailTo(gestureOffset-railGesture.dragDy());}
                else if(railGesture.axis==RailGesture.HORIZONTAL&&touchedSide!=null){
                    float drag=railGesture.dragDx();
                    boolean inward=(railRightSide&&drag<0f)||(!railRightSide&&drag>0f);
                    float display=(oneStep||railGesture.lockedOutward(railRightSide))&&inward?drag*.2f:drag;
                    for(AppWindow member:cardMembers(touchedSide))member.sweep.snap(display);
                    updateRailDismissFeedback(false);
                    applyFrame();
                }
            }
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            main.removeCallbacks(armRailDrag);
            boolean alreadyConfirmed=railDismissReady;
            railDismissReady=false;
            if(railMenuHolding){
                railMenuHolding=false;trackingRail=false;touchedSide=null;touchedAddCard=false;
                if(action==MotionEvent.ACTION_CANCEL&&railRadialMenu!=null)railRadialMenu.dismissImmediate();
                return true;
            }
            float flingVelocity=dp(260);
            if(railDragArmed){
                SplitDrop plan=railSplitDrop;
                clearRailSplitPreview();
                AppWindow dragged=touchedSide;boolean direct=railDragDirect;boolean reordered=railReordering;boolean reorderChanged=railReorderChanged;
                railDragArmed=false;railDragDirect=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;trackingRail=false;touchedSide=null;touchedAddCard=false;
                if(reordered){
                    if(dragged!=null)for(AppWindow member:cardMembers(dragged)){member.sweep.target(0);member.sweepY.target(0);}
                    arrange(true);
                    if(reorderChanged)changed();
                    return true;
                }
                if(dragged!=null){
                    List<AppWindow> members=cardMembers(dragged);scene.getLocationOnScreen(railOrigin);
                    float x=event.getRawX()-railOrigin[0],y=event.getRawY()-railOrigin[1];
                    boolean drop=action==MotionEvent.ACTION_UP&&insideRailDrop(railLayout,x,y);
                    boolean outward=horizontalRailMode?railGesture.outwardVertical():railGesture.outward(railRightSide);
                    boolean dismiss=action==MotionEvent.ACTION_UP&&(direct||outward)&&(horizontalRailMode
                            ?railGesture.dismissVertical(gestureHeight,dp(32),gestureWindowEdgeY,flingVelocity)
                            :direct&&!outward?railGesture.dismissMissedMerge(gestureWidth,dp(44),gestureWindowLeft,gestureWindowRight,flingVelocity)
                            :railGesture.dismiss(gestureWidth,dp(32),gestureWindowLeft,gestureWindowRight,flingVelocity));
                    WorkspaceCard source=drop?slots.card(dragged.id):null;
                    if(drop&&source!=null&&(plan==null||plan.matchesRailCards(source,slots.card(slots.primary())))){
                        SplitDrop.Slot choice=plan==null?null:plan.railAt(x,y);
                        resumeRailCard(dragged,()->{
                            for(AppWindow member:members){member.sweep.target(0);member.sweepY.target(0);}
                            if(ending||paused)return;
                            if(dragged.removed||dragged.closing||slots.card(dragged.id)!=source
                                    ||plan!=null&&slots.card(slots.primary())!=plan.target){arrange(true);return;}
                            liveReflow=true;
                            if(choice==null)slots.mergeIntoPrimary(dragged.id);
                            else if(choice.side()==null)slots.mergeIntoPrimary(dragged.id,choice.index());
                            else slots.mergeIntoPrimary(dragged.id,choice.side());
                            groupChanged();
                        },()->{for(AppWindow member:members){member.sweep.target(0);member.sweepY.target(0);}arrange(true);});
                    }else if(!drop&&dismiss){
                        launchRailDismiss(members,horizontalRailMode,true,alreadyConfirmed);
                    }else{
                        for(AppWindow member:members){member.sweep.target(0);member.sweepY.target(0);}arrange(true);
                    }
                }
                return true;
            }
            AppWindow chosen=touchedSide;boolean addChosen=touchedAddCard;trackingRail=false;touchedSide=null;touchedAddCard=false;
            if(chosen!=null){
                boolean outward=horizontalRailMode?railGesture.outwardVertical():railGesture.outward(railRightSide);
                boolean dismiss=action==MotionEvent.ACTION_UP&&outward&&(horizontalRailMode
                        ?railGesture.dismissVertical(gestureHeight,dp(32),gestureWindowEdgeY,flingVelocity)
                        :railGesture.dismiss(gestureWidth,dp(32),gestureWindowLeft,gestureWindowRight,flingVelocity));
                if(dismiss){
                    launchRailDismiss(cardMembers(chosen),horizontalRailMode,false,alreadyConfirmed);
                }else if(action==MotionEvent.ACTION_UP&&railGesture.tap()){
                    chosen.performClick();
                }else{
                    double vx=clampVelocity(railGesture.velocityX(),dp(1200));
                    double vy=clampVelocity(railGesture.velocityY(),dp(1200));
                    for(AppWindow member:cardMembers(chosen)){
                        if(horizontalRailMode){if(Math.abs(member.sweepY.value)>.5)member.sweepY.velocity=vy;}
                        else{if(Math.abs(member.sweep.value)>.5)member.sweep.velocity=vx;}
                        member.sweep.target(0);member.sweepY.target(0);
                    }
                    startAnimation();
                }
            }
            else if(addChosen&&action==MotionEvent.ACTION_UP&&railGesture.tap())addCard.performClick();
            if(railGesture.axis==(horizontalRailMode?RailGesture.HORIZONTAL:RailGesture.VERTICAL))saveState();
            adaptFullscreenPrimary();
        }
        return true;
    }
    private AppWindow primary(){for(AppWindow w:windows)if(w.id==slots.primary())return w;return null;}
    private AppWindow inputTarget(){
        if(oneStepVideo.focused()){
            AppWindow video=byId(oneStepVideo.window());
            if(video!=null&&video.ready&&!video.removed&&!video.closing&&!railNeedsResume(video))return video;
        }
        AppWindow current=primary();
        if(desktopMode()){
            DesktopSession.Window front=desktop.front();
            AppWindow focus=front==null?null:byWindowId(front.id);
            return focus!=null&&focus.ready&&!focus.closing&&focus.display>0&&!railNeedsResume(focus)?focus:null;
        }
        if(spatialMode()){
            if(spatial.preview()||board.navigating())return null;
            AppWindow focus=byWindowId(spatial.focusedId());
            return focus!=null&&focus.ready&&!focus.closing&&focus.display>0&&spatial.isVisible(focus.windowId)
                    &&!railNeedsResume(focus)?focus:null;
        }
        if(hyperMode()){
            AppWindow focused=byWindowId(hyperSession.focusedWindowId());
            if(hyperInputReady(focused))return focused;
            if(hyperInputReady(current))return current;
            for(AppWindow w:windows)if(hyperInputReady(w))return w;
            return null;
        }
        if(openCanvasMode()){
            AppWindow member=openCanvasFocusedMember();
            return openCanvasInputReady(member)?member:null;
        }
        if(!parallelMode())return current;
        if(parallelFocus!=null&&parallelTile(parallelFocus)>=0)return parallelInputReady(parallelFocus)?parallelFocus:null;
        if(parallelInputReady(current))return current;
        for(AppWindow w:windows)if(parallelInputReady(w))return w;
        return null;
    }
    private boolean hyperInputReady(AppWindow w){
        return w!=null&&!w.removed&&!w.closing&&w.ready&&w.display>0&&isHyperWindowOnScreen(w.windowId)&&!railNeedsResume(w);
    }
    private boolean parallelInputReady(AppWindow w){
        return w!=null&&!w.removed&&!w.closing&&w.ready&&w.display>0&&parallelTile(w)>=0&&!railNeedsResume(w);
    }
    private boolean openCanvasInputReady(AppWindow w){
        return w!=null&&!w.removed&&!w.closing&&w.ready&&w.display>0&&openCanvasSlot(w)>=0&&!railNeedsResume(w);
    }
    private void focusInputTarget(){
        if(externalPresenter!=null&&externalPresenter.reconnecting())return;
        syncPlayerBrightness();
        if(desktopMode()&&desktopController.preservePanelFocus())return;
        // Surface reattachment may request focus before the IME layer has received it.
        if(imeLayer!=null&&imeLayer.rebinding())return;
        AppWindow w=inputTarget();
        try{
            if(w!=null&&w.ready&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)&&service!=null){
                service.focusLiveWindow(w.display,session);
                if(hasWindowFocus())focusGate.requestFromHost(w.display,SystemClock.uptimeMillis());
                else focusGate.recordFocusRequested(w.display);
                if(pendingNotification!=null)resolveFocusedNotification(w);
            }else if(service!=null){
                service.focusLiveWindow(0,session);
                focusGate.recordFocusRequested(0);
            }else focusGate.invalidate();
        }catch(Exception e){focusGate.invalidate();notice("输入连接中断");}
    }
    private void focusPicker(){focusGate.recordFocusRequested(0);try{if(service!=null)service.focusLiveWindow(0,session);}catch(Exception ignored){}}
    private void sendBack(){
        cancelTapRecovery();
        // A restored editor may think the automatically shown phone IME is already hidden.
        if(externalStageActive()&&WindowCompat.isImeVisible(localRoot.getRootWindowInsets(),localRoot)
                &&rebindLiveIme(imeRouteGeneration))return;
        sendBack(inputTarget());
    }
    private void sendBack(AppWindow w){
        if(w==null||w.removed||w.closing||!w.ready||stageSurfaceBlocksInput(w)||railNeedsResume(w)||service==null)return;w.cancelTouch();
        activityProbe.markActive(SystemClock.uptimeMillis());
        if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putInt("back_requests",++backRequests).putInt("back_display",w.display).apply();
        IWorkbenchService remote=service;int display=w.display;
        worker.execute(()->{try{Bundle result=remote.backLiveWindow(display,session);main.post(()->{if(!ending){focusCurrent();scheduleImeProbe(w,160);if(result.getBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED))showSecureInputGuide();else if(!result.getBoolean("success"))Toast.makeText(this,"返回未完成，请重试",Toast.LENGTH_SHORT).show();}});}
            catch(Exception error){main.post(()->{if(!ending)notice("返回连接中断");});}});
    }
    private WorkspaceOptions.DockDisplayMode dockDisplayMode(){
        return draft==null?WorkspaceOptions.DockDisplayMode.ALWAYS:draft.snapshot().options.dockDisplayMode();
    }
    private boolean persistentDockActive(){
        return presentation.persistentDockActive(dockDisplayMode());
    }
    private boolean floatingDockActive(){
        return presentation.usesUnifiedDock()&&!persistentDockActive()&&presentation.floatingControlsVisible();
    }
    private boolean isDockVisibleNow(){
        return persistentDockActive()||floatingDockActive();
    }
    private int persistentDockInsetPx(){
        if(!persistentDockActive()||!floatingControlsMode())return 0;
        return dp(StageLayout.DOCK_INSET_DP)+lastDockSafeBottom;
    }
    private int hyperViewportHeight(){
        return Math.max(1,(scene!=null?scene.getHeight():0)-persistentDockInsetPx());
    }
    private boolean linksCapsuleToFloatingDock(){
        return StageChromePolicy.linksCapsuleToFloatingDock(
                workspaceMode(),globalControl(),floatingHubConfig,dockDisplayMode(),persistentDockActive());
    }
    private void syncPersistentDockInsets(){
        int inset=persistentDockInsetPx();
        if(ribbon!=null)ribbon.setBottomInset(inset);
        if(canvasController!=null)canvasController.setBottomInset(inset);
        if(inset!=appliedFloatingDockInset){
            appliedFloatingDockInset=inset;
            if(floatingControlsMode()&&!desktopMode())layoutDirty=true;
        }
    }
    private boolean currentDockVisible(){
        if(persistentDockActive())return true;
        return presentation.floatingControlsVisible();
    }
    private void toggleDockVisible(){
        if(ending||draft==null||!presentation.usesUnifiedDock())return;
        if(persistentDockActive()){
            updateOptions(draft.snapshot().options.dockDisplayMode(WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE));
        }else{
            setFloatingControlsVisible(!presentation.floatingControlsVisible());
        }
        syncSideSecondaryAction();
    }
    private void toggleRailActivity(){
        if(!PlatformCapabilities.isRailActivityEditable(parallelMode(),Build.VERSION.SDK_INT))return;
        railActivityFailed=false;
        railActivity.setKeepActive(!railActivity.keepActive());
        saveMenuPreferences();
        if(railActivity.keepActive())enqueueDeferredWindows();
        applyFrame();
        refreshDock();
        syncRailActivity();
        syncSideSecondaryAction();
    }
    private void toggleParallelMenusPinned(boolean pinned){
        if(ending||!parallelMode()||pinned==presentation.parallelMenusPinned())return;
        presentation.setParallelMenusPinned(pinned);
        saveMenuPreferences();
        if(!presentation.parallelControlsVisible())updateParallelDropHighlight(lastFrameNanos==0?parallelLayout(true):null);
    }
    private void applyMenuSlots(MenuSlots updated){
        if(ending||updated==null||updated.equals(menuSlots))return;
        boolean nowSideVisible=StageMenuCustomization.isSideSecondaryVisible(updated.phoneSideAction,Build.VERSION.SDK_INT);
        boolean visibilityChanged=nowSideVisible!=sideSecondaryActionVisible;
        menuSlots=updated;
        sideSecondaryActionVisible=nowSideVisible;
        saveMenuPreferences();
        syncSideSecondaryAction();
        if(visibilityChanged){
            geometry=null;normalCanvasGeometry=null;fullscreenCanvasGeometry=null;enlargedCanvasGeometry=null;enlargedFullscreenCanvasGeometry=null;
            updateStageControls();
            if(scene!=null&&scene.getWidth()>0&&scene.getHeight()>0)arrange(false);
        }
    }
    private boolean sideSecondaryShown(){
        return false;
    }
    private void syncSideSecondaryAction(){
    }
    private void openOnPhysicalDisplay(AppWindow w){
        if(ending||physicalHandoffPending||w==null||w.removed||w.closing)return;
        if(service==null){notice("工作台服务未连接");return;}
        if(w.display<=0||!w.ready||stageSurfaceBlocksInput(w)){notice("当前窗口尚未就绪，请稍候重试");return;}
        physicalHandoffPending=true;
        w.cancelTouch();
        w.pendingPhysicalReturn=false;
        if(w.postReclaimPending){w.finishReclaimFrame(false);w.syncTextureOpacity();}
        submitPhysicalHandoff(w);
    }
    private void submitPhysicalHandoff(AppWindow w){
        w.secureWindow.onHandoffTriggered();
        secureWindowBanner.hide();
        keyboard.release(service,session);
        focusGate.invalidate();
        activityProbe.markActive(SystemClock.uptimeMillis());
        IWorkbenchService remote=service;int display=w.display;int generation=stageSurfaceGeneration;
        worker.execute(()->{
            Bundle result;
            try{result=remote.openLiveWindowOnPhysicalDisplay(display,session);}
            catch(Exception|LinkageError error){
                android.util.Log.w("WorkbenchScene","Open on physical display failed display="+display,error);
                result=null;
            }
            Bundle reply=result;
            main.post(()->{
                physicalHandoffPending=false;
                if(ending||service!=remote){w.pendingPhysicalReturn=false;return;}
                boolean success=reply!=null&&reply.getBoolean("success");
                boolean movedToMain=reply!=null&&reply.getBoolean("movedToMain");
                StageReclaimPolicy.PhysicalHandoffAction action=StageReclaimPolicy.afterPhysicalHandoff(
                        success,movedToMain,generation==stageSurfaceGeneration,stageSurfacesParked,
                        hasWindowFocus(),ending,stopped,paused,service!=null,stageReclaimRunning);
                if(!success){
                    if(!movedToMain)w.pendingPhysicalReturn=false;
                    String detail=reply==null?null:reply.getString("detail");
                    notice(detail!=null&&!detail.isEmpty()?detail:"暂时无法在原屏幕打开，请重试");
                }
                if(success&&movedToMain&&!w.removed&&!w.closing){
                    w.pendingPhysicalReturn=true;
                }
                if(action==StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW){
                    reconcileStageTasks(0);
                }else if(action==StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING){
                    stageReclaimPending=true;
                    syncAllTextureOpacity();
                }else if(!success&&!movedToMain&&!stopped&&!paused){
                    focusCurrent();
                }
            });
        });
    }
    private void settlePhysicalReturn(AppWindow w){
        if(w==null||!w.pendingPhysicalReturn)return;
        w.pendingPhysicalReturn=false;
        if(ending||paused||stopped||switchingDefinition||animating||liveReflow||resizing
                ||floatingControlsMode()||w.removed||w.closing||w.touching||w.activityPaused
                ||!w.ready||w.frames<=0||w.requestedCanvas!=null||w.inputResize!=null||w.cropApplied
                ||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        if(card==null||card.apps.size()!=1||!slots.primaryCard(w.id))return;
        double targetX=w.x.target,targetY=w.y.target,targetW=w.width.target,targetH=w.height.target;
        if(targetW<=0||targetH<=0)return;
        double startW=targetW*1.022,startH=targetH*1.022;
        double startX=targetX-(startW-targetW)*0.5;
        double startY=targetY-(startH-targetH)*0.5;
        w.x.snap(startX);w.y.snap(startY);w.width.snap(startW);w.height.snap(startH);
        w.x.target(targetX);w.y.target(targetY);w.width.target(targetW);w.height.target(targetH);
        applyFrame();
        startAnimation();
    }
    private boolean inputGuideShown,inputStatusRunning,inputStatusVerified;
    // Only a successful status reply without the capability identifies a legacy helper.
    private Boolean liveSurfaceRefresh;
    private boolean refreshProbeRunning;
    private void checkInputStatus(){
        IWorkbenchService remote=service;
        if(remote==null||ending||inputGuideShown||inputStatusRunning||inputStatusVerified)return;
        inputStatusRunning=true;
        try{worker.execute(()->{
            try{
                Bundle status=remote.liveInputStatus(session);
                main.post(()->{
                    inputStatusRunning=false;
                    if(ending||service==null||service.asBinder()!=remote.asBinder())return;
                    if(status!=null)liveSurfaceRefresh=status.getBoolean(WorkbenchService.LIVE_SURFACE_REFRESH);
                    if(status!=null)externalPresenter.setServiceCanvasEdge(status.getInt(CanvasSize.SERVICE_MAX_EDGE));
                    if(status!=null&&status.getBoolean(LiveInputCompatibility.SECURE_INPUT_NOT_NEEDED))inputStatusVerified=true;
                    if(status!=null&&status.getBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED))showSecureInputGuide();
                });
            }catch(Exception error){android.util.Log.w("WorkbenchScene","Input status check failed",error);main.post(()->inputStatusRunning=false);}
        });}catch(RuntimeException error){inputStatusRunning=false;android.util.Log.w("WorkbenchScene","Input status scheduling failed",error);}
    }
    private void showSecureInputGuide(){
        if(ending||inputGuideShown)return;
        inputGuideShown=true;
        WorkbenchDialog dialog=new WorkbenchDialog(this,"系统阻止了应用输入","小米需要允许调试安全设置",420);
        TextView detail=WorkbenchUi.text(dialog.getContext(),"应用画面可以正常显示，但系统会拦截点按、滑动和返回。请在开发者选项中开启“USB 调试（安全设置）”（允许通过 USB 调试修改权限或模拟点击），再返回工作台重试。\n\n无线调试、USB 调试和非 Root 的 Shizuku 都需要此开关。这是小米的系统安全要求，应用无法代为开启。",14,WorkbenchUi.INK);
        detail.setPadding(dp(12),0,dp(12),dp(4));dialog.body.addView(detail);
        dialog.action("打开开发者选项",true,()->dialog.runAfterDismiss(this::openDeveloperSettings));
        dialog.action("知道了",false,dialog::dismiss);
        showWorkbenchDialog(dialog);
    }
    private void openDeveloperSettings(){
        externalPicker=true;
        try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));}
        catch(Exception error){externalPicker=false;notice("无法打开开发者选项，请在系统设置中手动进入");}
    }
    private void backFromGesture(){
        if(externalPresenter!=null&&externalPresenter.handleBack())return;
        if(externalAppPicker()!=null){appPanel.onBackPressed();return;}
        if(transferController!=null&&transferController.handleBack())return;
        if(parallelWindowControls!=null&&parallelWindowControls.cancelSlotPick(true))return;
        if(openCanvasOverlay!=null&&openCanvasOverlay.cancelSlotPick(true))return;
        if(openCanvasMode()&&openCanvas.isOverview()){setOpenCanvasOverview(false);return;}
        if(railRadialMenu!=null&&railRadialMenu.dismiss())return;
        if(dockPopover!=null&&dockPopover.dismiss())return;
        if(activeDialog!=null&&activeDialog.isShowing()){
            if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("last_back_event","DIALOG_BACK").apply();
            activeDialog.onBackPressed();
        }else{setFloatingControlsVisible(false);sendBack();}
    }
    @Override public void onBackPressed(){
        if(reconnectingStage){reconnectingStage=false;finish();return;}
        if(ending||switchingDefinition)return;
        if(backGesture!=null)backGesture.systemBack();else sendBack();
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);
        focusGate.hostFocusChanged(hasFocus,SystemClock.uptimeMillis());
        if(desktopController!=null)desktopController.onHostFocusChanged(hasFocus);
        if(!hasFocus){cancelCornerDrag();keyboard.discardPending();}
        else if(localBlackoutActive()){syncSystemBars();}
        if(switchingDefinition)return;
        if(StageReclaimPolicy.shouldResumeOnWindowFocus(
                hasFocus,ending,stopped,paused,service!=null,stageSurfacesParked,stageSurfaceResumePending)){
            restoreStageSurfaces(0);
        }else if(StageReclaimPolicy.shouldResumeOnWindowFocus(
                hasFocus,ending,stopped,paused,service!=null,stageReclaimPending,stageReclaimRunning)){
            reconcileStageTasks(0);
        }
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event){
        noteRefreshInput(false);
        if(externalStageActive())return externalPresenter.forwardPhoneMouse(event,true)
                ||super.dispatchGenericMotionEvent(event);
        return dispatchStageGenericMotion(event,false);
    }
    private boolean dispatchStageGenericMotion(MotionEvent event,boolean external){
        if(external)noteRefreshInput(false);
        if(ExternalPointerTarget.isMouse(event)){
            int action=event.getActionMasked();
            if(DesktopMouse.buttonAction(action)&&desktopMouse.button(
                    external?backdropHost:getWindow().getDecorView(),event))return true;
            if(DesktopMouse.hoverAction(action)){
                if(desktopMode())notifyDesktopPointerHover(event,external);
                desktopMouse.beginHover();
                try{return dispatchToStageViews(event,external);}
                finally{desktopMouse.finishHover(event);}
            }
        }
        return dispatchToStageViews(event,external);
    }
    private void notifyDesktopPointerHover(MotionEvent event,boolean external){
        if(desktopController==null||scene==null)return;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_HOVER_EXIT||paused||externalPicker){
            if(action==MotionEvent.ACTION_HOVER_EXIT)desktopController.onPointerHover(0f,0f,false,false,false);
            return;
        }
        float sx,sy;
        if(external){
            sx=event.getX()-scene.getLeft();
            sy=event.getY()-scene.getTop();
        }else{
            scene.getLocationInWindow(desktopHoverLoc);
            sx=event.getX()-desktopHoverLoc[0];
            sy=event.getY()-desktopHoverLoc[1];
        }
        boolean suppressReveal=activeDialog!=null||(dockPopover!=null&&dockPopover.isShowing())
                ||desktopTrayPopup!=null;
        desktopController.onPointerHover(sx,sy,true,false,suppressReveal);
    }
    private boolean dispatchToStageViews(MotionEvent event,boolean external){
        float checkX=external?event.getX():event.getRawX();
        float checkY=external?event.getY():event.getRawY();
        if(!desktopMode()&&!ending&&!switchingDefinition&&!paused&&!externalPicker
                &&activeDialog==null&&(dockPopover==null||!dockPopover.isShowing())
                &&!dockDragging&&(transferController==null||!transferController.isArmedOrActive())
                &&!hitsControl(dock,checkX,checkY)){
            if(spatialMode()&&board!=null&&board.scroll(event,external))return true;
            if(hyperMode()&&ribbon!=null&&ribbon.scrollWheel(event))return true;
            if(openCanvasMode()&&canvasController!=null&&canvasController.scrollWheel(event))return true;
        }
        if(external)return backdropHost!=null&&backdropHost.dispatchGenericMotionEvent(event);
        return super.dispatchGenericMotionEvent(event);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(externalStageActive()){
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN
                    &&cn.paperfly.workbench.external.BlackoutWakeGesture.shouldCancelTapRecoveryOnPhoneDown(
                            localBlackoutActive(),
                            cn.paperfly.workbench.external.ExternalPointerTarget.isMouse(event))){
                cancelTapRecovery();
            }
            // The phone touchpad drives the monitor. Pace its apps like a local touch.
            noteRefreshInput(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL);
            return externalPresenter.forwardPhoneMouse(event,false)||super.dispatchTouchEvent(event);
        }
        return dispatchStageTouchPipeline(event);
    }
    private boolean dispatchStageTouchPipeline(MotionEvent event){
        if(ending||switchingDefinition)return true;
        if(board!=null&&board.tiltEnabled())board.observeTouch(event.getActionMasked());
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){
            cancelTapRecovery();
            // Presentation can take window focus even when only the title bar
            // or desktop was hit and the phone never got a focus callback.
            if(externalStageActive()&&(touchLayer==null||!touchLayer.isDispatching()))focusGate.invalidate();
            desktopMouse.exit();
        }
        if(transferController!=null&&deepPressDragConfig.twoFingerDrag&&!externalStageActive()
                &&transferController.dispatchFingers(event,dispatchAfterTransferFingersRef))return true;
        return dispatchAfterTransferFingers(event);
    }
    private boolean dispatchAfterTransferFingers(MotionEvent event){
        boolean stageLocal=externalStageActive();
        if(transferController!=null&&transferController.isArmedOrActive()){
            float tx,ty;
            if(stageLocal){
                tx=event.getX()-scene.getLeft();
                ty=event.getY()-scene.getTop();
            }else{
                scene.getLocationOnScreen(transferSceneLoc);
                tx=event.getRawX()-transferSceneLoc[0];
                ty=event.getRawY()-transferSceneLoc[1];
            }
            if(transferController.onDispatchTouchEvent(event,tx,ty)){
                return true;
            }
            if(transferController.showsMenu())return dispatchBackTouch(event);
        }
        int action=event.getActionMasked();
        // Never send a competing palm DOWN (or its CANCEL) into the View hierarchy.
        if(stylusGuard.filtering()&&stylusGuard.consume(action,event.getDeviceId(),event.getDownTime(),
                event.getEventTime(),action==MotionEvent.ACTION_DOWN&&hasRemainingStylusPointer(event,action))){
            return true;
        }
        // A second pointer can target another view and bypass the divider's own event stream.
        if(action==MotionEvent.ACTION_POINTER_DOWN){
            if(transferController!=null)transferController.onWindowTouchEnd();
            if(splitDivider!=null&&splitDivider.dragging())splitDivider.cancel();
            if(hyperDividers!=null)hyperDividers.cancel();
            if(floatingHub!=null){floatingHub.collapse();floatingHub.cancelDrag();}
            if(toolbar!=null)toolbar.cancelActiveTouch();
            if(hyperMode()&&dockDragging&&dock!=null)dock.cancelPress();
            if(hyperMode()&&cancelHyperHandles())return true;
        }
        if(action==MotionEvent.ACTION_DOWN){
            if(desktopController!=null)desktopController.releasePanelFocus();
            touchForwardedDown=false;suppressUserLeaveUntilUptimeMs=0L;
        }
        boolean shouldSyncRefreshRate=false;
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            long now=SystemClock.uptimeMillis();
            if(action==MotionEvent.ACTION_DOWN)activityProbe.markActive(now);
            shouldSyncRefreshRate=refreshRatePolicy.onInput(now,action==MotionEvent.ACTION_MOVE);
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
                loads.interaction(now);
            }
        }
        if(action==MotionEvent.ACTION_DOWN){
            // Native monitor presses are already inverse-mapped. Companion presses start in
            // the same stage space, but their raw coordinates do not share a screen origin.
            float x=stageLocal?event.getX():event.getRawX();
            float y=stageLocal?event.getY():event.getRawY();
            hubTouchSequence=hitsControl(floatingHub,x,y);
            dockTouchSequence=false;
            if(activeDialog==null&&(dockPopover==null||!dockPopover.isShowing())){
                boolean hitDock=isDockVisibleNow()&&hitsControl(dock,x,y);
                dockTouchSequence=hitDock;
                if(floatingHub!=null&&floatingHub.isExpanded()&&!hubTouchSequence&&!hitDock){
                    floatingHub.collapse();
                }
                if(presentation.floatingControlsVisible()
                        &&!hitDock&&!hubTouchSequence&&!hitsControl(powerOverlay,x,y)
                        &&!parallelWindowControls.hitsAction(controlHit,x,y)
                        &&(openCanvasOverlay==null||!openCanvasOverlay.hitsAction(controlHit,x,y)))setFloatingControlsVisible(false);
            }
        }
        if(spatialMode()&&board!=null&&board.handlePinch(event,dispatchStageTouchRef,
                !hubTouchSequence&&!stylusGuard.active(event.getEventTime())&&activeDialog==null&&!dockDragging
                &&(dockPopover==null||!dockPopover.isShowing()))){
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)hubTouchSequence=false;
            // A stationary first finger can outlast the boost. Restore it after dispatch.
            // When already boosted the pending relax callback reads the updated interaction time.
            if(shouldSyncRefreshRate&&appliedRefreshRate<=0f&&refreshRatePolicy.maxRefreshRate()>0f)
                syncHostRefreshRate(false);
            return true;
        }
        if(openCanvasMode()&&canvasController!=null&&canvasController.handlePinch(event,
                !hubTouchSequence&&!stylusGuard.active(event.getEventTime())&&activeDialog==null
                &&(dockPopover==null||!dockPopover.isShowing())
                &&(openCanvasOverlay==null||!openCanvasOverlay.isPickingSlot()))){
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)hubTouchSequence=false;
            if(shouldSyncRefreshRate)syncHostRefreshRate(false);
            return true;
        }
        boolean handled=oneStepMode()&&oneStepController!=null
                ?oneStepController.dispatchTouchEvent(event,dispatchStageTouchRef,externalStageActive()?null:backGesture)
                :desktopMode()&&desktopController!=null
                ?desktopController.dispatchEdgeTouch(event,externalStageActive(),
                        !paused&&!externalPicker&&activeDialog==null&&(dockPopover==null||!dockPopover.isShowing())
                                &&!stylusGuard.active(event.getEventTime()),
                        dispatchStageTouchRef)
                :parallelEdgeGesture.dispatch(event,parallelEdgeAvailable()&&!stylusGuard.active(event.getEventTime()),dispatchStageTouchRef);
        if(action==MotionEvent.ACTION_DOWN&&splitDivider!=null)splitDivider.cancelPendingTap();
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            hubTouchSequence=false;
        }
        // Boost host refresh rate after forwarding ACTION_DOWN so synchronous window.setAttributes
        // relayout IPC never sits ahead of the first touch event into the virtual display.
        if(shouldSyncRefreshRate)syncHostRefreshRate(false);
        boolean proxied=touchLayer!=null&&touchLayer.isDispatching();
        if(action==MotionEvent.ACTION_DOWN&&!touchForwardedDown){
            if(!proxied)focusGate.invalidate();
            dismissExternalPhoneIme();
        }
        return handled;
    }
    private boolean dispatchStageTouch(MotionEvent event){
        return touchGestures==null?dispatchBackTouch(event):touchGestures.dispatch(event,dispatchBackTouchRef);
    }
    private boolean hitsControl(View control,float x,float y){
        if(control==null||!control.isShown())return false;
        if(externalStageActive()&&backdropHost!=null){
            float left=0f,top=0f;
            View current=control;
            while(current!=null&&current!=backdropHost){
                left+=current.getLeft()+current.getTranslationX();
                top+=current.getTop()+current.getTranslationY();
                android.view.ViewParent parent=current.getParent();
                current=parent instanceof View?(View)parent:null;
            }
            if(current==backdropHost){
                return x>=left&&x<left+control.getWidth()&&y>=top&&y<top+control.getHeight();
            }
        }
        control.getLocationOnScreen(controlLocation);
        return x>=controlLocation[0]&&x<controlLocation[0]+control.getWidth()
                &&y>=controlLocation[1]&&y<controlLocation[1]+control.getHeight();
    }
    private boolean dispatchBackTouch(MotionEvent event){
        if(externalStageActive())return backdropHost!=null&&backdropHost.dispatchTouchEvent(event);
        if(cornerGrips!=null&&cornerGrips.intercept(event,superDispatchTouchRef))return true;
        boolean handled=backGesture==null?super.dispatchTouchEvent(event):backGesture.dispatch(event,superDispatchTouchRef);
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&cornerGrips!=null&&cornerGrips.tracking()){
            if(backGesture!=null)backGesture.cancel();
            return true;
        }
        return handled;
    }
    private boolean isPhonePortraitNow(){
        int sceneW=scene!=null&&scene.getWidth()>0?scene.getWidth():logicalWidth;
        int sceneH=scene!=null&&scene.getHeight()>0?scene.getHeight():logicalHeight;
        return StageLayout.isPhonePortrait(sceneW,sceneH,stageDensity());
    }
    private void handleFloatingHubAction(FloatingHubConfig.Action action,View anchor){
        if(ending||action==null)return;
        switch(action){
            case DOCK:
                if(!presentation.usesUnifiedDock()||draft==null)break;
                if(persistentDockActive()){
                    if(floatingHub!=null&&floatingHub.isExpanded())floatingHub.collapse();
                    notice("Dock 当前为常驻显示");
                }else{
                    boolean nextVisible=!presentation.floatingControlsVisible();
                    setFloatingControlsVisible(nextVisible);
                    if(nextVisible&&!linksCapsuleToFloatingDock()&&floatingHub!=null&&floatingHub.isExpanded()){
                        floatingHub.collapse();
                    }
                }
                break;
            case SWITCH_MODE:
                if(floatingHubConfig!=null
                        &&floatingHubConfig.switchModeBehavior==FloatingHubConfig.SwitchModeBehavior.PICKER_MENU){
                    showModePicker(anchor);
                }else{
                    quickSwitchWorkspaceMode();
                }
                break;
            case OPEN_ON_PHYSICAL: {
                AppWindow target=inputTarget();
                if(!PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)){
                    notice("当前系统版本不支持回到物理屏");
                }else if(target!=null){
                    openOnPhysicalDisplay(target);
                }else{
                    notice("打开应用后可回到物理屏");
                }
                break;
            }
            case ENLARGE:
                handleQuickEnlarge();
                break;
            case MENU:
                windowMenu(anchor);
                break;
            case ADD_APP:
                pickApp();
                break;
            case FULLSCREEN:
                setFullscreen(!presentation.workspaceFullscreen());
                break;
            case RAIL_ACTIVE: {
                WorkspaceMode mode=workspaceMode();
                if(!StageChromePolicy.isRailActiveActionEditable(mode,Build.VERSION.SDK_INT)){
                    notice(StageChromePolicy.railActiveUnavailableNotice(mode,Build.VERSION.SDK_INT));
                }else{
                    toggleRailActivity();
                    notice(railActivity.keepActive()?"已开启侧栏活跃":"已关闭侧栏活跃");
                }
                break;
            }
            case BACK_APP: {
                AppWindow target=inputTarget();
                if(target!=null)sendBack(target);
                break;
            }
            case TRANSFER_SHELF:
                if(transferController!=null)transferController.showShelf();
                break;
            case HOME:
                returnHome();
                break;
        }
    }
    private void showFloatingHubEditor(View anchor){
        showFloatingHubEditor(anchor,null);
    }
    private void showFloatingHubEditor(View anchor,Runnable onBack){
        if(ending)return;
        showWorkbenchDialog(FloatingHubEditor.create(this,anchor,()->floatingHubConfig,
                this::liveCapsuleLocationLabel,
                this::applyFloatingHubConfig,onBack,
                ()->windowPreferences.enabled(Option.HORIZONTAL_HUB),horizontal->{
                    if(ending)return;
                    updateWindowPreferences(windowPreferences.with(Option.HORIZONTAL_HUB,horizontal));
                    floatingHub.setHorizontal(horizontal);
                    updateStageControls();
                    syncSystemGestureExclusion();
                    positionPowerOverlay();
                }));
    }
    private String liveCapsuleLocationLabel(){
        return StageChromePolicy.livePlacementSummary(workspaceMode(),isHorizontalRailFast(),railHidden(),
                style.railRight,floatingHub!=null?floatingHub.config():floatingHubConfig);
    }
    private void applyFloatingHubConfig(FloatingHubConfig next){
        if(ending||next==null||next.equals(floatingHubConfig))return;
        floatingHubConfig=next;
        if(floatingHub!=null)floatingHub.applyConfig(next);
        saveMenuPreferences();
        syncSystemGestureExclusion();
    }
    private float stageBarX(int barWidth){
        if(isHorizontalRailFast())return 0f;
        return style.railRight?Math.max(0f,scene.getWidth()-barWidth):0f;
    }
    private float stageBarY(int barHeight){
        if(isHorizontalRailFast())return (presentedRailTop()+presentedRailBottom()-barHeight)*.5f;
        return presentation.immersive()?Math.max(dp(4),menuCutoutTop):0f;
    }
    private void windowMenu(){
        windowMenu(null);
    }
    private void windowMenu(View explicitAnchor){
        AppWindow activeTarget=inputTarget();
        final AppWindow w=activeTarget!=null?activeTarget
                :(openCanvasMode()&&openCanvas.focusedCardId()!=null?parallelWindowForCard(openCanvas.focusedCardId()):null);
        boolean multiMember=w!=null&&slots.card(w.id).apps.size()>1;
        WorkspaceMode mode=workspaceMode();
        WorkspaceModeSpec spec=modeSpec();
        boolean showPairAxis=(parallelMode()&&Math.max(parallelTiles.gridCardIds().size(),slots.activeCardIds().size())>=2)||(openCanvasMode()&&openCanvas.canOverview());
        StageChromePolicy.GlobalControl ctrl=globalControl();
        View anchor=externalStageActive()?null
                :explicitAnchor!=null?explicitAnchor
                :desktopMode()&&desktopController.menuAnchor()!=null?desktopController.menuAnchor()
                :floatingControlsMode()&&presentation.floatingControlsVisible()?dock.parallelMenuAnchor()
                :ctrl==StageChromePolicy.GlobalControl.ONE_STEP_HEADER&&activeModeController!=null&&activeModeController.menuAnchor()!=null?activeModeController.menuAnchor()
                :ctrl.hasFloatingHub()&&floatingHub!=null?floatingHub.anchorView()
                :toolbar.menuAnchor();
        long[] systemMemory=systemMemoryKb();
        PowerMonitorPolicy.Snapshot powerSnapshot=powerMonitor.latest();
        int[] menuViewportDp=menuUsableViewportDp();
        WorkbenchDialog dialog=StageMenu.create(this,anchor,w==null?null:w.name,
                StageMenuPresentation.memorySummary(systemMemory[0],systemMemory[1],memoryReport!=null),
                PowerMonitorPolicy.compactSummary(powerSnapshot),PowerOverlayView.textColorFor(powerSnapshot),
                presentation.workspaceFullscreen(),multiMember,
                railActivity.effectiveKeepActive(),spec.supportsCardCommands,mode,showPairAxis,
                screenOnMode,powerOverlayEnabled,style,isPhonePortraitNow(),
                menuViewportDp[0],menuViewportDp[1],new StageMenu.Actions(){
            private final StageMenuNavigator.Parent menuParent=new StageMenuNavigator.Parent("主菜单",()->windowMenu(anchor));
            public boolean parallelMenusPinned(){return presentation.parallelMenusPinned();}
            public void setParallelMenusPinned(boolean pinned){toggleParallelMenusPinned(pinned);}
            public Drawable appIcon(){return w!=null&&w.badge!=null?w.badge.icon.getDrawable():null;}
            public void scenes(){showScenePanel(anchor,()->windowMenu(anchor));}
            public void switchMode(){showModePicker(anchor,()->windowMenu(anchor));}
            public boolean hasExternalDisplay(){return externalPresenter!=null&&externalPresenter.connected();}
            public void externalDisplay(){showExternalDisplaySettings(false,anchor,menuParent);}
            public void railActivity(){toggleRailActivity();}
            public boolean isRailActive(){return railActivity.effectiveKeepActive();}
            public boolean isFullscreen(){return presentation.workspaceFullscreen();}
            public boolean isStageEnlarged(){return presentation.stageEnlarged();}
            public boolean isDockVisible(){return currentDockVisible();}
            public boolean isPersistentDockActive(){return persistentDockActive();}
            public void toggleDockVisible(){StageActivity.this.toggleDockVisible();}
            public boolean isPowerOverlay(){return powerOverlayEnabled;}
            public MenuSlots menuSlots(){return menuSlots;}
            public void editHeroSlot(int slotIndex){
                StageMenuCustomization.SlotTarget target=parallelMode()
                        ?(slotIndex==0?StageMenuCustomization.SlotTarget.PARALLEL_HERO_LEFT:StageMenuCustomization.SlotTarget.PARALLEL_HERO_RIGHT)
                        :(slotIndex==0?StageMenuCustomization.SlotTarget.STAGE_HERO_LEFT:StageMenuCustomization.SlotTarget.STAGE_HERO_RIGHT);
                showWorkbenchDialog(StageMenuCustomizerPanel.slotPicker(StageActivity.this,anchor,target,menuSlots,
                        Build.VERSION.SDK_INT,action->{
                            applyMenuSlots(StageMenuCustomization.apply(menuSlots,target,action));
                            windowMenu(anchor);
                        },()->windowMenu(anchor)));
            }
            public void setFullscreen(boolean fullscreen){StageActivity.this.setFullscreen(fullscreen);}
            public void applyRailPosition(StageMenuPresentation.RailPosition position){
                if(ending||draft==null)return;
                WorkspaceStyle updated=StageMenuPresentation.RailPosition.apply(style,position,isPhonePortraitNow());
                if(presentation.stageEnlarged()){
                    presentation.setStageEnlarged(false);
                    if(updated==style){
                        relayoutAfterStageEnlargeChange();
                        return;
                    }
                    deactivateAllDisplayMirrors();
                    styleResizeFillPending=true;
                }
                applyStyle(updated);
                if(!canvasSettling())styleResizeFillPending=false;
            }
            public void applyCardMode(int cardMode){
                if(ending||draft==null)return;
                WorkspaceStyle updated=style.withCardMode(cardMode);
                if(presentation.stageEnlarged()){
                    presentation.setStageEnlarged(false);
                    if(updated==style){
                        relayoutAfterStageEnlargeChange();
                        return;
                    }
                    deactivateAllDisplayMirrors();
                    styleResizeFillPending=true;
                }
                applyStyle(updated);
                if(!canvasSettling())styleResizeFillPending=false;
            }
            public void applyFlatRail(boolean flatRail){
                if(ending||draft==null)return;
                WorkspaceStyle updated=style.withFlatRail(flatRail);
                if(presentation.stageEnlarged()){
                    presentation.setStageEnlarged(false);
                    if(updated==style){
                        relayoutAfterStageEnlargeChange();
                        return;
                    }
                    deactivateAllDisplayMirrors();
                    styleResizeFillPending=true;
                }
                applyStyle(updated);
                if(!canvasSettling())styleResizeFillPending=false;
            }
            public void previewCustomRailDimension(boolean horizontal,boolean portrait,int dp){
                if(ending||draft==null)return;
                previewStyle(style.withCustomRailDimension(horizontal,portrait,dp));
            }
            public void commitCustomRailDimension(boolean horizontal,boolean portrait,int dp){
                if(ending||draft==null)return;
                commitStylePreview(style.withCustomRailDimension(horizontal,portrait,dp));
            }
            public void applyAspectRatio(float aspectRatio){
                if(ending||draft==null)return;
                WorkspaceStyle updated=style.withAspectRatio(aspectRatio);
                if(presentation.workspaceFullscreen()){
                    presentation.setStageEnlarged(false);
                    style=updated;draft.style(updated);saveState();
                    StageActivity.this.setFullscreen(false);
                    return;
                }
                if(presentation.stageEnlarged()){
                    presentation.setStageEnlarged(false);
                    if(updated==style){
                        relayoutAfterStageEnlargeChange();
                        return;
                    }
                    deactivateAllDisplayMirrors();
                    styleResizeFillPending=true;
                }
                applyStyle(updated);
                if(!canvasSettling())styleResizeFillPending=false;
            }
            public void previewPrimaryScale(float scale){
                if(ending||draft==null)return;
                previewStyle(style.withPrimaryScale(scale));
            }
            public void commitPrimaryScale(float scale){
                if(ending||draft==null)return;
                commitStylePreview(style.withPrimaryScale(scale));
            }
            public void cancelStylePreview(){
                StageActivity.this.cancelStylePreview();
            }
            public WorkspaceStyle currentStyle(){return style;}
            public boolean isPhonePortrait(){return isPhonePortraitNow();}
            public boolean isPortraitScene(){return isPortraitSceneNow();}
            public int customRailMaxDp(boolean horizontal){
                android.graphics.Rect bounds=stageBounds();
                int w=scene!=null&&scene.getWidth()>0?scene.getWidth():bounds.width();
                int h=scene!=null&&scene.getHeight()>0?scene.getHeight():bounds.height();
                return StageLayout.customRailMaxDp(w,h,stageDensity(),horizontal);
            }
            public void desktopSettings(){showDesktopAppearance(menuParent);}
            public ParallelLayout.Preset preset(){return parallelTiles.enlarged()?null:parallelLayout(false).preset();}
            public int cards(){return slots.activeCardIds().size();}
            public void choosePreset(ParallelLayout.Preset preset){applyParallelPreset(preset);}
            public HyperArrangePanel.RibbonActions ribbon(){return ribbonActions(!isPortraitSceneNow());}
            public OpenCanvasSession canvas(){return openCanvas;}
            public void canvasChanged(boolean overview){applyOpenCanvasArrangement(true,overview);}
            public SpatialCanvasController board(){return board;}
            public SpatialCanvasSession spatial(){return spatial;}
            public OneStepModeController oneStep(){return oneStepController;}
            public WindowPreferences preferences(){return windowPreferences;}
            public void desktopAppearance(WindowPreferences value){applyDesktopAppearance(value);}
            public void arrangeDesktop(boolean tile){StageActivity.this.arrangeDesktop(tile);}
            public void reloadDesktop(){StageActivity.this.reloadDesktop();}
            public void setFloatingDockVisible(boolean visible){setFloatingControlsVisible(visible);}
            public StageMenuPresentation.LayoutInfo layoutInfo(){
                int count=hyperMode()?hyperSession.size():openCanvasMode()?openCanvas.size()
                        :desktopMode()&&desktop.front()!=null?desktop.size():0;
                return new StageMenuPresentation.LayoutInfo(count,!isPortraitSceneNow(),hyperLandscapeVertical);
            }
            public void openCanvasOverview(){toggleOpenCanvasOverview();}
            public void moreSettings(){showMoreSettings(anchor);}
            public void transferShelf(){if(!ending&&transferController!=null)transferController.showShelf();}
            public void keepScreenOn(){showScreenOnPicker(anchor,()->windowMenu(anchor),"主菜单");}
            public void powerOverlay(){setPowerOverlayEnabled(!powerOverlayEnabled,true);}
            public void dock(){dockSettings(anchor,()->windowMenu(anchor),"主菜单");}public void shortcuts(){showShortcuts(anchor,()->windowMenu(anchor),"主菜单");}
            public void back(){if(w!=null)sendBack(w);}public void fullscreen(){setFullscreen(!presentation.workspaceFullscreen());}
            public void combinations(){manageWorkspaces(anchor,()->windowMenu(anchor),"主菜单");}public void appearance(){editStyle(anchor,()->windowMenu(anchor),"主菜单");}
            public void memory(){showMemory(anchor,()->windowMenu(anchor));}public void remove(){if(w!=null)StageActivity.this.remove(w);}public void exit(){returnHome();}
        });
        stageMenuDialog=dialog;showWorkbenchDialog(dialog);renderMemory();renderPower();scheduleMemory(MemorySamplingPolicy.Trigger.OPEN,false);schedulePower(true);
    }
    private int[] menuUsableViewportDp(){
        if(externalStageActive()){
            android.graphics.Rect bounds=stageBounds();
            // WorkbenchDialog lays out with the Activity's own display density even when hosted on
            // the external Presentation, so compute its usable dp budget with that same density.
            float raw=getResources().getDisplayMetrics().density;
            float d=raw>0f?raw:1f;
            return new int[]{Math.round(bounds.width()/d),Math.round(bounds.height()/d)};
        }
        android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
        WindowInsets insets=WindowCompat.currentWindowInsets(this,getWindow().getDecorView());
        android.graphics.Insets safe=WindowCompat.systemBarsAndCutoutInsets(insets);
        float d=Math.max(1f,getResources().getDisplayMetrics().density);
        return new int[]{
                Math.round(Math.max(0,bounds.width()-safe.left-safe.right)/d),
                Math.round(Math.max(0,bounds.height()-safe.top-safe.bottom)/d)
        };
    }
    private void showScreenOnPicker(View anchor,Runnable onBack){
        showScreenOnPicker(anchor,onBack,"全部设置");
    }
    private void showScreenOnPicker(View anchor,Runnable onBack,String backLabel){
        showWorkbenchDialog(StageMorePanel.screenOnPicker(this,anchor,screenOnMode,mode->{
            if(ending)return;
            screenOnMode=mode;
            syncKeepScreenOn();
            saveMenuPreferences();
            syncSideSecondaryAction();
        },onBack,backLabel));
    }
    private void showMenuCustomizer(View anchor){
        showMenuCustomizer(anchor,this::windowMenu,"主菜单");
    }
    private void showMenuCustomizer(View anchor,Runnable onBack,String backLabel){
        showWorkbenchDialog(StageMenuCustomizerPanel.editor(this,externalStageActive()?null:anchor,parallelMode(),menuSlots,
                Build.VERSION.SDK_INT,this::applyMenuSlots,onBack,backLabel));
    }
    private void showNotificationSettings(){
        showNotificationSettings(null,null);
    }
    private void showNotificationSettings(View anchor,Runnable onBack){
        if(ending||draft==null)return;
        java.util.Map<Target,String> apps=new java.util.LinkedHashMap<>();
        for(AppWindow w:windows)if(!w.closing&&!w.removed)
            apps.putIfAbsent(new Target(w.packageName,w.userId),w.name);
        notificationSettings=new NotificationSettingsPanel(this,externalStageActive()?null:anchor,apps,notificationTargets,choices->{
            notificationTargets=choices;
            WorkbenchNotificationListener.prune(this);
            saveMenuPreferences();
        },onBack);
        showWorkbenchDialog(notificationSettings.dialog);
    }
    private void showMoreSettings(View anchor){
        if(ending)return;
        AppWindow activeTarget=inputTarget();
        final AppWindow w=activeTarget!=null?activeTarget
                :(openCanvasMode()&&openCanvas.focusedCardId()!=null?parallelWindowForCard(openCanvas.focusedCardId()):null);
        boolean multiMember=w!=null&&slots.card(w.id).apps.size()>1;
        WorkspaceModeSpec spec=modeSpec();
        StageMenuPresentation current=new StageMenuPresentation(
                w!=null,multiMember,presentation.workspaceFullscreen(),railActivity.effectiveKeepActive(),
                android.os.Build.VERSION.SDK_INT,spec.supportsCardCommands,workspaceMode(),false,
                screenOnMode,powerOverlayEnabled,presentation.parallelMenusPinned(),style,isPhonePortraitNow(),
                menuSlots,currentDockVisible(),presentation.stageEnlarged(),
                StageMenuPresentation.LayoutInfo.UNKNOWN,persistentDockActive());
        WorkspaceOptions opts=draft==null?WorkspaceOptions.DEFAULT:draft.snapshot().options;
        StageSettingsSpec.Summary summary=new StageSettingsSpec.Summary(
                floatingHubConfig,opts,floatingControlsMode(),
                screenOnMode,android.os.Build.VERSION.SDK_INT,powerOverlayEnabled,touchGesturesEnabled);
        Runnable returnToMore=()->showMoreSettings(anchor);
        StageMenuNavigator.Parent settingsParent=new StageMenuNavigator.Parent("全部设置",returnToMore);
        showWorkbenchDialog(StageMorePanel.create(this,externalStageActive()?null:anchor,current.moreRows(),summary,new StageMorePanel.Actions(){
            public void startup(){showWorkbenchDialog(StageSystemSettings.startup(StageActivity.this,settingsParent));}
            public void support(){showWorkbenchDialog(StageSystemSettings.support(StageActivity.this,settingsParent,externalStageActive(),
                    sampler,StageActivity.this::showWorkbenchDialog));}
            public void desktop(){showDesktopAppearance(settingsParent);}
            public void railExtra(WorkbenchDialog dialog,android.widget.LinearLayout group,boolean add,boolean divider){
                Option option=add?Option.HIDE_RAIL_ADD:Option.HIDE_RAIL_BADGES;
                dialog.switchRowLive(group,add?WorkbenchIcon.Kind.PLUS:WorkbenchIcon.Kind.APPS,
                        add?"应用栏末尾加号":"预览角标",null,!windowPreferences.enabled(option),divider,visible->{
                    updateWindowPreferences(windowPreferences.with(option,!visible));
                    geometry=null;clampRail();arrange(true);
                });
            }
            public void ime(WorkbenchDialog dialog,android.widget.LinearLayout group,boolean divider){
                String pkg=ImeCanvasCompat.packageOf(activeDefaultIme);
                StageSystemSettings.ime(dialog,group,divider,pkg,imeWidthCompatOverrides.get(pkg),
                        choice->saveImeWidthCompat(pkg,choice,null));
            }
            public AppOrientationPolicy.Direction direction(){
                return externalStageActive()?null:AppOrientationPolicy.Direction.valueOf(windowPreferences.screenOrientation.name());
            }
            public void direction(AppOrientationPolicy.Direction value){
                if(!paused)applyScreenOrientationChoice(ScreenOrientation.valueOf(value.name()));
            }
            public void notificationRouting(){showNotificationSettings(anchor,returnToMore);}
            public void customizeMenu(){showMenuCustomizer(anchor,returnToMore,"全部设置");}
            public void railActivity(){toggleRailActivity();}
            public void setRailActivity(boolean active){if(railActivity.effectiveKeepActive()!=active)toggleRailActivity();}
            public void fullscreen(){setFullscreen(!StageActivity.this.presentation.workspaceFullscreen());}
            public void setFullscreen(boolean enabled){StageActivity.this.setFullscreen(enabled);}
            public void pinParallelMenus(){toggleParallelMenusPinned(!StageActivity.this.presentation.parallelMenusPinned());}
            public void setParallelMenusPinned(boolean pinned){toggleParallelMenusPinned(pinned);}
            public void split(){editGroup(settingsParent);}
            public void freeform(){arrangementPanel(settingsParent);}
            public void appearance(){editStyle(anchor,returnToMore,"全部设置");}
            public void externalDisplay(){showExternalDisplaySettings(false,anchor,settingsParent);}
            public void dock(){dockSettings(anchor,returnToMore);}
            public void floatingHub(){showFloatingHubEditor(anchor,returnToMore);}
            public void keepScreenOn(){showScreenOnPicker(anchor,returnToMore);}
            public void powerOverlay(){setPowerOverlayEnabled(!powerOverlayEnabled,true);}
            public void setPowerOverlay(boolean enabled){setPowerOverlayEnabled(enabled,true);}
            public void shortcuts(){showShortcuts(anchor,returnToMore);}
        },()->windowMenu(anchor)));
    }
    private void backToStage(){
        if(!parallelMode()||ending||paused||stopped||switchingDefinition||activeDialog!=null)return;
        AppWindow current=inputTarget();
        if(current!=null)slots.select(current.id);
        switchWorkspaceMode(WorkspaceMode.STAGE);
    }
    private void onParallelHandleMoved(){
        WindowInsets insets=scene.getRootWindowInsets();
        if(insets!=null)positionRestore(insets);
        saveMenuPreferences();
    }
    private boolean useTileButtons(){return parallelMode()&&!parallelTiles.enlarged();}
    private void setFloatingControlsVisible(boolean visible){
        if(visible&&persistentDockActive())return;
        if(!presentation.setFloatingControlsVisible(visible))return;
        if(!visible&&linksCapsuleToFloatingDock()&&floatingHub!=null&&floatingHub.isExpanded()){
            floatingHub.collapse();
        }
        if(stageMenuDialog instanceof WorkbenchDialog menu)StageMenu.updateFloatingDock(menu,visible);
        refreshDock();
        syncFloatingHubAndDockBounds();
        if(parallelMode()){
            updateParallelDropHighlight(lastFrameNanos==0?parallelLayout(true):null);
            getSharedPreferences("workspace",MODE_PRIVATE).edit().putBoolean("live_parallel_controls_collapsed",!visible).apply();
        }
    }
    private void setParallelControlsVisible(boolean visible){
        setFloatingControlsVisible(visible);
    }
    private void toggleParallelEdge(){
        if(!parallelMode())return;
        presentation.toggleParallelEdge();
        if(presentation.parallelEdgeHidden()){
            setParallelControlsVisible(false);
            notice("已隐藏触动条，从左侧中段向右滑唤出");
        }else notice("已恢复左侧触动条");
        previewParallelEdge(0);
        syncParallelEdgeGesture();
        getSharedPreferences("workspace",MODE_PRIVATE).edit()
                .putBoolean("live_parallel_edge_hidden",presentation.parallelEdgeHidden()).apply();
    }
    private boolean parallelEdgeAvailable(){
        return false;
    }
    private void syncParallelEdgeGesture(){
        parallelEdgeGesture.cancel();
        parallelEdgeGesture.updateExclusion(false);
        syncTouchLayer();
    }
    private void syncTouchLayer(){
        if(touchLayer!=null){
            boolean available=!ending&&!switchingDefinition&&!paused&&!stopped&&!externalPicker&&activeDialog==null;
            boolean external=externalStageActive();
            boolean local=available&&!external;
            touchLayer.setInteractive(InputFocusGate.proxyTouch(available,external,
                    external&&phoneKeyboardRequested(),external&&externalPresenter.touchpadVisible(),
                    external&&externalPresenter.editingCompanionText()));
            if(activeModeController!=null)activeModeController.setChromeInteractive(local&&stageChromeReady());
            syncSystemGestureExclusion(local);
        }
        syncDisplayMirrors();
    }
    private void syncSystemGestureExclusion(){
        boolean interactive=!ending&&!switchingDefinition&&!paused&&!stopped&&!externalPicker&&activeDialog==null&&!externalStageActive();
        syncSystemGestureExclusion(interactive);
    }
    private void syncSystemGestureExclusion(boolean interactive){
        List<android.graphics.Rect> touchRects=new ArrayList<>();
        List<android.graphics.Rect> sceneRects=new ArrayList<>();
        if(oneStepMode()&&oneStepController!=null){
            if(interactive)touchRects.addAll(oneStepController.gestureExclusionRects());
        }else if(parallelEdgeGesture!=null){
            List<android.graphics.Rect> parallelRects=parallelEdgeGesture.exclusionRects();
            touchRects.addAll(parallelRects);
            sceneRects.addAll(parallelRects);
        }
        if(interactive&&(desktopMode()||!floatingControlsMode())&&scene!=null&&scene.getWidth()>0&&scene.getHeight()>0&&slots!=null){
            AppWindow p=primary();
            WorkspaceCard card=p==null?null:slots.card(p.id);
            if(desktopMode()||card!=null&&card.effectiveFreeform()){
                scene.getLocationOnScreen(gestureExclusionOrigin);
                int ox=gestureExclusionOrigin[0],oy=gestureExclusionOrigin[1];
                android.graphics.Rect displayBounds=WindowCompat.currentWindowBounds(this);
                int screenW=Math.max(displayBounds.width(),ox+scene.getWidth());
                int screenH=Math.max(displayBounds.height(),oy+scene.getHeight());
                List<FreeformGestureExclusion.RectInt> windowBounds=new ArrayList<>();
                for(AppWindow w:windows){
                    if(w.removed||w.closing)continue;
                    if(desktopMode()){
                        DesktopSession.Window window=desktop.get(w.windowId);
                        if(!desktop.canResize(window))continue;
                    }else if(!slots.primaryCard(w.id))continue;
                    StageLayout.Bounds b=windowTarget(w);
                    if(b==null||b.width()<=0||b.height()<=0)continue;
                    windowBounds.add(new FreeformGestureExclusion.RectInt(
                            Math.round(ox+b.left),Math.round(oy+b.top),
                            Math.round(ox+b.right),Math.round(oy+b.bottom)));
                }
                List<FreeformGestureExclusion.RectInt> computed=FreeformGestureExclusion.compute(
                        windowBounds,screenW,screenH,
                        dp(FreeformGestureExclusion.EDGE_BAND_DP),
                        dp(FreeformGestureExclusion.GRIP_SIZE_DP),
                        dp(FreeformGestureExclusion.GRIP_PAD_DP),
                        dp(FreeformGestureExclusion.MAX_EDGE_HEIGHT_DP));
                for(FreeformGestureExclusion.RectInt r:computed){
                    touchRects.add(new android.graphics.Rect(r.left,r.top,r.right,r.bottom));
                    int sl=Math.max(0,r.left-ox),st=Math.max(0,r.top-oy);
                    int sr=Math.min(scene.getWidth(),r.right-ox),sb=Math.min(scene.getHeight(),r.bottom-oy);
                    if(sr>sl&&sb>st)sceneRects.add(new android.graphics.Rect(sl,st,sr,sb));
                }
            }
        }
        if(interactive&&spatialMode()&&board!=null&&scene!=null&&scene.getWidth()>0&&scene.getHeight()>0){
            android.graphics.Rect mapRect=new android.graphics.Rect();
            if(board.mapExclusionRect(mapRect)){
                scene.getLocationOnScreen(gestureExclusionOrigin);
                int ox=gestureExclusionOrigin[0],oy=gestureExclusionOrigin[1];
                android.graphics.Rect displayBounds=WindowCompat.currentWindowBounds(this);
                int screenW=Math.max(displayBounds.width(),ox+scene.getWidth());
                int screenH=Math.max(displayBounds.height(),oy+scene.getHeight());
                int rightEdgeStart=Math.max(0,screenW-dp(FreeformGestureExclusion.EDGE_BAND_DP));
                int screenLeft=Math.max(rightEdgeStart,ox+mapRect.left);
                int screenRight=Math.min(screenW,ox+mapRect.right);
                int screenTop=Math.max(0,oy+mapRect.top);
                int screenBottom=Math.min(screenH,oy+mapRect.bottom);
                if(screenRight>screenLeft&&screenBottom>screenTop){
                    touchRects.add(new android.graphics.Rect(screenLeft,screenTop,screenRight,screenBottom));
                    int sl=Math.max(0,screenLeft-ox),st=Math.max(0,screenTop-oy);
                    int sr=Math.min(scene.getWidth(),screenRight-ox),sb=Math.min(scene.getHeight(),screenBottom-oy);
                    if(sr>sl&&sb>st)sceneRects.add(new android.graphics.Rect(sl,st,sr,sb));
                }
            }
        }
        if(interactive&&floatingHub!=null&&scene!=null&&scene.getWidth()>0&&scene.getHeight()>0){
            if(floatingHub.exclusionRect(hubExclusionRect,scene.getWidth(),scene.getHeight())){
                scene.getLocationOnScreen(gestureExclusionOrigin);
                int ox=gestureExclusionOrigin[0],oy=gestureExclusionOrigin[1];
                touchRects.add(new android.graphics.Rect(ox+hubExclusionRect.left,oy+hubExclusionRect.top,
                        ox+hubExclusionRect.right,oy+hubExclusionRect.bottom));
                sceneRects.add(new android.graphics.Rect(hubExclusionRect));
            }
        }
        if(interactive&&cornerGrips!=null&&cornerGrips.getVisibility()==View.VISIBLE){
            scene.getLocationOnScreen(gestureExclusionOrigin);
            cornerGrips.addExclusions(sceneRects,touchRects,gestureExclusionOrigin[0],gestureExclusionOrigin[1]);
        }
        List<android.graphics.Rect> finalTouch=touchRects.isEmpty()?Collections.emptyList():touchRects;
        List<android.graphics.Rect> finalScene=sceneRects.isEmpty()?Collections.emptyList():sceneRects;
        if(touchLayer!=null)touchLayer.setSystemGestureExclusionRects(interactive?finalTouch:Collections.emptyList());
        if(scene!=null&&!appliedSceneExclusionRects.equals(finalScene)){
            appliedSceneExclusionRects=finalScene;
            scene.setSystemGestureExclusionRects(finalScene);
        }
    }
    private void previewParallelEdge(float progress){
        parallelEdgeProgress=0;
        if(floatingHub==null)return;
        if(!hyperMode()||hyperSession.enlarged())floatingHub.setImeExpandVisible(false);
        StageChromePolicy.GlobalControl ctrl=globalControl();
        boolean busy=parallelDragWindow!=null
                ||(parallelWindowControls!=null&&parallelWindowControls.isPickingSlot())
                ||(openCanvasOverlay!=null&&openCanvasOverlay.isPickingSlot())
                ||(hyperMode()&&ribbon.dragging());
        boolean shown=StageChromePolicy.showsFloatingHub(ctrl,floatingControlsMode(),
                presentation.floatingControlsVisible(),busy);
        floatingHub.setImmersive(presentation.immersive());
        if(!shown)floatingHub.collapse();
        floatingHub.setVisibility(shown?View.VISIBLE:View.GONE);
    }
    private HyperImeLayout.LocalIme localHyperIme(AppWindow w){
        return HyperImeLayout.localIme(w.bufferEdge,w.portraitImeKnown,w.portraitImeVisible);
    }
    private boolean hyperKeyboardVisible(AppWindow w){
        return hyperInputReady(w)&&localHyperIme(w)==HyperImeLayout.LocalIme.EXPANDABLE
                &&w.windowId.equals(hyperSession.focusedWindowId());
    }
    private HyperImeLayout.Touch hyperImeTouch(HyperRibbonSession.LayoutSnapshot view,float x,float y){
        if(!hyperMode()||animating||resizing||externalStageActive())return HyperImeLayout.Touch.NORMAL;
        AppWindow focused=byWindowId(hyperSession.focusedWindowId());
        if(!hyperInputReady(focused))return HyperImeLayout.Touch.NORMAL;
        float localTop=localHyperIme(focused).touchTop(focused.imeInsetTop);
        // The ribbon viewport may exclude the Dock. Anchor host insets to the whole scene.
        float hostTop=hostImeBottom>0?HyperImeLayout.hostTop(scene.getHeight(),
                ((FrameLayout.LayoutParams)scene.getLayoutParams()).bottomMargin,hostImeBottom):Float.POSITIVE_INFINITY;
        return HyperImeLayout.touch(view,focused.windowId,localTop,hostTop,x,y);
    }
    private void updateHandleActions(){
        if(floatingHub!=null){
            boolean hyper=hyperMode();
            AppWindow target=hyper?byWindowId(hyperSession.focusedWindowId()):null;
            StageLayout.Bounds pane=hyper&&hyperKeyboardVisible(target)?ribbon.layout(false).boundsOf(target.windowId):null;
            boolean offer=pane!=null&&!hyperSession.enlarged()&&HyperImeLayout.offer(pane,scene.getWidth(),
                    getResources().getDisplayMetrics().density,target.imeInsetTop);
            floatingHub.setImeExpandVisible(offer);
        }
        previewParallelEdge(parallelEdgeProgress);
    }
    private void expandHyperInput(){
        if(!hyperMode()||switchingDefinition||!imeSceneSettled()||hyperSession.enlarged())return;
        AppWindow w=inputTarget();
        if(!hyperKeyboardVisible(w)||w.touching)return;
        HyperRibbonSession.LayoutSnapshot view=ribbon.layout(false);
        if(!HyperImeLayout.offer(view.boundsOf(w.windowId),view.viewportWidth,
                getResources().getDisplayMetrics().density,w.imeInsetTop))return;
        cancelHyperDrag();
        if(hyperSession.expandForInput(view,w.windowId,w.canvasDensity))applyTemporaryLayout(true,true);
    }
    private void setStageEnlarged(boolean value){
        if(ending||workspaceMode()!=WorkspaceMode.STAGE)return;
        if(value&&primary()==null){
            notice("打开应用后可放大主窗");
            return;
        }
        if(value&&!StageMenuPresentation.canEnlargeStage(style,presentation.workspaceFullscreen(),false)){
            notice("当前已是最大显示范围");
            return;
        }
        if(!presentation.setStageEnlarged(value))return;
        cancelPresentationTouches();
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        keyboard.release(service,session);
        AppWindow current=primary();
        if(presentation.workspaceFullscreen()&&current!=null){
            WorkspaceCard card=slots.card(current.id);
            if(card!=null)fullscreenContentCard=card.id;
        }
        relayoutAfterStageEnlargeChange();
    }
    private void relayoutAfterStageEnlargeChange(){
        deactivateAllDisplayMirrors();
        styleResizeFillPending=true;
        liveReflow=true;
        layoutDirty=true;
        applyingStyleLayout=true;
        try{relayout(true);}finally{applyingStyleLayout=false;}
        if(!canvasSettling())styleResizeFillPending=false;
        focusCurrent();
    }
    private void handleQuickEnlarge(){
        if(ending||paused||switchingDefinition||dockDragging||resizing)return;
        WorkspaceMode mode=workspaceMode();
        if(mode==WorkspaceMode.STAGE){
            setStageEnlarged(!presentation.stageEnlarged());
            return;
        }
        if(mode==WorkspaceMode.PARALLEL){
            if(parallelTiles.enlarged()){
                restoreParallelGrid();
                return;
            }
            String cardId=focusedParallelCardId();
            if(cardId!=null)enlargeParallelCard(cardId);
            return;
        }
        if(mode==WorkspaceMode.WORKBENCH_WINDOWS){
            if(hyperSession.enlarged()){
                restoreTemporaryLayout();
                return;
            }
            syncHyperSession();
            AppWindow w=inputTarget();
            if(w==null||!hyperInputReady(w)||hyperSession.order().size()<2){
                notice("连排分屏下多窗口时可放大");
                return;
            }
            HyperRibbonSession.Position origin=hyperSession.position(ribbon.layout(false),w.windowId);
            cancelHyperDrag();
            if(hyperSession.enlarge(w.windowId,origin))applyTemporaryLayout(true);
            return;
        }
        if(mode==WorkspaceMode.OPEN_CANVAS){
            if(openCanvas.canRestoreExpansion()){
                restoreTemporaryLayout();
                return;
            }
            if(openCanvas.size()<2){
                notice("全景屏下多窗口时可放大");
                return;
            }
            if(openCanvas.isOverview())setOpenCanvasOverview(false);
            String cardId=openCanvas.focusedCardId();
            if(cardId==null){
                AppWindow w=inputTarget();
                WorkspaceCard card=w==null?null:slots.card(w.id);
                if(card!=null)cardId=card.id;
            }
            if(cardId!=null)enlargeOpenCanvasWindow(cardId);
            return;
        }
        if(mode==WorkspaceMode.SPATIAL_CANVAS){
            if(spatial.canRestore()){
                restoreTemporaryLayout();
                return;
            }
            AppWindow w=inputTarget();
            if(w==null&&spatial.focusedId()!=null)w=byWindowId(spatial.focusedId());
            if(w==null||w.removed||w.closing){
                notice("打开应用后可放大主窗");
                return;
            }
            spatial.rememberView(board.navigating());
            setFloatingControlsVisible(false);
            previewParallelEdge(0);
            select(w);
            return;
        }
        notice("当前模式暂不支持快捷放大");
    }
    private void setFullscreen(boolean value){
        if(ending)return;
        if(desktopMode()){notice("PC 模式默认已隐藏顶部状态栏");return;}
        if(presentation.workspaceFullscreen()==value)return;
        if(value&&primary()==null){pickApp();return;}
        splitDivider.cancel();
        splitPreview=null;splitCommitting=false;
        boolean scheduleLayout=!fullscreenMotion.waitingForLayout();
        fullscreenMotion.begin(value,scene.getLeft(),scene.getTop(),railTop(),railBottom());
        cancelPresentationTouches();
        presentation.setWorkspaceFullscreen(value);
        saveMenuPreferences();
        // All panes share one host frame. Close their mirror holes at the old
        // coordinates before changing the scene origin and display sizes.
        if(fullscreenMotion.waitingForMirrors())return;
        if(scheduleLayout&&hyperMode()&&!externalStageActive()){
            // The active flag clears as soon as a handoff starts. Its visible
            // SurfaceView still needs the same commit, even on a later request.
            deactivateAllDisplayMirrors();
            Runnable resume=()->{if(!ending)updatePresentation(true);};
            for(AppWindow w:windows)if(fullscreenMotion.awaitMirror(w.mirror,resume))return;
        }
        updatePresentation(scheduleLayout);
    }
    private void cancelPresentationTouches(){
        desktopMouse.exit();
        if(oneStepController!=null)oneStepController.cancelVideoDrag();
        cancelCornerDrag();
        if(splitDivider!=null)splitDivider.cancel();
        focusGate.invalidate();
        dismissDockInteraction();
        cancelHyperDrag();
        if(parallelDragWindow!=null)endParallelTileDrag(0,0,false);
        if(parallelWindowControls!=null)parallelWindowControls.cancelSlotPick(false);
        if(openCanvasOverlay!=null){openCanvasOverlay.cancelSlotPick(false);openCanvasOverlay.cancelInteractions();}
        if(canvasController!=null)canvasController.resetPinch();
        openCanvasDragBase=null;openCanvasGrabberSlot=-1;
        cancelOpenCanvasPeek();
        cancelParallelResize();
        parallelEdgeGesture.cancel();
        if(backGesture!=null)backGesture.cancel();clearRailSplitPreview();trackingRail=false;touchedSide=null;touchedAddCard=false;railDismissReady=false;railDragArmed=false;railDragDirect=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;railMenuHolding=false;main.removeCallbacks(armRailDrag);
        for(AppWindow w:new ArrayList<>(windows)){
            w.cancelTouch();w.railDragging=false;
            if(w.closing){remove(w);continue;}
            w.x.value+=w.sweep.value;w.x.velocity+=w.sweep.velocity;w.sweep.snap(0);
            w.y.value+=w.sweepY.value;w.y.velocity+=w.sweepY.velocity;w.sweepY.snap(0);
        }
    }
    private void updatePresentation(boolean scheduleLayout){
        railActivity.invalidate();
        WindowInsets insets=scene.getRootWindowInsets();
        if(externalStageActive()){
            fullscreenInsets=android.graphics.Insets.NONE;
        }else if(insets!=null){
            android.graphics.Rect bounds=WindowCompat.currentWindowBounds(this);
            fullscreenInsets=backdropHost.safeInsets(insets,bounds.width(),bounds.height(),getResources().getDisplayMetrics().density);
        }
        updateStageControls();
        configureFullscreenWindow();layoutDirty=true;
        // Both directions can change the scene origin. Retarget after its new bounds are known.
        if(scheduleLayout)scene.getViewTreeObserver().addOnPreDrawListener(fullscreenLayout);
        scene.requestLayout();refreshDock();focusCurrent();
    }
    private boolean layoutFullscreenFrame(){
        scene.getViewTreeObserver().removeOnPreDrawListener(fullscreenLayout);
        if(ending){fullscreenMotion.cancelLayout();return true;}
        holdPrimaryAspect();
        int dx=fullscreenMotion.shiftX(scene.getLeft()),dy=fullscreenMotion.shiftY(scene.getTop());
        boolean animate=fullscreenMotion.layoutApplied(dy,railTop(),railBottom())&&!paused&&!stopped;
        for(AppWindow w:windows){
            w.x.value+=dx;w.x.target+=dx;
            w.y.value+=dy;w.y.target+=dy;
        }
        applyingFullscreenLayout=true;
        try{
            relayout(animate);
            for(AppWindow w:windows)w.commitCanvasFrame();
            applyFrame();
        }finally{applyingFullscreenLayout=false;}
        return true;
    }
    // This fence survives bitmap timeout and deferred interaction with a static app.
    private void holdPrimaryAspect(){
        AppWindow current=primary();
        fullscreenContentCard=current==null?null:slots.card(current.id).id;
    }
    private void finishFullscreenContent(){
        if(fullscreenContentCard==null||fullscreenMotion.waitingForLayout())return;
        for(AppWindow w:windows){
            WorkspaceCard card=slots.card(w.id);
            if(w.requestedCanvas!=null&&card!=null&&fullscreenContentCard.equals(card.id))return;
        }
        fullscreenContentCard=null;
    }
    private float presentedRailTop(){return fullscreenMotion.railTop(railTop());}
    private float presentedRailBottom(){return fullscreenMotion.railBottom(railBottom());}
    private boolean stepFullscreenChrome(double dt){
        if(!fullscreenMotion.active())return false;
        boolean moving=fullscreenMotion.step(dt);
        renderFullscreenChrome();
        return moving;
    }
    private void finishFullscreenChrome(){
        if(!fullscreenMotion.active())return;
        fullscreenMotion.finish();
        renderFullscreenChrome();
        syncFloatingHubAndDockBounds();
        syncSystemGestureExclusion();
    }
    private void renderFullscreenChrome(){
        if(floatingControlsMode())return;
        boolean fullscreen=presentation.immersive(),transitioning=fullscreenMotion.active();
        StageChromePolicy.GlobalControl ctrl=globalControl();
        boolean showStageBar=ctrl==StageChromePolicy.GlobalControl.STAGE_BAR;
        float full=fullscreenMotion.progress(),normal=1-full;
        boolean interactive=!fullscreen;
        float dockInset=transitioning&&fullscreen?fullscreenInsets.bottom:0;
        float distance=dp(10);
        presentStageBar(ctrl);
        if(showStageBar){
            int barHeight=toolbar.getLayoutParams().height>0
                    ?toolbar.getLayoutParams().height:toolbar.desiredHeightPx(Math.round(railWidth()));
            toolbar.animate().cancel();
            toolbar.setTranslationY(stageBarY(barHeight));
            if(scene.getWidth()>0){
                toolbar.setTranslationX(stageBarX(toolbar.getLayoutParams().width));
            }
        }
        positionTopRailHandle();
        if(ctrl.hasFloatingHub()&&isHorizontalRailFast()&&!railHidden()){
            syncFloatingHubAndDockBounds();
        }
        boolean persistent=persistentDockActive();
        boolean floatingOverlay=floatingDockActive();
        boolean persistentTransition=transitioning&&presentation.usesUnifiedDock()&&!presentation.stageEnlarged()
                &&dockDisplayMode()==WorkspaceOptions.DockDisplayMode.ALWAYS;
        float dockX=transitioning&&fullscreen?(fullscreenInsets.left-fullscreenInsets.right)/2f:0;
        if(floatingOverlay){
            dock.setTranslationX(0f);
            dock.setRevealed(true);
            dock.setChromeInteractive(true);
        }else if(persistent||persistentTransition){
            dock.applyTransition(true,normal,full*distance-dockInset);
            dock.setChromeInteractive(persistent&&interactive);
            dock.setTranslationX(dockX);
        }else{
            dock.setRevealed(false);
            dock.setChromeInteractive(false);
        }
        previewParallelEdge(0);
    }
    private void presentStageBar(StageChromePolicy.GlobalControl ctrl){
        if(presentedControl==ctrl)return;
        presentedControl=ctrl;
        toolbar.present(ctrl==StageChromePolicy.GlobalControl.STAGE_BAR,0f);
    }
    private static void setChromeButtonInteractive(View button,boolean interactive){
        if(button==null||button.isClickable()==interactive)return;
        button.setClickable(interactive);
        button.setFocusable(interactive);
        button.setImportantForAccessibility(interactive?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private void configureFullscreenWindow(){
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        WindowManager.LayoutParams attributes=getWindow().getAttributes();
        // Keep cutout policy constant so fullscreen does not change the host configuration.
        attributes.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        float localMaxRate=LiveDisplay.preferredRefreshRate(WindowCompat.activityDisplay(this));
        refreshRatePolicy.setMaxRefreshRate(externalPresenter!=null?externalPresenter.effectiveRefreshRate(localMaxRate):localMaxRate);
        long now=SystemClock.uptimeMillis();
        boolean activeMotion=isHostMotionActive();
        float targetRate=paused||stopped||ending?0f:refreshRatePolicy.targetRefreshRate(now,activeMotion);
        attributes.preferredRefreshRate=targetRate;
        appliedRefreshRate=targetRate;
        getWindow().setAttributes(attributes);
        scheduleRefreshRateRelax(now,activeMotion);
        backdropHost.setPresentation(presentation.immersive(),oneStepMode());
        syncSystemBars();
    }
    private boolean localBlackoutActive(){
        return externalPresenter!=null&&externalPresenter.isLocalBlackout();
    }
    private void syncSystemBars(){
        gestureBarHidden=backdropHost.underGestureBar();
        boolean hideAll=presentation.immersive()||localBlackoutActive();
        WindowCompat.setSystemBarsVisible(getWindow(),!hideAll,hideAll||gestureBarHidden);
    }
    private boolean isHostMotionActive(){
        return animating||frameMoving||fullscreenMotion.active()||trackingRail||dockDragging||(canvasController!=null&&canvasController.peekDragging())
                ||(openCanvasOverlay!=null&&(openCanvasOverlay.isDividerDragging()||openCanvasOverlay.isGrabberDragging()))
                ||movingWindow!=null||desktop.moving()||(splitDivider!=null&&splitDivider.dragging())
                ||(floatingHub!=null&&floatingHub.isDragging());
    }
    private void syncHostRefreshRate(boolean returningFromStop){
        android.view.Window window=getWindow();
        if(window==null)return;
        // Sleep can change the available physical modes without a configuration change.
        if(returningFromStop){
            float local=LiveDisplay.preferredRefreshRate(WindowCompat.activityDisplay(this));
            refreshRatePolicy.setMaxRefreshRate(externalStageActive()?externalPresenter.effectiveRefreshRate(local):local);
        }
        long now=SystemClock.uptimeMillis();
        boolean activeMotion=isHostMotionActive();
        float targetRate=paused||stopped||ending?0f:refreshRatePolicy.targetRefreshRate(now,activeMotion);
        if(returningFromStop||Math.abs(appliedRefreshRate-targetRate)>=0.01f){
            appliedRefreshRate=targetRate;
            WindowManager.LayoutParams attributes=window.getAttributes();
            if(returningFromStop||Math.abs(attributes.preferredRefreshRate-targetRate)>=0.01f){
                attributes.preferredRefreshRate=targetRate;
                window.setAttributes(attributes);
            }
        }
        scheduleRefreshRateRelax(now,activeMotion);
    }
    // Input outside the stage touch pipeline: the phone touchpad while the stage is on a
    // monitor, mouse hover and wheel, keyboards. The phone panel can pace the apps' frames
    // even on the monitor, so boost it exactly like a local touch, throttled like local MOVE.
    private void noteRefreshInput(boolean discrete){
        if(refreshRatePolicy.maxRefreshRate()<=0f||paused||stopped||ending)return;
        if(refreshRatePolicy.onInput(SystemClock.uptimeMillis(),!discrete))syncHostRefreshRate(false);
    }
    private final LiveMirrorPolicy.RibbonBacking ribbonBacking=new LiveMirrorPolicy.RibbonBacking(){
        @Override float currentRateHz(){
            Display display=WindowCompat.activityDisplay(StageActivity.this);
            return display!=null&&display.getDisplayId()==Display.DEFAULT_DISPLAY?display.getRefreshRate():0f;
        }
    };
    private void syncRibbonBacking(){
        for(int i=0;i<windows.size();i++){
            AppWindow w=windows.get(i);
            if(!ribbonBacking.touchBoost())w.ribbonScroll=false;
            if(w.mirror!=null)w.mirror.syncBacking();
        }
    }
    private void scheduleRefreshRateRelax(long now,boolean activeMotion){
        main.removeCallbacks(relaxRefreshRate);
        boolean foreground=!paused&&!stopped&&!ending;
        boolean voting=foreground&&appliedRefreshRate>0f;
        boolean ribbon=foreground&&refreshRatePolicy.maxRefreshRate()>0f&&hyperMode();
        long remaining=voting&&ribbon?refreshRatePolicy.mirrorQuietRemainingMs(now):0L;
        if(ribbonBacking.onHostChanged(ribbon,externalStageActive(),appliedRefreshRate,remaining>0))syncRibbonBacking();
        if(!voting)return;
        long delay=refreshRatePolicy.nextRelaxDelayMs(now,activeMotion);
        if(remaining>0&&(delay<0||remaining<delay))delay=remaining;
        if(delay>=0L)main.postDelayed(relaxRefreshRate,delay+16L);
    }
    private void positionRestore(WindowInsets insets){
        android.graphics.Insets cutout=WindowCompat.displayCutoutInsetsIgnoringVisibility(insets);
        menuCutoutLeft=cutout.left;
        menuCutoutTop=cutout.top;
        menuCutoutRight=cutout.right;
        menuCutoutBottom=cutout.bottom;
        int left=cutout.left+dp(8),right=cutout.right+dp(8);
        int dockSafeBottom=0;
        if(dock==null)return;
        if(floatingControlsMode()){
            android.graphics.Insets systemSpace=WindowCompat.navigationBarsAndCutoutInsetsIgnoringVisibility(insets);
            FrameLayout.LayoutParams sceneInsets=(FrameLayout.LayoutParams)scene.getLayoutParams();
            int touchBottom=insets.getMandatorySystemGestureInsets().bottom-dp(22);
            dockSafeBottom=Math.max(0,Math.max(systemSpace.bottom,touchBottom)-sceneInsets.bottomMargin);
            left=dp(8)+Math.max(0,systemSpace.left-sceneInsets.leftMargin);
            right=dp(8)+Math.max(0,systemSpace.right-sceneInsets.rightMargin);
            int desktopSafe=Math.max(0,cutout.bottom-sceneInsets.bottomMargin);
            if(desktopMode()&&desktopBottomInset!=desktopSafe){
                desktopBottomInset=desktopSafe;
                desktopController.setBottomInset(desktopSafe);
                layoutDirty=true;
                scene.post(this::relayout);
            }
            dock.setRevealDirection(false,false,false);
        }
        lastDockSafeBottom=dockSafeBottom;
        lastFloatingSideInset=Math.max(left,right);
        int prevInset=appliedFloatingDockInset;
        syncPersistentDockInsets();
        syncFloatingHubAndDockBounds();
        if(prevInset!=appliedFloatingDockInset&&floatingControlsMode()&&!desktopMode()){
            scene.post(this::relayout);
        }
    }
    private void syncFloatingHubAndDockBounds(){
        if(dock==null)return;
        StageChromePolicy.GlobalControl ctrl=globalControl();
        int sceneW=scene!=null?scene.getWidth():0;
        int sceneH=scene!=null?scene.getHeight():0;
        StageLayout cur=sceneW>0&&sceneH>0?layout():null;
        int dockInsetPx=cur!=null?Math.round(cur.dockInset):dp(StageLayout.DOCK_INSET_DP);
        boolean phonePort=cur!=null?cur.phonePortrait():isPhonePortraitNow();
        int dockSideMarginPx=dp(24);
        if(floatingHub!=null){
            floatingHub.setAvailableWidth(sceneW-(presentation.immersive()?menuCutoutLeft+menuCutoutRight:0));
            int hubTop=presentation.immersive()?Math.max(dp(8),menuCutoutTop):0;
            int hubBottom=Math.max(lastDockSafeBottom,presentation.immersive()?menuCutoutBottom:0);
            if(ctrl.hasFloatingHub()&&phonePort&&isDockVisibleNow()){
                hubBottom=Math.max(hubBottom,dockInsetPx+dp(6));
            }
            int hubLeft=presentation.immersive()?menuCutoutLeft:0;
            int hubRight=presentation.immersive()?menuCutoutRight:0;
            floatingHub.setSafeInsets(hubLeft,hubTop,hubRight,hubBottom);
        }
        positionTopRailHandle();
        FrameLayout.LayoutParams dockParams=(FrameLayout.LayoutParams)dock.getLayoutParams();
        int resolvedDockBottom=dp(StageLayout.DOCK_INSET_DP)-dockParams.height+lastDockSafeBottom;
        int dockSide=floatingControlsMode()?Math.max(lastFloatingSideInset+dp(16),dockSideMarginPx):dockSideMarginPx;
        if(dockParams.gravity!=(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL)||dockParams.topMargin!=0
                ||dockParams.bottomMargin!=resolvedDockBottom||dockParams.leftMargin!=dockSide||dockParams.rightMargin!=dockSide){
            dockParams.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;dockParams.topMargin=0;
            dockParams.bottomMargin=resolvedDockBottom;dockParams.leftMargin=dockParams.rightMargin=dockSide;dock.setLayoutParams(dockParams);
        }
    }
    private void remove(AppWindow w){
        if(w.removed||w.returningToSystem||w.closeAfterOpen)return;
        if(desktopMode()){
            LiveStageCleanup.DesktopCloseAction action=
                    LiveStageCleanup.planDesktopWindowClose(w.display,w.pendingCloseDisplay,w.requested);
            if(action==LiveStageCleanup.DesktopCloseAction.CLOSE_DISPLAY){
                int display=w.display>0?w.display:w.pendingCloseDisplay;
                closeDesktopWindow(w,display);
                return;
            }
            if(action==LiveStageCleanup.DesktopCloseAction.DEFER_AFTER_OPEN){
                w.closeAfterOpen=true;
                return;
            }
        }
        detachWindow(w,false);
    }
    private void closeDesktopWindow(AppWindow w,int display){
        IWorkbenchService remote=service;
        if(remote==null){notice("连接中断，请重新激活后重试");return;}
        w.returningToSystem=true;
        WorkbenchNotificationListener.prune(this);
        w.cancelTouch();
        if(w.load!=null){
            loads.cancel(w.load,SystemClock.uptimeMillis());
            w.load=null;
            scheduleLoads();
        }
        worker.execute(()->{
            String result;
            try{result=remote.closeLiveWindow(display,session);}
            catch(RemoteException|RuntimeException error){result=LiveStageCleanup.RELEASE_FAILED;}
            LiveStageCleanup.SingleWindowCloseOutcome outcome=
                    LiveStageCleanup.evaluateSingleWindowClose(result);
            main.post(()->{
                w.returningToSystem=false;
                if(ending||w.removed||service!=remote||byWindowId(w.windowId)!=w)return;
                if(outcome.closed&&(w.display==display||w.pendingCloseDisplay==display)){
                    detachWindow(w,true);
                }else{
                    notice(outcome.failureMessage!=null
                            ?outcome.failureMessage:LiveStageCleanup.RELEASE_FAILED);
                    if(!w.ready&&w.load==null)w.cover.showStatus("未能关闭窗口 · 点按重试");
                    focusCurrent();
                }
            });
        });
    }
    private void returnWindowToSystem(AppWindow w,int display,StageLoadingView preview,Runnable onReturned){
        IWorkbenchService remote=service;
        if(remote==null){notice("连接中断，请重新激活后重试");return;}
        w.returningToSystem=true;
        WorkbenchNotificationListener.prune(this);
        w.cancelTouch();
        Runnable finish=()->{
            if(preview!=null)w.removeView(preview);
            w.returningToSystem=false;
        };
        if(preview==null){
            dispatchWindowReturn(w,display,remote,finish,onReturned);
            return;
        }
        // Both the mirror and the final texture buffer can turn transparent at handoff.
        // Present the incoming pane's own loading view first, then move it in attachWindow.
        w.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        w.deactivateMirror();
        HyperResizeGate handoff=new HyperResizeGate(main,worker);
        handoff.waitForPreviewFrame();
        handoff.submit(scene,()->{
            if(ending||switchingDefinition||w.removed||service!=remote
                    ||w.display!=display&&w.pendingCloseDisplay!=display){
                finish.run();
                return;
            }
            if(paused||stopped||!hyperMode()){
                finish.run();
                if(!w.ready&&!w.failed&&shouldAutoLoad(w))ensureWindowLoading(w,slots.primaryCard(w.id));
                return;
            }
            dispatchWindowReturn(w,display,remote,finish,onReturned);
        },finish);
    }
    private void dispatchWindowReturn(AppWindow w,int display,IWorkbenchService remote,Runnable finish,Runnable onReturned){
        // Drop a queued surface rebind only once the handoff is going ahead.
        if(w.load!=null){
            loads.cancel(w.load,SystemClock.uptimeMillis());
            w.load=null;
            scheduleLoads();
        }
        worker.execute(()->{
            boolean returned;
            try{returned=remote.returnLiveWindow(display,w.windowId,session);}
            catch(RemoteException|RuntimeException error){returned=false;}
            boolean completed=returned;
            main.post(()->{
                finish.run();
                if(ending||w.removed||service!=remote||byWindowId(w.windowId)!=w)return;
                if(completed&&(w.display==display||w.pendingCloseDisplay==display)){
                    onReturned.run();
                }else{
                    notice("未能交还窗口，请确认已用当前版本重新激活后重试");
                    if(!w.ready&&w.load==null)w.cover.showStatus("未能交还窗口 · 点按重试");
                    focusCurrent();
                }
            });
        });
    }
    private void releaseWindow(AppWindow w,boolean returned){
        if(oneStepVideo.owns(w.id))clearOneStepVideo();
        discardPreparedFrame(w);
        if(w.inputResize!=null)w.inputResize.obsolete=true;
        if(w.windowId.equals(pendingAppLockWindowId))pendingAppLockWindowId=null;
        if(scrollLink.contains(w))scrollLink.clear();
        if(transferController!=null)transferController.onWindowRemoved(w.id,w.windowId);
        if(oneStepReplacement!=null&&oneStepReplacement.involves(w.id))cancelOneStepReplacement();
        if(parallelSelection!=null&&parallelSelection.window()==w)cancelParallelSelection();
        if(parallelFocus==w){keyboard.release(service,session);parallelFocus=null;}
        cancelHyperDrag();
        if(openCanvasFocus==w){keyboard.release(service,session);openCanvasFocus=null;}
        spatial.remove(w.windowId);
        desktopMouse.forget(w);
        desktopController.remove(w.windowId);
        stageSurfaceFailures.remove(w.display);
        railActivity.invalidate();railActivity.forget(w.display);railActivityFailed=false;
        w.resetWakeState();
        w.wakeCoverShown=false;
        w.frameTimedOut=false;
        w.clearRailFrame();
        w.pendingPhysicalReturn=false;
        w.destroyMirror();
        w.removed=true;
        if(w.load!=null){loads.cancel(w.load,android.os.SystemClock.uptimeMillis());w.load=null;}
        w.cancelTouch();canvasBudget.release(w.id);
        scene.removeView(w);scene.removeView(w.badge);scene.removeView(w.chrome);
        if(w.hyperDots!=null)scene.removeView(w.hyperDots);
        selection.cancel(w.id);
        if(touchedSide==w){clearRailSplitPreview();touchedSide=null;trackingRail=false;railMenuHolding=false;}
        int displayToClose=w.display>=0?w.display:w.pendingCloseDisplay;
        w.pendingCloseDisplay=-1;
        IWorkbenchService remote=service;if(!returned&&remote!=null&&displayToClose>=0)worker.execute(()->{try{remote.closeLiveWindow(displayToClose,session);}catch(Exception ignored){}finally{main.post(this::focusCurrent);}});
    }
    private void detachWindow(AppWindow w,boolean returned){
        if(w.removed)return;
        int previousPrimary=slots.primary();
        WorkspaceCard removedFromCard=slots.card(w.id);
        boolean wasPrimaryCard=removedFromCard!=null&&slots.primaryCard(w.id);
        if(emphasis!=null&&emphasis.applies(removedFromCard))emphasis=null;
        String removedCardId=removedFromCard==null?null:removedFromCard.id;
        windows.remove(w);slots.remove(w.id);
        WorkbenchNotificationListener.prune(this);
        liveReflow=true;layoutDirty=true;
        releaseWindow(w,returned);
        boolean cardStillExists=false;
        if(removedCardId!=null){
            for(AppWindow other:windows){WorkspaceCard c=slots.card(other.id);if(c!=null&&removedCardId.equals(c.id)){cardStillExists=true;break;}}
            if(!cardStillExists)railActivity.forgetCard(removedCardId);
            if(railRadialMenu!=null&&railRadialMenu.isHighlighting(removedCardId))railRadialMenu.dismissImmediate();
        }
        railActivity.forgetCard(w.windowId);
        if(presentation.stageEnlarged()&&(windows.isEmpty()||(wasPrimaryCard&&!cardStillExists))){
            presentation.setStageEnlarged(false);
        }
        if(desktopMode()){
            DesktopSession.Window front=desktop.front();
            if(front!=null)focusIndependentWindow(byWindowId(front.id));
            else keyboard.release(service,session);
            arrange(false);
            focusCurrent();
            changed();
            return;
        }
        if(oneStepVideo.owns(slots.primary())){
            AppWindow below=belowVideo(primary());
            if(below!=null)select(below);
        }
        AppWindow promoted=primary();arrangeAfterMembershipChange(!hyperSession.snapsToMainWindow()&&windows.size()==2);
        if(promoted!=null&&!spatialMode())ensureCardLoading(promoted,true);
        if(!spatialMode()&&promoted!=null&&promoted.id!=previousPrimary&&railNeedsResume(promoted))resumeRailCard(promoted,this::focusCurrent,null);
        else focusCurrent();
        changed();
        // Post once outside the closing animation / batch. Never retry on layout or resume.
        if(windows.isEmpty()&&canPickAfterClose()){
            StagePresentation.ClosePicker request=new StagePresentation.ClosePicker(uriCommandGeneration,nextId);
            main.post(()->{
                if(request.consume(uriCommandGeneration,nextId)&&canPickAfterClose())pickApp();
            });
        }
    }
    private boolean canPickAfterClose(){
        return started&&!restoring&&!railPresentationBlocked()&&!stageBackgroundPrepared&&!stageSurfacesParked
                &&!isFinishing()&&!isDestroyed()&&!externalPicker&&service!=null
                &&gestureApp==null&&peekPendingUriCommand()==null
                &&pendingUriLookup!=uriCommandGeneration&&pendingCombinationActivations==0
                &&(activeDialog==null||!activeDialog.isShowing())
                &&StagePresentation.needsPickerAfterClose(workspaceMode(),windows.size(),
                        oneStepMode()&&oneStepController!=null&&oneStepController.canPickEmptySlot());
    }
    private AppWindow byId(int id){for(AppWindow w:windows)if(w.id==id)return w;return null;}
    private AppPanel externalAppPicker(){
        return appPanel!=null&&appPanel.inHost()&&appPanel.isShowing()?appPanel:null;
    }
    private void openDesktopShortcut(AppTarget app){
        if(desktopMode()&&!ending&&!paused&&!switchingDefinition)addApp(app.component,app.userId,null);
    }
    private void showShortcutPicker(AppPanel panel){
        if(!desktopMode()||ending||paused||switchingDefinition||activeDialog!=null)return;
        dismissDockInteraction();
        setFloatingControlsVisible(false);
        appPanel=panel;
        showAppPanel(panel,false);
    }
    private void pickApp(){pickApp(null);}
    private void pickApp(String targetCardId){pickApp(targetCardId,null,null,-1);}
    private void pickApp(String targetCardId,AppWindow replaceTarget){pickApp(targetCardId,replaceTarget,null,-1);}
    private void pickApp(String targetCardId,AppWindow replaceTarget,String hyperInsertAfterId){
        pickApp(targetCardId,replaceTarget,hyperInsertAfterId,-1);
    }
    private void pickApp(String targetCardId,AppWindow replaceTarget,String hyperInsertAfterId,int targetSlot){
        if(ending)return;if(appPanel!=null&&appPanel.isShowing())return;
        if(externalStageActive()&&activeDialog!=null&&activeDialog.isShowing())activeDialog.dismiss();
        if(splitDivider!=null)splitDivider.cancel();
        dismissDockInteraction();
        setParallelControlsVisible(false);
        cancelParallelSelection();
        appPanel=new AppPanel(this,new AppPanel.Host(){
            public List<AppPanel.Item> selected(){
                List<AppPanel.Item> result=new ArrayList<>();
                for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i)
                    result.add(new AppPanel.Item(w.id,w.component,w.name+(slots.card(w.id).apps.size()>1?" · 组合":""),floatingControlsMode()?w==inputTarget():i==0,w.ready,w.failed,i,slots.size(),w.userId));
                return result;
            }
            public void add(String component){add(component,0);}
            public void add(String component,int userId){
                if(replaceTarget!=null)replaceAppWindow(replaceTarget,new AppTarget(component,userId));
                else if(hyperInsertAfterId!=null&&hyperMode())addAppAfterHyperWindow(component,userId,hyperInsertAfterId);
                else if(targetSlot>=0&&parallelMode())addAppForParallelSlot(component,userId,targetSlot);
                else if(targetSlot>=0&&openCanvasMode())addAppForOpenCanvasSlot(component,userId,targetSlot);
                else addApp(component,userId,targetCardId);
            }
            public boolean supportsClones(){return true;}
            public void remove(int id){AppWindow w=byId(id);if(w!=null)StageActivity.this.remove(w);}
            public void move(int id,int delta){if(slots.moveSide(id,delta)){arrange(true);changed();}}
            public void select(int id){
                AppWindow w=byId(id);
                if(w==null)return;
                if(hyperInsertAfterId!=null&&hyperMode())selectAfterHyperWindow(w,hyperInsertAfterId);
                else if(targetSlot>=0&&parallelMode())selectForParallelSlot(w,targetSlot);
                else if(targetSlot>=0&&openCanvasMode())selectOpenCanvasWindowToSlot(w,targetSlot);
                else selectFromPicker(w,targetCardId);
            }
        }).forWorkbench(this::recentAppsForPicker)
                .withPreferences(appPickerPreferences,next->{
                    if(ending||next==null||next.equals(appPickerPreferences))return;
                    appPickerPreferences=next;
                    saveMenuPreferences();
                })
                .withSavedCombinations(savedWorkspaces,this::openCombinationFromPicker)
                .withBatchAdd(targets->addAppsBatch(targets,hyperInsertAfterId,targetSlot));
        if(replaceTarget!=null)appPanel.replacingWindow(replaceTarget.name,draft.targets());
        else if(targetCardId!=null){
            for(AppWindow w:windows)if(slots.card(w.id).id.equals(targetCardId)){appPanel.replacing(cardName(w));break;}
        }
        else if(parallelMode()&&targetSlot<0&&parallelTiles.rotationTarget()!=null){
            AppWindow target=parallelWindowForCard(parallelTiles.rotationTarget());
            if(target!=null)appPanel.replacing(cardName(target));
        }
        else if((parallelMode()&&targetSlot<0&&!parallelTiles.allPinned()&&parallelTiles.needsReplacementTarget(null))
                ||(openCanvasMode()&&openCanvas.size()==OpenCanvasSession.MAX_VISIBLE))appPanel.replacingAny();
        showAppPanel(appPanel,true);
    }
    private void showAppPanel(AppPanel panel,boolean loadCombinations){
        cancelTapRecovery();
        if(externalStageActive())externalPresenter.preparePicker(panel);
        activeDialog=panel;
        if(externalPresenter!=null)externalPresenter.syncDragPriority();
        if(loadCombinations)persistence.library(library->{
            if(ending||isFinishing()||isDestroyed())return;
            savedWorkspaces=library.saved;
            if(appPanel==panel&&panel.isShowing())panel.updateSavedCombinations(savedWorkspaces);
        },error->{});
        syncParallelEdgeGesture();
        panel.setOnDismissListener(d->{if(activeDialog==panel)activeDialog=null;if(appPanel==panel)appPanel=null;recoverAfterDialog();});
        panel.show();backGesture.watchDialog(panel);
        // A panel in the Presentation has no IME window of its own. Drop the covered app's
        // input connection even if Android is still animating its keyboard onto the phone.
        if(panel.inHost()&&imeLayer!=null&&!externalPresenter.editingCompanionText()){
            imeLayer.rebind(()->{if(!ending&&!paused&&!stopped&&activeDialog==null)focusCurrent();});
        }
        focusPicker();updateDockHold();
    }
    private void closeParallelCard(String cardId){
        for(AppWindow w:new ArrayList<>(windows)){
            WorkspaceCard card=slots.card(w.id);
            if(card!=null&&card.id.equals(cardId))remove(w);
        }
    }
    private void focusCurrent(){if(externalPicker||railPresentationBlocked())return;if(activeDialog!=null&&activeDialog.isShowing())focusPicker();else focusInputTarget();}
    private void recoverAfterDialog(){
        if(externalPresenter!=null)externalPresenter.syncDragPriority();
        if(presentation.immersive()||gestureBarHidden||localBlackoutActive())syncSystemBars();
        updateDockHold();
        syncParallelEdgeGesture();
        if(externalPresenter!=null&&externalPresenter.hasPendingDraft())focusPicker();
        else focusCurrent();
        scheduleLoads();syncRailActivity();updateSecureWindowBanner();
    }
    private void changed(){
        refreshDock();memoryGeneration++;saveState();if(appPanel!=null)appPanel.refresh();renderMemory();
        if(desktopTrayMemoryActive())refreshDesktopTrayMemory();
        if(oneStepMode()&&oneStepController!=null)oneStepController.syncWindows();
        if(presentation.immersive()||presentation.stageEnlarged()||layoutDirty)main.post(this::relayout);
        scheduleMemory(MemorySamplingPolicy.Trigger.CHANGED,false);syncRailActivity();syncTransferCatchers();
    }
    private MemorySamplingPolicy memoryPolicy(){
        boolean detail=memoryDialog!=null&&memoryDialog.isShowing();
        // StageMenu displays local ActivityManager.getMemoryInfo() directly; only invoke
        // shell-side dumpsys meminfo subprocesses when Memory Details is open (or local info fails).
        boolean summary=stageMenuDialog!=null&&stageMenuDialog.isShowing()&&systemMemoryKb()[1]<=0;
        memorySampling.update(summary,detail,stopped,ending);return memorySampling;
    }
    private void scheduleMemory(MemorySamplingPolicy.Trigger trigger,boolean changed){
        main.removeCallbacks(memoryTick);long delay=memoryPolicy().delay(trigger,changed);if(delay>=0)main.postDelayed(memoryTick,delay);
    }
    private void sampleMemory(){
        if(!memoryPolicy().active()||sampling||service==null)return;
        if(loads.busy()){scheduleMemory(MemorySamplingPolicy.Trigger.LOAD_BUSY,false);return;}sampling=true;int generation=memoryGeneration;IWorkbenchService remote=service;
        sampler.execute(()->{Bundle result;try{result=remote.liveMemory(session);}catch(Exception error){result=new Bundle();}
            Bundle received=result;main.post(()->{sampling=false;memoryReport=received;renderMemory();
                scheduleMemory(MemorySamplingPolicy.Trigger.COMPLETE,generation!=memoryGeneration);});});
    }
    private static String memorySize(long kb){
        if(kb<0)return "暂不可用";
        return kb>=1024*1024?String.format(java.util.Locale.ROOT,"%.2f GB",kb/1048576d):Math.round(kb/1024d)+" MB";
    }
    private Bundle memoryUsage(){return memoryReport==null?null:memoryReport.getBundle("usage");}
    private long memoryTotal(){Bundle values=memoryUsage();if(values==null)return -1;long sum=0;boolean any=false;
        List<String> keys=new ArrayList<>();keys.add(MemorySampler.HOST);keys.add(MemorySampler.HELPER);
        for(AppWindow w:windows)keys.add(ComponentName.unflattenFromString(w.component).getPackageName());
        for(String key:keys){long value=values.getLong(key,-1);if(value>=0){sum+=value;any=true;}}
        return any?sum:-1;
    }
    private boolean memoryComplete(){Bundle values=memoryUsage();if(values==null)return false;
        if(values.getLong(MemorySampler.HOST,-1)<0||values.getLong(MemorySampler.HELPER,-1)<0)return false;
        for(AppWindow w:windows)if(values.getLong(ComponentName.unflattenFromString(w.component).getPackageName(),-1)<0)return false;
        return memoryReport.getBoolean("complete");
    }
    private long[] systemMemoryKb(){
        android.app.ActivityManager am=getSystemService(android.app.ActivityManager.class);
        if(am!=null){
            android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            if(info.totalMem>0)return new long[]{Math.max(0,info.availMem/1024),info.totalMem/1024};
        }
        if(memoryReport!=null)return new long[]{memoryReport.getLong("availableKb",-1),memoryReport.getLong("deviceKb",-1)};
        return new long[]{-1,-1};
    }
    private void renderMemory(){
        boolean menuVisible=stageMenuDialog instanceof WorkbenchDialog&&stageMenuDialog.isShowing();
        boolean detailActive=memoryPolicy().active();
        if(!menuVisible&&!detailActive)return;
        long[] systemMemory=systemMemoryKb();
        if(menuVisible)
            StageMenu.updateMemorySummary((WorkbenchDialog)stageMenuDialog,StageMenuPresentation.memorySummary(systemMemory[0],systemMemory[1],memoryReport!=null));
        if(!detailActive)return;
        long total=memoryTotal();
        if(memoryRows!=null){
            memoryRows.removeAllViews();
            addMemoryRow("系统可用 / 总内存",systemMemory[0]>=0&&systemMemory[1]>0?memorySize(systemMemory[0])+" / "+memorySize(systemMemory[1]):"暂不可用");
            addMemoryRow("工作台与已加入应用",total<0?"暂不可用":"约 "+memorySize(total));
            Bundle usage=memoryUsage();addMemoryRow("纸飞工作台",usage==null?"暂不可用":memorySize(usage.getLong(MemorySampler.HOST,-1)));
            addMemoryRow("内置服务",usage==null?"暂不可用":memorySize(usage.getLong(MemorySampler.HELPER,-1)));
            for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i)addMemoryRow(w.name+(i==0?" · 主窗":""),usage==null?"暂不可用":memorySize(usage.getLong(ComponentName.unflattenFromString(w.component).getPackageName(),-1)));
        }
        if(BuildConfig.DEBUG&&memoryReport!=null){
            org.json.JSONObject report=new org.json.JSONObject();try{report.put("totalKb",total).put("availableKb",systemMemory[0]).put("deviceKb",systemMemory[1]).put("complete",memoryComplete()).put("durationMs",memoryReport.getLong("durationMs")).put("cached",memoryReport.getBoolean("cached"));Bundle usage=memoryUsage();if(usage!=null)for(String key:usage.keySet())report.put(key,usage.getLong(key));}catch(Exception ignored){}
            getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("memory_report",report.toString()).apply();
        }
    }
    private void addMemoryRow(String name,String value){addMetricRow(memoryRows,name,value,WorkbenchUi.ACCENT);}
    private void addMetricRow(LinearLayout container,String name,String value,int valueColor){
        if(container==null)return;
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(14),dp(12),dp(14));
        TextView label=WorkbenchUi.text(this,name,14,WorkbenchUi.INK);label.setSingleLine();label.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView amount=WorkbenchUi.text(this,value,14,valueColor);amount.setFontFeatureSettings("tnum");amount.setPadding(dp(12),0,0,0);row.addView(amount);container.addView(row);
    }
    private ExecutorService powerSamplerExecutor(){
        if(ending||isDestroyed())return null;
        if(powerSampler==null)powerSampler=Executors.newSingleThreadExecutor();
        return powerSampler;
    }
    private boolean powerMonitoringActive(){
        boolean menuShowing=stageMenuDialog!=null&&stageMenuDialog.isShowing();
        boolean detailShowing=memoryDialog!=null&&memoryDialog.isShowing();
        return PowerMonitorPolicy.active(menuShowing,detailShowing,
                powerOverlayEnabled||desktopTrayPowerActive(),paused,stopped,ending);
    }
    private void stopPowerSampling(){
        powerSampleGeneration++;
        main.removeCallbacks(powerTick);
    }
    private void schedulePower(boolean immediate){
        main.removeCallbacks(powerTick);
        long delay=PowerMonitorPolicy.nextDelayMs(powerMonitoringActive(),immediate);
        if(delay>=0&&!powerSampling)main.postDelayed(powerTick,delay);
    }
    private void samplePower(){
        if(!powerMonitoringActive()||powerSampling)return;
        ExecutorService executor=powerSamplerExecutor();
        if(executor==null||executor.isShutdown())return;
        powerSampling=true;
        int generation=powerSampleGeneration;
        try{
            executor.execute(()->{
                PowerMonitorPolicy.RawSample raw=null;
                try{
                    raw=PowerSampler.sample(StageActivity.this);
                }catch(RuntimeException ignored){
                }finally{
                    PowerMonitorPolicy.RawSample sample=raw;
                    main.post(()->{
                        powerSampling=false;
                        if(ending)return;
                        boolean stale=generation!=powerSampleGeneration;
                        if(!stale){
                            powerMonitor.record(sample!=null?sample:PowerMonitorPolicy.RawSample.UNAVAILABLE);
                            renderPower();
                        }
                        schedulePower(PowerMonitorPolicy.shouldResampleImmediately(stale,powerMonitoringActive()));
                    });
                }
            });
        }catch(RuntimeException error){
            powerSampling=false;
            if(powerMonitoringActive()&&!executor.isShutdown())schedulePower(false);
        }
    }
    private void renderPower(){
        PowerMonitorPolicy.Snapshot snap=powerMonitor.latest();
        desktopPowerSummary=PowerMonitorPolicy.compactSummary(snap);
        if(powerOverlay!=null&&powerOverlayEnabled)powerOverlay.render(snap);
        if(desktopMode()&&desktopController!=null){
            int visibleCount=0;
            for(AppWindow w:windows)if(!w.removed&&desktop.visible(w.windowId))visibleCount++;
            desktopController.updateStatus(desktop.size(),visibleCount,desktopPowerSummary);
            if(desktopTrayVisible()){
                DesktopTrayPolicy.PowerBrief powerBrief=DesktopTrayPolicy.formatPower(snap);
                desktopController.updateTrayPower(powerBrief);
                if(desktopTrayPopup!=null)desktopTrayPopup.updatePower(powerBrief);
                if(desktopTrayMemoryActive())refreshDesktopTrayMemory();
            }
        }
        if(stageMenuDialog instanceof WorkbenchDialog&&stageMenuDialog.isShowing()){
            StageMenu.updatePowerSummary((WorkbenchDialog)stageMenuDialog,
                    PowerMonitorPolicy.compactSummary(snap),PowerOverlayView.textColorFor(snap));
        }
        if(powerRows!=null){
            powerRows.removeAllViews();
            addMetricRow(powerRows,"实时整机功耗",PowerMonitorPolicy.detailPowerValue(snap),
                    snap.powerState==PowerMonitorPolicy.PowerState.CHARGING?PowerOverlayView.COLOR_CHARGING:WorkbenchUi.ACCENT);
            addMetricRow(powerRows,"电池温度",PowerMonitorPolicy.detailTemperatureValue(snap),
                    PowerOverlayView.textColorFor(snap));
            if(snap.hasCurrentAndVoltage()){
                addMetricRow(powerRows,"电流 / 电压",PowerMonitorPolicy.detailElectricalValue(snap),WorkbenchUi.MUTED);
            }
        }
    }
    private void setPowerOverlayEnabled(boolean enabled,boolean announce){
        if(powerOverlayEnabled==enabled)return;
        powerOverlayEnabled=enabled;
        syncPowerOverlay();
        saveMenuPreferences();
        syncSideSecondaryAction();
        if(!powerMonitoringActive())stopPowerSampling();
        else schedulePower(true);
        scheduleDesktopTrayMemory();
        if(announce)notice(enabled?"已开启功耗浮标（可拖动）":"已关闭功耗浮标");
    }
    private void syncPowerOverlay(){
        if(powerOverlay==null)return;
        boolean visible=powerOverlayEnabled&&!ending;
        powerOverlay.setVisibility(visible?View.VISIBLE:View.GONE);
        if(visible){
            positionPowerOverlay();
            powerOverlay.render(powerMonitor.latest());
        }
    }
    private void positionPowerOverlay(){
        if(powerOverlay==null||scene==null||scene.getWidth()==0||scene.getHeight()==0)return;
        float uiDensity=getResources().getDisplayMetrics().density;
        float spatialMapW=spatialMode()&&board!=null?board.mapVisibleWidthDp():0f;
        StageChromePolicy.GlobalControl ctrl=globalControl();
        boolean rightStageBarTop=ctrl==StageChromePolicy.GlobalControl.STAGE_BAR&&style.railRight;
        float rightOccupiedDp=rightStageBarTop?railWidth()/Math.max(1f,uiDensity):0f;
        float rightInset=dp(StageChromePolicy.powerOverlayRightInsetDp(
                workspaceMode(),spatialMapW>0f,spatialMapW,rightStageBarTop,rightOccupiedDp));
        float topRailDp=workspaceMode()==WorkspaceMode.STAGE&&topRail()&&!railHidden()
                ?presentedRailBottom()/Math.max(1f,uiDensity):0f;
        float oneStepHeaderDp=oneStepMode()&&oneStepController!=null&&oneStepController.isOpen()
                ?oneStepController.layout().headerBounds().height()/Math.max(1f,uiDensity):0f;
        float top=dp(StageChromePolicy.powerOverlayTopInsetDp(workspaceMode(),topRailDp,oneStepHeaderDp,presentation.immersive()));
        if(presentation.immersive()){
            WindowInsets insets=scene.getRootWindowInsets();
            if(insets!=null){
                int cutoutTop=WindowCompat.displayCutoutInsetsIgnoringVisibility(insets).top;
                if(cutoutTop>0)top=Math.max(top,cutoutTop+dp(4));
            }
        }
        float safeRight=Math.max(dp(16),scene.getWidth()-rightInset);
        powerOverlay.setSafeBounds(dp(8),top,safeRight,scene.getHeight()-dp(8));
    }
    private void showMemory(){
        showMemory(null,null);
    }
    private void showMemory(View anchor,Runnable onBack){
        if(ending)return;WorkbenchDialog dialog=new WorkbenchDialog(this,"内存与功耗",null,480).panelSurface();
        if(anchor!=null)dialog.anchoredTo(anchor);
        if(onBack!=null)dialog.backAction("主菜单",onBack);
        powerRows=WorkbenchUi.column(dialog.getContext());dialog.body.addView(powerRows);
        LinearLayout overlayGroup=dialog.settingsGroup("右上角功耗浮标","屏幕右上角");
        dialog.switchRowLive(overlayGroup,WorkbenchIcon.Kind.LIVE,"常驻功耗浮标",
                "可拖动查看功耗与温度",powerOverlayEnabled,false,
                isChecked->setPowerOverlayEnabled(isChecked,false));
        dialog.divider();
        memoryRows=WorkbenchUi.column(dialog.getContext());dialog.body.addView(memoryRows);dialog.divider();
        TextView note=WorkbenchUi.text(dialog.getContext(),"功耗为整机电池端估算（含屏幕与系统），受机型电流精度及充放电状态影响；按需低频采样，关闭后不占后台。内存按进程 PSS 估计，包含应用原有内存。",12,WorkbenchUi.MUTED_READABLE);note.setPadding(dp(12),0,dp(12),dp(8));note.setLineSpacing(0f,1.2f);dialog.body.addView(note);
        memoryDialog=dialog;showWorkbenchDialog(dialog);renderMemory();renderPower();scheduleMemory(MemorySamplingPolicy.Trigger.OPEN,false);schedulePower(true);
    }
    private ColdCardFrames.Key frameKey(AppWindow w){
        return new ColdCardFrames.Key(draft.snapshot().id,slots.card(w.id).id,
                new AppTarget(w.windowId,w.component,w.userId));
    }
    private void discardProtectedFrames(AppWindow w){
        ColdCardFrames.cache.forgetPackage(w.userId,w.packageName);
        for(AppWindow member:windows){
            if(member.userId==w.userId&&member.packageName.equals(w.packageName))member.cover.preview(null);
        }
    }
    private void discardExitFrame(AppWindow w){
        w.cancelColdHandoff();
        w.cover.preview(null);
        if(slots.card(w.id)!=null)ColdCardFrames.cache.forget(frameKey(w));
    }
    private void retainExitFrames(){
        if(draft==null||workspaceMode()!=WorkspaceMode.STAGE||worker.isShutdown())return;
        int remaining=ColdCardFrames.LIMIT;
        for(AppWindow w:windows){
            if(!w.ready||w.removed||w.closing||slots.card(w.id)==null)continue;
            ColdCardFrames.Key key=frameKey(w);
            ColdCardFrames.cache.forget(key);
            if(w.failed||w.frames==0||w.returningToSystem||remaining==0||w.secureWindow.previewTicket()<0)continue;
            ColdCardFrames.Frame retained=w.railPreview==null?null:w.railPreview.retainedFrame();
            if(retained==null&&(w.activeSurface==null||w.activityPaused))continue;
            remaining--;
            ColdCardFrames.capture(key,retained,w.activeSurface,w.canvasWidth,w.canvasHeight,w.secureWindow,worker,main);
        }
    }
    private void leave(){leave(null);}
    private void leave(Runnable afterClose){
        if(ending)return;
        if(!stageReclaimPending&&!stageSurfacesParked)retainExitFrames();
        ending=true;syncTouchLayer();release(afterClose);
        if(afterClose==null)finish();
    }
    private volatile boolean legacyCloseDisconnected;
    private boolean localHandoffPending;
    private android.view.ViewTreeObserver.OnPreDrawListener pictureExitFrame;
    private void retainPictureExitFrame(){
        if(scene==null||paused||stopped||externalStageActive()||!scene.isAttachedToWindow())return;
        for(AppWindow w:windows){
            if(!w.pictureRestoreAvailable||!w.ready||w.activityPaused||w.removed||!w.isShown()
                    ||SecureWindowPolicy.isProtected(w.secureWindow.kind()))continue;
            // A PiP video surface can clear one frame before the virtual display detaches.
            // Keep the already composed host buffer for the exit transition. No readback.
            long start=SystemClock.uptimeMillis();
            pictureExitFrame=()->{
                if(StagePresentation.retainExitFrame(ending,stopped,isChangingConfigurations(),
                        SystemClock.uptimeMillis()-start))return false;
                releasePictureExitFrame();
                return true;
            };
            scene.getViewTreeObserver().addOnPreDrawListener(pictureExitFrame);
            return;
        }
    }
    private void releasePictureExitFrame(){
        if(pictureExitFrame==null)return;
        scene.getViewTreeObserver().removeOnPreDrawListener(pictureExitFrame);
        pictureExitFrame=null;
    }
    private void returnHome(){
        beforeLocalSceneDetach(this::returnHomeAfterHandoff);
    }
    private void beforeLocalSceneDetach(Runnable done){
        if(ending||localHandoffPending)return;
        if(started&&!paused&&!stopped&&!externalStageActive()&&anyDisplayMirrorActive){
            // Fill the SurfaceView holes before stopping the outgoing displays or
            // reparenting the scene onto a different screen.
            LiveDisplayMirror first=null;
            for(AppWindow w:windows){
                if(w.mirror==null||!w.mirror.isActive())continue;
                if(first==null)first=w.mirror;
                else w.mirror.handOffToTexture();
            }
            if(first!=null){
                localHandoffPending=true;
                first.beforeMove(()->{
                    localHandoffPending=false;
                    if(!ending&&!isDestroyed()&&!isFinishing()&&!paused&&!stopped)done.run();
                });
                return;
            }
        }
        done.run();
    }
    private void returnHomeAfterHandoff(){
        legacyCloseDisconnected=false;
        Intent home=new Intent(this,MainActivity.class).putExtra(MainActivity.EXTRA_SHOW_HOME,true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // Before first launch there is no member task to hand back. A stalled
        // helper must not delay navigation. release() still closes our token.
        if(!started&&windows.isEmpty()){
            startActivity(home);
            leave();
            return;
        }
        // Keep the client alive in every layout until the service confirms handoff.
        // A failed close needs its original views and session to recover safely.
        if(!PlatformCapabilities.supportsWindowTransactions(android.os.Build.VERSION.SDK_INT)){
            leave(()->completeLegacyReturnHome(home,0));
            return;
        }
        retainPictureExitFrame();
        leave(()->main.post(()->{
            if(isDestroyed()||isFinishing())return;
            if(!paused&&!stopped)startActivity(home);
            finish();
        }));
    }
    private void completeLegacyReturnHome(Intent home,int attempts){
        main.post(()->{
            if(isDestroyed())return;
            if(legacyCloseDisconnected
                    || PlatformCapabilities.shouldLaunchHomeAfterLegacyClose(true,!paused&&!stopped)){
                try{startActivity(home);}catch(RuntimeException ignored){}
                finish();
                return;
            }
            if(attempts<80){
                main.postDelayed(()->completeLegacyReturnHome(home,attempts+1),25);
            }else{
                finish();
            }
        });
    }
    private void returnHomeFailed(IWorkbenchService remote,LiveStageCleanup.SessionOwnership ownership,String result){
        main.post(()->{
            if(isDestroyed())return;
            ending=false;
            releasePictureExitFrame();
            LiveStageCleanup.SessionOwnership effective=remote!=service
                    ?LiveStageCleanup.SessionOwnership.sessionEnded()
                    :ownership;
            recoverAfterFailedClose(effective);
            if(!paused&&!stopped)resumeStageUi(false);else syncTouchLayer();
            if(!paused&&!stopped)Toast.makeText(this,LiveStageCleanup.PINNED_TASK_BLOCKED.equals(result)
                    ?LiveStageCleanup.PINNED_TASK_BLOCKED:"无法安全交还应用任务，请重试",Toast.LENGTH_LONG).show();
        });
    }
    private LiveStageCleanup.SessionOwnership verifySessionOwnership(IWorkbenchService remote){
        if(remote==null)return LiveStageCleanup.SessionOwnership.sessionEnded();
        try{
            Bundle state=remote.liveStageWindows(session);
            if(state==null)return LiveStageCleanup.SessionOwnership.unverified();
            return LiveStageCleanup.SessionOwnership.fromServiceReply(
                    state.containsKey("sessionActive"),
                    state.getBoolean("sessionActive",false),
                    state.getStringArray("windowIds"),
                    state.getIntArray("displayIds"));
        }catch(Exception|LinkageError error){
            android.util.Log.w("WorkbenchScene","Unable to verify live window ownership after failed close",error);
            return LiveStageCleanup.SessionOwnership.unverified();
        }
    }
    private void resetWindowLiveStateAfterCloseFailure(AppWindow w,int pendingCloseDisplay,boolean failed){
        if(failed)discardExitFrame(w);
        int oldDisplay=w.display;
        w.finishTouch();
        if(oldDisplay>=0){
            railActivity.forget(oldDisplay);
            stageSurfaceFailures.remove(oldDisplay);
        }
        w.setLiveDisplay(-1);
        if(miniProgramDisplay==oldDisplay&&oldDisplay>=0)syncAppRequestedOrientation();
        syncPlayerBrightness();
        w.pendingCloseDisplay=pendingCloseDisplay;
        w.ready=false;
        w.requested=false;
        w.failed=failed;
        w.retrying=false;
        w.launchAuthorized=false;
        w.load=null;
        w.resetFrameCount();
        w.lastFrameTimestampNanos=0L;
        w.minValidFrameNanos=0L;
        w.postReclaimPending=false;
        w.postReclaimFrameAfterNanos=0L;
        w.sawDeferredZeroTimestampFrame=false;
        w.backingProtectionGeneration++;
        w.activityPaused=false;
        w.pauseFrameGate.reset();
        w.pauseEscapeGuard.onResumedOrReset();
        w.resetWakeState();
        w.wakeCoverShown=false;
        w.frameTimedOut=false;
        w.emptyReleaseOnly=false;
        w.clearRailFrame();
        w.pendingPhysicalReturn=false;
        w.clearFullscreenPreview();
        if(w.inputResize!=null)w.inputResize.obsolete=true;
        w.canvasRevision++;
        w.canvasCommits.clear();
        w.directRotation.clear();
        w.requestedCanvas=null;
        w.inputResize=null;
        w.bufferEdge=0;
        w.canvasStale=false;
        w.railRotationPending=false;
        w.imeResize.clear();
        w.fullscreenCanvasFailed=false;
        w.reflowAfterOpen=false;
        w.portraitLayout.reset();
        w.portraitSourceValid=false;
        w.portraitImeKnown=false;
        w.portraitImeVisible=false;
        w.portraitProbedAt=0;
        canvasBudget.release(w.id);
        w.qualityChosen=false;
        w.plannedBufferEdge=0;
        if(parallelFocus==w)parallelFocus=null;
        selection.cancel(w.id);
        w.sizeRenderTarget();
        w.syncTextureOpacity();
    }
    private void reconnectReleasedWindow(AppWindow w){
        resetWindowLiveStateAfterCloseFailure(w,-1,false);
        boolean autoLoad=w.available&&shouldAutoLoad(w);
        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(w.available,autoLoad));
        if(!w.available)w.failed=true;
        else if(autoLoad)ensureWindowLoading(w,slots.primaryCard(w.id));
        w.syncTextureOpacity();
    }
    private void recoverAfterFailedClose(LiveStageCleanup.SessionOwnership ownership){
        focusGate.invalidate();
        railActivity.invalidate();
        railActivityFailed=false;
        // The service can keep a window whose resize reply arrived while ending.
        // Invalidate the old batch before clearing any view that can re-enable input.
        ++canvasGeneration;
        resizing=false;
        // A preview cancelled before dispatch leaves only the layout request behind.
        boolean pendingStageLayout=layoutDirty&&workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive();
        boolean resetAny=false;
        for(AppWindow w:windows){
            LiveStageCleanup.ClientWindowState state=new LiveStageCleanup.ClientWindowState(
                    w.windowId,w.display,w.pendingCloseDisplay,w.ready,w.requested,w.failed,
                    w.load!=null,w.activeSurface!=null,w.available,w.removed||w.closing);
            LiveStageCleanup.WindowRecovery recovery=LiveStageCleanup.planWindowRecovery(state,ownership);
            boolean interrupted=w.canvasCommits.cancelForRecovery(w.requestedCanvas!=null,
                    w.inputResize!=null||w.fullscreenPreview!=null||w.resizeVeilUpdate!=null);
            if(interrupted){
                if(w.inputResize!=null)w.inputResize.obsolete=true;
                w.canvasRevision++;
                w.directRotation.clear();
                w.inputResize=null;
                w.requestedCanvas=null;
                w.clearFullscreenPreview();
                w.clearResizeVeil(null);
            }
            if(recovery.needsCanvasReplan(interrupted,pendingStageLayout)){
                if(interrupted)w.sizeRenderTarget();
                replanAfterClose=true;
            }
            switch(recovery.action){
                case IGNORE:
                    break;
                case KEEP_READY:
                    w.load=null;
                    w.pendingCloseDisplay=-1;
                    w.activityPaused=false;
                    w.pauseEscapeGuard.onResumedOrReset();
                    w.clearRailFrame();
                    stageSurfaceFailures.remove(w.display);
                    break;
                case KEEP_EXISTING_UNREADY:
                    if(w.display>=0&&w.display!=recovery.serverDisplayId){
                        railActivity.forget(w.display);
                        stageSurfaceFailures.remove(w.display);
                    }
                    w.setLiveDisplay(recovery.serverDisplayId);
                    w.pendingCloseDisplay=-1;
                    w.requested=true;
                    w.ready=false;
                    w.load=null;
                    w.activityPaused=false;
                    w.pauseEscapeGuard.onResumedOrReset();
                    w.clearRailFrame();
                    stageSurfaceFailures.remove(recovery.serverDisplayId);
                    if(!w.failed&&shouldAutoLoad(w)){
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(w.available,true));
                        ensureWindowLoading(w,slots.primaryCard(w.id));
                    }else if(!w.failed){
                        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(w.available,false));
                    }else if(w.cover.getVisibility()!=View.VISIBLE){
                        w.cover.showStatus("连接中断 · 点按重试");
                    }
                    w.syncTextureOpacity();
                    break;
                case RESET_RELEASED:
                    resetAny=true;
                    reconnectReleasedWindow(w);
                    break;
                case RESET_SESSION_ENDED:
                    resetAny=true;
                    resetWindowLiveStateAfterCloseFailure(w,-1,true);
                    w.cover.showStatus(w.available?"连接状态已变化 · 点按重试":RailLazyLoadPolicy.waitingStatus(false,false));
                    w.syncTextureOpacity();
                    break;
                case MARK_UNVERIFIED_RETRY:
                    resetAny=true;
                    resetWindowLiveStateAfterCloseFailure(w,recovery.pendingCloseDisplayId,true);
                    w.cover.showStatus(w.available?"窗口状态未确认 · 点按重试":RailLazyLoadPolicy.waitingStatus(false,false));
                    w.syncTextureOpacity();
                    break;
                case KEEP_UNOPENED:
                    w.load=null;
                    if(!w.failed&&LiveStageCleanup.shouldAutoLoadUnopened(ownership)&&shouldAutoLoad(w)){
                        ensureWindowLoading(w,slots.primaryCard(w.id));
                    }
                    break;
            }
        }
        if(resetAny)finishSplitPreview();
        updateTitle();
        refreshDock();
        // A failed handoff can leave the original session attached with no new open callback.
        if(externalPresenter!=null&&ownership!=null&&ownership.status==LiveStageCleanup.OwnershipStatus.VERIFIED_ACTIVE){
            externalPresenter.onSessionReady();
        }
    }
    // Switching focus does not necessarily change the set of windows requesting screen-on.
    private void syncFocusedScreenOn(){
        if(screenOnMode==ScreenOnMode.PRIMARY&&screenOnDisplays.length>0)syncKeepScreenOn();
    }
    private boolean hasVisibleScreenOnRequest(){
        if(switchingDefinition||screenOnDisplays.length==0)return false;
        if(screenOnMode==ScreenOnMode.PRIMARY){
            AppWindow w=inputTarget();
            return w!=null&&w.ready&&!w.removed&&!w.closing&&!w.activityPaused&&w.activeSurface!=null
                    &&ScreenOnPolicy.requested(screenOnDisplays,w.display);
        }
        for(AppWindow w:windows){
            if(!w.ready||w.removed||w.closing||w.activityPaused||w.activeSurface==null)continue;
            if(parallelMode()){
                if(parallelTile(w)<0)continue;
            }else if(hyperMode()){
                if(!isHyperWindowOnScreen(w.windowId))continue;
            }else if(desktopMode()){
                if(!desktop.visible(w.windowId))continue;
            }else if(spatialMode()){
                if(!spatial.isVisible(w.windowId)||spatial.preview())continue;
            }else if(openCanvasMode()){
                if(openCanvasSlot(w)<0||w.parallelHidden)continue;
            }else if(!slots.primaryCard(w.id)&&!oneStepVideo.owns(w.id)){
                boolean oneStep=oneStepMode()&&oneStepController!=null;
                int slotIndex=oneStep?oneStepSlot(w):-1;
                int maxSide=oneStep?oneStepController.sideSlotCount():0;
                float progress=oneStep?oneStepController.openProgress():1f;
                if(!ScreenOnPolicy.isSideWindowVisibleForScreenOn(oneStep,isWindowKeptActive(w),railHidden(),
                        iconRail(),w.clipApplied&&w.cachedClip.isEmpty(),slotIndex,maxSide,progress))continue;
            }
            if(ScreenOnPolicy.requested(screenOnDisplays,w.display))return true;
        }
        return false;
    }
    private float appliedBrightness=PlayerBrightness.SYSTEM;
    private void syncPlayerBrightness(){
        if(localBlackoutActive())return;
        AppWindow w=paused||stopped||ending||switchingDefinition||externalStageActive()?null:inputTarget();
        boolean valid=w!=null&&w.ready&&!w.removed&&!w.closing&&!w.activityPaused&&w.activeSurface!=null;
        float value=playerBrightness.retainOnly(valid?w.display:-1);
        if(value==appliedBrightness)return;
        android.view.Window window=getWindow();
        if(window==null)return;
        WindowManager.LayoutParams attributes=window.getAttributes();
        attributes.screenBrightness=value;
        window.setAttributes(attributes);
        appliedBrightness=value;
    }
    private void syncKeepScreenOn(){
        syncPlayerBrightness();
        boolean foreground=!paused&&!stopped&&!ending;
        boolean keepOn=ScreenOnPolicy.shouldKeepOn(foreground,screenOnMode,
                foreground&&((screenOnMode!=ScreenOnMode.ALWAYS&&hasVisibleScreenOnRequest())||localBlackoutActive()));
        if(keepScreenOnApplied==keepOn)return;
        android.view.Window window=getWindow();
        if(window==null)return;
        keepScreenOnApplied=keepOn;
        if(keepOn)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void release(){release(null);}
    private void release(Runnable afterClose){
        main.removeCallbacks(startupTimeout);
        if(entryStatus!=null)entryStatus.cancelTimers();
        if(externalPresenter!=null)externalPresenter.onSessionReset();
        clearNotifications();
        hyperResize.cancel();
        scrollLink.clear();
        TransferRelayHub.invalidate(transferController);
        if(transferController!=null)transferController.endSession();
        selection.clear();
        syncKeepScreenOn();
        dismissDockInteraction();
        unregisterScreenOffUnlockReceiver();
        screenOffPaused=false;screenOffCycle=null;
        main.removeCallbacks(relaxRefreshRate);
        main.removeCallbacks(portraitTick);main.removeCallbacks(checkInputStatusTask);portraitHint.hide();secureWindowBanner.hide();imeCompatBanner.hide();
        railActivity.invalidate();keyboard.release(service,session);stopAnimation();main.removeCallbacks(armRailDrag);loads.clear(android.os.SystemClock.uptimeMillis());main.removeCallbacks(loadTick);main.removeCallbacks(memoryTick);stopPowerSampling();saveState();if(persistence!=null)persistence.flushCurrent();
        if(sceneDiagnostics!=null)sceneDiagnostics.flush();
        if(activeDialog!=null&&activeDialog.isShowing())activeDialog.dismiss();
        for(AppWindow w:windows){
            if(w.inputResize!=null)w.inputResize.obsolete=true;
            w.cancelTouch();w.resetWakeState();w.pendingPhysicalReturn=false;w.releaseMirror();
        }
        IWorkbenchService remote=service;
        if(remote!=null&&!worker.isShutdown()){
            worker.execute(()->{
                boolean closeSucceeded=false;
                String result=null;
                try{
                    result=remote.closeLiveStage(session);
                    closeSucceeded=PlatformCapabilities.isLegacyCloseComplete(result,false);
                }
                catch(android.os.RemoteException disconnected){legacyCloseDisconnected=true;closeSucceeded=true;}
                catch(Exception ignored){}
                if(afterClose!=null){
                    if(closeSucceeded)afterClose.run();
                    else returnHomeFailed(remote,verifySessionOwnership(remote),result);
                }
            });
        }else if(afterClose!=null){
            afterClose.run();
        }
    }
    private void syncAllTextureOpacity(){
        for(AppWindow w:windows)w.syncTextureOpacity();
        syncDisplayMirrors();
    }
    private boolean isDisplayMirrorHostAvailable(){
        // The mode menu updates touch controls before the new pane geometry exists.
        // Never fetch a new corner radius for the previous layout during that pass.
        if(layoutDirty&&(hyperMode()||openCanvasMode()||presentedOpenCanvas!=null||parallelLayoutChanged))return false;
        return started&&!paused&&!stopped&&!ending&&!switchingDefinition&&!restoring&&!externalPicker
                &&!fullscreenMotion.active()&&!dockDragging&&movingWindow==null
                &&(ribbon==null||!hyperLift.active()&&!ribbon.moving())&&(canvasController==null||!canvasController.peekDragging())
                &&(canvasController==null||!canvasController.pinching())
                &&(openCanvasOverlay==null||!openCanvasOverlay.isPickingSlot()
                        &&!openCanvasOverlay.isDividerDragging()&&!openCanvasOverlay.isGrabberDragging())
                // A Dock refresh can arrive between a change of focus and the new layout.
                &&(!openCanvasMode()||canvasController!=null&&presentedOpenCanvas==canvasController.layout())
                &&(transferController==null||!transferController.isActiveOverlay())
                &&(oneStepController==null||!oneStepMode()||oneStepController.openProgress()==0f||oneStepController.openProgress()==1f)
                &&parallelDragWindow==null
                &&!desktop.moving()
                &&(!desktopMode()||desktopController==null||!desktopController.hasActiveVeil())
                &&!stageBackgroundPrepared&&!stageSurfacesParked;
    }
    private boolean hasCardMotion(){
        return animating||frameMoving||lastFrameNanos!=0
                ||LiveMirrorPolicy.railInMotion(trackingRail,railDragArmed,railGesture.axis);
    }
    private boolean isDisplayMirrorResizing(){
        return resizing||canvasSettling()||(splitDivider!=null&&splitDivider.resizing())||parallelResizeAxis!=null;
    }
    private boolean isDisplayMirrorHostSettled(){
        return isDisplayMirrorHostAvailable()&&!hasCardMotion()&&!isDisplayMirrorResizing();
    }
    // Dialogs and scrims draw above the SurfaceView. Only a backdrop already recording
    // the TextureView needs to defer a new mirror until that backdrop closes.
    private boolean usesTextureBackdrop(){
        return backdropHost!=null&&backdropHost.scene.isFolderBackdropActive();
    }
    private boolean isFlatNonOverlappingWindow(AppWindow w){
        if(w==null||spatialMode())return false;
        if(desktopMode())return desktop.isMirrorEligible(desktop.get(w.windowId));
        if(parallelMode())return !w.parallelHidden&&w!=parallelDragWindow;
        if(hyperMode())return isHyperWindowOnScreen(w.windowId)&&!ribbon.layout(false).isPartiallyOffScreen(w.windowId);
        if(openCanvasMode()){
            if(openCanvas.isOverview()||w.parallelHidden)return false;
            int slot=openCanvasSlot(w);
            if(slot<0)return false;
            OpenCanvasLayout oc=canvasController.layout();
            return !oc.isPeeking(slot)&&!oc.isThumbnail(slot);
        }
        WorkspaceCard card=slots==null?null:slots.card(w.id);
        return card!=null&&slots.primaryCard(w.id)&&!card.effectiveFreeform();
    }
    private boolean isDisplayMirrorEligible(AppWindow w){
        if(w==null||!mirrorDisplaySupported||android.os.Build.VERSION.SDK_INT<LiveMirrorPolicy.MIN_SDK)return false;
        if(w==editingSlice||w.region!=null||w.returningToSystem)return false;
        if(!LiveMirrorPolicy.supportsCornerClipping(w.bottomOnlyOutline(),mirrorCornerRadius(w)))return false;
        boolean flatNonOverlapping=isFlatNonOverlappingWindow(w);
        boolean coverVisible=w.cover!=null&&w.cover.getVisibility()==View.VISIBLE;
        boolean hasOverlayPreview=w.railPreview!=null||w.fullscreenPreview!=null||w.resizeVeilUpdate!=null;
        boolean pendingResize=w.requestedCanvas!=null||w.inputResize!=null;
        boolean windowInteractive=!w.removed&&!w.closing&&!w.failed&&!w.activityPaused&&!railNeedsResume(w);
        LiveMirrorPolicy.Inputs inputs=new LiveMirrorPolicy.Inputs(
                android.os.Build.VERSION.SDK_INT,
                mirrorDisplaySupported,
                w.display,
                w.ready&&w.frames>0,
                windowInteractive,
                coverVisible,
                hasOverlayPreview,
                pendingResize,
                stageSurfaceBlocksInput(w)||w.postReclaimPending||w.wakeGate.pending()||w.coldHandoff!=null||w.desktopRebinding||w.desktopMirrorRefreshing,
                isDisplayMirrorHostSettled(),
                usesTextureBackdrop(),
                flatNonOverlapping,
                w.cropApplied,
                w.clipApplied,
                (float)w.tilt.value,
                w.getAlpha(),
                w.canvasWidth,
                w.canvasHeight,
                w.getScaleX(),
                w.getScaleY(),
                w.effectiveCornerRadiusPx());
        return LiveMirrorPolicy.shouldMirror(inputs);
    }
    private void deactivateAllDisplayMirrors(){
        if(!anyDisplayMirrorActive)return;
        if(backdropHost!=null)backdropHost.scene.setRailOverMirror(false);
        anyDisplayMirrorActive=false;
        for(AppWindow w:windows)w.deactivateMirror();
    }
    private void releaseAllDisplayMirrors(){
        anyDisplayMirrorActive=false;
        for(AppWindow w:windows)w.releaseMirror();
    }
    // Removing a SurfaceView can expose wallpaper for a frame before TextureView takes
    // over. During motion only retain existing attachments, never fetch or insert one.
    private boolean canRetainPrimaryMirrors(){
        return isDisplayMirrorHostAvailable()&&!floatingControlsMode()&&!usesTextureBackdrop()
                &&!resizing&&splitPreview==null
                &&(splitDivider==null||!splitDivider.resizing());
    }
    private boolean stationaryPrimaryMirror(AppWindow w){
        return w.mirror!=null&&w.mirror.isAttachedTo(w.display,w.canvasWidth,w.canvasHeight)
                &&!w.removed&&!w.closing&&!w.failed&&w.ready&&!w.activityPaused&&!w.railDragging
                &&w.requestedCanvas==null&&w.inputResize==null&&w.fullscreenPreview==null&&w.railPreview==null&&w.resizeVeilUpdate==null
                &&w!=editingSlice&&w.region==null&&!w.returningToSystem
                &&!w.cropApplied&&!w.clipApplied&&w.getAlpha()==1f&&w.cover.getVisibility()!=View.VISIBLE
                &&!stageSurfaceBlocksInput(w)&&!w.postReclaimPending&&!w.wakeGate.pending()
                &&isFlatNonOverlappingWindow(w)&&!railNeedsResume(w)
                &&LiveMirrorPolicy.stationaryPose(w.x,w.y,w.width,w.height,w.tilt,w.sweep,w.sweepY);
    }
    private void retainStationaryPrimaryMirrors(){
        if(!anyDisplayMirrorActive)return;
        if(!canRetainPrimaryMirrors()){deactivateAllDisplayMirrors();return;}
        anyDisplayMirrorActive=false;
        for(int i=0;i<windows.size();i++){
            AppWindow w=windows.get(i);
            if(w.mirror==null||!w.mirror.isEngaged())continue;
            if(w.mirror.awaitingMove()){anyDisplayMirrorActive=true;continue;}
            if(stationaryPrimaryMirror(w))anyDisplayMirrorActive=true;
            // Swapping split panes moves both mirrors. Cover their SurfaceView holes
            // with the next texture frame before retiring either mirror.
            else if(workspaceMode()==WorkspaceMode.STAGE&&slots.primaryCard(w.id)
                    &&slots.card(w.id).apps.size()>1&&(w.x.moving()||w.y.moving())
                    &&!w.closing&&!w.removed)
                w.mirror.handOffToTexture();
            else w.deactivateMirror();
        }
    }
    // canvasSettling() blocks the entire ribbon. When the last preview
    // clears, earlier panes also need a chance to reattach their mirrors.
    private boolean restoreRibbonMirrorsAfterResize(){
        if(!hyperMode()||resizing||canvasSettling())return false;
        syncDisplayMirrors();
        return true;
    }
    private void syncDisplayMirrors(){
        if(!mirrorDisplaySupported||android.os.Build.VERSION.SDK_INT<LiveMirrorPolicy.MIN_SDK){
            deactivateAllDisplayMirrors();
            return;
        }
        if(hasCardMotion()){
            retainStationaryPrimaryMirrors();
            return;
        }
        if(!isDisplayMirrorHostAvailable()||usesTextureBackdrop()){
            deactivateAllDisplayMirrors();
            return;
        }
        boolean anyActive=false;
        for(AppWindow w:windows){
            syncDisplayMirror(w);
            if(w.mirror!=null&&w.mirror.isEngaged())anyActive=true;
        }
        anyDisplayMirrorActive=anyActive;
    }
    private void syncDisplayMirror(AppWindow w){
        if(w==null||localHandoffPending)return;
        if(w.mirror!=null&&w.mirror.awaitingMove())return;
        if(hasCardMotion()&&canRetainPrimaryMirrors()&&stationaryPrimaryMirror(w))return;
        boolean eligible=isDisplayMirrorEligible(w);
        if(!eligible){
            if(w.mirror!=null){
                if(w.display<=0||w.activityPaused||desktopMode()&&w.parallelHidden)w.mirror.releaseControl();
                else if((oneStepMode()||openCanvasMode()||parallelMode()||desktopMode()||returningFromTiles)&&w.mirror.isEngaged())w.deactivateMirror();
                else if(!isFlatNonOverlappingWindow(w))w.mirror.releaseControl();
                else if(hyperMode())w.deactivateMirror();
                else w.mirror.sync(false,w.display,w.canvasWidth,w.canvasHeight,0f,null);
            }
            return;
        }
        if(w.mirror==null){
            w.mirror=new LiveDisplayMirror(this,w,w::setTextureCovered);
            w.mirror.setScreenshotFrame(externalScreenshotFrame);
        }
        if(!w.mirror.isEngaged()&&(hyperMode()&&!externalStageActive()
                ||workspaceMode()==WorkspaceMode.STAGE||desktopMode()))
            w.mirror.keepTextureUntilAttached();
        float localRadius=mirrorCornerRadius(w);
        w.mirror.sync(true,w.display,w.canvasWidth,w.canvasHeight,localRadius,
                (displayId,radiusPx,generation)->requestDisplayMirror(w,displayId,radiusPx,generation));
        if(w.mirror.isEngaged())anyDisplayMirrorActive=true;
    }
    private float mirrorCornerRadius(AppWindow w){
        if(LiveMirrorPolicy.hostClipsCorners(hyperMode()&&!externalStageActive(),
                desktopMode(),externalStageActive(),w.getClipToOutline(),style))
            return 0f;
        return LiveMirrorPolicy.localCornerRadiusPx(w.effectiveCornerRadiusPx(),w.getScaleX(),w.getScaleY());
    }
    private void requestDisplayMirror(AppWindow w,int displayId,float localCornerRadiusPx,int generation){
        IWorkbenchService remote=service;
        if(remote==null||ending||!mirrorDisplaySupported||worker.isShutdown())return;
        worker.execute(()->{
            android.view.SurfaceControl control=null;
            boolean hardFailure=false;
            try{
                control=remote.mirrorLiveDisplay(displayId,localCornerRadiusPx,session);
            }catch(android.os.RemoteException|SecurityException|LinkageError error){
                hardFailure=true;
            }catch(RuntimeException ignored){}
            final android.view.SurfaceControl fetched=control;
            final boolean permanentFailure=hardFailure;
            main.post(()->{
                if(ending||w.removed||w.closing||w.mirror==null||service!=remote){
                    if(fetched!=null)fetched.release();
                    return;
                }
                boolean currentRequest=w.mirror.isCurrentRequest(generation);
                if(fetched==null){
                    if(currentRequest){
                        if(permanentFailure){
                            mirrorDisplaySupported=false;
                            deactivateAllDisplayMirrors();
                        }else if(w.display==displayId&&isDisplayMirrorEligible(w)){
                            if(++mirrorFailureCount>=2){
                                mirrorDisplaySupported=false;
                                deactivateAllDisplayMirrors();
                            }
                        }
                    }
                    w.mirror.onMirrorFetched(generation,displayId,localCornerRadiusPx,null,
                            false,w.canvasWidth,w.canvasHeight,localCornerRadiusPx);
                    return;
                }
                if(!currentRequest){
                    fetched.release();
                    return;
                }
                mirrorFailureCount=0;
                boolean stillEligible=w.display==displayId&&isDisplayMirrorEligible(w);
                float currentLocalRadius=mirrorCornerRadius(w);
                w.mirror.onMirrorFetched(generation,displayId,localCornerRadiusPx,fetched,
                        stillEligible,w.canvasWidth,w.canvasHeight,currentLocalRadius);
                if(w.mirror.isEngaged())anyDisplayMirrorActive=true;
            });
        });
    }
    // Translucent shortcut routing also fires a leave hint. Avoid moving minimized live
    // tasks into that system transition. A real stop still hands off immediately in onStop.
    private static final long LEAVE_GRACE_MS=100L;
    private final Runnable deferredBackgroundHandoff=()->{
        if(paused&&!stopped&&!switchingDefinition&&!isDestroyed()&&queuedUriToken==null)
            prepareBackgroundHandoff();
    };
    @Override protected void onUserLeaveHint(){
        super.onUserLeaveHint();
        if(switchingDefinition)return;
        if(suppressUserLeaveUntilUptimeMs>0L){
            long deadline=suppressUserLeaveUntilUptimeMs;
            suppressUserLeaveUntilUptimeMs=0L;
            if(SystemClock.uptimeMillis()<=deadline)return;
        }
        if(StagePresentation.deferUserLeaveHandoff(android.os.Build.VERSION.SDK_INT,
                desktopMode()&&desktop.hasMinimizedWindows())){
            main.removeCallbacks(deferredBackgroundHandoff);
            main.postDelayed(deferredBackgroundHandoff,LEAVE_GRACE_MS);
            return;
        }
        prepareBackgroundHandoff();
    }
    private void prepareBackgroundHandoff(){
        boolean parkSurfaces=StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT);
        if(StagePresentation.shouldPrepareBackgroundHandoff(ending,started,isChangingConfigurations(),
                externalPicker,stageBackgroundPrepared,parkSurfaces)&&service!=null){
            stageBackgroundPrepared=true;
            deactivateAllDisplayMirrors();
            syncAllTextureOpacity();
            snapshotStageTasks();
        }
    }
    @Override protected void onPause(){
        returnScreenOffFocus();
        main.removeCallbacks(startupTimeout);
        if(entryStatus!=null&&!ending)entryStatus.clear();
        desktopMouse.exit();
        if(externalPresenter!=null)externalPresenter.onPause();
        cancelCornerDrag();
        gestureApp=null;
        gestureWindow=null;
        cancelImeRebind();
        if(pendingNotification!=null&&!pendingNotification.onHostPaused())finishNotification(null);
        if(stageMenuDialog instanceof WorkbenchDialog)StageMenu.cancelActiveSliderPreview((WorkbenchDialog)stageMenuDialog);
        cancelStylePreview();
        discardPreparedFrame();
        for(AppWindow w:windows){w.cancelWakeProbe();w.pictureRestoreAvailable=false;}
        hyperResize.cancel();
        if(externalDisplay!=null)externalDisplay.setActive(false);
        if(board!=null)board.cancel();
        if(desktopController!=null){desktopController.cancel();desktopController.setTrayActive(false);}
        main.removeCallbacks(desktopTrayMemoryTick);
        if(desktopTrayMonitor!=null)desktopTrayMonitor.setListening(false,false);
        if(activeDialog instanceof SliceEditor)activeDialog.dismiss();
        scrollLink.clear();
        if(transferController!=null)transferController.cancel();
        if(toolbar!=null)toolbar.cancelActiveTouch();
        if(floatingHub!=null)floatingHub.cancelDrag();
        uriCommandGeneration++;uriRecents.cancel();
        clearRailSplitPreview();
        // The system lock UI can pause us before its open result arrives.
        oneStepReplacement=null;
        cancelParallelSelection();
        selection.onBackground();
        activeImeGeneration++;unregisterDefaultImeObserver();if(rotationController!=null)rotationController.onPause();if(oneStepController!=null)oneStepController.onPause();focusGate.invalidate();if(splitDivider!=null)splitDivider.cancel();cancelParallelResize();
        boolean displaced=cancelHyperDrag();
        boolean canvasDisplaced=openCanvasDragging();
        if(canvasDisplaced)openCanvasOverlay.cancelInteractions();
        cancelOpenCanvasPeek();keyboard.release(service,session);paused=true;
        // A translucent activity may pause us without stopping us. Discard
        // both the lifted pose and neighbour spring targets before it draws.
        if(!ending&&!switchingDefinition&&(canvasDisplaced||displaced&&hyperMode()))arrange(false);
        refreshRatePolicy.reset();syncHostRefreshRate(false);syncKeepScreenOn();syncTouchLayer();main.removeCallbacks(portraitTick);stopPowerSampling();portraitHint.hide();secureWindowBanner.hide();imeCompatBanner.hide();dismissDockInteraction();parallelEdgeGesture.cancel();parallelEdgeGesture.updateExclusion(false);setParallelControlsVisible(false);updateDockHold();super.onPause();}
    private void handlePendingAppLockResume(String unlockedId){
        if(ending||paused||stopped||switchingDefinition||pendingAppLockWindowId==null)return;
        String pendingId=pendingAppLockWindowId;
        if(unlockedId!=null&&!pendingId.equals(unlockedId))return;
        pendingAppLockWindowId=null;
        for(AppWindow w:windows){
            if(!pendingId.equals(w.windowId)||w.removed||w.closing)continue;
            if(unlockedId!=null){
                if(w.failed||w.display<0)retryWindow(w);
                return;
            }
            if(w.failed&&w.display<0){
                w.launchAuthorized=false;selection.cancel(w.id);
                w.cover.showStatus("需要解锁后才能打开 · 点按重试");
            }
            break;
        }
        syncRailActivity();
    }
    static StageActivity notificationHost(){
        StageActivity stage=active.get();
        return stage==null||stage.ending||stage.isFinishing()||stage.isDestroyed()?null:stage;
    }
    Target notificationTarget(String packageName,int userId){
        return notificationTargets.find(packageName,userId);
    }
    NotificationRoutes.Window notificationWindow(Target target){
        if(notificationHost()!=this||service==null||switchingDefinition||!notificationTargets.enabled().contains(target))return null;
        AppWindow match=null;
        for(AppWindow w:windows){
            if(w.removed||w.userId!=target.userId()||!w.packageName.equals(target.packageName()))continue;
            if(match!=null||w.closing||!w.available||w.failed||w.retrying||w.display<=0
                    ||w.returningToSystem||w.closeAfterOpen||w.pendingPhysicalReturn)return null;
            match=w;
        }
        return match==null?null:new NotificationRoutes.Window(match.id,match.display,match.name);
    }
    private void receiveNotificationIntent(Intent intent){
        String token=WorkbenchNotificationListener.token(intent);
        if(token==null||ending)return;
        finishNotification(null);
        NotificationRoutes.Route route=WorkbenchNotificationListener.find(token);
        if(route==null){
            WorkbenchNotificationListener.clearOrphans(this);
            notice("入口已失效，请点最新通知");
            return;
        }
        pendingNotification=new NotificationRoutes.Opening(route);
        main.postDelayed(notificationTimeout,8000);
        // onResume and the existing display-reclaim completion resume this request.
        main.post(this::openPendingNotification);
    }
    private void openPendingNotification(){
        NotificationRoutes.Opening opening=pendingNotification;
        if(opening==null||stageSurfacesParked||railPresentationBlocked()||!opening.beginSelection())return;
        if(activeDialog!=null&&activeDialog.isShowing()){
            if(notificationSettings!=null&&activeDialog==notificationSettings.dialog)activeDialog.dismiss();
            else{finishNotification("请先关闭工作台弹窗，再点通知");focusCurrent();syncRailActivity();return;}
        }
        NotificationRoutes.Route route=opening.route;
        AppWindow w=byId(route.window().id());
        WorkspaceCard card=w==null?null:slots.card(w.id);
        if(WorkbenchNotificationListener.find(route.token())!=route||!route.matches(notificationWindow(route.target()))
                ||card==null||!w.ready||stageSurfaceBlocksInput(w)){
            WorkbenchNotificationListener.discard(route);
            finishNotification("窗口或消息已变化，请点应用原通知");focusCurrent();syncRailActivity();return;
        }
        if(pendingAppLockWindowId!=null){finishNotification("请先解锁应用，再点通知");focusCurrent();syncRailActivity();return;}
        if(parallelMode()&&parallelTiles.allPinned()&&!parallelTiles.gridCardIds().contains(card.id)){
            setParallelControlsVisible(true);
            finishNotification("所有格位已固定，请先取消固定再点通知");focusCurrent();syncRailActivity();return;
        }
        WorkbenchNotificationListener.prefetch(route);
        int attempt=opening.selectionAttempt();
        select(w,()->{
            if(pendingNotification!=opening||!opening.matchesSelectionAttempt(attempt))return;
            opening.selected();
            resolveFocusedNotification(w);
        },opening,attempt);
    }
    private void onNotificationSelectionSuperseded(NotificationRoutes.Opening opening,int attempt){
        if(opening!=null&&pendingNotification==opening&&opening.matchesSelectionAttempt(attempt))
            finishNotification(null);
    }
    private void handleNotificationResumeCancelled(NotificationRoutes.Opening opening,int attempt,AppWindow w){
        if(opening==null||pendingNotification!=opening||!opening.matchesSelectionAttempt(attempt)
                ||w==null||opening.route.window().id()!=w.id)return;
        if(!ending&&!paused&&!stopped&&!switchingDefinition&&w.ready&&!w.removed&&!w.closing
                &&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)&&opening.resetSelection()){
            main.post(this::openPendingNotification);
        }else{
            finishNotification("唤醒窗口失败，请重新点通知");
            focusCurrent();
            syncRailActivity();
        }
    }
    // An out-of-band wake bypasses the usual batch that restores drag catchers.
    private void finishRailWake(AppWindow w){
        boolean wasPaused=w.activityPaused;
        w.activityPaused=false;
        w.pauseEscapeGuard.onResumedOrReset();
        if(wasPaused)syncTransferCatchers();
    }
    private void handleExternalWindowActivated(int display,String windowId,boolean resumed,long frameAfterNanos){
        if(ending||isDestroyed()||switchingDefinition||paused||stopped||display<=0||windowId==null)return;
        AppWindow target=null;
        for(AppWindow candidate:windows){
            if(candidate.display==display&&windowId.equals(candidate.windowId)
                    &&!candidate.removed&&!candidate.closing&&candidate.ready){
                target=candidate;
                break;
            }
        }
        if(target==null)return;
        if(resumed){
            long threshold=frameAfterNanos>0L?frameAfterNanos:System.nanoTime();
            railActivity.resumed(target.display);
            target.awaitRailFrame(threshold);
            target.beginWakeTransition(threshold,target.frames,target.railPreview==null);
            finishRailWake(target);
            railActivityFailed=false;
            applyFrame();
        }
        if(stageSurfaceBlocksInput(target)||pendingAppLockWindowId!=null)return;
        if(railDragArmed||trackingRail||dockDragging||movingWindow!=null
                ||(splitDivider!=null&&splitDivider.dragging())||hyperLift.active()||openCanvasDragging())return;
        if(activeDialog!=null&&activeDialog.isShowing()){
            if(notificationSettings!=null&&activeDialog==notificationSettings.dialog)activeDialog.dismiss();
            else return;
        }
        if(pendingNotification!=null&&pendingNotification.route.window().id()==target.id){
            if(resumed&&pendingNotification.resetSelection())main.post(this::openPendingNotification);
            return;
        }
        boolean alreadyActive=floatingControlsMode()
                ?inputTarget()==target
                :(slots.primaryCard(target.id)&&inputTarget()==target);
        if(alreadyActive){
            focusCurrent();
            syncRailActivity();
            return;
        }
        WorkspaceCard card=slots.card(target.id);
        if(parallelMode()&&card!=null&&parallelTiles.allPinned()&&!parallelTiles.gridCardIds().contains(card.id)){
            setParallelControlsVisible(true);
            notice("所有格位已固定，请先取消固定");
            syncRailActivity();
            return;
        }
        lastTouchUpAt=0;
        android.util.Log.i("WorkbenchScene","EXTERNAL_ACTIVATE_SELECT window="+target.windowId
                +" display="+target.display+" resumed="+resumed);
        if(resumed&&railActivityCalls==0&&!floatingControlsMode()&&!railNeedsResume(target)
                &&card!=null&&card.apps.size()==1){
            selectNow(target,null);
        }else{
            select(target);
        }
    }
    private boolean notificationFocused(AppWindow w){
        return !railPresentationBlocked()&&!stageSurfacesParked&&pendingAppLockWindowId==null
                &&(activeDialog==null||!activeDialog.isShowing())&&(!spatialMode()||!board.moving())
                &&w.ready&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)&&inputTarget()==w;
    }
    // Reached from both selection and the existing focus callback after resume or camera settling.
    private void resolveFocusedNotification(AppWindow w){
        NotificationRoutes.Opening opening=pendingNotification;
        if(!notificationFocused(w)||!opening.beginResolve(w.id,w.display))return;
        NotificationRoutes.Route route=opening.route;
        WorkbenchNotificationListener.resolve(route,action->{
            if(pendingNotification!=opening)return;
            boolean sent=false;
            if(route.matches(notificationWindow(route.target()))&&notificationFocused(w)){
                suppressUserLeaveUntilUptimeMs=SystemClock.uptimeMillis()+NOTIFICATION_USER_LEAVE_GUARD_MS;
                sent=WorkbenchNotificationListener.send(this,action,w.display);
                if(!sent)suppressUserLeaveUntilUptimeMs=0L;
            }
            finishNotification(sent?null:"未能打开消息，请在应用内查看");
        });
    }
    private void finishNotification(String error){
        main.removeCallbacks(notificationTimeout);
        NotificationRoutes.Opening previous=pendingNotification;
        pendingNotification=null;
        if(previous!=null)WorkbenchNotificationListener.cancelPrefetch(previous.route);
        if(error!=null&&!paused&&!stopped)notice(error);
    }
    private void clearNotifications(){
        finishNotification(null);
        if(active.get()==this)WorkbenchNotificationListener.clear();
    }
    @Override protected void onStart(){
        super.onStart();
        if(stopped){
            restartingFromStop=true;
            main.removeCallbacks(deferredScreenOffHandoff);
        }
    }
    @Override protected void onResume(){
        main.removeCallbacks(deferredBackgroundHandoff);
        boolean returningFromStop=stopped;
        super.onResume();paused=false;stopped=false;restartingFromStop=false;stageBackgroundPrepared=false;
        clearLauncherPin();
        if(!started&&draft!=null)connect();
        if(notificationSettings!=null)notificationSettings.refresh();
        if(presentation.immersive()||gestureBarHidden||localBlackoutActive())syncSystemBars();
        if(desktopMode()&&desktopController!=null)desktopController.setTrayActive(true);
        syncDesktopTrayMonitors();
        if(externalDisplay!=null)externalDisplay.setActive(true);
        registerDefaultImeObserver();
        unregisterScreenOffUnlockReceiver();
        refreshRatePolicy.onInteraction(SystemClock.uptimeMillis());
        syncHostRefreshRate(returningFromStop);
        if(rotationController!=null){syncScreenOrientation();syncAppRequestedOrientation();rotationController.onResume();}
        syncPowerOverlay();
        schedulePower(true);
        if(switchingDefinition){syncTouchLayer();return;}
        if(returningFromStop&&started&&!desktopMode()&&!externalStageActive()&&queuedUriToken!=null
                &&(stageSurfacesParked||stageReclaimPending)&&pendingAppLockWindowId==null){
            WorkbenchUriDispatch.Pending pending=peekPendingUriCommand();
            if(pending!=null&&pending.command.action==WorkbenchUriPolicy.Action.MODE
                    &&pending.command.mode==WorkspaceMode.PC_DESKTOP)entryStatus.awaitingDesktop();
        }
        prepareRetainedGestureLayout();
        if(stageSurfacesParked&&service!=null){
            syncAllTextureOpacity();
            restoreStageSurfaces(0);
        }else if((stageReclaimPending||pendingAppLockWindowId!=null)&&service!=null){
            syncAllTextureOpacity();
            screenOffPaused=false;
            reconcileStageTasks(0);
        }else{
            // Queue the wake before any focus/rail work. Its completion performs both once.
            boolean wakingDisplays=resumeFromScreenOffIfNeeded();
            resumeStageUi(wakingDisplays);
            syncAllTextureOpacity();
        }
        flushPendingPackageChanges();
        refreshDefaultInputMethod(true);
        if(oneStepController!=null)oneStepController.onResume();
        if(externalPresenter!=null)externalPresenter.onResume();
        syncTransferCatchers();
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode==NotificationSettingsPanel.REQUEST_POST&&notificationSettings!=null)notificationSettings.refresh();
    }
    private boolean isDeviceInteractive(){
        android.os.PowerManager pm=getSystemService(android.os.PowerManager.class);
        if(pm==null)return true;
        try{return pm.isInteractive();}catch(RuntimeException ignored){return true;}
    }
    private boolean isKeyguardLocked(){
        android.app.KeyguardManager km=getSystemService(android.app.KeyguardManager.class);
        if(km==null)return false;
        try{return km.isKeyguardLocked();}catch(RuntimeException ignored){return false;}
    }
    private void returnScreenOffFocus(){
        IWorkbenchService remote=service;
        if(remote==null||scene==null||windows.isEmpty()||externalStageActive()
                ||!StagePresentation.shouldPrepareBackgroundHandoff(ending||switchingDefinition,started,
                        isChangingConfigurations(),externalPicker,stageBackgroundPrepared,false))return;
        android.view.Display display=scene.getDisplay();
        if(display==null||!ScreenOffPolicy.shouldReturnFocus(android.os.Build.VERSION.SDK_INT,
                display.getDisplayId(),isDeviceInteractive()&&!isKeyguardLocked()))return;
        // Once onStop hides the members, keyguard can be left with a focused display
        // but no input window. Request the verified host while it is still visible.
        // This is the existing one-way focus queue. Never forward lock-screen keys.
        for(AppWindow w:windows){
            if(w.display<=0||w.removed||w.closing||w.activityPaused)continue;
            try{remote.focusLiveWindow(0,session);}
            catch(android.os.RemoteException|RuntimeException ignored){}
            return;
        }
    }
    private void pauseStageForScreenOff(){
        if(!PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT))return;
        if(screenOffPaused||service==null)return;
        screenOffPaused=true;
        registerScreenOffUnlockReceiver();
        screenOffCycle=new ScreenOffPolicy();
        reconcileScreenOffDisplays();
    }
    private int[] activeScreenOffDisplays(){
        int[] ids=new int[windows.size()];
        int count=0;
        for(AppWindow w:windows){
            if(w.display>0&&!w.removed&&!w.closing&&railActivity.needsScreenOffPause(w.display))ids[count++]=w.display;
        }
        return count==ids.length?ids:java.util.Arrays.copyOf(ids,count);
    }
    // A load, resize or resume in flight when onStop ran can publish a display afterwards.
    private void reconcileScreenOffDisplays(int... reactivated){
        if(!stopped||!screenOffPaused||service==null||ending||switchingDefinition)return;
        ScreenOffPolicy cycle=screenOffCycle;
        if(cycle==null)return;
        int[] added=cycle.newlyActive(activeScreenOffDisplays(),reactivated);
        if(added.length==0)return;
        IWorkbenchService remote=service;
        worker.execute(()->{
            if(setScreenActiveReply(remote,added,false).success)return;
            main.post(()->{
                if(!stopped||!screenOffPaused||ending||switchingDefinition||remote!=service)return;
                int[] retry=cycle.retryTargets(screenOffCycle,added,activeScreenOffDisplays());
                if(retry.length>0)worker.execute(()->retryScreenActive(remote,retry,false));
            });
        });
    }
    private ScreenOffPolicy.WakeReply setScreenActiveReply(IWorkbenchService remote,int[] displays,boolean active){
        try{
            Bundle result=remote.setLiveWindowsActive(displays,active,session);
            if(result!=null&&result.getBoolean("success")){
                boolean stateChanged=result.getBoolean("stateChanged",true);
                int[] changed=active?result.getIntArray("changedDisplays"):null;
                return new ScreenOffPolicy.WakeReply(true,stateChanged,changed,null,null);
            }
            boolean stateChanged=result!=null&&result.getBoolean("stateChanged",false);
            int[] changed=active&&result!=null?result.getIntArray("changedDisplays"):null;
            int[] empty=extractEmptyDisplays(result,displays);
            int[] missing=extractMissingDisplays(result,displays,empty);
            android.util.Log.w("WorkbenchScene","Screen visibility rejected, active="+active
                    +" displays="+java.util.Arrays.toString(displays)
                    +" detail="+(result==null?null:result.getString("detail")));
            return new ScreenOffPolicy.WakeReply(false,stateChanged,changed,empty,missing);
        }catch(Exception error){
            android.util.Log.w("WorkbenchScene","Screen visibility failed, active="+active
                    +" displays="+java.util.Arrays.toString(displays),error);
            return new ScreenOffPolicy.WakeReply(false,false,null,null,null);
        }
    }
    // One failed transaction can contain a lost display. Give each surviving member one try.
    private void retryScreenActive(IWorkbenchService remote,int[] displays,boolean active){
        for(int display:displays)setScreenActiveReply(remote,new int[]{display},active);
    }
    private static boolean containsDisplay(int[] displays,int display){
        if(displays==null)return false;
        for(int item:displays)if(item==display)return true;
        return false;
    }
    private boolean resumeFromScreenOffIfNeeded(){
        ScreenOffPolicy cycle=screenOffCycle;
        if(cycle==null)return false;
        int[] displays=cycle.beginWake(activeScreenOffDisplays(),stageSurfaceFailures);
        screenOffPaused=false;
        if(displays==null||displays.length==0){
            if(cycle.wakeInFlight())return true;
            if(!cycle.hasPendingWake()&&!cycle.hasActiveWakeBatches())screenOffCycle=null;
            return false;
        }
        if(service==null){screenOffCycle=null;return false;}
        int generation=stageSurfaceGeneration;
        IWorkbenchService remote=service;
        int[] preWakeFrames=new int[displays.length];
        for(int i=0;i<displays.length;i++){
            for(AppWindow w:windows)if(w.display==displays[i]){preWakeFrames[i]=w.frames;break;}
        }
        worker.execute(()->{
            long requestedAt=System.nanoTime();
            ScreenOffPolicy.WakeOutcome outcome=ScreenOffPolicy.wakeDisplays(displays,
                    batch->setScreenActiveReply(remote,batch,true));
            main.post(()->{
                boolean currentCycle=cycle==screenOffCycle;
                boolean accepted=currentCycle&&cycle.acceptWakeResult(displays);
                boolean latestWake=currentCycle&&cycle.finishWake(displays);
                if(currentCycle&&!cycle.hasPendingWake()&&!cycle.hasActiveWakeBatches())screenOffCycle=null;
                if(!accepted||ending||remote!=service)return;
                for(int display:outcome.restored)railActivity.resumed(display);
                for(int display:outcome.failed)railActivity.markResumeRequired(display);
                boolean foreground=!paused&&!stopped&&!switchingDefinition&&!screenOffPaused&&generation==stageSurfaceGeneration;
                if(foreground){
                    for(int wokenDisplay:outcome.woken){
                        int startFrames=0;
                        for(int i=0;i<displays.length;i++)if(displays[i]==wokenDisplay){startFrames=preWakeFrames[i];break;}
                        AppWindow wokenWindow=windowForDisplay(wokenDisplay);
                        if(wokenWindow!=null&&!wokenWindow.removed&&!wokenWindow.closing){
                            wokenWindow.beginWakeTransition(requestedAt,startFrames,false);
                        }
                    }
                }
                List<AppWindow> reopenTargets=new ArrayList<>();
                for(int display:outcome.missing){
                    if(!containsDisplay(outcome.empty,display)){
                        railActivity.markResumeRequired(display);
                        continue;
                    }
                    AppWindow emptyWindow=windowForDisplay(display);
                    if(prepareEmptyWindowForReopen(emptyWindow,display,false,"应用已结束 · 点按重试")){
                        boolean visibleTarget=railPrimary(emptyWindow)
                                ||(parallelMode()&&parallelTile(emptyWindow)>=0)
                                ||(openCanvasMode()&&openCanvasSlot(emptyWindow)>=0);
                        if(foreground&&visibleTarget)reopenTargets.add(emptyWindow);
                    }
                }
                if(outcome.failed.length>0||outcome.missing.length>0){
                    android.util.Log.w("WorkbenchScene","SCREEN_WAKE_RECOVERY restored="
                            +java.util.Arrays.toString(outcome.restored)+" woken="
                            +java.util.Arrays.toString(outcome.woken)+" empty="
                            +java.util.Arrays.toString(outcome.empty)+" missing="
                            +java.util.Arrays.toString(outcome.missing)+" failed="
                            +java.util.Arrays.toString(outcome.failed));
                }
                if(foreground){
                    for(AppWindow target:reopenTargets)retryWindow(target,railPrimary(target),false);
                }
                if(!latestWake||!foreground)return;
                if(!resumeLoadedSelection(outcome.restored.length>0?outcome.restored:null))focusCurrent();
                if(outcome.failed.length>0)railActivityFailed=false;
                syncRailActivity();
                if(pendingNotification!=null)openPendingNotification();
            });
        });
        return true;
    }
    private void registerScreenOffUnlockReceiver(){
        if(screenOffUnlockReceiver!=null)return;
        android.content.BroadcastReceiver receiver=new android.content.BroadcastReceiver(){
            @Override public void onReceive(android.content.Context context,Intent intent){
                if(!Intent.ACTION_USER_PRESENT.equals(intent==null?null:intent.getAction()))return;
                unregisterScreenOffUnlockReceiver();
                if(stopped&&!restartingFromStop&&screenOffPaused&&!ending){
                    // Wait briefly so unlocking directly back into StageActivity cancels the handoff.
                    main.removeCallbacks(deferredScreenOffHandoff);
                    main.postDelayed(deferredScreenOffHandoff,350L);
                }
            }
        };
        screenOffUnlockReceiver=receiver;
        android.content.IntentFilter filter=new android.content.IntentFilter(Intent.ACTION_USER_PRESENT);
        try{
            if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,android.content.Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(receiver,filter);
        }catch(RuntimeException ignored){
            screenOffUnlockReceiver=null;
        }
    }
    private void unregisterScreenOffUnlockReceiver(){
        main.removeCallbacks(deferredScreenOffHandoff);
        android.content.BroadcastReceiver receiver=screenOffUnlockReceiver;
        if(receiver==null)return;
        screenOffUnlockReceiver=null;
        try{unregisterReceiver(receiver);}catch(RuntimeException ignored){}
    }
    private void resumeStageUi(boolean deferFocusAndRail){
        if(paused||ending||switchingDefinition)return;
        if(retryLocalImeOnResume&&!externalStageActive())setExternalImeOnPhone(false,true,false);
        activityProbe.markActive(SystemClock.uptimeMillis());
        main.removeCallbacks(portraitTick);
        main.postDelayed(portraitTick,PORTRAIT_PROBE_INTERVAL_MS);
        updateDockHold();if(!imagePicking)externalPicker=false;
        parallelEdgeGesture.updateExclusion(parallelEdgeAvailable());
        syncKeepScreenOn();
        syncPowerOverlay();
        if(!powerSampling&&!main.hasCallbacks(powerTick))schedulePower(true);
        syncTouchLayer();
        if(started){
            boolean enteredPrimary=applyGestureEntry();
            boolean sceneStale=!externalStageActive()&&scene!=null&&scene.getWidth()>0&&scene.getHeight()>0
                    &&StageReenterPolicy.sceneChanged(lastSceneWidth,lastSceneHeight,lastSceneDensityDpi,
                            scene.getWidth(),scene.getHeight(),stageDensityDpi());
            boolean canRelayout=externalStageActive()||!deferSceneRelayout();
            if(replanAfterClose){
                replanAfterClose=false;
                layoutDirty=true;
                if(workspaceMode()==WorkspaceMode.STAGE)holdPrimaryAspect();
                boolean consumeImeCompat=pendingImeCompatResize&&canRelayout;
                if(consumeImeCompat){
                    pendingImeCompatResize=false;
                    main.removeCallbacks(flushPendingImeCompat);
                }
                applyingImeCompatResize|=consumeImeCompat;
                try{relayout(false,true);}
                finally{if(consumeImeCompat)applyingImeCompatResize=false;}
            }else if((layoutDirty||sceneStale)&&canRelayout){
                boolean consumeImeCompat=pendingImeCompatResize;
                if(consumeImeCompat){
                    pendingImeCompatResize=false;
                    main.removeCallbacks(flushPendingImeCompat);
                }
                applyingImeCompatResize|=consumeImeCompat;
                try{relayout(false);}
                finally{if(consumeImeCompat)applyingImeCompatResize=false;}
            }else if(pendingImeCompatResize&&canRelayout){
                flushPendingImeCompatResize();
                if(enteredPrimary||!animating){liveReflow=false;arrange(false);}
            }else if(enteredPrimary||!animating){liveReflow=false;arrange(false);}
            boolean openingNotification=pendingNotification!=null&&pendingNotification.isWaitingForHost()&&!deferFocusAndRail;
            if(!deferFocusAndRail&&!openingNotification&&!resumeLoadedSelection(null))main.post(this::focusCurrent);
            scheduleLoads();scheduleMemory(MemorySamplingPolicy.Trigger.OPEN,false);
            loadDockRecents();
            if(!deferFocusAndRail&&!openingNotification)syncRailActivity();
            main.post(this::consumePendingUriCommand);
            if(openingNotification)main.post(this::openPendingNotification);
        }
    }
    private void captureUriTokenFromIntent(Intent intent){
        if(intent==null)return;
        String token=intent.getStringExtra(MainActivity.EXTRA_URI_TOKEN);
        if(token==null||token.isEmpty())return;
        if(WorkbenchUriDispatch.shared().peek(token,SystemClock.uptimeMillis())!=null){
            queuedUriToken=token;
        }
    }
    private WorkbenchUriDispatch.Pending peekPendingUriCommand(){
        String token=queuedUriToken;
        if(token==null)return null;
        WorkbenchUriDispatch.Pending pending=WorkbenchUriDispatch.shared().peek(token,SystemClock.uptimeMillis());
        if(pending==null&&token.equals(queuedUriToken))queuedUriToken=null;
        return pending;
    }
    private WorkbenchUriDispatch.Pending takePendingUriCommand(){
        String token=queuedUriToken;
        if(token==null)return null;
        WorkbenchUriDispatch.Pending pending=WorkbenchUriDispatch.shared().consume(token,SystemClock.uptimeMillis());
        if(token.equals(queuedUriToken))queuedUriToken=null;
        return pending;
    }
    private void consumePendingUriCommand(){
        if(ending||paused||stopped||!started||switchingDefinition)return;
        entryStatus.clear();
        WorkbenchUriDispatch.Pending pending=takePendingUriCommand();
        if(pending==null)return;
        executeUriCommand(pending);
    }
    private void executeUriCommand(WorkbenchUriDispatch.Pending pending){
        if(ending||pending==null||pending.command==null)return;
        WorkbenchUriPolicy.Command command=pending.command;
        final int generation=++uriCommandGeneration;
        uriRecents.cancel();
        switch(command.action){
            case OPEN:
                break;
            case OPEN_CURRENT: {
                String verified=resolveLauncherComponentFromRaw(pending.resolvedComponent);
                if(verified!=null){
                    addApp(verified);
                }else if(!pending.allowDeferredCurrentLookup){
                    notice("未能确认当前应用，已返回工作台");
                }else{
                    pendingUriLookup=generation;
                    uriRecents.load(components->{
                        if(pendingUriLookup==generation)pendingUriLookup=-1;
                        if(generation!=uriCommandGeneration||ending||paused||stopped||!started||switchingDefinition||isDestroyed())return;
                        String picked=resolveLauncherComponentFromRaw(
                                WorkbenchUriPolicy.pickCurrentComponent(components,pending.referrerPackage));
                        if(picked==null){
                            notice("未检测到可带入的前台应用");
                        }else{
                            addApp(picked);
                        }
                    },message->{
                        if(pendingUriLookup==generation)pendingUriLookup=-1;
                        if(generation==uriCommandGeneration&&!ending&&!paused&&!stopped&&!isDestroyed()){
                            notice(message==null?"未能读取当前应用":message);
                        }
                    });
                }
                break;
            }
            case FULLSCREEN: {
                boolean target=command.fullscreenState==WorkbenchUriPolicy.FullscreenState.ON
                        ||(command.fullscreenState==WorkbenchUriPolicy.FullscreenState.TOGGLE&&!presentation.workspaceFullscreen());
                setFullscreen(target);
                break;
            }
            case ADD_APP:
                pickApp();
                break;
            case OPEN_APP:
                openAppByPackage(command.packageName);
                break;
            case SHELF:
                if(transferController!=null)transferController.showShelf();
                break;
            case MENU:
                windowMenu();
                break;
            case MODE:
                if(command.mode==null)showModePicker(null);
                else switchWorkspaceMode(command.mode);
                break;
            case WORKSPACE:
                if(persistence!=null){
                    final String targetId=command.workspaceId;
                    pendingUriLookup=generation;
                    persistence.library(loaded->{
                        if(pendingUriLookup==generation)pendingUriLookup=-1;
                        if(generation!=uriCommandGeneration||ending||paused||stopped||!started||switchingDefinition||isDestroyed())return;
                        boolean exists=false;
                        if(loaded!=null&&loaded.saved!=null){
                            for(WorkspaceDefinition item:loaded.saved){
                                if(item!=null&&targetId.equals(item.id)){exists=true;break;}
                            }
                        }
                        if(!exists){
                            notice("这个工作台组合已删除");
                            return;
                        }
                        activateCombination(targetId,definition->{
                            if(ending||switchingDefinition||isDestroyed())return;
                            applyDefinition(definition);
                        },message->{
                            if(!ending&&!isDestroyed()){
                                notice(message==null?"这个工作台组合已删除":message);
                            }
                        });
                    },message->{
                        if(pendingUriLookup==generation)pendingUriLookup=-1;
                        if(generation==uriCommandGeneration&&!ending&&!isDestroyed()){
                            notice(message==null?"无法读取工作台组合":message);
                        }
                    });
                }
                break;
            case HOME:
                returnHome();
                break;
        }
    }
    private String resolveLauncherComponentFromRaw(String rawComponent){
        if(rawComponent==null||rawComponent.isEmpty())return null;
        ComponentName cn=ComponentName.unflattenFromString(rawComponent);
        if(cn==null)return null;
        return resolveLauncherComponent(cn.getPackageName(),cn);
    }
    /** Resolves strictly to a public ACTION_MAIN/CATEGORY_LAUNCHER entry for packageName. */
    private String resolveLauncherComponent(String packageName,ComponentName preferred){
        if(!WorkbenchUriPolicy.isValidPackageName(packageName)
                ||TaskTerminationPolicy.isProtectedWorkbenchPackage(packageName))return null;
        PackageManager pm=getPackageManager();
        try{
            Intent query=AppLaunchEntries.launcherIntent().setPackage(packageName);
            android.content.pm.ActivityInfo fallback=null;
            for(android.content.pm.ResolveInfo ri:pm.queryIntentActivities(query,0)){
                android.content.pm.ActivityInfo info=ri.activityInfo;
                if(!AppLaunchEntries.isPublicEntry(info)||!packageName.equals(info.packageName))continue;
                if(preferred!=null&&preferred.equals(AppLaunchEntries.component(info))){
                    return AppLaunchEntries.component(info).flattenToString();
                }
                if(fallback==null)fallback=info;
            }
            if(fallback!=null)return AppLaunchEntries.component(fallback).flattenToString();
        }catch(RuntimeException ignored){}
        return null;
    }
    private void openAppByPackage(String packageName){
        String component=resolveLauncherComponent(packageName,null);
        if(component==null){
            notice("未找到可打开的应用："+packageName);
            return;
        }
        addApp(component);
    }
    private int[] openStageDisplays(){
        int count=0;
        for(AppWindow window:windows)if(window.display>0)count++;
        int[] displays=new int[count];
        int index=0;
        for(AppWindow window:windows)if(window.display>0)displays[index++]=window.display;
        return displays;
    }
    private boolean stageSurfaceBlocksInput(AppWindow window){
        return stageSurfaceResumePending||stageReclaimPending||stageReclaimRunning||(!stageSurfaceFailures.isEmpty()&&stageSurfaceFailures.contains(window.display));
    }
    private void retryStageWindow(AppWindow target,boolean explicitSelection,Runnable after,int directedTarget){
        if(stageSurfaceResumePending||stageReclaimRunning||ending||switchingDefinition||stopped||service==null)return;
        if(explicitSelection)selection.retrySurface(target.id,after,directedTarget);
        else selection.retryTouch(target.id);
        if(StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT))restoreStageSurfaces(0);
        else reconcileStageTasks(0);
    }
    private void finishStageSelection(){
        StageSelection.Request request=selection.takeDeferred();
        if(request==null)return;
        AppWindow retryTarget=byId(request.windowId);
        if(retryTarget==null||retryTarget.removed||retryTarget.closing)return;
        if(!request.retryingSurface()){
            select(retryTarget,request.after,null,0,request.directedTarget);
            return;
        }
        boolean failed=stageSurfaceFailures.remove(retryTarget.display);
        if(failed){
            railActivity.forget(retryTarget.display);
            retryTarget.activityPaused=false;retryTarget.pauseEscapeGuard.onResumedOrReset();
            retryTarget.clearRailFrame();
            retryTarget.failed=true;retryTarget.ready=false;
        }
        // A Dock or keyboard request still selects its target. A touch on a blocked
        // floating window only asks to repair the surface, even when after is null.
        if((request.explicitlySelected()&&!failed)
                ||(!floatingControlsMode()&&(!slots.primaryCard(retryTarget.id)||request.after!=null)))
            select(retryTarget,request.after,null,0,request.directedTarget);
        else if(failed)retryWindow(retryTarget,true,true);
        else focusCurrent();
    }
    private void parkStageSurfaces(){
        stageReclaimPending=false;stageReclaimRunning=false;
        if(!StagePresentation.reclaimTasksAfterStop(ending,started,isChangingConfigurations())||service==null
                ||!StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                        android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT))return;
        retainExitFrames();
        stageSurfacesParked=true;
        ++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            try{
                Bundle result=remote.setLiveStagePresented(false,session);
                if(!result.getBoolean("success"))android.util.Log.w("WorkbenchScene","Unable to park workspace surfaces");
            }catch(Exception error){android.util.Log.w("WorkbenchScene","Workspace surface park failed",error);}
        });
    }
    private void snapshotStageTasks(){
        stageReclaimRunning=false;
        if(!StagePresentation.reclaimTasksAfterStop(ending,started,isChangingConfigurations())||service==null)return;
        retainExitFrames();
        stageReclaimPending=true;
        ++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            try{remote.reconcileLiveStage(true,session);}
            catch(Exception|LinkageError error){android.util.Log.w("WorkbenchScene","Workspace task snapshot failed",error);}
        });
    }
    private void restoreStageSurfaces(int attempt){
        if(ending||switchingDefinition||stopped||service==null)return;
        stageSurfacesParked=false;stageSurfaceResumePending=true;
        int generation=++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            Bundle result;
            try{result=remote.setLiveStagePresented(true,session);
                if(result!=null&&result.getBoolean("success"))main.post(()->{if(!ending&&externalStageActive())externalPresenter.syncMouseOutput();});}
            catch(Exception error){android.util.Log.w("WorkbenchScene","Workspace surface resume failed",error);result=new Bundle();}
            Bundle reply=result==null?Bundle.EMPTY:result;
            main.post(()->{
                if(ending||stopped||generation!=stageSurfaceGeneration||remote!=service)return;
                StageReclaimPolicy.Decision decision=StageReclaimPolicy.decide(
                        reply.getBoolean("success"),reply.getBoolean("hostPending"),reply.getBoolean("physicalRootPending"),attempt,
                        reply.getIntArray("failedDisplays"),openStageDisplays());
                if(decision.retry){
                    main.postDelayed(()->{
                        if(!ending&&!stopped&&generation==stageSurfaceGeneration)restoreStageSurfaces(attempt+1);
                    },decision.retryDelayMs);
                    return;
                }
                stageSurfaceResumePending=false;
                stageSurfacesParked=decision.keepPending;
                stageSurfaceFailures.clear();
                for(int display:decision.failureDisplays)stageSurfaceFailures.add(display);
                if(StageReenterPolicy.reconcileMarksAllFailed(
                        reply.getBoolean("success"),stageSurfaceFailures.size(),reply.getBoolean("hostPending"))){
                    for(AppWindow window:windows)if(window.display>0)stageSurfaceFailures.add(window.display);
                }
                java.util.Map<Integer,Long> reclaimedAfter=new java.util.HashMap<>();
                int[] reclaimed=reply.getIntArray("reclaimedDisplays");
                long[] perDisplayAfter=reply.getLongArray("reclaimedFrameAfterNanos");
                long fallbackAfter=reply.getLong("frameAfterNanos",0L);
                if(reclaimed!=null){
                    for(int i=0;i<reclaimed.length;i++){
                        long after=(perDisplayAfter!=null&&i<perDisplayAfter.length&&perDisplayAfter[i]>0L)
                                ?perDisplayAfter[i]:fallbackAfter;
                        reclaimedAfter.put(reclaimed[i],after);
                    }
                }
                for(AppWindow window:windows){
                    if(stageSurfaceFailures.contains(window.display))window.showSurfaceFailure();
                    else{
                        Long after=reclaimedAfter.get(window.display);
                        window.markPostReclaimPending(after!=null?after:fallbackAfter);
                        window.secureWindow.onReclaimed();
                        window.showFrame();
                    }
                }
                resumeStageUi(false);
                if(!reclaimedAfter.isEmpty())scheduleImeProbe(inputTarget(),250);
                finishStageSelection();
                if(!decision.keepPending)handlePendingAppLockResume(reply.getString("appLockUnlockedWindowId"));
                syncAllTextureOpacity();
            });
        });
    }
    private void reconcileStageTasks(int attempt){
        if(ending||switchingDefinition||stopped||service==null)return;
        stageReclaimPending=false;stageReclaimRunning=true;
        int generation=++stageSurfaceGeneration;
        syncAllTextureOpacity();
        IWorkbenchService remote=service;
        worker.execute(()->{
            Bundle result;
            try{result=remote.reconcileLiveStage(false,session);}
            catch(Exception|LinkageError error){android.util.Log.w("WorkbenchScene","Workspace task reconcile failed",error);result=new Bundle();}
            Bundle reply=result==null?Bundle.EMPTY:result;
            main.post(()->{
                if(ending||stopped||generation!=stageSurfaceGeneration||remote!=service)return;
                stageReclaimRunning=false;
                applyReconciledDisplayChanges(reply);
                StageReclaimPolicy.Decision decision=StageReclaimPolicy.decide(
                        reply.getBoolean("success"),reply.getBoolean("hostPending"),reply.getBoolean("physicalRootPending"),attempt,
                        reply.getIntArray("failedDisplays"),openStageDisplays());
                stageReclaimPending=decision.keepPending;
                if(decision.retry){
                    main.postDelayed(()->{
                        if(!ending&&!stopped&&generation==stageSurfaceGeneration)reconcileStageTasks(attempt+1);
                    },decision.retryDelayMs);
                    return;
                }
                stageSurfaceFailures.clear();
                for(int display:decision.failureDisplays)stageSurfaceFailures.add(display);
                if(StageReenterPolicy.reconcileMarksAllFailed(
                        reply.getBoolean("success"),stageSurfaceFailures.size(),reply.getBoolean("hostPending"))){
                    for(AppWindow window:windows)if(window.display>0)stageSurfaceFailures.add(window.display);
                }
                java.util.Map<Integer,Long> reclaimedAfter=new java.util.HashMap<>();
                int[] reclaimed=reply.getIntArray("reclaimedDisplays");
                long[] perDisplayAfter=reply.getLongArray("reclaimedFrameAfterNanos");
                long fallbackAfter=reply.getLong("frameAfterNanos",0L);
                if(reclaimed!=null){
                    for(int i=0;i<reclaimed.length;i++){
                        long after=(perDisplayAfter!=null&&i<perDisplayAfter.length&&perDisplayAfter[i]>0L)
                                ?perDisplayAfter[i]:fallbackAfter;
                        reclaimedAfter.put(reclaimed[i],after);
                    }
                }
                for(AppWindow window:windows){
                    if(window.display<0){
                        if(window.failed)window.showSurfaceFailure();
                    }else if(stageSurfaceFailures.contains(window.display)){
                        window.showSurfaceFailure();
                    }else{
                        Long after=reclaimedAfter.get(window.display);
                        if(after!=null)window.markPostReclaimPending(after);
                        else if(window.pendingPhysicalReturn)main.post(()->settlePhysicalReturn(window));
                        window.secureWindow.onReclaimed();
                        window.showFrame();
                    }
                }
                // A handoff moved the roots off their displays. Wake only after reclaiming them.
                resumeStageUi(!decision.keepPending&&resumeFromScreenOffIfNeeded());
                if(!reclaimedAfter.isEmpty())scheduleImeProbe(inputTarget(),250);
                finishStageSelection();
                if(!decision.keepPending)handlePendingAppLockResume(reply.getString("appLockUnlockedWindowId"));
                syncAllTextureOpacity();
            });
        });
    }
    private void applyReconciledDisplayChanges(Bundle reply){
        boolean anyChanged=false;
        String[] remappedWindows=reply.getStringArray("remappedWindowIds");
        int[] remappedDisplays=reply.getIntArray("remappedDisplayIds");
        if(remappedWindows!=null&&remappedDisplays!=null){
            int count=Math.min(remappedWindows.length,remappedDisplays.length);
            for(int i=0;i<count;i++){
                AppWindow w=byWindowId(remappedWindows[i]);
                int nextDisplay=remappedDisplays[i];
                if(w==null||w.removed||w.closing||nextDisplay<=0||w.display==nextDisplay)continue;
                int oldDisplay=w.display;
                railActivity.remapDisplay(oldDisplay,nextDisplay);
                if(w.supportsPlayerBrightness&&oldDisplay>0)playerBrightness.cancel(oldDisplay);
                w.setLiveDisplay(nextDisplay);
                w.portraitImeKnown=false;w.portraitImeVisible=false;w.portraitProbedAt=0;
                anyChanged=true;
            }
        }
        String[] droppedWindows=reply.getStringArray("droppedWindowIds");
        if(droppedWindows!=null){
            for(String droppedId:droppedWindows){
                AppWindow w=byWindowId(droppedId);
                if(w==null||w.removed||w.closing)continue;
                if(w.display<0&&w.failed&&!w.requested)continue;
                int oldDisplay=w.display;
                if(oldDisplay>0){
                    railActivity.forget(oldDisplay);
                    if(w.supportsPlayerBrightness)playerBrightness.cancel(oldDisplay);
                }
                w.setLiveDisplay(-1);
                w.pendingCloseDisplay=-1;
                w.requested=false;w.ready=false;w.failed=true;
                w.activityPaused=false;w.pauseEscapeGuard.onResumedOrReset();
                canvasBudget.release(w.id);w.qualityChosen=false;w.plannedBufferEdge=0;
                w.showSurfaceFailure();
                anyChanged=true;
            }
        }
        if(anyChanged){
            focusGate.invalidate();
            syncPlayerBrightness();
            syncTransferCatchers();
        }
        if(reply.getBoolean("phoneImeFailed")&&phoneKeyboardRequested())noticePhoneImeFailure();
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(stopped&&level>=TRIM_MEMORY_COMPLETE&&!ending)leave();}
    @Override protected void onSaveInstanceState(Bundle outState){
        super.onSaveInstanceState(outState);
        if(reconnectingStage)outState.putBoolean(STATE_RECONNECTING,true);
        if(draft!=null){
            WorkspaceMode localMode=externalPresenter!=null
                    ?externalPresenter.persistedWorkspaceMode(workspaceMode())
                    :workspaceMode();
            outState.putString(STATE_SESSION_PROCESS_ID,PROCESS_SESSION_ID);
            outState.putString(STATE_SESSION_WORKSPACE_MODE,localMode.name());
        }
    }
    @Override protected void onStop(){
        releasePictureExitFrame();
        main.removeCallbacks(deferredBackgroundHandoff);
        clearLauncherPin();
        super.onStop();stopped=true;restartingFromStop=false;suppressUserLeaveUntilUptimeMs=0L;if(pendingNotification!=null)finishNotification(null);releaseAllDisplayMirrors();syncKeepScreenOn();syncTouchLayer();main.removeCallbacks(memoryTick);stopPowerSampling();
        StageReclaimPolicy.InterruptedResume interrupted=StageReclaimPolicy.interruptedOnStop(
                stageReclaimRunning,stageSurfaceResumePending);
        if(interrupted!=StageReclaimPolicy.InterruptedResume.NONE){
            ++stageSurfaceGeneration;
            stageReclaimRunning=false;
            stageSurfaceResumePending=false;
            stageSurfacesParked=interrupted==StageReclaimPolicy.InterruptedResume.SURFACES;
            stageReclaimPending=!stageSurfacesParked;
        }
        boolean parkSurfaces=StagePresentation.parkBackgroundSurfaces(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT);
        boolean interactive=isDeviceInteractive();
        boolean keyguardLocked=isKeyguardLocked();
        boolean supportsScreenOffPause=PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT);
        boolean screenOffPause=supportsScreenOffPause&&!parkSurfaces&&!switchingDefinition
                &&(StagePresentation.shouldPauseForScreenOff(ending||switchingDefinition,started,
                        isChangingConfigurations(),externalPicker,stageBackgroundPrepared,false,
                        interactive,keyguardLocked)
                    ||(!ending&&started&&!isChangingConfigurations()&&!externalPicker
                        &&screenOffPaused&&(!interactive||keyguardLocked)));
        if(!isChangingConfigurations())miniProgramDisplay=-1;
        if(rotationController!=null)rotationController.onStop(isChangingConfigurations(),screenOffPause);
        if(externalPresenter!=null)externalPresenter.onStop(!ending&&!switchingDefinition&&!externalPicker&&!isChangingConfigurations());
        if(!ending&&!switchingDefinition&&!externalPicker&&!isChangingConfigurations()){
            if(desktopController!=null)desktopController.clearVeilsImmediate();
            clearRailSplitPreview();trackingRail=false;touchedSide=null;railDismissReady=false;railDragArmed=false;railDragDirect=false;railReordering=false;railReorderChanged=false;railReorderSlot=-1;railMenuHolding=false;main.removeCallbacks(armRailDrag);
            cancelOpenCanvasPeek();
            for(AppWindow w:new ArrayList<>(windows)){w.cancelTouch();w.sweep.snap(0);w.sweepY.snap(0);w.railDragging=false;if(w.closing)remove(w);}arrange(false);stopAnimation();liveReflow=false;
            main.removeCallbacks(loadTick);saveState();
        }
        if(persistence!=null)persistence.flushCurrent();
        if(sceneDiagnostics!=null)sceneDiagnostics.flush();
        if(parkSurfaces&&!switchingDefinition)parkStageSurfaces();
        else if(screenOffPause){
            if(screenOffPaused)registerScreenOffUnlockReceiver();
            else pauseStageForScreenOff();
        }else if(StagePresentation.shouldSnapshotOnStop(ending||switchingDefinition,started,isChangingConfigurations(),
                externalPicker,stageBackgroundPrepared,false,interactive,keyguardLocked)){
            if(screenOffPaused){
                unregisterScreenOffUnlockReceiver();
                screenOffPaused=false;
            }
            snapshotStageTasks();
        }
    }
    @Override protected void onDestroy(){
        releasePictureExitFrame();
        if(entryStatus!=null)entryStatus.clear();
        main.removeCallbacks(pinFocusTimeout);
        suppressUserLeaveUntilUptimeMs=0L;
        clearNotifications();
        discardPreparedFrame();
        if(desktopController!=null)desktopController.clearVeilsImmediate();
        main.removeCallbacks(desktopTrayMemoryTick);
        if(desktopTrayMonitor!=null)desktopTrayMonitor.release();
        if(externalPresenter!=null)externalPresenter.close();
        if(externalDisplay!=null)externalDisplay.close();
        releaseAllDisplayMirrors();backgroundPickReturn=null;main.removeCallbacks(relaxRefreshRate);main.removeCallbacks(flushPendingImeCompat);main.removeCallbacks(transferEdgeScrollTick);unregisterDefaultImeObserver();unregisterScreenOffUnlockReceiver();if(rotationController!=null)rotationController.onDestroy();if(transferController!=null)transferController.destroy();if(oneStepController!=null)oneStepController.release();if(touchLayer!=null)touchLayer.close();if(imeLayer!=null)imeLayer.close();if(backGesture!=null)backGesture.close();if(active.get()==this){active.clear();WorkbenchUriDispatch.shared().cancel(queuedUriToken);queuedUriToken=null;}BridgeState.remove(bridgeListener);if(!ending)release();ending=true;uriCommandGeneration++;stopPowerSampling();worker.shutdown();sampler.shutdown();if(powerSampler!=null)powerSampler.shutdown();icons.shutdownNow();background.close();dockRecents.close();uriRecents.close();if(dockCatalog!=null)dockCatalog.close();if(packageEvents!=null)packageEvents.close();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration config){
        releasePictureExitFrame();
        desktopMouse.exit();
        if(oneStepController!=null)oneStepController.cancelVideoDrag();
        if(externalPresenter!=null)externalPresenter.cancelInput();
        cancelCornerDrag();
        discardPreparedFrame();
        if(externalStageActive()&&imeLayer!=null&&imeLayer.needsRotationRefresh(config.orientation))
            scheduleRotatedImeRefresh(inputTarget());
        if(board!=null)board.cancel();
        if(desktopController!=null)desktopController.cancel();
        if(activeDialog!=null&&(activeDialog instanceof SliceEditor||activeDialog==spatialWindowMenu
                ||activeDialog==desktopWindowMenu))activeDialog.dismiss();
        if(transferController!=null)transferController.cancel();
        if(toolbar!=null)toolbar.cancelActiveTouch();
        if(floatingHub!=null)floatingHub.cancelDrag();
        uriCommandGeneration++;uriRecents.cancel();
        deactivateAllDisplayMirrors();
        liveReflow=false;dismissDockInteraction();
        for(AppWindow w:windows){w.cancelTouch();w.pendingPhysicalReturn=false;w.directRotation.clearSpring();}
        fullscreenContentCard=null;
        if(fullscreenMotion.active()){
            scene.getViewTreeObserver().removeOnPreDrawListener(fullscreenLayout);
            fullscreenMotion.cancelLayout();
            renderFullscreenChrome();
            syncFloatingHubAndDockBounds();
            syncSystemGestureExclusion();
        }
        if(splitDivider!=null)splitDivider.cancel();
        cancelParallelResize();
        cancelHyperDrag();
        if(openCanvasOverlay!=null)openCanvasOverlay.cancelInteractions();
        cancelOpenCanvasPeek();
        parallelEdgeGesture.cancel();
        super.onConfigurationChanged(config);
        if(chromeDensityDpi!=stageDensityDpi())syncModeControllerDensities();
        refreshWindowCrops();if(rotationController!=null)rotationController.onConfigurationChanged();if(backGesture!=null)backGesture.cancel();configureFullscreenWindow();layoutDirty=true;scene.requestLayout();
    }
    private boolean stageChromeReady(){
        return StageReenterPolicy.isChromeReady(draft!=null,started,backdropHost!=null&&backdropHost.isSceneReady());
    }
    private void relayout(){relayout(liveReflow);}
    private void relayout(boolean animate){
        relayout(animate,false);
    }
    private void relayout(boolean animate,boolean externalMetrics){
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        if(ending||fullscreenMotion.waitingForLayout()||scene.getWidth()==0||scene.getHeight()==0)return;
        if(!stageChromeReady())return;
        if(started&&!externalStageActive()&&deferSceneRelayout()){layoutDirty=true;return;}
        syncPersistentDockInsets();
        if(parallelMode())syncParallelTiles();
        else if(openCanvasMode())syncOpenCanvas();
        else if(hyperMode()){
            syncHyperSession();
            if(hyperSession.restoreInputIfResized(scene.getWidth(),hyperViewportHeight(),
                    getResources().getDisplayMetrics().density,presentation.workspaceFullscreen()))layoutDirty=true;
        }
        updateStageControls();
        int sceneW=scene.getWidth(),sceneH=scene.getHeight();
        boolean workspaceFullscreen=presentation.workspaceFullscreen();
        int sceneDpi=stageDensityDpi();
        boolean sceneChanged=started&&StageReenterPolicy.sceneChanged(
                lastSceneWidth,lastSceneHeight,lastSceneDensityDpi,sceneW,sceneH,sceneDpi);
        boolean axesChanged=sceneChanged&&!applyingFullscreenLayout
                &&WindowCanvasPolicy.axesFlipped(lastSceneWidth,lastSceneHeight,sceneW,sceneH);
        boolean stageRotation=axesChanged&&!externalStageActive()&&workspaceMode()==WorkspaceMode.STAGE;
        boolean rotationResize=stageRotation||WindowCanvasPolicy.holdOneStepLayout(workspaceMode(),externalStageActive(),
                axesChanged,parallelLayoutChanged,oneStepVideo.active());
        if(sceneChanged)layoutDirty=true;
        if(layoutDirty&&openCanvasMode()){
            if(openCanvasDragBase!=null)openCanvasOverlay.cancelInteractions();
            cancelOpenCanvasPeek();
        }
        lastSceneWidth=sceneW;lastSceneHeight=sceneH;lastSceneDensityDpi=sceneDpi;
        if(sceneChanged&&refitSplitEmphasis()){
            layoutDirty=true;
            updateStageControls();
        }
        android.graphics.Rect bounds=stageBounds();
        CanvasSize size=CanvasSize.from(bounds.width(),bounds.height(),sceneDpi);
        if(stylePreviewing){
            cancelCornerDrag();
            if(stageMenuDialog instanceof WorkbenchDialog)StageMenu.cancelActiveSliderPreview((WorkbenchDialog)stageMenuDialog);
            cancelStylePreview();
        }
        if(size.width!=logicalWidth||size.height!=logicalHeight||size.density!=density||layoutDirty){
            layoutDirty=false;presentation.clearPrimaryCanvasRequest();resizeCanvas(size,animate,workspaceFullscreen,false,
                    null,externalMetrics||rotationResize||sceneChanged&&!workspaceFullscreen&&!floatingControlsMode()&&!applyingFullscreenLayout,
                    sceneChanged,stageRotation);
        }
        arrange(animate);
        // Existing textures do not receive another surface-available callback on reflow.
        if(started&&!restoring&&(individualActivityMode()||oneStepMode()))enqueueDeferredWindows(true);
        saveState();
        refreshDock();if(appPanel!=null&&appPanel.isShowing())appPanel.configurationChanged();
        if(activeDialog instanceof WorkbenchDialog){
            if(activeDialog==stageMenuDialog){
                WorkbenchDialog menuDlg=(WorkbenchDialog)activeDialog;
                int[] vp=menuUsableViewportDp();
                boolean twoColumn=StageMenuPresentation.useTwoColumnLayout(vp[0],vp[1]);
                if(StageMenu.needsLayoutRefresh(menuDlg,twoColumn,hyperMode(),!isPortraitSceneNow())){
                    StageMenu.cancelActiveSliderPreview(menuDlg);
                    menuDlg.dismiss();
                    windowMenu();
                }else{
                    StageMenu.updateDirectStyle(menuDlg,style,isPhonePortraitNow(),isPortraitSceneNow(),presentation.workspaceFullscreen());
                    menuDlg.fit();
                }
            }else{
                ((WorkbenchDialog)activeDialog).fit();
            }
        }syncRailActivity();syncSystemGestureExclusion();
    }
    @android.annotation.SuppressLint("RtlHardcoded")
    private static int edgeGravity(boolean right){return right?Gravity.RIGHT:Gravity.LEFT;}
    private void positionTopRailHandle(){
        if(topRailHandle==null||scene==null||scene.getWidth()==0)return;
        AppWindow w=primary();
        WorkspaceCard card=w==null?null:slots.card(w.id);
        boolean show=card!=null&&(oneStepMode()||workspaceMode()==WorkspaceMode.STAGE&&card.apps.size()==1)
                &&!w.removed&&!w.closing&&stageChromeReady();
        int visibility=show?View.VISIBLE:View.GONE;
        if(topRailHandle.getVisibility()!=visibility)topRailHandle.setVisibility(visibility);
        setChromeButtonInteractive(topRailHandle,show);
        if(!show)return;
        float center=w.getX()+w.getWidth()*w.getScaleX()*.5f;
        topRailHandle.setTranslationX(center-topRailHandle.getLayoutParams().width*.5f);
        topRailHandle.setTranslationY(Math.max(presentation.immersive()?menuCutoutTop:0,w.getY()));
    }
    private void updateStageControls(){
        StageChromePolicy.GlobalControl ctrl=globalControl();
        presentStageBar(ctrl);
        if(ctrl==StageChromePolicy.GlobalControl.NONE){
            if(topRailHandle!=null){
                topRailHandle.setVisibility(View.GONE);
                setChromeButtonInteractive(topRailHandle,false);
            }
            if(floatingHub!=null)floatingHub.setVisibility(View.GONE);
            return;
        }
        boolean showStageBar=ctrl==StageChromePolicy.GlobalControl.STAGE_BAR;
        boolean oneStep=ctrl==StageChromePolicy.GlobalControl.ONE_STEP_HEADER;
        positionTopRailHandle();
        if(oneStep&&oneStepController!=null){
            oneStepController.applyChromeLayout();
            oneStepController.syncWindows();
        }
        previewParallelEdge(parallelEdgeProgress);
        syncParallelEdgeGesture();
        WindowInsets insets=scene.getRootWindowInsets();
        if(insets!=null)positionRestore(insets);
        else syncFloatingHubAndDockBounds();
        positionPowerOverlay();
        if(!showStageBar)return;
        FrameLayout.LayoutParams bar=(FrameLayout.LayoutParams)toolbar.getLayoutParams();
        int barWidth=isHorizontalRailFast()?dp(StageLayout.HORIZONTAL_CONTROLS_DP):Math.round(railWidth());
        int barHeight=toolbar.desiredHeightPx(barWidth);
        if(bar.width!=barWidth||bar.height!=barHeight){
            bar.width=barWidth;
            bar.height=barHeight;
            toolbar.setLayoutParams(bar);
        }
        toolbar.fit(barWidth);
        toolbar.setTranslationX(stageBarX(barWidth));
        toolbar.setTranslationY(stageBarY(barHeight));
    }
    private boolean cardHasStaleCanvas(int windowId){
        WorkspaceCard card=slots.card(windowId);
        if(card==null)return false;
        for(AppWindow w:windows){
            WorkspaceCard other=slots.card(w.id);
            if(other!=null&&card.id.equals(other.id)&&w.canvasStale)return true;
        }
        return false;
    }
    private boolean cardHasOrientationMismatch(int windowId){
        WorkspaceCard card=slots.card(windowId);
        if(card==null||logicalWidth<=0||logicalHeight<=0)return false;
        boolean stageLandscape=logicalWidth>logicalHeight;
        for(AppWindow w:windows){
            WorkspaceCard other=slots.card(w.id);
            if(other!=null&&card.id.equals(other.id)&&!w.portraitCanvas
                    &&w.canvasWidth>0&&w.canvasHeight>0
                    &&(w.canvasWidth>w.canvasHeight)!=stageLandscape)return true;
        }
        return false;
    }
    private void adaptFullscreenPrimary(){
        if(floatingControlsMode()||ending||paused||stopped||resizing||animating||layoutDirty||trackingRail||stylePreviewing)return;
        for(AppWindow w:windows)if(w.touching&&slots.primaryCard(w.id))return;
        if(!presentation.takePrimaryCanvasRequest())return;
        resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,presentation.workspaceFullscreen(),true);
    }
    // WM can composite its old task snapshot into the first buffer of the new orientation.
    // Keep a bounded, proportional preview over that transition, including a newly selected
    // side pane. A rail cover transform affects the View only, not the source buffer.
    private void previewWindowRotation(CanvasUpdate update,boolean spatialTurn){
        AppWindow w=update.window;
        if(!update.awaitFrame||w.bufferEdge!=0||!w.isShown()||w.getAlpha()<=0f
                ||!w.canPreviewResize(!spatialTurn))return;
        if(spatialTurn){
            if(!spatial.isVisible(w.windowId)||board.moving()
                    ||w.canvasWidth==update.size.width&&w.canvasHeight==update.size.height)return;
        }else if(!slots.primaryCard(w.id)||!WindowCanvasPolicy.axesFlipped(
                w.canvasWidth,w.canvasHeight,update.size.width,update.size.height))return;
        SurfaceTexture source=w.activeSurface;
        WindowCanvasPolicy.RotationPreview preview=new WindowCanvasPolicy.RotationPreview(w.secureWindow);
        hyperResize.capture(source,w.canvasWidth,w.canvasHeight,image->{
            boolean visible=spatialTurn?spatialMode()&&spatial.isVisible(w.windowId)&&!board.moving()
                    :oneStepMode()&&!externalStageActive()&&!oneStepVideo.active()&&slots.primaryCard(w.id);
            if(!ending&&!paused&&!stopped
                    &&preview.acceptsCopy(visible,!update.obsolete&&w.inputResize==update,w.secureWindow)
                    &&w.display==update.display&&w.canvasRevision==update.revision&&w.activeSurface==source
                    &&w.canPreviewResize(!spatialTurn)){
                update.spatialPreview=spatialTurn;
                update.rotationPreview=preview;
                w.showResizePreview(update,image,spatialTurn);
            }else image.recycle();
        });
    }
    private void resizeCanvas(CanvasSize size,boolean animate,boolean fullscreenCanvas,boolean primaryOnly){
        resizeCanvas(size,animate,fullscreenCanvas,primaryOnly,null,false);
    }
    private void resizeCanvas(CanvasSize size,boolean animate,boolean fullscreenCanvas,boolean primaryOnly,
                              List<AppWindow> selectedWindows){
        resizeCanvas(size,animate,fullscreenCanvas,primaryOnly,selectedWindows,false);
    }
    private void resizeCanvas(CanvasSize size,boolean animate,boolean fullscreenCanvas,boolean primaryOnly,
                              List<AppWindow> selectedWindows,boolean sceneResize){
        resizeCanvas(size,animate,fullscreenCanvas,primaryOnly,selectedWindows,sceneResize,false,false);
    }
    private void resizeCanvas(CanvasSize size,boolean animate,boolean fullscreenCanvas,boolean primaryOnly,
                              List<AppWindow> selectedWindows,boolean sceneResize,boolean sceneChanged,boolean stageRotation){
        boolean nonStageTiled=floatingControlsMode();
        boolean liveSplit=splitPreview!=null,keepLive=sceneResize||liveSplit||liveReflow||animate||nonStageTiled;
        boolean wholeScene=!primaryOnly&&selectedWindows==null;
        boolean fullscreenToggle=applyingFullscreenLayout;
        boolean alignFullscreenCanvas=sceneResize||applyingStyleLayout||primaryOnly||fullscreenToggle||selectedWindows!=null
                ||stageSplitTransition;
        android.graphics.Rect localDisplay=wholeScene&&sceneChanged&&!externalStageActive()&&!windows.isEmpty()
                ?stageMaxBounds():null;
        boolean parallelTransition=parallelLayoutChanged;
        if(wholeScene){
            parallelLayoutChanged=false;
            for(AppWindow w:new ArrayList<>(windows))if(w.closing)remove(w);
        }
        int oldWidth=logicalWidth,oldHeight=logicalHeight,oldDensity=density;
        boolean externalDesktop=wholeScene&&desktopMode()&&externalStageActive();
        boolean previewDesktopResize=wholeScene&&desktopMode()&&(applyingTaskbarHeight
                ||externalDesktop&&(sceneChanged||size.width!=oldWidth||size.height!=oldHeight));
        logicalWidth=size.width;logicalHeight=size.height;density=size.density;
        if(wholeScene&&oneStepMode()&&oneStepController!=null)oneStepController.showVideoDrop(false);
        if(wholeScene){clearRailSplitPreview();trackingRail=false;touchedSide=null;if(!liveReflow&&!animate)stopAnimation();}
        boolean deferSideWindows=!nonStageTiled&&wholeScene;
        boolean fitVideoPanes=oneStepMode()&&(changingVideoLayout||oneStepVideo.active());
        int deferredSideCount=0;
        boolean stageAspectChange=false;
        boolean deferredStageFit=false;
        List<AppWindow> changedWindows=new ArrayList<>();
        for(AppWindow w:windows){
            if(primaryOnly&&(!slots.primaryCard(w.id)||w.closing))continue;
            if(selectedWindows!=null&&!selectedWindows.contains(w))continue;
            if(!animate||!w.railDragging){w.sweep.snap(0);w.sweepY.snap(0);w.railDragging=false;}
            // A pane leaving the main split still owns its narrow split buffer. Reflow it
            // before the normal pause capture, even when the rail is not kept active.
            boolean detached=wholeScene&&separatingSplit!=null&&w.display>0&&!w.closing
                    &&WindowCanvasPolicy.detachedPreview(separatingSplit,slots.card(w.id),slots.primaryCard(w.id));
            // Let the primary card finish rotating first; live rail previews catch up in fitResumedRail().
            if(deferSideWindows&&!detached&&w.display>=0&&!slots.primaryCard(w.id)&&!w.closing&&!w.explicitDensityChange
                    &&(!fitVideoPanes||railActivity.inactive(w.display)||oneStepSlot(w)>oneStepController.sideSlotCount())){
                w.canvasStale=true;
                if(stageRotation)w.railRotationPending=true;
                else if(workspaceMode()!=WorkspaceMode.STAGE||externalStageActive())w.railRotationPending=false;
                deferredSideCount++;
                continue;
            }
            boolean deferredFit=primaryOnly&&selectedWindows==null&&!sceneResize&&!animating&&w.bufferEdge==0
                    &&WindowCanvasPolicy.holdDeferredStageFit(workspaceMode(),externalStageActive(),
                            w.canvasStale,slots.card(w.id).apps.size());
            w.canvasStale=false;
            w.railRotationPending=false;
            ViewportPlanner.Shape previousShape=w.plannedShape;
            boolean userChoice=selectedWindows!=null&&w.explicitDensityChange;
            boolean afterPanelSwitch=w.imeResize.panelChanged()&&workspaceMode()==WorkspaceMode.STAGE
                    &&!externalStageActive()&&slots.primaryCard(w.id)&&slots.card(w.id).apps.size()==1;
            if(resizeSurface(w,liveReflow,fullscreenCanvas,alignFullscreenCanvas||detached,localDisplay)){
                w.detachedCanvas=detached?w.requestedCanvas:null;
                if(detached){
                    discardPreparedFrame(w);
                    if(w.railPreview!=null)w.clearRailFrame();
                }
                if(afterPanelSwitch){holdPrimaryAspect();stageAspectChange=true;}
                // This is the delayed half of an earlier layout change. A normal
                // selection with an unchanged canvas never enters this branch.
                if(deferredFit){stageAspectChange=true;deferredStageFit=true;}
                // A per-app orientation change can commit the new landscape buffer before
                // the stage spring catches up. Keep both directions proportional during the move.
                if(workspaceMode()==WorkspaceMode.STAGE&&slots.primaryCard(w.id)
                        &&previousShape!=w.plannedShape
                        &&(previousShape==ViewportPlanner.Shape.LANDSCAPE_16_9
                            ||w.plannedShape==ViewportPlanner.Shape.LANDSCAPE_16_9)){
                    holdPrimaryAspect();
                    if(userChoice&&!externalStageActive())stageAspectChange=true;
                }
                if(w.inputResize!=null)w.inputResize.obsolete=true;
                w.cancelTouch();
                changedWindows.add(w);
            }
        }
        if(deferredSideCount>0&&!changedWindows.isEmpty()){
            android.util.Log.i("WorkbenchScene","RESIZE_DEFERRED_SIDE changed="+changedWindows.size()+" deferred="+deferredSideCount);
        }
        IWorkbenchService remote=service;
        if(remote==null||windows.isEmpty()){
            if(wholeScene)returningFromTiles=false;
            splitPreview=null;
            return;
        }
        // Card removal and rail reflow need new positions, but usually leave every app canvas
        // unchanged. Keep their live frames visible and avoid even a no-op resize request.
        List<CanvasUpdate> updates=new ArrayList<>();
        int primaryInsert=0;
        // Superseded panes must be invalidated before dispatching any siblings left
        // in the previous batch, and before changing the new buffer dimensions.
        if(!changedWindows.isEmpty())hyperResize.flush();
        for(AppWindow w:changedWindows)if(w.display>=0){
            boolean waitForStageAspect=stageAspectChange&&slots.primaryCard(w.id);
            boolean detached=w.detachedCanvas!=null&&w.detachedCanvas==w.requestedCanvas;
            CanvasUpdate update=new CanvasUpdate(w,parallelTransition,fullscreenToggle,
                    sceneResize||detached,waitForStageAspect,keepLive,changedWindows.size()>1);
            if(update.rotationWake){
                w.railPreview.beginRotation();
                w.applyRailPreviewCrop();
                w.railPreview.setPaneSize((float)w.width.value,(float)w.height.value);
            }
            if(update.legacyFullscreen)w.retainFullscreenFrame(update,false);
            else w.clearFullscreenPreview();
            if(update.veilResize){
                // Keep a visible desktop window recognizable when the taskbar or output changes its size.
                // Capture only changed panes, retaining the icon fallback on failure.
                if(previewDesktopResize&&!paused&&!stopped&&w.bufferEdge==0&&w.isShown()&&w.getAlpha()>0f&&w.canPreviewResize()){
                    SurfaceTexture source=w.activeSurface;
                    long protection=w.secureWindow.previewTicket();
                    w.clearResizeVeil(null);
                    hyperResize.capture(source,w.canvasWidth,w.canvasHeight,image->{
                        if(!ending&&!paused&&!stopped&&desktopMode()&&externalDesktop==externalStageActive()
                                &&desktop.visible(w.windowId)&&w.canPreviewResize()&&w.secureWindow.permitsPreview(protection)
                                &&w.activeSurface==source&&w.inputResize==update&&!update.obsolete
                                &&w.display==update.display&&w.canvasRevision==update.revision){
                            w.showResizePreview(update,image,false);
                        }else image.recycle();
                    });
                }else w.holdResizeVeil(update);
                // A menu action can resize the producer before the first transition frame.
                // Submit the existing icon veil before changing the buffer size.
                if((update.fromTiles||parallelMode())&&!paused&&!stopped)hyperResize.waitForPreviewFrame();
            }
            else w.clearResizeVeil(null);
            w.inputResize=update;
            WorkspaceCard card=slots.card(w.id);
            w.directRotation.begin(update.size,WindowCanvasPolicy.useDirectRotationTransition(
                    workspaceMode(),externalStageActive(),slots.primaryCard(w.id),
                    card!=null&&card.effectiveFreeform(),update.sceneResize,update.rotationWake,
                    w.canvasWidth,w.canvasHeight,update.size.width,update.size.height));
            if(separatingSplit!=null&&slots.primaryCard(w.id))updates.add(primaryInsert++,update);
            else updates.add(update);
        }
        if(wholeScene)returningFromTiles=false;
        if(updates.isEmpty()){if(!splitCommitting)splitPreview=null;return;}
        resizing=true;int generation=++canvasGeneration;
        boolean stageSplitBatch=stageSplitTransition;
        for(AppWindow w:changedWindows)if(w.ready&&!keepLive&&!fullscreenToggle){w.cover.showStatus("正在调整窗口");}
        Runnable resize=()->{
            boolean success=true;
            for(CanvasUpdate update:updates){
                if(update.obsolete)continue;
                Bundle resized;
                update.startedNanos=System.nanoTime();
                try{resized=resizeLiveCanvas(remote,update);}
                catch(Exception e){resized=Bundle.EMPTY;}
                success&=resized.getBoolean("success");
                Bundle response=resized;
                main.post(()->canvasResized(update,response,alignFullscreenCanvas));
            }
            boolean allSucceeded=success;
            main.post(()->{
                if(ending||generation!=canvasGeneration)return;resizing=false;
                if(!allSucceeded){
                    // Only the failed pane is stale. Siblings may still be waiting for
                    // the first buffer from an already successful resize.
                    if(WindowCanvasPolicy.shouldRollbackBatchOnPartialFailure(fullscreenToggle,sceneResize,
                            updates.get(0).splitExit||stageSplitBatch)){
                        logicalWidth=oldWidth;logicalHeight=oldHeight;density=oldDensity;
                        for(CanvasUpdate update:updates)if(update.window.requestedCanvas==update.size){
                            update.window.requestedCanvas=null;
                            update.window.directRotation.clear();
                        }
                        if(wholeScene)for(AppWindow w:windows)if(w.bufferEdge==0)resizeSurface(w,false,false);
                    }
                    Toast.makeText(this,fullscreenToggle?"部分应用未能调整窗口尺寸":"应用方向调整失败。若画面异常，请重新进入工作台",Toast.LENGTH_LONG).show();
                }

                for(AppWindow w:windows)w.showFrame();
                if(openCanvasDragging())applyOpenCanvasFrame();
                else arrange((liveReflow||animate)&&(!fullscreenToggle||!paused&&!stopped));
                saveState();focusCurrent();finishSplitPreview();scheduleLoads();syncRailActivity();
            });
        };
        if(spatialMode()&&!sceneResize&&selectedWindows!=null&&!paused&&!stopped&&!externalStageActive())
            for(CanvasUpdate update:updates)previewWindowRotation(update,true);
        boolean canvasResize=openCanvasMode();
        // An external mode or quality transition may briefly project the old image into a
        // corner of the new buffer. Reuse the bounded, off-thread preview for visible panes.
        boolean externalResize=externalStageActive()&&(sceneResize||fullscreenToggle&&!nonStageTiled
                ||sceneChanged&&workspaceMode()==WorkspaceMode.STAGE);
        // Ordinary local displays can briefly project letterboxed buffers while the
        // app changes aspect. Keep the last proportional frame until the new one is ready.
        boolean ribbonToggle=fullscreenToggle&&hyperMode()&&!externalStageActive();
        boolean stageToggle=stageAspectChange&&!externalStageActive()
                ||fullscreenToggle&&workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive();
        boolean stageSplitResize=stageSplitTransition&&workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive();
        if((stageToggle||stageSplitResize||ribbonToggle||externalResize||!fullscreenToggle&&(hyperMode()||canvasResize))&&!paused&&!stopped){
            for(CanvasUpdate update:updates){
                AppWindow w=update.window;
                // Present the texture or veil over the old mirror before resizing it.
                if((canvasResize||update.stageSplit||update.veilResize)&&(ribbonRebalancing||w.mirror!=null&&w.mirror.isEngaged()))
                    hyperResize.waitForPreviewFrame();
                if(!update.awaitFrame||w.bufferEdge!=0||update.legacyFullscreen)continue;
                if(update.stageSplit&&w.railPreview!=null&&w.region==null
                        &&w.secureWindow.kind()==SecureWindowPolicy.KIND_NONE){
                    w.railPreview.beginStageSplitResize(update.size,update.bottomAligned);
                    if(w.railPreview.hasCanvasPreview()){
                        w.railPreview.setBackgroundColor(Color.TRANSPARENT);
                        w.applyRailPreviewCrop();
                        w.railPreview.setPaneSize((float)w.width.value,(float)w.height.value);
                    }
                    hyperResize.waitForPreviewFrame();
                    continue;
                }
                if(canvasResize&&w.railPreview!=null&&w.region==null&&!w.cropApplied
                        &&w.secureWindow.kind()==SecureWindowPolicy.KIND_NONE){
                    w.railPreview.beginOpenCanvasResize(update.size);
                    w.railPreview.setPaneSize((float)w.width.value,(float)w.height.value);
                    hyperResize.waitForPreviewFrame();
                }
                if(ribbonToggle&&!isFlatNonOverlappingWindow(w))continue;
                if((stageToggle||stageSplitResize)&&!slots.primaryCard(w.id))continue;
                if(!w.canPreviewResize(update.stageSplit)||(externalResize||stageToggle||ribbonToggle||update.stageSplit)&&(!w.isShown()||w.getAlpha()<=0f
                        ||desktopMode()&&!desktop.visible(w.windowId)))continue;
                if(stageToggle&&!update.stageSplit){
                    StageLayout.Bounds pane=new StageLayout.Bounds(
                            (float)w.x.value,(float)w.y.value,(float)(w.x.value+w.width.value),(float)(w.y.value+w.height.value));
                    // The fullscreen pane has already filled the scene during the
                    // swap. Fitting it back to the rail aspect here exposes wallpaper.
                    update.stageFrame=deferredStageFit&&fullscreenCanvas?pane
                            :layout().transitionFrame(pane,w.canvasWidth,w.canvasHeight);
                    if(update.stageFrame==null)continue;
                }
                SurfaceTexture source=w.activeSurface;
                long protection=w.secureWindow.previewTicket();
                hyperResize.capture(source,w.canvasWidth,w.canvasHeight,image->{
                    boolean sameMode=ribbonToggle?hyperMode()&&!externalStageActive()&&isFlatNonOverlappingWindow(w)
                            :update.stageSplit?workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive()
                            :stageToggle?(workspaceMode()==WorkspaceMode.STAGE||workspaceMode()==WorkspaceMode.ONE_STEP)&&!externalStageActive()
                            :externalResize?externalStageActive():canvasResize?openCanvasMode():hyperMode();
                    if(!ending&&!update.obsolete&&sameMode
                            &&w.canPreviewResize(update.stageSplit)&&w.activeSurface==source&&w.secureWindow.permitsPreview(protection)
                            &&w.display==update.display&&w.inputResize==update&&w.canvasRevision==update.revision){
                        w.showResizePreview(update,image,true);
                        // The preview now compensates for the pane aspect itself.
                        if(update.stageSplit&&update.splitExit)applyFrame();
                    }else image.recycle();
                });
            }
        }
        hyperResize.submit(scene,()->{
            // Even changing the default buffer can expose a letterboxed frame. Keep
            // capture on the old surface size until its preview has been submitted.
            for(CanvasUpdate update:updates){
                AppWindow w=update.window;
                if(update.stageFrame!=null&&w.fullscreenPreviewUpdate!=update)update.stageFrame=null;
                if(previewDesktopResize&&update.veilResize&&!update.obsolete&&w.inputResize==update
                        &&w.fullscreenPreviewUpdate!=update&&w.resizeVeilUpdate!=update)w.holdResizeVeil(update);
                if(!update.obsolete&&w.inputResize==update&&update.prepareOutput&&w.activeSurface!=null)
                    w.activeSurface.setDefaultBufferSize(update.size.width,update.size.height);
                update.framesAtDispatch=w.frames;
            }
            worker.execute(resize);
        },()->{
            // The batch never reached the service. Keep the last real canvas, unblock
            // input and let resume or the next mode compute its own target.
            resizing=false;
            layoutDirty=true;
            for(CanvasUpdate update:updates){
                AppWindow w=update.window;
                if(w.removed||w.inputResize!=update)continue;
                w.inputResize=null;
                if(w.requestedCanvas==update.size){
                    w.requestedCanvas=null;
                    w.directRotation.clear();
                }
                if(w.railPreview!=null){w.railPreview.endOpenCanvasResize();w.applyRailPreviewCrop();}
                if(w.fullscreenPreviewUpdate==update)w.clearFullscreenPreview();
                if(w.resizeVeilUpdate==update)w.clearResizeVeil(update);
                if(w.activeSurface!=null&&w.bufferEdge==0)w.sizeRenderTarget();
            }
        });
    }
    private Bundle resizeLiveCanvas(IWorkbenchService remote,CanvasUpdate update)throws android.os.RemoteException{
        CanvasSize size=update.size;
        try{
            Bundle reconfigured=remote.reconfigureLiveWindow(
                    update.display,size.width,size.height,size.density,update.legacyFullscreen,update.ignoreRestrictions,session);
            if(reconfigured!=null)return reconfigured;
        }catch(android.os.RemoteException ignored){
            // A helper retained from a previous build can still handle an ordinary resize.
        }
        if(update.legacyFullscreen)try{
            return remote.resizeLiveWindowForFullscreen(update.display,size.width,size.height,size.density,session);
        }catch(android.os.RemoteException ignored){
        }
        return remote.resizeLiveWindow(update.display,size.width,size.height,size.density,session);
    }
    private void canvasResized(CanvasUpdate update,Bundle resized,boolean alignFullscreenCanvas){
        AppWindow w=update.window;
        if(!ending&&!w.removed&&w.display==update.display){
            boolean success=resized.getBoolean("success");
            if(success){
                w.openedIgnoreRestrictions=update.ignoreRestrictions;
                int updatedDisplay=resized.getInt("displayId",update.display);
                if(updatedDisplay>0&&updatedDisplay!=w.display){
                    focusGate.invalidate();
                    railActivity.forget(w.display);railActivity.forget(updatedDisplay);
                    w.setLiveDisplay(updatedDisplay);
                    update.effectiveDisplay=updatedDisplay;
                    if(resized.getBoolean("phoneImeFailed")&&phoneKeyboardRequested())noticePhoneImeFailure();
                    w.activityPaused=false;w.pauseEscapeGuard.onResumedOrReset();railActivityFailed=false;
                    w.portraitLayout.reset();w.portraitSourceValid=false;w.portraitImeKnown=false;
                    w.portraitImeVisible=false;w.portraitProbedAt=0;
                    // A replacement display needs its own native file drag receiver.
                    syncTransferCatchers();
                }
            }
            boolean resumed=resized.getBoolean("resumed");
            if(resumed){
                w.pauseFrameGate.resizeResumed(update.frames,w.frames);
                railActivity.resumed(w.display);finishRailWake(w);
                w.resumeRailFrameForResize(resized.getLong("frameAfterNanos",System.nanoTime()));
                railActivityFailed=false;applyFrame();main.post(this::syncRailActivity);
            }
            if(screenOffPaused&&(resumed||w.display!=update.display))reconcileScreenOffDisplays(resumed?w.display:-1);
            // A replacement display must never inherit the previous player's override.
            if(resumed||w.display!=update.display)syncPlayerBrightness();
            if(update.revision==w.canvasRevision){
                if(update.rotationWake&&w.inputResize==update&&!update.obsolete){
                    update.rotationAcknowledged=true;
                    // Early buffers can be transparent while WM still collects the rotated app.
                    // Keep its proportional snapshot through the same settling interval as splits.
                    if(success&&w.railPreview!=null&&slots.primaryCard(w.id))
                        w.awaitRailFrame(System.nanoTime()+TILED_SLOW_RESIZE_SETTLE_MS*1_000_000L,true);
                }
                if(!success&&update.splitExit){
                    w.canvasStale=true;
                    w.detachedCanvas=null;
                }
                if(success&&!resumed&&w.railPreview!=null&&w.railPreviewGate.waiting()&&w.bufferEdge==0
                        &&w.requestedCanvas==update.size&&workspaceMode()==WorkspaceMode.STAGE
                        &&slots.primaryCard(w.id)&&slots.card(w.id).apps.size()>1&&!slots.card(w.id).effectiveFreeform()){
                    // The wake frame may predate a resize. A task relaunch can then briefly
                    // clear the display, or show through the old preview's letterbox.
                    if(!w.railPreview.hasCanvasPreview())w.railPreview.setBackgroundColor(Color.rgb(39,48,61));
                    w.awaitRailFrame(System.nanoTime()+TILED_SLOW_RESIZE_SETTLE_MS*1_000_000L);
                }
                if(success&&(w.bufferEdge>0||update.awaitFrame||update.veilResize)){
                    long frameAfter=resized.getLong("frameAfterNanos");
                    long now=System.nanoTime();
                    long grace=update.settleTrioResize?2*LEGACY_FULLSCREEN_PREVIEW_GRACE_MS:LEGACY_FULLSCREEN_PREVIEW_GRACE_MS;
                    long settleMs=update.previewSettleMs;
                    if(w.fullscreenPreviewUpdate==update){
                        w.fullscreenPreviewAfter=(frameAfter>0?frameAfter:now)+settleMs*1_000_000L;
                        if(update.splitSettle!=null)
                            update.splitSettle.start(now+(settleMs+grace)*1_000_000L);
                    }
                    w.canvasCommits.add(update.size,frameAfter);
                    w.commitCanvasFrame();
                    if(w.fullscreenPreviewUpdate==update){
                        w.revealFullscreenFrame();
                        if(!update.legacyFullscreen&&update.rotationPreview==null&&!update.pairResize&&!update.settleTrioResize&&!update.stageSplit&&update.stageFrame==null){
                            main.postDelayed(()->{
                                if(w.fullscreenPreviewUpdate==update&&w.requestedCanvas!=update.size)w.clearFullscreenPreview();
                            },settleMs+25L);
                        }
                        // Three display changes can be serialized by WM. Prefer a later real frame
                        // over a timer exposing its letterboxed snapshot. Bound the wait for static apps.
                        if(update.splitSettle==null||update.splitSettle.waitingForFrame()){
                            main.postDelayed(()->{
                                if(w.fullscreenPreviewUpdate!=update)return;
                                // A late orientation or split frame starts its own settle timer in commitCanvasFrame.
                                if(update.rotationPreview!=null&&!update.rotationPreview.waitingForFrame())return;
                                if(update.splitSettle!=null&&!update.splitSettle.waitingForFrame())return;
                                fitStaticCanvas(update);
                                w.clearFullscreenPreview();
                            },settleMs+grace);
                        }
                    }
                    if(w.resizeVeilUpdate==update){
                        w.resizeVeilAfter=(frameAfter>0?frameAfter:System.nanoTime())+update.previewSettleMs*1_000_000L;
                        w.revealResizeVeil();
                        // Clear promptly once a post-resize frame has already committed for static apps.
                        main.postDelayed(()->{if(w.resizeVeilUpdate==update&&w.requestedCanvas!=update.size)w.clearResizeVeil(update);},update.previewSettleMs+25L);
                        main.postDelayed(()->{
                            if(w.resizeVeilUpdate!=update)return;
                            fitStaticCanvas(update);
                            w.clearResizeVeil(update);
                        },update.previewSettleMs+RIBBON_RESIZE_PREVIEW_GRACE_MS);
                    }
                    if(w.fullscreenPreviewUpdate==null&&w.resizeVeilUpdate==null&&w.directRotation.matches(update.size)
                            &&w.requestedCanvas==update.size&&slots.primaryCard(w.id)
                            &&(workspaceMode()==WorkspaceMode.STAGE||workspaceMode()==WorkspaceMode.ONE_STEP)){
                        // A static app may commit its only post-resize frame during the resize IPC.
                        // Fit it promptly once verified without waking a loading cover for slow apps.
                        main.postDelayed(()->{
                            if(ending||update.obsolete||w.removed||w.closing
                                    ||w.inputResize!=update||w.requestedCanvas!=update.size
                                    ||!w.directRotation.matches(update.size))return;
                            if(w.frames>update.framesAtDispatch
                                    &&StageReenterPolicy.isVerifiedPostThresholdFrame(w.lastFrameTimestampNanos,update.startedNanos)){
                                fitStaticCanvas(update);
                            }
                        },TILED_RESIZE_SETTLE_MS);
                    }
                    if(update.deferInteraction&&w.requestedCanvas==update.size){
                        main.postDelayed(()->deferCanvasInteraction(update),INTERACTION_FRAME_GRACE_MS);
                    }
                }else if(w.requestedCanvas==update.size){
                    if(success&&w.bufferEdge==0&&!update.awaitFrame&&!update.veilResize){
                        if(alignFullscreenCanvas){
                            w.layoutCanvas(update.size);
                            applyFrame();
                        }else if((parallelMode()&&parallelTile(w)>=0)||(openCanvasMode()&&openCanvasSlot(w)>=0)){
                            w.layoutCanvas(update.size);
                            applyParallelWindowPose(w);
                        }else if(hyperMode()&&isHyperWindowOnScreen(w.windowId)){
                            w.layoutCanvas(update.size);
                            applyHyperFrame();
                        }else w.applyCanvasSize(update.size);
                    }
                    if(update.awaitFrame||update.veilResize||(!success&&update.prepareOutput)){
                        if(!success){
                            if(update.awaitFrame&&(!update.sceneResize||presentation.workspaceFullscreen()&&slots.primaryCard(w.id)))
                                w.fullscreenCanvasFailed=true;
                            if(update.stageAspectChange||update.sceneResize)w.canvasStale=true;
                        }
                        w.sizeRenderTarget();
                    }
                    w.requestedCanvas=null;
                    w.directRotation.clear();
                    if(!success&&w.railPreview!=null){w.railPreview.endOpenCanvasResize();w.applyRailPreviewCrop();}
                    if(w.fullscreenPreviewUpdate==update)w.clearFullscreenPreview();
                    if(w.resizeVeilUpdate==update)w.clearResizeVeil(update);
                }
            }
        }
        if(w.inputResize==update&&(!(update.awaitFrame||update.veilResize)||w.requestedCanvas!=update.size))w.inputResize=null;
    }
    private final class CanvasUpdate{
        // Set on the UI thread. The worker must not read mutable View state.
        volatile boolean obsolete;
        long startedNanos; // Published by the worker via the canvasResized post.
        final AppWindow window;final int display,frames;int effectiveDisplay,framesAtDispatch;final CanvasSize size;final int revision;
        final boolean fromTiles=returningFromTiles;
        final boolean prepareOutput,rotationWake;
        boolean rotationAcknowledged;
        final boolean splitExit=separatingSplit!=null;
        final boolean splitResize,awaitFrame,sceneResize,stageAspectChange,stageSplit,splitCover,bottomAligned,legacyFullscreen,veilResize,deferInteraction,ignoreRestrictions,pairResize,settleTrioResize;
        final long previewSettleMs;
        final WindowCanvasPolicy.SplitSettle splitSettle;
        boolean spatialPreview;
        WindowCanvasPolicy.RotationPreview rotationPreview; // Set only when the old buffer was successfully copied.
        StageLayout.Bounds stageFrame; // UI thread only, never persisted.
        CanvasUpdate(AppWindow w,boolean parallelTransition,boolean fullscreenToggle,boolean sceneResize,
                     boolean stageAspectChange,boolean keepLive,boolean multiple){
            this.stageAspectChange=stageAspectChange;
            WorkspaceCard card=slots.card(w.id);
            stageSplit=WindowCanvasPolicy.useStageSplitTransition(
                    workspaceMode(),externalStageActive(),stageSplitTransition,splitCommitting,
                    slots.primaryCard(w.id),card!=null&&card.effectiveFreeform());
            splitCover=stageSplit&&WindowCanvasPolicy.stageSplitCover(separatingSplit!=null);
            bottomAligned=stageSplit&&WindowCanvasPolicy.alignSplitPreviewBottom(checkSplitFrames,w.packageName);
            splitSettle=stageSplit?new WindowCanvasPolicy.SplitSettle():null;
            window=w;display=w.display;effectiveDisplay=w.display;frames=w.frames;framesAtDispatch=w.frames;
            size=w.requestedCanvas!=null?w.requestedCanvas:CanvasSize.nativeDisplay(w.canvasWidth,w.canvasHeight,w.canvasDensity);
            revision=w.canvasRevision;splitResize=w.bufferEdge>0&&splitCommitting&&previewing(w);
            ignoreRestrictions=w.plannedIgnoreRestrictions;
            // Wait for matching pixels when changing layout, including Open Canvas expansion.
            // Focus changes and overview only transform existing panes and skip this batch.
            boolean canvasReflow=openCanvasMode()&&!fullscreenToggle&&openCanvasSlot(w)>=0;
            pairResize=canvasReflow&&multiple&&openCanvas.isPairMode();
            settleTrioResize=canvasReflow&&multiple&&openCanvas.size()==OpenCanvasSession.MAX_VISIBLE
                    &&(isOpenCanvasCompactPhone()
                        ||WindowCanvasPolicy.axesFlipped(w.canvasWidth,w.canvasHeight,size.width,size.height));
            // A manual shape change must commit the spatial tile, its hit area and
            // the new app pixels together. Camera pans never enqueue canvas updates.
            this.sceneResize=sceneResize||stageAspectChange||stageSplit||canvasReflow||spatialMode()
                    ||hyperMode()&&!fullscreenToggle&&!resizeVeil.covering(w.id);
            awaitFrame=WindowCanvasPolicy.awaitFrame(fullscreenToggle,this.sceneResize,w.ready,w.requestedCanvas!=null,w.activeSurface!=null);
            legacyFullscreen=fullscreenToggle&&awaitFrame&&w.bufferEdge==0&&PlatformCapabilities.usesLegacyFullscreenSurfaceReattach(android.os.Build.VERSION.SDK_INT);
            boolean desktopVisible=desktopMode()&&desktop.visible(w.windowId);
            boolean modeResizeVeil=hyperMode()||parallelMode()||returningFromTiles||desktopVisible||splitCommitting||freeformResizeCommitting;
            veilResize=!awaitFrame&&keepLive&&modeResizeVeil&&(w.bufferEdge==0||desktopVisible)&&w.ready&&w.requestedCanvas!=null&&w.activeSurface!=null;
            prepareOutput=WindowCanvasPolicy.prepareOutputSize(awaitFrame,veilResize,w.requestedCanvas!=null,
                    w.bufferEdge,Build.MANUFACTURER,Build.VERSION.SDK_INT);
            rotationWake=w.railPreview!=null&&w.bufferEdge==0&&card!=null&&card.apps.size()==1
                    &&slots.primaryCard(w.id)&&workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive()
                    &&LiveCanvasPolicy.needsSurfaceDetachForResize(Build.MANUFACTURER,Build.VERSION.SDK_INT)
                    &&WindowCanvasPolicy.axesFlipped(w.canvasWidth,w.canvasHeight,size.width,size.height);
            // A second legacy reattach can still be drawing the interrupted system transition.
            boolean multiplePanes=multiple&&(canvasReflow||stageSplit||veilResize&&parallelMode());
            if(multiplePanes||(canvasReflow||stageSplit||veilResize&&(hyperMode()||desktopVisible))&&LiveCanvasPolicy.needsSurfaceDetachForResize(
                    android.os.Build.MANUFACTURER,android.os.Build.VERSION.SDK_INT)){
                previewSettleMs=TILED_SLOW_RESIZE_SETTLE_MS;
            }else if(canvasReflow||stageSplit||veilResize||hyperMode()&&!fullscreenToggle){
                previewSettleMs=TILED_RESIZE_SETTLE_MS;
            }else{
                previewSettleMs=w.fullscreenPreview!=null?LEGACY_FULLSCREEN_REVERSE_SETTLE_MS:LEGACY_FULLSCREEN_SETTLE_MS;
            }
            deferInteraction=awaitFrame||veilResize||splitResize||w.bufferEdge>0&&(parallelMode()||openCanvasMode()||desktopMode()||parallelTransition);
        }
    }
    // The service accepted this size, but a static app can stop submitting frames
    // before the timestamp fence. Match the pane without forging a frame or
    // dropping the pending commit. The normal input gate still applies.
    private void fitStaticCanvas(CanvasUpdate update){
        boolean returning=update.fromTiles&&workspaceMode()==WorkspaceMode.STAGE;
        boolean profile=update.stageAspectChange&&workspaceMode()==WorkspaceMode.STAGE;
        if(ending||update.obsolete||fullscreenMotion.waitingForLayout())return;
        AppWindow w=update.window;
        WorkspaceMode mode=workspaceMode();
        boolean stagePrimary=mode==WorkspaceMode.STAGE&&slots.primaryCard(w.id);
        boolean receivedFrameSinceResize=w.frames>update.framesAtDispatch;
        if(!returning&&!WindowCanvasPolicy.shouldFitStaticCanvas(mode,update.stageAspectChange,update.sceneResize,
                slots.primaryCard(w.id),receivedFrameSinceResize))return;
        if(w.removed||w.closing||!w.ready||w.activeSurface==null
                ||w.display!=update.effectiveDisplay||w.canvasRevision!=update.revision
                ||w.requestedCanvas!=update.size||w.inputResize!=update
                ||profile&&!slots.primaryCard(w.id)
                ||w.bufferEdge!=0||w.canvasCommits.fitted(update.size))return;
        if(!w.canvasCommits.fitNative(update.size,w.bufferEdge,update.startedNanos,w.lastFrameTimestampNanos)){
            // Cover pre-request pixels before the resize preview is removed.
            if(!w.wakeGate.pending()
                    &&!StageReenterPolicy.isVerifiedPostThresholdFrame(w.lastFrameTimestampNanos,update.startedNanos))
                w.beginWakeTransition(update.startedNanos,w.frames,true);
            return;
        }
        w.layoutCanvas(update.size);
        boolean directRotationFit=w.fullscreenPreviewUpdate==null&&w.resizeVeilUpdate==null&&!returning
                &&w.directRotation.matches(update.size)
                &&(stagePrimary||mode==WorkspaceMode.ONE_STEP&&slots.primaryCard(w.id));
        if(directRotationFit){
            boolean spring=!paused&&!stopped&&movingWindow==null&&!splitDivider.dragging();
            w.directRotation.complete(update.size,spring);
            w.canvasCommits.deferInteraction();
            if(w.inputResize==update)w.inputResize=null;
            if(movingWindow==null&&!splitDivider.dragging())arrange(!paused&&!stopped);
            main.post(StageActivity.this::syncRailActivity);
        }else if((stagePrimary||returning)&&movingWindow==null&&!splitDivider.dragging())w.fitReturningPane();
        applyFrame();
        // A previously paused side pane can still carry its old portrait preview.
        // Use the normal wake and preview gates, including their timestamp checks.
        if(w.wakeGate.pending())w.completeWakeIfReady();
        else if(w.wakeCoverShown)w.showFrame();
        w.revealRailFrame();
    }
    private void deferCanvasInteraction(CanvasUpdate update){
        AppWindow w=update.window;
        if(ending||w.removed||w.display!=update.effectiveDisplay||w.canvasRevision!=update.revision||w.requestedCanvas!=update.size)return;
        if(w.canvasCommits.deferInteraction()){
            // A static task may draw just once during the resize IPC. Only fit verified
            // post-request pixels. Keep the real commit queued for a late frame or wake.
            if(w.detachedCanvas==update.size&&w.inputResize==update&&!update.obsolete
                    &&workspaceMode()==WorkspaceMode.STAGE&&!slots.primaryCard(w.id)
                    &&!w.closing&&w.ready&&w.activeSurface!=null&&!fullscreenMotion.waitingForLayout()
                    &&w.canvasCommits.fitNative(update.size,w.bufferEdge,update.startedNanos,w.lastFrameTimestampNanos)){
                w.layoutCanvas(update.size);
                w.checkDetachedFrame=w.canvasRevision;
                applyFrame();
            }else fitStaticCanvas(update);
            if(w.inputResize==update)w.inputResize=null;
            String transition=update.sceneResize?"SCENE":update.awaitFrame?"FULLSCREEN":update.splitResize?"SPLIT":"PARALLEL";
            android.util.Log.i("WorkbenchScene",transition+"_FRAME_DEFERRED display="+update.effectiveDisplay+" revision="+update.revision);
            updateSplitDivider();syncRailActivity();
        }
    }
    private boolean resizeSurface(AppWindow w,boolean preserveDensity,boolean fullscreenCanvas){
        return resizeSurface(w,preserveDensity,fullscreenCanvas,false,null);
    }
    private boolean resizeSurface(AppWindow w,boolean preserveDensity,boolean fullscreenCanvas,boolean deferFallback,
                                  android.graphics.Rect localDisplay){
        // A pin is a viewport into the original player. Reconfiguring its display may stop playback.
        if(oneStepVideo.owns(w.id)&&w.ready&&w.display>0)return false;
        // Only the primary card fills the scene in workspace fullscreen and adapts its canvas;
        // side cards keep their existing canvas and only letterbox inside the rail slot.
        WorkspaceCard card=slots.card(w.id);
        boolean hyper=hyperMode();
        int tile=parallelMode()&&card!=null?parallelTiles.indexOf(card.id):-1;
        int ocSlot=openCanvasMode()&&card!=null?openCanvas.indexOf(card.id):-1;
        // A new open may need a canvas before a hidden parallel/open-canvas card can be shown.
        if(w.returningToSystem||w.closeAfterOpen)return false;
        if(parallelMode()&&tile<0&&w.getLayoutParams()!=null&&(w.qualityChosen||w.failed))return false;
        if(spatialMode()&&ViewportPlanner.keepSpatialCanvas(w.display>0,
                w.portraitChoiceChanged||w.explicitDensityChange,applyingImeCompatResize,
                w.displayProfile.mode,w.plannedShape,w.appTier))return false;
        if(hyper&&!isHyperWindowOnScreen(w.windowId)&&w.getLayoutParams()!=null&&(w.qualityChosen||w.failed))return false;
        if(openCanvasMode()&&ocSlot<0&&w.getLayoutParams()!=null&&(w.qualityChosen||w.failed))return false;
        boolean floatingControls=floatingControlsMode();
        boolean railWillLoad=!floatingControls&&(!w.failed||w.display>=0)&&shouldAutoLoad(w);
        // A cold rail app can open at the destination size. Its task and
        // capability policy remain its own. Commit the exchange only on success.
        AppWindow geometryOwner=w;
        if(w.display<0&&workspaceMode()==WorkspaceMode.STAGE){
            int target=selection.openingDirectedTarget(w.id);
            if(target>=0&&slots.directedTarget(slots.primary())==target&&slots.slotOf(w.id)>0&&card.apps.size()==1){
                AppWindow outgoing=byId(target);
                if(outgoing!=null&&!outgoing.closing&&!outgoing.removed){
                    geometryOwner=outgoing;
                    card=slots.card(target);
                    w.canvasStale=true;
                }
            }
        }
        boolean fullscreenTarget=WindowCanvasPolicy.useFullscreenCanvas(fullscreenCanvas,slots.primaryCard(geometryOwner.id),
                floatingControls,w.display,w.requested,railWillLoad);
        boolean enlargedTarget=!floatingControls&&presentation.stageEnlarged()&&slots.primaryCard(w.id);
        StageLayout canvas=(tile>=0||hyper||ocSlot>=0||desktopMode())?layout():canvasLayout(fullscreenTarget,enlargedTarget);
        StageLayout.Bounds cardCanvas;
        if(desktopMode()){
            updateDesktopViewport();
            cardCanvas=desktopWindow(w).canvasBounds();
        }else if(hyper){
            syncHyperSession();
            StageLayout.Bounds b=ribbon.layout(false).boundsOf(w.windowId);
            cardCanvas=b!=null?b:canvas.canvasTarget(0,0);
        }else if(tile>=0){
            cardCanvas=parallelLayout(false).tile(tile);
        }else if(ocSlot>=0){
            cardCanvas=canvasController.layout().canvasPane(ocSlot);
        }else if(oneStepMode()&&oneStepController!=null){
            float uiDensity=stageDensity();
            cardCanvas=oneStepController.canvasLayout(canvas.viewportWidth(),canvas.viewportHeight(),
                    uiDensity,fullscreenTarget).primaryCanvasBounds();
        }else{
            cardCanvas=canvas.canvasTarget(0,0);
        }
        boolean standaloneCard=!floatingControls&&card!=null&&card.apps.size()==1;
        if((!w.failed||w.display>=0)&&shouldAutoLoad(w))ensureCanvasQuality(w,cardCanvas,standaloneCard);
        StageLayout.Bounds pane=hyper||spatialMode()||desktopMode()?cardCanvas:((tile>=0||ocSlot>=0)?ParallelLayout.member(cardCanvas,memberIndex(w,card),card,dp(ParallelLayout.MEMBER_GUTTER_DP)):memberInCard(geometryOwner,card,canvas,cardCanvas));
        boolean nativePixels=nativePixelCanvas(w);
        int paneWidth=Math.max(1,nativePixels?(int)Math.floor(pane.width()):Math.round(pane.width()));
        int paneHeight=Math.max(1,nativePixels?(int)Math.floor(pane.height()):Math.round(pane.height()));
        if(w.ready&&w.display>=0&&w.portraitImeVisible&&!w.portraitChoiceChanged
                &&(separatingSplit==null||slots.primaryCard(w.id))
                &&!applyingFullscreenLayout&&!applyingImeCompatResize&&!applyingStyleLayout&&splitPreview==null&&!liveReflow&&w.getLayoutParams()!=null){
            boolean wasLandscapePane=w.portraitCanvas||w.canvasWidth>w.canvasHeight;
            if(wasLandscapePane==(paneWidth>paneHeight)){
                if(!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component))
                    w.imeResize.defer(w.imeDisplayWidth,localDisplay==null?0:localDisplay.width());
                return false;
            }
        }
        w.imeResize.clear();
        int cardWidth=Math.max(1,nativePixels?(int)Math.floor(cardCanvas.width()):Math.round(cardCanvas.width()));
        int cardHeight=Math.max(1,nativePixels?(int)Math.floor(cardCanvas.height()):Math.round(cardCanvas.height()));
        int displayDensity=stageDensityDpi();
        android.graphics.Rect nativeBounds=localDisplay!=null?localDisplay:stageMaxBounds();
        boolean displayDensityChanged=w.imeDisplayDensity>0&&w.imeDisplayDensity!=displayDensity;
        // Reuse the same physical bounds for reminders without querying WindowManager on each probe.
        w.imeDisplayWidth=nativeBounds.width();
        w.imeDisplayHeight=nativeBounds.height();
        w.imeDisplayDensity=displayDensity;
        boolean explicitAspect=spatialMode()||parallelMode();
        boolean disallowPortraitWindow=(floatingControlsMode()&&!parallelMode())||(card!=null&&card.effectiveFreeform())
                ||(!parallelMode()&&w.displayProfile.mode==AppDisplayProfile.Mode.LANDSCAPE&&(fullscreenTarget||enlargedTarget));
        boolean external=externalStageActive();
        AppDpiOverride localDpi=external?AppDpiOverride.DEFAULT:localAppDpiOverride(w.preferenceKey);
        boolean hasExternalDpiOverride=external&&externalPresenter!=null
                &&externalPresenter.hasAppDpiOverride(w.packageName,w.userId);
        boolean hasLocalDpiOverride=!external&&!localDpi.isDefault();
        boolean hasAppDpiOverride=hasExternalDpiOverride||hasLocalDpiOverride;
        int fixedEdge=w.bufferEdge>0?w.bufferEdge:w.plannedBufferEdge;
        int nativeEdge=CanvasSize.renderEdgeLimit(external?externalPresenter.canvasLimit():0,fixedEdge);
        ViewportPlanner.Plan plan=ViewportPlanner.plan(
                paneWidth,paneHeight,cardWidth,cardHeight,
                nativeBounds.width(),nativeBounds.height(),displayDensity,
                nativePixels,disallowPortraitWindow,
                android.os.Build.MANUFACTURER,android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT,
                w.capabilitySignals,w.displayProfile,w.portraitLayout,nativeEdge,explicitAspect);
        CanvasSize baseline=plan.canvas();
        boolean budgetExternal=external&&nativePixels&&fixedEdge==0
                &&plan.tier()!=AppCapabilityProfiler.Tier.SPECIAL_NATIVE;
        if(budgetExternal)baseline=canvasBudget.fitExternal(w.id,baseline);
        boolean localIme=!external&&w.bufferEdge==0&&w.plannedBufferEdge==0
                &&!LiveCanvasPolicy.stableCanvasAllowed(android.os.Build.MANUFACTURER,android.os.Build.DEVICE,
                        android.os.Build.VERSION.SDK_INT,w.packageName);
        ImeCanvasCompat.Resolution imeCompat=currentImeCompat();
        CanvasSize size=ImeCanvasCompat.alignWidthIfNeeded(baseline,nativeBounds.width(),nativeBounds.height(),
                displayDensity,nativePixels,localIme,card!=null&&card.effectiveFreeform(),standaloneCard,imeCompat);
        if(budgetExternal&&size!=baseline&&(Math.max(size.width,size.height)>nativeEdge
                ||!canvasBudget.canFitNative(w.id,(long)size.width*size.height)))size=baseline;
        boolean imeAligned=size!=baseline;
        boolean imeHeightClamped=imeCompat.clampHeightToDisplay&&ImeCanvasCompat.isHeightClamped(baseline,size);
        boolean isGame=w.capabilitySignals!=null&&w.capabilitySignals.isGame();
        // Never multiply the phone and keyboard scale factors, or supersample an explicit 1:1 canvas.
        CanvasSize phoneBase=null;
        boolean multiPane=(tile>=0&&!parallelTiles.enlarged())||(card!=null&&card.apps.size()>1);
        if(!imeAligned&&imeCompat.source!=ImeCanvasCompat.Source.USER_DISABLED&&!externalStageActive()){
            CanvasSize candidate=ViewportPlanner.compactPhonePane(plan,w.displayProfile,multiPane,nativePixels&&localIme,
                    paneWidth,paneHeight,nativeBounds.width(),nativeBounds.height(),displayDensity,
                    android.util.DisplayMetrics.DENSITY_DEVICE_STABLE,isGame);
            if(candidate!=size&&canvasBudget.canFitNative(w.id,(long)candidate.width*candidate.height)){
                phoneBase=size;
                size=candidate;
            }
        }
        // Apply per-app independent DPI on top of the effective default canvas (including compact
        // phone pane / IME width alignment) so smaller/larger/custom always scale monotonically
        // from the default DPI shown in the menu.
        boolean dpiPixelScaled=false;
        if(external&&externalPresenter!=null){
            w.appEffectiveDpi=hasExternalDpiOverride
                    ?externalPresenter.resolveEffectiveAppDpi(size.density,w.packageName,w.userId):0;
            boolean allowPixelScale=plan.tier()!=AppCapabilityProfiler.Tier.SPECIAL_NATIVE;
            int scaleEdge=nativePixels?nativeEdge:Math.min(nativeEdge,1920);
            long maxPixels=fixedEdge==0&&plan.tier()!=AppCapabilityProfiler.Tier.SPECIAL_NATIVE
                    ?canvasBudget.availablePixels(w.id):0L;
            CanvasSize scaled=externalPresenter.applyCanvasOverrides(
                    size,w.packageName,w.userId,allowPixelScale,scaleEdge,maxPixels);
            dpiPixelScaled=scaled.width!=size.width||scaled.height!=size.height;
            size=scaled;
        }else if(hasLocalDpiOverride){
            ExternalDisplayPolicy.AppScalePreset preset=WindowDpiSection.toScalePreset(localDpi.preset);
            int customDpi=localDpi.hasCustomDpi()?localDpi.customDpi:0;
            w.appEffectiveDpi=ExternalDisplayPolicy.resolveAppDpi(size.density,customDpi,preset);
            boolean allowPixelScale=plan.tier()!=AppCapabilityProfiler.Tier.SPECIAL_NATIVE;
            int scaleEdge=nativePixels?nativeEdge:Math.min(nativeEdge,1920);
            long maxPixels=fixedEdge==0&&plan.tier()!=AppCapabilityProfiler.Tier.SPECIAL_NATIVE
                    ?canvasBudget.availablePixels(w.id):0L;
            ExternalDisplayPolicy.ScaledCanvas scaled=ExternalDisplayPolicy.applyAppDpiCanvas(
                    size.width,size.height,size.density,
                    customDpi,preset,allowPixelScale,scaleEdge,maxPixels);
            if(scaled.width()!=size.width||scaled.height()!=size.height||scaled.density()!=size.density){
                dpiPixelScaled=scaled.width()!=size.width||scaled.height()!=size.height;
                CanvasSize rescaled=CanvasSize.nativeDisplay(scaled.width(),scaled.height(),scaled.density());
                size=size.portraitCompatibility?rescaled.asPortraitCompatibility():rescaled;
            }
        }else{
            w.appEffectiveDpi=0;
        }
        if(w.qualityChosen&&w.bufferEdge==0&&w.plannedBufferEdge==0
                &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)){
            canvasBudget.updatePixels(w.id,(long)size.width*size.height);
        }
        w.plannedShape=plan.shape();
        w.appTier=plan.tier();
        w.plannedIgnoreRestrictions=plan.ignoreSizeRestrictions();
        CanvasSize prior=w.requestedCanvas;
        int previousWidth=prior==null?w.canvasWidth:prior.width,previousHeight=prior==null?w.canvasHeight:prior.height,
                previousDensity=prior==null?w.canvasDensity:prior.density;
        boolean previousPortrait=prior==null?w.portraitCanvas:prior.portraitCompatibility;
        boolean previousHasAppDpiOverride=prior==null?w.canvasHasAppDpiOverride:w.requestedHasAppDpiOverride;
        boolean typingCanvas=hyper&&nativePixels&&localIme&&!imeAligned&&!hasAppDpiOverride
                &&w.displayProfile.scale==AppDisplayProfile.Scale.STANDARD
                &&!isGame
                &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component);
        if(w.display>=0){
            // Entering or leaving a scaled canvas must apply its matching dpi immediately.
            boolean previousImeAligned=prior==null?w.canvasImeAligned:w.requestedImeAligned;
            boolean leavingImeCompat=previousImeAligned&&!imeAligned;
            boolean wasScaled=prior==null?w.canvasImeAligned||w.phonePaneBase!=null
                    :w.requestedImeAligned||w.requestedPhonePaneBase!=null;
            // IME width alignment can introduce a small DPI change on every phone turn.
            // Preserve the prior reading scale if both axes still satisfy the normal limits.
            boolean stableTurn=standaloneCard&&workspaceMode()==WorkspaceMode.STAGE&&localIme
                    &&previousImeAligned&&imeAligned&&!isGame
                    &&(WindowCanvasPolicy.axesFlipped(previousWidth,previousHeight,size.width,size.height)
                        ||previousWidth==size.width&&previousHeight==size.height)
                    &&ViewportPlanner.canRetainAlignedDensity(size,previousDensity,nativeBounds.width(),
                            nativeBounds.height(),displayDensity);
            size=ViewportPlanner.stabilizeDensity(size,previousDensity,
                    displayDensityChanged||w.explicitDensityChange||applyingImeCompatResize
                            ||hasAppDpiOverride||previousHasAppDpiOverride!=hasAppDpiOverride
                            ||(!stableTurn&&(imeAligned||phoneBase!=null||wasScaled)),
                    preserveDensity,nativeBounds.width(),nativeBounds.height(),displayDensity,isGame);
            if(typingCanvas&&hyperSession.expandedForInput()&&!leavingImeCompat&&!w.explicitDensityChange){
                size=HyperImeLayout.keepDensity(hyperSession.inputExpansion(w.windowId,scene.getWidth(),hyperViewportHeight()),size);
            }
        }
        // A wide window's previous density can survive stabilization. Check the final
        // split size so returning to a narrow pane also prepares it for typing.
        if(typingCanvas&&!w.explicitDensityChange&&paneWidth<scene.getWidth()*HyperImeLayout.MAX_INPUT_FRACTION)
            size=HyperImeLayout.prepareLandscape(size,nativeBounds.width(),nativeBounds.height(),displayDensity);
        w.explicitDensityChange=false;
        boolean ignoreChanged=w.display>=0&&w.ready&&w.bufferEdge==0
                &&android.os.Build.VERSION.SDK_INT>=36&&w.openedIgnoreRestrictions!=w.plannedIgnoreRestrictions;
        boolean changed=!size.matches(previousWidth,previousHeight,previousDensity,previousPortrait)||ignoreChanged;
        if(!changed&&w.getLayoutParams()!=null){
            if(prior==null){
                w.phonePaneBase=phoneBase;w.canvasImeAligned=imeAligned;w.canvasImeHeightClamped=imeHeightClamped;
                w.canvasDpiPixelScaled=dpiPixelScaled;w.canvasHasAppDpiOverride=hasAppDpiOverride;
            }else{
                w.requestedPhonePaneBase=phoneBase;w.requestedImeAligned=imeAligned;w.requestedImeHeightClamped=imeHeightClamped;
                w.requestedDpiPixelScaled=dpiPixelScaled;w.requestedHasAppDpiOverride=hasAppDpiOverride;
            }
            return false;
        }
        if(w.display<0){
            if(w.requested){
                w.reflowAfterOpen=true;
                return false;
            }
            w.requestedCanvas=null;
            w.phonePaneBase=phoneBase;
            w.canvasImeAligned=imeAligned;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.canvasImeHeightClamped=imeHeightClamped;
            w.requestedImeHeightClamped=imeHeightClamped;
            w.canvasDpiPixelScaled=dpiPixelScaled;
            w.requestedDpiPixelScaled=dpiPixelScaled;
            w.canvasHasAppDpiOverride=hasAppDpiOverride;
            w.requestedHasAppDpiOverride=hasAppDpiOverride;
            w.applyCanvasSize(size);
        }
        else if(w.ready&&(w.bufferEdge>0||deferFallback||prior!=null||hyper||ocSlot>=0||desktopMode()||(tile>=0||splitCommitting||freeformResizeCommitting)&&preserveDensity
                ||size.portraitCompatibility!=previousPortrait||ignoreChanged)){
            w.canvasRevision++;w.canvasCommits.clear();w.requestedCanvas=size;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.requestedImeHeightClamped=imeHeightClamped;
            w.requestedDpiPixelScaled=dpiPixelScaled;
            w.requestedHasAppDpiOverride=hasAppDpiOverride;
        }
        else if(preserveDensity){
            w.requestedCanvas=size;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.requestedImeHeightClamped=imeHeightClamped;
            w.requestedDpiPixelScaled=dpiPixelScaled;
            w.requestedHasAppDpiOverride=hasAppDpiOverride;
        }
        else{
            w.phonePaneBase=phoneBase;
            w.canvasImeAligned=imeAligned;
            w.requestedPhonePaneBase=phoneBase;
            w.requestedImeAligned=imeAligned;
            w.canvasImeHeightClamped=imeHeightClamped;
            w.requestedImeHeightClamped=imeHeightClamped;
            w.canvasDpiPixelScaled=dpiPixelScaled;
            w.requestedDpiPixelScaled=dpiPixelScaled;
            w.canvasHasAppDpiOverride=hasAppDpiOverride;
            w.requestedHasAppDpiOverride=hasAppDpiOverride;
            w.applyCanvasSize(size);
        }
        return changed;
    }
    private WorkspaceCard presentedSplit(WorkspaceCard card){
        return emphasis!=null&&emphasis.applies(card)?emphasis.enlarged:card;
    }
    private int oneStepPaneGap(){return Math.max(1,dp(OneStepLayout.SLOT_GAP_DP));}
    private StageLayout.Bounds oneStepMember(AppWindow w,WorkspaceCard card,StageLayout.Bounds area){
        return PaneLayout.member(area,memberIndex(w,card),card.weights,card.axis,oneStepPaneGap());
    }
    private StageLayout.Bounds memberInCard(AppWindow w,WorkspaceCard card,StageLayout geometry,StageLayout.Bounds bounds){
        card=presentedSplit(card);
        if(oneStepMode()&&card.apps.size()>1&&!card.effectiveFreeform())return oneStepMember(w,card,bounds);
        return card.effectiveFreeform()?geometry.freeMember(bounds,card.placements.get(w.windowId)):
                geometry.member(bounds,memberIndex(w,card),card.weights,card.axis);
    }
    private StageLayout.Bounds memberBounds(AppWindow w,StageLayout.Bounds cardBounds){
        WorkspaceCard card=slots.card(w.id);if(card==null)return cardBounds;
        card=previewing(w)?splitPreview:presentedSplit(card);
        if(card.effectiveFreeform())return layout().freeMember(cardBounds,card.placements.get(w.windowId));
        if(card.apps.size()>1){
            boolean fullscreenPrimary=presentation.workspaceFullscreen()&&slots.primaryCard(w.id);
            boolean enlargedPrimary=presentation.stageEnlarged()&&slots.primaryCard(w.id);
            StageLayout canvas=canvasLayout(fullscreenPrimary,enlargedPrimary);StageLayout.Bounds reference=canvas.canvasTarget(0,0);
            StageLayout.Bounds member=canvas.member(reference,memberIndex(w,card),card.weights,card.axis);
            return (fullscreenPrimary||enlargedPrimary)?StageLayout.mapMemberFill(cardBounds,reference,member):StageLayout.mapMember(cardBounds,reference,member);}
        return layout().member(cardBounds,memberIndex(w,card),card.weights,card.axis);
    }
    private boolean previewing(AppWindow w){return slots.primaryCard(w.id)&&sameSplitPreview(slots.card(w.id));}
    private boolean previewingMember(AppWindow w){
        if(!previewing(w))return false;
        if(w.requestedCanvas!=null)return true;
        WorkspaceCard card=slots.card(w.id);
        int index=memberIndex(w,card);
        if(index<0||index>=card.weights.size()||index>=splitPreview.weights.size())return false;
        return Math.abs(splitPreview.weights.get(index)-card.weights.get(index))>1e-5f;
    }
    private boolean sameSplitPreview(WorkspaceCard card){
        return splitPreview!=null&&card!=null&&!card.effectiveFreeform()&&splitPreview.id.equals(card.id)
                &&splitPreview.axis==card.axis&&splitPreview.apps.equals(card.apps);
    }
    private int memberIndex(AppWindow w,WorkspaceCard card){for(int i=0;i<card.apps.size();i++)if(card.apps.get(i).id.equals(w.windowId))return i;return 0;}
    private StageLayout.Bounds windowTarget(AppWindow w){
        return windowTarget(w,null,null);
    }
    private StageLayout.Bounds windowTarget(AppWindow w,ParallelLayout tiles){
        return windowTarget(w,tiles,null);
    }
    private void ensureCanvasQuality(AppWindow w,StageLayout.Bounds cardCanvas,boolean standaloneCard){
        if(w.qualityChosen)return;
        int displayDensity=stageDensityDpi();
        int cardWidth=Math.max(1,(int)Math.floor(cardCanvas.width())),cardHeight=Math.max(1,(int)Math.floor(cardCanvas.height()));
        int nativeEdge=externalStageActive()?externalPresenter.canvasLimit():CanvasSize.DEFAULT_MAX_EDGE;
        CanvasSize nativeFull=CanvasSize.nativePaneWithin(cardWidth,cardHeight,displayDensity,cardWidth,cardHeight,nativeEdge);
        CanvasSize legacyFull=CanvasSize.paneWithin(cardWidth,cardHeight,displayDensity,cardWidth,cardHeight);
        android.graphics.Rect bounds=stageMaxBounds();
        boolean stable=LiveCanvasPolicy.stableCanvasAllowed(android.os.Build.MANUFACTURER,android.os.Build.DEVICE,
                android.os.Build.VERSION.SDK_INT,w.packageName);
        int edge=CanvasSize.stableBufferEdge(bounds.width(),bounds.height(),stageDensity(),slots.size(),style);
        CanvasSize budgetNative=stable?nativeFull:ImeCanvasCompat.alignWidthIfNeeded(
                nativeFull,bounds.width(),bounds.height(),displayDensity,true,true,false,standaloneCard,currentImeCompat());
        if(externalStageActive()&&Math.max(budgetNative.width,budgetNative.height)>nativeEdge)budgetNative=nativeFull;
        long nativeCost=stable?(long)edge*edge:(long)budgetNative.width*budgetNative.height;
        long legacyCost=stable?(long)LiveCanvasArea.BUFFER_EDGE*LiveCanvasArea.BUFFER_EDGE:(long)legacyFull.width*legacyFull.height;
        if(WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component))
            nativeCost=legacyCost=(long)bounds.width()*bounds.height();
        w.nativePixels=canvasBudget.reserve(w.id,nativeCost,legacyCost);
        w.plannedBufferEdge=stable?(w.nativePixels?edge:LiveCanvasArea.BUFFER_EDGE):0;
        w.qualityChosen=true;
    }
    private String readDefaultInputMethod(){
        try{
            String ime=android.provider.Settings.Secure.getString(
                    getContentResolver(),android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime==null?"":ime;
        }catch(Throwable ignored){
            return "";
        }
    }
    private void registerDefaultImeObserver(){
        if(defaultImeObserver!=null)return;
        try{
            android.net.Uri uri=android.provider.Settings.Secure.getUriFor(
                    android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            if(uri==null)return;
            defaultImeObserver=new android.database.ContentObserver(main){
                @Override public void onChange(boolean selfChange){
                    refreshDefaultInputMethod(true);
                }
            };
            getContentResolver().registerContentObserver(uri,false,defaultImeObserver);
        }catch(Throwable ignored){
            defaultImeObserver=null;
        }
    }
    private void unregisterDefaultImeObserver(){
        if(defaultImeObserver==null)return;
        try{getContentResolver().unregisterContentObserver(defaultImeObserver);}catch(Throwable ignored){}
        defaultImeObserver=null;
    }
    private ImeCanvasCompat.Resolution currentImeCompat(){
        return ImeCanvasCompat.resolve(activeDefaultIme,imeWidthCompatOverrides,runtimeOverflowImes);
    }
    private ImeCanvasCompat.Resolution autoImeCompat(){
        return ImeCanvasCompat.recommendation(activeDefaultIme,runtimeOverflowImes);
    }
    private void refreshDefaultInputMethod(boolean resizeIfChanged){
        String nextIme=readDefaultInputMethod();
        boolean imeChanged=!nextIme.equals(activeDefaultIme);
        if(imeChanged){
            activeImeGeneration++;
            if(imeCompatBanner!=null)imeCompatBanner.hide();
        }
        ImeCanvasCompat.Resolution previous=currentImeCompat();
        activeDefaultIme=nextIme;
        ImeCanvasCompat.Resolution next=currentImeCompat();
        if(!previous.sameGeometryPolicy(next))pendingImeCompatResize=true;
        if(!resizeIfChanged||!pendingImeCompatResize)return;
        flushPendingImeCompatResize();
    }
    private void recordRuntimeImeWidthOverflow(AppWindow w,String pkg){
        ImeCanvasCompat.Resolution current=currentImeCompat();
        if(current.source==ImeCanvasCompat.Source.USER_DISABLED
                ||current.source==ImeCanvasCompat.Source.USER_ENABLED)return;
        if(runtimeOverflowImes.add(pkg)){
            android.util.Log.i("WorkbenchScene","IME_COMPAT_OVERFLOW_DETECTED pkg="+pkg
                    +" canvas="+w.canvasWidth+"x"+w.canvasHeight
                    +" clampHeight="+ImeCanvasCompat.clampsHeightOnEnable(pkg));
        }
    }
    private void saveImeWidthCompat(
            String imePackage,
            cn.paperfly.workbench.model.ImeWidthCompatChoice choice,
            Runnable applyStyleAfterSave){
        saveImeWidthCompat(imePackage,choice,applyStyleAfterSave,null);
    }
    private void saveImeWidthCompat(
            String imePackage,
            cn.paperfly.workbench.model.ImeWidthCompatChoice choice,
            Runnable applyStyleAfterSave,
            Runnable onComplete){
        int navGen=dialogNavGeneration;
        Runnable safeComplete=()->{
            if(onComplete!=null&&!ending&&!paused&&!stopped&&activeDialog==null&&navGen==dialogNavGeneration){
                onComplete.run();
            }
        };
        if(imePackage==null||imePackage.isEmpty()||ending){
            if(!ending&&applyStyleAfterSave!=null)applyStyleAfterSave.run();
            safeComplete.run();
            return;
        }
        savingImeCompatPackages.add(imePackage);
        persistence.setImeWidthCompat(imePackage,choice,library->{
            savingImeCompatPackages.remove(imePackage);
            if(ending)return;
            ImeCanvasCompat.Resolution previous=currentImeCompat();
            imeWidthCompatOverrides=library.imeWidthCompat;
            ImeCanvasCompat.Resolution next=currentImeCompat();
            android.util.Log.i("WorkbenchScene","IME_COMPAT_PREF_SAVED pkg="+imePackage
                    +" choice="+choice+" scope="+next.scope+" source="+next.source
                    +" clampHeight="+next.clampHeightToDisplay);
            boolean policyChanged=!previous.sameGeometryPolicy(next);
            if(applyStyleAfterSave!=null){
                boolean canResizeNow=started&&!paused&&!stopped&&service!=null&&!windows.isEmpty();
                if(canResizeNow){
                    pendingImeCompatResize=false;
                    main.removeCallbacks(flushPendingImeCompat);
                }else if(policyChanged){
                    pendingImeCompatResize=true;
                }
                applyingImeCompatResize=policyChanged;
                try{
                    applyStyleAfterSave.run();
                }finally{
                    applyingImeCompatResize=false;
                }
                safeComplete.run();
                return;
            }
            if(policyChanged){
                pendingImeCompatResize=true;
                flushPendingImeCompatResize();
            }
            safeComplete.run();
        },error->{
            savingImeCompatPackages.remove(imePackage);
            saveFailed(error);
            if(!ending&&applyStyleAfterSave!=null)applyStyleAfterSave.run();
            safeComplete.run();
        });
    }
    private String imeDisplayLabel(String imePackage){
        if(imePackage==null||imePackage.isEmpty())return "";
        try{
            android.content.pm.PackageManager pm=getPackageManager();
            CharSequence label=pm.getApplicationLabel(pm.getApplicationInfo(imePackage,0));
            if(label!=null&&label.length()>0)return label.toString();
        }catch(Throwable ignored){}
        return imePackage;
    }
    private void flushPendingImeCompatResize(){
        if(!pendingImeCompatResize||ending)return;
        if(!started||paused||stopped||(!externalStageActive()&&deferSceneRelayout())||service==null||windows.isEmpty())return;
        if(trackingRail||dockDragging||movingWindow!=null||splitPreview!=null){
            main.removeCallbacks(flushPendingImeCompat);
            main.postDelayed(flushPendingImeCompat,180);
            return;
        }
        pendingImeCompatResize=false;
        main.removeCallbacks(flushPendingImeCompat);
        ImeCanvasCompat.Resolution resolution=currentImeCompat();
        android.util.Log.i("WorkbenchScene","IME_COMPAT_CHANGED scope="+resolution.scope
                +" source="+resolution.source+" ime="+activeDefaultIme);
        applyingImeCompatResize=true;
        try{
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),
                    true,presentation.workspaceFullscreen(),false);
        }finally{
            applyingImeCompatResize=false;
        }
    }
    private boolean nativePixelCanvas(AppWindow w){return w.qualityChosen&&w.nativePixels;}
    private StageLayout.Bounds presentCanvas(StageLayout.Bounds pane,AppWindow w,boolean fill){
        if(w.plannedShape==ViewportPlanner.Shape.LANDSCAPE_16_9)
            return StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight);
        if(w.portraitCanvas)return StageLayout.fitPortraitCanvas(pane,w.canvasWidth,w.canvasHeight,
                nativePixelCanvas(w)&&!w.canvasDpiPixelScaled);
        if(nativePixelCanvas(w)&&StageLayout.fitsAtNativeScale(pane,w.canvasWidth,w.canvasHeight))
            return StageLayout.fitCanvasAtNativeScale(pane,w.canvasWidth,w.canvasHeight);
        return fill?pane:StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight);
    }
    private StageLayout.Bounds windowTarget(AppWindow w,ParallelLayout tiles,OpenCanvasLayout ocLayout){
        if(desktopMode()&&desktop.get(w.windowId)!=null)
            return desktop.get(w.windowId).fittedContent(w.canvasWidth,w.canvasHeight);
        if(spatialMode()){
            SpatialCanvasSession.Tile tile=spatial.get(w.windowId);
            if(tile!=null)return new StageLayout.Bounds(tile.left,tile.top,tile.right,tile.bottom);
        }
        if(hyperMode()){
            StageLayout.Bounds pane=ribbon.layout(ribbon.resizingWindow()!=null).boundsOf(w.windowId);
            if(pane!=null){
                StageLayout.Bounds target=WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                        ? StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight):presentCanvas(pane,w,true);
                // Even-pixel native canvases may leave one spare pixel. Keep it at the seam.
                if(hyperSession.usesPairSplitOrSingle()&&pane.left==0&&target.left==1&&pane.width()-target.width()<2f)
                    return new StageLayout.Bounds(0f,target.top,target.width(),target.bottom);
                return target;
            }
        }
        if(tiles!=null){
            int index=parallelTile(w);
            if(index>=0){
                WorkspaceCard card=slots.card(w.id);
                StageLayout.Bounds pane=ParallelLayout.member(tiles.tile(index),memberIndex(w,card),card,dp(ParallelLayout.MEMBER_GUTTER_DP));
                return WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                        ? StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight):presentCanvas(pane,w,true);
            }
        }
        if(ocLayout!=null){
            int slot=openCanvasSlot(w);
            if(slot>=0){
                return openCanvasMemberBounds(w,ocLayout.screenBounds(slot));
            }
        }
        boolean oneStep=oneStepMode()&&oneStepController!=null;
        StageLayout.Bounds slotTarget;
        if(oneStep){
            if(oneStepVideo.owns(w.id))return oneStepController.layout().videoBounds(oneStepController.openProgress());
            slotTarget=slots.primaryCard(w.id)
                    ?oneStepController.presentedPrimaryBounds()
                    :oneStepController.presentedSideBounds(Math.max(0,oneStepSlot(w)-1));
        }else{
            slotTarget=cardTarget(w);
        }
        WorkspaceCard card=slots.card(w.id);
        StageLayout.Bounds pane=oneStep&&card!=null&&card.apps.size()>1&&!card.effectiveFreeform()
                ?oneStepMember(w,previewing(w)?splitPreview:presentedSplit(card),slotTarget)
                :memberBounds(w,slotTarget);
        if(previewingMember(w))return w.portraitCanvas
                ?StageLayout.fitPortraitCanvas(pane,w.canvasWidth,w.canvasHeight,
                        nativePixelCanvas(w)&&!w.canvasDpiPixelScaled):pane;
        // Collapsing the rail does not resize the live app. Preserve the entire buffer,
        // including bottom actions, when the available rectangle changes aspect ratio.
        if(oneStep&&oneStepController.openProgress()<1f&&slots.primaryCard(w.id)&&!card.effectiveFreeform())
            return presentCanvas(pane,w,false);
        // cardTarget has already resolved geometry for the current stage.
        boolean sideCoverCrop=!slots.primaryCard(w.id)&&!w.portraitCanvas
                &&!card.effectiveFreeform()&&card.apps.size()==1
                &&(oneStep||geometry.horizontalRail()||workspaceMode()==WorkspaceMode.STAGE)
                &&(w.canvasStale||StageLayout.needsCoverCrop(pane.width(),pane.height(),w.canvasWidth,w.canvasHeight));
        boolean awaitingRotation=isAwaitingRotationFrame(w);
        boolean oneStepFill=oneStep&&(!slots.primaryCard(w.id)
                ?(!card.effectiveFreeform()&&!awaitingRotation
                        &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component))
                :WindowCanvasPolicy.fillOneStepPrimary(card.effectiveFreeform(),awaitingRotation,
                        WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component),
                        w.canvasImeHeightClamped,pane.width(),pane.height(),w.canvasWidth,w.canvasHeight));
        if(slots.primaryCard(w.id)&&!card.effectiveFreeform()
                &&w.requestedCanvas!=null&&w.inputResize!=null&&w.inputResize.stageSplit
                &&!w.requestedCanvas.portraitCompatibility&&!w.requestedImeHeightClamped
                &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                &&w.plannedShape!=ViewportPlanner.Shape.LANDSCAPE_16_9){
            return pane;
        }
        boolean fill=sideCoverCrop||oneStepFill
                ||slots.primaryCard(w.id)&&!card.effectiveFreeform()&&!awaitingRotation
                &&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                &&!w.canvasImeHeightClamped
                &&((stylePreviewing||(styleResizeFillPending&&w.requestedCanvas!=null))&&!w.portraitCanvas
                   ||(!oneStep||oneStepFill)&&(presentation.workspaceFullscreen()||presentation.stageEnlarged())&&!w.fullscreenCanvasFailed
                   ||w.requestedCanvas!=null&&card.id.equals(fullscreenContentCard));
        return presentCanvas(pane,w,fill);
    }
    private boolean isAwaitingRotationFrame(AppWindow w){
        return w.directRotation.awaiting(w.requestedCanvas,w.canvasCommits.fitted(w.requestedCanvas));
    }
    private boolean canvasSettling(){
        for(AppWindow w:windows)if((!parallelMode()||parallelTile(w)>=0)&&(!hyperMode()||isHyperWindowOnScreen(w.windowId))&&(!openCanvasMode()||openCanvasSlot(w)>=0)&&(!desktopMode()||desktop.visible(w.windowId))&&(w.fullscreenPreview!=null||w.resizeVeilUpdate!=null||w.requestedCanvas!=null&&!w.canvasCommits.interactionDeferred()))return true;
        return false;
    }

    private boolean imeSceneSettled(){
        WindowInsets insets=scene.getRootWindowInsets();
        return started&&!ending&&!paused&&!stopped&&!externalPicker&&!restoring&&!animating&&lastFrameNanos==0
                &&!resizing&&!layoutDirty&&!canvasSettling()&&!trackingRail&&!dockDragging&&!hyperLift.active()&&!ribbon.moving()&&!canvasController.peekDragging()
                &&movingWindow==null&&splitPreview==null
                &&!WindowCompat.isImeVisible(insets)
                &&(activeDialog==null||!activeDialog.isShowing())&&!dockPopover.isShowing()
                &&(railRadialMenu==null||!railRadialMenu.isShowing());
    }

    private boolean portraitSceneSettled(){
        return imeSceneSettled()&&!floatingControlsMode();
    }

    private void scheduleImeProbe(AppWindow w,long delayMs){
        if(w==null||ending||paused||stopped)return;
        w.portraitProbedAt=0;
        main.removeCallbacks(portraitTick);
        main.postDelayed(portraitTick,delayMs);
    }

    private boolean canProbeActivity(AppWindow w){
        return w!=null&&w.ready&&w.frames>0&&w.display>0&&!w.removed&&!w.closing&&!w.touching&&!w.activityPaused;
    }

    private boolean canInspectPortrait(AppWindow w){
        return canProbeActivity(w)&&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component);
    }

    // Probe and apply against the same visible panes, including a former IME owner.
    private boolean imeResizeTarget(AppWindow w){
        if(parallelMode())return parallelTile(w)>=0;
        if(hyperMode())return isHyperWindowOnScreen(w.windowId);
        if(openCanvasMode())return openCanvasSlot(w)>=0;
        if(desktopMode())return desktop.visible(w.windowId);
        if(spatialMode())return spatial.isVisible(w.windowId);
        return slots.primaryCard(w.id);
    }

    private void checkPortraitCompatibility(){
        if(ending||paused||stopped||windows.isEmpty())return;
        AppWindow focused=inputTarget();
        long probeDelay=activityProbe.nextDelayMs(SystemClock.uptimeMillis(),focused!=null&&focused.portraitImeVisible);
        main.postDelayed(portraitTick,probeDelay);
        if(!imeSceneSettled()){portraitHint.hide();secureWindowBanner.hide();imeCompatBanner.hide();return;}
        if(service==null||focused==null||focused.display!=imeBannerDisplay)imeCompatBanner.hide();
        if(service==null||portraitProbePending)return;
        AppWindow next=null;
        boolean allowPortrait=!floatingControlsMode();
        List<AppWindow> updates=null;
        for(AppWindow w:windows){
            if(!canInspectPortrait(w))continue;
            // A local keyboard can disappear as focus moves to a neighbouring display.
            // Recheck its cached visible bit on the existing schedule, before a later resize.
            boolean previousIme=w!=focused&&w.bufferEdge==0&&w.portraitImeVisible;
            boolean checkIme=(w.imeResize.needsProbe()||previousIme)&&imeResizeTarget(w);
            if(w.portraitChoiceChanged&&!w.portraitImeVisible){
                w.portraitChoiceChanged=false;
                if(updates==null)updates=new ArrayList<>();
                updates.add(w);
            }
            if(checkIme||w==focused||allowPortrait&&(w.portraitCanvas||w.displayProfile.mode!=AppDisplayProfile.Mode.AUTO)){
                if(next==null||w.portraitProbedAt<next.portraitProbedAt)next=w;
            }
        }
        if(updates!=null){
            portraitHint.hide();
            secureWindowBanner.hide();
            imeCompatBanner.hide();
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                    presentation.workspaceFullscreen(),false,updates,false);
            if(resizing)return;
        }
        updateSecureWindowBanner();
        if(allowPortrait)updatePortraitHint(primary());
        else portraitHint.hide();
        if(phoneImeTap!=null&&focused!=null&&phoneImeTap.display==focused.display
                &&phoneImeTapCurrent(phoneImeTap,focused)&&canProbeActivity(focused)){
            next=focused;
        }
        if(next==null&&canProbeActivity(focused))next=focused;
        if(next!=null)probePortraitLayout(next);
    }

    private void handleCrossAppHandoff(Bundle report){
        String targetWindowId=report.getString("handoffWindowId");
        AppWindow target=null;
        if(targetWindowId!=null){
            for(AppWindow candidate:windows)if(targetWindowId.equals(candidate.windowId)){target=candidate;break;}
        }
        if(target==null||target.removed||target.closing||!target.ready
                ||target.display!=report.getInt("handoffDisplayId",target.display))return;
        if(report.getBoolean("handoffResumed")){
            long frameAfter=report.getLong("handoffFrameAfterNanos",System.nanoTime());
            railActivity.resumed(target.display);
            if(report.getBoolean("handoffReplaced")){
                // The paused preview belongs to a finished task. Do not enlarge it over
                // the replacement, even when the latter has only submitted one frame.
                target.clearRailFrame();
                target.beginWakeTransition(frameAfter,target.frames,true);
            }else target.awaitRailFrame(frameAfter);
            finishRailWake(target);
            railActivityFailed=false;
            applyFrame();
        }
        lastTouchUpAt=0;
        android.util.Log.i("WorkbenchScene","CROSS_APP_SELECT window="+target.windowId+" display="+target.display);
        select(target);
    }

    private void probePortraitLayout(AppWindow w){
        IWorkbenchService remote=service;
        int display=w.display,revision=w.canvasRevision,width=w.canvasWidth,height=w.canvasHeight;
        int inputGeneration=w.portraitInputGeneration;
        String polledImePackage=ImeCanvasCompat.packageOf(activeDefaultIme);
        int polledImeGeneration=activeImeGeneration;
        w.portraitProbedAt=SystemClock.uptimeMillis();
        portraitProbePending=true;
        PhoneImeTap tap=phoneImeTap;
        long focusTicket=focusGate.revision();
        boolean checkPhoneIme=tap!=null&&phoneImeTapCurrent(tap,w)
                &&(tap.hide?phoneImeVisible():!phoneImeVisible())
                &&SystemClock.uptimeMillis()-tap.uptimeMs>=tap.delay();
        worker.execute(()->{
            Bundle response=null;
            if(checkPhoneIme){
                try{response=remote.liveActivityLayoutForPhoneIme(display,tap.elapsedMs,tap.wallMs,session);}
                catch(RemoteException|RuntimeException|LinkageError unsupported){/* Older helper. */}
            }
            if(response!=null&&response.getBoolean("showPhoneIme")&&!HostImeLayer.allowSoftKeyboard(this))
                response.remove("showPhoneIme");
            try{if(response==null||response.isEmpty())response=remote.liveActivityLayout(display,session);}
            catch(Exception error){response=Bundle.EMPTY;}
            Bundle report=response;
            main.post(()->{
                portraitProbePending=false;
                // A Back action or another tap can supersede this request while the worker runs.
                boolean currentImeTap=checkPhoneIme&&phoneImeTap==tap;
                if(ending||paused||stopped||service!=remote)return;
                if(w==inputTarget()&&w.display==display&&inputGeneration==w.portraitInputGeneration)
                    focusGate.confirm(focusTicket,display,report!=null&&report.getBoolean("inputFocusConfirmed"));
                if(tap!=null&&phoneImeTap==tap){
                    if(!phoneImeTapCurrent(tap,tap.target)||(tap.hide?!phoneImeVisible():phoneImeVisible()))
                        phoneImeTap=null;
                    else if(currentImeTap){
                        phoneImeTap=!tap.hide&&!tap.last&&report!=null&&report.getBoolean("recheckPhoneIme")
                                ?tap.finalCheck():null;
                    }
                }
                if(phoneImeTap!=null){
                    long wait=PhoneImeRecovery.probeRemainingDelayMs(
                            phoneImeTap.uptimeMs,SystemClock.uptimeMillis(),phoneImeTap.delay());
                    main.removeCallbacks(portraitTick);
                    main.postDelayed(portraitTick,wait);
                }
                if(report!=null&&report.getBoolean("handoff")){
                    handleCrossAppHandoff(report);
                    return;
                }
                if(!w.removed&&!w.closing&&w.display==display&&report!=null
                        &&report.containsKey("requestedOrientation")){
                    w.requestedOrientation=report.getInt("requestedOrientation",
                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                    if(!paused&&!stopped&&w.portraitInputGeneration==inputGeneration&&w.id==slots.primary()){
                        miniProgramDisplay=AppOrientationPolicy.isMiniProgram(w.packageName,
                                report.getString("component"))?display:-1;
                    }
                    syncAppRequestedOrientation();
                }
                if(!w.removed&&!w.closing&&w.display==display){
                    boolean available=report!=null&&report.getBoolean("restorePictureInPicture");
                    if(w.pictureRestoreAvailable!=available){
                        w.pictureRestoreAvailable=available;
                        updateSecureWindowBanner();
                    }
                }
                if(!w.removed&&!w.closing&&w.display==display&&report!=null
                        &&report.containsKey("secureWindowKind")){
                    int secureKind=report.getInt("secureWindowKind",SecureWindowPolicy.KIND_NONE);
                    String secureComponent=report.getString("component");
                    int previousKind=w.secureWindow.kind();
                    w.secureWindow.observe(secureKind,secureComponent);
                    if(previousKind!=w.secureWindow.kind()){
                        if(w.mirror!=null)w.mirror.syncBacking();
                        if(w.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE){
                            w.clearFullscreenPreview();
                            discardProtectedFrames(w);
                            w.revokeColdProbe(w.coldHandoff);
                        }
                        if(w.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE&&(hyperMode()||openCanvasMode())){
                            if(hyperMode()&&w.railPreview!=null){
                                w.clearRailFrame();
                                syncResizeVeil();
                            }
                        }
                        android.util.Log.i("WorkbenchScene","SECURE_WINDOW window="+w.windowId
                                +" display="+display+" kind="+secureKind+" cmp="+secureComponent);
                    }
                    updateSecureWindowBanner();
                }
                if(windows.size()>1&&w==inputTarget()&&lastTouchUpAt>0){
                    long sinceTouch=SystemClock.uptimeMillis()-lastTouchUpAt;
                    // A lazy placeholder cannot own a displaced task. Still recheck a missing or
                    // stale report, IME transitions and protected content on a single real display.
                    if(sinceTouch>=150&&sinceTouch<700&&(hasOtherLiveDisplay(w)||report==null
                            ||!report.getBoolean("success")||w.portraitInputGeneration!=inputGeneration
                            ||w.imeResize.needsProbe()||w.portraitImeVisible||report.getBoolean("imeVisible")
                            ||!report.containsKey("imeVisible")||!report.containsKey("secureWindowKind")
                            ||SecureWindowPolicy.isProtected(w.secureWindow.kind()))){
                        lastTouchUpAt=0;
                        long recheckDelay=phoneImeTap!=null
                                ?PhoneImeRecovery.effectiveProbeDelayMs(
                                        phoneImeTap.uptimeMs,SystemClock.uptimeMillis(),
                                        phoneImeTap.delay(),350L)
                                :350L;
                        main.removeCallbacks(portraitTick);
                        main.postDelayed(portraitTick,recheckDelay);
                    }
                }
                if(currentImeTap&&report!=null&&imeSceneSettled()&&canProbeActivity(w)&&w.display==display
                        &&inputGeneration==w.portraitInputGeneration&&phoneImeTapCurrent(tap,w)){
                    if(!tap.hide&&report.getBoolean("showPhoneIme")&&!phoneImeVisible())recoverTapKeyboard(tap);
                    else if(tap.hide&&report.getBoolean("hidePhoneIme")&&phoneImeVisible())dismissExternalPhoneIme();
                }
                if(!imeSceneSettled()||!canInspectPortrait(w)
                        ||w.display!=display||revision!=w.canvasRevision||width!=w.canvasWidth||height!=w.canvasHeight
                        ||inputGeneration!=w.portraitInputGeneration||polledImeGeneration!=activeImeGeneration)return;
                String component=report==null?null:report.getString("component");
                w.portraitSourceValid=component!=null&&report.getBoolean("success")
                        &&report.getInt("canvasWidth")==width&&report.getInt("canvasHeight")==height
                        &&report.getInt("densityDpi")==w.canvasDensity;
                boolean previousIme=w.portraitImeVisible;
                w.portraitImeKnown=report!=null&&report.containsKey("imeVisible");
                w.imeInsetTop=w.portraitImeKnown?report.getFloat("imeInsetTop",1f):1f;
                if(w.portraitImeKnown||!w.imeResize.needsProbe())
                    w.portraitImeVisible=report!=null&&report.getBoolean("imeVisible");
                boolean imeWidthOverflow=report!=null&&report.getBoolean("imeWidthOverflow");
                if(previousIme!=w.portraitImeVisible){w.syncOutline();refreshPrimaryGrips(w);if(desktopMode()){drawDesktopWindows();syncDisplayMirrors();}}
                if(hyperMode()&&w.windowId.equals(hyperSession.focusedWindowId()))updateHandleActions();
                // Only a fresh report can show the banner, never cached visibility after a switch.
                if(ImeCanvasCompat.isCurrentImeProbe(
                        polledImePackage,polledImeGeneration,activeDefaultIme,activeImeGeneration)){
                    if(w.portraitImeVisible&&imeWidthOverflow&&w.bufferEdge==0){
                        recordRuntimeImeWidthOverflow(w,polledImePackage);
                    }
                    if(w==inputTarget())updateImeCompatBanner(w,polledImePackage);
                }
                if(!floatingControlsMode()&&w.portraitSourceValid&&!w.portraitImeVisible){
                    boolean fixedPortrait=AppOrientationPolicy.isEffectiveFixedPortrait(
                            report.getBoolean("fixedPortrait"),w.requestedOrientation);
                    PortraitCompatibility.ActivityLayout layout=new PortraitCompatibility.ActivityLayout(component,
                            fixedPortrait,report.getBoolean("letterboxed"),
                            report.getInt("left"),report.getInt("top"),report.getInt("right"),report.getInt("bottom"));
                    if(w.portraitLayout.observe(layout,width,height))
                        w.portraitChoiceChanged=true;
                }
                // The probe already checked display, generation and gestures. Do not wait another idle interval.
                if(w.imeResize.ready(w.portraitImeKnown,w.portraitImeVisible)&&imeResizeTarget(w)){
                    w.portraitChoiceChanged=false;
                    resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),true,
                            presentation.workspaceFullscreen(),false,java.util.Collections.singletonList(w),true);
                }
                if(!floatingControlsMode()&&w==primary())updatePortraitHint(w);
            });
        });
    }

    private void syncAppRequestedOrientation(){
        if(rotationController==null)return;
        WorkspaceMode mode=workspaceMode();
        boolean external=externalPresenter!=null&&externalPresenter.hasExtendedSession();
        AppWindow mainWindow=floatingControlsMode()?null:primary();
        WorkspaceCard card=mainWindow==null?null:slots.card(mainWindow.id);
        boolean primaryValid=mainWindow!=null&&!mainWindow.removed&&!mainWindow.closing
                &&!mainWindow.failed&&mainWindow.ready&&card!=null;
        int primaryCardApps=card==null?0:card.apps.size();
        boolean videoPinned=oneStepVideo.active();
        // Never restore a mini-program lock from a side card. Its top task can change while paused.
        if(miniProgramDisplay>=0&&(!primaryValid||primaryCardApps!=1||mainWindow.display!=miniProgramDisplay
                ||external||(mode==WorkspaceMode.ONE_STEP&&videoPinned)))miniProgramDisplay=-1;
        boolean miniProgram=miniProgramDisplay>=0;
        boolean railHidden=railHidden();
        int openCards=slots.size();
        boolean tracked=AppOrientationPolicy.tracksWorkbenchAppOrientation(
                mode,external,primaryValid,primaryCardApps,openCards,railHidden,videoPinned,miniProgram);
        AppOrientationPolicy.Request request=AppOrientationPolicy.resolveWorkbenchAppRequest(
                mode,external,primaryValid,primaryCardApps,openCards,railHidden,videoPinned,miniProgram,
                primaryValid?mainWindow.requestedOrientation:android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        rotationController.setAppRequestedOrientation(tracked?mainWindow.id:-1,request);
    }

    private boolean canShowSecureBanner(AppWindow w){
        return w!=null&&w.ready&&w.display>0&&!w.removed&&!w.closing&&!w.activityPaused
                &&!stageSurfaceBlocksInput(w)&&w.secureWindow.shouldShow();
    }

    private int bannerTopInset(StageLayout.Bounds pane){
        return dp(12);
    }

    private boolean canRestorePicture(AppWindow w){
        return w!=null&&w.pictureRestoreAvailable&&!w.pictureRestorePending&&canProbeActivity(w)
                &&imeResizeTarget(w)&&!stageSurfaceBlocksInput(w)&&!SecureWindowPolicy.isProtected(w.secureWindow.kind());
    }

    private void restoreWindowPicture(AppWindow w){
        IWorkbenchService remote=service;
        if(remote==null||ending||paused||stopped||inputTarget()!=w||!canRestorePicture(w))return;
        int display=w.display;
        w.pictureRestorePending=true;
        secureWindowBanner.hide();
        worker.execute(()->{
            boolean restored=false;
            try{restored=remote.restoreLivePictureInPicture(display,w.windowId,session);}
            catch(Exception unavailable){android.util.Log.w("WorkbenchScene","PiP restore unavailable",unavailable);}
            boolean success=restored;
            main.post(()->{
                w.pictureRestorePending=false;
                if(ending||paused||stopped||service!=remote||w.removed||w.closing||w.display!=display)return;
                w.pictureRestoreAvailable=false;
                if(!success)notice("未能还原画中画，可回桌面再进入工作台");
                main.removeCallbacks(portraitTick);
                main.post(portraitTick);
            });
        });
    }

    private void updateSecureWindowBanner(){
        if(secureWindowBanner==null)return;
        if(!imeSceneSettled()||desktop.moving()||spatialMode()&&(board.moving()||spatial.preview())){secureWindowBanner.hide();return;}
        AppWindow candidate=null;
        AppWindow focused=inputTarget();
        if(canShowSecureBanner(focused)){
            candidate=focused;
        }else if(canRestorePicture(focused)){
            StageLayout.Bounds pane=windowTarget(focused,parallelMode()?parallelLayout(true):null,
                    openCanvasMode()?canvasController.layout():null);
            portraitHint.hide();
            if(imeCompatBanner!=null)imeCompatBanner.hide();
            secureWindowBanner.showPictureRestore(pane,bannerTopInset(pane),()->restoreWindowPicture(focused));
            return;
        }else if(parallelMode()){
            for(AppWindow w:windows){
                if(parallelTile(w)>=0&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }else if(desktopMode()){
            // A lower window may be covered. Never overlay its prompt on another app.
            secureWindowBanner.hide();
            return;
        }else if(spatialMode()){
            for(AppWindow w:windows){
                if(spatial.isVisible(w.windowId)&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }else if(hyperMode()){
            for(AppWindow w:windows){
                if(isHyperWindowOnScreen(w.windowId)&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }else if(openCanvasMode()){
            for(AppWindow w:windows){
                if(openCanvasSlot(w)>=0&&!w.parallelHidden&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }else{
            for(AppWindow w:windows){
                if(slots.primaryCard(w.id)&&canShowSecureBanner(w)){candidate=w;break;}
            }
        }
        if(candidate==null){secureWindowBanner.hide();return;}
        StageLayout.Bounds pane=windowTarget(candidate,parallelMode()?parallelLayout(true):null,openCanvasMode()?canvasController.layout():null);
        int topInset=bannerTopInset(pane);
        AppWindow target=candidate;
        portraitHint.hide();
        if(imeCompatBanner!=null)imeCompatBanner.hide();
        secureWindowBanner.show(pane,topInset,target.secureWindow.kind(),
                ()->openOnPhysicalDisplay(target),
                ()->{
                    target.secureWindow.dismiss();
                    secureWindowBanner.hide();
                    if(physicalSupported)notice(getString(R.string.secure_window_dismiss_hint));
                });
    }

    private void updateImeCompatBanner(AppWindow w,String pkg){
        if(imeCompatBanner==null)return;
        if(!imeSceneSettled()||(secureWindowBanner!=null&&secureWindowBanner.getVisibility()==View.VISIBLE)){
            imeCompatBanner.hide();return;
        }
        if(w==null||!canInspectPortrait(w)||!w.portraitImeKnown||w.requestedCanvas!=null||w.canvasHasAppDpiOverride){
            imeCompatBanner.hide();return;
        }
        if(!w.portraitImeVisible){
            imeCompatBanner.hide();
            // Reuse the settled, generation-checked IME report. No extra probe on layout or input.
            if(!w.canvasImeHeightClamped||imeHeightNotice.shown()||workspaceMode()!=WorkspaceMode.STAGE
                    ||w!=primary()||externalStageActive()||w.canvasStale||w.imeResize.needsProbe()
                    ||pendingImeCompatResize||savingImeCompatPackages.contains(pkg)||stageSurfaceBlocksInput(w))return;
            WorkspaceCard primaryCard=slots.card(w.id);
            if(primaryCard!=null&&primaryCard.apps.size()==1&&!primaryCard.effectiveFreeform()
                    &&imeHeightNotice.take(currentImeCompat(),target(0),windowTarget(w))){
                Toast.makeText(this,R.string.ime_compat_height_notice,Toast.LENGTH_LONG).show();
            }
            return;
        }
        WorkspaceCard card=slots.card(w.id);
        boolean freeform=card!=null&&card.effectiveFreeform();
        boolean standalone=!floatingControlsMode()&&card!=null&&card.apps.size()==1;
        boolean localIme=!externalStageActive()&&w.bufferEdge==0&&w.plannedBufferEdge==0
                &&!LiveCanvasPolicy.stableCanvasAllowed(android.os.Build.MANUFACTURER,android.os.Build.DEVICE,
                        android.os.Build.VERSION.SDK_INT,w.packageName);
        CanvasSize current=CanvasSize.nativeDisplay(w.canvasWidth,w.canvasHeight,w.canvasDensity);
        if(w.portraitCanvas)current=current.asPortraitCompatibility();
        ImeCanvasCompat.PromptReason reason=ImeCanvasCompat.promptReason(
                activeDefaultIme,imeWidthCompatOverrides,runtimeOverflowImes,
                w.phonePaneBase!=null?w.phonePaneBase:current,w.imeDisplayWidth,w.imeDisplayHeight,w.imeDisplayDensity,
                nativePixelCanvas(w),localIme,freeform,standalone,true);
        if(reason==ImeCanvasCompat.PromptReason.NONE){
            imeCompatBanner.hide();return;
        }
        if(pkg.isEmpty()||savingImeCompatPackages.contains(pkg)){imeCompatBanner.hide();return;}
        StageLayout.Bounds pane=windowTarget(w,parallelMode()?parallelLayout(true):null,openCanvasMode()?canvasController.layout():null);
        int topInset=bannerTopInset(pane);
        boolean clampHeight=ImeCanvasCompat.clampsHeightOnEnable(pkg);
        portraitHint.hide();
        imeBannerDisplay=w.display;
        imeCompatBanner.show(pane,topInset,reason,clampHeight,
                ()->{
                    imeCompatBanner.hide();
                    saveImeWidthCompat(pkg,cn.paperfly.workbench.model.ImeWidthCompatChoice.ALIGN_WIDTH,null);
                },
                ()->{
                    imeCompatBanner.hide();
                    saveImeWidthCompat(pkg,cn.paperfly.workbench.model.ImeWidthCompatChoice.NATIVE_1_1,null);
                });
    }

    private void updatePortraitHint(AppWindow w){
        if(imeCompatBanner.getVisibility()==View.VISIBLE||secureWindowBanner!=null&&secureWindowBanner.getVisibility()==View.VISIBLE){
            portraitHint.hide();return;
        }
        WorkspaceCard card=w==null?null:slots.card(w.id);
        if(!canInspectPortrait(w)||card==null||card.effectiveFreeform()
                ||!w.portraitImeKnown||w.portraitChoiceChanged
                ||savingPortraitChoices.contains(w.packageName)){
            portraitHint.hide();return;
        }
        if(w.portraitImeVisible){
            if(w.imeResize.panelChanged()&&workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive()
                    &&card.apps.size()==1&&w==inputTarget()){
                portraitHint.show(memberBounds(w,target(0)),windowTarget(w),
                        PortraitLayoutHint.Mode.WAIT_FOR_IME,null,null);
            }else portraitHint.hide();
            return;
        }
        AppDisplayProfile savedProfile=displayProfiles.getOrDefault(w.packageName,AppDisplayProfile.DEFAULT);
        if(w.portraitCanvas){
            StageLayout.Bounds outer=memberBounds(w,target(0)),content=windowTarget(w);
            if(!presentation.workspaceFullscreen()&&!w.portraitFullscreenHintDismissed
                    &&PortraitCompatibility.needsMoreHeight(w.canvasWidth,stageDensityDpi())){
                portraitHint.show(outer,content,PortraitLayoutHint.Mode.SUGGEST_FULLSCREEN,
                        ()->{if(primary()==w&&portraitSceneSettled())setFullscreen(true);},
                        ()->{w.portraitFullscreenHintDismissed=true;portraitHint.hide();});
                return;
            }
            if(!w.expandHintDismissed&&ViewportPlanner.shouldPromptExpandToFill(
                    w.appTier,w.plannedShape,!savedProfile.isDefault(),outer,content)){
                AppDisplayProfile.Mode keepMode=w.plannedShape==ViewportPlanner.Shape.MODERATE_3_4
                        ?AppDisplayProfile.Mode.MODERATE:AppDisplayProfile.Mode.PORTRAIT;
                portraitHint.show(outer,content,PortraitLayoutHint.Mode.SUGGEST_FILL,
                        ()->chooseDisplayModeFromHint(w,AppDisplayProfile.Mode.FILL),
                        ()->{w.expandHintDismissed=true;chooseDisplayModeFromHint(w,keepMode);});
                return;
            }
        }else if(w.portraitSourceValid&&savedProfile.mode==AppDisplayProfile.Mode.AUTO
                &&w.portraitLayout.isNarrowLetterbox(w.canvasWidth,w.canvasHeight,w.canvasDensity)
                &&w.portraitLayout.canAdapt(w.canvasWidth,w.canvasHeight,w.canvasDensity)){
            StageLayout.Bounds pane=windowTarget(w);
            portraitHint.show(pane,w.portraitLayout.content(pane,w.canvasWidth,w.canvasHeight),
                    PortraitLayoutHint.Mode.SUGGEST_PORTRAIT,
                    ()->chooseDisplayModeFromHint(w,AppDisplayProfile.Mode.PORTRAIT),
                    ()->chooseDisplayModeFromHint(w,AppDisplayProfile.Mode.FILL));
            return;
        }
        portraitHint.hide();
    }

    private void chooseDisplayModeFromHint(AppWindow w,AppDisplayProfile.Mode mode){
        if(primary()==w&&portraitSceneSettled()&&canInspectPortrait(w)){
            AppDisplayProfile currentProfile=displayProfiles.getOrDefault(w.packageName,AppDisplayProfile.DEFAULT);
            saveDisplayProfile(w.packageName,currentProfile.withMode(mode));
        }
    }

    private void saveDisplayProfile(String packageName,AppDisplayProfile profile){
        saveDisplayProfile(packageName,profile,null);
    }
    // Preferences remain per package. The spatial menu only resizes the selected live instance.
    private void saveDisplayProfile(String packageName,AppDisplayProfile profile,AppWindow targetWindow){
        if(!savingPortraitChoices.add(packageName))return;
        portraitHint.hide();
        persistence.setDisplayProfile(packageName,profile,library->{
            savingPortraitChoices.remove(packageName);
            if(ending)return;
            portraitChoices=library.portraitChoices;
            displayProfiles=library.displayProfiles;
            AppDisplayProfile committed=displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
            for(AppWindow candidate:windows){
                if(!candidate.removed&&candidate.packageName.equals(packageName)
                        &&(targetWindow==null||candidate==targetWindow&&!candidate.closing)){
                    candidate.displayProfile=committed;
                    candidate.portraitChoice=committed.toPortraitChoice();
                    candidate.portraitChoiceChanged=true;
                    candidate.explicitDensityChange=true;
                    candidate.portraitFullscreenHintDismissed=false;
                    candidate.expandHintDismissed=false;
                    candidate.portraitProbedAt=0;
                }
            }
            if(!paused&&!stopped){main.removeCallbacks(portraitTick);main.post(portraitTick);}
        },message->{
            savingPortraitChoices.remove(packageName);
            if(!ending)Toast.makeText(this,message,Toast.LENGTH_LONG).show();
        });
    }
    private void finishSplitPreview(){
        if(!splitCommitting||resizing||splitDivider.dragging())return;
        for(AppWindow w:windows)if(w.requestedCanvas!=null&&previewing(w))return;
        splitCommitting=false;if(splitPreview!=null){splitPreview=null;arrange(true);}
    }
    private final float[] oneStepCardBounds=new float[4];
    private boolean fillCardBounds(WorkspaceCard card,float[] out){
        float left=Float.POSITIVE_INFINITY,top=Float.POSITIVE_INFINITY,right=Float.NEGATIVE_INFINITY,bottom=Float.NEGATIVE_INFINITY;
        for(AppWindow member:windows){
            if(slots.card(member.id)!=card)continue;
            float x=(float)(member.x.value+member.sweep.value),y=(float)(member.y.value+member.sweepY.value);
            left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x+(float)member.width.value);bottom=Math.max(bottom,y+(float)member.height.value);
        }
        if(left>right||top>bottom)return false;
        out[0]=left;out[1]=top;out[2]=right;out[3]=bottom;
        return true;
    }
    private StageLayout.Bounds currentCardBounds(WorkspaceCard card){
        float left=Float.POSITIVE_INFINITY,top=Float.POSITIVE_INFINITY,right=Float.NEGATIVE_INFINITY,bottom=Float.NEGATIVE_INFINITY;
        for(AppWindow member:windows){
            if(slots.card(member.id)!=card)continue;
            float x=(float)(member.x.value+member.sweep.value),y=(float)(member.y.value+member.sweepY.value);
            left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x+(float)member.width.value);bottom=Math.max(bottom,y+(float)member.height.value);
        }
        return new StageLayout.Bounds(left,top,right,bottom);
    }
    private List<AppWindow> cardMembers(AppWindow w){
        List<AppWindow> result=new ArrayList<>();WorkspaceCard card=slots.card(w.id);for(AppWindow member:windows)if(slots.card(member.id)==card)result.add(member);return result;
    }
    private List<String> namedSlotIds,slotNames;
    private void syncCardNames(){
        if(namingDefinition!=draft.snapshot()||namingCount!=windows.size()){
            namedSlotIds=null;
            namingDefinition=draft.snapshot();namingCount=windows.size();cardNames.clear();
            for(WorkspaceCard item:namingDefinition.cards){List<String> names=new ArrayList<>();
                for(cn.paperfly.workbench.model.AppTarget app:item.apps)for(AppWindow member:windows)if(member.windowId.equals(app.id))names.add(member.name);
                cardNames.put(item.id,android.text.TextUtils.join(" + ",names));}
        }
    }
    private String cardName(AppWindow w){
        WorkspaceCard card=slots.card(w.id);if(card==null)return w.name;
        syncCardNames();
        return cardNames.getOrDefault(card.id,w.name);
    }
    private boolean hasOtherLiveDisplay(AppWindow focused){
        for(AppWindow other:windows){
            if(other!=focused&&!other.removed&&!other.closing
                    &&(other.display>0||other.requested||other.load!=null))return true;
        }
        return false;
    }
    private void saveState(){
        if(draft!=null&&started){
            List<String> components=new ArrayList<>(windows.size());
            for(int i=0;i<slots.size();i++)for(AppWindow w:windows)if(slots.slotOf(w.id)==i)components.add(w.windowId);
            draft.orderVisible(components);
            if(openCanvasMode()&&!restoring&&!switchingDefinition){
                WorkspaceOptions options=draft.snapshot().options;
                draft.options(options.withOpenCanvas(openCanvas.snapshot(options.openCanvas)));
            }
            queueWorkspaceSave();
        }
        if(sceneDiagnostics!=null)sceneDiagnostics.request();
    }
    private void writeSceneDiagnostics(){
        // Resolve membership at capture time. Windows can disappear while an animation settles.
        int[] windowSlots=new int[windows.size()];
        for(int j=0;j<windowSlots.length;j++)windowSlots[j]=slots.slotOf(windows.get(j).id);
        float[] corners=new float[8];
        ParallelLayout.Preset activePreset=parallelMode()&&scene!=null&&scene.getWidth()>0?parallelLayout(false).preset():null;
        org.json.JSONArray components=new org.json.JSONArray(),stats=new org.json.JSONArray();
        AppWindow inputFocus=inputTarget();
        for(int i=0;i<slots.size();i++)for(int j=0;j<windowSlots.length;j++)if(windowSlots[j]==i){
            AppWindow w=windows.get(j);
            components.put(w.windowId);
            try{stats.put(new org.json.JSONObject().put("name",w.name).put("slot",i).put("display",w.display).put("frames",w.frames)
                    .put("component",w.component).put("windowId",w.windowId).put("logicalWidth",w.canvasWidth).put("logicalHeight",w.canvasHeight).put("bufferEdge",w.bufferEdge).put("cardId",slots.card(w.id).id).put("focused",slots.primary()==w.id).put("x",w.x.value).put("y",w.y.value).put("width",w.width.value)
                    .put("parallelTile",parallelMode()?parallelTile(w):openCanvasMode()?openCanvasSlot(w):-1).put("inputFocused",w==inputFocus)
                    .put("mirrored",w.mirror!=null&&w.mirror.isActive())
                    .put("corners",projectedCorners(w,w.canvasWidth,w.canvasHeight,corners)));}catch(Exception ignored){}
        }
        org.json.JSONObject card=new org.json.JSONObject();try{StageLayout.Bounds b=target(Math.max(1,slots.size()));card.put("x",b.left).put("y",b.top).put("width",addCard.getLayoutParams().width).put("height",addCard.getLayoutParams().height).put("visible",addCard.getVisibility()==View.VISIBLE)
                    .put("corners",projectedCorners(addCard,addCard.getLayoutParams().width,addCard.getLayoutParams().height,corners));}catch(Exception ignored){}
        getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("visible_components",components.toString())
                .putString("live_scene",stats.toString()).putBoolean("canvas_resizing",resizing).putInt("animation_frames",animationFrames)
                .putBoolean("live_fullscreen",presentation.workspaceFullscreen()).putBoolean("live_parallel",parallelMode())
                .putString("live_mode",workspaceMode().name())
                .putBoolean("live_parallel_controls_collapsed",(parallelMode()||hyperMode())&&!presentation.parallelControlsVisible())
                .putBoolean("live_parallel_edge_hidden",parallelMode()&&presentation.parallelEdgeHidden())
                .putInt("parallel_pair_axis",presentation.parallelPairAxis())
                .putFloat("parallel_columns",parallelFraction(activePreset,Axis.COLUMNS)).putFloat("parallel_rows",parallelFraction(activePreset,Axis.ROWS))
                .putFloat("parallel_trailing_rows",parallelFraction(activePreset,Axis.TRAILING_ROWS))
                .putInt("scene_width",scene.getWidth()).putInt("scene_height",scene.getHeight())
                .putString("rail_add",card.toString()).apply();
    }
    private void queueWorkspaceSave(){
        if(draft==null||!started)return;
        WorkspaceDefinition snapshot=draft.snapshot();
        if(snapshot!=lastQueuedDraft){
            SceneLibrary updated=scenes.forDraft(snapshot);
            if(updated!=scenes){scenes=updated;refreshWindowCrops();}
            if(pendingJointParallelCommit){saveCurrentAndParallelLayouts();return;}
            lastQueuedDraft=snapshot;persistence.saveCurrent(snapshot,this::saveFailed);}
    }
    private org.json.JSONArray projectedCorners(View view,int width,int height,float[] points)throws org.json.JSONException{
        points[0]=points[1]=points[3]=points[6]=0;
        points[2]=points[4]=width;
        points[5]=points[7]=height;
        view.getMatrix().mapPoints(points);
        int left=view.getLeft(),top=view.getTop();
        org.json.JSONArray result=new org.json.JSONArray();for(int i=0;i<points.length;i++)result.put(points[i]+(i%2==0?left:top));return result;
    }
    private AppWindow editingSlice;
    private SceneLibrary scenes=SceneLibrary.EMPTY;

    private String cropKey(AppWindow w){
        String identity=w.additionalInstance?w.component+"#"+w.windowId:w.component;
        return scenes.cropKey(identity,w.userId,getResources().getConfiguration().orientation);
    }

    private CropRegion savedCrop(AppWindow w){
        if(oneStepVideo.owns(w.id))return oneStepVideo.region();
        // Keep saved selections intact while other modes show and hit-test the full window.
        return spatialMode()?scenes.crops.get(cropKey(w)):null;
    }

    private void saveCrop(AppWindow w,CropRegion region){
        String key=cropKey(w);
        SceneLibrary before=scenes;
        SceneLibrary next=scenes.crop(key,region);
        scenes=next;
        persistence.updateScenes(value->value.crop(key,region),ignored->{},error->{
            if(scenes==next){
                scenes=before;
                refreshWindowCrops();
                applyFrame();
            }
            saveFailed(error);
        });
    }

    private void showScenePanel(){
        showScenePanel(null,null);
    }
    private void showScenePanel(View anchor,Runnable onBack){
        if(draft==null||ending||switchingDefinition)return;
        new ScenePanel(this,externalStageActive()?null:anchor,this::showWorkbenchDialog,this::recentAppsForPicker,draft.snapshot(),scenes,
                new ScenePanel.Host(){
            public void apply(ScenePreset preset){applyScenePreset(preset);}
            public void save(ScenePreset preset){
                persistence.updateScenes(value->value.add(preset),library->{
                    scenes=library.scenes;
                    if(!ending&&!isDestroyed())notice("已保存「"+preset.name+"」");
                },StageActivity.this::notice);
            }
            public void remove(String id){
                persistence.updateScenes(value->value.remove(id),library->{
                    scenes=library.scenes;
                    if(ending||isDestroyed())return;
                    refreshWindowCrops();
                    applyFrame();
                    notice("已删除场景");
                },StageActivity.this::notice);
            }
        },onBack).display();
    }

    private void applyScenePreset(ScenePreset preset){
        if(ending||paused||switchingDefinition||draft==null)return;
        for(WorkspaceCard card:preset.cards)for(AppTarget app:card.apps)
            if(TaskTerminationPolicy.isProtectedWorkbenchPackage(app.packageName)){
                notice("工作台不能作为场景应用");return;
            }
        WorkspaceDefinition before=draft.snapshot();
        persistence.applyScene(before,preset,library->{
            if(ending||isDestroyed()||switchingDefinition)return;
            if(draft.snapshot()!=before){
                persistence.saveCurrent(draft.snapshot(),this::saveFailed);
                persistence.updateScenes(value->value.withActive(null),ignored->{},this::saveFailed);
                lastQueuedMenuPreferences=null;
                saveMenuPreferences();
                notice("窗口已变化，请重新应用场景");
                return;
            }
            cancelPresentationTouches();
            scrollLink.clear();
            cancelParallelSelection();
            selection.clear();
            scenes=library.scenes;
            draft.replace(library.current);
            lastQueuedDraft=library.current;
            lastQueuedMenuPreferences=library.menuPreferences;
            restoring=true;
            try{
                for(WorkspaceCard card:scenes.active.cards)for(AppTarget app:card.apps)
                    if(byWindowId(app.id)==null)addTarget(app,false,true);
            }finally{restoring=false;}
            switchWorkspaceMode(WorkspaceMode.PARALLEL);
            restoreSceneLayout();
            refreshWindowCrops();
            parallelLayoutChanged=true;
            layoutDirty=true;
            relayout(true);
            arrange(true);
            enqueueDeferredWindows();
            changed();
            focusCurrent();
        },this::notice);
    }

    private void restoreSceneLayout(){
        if(!parallelMode()||scenes.active==null)return;
        ScenePreset plan=scenes.active;
        List<String> chosen=new ArrayList<>();
        for(WorkspaceCard card:plan.cards)chosen.add(card.id);
        if(!parallelTiles.configureScene(slots.activeCardIds(),chosen,plan.kind==ScenePreset.Kind.VIDEO))return;
        adaptiveScene=true;
        presentation.setSceneFraction(Axis.COLUMNS,plan.percent/100f);
        presentation.setSceneFraction(Axis.ROWS,plan.percent/100f);
        presentation.setSceneFraction(Axis.TRAILING_ROWS,.5f);
        parallelFocus=parallelWindowForCard(chosen.get(0));
    }

    private void refreshWindowCrops(){
        for(AppWindow w:windows)if(w!=editingSlice&&!w.removed&&!w.closing)w.setRegion(savedCrop(w));
        if(spatialMode())syncSpatialWindows();
    }
    private void restoreSlice(AppWindow w){
        if(!spatialMode()||ending||switchingDefinition||w.removed||w.closing)return;
        saveCrop(w,null);
        refreshWindowCrops();
        applyFrame();
    }
    private boolean sliceReady(AppWindow w){
        return !ending&&!switchingDefinition&&!paused&&!stopped&&service!=null&&w.display>0
                &&w.ready&&w.frames>0&&!w.removed&&!w.closing&&!w.activityPaused&&!railNeedsResume(w)
                &&w.activeSurface!=null&&!stageSurfaceBlocksInput(w)&&w.requestedCanvas==null
                &&w.inputResize==null&&!w.desktopRebinding&&w.fullscreenPreview==null&&w.resizeVeilUpdate==null
                &&w.secureWindow.kind()==SecureWindowPolicy.KIND_NONE;
    }
    private void editSlice(AppWindow w){
        boolean video=oneStepVideo.owns(w.id);
        if((!spatialMode()&&!video)||activeDialog!=null||editingSlice!=null||ending||switchingDefinition)return;
        if(!sliceReady(w)){
            notice(w.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE
                    ?"受保护画面不支持裁切":"请先让该窗口在前台显示，再调整裁切范围");
            return;
        }
        int display=w.display,width=w.canvasWidth,height=w.canvasHeight;
        SurfaceTexture source=w.activeSurface;
        IWorkbenchService remote=service;
        CropRegion original=w.region;
        editingSlice=w;
        if(scrollLink.contains(w))scrollLink.clear();
        w.cancelTouch();
        w.setRegion(null);
        w.deactivateMirror();
        SliceEditor editor=new SliceEditor(this,scene,new SliceEditor.Host(){
            public boolean valid(){
                return (video?oneStepVideo.owns(w.id):spatialMode())&&editingSlice==w&&sliceReady(w)&&w.display==display&&w.activeSurface==source
                        &&w.canvasWidth==width&&w.canvasHeight==height&&service==remote;
            }
            public void present(float x,float y,float shownWidth,float shownHeight){
                w.syncContentCrop(false,0f,0f);
                w.syncClipBounds(false,0,0,0,0);
                w.pose.applyBounds(w,x,y,shownWidth,shownHeight,width,height);
                w.setAlpha(1f);
                w.setTranslationZ(dp(500));
                w.setClipToOutline(false);
            }
            public void finish(boolean confirmed,CropRegion selection){
                if(editingSlice!=w)return;
                editingSlice=null;
                w.setClipToOutline(true);
                if(ending||switchingDefinition)return;
                if(confirmed&&video&&oneStepVideo.owns(w.id)){
                    oneStepVideo.frame(selection,width,height);
                    refreshWindowCrops();
                    reflowOneStepVideo();
                    return;
                }
                if(confirmed&&!video&&spatialMode())saveCrop(w,selection);
                refreshWindowCrops();
                applyFrame();
            }
        },width,height,original,source,icons,video);
        showWorkbenchDialog(editor);
        worker.execute(()->{
            try{
                int[] layers=remote.liveSliceBounds(display,w.windowId,session);
                main.post(()->editor.setLayerBounds(layers));
            }catch(RemoteException|RuntimeException unsupported){
                // Older helpers permit manual framing without enabling readback.
                main.post(()->editor.setLayerBounds(null));
            }
        });
    }
    boolean forwardDialogMouse(MotionEvent event,boolean generic){
        return externalStageActive()&&externalPresenter.forwardDialogMouse(event,generic);
    }
    android.view.PointerIcon dialogMouseIcon(MotionEvent event){
        return externalStageActive()?externalPresenter.companionPointerIcon(event):null;
    }
    private void showWorkbenchDialog(android.app.Dialog dialog){
        showWorkbenchDialog(dialog,false);
    }
    private void showWorkbenchDialog(android.app.Dialog dialog,boolean preferLocalPhone){
        cancelTapRecovery();
        desktopMouse.exit();
        if(externalAppPicker()!=null)appPanel.dismiss();
        if(splitDivider!=null)splitDivider.cancel();
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        dismissDockInteraction();
        if(dialog instanceof WorkbenchDialog){
            if(externalStageActive()&&!preferLocalPhone)((WorkbenchDialog)dialog).preferHostSurface(backdropHost);
            else ((WorkbenchDialog)dialog).preferHostSurface();
        }
        dialogNavGeneration++;
        if(floatingHub!=null&&floatingHub.isExpanded())floatingHub.collapse();
        if(dialog!=stageMenuDialog&&presentation.floatingControlsVisible())setFloatingControlsVisible(false);
        if(desktopMode()&&desktopController!=null&&dialog!=desktopWindowMenu)desktopController.hideMaximizedTitleBar();
        activeDialog=dialog;syncParallelEdgeGesture();
        if(externalPresenter!=null)externalPresenter.syncDragPriority();
        dialog.setOnDismissListener(d->{
            if(activeDialog==dialog)activeDialog=null;
            if(spatialWindowMenu==dialog)spatialWindowMenu=null;
            if(windowActionMenu==dialog)windowActionMenu=null;
            if(desktopWindowMenu==dialog){
                desktopWindowMenu=null;
                if(desktopController!=null)desktopController.setWindowMenuOpen(false);
            }
            if(desktopTrayPopup!=null&&desktopTrayPopup.dialog==dialog){
                desktopTrayPopup=null;
                if(desktopController!=null)desktopController.setTrayPopupOpen(false);
                syncDesktopTrayMonitors();
            }
            if(notificationSettings!=null&&notificationSettings.dialog==dialog)notificationSettings=null;
            if(stageMenuDialog==dialog){
                stageMenuDialog=null;
                setParallelControlsVisible(false);
                if(dialog instanceof WorkbenchDialog)StageMenu.cancelActiveSliderPreview((WorkbenchDialog)dialog);
                cancelStylePreview();
            }
            if(memoryDialog==dialog){memoryDialog=null;memoryRows=null;powerRows=null;}
            if(!memoryPolicy().active())main.removeCallbacks(memoryTick);
            if(!powerMonitoringActive())stopPowerSampling();
            scheduleDesktopTrayMemory();
            updateDockHold();
            recoverAfterDialog();
        });dialog.show();backGesture.watchDialog(dialog);focusPicker();updateDockHold();
    }
    private void manageWorkspaces(){manageWorkspaces(null,null,null);}
    private void manageWorkspaces(View anchor,Runnable onBack,String backLabel){
        if(draft==null)return;saveState();
        new WorkspaceManager(this,externalStageActive()?null:anchor,draft.snapshot(),this::showWorkbenchDialog,this::applyDefinition,onBack,backLabel).display();
    }
    private void applyWorkspaceBackground(){
        background.apply(this,backdropHost,style,windowPreferences.enabled(Option.LIGHTEN_WALLPAPER));
    }
    private void editStyle(){
        editStyle(null,null,"主菜单");
    }
    private void editStyle(View anchor,Runnable onBack){
        editStyle(anchor,onBack,"主菜单");
    }
    private void editStyle(View anchor,Runnable onBack,String backLabel){
        if(draft==null)return;
        WorkspaceStylePanel.show(this,anchor,style,this::showWorkbenchDialog,
                this::applyStyle,()->chooseBackground(()->editStyle(anchor,onBack,backLabel)),onBack,backLabel,
                windowPreferences.enabled(Option.LIGHTEN_WALLPAPER),lighter->{
                    updateWindowPreferences(windowPreferences.with(Option.LIGHTEN_WALLPAPER,lighter));
                    applyWorkspaceBackground();
                });
    }
    private void applyAppearance(WorkspaceStyle value,boolean parallel){
        applyAppearance(value,WorkspaceMode.fromParallelFlag(parallel));
    }
    private void applyAppearance(WorkspaceStyle value,WorkspaceMode mode){
        applyAppearance(value,mode,false);
    }
    private void applyAppearance(WorkspaceStyle value,WorkspaceMode mode,boolean awaitOutputLayout){
        cancelCornerDrag();
        WorkspaceMode previous=workspaceMode();
        boolean wasImmersive=presentation.immersive();
        // The outgoing mode still owns the visible mirror until its texture is drawn.
        if((previous==WorkspaceMode.OPEN_CANVAS||previous==WorkspaceMode.PARALLEL)&&mode!=previous)
            deactivateAllDisplayMirrors();
        if(previous!=mode)returningFromTiles=previous==WorkspaceMode.PARALLEL&&mode==WorkspaceMode.STAGE;
        if(previous!=mode)desktopMouse.exit();
        boolean modeChanged=presentation.setWorkspaceMode(mode);
        boolean oneStepChanged=modeChanged&&(previous==WorkspaceMode.ONE_STEP||oneStepMode());
        if(modeChanged){
            layoutDirty=true;
            if(activeModeController!=null)activeModeController.onExit();
            activeModeController=modeControllers.get(workspaceMode());
            if(activeModeController!=null)activeModeController.onEnter();
            syncDesktopTrayMonitors();
            if(oneStepChanged)normalScene.invalidate();
            if(wasImmersive!=presentation.immersive())configureFullscreenWindow();
            else if(oneStepChanged){
                backdropHost.setPresentation(presentation.immersive(),oneStepMode());
                syncSystemBars();
            }
            saveMenuPreferences();
            parallelLayoutChanged=true;
            if(splitDivider!=null)splitDivider.cancel();
            splitCommitting=false;splitPreview=null;
            onWorkspaceModeChanged(previous,workspaceMode());
            if(externalPresenter!=null)externalPresenter.updateWorkspaceMode(workspaceMode());
            // A remounted scene still has its previous screen's dimensions. Its layout
            // and metrics callbacks will apply the new mode at the destination size.
            liveReflow=!awaitOutputLayout;
        }
        if(value!=style)applyStyle(value);
        // A changed scene will relayout with its new dimensions. Do not resize live apps twice.
        else if(modeChanged&&!awaitOutputLayout&&(!oneStepChanged||!backdropHost.isMarginLayoutPending()))relayout(true);
        if(modeChanged&&floatingHub!=null)floatingHub.collapse();
        if(!openCanvasMode())presentedOpenCanvas=null;
    }
    private boolean isPortraitSceneNow(){
        if(scene!=null&&scene.getWidth()>0&&scene.getHeight()>0){
            return scene.getHeight()>scene.getWidth();
        }
        android.graphics.Rect bounds=stageBounds();
        return bounds.height()>bounds.width();
    }
    private void previewStyle(WorkspaceStyle value){
        if(ending||draft==null||value==null)return;
        styleResizeFillPending=false;
        if(!stylePreviewing){
            styleBeforePreview=style;
            stylePreviewing=true;
            deactivateAllDisplayMirrors();
        }
        style=value;
        if(cornerGrips!=null&&cornerGrips.tracking()){
            // Only the bounds change during this drag. Avoid the full arrange pass
            // (orientation, gesture exclusions, system chrome) on every MOVE.
            clampRail();
            for(AppWindow w:windows){
                StageLayout.Bounds to=windowTarget(w);
                w.x.snap(to.left);w.y.snap(to.top);w.width.snap(to.width());w.height.snap(to.height());
                w.tilt.snap(slots.primaryCard(w.id)||slots.card(w.id).effectiveFreeform()?0:sideTilt());
            }
            applyFrame();
            updateStageControls();
            return;
        }
        arrange(false);
        updateSplitDivider();
        updateStageControls();
    }
    private void commitStylePreview(WorkspaceStyle value){
        if(ending||draft==null||value==null)return;
        WorkspaceStyle previous=stylePreviewing&&styleBeforePreview!=null?styleBeforePreview:style;
        stylePreviewing=false;
        styleBeforePreview=null;
        style=previous;
        styleResizeFillPending=true;
        applyStyle(value);
        if(!canvasSettling())styleResizeFillPending=false;
    }
    private void cancelStylePreview(){
        styleResizeFillPending=false;
        if(!stylePreviewing)return;
        WorkspaceStyle restore=styleBeforePreview;
        stylePreviewing=false;
        styleBeforePreview=null;
        if(ending||draft==null||restore==null)return;
        style=restore;
        arrange(false);
        updateSplitDivider();
        updateStageControls();
        syncDisplayMirrors();
    }
    private void applyStyle(WorkspaceStyle value){
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        stylePreviewing=false;
        styleBeforePreview=null;
        boolean railVisibilityChanged=style.railHidden!=value.railHidden;
        boolean newlyHidden=!style.railHidden&&value.railHidden;
        if(value.railHidden&&presentation.stageEnlarged())presentation.setStageEnlarged(false);
        if(railVisibilityChanged)cancelPresentationTouches();
        style=value;draft.style(value);applyWorkspaceBackground();layoutDirty=true;
        applyingStyleLayout=true;
        try{relayout(true);}finally{applyingStyleLayout=false;}
        saveState();
        if(newlyHidden&&!floatingControlsMode())notice("已隐藏侧栏，轻点侧边细长条打开菜单");
    }
    private void chooseBackground(Runnable onReturn){
        backgroundPickReturn=onReturn;
        externalPicker=true;imagePicking=true;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(intent,501);}catch(Exception e){backgroundPickReturn=null;externalPicker=false;imagePicking=false;Toast.makeText(this,"无法打开图片选择器",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=501)return;externalPicker=false;imagePicking=false;
        Runnable returnAction=backgroundPickReturn;
        backgroundPickReturn=null;
        if(result==RESULT_OK&&data!=null&&data.getData()!=null){
            try{getContentResolver().takePersistableUriPermission(data.getData(),Intent.FLAG_GRANT_READ_URI_PERMISSION);
                applyStyle(style.withBackground(style.backgroundStart,style.backgroundMiddle,style.backgroundEnd,data.getData().toString(),false));}
            catch(Exception e){Toast.makeText(this,"未能保存图片访问权限，请重新选择",Toast.LENGTH_LONG).show();}
        }
        focusCurrent();
        if(returnAction!=null&&!ending&&!switchingDefinition){
            int navGen=dialogNavGeneration;
            main.post(()->{
                if(!ending&&!switchingDefinition&&!paused&&!stopped&&activeDialog==null&&navGen==dialogNavGeneration){
                    returnAction.run();
                }
            });
        }
    }
    private void applyDefinition(WorkspaceDefinition definition){
        cancelCornerDrag();
        if(ending||switchingDefinition)return;
        uriCommandGeneration++;uriRecents.cancel();
        backgroundPickReturn=null;
        if(sceneDiagnostics!=null)sceneDiagnostics.flush();
        hyperResize.cancel();
        scrollLink.clear();
        TransferRelayHub.invalidate(transferController);
        cancelOneStepReplacement();
        if(transferController!=null)transferController.endSession();
        selection.clear();
        emphasis=null;
        presentation.setStageEnlarged(false);
        cancelImeRebind();
        retryLocalImeOnResume=false;
        switchingDefinition=true;
        if(externalPresenter!=null)externalPresenter.onSessionReset();
        clearNotifications();
        board.cancel();
        desktopController.cancel();
        syncKeepScreenOn();
        for(AppWindow w:windows)w.cancelTouch();
        syncTouchLayer();
        railActivity.invalidate();railActivityFailed=false;stopAnimation();loads.clear(android.os.SystemClock.uptimeMillis());main.removeCallbacks(loadTick);clearRailSplitPreview();trackingRail=false;railMenuHolding=false;railOffset=0;
        dismissDockInteraction();
        parallelSelection=null;parallelInsertPreviewSlot=-1;
        keyboard.release(service,session);
        parallelFocus=null;
        cancelHyperDrag();
        hyperSession.clear();
        if(resizeVeil!=null)resizeVeil.clearImmediate();
        if(desktopController!=null)desktopController.clearVeilsImmediate();
        if(openCanvasFocus!=null){keyboard.release(service,session);openCanvasFocus=null;}
        cancelOpenCanvasPeek();
        if(openCanvasOverlay!=null)openCanvasOverlay.hide();
        if(activeDialog!=null)activeDialog.dismiss();
        IWorkbenchService remote=service;
        worker.execute(()->{
            boolean closeSucceeded=remote==null;
            String result=null;
            if(remote!=null){
                try{
                    result=remote.closeLiveStage(session);
                    closeSucceeded=PlatformCapabilities.isLegacyCloseComplete(result,false);
                }
                catch(android.os.RemoteException disconnected){closeSucceeded=true;}
                catch(Exception ignored){}
            }
            boolean completed=closeSucceeded;
            boolean pinned=LiveStageCleanup.PINNED_TASK_BLOCKED.equals(result);
            LiveStageCleanup.SessionOwnership ownership=completed?null:verifySessionOwnership(remote);
            main.post(()->{
                if(ending||isDestroyed()){switchingDefinition=false;return;}
                railActivity.finishDefinitionSwitch(completed);
                if(!completed){
                    switchingDefinition=false;
                    LiveStageCleanup.SessionOwnership effective=remote!=service
                            ?LiveStageCleanup.SessionOwnership.sessionEnded()
                            :ownership;
                    recoverAfterFailedClose(effective);
                    if(!paused&&!stopped)resumeStageUi(false);else syncTouchLayer();
                    if(!paused&&!stopped)Toast.makeText(this,pinned?LiveStageCleanup.PINNED_TASK_BLOCKED:
                            "无法安全交还当前工作台，请重试",Toast.LENGTH_LONG).show();
                    return;
                }
                stageReclaimPending=false;stageReclaimRunning=false;stageSurfaceResumePending=false;stageSurfacesParked=false;
                pendingAppLockWindowId=null;
                stageSurfaceFailures.clear();stageSurfaceGeneration++;
                if(oneStepVideo.active())clearOneStepVideo();
                presentation.clearPrimaryCanvasRequest();
                spatial.reset();
                desktopController.reset();
                parallelTiles.clear();
                // A failed handback resumes the existing session with its committed layout.
                openCanvas.clear();
                cancelHyperDrag();
                hyperSession.clear();
                if(resizeVeil!=null)resizeVeil.clearImmediate();
                for(AppWindow w:windows){railActivity.forget(w.display);w.activityPaused=false;w.clearRailFrame();w.cancelTouch();w.removed=true;scene.removeView(w);scene.removeView(w.badge);scene.removeView(w.chrome);if(w.hyperDots!=null)scene.removeView(w.hyperDots);}windows.clear();canvasBudget.clear();
                scenes=scenes.withActive(null);
                draft=new WorkspaceDraft(definition);slots.bind(draft);pendingJointParallelCommit=false;adaptiveScene=false;lastQueuedDraft=definition;persistence.saveCurrent(definition,this::saveFailed);style=definition.style;applyWorkspaceBackground();
                initial=draft.targets();started=false;layoutDirty=true;relayout();connect();
                switchingDefinition=false;
                if(!paused&&!stopped)resumeStageUi(false);else syncTouchLayer();
            });
        });
    }
    private void editGroup(){editGroup(null);}
    private void editGroup(StageMenuNavigator.Parent parent){
        AppWindow current=primary();if(current==null){pickApp();return;}
        if(oneStepVideo.owns(current.id)){notice("请先取消视频置顶再分屏");return;}
        WorkspaceCard card=slots.card(current.id);List<SplitCardPanel.Item> choices=new ArrayList<>();
        for(AppWindow w:windows)if(!slots.primaryCard(w.id)&&!oneStepVideo.owns(w.id)&&slots.representative(w.id)==w.id)
            choices.add(new SplitCardPanel.Item(w.id,cardName(w)));
        showWorkbenchDialog(SplitCardPanel.create(this,card,cardName(current),choices,
                ()->{slots.splitPrimary();splitGroupChanged(card);},id->{AppWindow w=byId(id);if(w!=null)resumeRailCard(w,()->{slots.mergeIntoPrimary(id);groupChanged();},null);},
                (ratio,axis)->{slots.splitOptions(ratio,axis);groupChanged();}).backTo(parent));
    }
    private void groupChanged(){
        if(oneStepVideo.active()){
            WorkspaceCard pinned=slots.card(oneStepVideo.window());
            if(pinned==null||pinned.apps.size()!=1)clearOneStepVideo();
        }
        emphasis=null;
        AppWindow w=primary();WorkspaceCard card=w==null?null:slots.card(w.id);
        if(splitCommitting&&(!sameSplitPreview(card)||!splitPreview.weights.equals(card.weights))){
            splitCommitting=false;splitPreview=null;
        }
        boolean tiledSplit=workspaceMode()==WorkspaceMode.STAGE&&!externalStageActive()&&!splitCommitting
                &&(separatingSplit!=null||card!=null&&card.apps.size()>1&&!card.effectiveFreeform());
        stageSplitTransition=tiledSplit;
        try{
            railActivity.invalidate();railActivityFailed=false;layoutDirty=true;relayout(true);arrange(true);ensurePrimaryCardLoading();focusCurrent();changed();finishSplitPreview();
        }finally{stageSplitTransition=false;}
    }

    private void splitGroupChanged(WorkspaceCard original){
        // Keep detached side panes reflowing to standalone dimensions (B098) while the
        // remaining primary pane expands smoothly behind a proportional preview.
        separatingSplit=workspaceMode()==WorkspaceMode.STAGE&&!original.effectiveFreeform()?original:null;
        try{
            groupChanged();
        }finally{separatingSplit=null;}
    }
    private void detachFromGroup(AppWindow w){
        WorkspaceCard card=slots.card(w.id);
        if(card==null||card.apps.size()<2)return;
        if(workspaceMode()==WorkspaceMode.STAGE&&slots.primaryCard(w.id)&&!card.effectiveFreeform())
            detachSplitMember(card,w);
        else if(slots.detach(w.id))groupChanged();
    }
    private void detachSplitMember(WorkspaceCard original,AppWindow w){
        if(!currentSplitPane(original,w)||slots.card(w.id)!=original)return;
        // Retire the mirrors at their old positions before moving this pane to
        // the rail and resizing its siblings. A later rail tap supersedes this move.
        if(w.mirror!=null&&w.mirror.isActive()){
            StageSelection.Request move=selection.beginHandoff(w.id,null,-1);
            for(AppWindow peer:windows){
                if(peer!=w&&slots.card(peer.id)==original&&peer.mirror!=null&&peer.mirror.isActive())
                    peer.mirror.handOffToTexture();
            }
            w.mirror.beforeMove(()->{
                if(selection.finishHandoff(move))finishSplitDetach(original,w);
            });
        }else finishSplitDetach(original,w);
    }
    private void finishSplitDetach(WorkspaceCard original,AppWindow w){
        if(!currentSplitPane(original,w)||slots.card(w.id)!=original||!slots.detach(w.id))return;
        splitPreview=null;splitCommitting=false;emphasis=null;
        railOffset=0;
        splitGroupChanged(original);
    }
    private void changeSplitEmphasis(String id,WorkspaceCard shown,boolean restore){
        if(ending||switchingDefinition||floatingControlsMode()||resizing||paused)return;
        AppWindow member=byWindowId(id);
        if(member==null||member.removed||member.closing||!slots.primaryCard(member.id))return;
        WorkspaceCard current=slots.card(member.id);
        if(!shown.id.equals(current.id)||!shown.apps.equals(current.apps)||current.effectiveFreeform())return;
        if(restore){
            if(emphasis==null||!emphasis.applies(current))return;
            emphasis=null;
        }else{
            int index=memberIndex(member,current);
            StageLayout.SplitArea split=primarySplitArea(current);
            float availSpan=Math.max(1f,(split.horizontal()?split.bounds().width():split.bounds().height())
                    -split.gap()*(current.apps.size()-1));
            float crossSpan=Math.max(1f,split.horizontal()?split.bounds().height():split.bounds().width());
            int effectiveMaxEdge=splitCardPeerMaxEdge(current,member.windowId);
            float minPeerPx=SplitEmphasis.preferredMinPeerPx(
                    availSpan,crossSpan,current.apps.size(),stageDensity(),effectiveMaxEdge);
            if(!member.ready||!SplitEmphasis.canEnlarge(current,index,availSpan,minPeerPx)){
                notice("当前窗口暂时无法放大");return;
            }
            emphasis=new SplitEmphasis(current,index,availSpan,minPeerPx);
            notice("轻点分隔条可回到原布局");
        }
        keyboard.release(service,session);
        slots.select(member.id);
        applyTemporaryLayout(!restore);
        changed();
    }

    private boolean refitSplitEmphasis(){
        if(emphasis==null||workspaceMode()!=WorkspaceMode.STAGE)return false;
        AppWindow main=primary();
        WorkspaceCard current=main==null?null:slots.card(main.id);
        if(current==null||!emphasis.applies(current))return false;
        StageLayout.SplitArea split=primarySplitArea(current);
        float availSpan=Math.max(1f,(split.horizontal()?split.bounds().width():split.bounds().height())
                -split.gap()*(current.apps.size()-1));
        float crossSpan=Math.max(1f,split.horizontal()?split.bounds().height():split.bounds().width());
        String targetWindowId=emphasis.targetIndex>=0&&emphasis.targetIndex<current.apps.size()
                ?current.apps.get(emphasis.targetIndex).id:main.windowId;
        int effectiveMaxEdge=splitCardPeerMaxEdge(current,targetWindowId);
        float minPeerPx=SplitEmphasis.preferredMinPeerPx(
                availSpan,crossSpan,current.apps.size(),stageDensity(),effectiveMaxEdge);
        SplitEmphasis next=emphasis.refit(availSpan,minPeerPx);
        if(next==emphasis)return false;
        emphasis=next;
        return true;
    }

    private int splitCardPeerMaxEdge(WorkspaceCard card,String enlargedWindowId){
        int externalLimit=externalStageActive()?externalPresenter.canvasLimit():0;
        int limit=CanvasSize.renderEdgeLimit(externalLimit,0);
        for(AppTarget target:card.apps){
            if(target.id.equals(enlargedWindowId))continue;
            AppWindow peer=byWindowId(target.id);
            if(peer==null)continue;
            int peerLimit=nativePixelCanvas(peer)
                    ?CanvasSize.renderEdgeLimit(externalLimit,peer.bufferEdge>0?peer.bufferEdge:peer.plannedBufferEdge)
                    :1920;
            limit=Math.min(limit,peerLimit);
        }
        return limit;
    }

    private void swapSplitPair(WorkspaceCard shown,int boundary){
        if(ending||paused||stopped||switchingDefinition||resizing||floatingControlsMode()
                ||boundary<0||boundary+1>=shown.apps.size())return;
        WorkspaceCard current=slots.card(slots.primary());
        if(current==null||presentedSplit(current)!=shown||current.effectiveFreeform())return;
        AppWindow first=byWindowId(shown.apps.get(boundary).id),second=byWindowId(shown.apps.get(boundary+1).id);
        if(first==null||second==null||first.removed||second.removed||first.closing||second.closing)return;
        if(!slots.swapPrimarySplitMembers(boundary,boundary+1))return;
        if(emphasis!=null||splitCommitting){groupChanged();return;}
        // Keep the spring alive across the fullscreen relayout posted by changed().
        liveReflow=true;
        arrange(true);focusCurrent();changed();
    }
    private boolean currentSplitPane(WorkspaceCard shown,AppWindow member){
        if(ending||paused||stopped||switchingDefinition||resizing||workspaceMode()!=WorkspaceMode.STAGE
                ||member==null||member.removed||member.closing||!slots.primaryCard(member.id))return false;
        WorkspaceCard current=presentedSplit(slots.card(member.id));
        return current!=null&&!current.effectiveFreeform()&&current.apps.size()>1
                &&current.id.equals(shown.id)&&current.apps.equals(shown.apps);
    }
    private void showPrimaryWindowMenu(AppWindow w,View anchor){
        if(w==null||activeDialog!=null||w.removed||w.closing||!slots.primaryCard(w.id))return;
        boolean classic=oneStepMode();
        boolean enlarged=classic?!oneStepController.isOpen():presentation.stageEnlarged();
        WindowCommands commands=new WindowCommands(w){
            public void toggleEnlarge(){
                if(classic)oneStepController.toggleExpanded();else setStageEnlarged(!enlarged);
            }
            public void detachPane(){
                if(classic){setOneStepSideLeft(!oneStepSideLeft);return;}
                for(AppWindow side:windows)if(slots.slotOf(side.id)==1&&!side.closing&&!side.removed){
                    if(enlarged)setStageEnlarged(false);
                    select(side);return;
                }
                notice("请先添加另一个应用");
            }
        };
        windowActionMenu=WindowActionMenu.create(this,anchor,w.name,w.badge.icon.getDrawable(),
                windowSpec(w,enlarged,false),null,commands,()->commands.valid()&&slots.primaryCard(w.id),buildWindowDpiControl(w));
        showWorkbenchDialog(windowActionMenu);
    }
    private void showSplitPaneMenu(WorkspaceCard shown,String windowId,View anchor){
        AppWindow member=byWindowId(windowId);
        if(activeDialog!=null||!currentSplitPane(shown,member))return;
        WorkspaceCard card=slots.card(member.id);
        boolean directed=slots.directedTarget(member.id)==member.id;
        // A different split card can still be enlarged in the rail.
        SplitEmphasis atOpen=emphasis;
        boolean restore=atOpen!=null&&atOpen.applies(card);
        WindowActionSpec spec=windowSpec(member,restore,false);
        WorkbenchDialog splitMenu=WindowActionMenu.create(this,anchor,member.name,member.badge.icon.getDrawable(),spec,null,
                new WindowCommands(member){
            public void toggleDirectedSwitch(){
                if(!currentSplitPane(card,member)||slots.card(member.id)!=card||!slots.toggleDirectedSwitch(member.id))return;
                updateSplitDivider();
                notice(slots.directedTarget(member.id)<0?"已恢复整组切换":"定向切换已开启，点侧栏单应用只替换此窗");
            }
            public void toggleEnlarge(){
                if(currentSplitPane(card,member)&&emphasis==atOpen)
                    changeSplitEmphasis(restore?atOpen.returnFocus:windowId,card,restore);
            }
            public void detachPane(){
                detachSplitMember(card,member);
            }
            public void closeWindow(){
                if(currentSplitPane(card,member))remove(member);
            }
        },()->!ending&&!paused&&!stopped&&!switchingDefinition&&currentSplitPane(card,member),
                buildWindowDpiControl(member));
        windowActionMenu=splitMenu;
        showWorkbenchDialog(splitMenu);
    }

    private AppDpiOverride localAppDpiOverride(WindowPreferences.AppKey key){
        return localAppDpiPreferences==null?AppDpiOverride.DEFAULT:localAppDpiPreferences.get(key);
    }

    private WindowDpiSection.DpiControl buildWindowDpiControl(AppWindow w){
        if(w==null||w.preferenceKey==null)return null;
        int liveDpi=w.appEffectiveDpi>0?w.appEffectiveDpi
                :(w.requestedCanvas!=null?w.requestedCanvas.density
                        :(w.canvasDensity>0?w.canvasDensity:stageDensityDpi()));
        if(externalStageActive()&&externalPresenter!=null){
            int customDpi=externalPresenter.appCustomDpi(w.packageName,w.userId);
            ExternalDisplayPolicy.AppScalePreset preset=customDpi==0
                    ?externalPresenter.appScalePreset(w.packageName,w.userId)
                    :ExternalDisplayPolicy.AppScalePreset.AUTO;
            return new WindowDpiSection.DpiControl(liveDpi,customDpi,preset,
                    selectedPreset->{
                        if(externalStageActive()&&externalPresenter!=null){
                            externalPresenter.applyAppScalePreset(w.name,w.packageName,w.userId,selectedPreset);
                        }
                    },
                    dpi->{
                        if(externalStageActive()&&externalPresenter!=null){
                            externalPresenter.applyAppCustomDpi(w.name,w.packageName,w.userId,dpi);
                        }
                    });
        }
        AppDpiOverride localOverride=localAppDpiOverride(w.preferenceKey);
        int customDpi=localOverride.hasCustomDpi()?localOverride.customDpi:0;
        ExternalDisplayPolicy.AppScalePreset preset=customDpi==0
                ?WindowDpiSection.toScalePreset(localOverride.preset)
                :ExternalDisplayPolicy.AppScalePreset.AUTO;
        return new WindowDpiSection.DpiControl(liveDpi,customDpi,preset,
                selectedPreset->{
                    if(!externalStageActive()){
                        applyLocalAppDpiOverride(w.name,w.preferenceKey,
                                AppDpiOverride.ofPreset(WindowDpiSection.toLocalPreset(selectedPreset)));
                    }
                },
                dpi->{
                    if(!externalStageActive()){
                        int normalized=AppDpiOverride.isValidCustomDpi(dpi)?dpi:AppDpiOverride.UNSET_DPI;
                        applyLocalAppDpiOverride(w.name,w.preferenceKey,
                                AppDpiOverride.ofCustomDpi(normalized));
                    }
                });
    }

    private void applyLocalAppDpiOverride(String appName,WindowPreferences.AppKey key,AppDpiOverride override){
        if(localAppDpiPreferences==null||key==null||ending)return;
        AppDpiOverride normalized=override==null?AppDpiOverride.DEFAULT:override;
        String label=appName!=null&&!appName.isEmpty()?appName:"此应用";
        localAppDpiPreferences.set(key,normalized,status->{
            if(ending)return;
            if(status==LocalAppDpiPreferences.SaveStatus.PROTECTED_DATA){
                notice("已保留无法读取的 DPI 设置，本次调整仅在当前会话生效");
            }else if(status==LocalAppDpiPreferences.SaveStatus.WRITE_FAILED){
                notice("保存 DPI 设置失败，本次调整仅在当前会话生效");
            }else if(normalized.hasCustomDpi()){
                notice("已设置 "+label+" DPI："+normalized.customDpi);
            }else if(normalized.preset==AppDpiOverride.Preset.SMALLER){
                notice("已设置 "+label+" DPI：较小");
            }else if(normalized.preset==AppDpiOverride.Preset.LARGER){
                notice("已设置 "+label+" DPI：较大");
            }else{
                notice("已恢复 "+label+" 默认 DPI");
            }
        });
        refreshAppDpiWindows(key.packageName(),key.userId());
    }

    private void refreshAppDpiWindows(String packageName,int userId){
        for(AppWindow w:windows){
            if(packageName.equals(w.packageName)&&(userId<0||w.userId==userId)){
                w.explicitDensityChange=true;
                if(w.requested)w.reflowAfterOpen=true;
            }
        }
        layoutDirty=true;
        relayout(false);
    }
    private void splitWindowActions(WorkspaceCard card,int boundary,boolean horizontal,View anchor){
        AppWindow current=primary();
        if(ending||paused||resizing||activeDialog!=null||current==null||presentedSplit(slots.card(current.id))!=card
                ||boundary<0||boundary+1>=card.apps.size())return;
        AppWindow first=byWindowId(card.apps.get(boundary).id);
        AppWindow second=byWindowId(card.apps.get(boundary+1).id);
        if(first==null||second==null||first.removed||second.removed||first.closing||second.closing)return;
        boolean isEnlarged=emphasis!=null&&emphasis.applies(slots.card(current.id));
        boolean canScroll=scrollNeighbors(first,second);
        DividerActionSpec spec=DividerActionSpec.build(workspaceMode(),horizontal,true,
                canScroll,scrollLink.mode(first,second),false,true,
                dockShown&&presentation.showsDock()&&!railHidden()&&!oneStepMode()&&!isEnlarged,isEnlarged);
        DividerActionMenu.Pane p1=new DividerActionMenu.Pane(first.name,first.badge.icon.getDrawable(),
                ()->changeSplitEmphasis(first.windowId,card,false),
                ()->{if(!ending&&!first.removed)remove(first);});
        DividerActionMenu.Pane p2=new DividerActionMenu.Pane(second.name,second.badge.icon.getDrawable(),
                ()->changeSplitEmphasis(second.windowId,card,false),
                ()->{if(!ending&&!second.removed)remove(second);});
        showWorkbenchDialog(DividerActionMenu.create(this,anchor,p1,p2,spec,new DividerActionMenu.Callbacks(){
            @Override public void swap(){
                swapSplitPair(card,boundary);
            }
            @Override public void toggleSync(PairSync action){toggleScrollPair(first,second,action);}
            @Override public void secondaryAction(){editGroup();}
            @Override public void restoreLayout(){
                if(emphasis!=null&&emphasis.applies(slots.card(current.id))){
                    changeSplitEmphasis(emphasis.returnFocus,card,true);
                }
            }
        }));
    }

    private void showOpenCanvasDividerMenu(int dividerIndex,View anchor){
        if(ending||paused||activeDialog!=null||!openCanvasMode())return;
        OpenCanvasLayout cur=canvasController.layout();
        if(dividerIndex<0||dividerIndex>=cur.dividerCount())return;
        OpenCanvasLayout.DividerSpec dSpec=cur.divider(dividerIndex);
        String idA=openCanvas.cardAtSlot(dSpec.firstSlot),idB=openCanvas.cardAtSlot(dSpec.secondSlot);
        if(idA==null||idB==null)return;
        AppWindow wA=parallelWindowForCard(idA),wB=parallelWindowForCard(idB);
        if(wA==null||wB==null)return;
        boolean canScroll=scrollNeighbors(wA,wB);
        boolean canReset=openCanvas.isPairMode()&&openCanvas.expandedCount()==0;
        DividerActionSpec spec=DividerActionSpec.build(WorkspaceMode.OPEN_CANVAS,dSpec.verticalBar,true,
                canScroll,scrollLink.mode(wA,wB),canReset,false,false,false);
        DividerActionMenu.Pane pA=new DividerActionMenu.Pane(cardName(wA),wA.badge.icon.getDrawable(),
                null,()->closeParallelCard(idA));
        DividerActionMenu.Pane pB=new DividerActionMenu.Pane(cardName(wB),wB.badge.icon.getDrawable(),
                null,()->closeParallelCard(idB));
        showWorkbenchDialog(DividerActionMenu.create(this,anchor,pA,pB,spec,new DividerActionMenu.Callbacks(){
            @Override public void swap(){
                if(openCanvas.swapSlots(dSpec.firstSlot,dSpec.secondSlot)){
                    liveReflow=true;layoutDirty=true;relayout(true);
                }
            }
            @Override public void toggleSync(PairSync action){toggleScrollPair(wA,wB,action);}
            @Override public void secondaryAction(){
                if(openCanvas.setSplitRatio(OpenCanvasSession.SplitRatio.EQUAL)){
                    liveReflow=true;layoutDirty=true;relayout(true);
                }
            }
        }));
    }

    private void tapHyperDivider(String first,String second,float x){
        if(!hyperMode()||ending||paused||switchingDefinition||activeDialog!=null||hyperSession.enlarged())return;
        HyperRibbonSession.LayoutSnapshot strip=ribbon.layout(false);
        if(!strip.isOnScreen(first)||!strip.isOnScreen(second))return;
        String peek=strip.dividerPeekTarget(first,second,x);
        if(peek!=null)revealHyperPeek(peek);
        else if(hyperSession.equalizePair(first,second)){
            liveReflow=true;
            arrange(false);
            resizeCanvas(CanvasSize.nativeDisplay(logicalWidth,logicalHeight,density),
                    true,false,false,Arrays.asList(byWindowId(first),byWindowId(second)));
            enqueueDeferredWindows();focusCurrent();syncRailActivity();
        }
    }
    private void revealHyperPeek(String id){
        if(!hyperMode()||ending||paused||switchingDefinition||activeDialog!=null||hyperSession.enlarged())return;
        AppWindow target=byWindowId(id);
        if(target==null||target.closing)return;
        selection.clear();
        select(target);
    }
    private void toggleScrollPair(AppWindow a,AppWindow b,PairSync action){
        toggleScrollPair(a,b,action,()->{});
    }
    private void toggleScrollPair(AppWindow a,AppWindow b,PairSync action,Runnable done){
        if(action==PairSync.TAP&&Build.VERSION.SDK_INT<Build.VERSION_CODES.R){
            notice("同步点击需要 Android 11 或更高版本以识别软键盘");
            done.run();return;
        }
        if(a==null||b==null){done.run();return;}
        if(!scrollNeighbors(a,b)){
            notice(a.userId!=b.userId?"不同用户的窗口不能同步":"请先让两个独立窗口完整显示");
            done.run();return;
        }
        IWorkbenchService remote=service;
        scrollLink.toggle(a,b,action,()->StageScrollLink.supportsLink(remote,session,action),
                ()->remote!=null&&service==remote&&!ending&&!paused&&!stopped&&!switchingDefinition
                &&!dockDragging&&!resizing&&!animating&&scrollNeighbors(a,b)
                &&scrollReady(a)&&scrollReady(b),done);
    }

    private AppWindow otherTile(String cardId,List<String> pair){
        return parallelWindowForCard(pair.get(0).equals(cardId)?pair.get(1):pair.get(0));
    }

    private boolean scrollReady(AppWindow w){
        return w.display>0&&w.ready&&w.available&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)
                &&w.inputResize==null&&!w.desktopRebinding&&w.fullscreenPreview==null&&w.resizeVeilUpdate==null;
    }

    private boolean scrollNeighbors(AppWindow a,AppWindow b){
        if(a==null||b==null||a==b||a.userId!=b.userId||a.removed||b.removed||a.closing||b.closing)return false;
        if(a.region!=null||b.region!=null)return false;
        WorkspaceCard first=slots.card(a.id),second=slots.card(b.id);
        if(first==null||second==null)return false;
        if(hyperMode()){
            HyperRibbonSession.LayoutSnapshot strip=ribbon.layout(false);
            return strip.isOnScreen(a.windowId)&&strip.isOnScreen(b.windowId)
                    &&!strip.isPartiallyOffScreen(a.windowId)&&!strip.isPartiallyOffScreen(b.windowId)
                    &&Math.abs(strip.order.indexOf(a.windowId)-strip.order.indexOf(b.windowId))==1;
        }
        if(!floatingControlsMode())return first==second&&slots.primaryCard(a.id)&&!first.effectiveFreeform()
                &&Math.abs(memberIndex(a,first)-memberIndex(b,first))==1;
        if(first==second||first.apps.size()!=1||second.apps.size()!=1)return false;
        if(parallelMode())return parallelTiles.size()==2&&parallelTiles.indexOf(first.id)>=0&&parallelTiles.indexOf(second.id)>=0;
        return openCanvasMode()&&openCanvas.isPairMode()&&!openCanvas.isOverview()&&openCanvas.expandedCount()==0
                &&openCanvasSlot(a)>=0&&openCanvasSlot(b)>=0;
    }

    private void validateScrollPair(){
        AppWindow a=scrollLink.first(),b=scrollLink.second();
        if(a==null)return;
        if(!scrollNeighbors(a,b))scrollLink.clear();
        else updateScrollIndicators();
    }

    private void updateScrollIndicators(){
        AppWindow a=scrollLink.first(),b=scrollLink.second();
        int split=-1,strip=-1;
        if(a!=null&&!floatingControlsMode()){
            WorkspaceCard card=slots.card(a.id);
            split=Math.min(memberIndex(a,card),memberIndex(b,card));
        }
        if(a!=null&&hyperMode()){
            List<String> order=ribbon.layout(false).order;
            strip=Math.min(order.indexOf(a.windowId),order.indexOf(b.windowId));
        }
        splitDivider.setLinkedBoundary(split);
        parallelDividers.setLinked(a!=null&&parallelMode());
        hyperDividers.setLinkedIndex(strip);
        openCanvasOverlay.setScrollLinked(a!=null&&openCanvasMode());
    }

    // The scene moves between displays, but views built with the Activity keep the phone
    // density. Measure dock tiles with the same density as the reserved stage inset.
    private void installDock(int externalDpi){
        if(dock!=null&&dockExternalDensityDpi==externalDpi&&chromeDensityDpi==stageDensityDpi())return;
        int index=-1;
        if(dock!=null){
            dismissDockInteraction();
            dock.animate().cancel();
            index=scene.indexOfChild(dock);
            scene.removeView(dock);
        }
        dockExternalDensityDpi=externalDpi;
        android.content.Context context=this;
        if(externalDpi>0){
            Configuration override=new Configuration();
            override.densityDpi=externalDpi;
            context=createConfigurationContext(override);
        }
        dock=new StageDock(context,
                ()->showModePicker(dock.parallelModeAnchor()),this::windowMenu,
                ()->{
                    if(hyperMode())showHyperArrangeMenu(dock.parallelLayoutAnchor());
                    else if(desktopMode())showDesktopSettings();
                    else if(spatialMode())showSpatialSettings();
                    else if(openCanvasMode())showOpenCanvasLayoutPicker(dock.parallelLayoutAnchor());
                    else showParallelLayoutPicker(dock.parallelLayoutAnchor());
                });
        dock.setPressChanged(this::updateDockHold);
        dock.setBeforeDrag(dockPopover::dismiss);
        dock.setDragListener(new StageDock.DragListener(){
            @Override public boolean allowDiagonalDrag(){return hyperMode();}
            @Override public boolean onStart(StageDock.Item item,View anchor,float rawX,float rawY){return beginDockDrag(item,anchor,rawX,rawY);}
            @Override public void onMove(float rawX,float rawY){moveDockDrag(rawX,rawY);}
            @Override public void onEnd(float rawX,float rawY,boolean commit){endDockDrag(rawX,rawY,commit);}
        });
        FrameLayout.LayoutParams dockParams=new FrameLayout.LayoutParams(-2,dock.heightPx(),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        dockParams.bottomMargin=dp(StageLayout.DOCK_INSET_DP)-dockParams.height;
        dockParams.leftMargin=dockParams.rightMargin=dp(24);
        dock.setVisibility(View.INVISIBLE);
        scene.addView(dock,index,dockParams);dock.setTranslationZ(dp(65));
        if(index>=0&&floatingHub!=null){
            int hubIndex=scene.indexOfChild(floatingHub);
            FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)floatingHub.getLayoutParams();
            scene.removeView(floatingHub);
            floatingHub=floatingHub.forDisplay(context);
            floatingHub.setTranslationZ(dp(60));
            scene.addView(floatingHub,hubIndex,params);
        }
    }
    private void refreshDock(){
        if(dock==null||draft==null)return;
        validateScrollPair();
        syncPersistentDockInsets();
        WorkspaceOptions options=draft.snapshot().options;
        boolean floating=floatingControlsMode();
        boolean persistent=persistentDockActive();
        boolean floatingOverlay=floatingDockActive();
        boolean showDock=persistent||floatingOverlay;
        dockShown=showDock;
        if(!stageChromeReady()){
            dock.setVisibility(View.INVISIBLE);
            dock.setChromeInteractive(false);
            updateStageControls();
            return;
        }
        boolean taskbarVisible=desktopMode()&&desktopController.syncTaskbar();
        boolean taskMenu=DesktopTaskbar.isTaskAnchor(dockPopover.anchor());
        if(taskMenu?!taskbarVisible:!showDock)dismissDockInteraction(dockDragging);
        updateDockHold();
        dock.showParallelActions(false,false,false);
        if(showDock||desktopMode()){
            List<StageDock.Item> items=new ArrayList<>();
            List<DockModel.Window> running=new ArrayList<>();for(AppWindow w:windows)running.add(new DockModel.Window(w.id,w.component,w.userId));
            List<String> recent=recentAppsForPicker();
            recent.removeIf(component->dockCatalog.get(component,this::refreshDock).unavailable);
            for(DockModel.Entry entry:DockModel.entries(options,running,recent)){
                if(entry.fixed!=null&&entry.fixed.isFolder()){
                    List<StageDock.Item> children=new ArrayList<>();
                    for(DockModel.Entry member:entry.children)children.add(dockAppItem(member));
                    items.add(new StageDock.Item(entry.fixed.id,entry.fixed.name,children));
                }else items.add(dockAppItem(entry));
            }
            if(parallelMode()||openCanvasMode())items.sort((a,b)->{
                if(a.slot>0!=b.slot>0)return a.slot>0?-1:1;
                return a.slot>0&&b.slot>0?Integer.compare(a.slot,b.slot):0;
            });
            if(desktopMode())desktopController.shortcuts(items,id->{
                AppWindow w=byId(id);
                return w==null?null:w.windowId;
            });
            if(showDock){
                dock.render(items,(item,anchor)->{
                    if(!item.isFolder()&&presentation.floatingControlsVisible())setFloatingControlsVisible(false);
                    selectDockItem(item,anchor);
                },this::showDockActions,this::pickApp);
                if(dockPopover.isShowing()){
                    for(StageDock.Item item:items)if(item.isFolder())dockPopover.refreshFolder(item);
                }
            }
        }
        if(floating){
            dock.setTranslationX(0f);
            dock.setRevealed(showDock);
            dock.setChromeInteractive(showDock);
        }else renderFullscreenChrome();
        updateStageControls();
    }

    private StageDock.Item dockAppItem(DockModel.Entry entry){
        AppWindow w=byId(entry.id);
        DockCatalog.Asset asset=w==null?dockCatalog.get(entry.component,this::refreshDock):null;
        AppWindow focus=floatingControlsMode()?inputTarget():null;
        int tile=w==null?-1:parallelMode()?parallelTile(w):openCanvasMode()?openCanvasSlot(w)
                :hyperMode()?(isHyperWindowOnScreen(w.windowId)?0:-1):-1;
        int members=tile<0?0:slots.card(w.id).apps.size();
        boolean selected=floatingControlsMode()?(w!=null&&w==focus):(w!=null&&slots.primary()==w.id);
        boolean backgroundActive=hyperMode()&&isHyperBackgroundActiveShown(w);
        return new StageDock.Item(entry.key,entry.id,entry.component,w==null?asset.name:w.name,
                w==null?asset.icon:w.badge.icon.getDrawable(),selected,entry.section,
                w==null?!asset.unavailable:w.available,tile+1,members,backgroundActive);
    }
    private String dockAppLabel(String component){return dockCatalog.get(component,this::refreshDock).name;}
    private List<String> recentAppsForPicker(){
        List<String> recent=new ArrayList<>();
        if(draft!=null)recent.addAll(draft.snapshot().options.recentApps);
        recent.addAll(recentDockApps);
        return recent;
    }
    private void updateDockHold(){
        if(desktopController!=null){
            boolean locked=desktopMode()&&(activeDialog!=null
                    ||(dockPopover!=null&&dockPopover.isShowing())||desktopTrayPopup!=null);
            desktopController.setTaskbarOverlayLocked(locked);
        }
    }
    private void dismissDockInteraction(){
        dismissDockInteraction(true);
    }
    private void dismissDockInteraction(boolean clearDragOverlay){
        if(dock!=null)dock.cancelPress();
        if(dockPopover!=null)dockPopover.dismiss();
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        railMenuHolding=false;
        dockDragging=false;
        activeDockDragItem=null;
        dockSplitDrop=null;
        cancelHyperDrop();
        if(dock!=null)dock.setDragHidden(false);
        if(clearDragOverlay&&dockDragOverlay!=null)dockDragOverlay.clearImmediate();
        updateDockHold();
    }
    private boolean pinnedInDock(String component){
        DockEntry entry=draft.snapshot().options.dockLocation(component);
        return entry!=null&&!entry.isFolder();
    }
    private void loadDockRecents(){
        if(ending||service==null)return;
        dockRecents.load(apps->{
            if(ending)return;
            recentDockApps.clear();
            for(String app:apps)if(!new AppTarget(app).packageName.equals(getPackageName()))recentDockApps.add(app);
            refreshDock();
            if(activeDialog instanceof AppPanel)((AppPanel)activeDialog).refreshRecents();
        },message->{});
    }
    private void updateOptions(WorkspaceOptions options){
        if(ending||draft==null||options==draft.snapshot().options)return;
        StageLayout currentLayout=layout();
        boolean prevDockCanvas=reservesDockCanvas(currentLayout);
        boolean prevPersistent=persistentDockActive();
        draft.options(options);
        boolean nextPersistent=persistentDockActive();
        if(nextPersistent)presentation.setFloatingControlsVisible(false);
        syncPersistentDockInsets();
        refreshDock();
        if(oneStepMode()&&oneStepController!=null)oneStepController.syncWindows();
        syncFloatingHubAndDockBounds();
        syncSideSecondaryAction();
        if(prevPersistent!=nextPersistent||(!floatingControlsMode()&&prevDockCanvas!=reservesDockCanvas(currentLayout))){
            layoutDirty=true;
            relayout(true);
        }
        queueWorkspaceSave();
    }
    private void dockSettings(){
        dockSettings(null,null);
    }
    private void dockSettings(View anchor,Runnable onBack){
        dockSettings(anchor,onBack,"全部设置");
    }
    private void dockSettings(View anchor,Runnable onBack,String backLabel){
        StageChromePolicy.GlobalControl ctrl=globalControl();
        boolean hasEdgeBar=ctrl.hasFloatingHub()
                &&floatingHubConfig!=null&&floatingHubConfig.idleStyle==FloatingHubConfig.IdleStyle.EDGE_BAR;
        boolean translucent=ctrl.hasFloatingHub()
                &&floatingHubConfig!=null&&floatingHubConfig.idleStyle==FloatingHubConfig.IdleStyle.TRANSLUCENT_CAPSULE;
        new DockPreferencesPanel(this,()->draft.snapshot().options,this::updateOptions,
                this::showWorkbenchDialog,this::dockAppLabel,dockFolders,hasEdgeBar,translucent,
                anchor,onBack,backLabel,dockCatalog).display();
    }
    private boolean canShowDockPopover(View anchor){
        return !ending&&!paused&&draft!=null&&isDockVisibleNow()
                &&anchor!=null&&anchor.isAttachedToWindow()&&(activeDialog==null||!activeDialog.isShowing());
    }
    private void selectDockItem(StageDock.Item item,View anchor){
        if(!item.isFolder()){
            activateDockApp(item);
            return;
        }
        if(!canShowDockPopover(anchor))return;
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        if(!dockPopover.isShowing())keyboard.release(service,session);
        dockPopover.showFolder(anchor,item,member->{
            dockPopover.dismiss();
            if(presentation.floatingControlsVisible())setFloatingControlsVisible(false);
            activateDockApp(member);
        },(member,child)->showDockActions(member,anchor));
        updateDockHold();
    }
    private void activateDockApp(StageDock.Item item){
        if(ending||!item.available)return;
        if(item.id>=0){
            AppWindow w=byId(item.id);
            WorkspaceCard card=dockCard(w);
            if(card!=null&&w.available){
                if(parallelMode()&&parallelTiles.indexOf(card.id)<0)restoreParallelGrid();
                if(parallelMode()&&!parallelTiles.hasPins()&&parallelTiles.needsReplacementTarget(card.id))
                    chooseParallelSlot(cardName(w),target->selectFromPicker(w,target));
                else if(openCanvasMode()&&openCanvas.needsReplacementTarget(card.id))showOpenCanvasSlotPicker(w,null);
                else selectTappedWindow(w,()->arrange(true),-1);
            }
        }else addApp(item.component);
    }
    private void showDockMenu(View anchor,String name,Drawable icon,List<DockPopover.Action> actions){
        if(!canShowDockPopover(anchor))return;
        presentDockMenu(anchor,name,icon,actions);
    }
    private void presentDockMenu(View anchor,String name,Drawable icon,List<DockPopover.Action> actions){
        if(railRadialMenu!=null)railRadialMenu.dismissImmediate();
        portraitHint.hide();
        secureWindowBanner.hide();
        imeCompatBanner.hide();
        if(!dockPopover.isShowing())keyboard.release(service,session);
        dockPopover.showMenu(anchor,name,icon,actions);
        updateDockHold();
    }
    private void showDockActions(StageDock.Item item,View anchor){
        if(!canShowDockPopover(anchor))return;
        List<DockPopover.Action> actions=new ArrayList<>();
        if(item.isFolder()){
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPS,"编辑文件夹应用",false,()->dockFolders.edit(item.folderId,()->{})));
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.RENAME,"重命名",false,()->dockFolders.rename(item.folderId,()->{})));
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.REMOVE,"解散文件夹",false,
                    ()->updateOptions(draft.snapshot().options.dissolveDockFolder(item.folderId))));
        }else{
            WorkspaceCard card=dockCard(byId(item.id));
            if(item.running&&card==null)return;
            DockEntry location=draft.snapshot().options.dockLocation(item.component);
            boolean inFolder=location!=null&&location.isFolder();
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.FOLDER,inFolder?"移入其他文件夹":"移入文件夹",false,false,
                    ()->chooseDockFolder(item,anchor)));
            String fixed=location==null?"固定到 Dock":inFolder?"移回 Dock 固定区":"取消固定";
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CHECK,fixed,false,()->editDockPin(item.component)));
            if(item.component!=null&&!WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,item.component))
                actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPEARANCE,getString(R.string.window_adapt_title),false,false,
                        ()->showDockDisplayProfileMenu(item,anchor)));
            if(card!=null){
                AppWindow dockWindow=byId(item.id);
                if(dockWindow!=null&&(!parallelMode()||parallelTiles.indexOf(card.id)>=0&&!parallelTiles.pinned(card.id))
                        &&(!openCanvasMode()||openCanvas.indexOf(card.id)>=0)){
                    actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPS,"替换",false,
                            ()->withDockWindow(item.id,target->{
                                if(parallelMode()||openCanvasMode())pickApp(card.id);
                                else pickApp(null,target);
                            })));
                }
                if(spatialMode()&&dockWindow!=null&&dockWindow.ready&&!dockWindow.activityPaused){
                    actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CROP_CAPTURE,
                            dockWindow.region==null?"自由拼装":"调整裁切范围",false,()->withDockWindow(item.id,this::editSlice)));
                    if(dockWindow.region!=null)actions.add(new DockPopover.Action(WorkbenchIcon.Kind.COLLAPSE,
                            "还原完整窗口",false,()->withDockWindow(item.id,this::restoreSlice)));
                }
                if(individualActivityMode()&&PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT)&&dockWindow!=null){
                    boolean active=isWindowKeptActive(dockWindow);
                    String activeLabel=active?"关闭后台活跃":"后台保持活跃";
                    actions.add(new DockPopover.Action(WorkbenchIcon.Kind.LIVE,activeLabel,false,
                            ()->withDockWindow(item.id,target->{
                                boolean activeNow=toggleWindowKeepActive(target);
                                notice(activeNow?"已保持「"+target.name+"」后台活跃":"已允许「"+target.name+"」离屏暂停");
                            })));
                }else if(!parallelMode()&&!spatialMode()&&!desktopMode()&&PlatformCapabilities.supportsRailPause(android.os.Build.VERSION.SDK_INT)&&dockWindow!=null&&!slots.primaryCard(dockWindow.id)){
                    boolean active=railActivity.isCardKeptActive(card.id);
                    boolean globalKeep=railActivity.keepActive();
                    WorkbenchIcon.Kind activeIcon=WorkbenchIcon.Kind.LIVE;
                    String activeLabel=active?(globalKeep?"单独暂停此卡":"取消保持活跃"):(globalKeep?"恢复此卡活跃":"保持此卡活跃");
                    actions.add(new DockPopover.Action(activeIcon,activeLabel,false,
                            ()->withDockWindow(item.id,this::toggleWindowKeepActive)));
                }
                if(PlatformCapabilities.supportsWindowTransactions(android.os.Build.VERSION.SDK_INT)&&dockWindow!=null&&dockWindow.display>0&&dockWindow.ready&&!dockWindow.removed&&!dockWindow.closing)
                    actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PHYSICAL_SCREEN,getString(R.string.dock_open_on_physical),false,
                            ()->withDockWindow(item.id,this::openOnPhysicalDisplay)));
                actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PLUS,"新建此应用窗口",false,
                        ()->withDockWindow(item.id,this::newInstance)));
                if(card.apps.size()>1)actions.add(new DockPopover.Action(WorkbenchIcon.Kind.SPLIT,"移出分屏组",false,
                        ()->withDockWindow(item.id,this::detachFromGroup)));
                actions.add(new DockPopover.Action(WorkbenchIcon.Kind.CLOSE,"关闭此窗口",true,
                        ()->withDockWindow(item.id,this::remove)));
            }
        }
        Drawable icon=item.isFolder()?new WorkbenchIcon(WorkbenchIcon.Kind.FOLDER,WorkbenchUi.MUTED):item.icon;
        showDockMenu(anchor,item.name,icon,actions);
    }
    private void showDockDisplayProfileMenu(StageDock.Item item,View anchor){
        ComponentName parsed=ComponentName.unflattenFromString(item.component);
        if(parsed==null)return;
        String packageName=parsed.getPackageName();
        AppWindow window=byId(item.id);
        AppDisplayProfile profile=window!=null?window.displayProfile
                :displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
        List<DockPopover.Action> actions=new ArrayList<>();
        for(WindowActionMenu.AspectOption option:WindowActionMenu.AspectOption.values()){
            WorkbenchIcon.Kind icon=option.selected(profile.mode)?WorkbenchIcon.Kind.CHECK:WorkbenchIcon.Kind.APPEARANCE;
            actions.add(new DockPopover.Action(icon,getString(option.titleRes),
                    ()->saveDisplayProfile(packageName,profile.withMode(option.mode))));
        }
        actions.add(new DockPopover.Action(WorkbenchIcon.Kind.APPEARANCE,
                getString(R.string.window_scale_entry,scaleLabel(profile.scale)),false,false,
                ()->showDockScaleChoices(item,anchor,packageName)));
        dockPopover.showMenu(anchor,getString(R.string.window_adapt_title),item.icon,actions,()->showDockActions(item,anchor));
    }
    private void showDockScaleChoices(StageDock.Item item,View anchor,String packageName){
        AppWindow window=byId(item.id);
        AppDisplayProfile profile=window!=null?window.displayProfile
                :displayProfiles.getOrDefault(packageName,AppDisplayProfile.DEFAULT);
        dockPopover.showMenu(anchor,getString(R.string.window_scale_title),item.icon,List.of(
                scaleAction(packageName,profile,AppDisplayProfile.Scale.COMPACT,R.string.window_scale_compact),
                scaleAction(packageName,profile,AppDisplayProfile.Scale.STANDARD,R.string.window_scale_standard),
                scaleAction(packageName,profile,AppDisplayProfile.Scale.LARGE,R.string.window_scale_large)),()->showDockDisplayProfileMenu(item,anchor));
    }
    private DockPopover.Action scaleAction(String packageName,AppDisplayProfile current,
            AppDisplayProfile.Scale scale,int labelRes){
        boolean selected=current.scale==scale;
        return new DockPopover.Action(selected?WorkbenchIcon.Kind.CHECK:WorkbenchIcon.Kind.APPEARANCE,
                getString(labelRes),()->saveDisplayProfile(packageName,current.withScale(scale)));
    }
    private String scaleLabel(AppDisplayProfile.Scale scale){
        if(scale==AppDisplayProfile.Scale.COMPACT)return getString(R.string.window_scale_compact);
        if(scale==AppDisplayProfile.Scale.LARGE)return getString(R.string.window_scale_large);
        return getString(R.string.window_scale_standard);
    }
    private WorkspaceCard dockCard(AppWindow window){
        return window==null||window.closing||window.removed?null:slots.card(window.id);
    }
    private void withDockWindow(int id,java.util.function.Consumer<AppWindow> action){
        AppWindow w=byId(id);
        if(!ending&&dockCard(w)!=null)action.accept(w);
    }
    private void chooseDockFolder(StageDock.Item item,View anchor){
        WorkspaceOptions options=draft.snapshot().options;
        DockEntry location=options.dockLocation(item.component);
        List<DockPopover.Action> actions=new ArrayList<>();
        for(DockEntry entry:options.dockEntries)if(entry.isFolder()&&entry!=location){
            actions.add(new DockPopover.Action(WorkbenchIcon.Kind.FOLDER,entry.name,false,()->{
                try{updateOptions(draft.snapshot().options.moveToDockFolder(entry.id,item.component));}
                catch(IllegalArgumentException error){dockPinLimit();}
            }));
        }
        actions.add(new DockPopover.Action(WorkbenchIcon.Kind.PLUS,"新建文件夹",false,
                ()->dockFolders.create(item.component,()->{})));
        dockPopover.showMenu(anchor,"移入文件夹",null,actions,()->showDockActions(item,anchor));
    }
    private void editDockPin(String component){
        WorkspaceOptions options=draft.snapshot().options;
        DockEntry location=options.dockLocation(component);
        try{
            updateOptions(location!=null&&location.isFolder()?options.removeFromDockFolder(location.id,component)
                    :options.pin(component,location==null));
        }catch(IllegalArgumentException error){dockPinLimit();}
    }
    private void dockPinLimit(){notice("最多固定 "+WorkspaceOptions.MAX_DOCK_APPS+" 个应用");}

    private void beginHyperDrop(boolean adding){
        cancelHyperDrag();
        hyperDrop.begin(hyperSession,ribbon.layout(false),stageDensity(),
                presentation.workspaceFullscreen(),adding);
        if(hyperDrop.arming())syncResizeVeil();
    }
    private void previewHyperDrop(float x,float y){
        if(hyperDrop.move(ribbon.layout(false),x,y)){
            syncResizeVeil();
            arrange(true);
        }
        dockDragOverlay.setDropTarget(hyperDrop.target(),hyperDrop.label());
    }
    private void cancelHyperDrop(){
        boolean restoringPreview=hyperDrop.clear();
        if(!hyperMode()||ending)return;
        if(restoringPreview)arrange(!paused);
        else syncResizeVeil();
    }
    private boolean commitHyperDrop(int id,String component,float x,float y){
        if(ending||paused||switchingDefinition)return false;
        AppWindow existing=byId(id);
        if(id>=0?(dockCard(existing)==null||!existing.available)
                :dockCatalog.get(component,this::refreshDock).unavailable)return false;
        boolean preview=hyperDrop.previewing()||hyperDrop.arming();
        int index=hyperDrop.finish(ribbon.layout(false),x,y);
        if(index<0){
            if(preview)arrange(true);
            return false;
        }
        setFloatingControlsVisible(false);
        if(dockDragOverlay.getVisibility()!=View.GONE)dockDragOverlay.clearImmediate();
        if(id<0){
            int previousSize=hyperSession.size();
            addApp(component,0,null,index);
            if(preview&&hyperSession.size()==previousSize)arrange(true);
        }else select(existing,()->arrange(true));
        return true;
    }
    private boolean beginDockDrag(StageDock.Item item,View anchor,float rawX,float rawY){
        if(ending||paused||item==null||item.isFolder()||!item.available||scene.getWidth()==0)return false;
        if(parallelMode()&&parallelTiles.enlarged()){notice("请先回到原布局");return false;}
        if(!isDockVisibleNow())return false;
        for(AppWindow w:windows)w.cancelTouch();
        dockDragging=true;
        activeDockDragItem=item;
        dockSplitDrop=planSplitDrop(null);
        if(hyperMode())beginHyperDrop(item.id<0);
        updateDockHold();
        scene.getLocationOnScreen(controlLocation);
        float sceneX=rawX-controlLocation[0],sceneY=rawY-controlLocation[1];
        int[] anchorLoc=new int[2];anchor.getLocationOnScreen(anchorLoc);
        float anchorX=anchorLoc[0]-controlLocation[0]+anchor.getWidth()/2f;
        float anchorY=anchorLoc[1]-controlLocation[1]+anchor.getHeight()/2f;
        if(parallelMode()){
            AppWindow source=byId(item.id);
            parallelDropSourceId=source==null?item.component:slots.card(source.id).id;
        }
        dockDragOverlay.begin(item.icon,anchorX,anchorY,sceneX,sceneY,floatingControlsMode()?12f:16f);
        moveDockDrag(rawX,rawY);
        return true;
    }
    private boolean inRailArea(float sx,float sy){
        if(railHidden())return false;
        if(horizontalRail())return layout().inHorizontalRail(sy,dp(12));
        return style.railRight?sx>scene.getWidth()-railWidth():sx<railWidth();
    }
    private boolean railCardHit(StageLayout.Bounds b,float sx,float sy){
        return horizontalRail()?sx>=b.left&&sx<=b.right:sy>=b.top&&sy<=b.bottom;
    }
    private void moveDockDrag(float rawX,float rawY){
        if(!dockDragging||activeDockDragItem==null)return;
        scene.getLocationOnScreen(controlLocation);
        float sx=rawX-controlLocation[0],sy=rawY-controlLocation[1];
        dockDragOverlay.move(sx,sy);
        if(hyperMode()){
            if(!hitsControl(dock,rawX,rawY))dock.setDragHidden(true);
            previewHyperDrop(sx,sy);
            return;
        }
        if(spatialMode()||desktopMode()){
            if(!hitsControl(dock,rawX,rawY))dock.setDragHidden(true);
            float edge=dp(46);
            boolean inside=sy<=scene.getHeight()-dp(72);
            dockDragOverlay.setDropTarget(inside?new StageLayout.Bounds(sx-edge,sy-edge,sx+edge,sy+edge):null,
                    inside?"放到这里":null);
            return;
        }
        if(parallelMode()){
            if(!hitsControl(dock,rawX,rawY))dock.setDragHidden(true);
            String target=parallelDropCardAt(sx,sy);
            setParallelDropTarget(target);
            return;
        }
        if(openCanvasMode()){
            if(!hitsControl(dock,rawX,rawY))dock.setDragHidden(true);
            OpenCanvasLayout ocLayout=canvasController.layout();
            boolean dockStillCovering=!dock.isDragHidden()&&hitsControl(dock,rawX,rawY);
            boolean insideScene=sx>=0f&&sx<scene.getWidth()&&sy>=0f&&sy<scene.getHeight();
            if(dockStillCovering||!insideScene){dockDragOverlay.setDropTarget(null,null);return;}
            int slot=ocLayout.dockDropSlot(sx,sy,false);
            AppWindow dragged=byId(activeDockDragItem.id);
            int draggedSlot=dragged==null?-1:openCanvasSlot(dragged);
            if(openCanvas.size()<OpenCanvasSession.MAX_VISIBLE){
                if(draggedSlot>=0&&slot>=0&&slot!=draggedSlot){
                    dockDragOverlay.setDropTarget(ocLayout.visibleSlice(slot),
                            openCanvas.isSlotEmpty(slot)?"移至空位":"交换位置");
                }else if(draggedSlot<0){
                    if(slot>=0&&openCanvas.isSlotEmpty(slot)){
                        dockDragOverlay.setDropTarget(ocLayout.visibleSlice(slot),"放入此空位");
                    }else{
                        dockDragOverlay.setDropTarget(new StageLayout.Bounds(dp(12),dp(12),scene.getWidth()-dp(12),scene.getHeight()-dp(12)),"加入全景屏");
                    }
                }else{
                    dockDragOverlay.setDropTarget(null,null);
                }
            }else if(slot>=0){
                String targetCardId=openCanvas.cardAtSlot(slot);
                syncCardNames();
                String targetName=targetCardId!=null?cardNames.getOrDefault(targetCardId,targetCardId):"此窗口";
                if(draggedSlot==slot)dockDragOverlay.setDropTarget(null,null);
                else dockDragOverlay.setDropTarget(ocLayout.visibleSlice(slot),(draggedSlot>=0?"与 ":"替换 ")+targetName+(draggedSlot>=0?" 交换":""));
            }else{
                dockDragOverlay.setDropTarget(null,null);
            }
            return;
        }
        if(sy>scene.getHeight()-dp(72)){
            dockDragOverlay.setDropTarget(null,null);
            return;
        }
        previewDockMember(byId(activeDockDragItem.id),sx,sy);
    }
    private void previewDockMember(AppWindow dragged,float sx,float sy){
        boolean inRail=inRailArea(sx,sy);
        if(inRail){
            AppWindow candidateHit=null;StageLayout.Bounds hitBounds=null;
            for(AppWindow candidate:windows)if(candidate!=dragged&&!candidate.closing&&!slots.primaryCard(candidate.id)){
                StageLayout.Bounds b=visualTarget(slots.slotOf(candidate.id));
                if(railCardHit(b,sx,sy)){candidateHit=candidate;hitBounds=b;break;}
            }
            if(candidateHit!=null){
                dockDragOverlay.setDropTarget(hitBounds,"加入 "+cardName(candidateHit)+" 分组");
            }else if(dragged!=null&&slots.primaryCard(dragged.id)&&slots.card(dragged.id).apps.size()>1){
                if(horizontalRail()){
                    dockDragOverlay.setDropTarget(new StageLayout.Bounds(railLeft(),railTop(),railRight(),railBottom()),bottomRail()?"移至底部栏":"移至顶部栏");
                }else{
                    float rl=style.railRight?scene.getWidth()-railWidth()+dp(8):dp(8);
                    dockDragOverlay.setDropTarget(new StageLayout.Bounds(rl,railTop(),rl+railWidth()-dp(16),railBottom()),"移至侧栏");
                }
            }else{
                dockDragOverlay.setDropTarget(null,null);
            }
            return;
        }
        AppWindow main=primary();
        if(main!=null&&(dragged==null||!slots.primaryCard(dragged.id))){
            if(dockSplitDrop!=null){
                dockDragOverlay.setSplitTarget(dockSplitDrop.target==slots.card(main.id)?dockSplitDrop.at(sx,sy):null);
            }else{
                String label=slots.card(main.id).apps.size()==1?"与 "+cardName(main)+" 分屏":"加入主分屏";
                dockDragOverlay.setDropTarget(target(0),label);
            }
        }else{
            dockDragOverlay.setDropTarget(null,null);
        }
    }
    private void endDockDrag(float rawX,float rawY,boolean commit){
        if(!dockDragging)return;
        StageDock.Item item=activeDockDragItem;
        activeDockDragItem=null;
        scene.getLocationOnScreen(controlLocation);
        float sx=rawX-controlLocation[0],sy=rawY-controlLocation[1];
        if(hyperMode()){
            dock.setDragHidden(false);
            dockDragging=false;
            updateDockHold();
            if(!commit||item==null||!item.available||!commitHyperDrop(item.id,item.component,sx,sy)){
                cancelHyperDrop();
                dockDragOverlay.cancelBack();
            }
            return;
        }
        if(spatialMode()||desktopMode()){
            dock.setDragHidden(false);
            dockDragging=false;
            updateDockHold();
            if(!commit||item==null||sy>scene.getHeight()-dp(72)){dockDragOverlay.cancelBack();return;}
            AppWindow source=byId(item.id);
            if(source==null&&item.id<0){
                AppTarget target=new AppTarget(item.component);
                for(AppWindow w:windows)if(w.userId==target.userId&&w.packageName.equals(target.packageName)){source=w;break;}
                if(source==null)source=addTarget(target);
            }
            if(source==null||source.closing||source.removed){dockDragOverlay.cancelBack();return;}
            if(desktopMode()){
                desktop.place(desktopWindow(source),sx,sy);
                dockDragOverlay.commitTo(windowTarget(source));
                setFloatingControlsVisible(false);
                select(source);
                commitDesktopChange(source.windowId,true);
                return;
            }
            spatial.place(source.windowId,sx,sy);
            board.enterApp();
            focusSpatial(source);
            drawSpatialWindows();
            dockDragOverlay.commitTo(windowTarget(source));
            setFloatingControlsVisible(false);
            if(!spatial.preview())ensureWindowLoading(source,true);
            syncRailActivity();
            focusCurrent();
            saveState();
            return;
        }
        if(parallelMode()){
            String destination=commit&&item!=null?parallelDropCardAt(sx,sy):null;
            dock.setDragHidden(false);
            int insertion=ParallelSession.insertionSlot(destination);
            ParallelLayout geometry=parallelLayout(true,insertion);
            int drop=parallelDropIndex(geometry,destination,insertion);
            StageLayout.Bounds commitBounds=ParallelSession.ADD_NEW.equals(destination)?parallelDropAddBounds()
                    :(geometry==null||drop<0?null:geometry.tile(drop));
            dockDragging=false;
            parallelDropSourceId=null;
            setParallelDropTarget(null);
            syncParallelEdgeGesture();
            updateDockHold();
            if(destination==null||item==null){dockDragOverlay.cancelBack();return;}
            if(!dropParallelCard(item.id,item.component,destination)){dockDragOverlay.cancelBack();return;}
            dockDragOverlay.commitTo(commitBounds);
            return;
        }
        if(openCanvasMode()){
            boolean dockStillCovering=!dock.isDragHidden()&&hitsControl(dock,rawX,rawY);
            boolean insideScene=sx>=0f&&sx<scene.getWidth()&&sy>=0f&&sy<scene.getHeight();
            dock.setDragHidden(false);
            dockDragging=false;
            updateDockHold();
            if(!commit||item==null||dockStillCovering||!insideScene){dockDragOverlay.cancelBack();return;}
            OpenCanvasLayout ocLayout=canvasController.layout();
            int slot=ocLayout.dockDropSlot(sx,sy,false);
            AppWindow source=byId(item.id);
            WorkspaceCard sourceCard=source==null?null:slots.card(source.id);
            if(slot>=0&&openCanvas.isSlotEmpty(slot)){
                if(item.id>=0&&(sourceCard==null||source.closing||source.removed)){
                    dockDragOverlay.cancelBack();return;
                }
                if(source==null){
                    if(dockCatalog.get(item.component,this::refreshDock).unavailable){dockDragOverlay.cancelBack();return;}
                    source=addTarget(new AppTarget(item.component),false,true,-1);
                }
                if(source==null){dockDragOverlay.cancelBack();return;}
                dockDragOverlay.commitTo(ocLayout.visibleSlice(slot));
                selectOpenCanvasWindowToSlot(source,slot);
                return;
            }
            String targetCardId=slot>=0?openCanvas.cardAtSlot(slot):null;
            targetCardId=openCanvas.dropTarget(sourceCard==null?null:sourceCard.id,targetCardId);
            if((item.id>=0&&(sourceCard==null||source.closing||source.removed))||!openCanvas.acceptsDrop(sourceCard==null?null:sourceCard.id,targetCardId)){
                dockDragOverlay.cancelBack();return;
            }
            if(source==null){
                if(dockCatalog.get(item.component,this::refreshDock).unavailable){dockDragOverlay.cancelBack();return;}
                source=addTarget(new AppTarget(item.component));
            }
            if(source==null){dockDragOverlay.cancelBack();return;}
            StageLayout.Bounds commitBounds=slot>=0?ocLayout.visibleSlice(slot):new StageLayout.Bounds(dp(12),dp(12),scene.getWidth()-dp(12),scene.getHeight()-dp(12));
            dockDragOverlay.commitTo(commitBounds);
            selectOpenCanvasWindow(source,targetCardId);
            return;
        }
        dock.setDragHidden(false);
        dockDragging=false;
        updateDockHold();
        if(!commit||item==null||!dropDockMember(item.id,item.component,sx,sy,true))dockDragOverlay.cancelBack();
        dockSplitDrop=null;
        if(presentation.floatingControlsVisible())setFloatingControlsVisible(false);
    }
    private boolean dropDockMember(int id,String component,float sx,float sy,boolean animateIcon){
        if(sy>scene.getHeight()-dp(72))return false;
        AppWindow window=byId(id);
        if(id>=0&&(dockCard(window)==null||!window.available))return false;
        boolean inRail=inRailArea(sx,sy);
        AppWindow destination=inRail?null:primary();
        SplitDrop plan=inRail?null:dockSplitDrop;
        if(plan!=null&&slots.card(slots.primary())!=plan.target)return false;
        SplitDrop.Slot slot=plan==null?null:plan.at(sx,sy);
        StageLayout.Bounds commitBounds=inRail?null:slot==null?target(0):slot.bounds();
        if(inRail)for(AppWindow candidate:windows)if(candidate!=window&&!candidate.closing&&!slots.primaryCard(candidate.id)){
            StageLayout.Bounds bounds=visualTarget(slots.slotOf(candidate.id));
            if(railCardHit(bounds,sx,sy)){destination=candidate;commitBounds=bounds;break;}
        }
        boolean valid=inRail?(destination!=null||(window!=null&&slots.primaryCard(window.id)&&slots.card(window.id).apps.size()>1))
                :(destination!=null&&(window==null||!slots.primaryCard(window.id)));
        if(!valid)return false;
        boolean added=window==null;
        if(added){
            if(dockCatalog.get(component,this::refreshDock).unavailable)return false;
            window=addTarget(new AppTarget(component));
            if(window==null)return false;
        }
        if(animateIcon)dockDragOverlay.commitTo(commitBounds);
        final AppWindow dragged=window;final AppWindow target=destination;
        Runnable apply=()->{
            if(ending||paused||dragged.removed||dragged.closing||target!=null&&(target.removed||target.closing))return;
            WorkspaceCard detachedFrom=null;
            if(inRail){
                if(target==null){
                    WorkspaceCard currentCard=slots.card(dragged.id);
                    if(workspaceMode()==WorkspaceMode.STAGE&&slots.primaryCard(dragged.id)
                            &&currentCard!=null&&currentCard.apps.size()>1&&!currentCard.effectiveFreeform()){
                        detachedFrom=currentCard;
                    }
                    slots.detach(dragged.id);
                }else slots.moveMember(dragged.id,target.id);
            }else{
                if(!slots.primaryCard(target.id)||slots.primaryCard(dragged.id)
                        ||plan!=null&&slots.card(target.id)!=plan.target)return;
                if(plan!=null)liveReflow=true;
                slots.moveMember(dragged.id,target.id,slot==null?-1:slot.index());
            }
            if(added)selection.awaitOpen(dragged.id,null);
            if(detachedFrom!=null)splitGroupChanged(detachedFrom);
            else groupChanged();
        };
        resumeRailCard(dragged,()->{if(target!=null&&slots.card(target.id)!=slots.card(dragged.id))resumeRailCard(target,apply,null);else apply.run();},null);
        return true;
    }
    private boolean handleDockDrag(android.view.DragEvent event){
        if(!(event.getLocalState() instanceof StageDock.Drag)||ending)return false;
        StageDock.Drag drag=(StageDock.Drag)event.getLocalState();
        AppWindow window=byId(drag.id);
        if(parallelMode())return handleParallelDockDrag(event,drag,window);
        int action=event.getAction();
        if(action==android.view.DragEvent.ACTION_DRAG_ENDED){
            if(hyperMode()){cancelHyperDrop();dockDragOverlay.clearImmediate();}
            if(dockSplitDrop!=null){dockSplitDrop=null;dockDragOverlay.clearImmediate();}
            dockDragging=false;updateDockHold();return true;
        }
        if(paused||!isDockVisibleNow())return false;
        if(action==android.view.DragEvent.ACTION_DRAG_STARTED){
            if(hyperMode()){
                beginHyperDrop(drag.id<0);
                dockDragOverlay.beginTargetOnly(12f);
            }else{
                dockSplitDrop=planSplitDrop(null);
                if(dockSplitDrop!=null)dockDragOverlay.beginTargetOnly(16f);
            }
            dockDragging=true;updateDockHold();return true;
        }
        if(!dockDragging)return false;
        if(hyperMode()){
            if(action==android.view.DragEvent.ACTION_DRAG_LOCATION)previewHyperDrop(event.getX(),event.getY());
            if(action==android.view.DragEvent.ACTION_DRAG_EXITED)previewHyperDrop(-1,-1);
            if(action==android.view.DragEvent.ACTION_DROP)return commitHyperDrop(drag.id,drag.component,event.getX(),event.getY());
            return true;
        }
        if(action==android.view.DragEvent.ACTION_DROP)
            return dropDockMember(drag.id,drag.component,event.getX(),event.getY(),false);
        if(dockSplitDrop!=null){
            if(action==android.view.DragEvent.ACTION_DRAG_EXITED||event.getY()>scene.getHeight()-dp(72))
                dockDragOverlay.setDropTarget(null,null);
            else if(action==android.view.DragEvent.ACTION_DRAG_LOCATION)
                previewDockMember(window,event.getX(),event.getY());
        }
        return true;
    }
    private boolean dropParallelCard(int id,String component,String destination){
        AppWindow source=byId(id);
        WorkspaceCard card=source==null?null:slots.card(source.id);
        if(ending||paused||switchingDefinition)return false;
        if(source==null?id>=0:card==null||source.closing||source.removed)return false;
        if(!parallelTiles.acceptsDrop(card==null?null:card.id,destination))return false;
        if(source==null){
            if(dockCatalog.get(component,this::refreshDock).unavailable)return false;
            source=addTarget(new AppTarget(component),false,true);
            if(source==null)return false;
            card=slots.card(source.id);
        }
        CardPlacement placement=parallelTiles.planDrop(card.id,destination);
        if(placement==null)return false;
        setParallelControlsVisible(false);
        requestParallelSelection(source,placement,true,null);
        return true;
    }
    private boolean handleParallelDockDrag(android.view.DragEvent event,StageDock.Drag drag,AppWindow source){
        switch(event.getAction()){
            case android.view.DragEvent.ACTION_DRAG_STARTED:
                if(drag.id>=0&&(source==null||source.closing||slots.card(source.id)==null))return false;
                dockDragging=true;
                parallelDropSourceId=source==null?drag.component:slots.card(source.id).id;
                parallelDropDebug="START source="+parallelDropSourceId+" size="+parallelTiles.size();
                if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("parallel_drop_debug",parallelDropDebug).apply();
                return true;
            case android.view.DragEvent.ACTION_DRAG_LOCATION:
                markParallelDragTravel(event,drag);
                String locationTarget=parallelDropCardAt(event.getX(),event.getY());
                parallelDropDebug="LOC x="+event.getX()+" y="+event.getY()+" source="+parallelDropSourceId
                        +" size="+parallelTiles.size()+" target="+locationTarget;
                setParallelDropTarget(locationTarget);
                return true;
            case android.view.DragEvent.ACTION_DRAG_EXITED:
                drag.moved=true;
                parallelDropDebug="EXIT source="+parallelDropSourceId;
                setParallelDropTarget(null);
                return true;
            case android.view.DragEvent.ACTION_DROP:
                markParallelDragTravel(event,drag);
                String destination=parallelDropCardAt(event.getX(),event.getY());
                parallelDropDebug="DROP x="+event.getX()+" y="+event.getY()+" source="+parallelDropSourceId
                        +" size="+parallelTiles.size()+" target="+destination;
                return dropParallelCard(drag.id,drag.component,destination);
            case android.view.DragEvent.ACTION_DRAG_ENDED:
                dockDragging=false;
        activeDockDragItem=null;
        if(dock!=null)dock.setDragHidden(false);
        if(dockDragOverlay!=null)dockDragOverlay.clearImmediate();
                if(BuildConfig.DEBUG)getSharedPreferences("workspace",MODE_PRIVATE).edit().putString("parallel_drop_debug",parallelDropDebug+" END result="+event.getResult()).apply();
                syncParallelEdgeGesture();
                parallelDropSourceId=null;setParallelDropTarget(null);
                if(!drag.moved&&!event.getResult()){
                    setParallelControlsVisible(false);
                    if(source!=null&&slots.card(source.id)!=null)showParallelTileMenu(slots.card(source.id).id,dock);
                }
                return true;
            default:
                return true;
        }
    }
    private void markParallelDragTravel(android.view.DragEvent event,StageDock.Drag drag){
        if(drag.moved)return;
        scene.getLocationOnScreen(controlLocation);
        float screenX=controlLocation[0]+event.getX(),screenY=controlLocation[1]+event.getY();
        if(!hitsControl(dock,screenX,screenY))drag.moved=true;
    }
    private int parallelDropIndex(ParallelLayout geometry,String destination,int insertion){
        if(insertion>=0)return insertion;
        int slot=ParallelSession.emptySlot(destination);
        return slot>=0&&geometry!=null?geometry.emptyIndex(slot):parallelTiles.indexOf(destination);
    }
    private String parallelDropCardAt(float x,float y){
        if(lastFrameNanos!=0||resizing||parallelTiles.enlarged()||parallelTiles.pinned(parallelDropSourceId))return null;
        scene.getLocationOnScreen(controlLocation);
        float screenX=controlLocation[0]+x,screenY=controlLocation[1]+y;
        if((!dock.isDragHidden()&&hitsControl(dock,screenX,screenY))||hitsControl(floatingHub,screenX,screenY))return null;
        // Hit-test the original slots so the insertion preview cannot change its own target.
        ParallelLayout geometry=parallelLayout(false,-1);
        for(int slot=0;slot<ParallelSession.MAX_VISIBLE;slot++){
            int empty=geometry.emptyIndex(slot);
            if(empty<0)continue;
            StageLayout.Bounds bounds=geometry.tile(empty);
            if(x>=bounds.left&&x<bounds.right&&y>=bounds.top&&y<bounds.bottom)
                return ParallelSession.emptyTarget(slot);
        }
        if(parallelDropSourceId!=null&&parallelTiles.indexOf(parallelDropSourceId)<0&&parallelTiles.size()<ParallelSession.MAX_VISIBLE){
            ParallelEdgeDrop.Edge edge=ParallelEdgeDrop.at(x,y,scene.getWidth(),scene.getHeight(),stageDensity());
            if(edge!=null){
                String slot=ParallelSession.insertionTarget(ParallelEdgeDrop.slot(edge,x,y,scene.getWidth(),scene.getHeight(),
                        parallelTiles.size()+1,presentation.parallelPairAxis()));
                return parallelTiles.acceptsDrop(parallelDropSourceId,slot)?slot:null;
            }
        }
        StageLayout.Bounds add=parallelDropAddBounds();
        if(add!=null&&x>=add.left&&x<add.right&&y>=add.top&&y<add.bottom)return ParallelSession.ADD_NEW;
        for(AppWindow w:windows){
            WorkspaceCard card=slots.card(w.id);int index=card==null?-1:parallelTiles.indexOf(card.id);
            if(index<0||w.closing)continue;
            StageLayout.Bounds tile=geometry.tile(index);
            if(x>=tile.left&&x<tile.right&&y>=tile.top&&y<tile.bottom)
                return parallelTiles.acceptsDrop(parallelDropSourceId,card.id)?card.id:null;
        }
        return null;
    }
    private StageLayout.Bounds parallelDropAddBounds(){
        if(parallelDropSourceId==null||scene.getWidth()==0
                ||!parallelTiles.acceptsDrop(parallelDropSourceId,ParallelSession.ADD_NEW))return null;
        float width=dp(150),height=dp(44),bottom=Math.max(height,scene.getHeight()-(dock==null?0:dock.getHeight())-dp(12));
        float center=scene.getWidth()/2f;
        return new StageLayout.Bounds(center-width/2,bottom-height,center+width/2,bottom);
    }
    private String parallelDropLabelFor(String cardId){
        if(cardId==null||cardId.equals(parallelDropSourceId))return null;
        if(ParallelSession.emptySlot(cardId)>=0)return "放入此格";
        if(ParallelSession.isInsertionTarget(cardId))return "边缘分屏";
        if(ParallelSession.ADD_NEW.equals(cardId))return "添加新格";
        if(parallelTiles.indexOf(parallelDropSourceId)>=0)return "交换位置";
        for(AppWindow w:windows)if(slots.card(w.id).id.equals(cardId))return "替换 "+cardName(w);
        return "替换";
    }
    private void setParallelDropTarget(String cardId){
        parallelDropTarget=cardId;
        parallelDropLabel=parallelDropLabelFor(cardId);
        parallelInsertPreviewSlot=ParallelSession.isInsertionTarget(cardId)?ParallelSession.insertionSlot(cardId):
                parallelSelection!=null&&parallelSelection.drop()?parallelInsertPreviewSlot:-1;
        applyParallelResizePreview();
    }
    private StageLayout.Bounds openCanvasMemberBounds(AppWindow w,float left,float top,float right,float bottom){
        return openCanvasMemberBounds(w,new StageLayout.Bounds(left,top,right,bottom));
    }
    private StageLayout.Bounds openCanvasMemberBounds(AppWindow w,StageLayout.Bounds slotBounds){
        WorkspaceCard card=slots.card(w.id);
        StageLayout.Bounds pane=ParallelLayout.member(slotBounds,memberIndex(w,card),card,dp(ParallelLayout.MEMBER_GUTTER_DP));
        return WindowCanvasPolicy.requiresNativeCanvas(android.os.Build.MANUFACTURER,w.component)
                ? StageLayout.fitCanvas(pane,w.canvasWidth,w.canvasHeight):presentCanvas(pane,w,true);
    }
    private void applyOpenCanvasArrangement(boolean animate,boolean fromOverview){
        setFloatingControlsVisible(false);
        liveReflow=true;layoutDirty=true;relayout(animate);
        // Dismissal restored host focus while overview was still active. An
        // unchanged canvas (e.g. Auto to Left/Right) has no resize callback.
        if(fromOverview&&!resizing)focusCurrent();
    }
    private void showOpenCanvasLayoutPicker(View anchor){showOpenCanvasLayoutPicker(anchor,null);}
    private void showOpenCanvasLayoutPicker(View anchor,StageMenuNavigator.Parent parent){
        int count=openCanvas.size();
        if(!openCanvasMode()||count<1)return;
        OpenCanvasPair pair=openCanvas.pair();
        boolean overview=openCanvas.isOverview();
        boolean compactPhone=isOpenCanvasCompactPhone();
        int ocW=canvasController!=null&&scene.getWidth()>0?canvasController.viewportWidth():scene.getWidth();
        int ocH=canvasController!=null&&scene.getHeight()>0?canvasController.viewportHeight():scene.getHeight();
        boolean stacked=compactPhone?ocH>ocW:pair.stacked(ocW,ocH);
        OpenCanvasLayoutPicker.show(this,anchor,count,openCanvas.isPanoramicTrio(),compactPhone,
                openCanvas.expandedCount(),pair,stacked,overview,d->showWorkbenchDialog(d.backTo(parent)),
                this::toggleOpenCanvasOverview,
                ()->{
                    if(openCanvasMode()&&openCanvas.enterPanoramicTrio())applyOpenCanvasArrangement(true,overview);
                },
                axis->{
                    // Snapping both panes together avoids uncovering opposite corners.
                    if(openCanvasMode()&&openCanvas.setPairAxis(axis))applyOpenCanvasArrangement(false,overview);
                },
                ratio->{
                    if(openCanvasMode()&&openCanvas.setSplitRatio(ratio))applyOpenCanvasArrangement(true,overview);
                },
                target->{
                    if(openCanvasMode()&&openCanvas.applyExpandedCount(target))applyOpenCanvasArrangement(true,overview);
                });
    }
    private int restoredParallelVisibleLimit(List<String> savedVisible){
        if(savedVisible!=null&&savedVisible.size()>=2&&savedVisible.size()<ParallelSession.MAX_VISIBLE
                &&presentation.parallelPreset(savedVisible.size())!=null)return savedVisible.size();
        return ParallelSession.MAX_VISIBLE;
    }
    private boolean clearActiveSceneIfPresent(){
        boolean hadActive=adaptiveScene||scenes.active!=null;
        adaptiveScene=false;
        if(scenes.active!=null){
            scenes=scenes.withActive(null);
            persistence.updateScenes(value->value.withActive(null),library->{
                if(!ending)scenes=library.scenes;
            },this::saveFailed);
        }
        return hadActive;
    }
    private void applyParallelPreset(ParallelLayout.Preset preset){
        if(!parallelMode()||ending||preset==null)return;
        parallelTiles.sync(slots.activeCardIds());
        int totalCards=slots.activeCardIds().size();
        int maxSelectable=Math.min(ParallelSession.MAX_VISIBLE,Math.max(parallelTiles.gridCardIds().size(),totalCards));
        if(maxSelectable<2)return;
        boolean defaultFourGrid=preset==ParallelLayout.Preset.FOUR_GRID&&totalCards<ParallelSession.MAX_VISIBLE;
        if(!defaultFourGrid&&preset.tileCount>totalCards)return;
        boolean wasEnlarged=parallelTiles.enlarged();
        ParallelLayout.Preset beforePreset=wasEnlarged?null:parallelLayout(false).preset();
        List<String> beforeVisible=new ArrayList<>(parallelTiles.gridCardIds());
        int beforeLimit=parallelTiles.visibleLimit();
        int targetCount=defaultFourGrid?ParallelSession.MAX_VISIBLE:preset.tileCount;
        if(!parallelTiles.applyTileCount(targetCount,focusedParallelCardId(),defaultFourGrid)){
            notice("已固定超过 "+targetCount+" 个窗口，请先取消固定");
            return;
        }
        int nextCount=parallelTiles.size();
        boolean tilesChanged=wasEnlarged||!beforeVisible.equals(parallelTiles.gridCardIds());
        boolean limitChanged=parallelTiles.visibleLimit()!=beforeLimit;
        if(tilesChanged){
            cancelParallelSelection();
            if(parallelFocus!=null&&parallelTile(parallelFocus)<0)parallelFocus=null;
        }
        if(defaultFourGrid){
            boolean wasActiveScene=adaptiveScene||scenes.active!=null;
            boolean cleared=presentation.setParallelPreset(nextCount,null);
            presentation.resetFractionsFor(ParallelLayout.defaultPreset(
                    nextCount,scene.getHeight()>scene.getWidth(),ParallelLayout.PAIR_AUTO));
            if(!tilesChanged&&!limitChanged&&!cleared&&!wasActiveScene&&beforePreset==ParallelLayout.Preset.FOUR_GRID)return;
            clearActiveSceneIfPresent();
            if(tilesChanged){syncParallelVisibleToDraft();saveCurrentAndParallelLayouts();}
            else saveParallelLayouts();
            applyParallelMenuLayout();
            if(tilesChanged){focusCurrent();refreshDock();scheduleLoads();syncRailActivity();}
            return;
        }
        boolean wasActiveScene=adaptiveScene||scenes.active!=null;
        boolean presetChanged=presentation.setParallelPreset(nextCount,preset);
        if(!tilesChanged&&!limitChanged&&!presetChanged&&!wasActiveScene)return;
        clearActiveSceneIfPresent();
        if(tilesChanged){syncParallelVisibleToDraft();saveCurrentAndParallelLayouts();}
        else saveParallelLayouts();
        applyParallelMenuLayout();
        if(tilesChanged){focusCurrent();refreshDock();scheduleLoads();syncRailActivity();}
    }
    private void applyParallelMenuLayout(){
        // Apply all tiles together so crossing panes or a hidden tile cannot expose the wallpaper.
        setParallelControlsVisible(false);
        deactivateAllDisplayMirrors();
        liveReflow=true;
        layoutDirty=true;
        relayout(false);
    }
    private void showParallelPairLayout(){
        showParallelLayoutPicker(null);
    }
    private void showParallelLayoutPicker(View anchor){showParallelLayoutPicker(anchor,null);}
    private void showParallelLayoutPicker(View anchor,StageMenuNavigator.Parent parent){
        int visibleCount=parallelTiles.gridCardIds().size();
        int totalCount=slots.activeCardIds().size();
        if(!parallelMode()||Math.max(visibleCount,totalCount)<2)return;
        ParallelLayout.Preset current=parallelTiles.enlarged()?null:parallelLayout(false).preset();
        ParallelLayoutPicker.show(this,anchor,visibleCount,totalCount,current,d->showWorkbenchDialog(d.backTo(parent)),
                this::applyParallelPreset);
    }
    private void newInstance(AppWindow w){
        if(w.removed||w.closing)return;
        try{ActivityInfo info=AppLaunchEntries.find(getPackageManager(),ComponentName.unflattenFromString(w.component));
            if(info==null){notice("暂时无法新建窗口");return;}
            if(!InstancePolicy.supports(info.launchMode)){notice("此应用限制单一任务，无法新建独立窗口");return;}
            AppTarget target=new AppTarget(java.util.UUID.randomUUID().toString(),w.component,w.userId);
            if(parallelMode()){
                restoreParallelGrid();
                if(parallelTiles.needsReplacementTarget(null)){
                    chooseParallelSlot(w.name,slot->placeNewInstance(w,target,slot));
                    return;
                }
            }else if(openCanvasMode()&&openCanvas.size()>=OpenCanvasSession.MAX_VISIBLE){
                chooseOpenCanvasSlot(w.name,slot->placeNewInstance(w,target,slot));
                return;
            }
            placeNewInstance(w,target,null);
        }catch(Exception error){notice("暂时无法新建窗口");}
    }
    private void placeNewInstance(AppWindow source,AppTarget target,String slot){
        if(ending||switchingDefinition||source.removed||source.closing)return;
        // As with a picker launch, show the requested window instead of pausing its
        // splash screen in the rail. Keep its independent ID through slot selection.
        AppWindow created=addTarget(target,workspaceMode()==WorkspaceMode.STAGE,slot!=null);
        if(created!=null)selectFromPicker(created,slot);
    }
    private void toggleFreeform(){AppWindow w=primary();if(w==null)return;WorkspaceCard card=slots.card(w.id);if(card.apps.size()<2)return;slots.freeform(w.id,!card.effectiveFreeform());groupChanged();}
    private void arrangementPanel(){arrangementPanel(null);}
    private void arrangementPanel(StageMenuNavigator.Parent parent){AppWindow current=primary();if(current==null)return;WorkspaceCard card=slots.card(current.id);if(card.apps.size()<2)return;
        showWorkbenchDialog(WindowArrangementPanel.create(this,card.effectiveFreeform(),new WindowArrangementPanel.Actions(){
            public void split(){editGroup(new StageMenuNavigator.Parent("布局方式",()->arrangementPanel(parent)));}
            public void freeform(){toggleFreeform();}
            public void tile(){arrangeGroup(false);}public void cascade(){arrangeGroup(true);}
        }).backTo(parent));
    }
    private void arrangeGroup(boolean cascade){AppWindow current=primary();if(current==null)return;List<AppWindow> members=cardMembers(current);
        if(members.size()<2)return;
        if(members.size()>36&&!cascade){notice("请先将此组拆分后平铺");return;}
        slots.freeform(current.id,true);for(int i=0;i<members.size();i++)slots.place(members.get(i).id,cascade?WindowPlacement.initial(i,members.size()):cn.paperfly.workbench.model.WindowArrangements.tile(i,members.size(),scene.getWidth()>scene.getHeight()));groupChanged();
    }
    private Drawable loadAppIcon(ActivityInfo info){
        try{return info.loadIcon(getPackageManager());}
        catch(RuntimeException unavailable){return null;}
    }
    private void flushPendingPackageChanges(){
        if(ending||paused||stopped)return;
        if(!pendingFullPackageRefresh&&pendingPackageChanges.isEmpty())return;
        boolean full=pendingFullPackageRefresh;
        List<String> batch=new ArrayList<>(pendingPackageChanges);
        pendingFullPackageRefresh=false;
        pendingPackageChanges.clear();
        if(full){
            dockCatalog.invalidate();
            loadDockRecents();
            refreshDock();
        }
        for(String pkg:batch)applyPackageChanged(pkg,!full);
        if(oneStepController!=null)oneStepController.invalidateCatalog();
    }
    private void packageChanged(String packageName){
        if(ending)return;
        if(paused||stopped){
            metadataReader.invalidate(packageName);
            if(packageName==null||packageName.isEmpty()||pendingPackageChanges.size()>=32){
                pendingFullPackageRefresh=true;
            }else{
                pendingPackageChanges.add(packageName);
            }
            return;
        }
        applyPackageChanged(packageName,true);
        if(oneStepController!=null)oneStepController.invalidateCatalog();
    }
    private void applyPackageChanged(String packageName,boolean refreshDockCatalog){
        if(ending)return;metadataReader.invalidate(packageName);
        if(refreshDockCatalog){dockCatalog.invalidatePackage(packageName);loadDockRecents();refreshDock();}
        PackageManager packages=getPackageManager();
        for(AppWindow w:new ArrayList<>(windows))if(w.packageName.equals(packageName)){int generation=++w.metadataGeneration;icons.execute(()->{
            ActivityInfo info=AppLaunchEntries.find(packages,ComponentName.unflattenFromString(w.component));
            AppCapabilitySignals refreshedSignals=metadataReader.read(w.component,w.userId);
            boolean readyToRetry=info!=null||w.userId!=0;
            String label=info==null?packageName+" · 暂不可用":AppLaunchEntries.label(packages,info);
            String title=label+(w.userId!=0?" · 分身":"")+(w.additionalInstance?" · 新窗口":"");
            Drawable loadedIcon=info==null?null:loadAppIcon(info);
            main.post(()->{if(ending||w.removed||generation!=w.metadataGeneration)return;w.available=readyToRetry;w.capabilitySignals=refreshedSignals;w.name=title;w.chrome.name(title);if(w.hyperDots!=null)w.hyperDots.name(title);w.cover.name(title);if(!w.describingPausedIdentity)w.setContentDescription("应用窗口："+title);namingDefinition=null;
                if(loadedIcon!=null){w.applyAppIcon(loadedIcon);if(desktopMode())drawDesktopWindows();}
                if(!readyToRetry){
                    if(scrollLink.contains(w))scrollLink.clear();
                    w.cancelTouch();
                    if(w.load!=null)loads.cancel(w.load,SystemClock.uptimeMillis());
                    w.failed=true;w.ready=false;
                    selection.cancel(w.id);
                    failWindowSelection(w,false);
                    w.cover.showStatus("应用暂不可用 · 配置已保留");
                }
                else if(w.failed){
                    if(shouldAutoLoad(w))retryWindow(w,slots.primaryCard(w.id));
                    else{w.failed=false;w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,false));}
                }
                updateTitle();refreshDock();arrange(false);
            });
        });}
    }
    private void retryWindow(AppWindow w){retryWindow(w,true,false);}
    private void retryWindow(AppWindow w,boolean prioritize){retryWindow(w,prioritize,false);}
    private void retryWindow(AppWindow w,boolean prioritize,boolean allowDestructiveFallback){
        if(ending||w.removed||w.activeSurface==null||w.retrying||!w.available||w.returningToSystem||w.closeAfterOpen)return;
        int displayToClose=w.display>=0?w.display:w.pendingCloseDisplay;
        if(w.failed&&displayToClose>=0&&service!=null){
            w.retrying=true;
            WorkbenchNotificationListener.prune(this);
            boolean nonDestructive=w.emptyReleaseOnly;
            IWorkbenchService remote=service;
            int display=displayToClose;
            worker.execute(()->{
                boolean closed=false;
                boolean occupied=false;
                if(nonDestructive){
                    Bundle released=null;
                    boolean unsupported=false;
                    try{
                        released=remote.releaseEmptyLiveWindow(display,session);
                        // An older live helper ignores unknown AIDL transaction codes and returns null.
                        if(released==null&&remote.asBinder().isBinderAlive())unsupported=true;
                    }catch(android.os.DeadObjectException disconnected){
                        closed=true;
                    }catch(android.os.RemoteException|RuntimeException ignored){}
                    if(released!=null){
                        closed=released.getBoolean("success");
                        occupied=released.getBoolean("occupied");
                    }else if(unsupported&&allowDestructiveFallback){
                        try{
                            String result=remote.closeLiveWindow(display,session);
                            closed=LiveStageCleanup.isSingleWindowClosedForRetry(result);
                        }catch(android.os.RemoteException disconnected){closed=true;}catch(Exception ignored){}
                    }
                }else{
                    try{
                        String result=remote.closeLiveWindow(display,session);
                        closed=LiveStageCleanup.isSingleWindowClosedForRetry(result);
                    }catch(android.os.RemoteException disconnected){closed=true;}catch(Exception ignored){}
                }
                boolean completed=closed;
                boolean reappeared=occupied;
                main.post(()->{
                    w.retrying=false;
                    if(ending||w.removed)return;
                    if(reappeared){
                        w.emptyReleaseOnly=false;
                        w.failed=false;
                        w.ready=true;
                        w.showFrame();
                        if(w.display==display)railActivity.markResumeRequired(display);
                        if(!paused&&!stopped&&!switchingDefinition){
                            if(!finishLoadedSelection(w,null))focusCurrent();
                            refreshPrimaryGrips(w);
                            railActivityFailed=false;
                            syncRailActivity();
                        }
                        return;
                    }
                    if(!completed){
                        w.cover.showStatus(nonDestructive?"画面已失效 · 点按重试":"连接中断 · 点按重试");
                        failWindowSelection(w,false);
                        return;
                    }
                    w.emptyReleaseOnly=false;
                    if(w.display==display){
                        w.setLiveDisplay(-1);
                        if(miniProgramDisplay==display)syncAppRequestedOrientation();
                    }
                    if(w.pendingCloseDisplay==display)w.pendingCloseDisplay=-1;
                    w.requested=false;w.resetFrameCount();
                    canvasBudget.release(w.id);w.qualityChosen=false;w.plannedBufferEdge=0;w.bufferEdge=0;
                    if(w.canvasCommits.interactionDeferred()){
                        // This is a fresh producer. Open it at the current layout instead of
                        // applying a frame condition that belonged to the released display.
                        w.canvasRevision++;w.canvasCommits.clear();w.directRotation.clear();w.requestedCanvas=null;
                        w.cover.showStatus("正在接续");
                        resizeSurface(w,false,presentation.workspaceFullscreen());
                        // The old producer never committed its scale. Recompute it for the new canvas.
                        applyFrame();
                        finishSplitPreview();
                    }
                    enqueueRetry(w,prioritize);
                });
            });
        }else enqueueRetry(w,prioritize);
    }
    private void enqueueRetry(AppWindow w,boolean prioritize){if(w.activeSurface==null||ending||w.removed||!w.available)return;
        if(w.load!=null)loads.cancel(w.load,SystemClock.uptimeMillis());w.failed=false;w.launchAuthorized=true;
        w.cover.showStatus(RailLazyLoadPolicy.waitingStatus(true,true));
        w.load=new LoadRequest(w,w.activeSurface);loads.add(w.load);if(prioritize)loads.prioritize(w.load);scheduleLoads();
    }
    private void dragWindow(AppWindow w,MotionEvent e,boolean resize){
        int action=e.getActionMasked();if(ending||resizing||!slots.primaryCard(w.id))return;
        if(action==MotionEvent.ACTION_DOWN){if(!slots.card(w.id).effectiveFreeform())return;select(w);w.cancelTouch();movingWindow=w;movingWindowResizing=resize;dragOriginal=slots.card(w.id).placements.get(w.windowId);dragX=e.getRawX();dragY=e.getRawY();return;}
        if(movingWindow!=w||dragOriginal==null)return;
        if(action==MotionEvent.ACTION_MOVE){StageLayout.Bounds area=target(0);float dx=(e.getRawX()-dragX)/area.width(),dy=(e.getRawY()-dragY)/area.height();
            slots.place(w.id,resize?WindowPlacement.bounded(dragOriginal.x,dragOriginal.y,dragOriginal.width+dx,dragOriginal.height+dy):WindowPlacement.bounded(dragOriginal.x+dx,dragOriginal.y+dy,dragOriginal.width,dragOriginal.height));
            StageLayout.Bounds to=windowTarget(w);w.x.snap(to.left);w.y.snap(to.top);w.width.snap(to.width());w.height.snap(to.height());applyFrame();}
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            if(action==MotionEvent.ACTION_CANCEL)slots.place(w.id,dragOriginal);
            else if(!resize){int[] origin=new int[2];scene.getLocationOnScreen(origin);float x=e.getRawX()-origin[0],y=e.getRawY()-origin[1];
                if(inRailArea(x,y)){
                    AppWindow destination=null;for(AppWindow candidate:windows)if(!slots.primaryCard(candidate.id)){StageLayout.Bounds b=visualTarget(slots.slotOf(candidate.id));if(railCardHit(b,x,y)){destination=candidate;break;}}
                    if(destination!=null)slots.moveMember(w.id,destination.id);else slots.detach(w.id);layoutDirty=true;
                }}
            movingWindow=null;movingWindowResizing=false;dragOriginal=null;
            if(resize||layoutDirty){
                if(resize&&action==MotionEvent.ACTION_UP){liveReflow=true;freeformResizeCommitting=true;}
                layoutDirty=true;
                try{relayout(true);}finally{freeformResizeCommitting=false;}
            }
            arrange(true);syncSystemGestureExclusion();changed();focusCurrent();
        }
    }
    private void cycleWindow(boolean reverse){
        if(openCanvasMode()&&openCanvas.size()>=2){
            if(openCanvas.cycleFocus(reverse))focusOpenCanvasSlot(openCanvas.focusedSlot(),true);
            return;
        }
        if(windows.isEmpty())return;int index=Math.max(0,windows.indexOf(inputTarget()));int next=(index+(reverse?-1:1)+windows.size())%windows.size();select(windows.get(next),()->arrange(true));
    }
    private void showShortcuts(){
        showShortcuts(null,null);
    }
    private void showShortcuts(View anchor,Runnable onBack){
        showShortcuts(anchor,onBack,"全部设置");
    }
    private void updateDeepPressConfig(DeepPressDragConfig next){
        if(ending||next==null||next.equals(deepPressDragConfig))return;
        deepPressDragConfig=next;
        if(transferController!=null)transferController.setDeepPressConfig(next);
        saveMenuPreferences();
    }
    private void showShortcuts(View anchor,Runnable onBack,String backLabel){
        AppWindow current=inputTarget();
        ShortcutsPanel.show(this,anchor,touchGesturesEnabled,
                enabled->{touchGesturesEnabled=enabled;saveMenuPreferences();},
                windowPreferences.enabled(Option.PC_FOUR_FINGER_BACK),
                enabled->{if(!ending)updateWindowPreferences(windowPreferences.with(Option.PC_FOUR_FINGER_BACK,enabled));},
                deepPressDragConfig,this::updateDeepPressConfig,
                this::showWorkbenchDialog,onBack,backLabel,()->showShortcuts(anchor,onBack,backLabel),
                current==null||current.preferenceKey==null?null:current.name,current!=null&&current.preserveSingleHold,enabled->{
                    if(current==null||current.preferenceKey==null||ending)return;
                    updateWindowPreferences(windowPreferences.withPreservedLongPress(current.preferenceKey,enabled));
                    for(AppWindow w:windows)if(current.preferenceKey.equals(w.preferenceKey))w.preserveSingleHold=enabled;
                });
    }
    private boolean dispatchHostKey(KeyEvent event){
        // In-window menus can receive a modifier UP without a focus change.
        keyboard.discardPending();
        return super.dispatchKeyEvent(event);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(ending||switchingDefinition){keyboard.discardPending();return true;}
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            cancelTapRecovery();
            noteRefreshInput(false);
        }
        if(keyboard.commandRelease(e))return true;
        if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0&&desktopController!=null)desktopController.releasePanelFocus();
        if(externalPresenter!=null&&externalPresenter.localEditorOwnsKey(e))return dispatchHostKey(e);
        if(externalAppPicker()!=null){
            if(e.isSystem()&&e.getKeyCode()!=KeyEvent.KEYCODE_BACK)return dispatchHostKey(e);
            keyboard.discardPending();
            return appPanel.dispatchKeyEvent(e);
        }
        if(activeDialog!=null&&activeDialog.isShowing()||externalPicker)return dispatchHostKey(e);
        int key=e.getKeyCode();
        if(transferController!=null&&transferController.showsMenu()){
            if(key==KeyEvent.KEYCODE_ESCAPE&&e.getAction()==KeyEvent.ACTION_DOWN){
                keyboard.commandDown(e);transferController.cancel();return true;
            }
            dispatchHostKey(e);return true;
        }
        if(railRadialMenu!=null&&railRadialMenu.isShowing()){
            if(key==KeyEvent.KEYCODE_ESCAPE&&e.getAction()==KeyEvent.ACTION_DOWN){
                keyboard.commandDown(e);railRadialMenu.dismiss();return true;
            }
            dispatchHostKey(e);return true;
        }
        if(dockPopover!=null&&dockPopover.isShowing()){
            if(key==KeyEvent.KEYCODE_ESCAPE&&e.getAction()==KeyEvent.ACTION_DOWN){
                keyboard.commandDown(e);dockPopover.dismiss();return true;
            }
            dispatchHostKey(e);return true;
        }
        if(dock!=null&&dock.hasFocus()&&StageDock.menuKey(key,e)){
            return dispatchHostKey(e);
        }
        if(desktopMode()&&desktopController.handleTaskbarMenuKey(e)){
            keyboard.discardPending();
            return true;
        }
        if(spatialMode()&&board.shortcut(e)){
            if(e.getAction()==KeyEvent.ACTION_DOWN){keyboard.commandDown(e);keyboard.release(service,session);}
            return true;
        }
        if(key==KeyEvent.KEYCODE_S&&externalStageActive()&&e.hasModifiers(KeyEvent.META_CTRL_ON|KeyEvent.META_ALT_ON)){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
                keyboard.commandDown(e);
                externalPresenter.takeScreenshot();
            }
            return true;
        }
        if(desktopMode()&&handleDesktopShortcut(e))return true;
        boolean command=e.isAltPressed()&&(e.getKeyCode()==KeyEvent.KEYCODE_TAB||e.isCtrlPressed()&&(e.getKeyCode()==KeyEvent.KEYCODE_D||e.getKeyCode()==KeyEvent.KEYCODE_M||e.getKeyCode()==KeyEvent.KEYCODE_N));
        if(command){if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){keyboard.commandDown(e);keyboard.release(service,session);switch(e.getKeyCode()){
            case KeyEvent.KEYCODE_TAB:cycleWindow(e.isShiftPressed());break;
            case KeyEvent.KEYCODE_D:
                if(!presentation.usesUnifiedDock()||draft==null)break;
                switch(presentation.dockShortcutOutcome(dockDisplayMode())){
                    case TOGGLE_FLOATING_CONTROLS:
                        setFloatingControlsVisible(!presentation.floatingControlsVisible());
                        break;
                    case EXIT_STAGE_ENLARGE:
                        setStageEnlarged(false);
                        break;
                    case TOGGLE_PERSISTED_DOCK:
                        updateOptions(draft.snapshot().options.dockDisplayMode(WorkspaceOptions.DockDisplayMode.FOLLOW_CAPSULE));
                        break;
                }
                break;
            case KeyEvent.KEYCODE_M:windowMenu();break;
            case KeyEvent.KEYCODE_N:pickApp();break;}}return true;}
        View focusedView=getCurrentFocus();
        if(parallelDividers!=null&&parallelDividers.handlesKey(focusedView,e.getKeyCode()))return dispatchHostKey(e);
        if(((floatingHub!=null&&floatingHub.hasFocus())
                ||(topRailHandle!=null&&topRailHandle.hasFocus())
                ||(splitDivider!=null&&splitDivider.hasFocus())
                ||(floatingControlsMode()&&(dock.hasFocus()||(desktopMode()&&desktopController.taskbarFocused()))))
                &&(e.getKeyCode()==KeyEvent.KEYCODE_DPAD_CENTER||e.getKeyCode()==KeyEvent.KEYCODE_ENTER||e.getKeyCode()==KeyEvent.KEYCODE_SPACE))return dispatchHostKey(e);
        AppWindow w=inputTarget();if(w!=null&&w.ready&&!w.wakeBlocksInput()&&!stageSurfaceBlocksInput(w)&&!railNeedsResume(w)&&InputPolicy.allowedKey(e.getKeyCode())&&service!=null){
            if(keyboard.forward(service,session,w.display,e))return true;
        }
        return dispatchHostKey(e);
    }
    private boolean acceptsGenericMotion(AppWindow w){
        if(ending||switchingDefinition||!w.ready||w.removed||w.closing||w.inputResize!=null||w.desktopRebinding||w.fullscreenPreview!=null||w.resizeVeilUpdate!=null||w.wakeBlocksInput()||stageSurfaceBlocksInput(w)||railNeedsResume(w)||service==null)return false;
        if(desktopMode()){
            if(!desktop.visible(w.windowId))return false;
        }else if(spatialMode()){
            if(!spatial.isVisible(w.windowId)||spatial.preview())return false;
        }else if(hyperMode()){
            if(!isHyperWindowOnScreen(w.windowId))return false;
        }else if(openCanvasMode()){
            int slot=openCanvasSlot(w);
            if(slot<0||openCanvas.isOverview()||canvasController.layout().isPeeking(slot))return false;
        }else if(parallelMode()?parallelTile(w)<0:!slots.primaryCard(w.id)&&!oneStepVideo.owns(w.id))return false;
        return true;
    }
    private boolean desktopMouseReady(AppWindow w){
        return !paused&&!stopped&&!externalPicker&&activeDialog==null
                &&(dockPopover==null||!dockPopover.isShowing())&&!dockDragging
                &&(transferController==null||!transferController.isArmedOrActive())
                &&(!parallelMode()||(parallelResizeAxis==null
                        &&(parallelWindowControls==null||!parallelWindowControls.isPickingSlot())))
                &&!w.returningToSystem&&!w.closeAfterOpen&&!w.frameTimedOut&&!w.wakeGate.pending()
                &&w.isShown()&&w.getAlpha()>0f&&acceptsGenericMotion(w);
    }
    private boolean sendDesktopMouse(AppWindow w,int display,MotionEvent event){
        if(w.display!=display||display<=0||service==null||ending||w.removed)return false;
        // A newly opened panel can block new input while the old app still needs its EXIT.
        if(event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT&&!desktopMouseReady(w))return false;
        if(DesktopMouse.buttonAction(event.getActionMasked())){
            if(!w.touching)return false;
            if(event.getActionButton()!=MotionEvent.BUTTON_PRIMARY)w.touchMovedBeyondSlop=true;
        }
        return sendLocalMotion(w,event);
    }
    private boolean genericMotion(AppWindow w,MotionEvent e){
        if(ExternalPointerTarget.isMouse(e)){
            int action=e.getActionMasked();
            // A covered, loading or resizing window must not pass hover, buttons or wheel behind it.
            if(DesktopMouse.buttonAction(action))return desktopMode()||acceptsGenericMotion(w);
            if(DesktopMouse.hoverAction(action)){
                if(!desktopMode()&&!desktopMouseReady(w))return false;
                if(w.slice!=null&&!w.slice.contains(e.getX(),e.getY()))return true;
                desktopMouse.offer(w,w.display,e);
                return true;
            }
            if(!desktopMouseReady(w))return desktopMode();
            if(w.slice!=null&&!w.slice.contains(e.getX(),e.getY()))return true;
        }else{
            if(!acceptsGenericMotion(w))return false;
            if(w.slice!=null&&!w.slice.contains(e.getX(),e.getY()))return true;
        }
        if(e.getActionMasked()==MotionEvent.ACTION_SCROLL){
            // A host panel may leave the pointer outside its scrollable bounds. The wheel
            // still belongs to the panel, never to an app underneath the dimming layer.
            if(activeDialog!=null||(dockPopover!=null&&dockPopover.isShowing()))return true;
            if(desktopMode()&&refreshRatePolicy.maxRefreshRate()>0f
                    &&refreshRatePolicy.onInput(SystemClock.uptimeMillis(),true))syncHostRefreshRate(false);
            if(externalPresenter!=null&&externalPresenter.acquireTouchScroll(w,w.packageName,w.canvasDensity,e))return true;
        }
        return sendLocalMotion(w,e);
    }
    private static boolean needsMouseSourceNormalization(MotionEvent event){
        int source=event.getSource();
        return source!=InputPolicy.SOURCE_MOUSE
                &&(source&InputPolicy.SOURCE_MOUSE)==InputPolicy.SOURCE_MOUSE
                &&ExternalPointerTarget.isMouse(event);
    }
    // Normalize only single mouse samples with known auxiliary source bits. Keep
    // the service allowlist and the original event used by the host unchanged.
    private MotionEvent normalizedMouseCopy(MotionEvent event){
        if(!needsMouseSourceNormalization(event))return null;
        MotionEvent copy=MotionEvent.obtain(event);
        copy.setSource(InputPolicy.SOURCE_MOUSE);
        return copy;
    }
    private boolean sendLocalMotion(AppWindow w,MotionEvent e){
        MotionEvent mapped=w.cropApplied?obtainUncroppedMotionEvent(w,e):normalizedMouseCopy(e);
        if(mapped!=null&&w.cropApplied&&needsMouseSourceNormalization(mapped))mapped.setSource(InputPolicy.SOURCE_MOUSE);
        try{service.liveTouch(w.display,mapped!=null?mapped:e,session);return true;}
        catch(Exception error){return false;}
        finally{if(mapped!=null)mapped.recycle();}
    }

    private void configurationFailed(String message){
        if(ending||isFinishing()||isDestroyed())return;
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();leave();
    }
    private void applyScreenOrientationChoice(ScreenOrientation value){
        if(ending||externalStageActive())return;
        updateWindowPreferences(windowPreferences.withScreenOrientation(value));
        rotationController.setScreenOrientation(value,true);
        if(value!=ScreenOrientation.AUTO&&isInMultiWindowMode())notice("退出系统分屏后应用方向锁定");
    }
    private void syncScreenOrientation(){
        boolean extended=externalPresenter!=null&&externalPresenter.hasExtendedSession();
        rotationController.setScreenOrientation(extended?ScreenOrientation.AUTO:windowPreferences.screenOrientation,false);
    }
    private void applyLoadedMenuPreferences(MenuPreferences preferences){
        lastQueuedMenuPreferences=preferences;
        windowPreferences=preferences.windows;
        syncScreenOrientation();
        desktopController.configureAppearance(windowPreferences);
        oneStepSideLeft=windowPreferences.enabled(Option.ONE_STEP_LEFT);
        parallelDockPosition=preferences.dockPosition;
        presentation.setParallelMenusPinned(preferences.parallelMenusPinned);
        railActivity.setKeepActive(preferences.railKeepActive);
        defaultWorkspaceMode=WorkspaceModeSpec.resolveAvailableOrNull(preferences.defaultWorkspaceMode);
        deepPressDragConfig=preferences.deepPressDrag;
        hyperLandscapeVertical=preferences.hyperLandscapeVertical;
        oneStepController.restorePreferences(preferences.oneStepSideSlots,preferences.oneStepTheme);
        if(transferController!=null)transferController.setDeepPressConfig(deepPressDragConfig);
        WorkspaceMode initialRequested=restoredSessionWorkspaceMode!=null
                ?restoredSessionWorkspaceMode
                :preferences.effectiveInitialWorkspaceMode();
        restoredSessionWorkspaceMode=null;
        WorkspaceMode resolved=WorkspaceModeSpec.resolveAvailable(initialRequested);
        railActivity.setWorkspaceMode(resolved);
        presentation.setWorkspaceMode(resolved);
        if(transferController!=null)transferController.setOneStepTheme(resolved==WorkspaceMode.ONE_STEP);
        if(resolved==WorkspaceMode.OPEN_CANVAS)syncOpenCanvas();
        activeModeController=modeControllers.get(resolved);
        if(activeModeController!=null)activeModeController.onEnter();
        syncDesktopTrayMonitors();
        if(!paused&&oneStepController!=null&&resolved==WorkspaceMode.ONE_STEP)oneStepController.onResume();
        presentation.setWorkspaceFullscreen(preferences.workspaceFullscreen);
        fullscreenMotion.snap(preferences.workspaceFullscreen);
        touchGesturesEnabled=preferences.touchGesturesEnabled;
        screenOnMode=preferences.screenOnMode;
        powerOverlayEnabled=preferences.powerOverlay;
        menuSlots=preferences.slots;
        notificationTargets=preferences.notificationTargets;
        boolean nowSideVisible=StageMenuCustomization.isSideSecondaryVisible(menuSlots.phoneSideAction,Build.VERSION.SDK_INT);
        if(nowSideVisible!=sideSecondaryActionVisible){
            sideSecondaryActionVisible=nowSideVisible;
            geometry=null;normalCanvasGeometry=null;fullscreenCanvasGeometry=null;enlargedCanvasGeometry=null;enlargedFullscreenCanvasGeometry=null;
        }
        floatingHubConfig=preferences.floatingHub.withPlacementAndPosition(FloatingHubConfig.Placement.FREE_EDGE,
                preferences.floatingHub.effectiveDockedRight(),StageChromePolicy.handleFraction(preferences.floatingHub.effectiveVerticalFraction()))
                .withIdleStyle(FloatingHubConfig.IdleStyle.EDGE_BAR);
        appPickerPreferences=preferences.appPicker;
        if(floatingHub!=null){
            floatingHub.setHorizontal(windowPreferences.enabled(Option.HORIZONTAL_HUB));
            floatingHub.applyConfig(floatingHubConfig);
        }
        if(toolbar!=null)updateStageControls();
        syncKeepScreenOn();
        syncPowerOverlay();
        syncSideSecondaryAction();
        schedulePower(true);
        configureFullscreenWindow();
        if(!windows.isEmpty())enqueueDeferredWindows();
        updateStageControls();
        refreshDock();
    }
    private void saveMenuPreferences(){
        if(draft==null)return;
        MenuPreferences snapshot=new MenuPreferences(
                railActivity.keepActive(),
                presentation.workspaceFullscreen(),
                externalPresenter!=null?externalPresenter.persistedWorkspaceMode(workspaceMode()):workspaceMode(),
                touchGesturesEnabled,
                screenOnMode,
                powerOverlayEnabled,parallelDockPosition,presentation.parallelMenusPinned(),menuSlots,notificationTargets,floatingHubConfig,appPickerPreferences,defaultWorkspaceMode,deepPressDragConfig,hyperLandscapeVertical,
                oneStepController.preferredSideSlots(),oneStepController.preferredTheme(),windowPreferences);
        if(snapshot.equals(lastQueuedMenuPreferences))return;
        lastQueuedMenuPreferences=snapshot;
        persistence.setMenuPreferences(snapshot,library->{},this::saveMenuPreferencesFailed);
    }
    private void saveMenuPreferencesFailed(String message){
        lastQueuedMenuPreferences=null;
        saveFailed(message);
    }
    private void applyLoadedParallelLayouts(cn.paperfly.workbench.model.ParallelLayoutPreferences layouts){
        pendingJointParallelCommit=false;
        lastQueuedParallelLayouts=layouts;
        presentation.restoreParallelLayouts(layouts);
    }
    private void saveParallelLayouts(){
        if(draft==null)return;
        if(pendingJointParallelCommit&&started){saveCurrentAndParallelLayouts();return;}
        cn.paperfly.workbench.model.ParallelLayoutPreferences snapshot=presentation.parallelLayoutPreferences();
        if(snapshot.equals(lastQueuedParallelLayouts))return;
        lastQueuedParallelLayouts=snapshot;
        persistence.setParallelLayouts(snapshot,library->{},this::saveParallelLayoutsFailed);
    }
    private void saveCurrentAndParallelLayouts(){
        if(draft==null||!started){
            saveParallelLayouts();
            return;
        }
        WorkspaceDefinition currentSnapshot=draft.snapshot();
        cn.paperfly.workbench.model.ParallelLayoutPreferences layoutsSnapshot=presentation.parallelLayoutPreferences();
        if(currentSnapshot==lastQueuedDraft&&layoutsSnapshot.equals(lastQueuedParallelLayouts))return;
        lastQueuedDraft=currentSnapshot;
        lastQueuedParallelLayouts=layoutsSnapshot;
        pendingJointParallelCommit=true;
        persistence.saveCurrentAndParallelLayouts(currentSnapshot,layoutsSnapshot,library->{
            if(currentSnapshot==lastQueuedDraft&&layoutsSnapshot.equals(lastQueuedParallelLayouts)){
                pendingJointParallelCommit=false;
            }
        },this::saveJointParallelLayoutsFailed);
    }
    private void saveJointParallelLayoutsFailed(String message){
        pendingJointParallelCommit=true;
        lastQueuedParallelLayouts=null;
        saveFailed(message);
    }
    private void saveParallelLayoutsFailed(String message){
        lastQueuedParallelLayouts=null;
        saveFailed(message);
    }
    private void saveFailed(String message){
        lastQueuedDraft=null;
        if(ending||isFinishing()||isDestroyed()||saveErrorShown)return;
        saveErrorShown=true;Toast.makeText(this,message,Toast.LENGTH_LONG).show();
    }
    private int oneStepSlot(AppWindow w){
        int slot=slots.slotOf(w.id);
        return oneStepVideo.active()?OneStepVideo.visibleSlot(slot,slots.slotOf(oneStepVideo.window())):slot;
    }

    private void pinOneStepVideo(AppWindow w){
        if(!oneStepMode()||oneStepVideo.active()||railPresentationBlocked()||activeDialog!=null)return;
        if(w==null){notice("请先打开视频应用");return;}
        WorkspaceCard card=slots.card(w.id);
        if(card==null||card.apps.size()!=1){notice("请先将视频单独放在一张卡片中");return;}
        if(!w.ready||w.frames==0){notice("请先打开视频并开始播放");return;}
        if(railNeedsResume(w)){
            StageSelection.Request request=selection.beginResume(w.id,null);
            resumeRailCard(w,()->{
                if(selection.finishResume(request)&&!railNeedsResume(w))pinOneStepVideo(w);
            },()->selection.finishResume(request),w,false);
            return;
        }
        if(!sliceReady(w)){
            notice(w.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE?"受保护画面不支持视频置顶":"请等画面就绪后再置顶");
            return;
        }
        cancelOneStepReplacement();
        selection.clear();
        AppWindow below=slots.primaryCard(w.id)?belowVideo(w):null;
        // A lower task may have been reclaimed. Pin the player before starting a plain,
        // supersedable selection so recovery never needs to replay a gesture callback.
        oneStepVideo.pin(w.id,w.canvasWidth,w.canvasHeight);
        w.setRegion(oneStepVideo.region());
        if(below!=null)select(below);
        reflowOneStepVideo();
    }

    private AppWindow belowVideo(AppWindow video){
        AppWindow next=null;
        for(AppWindow other:windows){
            if(other==video||other.removed||other.closing||!other.available||other.failed)continue;
            if(next==null||slots.slotOf(other.id)<slots.slotOf(next.id))next=other;
        }
        return next;
    }

    private void clearOneStepVideo(){
        AppWindow video=byId(oneStepVideo.window());
        oneStepVideo.clear();
        if(video!=null)video.setRegion(savedCrop(video));
        oneStepController.videoChanged();
    }

    private void restoreOneStepVideo(){
        if(!oneStepMode()||!oneStepVideo.active()||railPresentationBlocked())return;
        AppWindow video=byId(oneStepVideo.window());
        clearOneStepVideo();
        // A live pin already owns an active display. Promote it in the same frame as
        // removing the crop, before any rail policy can present it as a thumbnail.
        if(video!=null){
            if(video.ready&&!video.activityPaused&&!railNeedsResume(video)&&!stageSurfaceBlocksInput(video)){
                if(prepareSelection(video,null)){
                    railActivityFailed=false;
                    selectNow(video,null);
                }
            }else select(video);
        }
        reflowOneStepVideo();
    }

    private void reflowOneStepVideo(){
        oneStepController.videoChanged();
        oneStepController.syncWindows();
        // Commit the crop, bar and lower panes in the same frame. Moving a cropped portrait
        // window through a landscape strip would expose the unused portion of its source.
        changingVideoLayout=true;
        liveReflow=true;
        layoutDirty=true;
        try{relayout(false);}
        finally{changingVideoLayout=false;}
        syncRailActivity();
    }

    private void previewOneStepVideo(){
        if(!oneStepMode()||!oneStepVideo.active()||ending)return;
        for(AppWindow w:windows){
            StageLayout.Bounds bounds=windowTarget(w);
            if(!oneStepVideo.owns(w.id)&&w.canvasWidth>0&&w.canvasHeight>0)
                bounds=StageLayout.fitCanvas(bounds,w.canvasWidth,w.canvasHeight);
            w.x.snap(bounds.left);w.y.snap(bounds.top);
            w.width.snap(bounds.width());w.height.snap(bounds.height());
        }
        applyFrame();
    }

    private boolean oneStepSideLeft;
    private OneStepReplacement oneStepReplacement;

    private OneStepModeController.Host createOneStepHost(){
        return new OneStepModeController.Host(){
            @Override public android.app.Activity activity(){return StageActivity.this;}
            @Override public FrameLayout scene(){return scene;}
            @Override public boolean sideLeft(){return oneStepSideLeft;}
            @Override public boolean fullscreen(){return presentation.workspaceFullscreen();}
            @Override public int headerCutoutTop(){return backdropHost.localCutoutTop();}
            @Override public boolean isRailActive(){return railActivity.effectiveKeepActive();}
            @Override public int openCardCount(){return slots.size();}
            @Override public OneStepVideo video(){return oneStepVideo;}
            @Override public boolean videoIsPrimary(){return oneStepVideo.owns(slots.primary());}
            @Override public void onPinVideo(){pinOneStepVideo(primary());}
            @Override public void onEditVideo(){
                AppWindow video=byId(oneStepVideo.window());
                if(video!=null)editSlice(video);
            }
            @Override public void onRestoreVideo(){restoreOneStepVideo();}
            @Override public void onVideoLayout(boolean commit){
                if(commit)reflowOneStepVideo();else previewOneStepVideo();
            }
            @Override public void onVideoPreviewCancelled(){
                if(!ending&&oneStepMode()&&oneStepVideo.active())arrange(false);
            }
            @Override public int transferShelfCount(){return transferController==null?0:transferController.shelfCount();}
            @Override public List<OneStepModeController.RunningApp> runningApps(){
                List<AppWindow> ordered=new ArrayList<>();
                for(AppWindow w:windows){
                    if(w.removed||w.closing||w.component==null)continue;
                    if(slots.representative(w.id)!=w.id)continue;
                    ordered.add(w);
                }
                ordered.sort((a,b)->Integer.compare(slots.slotOf(a.id),slots.slotOf(b.id)));
                List<OneStepModeController.RunningApp> result=new ArrayList<>(ordered.size());
                for(AppWindow w:ordered){
                    boolean primaryCard=slots.primaryCard(w.id);
                    boolean live=primaryCard||(!w.activityPaused&&w.ready&&w.display>0);
                    result.add(new OneStepModeController.RunningApp(
                            w.id,w.component,w.packageName,cardName(w),w.userId,
                            primaryCard,live,w.badge.icon.getDrawable()));
                }
                return result;
            }
            @Override public WorkspaceOptions workspaceOptions(){
                return draft==null?WorkspaceOptions.DEFAULT:draft.snapshot().options;
            }
            @Override public void onUpdateWorkspaceOptions(WorkspaceOptions next){
                if(!ending&&draft!=null&&next!=null)updateOptions(next);
            }
            @Override public void onManagePinnedApps(){
                if(ending||paused||switchingDefinition||draft==null)return;
                new DockPreferencesPanel(StageActivity.this,()->draft.snapshot().options,StageActivity.this::updateOptions,
                        dialog->{
                            if(dialog instanceof AppPanel){
                                if(appPanel!=null&&appPanel.isShowing())appPanel.dismiss();
                                dismissDockInteraction();
                                if(floatingHub!=null&&floatingHub.isExpanded())floatingHub.collapse();
                                appPanel=(AppPanel)dialog;
                                showAppPanel(appPanel,false);
                            }else showWorkbenchDialog(dialog);
                        },StageActivity.this::dockAppLabel,dockFolders,true).pickPins(null);
            }
            @Override public void onLaunchApp(String component,int userId,int maxSideSlots){
                launchOneStepApp(component,userId,maxSideSlots);
            }
            @Override public void onAddApp(){pickApp();}
            @Override public void onToggleSide(){setOneStepSideLeft(!oneStepSideLeft);}
            @Override public void onToggleRailActive(){
                railActivityFailed=false;
                railActivity.setKeepActive(!railActivity.keepActive());
                saveMenuPreferences();
                if(railActivity.keepActive())enqueueDeferredWindows();
                applyFrame();
                syncRailActivity();
                if(oneStepController!=null)oneStepController.syncWindows();
            }
            @Override public void onOpenShelf(){
                if(!ending&&transferController!=null)transferController.showShelf();
            }
            @Override public void onSwitchMode(View anchor){showModePicker(anchor);}
            @Override public void onOpenMenu(View anchor){windowMenu();}
            @Override public void onBackHome(){returnHome();}
            @Override public void onThemeChanged(){saveMenuPreferences();}
            @Override public void onSideSlotCountChanged(){
                saveMenuPreferences();
                layoutDirty=true;
                relayout(true);
            }
            @Override public void onOpenProgressChanged(boolean animate){
                arrange(animate);
                if(screenOnDisplays.length>0)syncKeepScreenOn();
            }
            @Override public void onChromeInteraction(){
                refreshRatePolicy.onInteraction(SystemClock.uptimeMillis());
                syncHostRefreshRate(false);
            }
            @Override public void onNotice(String message){notice(message);}
            @Override public void onShowDialog(WorkbenchDialog dialog){showWorkbenchDialog(dialog);}
            @Override public void syncGestureExclusions(){syncTouchLayer();}
        };
    }

    private void launchOneStepApp(String component,int userId,int maxSideSlots){
        AppWindow target=oneStepLaunchTarget(component,userId,maxSideSlots);
        if(target!=null)select(target);
    }

    private AppWindow oneStepLaunchTarget(String component,int userId,int maxSideSlots){
        if(ending||switchingDefinition||!oneStepMode()||component==null||component.isEmpty())return null;
        cancelOneStepReplacement();
        AppTarget requested=new AppTarget(component,userId);
        for(AppWindow w:windows){
            if(w.userId==userId&&w.packageName.equals(requested.packageName)){
                return !w.removed&&!w.closing?w:null;
            }
        }
        AppWindow previous=primary();
        boolean replace=previous!=null&&!oneStepVideo.owns(previous.id)
                &&slots.size()>maxSideSlots+(oneStepVideo.active()?1:0);
        AppWindow incoming=addTarget(requested);
        // Keep the original card in place until the new display actually opens.
        if(incoming!=null&&replace){
            oneStepReplacement=new OneStepReplacement(previous.id,slots.card(previous.id),incoming.id);
        }
        return incoming;
    }

    private void cancelOneStepReplacement(){
        if(oneStepReplacement==null)return;
        selection.cancel(oneStepReplacement.incoming);
        oneStepReplacement=null;
    }

    private void finishOneStepReplacement(OneStepReplacement request,AppWindow incoming){
        // The cover callback belongs to this request only. Later selections supersede it.
        if(oneStepReplacement!=request)return;
        oneStepReplacement=null;
        if(ending||paused||stopped||switchingDefinition||!oneStepMode()
                ||incoming.removed||incoming.closing||!incoming.ready||incoming.frames==0)return;
        AppWindow previous=byId(request.previous);
        if(previous!=null&&previous.ready&&!previous.closing&&previous.available
                &&!oneStepVideo.owns(previous.id)
                &&request.canRelease(slots,oneStepController.sideSlotCount()+(oneStepVideo.active()?1:0)))remove(previous);
    }

    private void setOneStepSideLeft(boolean left){
        if(oneStepSideLeft==left)return;
        oneStepSideLeft=left;
        updateWindowPreferences(windowPreferences.with(Option.ONE_STEP_LEFT,left));
        if(oneStepController!=null){
            oneStepController.applyChromeLayout();
        }
        arrange(true);
        notice(left?"侧边小窗已切换至左侧":"侧边小窗已切换至右侧");
    }

    private String transferPackageOf(AppWindow w){
        if(w==null||w.component==null)return null;
        ComponentName cn=ComponentName.unflattenFromString(w.component);
        return cn!=null?cn.getPackageName():null;
    }

    private void syncTransferCatchers(){
        if(transferController==null||ending||paused||stopped)return;
        java.util.Map<Integer,String> displayToWindow=new java.util.HashMap<>();
        java.util.Map<Integer,String> displayToPkg=new java.util.HashMap<>();
        for(AppWindow w:windows){
            if(w.removed||w.closing||!w.ready||w.display<=0||w.activityPaused)continue;
            String pkg=transferPackageOf(w);
            if(pkg==null||pkg.isEmpty())continue;
            displayToWindow.put(w.display,w.windowId);
            displayToPkg.put(w.display,pkg);
        }
        transferController.syncCatchers(displayToWindow,displayToPkg);
    }

    private TransferPolicy.DropTarget buildDropTarget(AppWindow w,float left,float top,float right,float bottom){
        String pkg=transferPackageOf(w);
        if(pkg==null||pkg.isEmpty())return null;
        TransferPolicy.DropTarget.Kind kind=w.display<=0
                ?TransferPolicy.DropTarget.Kind.LAZY_RAIL
                :(w.activityPaused?TransferPolicy.DropTarget.Kind.PAUSED_RAIL:TransferPolicy.DropTarget.Kind.LIVE_WINDOW);
        return new TransferPolicy.DropTarget(w.id,kind,w.windowId,pkg,w.userId,w.display,w.name,left,top,right,bottom);
    }

    private TransferPolicy.DropTarget buildDropTarget(AppWindow w){
        return buildDropTarget(w,(float)w.x.value,(float)w.y.value,(float)(w.x.value+w.width.value),(float)(w.y.value+w.height.value));
    }

    private TransferSceneAdapter createTransferSceneAdapter(){
        return new TransferSceneAdapter(){
            @Override public int activeTouchDisplayId(){
                for(AppWindow w:windows){
                    if(!w.removed&&!w.closing&&w.touching&&w.display>0)return w.display;
                }
                return -1;
            }

            @Override public android.graphics.RectF sourceWindowBounds(String windowId){
                AppWindow w=byWindowId(windowId);
                if(w==null||w.removed||w.closing)return null;
                return new android.graphics.RectF((float)w.x.value,(float)w.y.value,(float)(w.x.value+w.width.value),(float)(w.y.value+w.height.value));
            }

            @Override public int[] sourceCanvasSize(int displayId){
                for(AppWindow w:windows){
                    if(!w.removed&&!w.closing&&w.display==displayId){
                        return new int[]{Math.max(1,w.canvasWidth),Math.max(1,w.canvasHeight)};
                    }
                }
                return null;
            }

            @Override public List<TransferPolicy.DropTarget> collectTargets(String excludeSourceWindowId){
                List<TransferPolicy.DropTarget> out=new ArrayList<>();
                boolean pickerMode=(excludeSourceWindowId==null);
                if(spatialMode()||desktopMode()){
                    List<AppWindow> visible=new ArrayList<>();
                    for(AppWindow w:windows){
                        if(w.removed||w.closing||w.windowId.equals(excludeSourceWindowId))continue;
                        if(pickerMode||(desktopMode()?desktop.visible(w.windowId):spatial.isVisible(w.windowId)))visible.add(w);
                    }
                    visible.sort((a,b)->Float.compare(a.getTranslationZ(),b.getTranslationZ()));
                    for(AppWindow w:visible){
                        TransferPolicy.DropTarget t=buildDropTarget(w);
                        if(t!=null)out.add(t);
                    }
                }else if(parallelMode()){
                    for(AppWindow w:windows){
                        if(w.removed||w.closing)continue;
                        if(excludeSourceWindowId!=null&&excludeSourceWindowId.equals(w.windowId))continue;
                        if(!pickerMode&&parallelTile(w)<0)continue;
                        TransferPolicy.DropTarget t=buildDropTarget(w);
                        if(t!=null)out.add(t);
                    }
                }else if(hyperMode()){
                    for(AppWindow w:windows){
                        if(w.removed||w.closing)continue;
                        if(excludeSourceWindowId!=null&&excludeSourceWindowId.equals(w.windowId))continue;
                        if(!pickerMode&&!isHyperWindowOnScreen(w.windowId))continue;
                        TransferPolicy.DropTarget t=buildDropTarget(w);
                        if(t!=null)out.add(t);
                    }
                }else if(openCanvasMode()){
                    List<TransferPolicy.DropTarget> focused=new ArrayList<>();
                    for(AppWindow w:windows){
                        if(w.removed||w.closing)continue;
                        if(excludeSourceWindowId!=null&&excludeSourceWindowId.equals(w.windowId))continue;
                        int slot=openCanvasSlot(w);
                        if(!pickerMode&&slot<0)continue;
                        TransferPolicy.DropTarget t=buildDropTarget(w);
                        if(t==null)continue;
                        if(slot>=0&&slot==openCanvas.focusedSlot())focused.add(t);
                        else out.add(t);
                    }
                    out.addAll(focused);
                }else if(oneStepMode()){
                    int maxSide=oneStepController!=null?oneStepController.sideSlotCount():0;
                    List<TransferPolicy.DropTarget> primaryList=new ArrayList<>();
                    for(AppWindow w:windows){
                        if(w.removed||w.closing)continue;
                        if(excludeSourceWindowId!=null&&excludeSourceWindowId.equals(w.windowId))continue;
                        boolean isPrimary=slots.primaryCard(w.id)||oneStepVideo.owns(w.id);
                        int slot=oneStepSlot(w);
                        if(!pickerMode&&!isPrimary&&(slot<1||slot>maxSide||!oneStepController.isOpen()))continue;
                        TransferPolicy.DropTarget t=buildDropTarget(w);
                        if(t==null)continue;
                        if(isPrimary)primaryList.add(t);else out.add(t);
                    }
                    out.addAll(primaryList);
                }else{
                    // STAGE mode: side rail cards first, then primary card members sorted by z-order.
                    List<AppWindow> primaryMembers=new ArrayList<>();
                    boolean iconMode=iconRail();
                    boolean hideRail=railHidden();
                    for(AppWindow w:windows){
                        if(w.removed||w.closing)continue;
                        if(excludeSourceWindowId!=null&&excludeSourceWindowId.equals(w.windowId))continue;
                        if(slots.primaryCard(w.id)){
                            primaryMembers.add(w);
                        }else if(pickerMode||!hideRail){
                            float l,tp,r,b;
                            if(iconMode&&w.badge!=null&&w.badge.getWidth()>0){
                                l=w.badge.getX();tp=w.badge.getY();
                                r=l+w.badge.getWidth();b=tp+w.badge.getHeight();
                            }else{
                                l=(float)w.x.value;tp=(float)w.y.value;r=(float)(w.x.value+w.width.value);b=(float)(w.y.value+w.height.value);
                            }
                            TransferPolicy.DropTarget t=buildDropTarget(w,l,tp,r,b);
                            if(t!=null)out.add(t);
                        }
                    }
                    primaryMembers.sort((a,b)->Float.compare(a.getTranslationZ(),b.getTranslationZ()));
                    for(AppWindow w:primaryMembers){
                        TransferPolicy.DropTarget t=buildDropTarget(w);
                        if(t!=null)out.add(t);
                    }
                }
                return out;
            }

            private final RectF headerBounds=new RectF();

            @Override public float transferHeaderBottom(RectF shelf){
                return oneStepMode()&&oneStepController!=null?oneStepController.transferHeaderBottom(shelf):0f;
            }

            @Override public TransferPolicy.DropTarget openLauncherTarget(TransferPolicy.DropTarget icon){
                if(!oneStepMode()||oneStepController==null||ending||paused||stopped||switchingDefinition||service==null
                        ||icon.launcherComponent==null||!icon.launcherComponent.startsWith(icon.packageName+"/"))return null;
                AppWindow w=oneStepLaunchTarget(icon.launcherComponent,icon.userId,oneStepController.sideSlotCount());
                return w==null?null:buildDropTarget(w);
            }

            @Override public TransferPolicy.DropTarget hitTest(float x,float y,String excludeSourceWindowId){
                if(y>=0&&y<transferHeaderBottom(headerBounds)){
                    OneStepHeaderView.LaunchApp app=oneStepController.transferAppAt(x,y,headerBounds);
                    if(app==null)return null; // Controls, gaps and the add button never target a window beneath.
                    RectF b=headerBounds;
                    AppWindow w=app.instance>=0?byId(app.instance):null;
                    if(app.runState==OneStepHeaderView.RunState.IDLE){
                        // A non-representative member of a split card can also appear in the catalog.
                        for(AppWindow candidate:windows){
                            if(candidate.userId==app.userId&&app.packageName.equals(candidate.packageName)){
                                w=candidate;
                                break;
                            }
                        }
                        if(w==null)return TransferPolicy.DropTarget.launcher(app.component,app.packageName,
                                app.userId,app.label,b.left,b.top,b.right,b.bottom);
                    }
                    if(w==null||w.removed||w.closing||w.userId!=app.userId||!app.packageName.equals(w.packageName)
                            ||w.windowId.equals(excludeSourceWindowId))return null;
                    return buildDropTarget(w,b.left,b.top,b.right,b.bottom);
                }
                // A shelf drag has no source. Null denotes a picker (including hidden windows),
                // while a physical drop must only hit windows actually present in the scene.
                String exclude=excludeSourceWindowId==null?"":excludeSourceWindowId;
                return TransferPolicy.hitTest(collectTargets(exclude),x,y,exclude);
            }

            @Override public void onHover(TransferPolicy.DropTarget target,float x,float y){
                if(hyperMode()&&scene!=null&&scene.getWidth()>0){
                    float pos=hyperSession.vertical()?y:x;
                    float extent=hyperSession.vertical()?hyperViewportHeight():scene.getWidth();
                    int dir=TransferPolicy.edgeScrollDirection(pos,extent,dp(TransferPolicy.EDGE_SCROLL_ZONE_DP));
                    if(dir!=transferEdgeScrollDir){
                        transferEdgeScrollDir=dir;
                        main.removeCallbacks(transferEdgeScrollTick);
                        if(dir!=0)main.postDelayed(transferEdgeScrollTick,120L);
                    }
                }else if(transferEdgeScrollDir!=0){
                    transferEdgeScrollDir=0;
                    main.removeCallbacks(transferEdgeScrollTick);
                }
            }

            @Override public void onDragEnded(){
                if(transferEdgeScrollDir!=0){
                    transferEdgeScrollDir=0;
                    main.removeCallbacks(transferEdgeScrollTick);
                }
            }

            @Override public void prepareTarget(TransferDelivery delivery,Runnable onReady,
                    java.util.function.Consumer<String> onFailed){
                AppWindow w=transferWindow(delivery);
                if(w==null){onFailed.accept("目标窗口已关闭或已变化");return;}
                TransferPreparation pending=new TransferPreparation(delivery,onReady,onFailed);
                transferPreparation=pending;
                select(w,pending.selected);
                pending.run();
            }

            @Override public void cancelPreparation(TransferDelivery delivery){
                TransferPreparation pending=transferPreparation;
                if(pending==null||pending.delivery!=delivery)return;
                transferPreparation=null;
                main.removeCallbacks(pending);
                selection.cancelContinuation(pending.selected);
                if(parallelSelection!=null&&parallelSelection.after()==pending.selected)cancelParallelSelection();
            }

            @Override public void cancelSourceTouch(String windowId,int displayId){
                AppWindow source=byWindowId(windowId);
                if(source!=null&&source.display==displayId&&source.touching)source.cancelTouch();
            }

            @Override public void completeSyntheticDropOnSource(String windowId,int displayId,float cx,float cy){
                IWorkbenchService remote=service;
                AppWindow source=byWindowId(windowId);
                if(remote==null||displayId<=0||source==null||source.display!=displayId
                        ||source.removed||source.closing||!source.touching||source.lastTouch==null)return;
                MotionEvent saved=source.lastTouch;
                if(saved.getPointerCount()!=1){source.cancelTouch();return;}
                long downTime=saved.getDownTime();
                // Keep the original device, pointer id and nanosecond down time. A synthetic
                // reposition is only for the native drag catcher, never for the linked peer.
                MotionEvent move=MotionEvent.obtainNoHistory(saved);
                try{
                    move.setAction(MotionEvent.ACTION_MOVE);
                    move.setLocation(cx,cy);
                    move.addBatch(SystemClock.uptimeMillis(),cx,cy,1f,1f,0);
                    remote.liveTouch(displayId,move,session);
                }catch(Exception ignored){source.cancelTouch();return;}
                finally{move.recycle();}
                main.postDelayed(()->{
                    if(!source.touching||source.display!=displayId||source.lastTouch!=saved
                            ||saved.getDownTime()!=downTime)return;
                    if(service!=remote||ending||paused||source.removed||source.closing){source.cancelTouch();return;}
                    MotionEvent position=MotionEvent.obtainNoHistory(saved);
                    position.setAction(MotionEvent.ACTION_MOVE);
                    position.addBatch(SystemClock.uptimeMillis(),cx,cy,1f,1f,0);
                    MotionEvent up=MotionEvent.obtainNoHistory(position);
                    position.recycle();
                    try{
                        up.setAction(MotionEvent.ACTION_UP);
                        forwardVerified(source,up);
                    }finally{up.recycle();source.finishTouch();}
                },20L);
            }

            @Override public void pasteTextToTarget(TransferDelivery delivery,String text,java.util.function.Consumer<String> onDone){
                if(text==null||text.isEmpty()){onDone.accept("没有可粘贴的文字");return;}
                IWorkbenchService remote=service;
                int display=delivery.displayId();
                if(remote==null||!transferFocused(delivery)){onDone.accept("目标窗口已变化");return;}
                try{remote.focusLiveWindow(display,session);}
                catch(Exception error){onDone.accept("目标窗口无法聚焦");return;}
                main.postDelayed(()->{
                    if(!delivery.active())return;
                    if(service!=remote||!transferFocused(delivery)){onDone.accept("目标窗口已变化");return;}
                    if(!delivery.claim())return;
                    android.content.ClipboardManager cm=getSystemService(android.content.ClipboardManager.class);
                    if(cm==null){onDone.accept("剪贴板不可用");return;}
                    try{cm.setPrimaryClip(android.content.ClipData.newPlainText("工作台跨窗传输",text));}
                    catch(RuntimeException error){onDone.accept("无法复制文字");return;}
                    try{
                        remote.liveKey(display,KeyEvent.KEYCODE_PASTE,session);
                        onDone.accept("已发送粘贴。若未显示，请在输入框中长按粘贴");
                    }catch(Exception error){
                        onDone.accept("已复制到剪贴板，请在 "+delivery.target.label+" 中长按粘贴");
                    }
                },90L);
            }

            @Override public void dispatchShareToTarget(TransferDelivery delivery,TransferPolicy.ActionOption option,
                    cn.paperfly.workbench.model.TransferPayload payload,java.util.function.Consumer<String> onDone){
                IWorkbenchService remote=service;
                if(remote==null||!transferFocused(delivery)){onDone.accept("目标窗口已变化");return;}
                TransferPolicy.DropTarget target=delivery.target;
                int display=delivery.displayId();
                final String action=option.action!=null?option.action:payload.shareAction();
                final boolean textOnlyAction=Intent.ACTION_VIEW.equals(action)
                        ||Intent.ACTION_WEB_SEARCH.equals(action)
                        ||Intent.ACTION_SEARCH.equals(action)
                        ||Intent.ACTION_PROCESS_TEXT.equals(action);
                final String[] uris=textOnlyAction?new String[0]:payload.uriArray();
                final String mime=textOnlyAction?"text/plain":payload.mimeType;
                final String text=option.overrideText!=null?option.overrideText:payload.text;
                final String activityClass=option.activityClass;
                final boolean useShellHelper=!BridgeState.readyFrom(BridgeSource.ROOT);
                final int hostUser=android.os.Process.myUid()/100_000;
                worker.execute(()->{
                    if(!delivery.active())return;
                    String shellGrantRecipient=null,appGrantRecipient=null;
                    boolean accepted=false;
                    try{
                        if(uris.length>0){
                            if(target.userId==hostUser){
                                appGrantRecipient=LiveIntentDispatcher.grantFromHost(StageActivity.this,display,
                                        target.packageName,target.userId,uris,false);
                            }
                            if(useShellHelper&&hostUser==0){
                                shellGrantRecipient=LiveIntentDispatcher.grantFromHost(StageActivity.this,
                                        display,target.packageName,target.userId,uris,true);
                            }
                        }
                        if(!delivery.claim())return;
                        Bundle res=remote.dispatchLiveShareTarget(display,target.packageName,
                                activityClass,target.userId,action,mime,text,uris,session);
                        boolean ok=res!=null&&res.getBoolean("success");
                        accepted=ok;
                        String detail=res!=null?res.getString("detail",""):"";
                        main.post(()->{
                            if(!delivery.active())return;
                            if(ok){
                                if(service==remote&&transferFocused(delivery))focusCurrent();
                                onDone.accept("已传到 "+target.label+" · "+option.label);
                            }else{
                                onDone.accept(detail.isEmpty()?"无法投递到 "+target.label:detail);
                            }
                        });
                    }catch(Throwable error){
                        main.post(()->onDone.accept("投递失败，请改用系统分享"));
                    }finally{
                        if(!accepted&&appGrantRecipient!=null){
                            LiveIntentDispatcher.revokeFromHost(StageActivity.this,appGrantRecipient,uris);
                        }
                        if(shellGrantRecipient!=null){
                            LiveIntentDispatcher.revokeFromHost(StageActivity.this,shellGrantRecipient,uris);
                        }
                    }
                });
            }

            @Override public void openSystemChooser(cn.paperfly.workbench.model.TransferPayload payload){
                if(payload==null||payload.isEmpty())return;
                Intent share=new Intent(payload.shareAction()).setType(payload.mimeType);
                if(payload.hasText())share.putExtra(Intent.EXTRA_TEXT,payload.text);
                if(payload.hasStreams()){
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    android.content.ClipData grants=new android.content.ClipData("工作台分享",new String[]{payload.mimeType},
                            new android.content.ClipData.Item(android.net.Uri.parse(payload.uris.get(0))));
                    for(int i=1;i<payload.uris.size();i++)grants.addItem(new android.content.ClipData.Item(android.net.Uri.parse(payload.uris.get(i))));
                    share.setClipData(grants);
                    if(payload.isMultiple()){
                        ArrayList<android.net.Uri> list=new ArrayList<>(payload.uris.size());
                        for(String u:payload.uris)list.add(android.net.Uri.parse(u));
                        share.putParcelableArrayListExtra(Intent.EXTRA_STREAM,list);
                    }else{
                        share.putExtra(Intent.EXTRA_STREAM,android.net.Uri.parse(payload.uris.get(0)));
                    }
                }
                externalPicker=true;
                Intent chooser=Intent.createChooser(share,"发送到其他应用");
                chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                        new ComponentName[]{new ComponentName(StageActivity.this,ShareRelayActivity.class)});
                try{startActivity(chooser);}
                catch(Exception error){externalPicker=false;notice("无法打开系统分享面板");}
            }

            @Override public android.graphics.drawable.Drawable iconForTarget(TransferPolicy.DropTarget target){
                if(target==null)return null;
                AppWindow w=target.windowId!=null?byWindowId(target.windowId):null;
                if(w!=null&&w.badge!=null&&w.badge.icon!=null){
                    Drawable cached=w.badge.icon.getDrawable();
                    if(cached!=null)return cached;
                }
                if(w!=null&&w.component!=null){
                    String key=w.userId+":"+w.component;
                    AppCatalog.IconLookup lookup=AppCatalog.get(StageActivity.this)
                            .lookupIcon(key,w.component,getResources(),false);
                    if(lookup.state==AppCatalog.IconState.READY&&lookup.drawable!=null)return lookup.drawable;
                }
                // Never run synchronous PackageManager IPC on the UI thread; resolver loads fallback off-thread.
                return null;
            }

            @Override public void showNotice(String message){notice(message);}
            @Override public void setContentGrabEnabled(boolean enabled){
                updateDeepPressConfig(deepPressDragConfig.withEnabled(enabled));
            }

            // Older helpers only expose liveSliceBounds. A failed strict check never falls back.
            private IWorkbenchService legacyGrabService;
            private boolean mayGrab(IWorkbenchService remote,int displayId,String windowId) throws android.os.RemoteException {
                return remote==legacyGrabService ? remote.liveSliceBounds(displayId,windowId,session)!=null
                        : remote.canGrabLiveContent(displayId,windowId,session);
            }

            @Override public void inspectWindowContent(int displayId,String windowId,int canvasX,int canvasY,
                    java.util.function.Consumer<Bundle> onResult){
                IWorkbenchService remote=service;
                if(remote==null||displayId<=0||windowId==null||ending||paused||stopped){
                    main.post(()->onResult.accept(null));
                    return;
                }
                worker.execute(()->{
                    Bundle res=null;
                    try{res=remote.inspectLiveContent(displayId,windowId,canvasX,canvasY,session);}
                    catch(Throwable ignored){}
                    if(res!=null&&res.getBoolean(LiveContentInspector.KEY_OK)){
                        legacyGrabService=res.getBoolean(LiveContentInspector.KEY_GRAB_CHECK)?null:remote;
                    }
                    final Bundle delivered=res;
                    main.post(()->onResult.accept(delivered));
                });
            }

            @Override public android.graphics.RectF mapCanvasRectToScene(String windowId,int left,int top,int right,int bottom){
                AppWindow w=byWindowId(windowId);
                if(w==null||w.removed||w.closing||w.canvasWidth<=0||w.canvasHeight<=0)return null;
                android.graphics.RectF rect=new android.graphics.RectF(left,top,right,bottom);
                if(w.cropApplied)w.contentCropMatrix.mapRect(rect);
                float sx=(float)(w.width.value/Math.max(1,w.canvasWidth));
                float sy=(float)(w.height.value/Math.max(1,w.canvasHeight));
                float wx=(float)w.x.value;
                float wy=(float)w.y.value;
                float wr=wx+(float)w.width.value;
                float wb=wy+(float)w.height.value;
                rect.set(
                        Math.max(wx,Math.min(wr,wx+rect.left*sx)),
                        Math.max(wy,Math.min(wb,wy+rect.top*sy)),
                        Math.max(wx,Math.min(wr,wx+rect.right*sx)),
                        Math.max(wy,Math.min(wb,wy+rect.bottom*sy)));
                return rect.width()>4f&&rect.height()>4f?rect:null;
            }

            @Override public void captureWindowImageRect(String windowId,int left,int top,int right,int bottom,
                    java.util.function.Consumer<Bitmap> onBitmap){
                AppWindow w=byWindowId(windowId);
                if(w==null||w.removed||w.closing||!w.ready||w.activityPaused||w.activeSurface==null
                        ||w.canvasWidth<=0||w.canvasHeight<=0
                        ||w.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE){
                    main.post(()->onBitmap.accept(null));
                    return;
                }
                int l=Math.max(0,Math.min(w.canvasWidth,left));
                int t=Math.max(0,Math.min(w.canvasHeight,top));
                int r=Math.max(l,Math.min(w.canvasWidth,right));
                int b=Math.max(t,Math.min(w.canvasHeight,bottom));
                if(r-l<ContentGrabPolicy.MIN_IMAGE_EDGE_PX||b-t<ContentGrabPolicy.MIN_IMAGE_EDGE_PX){
                    main.post(()->onBitmap.accept(null));
                    return;
                }
                final int expectedDisplay=w.display;
                final int expectedCanvasRevision=w.canvasRevision;
                final SurfaceTexture surface=w.activeSurface;
                final android.graphics.Rect srcRect=new android.graphics.Rect(l,t,r,b);
                final IWorkbenchService remote=service;
                worker.execute(()->{
                    if(remote==null||expectedDisplay<=0){main.post(()->onBitmap.accept(null));return;}
                    try{
                        // Re-verify live display ownership and non-secure state in the privileged service before copy.
                        if(!mayGrab(remote,expectedDisplay,windowId)){
                            main.post(()->onBitmap.accept(null));
                            return;
                        }
                    }catch(Throwable ignored){
                        main.post(()->onBitmap.accept(null));
                        return;
                    }
                    StageFrameCopy.copyRect(surface,srcRect,1600,main,bmp->{
                        AppWindow after=byWindowId(windowId);
                        if(bmp!=null&&(after!=w||after.removed||after.closing||after.activityPaused
                                ||after.display!=expectedDisplay
                                ||after.canvasRevision!=expectedCanvasRevision
                                ||after.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE)){
                            if(!bmp.isRecycled())bmp.recycle();
                            onBitmap.accept(null);
                            return;
                        }
                        onBitmap.accept(bmp);
                    });
                });
            }

            @Override public void copyTextToClipboard(String text,java.util.function.Consumer<String> onDone){
                if(text==null||text.isEmpty()){onDone.accept("没有可复制的内容");return;}
                android.content.ClipboardManager cm=getSystemService(android.content.ClipboardManager.class);
                if(cm==null){onDone.accept("剪贴板不可用");return;}
                try{
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("工作台内容抓取",text));
                    onDone.accept("已复制到剪贴板");
                }catch(RuntimeException error){
                    onDone.accept("无法写入剪贴板");
                }
            }

            @Override public String windowLabel(String windowId){
                AppWindow w=byWindowId(windowId);
                return w!=null&&w.name!=null?w.name:"";
            }

            @Override public int windowCanvasRevision(String windowId){
                AppWindow w=byWindowId(windowId);
                return w!=null&&!w.removed&&!w.closing?w.canvasRevision:-1;
            }

            @Override public void verifyWindowClearForGrab(String windowId,int displayId,int expectedCanvasRevision,
                    java.util.function.Consumer<Boolean> onResult){
                AppWindow w=byWindowId(windowId);
                if(w==null||w.removed||w.closing||!w.ready||w.activityPaused
                        ||w.display!=displayId||displayId<=0
                        ||(expectedCanvasRevision>=0&&w.canvasRevision!=expectedCanvasRevision)
                        ||w.secureWindow.kind()!=SecureWindowPolicy.KIND_NONE){
                    main.post(()->onResult.accept(false));
                    return;
                }
                final IWorkbenchService remote=service;
                if(remote==null){
                    main.post(()->onResult.accept(false));
                    return;
                }
                worker.execute(()->{
                    boolean ok=false;
                    try{
                        ok=mayGrab(remote,displayId,windowId);
                    }catch(Throwable ignored){
                        ok=false;
                    }
                    final boolean serviceClear=ok;
                    main.post(()->{
                        AppWindow after=byWindowId(windowId);
                        boolean stillClear=serviceClear&&after==w&&!after.removed&&!after.closing
                                &&after.ready&&!after.activityPaused&&after.display==displayId
                                &&(expectedCanvasRevision<0||after.canvasRevision==expectedCanvasRevision)
                                &&after.secureWindow.kind()==SecureWindowPolicy.KIND_NONE;
                        onResult.accept(stillClear);
                    });
                });
            }
        };
    }

    private float windowTouchSceneX(AppWindow w,MotionEvent event){
        if(externalStageActive()){
            return (float)(w.x.value+(event.getX()/Math.max(1,w.canvasWidth))*w.width.value);
        }
        return event.getRawX()-transferSceneLoc[0];
    }

    private float windowTouchSceneY(AppWindow w,MotionEvent event){
        if(externalStageActive()){
            return (float)(w.y.value+(event.getY()/Math.max(1,w.canvasHeight))*w.height.value);
        }
        return event.getRawY()-transferSceneLoc[1];
    }

    private TransferPreparation transferPreparation;

    private AppWindow transferWindow(TransferDelivery delivery){
        if(!delivery.active()||ending||paused||stopped||switchingDefinition||service==null)return null;
        AppWindow w=byId(delivery.target.instance);
        return w!=null&&!w.removed&&!w.closing&&w.available
                &&delivery.matches(w.id,w.windowId,w.packageName,w.userId,w.display)?w:null;
    }

    private boolean transferFocused(TransferDelivery delivery){
        AppWindow w=transferWindow(delivery);
        return w!=null&&w.ready&&w.display>0&&!w.failed&&!stageSurfaceBlocksInput(w)
                &&!railNeedsResume(w)&&inputTarget()==w;
    }

    /** Selection handles reveal/resume for each mode. Waiting never selects the window again. */
    private final class TransferPreparation implements Runnable {
        final TransferDelivery delivery;
        final Runnable onReady;
        final java.util.function.Consumer<String> onFailed;
        final long deadline=SystemClock.uptimeMillis()+8000L;
        boolean selectionComplete;
        final Runnable selected=()->selectionComplete=true;

        TransferPreparation(TransferDelivery delivery,Runnable onReady,java.util.function.Consumer<String> onFailed){
            this.delivery=delivery;
            this.onReady=onReady;
            this.onFailed=onFailed;
        }

        @Override public void run(){
            if(transferPreparation!=this||!delivery.waiting())return;
            AppWindow w=transferWindow(delivery);
            if(w==null||w.failed&&!w.retrying){
                onFailed.accept("目标窗口已关闭或打开失败");
            }else if(SystemClock.uptimeMillis()>=deadline){
                onFailed.accept("等待 "+w.name+" 启动超时");
            }else if(selectionComplete&&transferFocused(delivery)){
                if(delivery.ready(w.display))onReady.run();
            }else{
                main.postDelayed(this,120L);
            }
        }
    }
    private void scheduleRotatedImeRefresh(AppWindow target){
        int generation=imeRouteGeneration;
        if(target==null||!canRebindIme(generation))return;
        int inputGeneration=target.portraitInputGeneration;
        // Wait for WindowManager to replace the rotated IME surface. A new tap owns its own focus.
        localRoot.postDelayed(()->{
            if(canRebindIme(generation)&&target==inputTarget()&&inputGeneration==target.portraitInputGeneration
                    &&WindowCompat.isImeVisible(localRoot.getRootWindowInsets()))rebindLiveIme(generation);
        },350L);
    }
    private boolean canRecoverPhoneIme(AppWindow w){
        return externalStageActive()&&externalPresenter!=null&&externalPresenter.canRecoverPhoneIme()
                &&w==inputTarget()&&canRebindIme(imeRouteGeneration)&&imeLayer!=null&&!imeLayer.rebinding();
    }
    private boolean phoneImeVisible(){
        return WindowCompat.isImeVisible(localRoot.getRootWindowInsets(),localRoot);
    }
    private boolean phoneImeTapCurrent(PhoneImeTap tap,AppWindow w){
        return tap.target==w&&tap.display==w.display&&tap.input==w.portraitInputGeneration
                &&tap.dialogs==dialogNavGeneration&&tap.route==imeRouteGeneration
                &&SystemClock.uptimeMillis()-tap.uptimeMs<PhoneImeRecovery.EXPIRES_MS
                &&externalStageActive()&&externalPresenter.canRecoverPhoneIme()
                &&w==inputTarget()&&canRebindIme(tap.route)&&canProbeActivity(w)&&imeSceneSettled();
    }
    private void cancelTapRecovery(){
        phoneImeTap=null;
        if(showingImeTap==null&&!dismissingExternalIme)return;
        showingImeTap=null;
        dismissingExternalIme=false;
        if(imeLayer!=null)imeLayer.cancelRebind();
        // The incoming press, editor or modal selects its own focus target.
        focusGate.invalidate();
    }
    private void dismissExternalPhoneIme(){
        dismissExternalPhoneIme(false);
    }
    private void dismissExternalPhoneIme(boolean restoreExternalFocus){
        if(imeLayer==null||imeLayer.rebinding()||!externalStageActive()||!phoneImeVisible()
                ||externalPresenter==null||externalPresenter.editingCompanionText())return;
        phoneImeTap=null;
        focusGate.invalidate();
        if(imeLayer.dismissPhoneIme(()->dismissingExternalIme&&externalStageActive()&&phoneImeVisible()
                &&externalPresenter!=null&&!externalPresenter.editingCompanionText(),
                ()->{
                    dismissingExternalIme=false;
                    if(restoreExternalFocus&&!ending&&!paused&&!stopped&&externalStageActive()&&activeDialog==null){
                        focusCurrent();
                    }
                })){
            dismissingExternalIme=true;
            focusPicker();
        }
    }
    private void recoverTapKeyboard(PhoneImeTap tap){
        if(imeLayer==null||imeLayer.rebinding())return;
        // The host anchor receives focus asynchronously. Recheck the original target
        // on that frame too, before actually showing the phone keyboard.
        if(imeLayer.rebind(()->showingImeTap==tap&&phoneImeTapCurrent(tap,tap.target)&&!phoneImeVisible(),()->{
            showingImeTap=null;
            if(canRebindIme(tap.route))focusCurrent();
        })){
            showingImeTap=tap;
            focusPicker();
        }
    }
    private void cancelImeRebind(){
        phoneImeTap=null;
        showingImeTap=null;
        dismissingExternalIme=false;
        imeRouteGeneration++;
        if(imeLayer!=null)imeLayer.cancelRebind();
    }
    private boolean phoneKeyboardRequested(){
        return externalPresenter!=null&&externalPresenter.usesPhoneKeyboard();
    }
    private void setExternalImeOnPhone(boolean enabled,boolean retry,boolean user){
        retryLocalImeOnResume=false;
        cancelImeRebind();
        int generation=imeRouteGeneration;
        IWorkbenchService remote=service;
        if(remote==null||ending)return;
        for(AppWindow w:windows){
            w.portraitInputGeneration++;
            w.portraitImeKnown=false;
            w.portraitImeVisible=false;
            w.portraitProbedAt=0;
            w.imeResize.clear();
            w.imeInsetTop=1f;
        }
        boolean refresh=!paused&&!stopped;
        boolean extended=externalStageActive();
        Runnable check=user&&extended&&refresh?keyboardMoveCheck(remote,generation,enabled):null;
        worker.execute(()->{
            int result=LiveImePolicy.FAILED;
            try{
                if(extended&&!enabled){
                    try{result=remote.setLiveImeRoute(true,false,session);}
                    catch(RemoteException|UnsupportedOperationException|LinkageError unsupported){
                        // Legacy helpers expose only phone vs. in-app routing.
                    }
                }
                if((result&LiveImePolicy.ROUTE_SUPPORTED)==0)result=remote.setLiveImeOnPhone(enabled,session);
            }catch(RemoteException|RuntimeException|LinkageError error){
                android.util.Log.w("WorkbenchScene","Unable to switch keyboard display",error);
            }
            boolean failed=(result&LiveImePolicy.FAILED)!=0;
            boolean limited=(result&LiveImePolicy.SYSTEM_MANAGED)!=0;
            // Explicitly reselecting a location also clears a stale binding on the same display.
            if(refresh&&(user||LiveImePolicy.needsRebind(result,enabled)))main.post(()->rebindLiveIme(generation));
            if(check!=null&&!failed&&!limited)main.postDelayed(check,500L);
            if(!failed&&!user)return;
            main.post(()->{
                if(ending||service!=remote||imeRouteGeneration!=generation||phoneKeyboardRequested()!=enabled)return;
                boolean external=externalStageActive();
                retryLocalImeOnResume=failed&&!external&&!retry;
                if(paused||stopped)return;
                if(!external){
                    if(failed)notice(retry?"未能恢复窗口内键盘，请重新打开工作台"
                            :"未能恢复窗口内键盘，返回工作台时会重试");
                }else if(failed||limited){
                    if(enabled)noticePhoneImeFailure();
                    else notice("部分窗口无法在外屏显示键盘，可使用本机输入法");
                }else if(user)notice(enabled?"请点外屏输入框，在本机输入":"请点外屏输入框，在应用窗口内输入");
            });
        });
        if(extended)externalPresenter.syncMouseOutput();
    }
    // A policy readback alone does not tell us whether Android detached the old IME window.
    // Only an explicit settings change gets this check. A new touch owns its own focus.
    private Runnable keyboardMoveCheck(IWorkbenchService remote,int generation,boolean phone){
        AppWindow target=inputTarget();
        if(target==null||target.display<=0)return null;
        int display=target.display,input=target.portraitInputGeneration,dialogs=dialogNavGeneration;
        java.util.function.BooleanSupplier current=()->canRebindIme(generation)&&service==remote
                &&externalStageActive()&&phoneKeyboardRequested()==phone&&dialogNavGeneration==dialogs
                &&target==inputTarget()&&!target.removed&&!target.closing&&target.display==display
                &&target.portraitInputGeneration==input;
        return ()->{
            if(!current.getAsBoolean())return;
            if(!phone){
                if(WindowCompat.isImeVisible(localRoot.getRootWindowInsets(),localRoot))rebindLiveIme(generation);
                return;
            }
            worker.execute(()->{
                try{
                    if(remote.staleWindowIme(display,session))main.post(()->{
                        if(current.getAsBoolean())rebindLiveIme(generation);
                    });
                }catch(RemoteException|RuntimeException|LinkageError unsupported){
                    // Older services retain the initial focus handoff.
                }
            });
        };
    }

    private void noticePhoneImeFailure(){
        notice("未能启用本机输入法，请重新激活工作台或用「键盘输入」手动发送");
    }
    private boolean rebindLiveIme(int generation){
        if(!canRebindIme(generation)||imeLayer==null)return false;
        if(imeLayer.rebinding())return true;
        if(!imeLayer.rebind(()->{if(canRebindIme(generation))focusCurrent();}))return false;
        focusPicker();
        return true;
    }
    private boolean canRebindIme(int generation){
        return generation==imeRouteGeneration&&!ending&&!isFinishing()&&!isDestroyed()
                &&!paused&&!stopped&&!switchingDefinition&&!externalPicker&&activeDialog==null
                &&(externalPresenter==null||!externalPresenter.editingCompanionText());
    }
    private boolean externalStageActive(){return externalPresenter!=null&&externalPresenter.isActive();}
    private float stageDensity(){return externalPresenter!=null?externalPresenter.stageDensity():getResources().getDisplayMetrics().density;}
    private int stageDensityDpi(){return externalPresenter!=null?externalPresenter.stageDensityDpi():getResources().getDisplayMetrics().densityDpi;}
    private android.graphics.Rect stageBounds(){return externalPresenter!=null?externalPresenter.stageBounds():WindowCompat.currentWindowBounds(this);}
    private android.graphics.Rect stageMaxBounds(){return externalPresenter!=null?externalPresenter.stageMaxBounds():WindowCompat.maximumWindowBounds(this);}
    private void showExternalDisplaySettings(boolean preferLocalPhone){
        showExternalDisplaySettings(preferLocalPhone,null,null);
    }
    private void showExternalDisplaySettings(boolean preferLocalPhone,View anchor,StageMenuNavigator.Parent onBack){
        if(ending||externalPresenter==null)return;
        externalPresenter.showPanel(preferLocalPhone,externalStageActive()?null:anchor,onBack);
    }
    // A fold or density change can lift the primary (40dp) above handles kept at the old density.
    // Match their original order without touching any app surfaces or changing their focus.
    private void syncChromeDensity(){
        if(splitDivider==null||chromeDensityDpi==stageDensityDpi())return;
        chromeDensityDpi=stageDensityDpi();
        portraitHint.setTranslationZ(dp(47));
        secureWindowBanner.setTranslationZ(dp(47.5f));
        imeCompatBanner.setTranslationZ(dp(47.25f));
        toolbar.setTranslationZ(dp(30));
        topRailHandle.setTranslationZ(dp(48));
        FrameLayout.LayoutParams handle=(FrameLayout.LayoutParams)topRailHandle.getLayoutParams();
        int width=dp(TopRailHandle.TOUCH_WIDTH_DP),height=dp(TopRailHandle.TOUCH_HEIGHT_DP);
        if(handle.width!=width||handle.height!=height){
            handle.width=width;handle.height=height;
            topRailHandle.setLayoutParams(handle);
        }
        powerOverlay.setTranslationZ(dp(49));
        addCard.setTranslationZ(dp(4));
        parallelDividers.setTranslationZ(dp(48));
        floatingHub.setTranslationZ(dp(60));
        hyperDividers.setTranslationZ(dp(48));
        parallelWindowControls.setTranslationZ(dp(49));
        openCanvasOverlay.setTranslationZ(dp(49));
        board.setTranslationZ(dp(24));
        dockDragOverlay.setTranslationZ(dp(75));
        splitDivider.setTranslationZ(dp(50));
    }
    private void syncModeControllerDensities(){
        installDock(externalStageActive()?stageDensityDpi():0);
        syncChromeDensity();
        float d=externalStageActive()?stageDensity():0f;
        if(desktopController!=null)desktopController.setDisplayDensity(d);
        if(board!=null)board.setDisplayDensity(stageDensity());
        if(ribbon!=null)ribbon.setDisplayDensity(d);
        if(canvasController!=null)canvasController.setDisplayDensity(d);
    }
    private boolean handleDesktopShortcut(KeyEvent e){
        if(!e.isAltPressed())return false;
        int key=e.getKeyCode();
        boolean closeKey=key==KeyEvent.KEYCODE_F4||(e.isCtrlPressed()&&key==KeyEvent.KEYCODE_W);
        boolean snapKey=!e.isCtrlPressed()&&(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT
                ||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN);
        if(!closeKey&&!snapKey)return false;
        if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
            keyboard.commandDown(e);keyboard.release(service,session);
            AppWindow focused=inputTarget();
            if(focused==null)return true;
            DesktopSession.Window win=desktop.get(focused.windowId);
            if(win==null)return true;
            if(closeKey){
                remove(focused);
            }else if(key==KeyEvent.KEYCODE_DPAD_LEFT){
                if(desktop.snap(win,DesktopSession.Snap.LEFT)){rememberDesktopRatio(focused,win);commitDesktopChange(win.id,true);}
            }else if(key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(desktop.snap(win,DesktopSession.Snap.RIGHT)){rememberDesktopRatio(focused,win);commitDesktopChange(win.id,true);}
            }else if(key==KeyEvent.KEYCODE_DPAD_UP){
                desktop.toggleMax(win);rememberDesktopRatio(focused,win);commitDesktopChange(win.id,true);
            }else if(key==KeyEvent.KEYCODE_DPAD_DOWN){
                if(win.maximized()){desktop.toggleMax(win);rememberDesktopRatio(focused,win);commitDesktopChange(win.id,true);}
                else{desktop.minimize(win);commitDesktopChange(win.id,false);}
            }
        }
        return true;
    }
    private StageExternalPresenter createExternalPresenter(){
        return new StageExternalPresenter(this,localRoot,backdropHost,worker,new StageExternalPresenter.Host(){
            @Override public boolean isAlive(){return !ending&&!isDestroyed();}
            @Override public boolean isForeground(){return !ending&&!isDestroyed()&&!paused&&!stopped;}
            @Override public IBinder stageSession(){return session;}
            @Override public boolean hasProtectedContent(){
                for(AppWindow w:windows){
                    if(SecureWindowPolicy.isProtected(w.secureWindow.kind())&&w.getAlpha()>0f
                            &&w.isShown()&&w.getGlobalVisibleRect(new android.graphics.Rect()))return true;
                }
                return false;
            }
            @Override public void setScreenshotFrame(boolean enabled){
                externalScreenshotFrame=enabled;
                for(AppWindow w:windows)if(w.mirror!=null)w.mirror.setScreenshotFrame(enabled);
            }
            @Override public Set<Integer> ownedLiveDisplayIds(){
                Set<Integer> ids=new HashSet<>();
                for(AppWindow w:windows)if(w.display>0)ids.add(w.display);
                return ids;
            }
            @Override public WorkspaceMode currentWorkspaceMode(){return workspaceMode();}
            @Override public String activeAppName(){
                AppWindow w=inputTarget();
                return w==null?null:cardName(w);
            }
            @Override public String activeAppPackage(){
                AppWindow w=inputTarget();
                return w==null?null:w.packageName;
            }
            @Override public int activeAppUserId(){
                AppWindow w=inputTarget();
                return w==null?0:w.userId;
            }
            @Override public void switchWorkspaceMode(WorkspaceMode targetMode,boolean awaitOutputLayout){
                if(!ending&&targetMode!=null)applyAppearance(style,targetMode,awaitOutputLayout);
            }
            @Override public void setImeOnPhone(boolean enabled,boolean user){setExternalImeOnPhone(enabled,false,user);}
            @Override public void onStageMetricsChanged(boolean externalActive){
                syncScreenOrientation();
                syncAppRequestedOrientation();
                if(!externalActive&&!externalStageActive())externalDesktopFullscreen=false;
                if(desktopController!=null){
                    desktopController.setTrayExternalActive(externalStageActive());
                    if(externalStageActive())desktopController.setMaxTitleTopInsets(0,0);
                }
                syncPlayerBrightness();
                syncModeControllerDensities();
                for(AppWindow w:windows){
                    if(w.requested)w.reflowAfterOpen=true;
                    w.explicitDensityChange=true;
                }
                geometry=null;normalCanvasGeometry=null;fullscreenCanvasGeometry=null;enlargedCanvasGeometry=null;enlargedFullscreenCanvasGeometry=null;layoutDirty=true;
                // A mode notification can precede the new Presentation layout. The scene's
                // layout listener will resize the canvases once the new bounds are real.
                if(externalActive&&externalStageActive()&&(desktopMode()||workspaceMode()==WorkspaceMode.STAGE)
                        &&(scene.getWidth()!=externalPresenter.stageWidth()||scene.getHeight()!=externalPresenter.stageHeight()))return;
                relayout(false,externalActive);
            }
            @Override public void onExternalDpiStateChanged(){
                if(desktopWindowMenu!=null&&desktopWindowMenu.isShowing())desktopWindowMenu.dismiss();
                if(windowActionMenu!=null&&windowActionMenu.isShowing())windowActionMenu.dismiss();
            }
            @Override public void onAppScaleChanged(String packageName){
                onAppScaleChanged(packageName,-1);
            }
            @Override public void onAppScaleChanged(String packageName,int userId){
                refreshAppDpiWindows(packageName,userId);
            }
            @Override public boolean dispatchExternalTouch(MotionEvent event){
                return dispatchStageTouchPipeline(event);
            }
            @Override public boolean dispatchExternalGenericMotion(MotionEvent event){
                return dispatchStageGenericMotion(event,true);
            }
            @Override public boolean dispatchExternalKey(KeyEvent event){
                return StageActivity.this.dispatchKeyEvent(event);
            }
            @Override public void focusCurrent(){StageActivity.this.focusCurrent();}
            @Override public int activeTargetDisplayId(){
                AppWindow w=inputTarget();
                if(w==null||!w.ready||stageSurfaceBlocksInput(w)||railNeedsResume(w))return -1;
                return w.display;
            }
            @Override public boolean forwardKeyEventToDisplay(int displayId,KeyEvent event){
                if(displayId<=0||service==null||externalPresenter.reconnecting())return false;
                for(AppWindow w:windows){
                    if(w.display==displayId){
                        if(!w.ready||stageSurfaceBlocksInput(w)||railNeedsResume(w))return false;
                        return keyboard.forward(service,session,displayId,event);
                    }
                }
                return false;
            }
            @Override public void cancelStageTouches(){cancelPresentationTouches();}
            @Override public void suspendExternalInput(){
                cancelImeRebind();
                keyboard.release(service,session);
                if(!isForeground())return;
                // Keep the phone's wait screen in charge even if a remote editor was
                // mid-show. Dropping the old connection prevents typing into a hidden app.
                int generation=imeRouteGeneration;
                if(imeLayer!=null)imeLayer.rebind(()->{
                    if(!externalPresenter.reconnecting()&&canRebindIme(generation))focusCurrent();
                });
                focusPicker();
            }
            @Override public void onLocalImeFocused(){cancelTapRecovery();}
            @Override public void beforeLocalSceneDetach(Runnable move){StageActivity.this.beforeLocalSceneDetach(move);}
            @Override public void endMouseHover(){
                desktopMouse.exit();
                if(desktopController!=null)desktopController.onPointerHover(0f,0f,false,false);
            }
            @Override public void onExternalCursorMove(float x,float y,boolean dragging){
                if(desktopMode()&&desktopController!=null&&scene!=null&&!paused&&!externalPicker){
                    boolean suppressReveal=activeDialog!=null||(dockPopover!=null&&dockPopover.isShowing())
                            ||desktopTrayPopup!=null;
                    desktopController.onPointerHover(x-scene.getLeft(),y-scene.getTop(),true,dragging,suppressReveal);
                }
            }
            @Override public void onBackApp(){backFromGesture();}
            @Override public void onCycleWindow(boolean reverse){cycleWindow(reverse);}
            @Override public void onToggleFullscreen(){
                if(!desktopMode()){setFullscreen(!presentation.workspaceFullscreen());return;}
                if(!externalStageActive()||activeDialog!=null||ending||paused||switchingDefinition)return;
                desktopController.cancel();
                externalDesktopFullscreen=!externalDesktopFullscreen;
                setFloatingControlsVisible(false);
                syncDesktopWindows();
                layoutDirty=true;
                relayout(false);
            }
            @Override public void onOpenMenu(){windowMenu();}
            @Override public void onShelf(){if(transferController!=null)transferController.showShelf();}
            @Override public boolean modalOpen(){return activeDialog!=null||externalPicker||switchingDefinition;}
            @Override public void onPickApp(){pickApp();}
            @Override public AppPanel externalAppPicker(){return StageActivity.this.externalAppPicker();}
            @Override public void onOpenCombinations(){manageWorkspaces();}
            @Override public void onOpenAppearance(){editStyle();}
            @Override public void showDialog(WorkbenchDialog dialog,boolean preferLocalPhone){
                showWorkbenchDialog(dialog,preferLocalPhone);
            }
            @Override public void syncTouchLayer(){StageActivity.this.syncTouchLayer();}
            @Override public void syncRefreshRate(){configureFullscreenWindow();}
            @Override public void onLocalBlackoutChanged(boolean blackout){
                if(blackout){
                    cancelImeRebind();
                    dismissExternalPhoneIme(true);
                }else if(dismissingExternalIme){
                    cancelTapRecovery();
                    if(!ending&&!paused&&!stopped&&externalStageActive()&&activeDialog==null){
                        focusCurrent();
                    }
                }
                syncSystemBars();
                syncKeepScreenOn();
                if(!blackout)syncPlayerBrightness();
            }
            @Override public void onDefaultDisplayChanged(){if(ribbonBacking.onDefaultDisplayChanged())syncRibbonBacking();}
            @Override public void notice(String message){StageActivity.this.notice(message);}
        });
    }
    private int dp(float n){return Math.round(n*stageDensity());}
    private TextView text(String value,int sp){TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(Color.rgb(232,241,242));t.setGravity(Gravity.CENTER_VERTICAL);return t;}
}
