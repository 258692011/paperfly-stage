package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceStyle;
import org.junit.Test;

import static org.junit.Assert.*;

public class StageCornerGestureTest {
    private static StageCornerGesture gesture(WorkspaceStyle style,boolean rail,boolean handoff,int w,int h) {
        StageLayout layout=new StageLayout(w*2,h*2,2,false,3,style);
        layout.dockInset=layout.dockInsetDp()*2;
        StageLayout.Bounds card=layout.target(0,0);
        return new StageCornerGesture(style,rail,handoff,card.width()/2,card.height()/2,layout,2);
    }

    @Test public void railPreviewCanReturnToTheScrolledEndAfterAllCardsFit(){
        WorkspaceStyle start=WorkspaceStyle.DEFAULT.withCustomRailDimension(false,false,320);
        StageLayout original=new StageLayout(2560,1704,2,false,7,start);
        float initial=original.clampOffset(Float.MAX_VALUE);
        assertTrue(initial>0);
        StageCornerGesture drag=gesture(start,true,false,1280,852);
        drag.move(-300,0);
        StageLayout narrow=new StageLayout(2560,1704,2,false,7,drag.result());
        assertEquals(0f,narrow.clampOffset(initial),0f);
        drag.move(0,0);
        StageLayout restored=new StageLayout(2560,1704,2,false,7,drag.result());
        assertEquals(initial,restored.clampOffset(initial),0f);
    }

    @Test public void leftRailUsesPresentedWidthAndKeepsScale(){
        WorkspaceStyle start=WorkspaceStyle.DEFAULT.withPrimaryScale(.8f);
        StageCornerGesture drag=gesture(start,true,true,1280,852);
        assertEquals(190,drag.size);
        drag.move(90,3);
        assertEquals(290,drag.size);
        assertEquals(.8f,drag.result().primaryScale,0);
        assertEquals(WorkspaceStyle.CARDS_CUSTOM,drag.result().cardMode);
        drag.move(900,7);
        assertEquals(360,drag.size);
        drag.move(-900,0);
        assertEquals(48,drag.size);
        drag.move(0,0);
        assertSame(start,drag.result());
    }

    @Test public void rightRailMirrorsAndNarrowPhonesUseDynamicLimits(){
        WorkspaceStyle right=WorkspaceStyle.DEFAULT.withRailPosition(false,false,true);
        StageCornerGesture drag=gesture(right,true,true,360,752);
        int before=drag.size;
        drag.move(-40,1);
        assertEquals(before+40,drag.size);
        drag.move(-400,0);
        assertEquals(162,drag.size);
        assertTrue(drag.result().railRight);
        assertEquals(162,drag.result().customPortraitRailDp);
    }

    @Test public void mirroredGripShrinksInwardAndScalesContinuously(){
        WorkspaceStyle right=WorkspaceStyle.DEFAULT.withRailPosition(false,false,true)
                .withCustomRailDimension(false,false,275);
        StageCornerGesture drag=gesture(right,false,true,1280,852);
        drag.move(100,0);
        assertEquals(80,drag.size);
        drag.move(100,-9);
        int before=drag.size;
        drag.move(100,-10);
        assertTrue(Math.abs(before-drag.size)<=1);
        drag.move(100,-77.4f);
        assertEquals(80,drag.size);
        drag.move(0,0);
        assertEquals(100,drag.size);
        assertSame(right,drag.result());
    }

    @Test public void handoffNeedsSpaceBeyondTheFullSizeCardEvenIfTheDockIsHidden(){
        assertTrue(StageCornerGesture.enoughTravel(800,360,720,1,1));
        assertFalse(StageCornerGesture.enoughTravel(800,400,768,1,1));
        assertFalse(StageCornerGesture.enoughTravel(800,400,384,.5f,1));
        assertTrue(StageCornerGesture.enoughTravel(1600,800,1200,1,2));
    }

    @Test public void primaryScaleKeepsRailAndUsesCenteredCard(){
        WorkspaceStyle start=WorkspaceStyle.DEFAULT.withCustomRailDimension(false,false,275);
        StageCornerGesture drag=gesture(start,false,true,1280,852);
        drag.move(-100,-77.4f);
        assertEquals(80,drag.size);
        assertEquals(275,drag.result().customLandscapeRailDp);
        drag.move(-900,-600);
        assertEquals(60,drag.size);
        assertFalse(drag.armed);
        drag.move(0,0);
        assertSame(start,drag.result());
    }

    @Test public void bothCornersRequireExtraDownwardTravelAndAllowPullback(){
        for(boolean rail:new boolean[]{false,true}){
            StageCornerGesture drag=gesture(WorkspaceStyle.DEFAULT,rail,true,1280,852);
            drag.move(2,15);
            assertFalse(drag.armed);
            drag.move(3,33);
            assertTrue(drag.armed);
            assertFalse(drag.changed());
            drag.move(1,25);
            assertTrue(drag.armed);
            drag.move(0,19);
            assertFalse(drag.armed);
            StageCornerGesture disabled=gesture(WorkspaceStyle.DEFAULT,rail,false,1280,852);
            disabled.move(1,72);
            assertFalse(disabled.armed);
        }
    }

    @Test public void recoveringFullScaleDoesNotHandOffAtTheLimit(){
        StageCornerGesture drag=gesture(WorkspaceStyle.DEFAULT.withPrimaryScale(.8f),false,true,1280,852);
        drag.move(108,77.4f);
        assertEquals(100,drag.size);
        assertFalse(drag.armed);
        drag.move(108,114);
        assertTrue(drag.armed);
        drag.move(108,77);
        assertFalse(drag.armed);
    }

    @Test public void horizontalStripChangesHeightFirstAndNeverFlattensOtherPreferences(){
        for(WorkspaceStyle.RailEdge e:new WorkspaceStyle.RailEdge[]{WorkspaceStyle.RailEdge.TOP,WorkspaceStyle.RailEdge.BOTTOM}){
            WorkspaceStyle style=WorkspaceStyle.DEFAULT.withRailPosition(false,e,false,e)
                    .withCustomRailDimension(true,true,92);
            StageCornerGesture drag=gesture(style,true,true,360,752);
            drag.move(0,-44);
            assertEquals(136,drag.result().customPortraitHorizontalRailDp);
            assertEquals(e,drag.result().phonePortraitEdge);
            drag.move(0,48);
            assertEquals(44,drag.size);
            assertFalse(drag.armed);
            drag.move(0,81);
            assertTrue(drag.armed);
        }
    }

    @Test public void touchFollowsTheBendAndAvoidsDockAndToolbar(){
        for(boolean right:new boolean[]{false,true}){
            StageCornerGesture.Corner c=new StageCornerGesture.Corner(right);
            float x=right?700:100;
            int sign=right?-1:1;
            c.place(x,1200,600,6,140,0,720,1216,2);
            assertEquals(88,c.right()-c.left(),.01);
            assertEquals(1216,c.bottom(),.01);
            assertTrue(c.hit(x+sign*12,1150));
            assertTrue(c.onMark(x+sign*20,1180));
            assertFalse(c.onMark(x+sign*28,1172));
            assertTrue(c.hit(x+sign*52,1188));
            assertFalse(c.hit(x+sign*54,1152));
            assertFalse(c.hit(x,1217));
            c.place(x,1200,230,88,140,0,0,0,2);
            assertTrue(c.hit(x-sign*26,1198));
            assertFalse(c.hit(x+sign*52,1190));
            assertEquals(18,c.reach,.01);
        }
    }
}
