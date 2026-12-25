package cn.paperfly.workbench;

import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.WorkspaceMode;

/**
 * Pure-Java single source of truth for exposed Stage chrome visibility, global anchor ownership,
 * restore-pill visibility, overlay collision avoidance, and edge exclusion bounds.
 */
final class StageChromePolicy {
    enum GlobalControl {
        /** Unified customizable capsule parked in the open space above the left/right Stage rail (normal & fullscreen). */
        STAGE_BAR,
        /** Refined bare three-dot handle centered on the main app top edge when Stage uses a top or bottom rail. */
        TOP_HANDLE,
        /** Same customizable capsule collapsed to a slim edge bar when no rail space exists (hidden rail or tiled/spatial modes). */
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
        if (resolved == WorkspaceMode.STAGE && !railHidden) {
            return horizontalRail ? GlobalControl.TOP_HANDLE : GlobalControl.STAGE_BAR;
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
        // In Stage normal/top-handle mode with a temporarily enlarged split pane, show the restore pill only.
        return (control == GlobalControl.STAGE_BAR || control == GlobalControl.TOP_HANDLE) && restorePillActive;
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

    /** Edge slim-bar move gesture classification for smooth OEM-style sidebar pull vs reposition drag. */
    enum EdgeBarMove { PENDING, EXPAND, DRAG }

    static EdgeBarMove classifyEdgeBarMove(boolean expanded, boolean dockedRight,
                                           float dx, float dy,
                                           float touchSlop, float expandThreshold) {
        float dist = (float) Math.hypot(dx, dy);
        if (dist < touchSlop) return EdgeBarMove.PENDING;
        if (!expanded) {
            float inward = dockedRight ? -dx : dx;
            if (inward > 0f && Math.abs(dx) >= Math.abs(dy) * 0.85f) {
                return inward >= Math.max(touchSlop, expandThreshold)
                        ? EdgeBarMove.EXPAND : EdgeBarMove.PENDING;
            }
        }
        return EdgeBarMove.DRAG;
    }

    /** Interactive sidebar pull/push/reposition gesture classification for the edge slim bar. */
    enum SidebarMove { PENDING, PULL_OPEN, PUSH_CLOSE, DRAG }

    static SidebarMove classifySidebarMove(boolean expanded, boolean dockedRight, boolean held,
                                           float dx, float dy, float touchSlop) {
        if ((float) Math.hypot(dx, dy) < touchSlop) return SidebarMove.PENDING;
        if (held) return SidebarMove.DRAG;
        float inward = dockedRight ? -dx : dx;
        boolean horizontalDominant = Math.abs(dx) >= Math.abs(dy) * 0.85f;
        if (!expanded && inward > 0f && horizontalDominant) return SidebarMove.PULL_OPEN;
        if (expanded && inward < 0f && horizontalDominant) return SidebarMove.PUSH_CLOSE;
        return SidebarMove.DRAG;
    }

    static boolean sidebarDockRight(float fingerX, float hostWidth, boolean currentlyRight) {
        float middle = hostWidth * 0.5f;
        return fingerX > middle || (fingerX == middle && currentlyRight);
    }

    // On OPPO, Smart Sidebar can claim inward swipes beyond its visible edge strip.
    // Keep the 4.5 dp handle centered about 22 dp in, inside the same 28 dp target.
    static int sidebarBarMarginDp(String manufacturer, boolean right) {
        return right && "OPPO".equalsIgnoreCase(manufacturer) ? 20 : 3;
    }

    // Distances are in dp, velocity is positive in the direction of the current gesture.
    private static final float DETENT_DP = 20f;
    private static final float RELEASE_DP = 14f;
    private static final float FLICK_DP_PER_SECOND = 360f;
    private static final float FULL_TRAVEL_DP = 60f;
    private static final float MAX_OVERDRAG = 1f / 16f;

    static boolean sidebarReady(float travelDp, boolean wasReady) {
        return travelDp >= (wasReady ? RELEASE_DP : DETENT_DP);
    }

    static boolean shouldCommitSidebarPull(float travelDp, float velocityDp, boolean wasReady) {
        if (velocityDp <= -FLICK_DP_PER_SECOND && travelDp < DETENT_DP) return false;
        return sidebarReady(travelDp, wasReady)
                || (travelDp >= 10f && velocityDp >= FLICK_DP_PER_SECOND);
    }

    /** Ease into the stop, matching the slope of the rubber band at full travel. */
    static float dampedSidebarProgress(float travelDp, float fullTravelDp) {
        if (fullTravelDp <= 0f || travelDp <= 0f) return 0f;
        float raw = travelDp / fullTravelDp;
        if (raw <= 1f) return raw + 0.8f * raw * raw * (1f - raw);
        float extra = raw - 1f;
        return 1f + extra / (5f + extra / MAX_OVERDRAG);
    }

    /** A button owns its touch until interception. Don't replay that slop as a jump. */
    static float sidebarReveal(float start, float travelDp, float slopDp, boolean closing) {
        if (closing) return Math.max(0f, start - dampedSidebarProgress(travelDp - slopDp, FULL_TRAVEL_DP));
        return Math.min(1f + MAX_OVERDRAG, start + dampedSidebarProgress(travelDp, FULL_TRAVEL_DP));
    }

    /** Keep short releases short. A flick towards the target can shorten the remaining settle. */
    static long sidebarSettleMillis(float remaining, float towardTargetDpPerSecond) {
        float fraction = Math.min(1f, Math.abs(remaining));
        float speed = Math.max(0f, Math.min(1f, towardTargetDpPerSecond / 900f));
        return Math.round((80f + 120f * fraction) * (1f - 0.35f * speed));
    }

    /** The handle and the taller menu share one center range, including near cutouts. */
    static float sidebarCenterInset(float margin, float safeInset, float handleHeight, float menuHeight) {
        return Math.max(margin + handleHeight * 0.5f, safeInset + menuHeight * 0.5f);
    }

    /** Keep the expanded sidebar capsule open after mode switch or rail-active toggle for immediate feedback. */
    static boolean shouldCollapseHubOnAction(FloatingHubConfig.Action action) {
        return action != FloatingHubConfig.Action.SWITCH_MODE
                && action != FloatingHubConfig.Action.RAIL_ACTIVE;
    }

    /** Side-rail active shortcut is editable only in modes with a rail activity toggle on Android 11+. */
    static boolean isRailActiveActionEditable(WorkspaceMode mode, int sdkInt) {
        WorkspaceMode resolved = WorkspaceModeSpec.resolveAvailable(mode);
        return WorkspaceModeSpec.of(resolved).railActivityEditable
                && PlatformCapabilities.supportsRailPause(sdkInt);
    }

    static String railActiveUnavailableNotice(WorkspaceMode mode, int sdkInt) {
        if (!PlatformCapabilities.supportsRailPause(sdkInt)) {
            return "当前系统默认保持实时运行";
        }
        WorkspaceMode resolved = WorkspaceModeSpec.resolveAvailable(mode);
        if (WorkspaceModeSpec.of(resolved).requiresAllDisplaysActive()) {
            return "当前模式已保持全部应用实时运行";
        }
        if (resolved == WorkspaceMode.SPATIAL_CANVAS || resolved == WorkspaceMode.PC_DESKTOP) {
            return "当前模式按可视区域自动管理活跃状态";
        }
        return "当前模式无侧栏，切回台前调度后可切换";
    }

    static String railActiveActionDescription(boolean active, boolean editable, WorkspaceMode mode, int sdkInt) {
        if (editable) {
            return active ? "侧栏活跃 · 已开启" : "侧栏活跃 · 已关闭";
        }
        if (!PlatformCapabilities.supportsRailPause(sdkInt)) {
            return "侧栏活跃 · 当前系统常开";
        }
        WorkspaceMode resolved = WorkspaceModeSpec.resolveAvailable(mode);
        if (WorkspaceModeSpec.of(resolved).requiresAllDisplaysActive()) {
            return "侧栏活跃 · 当前模式常开";
        }
        return "侧栏活跃 · 当前模式不可切换";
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
