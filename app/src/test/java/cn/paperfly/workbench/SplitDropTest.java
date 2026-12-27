package cn.paperfly.workbench;

import cn.paperfly.workbench.data.WorkspaceCodec;
import cn.paperfly.workbench.model.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SplitDropTest {
    private final AppTarget a = new AppTarget("a/.Main"), b = new AppTarget("b/.Main");
    private final AppTarget c = new AppTarget("a/.Main", 999), d = new AppTarget("d/.Main");
    private final WorkspaceCard main = new WorkspaceCard("main", List.of(a,b), b.id, .7f, 1);
    private final WorkspaceCard side = new WorkspaceCard("side", List.of(c,d), c.id, .35f, 2);
    private final WorkspaceDefinition saved = new WorkspaceDefinition("saved","Saved",List.of(main,side),WorkspaceStyle.DEFAULT);
    private final WorkspaceDraft draft = new WorkspaceDraft(saved.named("current","Current"));
    private final CardSession session = new CardSession();
    private final StageLayout.Bounds area = new StageLayout.Bounds(300,50,1310,860);
    private final StageLayout.SplitArea across = new StageLayout.SplitArea(area,true,10,10);

    public SplitDropTest() {
        session.bind(draft);
        session.add(1,a);session.add(2,b);session.add(3,c);session.add(4,d);
    }

    @Test public void useTheVisibleMainPaneCenterAndTheActualSplitAxis() {
        WorkspaceCard single = WorkspaceCard.single("single",a);
        SplitDrop row = new SplitDrop(single,single.weights,null,across);
        assertEquals("放在左侧",row.at(804,800).label());
        assertEquals("放在右侧",row.at(805,70).label());
        assertSame(row.at(804,800),row.at(320,70));
        assertEquals(800,row.at(804,800).bounds().right,.001);
        assertEquals(810,row.at(805,70).bounds().left,.001);
        StageLayout portrait = new StageLayout(1200,2000,2,true,2,WorkspaceStyle.DEFAULT);
        StageLayout landscape = new StageLayout(2000,1200,2,true,2,WorkspaceStyle.DEFAULT);
        assertTrue(landscape.splitArea(area,0).horizontal());
        assertFalse(landscape.splitArea(area,2).horizontal());
        assertTrue(portrait.splitArea(area,1).horizontal());
        StageLayout.SplitArea down = portrait.splitArea(area,0);
        assertFalse(down.horizontal());
        SplitDrop column = new SplitDrop(single,single.weights,null,down);
        assertEquals("放在上方",column.at(1200,454).label());
        assertEquals("放在下方",column.at(310,455).label());
        assertEquals(455+down.gap()/2,column.at(310,455).bounds().top,.001);
    }

    @Test public void railEdgesStayAvailableBesideMiddleInsertion() {
        SplitDrop row = new SplitDrop(main,main.weights,side,across);
        assertSame(row.at(1005,455),row.middleAt(1005,455));
        assertNull(row.middleAt(1005,100));
        assertNull(row.middleAt(1005,810));
        assertNull(row.middleAt(340,455));
        assertNull(row.middleAt(1260,455));
        SplitDrop column = new SplitDrop(side,side.weights,main,new StageLayout.SplitArea(area,false,10,10));
        assertSame(column.at(805,335),column.middleAt(805,335));
        assertNull(column.middleAt(340,335));
        assertNull(column.middleAt(1260,335));
        WorkspaceCard single = WorkspaceCard.single("one",a);
        assertNull(new SplitDrop(single,single.weights,side,across).middleAt(805,455));
    }

    @Test public void draggingOneAppAcrossDiagonalsChangesBothCueAndDivider() {
        WorkspaceCard one = WorkspaceCard.single("one", a);
        WorkspaceCard other = WorkspaceCard.single("other", c);
        SplitDrop plan = new SplitDrop(one, one.weights, other, new StageLayout.SplitArea(area, true, 10, 6));
        SplitDrop.Slot left = plan.railAt(320, 455), top = plan.railAt(805, 70);
        SplitDrop.Slot right = plan.railAt(1290, 455), bottom = plan.railAt(805, 840);
        assertSame(left, plan.railAt(500, 450));
        assertEquals("左右分屏 · 放在左侧", left.railLabel());
        assertEquals("上下分屏 · 放在上方", top.railLabel());
        assertEquals("左右分屏 · 放在右侧", right.railLabel());
        assertEquals("上下分屏 · 放在下方", bottom.railLabel());
        assertEquals(800, left.bounds().right, .001);
        assertEquals(810, right.bounds().left, .001);
        assertEquals(452, top.bounds().bottom, .001);
        assertEquals(458, bottom.bounds().top, .001);
        float[] divider = new float[1];
        for (SplitDrop.Slot slot : List.of(left, top, right, bottom)) {
            plan.railDividers(slot, divider);
            assertEquals(slot.side().before ? 0 : 1, slot.index());
            assertEquals(slot.side().axis == 1, slot.horizontal());
            assertEquals(slot.horizontal() ? 805 : 455, divider[0], .001);
        }
    }

    @Test public void slightOffsetWhenCrossingCenterDoesNotFlashTheOtherAxis() {
        WorkspaceCard one = WorkspaceCard.single("one", a);
        SplitDrop plan = new SplitDrop(one, one.weights, side, across);
        assertEquals(RailSplitDrop.LEFT, plan.railAt(330, 455).side());
        assertEquals(RailSplitDrop.LEFT, plan.railAt(800, 470).side());
        assertEquals(RailSplitDrop.RIGHT, plan.railAt(809, 470).side());
        assertEquals(RailSplitDrop.BOTTOM, plan.railAt(809, 530).side());
        assertEquals(RailSplitDrop.BOTTOM, plan.railAt(785, 460).side());
        assertEquals(RailSplitDrop.TOP, plan.railAt(785, 450).side());
        assertEquals(RailSplitDrop.LEFT, plan.railAt(710, 450).side());
    }

    @Test public void railGuidesMatchFinalUnequalPanesAtAllEdgesAndBetweenWindows() {
        StageLayout.SplitArea split = new StageLayout.SplitArea(area, true, 10, 6);
        SplitDrop plan = new SplitDrop(main, List.of(.2f,.8f), side, split);
        SplitDrop.Slot middle = plan.railAt(620, 455);
        assertNull(middle.side());
        assertEquals("左右分屏 · 插入中间", middle.railLabel());
        float[] positions = new float[3];
        for (SplitDrop.Slot slot : List.of(plan.railAt(305,455), plan.railAt(1300,455),
                plan.railAt(805,60), plan.railAt(805,850), middle)) {
            plan.railDividers(slot, positions);
            CardSession merged = new CardSession();
            merged.bind(new WorkspaceDraft(saved));
            merged.add(1,a); merged.add(2,b); merged.add(3,c); merged.add(4,d);
            if (slot.side() == null) merged.mergeIntoPrimary(3, slot.index());
            else merged.mergeIntoPrimary(3, slot.side());
            WorkspaceCard result = merged.card(1);
            assertEquals(slot.index(), result.apps.indexOf(c));
            assertEquals(slot.horizontal(), result.axis == 1);
            float gap = slot.horizontal() ? split.gapX() : split.gapY();
            for (int i = 0; i < positions.length; i++) {
                assertEquals(PaneLayout.divider(area, result.weights, i, slot.horizontal(), gap), positions[i], .001);
            }
        }
    }

    @Test public void middleInsertionKeepsVerticalAxisEvenWhenPointerIsCloserToLeft() {
        SplitDrop plan = new SplitDrop(side, side.weights, main, new StageLayout.SplitArea(area, false, 10, 6));
        assertEquals(RailSplitDrop.LEFT, RailSplitDrop.at(area, 530, 455));
        SplitDrop.Slot slot = plan.railAt(530, 455);
        assertFalse(slot.horizontal());
        assertNull(slot.side());
        assertEquals("上下分屏 · 插入中间", slot.railLabel());
        assertEquals(1, slot.index());
    }

    @Test public void wholeCardInsertsAtDividerAndPreviewSpansBothNewPanes() throws Exception {
        SplitDrop plan = new SplitDrop(main,main.weights,side,across);
        assertEquals(0,plan.at(649,100).index());
        SplitDrop.Slot middle = plan.at(1005,100);
        assertEquals("插入此处",middle.label());
        assertEquals(1,middle.index());
        assertEquals(2,plan.at(1161,100).index());
        session.mergeIntoPrimary(3,middle.index());
        WorkspaceCard merged = session.card(2);
        assertEquals(List.of(a,c,d,b),merged.apps);
        assertEquals(2,session.primary());
        assertEquals("main",merged.id);
        assertEquals(1,merged.axis);
        assertEquals(.175f,merged.weights.get(1),.0001f);
        assertEquals(.325f,merged.weights.get(2),.0001f);
        assertEquals(PaneLayout.member(area,1,merged.weights,1,10).left,middle.bounds().left,.001);
        assertEquals(PaneLayout.member(area,2,merged.weights,1,10).right,middle.bounds().right,.001);

        assertTrue(session.swapPrimarySplitMembers(1,2));
        assertEquals(List.of(a,d,c,b),session.card(2).apps);
        assertEquals(merged.paneWeights,session.card(2).paneWeights);
        assertEquals(2,session.primary());
        WorkspaceCodec codec = new WorkspaceCodec();
        WorkspaceLibrary reopened = codec.decode(codec.encode(new WorkspaceLibrary(draft.snapshot(),List.of(saved))));
        assertEquals(session.card(2).apps,reopened.current.cards.get(0).apps);
        assertEquals(merged.paneWeights,reopened.current.cards.get(0).paneWeights);
        assertEquals(b.id,reopened.current.cards.get(0).focusedWindowId);
        assertEquals(List.of(a,b),reopened.saved.get(0).cards.get(0).apps);
        assertEquals(List.of(c,d),reopened.saved.get(0).cards.get(1).apps);
    }

    @Test public void losingAnotherRailMemberDuringDragInvalidatesTheWholeCardPreview() {
        SplitDrop plan = new SplitDrop(main,main.weights,side,across);
        assertTrue(plan.matchesRailCards(session.card(3),session.card(2)));
        assertFalse(plan.matchesRailCards(side,main.withSplit(.6f,1)));
        session.remove(4);
        assertEquals(side.id,session.card(3).id);
        assertEquals(List.of(c),session.card(3).apps);
        assertFalse(plan.matchesRailCards(session.card(3),session.card(2)));
        assertEquals(2,session.size());
    }

    @Test public void dockMovesOnlyOneMemberAndUsesTemporarySizesOnlyForHitTesting() {
        SplitDrop plan = new SplitDrop(main,List.of(.2f,.8f),null,across);
        SplitDrop.Slot slot = plan.at(510,450);
        assertEquals(1,slot.index());
        session.moveMember(3,2,slot.index());
        WorkspaceCard joined = session.card(2);
        assertEquals(List.of(a,c,b),joined.apps);
        assertEquals(3,session.primary());
        assertEquals(List.of(d),session.card(4).apps);
        assertEquals(d.id,session.card(4).focusedWindowId);
        assertEquals(.7f*2/3,joined.weights.get(0),.0001f);
        assertEquals(1f/3,joined.weights.get(1),.0001f);
        StageLayout.Bounds pane = PaneLayout.member(area,1,joined.weights,1,10);
        assertEquals(pane.left,slot.bounds().left,.001);
        assertEquals(pane.right,slot.bounds().right,.001);
    }

    @Test public void staleInsertionIsIgnoredAndBothOuterEdgesWork() {
        WorkspaceDefinition before = draft.snapshot();
        session.mergeIntoPrimary(3,3);
        session.moveMember(3,1,3);
        assertSame(before,draft.snapshot());
        session.moveMember(3,1,0);
        assertEquals(List.of(c,a,b),session.card(1).apps);
        session.mergeIntoPrimary(4,3);
        assertEquals(List.of(c,a,b,d),session.card(1).apps);
    }
}
