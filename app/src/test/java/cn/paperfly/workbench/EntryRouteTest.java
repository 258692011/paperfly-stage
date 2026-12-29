package cn.paperfly.workbench;
import org.junit.Test;
import static org.junit.Assert.*;
public class EntryRouteTest {
    @Test public void lateConnectionBetweenPauseAndStopWaitsForResumeAndEntersOnce(){
        EntryRoute route=new EntryRoute(true,true);
        assertFalse(route.take(route.canAutoEnter(true,false,false),true,true,false,false));
        assertTrue(route.pending());
        assertFalse(route.canAutoEnter(false,false,false));
        assertTrue(route.take(route.canAutoEnter(true,true,false),true,true,false,false));
        assertFalse(route.take(route.canAutoEnter(true,true,false),true,true,false,false));
    }
    @Test public void stayHomeSurvivesPauseAndResumeWithALateConnection(){
        EntryRoute route=new EntryRoute(true,true);
        route.stayHome();
        assertFalse(route.take(route.canAutoEnter(true,false,false),true,true,false,false));
        assertFalse(route.take(route.canAutoEnter(true,true,false),true,true,false,false));
        assertFalse(route.showPendingEntry(true,false));
    }
    @Test public void resumeRequirementOnlyAppliesToOrdinaryFallback(){
        EntryRoute route=new EntryRoute(true);
        assertTrue(route.canAutoEnter(true,false,false));
        route.allowHomeFallback();
        assertTrue(route.canAutoEnter(true,false,true));
        assertFalse(route.canAutoEnter(false,false,true));
    }
    @Test public void noticeRequiresVisibleOrdinaryFallbackAndAnUnconsumedLaunch(){
        EntryRoute route=new EntryRoute(true);
        assertFalse(route.showPendingEntry(true,false));
        route.allowHomeFallback();
        assertFalse(route.showPendingEntry(false,false));
        assertFalse(route.showPendingEntry(true,true));
        assertTrue(route.showPendingEntry(true,false));
        assertFalse(route.take(false,true,true,false,false));
        assertTrue(route.showPendingEntry(true,false));
        assertTrue(route.take(true,true,true,false,false));
        assertFalse(route.showPendingEntry(true,false));
    }
    @Test public void stayOnlyCancelsThisVisitEvenWhenConnectionArrivesBeforeLibrary(){
        EntryRoute route=new EntryRoute(true,true);
        assertFalse(route.take(true,true,false,false,false));
        route.stayHome();
        assertFalse(route.showPendingEntry(true,false));
        assertFalse(route.take(true,true,true,false,false));
        EntryRoute restored=new EntryRoute(route.pending(),route.fallbackReady());
        assertFalse(restored.showPendingEntry(true,false));
        assertFalse(restored.take(true,true,true,false,false));
        restored.launch(false);
        assertTrue(restored.take(true,true,true,false,false));
    }
    @Test public void settingsOrEditorOpenedDuringFallbackRetainHomeAfterLateConnection(){
        EntryRoute route=new EntryRoute(true);
        route.allowHomeFallback();
        route.managementOpened(false);
        assertFalse(route.showPendingEntry(true,false));
        assertFalse(route.take(true,true,true,false,false));
        assertFalse(EntryPresentation.hideHome(route.pending(),route.fallbackReady(),false,true,false));
        EntryRoute restored=new EntryRoute(route.pending(),route.fallbackReady());
        assertFalse(restored.take(true,true,true,false,false));
        restored.launch(false);
        assertTrue(restored.take(true,true,true,false,false));
    }
    @Test public void explicitLaunchTargetsAreNotCancelledByTheFallback(){
        EntryRoute route=new EntryRoute(true);
        route.allowHomeFallback();
        route.managementOpened(true);
        assertTrue(route.pending());
        assertFalse(route.take(true,true,true,false,true));
        assertTrue(route.take(true,true,true,false,false));
    }
    @Test public void returningFromUpdatesKeepsHomeVisibleButStillAcceptsLateActivation(){
        EntryRoute route=new EntryRoute(true);
        assertTrue(EntryPresentation.hideHome(route.pending(),route.fallbackReady(),false,false,false));
        route.allowHomeFallback();
        assertFalse(route.take(true,false,true,false,false));
        assertFalse(EntryPresentation.hideHome(route.pending(),route.fallbackReady(),false,false,false));

        EntryRoute restored=new EntryRoute(route.pending(),route.fallbackReady());
        assertFalse(EntryPresentation.hideHome(restored.pending(),restored.fallbackReady(),false,false,false));
        assertTrue(EntryPresentation.hideHome(restored.pending(),restored.fallbackReady(),false,true,false));
        assertTrue(restored.take(true,true,true,false,false));
        assertFalse(restored.take(true,true,true,false,false));
    }

    @Test public void newLaunchWaitsForReconnectionAgain(){
        EntryRoute route=new EntryRoute(true);
        route.allowHomeFallback();
        route.launch(false);
        assertTrue(EntryPresentation.hideHome(route.pending(),route.fallbackReady(),false,false,false));
        route.launch(true);
        assertFalse(EntryPresentation.hideHome(route.pending(),route.fallbackReady(),false,true,false));
    }

    @Test public void launcherWaitsForActivationAndConfiguration(){
        EntryRoute r=new EntryRoute(true);
        assertFalse(r.take(true,false,true,false,false));assertFalse(r.take(true,true,false,false,false));
        assertTrue(r.take(true,true,true,false,false));assertFalse(r.take(true,true,true,false,false));
    }
    @Test public void deliberateHomeSurvivesRefreshAndLauncherArmsNextEntry(){
        EntryRoute r=new EntryRoute(true);r.launch(true);
        assertFalse(r.take(true,true,true,false,false));r.launch(false);assertTrue(r.take(true,true,true,false,false));
    }
    @Test public void backgroundAndBusyCallbacksCannotNavigate(){
        EntryRoute r=new EntryRoute(true);
        assertFalse(r.take(false,true,true,false,false));assertFalse(r.take(true,true,true,true,false));assertTrue(r.pending());
        assertTrue(r.take(true,true,true,false,false));
    }
    @Test public void shortcutTakesPrecedenceAndFailureCanStayOnHome(){
        EntryRoute r=new EntryRoute(true);assertFalse(r.take(true,true,true,false,true));
        r.stayHome();assertFalse(r.take(true,true,true,false,false));
    }
    @Test public void restoredExplicitHomeDoesNotLoopBackToStage(){
        EntryRoute before=new EntryRoute(true);before.launch(true);EntryRoute recreated=new EntryRoute(before.pending());
        assertFalse(recreated.take(true,true,true,false,false));
    }
}
