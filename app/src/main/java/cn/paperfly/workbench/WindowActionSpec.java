package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java presentation specification for the unified per-window action menu ({@link WindowActionMenu})
 * shared across Parallel, Hyper Ribbon, Open Canvas, and Spatial Canvas modes.
 */
final class WindowActionSpec {
    enum QuickCommand {
        ENLARGE,
        RESTORE_LAYOUT,
        SLICE,
        RESTORE_SLICE,
        PIN,
        REPLACE_TILE,
        OPEN_ON_PHYSICAL
    }

    static final class QuickItem {
        final QuickCommand command;
        final String label;
        final boolean active;

        QuickItem(QuickCommand command, String label, boolean active) {
            this.command = command;
            this.label = label;
            this.active = active;
        }
    }

    final WorkspaceMode mode;
    final String statusBadge;
    final boolean statusHighlighted;
    final List<QuickItem> quickItems;
    final boolean showHyperWidthTiers;
    final boolean showAddAppRight;
    final boolean showOpenCanvasOverview;
    final boolean showSwapWithNeighbor;
    final boolean showReplaceTile;
    final boolean showSwitchLayout;
    final boolean showSyncScroll;
    final boolean syncScrollChecked;
    final boolean showReturnToStage;

    private WindowActionSpec(WorkspaceMode mode, String statusBadge, boolean statusHighlighted,
                             List<QuickItem> quickItems, boolean showHyperWidthTiers,
                             boolean showAddAppRight,
                             boolean showOpenCanvasOverview, boolean showSwapWithNeighbor,
                             boolean showReplaceTile, boolean showSwitchLayout,
                             boolean showSyncScroll, boolean syncScrollChecked,
                             boolean showReturnToStage) {
        this.mode = mode;
        this.statusBadge = statusBadge;
        this.statusHighlighted = statusHighlighted;
        this.quickItems = Collections.unmodifiableList(quickItems);
        this.showHyperWidthTiers = showHyperWidthTiers;
        this.showAddAppRight = showAddAppRight;
        this.showOpenCanvasOverview = showOpenCanvasOverview;
        this.showSwapWithNeighbor = showSwapWithNeighbor;
        this.showReplaceTile = showReplaceTile;
        this.showSwitchLayout = showSwitchLayout;
        this.showSyncScroll = showSyncScroll;
        this.syncScrollChecked = syncScrollChecked;
        this.showReturnToStage = showReturnToStage;
    }

    static WindowActionSpec build(WorkspaceMode mode, boolean focused, boolean pinned,
                                  boolean enlarged, boolean canEnlarge, boolean cropped,
                                  boolean canSlice, boolean canOpenPhysical,
                                  boolean canReplace, boolean canSwitchLayout,
                                  boolean canOverview, boolean canSwapNeighbor,
                                  boolean showHyperWidths, boolean canSyncScroll,
                                  boolean syncScrollActive) {
        WorkspaceMode resolved = WorkspaceModeSpec.resolveAvailable(mode);
        List<QuickItem> quick = new ArrayList<>(4);
        if (enlarged) {
            quick.add(new QuickItem(QuickCommand.RESTORE_LAYOUT, "原布局", true));
        } else if (canEnlarge) {
            quick.add(new QuickItem(QuickCommand.ENLARGE, "放大", false));
        }
        if (resolved == WorkspaceMode.SPATIAL_CANVAS && canSlice) {
            quick.add(new QuickItem(
                    cropped ? QuickCommand.RESTORE_SLICE : QuickCommand.SLICE,
                    cropped ? "还原窗" : "拼装", cropped));
        }
        if (resolved == WorkspaceMode.PARALLEL && !enlarged && canEnlarge) {
            quick.add(new QuickItem(QuickCommand.PIN, pinned ? "已固定" : "固定", pinned));
        }
        boolean quickReplace = resolved == WorkspaceMode.OPEN_CANVAS && canReplace && !pinned;
        if (quickReplace) {
            quick.add(new QuickItem(QuickCommand.REPLACE_TILE, "替换应用", false));
        }
        if (canOpenPhysical) {
            quick.add(new QuickItem(QuickCommand.OPEN_ON_PHYSICAL, "原屏", false));
        }

        String badge = enlarged ? "临时放大"
                : pinned ? "已固定"
                : (focused && resolved != WorkspaceMode.WORKBENCH_WINDOWS) ? "聚焦中" : null;
        boolean highlight = enlarged || pinned || (focused && resolved != WorkspaceMode.WORKBENCH_WINDOWS);
        return new WindowActionSpec(
                resolved,
                badge,
                highlight,
                quick,
                resolved == WorkspaceMode.WORKBENCH_WINDOWS && showHyperWidths && !enlarged,
                resolved == WorkspaceMode.WORKBENCH_WINDOWS && !enlarged,
                resolved == WorkspaceMode.OPEN_CANVAS && canOverview,
                resolved == WorkspaceMode.OPEN_CANVAS && canSwapNeighbor,
                canReplace && !pinned && !enlarged && !quickReplace,
                canSwitchLayout,
                canSyncScroll && !enlarged,
                syncScrollActive,
                resolved != WorkspaceMode.STAGE && resolved != WorkspaceMode.SPATIAL_CANVAS);
    }
}
