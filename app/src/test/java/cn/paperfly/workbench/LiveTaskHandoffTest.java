package cn.paperfly.workbench;

import android.content.ComponentName;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class LiveTaskHandoffTest {
    public static final class FakeToken {
        final String id;

        public FakeToken(String id) {
            this.id = id;
        }
    }

    public static final class FakeBinder {}

    public static final class FakeRect {
        public FakeRect(int l, int t, int r, int b) {}
    }

    private static final List<String> APPLIED_OPS = new ArrayList<>();
    private static RuntimeException applyFailure;
    private static boolean rejectPip;
    private static boolean rejectNextHide;

    public static final class ReorderCapableTransaction {
        final List<String> ops = new ArrayList<>();

        public ReorderCapableTransaction() {}

        public void setWindowingMode(FakeToken token, int mode) {
            if (rejectPip) throw new SecurityException("PiP change unavailable");
            ops.add("setWindowingMode:" + token.id + ":" + mode);
        }

        public void setBounds(FakeToken token, FakeRect bounds) {
            ops.add("setBounds:" + token.id);
        }

        public void setHidden(FakeToken token, boolean hidden) {
            ops.add("setHidden:" + token.id + ":" + hidden);
        }

        public void setFocusable(FakeToken token, boolean focusable) {
            ops.add("setFocusable:" + token.id + ":" + focusable);
        }

        public void reorder(FakeToken token, boolean onTop) {
            ops.add("reorder:" + token.id + ":" + onTop);
        }
    }

    public static final class BackgroundOnlyTransaction {
        final List<String> ops = new ArrayList<>();
        public void setHidden(FakeToken token, boolean hidden) { ops.add("setHidden:" + token.id + ":" + hidden); }
        public void reorder(FakeToken token, boolean onTop) { ops.add("reorder:" + token.id + ":" + onTop); }
    }

    public static final class NoReorderTransaction {
        final List<String> ops = new ArrayList<>();

        public NoReorderTransaction() {}

        public void setHidden(FakeToken token, boolean hidden) {
            ops.add("setHidden:" + token.id + ":" + hidden);
        }

        public void setFocusable(FakeToken token, boolean focusable) {
            ops.add("setFocusable:" + token.id + ":" + focusable);
        }
    }

    public static final class FakeReorderOrganizer {
        public FakeReorderOrganizer() {}

        public int applyTransaction(BackgroundOnlyTransaction tx) {
            APPLIED_OPS.addAll(tx.ops);
            return 0;
        }

        public int applyTransaction(ReorderCapableTransaction tx) {
            if (rejectNextHide && tx.ops.contains("setHidden:app:true")) {
                rejectNextHide = false;
                throw new SecurityException("test hide rejected");
            }
            if (applyFailure != null) throw applyFailure;
            APPLIED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    public static final class FakeWindowManager {
        public static final int TRANSIT_CHANGE = 137;
    }

    public static final class TransitionOrganizer {
        static boolean rejectHide, rejectShow, acceptTransition;
        static int transitionCount;
        public int applyTransaction(ReorderCapableTransaction tx) {
            APPLIED_OPS.addAll(tx.ops);
            if ((rejectHide && tx.ops.contains("setHidden:original:true"))
                    || (rejectShow && tx.ops.contains("setHidden:original:false"))) {
                throw new SecurityException("visibility change rejected");
            }
            return 0;
        }

        public void startNewTransition(int type, ReorderCapableTransaction tx) {
            transitionCount++;
            if (!acceptTransition) throw new UnsupportedOperationException("transition rejected");
            APPLIED_OPS.add("transition:" + type);
            APPLIED_OPS.addAll(tx.ops);
        }
    }

    public static final class FakeNoReorderOrganizer {
        public FakeNoReorderOrganizer() {}

        public int applyTransaction(NoReorderTransaction tx) {
            if (applyFailure != null) throw applyFailure;
            APPLIED_OPS.addAll(tx.ops);
            return 0;
        }
    }

    private static final class RecordingLogger implements LiveTaskTransaction.Logger {
        final List<String> infos = new ArrayList<>();
        final List<String> warns = new ArrayList<>();

        @Override public void info(String message) {
            infos.add(message);
        }

        @Override public void warn(String message, Throwable error) {
            warns.add(message);
        }
    }

    @Before
    public void setUp() {
        APPLIED_OPS.clear();
        applyFailure = null;
    }

    @After
    public void tearDown() {
        rejectPip = false;
        rejectNextHide = false;
        LiveTaskTransaction.clearTrackedTopInsetsForTest();
        TransitionOrganizer.rejectHide = TransitionOrganizer.rejectShow = false;
        TransitionOrganizer.acceptTransition = false;
        TransitionOrganizer.transitionCount = 0;
        APPLIED_OPS.clear();
        applyFailure = null;
    }

    private static LiveTaskTransaction reorderTx(RecordingLogger logger) throws Exception {
        return new LiveTaskTransaction(
                FakeToken.class, ReorderCapableTransaction.class, FakeReorderOrganizer.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
    }

    private static LiveTaskTransaction noReorderTx(RecordingLogger logger) throws Exception {
        return new LiveTaskTransaction(
                FakeToken.class, NoReorderTransaction.class, FakeNoReorderOrganizer.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
    }

    @Test
    public void applyThrowsAndActivityManagerFailsReportsFailureInsteadOfFalseSuccess() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        applyFailure = new SecurityException("organizer apply rejected");
        TaskHandoff.Task task = new TaskHandoff.Task(642, 18, 0, new FakeToken("t642"));
        IllegalStateException amError = new IllegalStateException("moveTaskToFront denied");

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                LiveTaskHandoff.bringTaskToFront(task, tx, id -> { throw amError; }, logger));

        assertSame(amError, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertTrue(thrown.getSuppressed()[0] instanceof InvocationTargetException);
        assertSame(applyFailure, thrown.getSuppressed()[0].getCause());
        assertTrue(APPLIED_OPS.isEmpty());
        assertEquals(2, logger.warns.size());
        assertTrue(logger.infos.isEmpty());
    }

    @Test
    public void applyThrowsAndActivityManagerUnavailableThrowsTransactionFailure() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        applyFailure = new SecurityException("organizer apply rejected");
        TaskHandoff.Task task = new TaskHandoff.Task(643, 18, 0, new FakeToken("t643"));

        InvocationTargetException thrown = assertThrows(InvocationTargetException.class, () ->
                LiveTaskHandoff.bringTaskToFront(task, tx, id -> false, logger));

        assertSame(applyFailure, thrown.getCause());
        assertTrue(logger.infos.isEmpty());
    }

    @Test
    public void applyThrowsButActivityManagerSucceedsReportsMovedToFrontWithoutReordered() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        applyFailure = new SecurityException("organizer apply rejected");
        TaskHandoff.Task task = new TaskHandoff.Task(644, 18, 0, new FakeToken("t644"));

        LiveTaskHandoff.bringTaskToFront(task, tx, id -> id == 644, logger);

        assertEquals(1, logger.warns.size());
        assertEquals(1, logger.infos.size());
        assertTrue(logger.infos.get(0).contains("reordered=false"));
        assertTrue(logger.infos.get(0).contains("moveTaskToFront=true"));
    }

    @Test
    public void applySucceedsWithReorderAndActivityManagerFailsStillSucceeds() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        TaskHandoff.Task task = new TaskHandoff.Task(645, 18, 0, new FakeToken("t645"));

        LiveTaskHandoff.bringTaskToFront(task, tx, id -> { throw new SecurityException("am blocked"); }, logger);

        assertEquals(List.of("setHidden:t645:false", "setFocusable:t645:true", "reorder:t645:true"), APPLIED_OPS);
        assertTrue(logger.warns.isEmpty());
        assertEquals(1, logger.infos.size());
        assertTrue(logger.infos.get(0).contains("reordered=true"));
        assertTrue(logger.infos.get(0).contains("moveTaskToFront=false"));
    }

    @Test
    public void applySucceedsWithoutReorderAndActivityManagerFailsThrows() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = noReorderTx(logger);
        TaskHandoff.Task task = new TaskHandoff.Task(646, 18, 0, new FakeToken("t646"));
        SecurityException amError = new SecurityException("am blocked");

        SecurityException thrown = assertThrows(SecurityException.class, () ->
                LiveTaskHandoff.bringTaskToFront(task, tx, id -> { throw amError; }, logger));

        assertSame(amError, thrown);
        assertEquals(List.of("setHidden:t646:false", "setFocusable:t646:true"), APPLIED_OPS);
        assertEquals(1, logger.warns.size());
        assertTrue(logger.infos.isEmpty());
    }

    @Test
    public void applySucceedsWithoutReorderAndActivityManagerUnavailableThrowsDefaultError() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = noReorderTx(logger);
        TaskHandoff.Task task = new TaskHandoff.Task(647, 18, 0, new FakeToken("t647"));

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                LiveTaskHandoff.bringTaskToFront(task, tx, id -> false, logger));

        assertEquals("未能将应用置顶到原屏幕", thrown.getMessage());
        assertTrue(logger.infos.isEmpty());
    }

    @Test
    public void applySucceedsWithReorderAndActivityManagerSucceedsReportsBothTrue() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        TaskHandoff.Task task = new TaskHandoff.Task(648, 18, 0, new FakeToken("t648"));

        LiveTaskHandoff.bringTaskToFront(task, tx, id -> id == 648, logger);

        assertEquals(List.of("setHidden:t648:false", "setFocusable:t648:true", "reorder:t648:true"), APPLIED_OPS);
        assertTrue(logger.warns.isEmpty());
        assertEquals(1, logger.infos.size());
        assertTrue(logger.infos.get(0).contains("reordered=true"));
        assertTrue(logger.infos.get(0).contains("moveTaskToFront=true"));
    }

    public static final class FakeWindowConfiguration {
        int mode = 1;
        public int getActivityType() { return 1; }
        public int getWindowingMode() { return mode; }
    }

    public static final class FakeConfiguration {
        public final FakeWindowConfiguration windowConfiguration = new FakeWindowConfiguration();
    }

    public static final class FakeRootTaskInfo {
        public int taskId;
        public int displayId;
        public int userId;
        public int[] childTaskIds;
        public boolean visible = true;
        public boolean isFocused = true;
        public Object token;
        public ComponentName topActivity;
        public ComponentName baseActivity;
        public final FakeConfiguration configuration = new FakeConfiguration();
        public String packageName;

        FakeRootTaskInfo(int taskId, int displayId, int userId, Object token, String packageName) {
            this.taskId = taskId;
            this.displayId = displayId;
            this.userId = userId;
            this.childTaskIds = new int[]{taskId};
            this.token = token;
            this.packageName = packageName;
        }
    }

    public static final class ScriptedTaskManager {
        private static final class SnapshotStep {
            final List<FakeRootTaskInfo> roots;
            final RuntimeException error;

            SnapshotStep(List<FakeRootTaskInfo> roots, RuntimeException error) {
                this.roots = roots;
                this.error = error;
            }
        }

        final Queue<SnapshotStep> rootSnapshots = new ArrayDeque<>();
        List<FakeRootTaskInfo> fallbackRoots = Collections.emptyList();
        RuntimeException moveError;
        final List<String> moved = new ArrayList<>();
        int rootQueryCount;

        void enqueue(FakeRootTaskInfo... roots) {
            rootSnapshots.add(new SnapshotStep(List.of(roots), null));
        }

        void enqueueEmpty() {
            rootSnapshots.add(new SnapshotStep(Collections.emptyList(), null));
        }

        void enqueueError(RuntimeException error) {
            rootSnapshots.add(new SnapshotStep(null, error));
        }

        public List<FakeRootTaskInfo> getAllRootTaskInfos() {
            rootQueryCount++;
            SnapshotStep next = rootSnapshots.poll();
            if (next != null) {
                if (next.error != null) throw next.error;
                return next.roots;
            }
            return fallbackRoots;
        }

        public List<FakeRootTaskInfo> getAllRootTaskInfosOnDisplay(int displayId) {
            List<FakeRootTaskInfo> result = new ArrayList<>();
            for (FakeRootTaskInfo root : getAllRootTaskInfos()) {
                if (root.displayId == displayId) result.add(root);
            }
            return result;
        }

        public FakeRootTaskInfo getFocusedRootTaskInfo() {
            return null;
        }

        public void moveRootTaskToDisplay(int taskId, int displayId) {
            if (moveError != null) throw moveError;
            moved.add(taskId + "->" + displayId);
        }

        public void focusTopTask(int displayId) {}
    }

    private static FakeRootTaskInfo root(int id, int display, int user, FakeToken token, String pkg) {
        return new FakeRootTaskInfo(id, display, user, token, pkg);
    }

    private static LiveTaskHandoff.PackageResolver fakePackageResolver() {
        return r -> {
            Object info = r != null ? r.taskInfo() : null;
            return info instanceof FakeRootTaskInfo ? ((FakeRootTaskInfo) info).packageName : null;
        };
    }

    private static LiveTaskHandoff newBackend(ScriptedTaskManager manager, LiveTaskTransaction tx,
            LiveTaskHandoff.ForegroundMover mover, RecordingLogger logger) {
        return new LiveTaskHandoff(new LiveTaskCompat(manager, 34), tx, mover, fakePackageResolver(), logger);
    }

    @Test public void verifiedStageAndAppAreOrderedTogetherWithoutPreHideOrExtraTaskQueries() throws Exception {
        FakeToken stage = new FakeToken("stage");
        runStageHandoff(stage, stage, 0, true);
        assertEquals(List.of("setHidden:app:false", "setFocusable:app:true",
                "reorder:stage:true", "reorder:app:true"), APPLIED_OPS);
        assertFalse(APPLIED_OPS.contains("setHidden:app:true"));
    }

    @Test public void visiblePhysicalHandoffNeverPreHidesOrStartsCustomTransition() throws Exception {
        TransitionOrganizer.acceptTransition = true;
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = new LiveTaskTransaction(FakeToken.class, ReorderCapableTransaction.class,
                TransitionOrganizer.class, FakeBinder.class, FakeRect.class, FakeRect::new, logger,
                FakeWindowManager.class);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken app = new FakeToken("original");
        FakeRootTaskInfo stage = root(19, 0, 0, new FakeToken("stage"), "host");
        stage.visible = true;
        manager.enqueue(stage, root(642, 18, 0, app, "app"));
        manager.enqueue(stage, root(642, 18, 0, app, "app"));
        manager.enqueue(stage, root(642, 0, 0, app, "app"));
        manager.enqueue(root(642, 0, 0, app, "app"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> true, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "app", 642, app, Collections.emptySet(), backend, r -> r.id == 19);

        assertTrue(result.broughtToFront);
        assertEquals(0, TransitionOrganizer.transitionCount);
        assertEquals(4, manager.rootQueryCount);
        assertEquals(List.of("setHidden:original:false", "setFocusable:original:true",
                "reorder:stage:true", "reorder:original:true"), APPLIED_OPS);
    }

    private static LiveTaskCompat.Root stageRoot(int id, FakeToken token, boolean visible, boolean focused)
            throws Exception {
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeRootTaskInfo info = root(id, 0, 0, token, "cn.paperfly.workbench");
        info.visible = visible;
        info.isFocused = focused;
        manager.enqueue(info);
        return new LiveTaskCompat(manager, 34).roots().get(0);
    }

    @Test public void bringHostStageToFrontReturnsImmediatelyWhenStageAlreadyVisibleAndFocused() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        FakeToken token = new FakeToken("stage");
        List<Integer> amMoves = new ArrayList<>();
        LiveTaskCompat.Root front = stageRoot(19, token, true, true);

        assertTrue(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, () -> front, logger, ms -> {}));
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoves.isEmpty());
    }

    @Test public void bringHostStageToFrontVerifiesWctResultAndFallsBackToAmWhenIgnored() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        FakeToken token = new FakeToken("stage");
        LiveTaskCompat.Root hidden = stageRoot(19, token, false, false);
        LiveTaskCompat.Root front = stageRoot(19, token, true, true);

        // Case 1: WCT brings Stage visible+focused on bounded check -> succeeds without AM.
        Queue<LiveTaskCompat.Root> wctSuccessStates = new ArrayDeque<>(List.of(hidden, hidden, front));
        List<Integer> amMoves = new ArrayList<>();
        assertTrue(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, wctSuccessStates::poll, logger, ms -> {}));
        assertEquals(List.of("setHidden:stage:false", "setFocusable:stage:true", "reorder:stage:true"), APPLIED_OPS);
        assertTrue(amMoves.isEmpty());

        // Case 2: WCT returns normally but Stage stays hidden -> falls back to AM and verifies result.
        APPLIED_OPS.clear();
        Queue<LiveTaskCompat.Root> wctIgnoredStates = new ArrayDeque<>(
                List.of(hidden, hidden, hidden, hidden, hidden, front));
        assertTrue(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, wctIgnoredStates::poll, logger, ms -> {}));
        assertEquals(List.of(19), amMoves);

        // Case 3: Both WCT and AM leave Stage hidden -> returns false so caller falls back to MainActivity.
        APPLIED_OPS.clear();
        amMoves.clear();
        assertFalse(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, () -> hidden, logger, ms -> {}));
        assertEquals(List.of(19), amMoves);
    }

    @Test public void bringHostStageToFrontAbortsWithoutAmWhenStageDisappearsOrTokenChanges() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        FakeToken token = new FakeToken("stage");
        LiveTaskCompat.Root hidden = stageRoot(19, token, false, false);
        List<Integer> amMoves = new ArrayList<>();

        // Missing before WCT.
        assertFalse(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, () -> null, logger, ms -> {}));
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoves.isEmpty());

        // Disappears/token replaced after WCT -> must NOT invoke AM fallback on stale taskId.
        Queue<LiveTaskCompat.Root> disappearedAfterWct = new ArrayDeque<>();
        disappearedAfterWct.add(hidden);
        assertFalse(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, disappearedAfterWct::poll, logger, ms -> {}));
        assertTrue(amMoves.isEmpty());

        // Invalid taskId or missing verifier.
        assertFalse(LiveTaskHandoff.bringHostStageToFront(-1, token,
                reorderTx(logger), amMoves::add, () -> hidden, logger, ms -> {}));
        assertFalse(LiveTaskHandoff.bringHostStageToFront(19, token,
                reorderTx(logger), amMoves::add, null, logger, ms -> {}));
    }

    @Test public void verifiedVisibleFocusedReorderDoesNotRequestASecondTransition() throws Exception {
        assertEquals(List.of(), foregroundMoves(true, true, true, true));
        assertEquals(List.of(642), foregroundMoves(true, true, false, true));
        assertEquals(List.of(642), foregroundMoves(true, true, true, false));
        assertEquals(List.of(642), foregroundMoves(true, true, false, false));
    }

    @Test public void missingStageOrUnsupportedReorderKeepsForegroundFallback() throws Exception {
        assertEquals(List.of(642), foregroundMoves(false, true, true, true));
        assertEquals(List.of(642), foregroundMoves(true, false, true, true));
    }

    private List<Integer> foregroundMoves(boolean withStage, boolean canReorder,
            boolean visible, boolean focused) throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken app = new FakeToken("app");
        FakeRootTaskInfo stage = root(19, 0, 0, new FakeToken("stage"), "host");
        FakeRootTaskInfo source = root(642, 18, 0, app, "app");
        FakeRootTaskInfo current = root(642, 0, 0, app, "app");
        current.visible = visible;
        current.isFocused = focused;
        manager.enqueue(stage, source);
        manager.enqueue(stage, source);
        manager.enqueue(stage, root(642, 0, 0, app, "app"));
        manager.enqueue(current);
        List<Integer> amMoves = new ArrayList<>();
        LiveTaskTransaction tx = canReorder ? reorderTx(logger) : noReorderTx(logger);
        LiveTaskHandoff backend = newBackend(manager, tx, amMoves::add, logger);
        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "app", 642, app, Collections.emptySet(), backend, r -> withStage && r.id == 19);
        assertTrue(result.broughtToFront);
        assertEquals(4, manager.rootQueryCount);
        return amMoves;
    }

    @Test public void hiddenReplacedOrDifferentUserStageIsNeverRaised() throws Exception {
        FakeToken stage = new FakeToken("stage");
        runStageHandoff(stage, new FakeToken("replacement"), 0, true);
        runStageHandoff(stage, stage, 10, true);
        runStageHandoff(stage, stage, 0, false);
        assertEquals(3, Collections.frequency(APPLIED_OPS, "reorder:app:true"));
        assertFalse(APPLIED_OPS.contains("reorder:stage:true"));
        assertFalse(APPLIED_OPS.contains("reorder:replacement:true"));
    }

    private void runStageHandoff(FakeToken before, FakeToken after, int user, boolean visible) throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("app");
        FakeRootTaskInfo stage = root(19, 0, 0, before, "host");
        stage.visible = visible;
        FakeRootTaskInfo source = root(642, 18, 0, token, "app");
        FakeRootTaskInfo moved = root(642, 0, 0, token, "app");
        manager.enqueue(stage, source);
        manager.enqueue(stage, source);
        manager.enqueue(moved, root(19, 0, user, after, "host"));
        manager.enqueue(moved);
        LiveTaskHandoff backend = newBackend(manager, reorderTx(logger), id -> true, logger);
        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "app", 642, token, Collections.emptySet(), backend, r -> r.id == 19);
        assertTrue(result.broughtToFront);
        assertEquals(4, manager.rootQueryCount);
    }

    @Test public void deferredHandoffOnlyMatchesOriginalWindowUserAndTask() {
        FakeToken token = new FakeToken("original");
        TaskHandoff.Task task = new TaskHandoff.Task(642, 18, 999, token);
        assertTrue(LiveWindowEngine.matchesPhysicalHandoff(task, 18, 999, 642, token));
        assertFalse(LiveWindowEngine.matchesPhysicalHandoff(null, 18, 999, 642, token));
        assertFalse(LiveWindowEngine.matchesPhysicalHandoff(task, 19, 999, 642, token));
        assertFalse(LiveWindowEngine.matchesPhysicalHandoff(task, 18, 0, 642, token));
        assertFalse(LiveWindowEngine.matchesPhysicalHandoff(task, 18, 999, 643, token));
        assertFalse(LiveWindowEngine.matchesPhysicalHandoff(task, 18, 999, 642, new FakeToken("replaced")));
    }

    @Test public void finishedPhysicalRootWaitsForRemovalAndRejectsReplacementsOrOccupiedDisplay()
            throws Exception {
        FakeToken token = new FakeToken("app");
        TaskHandoff.Task task = new TaskHandoff.Task(642, 18, 0, token);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        LiveTaskCompat tasks = new LiveTaskCompat(manager, 34);
        manager.enqueue(root(642, 0, 0, token, "app"));
        List<LiveTaskCompat.Root> exiting = tasks.roots();
        assertTrue(LiveWindowEngine.physicalRootFinishing(task, exiting));
        assertFalse(LiveWindowEngine.canReopenPhysicalRoot(task, "app", exiting));
        for (FakeRootTaskInfo conflict : List.of(
                root(642, 0, 0, new FakeToken("replacement"), "app"),
                root(642, 0, 10, token, "app"),
                root(800, 0, 0, token, "app"),
                root(900, 18, 0, new FakeToken("occupied"), "other"))) {
            manager.enqueue(conflict);
            List<LiveTaskCompat.Root> roots = tasks.roots();
            assertFalse(LiveWindowEngine.physicalRootFinishing(task, roots));
            assertFalse(LiveWindowEngine.canReopenPhysicalRoot(task, "app", roots));
        }
        assertTrue(LiveWindowEngine.canReopenPhysicalRoot(task, "app", Collections.emptyList()));
        assertFalse(LiveWindowEngine.canReopenPhysicalRoot(null, "app", Collections.emptyList()));
    }

    @Test
    public void openOnPhysicalDisplayVerifiesSinglePreMovePostMoveAndPreAmOnHappyPath() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t642");
        List<Integer> amMoved = new ArrayList<>();
        // 1. snapshot  2. pre-move verify (single lookup)  3. post-move verify  4. pre-AM verify
        manager.enqueue(root(642, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(642, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(642, 0, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(642, 0, 0, token, "org.telegram.messenger"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 642, token, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertTrue(result.broughtToFront);
        assertNull(result.failure);
        assertNotNull(result.task);
        assertEquals(642, result.task.id);
        assertSame(token, result.task.token);
        assertEquals(4, manager.rootQueryCount);
        assertEquals(List.of("642->0"), manager.moved);
        assertEquals(List.of("setHidden:t642:false", "setFocusable:t642:true", "reorder:t642:true"), APPLIED_OPS);
        assertEquals(List.of(642), amMoved);
    }

    @Test
    public void openOnPhysicalDisplayFailsClosedWhenTaskDisappearsBeforeMove() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t701");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(701, 18, 0, token, "org.telegram.messenger"));
        manager.enqueueEmpty();
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                LiveTaskHandoff.openOnPhysicalDisplay(
                        18, 0, "org.telegram.messenger", 701, token, Collections.emptySet(), backend));

        assertEquals("移出前未找到应用任务", thrown.getMessage());
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoved.isEmpty());
    }

    @Test
    public void openOnPhysicalDisplayFailsClosedWhenTaskReplacedBeforeMove() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken originalToken = new FakeToken("t702-orig");
        FakeToken replacedToken = new FakeToken("t702-new");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(702, 18, 0, originalToken, "org.telegram.messenger"));
        manager.enqueue(root(702, 18, 0, replacedToken, "org.telegram.messenger"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                LiveTaskHandoff.openOnPhysicalDisplay(
                        18, 0, "org.telegram.messenger", 702, originalToken, Collections.emptySet(), backend));

        assertEquals("移出前未找到应用任务", thrown.getMessage());
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoved.isEmpty());
    }

    @Test
    public void openOnPhysicalDisplayFailsClosedWhenOwnerOrDisplayChangesBeforeMove() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        FakeToken token = new FakeToken("t703");
        List<FakeRootTaskInfo> invalidPreMoveRoots = List.of(
                root(703, 19, 0, token, "org.telegram.messenger"),
                root(703, 18, 999, token, "org.telegram.messenger"),
                root(703, 18, 0, token, "com.other.app")
        );
        for (FakeRootTaskInfo badRoot : invalidPreMoveRoots) {
            ScriptedTaskManager manager = new ScriptedTaskManager();
            List<Integer> amMoved = new ArrayList<>();
            manager.enqueue(root(703, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(badRoot);
            LiveTaskHandoff backend = newBackend(manager, tx, id -> {
                amMoved.add(id);
                return true;
            }, logger);

            IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                    LiveTaskHandoff.openOnPhysicalDisplay(
                            18, 0, "org.telegram.messenger", 703, token, Collections.emptySet(), backend));

            assertEquals("移出前任务归属已变化", thrown.getMessage());
            assertTrue(manager.moved.isEmpty());
            assertTrue(APPLIED_OPS.isEmpty());
            assertTrue(amMoved.isEmpty());
        }
    }

    @Test
    public void openOnPhysicalDisplayPreservesReclaimIdentityWithoutBringingToFrontWhenTaskDisappearsAfterMove()
            throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t704");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(704, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(704, 18, 0, token, "org.telegram.messenger"));
        manager.enqueueEmpty();
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 704, token, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(704, result.task.id);
        assertSame(token, result.task.token);
        assertTrue(result.failure instanceof IllegalStateException);
        assertEquals("移出后应用任务已消失或身份变化", result.failure.getMessage());
        assertEquals(List.of("704->0"), manager.moved);
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoved.isEmpty());
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW,
                StageReclaimPolicy.afterPhysicalHandoff(
                        result.broughtToFront, result.movedToMain, true, false,
                        true, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING,
                StageReclaimPolicy.afterPhysicalHandoff(
                        result.broughtToFront, result.movedToMain, true, false,
                        false, false, false, false, true, false));
    }

    @Test
    public void openOnPhysicalDisplayPreservesOriginalIdentityWithoutBringingToFrontWhenTaskReplacedAfterMove()
            throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken originalToken = new FakeToken("t705-orig");
        FakeToken replacedToken = new FakeToken("t705-new");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(705, 18, 0, originalToken, "org.telegram.messenger"));
        manager.enqueue(root(705, 18, 0, originalToken, "org.telegram.messenger"));
        manager.enqueue(root(705, 0, 0, replacedToken, "org.telegram.messenger"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 705, originalToken, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(705, result.task.id);
        assertSame(originalToken, result.task.token);
        assertTrue(result.failure instanceof IllegalStateException);
        assertEquals("移出后应用任务已消失或身份变化", result.failure.getMessage());
        assertEquals(List.of("705->0"), manager.moved);
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoved.isEmpty());
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW,
                StageReclaimPolicy.afterPhysicalHandoff(
                        result.broughtToFront, result.movedToMain, true, false,
                        true, false, false, false, true, false));
    }

    @Test
    public void openOnPhysicalDisplayPreservesReclaimIdentityWhenTaskEndsOnWrongDisplayAfterMove() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        FakeToken token = new FakeToken("t706");
        for (int wrongDisplay : new int[]{18, 25}) {
            ScriptedTaskManager manager = new ScriptedTaskManager();
            List<Integer> amMoved = new ArrayList<>();
            manager.enqueue(root(706, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(root(706, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(root(706, wrongDisplay, 0, token, "org.telegram.messenger"));
            LiveTaskHandoff backend = newBackend(manager, tx, id -> {
                amMoved.add(id);
                return true;
            }, logger);

            TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                    18, 0, "org.telegram.messenger", 706, token, Collections.emptySet(), backend);

            assertTrue(result.movedToMain);
            assertFalse(result.broughtToFront);
            assertNotNull(result.task);
            assertEquals(706, result.task.id);
            assertSame(token, result.task.token);
            assertTrue(result.failure instanceof IllegalStateException);
            assertEquals("系统未将应用任务移至原屏幕", result.failure.getMessage());
            assertEquals(List.of("706->0"), manager.moved);
            assertTrue(APPLIED_OPS.isEmpty());
            assertTrue(amMoved.isEmpty());
            assertEquals(StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW,
                    StageReclaimPolicy.afterPhysicalHandoff(
                            result.broughtToFront, result.movedToMain, true, false,
                            true, false, false, false, true, false));
        }
    }

    @Test
    public void openOnPhysicalDisplayPreservesReclaimIdentityWhenUserOrPackageChangesAfterMove() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        FakeToken token = new FakeToken("t707");
        List<FakeRootTaskInfo> badPostMoveRoots = List.of(
                root(707, 0, 999, token, "org.telegram.messenger"),
                root(707, 0, 0, token, "com.other.app")
        );
        for (FakeRootTaskInfo badRoot : badPostMoveRoots) {
            ScriptedTaskManager manager = new ScriptedTaskManager();
            List<Integer> amMoved = new ArrayList<>();
            manager.enqueue(root(707, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(root(707, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(badRoot);
            LiveTaskHandoff backend = newBackend(manager, tx, id -> {
                amMoved.add(id);
                return true;
            }, logger);

            TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                    18, 0, "org.telegram.messenger", 707, token, Collections.emptySet(), backend);

            assertTrue(result.movedToMain);
            assertFalse(result.broughtToFront);
            assertNotNull(result.task);
            assertEquals(707, result.task.id);
            assertSame(token, result.task.token);
            assertTrue(result.failure instanceof IllegalStateException);
            assertEquals("移出后任务归属已变化", result.failure.getMessage());
            assertEquals(List.of("707->0"), manager.moved);
            assertTrue(APPLIED_OPS.isEmpty());
            assertTrue(amMoved.isEmpty());
            assertEquals(StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW,
                    StageReclaimPolicy.afterPhysicalHandoff(
                            result.broughtToFront, result.movedToMain, true, false,
                            true, false, false, false, true, false));
        }
    }

    @Test
    public void openOnPhysicalDisplaySkipsAmAndPreservesReclaimIdentityWhenTaskDisappearsBeforeAm() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t708");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(708, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(708, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(708, 0, 0, token, "org.telegram.messenger"));
        manager.enqueueEmpty();
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 708, token, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(708, result.task.id);
        assertSame(token, result.task.token);
        assertNotNull(result.failure);
        assertEquals("置顶前应用任务已消失或身份变化", result.failure.getMessage());
        assertTrue(amMoved.isEmpty());
    }

    @Test
    public void openOnPhysicalDisplaySkipsAmAndPreservesReclaimIdentityWhenTaskReplacedBeforeAm() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken originalToken = new FakeToken("t709-orig");
        FakeToken replacedToken = new FakeToken("t709-new");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(709, 18, 0, originalToken, "org.telegram.messenger"));
        manager.enqueue(root(709, 18, 0, originalToken, "org.telegram.messenger"));
        manager.enqueue(root(709, 0, 0, originalToken, "org.telegram.messenger"));
        manager.enqueue(root(709, 0, 0, replacedToken, "org.telegram.messenger"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 709, originalToken, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(709, result.task.id);
        assertSame(originalToken, result.task.token);
        assertNotNull(result.failure);
        assertEquals("置顶前应用任务已消失或身份变化", result.failure.getMessage());
        assertTrue(amMoved.isEmpty());
    }

    @Test
    public void openOnPhysicalDisplaySkipsAmAndPreservesReclaimIdentityWhenTaskLeavesDisplay0BeforeAm() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t710");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(710, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(710, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(710, 0, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(710, 18, 0, token, "org.telegram.messenger"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 710, token, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(710, result.task.id);
        assertSame(token, result.task.token);
        assertNotNull(result.failure);
        assertEquals("置顶前应用任务已不在原屏幕", result.failure.getMessage());
        assertTrue(amMoved.isEmpty());
    }

    @Test
    public void openOnPhysicalDisplaySkipsAmWhenUserOrPackageChangesBeforeAm() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        FakeToken token = new FakeToken("t711");
        List<FakeRootTaskInfo> badPreAmRoots = List.of(
                root(711, 0, 999, token, "org.telegram.messenger"),
                root(711, 0, 0, token, "com.other.app")
        );
        for (FakeRootTaskInfo badRoot : badPreAmRoots) {
            ScriptedTaskManager manager = new ScriptedTaskManager();
            List<Integer> amMoved = new ArrayList<>();
            manager.enqueue(root(711, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(root(711, 18, 0, token, "org.telegram.messenger"));
            manager.enqueue(root(711, 0, 0, token, "org.telegram.messenger"));
            manager.enqueue(badRoot);
            LiveTaskHandoff backend = newBackend(manager, tx, id -> {
                amMoved.add(id);
                return true;
            }, logger);

            TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                    18, 0, "org.telegram.messenger", 711, token, Collections.emptySet(), backend);

            assertTrue(result.movedToMain);
            assertFalse(result.broughtToFront);
            assertEquals("置顶前任务归属已变化", result.failure.getMessage());
            assertTrue(amMoved.isEmpty());
        }
    }

    @Test
    public void openOnPhysicalDisplayPreservesReclaimIdentityWhenWctAndAmFailAfterVerifiedMove() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        applyFailure = new SecurityException("wct rejected");
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t712");
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(712, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(712, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(712, 0, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(712, 0, 0, token, "org.telegram.messenger"));
        SecurityException amError = new SecurityException("am denied");
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            throw amError;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 712, token, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(712, result.task.id);
        assertSame(token, result.task.token);
        assertSame(amError, result.failure);
        assertEquals(1, result.failure.getSuppressed().length);
        assertEquals(List.of(712), amMoved);
    }

    @Test
    public void openOnPhysicalDisplayPreservesReclaimIdentityWithoutBringingToFrontWhenPostMoveQueryThrows()
            throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t714");
        SecurityException queryError = new SecurityException("root query ipc failed");
        List<Integer> amMoved = new ArrayList<>();
        // 1. snapshot  2. pre-move verify  3. post-move verify query throws after moveRootToDisplay returned
        manager.enqueue(root(714, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(714, 18, 0, token, "org.telegram.messenger"));
        manager.enqueueError(queryError);
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                18, 0, "org.telegram.messenger", 714, token, Collections.emptySet(), backend);

        assertTrue(result.movedToMain);
        assertFalse(result.broughtToFront);
        assertNotNull(result.task);
        assertEquals(714, result.task.id);
        assertSame(token, result.task.token);
        assertNotNull(result.failure);
        assertTrue(result.failure instanceof InvocationTargetException);
        assertSame(queryError, result.failure.getCause());
        assertEquals(List.of("714->0"), manager.moved);
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoved.isEmpty());
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.RECONCILE_NOW,
                StageReclaimPolicy.afterPhysicalHandoff(
                        result.broughtToFront, result.movedToMain, true, false,
                        true, false, false, false, true, false));
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.MARK_PENDING,
                StageReclaimPolicy.afterPhysicalHandoff(
                        result.broughtToFront, result.movedToMain, true, false,
                        false, false, false, false, true, false));
    }

    @Test
    public void openOnPhysicalDisplayThrowsPreMoveErrorWhenMoveRootToDisplayFails() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t715");
        SecurityException moveError = new SecurityException("moveRootTaskToDisplay rejected");
        manager.moveError = moveError;
        List<Integer> amMoved = new ArrayList<>();
        manager.enqueue(root(715, 18, 0, token, "org.telegram.messenger"));
        manager.enqueue(root(715, 18, 0, token, "org.telegram.messenger"));
        LiveTaskHandoff backend = newBackend(manager, tx, id -> {
            amMoved.add(id);
            return true;
        }, logger);

        InvocationTargetException thrown = assertThrows(InvocationTargetException.class, () ->
                LiveTaskHandoff.openOnPhysicalDisplay(
                        18, 0, "org.telegram.messenger", 715, token, Collections.emptySet(), backend));

        assertSame(moveError, thrown.getCause());
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.isEmpty());
        assertTrue(amMoved.isEmpty());
        assertEquals(StageReclaimPolicy.PhysicalHandoffAction.NONE,
                StageReclaimPolicy.afterPhysicalHandoff(
                        false, false, true, false,
                        true, false, false, false, true, false));
    }

    @Test
    public void openOnPhysicalDisplayRefusesSingleReplacementInInitialSelectionWhenTokenChanged() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        FakeToken originalToken = new FakeToken("t716-orig");
        FakeToken replacedToken = new FakeToken("t716-new");
        for (FakeRootTaskInfo replacement : List.of(
                root(716, 18, 0, replacedToken, "org.telegram.messenger"),
                root(717, 18, 0, replacedToken, "org.telegram.messenger"))) {
            ScriptedTaskManager manager = new ScriptedTaskManager();
            List<Integer> amMoved = new ArrayList<>();
            manager.enqueue(replacement);
            LiveTaskHandoff backend = newBackend(manager, tx, id -> {
                amMoved.add(id);
                return true;
            }, logger);

            TaskHandoff.ForegroundResult result = LiveTaskHandoff.openOnPhysicalDisplay(
                    18, 0, "org.telegram.messenger", 716, originalToken, Collections.emptySet(), backend);

            assertNull(result.task);
            assertFalse(result.movedToMain);
            assertFalse(result.broughtToFront);
            assertNull(result.failure);
            assertTrue(manager.moved.isEmpty());
            assertTrue(APPLIED_OPS.isEmpty());
            assertTrue(amMoved.isEmpty());
            assertEquals(StageReclaimPolicy.PhysicalHandoffAction.NONE,
                    StageReclaimPolicy.afterPhysicalHandoff(
                            result.broughtToFront, result.movedToMain, true, false,
                            true, false, false, false, true, false));
        }
    }

    @Test
    public void strictOwnedRootRecoveryRejectsReplacementTokenAndMatchesOriginal() throws Exception {
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken originalToken = new FakeToken("t718-orig");
        FakeToken replacedToken = new FakeToken("t718-new");
        manager.enqueue(root(718, 18, 0, replacedToken, "org.telegram.messenger"));
        manager.enqueue(root(719, 18, 0, replacedToken, "org.telegram.messenger"));
        manager.enqueue(root(718, 18, 0, originalToken, "org.telegram.messenger"));
        LiveTaskCompat compat = new LiveTaskCompat(manager, 34);
        LiveTaskHandoff.PackageResolver resolver = fakePackageResolver();

        List<LiveTaskCompat.Root> sameIdReplaced = compat.roots();
        List<LiveTaskCompat.Root> differentIdReplaced = compat.roots();
        List<LiveTaskCompat.Root> originalPresent = compat.roots();

        // Pending restore with known identity must never hijack a replacement task on the virtual display.
        assertNull(LiveWindowEngine.matchOwnedRoot(
                18, 0, "org.telegram.messenger", 718, originalToken, true, sameIdReplaced, resolver));
        assertNull(LiveWindowEngine.matchOwnedRoot(
                18, 0, "org.telegram.messenger", 718, originalToken, true, differentIdReplaced, resolver));

        // Exact original identity is still recognized cleanly during recovery.
        LiveTaskCompat.Root matchedOriginal = LiveWindowEngine.matchOwnedRoot(
                18, 0, "org.telegram.messenger", 718, originalToken, true, originalPresent, resolver);
        assertNotNull(matchedOriginal);
        assertEquals(718, matchedOriginal.id);
        assertSame(originalToken, matchedOriginal.token);

        // When no prior identity was recorded yet, single unambiguous same-package fallback still works.
        LiveTaskCompat.Root matchedUnknown = LiveWindowEngine.matchOwnedRoot(
                18, 0, "org.telegram.messenger", -1, null, true, sameIdReplaced, resolver);
        assertNotNull(matchedUnknown);
        assertEquals(718, matchedUnknown.id);

        // Non-pending active windows retain single same-package fallback when an app restarts its root task.
        LiveTaskCompat.Root matchedActiveFallback = LiveWindowEngine.matchOwnedRoot(
                18, 0, "org.telegram.messenger", 718, originalToken, false, differentIdReplaced, resolver);
        assertNotNull(matchedActiveFallback);
        assertEquals(719, matchedActiveFallback.id);
    }

    @Test public void samePackageRelayDoesNotReplaceOriginalIdentity() throws Exception {
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken original = new FakeToken("original");
        FakeToken relay = new FakeToken("relay");
        manager.enqueue(root(32, 12, 0, relay, "example.inbox"), root(31, 12, 0, original, "example.inbox"));
        manager.enqueue(root(31, 12, 0, original, "example.inbox"));
        LiveTaskCompat compat = new LiveTaskCompat(manager, 34);
        List<LiveTaskCompat.Root> afterMove = compat.roots();
        LiveTaskCompat.Root arrived = afterMove.get(0);
        assertSame(relay, arrived.token);
        LiveTaskCompat.Root resident = LiveWindowEngine.matchOwnedRoot(
                12, 0, "example.inbox", 31, original, false, afterMove, fakePackageResolver());
        LiveTaskCompat.Root tracked = LiveWindowEngine.selectHandoffRoot(resident, arrived);
        assertSame(original, tracked.token);
        assertSame(resident, LiveWindowEngine.selectHandoffRoot(resident, null));
        assertSame(arrived, LiveWindowEngine.selectHandoffRoot(null, arrived));
        assertSame(original, LiveWindowEngine.matchOwnedRoot(
                12, 0, "example.inbox", tracked.id, tracked.token, true, compat.roots(), fakePackageResolver()).token);
    }

    @Test public void visiblePipNeedsTransitionAndClearsItsBoundsAtTheSameTime() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        FakeToken token = new FakeToken("app");
        assertFalse(reorderTx(logger).exitPictureInPicture(token,true));
        LiveTaskTransaction tx = new LiveTaskTransaction(FakeToken.class, ReorderCapableTransaction.class,
                TransitionOrganizer.class, FakeBinder.class, FakeRect.class, FakeRect::new, logger, FakeWindowManager.class);
        assertThrows(InvocationTargetException.class, () -> tx.exitPictureInPicture(token,true));
        assertTrue(APPLIED_OPS.isEmpty());
        TransitionOrganizer.acceptTransition=true;
        assertTrue(tx.exitPictureInPicture(token,true));
        assertEquals(List.of("transition:137","setBounds:app","setWindowingMode:app:0"),APPLIED_OPS);
    }

    @Test public void backgroundReturnLeavesPipWhileHiddenAndIgnoresPhonePip() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("app");
        FakeRootTaskInfo pinned = root(42, 18, 0, token, "app");
        FakeRootTaskInfo phone = root(4, 0, 0, new FakeToken("phone"), "app");
        pinned.configuration.windowConfiguration.mode = phone.configuration.windowConfiguration.mode = 2;
        manager.enqueue(pinned, phone);
        manager.enqueue(pinned, phone);
        manager.enqueue(root(42, 18, 0, token, "app"), phone);
        manager.enqueue(root(42, 0, 0, token, "app"), phone);
        TaskHandoff.returnBehind(Map.of(18, 0), newBackend(manager, reorderTx(logger), id -> true, logger));
        assertEquals(List.of("42->0"), manager.moved);
        int exit = APPLIED_OPS.indexOf("setWindowingMode:app:0");
        assertTrue(APPLIED_OPS.contains("setBounds:app"));
        assertTrue(APPLIED_OPS.contains("setHidden:app:true"));
        assertTrue(exit > APPLIED_OPS.indexOf("setHidden:app:true"));
        assertTrue(exit < APPLIED_OPS.indexOf("reorder:app:false"));
        assertFalse(APPLIED_OPS.stream().anyMatch(s -> s.contains("phone")));
    }

    private void blockedPip(boolean supported, boolean reject, boolean peer) throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeRootTaskInfo pinned = root(42, 18, 0, new FakeToken("app"), "app");
        pinned.configuration.windowConfiguration.mode = 2;
        FakeRootTaskInfo other = root(11, 19, 0, new FakeToken("other"), "peer");
        manager.fallbackRoots = peer ? List.of(other, pinned) : List.of(pinned);
        LiveTaskTransaction tx = supported ? reorderTx(logger) : new LiveTaskTransaction(
                FakeToken.class, BackgroundOnlyTransaction.class, FakeReorderOrganizer.class,
                FakeBinder.class, FakeRect.class, FakeRect::new, logger);
        rejectPip = reject;
        LiveTaskHandoff backend = newBackend(manager, tx, id -> true, logger);
        assertThrows(IllegalStateException.class,
                () -> TaskHandoff.returnBehind(Map.of(18, 0, 19, 0), backend));
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.contains("setHidden:app:false"));
        if (peer) assertTrue(APPLIED_OPS.contains("setHidden:other:false"));
    }

    @Test public void unsupportedPipExitKeepsOriginalWindowForRetry() throws Exception {
        blockedPip(false, false, false);
    }

    @Test public void rejectedPipExitRestoresVisibilityAndFailsReturn() throws Exception {
        blockedPip(true, true, false);
    }

    private void blockedPreparation(boolean insetFails) throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("app");
        FakeRootTaskInfo pinned = root(42, 18, 0, token, "app");
        pinned.configuration.windowConfiguration.mode = 2;
        manager.fallbackRoots = List.of(pinned);
        if (insetFails) LiveTaskTransaction.trackTopInset(token);
        else rejectNextHide = true;
        LiveTaskHandoff backend = newBackend(manager, reorderTx(logger), id -> true, logger);
        assertThrows(LiveTaskHandoff.PinnedTaskBlocked.class,
                () -> TaskHandoff.returnBehind(Map.of(18, 0), backend));
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.contains("setHidden:app:false"));
        assertFalse(APPLIED_OPS.contains("setWindowingMode:app:0"));
        if (insetFails) {
            assertTrue(LiveTaskTransaction.hasTrackedTopInset(token));
            LiveTaskTransaction.untrackTopInset(token);
        }
        manager.enqueue(pinned);
        manager.enqueue(pinned);
        manager.enqueue(root(42, 18, 0, token, "app"));
        manager.enqueue(root(42, 0, 0, token, "app"));
        TaskHandoff.returnBehind(Map.of(18, 0), newBackend(manager, reorderTx(logger), id -> true, logger));
        assertEquals(List.of("42->0"), manager.moved);
    }

    @Test public void hideRejectionWithOwnedPipBlocksDisplayReleaseAndAllowsRetry() throws Exception {
        blockedPreparation(false);
    }

    @Test public void insetFailureWithOwnedPipBlocksDisplayReleaseAndAllowsRetry() throws Exception {
        blockedPreparation(true);
    }

    @Test public void onlySelectedPipTasksCanBlockAnUnrelatedHandoff() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeRootTaskInfo other = root(1, 19, 0, new FakeToken("peer"), "peer");
        other.configuration.windowConfiguration.mode = 2;
        manager.fallbackRoots = List.of(other, root(42, 18, 0, new FakeToken("app"), "app"));
        rejectNextHide = true;
        LiveTaskHandoff backend = newBackend(manager, reorderTx(logger), id -> true, logger);
        assertThrows(InvocationTargetException.class, () -> TaskHandoff.returnBehind(Map.of(18, 0), backend));
        assertFalse(APPLIED_OPS.stream().anyMatch(op -> op.contains("peer")));
    }

    @Test public void knownPipWithoutBackgroundOrderingIsNeverReleased() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeRootTaskInfo pinned = root(42,18,0,new FakeToken("app"),"app");
        pinned.configuration.windowConfiguration.mode = 2;
        manager.fallbackRoots = List.of(pinned);
        LiveTaskHandoff backend = newBackend(manager, noReorderTx(logger), id -> true, logger);
        assertThrows(LiveTaskHandoff.PinnedTaskBlocked.class,
                () -> TaskHandoff.returnBehind(Map.of(18,0), backend));
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.isEmpty());
    }

    @Test public void acceptedPipExitStillRequiresUnpinnedState() throws Exception {
        blockedPip(true, false, false);
        assertTrue(APPLIED_OPS.contains("setWindowingMode:app:0"));
    }

    @Test public void blockedPipDoesNotFirstMoveUnrelatedPeersOutOfTheStage() throws Exception {
        blockedPip(true, true, true);
    }

    @Test public void pipExitThrowAfterRootDissolvedDoesNotBlockRelease() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeRootTaskInfo pinned = root(42, 18, 0, new FakeToken("app"), "app");
        pinned.configuration.windowConfiguration.mode = 2;
        manager.enqueue(pinned);
        manager.enqueue(pinned);
        manager.enqueue(root(42, 18, 0, new FakeToken("replacement"), "app"));
        rejectPip = true;
        TaskHandoff.returnBehind(Map.of(18, 0), newBackend(manager, reorderTx(logger), id -> true, logger));
        assertEquals(3, manager.rootQueryCount);
        assertTrue(manager.moved.isEmpty());
        assertFalse(APPLIED_OPS.stream().anyMatch(s -> s.contains("replacement")));
    }

    @Test public void dissolvedPipRootCannotMoveAReplacementTask() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeRootTaskInfo pinned = root(42, 18, 0, new FakeToken("app"), "app");
        pinned.configuration.windowConfiguration.mode = 2;
        manager.enqueue(pinned);
        manager.enqueue(pinned);
        manager.enqueue(root(42, 18, 0, new FakeToken("replacement"), "app"));
        TaskHandoff.returnBehind(Map.of(18, 0), newBackend(manager, reorderTx(logger), id -> true, logger));
        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.contains("setWindowingMode:app:0"));
        assertFalse(APPLIED_OPS.stream().anyMatch(s -> s.contains("replacement")));
    }

    @Test
    public void backgroundReturnBehindStillToleratesDisappearingTask() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        LiveTaskTransaction tx = reorderTx(logger);
        ScriptedTaskManager manager = new ScriptedTaskManager();
        FakeToken token = new FakeToken("t713");
        // 1. snapshot sees task on display 18  2. moveToMain sees task already gone
        manager.enqueue(root(713, 18, 0, token, "org.telegram.messenger"));
        manager.enqueueEmpty();
        LiveTaskHandoff backend = newBackend(manager, tx, id -> true, logger);

        TaskHandoff.returnBehind(Map.of(18, 0), backend);

        assertTrue(manager.moved.isEmpty());
        assertTrue(APPLIED_OPS.contains("setHidden:t713:true"));
        assertTrue(APPLIED_OPS.contains("reorder:t713:false"));
        assertTrue(APPLIED_OPS.contains("setHidden:t713:false"));
    }
}
