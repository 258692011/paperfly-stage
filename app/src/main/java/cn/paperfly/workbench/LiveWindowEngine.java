package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputEvent;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Helper-owned displays feed app-owned Surfaces directly. No screenshots or video encoding. */
@SuppressLint({"PrivateApi", "BlockedPrivateApi"})
final class LiveWindowEngine {
    private final Context context;
    private final int ownerUid;
    private final int ownerUser;
    private final StageReclaimPolicy.HibernationState<Window> windowState = new StageReclaimPolicy.HibernationState<>();
    private final Map<Integer, Window> windows = windowState.liveMap();
    private Object inputManager;
    private Method inject, setDisplay;
    private MethodHandle injectHandle, setDisplayHandle;
    private volatile Method cachedMirrorDisplayMethod;
    private volatile Method cachedSetCornerRadiusMethod;
    private volatile Constructor<SurfaceControl> cachedSurfaceControlCtor;
    private volatile boolean mirrorMethodsResolved;
    private int host = -1;
    private volatile int focusedDisplay = -1;
    private int focusGeneration;
    private long focusRequestGeneration;
    private volatile boolean stagePresented = true;
    private volatile boolean imeOnPhone, externalStage;
    private final RecentTaskAccess recentTasks;
    private final CloneApplications cloneApps;
    private final LivePower power;
    private final LiveInputSync inputSync = new LiveInputSync();
    private final LiveTouchTracker touchTracker = new LiveTouchTracker();
    private LiveScrollMirror scrollMirror;
    private final LiveTaskOrientationWatcher orientationWatcher = new LiveTaskOrientationWatcher();
    private final LiveSecureWindowWatcher secureWindowWatcher = new LiveSecureWindowWatcher();
    private volatile Object cachedWindowManager;
    private final java.util.concurrent.ScheduledExecutorService recoveryScheduler =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "WorkbenchEmptyRecovery");
                t.setDaemon(true);
                return t;
            });
    private final Object appLockWatchLock = new Object();
    private final Object handoffLock = new Object();
    private final java.util.concurrent.ConcurrentHashMap<Integer, PendingExternalActivation> pendingExternalActivations =
            new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean backgroundHandoffInFlight;
    private volatile long lastBackgroundHandoffEndUptimeMs;
    private volatile long handoffEpoch;
    private long hibernateEpoch;
    private java.util.concurrent.ScheduledFuture<?> appLockWatchFuture;
    private final AppLockPolicy.UnlockResult appLockResult = new AppLockPolicy.UnlockResult();
    private static final class PendingExternalActivation {
        // A recovery queued ahead of this callback may take longer than self-mutation suppression.
        final long receivedAtMs = SystemClock.uptimeMillis();
        volatile ExternalTaskActivationPolicy.EventKind kind;
        PendingExternalActivation(ExternalTaskActivationPolicy.EventKind kind) { this.kind = kind; }
        void merge(ExternalTaskActivationPolicy.EventKind next) {
            if (next == ExternalTaskActivationPolicy.EventKind.ACTIVITY_RESTART
                    || (next == ExternalTaskActivationPolicy.EventKind.MOVED_TO_FRONT
                            && kind == ExternalTaskActivationPolicy.EventKind.DISPLAY_CHANGED)) {
                kind = next;
            }
        }
    }
    private static final class Window implements LiveWindowActivity.Window {
        volatile VirtualDisplay display;
        LiveCanvasArea area;
        Surface surface;
        final String component;
        final int user;
        final java.util.Set<Object> inputTokens=java.util.concurrent.ConcurrentHashMap.newKeySet();
        final EmptyDisplayRecovery.State recovery = new EmptyDisplayRecovery.State();
        java.util.concurrent.ScheduledFuture<?>[] recoveryChecks;
        String windowId;
        cn.paperfly.workbench.model.AppTarget additionalTarget;
        int width,height,density;
        float outputHz;
        int hibernatedFromDisplayId = -1;
        volatile String taskPackage;
        int taskId = -1;
        Object taskToken;
        TaskHandoff.Task physicalHandoff;
        volatile boolean physicalHandoffInProgress;
        boolean restoringPhysicalRoot;
        volatile long lastSelfMutationUptimeMs;
        volatile long lastActivationNotifyUptimeMs;
        volatile Object appliedInsetToken;
        volatile int appliedInsetWidth;
        volatile int appliedInsetTop;
        final AppOrientationPolicy.TaskTracker orientationTracker = new AppOrientationPolicy.TaskTracker();
        volatile boolean surfaceAttached = true;
        volatile boolean restorePending;
        volatile boolean displaySecure;
        boolean reusedTask, frameRecoveryRequested, ignoreSizeRestrictions;
        volatile LiveImePolicy imePolicy = LiveImePolicy.SYSTEM;
        PhoneImeRecovery.TrackerState phoneImeTracker;
        volatile boolean active=true;
        private volatile LiveWindowActivity.PausedOverlay overlay;
        @Override public LiveWindowActivity.PausedOverlay pausedOverlay(){return overlay;}
        @Override public void rememberOverlay(LiveWindowActivity.PausedOverlay value){overlay=value;}
        Window(VirtualDisplay d, Surface s, String c,int w,int h,int dpi,int user) {
            display=d; surface=s; component=c; width=w; height=h; density=dpi; this.user=user;
            ComponentName parsed = c == null ? null : ComponentName.unflattenFromString(c);
            taskPackage = parsed == null ? null : parsed.getPackageName();
            displaySecure=LiveDisplay.isSecure(d);
            lastSelfMutationUptimeMs=SystemClock.uptimeMillis();
        }
        void recordSelfMutation(long nowMs) {
            if (nowMs > lastSelfMutationUptimeMs) lastSelfMutationUptimeMs = nowMs;
        }
        @Override public int displayId(){return display.getDisplay().getDisplayId();}
        @Override public int userId(){return user;}
        @Override public boolean matchesRememberedTask(LiveWindowActivity.Task task) {
            return surfaceAttached && !restorePending && taskId == task.id
                    && taskToken != null && taskToken.equals(task.token);
        }
        @Override public boolean isActive(){return active;}
        boolean hasUsableSurface() {
            return surfaceAttached && surface != null && surface.isValid();
        }
        boolean availableForTaskReturn() {
            return !restorePending && !restoringPhysicalRoot && !physicalHandoffInProgress
                    && physicalHandoff == null && hasUsableSurface();
        }
        @Override public void setActive(boolean value){active=value;if(value)overlay=null;}
        @Override public java.util.Set<Object> inputTokens(){return inputTokens;}
        synchronized boolean matchesAppliedTopInset(Object token, int w, int top) {
            return appliedInsetToken != null
                    && appliedInsetToken.equals(token)
                    && appliedInsetWidth == w
                    && appliedInsetTop == top
                    && LiveTaskTransaction.hasTrackedTopInset(token);
        }
        synchronized void recordAppliedTopInset(Object token, int w, int top) {
            appliedInsetToken = token;
            appliedInsetWidth = w;
            appliedInsetTop = top;
        }
        synchronized Object consumeAppliedTopInsetToken() {
            Object token = appliedInsetToken;
            appliedInsetToken = null;
            appliedInsetWidth = 0;
            appliedInsetTop = 0;
            return token;
        }
    }
    LiveWindowEngine(Context context,RecentTaskAccess recentTasks,int ownerUid) {
        this.context=context;this.recentTasks=recentTasks;this.ownerUid=ownerUid;
        ownerUser=ownerUid / 100000;power=LivePower.create(context);
        cloneApps = new CloneApplications(context, ownerUser);
        orientationWatcher.setActivationListener(this::onTrackedTaskEvent);
    }

    private volatile IStageSession playerSession;
    private volatile java.util.function.IntConsumer hostTaskBoundListener;

    void setPlayerSession(IStageSession session) {
        playerSession = session;
    }

    void setHostTaskBoundListener(java.util.function.IntConsumer listener) {
        hostTaskBoundListener = listener;
    }

    void setScreenOnListener(java.util.function.Consumer<int[]> listener) {
        secureWindowWatcher.setScreenOnListener(listener);
    }

    synchronized int hostTaskId() {
        return host;
    }

    synchronized long hibernateEpoch() {
        return hibernateEpoch;
    }

    synchronized boolean hasLiveDisplays() {
        return !windows.isEmpty();
    }

    boolean isExternalStage() {
        return externalStage;
    }

    boolean isStagePresented() {
        return stagePresented;
    }

    synchronized void hibernateBackgroundDisplays(long expectedEpoch) {
        if (hibernateEpoch != expectedEpoch || !stagePresented || externalStage || windows.isEmpty()
                || !PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
            return;
        }
        long identity = android.os.Binder.clearCallingIdentity();
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> roots = tasks.roots();
            boolean legacy = PlatformCapabilities.usesLegacyStackApi(Build.VERSION.SDK_INT);
            boolean rootsValid = roots != null && !roots.isEmpty()
                    && LiveTaskCompat.evaluateHostTaskPresence(roots, host, legacy)
                            != LiveStageCleanup.HostTaskCheck.UNVERIFIABLE;
            boolean hostVisible = false;
            if (roots != null) {
                for (LiveTaskCompat.Root candidate : roots) {
                    if (candidate != null && isVisibleHost(candidate, host)) {
                        hostVisible = true;
                        break;
                    }
                }
            }
            if (!StageReclaimPolicy.shouldRunScheduledHibernate(
                    true, hibernateEpoch == expectedEpoch, stagePresented, externalStage, hostVisible, rootsValid)) {
                return;
            }
            List<Integer> hibernatedIds = new ArrayList<>();
            for (Window w : new ArrayList<>(windows.values())) {
                if (w == null || w.display == null) continue;
                int id = w.displayId();
                boolean displayEmpty = true;
                for (LiveTaskCompat.Root r : roots) {
                    if (r != null && r.displayId == id) {
                        displayEmpty = false;
                        break;
                    }
                }
                if (displayEmpty && !legacy) {
                    displayEmpty = tasks.rootsOnDisplay(id).isEmpty();
                }
                boolean hasTrackedInset = w.appliedInsetToken != null
                        || (w.taskToken != null && LiveTaskTransaction.hasTrackedTopInset(w.taskToken));
                if (!StageReclaimPolicy.canHibernateWindow(
                        w.display != null,
                        w.area != null,
                        w.restorePending,
                        w.restoringPhysicalRoot,
                        w.physicalHandoffInProgress,
                        hasTrackedInset,
                        w.taskId >= 0 && w.taskToken != null,
                        displayEmpty,
                        w.surface != null && w.surface.isValid())) {
                    continue;
                }
                cancelActiveTouches(id);
                touchTracker.forget(id);
                cancelPostResizeRecovery(w);
                if (focusedDisplay == id) focusedDisplay = -1;
                if (power != null) power.forget(id);
                secureWindowWatcher.untrackDisplay(id);
                if (w.surfaceAttached) {
                    try { w.display.setSurface(null); } catch (Exception ignored) {}
                    w.surfaceAttached = false;
                }
                try {
                    w.display.release();
                } catch (RuntimeException | LinkageError error) {
                    Log.w("WorkbenchLive", "Hibernate display release failed display=" + id, error);
                }
                w.display = null;
                w.hibernatedFromDisplayId = id;
                windowState.hibernate(id, w.windowId);
                hibernatedIds.add(id);
            }
            if (!hibernatedIds.isEmpty()) {
                Log.i("WorkbenchLive", "BACKGROUND_HIBERNATE displays=" + hibernatedIds
                        + " remaining=" + windows.size());
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to hibernate background displays", error);
        } finally {
            android.os.Binder.restoreCallingIdentity(identity);
        }
    }

    private int materializeHibernatedWindow(Window w) {
        ComponentName component = ComponentName.unflattenFromString(w.component);
        if (component == null) throw new IllegalStateException("应用无效");
        if (w.surface == null || !w.surface.isValid()) throw new IllegalStateException("画面 Surface 不可用");
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        if (dm == null) throw new IllegalStateException("系统显示服务不可用");
        LiveDisplay.Created created = LiveDisplay.createResult(
                dm,
                component.getPackageName(),
                w.width,
                w.height,
                w.density,
                w.surface,
                virtualDisplayFlagsForDevice(),
                w.ignoreSizeRestrictions,
                playerSession,
                w.outputHz);
        VirtualDisplay newDisplay = created == null ? null : created.display;
        if (newDisplay == null) throw new IllegalStateException("系统未创建应用显示器");
        int newId = newDisplay.getDisplay().getDisplayId();
        try {
            boolean trusted = LiveDisplay.isTrusted(newDisplay);
            Object wm = windowManagerCached();
            LiveImePolicy newIme = LiveImePolicy.configure(trusted, imeOnPhone,
                    policy -> setDisplayImePolicy(wm, newId, policy.value));
            secureWindowWatcher.trackDisplay(newId);
            int previousId = w.hibernatedFromDisplayId;
            w.display = newDisplay;
            w.surfaceAttached = true;
            w.displaySecure = LiveDisplay.isSecure(newDisplay);
            w.ignoreSizeRestrictions = created.ignoreSizeRestrictionsApplied && trusted && w.area == null;
            w.imePolicy = newIme;
            w.hibernatedFromDisplayId = -1;
            if (w.physicalHandoff != null) {
                w.physicalHandoff = new TaskHandoff.Task(
                        w.physicalHandoff.id, newId, w.physicalHandoff.user, w.physicalHandoff.token);
            }
            windowState.materialize(w.windowId, newId);
            Log.i("WorkbenchLive", "HIBERNATE_RESTORE old=" + previousId + " new=" + newId
                    + " window=" + w.windowId);
            return newId;
        } catch (RuntimeException | LinkageError error) {
            secureWindowWatcher.untrackDisplay(newId);
            try { newDisplay.setSurface(null); } catch (Exception ignored) {}
            try { newDisplay.release(); } catch (Exception ignored) {}
            throw error;
        }
    }

    private void rollbackMaterializedWindow(Window w, int newId, int previousDisplayId,
                                            TaskHandoff.Task previousPhysicalHandoff) {
        if (w == null || w.display == null || newId <= 0 || windowState.getLive(newId) != w) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!tasks.rootsOnDisplay(newId).isEmpty()) {
                if (!PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) return;
                LiveTaskHandoff.returnBehind(java.util.Collections.singletonMap(newId, w.user), w.inputTokens);
                if (!tasks.rootsOnDisplay(newId).isEmpty()) return;
            }
        } catch (Exception | LinkageError error) {
            // Keep the display tracked if we cannot verify/return tasks cleanly; next reconcile resyncs IDs.
            Log.w("WorkbenchLive", "Rollback of materialized display deferred display=" + newId, error);
            return;
        }
        cancelActiveTouches(newId);
        touchTracker.forget(newId);
        cancelPostResizeRecovery(w);
        if (focusedDisplay == newId) focusedDisplay = -1;
        if (power != null) power.forget(newId);
        secureWindowWatcher.untrackDisplay(newId);
        if (w.surfaceAttached) {
            try { w.display.setSurface(null); } catch (Exception ignored) {}
            w.surfaceAttached = false;
        }
        try { w.display.release(); } catch (RuntimeException | LinkageError error) {
            Log.w("WorkbenchLive", "Rollback display release failed display=" + newId, error);
        }
        w.display = null;
        w.restorePending = true;
        w.hibernatedFromDisplayId = previousDisplayId;
        w.physicalHandoff = previousPhysicalHandoff;
        windowState.rollbackMaterialize(w.windowId, newId, previousDisplayId);
        syncWindowWatchers();
        Log.i("WorkbenchLive", "HIBERNATE_ROLLBACK new=" + newId + " old=" + previousDisplayId
                + " window=" + w.windowId);
    }

    private void dropHibernatedWindow(Window w, boolean recordForClientSync) {
        if (w == null) return;
        if (recordForClientSync) windowState.recordDropped(w.windowId);
        else windowState.removeHibernated(w.windowId);
        orientationWatcher.forget(w.taskId);
        if (w.surface != null) {
            try { w.surface.release(); } catch (Exception ignored) {}
        }
        if (w.additionalTarget != null) {
            recentTasks.returnedInstances.remember(w.additionalTarget, w.taskId, w.taskToken);
        }
    }

    private void releaseAllHibernatedWindows() {
        for (StageReclaimPolicy.HibernationState.Entry<Window> entry : windowState.drainHibernated()) {
            Window w = entry.window;
            orientationWatcher.forget(w.taskId);
            if (w.surface != null) {
                try { w.surface.release(); } catch (Exception ignored) {}
            }
            if (w.additionalTarget != null) {
                recentTasks.returnedInstances.remember(w.additionalTarget, w.taskId, w.taskToken);
            }
        }
    }

    LiveStageCleanup.HostTaskCheck checkHostTaskPresence(int expectedHostTaskId) {
        if (expectedHostTaskId < 0) return LiveStageCleanup.HostTaskCheck.REMOVED;
        long identity = android.os.Binder.clearCallingIdentity();
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            return LiveTaskCompat.evaluateHostTaskPresence(
                    tasks.roots(),
                    expectedHostTaskId,
                    PlatformCapabilities.usesLegacyStackApi(Build.VERSION.SDK_INT));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to verify removed host task=" + expectedHostTaskId, error);
            return LiveStageCleanup.HostTaskCheck.UNVERIFIABLE;
        } finally {
            android.os.Binder.restoreCallingIdentity(identity);
        }
    }

    Bundle open(String value, Surface surface, int width, int height, int density, int hostTask) {
        return openInstance(new cn.paperfly.workbench.model.AppTarget(value).id,value,surface,width,height,density,hostTask);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask){
        return openInstance(windowId,value,surface,width,height,density,hostTask,LiveCanvasArea.BUFFER_EDGE);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask,int bufferEdge){
        return openInstance(windowId,value,surface,width,height,density,hostTask,bufferEdge,ownerUser);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask,int bufferEdge,int targetUser){
        ComponentName parsed = value == null ? null : ComponentName.unflattenFromString(value);
        boolean defaultIgnore = parsed != null && LiveCanvasPolicy.ignoreActivitySizeRestrictions(
                Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT, parsed.getPackageName());
        return openInstance(windowId,value,surface,width,height,density,hostTask,bufferEdge,targetUser,defaultIgnore,0f);
    }
    Bundle openInstance(String windowId,String value,Surface surface,int width,int height,int density,int hostTask,
            int bufferEdge,int targetUser,boolean ignoreSizeRestrictions,float outputHz){
        Bundle result = new Bundle();
        VirtualDisplay display = null;
        LiveCanvasArea area = null;
        boolean watchingLaunch = false;
        try {
            if (!stagePresented) throw new IllegalStateException("工作台已暂离");
            if (surface == null || !surface.isValid() || !CanvasSize.validLiveBounds(width, height)
                    || density < 100 || density > 640)
                throw new IllegalArgumentException("窗口画面参数无效");
            if(targetUser!=ownerUser&&!cloneApps.isCloneUser(targetUser))throw new SecurityException("目标用户不是本机分身");
            cn.paperfly.workbench.model.AppTarget target=new cn.paperfly.workbench.model.AppTarget(windowId,value,targetUser);
            boolean additional=target.additionalInstance();
            ComponentName component = ComponentName.unflattenFromString(value);
            if (component == null || TaskTerminationPolicy.isProtectedWorkbenchPackage(component.getPackageName()))
                throw new IllegalArgumentException("应用无效");
            ActivityInfo info = targetUser==ownerUser?AppLaunchEntries.find(context.getPackageManager(),component):cloneApps.find(component,targetUser);
            if (info == null) throw new SecurityException("此应用入口不可用");
            if(additional&&!InstancePolicy.supports(info.launchMode))throw new IllegalArgumentException("此应用不支持独立多窗口");
            hibernateEpoch++;
            if(windowState.containsWindowId(windowId))throw new IllegalArgumentException("窗口已在工作台中");
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> beforeLaunch = tasks.roots();
            boolean hostFound = false;
            for (LiveTaskCompat.Root task : beforeLaunch) {
                if (isVisibleHost(task, hostTask)) hostFound = true;
            }
            if (!hostFound || (host >= 0 && host != hostTask)) throw new SecurityException("工作台任务已变化");
            // Guard the cold-launch path too, before creating a display or touching a system window.
            if (!additional && RecentTaskAccess.inSystemWindow(beforeLaunch, targetUser, component.getPackageName())) {
                throw new RecentTaskAccess.ActiveMultiWindowException(
                        "请先退出该应用的系统分屏或小窗，再加入工作台");
            }
            host = hostTask;
            java.util.function.IntConsumer boundListener = hostTaskBoundListener;
            if (boundListener != null) boundListener.accept(hostTask);
            synchronized (appLockWatchLock) {
                appLockResult.opening(windowId);
            }
            watchingLaunch = true;
            ensureWindowWatchers();
            Map<Integer, LiveTaskCompat.Root> priorTasks = new java.util.HashMap<>();
            java.util.Set<Integer> otherOwnedTaskIds = new java.util.HashSet<>();
            java.util.Set<Object> otherOwnedTokens = new java.util.HashSet<>();
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            boolean hasSharedTaskPeer = false;
            synchronized (this) {
                for (Window existing : windowState.allWindows()) {
                    if (existing == null) continue;
                    if (existing.taskId >= 0) otherOwnedTaskIds.add(existing.taskId);
                    if (requireToken && existing.taskToken != null) otherOwnedTokens.add(existing.taskToken);
                    if (existing.user == targetUser
                            && LiveLaunchPolicy.matchesRuntimePackage(
                                    component.getPackageName(), windowTaskPackage(existing))) {
                        hasSharedTaskPeer = true;
                    }
                }
            }
            final boolean hasLaunchDelegate = LiveLaunchPolicy.hasLaunchDelegate(component.getPackageName());
            final boolean trackPriorTasks = additional || hasLaunchDelegate || hasSharedTaskPeer;
            if (trackPriorTasks) {
                synchronized (this) {
                    for (LiveTaskCompat.Root task : beforeLaunch) {
                        if (requireToken && task.token == null) continue;
                        Window previous = windows.get(task.displayId);
                        if (previous != null && previous.user == task.userId) {
                            priorTasks.put(task.id, task);
                            continue;
                        }
                        if (hasLaunchDelegate && task.userId == targetUser && task.baseActivity != null
                                && LiveLaunchPolicy.isAllowedLaunchDelegate(
                                        component.getPackageName(), task.baseActivity.getPackageName())) {
                            int mode = LiveLaunchPolicy.WINDOWING_MODE_UNDEFINED;
                            String modeName = null;
                            try {
                                mode = task.windowingMode();
                                if (mode > LiveLaunchPolicy.MAX_AOSP_WINDOWING_MODE) {
                                    modeName = task.windowingModeName();
                                }
                            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
                            if (LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(
                                    task.displayId, task.visible, mode, modeName)) {
                                priorTasks.put(task.id, task);
                            }
                        }
                    }
                }
            }
            int flags = virtualDisplayFlagsForDevice();
            // No DESTROY_CONTENT_ON_REMOVAL: Android returns tasks to the physical display on release/death.
            DisplayManager dm = context.getSystemService(DisplayManager.class);
            boolean effectiveIgnore = Build.VERSION.SDK_INT >= 36 && ignoreSizeRestrictions;
            LiveDisplay.Created createdDisplay = LiveDisplay.createResult(
                    dm, component.getPackageName(), width, height, density, surface, flags, effectiveIgnore, playerSession, outputHz);
            display = createdDisplay == null ? null : createdDisplay.display;
            boolean ignoreSizeApplied = createdDisplay != null && createdDisplay.ignoreSizeRestrictionsApplied;
            if (display == null) throw new IllegalStateException("系统未创建应用显示器");
            int id = display.getDisplay().getDisplayId();
            // Observe before launch: an app may set KEEP_SCREEN_ON in its very first window.
            secureWindowWatcher.trackDisplay(id);
            Object wm = windowManagerCached();
            // WindowManager lazily creates DisplayContent; establish it before creating our area.
            boolean trusted = LiveDisplay.isTrusted(display);
            LiveImePolicy imePolicy = LiveImePolicy.configure(trusted, imeOnPhone,
                    policy -> setDisplayImePolicy(wm, id, policy.value));
            if (bufferEdge != 0 && (bufferEdge < LiveCanvasArea.BUFFER_EDGE || bufferEdge > LiveCanvasArea.MAX_BUFFER_EDGE))
                throw new IllegalArgumentException("窗口缓冲参数无效");
            boolean stable = trusted && LiveCanvasPolicy.stableCanvasAllowed(Build.MANUFACTURER, Build.DEVICE,
                    Build.VERSION.SDK_INT, component.getPackageName());
            if (stable) {
                LiveCanvasArea.Creation creation = LiveCanvasArea.createResult(id, width, height, density, bufferEdge);
                area = creation.area;
                if (creation.highResolutionRejected)
                    throw new IllegalStateException("高分辨率稳定画布不可用");
            }
            if (area != null) display.resize(area.bufferEdge(), area.bufferEdge(), 160);
            // The stable buffer extends beyond the app viewport. Never put keys in its clipped area.
            if (area != null && imePolicy != LiveImePolicy.PHONE) {
                imePolicy = LiveImePolicy.PHONE;
                setDisplayImePolicy(wm, id, imePolicy.value);
            }
            long[] revealAtNanos = { 0L };
            int resumedTask = -1;
            ReturnedInstanceTasks.Entry returned = null;
            if (additional) {
                // Do not cold-launch over an uncertain restore or reuse another instance by package.
                returned = recentTasks.returnedInstances.lookup(target);
                resumedTask = recentTasks.resumeInstance(tasks, component,
                        returned, id, area, revealAtNanos);
            } else {
                try {
                    resumedTask = recentTasks.resumeOnDisplay(component, targetUser, id, area, revealAtNanos);
                } catch (RecentTaskAccess.ActiveMultiWindowException | SecurityException hardReject) {
                    throw hardReject;
                } catch (Exception resumeError) {
                    if (LiveLaunchPolicy.isSecurityFailure(resumeError)) {
                        throw resumeError;
                    }
                    Log.w("WorkbenchLive", "RESUME_FALLBACK_COLD_LAUNCH pkg=" + component.getPackageName()
                            + " display=" + id + " reason=" + resumeError.getMessage(), resumeError);
                    revealAtNanos[0] = 0L;
                    if (!tasks.rootsOnDisplay(id).isEmpty()) {
                        throw resumeError;
                    }
                    resumedTask = -1;
                }
            }
            boolean retriedLauncher = false;
            boolean retryEligible = false;
            WorkbenchService.CommandResult initialLaunch = null;
            if (resumedTask < 0) {
                revealAtNanos[0] = System.nanoTime();
                initialLaunch = submitOnDisplay(tasks, AppLaunchEntries.component(info), targetUser, id, additional);
                retryEligible = initialLaunch != null && LiveLaunchPolicy.allowLauncherRetry(Build.MANUFACTURER,
                        component.getPackageName(), targetUser, additional)
                        && LiveLaunchPolicy.retryableStart(initialLaunch.exit, initialLaunch.output, initialLaunch.error);
                if (initialLaunch != null && !initialLaunch.ok() && !retryEligible) throw new IllegalStateException(initialLaunch.describe());
            }
            final int maxSettleAttempts = resumedTask >= 0
                    ? LiveLaunchPolicy.RESUMED_SETTLE_MAX_ATTEMPTS
                    : LiveLaunchPolicy.SETTLE_MAX_ATTEMPTS;
            final List<LiveTaskCompat.Root>[] lastRoots = new List[] { java.util.Collections.emptyList() };
            final int[] pollAttempts = { 0 };
            final int[] directOnlyPolls = { 0 };
            LiveLaunchPolicy.SettleBackend<Object> settle = new LiveLaunchPolicy.SettleBackend<Object>() {
                @Override public Object pollOnce() throws Exception {
                    int attempt = pollAttempts[0]++;
                    List<LiveTaskCompat.Root> afterLaunch = tasks.roots();
                    lastRoots[0] = afterLaunch;
                    if (trackPriorTasks) {
                        // A launcher redirect must not steal a task from another owned window.
                        boolean stolen = false;
                        for (LiveTaskCompat.Root task : afterLaunch) {
                            LiveTaskCompat.Root previous = priorTasks.get(task.id);
                            if (previous == null || previous.displayId == task.displayId || previous.userId != task.userId
                                    || (requireToken && !previous.token.equals(task.token))) continue;
                            stolen = true;
                            if (task.displayId == id) tasks.moveRootToDisplay(task, previous.displayId);
                        }
                        if (stolen) {
                            result.putString("userMessage", "此应用无法保持两个独立窗口");
                            throw new IllegalStateException("Application redirected an existing owned task");
                        }
                    }
                    LiveTaskCompat.Root directMatch = null;
                    LiveTaskCompat.Root delegateMatch = null;
                    for (LiveTaskCompat.Root task : afterLaunch) {
                        String basePkg = task.baseActivity == null ? null : task.baseActivity.getPackageName();
                        boolean ownedByOther = otherOwnedTaskIds.contains(task.id)
                                || (requireToken && task.token != null && otherOwnedTokens.contains(task.token));
                        LiveLaunchPolicy.LaunchMatchKind kind = LiveLaunchPolicy.classifyLaunchCandidate(
                                component.getPackageName(), basePkg, targetUser, task.userId,
                                id, task.displayId, requireToken, task.token, ownedByOther);
                        if (kind == LiveLaunchPolicy.LaunchMatchKind.DIRECT) {
                            directMatch = task;
                        } else if (kind == LiveLaunchPolicy.LaunchMatchKind.DELEGATE) {
                            delegateMatch = task;
                        }
                    }
                    LiveTaskCompat.Root matched = delegateMatch != null ? delegateMatch : directMatch;
                    if (matched != null) {
                        if (matched.topActivity != null && AppLockPolicy.isAppLockActivity(
                                matched.topActivity.getPackageName(), matched.topActivity.getClassName())) {
                            return new AppLockPolicy.Intercept(matched.id, id, true,
                                    matched.topActivity.flattenToString());
                        }
                        if (delegateMatch == null) {
                            directOnlyPolls[0]++;
                            if (LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                                    component.getPackageName(), directOnlyPolls[0], attempt, maxSettleAttempts)) {
                                return null;
                            }
                        }
                        return matched;
                    }
                    AppLockPolicy.Intercept intercept = AppLockPolicy.findIntercept(
                            id, component.getPackageName(), targetUser, hostTask, appLockSnapshots(afterLaunch));
                    if (intercept != null) return intercept;
                    return null;
                }

                @Override public void sleep(long millis) {
                    SystemClock.sleep(millis);
                }
            };
            Object settled = LiveLaunchPolicy.awaitRoot(settle, maxSettleAttempts, LiveLaunchPolicy.SETTLE_INTERVAL_MS);
            // Retry a missing cold start without forcing fullscreen mode. Require an
            // empty target, no redirected/sibling task and the original host still visible.
            if (retryEligible && settled == null && stagePresented
                    && LiveLaunchPolicy.canRetryLauncher(component.getPackageName(), targetUser, id,
                            lastRoots[0].stream().anyMatch(root -> isVisibleHost(root, hostTask)),
                            launchRootSnapshots(lastRoots[0]))) {
                retriedLauncher = true;
                Log.i("WorkbenchLive", "LAUNCHER_RETRY pkg=" + component.getPackageName() + " display=" + id);
                pollAttempts[0] = 0;
                directOnlyPolls[0] = 0;
                revealAtNanos[0] = System.nanoTime();
                WorkbenchService.CommandResult retry = launchWithLauncherFlags(
                        AppLaunchEntries.component(info), targetUser, id);
                if (!retry.ok()) throw new IllegalStateException("桌面入口重试失败：" + retry.describe());
                settled = LiveLaunchPolicy.awaitRoot(settle, maxSettleAttempts, LiveLaunchPolicy.SETTLE_INTERVAL_MS);
            } else if (settled == null && initialLaunch != null && !initialLaunch.ok()) {
                throw new IllegalStateException(initialLaunch.describe());
            }
            if (settled instanceof AppLockPolicy.Intercept) {
                AppLockPolicy.Intercept intercept = (AppLockPolicy.Intercept) settled;
                Log.i("WorkbenchLive", "APP_LOCK_INTERCEPT pkg=" + component.getPackageName()
                        + " user=" + targetUser + " display=" + id + " lockDisplay=" + intercept.displayId
                        + " lockTask=" + intercept.taskId + " cmp=" + intercept.component);
                if (intercept.onTargetDisplay) {
                    LiveTaskTermination.removeTask(intercept.taskId);
                }
                secureWindowWatcher.untrackDisplay(id);
                display.release();
                display = null;
                if (area != null) {
                    area.close();
                    area = null;
                }
                surface.release();
                surface = null;
                if (intercept.onTargetDisplay) {
                    launchOnPhysicalDisplay(AppLaunchEntries.component(info), targetUser);
                }
                startAppLockWatch(windowId, component.getPackageName(), targetUser, hostTask);
                result.putBoolean("success", false);
                result.putBoolean("appLockPending", true);
                result.putString("userMessage", "请在主屏解锁应用 · 解锁后将自动返回");
                result.putString("detail", "系统应用锁已转至主屏验证: " + intercept.component);
                return result;
            }
            LiveTaskCompat.Root found = (LiveTaskCompat.Root) settled;
            if (found == null) {
                String missing = describeMissingLaunch(
                        component.getPackageName(), targetUser, id, beforeLaunch, lastRoots[0]);
                Log.w("WorkbenchLive", "LAUNCH_MISSING pkg=" + component.getPackageName()
                        + " user=" + targetUser + " display=" + id + " reason=" + missing);
                throw new IllegalStateException((retriedLauncher ? "桌面入口重试后，" : "") + missing);
            }
            if (area != null && resumedTask < 0) area.attach(found.token);
            if (resumedTask >= 0 && (found.id != resumedTask || (returned != null
                    && !returned.matches(found.id, found.userId, found.token)))) {
                throw new IllegalStateException("后台任务已变化，已撤销窗口");
            }
            // HyperOS can keep a resumed task temporarily non-focusable and block IME binding.
            if (resumedTask >= 0 && LiveFocusPolicy.restoreTaskFocusability(
                    Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                recentTasks.restoreFocusability(found.token);
            }
            if (resumedTask < 0 && !found.visible) {
                revealHiddenReusedTask(found);
            }
            Window window = new Window(display, surface, value, width, height, density, targetUser);
            window.windowId = windowId;
            window.outputHz = outputHz;
            if (additional) window.additionalTarget = target;
            window.area = area;
            window.imePolicy = imePolicy;
            window.ignoreSizeRestrictions = ignoreSizeApplied && trusted && area == null;
            rememberTask(window, found);
            windowState.putLive(id, windowId, window);
            recentTasks.returnedInstances.attached(target, found.id, found.token);
            syncWindowStatusBarInset(window, found);
            focusedDisplay = -1;
            result.putBoolean("success", true);
            result.putInt("bufferEdge",area==null?0:area.bufferEdge());
            if (imePolicy.phoneImeFailed(imeOnPhone)) result.putBoolean("phoneImeFailed", true);
            window.reusedTask = resumedTask >= 0;
            result.putBoolean("reusedTask",window.reusedTask);
            if (revealAtNanos[0] > 0L) result.putLong("frameAfterNanos", revealAtNanos[0]);
            result.putInt("displayId", id); result.putInt("taskId", found.id);
            result.putString("detail", "实时窗口 " + id + " · 任务 " + found.id
                    + (retriedLauncher ? " · 桌面入口重试成功" : ""));
            System.out.println("OPEN display="+id+" task="+found.id+" "+value);
        } catch (Exception | LinkageError e) {
            if (display != null){
                secureWindowWatcher.untrackDisplay(display.getDisplay().getDisplayId());
                // A failed launch may still have created a task. Hand it back behind the host
                // before releasing this newly-created display, using only its owned identity.
                if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                    try {
                        int id = display.getDisplay().getDisplayId();
                        LiveTaskHandoff.returnBehind(java.util.Collections.singletonMap(id, targetUser));
                    } catch (Exception | LinkageError cleanup) {
                        Log.w("WorkbenchLive", "Unable to hand off failed launch", cleanup);
                    }
                }
                display.release();
            }
            if(area!=null)area.close();
            if (surface != null) surface.release();
            Throwable cause=e; while(cause.getCause()!=null) cause=cause.getCause();
            String detail = cause.toString();
            result.putString("detail", detail);
            if (!result.containsKey("userMessage")) {
                result.putString("userMessage", LiveLaunchPolicy.userMessageForFailure(detail));
            }
            Log.e("WorkbenchLive", "Open failed", e);
            e.printStackTrace();
        } finally {
            // WorkbenchService serializes open/close/activation RPCs. Keep observing until the
            // launch has either published its window or finished cleanup (including app lock).
            if (watchingLaunch && !result.getBoolean("success")) unregisterIdleWindowWatchers();
        }
        return result;
    }

    private static int virtualDisplayFlagsForDevice() {
        // Do not set VIRTUAL_DISPLAY_FLAG_PRESENTATION: these displays host embedded
        // app windows rather than external presentations, and advertising presentation
        // causes SystemUI KeyguardDisplayManager to spawn secondary lockscreen clocks.
        int baseFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
        int flags = LiveDisplay.virtualDisplayFlags(DisplayManager.class, baseFlags);
        // On this ZUXOS build a public display leaves system window decorations
        // associated with a released display after the launcher reuses the task.
        if (LiveCanvasPolicy.lenovoY700Gen4OnApi36(Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT))
            flags &= ~DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;
        return flags;
    }

    private boolean isHostRoot(LiveTaskCompat.Root root, int taskId) {
        return root.displayId == 0 && root.topActivity != null
                && SpatialDisplayPolicy.matchesStage(
                        taskId, ownerUser, BuildConfig.APPLICATION_ID, root.id, root.userId, true,
                        root.topActivity.getPackageName(), root.topActivity.getClassName());
    }

    private boolean isVisibleHost(LiveTaskCompat.Root root, int taskId) {
        return root.topActivity != null && SpatialDisplayPolicy.matchesStage(
                taskId, ownerUser, BuildConfig.APPLICATION_ID, root.id, root.userId, root.visible,
                root.topActivity.getPackageName(), root.topActivity.getClassName())
                && (root.displayId == 0 || (!windows.containsKey(root.displayId)
                && StageExternalDisplay.authorized(context, root.displayId)));
    }

    private static WorkbenchService.CommandResult launchWithLauncherFlags(ComponentName launcher, int user,
            int display) {
        // MAIN + LAUNCHER, NEW_TASK | RESET_TASK_IF_NEEDED, with windowing left to the
        // owned display. Never start on the desktop or bring the host back to front.
        // The caller already waits for and verifies the root. Do not block the service
        // for another full -W timeout after the first launch attempt.
        return WorkbenchService.runWithTimeout(3,
                "/system/bin/am", "start", "--user", Integer.toString(user),
                "--display", Integer.toString(display), "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n", launcher.flattenToString(),
                "-f", "0x10200000");
    }

    private enum LaunchCompletion { SUBMITTED, WAITED }

    private LaunchCompletion launchOnDisplay(LiveTaskCompat tasks, ComponentName launcher,
            int user, int display, boolean additional) throws ReflectiveOperationException {
        WorkbenchService.CommandResult result = submitOnDisplay(tasks, launcher, user, display, additional);
        if (result == null) return LaunchCompletion.SUBMITTED;
        if (!result.ok()) throw new IllegalStateException(result.describe());
        return LaunchCompletion.WAITED;
    }

    // A direct OEM Binder submission has no am result and must not be dispatched a second time.
    private WorkbenchService.CommandResult submitOnDisplay(LiveTaskCompat tasks, ComponentName launcher,
            int user, int display, boolean additional) throws ReflectiveOperationException {
        CloneDirectLaunch.Target directRoute = CloneDirectLaunch.routeFor(
                Build.MANUFACTURER, Build.BRAND, ownerUser, user,
                () -> cloneApps.hasCloneOf(launcher.getPackageName()));
        if (directRoute != CloneDirectLaunch.Target.NONE) {
            if (CloneDirectLaunch.tryStart(() -> CloneDirectLaunch.submit(directRoute, tasks.manager(),
                    context.getPackageName(), launcher, user, display, additional))) {
                return null;
            }
            Log.w("WorkbenchLive", "OEM clone routing unavailable (" + directRoute + "), using am start");
        }
        return WorkbenchService.runWithTimeout(LiveLaunchPolicy.LAUNCH_TIMEOUT_SECONDS,
                "/system/bin/am", "start", "-W", "--user", Integer.toString(user),
                "--display", Integer.toString(display), "--windowingMode", "1", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n", launcher.flattenToString(),
                "-f", additional ? "0x18000000" : "0x10000000");
    }

    // Unlike am start -W, ZUI submission can return before the root is observable. Keep the
    // entire snapshot for handoff validation and do not hold the engine monitor while waiting.
    private static List<LiveTaskCompat.Root> restoredRoots(LaunchCompletion completion, LiveTaskCompat tasks,
            int display, int user, String packageName, java.util.Set<Integer> priorIds) throws Exception {
        boolean hasDelegate = LiveLaunchPolicy.hasLaunchDelegate(packageName);
        if (completion == LaunchCompletion.WAITED && !hasDelegate) return tasks.rootsOnDisplay(display);
        boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
        int maxAttempts = hasDelegate ? LiveLaunchPolicy.DELEGATE_TRAMPOLINE_SETTLE_POLLS : 4;
        List<LiveTaskCompat.Root> found = LiveLaunchPolicy.awaitRoot(
                new LiveLaunchPolicy.SettleBackend<List<LiveTaskCompat.Root>>() {
                    @Override public List<LiveTaskCompat.Root> pollOnce() throws Exception {
                        List<LiveTaskCompat.Root> roots = tasks.rootsOnDisplay(display);
                        for (LiveTaskCompat.Root task : roots) {
                            if (task.displayId == display && task.userId == user && task.baseActivity != null
                                    && (hasDelegate
                                            ? LiveLaunchPolicy.isAllowedLaunchDelegate(packageName, task.baseActivity.getPackageName())
                                            : packageName.equals(task.baseActivity.getPackageName()))
                                    && (!requireToken || task.token != null)
                                    && (priorIds == null || !priorIds.contains(task.id))) return roots;
                        }
                        return null;
                    }

                    @Override public void sleep(long millis) { SystemClock.sleep(millis); }
                }, maxAttempts, LiveLaunchPolicy.SETTLE_INTERVAL_MS);
        if (found != null) return found;
        return hasDelegate ? tasks.rootsOnDisplay(display) : java.util.Collections.emptyList();
    }

    private static WorkbenchService.CommandResult launchOnPhysicalDisplay(ComponentName launcher, int user) {
        return WorkbenchService.runWithTimeout(5,
                "/system/bin/am", "start", "--user", Integer.toString(user),
                "--display", "0", "--windowingMode", "1", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n", launcher.flattenToString(),
                "-f", "0x10000000");
    }

    private void bringHostToFront(int hostTask) {
        if (hostTask >= 0) {
            try {
                Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
                if (am != null) {
                    am.getClass().getMethod("moveTaskToFront", int.class, int.class, Bundle.class)
                            .invoke(am, hostTask, 0, null);
                    return;
                }
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "AM.moveTaskToFront failed hostTask=" + hostTask, error);
            }
        }
        WorkbenchService.runWithTimeout(5,
                "/system/bin/am", "start", "--user", Integer.toString(ownerUser),
                "--display", "0", "-n", BuildConfig.APPLICATION_ID + "/cn.paperfly.workbench.MainActivity");
    }

    private void reportAppLockResult(Bundle result) {
        synchronized (appLockWatchLock) {
            String unlockedId = appLockResult.forResume();
            if (unlockedId != null) result.putString("appLockUnlockedWindowId", unlockedId);
        }
    }

    private static List<AppLockPolicy.RootSnapshot> appLockSnapshots(List<LiveTaskCompat.Root> roots) {
        List<AppLockPolicy.RootSnapshot> snapshots = new ArrayList<>(roots.size());
        for (LiveTaskCompat.Root root : roots) {
            snapshots.add(new AppLockPolicy.RootSnapshot(
                    root.id,
                    root.displayId,
                    root.userId,
                    root.visible,
                    root.baseActivity == null ? null : root.baseActivity.getPackageName(),
                    root.baseActivity == null ? null : root.baseActivity.getClassName(),
                    root.topActivity == null ? null : root.topActivity.getPackageName(),
                    root.topActivity == null ? null : root.topActivity.getClassName()));
        }
        return snapshots;
    }

    private void cancelAppLockWatch() {
        synchronized (appLockWatchLock) {
            if (appLockWatchFuture != null) {
                appLockWatchFuture.cancel(false);
                appLockWatchFuture = null;
            }
            appLockResult.clear();
        }
    }

    private void startAppLockWatch(String windowId, String packageName, int targetUser, int hostTask) {
        cancelAppLockWatch();
        final long startMs = SystemClock.uptimeMillis();
        final boolean[] sawLock = { false };
        final int[] consecutiveHost = { 0 };
        final int[] consecutiveAway = { 0 };
        final java.util.concurrent.ScheduledFuture<?>[] holder = new java.util.concurrent.ScheduledFuture<?>[1];
        Runnable tick = () -> {
            long elapsed = SystemClock.uptimeMillis() - startMs;
            try {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                List<AppLockPolicy.RootSnapshot> snapshots = appLockSnapshots(tasks.rootsOnDisplay(0));
                boolean lockNow = AppLockPolicy.isAppLockVisibleOnPrimary(hostTask, snapshots);
                if (lockNow) {
                    sawLock[0] = true;
                    consecutiveHost[0] = 0;
                    consecutiveAway[0] = 0;
                } else {
                    boolean hostNow = false;
                    boolean targetNow = false;
                    for (AppLockPolicy.RootSnapshot s : snapshots) {
                        if (s.displayId != 0 || !s.visible) continue;
                        if (s.taskId == hostTask) hostNow = true;
                        if (s.userId == targetUser
                                && LiveLaunchPolicy.matchesRuntimePackage(packageName, s.basePackage)) targetNow = true;
                    }
                    if (!targetNow) {
                        if (hostNow) {
                            consecutiveHost[0]++;
                            consecutiveAway[0] = 0;
                        } else {
                            consecutiveAway[0]++;
                            consecutiveHost[0] = 0;
                        }
                    }
                }
                AppLockPolicy.WaitState state = AppLockPolicy.evaluateUnlockWait(
                        packageName, targetUser, hostTask, snapshots,
                        sawLock[0], consecutiveHost[0], consecutiveAway[0], elapsed);
                if (state == AppLockPolicy.WaitState.STILL_WAITING) return;
                synchronized (appLockWatchLock) {
                    if (appLockWatchFuture != holder[0]) return;
                    appLockWatchFuture.cancel(false);
                    appLockWatchFuture = null;
                    if (state == AppLockPolicy.WaitState.UNLOCKED) appLockResult.record(windowId);
                }
                if (state == AppLockPolicy.WaitState.UNLOCKED) {
                    Log.i("WorkbenchLive", "APP_LOCK_UNLOCKED pkg=" + packageName
                            + " user=" + targetUser + " window=" + windowId + " elapsedMs=" + elapsed);
                    bringHostToFront(hostTask);
                } else {
                    Log.i("WorkbenchLive", "APP_LOCK_WAIT_END state=" + state + " pkg=" + packageName
                            + " user=" + targetUser + " elapsedMs=" + elapsed);
                }
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "App-lock unlock watch error", error);
                if (elapsed >= AppLockPolicy.UNLOCK_TIMEOUT_MS) {
                    synchronized (appLockWatchLock) {
                        if (appLockWatchFuture == holder[0]) {
                            appLockWatchFuture.cancel(false);
                            appLockWatchFuture = null;
                        }
                    }
                }
            }
        };
        synchronized (appLockWatchLock) {
            holder[0] = recoveryScheduler.scheduleWithFixedDelay(
                    tick, AppLockPolicy.UNLOCK_POLL_INTERVAL_MS,
                    AppLockPolicy.UNLOCK_POLL_INTERVAL_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            appLockWatchFuture = holder[0];
        }
    }

    private static String describeMissingLaunch(String packageName, int targetUser, int targetDisplay,
                                                List<LiveTaskCompat.Root> beforeRoots,
                                                List<LiveTaskCompat.Root> afterRoots) {
        return LiveLaunchPolicy.describeMissingTask(
                packageName, targetUser, targetDisplay,
                launchRootSnapshots(beforeRoots), launchRootSnapshots(afterRoots));
    }

    private static List<LiveLaunchPolicy.RootSnapshot> launchRootSnapshots(List<LiveTaskCompat.Root> roots) {
        if (roots == null) return null;
        List<LiveLaunchPolicy.RootSnapshot> snapshots = new java.util.ArrayList<>(roots.size());
        for (LiveTaskCompat.Root root : roots) {
            snapshots.add(new LiveLaunchPolicy.RootSnapshot(
                    root.id,
                    root.displayId,
                    root.userId,
                    root.baseActivity == null ? null : root.baseActivity.getPackageName(),
                    root.topActivity == null ? null : root.topActivity.getPackageName(),
                    root.visible,
                    false));
        }
        return snapshots;
    }

    private Object windowManagerCached() {
        Object wm = cachedWindowManager;
        if (wm == null) {
            wm = windowManager();
            if (wm != null) cachedWindowManager = wm;
        }
        return wm;
    }

    static Object windowManager() {
        try {
            android.os.IBinder windowBinder = (android.os.IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "window");
            if (windowBinder == null) return null;
            return Class.forName("android.view.IWindowManager$Stub")
                    .getMethod("asInterface", android.os.IBinder.class).invoke(null, windowBinder);
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            Log.w("WorkbenchLive", "WindowManager service unavailable", unavailable);
            return null;
        }
    }

    // WorkbenchService serializes these transitions with opens, resizes and display release.
    void resetImePreference() {
        imeOnPhone = externalStage = false;
    }

    boolean canRequestExternalMode() { return stagePresented && externalStage; }

    boolean staleWindowIme(int id) {
        synchronized (this) {
            Window window = windows.get(id);
            if (!externalStage || !imeOnPhone || window == null || !canPresentInput(id) || !window.active
                    || window.imePolicy != LiveImePolicy.PHONE) return false;
        }
        return Boolean.TRUE.equals(LiveActivityLayout.readImeVisibility(windowManagerCached(), id));
    }

    int setImeRoute(boolean extended, boolean enabled) {
        if (extended) hibernateEpoch++;
        externalStage = extended;
        imeOnPhone = enabled;
        int result = 0;
        for (Window window : windows.values()) {
            Object wm = windowManagerCached();
            int id = window.displayId();
            LiveImePolicy route = window.imePolicy;
            // A ROM can accept the setter and silently retain its own policy, or reset it
            // after a display reconfiguration. Re-read only on a route request, never per tap.
            int actual = route == LiveImePolicy.SYSTEM || window.area != null ? -1 : readDisplayImePolicy(wm, id);
            route = route.observed(actual);
            if (route != window.imePolicy) {
                window.imePolicy = route;
                result |= LiveImePolicy.CHANGED;
            }
            result |= route.change(window.area != null, enabled, actual, next -> {
                if (!setDisplayImePolicy(wm, id, next.value)) return false;
                window.imePolicy = next;
                if (window.phoneImeTracker != null) window.phoneImeTracker.reset();
                return true;
            });
            if (window.imePolicy.systemManaged(enabled)) result |= LiveImePolicy.SYSTEM_MANAGED;
        }
        return result;
    }

    private static int readDisplayImePolicy(Object wm, int displayId) {
        if (wm == null || PlatformCapabilities.usesLegacyImeBooleanPolicy(Build.VERSION.SDK_INT)) return -1;
        try {
            return (int) wm.getClass().getMethod("getDisplayImePolicy", int.class).invoke(wm, displayId);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return -1;
        }
    }

    private static boolean setDisplayImePolicy(Object wm, int displayId, int policy) {
        if (wm == null) return false;
        try {
            if (PlatformCapabilities.usesLegacyImeBooleanPolicy(Build.VERSION.SDK_INT)) {
                wm.getClass().getMethod("setShouldShowIme", int.class, boolean.class)
                        .invoke(wm, displayId, policy == LiveImePolicy.LOCAL.value);
            } else {
                wm.getClass().getMethod("setDisplayImePolicy", int.class, int.class).invoke(wm, displayId, policy);
                int applied = readDisplayImePolicy(wm, displayId);
                if (applied >= 0 && applied != policy) return false;
            }
            return true;
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            Log.w("WorkbenchLive", "Display IME policy unavailable display=" + displayId + " policy=" + policy, unavailable);
            return false;
        }
    }

    Bundle activityLayout(int id, boolean afterTap, long tapElapsedMs, long tapWallMs) {
        final String packageName;
        final int user, width, height, density, imeDisplayId, windowCount, probeFocusGeneration;
        final boolean displaySecure, focusedAtProbeStart, checkPhoneIme;
        final long probeEpoch;
        final Window snapshotWindow;
        synchronized (this) {
            Window window = windows.get(id);
            if (window == null || !stagePresented || !window.active || !window.surfaceAttached || window.restorePending)
                return new Bundle();
            snapshotWindow = window;
            packageName = windowTaskPackage(window);
            user = window.user;
            width = window.width;
            height = window.height;
            density = window.density;
            imeDisplayId = window.imePolicy.layoutDisplay(id, externalStage);
            windowCount = windows.size();
            displaySecure = window.displaySecure;
            focusedAtProbeStart = focusedDisplay == id;
            checkPhoneIme = afterTap && PhoneImeRecovery.supported(Build.VERSION.SDK_INT)
                    && externalStage && imeOnPhone && window.imePolicy == LiveImePolicy.PHONE;
            probeFocusGeneration = focusGeneration;
            probeEpoch = handoffEpoch;
        }
        if (packageName == null) return new Bundle();
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> onDisplay = tasks.rootsOnDisplay(id);
            if (windowCount > 1 && hasForeignRoot(snapshotWindow, packageName, onDisplay)) {
                Bundle handoff = handoffCrossAppLaunch(id, snapshotWindow, packageName, onDisplay, tasks, null, probeEpoch);
                if (handoff != null) return handoff;
            }
            LiveTaskCompat.Root visible = null;
            for (LiveTaskCompat.Root task : onDisplay) {
                if (task.displayId != id || !task.visible) continue;
                // Another task can render in the margins, so only trust a single owned root.
                if (visible != null || task.userId != user) return new Bundle();
                visible = task;
            }
            if (visible == null || visible.baseActivity == null || visible.topActivity == null)
                return new Bundle();
            // A receiver can legitimately stay above the caller. Keep display-local input
            // and protection reporting, without attributing its component or layout to the caller.
            boolean ownedBase = packageName.equals(visible.baseActivity.getPackageName());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !visible.focused) {
                synchronized (this) {
                    if (LiveFocusPolicy.shouldInvalidateStaleFocus(
                            focusedAtProbeStart, probeFocusGeneration, focusGeneration,
                            focusedDisplay, id, windows.get(id) == snapshotWindow)) {
                        focusedDisplay = -1;
                        focusGeneration++;
                    }
                }
            }
            boolean sameTopPackage = ownedBase && packageName.equals(visible.topActivity.getPackageName());
            Bundle result = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sameTopPackage)
                    ? LiveActivityLayout.read(visible.taskInfo(), visible.topActivity,
                            width, height, density)
                    : new Bundle();
            if (sameTopPackage && visible.focused && focusedAtProbeStart) {
                synchronized (this) {
                    if (externalStage && windows.get(id) == snapshotWindow && focusedDisplay == id
                            && focusGeneration == probeFocusGeneration) result.putBoolean("inputFocusConfirmed", true);
                }
            }
            if (ownedBase) reportRequestedOrientation(result, snapshotWindow, visible, sameTopPackage);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Object wm = cachedWindowManager;
                if (wm == null) {
                    wm = windowManager();
                    if (wm != null) cachedWindowManager = wm;
                }
                LiveActivityLayout.reportImeVisibility(result, wm, imeDisplayId);
            }
            reportSecureWindow(result, id, displaySecure, ownedBase ? visible.topActivity : null);
            boolean imeKnown = result.containsKey("imeVisible");
            boolean imeVisible = result.getBoolean("imeVisible", false);
            if (checkPhoneIme && sameTopPackage && visible.focused && focusedAtProbeStart && externalStage
                    && imeOnPhone && snapshotWindow.imePolicy == LiveImePolicy.PHONE
                    && !displaySecure && imeKnown
                    && result.getInt("secureWindowKind", -1) == SecureWindowPolicy.KIND_NONE) {
                PhoneImeRecovery.Snapshot snapshot = LivePhoneImeRecovery.read(id, user, packageName);
                long nowElapsed = SystemClock.elapsedRealtime();
                long nowWall = System.currentTimeMillis();
                synchronized (this) {
                    if (windows.get(id) == snapshotWindow && canPresentInput(id) && snapshotWindow.active
                            && focusGeneration == probeFocusGeneration && focusedDisplay == id
                            && externalStage && imeOnPhone && snapshotWindow.imePolicy == LiveImePolicy.PHONE) {
                        if (snapshotWindow.phoneImeTracker == null)
                            snapshotWindow.phoneImeTracker = new PhoneImeRecovery.TrackerState();
                        if (!imeVisible) {
                            if (snapshotWindow.phoneImeTracker.observe(
                                    snapshot, tapElapsedMs, tapWallMs, nowElapsed, nowWall))
                                result.putBoolean("showPhoneIme", true);
                            else if (PhoneImeRecovery.mayRecheck(snapshot, tapElapsedMs, tapWallMs, nowElapsed, nowWall))
                                result.putBoolean("recheckPhoneIme", true);
                        } else if (snapshotWindow.phoneImeTracker.observeHide(
                                snapshot, tapElapsedMs, tapWallMs, nowElapsed, nowWall)) {
                            result.putBoolean("hidePhoneIme", true);
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sameTopPackage
                    && isRestorablePictureInPicture(snapshotWindow, visible, onDisplay.size()))
                result.putBoolean("restorePictureInPicture", true);
            return result;
        } catch (Exception | LinkageError unavailable) {
            return new Bundle();
        }
    }

    // PiP on a private display may have no SystemUI controls. Never expand a phone-side PiP
    // or a separate task created over another application, even if its package happens to match.
    private boolean isRestorablePictureInPicture(Window window, LiveTaskCompat.Root root, int rootCount) {
        try {
            int mode = root.windowingMode();
            if (mode != LiveLaunchPolicy.WINDOWING_MODE_PINNED) return false;
            synchronized (this) {
                if (windows.get(root.displayId) != window || !window.active || !canPresentInput(root.displayId)) return false;
                String taskPkg = windowTaskPackage(window);
                return taskPkg != null && root.baseActivity != null && root.topActivity != null
                        && taskPkg.equals(root.baseActivity.getPackageName())
                        && taskPkg.equals(root.topActivity.getPackageName())
                        && LiveLaunchPolicy.canRestorePictureInPicture(mode, root.activityType(), rootCount,
                                root.visible, window.displayId(), window.user, window.taskId, window.taskToken,
                                root.displayId, root.userId, root.id, root.token);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    synchronized boolean restorePictureInPicture(int id, String windowId) {
        Window window = windows.get(id);
        if (id <= 0 || window == null || windowId == null || !windowId.equals(window.windowId)
                || !canPresentInput(id) || !window.active || window.physicalHandoffInProgress) return false;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            LiveTaskTransaction transactions = new LiveTaskTransaction();
            List<LiveTaskCompat.Root> roots = tasks.rootsOnDisplay(id);
            if (roots.size() != 1 || !isRestorablePictureInPicture(window, roots.get(0), roots.size())) return false;
            if (!transactions.exitPictureInPicture(window.taskToken, true)) return false;
            List<LiveTaskCompat.Root> after = tasks.rootsOnDisplay(id);
            LiveTaskCompat.Root restored = after.size() == 1 ? ownedRoot(window, after, true) : null;
            return restored != null && restored.visible && restored.windowingMode() == LiveLaunchPolicy.WINDOWING_MODE_FULLSCREEN;
        } catch (Exception | LinkageError unavailable) {
            Log.w("WorkbenchLive", "Unable to restore PiP on display=" + id, unavailable);
            return false;
        }
    }

    private void reportSecureWindow(Bundle result, int id, boolean displaySecure, ComponentName topActivity) {
        if (displaySecure) {
            result.putInt("secureWindowKind", SecureWindowPolicy.KIND_NONE);
            return;
        }
        int kind = secureWindowWatcher.protectionKind(id);
        if (kind != SecureWindowPolicy.KIND_NONE || secureWindowWatcher.isActive()) {
            result.putInt("secureWindowKind", kind);
            if (kind != SecureWindowPolicy.KIND_NONE && topActivity != null && !result.containsKey("component")) {
                result.putString("component", topActivity.flattenToShortString());
            }
        }
    }

    private void reportRequestedOrientation(Bundle result, Window snapshotWindow,
                                            LiveTaskCompat.Root visible, boolean sameTopPackage) {
        String topComponent = visible.topActivity.flattenToShortString();
        int manifestOrientation = result.containsKey("manifestOrientation")
                ? result.getInt("manifestOrientation", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
                : LiveActivityLayout.readManifestOrientation(visible.taskInfo());
        LiveTaskOrientationWatcher.Record dynamic = orientationWatcher.latest(visible.id);
        int effectiveOrientation;
        synchronized (snapshotWindow.orientationTracker) {
            effectiveOrientation = snapshotWindow.orientationTracker.observe(
                    topComponent,
                    sameTopPackage,
                    manifestOrientation,
                    dynamic != null,
                    dynamic != null ? dynamic.orientation : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                    dynamic != null ? dynamic.sequence : 0L,
                    dynamic != null && dynamic.fromTaskLevel);
        }
        // The full layout report can be unavailable (notably before API 31).
        if (sameTopPackage && !result.containsKey("component")) result.putString("component", topComponent);
        result.putInt("requestedOrientation", effectiveOrientation);
    }

    private static boolean hasForeignRoot(Window source, String sourcePackage,
                                          List<LiveTaskCompat.Root> onDisplay) {
        for (LiveTaskCompat.Root task : onDisplay) {
            if (task.displayId != source.displayId() || task.baseActivity == null) continue;
            if (task.id == source.taskId) continue;
            if (task.userId == source.user && sourcePackage.equals(task.baseActivity.getPackageName())) continue;
            return true;
        }
        return false;
    }

    // Don't scan all displays again on every keyboard probe while a receiver stays
    // with the caller. Only a tracked task or a possible launcher replacement can move.
    private static boolean hasReturnCandidate(int sourceDisplayId, List<LiveTaskCompat.Root> roots,
                                              List<CrossAppLaunchPolicy.WindowSnapshot> windows) {
        for (LiveTaskCompat.Root root : roots) {
            if (root.displayId != sourceDisplayId || root.baseActivity == null) continue;
            for (CrossAppLaunchPolicy.WindowSnapshot window : windows) {
                if (window.displayId == sourceDisplayId || window.userId != root.userId
                        || !window.packageName.equals(root.baseActivity.getPackageName())) continue;
                if (window.taskId == root.id || (root.baseActivity.getClassName().equals(window.entryClass)
                        && (LiveActivityLayout.isLauncherTask(root.taskInfo()) || LiveActivityLayout.soleActivity(root)))) return true;
            }
        }
        return false;
    }

    private Bundle handoffCrossAppLaunch(int sourceDisplayId, Window snapshotWindow,
                                         String sourcePackage, List<LiveTaskCompat.Root> onDisplay,
                                         LiveTaskCompat tasks, ExternalTaskActivationPolicy.Decision expected,
                                         long expectedEpoch) throws Exception {
        synchronized (handoffLock) {
            final List<CrossAppLaunchPolicy.WindowSnapshot> windowSnapshots;
            synchronized (this) {
                Window current = windows.get(sourceDisplayId);
                if (current != snapshotWindow || !stagePresented || !current.active
                        || backgroundHandoffInFlight || handoffEpoch != expectedEpoch
                        || !current.availableForTaskReturn() || windows.size() <= 1
                        || !hasForeignRoot(current, sourcePackage, onDisplay)) {
                    return null;
                }
                windowSnapshots = snapshotWindows();
            }
            if (!hasReturnCandidate(sourceDisplayId, onDisplay, windowSnapshots)) return null;
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            List<LiveTaskCompat.Root> allRoots = tasks.roots();
            CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(
                    sourceDisplayId, windowSnapshots, snapshotRoots(allRoots, true), requireToken);
            if (plan == null || (expected != null && !expected.matchesHandoff(plan))
                    || allRoots.stream().noneMatch(root -> isVisibleHost(root, host))) return null;
            CrossAppLaunchPolicy.WindowSnapshot destination =
                    CrossAppLaunchPolicy.findWindowByDisplay(windowSnapshots, plan.targetDisplayId);
            final Window target;
            final ComponentName targetComponent;
            final LiveCanvasArea targetArea;
            final int targetUser;
            final boolean needsRestoreFocus;
            synchronized (this) {
                target = windows.get(plan.targetDisplayId);
                if (!canReturnTask(sourceDisplayId, snapshotWindow, target, destination, expected, expectedEpoch))
                    return null;
                targetComponent = windowTaskComponent(target);
                if (targetComponent == null) return null;
                targetArea = target.area;
                targetUser = target.user;
                needsRestoreFocus = !plan.targetWasPaused && !target.inputTokens.isEmpty();
            }
            boolean keepVisible = !plan.targetWasPaused && targetArea == null
                    && requireToken && !LiveCanvasPolicy.lenovoY700Gen4OnApi36(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)
                    && !LiveCanvasPolicy.needsTaskRevealTransition(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT);
            // A static replacement can publish its only frame during the move.
            long moveStarted = System.nanoTime();
            boolean moved;
            if (keepVisible) {
                moved = recentTasks.returnVisibleTask(tasks, targetComponent, plan.taskId, plan.taskToken,
                        plan.sourceDisplayId, plan.targetDisplayId, targetUser, plan.requireSoleEntry);
            } else {
                moved = recentTasks.returnToEmptyDisplay(targetComponent, plan, targetArea, targetUser);
            }
            if (!moved) return null;
            LiveTaskCompat.Root arrivedRoot = null;
            List<LiveTaskCompat.Root> targetRoots = tasks.rootsOnDisplay(plan.targetDisplayId);
            for (LiveTaskCompat.Root root : targetRoots) {
                if (root.id == plan.taskId && root.displayId == plan.targetDisplayId
                        && root.userId == targetUser
                        && root.baseActivity != null
                        && targetComponent.getPackageName().equals(root.baseActivity.getPackageName())
                        && (!requireToken || (plan.taskToken != null && plan.taskToken.equals(root.token)))) {
                    arrivedRoot = root;
                    break;
                }
            }
            if (arrivedRoot == null || handoffEpoch != expectedEpoch) return null;
            if (needsRestoreFocus && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)
                    && plan.taskToken != null) {
                try { recentTasks.restoreFocusability(plan.taskToken); }
                catch (Exception | LinkageError ignored) {}
            }
            final String targetWindowId;
            final boolean resumedFromPause;
            LiveTaskCompat.Root tracked;
            synchronized (this) {
                if (!canReturnTask(sourceDisplayId, snapshotWindow, target, destination, expected, expectedEpoch))
                    return null;
                tracked = selectHandoffRoot(ownedRoot(target, targetRoots, true), arrivedRoot);
                if (tracked != null) rememberTask(target, tracked);
                // Match changeActive: wake the destination before its reveal transition.
                if (power != null) power.focus(plan.targetDisplayId);
                boolean paused = !target.active;
                if (paused) {
                    LiveWindowActivity.Result resumed = LiveWindowActivity.resumeAfterHandoff(
                            target, arrivedRoot.token,
                            new LiveTaskVisibility(null, targetRoots));
                    if (!resumed.success) Log.w("WorkbenchLive", "Cross-app resume failed: " + resumed.detail);
                }
                // If the relay vanished mid-transaction and compensation failed, leave
                // the rail paused so host selection retries with a fresh root snapshot.
                resumedFromPause = (paused || plan.targetWasPaused) && target.active;
                if (focusedDisplay == sourceDisplayId || focusedDisplay == plan.targetDisplayId) {
                    focusedDisplay = -1;
                    focusGeneration++;
                }
                targetWindowId = target.windowId;
            }
            syncWindowStatusBarInset(target, tracked);
            Bundle result = new Bundle();
            result.putBoolean("handoff", true);
            result.putString("handoffWindowId", targetWindowId);
            result.putInt("handoffDisplayId", plan.targetDisplayId);
            result.putBoolean("handoffResumed", resumedFromPause);
            result.putBoolean("handoffReplaced", plan.requireSoleEntry);
            result.putLong("handoffFrameAfterNanos", plan.requireSoleEntry ? moveStarted : System.nanoTime());
            Log.i("WorkbenchLive", "CROSS_APP_HANDOFF from=" + sourceDisplayId
                    + " to=" + plan.targetDisplayId + " window=" + targetWindowId
                    + " task=" + plan.taskId + " resumed=" + resumedFromPause + " visible=" + keepVisible);
            return result;
        }
    }

    // A same-package relay may finish immediately. Prefer the verified resident root,
    // falling back to the verified arrival when no resident can be identified.
    static LiveTaskCompat.Root selectHandoffRoot(LiveTaskCompat.Root owned, LiveTaskCompat.Root arrived) {
        return owned != null ? owned : arrived;
    }

    private void reclaimDisplacedTasksBeforeResume(int[] displayIds) {
        if (displayIds == null || displayIds.length == 0 || !stagePresented) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            List<CrossAppLaunchPolicy.WindowSnapshot> windowSnapshots = null;
            List<CrossAppLaunchPolicy.RootSnapshot> rootSnapshots = null;
            for (int displayId : displayIds) {
                Window window = windows.get(displayId);
                if (window == null || !window.surfaceAttached || window.restorePending) continue;
                if (!tasks.rootsOnDisplay(displayId).isEmpty()) continue;
                if (windowSnapshots == null) {
                    windowSnapshots = snapshotWindows();
                    rootSnapshots = snapshotRoots(tasks.roots(), true);
                }
                CrossAppLaunchPolicy.WindowSnapshot targetSnapshot = snapshotWindow(window);
                if (targetSnapshot == null) continue;
                boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
                CrossAppLaunchPolicy.RootSnapshot displaced = CrossAppLaunchPolicy.findDisplacedTask(
                        targetSnapshot, windowSnapshots, rootSnapshots, requireToken);
                if (displaced == null) continue;
                ComponentName component = windowTaskComponent(window);
                if (component == null) continue;
                boolean moved = displaced.displayId == 0
                        ? recentTasks.moveHiddenTaskToEmptyOwnedDisplay(component, displaced.taskId, displaced.token,
                                0, displayId, window.area, window.user)
                        : recentTasks.returnToEmptyDisplay(component, new CrossAppLaunchPolicy.HandoffPlan(targetSnapshot, displaced), window.area, window.user);
                if (!moved) continue;
                LiveTaskCompat.Root arrivedRoot = null;
                for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(displayId)) {
                    if (root.id == displaced.taskId && root.displayId == displayId
                            && root.userId == window.user
                            && root.baseActivity != null
                            && component.getPackageName().equals(root.baseActivity.getPackageName())
                            && (!requireToken || (displaced.token != null && displaced.token.equals(root.token)))) {
                        rememberTask(window, root);
                        arrivedRoot = root;
                        break;
                    }
                }
                if (arrivedRoot == null) continue;
                syncWindowStatusBarInset(window, arrivedRoot);
                if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT) && displaced.token != null) {
                    try { recentTasks.restoreFocusability(displaced.token); }
                    catch (Exception | LinkageError ignored) {}
                }
                Log.i("WorkbenchLive", "RECLAIM_DISPLACED_ON_RESUME from=" + displaced.displayId
                        + " to=" + displayId + " window=" + window.windowId + " task=" + displaced.taskId);
                rootSnapshots = snapshotRoots(tasks.roots(), true);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to reclaim displaced task before resume", error);
        }
    }

    private List<CrossAppLaunchPolicy.WindowSnapshot> snapshotWindows() {
        List<CrossAppLaunchPolicy.WindowSnapshot> result = new ArrayList<>(windows.size());
        for (Window window : windows.values()) {
            CrossAppLaunchPolicy.WindowSnapshot snapshot = snapshotWindow(window);
            if (snapshot != null) result.add(snapshot);
        }
        return result;
    }

    // Called under the engine lock both before and after moving a displaced task.
    private boolean canReturnTask(int displayId, Window source, Window target,
                                  CrossAppLaunchPolicy.WindowSnapshot destination,
                                  ExternalTaskActivationPolicy.Decision expected, long epoch) {
        return handoffEpoch == epoch && stagePresented && !backgroundHandoffInFlight
                && windows.get(displayId) == source && source.active && source.availableForTaskReturn()
                && destination != null && target != null && windows.get(destination.displayId) == target
                && destination.windowId.equals(target.windowId) && target.availableForTaskReturn()
                && destination.userId == target.user && destination.active == target.active
                && destination.taskId == target.taskId && Objects.equals(destination.taskToken, target.taskToken)
                && CrossAppLaunchPolicy.canReturnFromSource(displayId, focusedDisplay, expected != null);
    }

    private static CrossAppLaunchPolicy.WindowSnapshot snapshotWindow(Window window) {
        if (window == null) return null;
        ComponentName component = ComponentName.unflattenFromString(window.component);
        if (component == null) return null;
        String taskPkg = windowTaskPackage(window);
        if (taskPkg == null) return null;
        boolean delegated = !taskPkg.equals(component.getPackageName());
        return new CrossAppLaunchPolicy.WindowSnapshot(
                window.windowId, window.displayId(), taskPkg,
                window.user, window.taskId, window.taskToken, window.active, window.additionalTarget != null,
                delegated ? null : component.getClassName());
    }

    private static List<CrossAppLaunchPolicy.RootSnapshot> snapshotRoots(List<LiveTaskCompat.Root> roots) {
        return snapshotRoots(roots, false);
    }

    private static List<CrossAppLaunchPolicy.RootSnapshot> snapshotRoots(
            List<LiveTaskCompat.Root> roots, boolean checkLauncher) {
        List<CrossAppLaunchPolicy.RootSnapshot> result = new ArrayList<>(roots.size());
        for (LiveTaskCompat.Root root : roots) {
            boolean isolated = false;
            try {
                isolated = CrossAppLaunchPolicy.isIsolatedOnDisplay(root.id, root.displayId, root.displayId,
                        root.userId, root.userId, root.activityType(), root.windowingMode(), root.children());
            } catch (ReflectiveOperationException ignored) {}
            result.add(new CrossAppLaunchPolicy.RootSnapshot(
                    root.id, root.displayId, root.userId, root.visible,
                    root.baseActivity == null ? null : root.baseActivity.getPackageName(),
                    root.topActivity == null ? null : root.topActivity.getPackageName(),
                    root.token, isolated, checkLauncher && isolated && root.displayId > 0 && root.visible
                            && root.baseActivity != null && LiveActivityLayout.isLauncherTask(root.taskInfo())
                            ? root.baseActivity.getClassName() : null,
                    checkLauncher && isolated && root.displayId > 0 && LiveActivityLayout.soleActivity(root)
                            ? root.baseActivity.getClassName() : null));
        }
        return result;
    }

    private long lastUnsupportedSourceLogAt;

    private static boolean hasStylusPointer(MotionEvent event, int pointerCount) {
        int source = event.getSource();
        for (int i = 0; i < pointerCount; i++) {
            if (StylusInputPolicy.isStylusPointer(event.getToolType(i), source)) return true;
        }
        return false;
    }

    synchronized boolean touch(int id, MotionEvent event) {
        return touch(id, event, null);
    }

    synchronized boolean touch(int id, MotionEvent event, LiveFocusPolicy.ImeHandoff handoff) {
        if (event == null) return false;
        Window window = windows.get(id);
        if (window == null) {
            touchTracker.forget(id);
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_OUTSIDE) return false;
        boolean activePresentable = canPresentInput(id) && window.active;
        int pointerCount = event.getPointerCount();
        boolean incomingStylus = false;
        if (activePresentable) {
            if (pointerCount <= 0 || pointerCount > LiveTouchTracker.MAX_POINTERS) return false;
            int source = event.getSource();
            if (source == 0) {
                source = InputDevice.SOURCE_TOUCHSCREEN;
                event.setSource(source);
            }
            if (!InputPolicy.allowedPointerSource(source)) {
                long now = SystemClock.uptimeMillis();
                if (now - lastUnsupportedSourceLogAt >= 2000L) {
                    lastUnsupportedSourceLogAt = now;
                    Log.w("WorkbenchLive", "Dropped unsupported pointer source=0x" + Integer.toHexString(source)
                            + " action=" + action + " display=" + id);
                }
                return false;
            }
            int normalizedSource = InputPolicy.normalizedPointerSource(source);
            if (normalizedSource != source) {
                event.setSource(normalizedSource);
            }
            if (action != MotionEvent.ACTION_HOVER_MOVE && action != MotionEvent.ACTION_HOVER_ENTER
                    && action != MotionEvent.ACTION_HOVER_EXIT) {
                incomingStylus = hasStylusPointer(event, pointerCount);
                if (touchTracker.ignoresTouch(id, incomingStylus, action, event.getEventTime())) return false;
            }
        }
        LiveTouchTracker.Action decision = touchTracker.decide(
                id, action, activePresentable, pointerCount,
                action == MotionEvent.ACTION_CANCEL ? event::getPointerId : null);
        if (decision == LiveTouchTracker.Action.IGNORE) return false;
        try {
            if (decision == LiveTouchTracker.Action.SYNTHESIZE_CANCEL_ONLY) {
                touchTracker.cancelActive(id, spec -> injectSynthesizedCancel(id, spec));
                return false;
            }
            if (decision == LiveTouchTracker.Action.SYNTHESIZE_CANCEL_THEN_INJECT) {
                // Keep tracked state if cancel is rejected; still probing DOWN avoids permanent
                // self-deadlock if InputDispatcher already cleared its state, while a genuinely
                // stuck pointer will also reject DOWN and preserve tracker state for retry.
                touchTracker.cancelActive(id, spec -> injectSynthesizedCancel(id, spec));
            }
            boolean implicitFocus = false;
            if (action == MotionEvent.ACTION_DOWN) {
                window.recordSelfMutation(SystemClock.uptimeMillis());
                if (focusedDisplay != id) {
                    implicitFocus = true;
                    focus(id, handoff);
                }
            }
            if (inject(id, event)) {
                if (implicitFocus && handoff != null && handoff.pending()) {
                    if (LiveFocusPolicy.ImeHandoff.isSupportedPointer(
                            pointerCount, event.getToolType(0), event.getButtonState())) {
                        handoff.rememberMouse(event.getToolType(0), event.getDeviceId());
                        handoff.recordImplicitDown(
                                id, event.getDownTime(), event.getX(), event.getY(), SystemClock.uptimeMillis());
                    } else {
                        handoff.clear();
                    }
                }
                if (LiveTouchTracker.isTrackedTransition(action)) {
                    touchTracker.recordInjected(id, action, motionEventReader(event));
                }
                // Hover, scroll and buttons must not prolong a missing pen UP.
                if (incomingStylus && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_DOWN
                        || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP)) {
                    touchTracker.noteStylusActivity(id, event.getEventTime());
                }
                if (action == MotionEvent.ACTION_DOWN) schedulePowerInputRefresh(window, id);
                return true;
            }
        } catch (Exception e) { Log.e("WorkbenchLive", "Touch failed", e); }
        return false;
    }
    boolean canCheckKeyboardVisibility() {
        return LiveActivityLayout.readImeVisibility(windowManagerCached(), 0) != null;
    }

    // Only the opt-in path runs this code. The original app remains the keyboard and Back target.
    synchronized boolean linkedTouch(int id, int peer, int slop, boolean scroll, boolean tapCandidate,
                                  MotionEvent event, LiveFocusPolicy.ImeHandoff handoff) {
        if (scrollMirror == null) scrollMirror = new LiveScrollMirror(new LiveScrollMirror.Output() {
            private final java.util.function.IntFunction<Boolean> keyboardVisible =
                    display -> LiveActivityLayout.readImeVisibility(windowManagerCached(), display);

            public boolean keyboardsHidden(int source, int peer) {
                return SyncScrollPolicy.keyboardsHidden(source, peer, keyboardVisible);
            }
            public boolean send(int display, MotionEvent mirror) throws Exception {
                int action = mirror.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN ? touchTracker.hasActivePointers(display)
                        : !touchTracker.ownsSingleTouch(display, mirror.getDownTime())) return false;
                if (!inject(display, mirror)) return false;
                if (LiveTouchTracker.isTrackedTransition(action)) {
                    touchTracker.recordInjected(display, action, motionEventReader(mirror));
                }
                return true;
            }
            public void cancel(int display, long downTime) {
                if (touchTracker.ownsSingleTouch(display, downTime)) cancelTrackedTouch(display);
            }
            public void finish(int source, int peer) { restoreScrollFocus(source, peer); }
        });
        boolean down = event.getActionMasked() == MotionEvent.ACTION_DOWN;
        if (down || !scrollMirror.matches(id, peer)) scrollMirror.cancel();
        boolean delivered = touch(id, event, handoff);
        Window from = windows.get(id), to = windows.get(peer);
        if (!delivered || id <= 0 || peer <= 0 || peer == id || focusedDisplay != id
                || from == null || to == null || !from.active || !to.active || from.user != to.user
                || !canPresentInput(id) || !canPresentInput(peer)) {
            // A source injection failure can occur after the peer accepted DOWN.
            // End that stream and repair only a still-owned focus handoff.
            scrollMirror.finish(false);
            return false;
        }
        if (down) {
            if (!touchTracker.hasActivePointers(peer)) {
                scrollMirror.begin(id, peer, event, from.width, from.height, to.width, to.height,
                        slop, from.density, to.density, scroll, tapCandidate);
            }
        } else if (scrollMirror.matches(id, peer)) {
            try {
                scrollMirror.accept(event, tapCandidate);
            } catch (Exception error) {
                scrollMirror.finish(false);
                Log.w("WorkbenchLive", "Linked scroll interrupted", error);
            }
        }
        return scrollMirror.pendingTap();
    }

    synchronized boolean commitLinkedTap(int source, int peer) {
        if (scrollMirror == null || !scrollMirror.matches(source, peer) || !scrollMirror.pendingTap()) return false;
        if (focusedDisplay != source || !canPresentInput(source) || !canPresentInput(peer)
                || !windows.get(source).active || !windows.get(peer).active
                || windows.get(source).user != windows.get(peer).user) {
            scrollMirror.cancel();
            return false;
        }
        try {
            return scrollMirror.commitTap(SystemClock.uptimeMillis());
        } catch (Exception error) {
            scrollMirror.finish(false);
            Log.w("WorkbenchLive", "Linked tap interrupted", error);
            return false;
        }
    }

    // Android may implicitly focus the peer on its DOWN even though we never requested it.
    // Only repair that particular handoff, once per gesture. Don't reclaim focus from a dialog,
    // another app or a new selection, or start recovery of a task which has just exited.
    synchronized void restoreScrollFocus(int source, int peer) {
        if (focusedDisplay != source || !canPresentInput(source) || !canPresentInput(peer)) return;
        Window from = windows.get(source), to = windows.get(peer);
        if (!from.active || !to.active || from.user != to.user) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            LiveTaskCompat.Root actual = tasks.focusedRoot();
            if (actual != null && actual.displayId == source && actual.userId == from.user) return;
            focusedDisplay = -1;
            focusGeneration++;
            if (actual == null || actual.displayId != peer || actual.userId != to.user
                    || !hasVisibleTaskOnDisplay(tasks, source) || !isHostVisible(tasks)) return;
            tasks.focusDisplay(source, host, from.user);
            LiveTaskCompat.Root restored = tasks.focusedRoot();
            if (restored != null && restored.displayId == source && restored.userId == from.user) {
                focusedDisplay = source;
                focusGeneration++;
                if (restored.token != null) from.inputTokens.add(restored.token);
            }
        } catch (Exception error) {
            focusedDisplay = -1;
            focusGeneration++;
            Log.w("WorkbenchLive", "Unable to restore scroll focus", error);
        }
    }

    private boolean injectSynthesizedCancel(int id, LiveTouchTracker.CancelSpec spec) throws Exception {
        MotionEvent cancel = obtainTrackedCancel(spec);
        try {
            boolean accepted = inject(id, cancel);
            if (!accepted) {
                Log.w("WorkbenchLive", "Synthesized touch cancel rejected display=" + id + " count=" + spec.count);
            }
            return accepted;
        } finally {
            cancel.recycle();
        }
    }
    private void cancelActiveTouches(int id) {
        if (scrollMirror != null && scrollMirror.involves(id)) scrollMirror.cancel();
        cancelTrackedTouch(id);
    }
    private void cancelTrackedTouch(int id) {
        try {
            touchTracker.cancelActive(id, spec -> injectSynthesizedCancel(id, spec));
        } catch (Exception error) {
            Log.w("WorkbenchLive", "Synthesized touch cancel failed display=" + id, error);
        }
    }
    private static LiveTouchTracker.EventReader motionEventReader(MotionEvent event) {
        return new LiveTouchTracker.EventReader() {
            @Override public int pointerCount() { return event.getPointerCount(); }
            @Override public int actionIndex() { return event.getActionIndex(); }
            @Override public long downTime() { return event.getDownTime(); }
            @Override public int source() { return event.getSource(); }
            @Override public int metaState() { return event.getMetaState(); }
            @Override public int buttonState() { return event.getButtonState(); }
            @Override public int pointerId(int index) { return event.getPointerId(index); }
            @Override public float x(int index) { return event.getX(index); }
            @Override public float y(int index) { return event.getY(index); }
            @Override public int toolType(int index) { return event.getToolType(index); }
        };
    }
    private static MotionEvent obtainTrackedCancel(LiveTouchTracker.CancelSpec spec) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[spec.count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[spec.count];
        for (int i = 0; i < spec.count; i++) {
            MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
            p.id = spec.pointerIds[i];
            p.toolType = spec.toolTypes[i];
            props[i] = p;
            MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
            c.x = spec.xs[i];
            c.y = spec.ys[i];
            c.pressure = 1f;
            c.size = 1f;
            coords[i] = c;
        }
        long downTime = LiveTouchTracker.rebuiltCancelDownTime(spec.downTime);
        return MotionEvent.obtain(downTime, Math.max(downTime, SystemClock.uptimeMillis()), MotionEvent.ACTION_CANCEL,
                spec.count, props, coords, spec.metaState, spec.buttonState,
                1f, 1f, 0, 0, spec.source, 0);
    }
    synchronized void keyEvent(int id,KeyEvent event){
        if(event==null||!canPresentInput(id))return;
        Window window=windows.get(id);
        if(window==null||!window.active)return;
        if(!InputPolicy.allowedKey(event.getKeyCode())||event.getRepeatCount()>1000)return;
        if(event.getAction()!=KeyEvent.ACTION_DOWN&&event.getAction()!=KeyEvent.ACTION_UP)return;
        try{
            if(inject(id,event)&&event.getAction()==KeyEvent.ACTION_DOWN)schedulePowerInputRefresh(window,id);
        }catch(Exception error){Log.w("WorkbenchLive","Keyboard input failed",error);}
    }
    static boolean supportsKeyPair(int code) {
        return code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_TAB
                || code == KeyEvent.KEYCODE_PASTE;
    }

    boolean key(int id, int code) {
        if (!supportsKeyPair(code)) return false;
        final String[] expectedWindowId = {null};
        final boolean[] imeVisibleBeforeBack = {false};
        try {
            return LiveKeyCoordinator.run(code == KeyEvent.KEYCODE_BACK, new LiveKeyCoordinator.Backend() {
                @Override public boolean prepare(boolean isBackKey) throws Exception {
                    int imeDisplay = -1;
                    boolean needFocus;
                    synchronized (LiveWindowEngine.this) {
                        if (!canPresentInput(id)) return false;
                        Window current = windows.get(id);
                        if (current == null || !current.active) return false;
                        expectedWindowId[0] = current.windowId;
                        needFocus = focusedDisplay != id;
                        if (isBackKey) imeDisplay = current.imePolicy.keyboardDisplay(id);
                    }
                    if (needFocus) focus(id);
                    else if (power != null) power.input(id);
                    if (isBackKey && imeDisplay >= 0) {
                        Boolean imeVisible = LiveActivityLayout.readImeVisibility(
                                windowManagerCached(), imeDisplay);
                        imeVisibleBeforeBack[0] = Boolean.TRUE.equals(imeVisible);
                    }
                    return true;
                }

                @Override public boolean imeWasVisible() {
                    return imeVisibleBeforeBack[0];
                }

                @Override public void injectKey(boolean waitForFinish) throws Exception {
                    int mode = waitForFinish ? 2 : 1;
                    if (!waitForFinish) {
                        synchronized (LiveWindowEngine.this) {
                            if (!canPresentInput(id)) return;
                            Window current = windows.get(id);
                            if (current == null || !current.active || expectedWindowId[0] == null
                                    || !expectedWindowId[0].equals(current.windowId)) return;
                            sendKeyPair(id, code, mode);
                        }
                        return;
                    }
                    // Wait outside the engine monitor so concurrent touch streams never stall.
                    synchronized (LiveWindowEngine.this) {
                        Window current = windows.get(id);
                        if (!canPresentInput(id) || current == null || !current.active
                                || expectedWindowId[0] == null || !expectedWindowId[0].equals(current.windowId)) {
                            return;
                        }
                    }
                    sendKeyPair(id, code, mode);
                }

                @Override public void waitForRootExit() {
                    SystemClock.sleep(180);
                }

                @Override public boolean isDisplayOccupied() throws Exception {
                    LiveTaskCompat tasks = LiveTaskCompat.connect();
                    for (LiveTaskCompat.Root task : tasks.rootsOnDisplay(id)) {
                        if (task.displayId == id && task.visible && task.topActivity != null) return true;
                    }
                    return false;
                }

                @Override public boolean restoreRootIfStillEmpty() throws Exception {
                    // MAIN activities may finish at their root on a presentation display, which has no launcher.
                    // Restore only this owned app into the same display when Back leaves it empty.
                    final Window window;
                    final String windowId, componentFlat;
                    final int user;
                    synchronized (LiveWindowEngine.this) {
                        window = windows.get(id);
                        if (!canPresentInput(id) || window == null || !window.active
                                || expectedWindowId[0] == null || !expectedWindowId[0].equals(window.windowId)) {
                            return false;
                        }
                        windowId = window.windowId;
                        componentFlat = window.component;
                        user = window.user;
                    }
                    LiveTaskCompat tasks = LiveTaskCompat.connect();
                    java.util.Set<Integer> priorTaskIds = new java.util.HashSet<>();
                    for (LiveTaskCompat.Root task : tasks.rootsOnDisplay(id)) {
                        priorTaskIds.add(task.id);
                        if (task.displayId == id && task.visible && task.topActivity != null) return true;
                    }
                    ComponentName component = ComponentName.unflattenFromString(componentFlat);
                    if (component == null) return false;
                    ActivityInfo info = user == ownerUser
                            ? AppLaunchEntries.find(context.getPackageManager(), component)
                            : cloneApps.find(component, user);
                    if (info == null) return false;
                    boolean additional = new cn.paperfly.workbench.model.AppTarget(
                            windowId, componentFlat, user).additionalInstance();
                    synchronized (LiveWindowEngine.this) {
                        if (!canPresentInput(id) || windows.get(id) != window
                                || !window.active || !windowId.equals(window.windowId)) {
                            return false;
                        }
                    }
                    boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
                    Map<Integer, LiveTaskCompat.Root> protectedPrior = snapshotProtectedDelegateTasks(
                            tasks, component.getPackageName(), user, requireToken);
                    LaunchCompletion restored = launchOnDisplay(tasks,
                            AppLaunchEntries.component(info), user, id, additional);
                    Log.i("WorkbenchLive", "BACK_ROOT_RESTORE display=" + id + " start=" + restored);
                    List<LiveTaskCompat.Root> afterRoots = restoredRoots(restored, tasks, id, user,
                            component.getPackageName(), priorTaskIds);
                    LiveTaskCompat.Root recovered = selectAndReturnStolenRecoveryRoot(
                            tasks, window, component.getPackageName(), id, user,
                            afterRoots, priorTaskIds, protectedPrior, requireToken);
                    boolean valid;
                    synchronized (LiveWindowEngine.this) {
                        boolean sameWindow = windows.get(id) == window && windowId.equals(window.windowId);
                        valid = stagePresented && sameWindow;
                        if (sameWindow && recovered != null) {
                            if (valid && window.area != null) window.area.attach(recovered.token);
                            rememberTask(window, recovered);
                        }
                    }
                    if (!valid) {
                        if (recovered != null && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                            try {
                                LiveTaskHandoff.returnTasksBehind(java.util.Collections.singletonList(
                                        new TaskHandoff.Task(recovered.id, id, user, recovered.token)));
                            } catch (Exception | LinkageError cleanup) {
                                Log.w("WorkbenchLive", "Unable to hand off orphaned back-restore task display=" + id, cleanup);
                            }
                        }
                        return false;
                    }
                    if (recovered != null) {
                        syncWindowStatusBarInset(window, recovered);
                    }
                    return true;
                }
            });
        } catch (Exception e) { Log.e("WorkbenchLive", "Key failed", e); return false; }
    }
    void focus(int id) { focus(id, null, -1L); }

    void focus(int id, LiveFocusPolicy.ImeHandoff handoff) { focus(id, handoff, -1L); }

    private void focus(int id, LiveFocusPolicy.ImeHandoff handoff, long expectedFocusGeneration) {
        int previous = -1;
        int localDensity = 0;
        int confirmedGeneration = 0;
        boolean syncVirtualFocus = false;
        synchronized (this) {
            if (expectedFocusGeneration >= 0L
                    && (!stagePresented
                    || !EmptyDisplayRecovery.shouldRestoreFocus(
                            id, focusedDisplay, expectedFocusGeneration, focusRequestGeneration))) {
                return;
            }
            focusRequestGeneration++;
            if (scrollMirror != null && scrollMirror.leavingSource(id)) scrollMirror.cancel();
            if(id!=0&&(!canPresentInput(id)||!windows.get(id).active))return;
            if(id!=0&&power!=null)power.focus(id);
            try{
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                Window window = windows.get(id);
                if (id == 0) {
                    if (handoff != null) handoff.clear();
                    boolean hostVisible = false;
                    for (LiveTaskCompat.Root task : tasks.roots())
                        if (task.displayId == 0 && isVisibleHost(task, host)) {
                            hostVisible = true;
                        } else if (task.displayId > 0 && isVisibleHost(task, host)) {
                            // Zero is the protocol's host sentinel. Never focus an arbitrary task
                            // on a shared monitor, even if it is now topmost.
                            focusedDisplay = -1;
                            focusGeneration++;
                            if (tasks.focusExternalHost(task)) {
                                focusedDisplay = 0;
                                focusGeneration++;
                            }
                            return;
                        }
                    if (!hostVisible) return;
                }
                previous = focusedDisplay;
                focusedDisplay = -1;
                focusGeneration++;
                int expectedUser=window==null?ownerUser:window.user;
                LiveTaskCompat.Root resumed = null;
                if (handoff != null && id != 0 && previous == id) {
                    LiveTaskCompat.Root before = tasks.focusedRoot();
                    if (before == null || before.displayId != id || before.userId != expectedUser) {
                        previous = before == null ? -1 : before.displayId;
                    } else if (externalStage) {
                        resumed = before;
                    }
                }
                LiveTaskCompat.Root visible = id != 0 && window != null && stagePresented
                        ? visibleTaskOnDisplay(tasks, id) : null;
                if (id != 0 && window != null && stagePresented && visible == null
                        && isHostVisible(tasks)
                        && window.recovery.tryBeginFocusRecovery(SystemClock.uptimeMillis())) {
                    String expectedWindowId = window.windowId;
                    long expectedFocusGen = focusRequestGeneration;
                    recoveryScheduler.execute(() -> recoverEmptyDisplay(
                            id, window, expectedWindowId, id, "FOCUS_EMPTY_RESTORE", null, expectedFocusGen));
                    return;
                }
                if (resumed == null || !tasks.refocusResumedWindow(id, expectedUser, resumed, visible)) {
                    tasks.focusDisplay(id, host, expectedUser);
                }
                LiveTaskCompat.Root focused = tasks.focusedRoot();
                if (focused == null || focused.displayId != id || focused.userId != expectedUser) return;
                focusedDisplay = id;
                confirmedGeneration = ++focusGeneration;
                if (window != null) window.recordSelfMutation(SystemClock.uptimeMillis());
                // Retain confirmed input ownership after a host menu takes focus.
                if (window != null && focused.token != null) window.inputTokens.add(focused.token);
                if (window != null && window.imePolicy.settleFocus(externalStage)) localDensity = window.density;
                syncVirtualFocus = id != 0;
            }
            catch(Exception e){System.err.println("Unable to focus live display "+id);e.printStackTrace();return;}
        }
        if (syncVirtualFocus) {
            Object wm = cachedWindowManager;
            if (wm == null) {
                wm = windowManager();
                if (wm != null) cachedWindowManager = wm;
            }
            inputSync.sync(wm);
            if (handoff != null) {
                boolean stillCurrent;
                synchronized (this) {
                    stillCurrent = focusedDisplay == id && focusGeneration == confirmedGeneration;
                }
                if (stillCurrent) {
                    handoff.start(previous, id, localDensity, SystemClock.uptimeMillis(), externalStage);
                }
            }
        }
    }
    private boolean canPresentInput(int id) {
        Window window = windows.get(id);
        return stagePresented && window != null && window.surfaceAttached && !window.restorePending;
    }
    private void sendKeyPair(int id, int code, int mode) throws Exception {
        long down = SystemClock.uptimeMillis();
        inject(id, new KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0, 0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD), mode);
        inject(id, new KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD), mode);
    }
    private void schedulePowerInputRefresh(Window window, int id) {
        if (power == null || window == null || !power.needsInputRefresh(id)) return;
        long epoch = power.currentEpoch(id);
        try {
            recoveryScheduler.execute(() -> {
                synchronized (LiveWindowEngine.this) {
                    if (windows.get(id) != window || !canPresentInput(id) || !window.active) return;
                }
                power.input(id, epoch);
            });
        } catch (RuntimeException ignored) {
            power.input(id, epoch);
        }
    }

    private volatile boolean inputSecurityRejected;
    private static volatile Method cachedSystemPropertiesGet;
    private boolean inject(int id, InputEvent event) throws Exception { return inject(id,event,0); }
    private boolean inject(int id, InputEvent event,int mode) throws Exception {
        if (inputManager == null) {
            Class<?> type;
            try { type=Class.forName("android.hardware.input.InputManagerGlobal"); }
            catch (ClassNotFoundException ignored) { type=Class.forName("android.hardware.input.InputManager"); }
            inputManager=type.getMethod("getInstance").invoke(null);
            inject=type.getMethod("injectInputEvent",InputEvent.class,int.class);
            setDisplay=InputEvent.class.getMethod("setDisplayId",int.class);
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                setDisplayHandle = lookup.unreflect(setDisplay)
                        .asType(MethodType.methodType(void.class, InputEvent.class, int.class));
                injectHandle = lookup.unreflect(inject).bindTo(inputManager)
                        .asType(MethodType.methodType(boolean.class, InputEvent.class, int.class));
            } catch (Throwable ignored) {
                setDisplayHandle = null;
                injectHandle = null;
            }
        }
        try {
            if (setDisplayHandle != null) {
                setDisplayHandle.invokeExact(event, id);
            } else {
                setDisplay.invoke(event, id);
            }
            boolean accepted = injectHandle != null
                    ? (boolean) injectHandle.invokeExact(event, mode)
                    : (Boolean) inject.invoke(inputManager, event, mode);
            if (accepted) {
                inputSecurityRejected=false;
                return true;
            }
            Log.w("WorkbenchLive","Input rejected display="+id);
            return false;
        } catch (Throwable error) {
            if (LiveInputCompatibility.isSecurityRejection(error)) {
                inputSecurityRejected=true;
                Log.e("WorkbenchLive","Input injection denied by system display="+id,error);
            }
            if (error instanceof Exception exception) throw exception;
            if (error instanceof Error err) throw err;
            throw new RuntimeException(error);
        }
    }

    private void resolveMirrorMethods(Object wm) {
        if (mirrorMethodsResolved) return;
        try {
            Method mirror = wm.getClass().getMethod("mirrorDisplay", int.class, SurfaceControl.class);
            Constructor<SurfaceControl> ctor = SurfaceControl.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Method corner = null;
            try {
                corner = SurfaceControl.Transaction.class.getMethod("setCornerRadius", SurfaceControl.class, float.class);
            } catch (NoSuchMethodException | SecurityException ignored) {}
            cachedMirrorDisplayMethod = mirror;
            cachedSurfaceControlCtor = ctor;
            cachedSetCornerRadiusMethod = corner;
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            Log.d("WorkbenchLive", "Display mirroring unavailable", unavailable);
            cachedMirrorDisplayMethod = null;
            cachedSurfaceControlCtor = null;
            cachedSetCornerRadiusMethod = null;
        } finally {
            mirrorMethodsResolved = true;
        }
    }

    int[] sliceBounds(int id, String windowId) {
        if (id <= 0 || windowId == null) return null;
        Window source;
        synchronized (this) {
            source = windows.get(id);
            if (source == null || !windowId.equals(source.windowId) || !canPresentInput(id)
                    || !source.active || !source.surfaceAttached || source.displaySecure
                    || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) return null;
        }
        int[] bounds = LiveSecureWindowWatcher.sliceBounds(id);
        synchronized (this) {
            return windows.get(id) == source && canPresentInput(id) && source.active && source.surfaceAttached
                    && !source.displaySecure && secureWindowWatcher.protectionKind(id) == SecureWindowPolicy.KIND_NONE
                    ? bounds : null;
        }
    }

    boolean canGrabContent(int id, String windowId) {
        Window source;
        synchronized (this) {
            source = windows.get(id);
            if (id <= 0 || windowId == null || source == null || !windowId.equals(source.windowId)
                    || !canPresentInput(id) || !source.active || !source.surfaceAttached || source.displaySecure
                    || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) return false;
        }
        if (LiveSecureWindowWatcher.checkDisplaySecurity(id)
                != SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR) return false;
        synchronized (this) {
            return windows.get(id) == source && canPresentInput(id) && source.active && source.surfaceAttached
                    && !source.displaySecure && secureWindowWatcher.protectionKind(id) == SecureWindowPolicy.KIND_NONE;
        }
    }

    Bundle inspectContent(int id, String windowId, int x, int y) {
        Bundle blocked = new Bundle();
        blocked.putBoolean(LiveContentInspector.KEY_OK, false);
        if (id <= 0 || windowId == null) {
            blocked.putString(LiveContentInspector.KEY_REASON, "窗口无效");
            return blocked;
        }
        final Window source;
        final String expectedPkg;
        final int width;
        final int height;
        synchronized (this) {
            source = windows.get(id);
            if (source == null || !windowId.equals(source.windowId) || !canPresentInput(id)
                    || !source.active || !source.surfaceAttached) {
                blocked.putString(LiveContentInspector.KEY_REASON, "窗口尚未就绪");
                return blocked;
            }
            if (source.displaySecure || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) {
                blocked.putBoolean(LiveContentInspector.KEY_BLOCKED, true);
                blocked.putString(LiveContentInspector.KEY_REASON, "隐私保护窗口不支持抓取");
                return blocked;
            }
            expectedPkg = windowTaskPackage(source);
            width = source.width;
            height = source.height;
        }
        SecureWindowPolicy.DisplaySecurityState beforeSec = LiveSecureWindowWatcher.checkDisplaySecurity(id);
        if (beforeSec != SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR) {
            blocked.putBoolean(LiveContentInspector.KEY_BLOCKED, true);
            blocked.putString(LiveContentInspector.KEY_REASON,
                    beforeSec == SecureWindowPolicy.DisplaySecurityState.PROTECTED
                            ? "隐私保护窗口不支持抓取" : "无法确认窗口安全状态");
            return blocked;
        }
        Bundle result = LiveContentInspector.inspect(context, id, expectedPkg, x, y, width, height);
        SecureWindowPolicy.DisplaySecurityState afterSec = LiveSecureWindowWatcher.checkDisplaySecurity(id);
        synchronized (this) {
            if (afterSec != SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR
                    || windows.get(id) != source || !canPresentInput(id) || !source.active || !source.surfaceAttached
                    || source.displaySecure || secureWindowWatcher.protectionKind(id) != SecureWindowPolicy.KIND_NONE) {
                blocked.putBoolean(LiveContentInspector.KEY_BLOCKED, true);
                blocked.putString(LiveContentInspector.KEY_REASON, "窗口状态已变化");
                return blocked;
            }
        }
        return result;
    }

    SurfaceControl mirrorDisplay(int id, float cornerRadiusPx) {
        if (Build.VERSION.SDK_INT < LiveMirrorPolicy.MIN_SDK || id <= 0) return null;
        synchronized (this) {
            Window window = windows.get(id);
            if (window == null || !canPresentInput(id) || !window.active) return null;
        }
        Object wm = windowManagerCached();
        if (wm == null) return null;
        resolveMirrorMethods(wm);
        Method mirrorMethod = cachedMirrorDisplayMethod;
        Constructor<SurfaceControl> ctor = cachedSurfaceControlCtor;
        if (mirrorMethod == null || ctor == null) return null;
        float radius = Float.isFinite(cornerRadiusPx) && cornerRadiusPx > 0f ? cornerRadiusPx : 0f;
        Method cornerMethod = cachedSetCornerRadiusMethod;
        if (radius > 0f && cornerMethod == null) return null;
        SurfaceControl out = null;
        try {
            out = ctor.newInstance();
            boolean mirrored = Boolean.TRUE.equals(mirrorMethod.invoke(wm, id, out));
            if (!mirrored || !out.isValid()) {
                out.release();
                return null;
            }
            synchronized (this) {
                Window window = windows.get(id);
                if (window == null || !canPresentInput(id) || !window.active) {
                    out.release();
                    return null;
                }
            }
            if (radius > 0f) {
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    cornerMethod.invoke(tx, out, radius);
                    tx.apply();
                }
            }
            return out;
        } catch (Throwable error) {
            if (out != null) {
                try { out.release(); } catch (RuntimeException ignored) {}
            }
            Log.w("WorkbenchLive", "Unable to mirror display=" + id, error);
            return null;
        }
    }
    Bundle inputStatus() {
        Bundle result=new Bundle();
        int uid=android.os.Process.myUid();
        if(!LiveInputCompatibility.mayNeedSecureInputGuide(Build.MANUFACTURER,uid)){
            result.putBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED,false);
            result.putBoolean(LiveInputCompatibility.SECURE_INPUT_NOT_NEEDED,true);
            return result;
        }
        String property="";
        try {
            Method getProp=cachedSystemPropertiesGet;
            if(getProp==null){
                getProp=Class.forName("android.os.SystemProperties")
                        .getMethod("get",String.class,String.class);
                cachedSystemPropertiesGet=getProp;
            }
            property=(String)getProp.invoke(null,LiveInputCompatibility.SECURE_INPUT_PROPERTY,"");
        } catch (Exception | LinkageError unavailable) {
            Log.d("WorkbenchLive","Secure input property unavailable");
        }
        result.putBoolean(LiveInputCompatibility.SECURE_INPUT_BLOCKED,
                LiveInputCompatibility.needsSecureInputGuide(
                        Build.MANUFACTURER,uid,property,inputSecurityRejected));
        return result;
    }

    synchronized Bundle setLiveWindowsActive(int[] displayIds,boolean active){
        if (!stagePresented) {
            Bundle result = new Bundle();
            result.putBoolean("success", false);
            result.putString("detail", "工作台已暂离");
            return result;
        }
        // Registration does not replay the first orientation event from a restored task.
        if (active) ensureWindowWatchers();
        Bundle result = changeActive(displayIds,active,true,!active);
        syncWindowWatchers();
        return result;
    }

    private void ensureWindowWatchers() {
        orientationWatcher.ensureRegistered();
        secureWindowWatcher.ensureRegistered();
    }

    private void unregisterWindowWatchers() {
        orientationWatcher.unregister();
        secureWindowWatcher.unregister();
    }

    private void unregisterIdleWindowWatchers() {
        if (!LiveWindowActivity.hasActiveWindow(windows.values())) unregisterWindowWatchers();
    }

    private void syncWindowWatchers() {
        if (stagePresented && LiveWindowActivity.hasActiveWindow(windows.values())) ensureWindowWatchers();
        else unregisterWindowWatchers();
    }

    /** One explicit rail selection only. Never close the display or terminate the package. */
    Bundle recoverPausedTask(int id, String expectedWindowId) {
        Window window;
        CrossAppLaunchPolicy.WindowSnapshot snapshot;
        int targetUser;
        Bundle failed = new Bundle();
        synchronized (this) {
            window = windows.get(id);
            if (id <= 0 || window == null) return failed;
            targetUser = window.user;
        }
        boolean userAuthorized = targetUser == ownerUser
                || (targetUser > 0 && cloneApps.isCloneUser(targetUser));
        boolean recoveryBegun = false;
        synchronized (this) {
            window = windows.get(id);
            boolean matching = window != null && window.user == targetUser
                    && expectedWindowId != null && expectedWindowId.equals(window.windowId);
            boolean validSurface = window != null && window.surface != null && window.surface.isValid();
            if (!EmptyDisplayRecovery.canAttemptPausedRecovery(
                    id, canPresentInput(id), window != null && window.active, userAuthorized,
                    matching, validSurface)) {
                return failed;
            }
            snapshot = snapshotWindow(window);
            if (snapshot != null && window.recovery.tryBeginFocusRecovery(SystemClock.uptimeMillis())) {
                recoveryBegun = true;
            }
        }
        if (!recoveryBegun) {
            return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed);
        }
        try {
            ComponentName component = ComponentName.unflattenFromString(window.component);
            if (component == null) return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed);
            ActivityInfo info = targetUser == ownerUser
                    ? AppLaunchEntries.find(context.getPackageManager(), component)
                    : cloneApps.find(component, targetUser);
            if (info == null) return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed);
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!isHostVisible(tasks)) return failed;
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            List<LiveTaskCompat.Root> onDisplay = tasks.rootsOnDisplay(id);
            if (!onDisplay.isEmpty()) {
                synchronized (this) {
                    if (canPresentInput(id) && windows.get(id) == window && !window.active
                            && window.user == targetUser && expectedWindowId.equals(window.windowId)) {
                        CrossAppLaunchPolicy.WindowSnapshot currentSnapshot = snapshotWindow(window);
                        CrossAppLaunchPolicy.RootSnapshot verified = EmptyDisplayRecovery.selectReappearedPausedRoot(
                                currentSnapshot, snapshotRoots(onDisplay), snapshotWindows(), requireToken);
                        LiveTaskCompat.Root existing = verified == null ? null : ownedRoot(window, onDisplay, true);
                        if (verified != null && existing != null && existing.topActivity != null
                                && existing.id == verified.taskId
                                && (!requireToken || Objects.equals(verified.token, existing.token))
                                && !isTaskOwnedByOtherWindow(window, existing, requireToken)) {
                            rememberTask(window, existing);
                            syncWindowStatusBarInset(window, existing);
                            return setLiveWindowsActive(new int[]{id}, true);
                        }
                    }
                }
                return failed;
            }
            if (!EmptyDisplayRecovery.missingPausedTask(snapshot, snapshotRoots(tasks.roots()))) {
                return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed, tasks, true);
            }
            Map<Integer, LiveTaskCompat.Root> protectedPrior = snapshotProtectedDelegateTasks(
                    tasks, component.getPackageName(), targetUser, requireToken);
            // WorkbenchService serializes session and display changes. Leave input processing unblocked.
            LaunchCompletion launch = launchOnDisplay(tasks, AppLaunchEntries.component(info), targetUser, id, false);
            List<LiveTaskCompat.Root> afterRoots = restoredRoots(launch, tasks, id, targetUser,
                    component.getPackageName(), null);
            LiveTaskCompat.Root root = selectAndReturnStolenRecoveryRoot(
                    tasks, window, component.getPackageName(), id, targetUser,
                    afterRoots, null, protectedPrior, requireToken);
            if (root == null) {
                return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed, tasks, true);
            }
            synchronized (this) {
                if (!canPresentInput(id) || windows.get(id) != window || window.active
                        || !expectedWindowId.equals(window.windowId)) return failed;
                if (window.area != null) window.area.attach(root.token);
                rememberTask(window, root);
                syncWindowStatusBarInset(window, root);
                Log.i("WorkbenchLive", "RAIL_EMPTY_RESTORE display=" + id + " task=" + root.id);
                return setLiveWindowsActive(new int[]{id}, true);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Paused task recovery failed display=" + id, error);
            return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed);
        } finally {
            synchronized (this) { window.recovery.finishRecovery(); }
        }
    }

    private Bundle reportEmptyPausedDisplayIfVerified(int id, Window window, String expectedWindowId, Bundle failed) {
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            return reportEmptyPausedDisplayIfVerified(id, window, expectedWindowId, failed, tasks, isHostVisible(tasks));
        } catch (Exception | LinkageError ignored) {
            return failed;
        }
    }

    private Bundle reportEmptyPausedDisplayIfVerified(int id, Window window, String expectedWindowId, Bundle failed,
                                                      LiveTaskCompat tasks, boolean hostVisible) {
        boolean samePaused;
        boolean presented;
        synchronized (this) {
            presented = stagePresented;
            samePaused = windows.get(id) == window && window != null && !window.active
                    && expectedWindowId != null && expectedWindowId.equals(window.windowId);
        }
        boolean empty = false;
        if (presented && hostVisible && samePaused) {
            try {
                empty = tasks.rootsOnDisplay(id).isEmpty();
            } catch (Exception | LinkageError ignored) {}
        }
        if (EmptyDisplayRecovery.shouldReportEmptyPausedFallback(presented, hostVisible, samePaused, empty)) {
            failed.putString("detail", LiveWindowActivity.EMPTY_DISPLAY_PREFIX + id);
            failed.putIntArray("emptyDisplays", new int[]{id});
            failed.putIntArray("missingDisplays", new int[]{id});
        }
        return failed;
    }

    private void revealHiddenReusedTask(LiveTaskCompat.Root root) {
        if (root == null || root.token == null
                || !PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
            return;
        }
        try {
            LiveTaskTransaction tx = new LiveTaskTransaction();
            Object reveal = tx.create();
            tx.setHidden(reveal, root.token, false);
            tx.setFocusableIfSupported(reveal, root.token, true);
            tx.apply(reveal);
            Log.i("WorkbenchLive", "REVEAL_REUSED_HIDDEN_TASK display=" + root.displayId + " task=" + root.id);
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to reveal reused hidden task=" + root.id, error);
        }
    }

    Bundle dispatchShare(int displayId, String packageName, int userId, String action, String mimeType,
            String text, String[] uris) {
        return dispatchShareTarget(displayId, packageName, null, userId, action, mimeType, text, uris);
    }

    Bundle dispatchShareTarget(int displayId, String packageName, String activityClass, int userId,
            String action, String mimeType, String text, String[] uris) {
        if (!LiveIntentDispatcher.validRequest(displayId, packageName, userId, action, text, uris)) {
            return LiveIntentDispatcher.result(false, "分享请求无效", false);
        }
        if (activityClass != null && !activityClass.isEmpty() && !TransferPolicy.isValidActivityClass(activityClass)) {
            return LiveIntentDispatcher.result(false, "分享入口无效", false);
        }
        if (userId != ownerUser && !new CloneApplications(context, ownerUser).isCloneUser(userId)) {
            return LiveIntentDispatcher.result(false, "目标分身用户已变化", false);
        }
        final Window window;
        final LiveCanvasArea area;
        final boolean resumed;
        synchronized (this) {
            window = windows.get(displayId);
            if (window == null || userId != window.user || !packageName.equals(windowPackageName(window))) {
                return LiveIntentDispatcher.result(false, "分享目标不属于当前工作台窗口", false);
            }
            if (!canPresentInput(displayId) || !window.display.getDisplay().isValid()) {
                return LiveIntentDispatcher.result(false, "目标窗口尚未恢复", true);
            }
            resumed = !window.active;
            if (resumed) {
                Bundle changed = setLiveWindowsActive(new int[]{displayId}, true);
                if (!changed.getBoolean("success")) {
                    return LiveIntentDispatcher.result(false, changed.getString("detail"), true);
                }
            }
            area = window.area;
        }
        Bundle result;
        try {
            LiveTaskCompat.Root root = ownedRoot(window, LiveTaskCompat.connect().rootsOnDisplay(displayId));
            int taskId = root == null ? -1 : root.id;
            if (root != null && Build.VERSION.SDK_INT == Build.VERSION_CODES.R) {
                int[] children = root.children();
                // Android 11's StackInfo.id identifies the stack. ActivityOptions requires its leaf task.
                taskId = children != null && children.length == 1 ? children[0] : -1;
            }
            result = taskId < 0
                    ? LiveIntentDispatcher.result(false, "无法核实目标应用任务", true)
                    : LiveIntentDispatcher.dispatch(context, displayId, packageName, activityClass, userId,
                            action, mimeType, text, uris, ownerUid, taskId, area);
        } catch (Exception | LinkageError error) {
            result = LiveIntentDispatcher.result(false, "无法核实目标应用任务", true);
        }
        if (resumed) result.putBoolean("resumed", true);
        return result;
    }

    private enum ReclaimOutcome { PRESENT, RECLAIMED, HOST_NOT_VISIBLE, MISSING }

    synchronized Bundle setStagePresented(boolean presented) {
        hibernateEpoch++;
        if (!presented) handoffEpoch++;
        stagePresented = presented;
        focusedDisplay = -1;
        long batchFrameAfterNanos = 0L;
        syncWindowWatchers();
        List<LiveTaskCompat.Root> roots = parkedTaskSnapshot(presented);
        List<Integer> reclaimed = new ArrayList<>();
        List<Long> reclaimedFrameAfter = new ArrayList<>();
        List<Integer> failed = new ArrayList<>();
        boolean hostPending = false;
        boolean handoffSettling = presented && isBackgroundHandoffSettling();
        for (Window window : windows.values()) {
            int id = window.displayId();
            try {
                if (presented) {
                    long[] revealAtNanos = { 0L };
                    ReclaimOutcome outcome = resumePresentation(window, true, handoffSettling, revealAtNanos);
                    if (outcome == ReclaimOutcome.HOST_NOT_VISIBLE) {
                        hostPending = true;
                    } else if (revealAtNanos[0] > 0L) {
                        reclaimed.add(id);
                        reclaimedFrameAfter.add(revealAtNanos[0]);
                        batchFrameAfterNanos = Math.max(batchFrameAfterNanos, revealAtNanos[0]);
                    }
                } else {
                    cancelActiveTouches(id);
                    LiveTaskCompat.Root root = ownedRoot(window, roots);
                    if (root != null) rememberTask(window, root);
                    window.restorePending = true;
                    if (window.surfaceAttached) {
                        // DisplayManager no longer asks SurfaceFlinger to dequeue from the
                        // app-owned queue, which may stop answering while the host is frozen.
                        window.display.setSurface(null);
                        window.surfaceAttached = false;
                    }
                }
            } catch (Exception | LinkageError error) {
                failed.add(id);
                Log.w("WorkbenchLive", "Stage presentation failed display=" + id + " presented=" + presented, error);
            }
        }
        Bundle result = new Bundle();
        result.putBoolean("success", failed.isEmpty() && !hostPending);
        result.putBoolean("hostPending", hostPending);
        if (!failed.isEmpty()) markPhysicalRecovery(result, failed);
        if (presented) {
            if (!hostPending) reportAppLockResult(result);
            result.putIntArray("reclaimedDisplays", toIntArray(reclaimed));
            result.putLongArray("reclaimedFrameAfterNanos", toLongArray(reclaimedFrameAfter));
            if (batchFrameAfterNanos > 0L) result.putLong("frameAfterNanos", batchFrameAfterNanos);
        }
        result.putIntArray("failedDisplays", toIntArray(failed));
        if (!failed.isEmpty()) result.putString("detail", presented ? "部分应用窗口暂时无法接续" : "部分应用窗口暂离失败");
        Log.i("WorkbenchLive", "STAGE_PRESENTED presented=" + presented + " windows=" + windows.size()
                + " failures=" + failed + " hostPending=" + hostPending);
        return result;
    }

    synchronized Bundle reconcileStage(boolean snapshotOnly) {
        Bundle result = new Bundle();
        hibernateEpoch++;
        if (snapshotOnly) {
            handoffEpoch++;
            unregisterWindowWatchers();
            List<LiveTaskCompat.Root> roots = parkedTaskSnapshot(false);
            for (Window window : windows.values()) {
                LiveTaskCompat.Root root = ownedRoot(window, roots);
                if (root != null) rememberTask(window, root);
                window.restorePending = true;
            }
            for (StageReclaimPolicy.HibernationState.Entry<Window> entry : windowState.hibernatedSnapshot()) {
                entry.window.restorePending = true;
            }
            focusedDisplay = -1;
            result.putBoolean("success", true);
            result.putIntArray("reclaimedDisplays", new int[0]);
            result.putIntArray("failedDisplays", new int[0]);
            return result;
        }
        long batchFrameAfterNanos = 0L;
        syncWindowWatchers();
        List<Integer> reclaimed = new ArrayList<>();
        List<Long> reclaimedFrameAfter = new ArrayList<>();
        List<Integer> failed = new ArrayList<>();
        List<Integer> wakeDisplays = new ArrayList<>();
        List<String> droppedWindowIds = new ArrayList<>();
        boolean anyMaterialized = false;
        boolean phoneImeFailed = false;
        boolean hostPending = false;
        if (stagePresented && windowState.hasAny()) {
            try {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                boolean hostVisible = isHostVisible(tasks);
                boolean canReclaim = hostVisible && !isBackgroundHandoffSettling();
                if (windowState.hasHibernated()) {
                    if (!canReclaim) {
                        hostPending = true;
                    } else {
                        for (StageReclaimPolicy.HibernationState.Entry<Window> entry : windowState.hibernatedSnapshot()) {
                            Window hibernated = entry.window;
                            if (hibernated.surface == null || !hibernated.surface.isValid()) {
                                continue;
                            }
                            int oldDisplayId = entry.oldDisplayId;
                            try {
                                materializeHibernatedWindow(hibernated);
                                anyMaterialized = true;
                                if (hibernated.imePolicy.phoneImeFailed(imeOnPhone)) phoneImeFailed = true;
                            } catch (RuntimeException | LinkageError error) {
                                Log.w("WorkbenchLive", "Failed to materialize hibernated window="
                                        + hibernated.windowId + " oldDisplay=" + oldDisplayId, error);
                                dropHibernatedWindow(hibernated, true);
                                droppedWindowIds.add(hibernated.windowId);
                                if (oldDisplayId > 0) failed.add(oldDisplayId);
                            }
                        }
                        if (anyMaterialized) syncWindowWatchers();
                    }
                }
                Map<Integer, Long> displacedReclaimed = canReclaim && windows.size() > 1
                        ? reclaimDisplacedBetweenOwnedDisplays(tasks)
                        : java.util.Collections.emptyMap();
                for (Window window : windows.values()) {
                    int id = window.displayId();
                    try {
                        long[] revealAtNanos = { 0L };
                        ReclaimOutcome outcome = reclaimWindowTask(window, tasks, canReclaim, revealAtNanos);
                        Long displacedAfter = displacedReclaimed.get(id);
                        if (outcome == ReclaimOutcome.PRESENT && displacedAfter != null) {
                            outcome = ReclaimOutcome.RECLAIMED;
                            revealAtNanos[0] = displacedAfter;
                        }
                        if (outcome == ReclaimOutcome.PRESENT) {
                            window.restorePending = false;
                            if (StageReclaimPolicy.shouldWakeReconciledDisplay(
                                    window.active, window.surfaceAttached, window.restorePending)) {
                                wakeDisplays.add(id);
                            }
                        } else if (outcome == ReclaimOutcome.RECLAIMED) {
                            window.restorePending = false;
                            long after = revealAtNanos[0] > 0L ? revealAtNanos[0] : System.nanoTime();
                            reclaimed.add(id);
                            reclaimedFrameAfter.add(after);
                            batchFrameAfterNanos = Math.max(batchFrameAfterNanos, after);
                            if (StageReclaimPolicy.shouldWakeReconciledDisplay(
                                    window.active, window.surfaceAttached, window.restorePending)) {
                                wakeDisplays.add(id);
                            }
                        } else if (outcome == ReclaimOutcome.HOST_NOT_VISIBLE) {
                            hostPending = true;
                        } else {
                            window.restorePending = true;
                            failed.add(id);
                        }
                    } catch (Exception | LinkageError error) {
                        window.restorePending = true;
                        failed.add(id);
                        Log.w("WorkbenchLive", "Stage task reconcile failed display=" + id, error);
                    }
                }
            } catch (Exception | LinkageError error) {
                for (Window window : windows.values()) {
                    window.restorePending = true;
                    failed.add(window.displayId());
                }
                for (StageReclaimPolicy.HibernationState.Entry<Window> entry : windowState.hibernatedSnapshot()) {
                    entry.window.restorePending = true;
                    if (entry.oldDisplayId > 0) failed.add(entry.oldDisplayId);
                }
                Log.w("WorkbenchLive", "Stage task reconcile failed", error);
            }
        }
        if (power != null && !hostPending) {
            for (int displayId : wakeDisplays) {
                power.focus(displayId);
            }
        }
        if (!reclaimed.isEmpty() || !failed.isEmpty() || anyMaterialized || !droppedWindowIds.isEmpty()) {
            focusedDisplay = -1;
        }
        result.putBoolean("success", failed.isEmpty() && !hostPending && droppedWindowIds.isEmpty());
        result.putBoolean("hostPending", hostPending);
        if (!failed.isEmpty()) markPhysicalRecovery(result, failed);
        if (batchFrameAfterNanos > 0L) result.putLong("frameAfterNanos", batchFrameAfterNanos);
        result.putIntArray("reclaimedDisplays", toIntArray(reclaimed));
        result.putLongArray("reclaimedFrameAfterNanos", toLongArray(reclaimedFrameAfter));
        result.putIntArray("failedDisplays", toIntArray(failed));
        // Always include all active windowId -> displayId mappings so clients recover idempotently
        // even if a previous reconcile reply was dropped on a quick stop/resume bounce.
        Map<String, Integer> liveMappings = windowState.liveWindowDisplays();
        if (!liveMappings.isEmpty()) {
            String[] mappedIds = new String[liveMappings.size()];
            int[] mappedDisplays = new int[liveMappings.size()];
            int idx = 0;
            for (Map.Entry<String, Integer> entry : liveMappings.entrySet()) {
                mappedIds[idx] = entry.getKey();
                mappedDisplays[idx] = entry.getValue();
                idx++;
            }
            result.putStringArray("remappedWindowIds", mappedIds);
            result.putIntArray("remappedDisplayIds", mappedDisplays);
        }
        List<String> persistentDropped = windowState.droppedWindowIdsSnapshot();
        if (!persistentDropped.isEmpty()) {
            result.putStringArray("droppedWindowIds", persistentDropped.toArray(new String[0]));
        }
        if (phoneImeFailed) result.putBoolean("phoneImeFailed", true);
        if (!hostPending) reportAppLockResult(result);
        if (!failed.isEmpty()) result.putString("detail", "部分应用窗口暂时无法接续");
        if (!reclaimed.isEmpty() || !failed.isEmpty() || hostPending) {
            Log.i("WorkbenchLive", "STAGE_RECONCILE windows=" + windows.size()
                    + " reclaimed=" + reclaimed + " failures=" + failed + " hostPending=" + hostPending);
        }
        return result;
    }

    private Map<Integer, Long> reclaimDisplacedBetweenOwnedDisplays(LiveTaskCompat tasks) {
        Map<Integer, Long> movedAt = null;
        try {
            List<LiveTaskCompat.Root> allRoots = tasks.roots();
            if (allRoots == null || allRoots.isEmpty()) return java.util.Collections.emptyMap();
            boolean anyForeignOnOwned = false;
            for (LiveTaskCompat.Root root : allRoots) {
                if (root == null || root.displayId <= 0) continue;
                Window host = windows.get(root.displayId);
                if (host != null && (root.id != host.taskId || root.userId != host.user)) {
                    anyForeignOnOwned = true;
                    break;
                }
            }
            if (!anyForeignOnOwned) return java.util.Collections.emptyMap();
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            List<CrossAppLaunchPolicy.WindowSnapshot> windowSnapshots = snapshotWindows();
            List<CrossAppLaunchPolicy.RootSnapshot> rootSnapshots = snapshotRoots(allRoots, true);
            for (Window window : windows.values()) {
                if (window == null || !window.hasUsableSurface() || window.restoringPhysicalRoot
                        || window.physicalHandoffInProgress) continue;
                int id = window.displayId();
                if (!tasks.rootsOnDisplay(id).isEmpty()) continue;
                CrossAppLaunchPolicy.WindowSnapshot targetSnapshot = snapshotWindow(window);
                if (targetSnapshot == null) continue;
                CrossAppLaunchPolicy.RootSnapshot displaced = CrossAppLaunchPolicy.findDisplacedTask(
                        targetSnapshot, windowSnapshots, rootSnapshots, requireToken);
                if (displaced == null || displaced.displayId <= 0 || displaced.displayId == id) continue;
                ComponentName component = windowTaskComponent(window);
                if (component == null) continue;
                if (!recentTasks.returnToEmptyDisplay(
                        component, new CrossAppLaunchPolicy.HandoffPlan(targetSnapshot, displaced),
                        window.area, window.user, !window.active, window.area == null ? 2 : LiveLaunchPolicy.MOVE_SETTLE_MAX_ATTEMPTS)) {
                    continue;
                }
                LiveTaskCompat.Root arrived = null;
                for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(id)) {
                    if (root.id == displaced.taskId && root.displayId == id
                            && root.userId == window.user
                            && root.baseActivity != null
                            && component.getPackageName().equals(root.baseActivity.getPackageName())
                            && (!requireToken || (displaced.token != null && displaced.token.equals(root.token)))) {
                        arrived = root;
                        break;
                    }
                }
                if (arrived == null) continue;
                rememberTask(window, arrived);
                syncWindowStatusBarInset(window, arrived);
                if (window.active && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)
                        && arrived.token != null) {
                    try { recentTasks.restoreFocusability(arrived.token); }
                    catch (Exception | LinkageError ignored) {}
                }
                if (movedAt == null) movedAt = new java.util.HashMap<>();
                movedAt.put(id, System.nanoTime());
                Log.i("WorkbenchLive", "RECONCILE_DISPLACED_OWNED from=" + displaced.displayId
                        + " to=" + id + " window=" + window.windowId + " task=" + arrived.id);
                rootSnapshots = snapshotRoots(tasks.roots(), true);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to reclaim cross-display displaced tasks during reconcile", error);
        }
        return movedAt == null ? java.util.Collections.emptyMap() : movedAt;
    }

    private void markPhysicalRecovery(Bundle result, List<Integer> failed) {
        for (int display : failed) {
            Window window = windows.get(display);
            if (window != null && (window.restoringPhysicalRoot || window.physicalHandoff != null)) {
                result.putBoolean("physicalRootPending", true);
                return;
            }
        }
    }

    private static int[] toIntArray(List<Integer> values) {
        int[] result = new int[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = values.get(i);
        return result;
    }

    private static long[] toLongArray(List<Long> values) {
        long[] result = new long[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = values.get(i);
        return result;
    }

    private boolean isBackgroundHandoffSettling() {
        return StageReclaimPolicy.handoffSettleRemainingMs(
                Build.VERSION.SDK_INT,
                lastBackgroundHandoffEndUptimeMs,
                SystemClock.uptimeMillis()) > 0L;
    }

    private boolean isHostVisible(LiveTaskCompat tasks) throws ReflectiveOperationException {
        for (LiveTaskCompat.Root candidate : tasks.rootsOnDisplay(0)) {
            if (isVisibleHost(candidate, host)) return true;
        }
        if (Build.VERSION.SDK_INT >= 31) for (LiveTaskCompat.Root candidate : tasks.roots()) {
            if (candidate.displayId > 0 && isVisibleHost(candidate, host)) return true;
        }
        return false;
    }

    /** Repair an already attached task without replacing its display or Surface. */
    synchronized boolean recoverFirstFrame(int id) {
        Window window = windows.get(id);
        if (!canPresentInput(id) || !window.active || window.area != null
                || !window.surface.isValid()) return false;
        long nowMs = SystemClock.uptimeMillis();
        if (!window.recovery.tryBeginFrameRecovery(nowMs)) return false;

        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!isHostVisible(tasks)) return false;
            if (power != null) power.focus(id);
            boolean wantsFocus = focusedDisplay == id || focusedDisplay < 0;
            long expectedFocusGen = focusRequestGeneration;
            List<LiveTaskCompat.Root> roots = tasks.rootsOnDisplay(id);
            LiveTaskCompat.Root root = roots.size() == 1 ? ownedRoot(window, roots) : null;
            if (!hasVisibleTaskOnDisplay(tasks, id)) {
                if (root != null && root.topActivity != null && root.token != null
                        && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                    LiveTaskTransaction transactions = new LiveTaskTransaction();
                    transactions.show(root.token, LiveCanvasPolicy.needsTaskRevealTransition(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT));
                    if (wantsFocus) tasks.focusDisplay(id, host, window.user);
                    Log.i("WorkbenchLive", "FRAME_RECOVERY_SHOW display=" + id + " task=" + root.id);
                    return true;
                }
                if (window.recovery.tryBeginFocusRecovery(nowMs)) {
                    String expectedWindowId = window.windowId;
                    int restoreFocus = wantsFocus ? id : -1;
                    recoveryScheduler.execute(() -> recoverEmptyDisplay(
                            id, window, expectedWindowId, restoreFocus, "FRAME_EMPTY_RESTORE", null, expectedFocusGen));
                    Log.i("WorkbenchLive", "FRAME_RECOVERY_RELAUNCH display=" + id);
                    return true;
                }
                return false;
            }
            if (root == null || root.id != window.taskId || !Objects.equals(root.token, window.taskToken)) {
                return false;
            }
            if (LiveFocusPolicy.repairMissedFrameFocusability(Build.VERSION.SDK_INT,
                    window.reusedTask, root.focused, root.token != null, root.topActivity != null)) {
                try {
                    recentTasks.restoreFocusability(root.token);
                    Log.i("WorkbenchLive", "FRAME_RECOVERY_FOCUSABLE display=" + id);
                } catch (Exception | LinkageError error) {
                    Log.w("WorkbenchLive", "First frame focusability recovery failed", error);
                }
            }
            if (LiveCanvasPolicy.needsTaskRevealTransition(
                    Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT) && root.token != null) {
                LiveTaskTransaction transactions = new LiveTaskTransaction();
                Object hide = transactions.create();
                transactions.setHidden(hide, root.token, true);
                window.frameRecoveryRequested = true;
                try { transactions.apply(hide); }
                finally { transactions.show(root.token, true); }
                if (wantsFocus) tasks.focusDisplay(id, host, window.user);
                Log.i("WorkbenchLive", "FRAME_RECOVERY display=" + id + " task=" + root.id);
                return true;
            }
            if (wantsFocus) tasks.focusDisplay(id, host, window.user);
            Log.i("WorkbenchLive", "FRAME_RECOVERY_FOCUS display=" + id + " task=" + root.id);
            return true;
        } catch (Exception | LinkageError failure) {
            Log.w("WorkbenchLive", "Frame recovery failed display=" + id, failure);
            return false;
        }
    }

    synchronized DesktopGestureMonitor.HotReturnResult tryHotReturnFromPhysicalDisplay(
            int foregroundTaskId, String foregroundPackage) {
        if (!stagePresented || windows.isEmpty() || host < 0
                || foregroundTaskId < 0 || foregroundPackage == null || foregroundPackage.isEmpty()) {
            return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
        }
        Window target = null;
        ComponentName targetComponent = null;
        for (Window window : windows.values()) {
            if (window == null || !window.active || !window.surfaceAttached || !window.hasUsableSurface()
                    || window.area != null || window.restoringPhysicalRoot || window.user != ownerUser) {
                continue;
            }
            if (!matchesPhysicalHandoff(window.physicalHandoff, window.displayId(), window.user,
                    foregroundTaskId, window.taskToken)) {
                continue;
            }
            ComponentName component = windowTaskComponent(window);
            if (component != null && foregroundPackage.equals(component.getPackageName())) {
                target = window;
                targetComponent = component;
                break;
            }
        }
        if (target == null || targetComponent == null) {
            return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
        }
        int id = target.displayId();
        boolean movedToVirtual = false;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!tasks.rootsOnDisplay(id).isEmpty()) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            List<LiveTaskCompat.Root> roots = tasks.roots();
            LiveTaskCompat.Root stageRoot = null;
            LiveTaskCompat.Root appRoot = null;
            for (LiveTaskCompat.Root root : roots) {
                if (root.displayId != 0) continue;
                if (isHostRoot(root, host) && root.token != null) {
                    stageRoot = root;
                } else if (root.id == target.taskId && root.userId == target.user
                        && target.taskToken != null && target.taskToken.equals(root.token)
                        && root.visible && root.focused
                        && root.baseActivity != null
                        && foregroundPackage.equals(root.baseActivity.getPackageName())) {
                    appRoot = root;
                }
            }
            if (stageRoot == null || appRoot == null) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            if (!recentTasks.restoreMovedTask(targetComponent, target.taskId, target.taskToken,
                    id, null, false, target.user, null, true, true)) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            LiveTaskCompat.Root arrived = ownedRoot(target, tasks.rootsOnDisplay(id), true);
            if (arrived == null) {
                return DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
            }
            movedToVirtual = true;
            rememberTask(target, arrived);
            syncWindowStatusBarInset(target, arrived);
            target.physicalHandoff = null;
            target.restorePending = false;
            if (LiveFocusPolicy.restoreTaskFocusability(
                    Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                recentTasks.restoreFocusability(arrived.token);
            }
            if (power != null) power.focus(id);
            focusedDisplay = -1;
            final int expectedHostId = stageRoot.id;
            final Object expectedHostToken = stageRoot.token;
            boolean stageFront = LiveTaskHandoff.bringHostStageToFront(expectedHostId, expectedHostToken,
                    () -> verifyHostStageOnMainDisplay(tasks, expectedHostId, expectedHostToken));
            Log.i("WorkbenchLive", "HOT_RETURN_PHYSICAL display=" + id + " task=" + arrived.id
                    + " stage=" + expectedHostId + " stageFront=" + stageFront);
            IStageSession client = playerSession;
            if (stageFront && client != null) {
                try { client.onGestureReturn(id); }
                catch (android.os.RemoteException | RuntimeException ignored) {
                    // A failed callback must not launch the already visible host a second time.
                }
            }
            return stageFront
                    ? DesktopGestureMonitor.HotReturnResult.HANDLED
                    : DesktopGestureMonitor.HotReturnResult.FALLBACK_MOVED;
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Hot return from physical display failed display=" + id, error);
            if (!movedToVirtual) {
                try {
                    LiveTaskCompat check = LiveTaskCompat.connect();
                    if (ownedRoot(target, check.rootsOnDisplay(id), true) != null) {
                        movedToVirtual = true;
                    }
                } catch (Exception | LinkageError ignored) {}
            }
            return movedToVirtual
                    ? DesktopGestureMonitor.HotReturnResult.FALLBACK_MOVED
                    : DesktopGestureMonitor.HotReturnResult.FALLBACK_UNMOVED;
        }
    }

    private LiveTaskCompat.Root verifyHostStageOnMainDisplay(LiveTaskCompat tasks, int expectedHostId,
            Object expectedHostToken) throws ReflectiveOperationException {
        for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(0)) {
            if (isHostRoot(root, expectedHostId)
                    && expectedHostToken != null && expectedHostToken.equals(root.token)) {
                return root;
            }
        }
        return null;
    }

    /** Move one session-owned task to physical display 0 foreground so the user can view protected screens. */
    synchronized Bundle openOnPhysicalDisplay(int id) {
        handoffEpoch++;
        Bundle result = new Bundle();
        Window window = windows.get(id);
        if (window == null) {
            result.putString("detail", "当前窗口尚未打开");
            return result;
        }
        String targetPkg = windowTaskPackage(window);
        if (targetPkg == null) {
            result.putString("detail", "当前窗口信息无效");
            return result;
        }
        cancelActiveTouches(id);
        window.physicalHandoffInProgress = true;
        window.recordSelfMutation(SystemClock.uptimeMillis());
        try {
            if (!window.active) {
                ensureWindowWatchers();
                Bundle resumed = changeActive(new int[]{id}, true, false);
                syncWindowWatchers();
                if (!resumed.getBoolean("success")) {
                    String detail = resumed.getString("detail");
                    result.putString("detail", detail != null && !detail.isEmpty() ? detail : "恢复窗口状态失败");
                    return result;
                }
            }
            TaskHandoff.ForegroundResult handoff = LiveTaskHandoff.openOnPhysicalDisplay(
                    id, window.user, targetPkg, window.taskId, window.taskToken, window.inputTokens,
                    root -> isVisibleHost(root, host));
            if (!handoff.movedToMain || handoff.task == null) {
                result.putString("detail", "未找到可移出的应用窗口");
                return result;
            }
            TaskHandoff.Task moved = handoff.task;
            // Once moveToMain has submitted the move, preserve the original verified reclaim identity
            // and pending state even if post-move verification or bringing to front failed so Stage
            // can safely verify/reclaim or offer tap-to-retry without losing the moved task.
            window.consumeAppliedTopInsetToken();
            int oldTaskId = window.taskId;
            window.taskId = moved.id;
            window.taskToken = moved.token;
            orientationWatcher.trackTask(oldTaskId, moved.id);
            window.restorePending = true;
            window.recordSelfMutation(SystemClock.uptimeMillis());
            focusedDisplay = -1;
            result.putInt("taskId", moved.id);
            result.putBoolean("movedToMain", true);
            if (!handoff.broughtToFront) {
                String message = unwrapErrorMessage(handoff.failure);
                result.putString("detail", message != null && !message.isEmpty() ? message : "未能将应用置顶到原屏幕");
                Log.w("WorkbenchLive", "Open on physical display moved task but failed to bring to front display="
                        + id + " task=" + moved.id + " pkg=" + targetPkg
                        + " user=" + window.user, handoff.failure);
                return result;
            }
            window.physicalHandoff = moved;
            result.putBoolean("success", true);
            Log.i("WorkbenchLive", "OPEN_ON_PHYSICAL display=" + id + " task=" + moved.id
                    + " pkg=" + targetPkg + " user=" + window.user);
        } catch (Exception | LinkageError error) {
            String message = unwrapErrorMessage(error);
            result.putString("detail", message != null && !message.isEmpty() ? message : "暂时无法在原屏幕打开");
            Log.w("WorkbenchLive", "Open on physical display failed display=" + id, error);
        } finally {
            window.physicalHandoffInProgress = false;
            window.recordSelfMutation(SystemClock.uptimeMillis());
        }
        return result;
    }

    private static String unwrapErrorMessage(Throwable error) {
        if (error == null) return null;
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage();
    }

    private void handoffTasksForBackground(List<LiveTaskCompat.Root> snapshot) {
        if (!PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) return;
        handoffEpoch++;
        backgroundHandoffInFlight = true;
        long now = SystemClock.uptimeMillis();
        for (Window window : windows.values()) window.recordSelfMutation(now);
        boolean handedOff = false;
        try {
            Map<Integer, Integer> owned = new java.util.HashMap<>();
            java.util.Set<Object> inputTokens = new java.util.HashSet<>();
            for (Window window : windows.values()) {
                window.consumeAppliedTopInsetToken();
                owned.put(window.displayId(), window.user);
                inputTokens.addAll(window.inputTokens);
            }
            if (!owned.isEmpty()) {
                handedOff = true;
                boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
                List<CrossAppLaunchPolicy.CrossUserBackgroundHandoff> displacedCrossUser = windows.size() > 1
                        && snapshot != null && !snapshot.isEmpty()
                        ? CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                                snapshotWindows(), snapshotRoots(snapshot, true), requireToken)
                        : java.util.Collections.emptyList();
                if (!displacedCrossUser.isEmpty()) {
                    List<TaskHandoff.Task> crossUserTasks = new ArrayList<>(displacedCrossUser.size());
                    boolean anyReplacement = false;
                    for (CrossAppLaunchPolicy.CrossUserBackgroundHandoff item : displacedCrossUser) {
                        crossUserTasks.add(item.task);
                        if (item.replacement) anyReplacement = true;
                    }
                    // Hand off verified cross-user displaced/replacement tasks before ordinary
                    // returnBehind moves their caller root off the source display.
                    LiveTaskHandoff.returnTasksBehind(crossUserTasks, inputTokens);
                    if (anyReplacement) {
                        try {
                            List<LiveTaskCompat.Root> mainRoots = LiveTaskCompat.connect().rootsOnDisplay(0);
                            for (CrossAppLaunchPolicy.CrossUserBackgroundHandoff item : displacedCrossUser) {
                                if (!item.replacement) continue;
                                Window targetWindow = windows.get(item.targetDisplayId);
                                if (targetWindow == null || !item.targetWindowId.equals(targetWindow.windowId)
                                        || targetWindow.user != item.task.user) continue;
                                String targetPkg = windowTaskPackage(targetWindow);
                                if (targetPkg == null) continue;
                                for (LiveTaskCompat.Root moved : mainRoots) {
                                    if (moved != null && moved.displayId == 0
                                            && moved.id == item.task.id
                                            && moved.userId == item.task.user
                                            && item.task.token.equals(moved.token)
                                            && moved.baseActivity != null
                                            && targetPkg.equals(moved.baseActivity.getPackageName())) {
                                        rememberTask(targetWindow, moved);
                                        break;
                                    }
                                }
                            }
                        } catch (Exception | LinkageError verifyError) {
                            Log.w("WorkbenchLive", "Unable to verify cross-user replacement on display 0", verifyError);
                        }
                    }
                    Log.i("WorkbenchLive", "BACKGROUND_HANDOFF_CROSS_USER tasks=" + crossUserTasks.size());
                }
                // Keep paused side-rail tasks hidden while moving them behind display 0;
                // returnBehind clears hidden and restores inputTokens only after ordering them
                // behind the foreground task, avoiding spurious onRestart/onStart splash ads.
                LiveTaskHandoff.returnBehind(owned, inputTokens);
                Log.i("WorkbenchLive", "BACKGROUND_HANDOFF displays=" + owned.keySet());
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to hand off tasks for background", error);
            try {
                LiveWindowActivity.Result restored = LiveWindowActivity.restoreForBackground(
                        new ArrayList<LiveWindowActivity.Window>(windows.values()), new LiveTaskVisibility());
                if (!restored.success) {
                    Log.w("WorkbenchLive", "Unable to release paused tasks for background: " + restored.detail);
                }
            } catch (Exception | LinkageError restoreError) {
                Log.w("WorkbenchLive", "Fallback paused-task restore failed", restoreError);
            }
        } finally {
            backgroundHandoffInFlight = false;
            long endNow = SystemClock.uptimeMillis();
            if (handedOff) lastBackgroundHandoffEndUptimeMs = endNow;
            for (Window window : windows.values()) window.recordSelfMutation(endNow);
        }
    }

    private List<LiveTaskCompat.Root> parkedTaskSnapshot(boolean presented) {
        if (!presented && !windows.isEmpty()) {
            List<LiveTaskCompat.Root> snapshot = java.util.Collections.emptyList();
            try {
                snapshot = LiveTaskCompat.connect().roots();
                for (Window window : windows.values()) {
                    LiveTaskCompat.Root root = ownedRoot(window, snapshot);
                    if (root != null) rememberTask(window, root);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                Log.w("WorkbenchLive", "Unable to read tasks before parking display surfaces", error);
            }
            handoffTasksForBackground(snapshot);
            return snapshot;
        }
        return java.util.Collections.emptyList();
    }

    private ReclaimOutcome resumePresentation(Window window, boolean deferWhenHostHidden,
                                              boolean handoffSettling, long[] revealAtNanos) throws Exception {
        if (!window.surfaceAttached) {
            // If the host recreated its TextureView, rebind() will supply the new queue
            // and finish any task recovery while keeping this display.
            if (!window.surface.isValid()) return ReclaimOutcome.PRESENT;
            if (revealAtNanos != null && revealAtNanos.length > 0 && revealAtNanos[0] == 0L) {
                revealAtNanos[0] = System.nanoTime();
            }
            window.display.setSurface(window.surface);
            window.surfaceAttached = true;
        }
        if (!window.restorePending) return ReclaimOutcome.PRESENT;

        LiveTaskCompat tasks = LiveTaskCompat.connect();
        boolean canReclaim = isHostVisible(tasks) && !(deferWhenHostHidden && handoffSettling);
        ReclaimOutcome outcome = reclaimWindowTask(window, tasks, canReclaim, revealAtNanos);
        if (outcome == ReclaimOutcome.HOST_NOT_VISIBLE && deferWhenHostHidden) return outcome;
        if (outcome != ReclaimOutcome.PRESENT && outcome != ReclaimOutcome.RECLAIMED)
            throw new IllegalStateException("无法核实当前应用任务");
        window.restorePending = false;
        return outcome;
    }

    private ReclaimOutcome reclaimWindowTask(Window window, LiveTaskCompat tasks, boolean hostVisible)
            throws Exception {
        return reclaimWindowTask(window, tasks, hostVisible, null);
    }

    private ReclaimOutcome reclaimWindowTask(Window window, LiveTaskCompat tasks, boolean hostVisible,
                                             long[] revealAtNanos)
            throws Exception {
        int id = window.displayId();
        if (window.restoringPhysicalRoot) return ReclaimOutcome.MISSING;
        TaskHandoff.Task handoff = window.physicalHandoff;
        List<LiveTaskCompat.Root> destination = tasks.rootsOnDisplay(id);
        if (hostVisible) window.physicalHandoff = null;
        LiveTaskCompat.Root root = ownedRoot(window, destination);
        if (root != null) {
            rememberTask(window, root);
            syncWindowStatusBarInset(window, root);
            return pauseForPresentation(window, null) ? ReclaimOutcome.PRESENT : ReclaimOutcome.MISSING;
        }
        if (destination.isEmpty()) {
            if (!hostVisible) return ReclaimOutcome.HOST_NOT_VISIBLE;
            ComponentName component = windowTaskComponent(window);
            boolean hotPhysicalReturn = matchesPhysicalHandoff(
                    handoff, id, window.user, window.taskId, window.taskToken);
            if (component != null && recentTasks.restoreMovedTask(
                    component, window.taskId, window.taskToken, id, window.area, !window.active, window.user,
                    revealAtNanos, hotPhysicalReturn)) {
                root = ownedRoot(window, tasks.rootsOnDisplay(id), true);
                if (root != null) {
                    rememberTask(window, root);
                    syncWindowStatusBarInset(window, root);
                    // The Stage requests focus after the restore reply. Waking the
                    // display here can black out the game during Surface reattachment.
                    if (window.active && LiveFocusPolicy.restoreTaskFocusability(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                        recentTasks.restoreFocusability(root.token);
                    }
                    Log.i("WorkbenchLive", "STAGE_RECLAIM display=" + id + " task=" + root.id);
                    return pauseForPresentation(window, root.token) ? ReclaimOutcome.RECLAIMED : ReclaimOutcome.MISSING;
                }
            } else if (component != null && matchesPhysicalHandoff(handoff, id, window.user, window.taskId, window.taskToken)) {
                if (!window.active || !window.hasUsableSurface()) {
                    window.physicalHandoff = handoff;
                    return ReclaimOutcome.MISSING;
                }
                List<LiveTaskCompat.Root> roots = tasks.roots();
                if (physicalRootFinishing(handoff, roots)) {
                    // Stage can resume before the exiting task has left display 0. Keep the
                    // exact identity for the bounded resume retry, never launch over it.
                    window.physicalHandoff = handoff;
                    return ReclaimOutcome.MISSING;
                }
                if (!canReopenPhysicalRoot(handoff, component.getPackageName(), roots))
                    return ReclaimOutcome.MISSING;
                if (!window.recovery.tryBeginFocusRecovery(SystemClock.uptimeMillis())) {
                    window.physicalHandoff = handoff;
                    return ReclaimOutcome.MISSING;
                }
                // A root Back can finish the task outright. Reuse this display, never another
                // same-package task, and keep the potentially slow cold launch off the Binder lock.
                String windowId = window.windowId;
                window.restoringPhysicalRoot = true;
                recoveryScheduler.execute(() -> recoverEmptyDisplay(id, window, windowId, -1,
                        "PHYSICAL_ROOT_RESTORE", handoff));
            }
        }
        return ReclaimOutcome.MISSING;
    }

    static boolean matchesPhysicalHandoff(TaskHandoff.Task handoff, int displayId, int user, int taskId, Object token) {
        return handoff != null && handoff.display == displayId && handoff.user == user
                && handoff.id == taskId && handoff.token != null && handoff.token.equals(token);
    }

    static boolean physicalRootFinishing(TaskHandoff.Task handoff, List<LiveTaskCompat.Root> roots) {
        for (LiveTaskCompat.Root root : roots) {
            if (root.id == handoff.id && root.displayId == 0 && root.userId == handoff.user
                    && handoff.token.equals(root.token) && root.topActivity == null) return true;
        }
        return false;
    }

    static boolean canReopenPhysicalRoot(TaskHandoff.Task handoff, String pkg, List<LiveTaskCompat.Root> roots) {
        if (handoff == null || handoff.token == null || handoff.id < 0 || handoff.display <= 0
                || pkg == null || roots == null) return false;
        for (LiveTaskCompat.Root root : roots) {
            if (root.displayId == handoff.display || root.id == handoff.id || handoff.token.equals(root.token))
                return false;
            if (root.userId == handoff.user && ((root.baseActivity != null && pkg.equals(root.baseActivity.getPackageName()))
                    || (root.topActivity != null && pkg.equals(root.topActivity.getPackageName())))) return false;
        }
        return true;
    }

    private boolean pauseForPresentation(Window window, Object reclaimedToken) {
        if (window.active || !PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) return true;
        try {
            Object reveal = reclaimedToken != null && window.area == null && window.surfaceAttached
                    && StageReclaimPolicy.needsRevealBeforePause(Build.MANUFACTURER, Build.DEVICE,
                            Build.VERSION.SDK_INT, window.restorePending) ? reclaimedToken : null;
            LiveWindowActivity.Result paused = LiveWindowActivity.reapplyActive(
                    new ArrayList<LiveWindowActivity.Window>(windows.values()),
                    new int[]{window.displayId()}, false, new LiveTaskVisibility(reveal));
            if (paused.success) return true;
            // A failed hide may roll back to an active window.
            if (window.active && stagePresented) ensureWindowWatchers();
            window.restorePending = true;
            Log.w("WorkbenchLive", "Unable to restore paused presentation: " + paused.detail);
        } catch (Exception | LinkageError error) {
            window.restorePending = true;
            Log.w("WorkbenchLive", "Unable to restore paused presentation", error);
        }
        return false;
    }

    private static LiveTaskCompat.Root ownedRoot(Window window, List<LiveTaskCompat.Root> roots) {
        return ownedRoot(window, roots, window.restorePending);
    }

    private static LiveTaskCompat.Root ownedRoot(Window window, List<LiveTaskCompat.Root> roots,
                                                 boolean requireExactIfKnown) {
        String taskPkg = windowTaskPackage(window);
        if (taskPkg == null) return null;
        if (!PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT)) {
            LiveTaskCompat.Root candidate = null;
            boolean ambiguous = false;
            for (LiveTaskCompat.Root root : roots) {
                if (root.displayId != window.displayId() || root.userId != window.user
                        || root.baseActivity == null
                        || !taskPkg.equals(root.baseActivity.getPackageName())) continue;
                if (root.id == window.taskId) return root;
                if (candidate != null) ambiguous = true;
                candidate = root;
            }
            return ambiguous ? null : candidate;
        }
        return matchOwnedRoot(
                window.displayId(),
                window.user,
                taskPkg,
                window.taskId,
                window.taskToken,
                requireExactIfKnown,
                roots,
                root -> root.baseActivity == null ? null : root.baseActivity.getPackageName());
    }

    static LiveTaskCompat.Root matchOwnedRoot(int displayId, int userId, String packageName,
                                              int expectedTaskId, Object expectedToken,
                                              boolean requireExactIfKnown,
                                              List<LiveTaskCompat.Root> roots,
                                              LiveTaskHandoff.PackageResolver packageResolver) {
        if (packageName == null || roots == null || packageResolver == null) return null;
        boolean hasExpectedId = expectedTaskId >= 0;
        boolean hasExpectedToken = expectedToken != null;
        if (requireExactIfKnown && hasExpectedId != hasExpectedToken) return null;
        boolean hasExpectedIdentity = hasExpectedId && hasExpectedToken;
        LiveTaskCompat.Root found = null;
        boolean ambiguous = false;
        for (LiveTaskCompat.Root root : roots) {
            if (root == null || root.displayId != displayId || root.userId != userId || root.token == null) continue;
            if (!packageName.equals(packageResolver.packageName(root))) continue;
            if (hasExpectedIdentity) {
                if (root.id == expectedTaskId && Objects.equals(expectedToken, root.token)) {
                    return root;
                }
                if (requireExactIfKnown) continue;
            }
            if (found != null) ambiguous = true;
            found = root;
        }
        if (requireExactIfKnown && hasExpectedIdentity) return null;
        return ambiguous ? null : found;
    }

    private void rememberTask(Window window, LiveTaskCompat.Root task) {
        int previous = window.taskId;
        window.taskId = task.id;
        window.taskToken = task.token;
        if (task.baseActivity != null) {
            String basePkg = task.baseActivity.getPackageName();
            String launchPkg = windowPackageName(window);
            if (LiveLaunchPolicy.matchesRuntimePackage(launchPkg, basePkg)) {
                window.taskPackage = basePkg;
            }
        }
        window.recordSelfMutation(SystemClock.uptimeMillis());
        orientationWatcher.trackTask(previous, task.id);
    }

    private void onTrackedTaskEvent(int taskId, int reportedDisplayId,
                                    ExternalTaskActivationPolicy.EventKind kind) {
        if (taskId < 0 || !stagePresented || backgroundHandoffInFlight) return;
        PendingExternalActivation existing = pendingExternalActivations.get(taskId);
        if (existing != null) {
            existing.merge(kind);
            return;
        }
        PendingExternalActivation created = new PendingExternalActivation(kind);
        PendingExternalActivation raced = pendingExternalActivations.putIfAbsent(taskId, created);
        if (raced != null) {
            raced.merge(kind);
            return;
        }
        try {
            recoveryScheduler.schedule(() -> {
                PendingExternalActivation entry = pendingExternalActivations.remove(taskId);
                if (entry != null) {
                    processExternalTaskActivation(taskId, entry.kind, entry.receivedAtMs);
                }
            }, ExternalTaskActivationPolicy.EVENT_COALESCE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (RuntimeException rejected) {
            pendingExternalActivations.remove(taskId, created);
        }
    }

    private void processExternalTaskActivation(int taskId, ExternalTaskActivationPolicy.EventKind kind, long receivedAtMs) {
        synchronized (handoffLock) {
            final Window target;
            final ExternalTaskActivationPolicy.WindowState state;
            final boolean presentedSnapshot;
            final boolean handoffInFlightSnapshot;
            final int focusedSnapshot;
            final long startEpoch;
            final ComponentName targetComponent;
            final LiveCanvasArea targetArea;
            final int targetUser;
            final java.util.Set<Object> targetInputTokens;
            synchronized (this) {
                target = findWindowByTaskId(taskId);
                presentedSnapshot = stagePresented;
                handoffInFlightSnapshot = backgroundHandoffInFlight;
                focusedSnapshot = focusedDisplay;
                startEpoch = handoffEpoch;
                if (target == null || !presentedSnapshot || handoffInFlightSnapshot) return;
                targetComponent = windowTaskComponent(target);
                if (targetComponent == null) return;
                targetArea = target.area;
                targetUser = target.user;
                targetInputTokens = new java.util.HashSet<>(target.inputTokens);
                state = new ExternalTaskActivationPolicy.WindowState(
                        target.windowId, target.displayId(), targetComponent.getPackageName(),
                        target.user, target.taskId, target.taskToken, target.active,
                        target.surfaceAttached && target.hasUsableSurface(),
                        target.restorePending, target.restoringPhysicalRoot,
                        target.physicalHandoff != null, target.physicalHandoffInProgress,
                        target.lastSelfMutationUptimeMs, target.lastActivationNotifyUptimeMs);
            }
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            if (!ExternalTaskActivationPolicy.canProceed(
                    presentedSnapshot, handoffInFlightSnapshot, receivedAtMs, requireToken, state)) {
                return;
            }
            try {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                boolean hostVisible = isHostVisible(tasks);
                List<LiveTaskCompat.Root> allRoots = tasks.roots();
                ExternalTaskActivationPolicy.Decision decision = ExternalTaskActivationPolicy.decide(
                        presentedSnapshot, hostVisible, handoffInFlightSnapshot, focusedSnapshot,
                        kind, receivedAtMs, requireToken, state, snapshotRoots(allRoots));
                if (decision.action == ExternalTaskActivationPolicy.Action.IGNORE) return;

                if (decision.action == ExternalTaskActivationPolicy.Action.RETURN_FROM_FOCUSED) {
                    final Window source;
                    final String callerPkg;
                    synchronized (this) {
                        source = windows.get(focusedSnapshot);
                        if (source == null || source == target || handoffEpoch != startEpoch
                                || windows.get(decision.displayId) != target || !stagePresented
                                || source.restorePending
                                || source.physicalHandoffInProgress || source.physicalHandoff != null
                                || source.restoringPhysicalRoot) return;
                        callerPkg = windowTaskPackage(source);
                    }
                    if (callerPkg == null) return;
                    Bundle result = handoffCrossAppLaunch(focusedSnapshot, source,
                            callerPkg, allRoots, tasks, decision, startEpoch);
                    if (result == null) return;
                    final IStageSession client;
                    synchronized (this) {
                        if (handoffEpoch != startEpoch || windows.get(decision.displayId) != target
                                || !stagePresented || backgroundHandoffInFlight) return;
                        target.lastActivationNotifyUptimeMs = SystemClock.uptimeMillis();
                        client = playerSession;
                    }
                    if (client != null) client.onExternalWindowActivated(decision.displayId,
                            decision.windowId, result.getBoolean("handoffResumed"),
                            result.getLong("handoffFrameAfterNanos"));
                    return;
                }

                if (decision.action == ExternalTaskActivationPolicy.Action.RECLAIM_HIDDEN_AND_SELECT) {
                    final IStageSession client;
                    final long frameAfterNanos;
                    final LiveTaskCompat.Root arrivedRoot;
                    synchronized (this) {
                        if (handoffEpoch != startEpoch || windows.get(decision.displayId) != target
                                || !stagePresented || backgroundHandoffInFlight || target.restorePending
                                || target.restoringPhysicalRoot || target.physicalHandoff != null
                                || target.physicalHandoffInProgress || !target.hasUsableSurface()
                                || target.active || target.taskId != decision.taskId
                                || (requireToken && !Objects.equals(target.taskToken, decision.taskToken))
                                || !isHostVisible(tasks)) {
                            return;
                        }
                        boolean moved = recentTasks.moveHiddenTaskToEmptyOwnedDisplay(
                                targetComponent, decision.taskId, decision.taskToken,
                                0, decision.displayId, targetArea, targetUser);
                        if (!moved) return;
                        LiveTaskCompat.Root found = null;
                        for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(decision.displayId)) {
                            if (root.id == decision.taskId && root.userId == targetUser
                                    && root.baseActivity != null
                                    && targetComponent.getPackageName().equals(root.baseActivity.getPackageName())
                                    && (!requireToken || Objects.equals(decision.taskToken, root.token))) {
                                found = root;
                                break;
                            }
                        }
                        arrivedRoot = found;
                        if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                            Object primaryToken = arrivedRoot != null ? arrivedRoot.token : decision.taskToken;
                            if (primaryToken != null) {
                                try { recentTasks.restoreFocusability(primaryToken); }
                                catch (Exception | LinkageError ignored) {}
                            }
                            for (Object token : targetInputTokens) {
                                if (token != null && !token.equals(primaryToken)) {
                                    try { recentTasks.restoreFocusability(token); }
                                    catch (Exception | LinkageError ignored) {}
                                }
                            }
                        }
                        if (arrivedRoot != null) rememberTask(target, arrivedRoot);
                        target.active = true;
                        long now = SystemClock.uptimeMillis();
                        target.recordSelfMutation(now);
                        target.lastActivationNotifyUptimeMs = now;
                        focusedDisplay = -1;
                        focusGeneration++;
                        if (power != null) power.focus(decision.displayId);
                        ensureWindowWatchers();
                        frameAfterNanos = System.nanoTime();
                        client = playerSession;
                    }
                    syncWindowStatusBarInset(target, arrivedRoot);
                    Log.i("WorkbenchLive", "EXTERNAL_TASK_RECLAIM display=" + decision.displayId
                            + " window=" + decision.windowId + " task=" + decision.taskId + " event=" + kind);
                    if (client != null) {
                        try {
                            client.onExternalWindowActivated(
                                    decision.displayId, decision.windowId, true, frameAfterNanos);
                        } catch (Exception ignored) {}
                    }
                    return;
                }

                if (decision.action == ExternalTaskActivationPolicy.Action.SELECT_IN_PLACE) {
                    boolean resumed = false;
                    long frameAfterNanos = System.nanoTime();
                    final IStageSession client;
                    synchronized (this) {
                        if (handoffEpoch != startEpoch || windows.get(decision.displayId) != target
                                || !stagePresented || backgroundHandoffInFlight || target.restorePending
                                || target.restoringPhysicalRoot || target.physicalHandoff != null
                                || target.physicalHandoffInProgress || target.taskId != decision.taskId
                                || (requireToken && !Objects.equals(target.taskToken, decision.taskToken))) {
                            return;
                        }
                        if (target.lastSelfMutationUptimeMs != state.lastSelfMutationUptimeMs
                                || target.active != state.active || focusedDisplay != focusedSnapshot) return;
                        if (decision.needsResume && !target.active) {
                            ensureWindowWatchers();
                            Bundle wake = changeActive(new int[]{decision.displayId}, true, true, false);
                            syncWindowWatchers();
                            if (!wake.getBoolean("success")) return;
                            resumed = true;
                            frameAfterNanos = System.nanoTime();
                        }
                        long now = SystemClock.uptimeMillis();
                        target.recordSelfMutation(now);
                        target.lastActivationNotifyUptimeMs = now;
                        if (power != null) power.focus(decision.displayId);
                        client = playerSession;
                    }
                    Log.i("WorkbenchLive", "EXTERNAL_TASK_SELECT display=" + decision.displayId
                            + " window=" + decision.windowId + " task=" + decision.taskId
                            + " resumed=" + resumed + " event=" + kind);
                    if (client != null) {
                        try {
                            client.onExternalWindowActivated(
                                    decision.displayId, decision.windowId, resumed, frameAfterNanos);
                        } catch (Exception ignored) {}
                    }
                }
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "Unable to handle external task activation task=" + taskId, error);
            }
        }
    }

    private Window findWindowByTaskId(int taskId) {
        if (taskId < 0) return null;
        for (Window window : windows.values()) {
            if (window != null && window.taskId == taskId) return window;
        }
        return null;
    }
    private Bundle changeActive(int[] displayIds,boolean active,boolean wake){
        return changeActive(displayIds,active,wake,false);
    }
    private Bundle changeActive(int[] displayIds,boolean active,boolean wake,boolean force){
        if(!PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)){
            Bundle unsupported=new Bundle();
            unsupported.putBoolean("success",active);
            unsupported.putString("detail",active?"当前系统版本保持窗口活跃":"当前系统版本不支持暂停侧栏窗口");
            return unsupported;
        }
        if(!active&&displayIds!=null)for(int id:displayIds)cancelActiveTouches(id);
        long mutationStart = SystemClock.uptimeMillis();
        if (displayIds != null) {
            for (int id : displayIds) {
                Window w = windows.get(id);
                if (w != null) w.recordSelfMutation(mutationStart);
            }
        }
        // Wake sleeping owned virtual displays before applying task reveal transitions so
        // WindowManager / SurfaceFlinger does not drop or stall the first post-wake frame.
        if(active&&wake&&power!=null&&displayIds!=null){
            for(int id:displayIds)if(windows.containsKey(id))power.focus(id);
        }
        LiveWindowActivity.Result changed;
        try{
            int[] target=displayIds==null?null:displayIds.clone();
            List<LiveWindowActivity.Window> list=new ArrayList<LiveWindowActivity.Window>(windows.values());
            LiveTaskVisibility visibility = new LiveTaskVisibility(null,null,windows);
            if (active && stagePresented && !force) {
                changed = LiveWindowActivity.resume(list, target, visibility,
                        () -> reclaimDisplacedTasksBeforeResume(target));
            } else {
                changed = force ? LiveWindowActivity.reapplyActive(list, target, active, visibility)
                        : LiveWindowActivity.setActive(list, target, active, visibility);
            }
        }catch(Exception|LinkageError error){
            Throwable cause=error;while(cause.getCause()!=null)cause=cause.getCause();
            changed=new LiveWindowActivity.Result(false,"窗口状态事务不可用："+cause);
        }
        Bundle result=new Bundle();result.putBoolean("success",changed.success);result.putString("detail",changed.detail);
        result.putBoolean("stateChanged",changed.stateChanged);
        int[] changedDisplays=changed.changedDisplays();
        if(changed.success||changedDisplays.length>0)result.putIntArray("changedDisplays",changedDisplays);
        int[] emptyDisplays=changed.emptyDisplays();
        int[] missing=changed.missingDisplays();
        if(!changed.success&&(emptyDisplays.length>0||missing.length>0)){
            result.putIntArray("emptyDisplays",emptyDisplays);
            result.putIntArray("missingDisplays",missing);
        }
        if (changed.emptyDisplay > 0 && wake && canPresentInput(changed.emptyDisplay)) {
            Window window = windows.get(changed.emptyDisplay);
            if (!window.active) result.putString("emptyWindowId", window.windowId);
        }
        if(changed.success&&active&&wake&&power!=null)for(int id:displayIds)if(windows.containsKey(id))power.focus(id);
        long mutationEnd = SystemClock.uptimeMillis();
        if (displayIds != null) {
            for (int id : displayIds) {
                Window w = windows.get(id);
                if (w != null) w.recordSelfMutation(mutationEnd);
            }
        }
        Log.i("WorkbenchLive","SET_ACTIVE active="+active+" success="+changed.success+" "+changed.detail);
        return result;
    }
    private void restoreBeforeHandoff(List<Window> candidates){
        List<Integer> paused=new ArrayList<>();
        for(Window window:candidates)if(!window.active)paused.add(window.displayId());
        if(paused.isEmpty())return;
        int[] displays=new int[paused.size()];for(int i=0;i<displays.length;i++)displays[i]=paused.get(i);
        Bundle restored=changeActive(displays,true,false);
        if(!restored.getBoolean("success")){
            int[] empty=restored.getIntArray("emptyDisplays");
            if(empty!=null&&empty.length>0){
                int[] surviving=new int[displays.length];
                int count=0;
                for(int id:displays){
                    boolean missing=false;
                    for(int emptyId:empty)if(emptyId==id){missing=true;break;}
                    if(!missing)surviving[count++]=id;
                }
                if(count>0)restored=changeActive(java.util.Arrays.copyOf(surviving,count),true,false);
            }
        }
        if(!restored.getBoolean("success"))Log.w("WorkbenchLive","Unable to restore paused tasks before handoff: "+restored.getString("detail"));
    }

    /** Return one owned window to the background without terminating any application tasks. */
    synchronized boolean returnWindow(int id, String expectedWindowId) {
        handoffEpoch++;
        hibernateEpoch++;
        if (id <= 0 || expectedWindowId == null || expectedWindowId.isEmpty()) return false;
        Window window = windows.get(id);
        if (window == null) {
            StageReclaimPolicy.HibernationState.Entry<Window> hibernated =
                    windowState.findHibernated(id, expectedWindowId);
            if (hibernated != null) {
                dropHibernatedWindow(hibernated.window, false);
                Log.i("WorkbenchLive", "RETURN_HIBERNATED oldDisplay=" + id + " window=" + expectedWindowId);
                return true;
            }
            windowState.clearDropped(expectedWindowId);
            return !windowState.containsWindowId(expectedWindowId);
        }
        if (!expectedWindowId.equals(window.windowId)) return false;
        cancelActiveTouches(id);
        if (!clearWindowStatusBarInset(window, id)) return false;
        Map<Integer, Integer> owned = java.util.Collections.singletonMap(id, window.user);
        LegacyHandoff legacy = null;
        try {
            if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                if (!window.active && !changeActive(new int[]{id}, true, false).getBoolean("success"))
                    return false;
                LiveTaskHandoff.returnBehind(owned, window.inputTokens);
            } else {
                legacy = prepareLegacyHandoff(owned, true);
                if (!legacy.success) return false;
            }
            return LiveStageCleanup.WINDOW_RETURNED.equals(remove(id, false));
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to return window display=" + id, error);
            return false;
        } finally {
            if (legacy != null) restoreLegacyForeground(legacy);
        }
    }

    synchronized String remove(int id) {
        handoffEpoch++;
        return remove(id,true);
    }

    /** Non-destructive release for a verified-empty display: never removes tasks or force-stops apps. */
    synchronized Bundle releaseEmpty(int id) {
        Bundle result = new Bundle();
        Window window = windows.get(id);
        if (window == null) {
            StageReclaimPolicy.HibernationState.Entry<Window> hibernated = windowState.findHibernated(id, null);
            if (hibernated != null) {
                dropHibernatedWindow(hibernated.window, false);
                Log.i("WorkbenchLive", "RELEASE_EMPTY_HIBERNATED oldDisplay=" + id
                        + " window=" + hibernated.windowId);
                result.putBoolean("success", true);
                result.putBoolean("released", true);
                result.putBoolean("alreadyRemoved", false);
                return result;
            }
        }
        EmptyDisplayRecovery.ReleaseStatus status = EmptyDisplayRecovery.releaseIfEmpty(
                new EmptyDisplayRecovery.ReleaseBackend() {
                    @Override public boolean ownsDisplay() {
                        return window != null;
                    }

                    @Override public boolean isDisplayEmpty() throws Exception {
                        return LiveTaskCompat.connect().rootsOnDisplay(id).isEmpty();
                    }

                    @Override public boolean clearInset() {
                        if (window == null) return true;
                        Object appliedToken = window.appliedInsetToken;
                        if (appliedToken == null) return true;
                        if (clearWindowStatusBarInset(window, id)) return true;
                        // Task may already be gone; drop only local tracking when no task lives on this display.
                        LiveTaskTransaction.untrackTopInset(appliedToken);
                        window.consumeAppliedTopInsetToken();
                        return true;
                    }

                    @Override public void releaseDisplayOnly() {
                        cancelActiveTouches(id);
                        touchTracker.forget(id);
                        windowState.removeLive(id);
                        cancelPostResizeRecovery(window);
                        if (focusedDisplay == id) focusedDisplay = -1;
                        if (power != null) power.forget(id);
                        orientationWatcher.forget(window.taskId);
                        secureWindowWatcher.untrackDisplay(id);
                        unregisterIdleWindowWatchers();
                        if (window.surfaceAttached) {
                            try { window.display.setSurface(null); } catch (Exception ignored) {}
                            window.surfaceAttached = false;
                        }
                        try { window.display.release(); }
                        finally {
                            if (window.area != null) window.area.close();
                            window.surface.release();
                        }
                        Log.i("WorkbenchLive", "RELEASE_EMPTY display=" + id + " window=" + window.windowId);
                    }
                });
        if (status == EmptyDisplayRecovery.ReleaseStatus.RELEASED
                || status == EmptyDisplayRecovery.ReleaseStatus.ALREADY_REMOVED) {
            result.putBoolean("success", true);
            result.putBoolean("released", status == EmptyDisplayRecovery.ReleaseStatus.RELEASED);
            result.putBoolean("alreadyRemoved", status == EmptyDisplayRecovery.ReleaseStatus.ALREADY_REMOVED);
            return result;
        }
        result.putBoolean("success", false);
        if (status == EmptyDisplayRecovery.ReleaseStatus.OCCUPIED) {
            result.putBoolean("occupied", true);
            result.putString("detail", "显示器已重新出现应用任务");
            Log.i("WorkbenchLive", "RELEASE_EMPTY_ABORTED display=" + id + " reason=occupied");
        } else {
            result.putString("detail", "无法核实显示器为空");
            Log.w("WorkbenchLive", "RELEASE_EMPTY_ABORTED display=" + id + " reason=" + status);
        }
        return result;
    }
    private String remove(int id,boolean keepHost) {
        return remove(id,keepHost,false);
    }
    private String remove(int id,boolean keepHost,boolean force) {
        boolean effectiveForce = force && PlatformCapabilities.usesLegacyForcedCleanup(Build.VERSION.SDK_INT);
        if (effectiveForce && !keepHost) return forceRemove(id);
        cancelActiveTouches(id);
        touchTracker.forget(id);
        Window window=windows.get(id);
        if (window == null) {
            StageReclaimPolicy.HibernationState.Entry<Window> hibernatedEntry = windowState.findHibernated(id, null);
            if (hibernatedEntry != null) {
                Window hibernated = hibernatedEntry.window;
                if (keepHost) {
                    String targetPackage = windowTaskPackage(hibernated);
                    LiveTaskTermination.Result terminated = terminateHibernatedWindowTasks(hibernated);
                    windowState.removeHibernated(hibernated.windowId);
                    orientationWatcher.forget(hibernated.taskId);
                    if (hibernated.surface != null) {
                        try { hibernated.surface.release(); } catch (Exception ignored) {}
                    }
                    Log.i("WorkbenchLive", "CLOSE_HIBERNATED oldDisplay=" + id + " window=" + hibernated.windowId
                            + " pkg=" + targetPackage + " user=" + hibernated.user
                            + " removedTasks=" + terminated.removedTasks
                            + " forceStopped=" + terminated.forceStopped);
                    return LiveStageCleanup.WINDOW_CLOSED;
                }
                dropHibernatedWindow(hibernated, false);
                Log.i("WorkbenchLive", "RETURN_HIBERNATED oldDisplay=" + id + " window=" + hibernated.windowId);
                return LiveStageCleanup.WINDOW_RETURNED;
            }
            return LiveStageCleanup.WINDOW_REMOVED;
        }
        boolean insetCleared=clearWindowStatusBarInset(window,id);
        if(!keepHost){
            if(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(insetCleared,true)){
                Log.w("WorkbenchLive","ABORT_CLOSE display="+id+" reason=synthetic top inset removal failed");
                return LiveStageCleanup.INSET_CLEAR_FAILED;
            }
            windowState.removeLive(id);
            cancelPostResizeRecovery(window);
            if(focusedDisplay==id)focusedDisplay=-1;
            if(power!=null)power.forget(id);
            orientationWatcher.forget(window.taskId);
            secureWindowWatcher.untrackDisplay(id);
            unregisterIdleWindowWatchers();
            try { window.display.release(); }
            finally { if(window.area!=null)window.area.close();window.surface.release(); }
            if (window.additionalTarget != null) {
                recentTasks.returnedInstances.remember(window.additionalTarget, window.taskId, window.taskToken);
            }
            Log.i("WorkbenchLive","CLOSE display="+id);
            return LiveStageCleanup.WINDOW_RETURNED;
        }
        String targetPackage=windowTaskPackage(window);
        LiveTaskTermination.Result terminated=terminateWindowTasks(id,window);
        if(!insetCleared&&terminated.needsFallbackHandoff){
            insetCleared=clearWindowStatusBarInset(window,id);
        }
        if(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(insetCleared,terminated.needsFallbackHandoff)){
            Log.w("WorkbenchLive","ABORT_CLOSE display="+id+" pkg="+targetPackage
                    +" reason=inset removal and task termination both failed; keeping display for retry");
            return LiveStageCleanup.INSET_CLEAR_FAILED;
        }
        if(!insetCleared&&!terminated.needsFallbackHandoff){
            // Task was terminated/removed so no live container can escape to Display 0; drop stale token.
            Object staleToken=window.consumeAppliedTopInsetToken();
            if(staleToken!=null)LiveTaskTransaction.untrackTopInset(staleToken);
            if(window.taskToken!=null)LiveTaskTransaction.untrackTopInset(window.taskToken);
        }
        LegacyHandoff legacyHandoff = null;
        if (terminated.needsFallbackHandoff && !PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
            legacyHandoff = prepareLegacyHandoff(java.util.Collections.singletonMap(id, window.user), false);
            if (!legacyHandoff.success) {
                Log.w("WorkbenchLive", "Legacy single-window handoff failed; releasing display best effort display=" + id);
            }
        } else if (terminated.needsFallbackHandoff) {
            // Keep ownership, watchers and the surface intact if a live PiP prevents release.
            try { LiveTaskHandoff.returnBehind(java.util.Collections.singletonMap(id,window.user),window.inputTokens); }
            catch (LiveTaskHandoff.PinnedTaskBlocked blocked) {
                Log.w("WorkbenchLive", "Keeping pinned window display=" + id, blocked);
                return blocked.getMessage();
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive","Unable to return remaining task behind host",error);
            }
        }
        windowState.removeLive(id);
        cancelPostResizeRecovery(window);
        if(focusedDisplay==id)focusedDisplay=-1;
        if(power!=null)power.forget(id);
        orientationWatcher.forget(window.taskId);
        secureWindowWatcher.untrackDisplay(id);
        unregisterIdleWindowWatchers();
        if (window.surfaceAttached) {
            try { window.display.setSurface(null); } catch (Exception ignored) {}
            window.surfaceAttached = false;
        }
        try { window.display.release(); }
        finally { if(window.area!=null)window.area.close();window.surface.release(); }
        if (legacyHandoff != null) restoreLegacyForeground(legacyHandoff);
        Log.i("WorkbenchLive","CLOSE display="+id+" pkg="+targetPackage+" user="+window.user
                +" removedTasks="+terminated.removedTasks+" forceStopped="+terminated.forceStopped
                +" fallbackHandoff="+terminated.needsFallbackHandoff);
        return "应用已关闭";
    }

    private LiveTaskTermination.Result terminateWindowTasks(int ownedDisplayId, Window window) {
        String launchPackage = windowPackageName(window);
        String targetPackage = windowTaskPackage(window);
        boolean delegated = targetPackage != null && !targetPackage.equals(launchPackage);
        List<TaskTerminationPolicy.PeerWindow> peers = new ArrayList<>();
        java.util.Set<Integer> remainingTaskIds = new java.util.HashSet<>();
        collectPeerTerminationGuards(window, peers, remainingTaskIds);
        return LiveTaskTermination.terminate(
                ownedDisplayId, targetPackage, window.user, window.taskId, peers, remainingTaskIds, !delegated);
    }

    private LiveTaskTermination.Result terminateHibernatedWindowTasks(Window hibernated) {
        String launchPackage = windowPackageName(hibernated);
        String targetPackage = windowTaskPackage(hibernated);
        boolean delegated = targetPackage != null && !targetPackage.equals(launchPackage);
        List<TaskTerminationPolicy.PeerWindow> peers = new ArrayList<>();
        java.util.Set<Integer> remainingTaskIds = new java.util.HashSet<>();
        collectPeerTerminationGuards(hibernated, peers, remainingTaskIds);
        return LiveTaskTermination.terminateHibernated(
                targetPackage, hibernated.user, hibernated.taskId, hibernated.taskToken,
                peers, remainingTaskIds, !delegated);
    }

    private void collectPeerTerminationGuards(Window closing,
                                              List<TaskTerminationPolicy.PeerWindow> peers,
                                              java.util.Set<Integer> remainingTaskIds) {
        for (Window other : windowState.allWindows()) {
            if (other == closing) continue;
            String otherLaunchPkg = windowPackageName(other);
            String otherTaskPkg = windowTaskPackage(other);
            if (otherLaunchPkg != null) peers.add(new TaskTerminationPolicy.PeerWindow(otherLaunchPkg, other.user));
            if (otherTaskPkg != null && !otherTaskPkg.equals(otherLaunchPkg)) {
                peers.add(new TaskTerminationPolicy.PeerWindow(otherTaskPkg, other.user));
            }
            if (other.taskId >= 0) remainingTaskIds.add(other.taskId);
        }
    }

    private String forceRemove(int id) {
        if (!PlatformCapabilities.usesLegacyForcedCleanup(Build.VERSION.SDK_INT)) {
            return remove(id, false, false);
        }
        Window window = windows.get(id);
        if (window == null) return LiveStageCleanup.WINDOW_REMOVED;
        try { cancelActiveTouches(id); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force touch cleanup failed", error); }
        touchTracker.forget(id);
        windowState.removeLive(id);
        try { cancelPostResizeRecovery(window); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force resize cleanup failed", error); }
        if (focusedDisplay == id) focusedDisplay = -1;
        if (power != null) power.forget(id);
        orientationWatcher.forget(window.taskId);
        secureWindowWatcher.untrackDisplay(id);
        unregisterIdleWindowWatchers();
        try { window.display.release(); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force display release failed", error); }
        if (window.area != null) {
            try { window.area.close(); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force area release failed", error); }
        }
        try { window.surface.release(); } catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Force surface release failed", error); }
        Log.i("WorkbenchLive", "FORCE_CLOSE display=" + id);
        return LiveStageCleanup.WINDOW_RETURNED;
    }

    Bundle memory() {
        java.util.Set<String> packages = new java.util.LinkedHashSet<>();
        for (Window window : windows.values()) {
            String pkg = windowTaskPackage(window);
            if (pkg != null) packages.add(pkg);
        }
        return MemorySampler.sample(context, packages);
    }

    // A manual refresh supplies a fresh handle for the same queue. Detaching first
    // can power the display off and stop the app even if both calls run back to back.
    synchronized boolean refreshSurface(int id,String windowId,Surface surface){
        Window w=windows.get(id);
        if(w==null||!w.windowId.equals(windowId)||!canPresentInput(id)||!w.active
                ||!w.hasUsableSurface()||surface==null||!surface.isValid())return false;
        w.display.setSurface(surface);
        Surface old=w.surface;
        w.surface=surface;
        old.release();
        return true;
    }

    synchronized Bundle rebind(String component,Surface surface){
        Bundle result=new Bundle();boolean adopted=false;
        hibernateEpoch++;
        try{
            if(surface==null||!surface.isValid())throw new IllegalArgumentException("画面 Surface 不可用");
            for(Window w:windows.values())if(w.windowId.equals(component)){
                cancelActiveTouches(w.displayId());
                if (w.surfaceAttached) {
                    w.display.setSurface(null);
                    w.surfaceAttached = false;
                }
                long[] revealAtNanos = { System.nanoTime() };
                if (stagePresented) {
                    w.display.setSurface(surface);
                    w.surfaceAttached = true;
                }
                Surface old = w.surface;
                w.surface = surface;
                adopted = true;
                old.release();
                if (stagePresented) resumePresentation(w, false, false, revealAtNanos);
                result.putBoolean("success",true);result.putBoolean("reusedTask",true);result.putInt("displayId",w.display.getDisplay().getDisplayId());
                result.putLong("frameAfterNanos", revealAtNanos[0]);
                result.putInt("bufferEdge",w.area==null?0:w.area.bufferEdge());
                result.putString("detail","已恢复应用画面");System.out.println("REBIND display="+w.display.getDisplay().getDisplayId()+" "+component);return result;
            }
            StageReclaimPolicy.HibernationState.Entry<Window> hibernatedEntry =
                    windowState.getHibernatedByWindowId(component);
            if (hibernatedEntry != null) {
                Window hibernated = hibernatedEntry.window;
                Surface old = hibernated.surface;
                hibernated.surface = surface;
                adopted = true;
                if (old != null) old.release();
                long[] revealAtNanos = { System.nanoTime() };
                int previousDisplayId = hibernatedEntry.oldDisplayId;
                TaskHandoff.Task previousPhysicalHandoff = hibernated.physicalHandoff;
                int targetDisplayId = previousDisplayId;
                if (stagePresented) {
                    targetDisplayId = materializeHibernatedWindow(hibernated);
                    syncWindowWatchers();
                    try {
                        resumePresentation(hibernated, false, false, revealAtNanos);
                    } catch (Exception | LinkageError resumeError) {
                        rollbackMaterializedWindow(hibernated, targetDisplayId, previousDisplayId,
                                previousPhysicalHandoff);
                        throw resumeError;
                    }
                    if (hibernated.imePolicy.phoneImeFailed(imeOnPhone)) result.putBoolean("phoneImeFailed", true);
                }
                result.putBoolean("success", true);
                result.putBoolean("reusedTask", true);
                result.putInt("displayId", targetDisplayId);
                result.putLong("frameAfterNanos", revealAtNanos[0]);
                result.putInt("bufferEdge", hibernated.area == null ? 0 : hibernated.area.bufferEdge());
                result.putString("detail", "已恢复应用画面");
                System.out.println("REBIND_HIBERNATED display=" + targetDisplayId + " " + component);
                return result;
            }
            throw new IllegalStateException("应用窗口已移出");
        }catch(Exception | LinkageError e){result.putString("detail",e.toString());Log.e("WorkbenchLive","Surface rebind failed",e);return result;}
        finally{if(!adopted&&surface!=null)surface.release();}
    }

    // Resize may resume a paused window without going through setLiveWindowsActive.
    // Subscribe before it becomes visible, including when the last active peer just closed.
    private final LiveWindowActivity.BackendFactory resizeVisibility = () -> {
        ensureWindowWatchers();
        return new LiveTaskVisibility(null,null,windows);
    };

    private LiveWindowActivity.Result runResize(List<Window> owned, int[] ids,
                                                LiveWindowActivity.CheckedOperation operation) {
        LiveWindowActivity.Result result = LiveWindowActivity.runResumed(owned, ids, resizeVisibility, operation);
        if (!result.success) unregisterIdleWindowWatchers();
        return result;
    }

    Bundle resizeOne(int id,int width,int height,int density,boolean fullscreen){
        Bundle result=new Bundle();result.putBoolean("resumed",false);Window w=windows.get(id);
        try{
            if(w==null||!CanvasSize.validLiveBounds(width,height)||density<100||density>640)throw new IllegalArgumentException("窗口参数无效");
            if (!stagePresented) throw new IllegalStateException("工作台已暂离");
            boolean sizeChanged=w.width!=width||w.height!=height;
            boolean changed=sizeChanged||w.density!=density;long[] frameAfter={0};
            LiveWindowActivity.Result resized=runResize(
                    new ArrayList<>(windows.values()),new int[]{id},()->{
                        if(changed)frameAfter[0]=w.area==null
                                &&PlatformCapabilities.usesLegacySurfaceReattachOnResize(Build.VERSION.SDK_INT)
                                &&(fullscreen||sizeChanged)
                                ?reattachResizedSurface(w,width,height,density):resizeWindow(w,width,height,density);
                        w.width=width;w.height=height;w.density=density;
                        if(changed)syncWindowStatusBarInset(w,null);
                    });
            for(int display:resized.resumedDisplays())if(display==id)result.putBoolean("resumed",true);
            result.putBoolean("success",resized.success);
            result.putInt("displayId",id);
            if(resized.success&&changed){
                result.putLong("frameAfterNanos",frameAfter[0]);
                schedulePostResizeRecovery(w,id);
            }
            if(!resized.success)result.putString("detail",resized.detail);
        }catch(Exception e){result.putString("detail",e.toString());}return result;
    }
    Bundle reconfigureOne(int id,int width,int height,int density,boolean fullscreen,boolean ignoreSizeRestrictions,
                          SurfaceHandoff handoff){
        Window w=windows.get(id);
        if(w==null||!CanvasSize.validLiveBounds(width,height)||density<100||density>640){
            Bundle invalid=new Bundle();invalid.putString("detail","窗口参数无效");return invalid;
        }
        if(!stagePresented){
            Bundle parked=new Bundle();parked.putString("detail","工作台已暂离");return parked;
        }
        boolean targetIgnore=Build.VERSION.SDK_INT>=36&&ignoreSizeRestrictions&&w.area==null;
        if(Build.VERSION.SDK_INT<36||w.area!=null||w.ignoreSizeRestrictions==targetIgnore){
            return resizeOne(id,width,height,density,fullscreen);
        }
        Bundle result=new Bundle();result.putBoolean("resumed",false);
        int[] resultingDisplay={id};
        long[] frameAfter={0};
        try{
            LiveWindowActivity.Result swapped=runResize(
                    new ArrayList<>(windows.values()),new int[]{id},()->{
                        ComponentName component=ComponentName.unflattenFromString(w.component);
                        LiveTaskCompat tasks=LiveTaskCompat.connect();
                        List<LiveTaskCompat.Root> currentRoots=tasks.rootsOnDisplay(id);
                        LiveTaskCompat.Root root=currentRoots.size()==1?ownedRoot(w,currentRoots):null;
                        if(component==null||!isHostVisible(tasks)||root==null||root.token==null||w.surface==null||!w.surface.isValid()){
                            if(w.width!=width||w.height!=height||w.density!=density){
                                frameAfter[0]=resizeWindow(w,width,height,density);
                                w.width=width;w.height=height;w.density=density;
                                syncWindowStatusBarInset(w,root);
                            }
                            return;
                        }
                        VirtualDisplay oldDisplay=w.display;
                        Object wm=windowManagerCached();
                        boolean oldTrusted=LiveDisplay.isTrusted(oldDisplay);
                        if(oldTrusted)setDisplayImePolicy(wm,id,2);
                        boolean wasAttached;
                        synchronized(LiveWindowEngine.this){
                            wasAttached=w.surfaceAttached;
                            if(wasAttached){
                                oldDisplay.setSurface(null);
                                w.surfaceAttached=false;
                            }
                        }
                        long detachedAt=android.os.SystemClock.uptimeMillis();
                        VirtualDisplay newDisplay=null;
                        boolean attaching=false;
                        boolean committed=false;
                        try{
                            DisplayManager dm=context.getSystemService(DisplayManager.class);
                            LiveDisplay.Created createdDisplay=LiveDisplay.createResult(
                                    dm,component.getPackageName(),width,height,density,
                                    null,virtualDisplayFlagsForDevice(),targetIgnore,playerSession,
                                    oldDisplay.getDisplay().getRefreshRate());
                            newDisplay=createdDisplay==null?null:createdDisplay.display;
                            boolean ignoreSizeApplied=createdDisplay!=null&&createdDisplay.ignoreSizeRestrictionsApplied;
                            if(newDisplay==null)throw new IllegalStateException("系统未创建应用显示器");
                            int newId=newDisplay.getDisplay().getDisplayId();
                            secureWindowWatcher.trackDisplay(newId);
                            boolean newTrusted=LiveDisplay.isTrusted(newDisplay);
                            LiveImePolicy newIme = LiveImePolicy.configure(newTrusted, imeOnPhone,
                                    policy -> setDisplayImePolicy(wm, newId, policy.value));
                            // Only a display replacement reuses the queue across two producers.
                            // Attach before moving the task so a rejected surface can roll back.
                            if(wasAttached){
                                handoff.pause(id,SystemClock.uptimeMillis()-detachedAt);
                                if(windows.get(id)!=w||w.display!=oldDisplay||!stagePresented||!w.active
                                        ||w.surface==null||!w.surface.isValid())
                                    throw new IllegalStateException("显示器切换时画面已失效");
                                attaching=true;
                                newDisplay.setSurface(w.surface);
                            }
                            LiveTaskTransaction transactions=new LiveTaskTransaction();
                            boolean transitionReveal=LiveCanvasPolicy.needsTaskRevealTransition(
                                    Build.MANUFACTURER,Build.DEVICE,Build.VERSION.SDK_INT);
                            boolean newSecure=LiveDisplay.isSecure(newDisplay);
                            LiveTaskCompat.Root migratedRoot=new LiveDisplayTransfer(tasks,root,newId,new LiveDisplayTransfer.Visibility(){
                                @Override public void hide()throws Exception{
                                    Object tx=transactions.create();
                                    transactions.setHidden(tx,root.token,true);
                                    transactions.apply(tx);
                                }
                                @Override public void show()throws Exception{
                                    transactions.show(root.token,transitionReveal);
                                }
                            }).run(LiveTaskTransaction.ANDROID_LOGGER);
                            synchronized(LiveWindowEngine.this){
                                windowState.removeLive(id);
                                w.display=newDisplay;
                                w.displaySecure=newSecure;
                                w.surfaceAttached=wasAttached;
                                w.width=width;w.height=height;w.density=density;
                                w.ignoreSizeRestrictions=ignoreSizeApplied&&newTrusted;
                                w.imePolicy=newIme;
                                rememberTask(w,migratedRoot);
                                windowState.putLive(newId,w.windowId,w);
                                secureWindowWatcher.untrackDisplay(id);
                                focusedDisplay=-1;
                                if(power!=null)power.forget(id);
                            }
                            committed=true;
                            resultingDisplay[0]=newId;
                            frameAfter[0]=System.nanoTime();
                            // Once published, a cleanup failure must not send the host back to the old ID.
                            try{oldDisplay.release();}
                            catch(RuntimeException | LinkageError error){Log.w("WorkbenchLive","Old display release failed",error);}
                            syncWindowStatusBarInset(w,migratedRoot);
                            Log.i("WorkbenchLive","RECONFIGURE_DISPLAY old="+id+" new="+newId+" ignoreRestrictions="+w.ignoreSizeRestrictions);
                        }finally{
                            if(!committed){
                                if(newDisplay!=null){
                                    secureWindowWatcher.untrackDisplay(newDisplay.getDisplay().getDisplayId());
                                    if(attaching)try{newDisplay.setSurface(null);}catch(Exception ignored){}
                                    try{newDisplay.release();}catch(Exception ignored){}
                                    if(attaching)handoff.pause(id,0);
                                }
                                synchronized(LiveWindowEngine.this){
                                    if(wasAttached&&!w.surfaceAttached&&w.surface!=null&&w.surface.isValid()){
                                        oldDisplay.setSurface(w.surface);
                                        w.surfaceAttached=true;
                                    }
                                }
                                if(oldTrusted)setDisplayImePolicy(wm,id,w.imePolicy.value);
                            }
                        }
                    });
            for(int display:swapped.resumedDisplays())if(display==id)result.putBoolean("resumed",true);
            result.putBoolean("success",swapped.success);
            result.putInt("displayId",resultingDisplay[0]);
            if(swapped.success&&resultingDisplay[0]!=id&&w.imePolicy.phoneImeFailed(imeOnPhone))
                result.putBoolean("phoneImeFailed",true);
            if(swapped.success&&frameAfter[0]>0){
                result.putLong("frameAfterNanos",frameAfter[0]);
                schedulePostResizeRecovery(w,resultingDisplay[0]);
            }
            if(!swapped.success)result.putString("detail",swapped.detail);
        }catch(Exception e){result.putString("detail",e.toString());}
        return result;
    }
    Bundle resize(int width,int height,int density){
        Bundle result=new Bundle();result.putIntArray("resumedDisplays",new int[0]);List<Window> changed=new ArrayList<>();
        try{
            if(!CanvasSize.validLiveBounds(width,height)||density<100||density>640)throw new IllegalArgumentException("画布尺寸无效");
            if (!stagePresented) throw new IllegalStateException("工作台已暂离");
            List<Window> targets=new ArrayList<>(windows.values());int[] displays=new int[targets.size()];
            for(int i=0;i<displays.length;i++)displays[i]=targets.get(i).displayId();
            LiveWindowActivity.Result resized=runResize(targets,displays,()->{
                        try{
                            for(Window w:targets){resizeWindow(w,width,height,density);changed.add(w);}
                            for(Window w:changed){w.width=width;w.height=height;w.density=density;syncWindowStatusBarInset(w,null);}
                        }catch(Exception error){
                            for(Window w:changed)try{resizeWindow(w,w.width,w.height,w.density);}catch(Exception rollback){Log.e("WorkbenchLive","Resize rollback failed",rollback);}
                            throw error;
                        }
                    });
            result.putBoolean("success",resized.success);result.putIntArray("resumedDisplays",resized.resumedDisplays());
            if(!resized.success){result.putString("detail",resized.detail);Log.e("WorkbenchLive","Resize failed: "+resized.detail);}
            else {
                System.out.println("RESIZE windows="+changed.size()+" "+width+"x"+height+" density="+density);
                for(Window w:changed)schedulePostResizeRecovery(w,w.displayId());
            }
        }catch(Exception e){
            result.putString("detail",e.toString());Log.e("WorkbenchLive","Resize failed",e);
        }
        return result;
    }
    private boolean hasVisibleTaskOnDisplay(LiveTaskCompat tasks, int displayId) throws Exception {
        return visibleTaskOnDisplay(tasks, displayId) != null;
    }
    private LiveTaskCompat.Root visibleTaskOnDisplay(LiveTaskCompat tasks, int displayId) throws Exception {
        for (LiveTaskCompat.Root task : tasks.rootsOnDisplay(displayId)) {
            if (task.displayId == displayId && task.visible && task.topActivity != null) return task;
        }
        return null;
    }
    private void cancelPostResizeRecovery(Window window) {
        if (window == null || window.recoveryChecks == null) return;
        for (java.util.concurrent.ScheduledFuture<?> check : window.recoveryChecks) {
            if (check != null) check.cancel(false);
        }
        window.recoveryChecks = null;
    }
    private void schedulePostResizeRecovery(Window window, int displayId) {
        final int epoch;
        final String expectedWindowId;
        synchronized (this) {
            if (windows.get(displayId) != window) return;
            cancelPostResizeRecovery(window);
            epoch = window.recovery.onResizeCompleted(true);
            expectedWindowId = window.windowId;
            if (epoch <= 0 || expectedWindowId == null) return;
            java.util.concurrent.ScheduledFuture<?>[] scheduled =
                    new java.util.concurrent.ScheduledFuture<?>[EmptyDisplayRecovery.POST_RESIZE_CHECK_DELAYS_MS.length];
            for (int i = 0; i < EmptyDisplayRecovery.POST_RESIZE_CHECK_DELAYS_MS.length; i++) {
                scheduled[i] = recoveryScheduler.schedule(
                        () -> checkAndRecoverAfterResize(displayId, window, expectedWindowId, epoch),
                        EmptyDisplayRecovery.POST_RESIZE_CHECK_DELAYS_MS[i],
                        java.util.concurrent.TimeUnit.MILLISECONDS);
            }
            window.recoveryChecks = scheduled;
        }
    }
    private boolean canRecoverInPlace(int displayId, Window window, String expectedWindowId) {
        return stagePresented && windows.get(displayId) == window && expectedWindowId.equals(window.windowId)
                && EmptyDisplayRecovery.canRecoverInPlace(window.active, window.hasUsableSurface(), window.restorePending);
    }
    private void checkAndRecoverAfterResize(int displayId, Window window, String expectedWindowId, int expectedEpoch) {
        synchronized (this) {
            if (!canRecoverInPlace(displayId, window, expectedWindowId)
                    || !window.recovery.canCheckResize(expectedEpoch)) {
                return;
            }
        }
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            // The common case needs no query of the physical display. Recovery still
            // verifies the host, epoch and destination again before a new launch.
            if (hasVisibleTaskOnDisplay(tasks, displayId) || !isHostVisible(tasks)) return;
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Empty-display check failed display=" + displayId, error);
            return;
        }
        final int restoreFocusDisplay;
        synchronized (this) {
            if (!canRecoverInPlace(displayId, window, expectedWindowId)
                    || !window.recovery.tryBeginResizeRecovery(expectedEpoch, SystemClock.uptimeMillis())) {
                return;
            }
            restoreFocusDisplay = focusedDisplay >= 0 ? focusedDisplay : -1;
        }
        recoverEmptyDisplay(displayId, window, expectedWindowId, restoreFocusDisplay, "RESIZE_EMPTY_RESTORE");
    }
    private void recoverEmptyDisplay(int displayId, Window window, String expectedWindowId,
                                     int restoreFocusDisplay, String tag) {
        recoverEmptyDisplay(displayId, window, expectedWindowId, restoreFocusDisplay, tag, null, -1L);
    }
    private void recoverEmptyDisplay(int displayId, Window window, String expectedWindowId,
                                     int restoreFocusDisplay, String tag, TaskHandoff.Task handoff) {
        recoverEmptyDisplay(displayId, window, expectedWindowId, restoreFocusDisplay, tag, handoff, -1L);
    }
    private void recoverEmptyDisplay(int displayId, Window window, String expectedWindowId,
                                     int restoreFocusDisplay, String tag, TaskHandoff.Task handoff,
                                     long expectedFocusGeneration) {
        long identity = android.os.Binder.clearCallingIdentity();
        boolean deferHandoff = false;
        try {
            ComponentName component;
            int user;
            boolean additional;
            long startHandoffEpoch;
            synchronized (this) {
                if (windows.get(displayId) != window || !expectedWindowId.equals(window.windowId)) return;
                if (!stagePresented || !window.active || !window.hasUsableSurface()) {
                    deferHandoff = true;
                    return;
                }
                component = ComponentName.unflattenFromString(window.component);
                user = window.user;
                additional = new cn.paperfly.workbench.model.AppTarget(
                        window.windowId, window.component, window.user).additionalInstance();
                startHandoffEpoch = handoffEpoch;
            }
            if (component == null) return;
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            if (!isHostVisible(tasks)) {
                deferHandoff = true;
                return;
            }
            if (hasVisibleTaskOnDisplay(tasks, displayId)) return;
            if (handoff == null) {
                List<LiveTaskCompat.Root> existingOnDisplay = tasks.rootsOnDisplay(displayId);
                LiveTaskCompat.Root hiddenOwned = ownedRoot(window, existingOnDisplay, true);
                if (hiddenOwned != null && hiddenOwned.topActivity != null && !hiddenOwned.visible
                        && hiddenOwned.token != null
                        && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                    boolean revealed = false;
                    boolean aborted = false;
                    synchronized (this) {
                        boolean sameWindow = windows.get(displayId) == window
                                && expectedWindowId.equals(window.windowId);
                        boolean taskStillMatches = sameWindow
                                && hiddenOwned.id == window.taskId
                                && Objects.equals(hiddenOwned.token, window.taskToken)
                                && hiddenOwned.userId == window.user;
                        if (EmptyDisplayRecovery.canRevealRecoveredTask(
                                stagePresented, sameWindow, window.active, window.hasUsableSurface(),
                                window.restorePending, false, backgroundHandoffInFlight,
                                handoffEpoch == startHandoffEpoch, taskStillMatches)) {
                            LiveTaskCompat.Root liveNow = ownedRoot(window, tasks.rootsOnDisplay(displayId), true);
                            if (liveNow != null && liveNow.id == hiddenOwned.id
                                    && Objects.equals(liveNow.token, hiddenOwned.token)
                                    && liveNow.topActivity != null && !liveNow.visible) {
                                revealHiddenReusedTask(liveNow);
                                revealed = true;
                            }
                        } else {
                            aborted = true;
                        }
                    }
                    if (aborted) return;
                    if (revealed) {
                        if (restoreFocusDisplay >= 0) {
                            focus(restoreFocusDisplay, null, expectedFocusGeneration);
                        }
                        return;
                    }
                }
            }
            ActivityInfo info = user == ownerUser
                    ? AppLaunchEntries.find(context.getPackageManager(), component)
                    : cloneApps.find(component, user);
            if (info == null) return;
            if (handoff != null) {
                if (!canReopenPhysicalRoot(handoff, windowTaskPackage(window), tasks.roots())) return;
                if (!isHostVisible(tasks)) {
                    deferHandoff = true;
                    return;
                }
                synchronized (this) {
                    if (windows.get(displayId) != window || !window.restorePending || !expectedWindowId.equals(window.windowId)
                            || !matchesPhysicalHandoff(handoff, displayId, window.user, window.taskId, window.taskToken)) return;
                    if (!stagePresented || !window.active || !window.hasUsableSurface()) {
                        deferHandoff = true;
                        return;
                    }
                }
            } else {
                synchronized (this) {
                    if (!canRecoverInPlace(displayId, window, expectedWindowId)) return;
                }
            }
            boolean requireToken = PlatformCapabilities.requiresStackToken(Build.VERSION.SDK_INT);
            Map<Integer, LiveTaskCompat.Root> protectedPrior = snapshotProtectedDelegateTasks(
                    tasks, component.getPackageName(), user, requireToken);
            LaunchCompletion restored = launchOnDisplay(tasks,
                    AppLaunchEntries.component(info), user, displayId, additional);
            Log.i("WorkbenchLive", tag + " display=" + displayId + " pkg=" + component.getPackageName()
                    + " start=" + restored);
            List<LiveTaskCompat.Root> afterRoots = restoredRoots(restored, tasks, displayId, user,
                    component.getPackageName(), null);
            LiveTaskCompat.Root candidate = selectAndReturnStolenRecoveryRoot(
                    tasks, window, component.getPackageName(), displayId, user,
                    afterRoots, null, protectedPrior, requireToken);
            LiveTaskCompat.Root recoveredTask = null;
            boolean allowFocusRestore = false;
            synchronized (this) {
                boolean sameWindow = windows.get(displayId) == window && expectedWindowId.equals(window.windowId);
                if (!sameWindow) return;
                if (handoff != null && (afterRoots.size() != 1 || afterRoots.get(0).token == null
                        || handoff.id != window.taskId || !handoff.token.equals(window.taskToken))) return;
                if (candidate != null && !isTaskOwnedByOtherWindow(window, candidate, requireToken)) {
                    boolean canCommit = EmptyDisplayRecovery.canRevealRecoveredTask(
                            stagePresented, true, window.active, window.hasUsableSurface(),
                            window.restorePending, handoff != null, backgroundHandoffInFlight,
                            handoffEpoch == startHandoffEpoch,
                            candidate.displayId == displayId && candidate.userId == window.user);
                    if (!canCommit) return;
                    LiveTaskCompat.Root liveNow = null;
                    for (LiveTaskCompat.Root root : tasks.rootsOnDisplay(displayId)) {
                        if (root.id == candidate.id
                                && root.displayId == displayId
                                && root.userId == window.user
                                && (!requireToken || Objects.equals(root.token, candidate.token))) {
                            liveNow = root;
                            break;
                        }
                    }
                    if (liveNow == null) return;
                    if (window.area != null) window.area.attach(liveNow.token);
                    rememberTask(window, liveNow);
                    recoveredTask = liveNow;
                    allowFocusRestore = true;
                    if (LiveFocusPolicy.restoreTaskFocusability(
                            Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) {
                        recentTasks.restoreFocusability(liveNow.token);
                    }
                    if (!liveNow.visible && liveNow.token != null
                            && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                        revealHiddenReusedTask(liveNow);
                    }
                }
            }
            if (allowFocusRestore && recoveredTask != null) {
                syncWindowStatusBarInset(window, recoveredTask);
            }
            if (allowFocusRestore && restoreFocusDisplay >= 0) {
                focus(restoreFocusDisplay, null, expectedFocusGeneration);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", tag + " failed display=" + displayId, error);
        } finally {
            synchronized (this) {
                if (handoff != null) {
                    if (deferHandoff && windows.get(displayId) == window && window.restorePending
                            && window.physicalHandoff == null && expectedWindowId.equals(window.windowId)
                            && matchesPhysicalHandoff(handoff, displayId, window.user, window.taskId, window.taskToken)) {
                        window.physicalHandoff = handoff;
                    }
                    window.restoringPhysicalRoot = false;
                }
                window.recovery.finishRecovery();
            }
            android.os.Binder.restoreCallingIdentity(identity);
        }
    }
    private long resizeWindow(Window window,int width,int height,int density)throws Exception{
        int id=window.displayId();
        synchronized (this) {
            // A pending tap uses the pre-resize mapping. Never replay it onto a new layout.
            if (scrollMirror != null && scrollMirror.involves(id)) scrollMirror.cancel();
        }
        if(window.area!=null)return window.area.resize(width,height,density);
        boolean refreshHiddenLocalIme=(window.width!=width||window.height!=height)
                &&window.imePolicy==LiveImePolicy.LOCAL;
        Object wm=refreshHiddenLocalIme?windowManagerCached():null;
        if(wm!=null&&Boolean.TRUE.equals(LiveActivityLayout.readImeVisibility(wm,id))){
            wm=null;
        }
        // Hidden OEM SoftInputWindows skip ViewRoot traversal while GONE, retaining stale
        // mWinFrame / mSourceFrame across display resizes and breaking bottom IME insets or
        // clipping keys. Cycling local IME policy while hidden drops the stale IME WindowToken
        // so the next show binds to the updated DisplayFrames.
        if(wm!=null)setDisplayImePolicy(wm,id,2);
        boolean detachSurface=window.surfaceAttached&&window.surface!=null&&window.surface.isValid()
                &&LiveCanvasPolicy.needsSurfaceDetachForResize(Build.MANUFACTURER,Build.VERSION.SDK_INT);
        if(detachSurface){
            window.display.setSurface(null);
            synchronized(this){window.surfaceAttached=false;}
            android.os.SystemClock.sleep(16);
        }
        try{
            // Ordinary displays have no synchronized WM transaction. Frames queued before the
            // resize call completes can still contain the previous display geometry.
            window.display.resize(width,height,density);
            // Keep the original frame fence. A static app's only new frame may
            // already have its timestamp by the time WM reports the new size.
            long frameAfter=System.nanoTime();
            if(detachSurface&&(window.width!=width||window.height!=height)){
                awaitDetachedDisplaySize(windowManagerCached(),id,width,height);
            }
            return frameAfter;
        }finally{
            if(detachSurface&&window.surface!=null&&window.surface.isValid()){
                window.display.setSurface(window.surface);
                synchronized(this){window.surfaceAttached=true;}
            }
            if(wm!=null){
                setDisplayImePolicy(wm,id,window.imePolicy.value);
                synchronized(this){
                    if(focusedDisplay==id)focusedDisplay=-1;
                }
            }
        }
    }
    // On HyperOS a resize and an immediate reattach can reach WM together as an
    // ON display change. Its transition snapshot then flashes at (0,0) on display 0.
    // Only the resize worker waits, and the caller restores the surface in finally.
    private static void awaitDetachedDisplaySize(Object wm,int displayId,int width,int height){
        long started=SystemClock.uptimeMillis();
        if(wm!=null)try{
            android.graphics.Point size=new android.graphics.Point();
            Method readSize=wm.getClass().getMethod("getBaseDisplaySize",int.class,android.graphics.Point.class);
            for(int attempt=0;attempt<3;attempt++){
                readSize.invoke(wm,displayId,size);
                if(size.x==width&&size.y==height){
                    if(Build.VERSION.SDK_INT<37)return;
                    break;
                }
                if(SystemClock.uptimeMillis()-started>=24)break;
                if(attempt<2)android.os.SystemClock.sleep(4);
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            // A vendor without this query still needs a traversal before reattaching.
        }
        long remaining=LiveCanvasPolicy.remainingProjectionWaitMs(SystemClock.uptimeMillis()-started,Build.VERSION.SDK_INT);
        if(remaining>0)android.os.SystemClock.sleep(remaining);
    }
    private long reattachResizedSurface(Window window,int width,int height,int density)throws Exception{
        // Android 10 and 11 can keep the previous compositor projection after resizing in place
        // across rotation, split changes, rail restore and fullscreen. Give its detached state
        // a display traversal before reattaching the same producer.
        if (window.surface==null||!window.surface.isValid()) {
            return resizeWindow(window,width,height,density);
        }
        int id=window.displayId();
        boolean currentlyAttached;
        synchronized (this) {
            if (scrollMirror != null && scrollMirror.involves(id)) scrollMirror.cancel();
            currentlyAttached = window.surfaceAttached;
        }
        boolean refreshHiddenLocalIme=(window.width!=width||window.height!=height)
                &&window.imePolicy==LiveImePolicy.LOCAL;
        Object wm=refreshHiddenLocalIme?windowManagerCached():null;
        if(wm!=null&&Boolean.TRUE.equals(LiveActivityLayout.readImeVisibility(wm,id))){
            wm=null;
        }
        Object imeWm=wm;
        if(imeWm!=null)setDisplayImePolicy(imeWm,id,2);
        long[] frameAfter={0L};
        LiveCanvasPolicy.runLegacyResizeReattach(
                currentlyAttached,
                ()->window.surface!=null&&window.surface.isValid(),
                ()->window.display.setSurface(null),
                ()->android.os.SystemClock.sleep(50),
                ()->{
                    window.display.resize(width,height,density);
                    frameAfter[0]=System.nanoTime();
                },
                ()->window.display.setSurface(window.surface),
                attached->{synchronized(LiveWindowEngine.this){window.surfaceAttached=attached;}},
                imeWm==null?null:()->{
                    setDisplayImePolicy(imeWm,id,window.imePolicy.value);
                    synchronized(LiveWindowEngine.this){
                        if(focusedDisplay==id)focusedDisplay=-1;
                    }
                });
        return frameAfter[0];
    }
    synchronized boolean hasWindows() {
        return windowState.hasAny();
    }

    synchronized int windowCount() {
        return windowState.totalCount();
    }

    synchronized Bundle liveWindowsSnapshot() {
        List<String> ids = new ArrayList<>();
        List<Integer> displays = new ArrayList<>();
        for (Map.Entry<Integer, Window> entry : windows.entrySet()) {
            Integer displayId = entry.getKey();
            Window window = entry.getValue();
            if (displayId == null || displayId <= 0 || window == null) continue;
            ids.add(window.windowId == null ? "" : window.windowId);
            displays.add(displayId);
        }
        Bundle result = new Bundle();
        result.putStringArray("windowIds", ids.toArray(new String[0]));
        result.putIntArray("displayIds", toIntArray(displays));
        return result;
    }

    synchronized String close() {
        handoffEpoch++;
        hibernateEpoch++;
        return closeInternal(false);
    }

    synchronized String forceClose() {
        handoffEpoch++;
        hibernateEpoch++;
        return closeInternal(PlatformCapabilities.usesLegacyForcedCleanup(Build.VERSION.SDK_INT));
    }

    private String closeInternal(boolean force) {
        long identity = android.os.Binder.clearCallingIdentity();
        final LegacyHandoff[] legacyHandoff = { null };
        List<Window> closingSurfaces = new ArrayList<>();
        try {
            return LiveStageCleanup.closeStage(Build.VERSION.SDK_INT, force, new LiveStageCleanup.CloseBackend() {
                @Override public void cancelAppLockWatch() { LiveWindowEngine.this.cancelAppLockWatch(); }
                @Override public void restorePausedBeforeHandoff() {
                    List<Window> current = new ArrayList<>(windows.values());
                    if (stagePresented && !externalStage && PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                        for (Window w : current) {
                            if (w.active && !w.restorePending && w.hasUsableSurface()) closingSurfaces.add(w);
                        }
                    }
                    restoreBeforeHandoff(current);
                }
                @Override public void prepareHandoff(boolean effectiveForce) {
                    Map<Integer, Integer> owned = new java.util.HashMap<>();
                    java.util.Set<Object> inputTokens = new java.util.HashSet<>();
                    for (Map.Entry<Integer, Window> entry : windows.entrySet()) {
                        owned.put(entry.getKey(), entry.getValue().user);
                        inputTokens.addAll(entry.getValue().inputTokens);
                    }
                    if (owned.isEmpty()) return;
                    if (PlatformCapabilities.supportsWindowTransactions(Build.VERSION.SDK_INT)) {
                        // Keep the last app buffer in the outgoing TextureView. The hide
                        // transaction otherwise replaces it with an empty frame before
                        // Home can draw. Retain both display and surface until handoff.
                        for (Window w : closingSurfaces) {
                            try {
                                w.display.setSurface(null);
                                w.surfaceAttached = false;
                            } catch (RuntimeException | LinkageError error) {
                                Log.w("WorkbenchLive", "Could not retain closing frame", error);
                            }
                        }
                        try { LiveTaskHandoff.returnBehind(owned, inputTokens); }
                        catch (LiveTaskHandoff.PinnedTaskBlocked blocked) {
                            // Abort before removeDisplay. The outer finally reattaches retained surfaces.
                            throw blocked;
                        }
                        catch (Exception | LinkageError error) { Log.w("WorkbenchLive", "Background handoff unavailable; returning displays normally", error); }
                    } else {
                        legacyHandoff[0] = prepareLegacyHandoff(owned, !effectiveForce);
                        if (!legacyHandoff[0].success && !effectiveForce) {
                            restoreLegacyForeground(legacyHandoff[0]);
                            throw new IllegalStateException("无法安全交还应用任务，请重试");
                        }
                    }
                }
                @Override public List<Integer> snapshotDisplayIds() { return new ArrayList<>(windows.keySet()); }
                @Override public String removeDisplay(int displayId, boolean effectiveForce) {
                    return remove(displayId, false, effectiveForce);
                }
                @Override public void forceRemoveDisplay(int displayId) { forceRemove(displayId); }
                @Override public boolean containsDisplay(int displayId) { return windows.containsKey(displayId); }
                @Override public boolean hasWindows() { return windowState.hasAny(); }
                @Override public void finishHandoff() {
                    releaseAllHibernatedWindows();
                    if (legacyHandoff[0] != null) restoreLegacyForeground(legacyHandoff[0]);
                }
                @Override public void resetPartialClose(boolean hasRemainingWindows) {
                    focusedDisplay = -1;
                    if (!hasRemainingWindows) {
                        host = -1;
                        stagePresented = true;
                        lastBackgroundHandoffEndUptimeMs = 0L;
                        touchTracker.clearAll();
                    }
                    syncWindowWatchers();
                }
                @Override public void resetAllState() {
                    releaseAllHibernatedWindows();
                    host = -1;
                    focusedDisplay = -1;
                    stagePresented = true;
                    lastBackgroundHandoffEndUptimeMs = 0L;
                    touchTracker.clearAll();
                    pendingExternalActivations.clear();
                    orientationWatcher.clearTrackedTasks();
                    orientationWatcher.unregister();
                    secureWindowWatcher.clearTrackedDisplays();
                    secureWindowWatcher.unregister();
                }
                @Override public void clearAllWindowsAndResetState() {
                    releaseAllHibernatedWindows();
                    windowState.clearLive();
                    resetAllState();
                }
                @Override public void logReleaseFailure(int displayId, Throwable error) {
                    Log.e("WorkbenchLive", "Release failed", error);
                }
                @Override public void logUnexpectedForceFailure(Throwable error) {
                    Log.w("WorkbenchLive", "Unexpected force-close failure", error);
                }
                @Override public void logFinalCleanupFailure(int displayId, Throwable error) {
                    Log.w("WorkbenchLive", "Final display cleanup failed", error);
                }
            });
        } catch (LiveTaskHandoff.PinnedTaskBlocked blocked) {
            // Return the failure as a close result so it survives the Binder boundary.
            Log.w("WorkbenchLive", "Keeping stage for pinned task recovery", blocked);
            return LiveStageCleanup.PINNED_TASK_BLOCKED;
        } finally {
            try { restoreSurvivingSurfaces(closingSurfaces); }
            finally { android.os.Binder.restoreCallingIdentity(identity); }
        }
    }

    private void restoreSurvivingSurfaces(List<Window> closingSurfaces) {
        if (windows.isEmpty()) return;
        for (Window w : closingSurfaces) {
            if (w.surfaceAttached || !windows.containsValue(w)) continue;
            try {
                if (w.surface != null && w.surface.isValid()) {
                    w.display.setSurface(w.surface);
                    w.surfaceAttached = true;
                }
            } catch (RuntimeException | LinkageError error) {
                Log.w("WorkbenchLive", "Could not reattach retained surface", error);
            }
        }
    }

    private static final class LegacyMovedTask {
        final LiveTaskCompat.Root original;
        final int sourceDisplay;
        LegacyMovedTask(LiveTaskCompat.Root original, int sourceDisplay) {
            this.original = original;
            this.sourceDisplay = sourceDisplay;
        }
    }

    private static final class LegacyHandoff {
        LiveTaskCompat.Root foreground;
        final List<LegacyMovedTask> moved = new ArrayList<>();
        boolean success = true;
    }

    private LegacyHandoff prepareLegacyHandoff(Map<Integer, Integer> owned, boolean rollbackOnFailure) {
        LegacyHandoff result = new LegacyHandoff();
        if (owned == null || owned.isEmpty()) {
            result.success = false;
            return result;
        }
        LiveTaskCompat tasks = null;
        try {
            tasks = LiveTaskCompat.connect();
            List<LiveTaskCompat.Root> snapshot = tasks.roots(true);
            List<LiveTaskCompat.Root> pending = new ArrayList<>();
            for (LiveTaskCompat.Root root : snapshot) {
                Integer expectedUser = owned.get(root.displayId);
                if (expectedUser != null && root.userId == expectedUser) pending.add(root);
            }
            if (pending.isEmpty()) return result;
            result.foreground = legacyForeground(snapshot);
            if (result.foreground == null) {
                if (rollbackOnFailure) throw new IllegalStateException("无法核实主屏当前前台任务");
                result.success = false;
            }
            for (LiveTaskCompat.Root root : pending) {
                try {
                    refreshLegacyForeground(tasks, result);
                    moveLegacyRootAndAwait(tasks, root, 0, result);
                    Log.i("WorkbenchLive", "HANDOFF_LEGACY_RETURN task=" + root.id + " from=" + root.displayId);
                } catch (Exception | LinkageError error) {
                    result.success = false;
                    Log.w("WorkbenchLive", "Legacy handoff task failed task=" + root.id, error);
                    if (rollbackOnFailure) break;
                }
            }
        } catch (Exception | LinkageError error) {
            result.success = false;
            Log.w("WorkbenchLive", "Legacy handoff failed", error);
        }
        if (!result.success && rollbackOnFailure && tasks != null) rollbackLegacyHandoff(tasks, result);
        return result;
    }

    private void moveLegacyRootAndAwait(LiveTaskCompat tasks, LiveTaskCompat.Root expected,
                                        int targetDisplay, LegacyHandoff result) throws Exception {
        LiveTaskCompat.Root fresh = requireLegacyRoot(tasks, expected.id, expected.userId,
                expected.displayId, expected.topActivity);
        tasks.moveRootToDisplay(fresh, targetDisplay);
        result.moved.add(new LegacyMovedTask(fresh, fresh.displayId));
        awaitLegacyRoot(tasks, fresh.id, fresh.userId, targetDisplay, fresh.topActivity);
    }

    private void rollbackLegacyHandoff(LiveTaskCompat tasks, LegacyHandoff result) {
        for (int index = result.moved.size() - 1; index >= 0; index--) {
            LegacyMovedTask moved = result.moved.get(index);
            try {
                LiveTaskCompat.Root current = requireLegacyRoot(tasks, moved.original.id,
                        moved.original.userId, 0, moved.original.topActivity);
                tasks.moveRootToDisplay(current, moved.sourceDisplay);
                awaitLegacyRoot(tasks, current.id, current.userId, moved.sourceDisplay, current.topActivity);
            } catch (Exception | LinkageError error) {
                Log.w("WorkbenchLive", "Unable to roll back legacy handoff task=" + moved.original.id, error);
            }
        }
    }

    private LiveTaskCompat.Root requireLegacyRoot(LiveTaskCompat tasks, int taskId, int userId,
                                                   int displayId, android.content.ComponentName top) throws Exception {
        String expectedPackage = top == null ? null : top.getPackageName();
        String currentPackage;
        for (LiveTaskCompat.Root root : tasks.roots()) {
            currentPackage = root.topActivity == null ? null : root.topActivity.getPackageName();
            if (root.id == taskId && root.userId == userId && root.displayId == displayId
                    && PlatformCapabilities.sameLegacyTaskPackage(expectedPackage, currentPackage)) return root;
        }
        throw new IllegalStateException("应用任务归属已变化 task=" + taskId + " display=" + displayId);
    }

    private LiveTaskCompat.Root awaitLegacyRoot(LiveTaskCompat tasks, int taskId, int userId,
                                                 int displayId, android.content.ComponentName top) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 600L;
        while (SystemClock.uptimeMillis() < deadline) {
            try { return requireLegacyRoot(tasks, taskId, userId, displayId, top); }
            catch (IllegalStateException pending) { SystemClock.sleep(25L); }
        }
        return requireLegacyRoot(tasks, taskId, userId, displayId, top);
    }

    private LiveTaskCompat.Root legacyForeground(List<LiveTaskCompat.Root> roots) {
        LiveTaskCompat.Root visible = null;
        for (LiveTaskCompat.Root root : roots) {
            if (root.displayId != 0 || !root.visible || root.id < 0 || root.topActivity == null) continue;
            if (root.focused) return root;
            if (visible == null) visible = root;
        }
        return visible;
    }

    private void refreshLegacyForeground(LiveTaskCompat tasks, LegacyHandoff handoff) throws Exception {
        LiveTaskCompat.Root current = legacyForeground(tasks.roots(true));
        if (current == null || handoff.foreground == null || current.id == handoff.foreground.id) return;
        java.util.Set<Integer> movedTaskIds = new java.util.HashSet<>();
        for (LegacyMovedTask moved : handoff.moved) movedTaskIds.add(moved.original.id);
        if (!movedTaskIds.contains(current.id)) handoff.foreground = current;
    }

    private void restoreLegacyForeground(LegacyHandoff handoff) {
        if (handoff == null || handoff.foreground == null) return;
        try {
            LiveTaskCompat tasks = LiveTaskCompat.connect();
            LiveTaskCompat.Root current = legacyForeground(tasks.roots(true));
            if (current == null) return;
            java.util.Set<Integer> movedTaskIds = new java.util.HashSet<>();
            for (LegacyMovedTask moved : handoff.moved) movedTaskIds.add(moved.original.id);
            if (!PlatformCapabilities.shouldRestoreLegacyForeground(
                    handoff.foreground.id, current.id, movedTaskIds)) return;
            if (!tasks.focusRootOnDisplay0(handoff.foreground)) return;
            long deadline = SystemClock.uptimeMillis() + 300L;
            while (SystemClock.uptimeMillis() < deadline) {
                LiveTaskCompat.Root restored = legacyForeground(tasks.roots(true));
                if (restored != null && restored.id == handoff.foreground.id
                        && sameLegacyTaskPackage(handoff.foreground.topActivity, restored.topActivity)) {
                    Log.i("WorkbenchLive", "HANDOFF_LEGACY_FOREGROUND_RESTORED task=" + restored.id);
                    return;
                }
                SystemClock.sleep(25L);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to restore foreground after legacy handoff", error);
        }
    }

    private static boolean sameLegacyTaskPackage(android.content.ComponentName expected,
                                                  android.content.ComponentName current) {
        return PlatformCapabilities.sameLegacyTaskPackage(
                expected == null ? null : expected.getPackageName(),
                current == null ? null : current.getPackageName());
    }

    private static String windowPackageName(Window window) {
        if (window == null || window.component == null) return null;
        ComponentName parsed = ComponentName.unflattenFromString(window.component);
        return parsed == null ? null : parsed.getPackageName();
    }

    private static String windowTaskPackage(Window window) {
        if (window == null) return null;
        if (window.taskPackage != null && !window.taskPackage.isEmpty()) return window.taskPackage;
        return windowPackageName(window);
    }

    private static ComponentName windowTaskComponent(Window window) {
        if (window == null || window.component == null) return null;
        ComponentName parsed = ComponentName.unflattenFromString(window.component);
        if (parsed == null) return null;
        String taskPkg = window.taskPackage;
        if (taskPkg != null && !taskPkg.isEmpty() && !taskPkg.equals(parsed.getPackageName())) {
            return new ComponentName(taskPkg, parsed.getClassName());
        }
        return parsed;
    }

    private boolean isTaskOwnedByOtherWindow(Window self, LiveTaskCompat.Root task, boolean requireToken) {
        if (task == null) return false;
        for (Window other : windowState.allWindows()) {
            if (other == null || other == self) continue;
            if (other.taskId >= 0 && other.taskId == task.id) return true;
            if (requireToken && other.taskToken != null && other.taskToken.equals(task.token)) return true;
        }
        return false;
    }

    private static Map<Integer, LiveTaskCompat.Root> snapshotProtectedDelegateTasks(
            LiveTaskCompat tasks, String launchPackage, int targetUser, boolean requireToken) {
        if (!LiveLaunchPolicy.hasLaunchDelegate(launchPackage)) {
            return java.util.Collections.emptyMap();
        }
        Map<Integer, LiveTaskCompat.Root> protectedTasks = new java.util.HashMap<>();
        try {
            for (LiveTaskCompat.Root task : tasks.roots()) {
                if (task == null || task.userId != targetUser || task.baseActivity == null) continue;
                if (requireToken && task.token == null) continue;
                if (!LiveLaunchPolicy.isAllowedLaunchDelegate(
                        launchPackage, task.baseActivity.getPackageName())) continue;
                int mode = LiveLaunchPolicy.WINDOWING_MODE_UNDEFINED;
                String modeName = null;
                try {
                    mode = task.windowingMode();
                    if (mode > LiveLaunchPolicy.MAX_AOSP_WINDOWING_MODE) {
                        modeName = task.windowingModeName();
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
                if (LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(
                        task.displayId, task.visible, mode, modeName)) {
                    protectedTasks.put(task.id, task);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to snapshot protected delegate tasks before recovery", error);
        }
        return protectedTasks;
    }

    /**
     * Unified recovery root selector shared by Back-at-root, paused-rail, and empty-display
     * recovery. Returns any task stolen from another live window or protected pre-existing
     * external delegate task back to its original display (only on strict user+id+token match),
     * conservatively excludes ambiguous peer tasks, and prefers a verified delegate host over its stub.
     */
    private LiveTaskCompat.Root selectAndReturnStolenRecoveryRoot(
            LiveTaskCompat tasks, Window self, String launchPackage, int targetDisplay, int targetUser,
            List<LiveTaskCompat.Root> afterRoots, java.util.Set<Integer> priorIds,
            Map<Integer, LiveTaskCompat.Root> protectedPrior, boolean requireToken) {
        if (afterRoots == null || afterRoots.isEmpty()) return null;
        LiveTaskCompat.Root directMatch = null;
        LiveTaskCompat.Root delegateMatch = null;
        for (LiveTaskCompat.Root task : afterRoots) {
            if (task == null || task.displayId != targetDisplay) continue;
            int stolenFromDisplay = -1;
            boolean ownedByOther;
            synchronized (this) {
                ownedByOther = isTaskOwnedByOtherWindow(self, task, requireToken);
                if (ownedByOther) {
                    for (Window other : windows.values()) {
                        if (other == null || other == self || other.display == null) continue;
                        if (LiveLaunchPolicy.matchesStrictTaskIdentity(
                                other.user, other.taskId, other.taskToken,
                                task.userId, task.id, task.token, requireToken)) {
                            int otherDisplay = other.displayId();
                            if (otherDisplay > 0 && otherDisplay != targetDisplay) {
                                stolenFromDisplay = otherDisplay;
                            }
                            break;
                        }
                    }
                }
            }
            if (stolenFromDisplay < 0 && protectedPrior != null && !protectedPrior.isEmpty()) {
                LiveTaskCompat.Root prior = protectedPrior.get(task.id);
                if (prior != null && prior.displayId != targetDisplay
                        && LiveLaunchPolicy.matchesStrictTaskIdentity(
                                prior.userId, prior.id, prior.token,
                                task.userId, task.id, task.token, requireToken)) {
                    stolenFromDisplay = prior.displayId;
                    ownedByOther = true;
                }
            }
            if (stolenFromDisplay >= 0) {
                try {
                    tasks.moveRootToDisplay(task, stolenFromDisplay);
                    Log.w("WorkbenchLive", "RECOVERY_RETURN_STOLEN task=" + task.id
                            + " from=" + targetDisplay + " to=" + stolenFromDisplay);
                } catch (Exception | LinkageError error) {
                    Log.w("WorkbenchLive", "Unable to return stolen task=" + task.id
                            + " to display=" + stolenFromDisplay, error);
                }
                continue;
            }
            if (ownedByOther || (priorIds != null && priorIds.contains(task.id))) continue;
            String basePkg = task.baseActivity == null ? null : task.baseActivity.getPackageName();
            LiveLaunchPolicy.LaunchMatchKind kind = LiveLaunchPolicy.classifyLaunchCandidate(
                    launchPackage, basePkg, targetUser, task.userId,
                    targetDisplay, task.displayId, requireToken, task.token, false);
            if (kind == LiveLaunchPolicy.LaunchMatchKind.DELEGATE) {
                delegateMatch = task;
            } else if (kind == LiveLaunchPolicy.LaunchMatchKind.DIRECT) {
                directMatch = task;
            }
        }
        return delegateMatch != null ? delegateMatch : directMatch;
    }

    private static boolean needsWindowStatusBarInset(Window window) {
        return LiveCanvasPolicy.needsSyntheticStatusBarInset(
                Build.MANUFACTURER, Build.VERSION.SDK_INT, windowPackageName(window));
    }

    private static boolean prefersPortraitStatusBarInset(Window window) {
        return LiveCanvasPolicy.prefersPortraitStatusBarInset(
                Build.MANUFACTURER, Build.VERSION.SDK_INT, windowPackageName(window));
    }

    @SuppressLint({"DiscouragedApi", "InternalInsetResource"})
    private int resolveSystemStatusBarTopInset(int displayWidth, int displayHeight, int displayDensity, boolean preferPortrait) {
        if (displayHeight <= 0) return 0;
        int currentPx = 0;
        int portraitPx = 0;
        try {
            android.content.res.Resources baseRes = context != null ? context.getResources() : null;
            if (baseRes == null) baseRes = android.content.res.Resources.getSystem();
            if (baseRes != null) {
                if (context != null && baseRes.getConfiguration() != null) {
                    android.content.res.Configuration windowConfig =
                            new android.content.res.Configuration(baseRes.getConfiguration());
                    if (displayDensity > 0) {
                        windowConfig.densityDpi = displayDensity;
                    }
                    int effectiveDpi = windowConfig.densityDpi > 0 ? windowConfig.densityDpi : 160;
                    if (displayWidth > 0 && displayHeight > 0) {
                        windowConfig.orientation = displayWidth > displayHeight
                                ? android.content.res.Configuration.ORIENTATION_LANDSCAPE
                                : android.content.res.Configuration.ORIENTATION_PORTRAIT;
                        int wDp = Math.max(1, Math.round(displayWidth * 160f / effectiveDpi));
                        int hDp = Math.max(1, Math.round(displayHeight * 160f / effectiveDpi));
                        windowConfig.screenWidthDp = wDp;
                        windowConfig.screenHeightDp = hDp;
                        windowConfig.smallestScreenWidthDp = Math.min(wDp, hDp);
                    }
                    Context windowContext = context.createConfigurationContext(windowConfig);
                    android.content.res.Resources windowRes =
                            windowContext != null ? windowContext.getResources() : null;
                    if (windowRes != null) {
                        int id = windowRes.getIdentifier("status_bar_height", "dimen", "android");
                        if (id > 0) currentPx = windowRes.getDimensionPixelSize(id);
                    }
                    if (preferPortrait || currentPx <= 0) {
                        android.content.res.Configuration portraitConfig =
                                new android.content.res.Configuration(windowConfig);
                        portraitConfig.orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT;
                        if (portraitConfig.screenWidthDp > 0 && portraitConfig.screenHeightDp > 0
                                && portraitConfig.screenWidthDp > portraitConfig.screenHeightDp) {
                            int minDp = portraitConfig.screenHeightDp;
                            portraitConfig.screenHeightDp = portraitConfig.screenWidthDp;
                            portraitConfig.screenWidthDp = minDp;
                        }
                        Context portraitContext = context.createConfigurationContext(portraitConfig);
                        android.content.res.Resources portraitRes =
                                portraitContext != null ? portraitContext.getResources() : null;
                        if (portraitRes != null) {
                            int portraitId = portraitRes.getIdentifier("status_bar_height", "dimen", "android");
                            if (portraitId > 0) portraitPx = portraitRes.getDimensionPixelSize(portraitId);
                        }
                    }
                }
                if (currentPx <= 0) {
                    int currentId = baseRes.getIdentifier("status_bar_height", "dimen", "android");
                    if (currentId > 0) {
                        currentPx = baseRes.getDimensionPixelSize(currentId);
                    }
                }
                if (portraitPx <= 0) {
                    int directPortraitId = baseRes.getIdentifier("status_bar_height_portrait", "dimen", "android");
                    if (directPortraitId > 0) {
                        portraitPx = baseRes.getDimensionPixelSize(directPortraitId);
                    }
                }
            }
        } catch (RuntimeException | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to query system status_bar_height resources", error);
        }
        int resolved = LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(
                currentPx, portraitPx, displayHeight, preferPortrait);
        if (resolved <= 0) {
            Log.w("WorkbenchLive", "TASK_TOP_INSET_ZERO currentPx=" + currentPx
                    + " portraitPx=" + portraitPx + " displayHeight=" + displayHeight
                    + " displayDensity=" + displayDensity);
        }
        return resolved;
    }

    private void syncWindowStatusBarInset(Window window, LiveTaskCompat.Root verifiedRoot) {
        if (!needsWindowStatusBarInset(window)) return;
        final int displayId;
        final int width;
        final int height;
        final int density;
        try {
            displayId = window.displayId();
            width = window.width;
            height = window.height;
            density = window.density;
        } catch (RuntimeException error) {
            return;
        }
        int topInset = resolveSystemStatusBarTopInset(width, height, density, prefersPortraitStatusBarInset(window));
        if (topInset <= 0 || width <= 0) return;
        try {
            LiveTaskCompat.Root root = verifiedRoot;
            if (root == null || root.token == null || root.displayId != displayId) {
                LiveTaskCompat tasks = LiveTaskCompat.connect();
                root = ownedRoot(window, tasks.rootsOnDisplay(displayId));
                if (root != null) rememberTask(window, root);
            }
            if (root == null || root.token == null) {
                Log.w("WorkbenchLive", "TASK_TOP_INSET_DEFERRED display=" + displayId
                        + " reason=no verified root task on owned display");
                return;
            }
            if (window.matchesAppliedTopInset(root.token, width, topInset)) {
                return;
            }
            Object previousToken = window.appliedInsetToken;
            LiveTaskTransaction transactions = new LiveTaskTransaction();
            int insetType = LiveTaskTransaction.defaultStatusBarsInsetType();
            Object owner = LiveTaskTransaction.sharedInsetsOwner();
            if (previousToken != null && !previousToken.equals(root.token)
                    && LiveTaskTransaction.hasTrackedTopInset(previousToken)) {
                transactions.clearTaskTopInset(
                        previousToken, owner, LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                        insetType, displayId, window.taskId);
            }
            if (transactions.applyTaskTopInset(
                    root.token, owner, LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                    insetType, width, topInset, displayId, root.id)) {
                window.recordAppliedTopInset(root.token, width, topInset);
            }
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to sync synthetic status-bar inset display=" + displayId, error);
        }
    }

    private static boolean clearWindowStatusBarInset(Window window, int displayId) {
        if (window == null) return true;
        Object appliedToken = window.appliedInsetToken;
        Object targetToken = appliedToken != null
                ? appliedToken
                : (needsWindowStatusBarInset(window) ? window.taskToken : null);
        if (targetToken == null || !LiveTaskTransaction.hasTrackedTopInset(targetToken)) {
            window.consumeAppliedTopInsetToken();
            return true;
        }
        try {
            LiveTaskTransaction transactions = new LiveTaskTransaction();
            boolean cleared = transactions.clearTaskTopInset(
                    targetToken,
                    LiveTaskTransaction.sharedInsetsOwner(),
                    LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                    LiveTaskTransaction.defaultStatusBarsInsetType(),
                    displayId,
                    window.taskId);
            if (!cleared) {
                cleared = transactions.clearTaskTopInset(
                        targetToken,
                        LiveTaskTransaction.sharedInsetsOwner(),
                        LiveCanvasPolicy.SYNTHETIC_STATUS_BAR_INSET_INDEX,
                        LiveTaskTransaction.defaultStatusBarsInsetType(),
                        displayId,
                        window.taskId);
            }
            if (cleared) {
                window.consumeAppliedTopInsetToken();
                return true;
            }
            return false;
        } catch (Exception | LinkageError error) {
            Log.w("WorkbenchLive", "Unable to clear synthetic status-bar inset display=" + displayId, error);
            return false;
        }
    }
}
