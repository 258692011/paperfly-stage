package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceOptions;
import cn.paperfly.workbench.model.WorkspaceOptions.DockDisplayMode;
import org.junit.Test;
import static org.junit.Assert.*;

public final class DockMenuPresentationTest {
    @Test public void labelsStayStableInBothStates(){
        DockMenuPresentation shown=new DockMenuPresentation(WorkspaceOptions.DEFAULT.visible(true).autoHide(true));
        DockMenuPresentation hidden=new DockMenuPresentation(WorkspaceOptions.DEFAULT.visible(false).autoHide(false));
        assertEquals("显示 Dock",shown.dockVisible.label);
        assertEquals("显示 Dock",hidden.dockVisible.label);
        assertEquals("跟随胶囊",shown.dockAutoHide.label);
        assertEquals("跟随胶囊",hidden.dockAutoHide.label);
    }
    @Test public void checkedStateDirectlyReflectsPreferences(){
        DockMenuPresentation presentation=new DockMenuPresentation(WorkspaceOptions.DEFAULT.visible(false).autoHide(true));
        assertFalse(presentation.dockVisible.checked);
        assertTrue(presentation.dockAutoHide.checked);
        assertEquals(DockDisplayMode.OFF,presentation.mode);
        DockMenuPresentation opposite=new DockMenuPresentation(WorkspaceOptions.DEFAULT.visible(true).autoHide(false));
        assertTrue(opposite.dockVisible.checked);
        assertFalse(opposite.dockAutoHide.checked);
        assertEquals(DockDisplayMode.ALWAYS,opposite.mode);
    }
    @Test public void selectModeMapsAllThreeModesAndPreservesOtherPreferences(){
        WorkspaceOptions original=WorkspaceOptions.DEFAULT.pin("a/.Main",true).remember("b/.Main").minimized("window-1",true);
        WorkspaceOptions follow=new DockMenuPresentation(original).selectMode(DockDisplayMode.FOLLOW_CAPSULE);
        assertEquals(DockDisplayMode.FOLLOW_CAPSULE,follow.dockDisplayMode());
        assertTrue(follow.dockVisible);
        assertTrue(follow.dockAutoHide);
        assertEquals(original.pinnedApps,follow.pinnedApps);
        assertEquals(original.recentApps,follow.recentApps);
        assertEquals(original.minimizedWindows,follow.minimizedWindows);

        WorkspaceOptions off=new DockMenuPresentation(follow).selectMode(DockDisplayMode.OFF);
        assertEquals(DockDisplayMode.OFF,off.dockDisplayMode());
        assertFalse(off.dockVisible);
        assertFalse(off.dockAutoHide);

        WorkspaceOptions always=new DockMenuPresentation(off).selectMode(DockDisplayMode.ALWAYS);
        assertEquals(DockDisplayMode.ALWAYS,always.dockDisplayMode());
        assertTrue(always.dockVisible);
        assertFalse(always.dockAutoHide);

        assertTrue(DockMenuPresentation.detailFor(DockDisplayMode.FOLLOW_CAPSULE,true,false).contains("侧边细条"));
        assertTrue(DockMenuPresentation.detailFor(DockDisplayMode.FOLLOW_CAPSULE,false,true).contains("半透明常驻"));
        assertTrue(DockMenuPresentation.detailFor(DockDisplayMode.FOLLOW_CAPSULE,false,false).contains("侧栏"));
    }
    @Test public void visibilityToggleFlipsOnceWithoutMutatingOtherPreferences(){
        WorkspaceOptions original=WorkspaceOptions.DEFAULT.pin("a/.Main",true).remember("b/.Main").minimized("window-1",true).visible(true).autoHide(true);
        DockMenuPresentation presentation=new DockMenuPresentation(original);
        WorkspaceOptions changed=presentation.toggleDockVisible();
        assertFalse(changed.dockVisible);
        assertTrue(original.dockVisible);
        assertTrue(changed.dockAutoHide);
        assertEquals(original.pinnedApps,changed.pinnedApps);
        assertEquals(original.recentApps,changed.recentApps);
        assertEquals(original.minimizedWindows,changed.minimizedWindows);
    }
    @Test public void autoHideToggleFlipsOnceWithoutMutatingOtherPreferences(){
        WorkspaceOptions original=WorkspaceOptions.DEFAULT.pin("a/.Main",true).remember("b/.Main").minimized("window-1",true).visible(false).autoHide(false);
        DockMenuPresentation presentation=new DockMenuPresentation(original);
        WorkspaceOptions changed=presentation.toggleDockAutoHide();
        assertTrue(changed.dockAutoHide);
        assertFalse(original.dockAutoHide);
        assertFalse(changed.dockVisible);
        assertEquals(original.pinnedApps,changed.pinnedApps);
        assertEquals(original.recentApps,changed.recentApps);
        assertEquals(original.minimizedWindows,changed.minimizedWindows);
    }
}
