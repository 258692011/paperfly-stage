package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class EdgeBackGestureTest {
    private EdgeBackGesture gesture(){return new EdgeBackGesture(8,24,56);}
    @Test public void rightEdgeCommitsAfterRelease(){EdgeBackGesture g=gesture();assertTrue(g.begin(998,400,1000,800,40));g.move(970,402);assertTrue(g.claimed());assertTrue(g.finish(920,405));assertFalse(g.tracking());}
    @Test public void interiorSwipeStaysWithApp(){EdgeBackGesture g=gesture();assertFalse(g.begin(970,400,1000,800,40));assertFalse(g.finish(800,400));}
    @Test public void verticalScrollLocksOutBack(){EdgeBackGesture g=gesture();g.begin(999,400,1000,800,40);g.move(996,430);g.move(800,432);assertFalse(g.claimed());assertFalse(g.finish(800,432));}
    @Test public void shortAndReturnedDragsDoNotCommit(){EdgeBackGesture g=gesture();g.begin(999,400,1000,800,40);assertFalse(g.finish(980,400));g.begin(999,400,1000,800,40);g.move(900,400);assertTrue(g.claimed());assertFalse(g.finish(993,400));}
    @Test public void systemOrMultitouchCancellationCannotCommit(){EdgeBackGesture g=gesture();g.begin(999,400,1000,800,40);g.move(900,400);g.cancel();assertFalse(g.finish(800,400));}
    @Test public void diagonalAndOutwardMovesDoNotCommit(){EdgeBackGesture g=gesture();g.begin(999,400,1000,800,40);assertFalse(g.finish(930,460));g.begin(980,400,1000,800,40);g.move(995,400);assertFalse(g.finish(800,400));}
    @Test public void excludesSystemCornersAndUsesCurrentWindowSize(){EdgeBackGesture g=gesture();assertFalse(g.begin(999,20,1000,800,40));assertFalse(g.begin(999,790,1000,800,40));assertTrue(g.begin(1438,900,1440,2304,40));assertTrue(g.finish(1350,900));assertFalse(g.begin(1438,900,2304,1440,40));assertTrue(g.begin(2302,900,2304,1440,40));assertTrue(g.finish(2200,900));}

    @Test public void leftEdgeRequiresOptInAndUsesCurrentWindowBounds(){
        EdgeBackGesture g=gesture();
        assertFalse(g.begin(1,400,1000,800,40));
        assertFalse(g.begin(-1,400,1000,800,40,true));
        assertFalse(g.begin(24,400,1000,800,40,true));
        assertFalse(g.begin(1,39,1000,800,40,true));
        assertFalse(g.begin(1,760,1000,800,40,true));
        assertTrue(g.begin(23,40,1000,800,40,true));
        assertTrue(g.fromLeft());
        g.move(51,41);
        assertTrue(g.claimed());
        assertEquals(.5f,g.progress(),.001f);
        assertTrue(g.finish(79,41));
        assertFalse(g.finish(100,41));
        assertTrue(g.begin(999,400,1000,800,40,true));
        assertFalse(g.fromLeft());
        assertTrue(g.finish(900,400));
    }

    @Test public void leftEdgeRejectsScrollOutwardDiagonalShortAndRetractedSwipes(){
        EdgeBackGesture g=gesture();
        g.begin(2,400,1000,800,40,true);
        g.move(3,425);
        assertFalse(g.finish(110,425));
        g.begin(20,400,1000,800,40,true);
        g.move(3,400);
        assertFalse(g.finish(120,400));
        g.begin(2,400,1000,800,40,true);
        assertFalse(g.finish(80,470));
        g.begin(2,400,1000,800,40,true);
        assertFalse(g.finish(57,400));
        g.begin(2,400,1000,800,40,true);
        g.move(100,400);
        assertFalse(g.finish(10,400));
    }

    @Test public void cancelledLeftGestureCannotCommitOrEnableNextStream(){
        EdgeBackGesture g=gesture();
        g.begin(1,400,1000,800,40,true);
        g.move(90,400);
        assertTrue(g.claimed());
        g.cancel();
        assertFalse(g.finish(100,400));
        assertFalse(g.begin(1,400,1000,800,40,false));
    }
}
