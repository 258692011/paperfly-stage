package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.Arrays;
import static org.junit.Assert.*;
import org.junit.Test;

public class SplitEmphasisTest {
    @Test public void resizingIsTemporaryAndRemovalInvalidatesReturn() {
        AppTarget a=new AppTarget("a/.A"), b=new AppTarget("b/.B"), c=new AppTarget("c/.C");
        WorkspaceCard group = new WorkspaceCard("group",Arrays.asList(a,b,c),a.id,.4f,1);
        SplitEmphasis temp = new SplitEmphasis(group,1);
        assertEquals(.4f,group.weights.get(0),.0001f);
        assertEquals(.73f,temp.enlarged.weights.get(1),.0001f);
        assertEquals(4f/3,temp.enlarged.weights.get(0)/temp.enlarged.weights.get(2),.0001f);
        assertEquals(a.id,temp.returnFocus);
        assertTrue(temp.applies(group.withFocus(b.id)));
        assertFalse(temp.applies(group.withApps(Arrays.asList(a,b),a.id)));
        assertFalse(temp.applies(group.withSplit(.3f,1)));
    }

    @Test public void directedExchangeKeepsZoomAndRestoresFocusByPosition() {
        AppTarget a=new AppTarget("a/.A"), b=new AppTarget("b/.B"), c=new AppTarget("c/.C");
        WorkspaceCard group = new WorkspaceCard("group",Arrays.asList(a,b),a.id,.4f,1);
        SplitEmphasis temp = new SplitEmphasis(group,1);
        WorkspaceCard replaced = new WorkspaceCard("group",Arrays.asList(c,b),c.id,.4f,1);
        SplitEmphasis remapped = temp.afterExchange(replaced);
        assertTrue(remapped.applies(replaced));
        assertEquals(temp.enlarged.weights,remapped.enlarged.weights);
        assertEquals(c.id,remapped.returnFocus);
        assertEquals(replaced.apps,remapped.enlarged.apps);
        assertEquals(b.id,new SplitEmphasis(group.withFocus(b.id),1).afterExchange(replaced).returnFocus);
    }
}
