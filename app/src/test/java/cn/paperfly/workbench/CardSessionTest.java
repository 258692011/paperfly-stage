package cn.paperfly.workbench;
import cn.paperfly.workbench.model.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class CardSessionTest {
    @Test public void splitExitReflowsOnlyNewStandaloneSidePanes(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main");
        AppTarget extra=new AppTarget("00000000-0000-0000-0000-000000000001","b/.Main");
        WorkspaceCard group=new WorkspaceCard("group",Arrays.asList(a,b,c),a.id);
        CardSession s=new CardSession();
        s.bind(new WorkspaceDraft(new WorkspaceDefinition("saved","test",
                Arrays.asList(group,WorkspaceCard.single("side",extra)),WorkspaceStyle.DEFAULT)));
        s.add(1,a);s.add(2,b);s.add(3,c);s.add(4,extra);
        assertTrue(s.detach(2));
        assertTrue(WindowCanvasPolicy.detachedPreview(group,s.card(2),s.primaryCard(2)));
        assertFalse(WindowCanvasPolicy.detachedPreview(group,s.card(1),false));
        assertFalse(WindowCanvasPolicy.detachedPreview(group,s.card(4),false));
        WorkspaceCard pair=s.card(1);
        s.splitPrimary();
        assertFalse(WindowCanvasPolicy.detachedPreview(pair,s.card(1),s.primaryCard(1)));
        assertTrue(WindowCanvasPolicy.detachedPreview(pair,s.card(3),s.primaryCard(3)));
        assertFalse(WindowCanvasPolicy.detachedPreview(pair,s.card(2),false));
    }

    @Test public void directedSwitchExchangesOnlyOnePaneAndKeepsBothLayoutsAndSavedRecipe(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main");
        AppTarget clone=new AppTarget("a/.Main",999),extra=new AppTarget("00000000-0000-0000-0000-000000000001","a/.Main");
        WorkspaceCard group=new WorkspaceCard("group",Arrays.asList(a,b,c),a.id)
                .withSplit(Arrays.asList(.2f,.5f,.3f),2)
                .withPlacement(b.id,new WindowPlacement(.1f,.3f,.45f,.6f));
        WorkspaceCard side=WorkspaceCard.single("side",clone).withFreeform(true);
        WorkspaceCard missing=WorkspaceCard.single("offline",new AppTarget("offline/.Main"));
        WorkspaceDefinition saved=new WorkspaceDefinition("saved","test",Arrays.asList(missing,group,
                WorkspaceCard.single("extra",extra),side),WorkspaceStyle.DEFAULT);
        WorkspaceDraft d=new WorkspaceDraft(saved);
        CardSession s=new CardSession();s.bind(d);
        s.add(1,a);s.add(2,b);s.add(3,c);s.add(4,clone);s.add(5,extra);
        assertTrue(s.toggleDirectedSwitch(2));
        assertSame(saved,d.snapshot());assertEquals(1,s.primary());
        assertTrue(s.exchangeDirected(4,2));
        WorkspaceCard updated=s.card(1);
        assertEquals(4,s.primary());assertEquals(4,s.directedTarget(3));
        assertEquals(Arrays.asList(a,clone,c),updated.apps);
        assertEquals(group.id,updated.id);assertEquals(group.axis,updated.axis);
        assertEquals(group.weights,updated.weights);
        assertSame(group.placements.get(b.id),updated.placements.get(clone.id));
        assertSame(group.placements.get(a.id),updated.placements.get(a.id));
        assertSame(side.placements.get(clone.id),s.card(2).placements.get(b.id));
        assertEquals(side.id,s.card(2).id);assertTrue(s.card(2).freeform);
        assertEquals(b.id,s.card(2).focusedWindowId);assertEquals(2,s.slotOf(2));
        assertSame(missing,d.snapshot().cards.get(0));
        assertTrue(s.exchangeDirected(5,4));
        assertEquals(Arrays.asList(a,extra,c),s.card(1).apps);assertEquals(5,s.directedTarget(1));
        assertEquals(1,s.slotOf(4));assertEquals(2,s.slotOf(2));
        assertTrue(s.exchangeDirected(2,5));
        assertEquals(group.apps,s.card(2).apps);assertEquals(group.weights,s.card(2).weights);
        assertEquals(Arrays.asList(1,2,3,4,5),s.ids());
        assertSame(group,saved.cards.get(1));assertEquals(a.id,group.focusedWindowId);
        assertSame(side,saved.cards.get(3));assertSame(clone,side.apps.get(0));
    }

    @Test public void repeatedDirectedTapWaitsForFirstFrameWithoutChangingTheSplit(){
        checkDirectedFirstFrame(false,StageSelection.FirstFrame.WAIT);
    }

    @Test public void directedTapAfterTimeoutRetriesBeforeChangingTheSplit(){
        checkDirectedFirstFrame(true,StageSelection.FirstFrame.RETRY);
    }

    private void checkDirectedFirstFrame(boolean timedOut,StageSelection.FirstFrame expected){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        s.mergeIntoPrimary(2);s.splitOptions(.65f,1);
        assertTrue(s.toggleDirectedSwitch(2));
        WorkspaceDefinition before=d.snapshot();
        WorkspaceCard group=s.card(1);
        StageSelection selection=new StageSelection();
        selection.awaitOpen(3,null,2);
        if(timedOut)selection.cancel(3);
        StageSelection.Request tap=selection.beginResume(3,null,s.directedTarget(1));
        assertTrue(selection.finishResume(tap));
        assertEquals(expected,selection.checkFirstFrame(3,null,tap.directedTarget,0,timedOut));
        assertEquals(2,selection.openingDirectedTarget(3));
        assertSame(before,d.snapshot());assertSame(group,s.card(2));assertEquals(1,s.slotOf(3));
        StageSelection.Request opened=selection.takeOpened(3);
        assertEquals(StageSelection.FirstFrame.PROCEED,selection.checkFirstFrame(3,null,opened.directedTarget,1,false));
        assertTrue(s.exchangeDirected(3,opened.directedTarget));
        assertEquals(group.weights,s.card(1).weights);assertEquals(1,s.slotOf(2));assertEquals(3,s.directedTarget(1));
    }

    @Test public void directedSwitchStaysWithPositionAcrossFocusRatioSwapAndWholeGroupSelection(){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");s.add(4,"missing/.Main");
        s.mergeIntoPrimary(2);s.moveMember(4,3);
        assertTrue(s.toggleDirectedSwitch(2));
        assertTrue(s.select(2));assertTrue(s.select(1));
        s.splitOptions(.6f,1);
        assertEquals(2,s.directedTarget(1));
        assertTrue(s.swapPrimarySplitMembers(0,1));assertEquals(1,s.directedTarget(2));
        WorkspaceDefinition before=d.snapshot();
        assertFalse(s.exchangeDirected(3,1));assertFalse(s.toggleDirectedSwitch(3));
        assertSame(before,d.snapshot());
        assertTrue(s.select(3));assertEquals(1,s.directedTarget(2));
        assertTrue(s.toggleDirectedSwitch(4));assertEquals(4,s.directedTarget(3));
        assertTrue(s.select(2));assertEquals(1,s.directedTarget(2));assertEquals(4,s.directedTarget(3));
        assertTrue(s.toggleDirectedSwitch(1));assertEquals(-1,s.directedTarget(2));
        assertEquals(4,s.directedTarget(3));
    }

    @Test public void directedSwitchRejectsStaleOrUnavailableDestinationsWithoutChangingDraft(){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        assertFalse(s.toggleDirectedSwitch(1));assertFalse(s.toggleDirectedSwitch(99));
        s.mergeIntoPrimary(2);
        WorkspaceDefinition before=d.snapshot();
        assertFalse(s.exchangeDirected(3,-1));
        assertTrue(s.toggleDirectedSwitch(1));assertTrue(s.toggleDirectedSwitch(2));
        assertFalse(s.exchangeDirected(3,1));assertFalse(s.exchangeDirected(99,2));
        assertFalse(s.exchangeDirected(1,2));assertFalse(s.exchangeDirected(2,2));
        assertEquals(2,s.directedTarget(1));
        assertTrue(s.toggleDirectedSwitch(2));assertFalse(s.exchangeDirected(3,2));
        assertSame(before,d.snapshot());
        assertTrue(s.toggleDirectedSwitch(1));
        s.bind(d);s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        assertEquals(-1,s.directedTarget(1));
        assertTrue(s.toggleDirectedSwitch(1));
        WorkspaceCard side=s.card(3),missing=d.snapshot().cards.get(2);
        d.replace(before.withCards(Arrays.asList(s.card(1),side.withApps(
                Arrays.asList(side.apps.get(0),missing.apps.get(0)),side.focusedWindowId))));
        WorkspaceDefinition withUnavailable=d.snapshot();
        assertFalse(s.exchangeDirected(3,1));assertSame(withUnavailable,d.snapshot());
    }

    @Test public void directedSwitchClearsOnFreeformOrMembershipChanges(){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        s.mergeIntoPrimary(2);assertTrue(s.toggleDirectedSwitch(2));
        s.freeform(1,true);assertFalse(s.toggleDirectedSwitch(2));
        s.freeform(1,false);assertEquals(-1,s.directedTarget(2));
        assertTrue(s.toggleDirectedSwitch(1));
        s.mergeIntoPrimary(3,0);assertEquals(-1,s.directedTarget(1));
        assertTrue(s.toggleDirectedSwitch(1));
        assertTrue(s.detach(3));assertEquals(-1,s.directedTarget(1));
        assertTrue(s.toggleDirectedSwitch(2));s.remove(2);
        assertEquals(-1,s.directedTarget(1));
        s.mergeIntoPrimary(3);assertEquals(-1,s.directedTarget(3));
    }

    @Test public void replaceFocusedMemberKeepsCardGeometryAndSavedRecipe(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main");
        AppTarget clone=new AppTarget("a/.Main",999);
        WorkspaceCard group=new WorkspaceCard("group",Arrays.asList(a,b,c),b.id)
                .withSplit(Arrays.asList(.2f,.5f,.3f),2).withFreeform(true)
                .withPlacement(b.id,new WindowPlacement(.1f,.3f,.45f,.6f));
        WorkspaceDefinition saved=new WorkspaceDefinition("saved","test",Collections.singletonList(group),WorkspaceStyle.DEFAULT);
        WorkspaceDraft draft=new WorkspaceDraft(saved);
        CardSession s=new CardSession();s.bind(draft);s.add(1,a);s.add(2,b);s.add(3,c);
        assertTrue(s.replaceWindow(2,4,clone));
        WorkspaceCard replaced=s.card(4);
        assertNull(s.card(2));assertEquals(4,s.primary());assertEquals(1,s.size());
        assertSame(replaced,s.card(1));assertSame(replaced,s.card(3));
        assertEquals("group",replaced.id);assertEquals(Arrays.asList(a,clone,c),replaced.apps);
        assertEquals(group.weights,replaced.weights);assertEquals(2,replaced.axis);assertTrue(replaced.freeform);
        assertSame(group.placements.get(b.id),replaced.placements.get(clone.id));
        assertFalse(replaced.placements.containsKey(b.id));assertFalse(replaced.paneWeights.containsKey(b.id));
        assertEquals(Arrays.asList(a,b,c),saved.cards.get(0).apps);
        assertEquals(b.id,saved.cards.get(0).focusedWindowId);
    }
    @Test public void replaceRejectsStaleTargetsAndExistingPackagesIncludingMissingMembers(){
        WorkspaceDraft d=draft();WorkspaceDefinition before=d.snapshot();
        CardSession s=new CardSession();s.bind(d);s.add(1,"a/.Main");s.add(2,"b/.Main");
        AppTarget next=new AppTarget("new/.Main");
        assertFalse(s.replaceWindow(3,4,next));
        assertFalse(s.replaceWindow(2,1,next));
        assertFalse(s.replaceWindow(2,4,new AppTarget("a/.AnotherEntry")));
        assertFalse(s.replaceWindow(2,4,new AppTarget("b/.Main")));
        assertFalse(s.replaceWindow(2,4,new AppTarget("missing/.Main")));
        assertSame(before,d.snapshot());
        assertTrue(s.replaceWindow(2,4,next));
        assertEquals(1,s.primary());assertEquals(1,s.slotOf(4));assertEquals("b",s.card(4).id);
        assertFalse(s.replaceWindow(2,5,new AppTarget("other/.Main")));
        assertSame(before.cards.get(3),d.snapshot().cards.get(3));
    }

    @Test public void sameFocusKeepsDraftAndSwapReusesCardUntilFocusActuallyChanges(){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        s.mergeIntoPrimary(2);s.freeform(1,true);
        WorkspaceDefinition before=d.snapshot();
        WorkspaceCard group=s.card(1),side=s.card(3);
        assertFalse(s.select(1));assertSame(before,d.snapshot());
        assertTrue(s.select(3));assertSame(side,s.card(3));assertSame(group,s.card(1));
        assertEquals(1,s.slotOf(2));assertEquals(3,s.primary());
        assertTrue(s.select(1));assertSame(group,s.card(1));
        assertTrue(s.select(2));assertNotSame(group,s.card(2));assertEquals(2,s.primary());
        assertEquals(1,s.representative(2));
        assertTrue(s.select(1));
        assertEquals(1,s.card(1).placements.get(group.focusedWindowId).order);
        assertEquals(0,group.placements.get(group.focusedWindowId).order);
        WorkspaceDefinition focused=d.snapshot();
        assertFalse(s.select(1));assertSame(focused,d.snapshot());
    }

    @Test public void firstActiveSlotCanStillSwapWithUnavailableFirstDraftCard(){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(2,"b/.Main");s.add(3,"c/.Main");
        assertEquals(0,s.slotOf(2));assertTrue(s.select(2));
        assertEquals("b",d.snapshot().cards.get(0).id);
        assertEquals("a",d.snapshot().cards.get(1).id);
        s.add(1,"a/.Main");assertEquals(1,s.slotOf(1));
        assertEquals(2,s.primary());assertEquals(2,s.slotOf(3));
    }

    @Test public void missingFocusUsesBindingOrderAndRepresentativeUsesCardOrderAcrossChanges(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main");
        WorkspaceCard group=new WorkspaceCard("split",Arrays.asList(a,b,c),a.id);
        WorkspaceDefinition saved=new WorkspaceDefinition("saved","test",Collections.singletonList(group),WorkspaceStyle.DEFAULT);
        WorkspaceDraft d=new WorkspaceDraft(saved);CardSession s=new CardSession();s.bind(d);
        s.add(30,c);s.add(20,b);
        assertEquals(30,s.primary());assertEquals(20,s.representative(30));
        s.add(10,a);assertEquals(10,s.primary());assertEquals(10,s.representative(20));
        d.replace(saved.withCards(Collections.singletonList(WorkspaceCard.single("solo",b))));
        assertEquals(20,s.primary());assertEquals(20,s.representative(20));
        assertEquals(-1,s.slotOf(30));assertEquals(-1,s.representative(30));assertNull(s.card(30));
        d.replace(saved);assertSame(group,s.card(30));assertEquals(10,s.primary());
        s.bind(d);assertEquals(-1,s.primary());assertEquals(0,s.size());assertNull(s.card(10));
    }

    @Test public void detachFocusedInstanceReturnsItToFirstRailSlotWithoutChangingSavedRecipe(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("00000000-0000-0000-0000-000000000001","a/.Main");
        AppTarget c=new AppTarget("c/.Main"),side=new AppTarget("side/.Main");
        WorkspaceCard group=new WorkspaceCard("primary",Arrays.asList(a,b,c),b.id).withSplit(Arrays.asList(.2f,.5f,.3f),2);
        WorkspaceDefinition saved=new WorkspaceDefinition("preset","test",Arrays.asList(group,WorkspaceCard.single("side",side)),WorkspaceStyle.DEFAULT);
        WorkspaceDraft draft=new WorkspaceDraft(saved);CardSession s=new CardSession();s.bind(draft);
        s.add(1,a);s.add(2,b);s.add(3,c);s.add(4,side);
        assertTrue(s.detach(2));
        assertEquals(1,s.primary());assertEquals(1,s.slotOf(2));assertEquals(2,s.slotOf(4));
        assertEquals(Collections.singletonList(b),s.card(2).apps);
        assertEquals("primary",s.card(1).id);assertEquals(2,s.card(1).axis);
        assertEquals(Arrays.asList(a,c),s.card(1).apps);
        assertEquals(.4f,s.card(1).weights.get(0),.0001f);
        assertFalse(s.detach(2));
        assertTrue(s.detach(3));assertEquals(1,s.primary());
        assertEquals(Collections.singletonList(a),s.card(1).apps);
        assertEquals(Arrays.asList(a,b,c),saved.cards.get(0).apps);
        assertEquals(b.id,saved.cards.get(0).focusedWindowId);
    }

    @Test public void closeMiddleInstancePreservesFocusWeightsSavedGroupAndRemainingIdentities(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("00000000-0000-0000-0000-000000000001","a/.Main"),c=new AppTarget("c/.Main"),side=new AppTarget("side/.Main");
        WorkspaceCard group=new WorkspaceCard("split",Arrays.asList(a,b,c),c.id).withSplit(Arrays.asList(.4f,.1f,.5f),1);
        WorkspaceDefinition saved=new WorkspaceDefinition("current","test",Arrays.asList(group,WorkspaceCard.single("side",side)),WorkspaceStyle.DEFAULT);
        WorkspaceDraft d=new WorkspaceDraft(saved);CardSession s=new CardSession();s.bind(d);s.add(1,a.id);s.add(2,b.id);s.add(3,c.id);s.add(4,side.id);
        s.remove(2);
        WorkspaceCard remaining=d.snapshot().cards.get(0);
        assertEquals(Arrays.asList(a,c),remaining.apps);assertEquals("split",remaining.id);assertEquals(3,s.primary());
        assertEquals(.4f/.9f,remaining.weights.get(0),.00001);assertEquals(.5f/.9f,remaining.weights.get(1),.00001);
        assertSame(group,saved.cards.get(0));assertEquals(3,saved.cards.get(0).apps.size());assertEquals(1,s.slotOf(4));
        s.remove(2);assertSame(remaining,d.snapshot().cards.get(0));
        s.remove(3);assertEquals(1,s.primary());assertEquals(Collections.singletonList(a),d.snapshot().cards.get(0).apps);assertEquals(1, d.snapshot().cards.get(0).weights.get(0),0);
        s.remove(1);assertEquals(4,s.primary());assertEquals("side",d.snapshot().cards.get(0).id);assertEquals(1,s.size());
        s.remove(4);assertEquals(-1,s.primary());assertEquals(0,s.size());assertTrue(d.snapshot().cards.isEmpty());
    }
    private WorkspaceDraft draft(){List<WorkspaceCard> cards=new ArrayList<>();for(String p:new String[]{"a","b","c","missing"})cards.add(WorkspaceCard.single(p,new AppTarget(p+"/.Main")));
        return new WorkspaceDraft(new WorkspaceDefinition("current","test",cards,WorkspaceStyle.DEFAULT));}
    @Test public void mergeSwitchFocusAndSplitPreserveAppsAndIndependentOtherCards(){
        WorkspaceDraft draft=draft();CardSession s=new CardSession();s.bind(draft);s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        s.mergeIntoPrimary(2);assertEquals(2,s.size());assertEquals(0,s.slotOf(2));assertEquals(1,s.representative(2));
        assertEquals(2,draft.snapshot().cards.get(0).apps.size());assertEquals("missing",draft.snapshot().cards.get(2).id);
        s.select(2);assertEquals(2,s.primary());assertEquals(0,s.slotOf(1));
        s.select(3);assertEquals(3,s.primary());assertEquals(1,s.slotOf(1));assertEquals(1,s.slotOf(2));
        s.select(1);s.splitPrimary();assertEquals(3,s.size());assertEquals(4,draft.snapshot().cards.size());assertEquals("a",draft.snapshot().cards.get(0).id);
    }
    @Test public void removingFocusedMemberKeepsRestOfGroupAndFallsBackFocus(){
        WorkspaceDraft draft=draft();CardSession s=new CardSession();s.bind(draft);s.add(1,"a/.Main");s.add(2,"b/.Main");s.mergeIntoPrimary(2);s.select(2);s.remove(2);
        assertEquals(1,s.primary());assertEquals(1,s.size());assertEquals(3,draft.snapshot().cards.size());assertEquals(1,draft.snapshot().cards.get(0).apps.size());
    }
    @Test public void railDragReorderMovesOnlySideCardsAndKeepsPrimaryInPlace(){
        WorkspaceDraft draft=draft();CardSession s=new CardSession();s.bind(draft);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");s.add(4,"missing/.Main");
        assertEquals(0,s.slotOf(1));assertEquals(3,s.slotOf(4));
        assertFalse(s.moveToSlot(1,2));
        assertFalse(s.moveToSlot(4,0));
        assertFalse(s.moveToSlot(4,4));
        assertTrue(s.moveToSlot(4,1));
        assertEquals(1,s.slotOf(4));assertEquals(2,s.slotOf(2));assertEquals(3,s.slotOf(3));
        assertTrue(s.moveToSlot(2,3));
        assertEquals(1,s.slotOf(4));assertEquals(2,s.slotOf(3));assertEquals(3,s.slotOf(2));
        assertEquals("a",draft.snapshot().cards.get(0).id);
    }
    @Test public void groupingDoesNotChangePreviouslySavedSnapshot(){
        WorkspaceDraft d=draft();WorkspaceDefinition before=d.snapshot();CardSession s=new CardSession();s.bind(d);s.add(1,"a/.Main");s.add(2,"b/.Main");s.mergeIntoPrimary(2);s.splitOptions(.7f,2);
        assertEquals(4,before.cards.size());assertEquals(1,before.cards.get(0).apps.size());assertEquals(.7f,d.snapshot().cards.get(0).firstWeight,0);assertEquals(2,d.snapshot().cards.get(0).axis);
    }
    @Test public void paneWeightsTileParentWithoutOverlapInBothDirections(){
        StageLayout.Bounds parent=new StageLayout.Bounds(10,20,1010,820);
        for(int axis:new int[]{1,2}){
            StageLayout.Bounds a=PaneLayout.member(parent,0,3,.6f,axis,4),b=PaneLayout.member(parent,1,3,.6f,axis,4),c=PaneLayout.member(parent,2,3,.6f,axis,4);
            if(axis==1){assertEquals(parent.left,a.left,0);assertEquals(4,b.left-a.right,.001);assertEquals(4,c.left-b.right,.001);assertEquals(parent.right,c.right,.001);assertEquals(3,a.width()/b.width(),.001);}
            else{assertEquals(parent.top,a.top,0);assertEquals(4,b.top-a.bottom,.001);assertEquals(4,c.top-b.bottom,.001);assertEquals(parent.bottom,c.bottom,.001);}
        }
    }

    @Test public void oneStepReleasesOnlyAnUnchangedSingleAfterPromotion(){
        WorkspaceDraft d=draft();
        CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");s.add(4,"missing/.Main");
        OneStepReplacement request=new OneStepReplacement(1,s.card(1),4);
        assertFalse(request.canRelease(s,2));
        assertEquals(1,s.primary());
        s.select(4);
        assertTrue(request.canRelease(s,2));
        assertFalse(request.canRelease(s,3));
        s.select(2);
        assertFalse(request.canRelease(s,2));
        s.remove(4);
        assertFalse(request.canRelease(s,2));
    }

    @Test public void oneStepNeverBreaksThePreviousSplitEvenWhenItsFocusedMemberChanges(){
        WorkspaceDraft d=draft();
        CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");s.add(4,"missing/.Main");
        s.mergeIntoPrimary(2);s.splitOptions(.7f,2);s.select(2);
        WorkspaceCard group=s.card(2);
        OneStepReplacement request=new OneStepReplacement(2,group,4);
        s.select(4);
        assertFalse(request.canRelease(s,1));
        assertSame(group,s.card(1));
        assertSame(group,s.card(2));
        assertEquals(.7f,s.card(2).firstWeight,.0001);
    }
    @Test public void orderCardsFrontPersistsParallelOrderWhileKeepingHiddenAndUnavailableCards(){
        WorkspaceDraft d=draft();CardSession s=new CardSession();s.bind(d);
        s.add(1,"a/.Main");s.add(2,"b/.Main");s.add(3,"c/.Main");
        assertTrue(s.orderCardsFront(Arrays.asList("c","a","b")));
        assertEquals("c",d.snapshot().cards.get(0).id);
        assertEquals("a",d.snapshot().cards.get(1).id);
        assertEquals("b",d.snapshot().cards.get(2).id);
        assertEquals("missing",d.snapshot().cards.get(3).id);
        assertFalse(s.orderCardsFront(Arrays.asList("c","a","b")));
    }
}
