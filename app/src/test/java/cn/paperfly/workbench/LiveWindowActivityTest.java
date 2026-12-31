package cn.paperfly.workbench;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import static org.junit.Assert.*;

public class LiveWindowActivityTest {
    private static final class Window implements LiveWindowActivity.Window {
        final int display,user;
        final Set<Object> tokens=new LinkedHashSet<>();
        LiveWindowActivity.Task remembered;
        boolean active;
        Window(int display,int user){this(display,user,true);}
        Window(int display,int user,boolean active){this.display=display;this.user=user;this.active=active;}
        @Override public int displayId(){return display;}
        @Override public int userId(){return user;}
        @Override public boolean matchesRememberedTask(LiveWindowActivity.Task task) {
            return remembered != null && remembered.id == task.id && remembered.token.equals(task.token);
        }
        @Override public boolean isActive(){return active;}
        @Override public void setActive(boolean value){active=value;}
        @Override public Set<Object> inputTokens(){return tokens;}
    }
    private static LiveWindowActivity.Task task(int id,int display,int user){
        return task(id,display,user,false);
    }
    private static LiveWindowActivity.Task task(int id,int display,int user,boolean focused){
        return new LiveWindowActivity.Task(id,display,user,new Object(),focused);
    }
    @Test public void pauseRetainsOnlyTheUnchangedHiddenReceiverAboveItsCaller(){
        Window window=new Window(4,0);
        var caller=new LiveWindowActivity.Task(11,4,0,"caller",false,true,false);
        window.remembered=caller;
        var picker=new LiveWindowActivity.Task(12,4,0,"relay",false,true,true,"Picker");
        var hidden=new LiveWindowActivity.Task(12,4,0,"relay",false,true,false,"Picker");
        assertNull(LiveWindowActivity.PausedOverlay.capture(window,Arrays.asList(picker,task(13,4,0))));
        var saved=LiveWindowActivity.PausedOverlay.capture(window,Arrays.asList(picker,caller));
        assertNotNull(saved);
        window.active=false;
        assertEquals("relay",saved.restore(window,Arrays.asList(caller,hidden)));
        assertNull(saved.restore(window,Arrays.asList(caller,picker)));
        assertNull(saved.restore(window,Arrays.asList(caller,hidden,task(14,4,0))));
        assertNull(saved.restore(window,Arrays.asList(caller,new LiveWindowActivity.Task(12,4,999,"relay",false,true,false,"Picker"))));
        assertNull(saved.restore(window,Arrays.asList(caller,new LiveWindowActivity.Task(12,4,0,"relay",false,true,false,"Home"))));
        assertNull(saved.restore(window,Arrays.asList(caller,new LiveWindowActivity.Task(12,4,0,"other",false,true,false,"Picker"))));
        assertNull(saved.restore(window,Arrays.asList(caller,new LiveWindowActivity.Task(12,9,0,"relay",false,true,false,"Picker"))));
    }
    @Test public void batchPausePairsAreDisplayLocalUniqueAndUnambiguous(){
        var a=task(1,8,0);var b=task(2,9,0);var c=task(3,8,0);var d=task(4,9,0);
        var batch=Arrays.asList(a,b,c,d,task(5,10,0));
        assertEquals(Arrays.asList(a,c),LiveWindowActivity.PausedOverlay.pairAt(batch,0));
        assertEquals(Arrays.asList(b,d),LiveWindowActivity.PausedOverlay.pairAt(batch,1));
        for(int i=2;i<batch.size();i++)assertNull(LiveWindowActivity.PausedOverlay.pairAt(batch,i));
        var ambiguous=Arrays.asList(a,b,c,task(6,8,0));
        for(int i=0;i<ambiguous.size();i++)assertNull(LiveWindowActivity.PausedOverlay.pairAt(ambiguous,i));
        assertNull(LiveWindowActivity.PausedOverlay.pairAt(Arrays.asList(a,b),0));
    }

    private static final class Call {
        final List<LiveWindowActivity.Task> tasks;
        final boolean active;
        final Set<Object> tokens;
        Call(List<LiveWindowActivity.Task> tasks,boolean active,Set<Object> tokens){
            this.tasks=new ArrayList<>(tasks);this.active=active;this.tokens=new LinkedHashSet<>(tokens);
        }
        List<Integer> ids(){return tasks.stream().map(task->task.id).collect(Collectors.toList());}
    }
    private static final class Fake implements LiveWindowActivity.Backend {
        final List<LiveWindowActivity.Task> tasks;
        final List<Call> calls=new ArrayList<>();
        int failures,snapshots;
        boolean snapshotFailure;
        Fake(LiveWindowActivity.Task...tasks){this.tasks=Arrays.asList(tasks);}
        @Override public List<LiveWindowActivity.Task> snapshot()throws Exception{
            snapshots++;
            if(snapshotFailure)throw new Exception("snapshot failed");
            return tasks;
        }
        @Override public void apply(List<LiveWindowActivity.Task> selected,boolean active,Set<Object> tokens)throws Exception{
            calls.add(new Call(selected,active,tokens));
            if(failures-->0)throw new Exception("partial transaction");
        }
    }
    private static final class StatefulFake implements LiveWindowActivity.Backend {
        final List<LiveWindowActivity.Task> tasks;
        final List<Call> calls=new ArrayList<>();
        final java.util.Map<Integer,Boolean> states=new java.util.HashMap<>();
        int failuresAfterPartialWrite;
        StatefulFake(List<Window> windows,LiveWindowActivity.Task...tasks){
            this.tasks=Arrays.asList(tasks);
            for(Window window:windows)states.put(window.display,window.active);
        }
        @Override public List<LiveWindowActivity.Task> snapshot(){return tasks;}
        @Override public void apply(List<LiveWindowActivity.Task> selected,boolean active,Set<Object> tokens)throws Exception{
            calls.add(new Call(selected,active,tokens));
            if(failuresAfterPartialWrite>0){
                failuresAfterPartialWrite--;
                LiveWindowActivity.Task partiallyWritten=selected.get(0);
                states.put(partiallyWritten.display,active);
                throw new Exception("partial transaction");
            }
            for(LiveWindowActivity.Task task:selected)states.put(task.display,active);
        }
    }
    private static LiveWindowActivity.Result change(List<? extends LiveWindowActivity.Window> windows,
            int[] displays,boolean active,LiveWindowActivity.Backend backend){
        LiveWindowActivity.Result result=LiveWindowActivity.setActive(windows,displays,active,backend);
        assertNotNull(result.detail);
        return result;
    }

    @Test public void pausedOriginalSurvivesRelayFinishBeforeOrAfterHandoffSnapshot() throws Exception {
        for (boolean alreadyFinished : new boolean[]{false, true}) {
            Window target = new Window(12, 0);
            LiveWindowActivity.Task original = task(31, 12, 0, true);
            target.remembered = original;
            Fake pause = new Fake(original);
            assertTrue(change(List.of(target), new int[]{12}, false, pause).success);
            assertFalse(pause.calls.get(0).active);
            assertTrue(pause.calls.get(0).tokens.contains(original.token));

            LiveWindowActivity.Task hidden = new LiveWindowActivity.Task(
                    31, 12, 0, original.token, false, true, false);
            LiveWindowActivity.Task relay = task(32, 12, 0, true);
            Fake moved = alreadyFinished ? new Fake(hidden) : new Fake(relay, hidden);
            assertTrue(LiveWindowActivity.resumeAfterHandoff(target,
                    alreadyFinished ? null : relay.token, moved).success);
            Call reveal = moved.calls.get(0);
            assertTrue(reveal.active);
            assertTrue(reveal.tasks.contains(hidden));
            assertTrue(reveal.tokens.contains(original.token));
            assertEquals(!alreadyFinished, reveal.tokens.contains(relay.token));
            assertFalse(target.tokens.contains(relay.token));

            Fake remaining = new Fake(original);
            assertTrue(LiveWindowActivity.resume(List.of(target), new int[]{12}, remaining,
                    () -> fail("original must still be tracked")).success);
            assertTrue(remaining.calls.isEmpty());
            assertTrue(LiveWindowActivity.runInputIfActive(
                    java.util.Map.of(12, target), 12, () -> {}));
        }
    }

    @Test public void activeFlagCannotMaskInvisibleRootBehindVisibleRelay() {
        Window target = new Window(12, 0);
        LiveWindowActivity.Task hidden = new LiveWindowActivity.Task(
                31, 12, 0, new Object(), false, true, false);
        target.tokens.add(hidden.token);
        Fake backend = new Fake(task(32, 12, 0, true), hidden);
        LiveWindowActivity.Result result = change(List.of(target), new int[]{12}, true, backend);
        assertTrue(result.success);
        assertFalse(result.stateChanged);
        assertEquals(List.of(32, 31), backend.calls.get(0).ids());
        assertTrue(backend.calls.get(0).tokens.contains(hidden.token));
    }

    @Test public void failedHandoffRevealLeavesPausedWindowRetryable() {
        Window target = new Window(12, 0, false);
        LiveWindowActivity.Task original = task(31, 12, 0);
        Fake backend = new Fake(original);
        backend.failures = 2;
        assertFalse(LiveWindowActivity.resumeAfterHandoff(target, null, backend).success);
        assertFalse(target.active);
        assertTrue(change(List.of(target), new int[]{12}, true, backend).success);
        assertTrue(target.active);
    }

    @Test public void nullDisplayListIsRejectedWithoutReadingTasks(){
        Fake fake=new Fake(task(1,10,0));Window window=new Window(10,0);
        LiveWindowActivity.Result result=change(List.of(window),null,false,fake);
        assertFalse(result.success);assertEquals(0,fake.snapshots);assertTrue(fake.calls.isEmpty());assertTrue(window.active);
    }

    @Test public void emptyDisplayListIsRejectedWithoutReadingTasks(){
        Fake fake=new Fake(task(1,10,0));
        assertFalse(change(List.of(new Window(10,0)),new int[0],false,fake).success);
        assertEquals(0,fake.snapshots);assertTrue(fake.calls.isEmpty());
    }

    @Test public void duplicateDisplayIsRejectedBeforeReadingTasks(){
        Fake fake=new Fake(task(1,10,0));
        assertFalse(change(List.of(new Window(10,0)),new int[]{10,10},false,fake).success);
        assertEquals(0,fake.snapshots);assertTrue(fake.calls.isEmpty());
    }

    @Test public void unknownOrPhysicalDisplayIsRejected(){
        for(int display:new int[]{0,99}){
            Fake fake=new Fake(task(1,10,0));
            assertFalse(change(List.of(new Window(10,0)),new int[]{display},false,fake).success);
            assertEquals(0,fake.snapshots);assertTrue(fake.calls.isEmpty());
        }
    }

    @Test public void pauseFormerPrimaryAllowsFocusedRootsOnBothOwnedDisplays(){
        Window former=new Window(10,0),current=new Window(11,0);
        LiveWindowActivity.Task formerTask=task(1,10,0,true),currentTask=task(2,11,0,true);
        Fake fake=new Fake(formerTask,currentTask);
        LiveWindowActivity.Result result=change(List.of(former,current),new int[]{10},false,fake);
        assertTrue(result.detail,result.success);assertEquals(1,fake.calls.size());Call call=fake.calls.get(0);
        assertFalse(call.active);assertEquals(List.of(formerTask.id),call.ids());
        assertEquals(Collections.singleton(formerTask.token),call.tokens);
        assertEquals(Collections.singleton(formerTask.token),former.tokens);
        assertFalse(former.active);assertTrue(current.active);assertTrue(current.tokens.isEmpty());
    }

    @Test public void resumeFocusedPausedTaskRestoresConfirmedInput(){
        Window window=new Window(10,0,false);LiveWindowActivity.Task focused=task(1,10,0,true);
        Fake fake=new Fake(focused);
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},true,fake);
        assertTrue(result.detail,result.success);assertEquals(1,fake.calls.size());
        assertTrue(fake.calls.get(0).active);
        assertEquals(Collections.singleton(focused.token),fake.calls.get(0).tokens);
        assertEquals(Collections.singleton(focused.token),window.tokens);assertTrue(window.active);
    }

    @Test public void focusedPauseDoubleFailureRetainsInputProtectionForExplicitResume(){
        Window window=new Window(10,0);LiveWindowActivity.Task focused=task(1,10,0,true);
        Fake fake=new Fake(focused);fake.failures=2;
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},false,fake);
        assertFalse(result.success);assertEquals(2,fake.calls.size());assertFalse(window.active);
        assertFalse(fake.calls.get(0).active);assertTrue(fake.calls.get(1).active);
        for(Call call:fake.calls)assertEquals(Collections.singleton(focused.token),call.tokens);
        assertEquals(Collections.singleton(focused.token),window.tokens);
        LiveWindowActivity.Result resumed=change(List.of(window),new int[]{10},true,fake);
        assertTrue(resumed.detail,resumed.success);assertEquals(3,fake.calls.size());
        assertTrue(fake.calls.get(2).active);
        assertEquals(Collections.singleton(focused.token),fake.calls.get(2).tokens);assertTrue(window.active);
    }

    @Test public void everySelectedTaskMustMatchItsWindowUser(){
        Window first=new Window(10,0),second=new Window(11,0);
        Fake fake=new Fake(task(1,10,0),task(2,11,10));
        LiveWindowActivity.Result result=change(List.of(first,second),new int[]{10,11},false,fake);
        assertFalse(result.success);assertTrue(fake.calls.isEmpty());assertTrue(first.active);assertTrue(second.active);
    }

    @Test public void everyRequestedDisplayMustHaveCurrentRootTask(){
        Window first=new Window(10,0),second=new Window(11,0);
        Fake fake=new Fake(task(1,10,0));
        LiveWindowActivity.Result result=change(List.of(first,second),new int[]{10,11},false,fake);
        assertFalse(result.success);assertTrue(fake.calls.isEmpty());assertTrue(first.active);assertTrue(second.active);
    }

    @Test public void taskWithoutStableTokenIsRejected(){
        Window window=new Window(10,0);
        Fake fake=new Fake(new LiveWindowActivity.Task(1,10,0,null,false));
        assertFalse(change(List.of(window),new int[]{10},false,fake).success);
        assertTrue(fake.calls.isEmpty());assertTrue(window.active);
    }

    @Test public void pauseUsesOneTransactionForTheWholeDisplayGroup(){
        Window first=new Window(10,0),second=new Window(11,0),untouched=new Window(12,0);
        Object firstInput=new Object(),secondInput=new Object();
        first.tokens.add(firstInput);second.tokens.add(secondInput);
        Fake fake=new Fake(task(1,10,0),task(2,11,0),task(3,10,0),task(4,0,0),task(5,12,0));
        LiveWindowActivity.Result result=change(List.of(first,second,untouched),new int[]{10,11},false,fake);
        assertTrue(result.detail,result.success);assertEquals(1,fake.calls.size());Call call=fake.calls.get(0);
        assertFalse(call.active);assertEquals(Set.of(1,2,3),new LinkedHashSet<>(call.ids()));
        assertEquals(Set.of(firstInput,secondInput),call.tokens);
        assertFalse(first.active);assertFalse(second.active);assertTrue(untouched.active);
    }

    @Test public void watchersAreIdleWhenAnOpenFailedOrOnlyPausedPeersRemain() {
        Window paused = new Window(10, 0, false);
        Window active = new Window(11, 0);
        assertFalse(LiveWindowActivity.hasActiveWindow(List.of()));
        assertFalse(LiveWindowActivity.hasActiveWindow(List.of(paused)));
        assertTrue(LiveWindowActivity.hasActiveWindow(List.of(paused, active)));
        active.setActive(false);
        assertFalse(LiveWindowActivity.hasActiveWindow(List.of(paused, active)));
        paused.setActive(true);
        assertTrue(LiveWindowActivity.hasActiveWindow(List.of(paused, active)));
    }

    @Test public void resumeUsesOneFreshSnapshotForAllHealthyDisplays() {
        List<Window> windows = new ArrayList<>();
        LiveWindowActivity.Task[] roots = new LiveWindowActivity.Task[4];
        for (int i = 0; i < roots.length; i++) {
            Window window = new Window(10 + i, i, false);
            window.remembered = roots[i] = task(i + 1, 10 + i, i, i == 2);
            windows.add(window);
        }
        Fake fake = new Fake(roots);
        LiveWindowActivity.Result result = LiveWindowActivity.resume(windows, new int[]{10, 11, 12, 13},
                fake, () -> fail("healthy displays must skip displacement queries"));
        assertTrue(result.detail, result.success);
        assertEquals(1, fake.snapshots);
        assertEquals(List.of(1, 2, 3, 4), fake.calls.get(0).ids());
        assertEquals(Set.of(roots[2].token), fake.calls.get(0).tokens);
        assertTrue(windows.stream().allMatch(Window::isActive));
    }

    @Test public void missingOrChangedRootsRequireFreshSnapshotAfterReclaim() {
        Window window = new Window(10, 0, false);
        LiveWindowActivity.Task original = window.remembered = task(1, 10, 0, true);
        LiveWindowActivity.Task replacement = task(3, 10, 0, true);
        for (LiveWindowActivity.Task suspect : List.of(task(1, 11, 0), task(1, 10, 0),
                new LiveWindowActivity.Task(1, 10, 128, original.token, true),
                new LiveWindowActivity.Task(2, 10, 0, original.token, true),
                new LiveWindowActivity.Task(1, 10, 0, null, true))) {
            window.setActive(false);
            window.tokens.clear();
            Fake fake = new Fake(suspect);
            LiveWindowActivity.Result result = LiveWindowActivity.resume(List.of(window), new int[]{10},
                    fake, () -> fake.tasks.set(0, replacement));
            assertTrue(result.detail, result.success);
            assertEquals(2, fake.snapshots);
            assertEquals(List.of(3), fake.calls.get(0).ids());
            assertEquals(Set.of(replacement.token), window.tokens);
        }
    }

    @Test public void failedRecheckDoesNotUseStaleRootsOrPartiallyRestore() {
        Window first = new Window(10, 0, false), second = new Window(11, 0, false);
        Fake fake = new Fake(first.remembered = task(1, 10, 0, true));
        LiveWindowActivity.Result result = LiveWindowActivity.resume(List.of(first, second),
                new int[]{10, 11}, fake, () -> fake.snapshotFailure = true);
        assertFalse(result.success);
        assertEquals(2, fake.snapshots);
        assertTrue(fake.calls.isEmpty());
        assertTrue(first.tokens.isEmpty());
        assertFalse(first.active || second.active);
    }

    @Test public void unavailableFirstSnapshotFallsBackAndRevalidatesOwnership() {
        Window window = new Window(10, 0, false);
        Fake fake = new Fake(task(1, 10, 128, true));
        fake.snapshotFailure = true;
        LiveWindowActivity.Result result = LiveWindowActivity.resume(List.of(window), new int[]{10},
                fake, () -> fake.snapshotFailure = false);
        assertFalse(result.success);
        assertEquals(2, fake.snapshots);
        assertTrue(fake.calls.isEmpty());
        assertTrue(window.tokens.isEmpty());
        assertFalse(window.active);
    }

    @Test public void ambiguousDisplayRechecksAndRetainsAllOwnedRoots() {
        Window window = new Window(10, 0, false);
        LiveWindowActivity.Task first = window.remembered = task(1, 10, 0, true);
        Fake fake = new Fake(first, task(2, 10, 0));
        LiveWindowActivity.Result result = LiveWindowActivity.resume(List.of(window), new int[]{10},
                fake, () -> fake.tasks.set(1, task(3, 10, 0)));
        assertTrue(result.detail, result.success);
        assertEquals(2, fake.snapshots);
        assertEquals(List.of(1, 3), fake.calls.get(0).ids());
        assertEquals(Set.of(first.token), fake.calls.get(0).tokens);
    }

    @Test public void resumeFailureKeepsOriginalRollbackAndDoesNotRetryDisplacement() {
        Window window = new Window(10, 0, false);
        Fake fake = new Fake(window.remembered = task(1, 10, 0, true));
        fake.failures = 1;
        LiveWindowActivity.Result result = LiveWindowActivity.resume(List.of(window), new int[]{10},
                fake, () -> fail("do not reclaim after partial apply"));
        assertFalse(result.success);
        assertEquals(1, fake.snapshots);
        assertEquals(2, fake.calls.size());
        assertTrue(window.active);
        assertEquals(fake.calls.get(0).tokens, fake.calls.get(1).tokens);
    }

    @Test public void mixedCurrentStatesStillChangeAsOneGroup(){
        Window first=new Window(10,0),second=new Window(11,0,false);
        Fake fake=new Fake(task(1,10,0),task(2,11,0));
        assertTrue(change(List.of(first,second),new int[]{10,11},false,fake).success);
        assertEquals(1,fake.calls.size());assertEquals(List.of(1,2),fake.calls.get(0).ids());
        assertFalse(first.active);assertFalse(second.active);
    }

    @Test public void resumeRestoresVisibilityAndConfirmedInputWithoutFocusingTask(){
        Window window=new Window(10,0,false);LiveWindowActivity.Task focused=task(1,10,0,true);
        Object input=focused.token;window.tokens.add(input);Fake fake=new Fake(focused);
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},true,fake);
        assertTrue(result.detail,result.success);assertTrue(window.active);assertEquals(1,fake.calls.size());
        assertTrue(fake.calls.get(0).active);assertEquals(Collections.singleton(input),fake.calls.get(0).tokens);
    }

    @Test public void repeatedRequestIsIdempotent(){
        Window window=new Window(10,0);Fake fake=new Fake(task(1,10,0));
        assertTrue(change(List.of(window),new int[]{10},false,fake).success);
        LiveWindowActivity.Result repeated=change(List.of(window),new int[]{10},false,fake);
        assertTrue(repeated.success);assertEquals(1,fake.calls.size());assertFalse(window.active);
    }

    @Test public void pauseFailureRestoresVisibleAndFocusableState(){
        Window window=new Window(10,0);window.tokens.add(new Object());
        Fake fake=new Fake(task(1,10,0));fake.failures=1;
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},false,fake);
        assertFalse(result.success);assertEquals(2,fake.calls.size());
        assertFalse(fake.calls.get(0).active);assertTrue(fake.calls.get(1).active);
        assertTrue(window.active);assertTrue(result.detail.contains("已恢复可见和输入"));
    }

    @Test public void failedRollbackIsReportedAndMarksWindowForRecovery(){
        Window window=new Window(10,0);Fake fake=new Fake(task(1,10,0));fake.failures=2;
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},false,fake);
        assertFalse(result.success);assertEquals(2,fake.calls.size());assertFalse(window.active);
        assertTrue(result.detail.contains("恢复可见和输入失败"));
    }

    @Test public void explicitResumeAfterPartialPauseAndRollbackFailuresCommitsTransaction(){
        Window first=new Window(10,0),second=new Window(11,0);List<Window> windows=List.of(first,second);
        StatefulFake fake=new StatefulFake(windows,task(1,10,0),task(2,11,0));fake.failuresAfterPartialWrite=2;
        assertFalse(change(windows,new int[]{10,11},false,fake).success);
        assertEquals(2,fake.calls.size());
        boolean cacheMarkedForRecovery=!first.active&&!second.active;
        LiveWindowActivity.Result resumed=change(windows,new int[]{10,11},true,fake);
        assertTrue(resumed.detail,resumed.success);assertEquals(3,fake.calls.size());
        assertTrue(cacheMarkedForRecovery);assertTrue(fake.calls.get(2).active);
        assertTrue(first.active);assertTrue(second.active);
        assertTrue(fake.states.get(10));assertTrue(fake.states.get(11));
    }

    @Test public void resizeAfterPartialPauseAndRollbackFailuresResumesBeforeOperation(){
        Window first=new Window(10,0),second=new Window(11,0);List<Window> windows=List.of(first,second);
        StatefulFake fake=new StatefulFake(windows,task(1,10,0),task(2,11,0));fake.failuresAfterPartialWrite=2;
        assertFalse(change(windows,new int[]{10,11},false,fake).success);
        boolean cacheMarkedForRecovery=!first.active&&!second.active;
        int[] operations={0};boolean[] backendActiveDuringOperation={false};
        LiveWindowActivity.Result resized=LiveWindowActivity.runResumed(windows,new int[]{10,11},()->fake,()->{
            backendActiveDuringOperation[0]=fake.states.get(10)&&fake.states.get(11);operations[0]++;
        });
        assertTrue(resized.detail,resized.success);assertEquals(3,fake.calls.size());
        assertTrue(cacheMarkedForRecovery);assertTrue(backendActiveDuringOperation[0]);assertEquals(1,operations[0]);
        assertArrayEquals(new int[]{10,11},resized.resumedDisplays());
        assertTrue(first.active);assertTrue(second.active);
    }

    @Test public void resumeFailureAlsoAttemptsToLeaveWindowVisible(){
        Window window=new Window(10,0,false);Fake fake=new Fake(task(1,10,0));fake.failures=1;
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},true,fake);
        assertFalse(result.success);assertEquals(2,fake.calls.size());
        assertTrue(fake.calls.get(0).active);assertTrue(fake.calls.get(1).active);assertTrue(window.active);
    }

    @Test public void snapshotFailureDoesNotChangeWindowState(){
        Window window=new Window(10,0);Fake fake=new Fake(task(1,10,0));fake.snapshotFailure=true;
        LiveWindowActivity.Result result=change(List.of(window),new int[]{10},false,fake);
        assertFalse(result.success);assertTrue(fake.calls.isEmpty());assertTrue(window.active);
        assertTrue(result.detail.contains("snapshot failed"));
    }

    @Test public void activeResizeDoesNotCreateVisibilityBackendOrReportResume(){
        Window window=new Window(10,0);Fake fake=new Fake(task(1,10,0));
        int[] factories={0},operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(window),new int[]{10},()->{
            factories[0]++;return fake;
        },()->operations[0]++);
        assertTrue(result.detail,result.success);assertEquals(1,operations[0]);assertEquals(0,factories[0]);
        assertEquals(0,fake.snapshots);assertTrue(fake.calls.isEmpty());assertArrayEquals(new int[0],result.resumedDisplays());
    }

    @Test public void pausedGroupIsFullyVisibleAndFocusableBeforeResize(){
        Window first=new Window(10,0,false),active=new Window(11,0),second=new Window(12,0,false);
        Object firstInput=new Object(),secondInput=new Object();first.tokens.add(firstInput);second.tokens.add(secondInput);
        Fake fake=new Fake(task(1,10,0),task(2,11,0),task(3,12,0));int[] operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(first,active,second),
                new int[]{10,11,12},()->fake,()->{
                    assertTrue(first.active);assertTrue(active.active);assertTrue(second.active);
                    assertEquals(1,fake.calls.size());assertTrue(fake.calls.get(0).active);
                    operations[0]++;
                });
        assertTrue(result.detail,result.success);assertEquals(1,operations[0]);
        assertEquals(Set.of(1,3),new LinkedHashSet<>(fake.calls.get(0).ids()));
        assertEquals(Set.of(firstInput,secondInput),fake.calls.get(0).tokens);
        assertArrayEquals(new int[]{10,12},result.resumedDisplays());
    }

    @Test public void failedResumeAndFailedRollbackBlockResize(){
        Window window=new Window(10,0,false);Fake fake=new Fake(task(1,10,0));fake.failures=2;
        int[] operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(window),new int[]{10},()->fake,
                ()->operations[0]++);
        assertFalse(result.success);assertEquals(0,operations[0]);assertEquals(2,fake.calls.size());
        assertFalse(window.active);assertArrayEquals(new int[0],result.resumedDisplays());
        assertTrue(result.detail.contains("恢复可见和输入失败"));
    }

    @Test public void resizeFailureRetainsSuccessfulResumeDiagnostic(){
        Window window=new Window(10,0,false);Fake fake=new Fake(task(1,10,0));
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(window),new int[]{10},()->fake,()->{
            assertTrue(window.active);throw new Exception("resize failed");
        });
        assertFalse(result.success);assertTrue(result.detail.contains("resize failed"));
        assertArrayEquals(new int[]{10},result.resumedDisplays());assertTrue(window.active);
    }

    @Test public void unavailableVisibilityBackendBlocksResize(){
        Window window=new Window(10,0,false);int[] operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(window),new int[]{10},()->{
            throw new Exception("backend unavailable");
        },()->operations[0]++);
        assertFalse(result.success);assertEquals(0,operations[0]);
        assertTrue(result.detail.contains("backend unavailable"));assertArrayEquals(new int[0],result.resumedDisplays());
    }

    @Test public void duplicateResizeDisplayIsRejectedBeforeResumeOrResize(){
        Window window=new Window(10,0,false);Fake fake=new Fake(task(1,10,0));int[] operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(window),new int[]{10,10},()->fake,
                ()->operations[0]++);
        assertFalse(result.success);assertEquals(0,operations[0]);assertEquals(0,fake.snapshots);
        assertTrue(result.detail.contains("重复"));assertArrayEquals(new int[0],result.resumedDisplays());
    }

    @Test public void removedWindowDoesNotRunInputOperation() throws Exception{
        java.util.Map<Integer,Window> windows=new java.util.HashMap<>();Window removed=new Window(10,0);
        windows.put(10,removed);windows.remove(10);int[] injections={0};
        assertFalse(LiveWindowActivity.runInputIfActive(windows,10,()->injections[0]++));
        assertEquals(0,injections[0]);
    }

    @Test public void pausedWindowDoesNotRunInputOperation() throws Exception{
        java.util.Map<Integer,Window> windows=new java.util.HashMap<>();windows.put(10,new Window(10,0,false));
        int[] injections={0};
        assertFalse(LiveWindowActivity.runInputIfActive(windows,10,()->injections[0]++));
        assertEquals(0,injections[0]);
    }

    @Test public void activeWindowRunsInputAfterOneWindowLookup() throws Exception{
        final class CountingMap extends java.util.HashMap<Integer,Window>{
            int reads;
            @Override public Window get(Object key){reads++;return super.get(key);}
            @Override public boolean containsKey(Object key){throw new AssertionError("containsKey/get race");}
        }
        CountingMap windows=new CountingMap();windows.put(10,new Window(10,0));int[] injections={0};
        assertTrue(LiveWindowActivity.runInputIfActive(windows,10,()->injections[0]++));
        assertEquals(1,windows.reads);assertEquals(1,injections[0]);
    }

    @Test public void backgroundRestoreReleasesHiddenTaskWithoutForgettingPausePreference(){
        Window window=new Window(10,0,false);LiveWindowActivity.Task focused=task(1,10,0,true);
        Fake fake=new Fake(focused);
        LiveWindowActivity.Result result=LiveWindowActivity.restoreForBackground(List.of(window),fake);
        assertTrue(result.detail,result.success);assertEquals(1,fake.calls.size());
        assertTrue(fake.calls.get(0).active);
        assertEquals(Collections.singleton(focused.token),fake.calls.get(0).tokens);
        assertFalse("后台解除系统隐藏不能清除侧卡暂停偏好",window.active);
    }

    @Test public void returningFromBackgroundReappliesPausedStateBeforePresentation(){
        Window window=new Window(10,0,false);Fake fake=new Fake(task(1,10,0));
        assertTrue(LiveWindowActivity.restoreForBackground(List.of(window),fake).success);
        LiveWindowActivity.Result result=LiveWindowActivity.reapplyActive(
                List.of(window),new int[]{10},false,fake);
        assertTrue(result.detail,result.success);assertEquals(2,fake.calls.size());
        assertTrue(fake.calls.get(0).active);assertFalse(fake.calls.get(1).active);
        assertFalse(window.active);
    }

    @Test public void neverFocusedReclaimedTaskCanBeRevealedWithoutTakingInputOwnership(){
        Window window = new Window(10, 0, false);
        LiveWindowActivity.Task rail = task(1, 10, 0, false);
        Fake fake = new Fake(rail);
        assertTrue(LiveWindowActivity.restoreForBackground(List.of(window), fake).success);
        assertTrue(LiveWindowActivity.reapplyActive(List.of(window), new int[]{10}, false, fake).success);
        Call pause = fake.calls.get(1);
        assertFalse(pause.active);
        assertTrue(pause.tokens.isEmpty());
        assertTrue(LiveTaskVisibility.matchesReclaimedTask(rail.token, pause.tasks));
        assertTrue(window.inputTokens().isEmpty());
        assertFalse(window.isActive());
    }

    @Test public void emptyBulkResizeKeepsSuccessfulNoOpSemantics(){
        int[] factories={0},operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(Collections.emptyList(),new int[0],()->{
            factories[0]++;return new Fake();
        },()->operations[0]++);
        assertTrue(result.detail,result.success);assertEquals(1,operations[0]);assertEquals(0,factories[0]);
        assertArrayEquals(new int[0],result.resumedDisplays());
    }

    @Test public void onlySingleResumeCanReportAnEmptyDestination() {
        List<Window> windows=List.of(new Window(10,0,false),new Window(11,0));
        Fake elsewhere=new Fake(task(1,11,0));
        LiveWindowActivity.Result missing=change(windows,new int[]{10},true,elsewhere);
        assertFalse(missing.success);
        assertEquals(10,missing.emptyDisplay);
        assertFalse(windows.get(0).active);
        assertEquals(-1,change(windows,new int[]{10,11},true,elsewhere).emptyDisplay);
        assertEquals(-1,change(windows,new int[]{10},false,elsewhere).emptyDisplay);
        assertEquals(-1,change(windows,new int[]{10},true,new Fake()).emptyDisplay);
        assertEquals(-1,change(windows,new int[]{10},true,new Fake(task(2,10,1))).emptyDisplay);
        elsewhere.snapshotFailure=true;
        assertEquals(-1,change(windows,new int[]{10},true,elsewhere).emptyDisplay);
        assertTrue(elsewhere.calls.isEmpty());
    }

    @Test public void resumeReportsAllEmptyDisplaysWithoutMutatingSurvivingWindows(){
        Window alive=new Window(10,0,false),dead1=new Window(11,0,false),dead2=new Window(12,0,false);
        Fake fake=new Fake(task(1,10,0));
        LiveWindowActivity.Result result=LiveWindowActivity.resume(
                List.of(alive,dead1,dead2),new int[]{10,11,12},fake,()->{});
        assertFalse(result.success);
        assertTrue(fake.calls.isEmpty());
        assertArrayEquals(new int[]{11,12},result.emptyDisplays());
        assertArrayEquals(new int[]{11,12},result.missingDisplays());
        assertFalse(alive.active||dead1.active||dead2.active);
    }

    @Test public void backgroundRestoreSkipsEmptyDisplaysAndStillUnhidesSurvivingTasks(){
        Window alive=new Window(10,0,false),dead=new Window(11,0,false);
        LiveWindowActivity.Task focused=task(1,10,0,true);
        Fake fake=new Fake(focused);
        LiveWindowActivity.Result result=LiveWindowActivity.restoreForBackground(List.of(alive,dead),fake);
        assertTrue(result.detail,result.success);
        assertEquals(1,fake.calls.size());
        assertTrue(fake.calls.get(0).active);
        assertEquals(List.of(1),fake.calls.get(0).ids());
        assertFalse(alive.active);
        assertFalse(dead.active);

        Fake allEmpty=new Fake();
        LiveWindowActivity.Result emptyResult=LiveWindowActivity.restoreForBackground(List.of(dead),allEmpty);
        assertTrue(emptyResult.detail,emptyResult.success);
        assertTrue(allEmpty.calls.isEmpty());
    }

    @Test public void runResumedPropagatesEmptyDisplaysWhenPausedTaskDisappeared(){
        Window dead=new Window(10,0,false);
        Fake fake=new Fake();
        int[] operations={0};
        LiveWindowActivity.Result result=LiveWindowActivity.runResumed(List.of(dead),new int[]{10},()->fake,
                ()->operations[0]++);
        assertFalse(result.success);
        assertEquals(0,operations[0]);
        assertArrayEquals(new int[]{10},result.emptyDisplays());
        assertArrayEquals(new int[]{10},result.missingDisplays());
    }

    @Test public void legacyEmptyDisplayParserMatchesOnlyExactPrefixForRequestedDisplay(){
        assertArrayEquals(new int[]{11}, LiveWindowActivity.parseLegacyEmptyDisplays(
                LiveWindowActivity.EMPTY_DISPLAY_PREFIX + "11", new int[]{10, 11}));
        assertArrayEquals(new int[0], LiveWindowActivity.parseLegacyEmptyDisplays(
                LiveWindowActivity.EMPTY_DISPLAY_PREFIX + "99", new int[]{10, 11}));
        assertArrayEquals(new int[0], LiveWindowActivity.parseLegacyEmptyDisplays(
                "窗口状态事务不可用：DeadObjectException", new int[]{10, 11}));
        assertArrayEquals(new int[0], LiveWindowActivity.parseLegacyEmptyDisplays(
                LiveWindowActivity.EMPTY_DISPLAY_PREFIX + "0", new int[]{0, 10}));
        assertArrayEquals(new int[0], LiveWindowActivity.parseLegacyEmptyDisplays(
                LiveWindowActivity.EMPTY_DISPLAY_PREFIX + "abc", new int[]{10}));
        assertArrayEquals(new int[0], LiveWindowActivity.parseLegacyEmptyDisplays(null, new int[]{10}));
    }

    @Test public void resumeReportsMissingDisplaysWhenRootGoneOrActivityFinished(){
        Window alive=new Window(10,0,false),gone=new Window(11,0,false),emptyTask=new Window(12,0,false);
        LiveWindowActivity.Task liveTask=task(1,10,0,false);
        LiveWindowActivity.Task finishedTask=new LiveWindowActivity.Task(2,12,0,new Object(),false,false);
        Fake fake=new Fake(liveTask,finishedTask);
        LiveWindowActivity.Result result=LiveWindowActivity.resume(
                List.of(alive,gone,emptyTask),new int[]{10,11,12},fake,()->{});
        assertFalse(result.success);
        assertFalse(result.stateChanged);
        assertArrayEquals(new int[]{11},result.emptyDisplays());
        assertArrayEquals(new int[]{11,12},result.missingDisplays());
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void resumeNoOpMarksStateChangedFalseWhileActualChangeMarksTrue(){
        Window window=new Window(10,0,false);
        Fake fake=new Fake(task(1,10,0,false));
        LiveWindowActivity.Result resumed=change(List.of(window),new int[]{10},true,fake);
        assertTrue(resumed.success);
        assertTrue(resumed.stateChanged);
        assertArrayEquals(new int[]{10},resumed.changedDisplays());
        LiveWindowActivity.Result noOp=change(List.of(window),new int[]{10},true,fake);
        assertTrue(noOp.success);
        assertFalse(noOp.stateChanged);
        assertArrayEquals(new int[0],noOp.changedDisplays());
    }

    @Test public void mixedResumeBatchReportsOnlyDisplaysThatActuallyTransitioned(){
        Window alreadyActive=new Window(10,0,true);
        Window paused=new Window(11,0,false);
        Fake fake=new Fake(task(1,10,0,false),task(2,11,0,false));
        LiveWindowActivity.Result result=change(List.of(alreadyActive,paused),new int[]{10,11},true,fake);
        assertTrue(result.success);
        assertTrue(result.stateChanged);
        assertArrayEquals(new int[]{11},result.changedDisplays());
    }

    @Test public void resolveEmptyDisplaysNeverFallsBackToLegacyPrefixWhenStructuredFieldsExist(){
        String detail=LiveWindowActivity.EMPTY_DISPLAY_PREFIX+"12";
        // Stale task only (no topActivity): missingDisplays=[12], emptyDisplays omitted or empty -> NOT empty.
        assertArrayEquals(new int[0],LiveWindowActivity.resolveEmptyDisplays(
                null,new int[]{12},detail,new int[]{10,12}));
        assertArrayEquals(new int[0],LiveWindowActivity.resolveEmptyDisplays(
                new int[0],new int[]{12},detail,new int[]{10,12}));
        // Truly empty display only.
        assertArrayEquals(new int[]{11},LiveWindowActivity.resolveEmptyDisplays(
                new int[]{11},new int[]{11},LiveWindowActivity.EMPTY_DISPLAY_PREFIX+"11",new int[]{10,11}));
        // Mixed batch: display 11 truly empty, display 12 stale task only.
        assertArrayEquals(new int[]{11},LiveWindowActivity.resolveEmptyDisplays(
                new int[]{11},new int[]{11,12},LiveWindowActivity.EMPTY_DISPLAY_PREFIX+"11",new int[]{10,11,12}));
        // Legacy helper: neither structured field present -> parse exact prefix.
        assertArrayEquals(new int[]{12},LiveWindowActivity.resolveEmptyDisplays(
                null,null,detail,new int[]{10,12}));
    }

    @Test public void failedResumeThatCompensatesToActivePreservesChangedDisplays(){
        Window alreadyActive=new Window(10,0,true);
        Window paused=new Window(11,0,false);
        Fake fake=new Fake(task(1,10,0,false),task(2,11,0,false));
        fake.failures=1;
        LiveWindowActivity.Result result=change(List.of(alreadyActive,paused),new int[]{10,11},true,fake);
        assertFalse(result.success);
        assertTrue(result.stateChanged);
        assertArrayEquals(new int[]{11},result.changedDisplays());
        assertTrue(paused.active);
    }

    @Test public void resumeRevealsOwnersOwnTaskWithoutMutatingCoResidentCrossUserShareOverlay(){
        Window mainWeChat=new Window(10,0,false);
        LiveWindowActivity.Task ownTask=new LiveWindowActivity.Task(101,10,0,new Object(),false,true,false);
        LiveWindowActivity.Task cloneShareOverlay=new LiveWindowActivity.Task(305,10,999,new Object(),true,true,true);
        mainWeChat.tokens.add(ownTask.token);
        Fake fake=new Fake(cloneShareOverlay,ownTask);

        LiveWindowActivity.Result resumed=change(List.of(mainWeChat),new int[]{10},true,fake);
        assertTrue(resumed.detail,resumed.success);
        assertTrue(mainWeChat.active);
        assertEquals(1,fake.calls.size());
        assertEquals(List.of(101),fake.calls.get(0).ids());
        assertEquals(Collections.singleton(ownTask.token),fake.calls.get(0).tokens);
        assertFalse(mainWeChat.tokens.contains(cloneShareOverlay.token));

        // Pausing a display that still holds a cross-user overlay must continue to fail closed.
        Fake pauseFake=new Fake(cloneShareOverlay,ownTask);
        LiveWindowActivity.Result paused=change(List.of(mainWeChat),new int[]{10},false,pauseFake);
        assertFalse(paused.success);
        assertTrue(pauseFake.calls.isEmpty());
        assertTrue(mainWeChat.active);
    }

    @Test public void resumeStillRejectsForeignOnlyDisplayAndBackgroundRestoreSkipsIt(){
        Window mainWeChat=new Window(10,0,false);
        Window otherApp=new Window(11,0,false);
        LiveWindowActivity.Task foreignOnly=task(305,10,999,true);
        LiveWindowActivity.Task ownOther=task(201,11,0,false);

        Fake directResume=new Fake(foreignOnly);
        LiveWindowActivity.Result rejected=change(List.of(mainWeChat),new int[]{10},true,directResume);
        assertFalse(rejected.success);
        assertEquals(-1,rejected.emptyDisplay);
        assertTrue(directResume.calls.isEmpty());
        assertFalse(mainWeChat.active);

        Fake background=new Fake(foreignOnly,ownOther);
        LiveWindowActivity.Result restored=LiveWindowActivity.restoreForBackground(
                List.of(mainWeChat,otherApp),background);
        assertTrue(restored.detail,restored.success);
        assertEquals(1,background.calls.size());
        assertEquals(List.of(201),background.calls.get(0).ids());
        assertFalse(mainWeChat.active);
        assertFalse(otherApp.active);
    }
}
