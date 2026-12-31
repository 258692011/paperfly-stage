package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import cn.paperfly.workbench.CrossAppLaunchPolicy.RootSnapshot;
import cn.paperfly.workbench.CrossAppLaunchPolicy.WindowSnapshot;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class CrossAppLaunchPolicyTest {

    @Test
    public void handoffsMovedPausedRailTaskBackToItsOwnedDisplay() {
        Object browserToken = new Object();
        Object biliToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-bili", 11, "com.example.piliplus", 0, 202, biliToken, false, false)
        );
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 0, true, "com.example.piliplus", "com.example.piliplus", biliToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true)
        );

        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots);
        assertNotNull(plan);
        assertEquals("w-bili", plan.targetWindowId);
        assertEquals(11, plan.targetDisplayId);
        assertEquals(10, plan.sourceDisplayId);
        assertEquals(202, plan.taskId);
        assertEquals(biliToken, plan.taskToken);
        assertTrue(plan.targetWasPaused);
    }

    @Test
    public void handoffsMovedPausedRailTaskEvenWhenStillHiddenOnSourceDisplay() {
        Object browserToken = new Object();
        Object settingsToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-settings", 11, "com.android.settings", 0, 202, settingsToken, false, false)
        );
        // On AOSP Android 16, a paused rail task reparented onto the source display may still carry
        // setHidden(true) and report visible=false while emptying its original rail display.
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 0, false, "com.android.settings", "com.android.settings", settingsToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true)
        );

        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots);
        assertNotNull(plan);
        assertEquals("w-settings", plan.targetWindowId);
        assertEquals(11, plan.targetDisplayId);
        assertEquals(202, plan.taskId);
        assertTrue(plan.targetWasPaused);
    }

    @Test
    public void handoffsFreshLauncherTaskWhenTargetDisplayIsEmpty() {
        Object browserToken = new Object();
        Object oldBiliToken = new Object();
        Object newBiliToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-bili", 11, "com.example.piliplus", 0, 202, oldBiliToken, true, false, "Main")
        );
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(305, 10, 0, true, "com.example.piliplus", "com.example.piliplus", newBiliToken, true, "Main"),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true)
        );

        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots);
        assertNotNull(plan);
        assertEquals("w-bili", plan.targetWindowId);
        assertEquals(11, plan.targetDisplayId);
        assertEquals(305, plan.taskId);
        assertEquals(newBiliToken, plan.taskToken);
        assertFalse(plan.targetWasPaused);
    }

    @Test public void receiverLaunchFlagsAndChangedActivityDoNotIdentifyAnAppLauncher() {
        String main = "android.intent.action.MAIN";
        assertFalse(LiveActivityLayout.isLauncherRequest(main, 0x1a000000));
        assertFalse(LiveActivityLayout.isLauncherRequest(main, 0x1a800000));
        assertFalse(LiveActivityLayout.isLauncherRequest(null, 0x14000000));
        assertFalse(LiveActivityLayout.isLauncherRequest(null, 0x40000000));
        assertFalse(LiveActivityLayout.isLauncherRequest("android.intent.action.SEND", 0x10000000));
        assertTrue(LiveActivityLayout.isLauncherRequest(main, 0x10200000));
    }

    @Test public void independentReceiverAndSuccessorsStayWithCallerWhetherResidentIsActiveOrPaused() {
        Object token = new Object();
        Object receiver = new Object();
        for (boolean active : new boolean[]{true, false}) {
            WindowSnapshot inbox = new WindowSnapshot("inbox", 11, "inbox", 0, 202, token, active, false, "Main");
            WindowSnapshot caller = new WindowSnapshot("caller", 10, "video", 0, 101, new Object(), true, false);
            RootSnapshot resident = new RootSnapshot(202, 11, 0, active, "inbox", "inbox", token, true, "Main");
            RootSnapshot source = new RootSnapshot(101, 10, 0, false, "video", "video", caller.taskToken, true);
            List<WindowSnapshot> windows = List.of(caller, inbox);
            for (String activity : List.of("Entry", "Bridge", "RecipientPicker", "Main")) {
                RootSnapshot incoming = new RootSnapshot(305, 10, 0, true, "inbox", "inbox", receiver, true, activity);
                List<RootSnapshot> roots = List.of(incoming, source, resident);
                assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots));
                assertNull(CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, roots));
                // The resident can disappear between probes. A relay is still not a new launcher.
                if (!activity.equals("Main")) {
                    assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(source, incoming)));
                    assertNull(CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, List.of(source, incoming)));
                }
            }
        }
    }

    @Test public void visibleReceiverKeepsInputUntilItHandsOffToTheTrackedTask() {
        WindowSnapshot caller = new WindowSnapshot("caller", 10, "video", 0, 101, new Object(), true, false);
        WindowSnapshot inbox = new WindowSnapshot("inbox", 11, "inbox", 0, 202, new Object(), false, false, "Main");
        RootSnapshot receiver = new RootSnapshot(305, 10, 0, true, "inbox", "inbox", new Object(), true, "Entry");
        RootSnapshot original = new RootSnapshot(202, 10, 0, false, "inbox", "inbox", inbox.taskToken, true, "Next");
        List<WindowSnapshot> windows = List.of(caller, inbox);
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(receiver, original)));
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(original, receiver)));
        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(original));
        assertNotNull(plan);
        assertTrue(plan.targetWasPaused);
        assertEquals(inbox.taskToken, plan.taskToken);
    }

    @Test public void noPackageFallbackOnIdentityConflictCloneOrVisiblePhysicalTask() {
        WindowSnapshot caller = new WindowSnapshot("caller", 10, "video", 0, 101, new Object(), true, false);
        WindowSnapshot inbox = new WindowSnapshot("inbox", 11, "inbox", 0, 202, new Object(), false, false, "Main");
        List<WindowSnapshot> windows = List.of(caller, inbox);
        for (RootSnapshot root : List.of(
                new RootSnapshot(202, 10, 0, true, "inbox", "inbox", new Object(), true, "Main"),
                new RootSnapshot(305, 10, 0, true, "inbox", "inbox", inbox.taskToken, true, "Main"),
                new RootSnapshot(202, 10, 0, true, "inbox", "inbox", null, true, "Main"),
                new RootSnapshot(202, 10, 128, true, "inbox", "inbox", inbox.taskToken, true, "Main"),
                new RootSnapshot(202, 0, 0, true, "inbox", "inbox", inbox.taskToken, true, "Main"),
                new RootSnapshot(305, 10, 0, true, "inbox", "other", new Object(), true, "Main"))) {
            assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(root)));
            assertNull(CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, List.of(root)));
        }
        WindowSnapshot clone = new WindowSnapshot("clone", 12, "inbox", 128, 206, new Object(), false, false, "Main");
        RootSnapshot fresh = new RootSnapshot(305, 10, 128, true, "inbox", "inbox", new Object(), true, "Main");
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, List.of(caller, inbox, clone), List.of(fresh)));
        RootSnapshot hidden = new RootSnapshot(202, 0, 0, false, "inbox", "inbox", inbox.taskToken, true, "Main");
        assertEquals(hidden, CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, List.of(hidden)));
    }

    @Test
    public void ignoresEmbeddedActivityInsideSourceTaskStack() {
        Object browserToken = new Object();
        Object biliToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-bili", 11, "com.example.piliplus", 0, 202, biliToken, true, false)
        );
        // Same taskId=101 with basePackageName=browser and topPackageName=piliplus (startActivityForResult)
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.example.piliplus", browserToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(202, 11, 0, true, "com.example.piliplus", "com.example.piliplus", biliToken, true)
        );

        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots));
    }

    @Test
    public void ignoresSystemResolverAndUnopenedApps() {
        Object browserToken = new Object();
        Object resolverToken = new Object();
        Object otherAppToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-bili", 11, "com.example.piliplus", 0, 202, new Object(), true, false)
        );
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(401, 10, 0, true, "com.android.intentresolver", "com.android.intentresolver", resolverToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(402, 10, 0, true, "com.unopened.app", "com.unopened.app", otherAppToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true)
        );

        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots));
    }

    @Test
    public void isolatesCloneUserFromPrimaryUser() {
        Object browserToken = new Object();
        Object wxPrimaryToken = new Object();
        Object wxCloneToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-wx-0", 11, "com.tencent.mm", 0, 201, wxPrimaryToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-wx-128", 12, "com.tencent.mm", 128, 202, wxCloneToken, false, false)
        );
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 128, true, "com.tencent.mm", "com.tencent.mm", wxCloneToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(201, 11, 0, true, "com.tencent.mm", "com.tencent.mm", wxPrimaryToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true)
        );

        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots);
        assertNotNull(plan);
        assertEquals("w-wx-128", plan.targetWindowId);
        assertEquals(12, plan.targetDisplayId);
        assertTrue(plan.targetWasPaused);
    }

    @Test
    public void skipsAmbiguousMultiInstanceUnlessTaskIdentityMatches() {
        Object browserToken = new Object();
        Object inst1Token = new Object();
        Object inst2Token = new Object();
        Object newTaskToken = new Object();
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-doc-1", 11, "com.example.docs", 0, 201, inst1Token, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-doc-2", 12, "com.example.docs", 0, 202, inst2Token, true, true)
        );
        // Both displays still populated and a 3rd fresh task appeared -> ambiguous, do not guess.
        List<CrossAppLaunchPolicy.RootSnapshot> ambiguousRoots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(303, 10, 0, true, "com.example.docs", "com.example.docs", newTaskToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(201, 11, 0, true, "com.example.docs", "com.example.docs", inst1Token, true),
                new CrossAppLaunchPolicy.RootSnapshot(202, 12, 0, true, "com.example.docs", "com.example.docs", inst2Token, true)
        );
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, ambiguousRoots));

        // Exact match on inst2Token moved to display 10 -> unambiguous.
        List<CrossAppLaunchPolicy.RootSnapshot> exactRoots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 0, true, "com.example.docs", "com.example.docs", inst2Token, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(201, 11, 0, true, "com.example.docs", "com.example.docs", inst1Token, true)
        );
        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, exactRoots);
        assertNotNull(plan);
        assertEquals("w-doc-2", plan.targetWindowId);
        assertEquals(12, plan.targetDisplayId);
    }

    @Test
    public void findsDisplacedTaskForRailResumeFallback() {
        Object browserToken = new Object();
        Object biliToken = new Object();
        CrossAppLaunchPolicy.WindowSnapshot browser = new CrossAppLaunchPolicy.WindowSnapshot(
                "w-browser", 10, "com.microsoft.emmx", 0, 101, browserToken, true, false);
        CrossAppLaunchPolicy.WindowSnapshot bili = new CrossAppLaunchPolicy.WindowSnapshot(
                "w-bili", 11, "com.example.piliplus", 0, 202, biliToken, false, false);
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(browser, bili);
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 0, true, "com.example.piliplus", "com.example.piliplus", biliToken, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", browserToken, true)
        );

        CrossAppLaunchPolicy.RootSnapshot displaced = CrossAppLaunchPolicy.findDisplacedTask(bili, windows, roots);
        assertNotNull(displaced);
        assertEquals(202, displaced.taskId);
        assertEquals(10, displaced.displayId);

        // If display 11 still has its task, no displacement.
        List<CrossAppLaunchPolicy.RootSnapshot> normalRoots = Collections.singletonList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 11, 0, false, "com.example.piliplus", "com.example.piliplus", biliToken, true));
        assertNull(CrossAppLaunchPolicy.findDisplacedTask(bili, windows, normalRoots));
    }

    @Test
    public void validatesIsolatedTaskOnVirtualDisplay() {
        assertTrue(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 0, 0, 1, 1, new int[]{202}));
        assertTrue(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 0, 0, 1, 1, new int[0]));
        assertTrue(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 0, 0, 1, 1, null));
        assertFalse(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 11, 0, 0, 1, 1, new int[]{202}));
        assertFalse(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 10, 0, 1, 1, new int[]{202}));
        assertFalse(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 0, 0, 2, 1, new int[]{202}));
        assertFalse(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 0, 0, 1, 6, new int[]{202}));
        assertFalse(CrossAppLaunchPolicy.isIsolatedOnDisplay(202, 10, 10, 0, 0, 1, 1, new int[]{202, 203}));
    }

    @Test
    public void android10CrossAppHandoffWorksWithoutStackTokenAndPreservesAmbiguityGuard() {
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, null, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-settings", 11, "com.android.settings", 0, 202, null, true, false)
        );
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 0, true, "com.android.settings", "com.android.settings", null, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", null, true)
        );

        // Android 11+ default (requireToken=true) continues to reject null tokens.
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots));

        // Android 10 (requireToken=false) hands off verified standalone stack by taskId + package + user.
        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, roots, false);
        assertNotNull(plan);
        assertEquals("w-settings", plan.targetWindowId);
        assertEquals(11, plan.targetDisplayId);
        assertEquals(202, plan.taskId);
        assertNull(plan.taskToken);

        // Multi-instance ambiguity without an exact taskId match must still be rejected on Android 10.
        List<CrossAppLaunchPolicy.WindowSnapshot> multiInstance = Arrays.asList(
                new CrossAppLaunchPolicy.WindowSnapshot("w-browser", 10, "com.microsoft.emmx", 0, 101, null, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-doc-1", 11, "com.example.doc", 0, 201, null, true, false),
                new CrossAppLaunchPolicy.WindowSnapshot("w-doc-2", 12, "com.example.doc", 0, 202, null, true, true)
        );
        List<CrossAppLaunchPolicy.RootSnapshot> ambiguousFresh = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(999, 10, 0, true, "com.example.doc", "com.example.doc", null, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", null, true),
                new CrossAppLaunchPolicy.RootSnapshot(201, 11, 0, true, "com.example.doc", "com.example.doc", null, true),
                new CrossAppLaunchPolicy.RootSnapshot(202, 12, 0, true, "com.example.doc", "com.example.doc", null, true)
        );
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, multiInstance, ambiguousFresh, false));
    }

    @Test
    public void android10ReclaimsDisplacedTaskWithoutStackToken() {
        CrossAppLaunchPolicy.WindowSnapshot browser = new CrossAppLaunchPolicy.WindowSnapshot(
                "w-browser", 10, "com.microsoft.emmx", 0, 101, null, true, false);
        CrossAppLaunchPolicy.WindowSnapshot settings = new CrossAppLaunchPolicy.WindowSnapshot(
                "w-settings", 11, "com.android.settings", 0, 202, null, true, false);
        List<CrossAppLaunchPolicy.WindowSnapshot> windows = Arrays.asList(browser, settings);
        List<CrossAppLaunchPolicy.RootSnapshot> roots = Arrays.asList(
                new CrossAppLaunchPolicy.RootSnapshot(202, 10, 0, true, "com.android.settings", "com.android.settings", null, true),
                new CrossAppLaunchPolicy.RootSnapshot(101, 10, 0, true, "com.microsoft.emmx", "com.microsoft.emmx", null, true)
        );

        assertNull(CrossAppLaunchPolicy.findDisplacedTask(settings, windows, roots));

        CrossAppLaunchPolicy.RootSnapshot displaced = CrossAppLaunchPolicy.findDisplacedTask(settings, windows, roots, false);
        assertNotNull(displaced);
        assertEquals(202, displaced.taskId);
        assertEquals(10, displaced.displayId);
        assertNull(displaced.token);
    }

    @Test public void completedShareCanReplaceTheResidentWithoutAMainIntent() {
        WindowSnapshot inbox = new WindowSnapshot("inbox", 11, "inbox", 0, 202, new Object(), false, false, "Main");
        WindowSnapshot video = new WindowSnapshot("video", 10, "video", 0, 101, new Object(), true, false);
        List<WindowSnapshot> windows = List.of(video, inbox);
        RootSnapshot caller = new RootSnapshot(101, 10, 0, false, "video", "video", video.taskToken, true);
        RootSnapshot home = new RootSnapshot(305, 10, 0, true, "inbox", "inbox", new Object(), true, null, "Main");
        RootSnapshot resident = new RootSnapshot(202, 11, 0, false, "inbox", "inbox", inbox.taskToken, true);
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(home, caller, resident)));
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(home)));
        for (RootSnapshot invalid : List.of(
                new RootSnapshot(305, 10, 0, true, "inbox", "inbox", new Object(), true, null, "Picker"),
                new RootSnapshot(305, 10, 0, true, "inbox", "inbox", new Object(), true),
                new RootSnapshot(305, 10, 0, true, "inbox", "inbox", null, true, null, "Main"),
                new RootSnapshot(305, 10, 0, true, "inbox", "inbox", new Object(), false, null, "Main"),
                new RootSnapshot(305, 10, 999, true, "inbox", "inbox", new Object(), true, null, "Main"),
                new RootSnapshot(305, 0, 0, true, "inbox", "inbox", new Object(), true, null, "Main"))) {
            assertNull(CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, List.of(caller, invalid)));
        }
        RootSnapshot sibling = new RootSnapshot(306, 10, 0, false, "inbox", "inbox", new Object(), true);
        assertNull(CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, List.of(caller, home, sibling)));
        CrossAppLaunchPolicy.HandoffPlan plan = CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(home, caller));
        assertNotNull(plan);
        assertEquals(11, plan.targetDisplayId);
        assertEquals(home.token, plan.taskToken);
        assertTrue(plan.requireSoleEntry);
        assertTrue(plan.targetWasPaused);

        // The user may have already switched away from the source when tapping Inbox.
        RootSnapshot hidden = new RootSnapshot(305, 10, 0, false, "inbox", "inbox", home.token, true, null, "Main");
        assertNull(CrossAppLaunchPolicy.findDisplacedTask(inbox, windows, List.of(caller, hidden)));
        WindowSnapshot paused = new WindowSnapshot("video", 10, "video", 0, 101, video.taskToken, false, false);
        assertEquals(hidden, CrossAppLaunchPolicy.findDisplacedTask(inbox, List.of(paused, inbox), List.of(hidden, caller)));
    }

    @Test public void primaryAndCloneSamePackageMutualShareHandoffsStrictlyByUserId() {
        Object mainToken = new Object();
        Object cloneToken = new Object();
        Object newCloneToken = new Object();
        Object newMainToken = new Object();
        WindowSnapshot wxMain = new WindowSnapshot(
                "w-wx-0", 10, "com.tencent.mm", 0, 101, mainToken, true, false, "com.tencent.mm.ui.LauncherUI");
        WindowSnapshot wxClone = new WindowSnapshot(
                "w-wx-999", 12, "com.tencent.mm", 999, 202, cloneToken, false, false, "com.tencent.mm.ui.LauncherUI");
        List<WindowSnapshot> windows = List.of(wxMain, wxClone);

        // Direction 1 (exact): Primary WeChat shares to paused Clone WeChat; clone's tracked task
        // moves onto display 10 (even still hidden) and must return strictly to display 12 (user 999).
        RootSnapshot mainRoot = new RootSnapshot(101, 10, 0, true, "com.tencent.mm", "com.tencent.mm", mainToken, true);
        RootSnapshot cloneDisplacedHidden = new RootSnapshot(
                202, 10, 999, false, "com.tencent.mm", "com.tencent.mm", cloneToken, true);
        CrossAppLaunchPolicy.HandoffPlan toClone = CrossAppLaunchPolicy.findCrossAppHandoff(
                10, windows, List.of(cloneDisplacedHidden, mainRoot));
        assertNotNull(toClone);
        assertEquals("w-wx-999", toClone.targetWindowId);
        assertEquals(12, toClone.targetDisplayId);
        assertEquals(202, toClone.taskId);
        assertTrue(toClone.targetWasPaused);

        // Direction 1 (completed-share replacement): Clone WeChat replaces its task with a sole-entry
        // LauncherUI on display 10 while primary WeChat's verified caller root remains on display 10.
        RootSnapshot cloneReplacement = new RootSnapshot(
                305, 10, 999, true, "com.tencent.mm", "com.tencent.mm", newCloneToken, true,
                null, "com.tencent.mm.ui.LauncherUI");
        CrossAppLaunchPolicy.HandoffPlan cloneReplacedPlan = CrossAppLaunchPolicy.findCrossAppHandoff(
                10, windows, List.of(cloneReplacement, mainRoot));
        assertNotNull(cloneReplacedPlan);
        assertEquals("w-wx-999", cloneReplacedPlan.targetWindowId);
        assertEquals(12, cloneReplacedPlan.targetDisplayId);
        assertEquals(305, cloneReplacedPlan.taskId);
        assertTrue(cloneReplacedPlan.requireSoleEntry);

        // Without the verified caller root on display 10, cross-user replacement must still fail closed.
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(10, windows, List.of(cloneReplacement)));

        // Direction 2 (reverse): Active Clone WeChat (display 12, user 999) shares to paused Primary WeChat
        // (display 10, user 0); replacement LauncherUI (user 0) returns strictly to display 10.
        WindowSnapshot wxMainPaused = new WindowSnapshot(
                "w-wx-0", 10, "com.tencent.mm", 0, 101, mainToken, false, false, "com.tencent.mm.ui.LauncherUI");
        WindowSnapshot wxCloneActive = new WindowSnapshot(
                "w-wx-999", 12, "com.tencent.mm", 999, 202, cloneToken, true, false, "com.tencent.mm.ui.LauncherUI");
        RootSnapshot cloneRoot = new RootSnapshot(202, 12, 999, false, "com.tencent.mm", "com.tencent.mm", cloneToken, true);
        RootSnapshot mainReplacement = new RootSnapshot(
                306, 12, 0, true, "com.tencent.mm", "com.tencent.mm", newMainToken, true,
                "com.tencent.mm.ui.LauncherUI", "com.tencent.mm.ui.LauncherUI");
        CrossAppLaunchPolicy.HandoffPlan toMain = CrossAppLaunchPolicy.findCrossAppHandoff(
                12, List.of(wxMainPaused, wxCloneActive), List.of(mainReplacement, cloneRoot));
        assertNotNull(toMain);
        assertEquals("w-wx-0", toMain.targetWindowId);
        assertEquals(10, toMain.targetDisplayId);
        assertEquals(306, toMain.taskId);
        assertTrue(toMain.targetWasPaused);

        // Wrong userId on replacement must never cross into the other WeChat window.
        RootSnapshot wrongUserRoot = new RootSnapshot(
                307, 12, 128, true, "com.tencent.mm", "com.tencent.mm", new Object(), true,
                "com.tencent.mm.ui.LauncherUI", "com.tencent.mm.ui.LauncherUI");
        assertNull(CrossAppLaunchPolicy.findCrossAppHandoff(
                12, List.of(wxMainPaused, wxCloneActive), List.of(wrongUserRoot, cloneRoot)));
    }

    @Test public void acceleratedAndProbeReturnAuthorizationMatchesFocusState() {
        assertTrue(CrossAppLaunchPolicy.canReturnFromSource(10, 10, true));
        assertFalse(CrossAppLaunchPolicy.canReturnFromSource(10, -1, true));
        assertFalse(CrossAppLaunchPolicy.canReturnFromSource(10, 12, true));
        assertFalse(CrossAppLaunchPolicy.canReturnFromSource(0, 0, true));

        assertTrue(CrossAppLaunchPolicy.canReturnFromSource(10, 10, false));
        assertTrue(CrossAppLaunchPolicy.canReturnFromSource(10, -1, false));
        assertFalse(CrossAppLaunchPolicy.canReturnFromSource(10, 12, false));
        assertFalse(CrossAppLaunchPolicy.canReturnFromSource(-1, -1, false));
    }

    @Test public void backgroundHandoffSelectsVerifiedDisplacedAndReplacementCrossUserOwnedTasks() {
        Object mainToken = new Object();
        Object cloneToken = new Object();
        Object qqToken = new Object();
        WindowSnapshot wxMain = new WindowSnapshot(
                "w-wx-0", 10, "com.tencent.mm", 0, 101, mainToken, true, false, "com.tencent.mm.ui.LauncherUI");
        WindowSnapshot wxClone = new WindowSnapshot(
                "w-wx-999", 12, "com.tencent.mm", 999, 202, cloneToken, false, false, "com.tencent.mm.ui.LauncherUI");
        WindowSnapshot qqMain = new WindowSnapshot("w-qq-0", 14, "com.tencent.mobileqq", 0, 303, qqToken, false, false);
        List<WindowSnapshot> windows = List.of(wxMain, wxClone, qqMain);

        // Exact tracked clone task (202, user 999) sits on display 10 (user 0); QQ (303, user 0) sits on display 10 (same user 0).
        RootSnapshot mainOn10 = new RootSnapshot(101, 10, 0, true, "com.tencent.mm", "com.tencent.mm", mainToken, true);
        RootSnapshot cloneOn10 = new RootSnapshot(202, 10, 999, false, "com.tencent.mm", "com.tencent.mm", cloneToken, true);
        RootSnapshot qqOn10 = new RootSnapshot(303, 10, 0, false, "com.tencent.mobileqq", "com.tencent.mobileqq", qqToken, true);
        RootSnapshot foreignUnowned = new RootSnapshot(999, 10, 999, true, "com.tencent.mm", "com.tencent.mm", new Object(), true);

        List<CrossAppLaunchPolicy.CrossUserBackgroundHandoff> selected =
                CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                        windows, List.of(mainOn10, cloneOn10, qqOn10, foreignUnowned), true);
        assertEquals(1, selected.size());
        assertEquals("w-wx-999", selected.get(0).targetWindowId);
        assertEquals(12, selected.get(0).targetDisplayId);
        assertFalse(selected.get(0).replacement);
        assertEquals(202, selected.get(0).task.id);
        assertEquals(10, selected.get(0).task.display);
        assertEquals(999, selected.get(0).task.user);
        assertEquals(cloneToken, selected.get(0).task.token);

        // Full sequence: replacement root appears on primary WeChat display -> immediate background
        // handoff before caller leaves display 10 -> replacement is selected and marked replacement=true,
        // enabling the engine to hand it off behind display 0 and update wxClone's tracked identity
        // before foreground reconcile.
        Object replacementToken = new Object();
        RootSnapshot cloneReplacementOn10 = new RootSnapshot(
                305, 10, 999, true, "com.tencent.mm", "com.tencent.mm", replacementToken, true,
                null, "com.tencent.mm.ui.LauncherUI");
        List<CrossAppLaunchPolicy.CrossUserBackgroundHandoff> replacedHandoff =
                CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                        windows, List.of(mainOn10, cloneReplacementOn10), true);
        assertEquals(1, replacedHandoff.size());
        assertEquals("w-wx-999", replacedHandoff.get(0).targetWindowId);
        assertEquals(12, replacedHandoff.get(0).targetDisplayId);
        assertTrue(replacedHandoff.get(0).replacement);
        assertEquals(305, replacedHandoff.get(0).task.id);
        assertEquals(10, replacedHandoff.get(0).task.display);
        assertEquals(999, replacedHandoff.get(0).task.user);
        assertEquals(replacementToken, replacedHandoff.get(0).task.token);

        // After updating wxClone's tracked identity to (305, replacementToken) and moving both tasks
        // behind display 0, foreground reconcile sees both exact tasks on display 0 cleanly.
        WindowSnapshot wxCloneUpdated = new WindowSnapshot(
                "w-wx-999", 12, "com.tencent.mm", 999, 305, replacementToken, false, false, "com.tencent.mm.ui.LauncherUI");
        RootSnapshot mainOnZero = new RootSnapshot(101, 0, 0, false, "com.tencent.mm", "com.tencent.mm", mainToken, true);
        RootSnapshot cloneOnZero = new RootSnapshot(305, 0, 999, false, "com.tencent.mm", "com.tencent.mm", replacementToken, true);
        assertEquals(cloneOnZero, CrossAppLaunchPolicy.findDisplacedTask(
                wxCloneUpdated, List.of(wxMain, wxCloneUpdated), List.of(mainOnZero, cloneOnZero), true));

        // Without caller root on display 10, replacement must fail closed (cannot guess without hasCallerRoot).
        assertTrue(CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                windows, List.of(cloneReplacementOn10), true).isEmpty());

        // Mismatched token, non-isolated, share picker (non-sole entry), or task already on display 0 / own display must be ignored.
        assertTrue(CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                windows, List.of(
                        mainOn10,
                        new RootSnapshot(202, 10, 999, false, "com.tencent.mm", "com.tencent.mm", new Object(), true)),
                true).isEmpty());
        assertTrue(CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                windows, List.of(
                        mainOn10,
                        new RootSnapshot(202, 10, 999, false, "com.tencent.mm", "com.tencent.mm", cloneToken, false)),
                true).isEmpty());
        assertTrue(CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                windows, List.of(
                        mainOn10,
                        new RootSnapshot(305, 10, 999, true, "com.tencent.mm", "com.tencent.mm", replacementToken, true,
                                null, "com.tencent.mm.ui.tools.ShareImgUI")),
                true).isEmpty());
        assertTrue(CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                windows, List.of(
                        mainOn10,
                        new RootSnapshot(202, 12, 999, false, "com.tencent.mm", "com.tencent.mm", cloneToken, true)),
                true).isEmpty());
        assertTrue(CrossAppLaunchPolicy.findDisplacedCrossUserOwnedTasks(
                windows, List.of(
                        mainOn10,
                        new RootSnapshot(202, 0, 999, false, "com.tencent.mm", "com.tencent.mm", cloneToken, true)),
                true).isEmpty());
    }
}
