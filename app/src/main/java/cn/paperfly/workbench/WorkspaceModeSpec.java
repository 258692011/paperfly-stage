package cn.paperfly.workbench;

import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Pure-Java metadata and capability specification for each top-level workspace mode. */
public final class WorkspaceModeSpec {
    public static final String SPATIAL_LABEL = "无限屏";

    final WorkspaceMode mode;
    final String label;
    final String shortLabel;
    final String description;
    final String capacityBadge;
    final String fullscreenLabel;
    final boolean hasRail;
    final boolean railActivityEditable;
    final boolean supportsCardCommands;
    final boolean usesFloatingControls;
    final boolean supportsPortraitAutoHint;
    final int maxVisibleWindows;
    final boolean implemented;

    private WorkspaceModeSpec(WorkspaceMode mode, String label, String shortLabel, String description,
                              String capacityBadge, String fullscreenLabel, boolean hasRail,
                              boolean railActivityEditable, boolean supportsCardCommands,
                              boolean usesFloatingControls, boolean supportsPortraitAutoHint,
                              int maxVisibleWindows, boolean implemented) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.label = Objects.requireNonNull(label, "label");
        this.shortLabel = Objects.requireNonNull(shortLabel, "shortLabel");
        this.description = Objects.requireNonNull(description, "description");
        this.capacityBadge = Objects.requireNonNull(capacityBadge, "capacityBadge");
        this.fullscreenLabel = Objects.requireNonNull(fullscreenLabel, "fullscreenLabel");
        this.hasRail = hasRail;
        this.railActivityEditable = railActivityEditable;
        this.supportsCardCommands = supportsCardCommands;
        this.usesFloatingControls = usesFloatingControls;
        this.supportsPortraitAutoHint = supportsPortraitAutoHint;
        this.maxVisibleWindows = maxVisibleWindows;
        this.implemented = implemented;
    }

    private static final Map<WorkspaceMode, WorkspaceModeSpec> SPECS;
    private static final List<WorkspaceModeSpec> ALL;
    private static final List<WorkspaceModeSpec> AVAILABLE;

    static {
        EnumMap<WorkspaceMode, WorkspaceModeSpec> map = new EnumMap<>(WorkspaceMode.class);
        map.put(WorkspaceMode.STAGE, new WorkspaceModeSpec(
                WorkspaceMode.STAGE,
                "台前调度",
                "台前调度",
                "侧栏应用组与主区聚焦，支持分屏与自由卡片",
                "侧栏聚焦",
                "工作台全屏",
                true, true, true, false, true, 0, true));
        map.put(WorkspaceMode.PARALLEL, new WorkspaceModeSpec(
                WorkspaceMode.PARALLEL,
                "多任务平铺",
                "多任务",
                "2 至 4 个应用同屏平铺，12 种比例布局实时可调",
                "最多 4 窗",
                "沉浸全屏",
                false, false, false, true, false, 4, true));
        map.put(WorkspaceMode.WORKBENCH_WINDOWS, new WorkspaceModeSpec(
                WorkspaceMode.WORKBENCH_WINDOWS,
                "连排分屏",
                "连排分屏",
                "两个应用左右分屏，继续添加可横向排列，拖动分隔条调宽",
                "不限窗口",
                "沉浸全屏",
                false, false, false, true, false, 0, true));
        map.put(WorkspaceMode.OPEN_CANVAS, new WorkspaceModeSpec(
                WorkspaceMode.OPEN_CANVAS,
                "全景屏",
                "全景屏",
                "突破物理屏幕边界的超宽画布，露边滑动切换与全景总览",
                "2~3 应用",
                "沉浸全屏",
                false, false, false, true, false, 3, true));
        map.put(WorkspaceMode.ONE_STEP, new WorkspaceModeSpec(
                WorkspaceMode.ONE_STEP,
                "一步工作台",
                "一步",
                "经典精工顶栏快启与等比多活窗，支持跨窗暂存与拖拽",
                "3–5 活窗",
                "沉浸全屏",
                true, true, true, false, true, 0, true));
        map.put(WorkspaceMode.SPATIAL_CANVAS, new WorkspaceModeSpec(
                WorkspaceMode.SPATIAL_CANVAS,
                SPATIAL_LABEL,
                SPATIAL_LABEL,
                "拖动三点移窗，轻点管理，双指缩放",
                "不限窗口",
                "沉浸全屏",
                false, false, false, true, false, 0, true));
        map.put(WorkspaceMode.PC_DESKTOP, new WorkspaceModeSpec(
                WorkspaceMode.PC_DESKTOP,
                "PC 多窗口",
                "PC 多窗口",
                "拖动标题栏移动窗口，拖右下角缩放，点任务栏切换窗口",
                "自由叠放",
                "沉浸全屏",
                false, false, false, true, false, 0, true));
        SPECS = Collections.unmodifiableMap(map);
        List<WorkspaceModeSpec> all = new ArrayList<>(map.size());
        List<WorkspaceModeSpec> available = new ArrayList<>(map.size());
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            WorkspaceModeSpec spec = map.get(mode);
            all.add(spec);
            if (spec.implemented) available.add(spec);
        }
        ALL = Collections.unmodifiableList(all);
        AVAILABLE = Collections.unmodifiableList(available);
    }

    // A hidden rail preference does not imply that every display must stay awake.
    boolean requiresAllDisplaysActive() {
        return mode == WorkspaceMode.PARALLEL || mode == WorkspaceMode.OPEN_CANVAS;
    }

    static WorkspaceModeSpec of(WorkspaceMode mode) {
        return SPECS.get(Objects.requireNonNull(mode, "mode"));
    }

    static List<WorkspaceModeSpec> allSpecs() {
        return ALL;
    }

    static List<WorkspaceModeSpec> availableSpecs() {
        return AVAILABLE;
    }

    static boolean isAvailable(WorkspaceMode mode) {
        return mode != null && of(mode).implemented;
    }

    /** Fall back to STAGE when a persisted mode is not yet implemented in this build. */
    static WorkspaceMode resolveAvailable(WorkspaceMode requested) {
        if (requested == null) return WorkspaceMode.DEFAULT;
        return of(requested).implemented ? requested : WorkspaceMode.DEFAULT;
    }

    /** Preserves {@code null} (meaning follow-last-mode), resolving any non-null mode to an implemented one. */
    static WorkspaceMode resolveAvailableOrNull(WorkspaceMode requested) {
        return requested == null ? null : resolveAvailable(requested);
    }

    /** Cycle to the next implemented mode (used by keyboard shortcuts / quick toggle). */
    static WorkspaceMode nextAvailable(WorkspaceMode current) {
        WorkspaceMode resolved = resolveAvailable(current);
        int size = AVAILABLE.size();
        if (size <= 1) return resolved;
        for (int i = 0; i < size; i++) {
            if (AVAILABLE.get(i).mode == resolved) {
                return AVAILABLE.get((i + 1) % size).mode;
            }
        }
        return AVAILABLE.get(0).mode;
    }

    /** Resolve the next mode for one-tap floating hub switching using the configured cycle. */
    static WorkspaceMode nextQuickSwitchMode(FloatingHubConfig config, WorkspaceMode current) {
        FloatingHubConfig resolvedConfig = config == null ? FloatingHubConfig.DEFAULT : config;
        WorkspaceMode active = resolveAvailable(current);
        List<WorkspaceMode> cycle = new ArrayList<>(resolvedConfig.quickSwitchModes.size());
        for (WorkspaceMode mode : resolvedConfig.quickSwitchModes) {
            if (isAvailable(mode) && !cycle.contains(mode)) {
                cycle.add(mode);
            }
        }
        if (cycle.isEmpty()) return nextAvailable(active);
        if (cycle.size() == 1) return cycle.get(0);
        int index = cycle.indexOf(active);
        if (index >= 0) {
            return cycle.get((index + 1) % cycle.size());
        }
        return cycle.get(0);
    }

    /** Format configured quick-switch modes for compact UI display (A ↔ B or A → B → C). */
    static String formatQuickSwitchChain(List<WorkspaceMode> modes) {
        List<WorkspaceMode> list = (modes == null || modes.isEmpty())
                ? FloatingHubConfig.DEFAULT_QUICK_SWITCH_MODES : modes;
        String separator = list.size() == 2 ? " ↔ " : " → ";
        StringBuilder sb = new StringBuilder();
        for (WorkspaceMode mode : list) {
            if (mode == null) continue;
            if (sb.length() > 0) sb.append(separator);
            sb.append(of(mode).shortLabel);
        }
        return sb.toString();
    }
}
