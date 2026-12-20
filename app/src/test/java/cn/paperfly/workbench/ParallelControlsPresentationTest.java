package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class ParallelControlsPresentationTest {
    @Test public void onlyMenusUnderTheTopCutoutMoveBelowIt() {
        assertEquals(126, ParallelControlsPresentation.menuTop(0,466,147,414,666,126),0);
        assertEquals(0, ParallelControlsPresentation.menuTop(0,160,147,414,666,126),0);
        assertEquals(0, ParallelControlsPresentation.menuTop(0,666,147,414,666,126),0);
        assertEquals(1200, ParallelControlsPresentation.menuTop(1200,466,147,414,666,126),0);
    }

    @Test public void dockOpensInwardFromEitherEdgeAndClearsTheBottomControls() {
        for(boolean right:new boolean[]{false,true}) {
            var p=ParallelControlsPresentation.place(800,1600,2,24,30,16,50,120,right,0);
            assertTrue(p.adjacent());
            assertEquals(right?610:24,p.handleX());
            assertEquals(1600-50-80-104,p.handleY());
            assertEquals(p.handleY()+40,p.dockTop()+60);
            assertEquals(right?24:196,p.dockLeft());
            assertEquals(right?202:30,p.dockRight());
            assertEquals(right,p.snapRight(p.handleX()));
            assertEquals(p.left(),p.x(-100));
            assertEquals(p.lastLeft(),p.x(10000));
            assertEquals(1000,p.heightPermille(-100));
            assertEquals(0,p.heightPermille(10000));
        }
    }

    @Test public void relativeHeightSurvivesRotationAndCollapsedBounds() {
        var p=ParallelControlsPresentation.place(1080,2400,2.625f,32,32,21,40,158,true,713);
        var rotated=ParallelControlsPresentation.place(2400,1080,2.625f,70,32,0,10,158,true,
                p.heightPermille(p.handleY()));
        assertEquals(713,rotated.heightPermille(rotated.handleY()),1);
        assertEquals(rotated.lastLeft(),rotated.handleX());
        var collapsed=ParallelControlsPresentation.place(380,100,1,12,12,8,0,60,true,500);
        assertEquals(collapsed.top(),collapsed.lastTop());
        assertEquals(0,collapsed.heightPermille(collapsed.handleY()));
    }

    @Test public void narrowModePlacesDockAboveOrBelowInsteadOfCoveringEitherButton() {
        for(int height:new int[]{0,1000}){
            var p=ParallelControlsPresentation.place(320,720,1,12,12,8,15,60,false,height);
            assertFalse(p.adjacent());
            assertEquals(12,p.dockLeft());
            assertEquals(12,p.dockRight());
            assertTrue(p.dockTop()>=8&&p.dockTop()+60<=705);
            if(height==0)assertTrue(p.dockTop()+60<p.handleY());
            else assertTrue(p.dockTop()>p.handleY()+40);
        }
    }

    @Test public void dockActionsUseLabelsOnlyWhenTheAvailableWidthCanFitThem() {
        assertTrue(ParallelControlsPresentation.showsActionLabels(840));
        assertFalse(ParallelControlsPresentation.showsActionLabels(839.9f));
        assertFalse(ParallelControlsPresentation.showsActionLabels(Float.NaN));
    }
}
