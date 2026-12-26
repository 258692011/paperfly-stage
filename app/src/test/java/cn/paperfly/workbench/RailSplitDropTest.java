package cn.paperfly.workbench;

import cn.paperfly.workbench.model.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static cn.paperfly.workbench.RailSplitDrop.*;

public class RailSplitDropTest {
    @Test public void relativePositionWorksInOffsetWideAndTallAreas(){
        for(int width:new int[]{300,1200}){
            StageLayout.Bounds area=new StageLayout.Bounds(100,50,100+width,650);
            assertEquals(TOP,at(area,100+width*.4f,100));
            assertEquals(BOTTOM,at(area,100+width*.6f,600));
            assertEquals(LEFT,at(area,110,300));
            assertEquals(RIGHT,at(area,90+width,400));
            assertEquals(width>600?RIGHT:BOTTOM,at(area,100+width*.5f,350));
        }
    }

    @Test public void addingOneWindowToTwoShowsOneThirdIncludingDividerSpacing(){
        StageLayout.Bounds area=new StageLayout.Bounds(30,100,338,708);
        assertEquals(130,LEFT.region(area,2,1,4).right,.001f);
        assertEquals(238,RIGHT.region(area,2,1,4).left,.001f);
        assertEquals(300,TOP.region(area,2,1,4).bottom,.001f);
        assertEquals(508,BOTTOM.region(area,2,1,4).top,.001f);
    }

    @Test public void unequalGroupSizesMatchActualPaneEdgesInBothDirections(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main");
        WorkspaceCard pair=new WorkspaceCard("pair",Arrays.asList(a,b),b.id,.3f,1);
        WorkspaceCard single=WorkspaceCard.single("single",c);
        StageLayout.Bounds area=new StageLayout.Bounds(120,70,920,670);
        for(boolean dragPair:new boolean[]{false,true}){
            WorkspaceCard main=dragPair?single:pair,incoming=dragPair?pair:single;
            WorkspaceDefinition saved=new WorkspaceDefinition("saved","test",Arrays.asList(main,incoming),WorkspaceStyle.DEFAULT);
            for(RailSplitDrop side:values()){
                CardSession s=new CardSession();s.bind(new WorkspaceDraft(saved));
                s.add(1,a);s.add(2,b);s.add(3,c);
                s.mergeIntoPrimary(dragPair?1:3,side);
                WorkspaceCard result=s.card(3);
                assertEquals(main.id,result.id);
                assertEquals(main.focusedWindowId,result.focusedWindowId);
                assertEquals(side.axis,result.axis);
                assertEquals(side.before==dragPair?Arrays.asList(a,b,c):Arrays.asList(c,a,b),result.apps);
                assertEquals(.3f*2/3,result.paneWeights.get(a.id),.0001f);
                assertEquals(.7f*2/3,result.paneWeights.get(b.id),.0001f);
                assertEquals(1f/3,result.paneWeights.get(c.id),.0001f);
                StageLayout.Bounds region=side.region(area,main.apps.size(),incoming.apps.size(),4);
                int start=result.apps.indexOf(incoming.apps.get(0));
                StageLayout.Bounds first=PaneLayout.member(area,start,result.weights,result.axis,4);
                StageLayout.Bounds last=PaneLayout.member(area,start+incoming.apps.size()-1,result.weights,result.axis,4);
                assertEquals(first.left,region.left,.001f);assertEquals(first.top,region.top,.001f);
                assertEquals(last.right,region.right,.001f);assertEquals(last.bottom,region.bottom,.001f);
            }
        }
    }

    @Test public void previewMatchesMergedMembersAndPreservesFocusWeightsAndSavedOrder(){
        AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main"),d=new AppTarget("d/.Main");
        WorkspaceCard main=new WorkspaceCard("main",Arrays.asList(a,b),b.id,.3f,1);
        WorkspaceCard incoming=new WorkspaceCard("side",Arrays.asList(c,d),c.id,.6f,2);
        WorkspaceDefinition saved=new WorkspaceDefinition("saved","test",Arrays.asList(main,incoming),WorkspaceStyle.DEFAULT);
        StageLayout.Bounds area=new StageLayout.Bounds(120,70,920,670);
        for(RailSplitDrop side:values()){
            CardSession s=new CardSession();s.bind(new WorkspaceDraft(saved));
            s.add(1,a);s.add(2,b);s.add(3,c);s.add(4,d);
            s.mergeIntoPrimary(3,side);
            WorkspaceCard result=s.card(1);
            assertEquals(side.axis,result.axis);
            assertEquals(side.before?Arrays.asList(c,d,a,b):Arrays.asList(a,b,c,d),result.apps);
            assertEquals(b.id,result.focusedWindowId);
            assertEquals(.15f,result.paneWeights.get(a.id),.0001f);
            assertEquals(.30f,result.paneWeights.get(c.id),.0001f);
            StageLayout.Bounds region=side.region(area,2,2,4);
            StageLayout.Bounds first=PaneLayout.member(area,result.apps.indexOf(c),result.weights,result.axis,4);
            StageLayout.Bounds last=PaneLayout.member(area,result.apps.indexOf(d),result.weights,result.axis,4);
            assertEquals(first.left,region.left,.001f);assertEquals(first.top,region.top,.001f);
            assertEquals(last.right,region.right,.001f);assertEquals(last.bottom,region.bottom,.001f);
            assertEquals(Arrays.asList(main,incoming),saved.cards);
        }
    }
}
