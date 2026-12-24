package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceMode;

/**
 * Pure-Java single source of truth for exposed Stage chrome visibility, global anchor ownership,
 * restore-pill visibility, overlay collision avoidance, and edge exclusion bounds.
 */
final class StageChromePolicy {
    enum GlobalControl {
        /** Unified customizable capsule parked in the open space above the left/right Stage rail (normal & fullscreen). */
        STAGE_BAR,
        /** Same customizable capsule collapsed to a slim edge bar when no rail space exists (hidden/horizontal rail or tiled/spatial modes). */
        FLOATING_HUB,
        /** Dedicated OneStep top header strip. */
        ONE_STEP_HEADER,
        /** Chrome suppressed before scene layout settles. */
        NONE
    }

    /** Edge slim-bar gesture exclusion height cap, well within Android's 200dp per-edge budget. */
    static final int EDGE_EXCLUSION_HEIGHT_DP = 68;
    static final int EDGE_EXCLUSION_WIDTH_DP = 28;
    static final float POWER_COLLISION_GAP_DP = 10f;

    private StageChromePolicy() {}

    static GlobalControl globalControl(WorkspaceMode mode, boolean fullscreen,
                                       boolean horizontalRail, boolean railHidden,
                                       boolean chromeReady) {
        if (!chromeReady) return GlobalControl.NONE;
        WorkspaceMode resolved = WorkspaceModeSpec.resolveAvailable(mode);
        if (resolved == WorkspaceMode.PC_DESKTOP) return GlobalControl.NONE;
        if (resolved == WorkspaceMode.ONE_STEP) return GlobalControl.ONE_STEP_HEADER;
        if (resolved == WorkspaceMode.STAGE && !horizontalRail && !railHidden) {
            return GlobalControl.STAGE_BAR;
        }
        return GlobalControl.FLOATING_HUB;
    }

    /**
     * Floating hub is shown whenever it owns global controls (or when Stage split is temporarily
     * enlarged and needs the restore pill), unless suppressed by an active drag/picker or revealed floating Dock.
     */
    static boolean showsFloatingHub(GlobalControl control, boolean floatingControlsMode,
                                    boolean floatingDockOpen, boolean interactionBusy,
                                    boolean restorePillActive) {
        if (control == GlobalControl.NONE || interactionBusy) return false;
        if (control == GlobalControl.FLOATING_HUB) {
            return !floatingControlsMode || !floatingDockOpen;
        }
        // In Stage normal mode with a temporarily enlarged split pane, show the restore pill only.
        return control == GlobalControl.STAGE_BAR && restorePillActive;
    }

    static boolean showsRestorePill(WorkspaceMode mode, boolean stageSplitEnlarged,
                                    boolean parallelEnlarged, boolean hyperEnlarged,
                                    boolean openCanvasEnlarged, boolean spatialCanRestore) {
        WorkspaceMode resolved = WorkspaceModeSpec.resolveAvailable(mode);
        switch (resolved) {
            case STAGE: return stageSplitEnlarged;
            case PARALLEL: return parallelEnlarged;
            case WORKBENCH_WINDOWS: return hyperEnlarged;
            case OPEN_CANVAS: return openCanvasEnlarged;
            case SPATIAL_CANVAS: return spatialCanRestore;
            case ONE_STEP:
            default: return false;
        }
    }

    /** Right margin (dp) reserved from scene right edge for PowerOverlayView to avoid Spatial minimap or right Stage bar. */
    static float powerOverlayRightInsetDp(WorkspaceMode mode, boolean spatialMapVisible,
                                          float spatialMapWidthDp) {
        return powerOverlayRightInsetDp(mode, spatialMapVisible, spatialMapWidthDp, false, 0f);
    }

    static float powerOverlayRightInsetDp(WorkspaceMode mode, boolean spatialMapVisible,
                                          float spatialMapWidthDp,
                                          boolean rightStageBarVisible, float rightRailWidthDp) {
        if (mode == WorkspaceMode.SPATIAL_CANVAS && spatialMapVisible && spatialMapWidthDp > 0f) {
            return spatialMapWidthDp + POWER_COLLISION_GAP_DP + 10f;
        }
        if (rightStageBarVisible && rightRailWidthDp > 0f) {
            return rightRailWidthDp + POWER_COLLISION_GAP_DP;
        }
        return 8f;
    }

    /** Top safe offset (dp) for PowerOverlayView so it clears top headers and top rails. */
    static float powerOverlayTopInsetDp(WorkspaceMode mode, float topRailBottomDp,
                                        float oneStepHeaderHeightDp, boolean fullscreen) {
        if (mode == WorkspaceMode.ONE_STEP && oneStepHeaderHeightDp > 0f) {
            return oneStepHeaderHeightDp + 8f;
        }
        if (mode == WorkspaceMode.STAGE && topRailBottomDp > 0f) {
            return topRailBottomDp + 6f;
        }
        return fullscreen ? 10f : 8f;
    }

    /** Edge slim-bar move gesture classification to avoid touchSlop vs expand-threshold races. */
    enum EdgeBarMove { PENDING, EXPAND, DRAG }

    static EdgeBarMove classifyEdgeBarMove(boolean expanded, boolean dockedRight,
                                           float dx, float dy,
                                           float touchSlop, float expandThreshold) {
        float dist = (float) Math.hypot(dx, dy);
        if (dist < touchSlop) return EdgeBarMove.PENDING;
        if (!expanded) {
            float inward = dockedRight ? -dx : dx;
            if (inward > 0f && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                return inward >= Math.max(touchSlop, expandThreshold)
                        ? EdgeBarMove.EXPAND : EdgeBarMove.PENDING;
            }
        }
        return EdgeBarMove.DRAG;
    }

    /** Clamp vertical exclusion band for the slim edge bar inside [0, sceneHeightPx]. */
    static int[] edgeExclusionVerticalRange(int centerY, int exclusionHeightPx, int sceneHeightPx) {
        if (sceneHeightPx <= 0 || exclusionHeightPx <= 0) return new int[]{0, 0};
        int clampedH = Math.min(exclusionHeightPx, sceneHeightPx);
        int half = clampedH / 2;
        int top = Math.max(0, Math.min(sceneHeightPx - clampedH, centerY - half));
        return new int[]{top, top + clampedH};
    }
}
