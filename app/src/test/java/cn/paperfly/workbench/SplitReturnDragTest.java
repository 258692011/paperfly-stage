package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class SplitReturnDragTest {
    private final AppTarget a=new AppTarget("a/.Main"),b=new AppTarget("b/.Main"),c=new AppTarget("c/.Main");
    private final WorkspaceCard card=new WorkspaceCard("group",Arrays.asList(a,b,c),a.id)
            .withSplit(Arrays.asList(.2f,.3f,.5f),1);
    private final StageLayout.Bounds area=new StageLayout.Bounds(100,100,1108,1108);
    private final StageLayout.Bounds left=new StageLayout.Bounds(0,100,100,1108);

    private SplitReturnDrag drag(boolean across,StageLayout.Bounds rail){
        return new SplitReturnDrag(card,1,area,across,4,rail,606,18);
    }

    @Test public void continuousDragLocksSourceAcrossTheOtherPane(){
        SplitReturnDrag drag=drag(true,left);
        assertFalse(drag.pick(617,300));
        assertFalse(drag.pick(606,990));
        assertTrue(drag.pick(680,300));
        assertFalse(drag.waitForPick());
        assertTrue(drag.pick(495,300));
        assertEquals(c.id,drag.drop(60,220));
        assertNull(drag.drop(100,220));
        assertNull(drag.drop(50,99));
        assertNull(drag.drop(-1,220));
        assertNull(drag.drop(50,1108));
    }

    @Test public void releasedHoldOnlySelectsAdjacentPanesAndExcludesGap(){
        SplitReturnDrag drag=drag(true,left);
        assertTrue(drag.waitForPick());
        assertTrue(drag.waiting());
        assertFalse(drag.waitForPick());
        assertFalse(drag.pick(150,200));
        assertFalse(drag.pick(606,210));
        assertFalse(drag.pick(88,510));
        assertNull(drag.drop(88,510));
        assertTrue(drag.pick(603,210));
        assertFalse(drag.waiting());
        assertEquals(b.id,drag.drop(50,220));
    }

    @Test public void verticalLayoutAndHorizontalRailsUseTheActualAxis(){
        for(int top:new int[]{0,1110}){
            SplitReturnDrag drag=drag(false,new StageLayout.Bounds(120,top,1000,top+80));
            assertFalse(drag.pick(1050,609));
            assertTrue(drag.pick(300,400));
            assertNull(drag.drop(80,top+20));
            assertEquals(b.id,drag.drop(660,top+20));
        }
    }

    @Test public void noDropWithoutSelectionOrOutsideTheConfiguredRail(){
        SplitReturnDrag drag=drag(true,new StageLayout.Bounds(1108,50,1250,1160));
        assertNull(drag.drop(1120,300));
        assertTrue(drag.pick(470,340));
        assertNull(drag.drop(50,500));
        assertNull(drag.drop(600,650));
        assertEquals(b.id,drag.drop(1120,300));
    }
}
