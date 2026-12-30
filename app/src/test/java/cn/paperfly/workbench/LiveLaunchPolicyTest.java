package cn.paperfly.workbench;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public final class LiveLaunchPolicyTest {
    @Test public void restoreOnlyAnUnambiguousPinnedTaskOnItsOwnDisplay() {
        Object token=new Object();
        assertTrue(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,9,10,42,token,9,10,42,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,2,true,9,10,42,token,9,10,42,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,false,9,10,42,token,9,10,42,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,0,10,42,token,0,10,42,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,9,10,42,token,0,10,42,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,9,10,42,token,9,0,42,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,9,10,42,token,9,10,43,token));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,9,10,42,token,9,10,42,new Object()));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,1,1,true,9,10,42,null,9,10,42,null));
        assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(2,2,1,true,9,10,42,token,9,10,42,token));
        for(int mode:new int[]{0,1,3,4,5,6,120})
            assertFalse(LiveLaunchPolicy.canRestorePictureInPicture(mode,1,1,true,9,10,42,token,9,10,42,token));
    }

    @Test public void visibleSystemWindowBlocksColdStartEvenWithoutRecentEntry() {
        for (int mode : new int[]{2, 3, 4, 5, 6, 111}) {
            assertTrue(LiveLaunchPolicy.conflictsWithVisibleWindow(0, 0, 0, true,
                    "video", "video", null, mode, "vendor-mini-window"));
            assertTrue(LiveLaunchPolicy.conflictsWithVisibleWindow(0, 10, 10, true,
                    "video", null, "video", mode, null));
        }
        assertFalse(LiveLaunchPolicy.conflictsWithVisibleWindow(0, 0, 0, true,
                "video", "video", "video", 120, "oplus-magic-windows"));
        for (int mode : new int[]{0, 1}) assertFalse(LiveLaunchPolicy.conflictsWithVisibleWindow(
                0, 0, 0, true, "video", "video", "video", mode, null));
        assertFalse(LiveLaunchPolicy.conflictsWithVisibleWindow(0, 10, 0, true, "x", "x", null, 2, null));
        assertFalse(LiveLaunchPolicy.conflictsWithVisibleWindow(1, 0, 0, true, "x", "x", null, 2, null));
        assertFalse(LiveLaunchPolicy.conflictsWithVisibleWindow(0, 0, 0, false, "x", "x", null, 5, null));
        assertFalse(LiveLaunchPolicy.conflictsWithVisibleWindow(0, 0, 0, true, "x", "y", "y", 5, null));
    }

    @Test public void staleRecentTaskNotInLiveRootsFallsBackToColdLaunch() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(99, 0, 0, "com.other.app", "com.other.app", true, true));
        assertEquals(LiveLaunchPolicy.RecentDecision.FALLBACK_COLD_LAUNCH,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void isolatedDisplayZeroRootResumes() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 0, 0, "com.tencent.mm", "com.tencent.mm", false, true));
        assertEquals(LiveLaunchPolicy.RecentDecision.RESUME,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void nonIsolatedVisibleDisplayZeroRootRejectsAsSystemMultiWindow() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 0, 0, "com.tencent.mm", "com.tencent.mm", true, false));
        assertEquals(LiveLaunchPolicy.RecentDecision.REJECT_SYSTEM_MULTI_WINDOW,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void nonIsolatedBackgroundDisplayZeroRootFallsBackToColdLaunch() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 0, 0, "com.tencent.mm", "com.tencent.mm", false, false));
        assertEquals(LiveLaunchPolicy.RecentDecision.FALLBACK_COLD_LAUNCH,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void taskAlreadyOnOtherDisplayFallsBackToColdLaunch() {
        List<LiveLaunchPolicy.RootSnapshot> live = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(42, 17, 0, "com.tencent.mm", "com.tencent.mm", true, false));
        assertEquals(LiveLaunchPolicy.RecentDecision.FALLBACK_COLD_LAUNCH,
                LiveLaunchPolicy.classifyRecentCandidate(42, 0, "com.tencent.mm", live));
    }

    @Test public void awaitRootReturnsImmediatelyOnFirstHitWithoutSleeping() throws Exception {
        AtomicInteger sleeps = new AtomicInteger();
        String result = LiveLaunchPolicy.awaitRoot(new LiveLaunchPolicy.SettleBackend<String>() {
            @Override public String pollOnce() { return "task-1"; }
            @Override public void sleep(long millis) { sleeps.incrementAndGet(); }
        }, 5, 80L);
        assertEquals("task-1", result);
        assertEquals(0, sleeps.get());
    }

    @Test public void awaitRootRetriesUntilTaskAppears() throws Exception {
        AtomicInteger polls = new AtomicInteger();
        AtomicInteger sleeps = new AtomicInteger();
        String result = LiveLaunchPolicy.awaitRoot(new LiveLaunchPolicy.SettleBackend<String>() {
            @Override public String pollOnce() { return polls.incrementAndGet() >= 3 ? "task-3" : null; }
            @Override public void sleep(long millis) { sleeps.incrementAndGet(); }
        }, 5, 80L);
        assertEquals("task-3", result);
        assertEquals(3, polls.get());
        assertEquals(2, sleeps.get());
    }

    @Test public void missingTaskDiagnosticsIdentifyHostEscapeAndCrossPackageHandoff() {
        List<LiveLaunchPolicy.RootSnapshot> escaped = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(7, 0, 0, "com.google.android.apps.bard",
                        "com.google.android.apps.bard", true, true));
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.google.android.apps.bard", 0, 12, escaped)
                .contains("display 0"));

        List<LiveLaunchPolicy.RootSnapshot> handoff = Collections.singletonList(
                new LiveLaunchPolicy.RootSnapshot(8, 12, 0, "com.vendor.redirect",
                        "com.vendor.redirect", true, false));
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12, handoff)
                .contains("com.vendor.redirect"));

        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12, Arrays.asList()));
    }

    @Test public void missingTaskDiagnosticsIgnoreUnchangedBackgroundAndExistingDisplayTasks() {
        LiveLaunchPolicy.RootSnapshot bgOnDisplayZero = new LiveLaunchPolicy.RootSnapshot(
                7, 0, 0, "com.example.app", "com.example.app", false, true);
        // Without beforeRoots, invisible display-0 root is not reported as escaped.
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                        Collections.singletonList(bgOnDisplayZero)));
        // With beforeRoots, an unchanged background root on display 0 is not reported as escaped.
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                        Collections.singletonList(bgOnDisplayZero),
                        Collections.singletonList(bgOnDisplayZero)));
        // If that pre-existing display-0 root became visible after launch, report the escape.
        LiveLaunchPolicy.RootSnapshot visibleOnDisplayZero = new LiveLaunchPolicy.RootSnapshot(
                7, 0, 0, "com.example.app", "com.example.app", true, true);
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                Collections.singletonList(bgOnDisplayZero),
                Collections.singletonList(visibleOnDisplayZero)).contains("display 0"));
        // A brand-new task appearing on display 0 after launch is reported as escaped.
        assertTrue(LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                Collections.emptyList(),
                Collections.singletonList(bgOnDisplayZero)).contains("display 0"));
        // Existing visible sibling on another virtual display (e.g. additional window launch) is ignored.
        LiveLaunchPolicy.RootSnapshot siblingOnDisplay11 = new LiveLaunchPolicy.RootSnapshot(
                9, 11, 0, "com.example.app", "com.example.app", true, true);
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask("com.example.app", 0, 12,
                        Collections.singletonList(siblingOnDisplay11),
                        Collections.singletonList(siblingOnDisplay11)));
    }

    @Test public void isSecurityFailureUnwrapsReflectiveExceptionChains() {
        assertTrue(LiveLaunchPolicy.isSecurityFailure(new SecurityException("denied")));
        assertTrue(LiveLaunchPolicy.isSecurityFailure(
                new java.lang.reflect.InvocationTargetException(new SecurityException("Permission Denial"))));
        assertTrue(LiveLaunchPolicy.isSecurityFailure(
                new RuntimeException("outer", new java.lang.reflect.InvocationTargetException(
                        new SecurityException("nested")))));
        assertFalse(LiveLaunchPolicy.isSecurityFailure(new IllegalStateException("transient")));
        assertFalse(LiveLaunchPolicy.isSecurityFailure(
                new java.lang.reflect.InvocationTargetException(new IllegalStateException("transient"))));
        assertFalse(LiveLaunchPolicy.isSecurityFailure(null));
    }

    @Test public void acceptsIsolatedFullscreenAndVendorMagicWindowTasks() {
        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 1, "fullscreen", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isVendorMagicWindowMode(1, "fullscreen"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 120, "oplus-magic-windows", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(120, "oplus-magic-windows"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 103, "magic-window", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(103, "magic-window"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 105, "zui-parallel-window", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(105, "zui-parallel-window"));

        assertTrue(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 106, "miui-embedded", new int[]{704}));
        assertTrue(LiveLaunchPolicy.isVendorMagicWindowMode(106, "miui-embedded"));
    }

    @Test public void userMessageForFailureMapsKnownReasonsAndFallsBackCleanly() {
        assertEquals("请先退出系统分屏或小窗 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("java.lang.IllegalStateException: 请先退出该应用的系统分屏或小窗，再加入工作台"));
        assertEquals("应用跳回主屏 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("此应用跳转到物理主屏(display 0)，未进入工作台显示器，已撤销窗口"));
        assertEquals("受系统权限限制 · 无法打开",
                LiveLaunchPolicy.userMessageForFailure("java.lang.SecurityException: Permission Denial: starting Intent"));
        assertEquals("启动超时 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("命令超时（18秒），未确认执行结果"));
        assertEquals("服务已断开 · 返回首页重连",
                LiveLaunchPolicy.userMessageForFailure("android.os.DeadObjectException"));
        assertEquals("请回到工作台 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("java.lang.SecurityException: 工作台任务已变化"));
        assertEquals("应用入口暂不可用 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("java.lang.SecurityException: 此应用入口不可用"));
        assertEquals(LiveLaunchPolicy.DEFAULT_OPEN_FAILURE_MESSAGE,
                LiveLaunchPolicy.userMessageForFailure("unknown error"));
        assertEquals(LiveLaunchPolicy.DEFAULT_OPEN_FAILURE_MESSAGE,
                LiveLaunchPolicy.userMessageForFailure(null));
    }

    @Test public void rejectsSystemSplitFreeformZoomPipAndSharedRootsForResume() {
        for (int mode : new int[]{0, 2, 5, 6}) {
            assertFalse(LiveLaunchPolicy.isVendorMagicWindowMode(mode, "oplus-magic-windows"));
            assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                    704, 704, 0, 0, 0, 1, mode, "oplus-magic-windows", new int[]{704}));
        }
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 100, "oplus-zoom", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 102, "unknown-mode", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 120, null, new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 1, 120, "oplus-magic-windows", new int[]{704, 705}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 0, 0, 2, 120, "oplus-magic-windows", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 12, 0, 0, 1, 120, "oplus-magic-windows", new int[]{704}));
        assertFalse(LiveLaunchPolicy.isIsolatedResumeTarget(
                704, 704, 0, 999, 0, 1, 120, "oplus-magic-windows", new int[]{704}));
    }

    @Test public void launcherRetryIsRestrictedToLenovoPrimaryDouyin() {
        for (String pkg : List.of("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite")) {
            assertTrue(LiveLaunchPolicy.allowLauncherRetry("LENOVO", pkg, 0, false));
            assertFalse(LiveLaunchPolicy.allowLauncherRetry("Lenovo", pkg, 999, false));
            assertFalse(LiveLaunchPolicy.allowLauncherRetry("Lenovo", pkg, 0, true));
            assertFalse(LiveLaunchPolicy.allowLauncherRetry("Xiaomi", pkg, 0, false));
        }
        assertFalse(LiveLaunchPolicy.allowLauncherRetry("Lenovo", "com.ss.android.ugc.aweme.other", 0, false));
    }

    @Test public void noRetryOnDenialOrUncertainCommandCompletion() {
        assertTrue(LiveLaunchPolicy.retryableStart(0, "Status: ok", null));
        assertTrue(LiveLaunchPolicy.retryableStart(1, "Error: Activity not started", null));
        for (String detail : List.of("Permission Denial", "not allowed", "SecurityException",
                "Status: timeout", "permission denied", "RemoteException")) {
            assertFalse(LiveLaunchPolicy.retryableStart(0, detail, null));
        }
        assertFalse(LiveLaunchPolicy.retryableStart(-1, "", "命令超时"));
    }

    @Test public void noRetryAfterRedirectUnlockOrHostDeparture() {
        assertTrue(LiveLaunchPolicy.canRetryLauncher("app", 0, 8, true, List.of()));
        assertFalse(LiveLaunchPolicy.canRetryLauncher("app", 0, 8, false, List.of()));
        assertFalse(LiveLaunchPolicy.canRetryLauncher("app", 0, 0, true, List.of()));
        for (LiveLaunchPolicy.RootSnapshot root : List.of(
                new LiveLaunchPolicy.RootSnapshot(1, 8, 0, "lock", "lock", true, false),
                new LiveLaunchPolicy.RootSnapshot(2, 0, 0, "app", null, false, true),
                new LiveLaunchPolicy.RootSnapshot(3, 9, 0, null, "app", true, false))) {
            assertFalse(LiveLaunchPolicy.canRetryLauncher("app", 0, 8, true, List.of(root)));
        }
        assertEquals("应用未进入工作台 · 点按重试",
                LiveLaunchPolicy.userMessageForFailure("此应用未进入工作台显示器，已撤销窗口"));
    }

    @Test public void geminiDelegateHostAllowlistIsStrictAndOneWay() {
        assertEquals(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                LiveLaunchPolicy.delegateHostPackage(LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE));
        assertTrue(LiveLaunchPolicy.hasLaunchDelegate(LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE));
        assertTrue(LiveLaunchPolicy.isAllowedLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));
        assertTrue(LiveLaunchPolicy.matchesRuntimePackage(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE));
        assertTrue(LiveLaunchPolicy.matchesRuntimePackage(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));

        // Reverse direction and unrelated packages must remain strictly rejected.
        assertNull(LiveLaunchPolicy.delegateHostPackage(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));
        assertFalse(LiveLaunchPolicy.hasLaunchDelegate(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));
        assertFalse(LiveLaunchPolicy.isAllowedLaunchDelegate(
                LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE));
        assertFalse(LiveLaunchPolicy.isAllowedLaunchDelegate(
                "com.example.app", LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));
        assertFalse(LiveLaunchPolicy.isAllowedLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, "com.android.chrome"));
        assertFalse(LiveLaunchPolicy.isAllowedLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, null));
        assertFalse(LiveLaunchPolicy.matchesRuntimePackage(null, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));
        assertFalse(LiveLaunchPolicy.matchesRuntimePackage(LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, null));
    }

    @Test public void classifyLaunchCandidateEnforcesDisplayUserTokenAndOwnershipBoundaries() {
        Object token = new Object();
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.DELEGATE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        0, 0, 12, 12, true, token, false));
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.DIRECT,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE,
                        0, 0, 12, 12, true, token, false));
        // Clone user matches only its own userId.
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.DELEGATE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        999, 999, 12, 12, true, token, false));
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.NONE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        999, 0, 12, 12, true, token, false));
        // Wrong display (e.g. unrelated Google on display 0) is rejected.
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.NONE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        0, 0, 12, 0, true, token, false));
        // Missing token when required is rejected; null token on legacy API (requireToken=false) is allowed.
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.NONE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        0, 0, 12, 12, true, null, false));
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.DELEGATE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        0, 0, 12, 12, false, null, false));
        // A task already owned by another workbench window (e.g. live or hibernated Google) is rejected.
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.NONE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        0, 0, 12, 12, true, token, true));
        // Arbitrary package redirecting to Google is rejected.
        assertEquals(LiveLaunchPolicy.LaunchMatchKind.NONE,
                LiveLaunchPolicy.classifyLaunchCandidate(
                        "com.example.app", LiveLaunchPolicy.GOOGLE_HOST_PACKAGE,
                        0, 0, 12, 12, true, token, false));
    }

    @Test public void shouldWaitForLaunchDelegateOnlyWaitsBoundedPollsForKnownStubs() {
        assertFalse(LiveLaunchPolicy.shouldWaitForLaunchDelegate("com.example.app", 1, 0, 25));
        assertTrue(LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, 1, 0, 25));
        assertTrue(LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.DELEGATE_TRAMPOLINE_SETTLE_POLLS, 1, 25));
        assertFalse(LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, LiveLaunchPolicy.DELEGATE_TRAMPOLINE_SETTLE_POLLS + 1, 2, 25));
        // Never defer past the final poll attempt.
        assertFalse(LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, 1, 24, 25));
    }

    @Test public void describeMissingTaskHandlesGeminiDelegateEscapesWithoutFalseBlame() {
        LiveLaunchPolicy.RootSnapshot preExistingBgGoogle = new LiveLaunchPolicy.RootSnapshot(
                50, 0, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, false, true);
        // Unchanged pre-existing background Google on display 0 must not be blamed as escaped.
        assertEquals("此应用未进入工作台显示器，已撤销窗口",
                LiveLaunchPolicy.describeMissingTask(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, 0, 12,
                        Collections.singletonList(preExistingBgGoogle),
                        Collections.singletonList(preExistingBgGoogle)));
        // A newly-created Google task on display 0 after launching Gemini is reported as escaped.
        LiveLaunchPolicy.RootSnapshot escapedGoogle = new LiveLaunchPolicy.RootSnapshot(
                51, 0, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, true, true);
        assertTrue(LiveLaunchPolicy.describeMissingTask(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, 0, 12,
                Collections.singletonList(preExistingBgGoogle),
                Arrays.asList(preExistingBgGoogle, escapedGoogle)).contains("display 0"));
        // Unauthorized redirect from Gemini to another package is still reported as cross-package handoff.
        LiveLaunchPolicy.RootSnapshot unauthorized = new LiveLaunchPolicy.RootSnapshot(
                52, 12, 0, "com.android.vending", "com.android.vending", true, false);
        assertTrue(LiveLaunchPolicy.describeMissingTask(
                LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, 0, 12,
                Collections.emptyList(),
                Collections.singletonList(unauthorized)).contains("com.android.vending"));
        // Arbitrary app redirecting to Google is still reported as cross-package handoff.
        LiveLaunchPolicy.RootSnapshot ordinaryToGoogle = new LiveLaunchPolicy.RootSnapshot(
                53, 12, 0, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, true, false);
        assertTrue(LiveLaunchPolicy.describeMissingTask(
                "com.example.app", 0, 12,
                Collections.emptyList(),
                Collections.singletonList(ordinaryToGoogle)).contains(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE));
    }

    @Test public void preExistingDelegateRootProtectionGuardsDisplayZeroVisibleAndMultiWindowTasks() {
        // Any task on another virtual or external display must be protected.
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(10, false, 1, "fullscreen"));
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(10, true, 1, "fullscreen"));
        // Visible display-0 Google tasks (fullscreen or multi-window) must be protected.
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, true, 1, "fullscreen"));
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, true, 5, "freeform"));
        // Non-fullscreen display-0 Google tasks (split/freeform/PiP/zoom) must be protected even if not visible.
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, false, 2, "pinned"));
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, false, 5, "freeform"));
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, false, 6, "multi-window"));
        assertTrue(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, false, 100, "oplus-zoom"));
        // Invisible fullscreen background task on display 0 remains eligible for Android's own relaunch reuse.
        assertFalse(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, false, 1, "fullscreen"));
        assertFalse(LiveLaunchPolicy.isProtectedPreExistingDelegateRoot(0, false, 0, null));
    }

    @Test public void delayedDelegateTrampolineSettleBindsDelegateOverStub() throws Exception {
        // Simulate a slow cold-start where the bard stub stays visible for 5 polls before Google arrives.
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger directOnlyPolls = new AtomicInteger();
        Object token = new Object();
        String chosen = LiveLaunchPolicy.awaitRoot(new LiveLaunchPolicy.SettleBackend<String>() {
            @Override public String pollOnce() {
                int attempt = attempts.getAndIncrement();
                String observedPkg = attempt < 5
                        ? LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE
                        : LiveLaunchPolicy.GOOGLE_HOST_PACKAGE;
                LiveLaunchPolicy.LaunchMatchKind kind = LiveLaunchPolicy.classifyLaunchCandidate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, observedPkg,
                        0, 0, 12, 12, true, token, false);
                if (kind == LiveLaunchPolicy.LaunchMatchKind.DELEGATE) {
                    return observedPkg;
                }
                if (kind == LiveLaunchPolicy.LaunchMatchKind.DIRECT) {
                    int polls = directOnlyPolls.incrementAndGet();
                    if (!LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                            LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, polls, attempt, 25)) {
                        return observedPkg;
                    }
                }
                return null;
            }
            @Override public void sleep(long millis) {}
        }, 25, 0L);
        assertEquals(LiveLaunchPolicy.GOOGLE_HOST_PACKAGE, chosen);
        assertEquals(6, attempts.get());

        // If the stub never delegates (standalone app), fall back to DIRECT after bounded wait.
        AtomicInteger standaloneAttempts = new AtomicInteger();
        AtomicInteger standaloneDirect = new AtomicInteger();
        String standalone = LiveLaunchPolicy.awaitRoot(new LiveLaunchPolicy.SettleBackend<String>() {
            @Override public String pollOnce() {
                int attempt = standaloneAttempts.getAndIncrement();
                int polls = standaloneDirect.incrementAndGet();
                if (!LiveLaunchPolicy.shouldWaitForLaunchDelegate(
                        LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, polls, attempt, 25)) {
                    return LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE;
                }
                return null;
            }
            @Override public void sleep(long millis) {}
        }, 25, 0L);
        assertEquals(LiveLaunchPolicy.GEMINI_LAUNCHER_PACKAGE, standalone);
        assertEquals(LiveLaunchPolicy.DELEGATE_TRAMPOLINE_SETTLE_POLLS + 1, standaloneAttempts.get());
    }

    @Test public void strictTaskIdentityRequiresMatchingUserIdTaskIdAndTokenBeforeMigration() {
        Object token = new Object();
        Object otherToken = new Object();
        assertTrue(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, token, 0, 42, token, true));
        assertTrue(LiveLaunchPolicy.matchesStrictTaskIdentity(999, 42, token, 999, 42, token, true));
        assertTrue(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, null, 0, 42, null, false));
        // Wrong user, wrong taskId, or mismatched/missing token when required must be rejected.
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, token, 999, 42, token, true));
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, token, 0, 43, token, true));
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, token, 0, 42, otherToken, true));
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, null, 0, 42, token, true));
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(0, 42, token, 0, 42, null, true));
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(0, -1, token, 0, -1, token, true));
        assertFalse(LiveLaunchPolicy.matchesStrictTaskIdentity(-1, 42, token, -1, 42, token, true));
    }
}
