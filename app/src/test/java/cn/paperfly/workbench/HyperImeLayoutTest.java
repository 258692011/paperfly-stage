package cn.paperfly.workbench;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class HyperImeLayoutTest {
    private static final float D = 3.25f;

    private static HyperRibbonSession pair() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a","b"), false);
        return session;
    }

    @Test public void distinguishesBottomInsetsFromFloatingAndMissingFrames() {
        assertEquals(1551f/2554f, HyperImeLayout.insetTop(0,2554,1551,2554), .001f);
        assertEquals(.5f, HyperImeLayout.insetTop(40,140,90,140), 0f);
        assertEquals(1f, HyperImeLayout.insetTop(0,1104,1104,1104), 0f);
        assertEquals(1f, HyperImeLayout.insetTop(0,1104,10,900), 0f);
        assertEquals(1f, HyperImeLayout.insetTop(0,1104,1130,1250), 0f);
        assertEquals(0f, HyperImeLayout.insetTop(40,1104,0,1104), 0f);
        assertEquals(1f, HyperImeLayout.insetTop(0,0,0,0), 0f);
    }

    @Test public void stableCanvasGuardsLocalKeysEvenWhenExpansionIsDisabled() {
        HyperImeLayout.LocalIme stable = HyperImeLayout.localIme(1920,true,true);
        assertEquals(HyperImeLayout.LocalIme.STABLE,stable);
        assertEquals(HyperImeLayout.LocalIme.EXPANDABLE,HyperImeLayout.localIme(0,true,true));
        assertEquals(1f,HyperImeLayout.localIme(1920,false,true).touchTop(.75f),0f);
        assertEquals(1f,HyperImeLayout.localIme(1920,true,false).touchTop(.75f),0f);
        HyperRibbonSession.LayoutSnapshot v = phone();
        assertEquals(HyperImeLayout.Touch.GUARD,
                HyperImeLayout.touch(v,"b",stable.touchTop(.75f),Float.POSITIVE_INFINITY,25,1900));
    }

    @Test public void hostImeUsesSceneBottomIncludingMarginAndIgnoringDock() {
        HyperRibbonSession.LayoutSnapshot v = phone();
        float top = HyperImeLayout.hostTop(2400,36,836);
        assertEquals(1600f,top,0f);
        for (float x : new float[]{25,1055}) {
            assertEquals(HyperImeLayout.Touch.NORMAL,HyperImeLayout.touch(v,"b",1f,top,x,1599));
            assertEquals(HyperImeLayout.Touch.GUARD,HyperImeLayout.touch(v,"b",1f,top,x,1600));
            assertEquals(HyperImeLayout.Touch.GUARD,HyperImeLayout.touch(v,"b",.8f,top,x,1600));
            assertEquals(HyperImeLayout.Touch.GUARD,HyperImeLayout.touch(v,"b",.5f,top,x,1500));
            assertEquals(HyperImeLayout.Touch.NORMAL,
                    HyperImeLayout.touch(v,"b",1f,HyperImeLayout.hostTop(2400,36,0),x,1900));
        }
        assertEquals(HyperImeLayout.Touch.KEYBOARD,
                HyperImeLayout.touch(v,"b",0f,top,v.boundsOf("b").right-1,1600));
    }

    private HyperRibbonSession.LayoutSnapshot phone() {
        HyperRibbonSession s = new HyperRibbonSession();
        s.sync(Arrays.asList("a","b","c"),false,true);
        s.focus("b");
        s.scrollToReveal("b",1080,2340,2.675f,true);
        return s.layout(1080,2340,2.675f,true);
    }

    @Test public void phoneTypingKeepsEdgeKeysAndGuardsOnlyTheExposedNeighbourBelowImeTop() {
        HyperRibbonSession.LayoutSnapshot v=phone();
        StageLayout.Bounds pane=v.boundsOf("b");
        for (float x : new float[]{pane.left+1,pane.right-1})
            assertEquals(HyperImeLayout.Touch.KEYBOARD,HyperImeLayout.touch(v,"b",.75f,Float.POSITIVE_INFINITY,x,1900));
        for (float x : new float[]{25,1055}) {
            assertEquals(HyperImeLayout.Touch.GUARD,HyperImeLayout.touch(v,"b",.75f,Float.POSITIVE_INFINITY,x,1900));
            assertEquals(HyperImeLayout.Touch.NORMAL,HyperImeLayout.touch(v,"b",.75f,Float.POSITIVE_INFINITY,x,1600));
            assertEquals(HyperImeLayout.Touch.NORMAL,HyperImeLayout.touch(v,"b",1f,Float.POSITIVE_INFINITY,x,1900));
            assertEquals(HyperImeLayout.Touch.NORMAL,HyperImeLayout.touch(v,"b",0f,Float.POSITIVE_INFINITY,x,1900));
            assertEquals(HyperImeLayout.Touch.NORMAL,HyperImeLayout.touch(v,"a",.75f,Float.POSITIVE_INFINITY,x,1900));
            assertEquals(HyperImeLayout.Touch.NORMAL,HyperImeLayout.touch(v,"missing",.75f,Float.POSITIVE_INFINITY,x,1900));
        }
        assertEquals(HyperImeLayout.Touch.NORMAL,
                HyperImeLayout.touch(pair().layout(1920,1200,1.5f,false),"a",.5f,Float.POSITIVE_INFINITY,960,900));
    }

    @Test public void beforeImeReportPhoneSeamDoesNotCoverInsideEdgesAwayFromGrip() {
        HyperRibbonSession session = new HyperRibbonSession();
        session.sync(Arrays.asList("a", "b"), false, true);
        HyperRibbonSession.LayoutSnapshot phone = session.layout(1080, 2340, 2.675f, true);
        assertEquals(phone.gapPx / 2, phone.dividerHitRadius(false, true), .01f);
        assertEquals(24 * phone.density, phone.dividerHitRadius(true, true), .01f);
        assertEquals(20 * phone.density, phone.dividerHitRadius(false, false), .01f);
        HyperRibbonSession.LayoutSnapshot tablet = pair().layout(1920, 1200, 1.5f, false);
        assertEquals(30f, tablet.dividerHitRadius(false, true), .01f);
    }

    @Test public void onlyOffersTypingSpaceInRevealedPanesThatBenefit() {
        assertTrue(HyperImeLayout.offer(new StageLayout.Bounds(0,0,624,2554),1280,D,.61f));
        StageLayout.Bounds landscape = new StageLayout.Bounds(1326,0,2620,1104);
        assertTrue(HyperImeLayout.offer(landscape,2620,D,1f));
        assertFalse(HyperImeLayout.offer(landscape,2620,D,.6f));
        assertFalse(HyperImeLayout.offer(new StageLayout.Bounds(-240,0,300,800),1200,D,1f));
        assertFalse(HyperImeLayout.offer(new StageLayout.Bounds(0,0,1080,2240),1080,D,1f));
        assertFalse(HyperImeLayout.offer(null,1080,D,1f));
    }

    @Test public void handleMovesToClearSideOrAboveKeyboardAndKeepsCustomHeight() {
        assertEquals(860,HyperImeLayout.handleLeft(39,39,860,380,0,824),0f);
        assertEquals(39,HyperImeLayout.handleLeft(860,39,860,380,456,1280),0f);
        assertEquals(39,HyperImeLayout.handleLeft(39,39,860,380,0,1280),0f);
        assertEquals(1240,HyperImeLayout.handleTop(2420,40,130,39,380,0,1280,1550,180),0f);
        assertEquals(310,HyperImeLayout.handleTop(310,40,130,39,380,0,1280,1550,180),0f);
        assertEquals(40,HyperImeLayout.handleTop(2420,40,130,39,380,0,1280,200,180),0f);
        assertEquals(2420,HyperImeLayout.handleTop(2420,40,130,860,380,0,824,1550,180),0f);
        assertEquals(2420,HyperImeLayout.handleTop(2420,40,130,39,380,0,0,0,180),0f);
    }

    @Test public void portraitExpansionMovesOnlyTheNeighbourAndRestoresBothSides() {
        for (String target : Arrays.asList("a","b")) {
            HyperRibbonSession s=pair();
            s.focus(target);
            String other=target.equals("a")?"b":"a";
            HyperRibbonSession.LayoutSnapshot start=s.layout(1280,2554,D,false);
            float startTargetW=start.boundsOf(target).width();
            float startOtherW=start.boundsOf(other).width();
            assertTrue(s.expandForInput(start,target,277));
            assertFalse(s.expandForInput(start,target,277));
            HyperRibbonSession.LayoutSnapshot wide=s.layout(1280,2554,D,false);
            assertEquals(824,wide.boundsOf(target).width(),0f);
            assertEquals(startOtherW,wide.boundsOf(other).width(),0f);
            assertEquals(start.boundsOf("b").left-start.boundsOf("a").right,
                    wide.boundsOf("b").left-wide.boundsOf("a").right,0f);
            assertTrue(wide.isOnScreen(other));
            assertTrue(wide.handles.isEmpty());
            assertEquals(.5f,s.widthFraction(target),0f);
            assertNull(s.inputExpansion(other,1280,2554));
            assertEquals(277,HyperImeLayout.keepDensity(s.inputExpansion(target,1280,2554),
                    CanvasSize.nativeDisplay(824,2554,366)).density);
            assertTrue(s.restore(1280,2554,D,false));
            assertEquals(startTargetW,s.layout(1280,2554,D,false).boundsOf(target).width(),0f);
            assertFalse(s.expandedForInput());
        }
    }

    @Test public void compactLandscapeAvoidsScreenClassJumpWithoutChangingPixelDimensions() {
        CanvasSize original=CanvasSize.nativeDisplay(1294,1104,464);
        CanvasSize prepared=HyperImeLayout.prepareLandscape(original,2772,1280,520);
        assertTrue(prepared.matches(1294,1104,431,false));
        assertSame(original,HyperImeLayout.prepareLandscape(original,2772,1280,320));
        assertSame(original,HyperImeLayout.prepareLandscape(original,1280,2772,520));
        CanvasSize tooNarrow=CanvasSize.nativeDisplay(1150,1104,464);
        assertSame(tooNarrow,HyperImeLayout.prepareLandscape(tooNarrow,2772,1280,520));
        HyperRibbonSession s=pair();
        assertTrue(s.expandForInput(s.layout(2620,1104,D,false),"b",431));
        assertEquals(1766,s.layout(2620,1104,D,false).boundsOf("b").width(),0f);
        assertEquals(431,HyperImeLayout.keepDensity(s.inputExpansion("b",2620,1104),
                CanvasSize.nativeDisplay(1766,1104,464)).density);
        assertFalse(s.restoreInputIfResized(2620,1104,D,false));
        assertTrue(s.restoreInputIfResized(1280,2554,D,false));
        assertFalse(s.enlarged());
        assertEquals(pair().layout(1280,2554,D,false).boundsOf("a").width(),
                s.layout(1280,2554,D,false).boundsOf("a").width(),0f);
    }

    @Test public void returningFromWideWindowPreparesTheStabilizedSplitForTyping() {
        CanvasSize split=CanvasSize.nativeDisplay(1294,1104,464);
        CanvasSize stabilized=ViewportPlanner.stabilizeDensity(split,464,false,false,2772,1280,520);
        CanvasSize ready=HyperImeLayout.prepareLandscape(stabilized,2772,1280,520);
        assertTrue(ready.matches(1294,1104,431,false));
        CanvasSize expanded=ViewportPlanner.stabilizeDensity(CanvasSize.nativeDisplay(1766,1104,464),
                ready.density,false,false,2772,1280,520);
        assertEquals(ready.density,expanded.density);
        assertTrue(ready.width*160/ready.density>=470);
        assertTrue(expanded.width*160/expanded.density>=470);
    }

    @Test public void staleFocusOrMembershipNeverExpandsTheWrongApp() {
        HyperRibbonSession s=pair();
        HyperRibbonSession.LayoutSnapshot before=s.layout(1280,2554,D,false);
        assertFalse(s.expandForInput(before,"a",277));
        assertFalse(s.expandForInput(before,null,277));
        s.setWindowWidth("b",1f/3f);
        assertFalse(s.expandForInput(before,"b",277));
        assertTrue(s.expandForInput(s.layout(1280,2554,D,false),"b",185));
        s.sync(Arrays.asList("a","b","c"),false);
        assertFalse(s.enlarged());
        s.sync(Collections.singletonList("a"),false);
        assertTrue(s.expandForInput(s.layout(1280,2554,D,false),"a",277));
        s.sync(Collections.singletonList("a"),false);
        assertTrue(s.expandedForInput());
        s.sync(Collections.emptyList(),false);
        assertFalse(s.expandedForInput());
    }

    @Test public void threePaneScrollAndOriginalWidthsSurviveAnInputSession() {
        HyperRibbonSession s=new HyperRibbonSession();
        s.sync(Arrays.asList("a","b","c"),false);
        s.setWindowWidth("a",.54f);
        s.focus("b");
        s.scrollToReveal("b",1280,2554,D,false);
        HyperRibbonSession.LayoutSnapshot start=s.layout(1280,2554,D,false);
        assertTrue(s.expandForInput(start,"b",277));
        assertTrue(s.layout(1280,2554,D,false).boundsOf("b").width()>start.boundsOf("b").width());
        assertTrue(s.restore(1280,2554,D,false));
        HyperRibbonSession.LayoutSnapshot restored=s.layout(1280,2554,D,false);
        assertEquals(start.scrollX,restored.scrollX,.01f);
        assertEquals(start.boundsOf("a").width(),restored.boundsOf("a").width(),.01f);
    }
}
