package cn.paperfly.workbench;
import org.junit.Test;
import static org.junit.Assert.*;
public final class StageMotionTest {
    @Test public void sharedFrameMatchesScalarStepsThroughStallsReversalAndRest(){
        StageMotion.Frame frame=new StageMotion.Frame();
        StageMotion[] shared={new StageMotion(600),new StageMotion(0),new StageMotion(35)};
        StageMotion[] scalar={new StageMotion(600),new StageMotion(0),new StageMotion(35)};
        shared[0].target(40);scalar[0].target(40);
        shared[1].target(1200);scalar[1].target(1200);
        double[] intervals={0,1.0/120,1.0/120,1.0/90,1.0/60,-.01,.15,.05};
        for(int i=0;i<120;i++){
            if(i==5){
                shared[0].target(600);scalar[0].target(600);
                shared[1].target(shared[1].value);scalar[1].target(scalar[1].value);
            }
            double seconds=intervals[i%intervals.length];
            frame.prepare(seconds);
            for(int j=0;j<shared.length;j++){
                assertEquals(scalar[j].step(seconds),shared[j].step(frame));
                assertEquals(scalar[j].value,shared[j].value,0);
                assertEquals(scalar[j].velocity,shared[j].velocity,0);
            }
            if(i==6)assertTrue(shared[1].value>shared[1].target);
        }
        for(StageMotion component:shared)assertFalse(component.moving());
    }

    @Test public void retargetPreservesPositionAndVelocity(){
        StageMotion m=new StageMotion(0);m.target(1000);for(int i=0;i<7;i++)m.step(1.0/60);
        double position=m.value,velocity=m.velocity;m.target(0);assertEquals(position,m.value,0);assertEquals(velocity,m.velocity,0);
        for(int i=0;i<90;i++)m.step(1.0/60);assertEquals(0,m.value,0);assertEquals(0,m.velocity,0);
    }
    @Test public void anUnchangedSlotDoesNotMove(){StageMotion m=new StageMotion(145);m.target(145);assertFalse(m.step(.016));assertEquals(145,m.value,0);}
    @Test public void settledSwapHasContinuousIntermediateFrames(){
        StageMotion m=new StageMotion(400);m.target(1800);double old=m.value;int frames=0;
        while(m.step(1.0/120)&&frames++<150){assertTrue(m.value>=old);assertTrue(m.value<=1800);old=m.value;}
        assertTrue(frames>20);assertTrue(frames<100);assertEquals(1800,m.value,0);
    }

    @Test public void exchangeRetainsTheMotionAlreadyUnderwayInEachSlot(){
        StageMotion pane=new StageMotion(600),rail=new StageMotion(40);
        pane.target(800);pane.step(.016);
        double position=pane.value,speed=pane.velocity;
        pane.swapWith(rail);
        assertEquals(40,pane.value,0);
        assertFalse(pane.moving());
        assertEquals(800,rail.target,0);
        assertEquals(position,rail.value,0);
        assertEquals(speed,rail.velocity,0);
        assertTrue(rail.step(.016));
        assertTrue(rail.value>position);
    }
}
