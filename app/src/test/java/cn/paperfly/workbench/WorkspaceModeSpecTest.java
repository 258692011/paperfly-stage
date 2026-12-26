package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class WorkspaceModeSpecTest {
    @Test public void everyWorkspaceModeHasNonEmptySpecAndClearCapabilityBoundaries() {
        assertEquals(WorkspaceMode.values().length, WorkspaceModeSpec.allSpecs().size());
        WorkspaceModeSpec stage = WorkspaceModeSpec.of(WorkspaceMode.STAGE);
        assertTrue(stage.hasRail);
        assertTrue(stage.railActivityEditable);
        assertTrue(stage.supportsCardCommands);
        assertFalse(stage.usesFloatingControls);
        assertTrue(stage.supportsPortraitAutoHint);
        assertEquals("工作台全屏", stage.fullscreenLabel);

        for (WorkspaceMode mode : Arrays.asList(WorkspaceMode.PARALLEL,
                WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceMode.OPEN_CANVAS,
                WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.PC_DESKTOP)) {
            WorkspaceModeSpec spec = WorkspaceModeSpec.of(mode);
            assertFalse(spec.label.isEmpty());
            assertFalse(spec.shortLabel.isEmpty());
            assertFalse(spec.description.isEmpty());
            assertFalse(spec.hasRail);
            assertFalse(spec.railActivityEditable);
            assertFalse(spec.supportsCardCommands);
            assertTrue(spec.usesFloatingControls);
            assertFalse(spec.supportsPortraitAutoHint);
            assertEquals("沉浸全屏", spec.fullscreenLabel);
        }
        assertEquals(4, WorkspaceModeSpec.of(WorkspaceMode.PARALLEL).maxVisibleWindows);
        assertEquals(0, WorkspaceModeSpec.of(WorkspaceMode.WORKBENCH_WINDOWS).maxVisibleWindows);
        assertEquals("不限窗口", WorkspaceModeSpec.of(WorkspaceMode.WORKBENCH_WINDOWS).capacityBadge);
        assertEquals(3, WorkspaceModeSpec.of(WorkspaceMode.OPEN_CANVAS).maxVisibleWindows);
    }

    @Test public void ribbonAndCanvasHaveTheSameNamesInMenusAndQuickSwitch() {
        WorkspaceModeSpec ribbon = WorkspaceModeSpec.of(WorkspaceMode.WORKBENCH_WINDOWS);
        WorkspaceModeSpec canvas = WorkspaceModeSpec.of(WorkspaceMode.OPEN_CANVAS);
        assertEquals("连排分屏", ribbon.label);
        assertEquals(ribbon.label, ribbon.shortLabel);
        assertEquals("全景屏", canvas.label);
        assertEquals(canvas.label, canvas.shortLabel);
    }

    @Test public void oneStepDescribesTheLauncherAndSideSlots() {
        WorkspaceModeSpec spec = WorkspaceModeSpec.of(WorkspaceMode.ONE_STEP);
        assertEquals("怀旧服", spec.label);
        assertEquals(spec.label, spec.shortLabel);
        assertEquals("经典精工顶栏快启与等比多活窗，支持跨窗暂存与拖拽", spec.description);
        assertEquals("3–5 活窗", spec.capacityBadge);
        assertEquals("沉浸全屏", spec.fullscreenLabel);
        assertTrue(spec.hasRail);
        assertTrue(spec.railActivityEditable);
        assertTrue(spec.supportsCardCommands);
        assertFalse(spec.usesFloatingControls);
        assertTrue(spec.supportsPortraitAutoHint);
        assertEquals(0, spec.maxVisibleWindows);
        assertTrue(spec.implemented);
        assertTrue(spec.mode.isOneStep());
        assertFalse(WorkspaceMode.STAGE.isOneStep());
        assertFalse(WorkspaceMode.PARALLEL.isOneStep());
    }

    @Test public void implementedModesKeepTheirPickerOrder() {
        List<WorkspaceModeSpec> available = WorkspaceModeSpec.availableSpecs();
        assertEquals(7, available.size());
        assertEquals(WorkspaceMode.STAGE, available.get(0).mode);
        assertEquals(WorkspaceMode.PARALLEL, available.get(1).mode);
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS, available.get(2).mode);
        assertEquals(WorkspaceMode.OPEN_CANVAS, available.get(3).mode);
        assertEquals(WorkspaceMode.ONE_STEP, available.get(6).mode);

        WorkspaceModeSpec spatial = available.get(5);
        assertEquals(WorkspaceMode.SPATIAL_CANVAS, spatial.mode);
        assertEquals("无限屏", spatial.label);
        assertEquals(spatial.label, spatial.shortLabel);
        assertTrue(spatial.usesFloatingControls);
        assertFalse(spatial.requiresAllDisplaysActive());
        assertEquals(0, spatial.maxVisibleWindows);
        WorkspaceModeSpec desktop = available.get(4);
        assertEquals(WorkspaceMode.PC_DESKTOP, desktop.mode);
        assertEquals("PC 多窗口", desktop.label);
        assertFalse(desktop.requiresAllDisplaysActive());
        assertEquals(0, desktop.maxVisibleWindows);
        assertTrue(WorkspaceModeSpec.isAvailable(WorkspaceMode.STAGE));
        assertTrue(WorkspaceModeSpec.isAvailable(WorkspaceMode.PARALLEL));
        assertTrue(WorkspaceModeSpec.isAvailable(WorkspaceMode.WORKBENCH_WINDOWS));
        assertTrue(WorkspaceModeSpec.isAvailable(WorkspaceMode.OPEN_CANVAS));
        assertTrue(WorkspaceModeSpec.isAvailable(WorkspaceMode.ONE_STEP));

        assertEquals(WorkspaceMode.STAGE, WorkspaceModeSpec.resolveAvailable(null));
        assertEquals(WorkspaceMode.STAGE, WorkspaceModeSpec.resolveAvailable(WorkspaceMode.STAGE));
        assertEquals(WorkspaceMode.PARALLEL, WorkspaceModeSpec.resolveAvailable(WorkspaceMode.PARALLEL));
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceModeSpec.resolveAvailable(WorkspaceMode.WORKBENCH_WINDOWS));
        assertEquals(WorkspaceMode.OPEN_CANVAS, WorkspaceModeSpec.resolveAvailable(WorkspaceMode.OPEN_CANVAS));
        assertEquals(WorkspaceMode.ONE_STEP, WorkspaceModeSpec.resolveAvailable(WorkspaceMode.ONE_STEP));
    }

    @Test public void nextAvailableCyclesAcrossImplementedModes() {
        assertEquals(WorkspaceMode.PARALLEL, WorkspaceModeSpec.nextAvailable(WorkspaceMode.STAGE));
        assertEquals(WorkspaceMode.WORKBENCH_WINDOWS, WorkspaceModeSpec.nextAvailable(WorkspaceMode.PARALLEL));
        assertEquals(WorkspaceMode.OPEN_CANVAS, WorkspaceModeSpec.nextAvailable(WorkspaceMode.WORKBENCH_WINDOWS));
        assertEquals(WorkspaceMode.PC_DESKTOP, WorkspaceModeSpec.nextAvailable(WorkspaceMode.OPEN_CANVAS));
        assertEquals(WorkspaceMode.SPATIAL_CANVAS, WorkspaceModeSpec.nextAvailable(WorkspaceMode.PC_DESKTOP));
        assertEquals(WorkspaceMode.ONE_STEP, WorkspaceModeSpec.nextAvailable(WorkspaceMode.SPATIAL_CANVAS));
        assertEquals(WorkspaceMode.STAGE, WorkspaceModeSpec.nextAvailable(WorkspaceMode.ONE_STEP));
    }

    @Test public void quickSwitchSummaryKeepsCustomOrderWithCurrentLabels() {
        assertEquals("怀旧服 → 无限屏 → PC 多窗口", WorkspaceModeSpec.formatQuickSwitchChain(
                Arrays.asList(WorkspaceMode.ONE_STEP, WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.PC_DESKTOP)));
    }
}
