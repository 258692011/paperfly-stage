package cn.paperfly.workbench;

import cn.paperfly.workbench.model.MenuPreferences.ScreenOnMode;
import cn.paperfly.workbench.model.MenuSlotAction;
import cn.paperfly.workbench.model.MenuSlots;
import cn.paperfly.workbench.model.WorkspaceMode;
import cn.paperfly.workbench.model.WorkspaceStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Pure presentation model for the Stage Control Center menu and its Level-2 settings panel. */
final class StageMenuPresentation {
    static final int TWO_COLUMN_MIN_WIDTH_DP = 600;
    static final int TWO_COLUMN_MAX_HEIGHT_DP = 520;
    static final int AUTO_EXPAND_DIRECT_MIN_HEIGHT_DP = 820;

    enum Command {
        WORKSPACE_MODE,
        LAYOUT,
        SPLIT_CARD,
        SLICE_WINDOW,
        STAGE_ENLARGE,
        NEW_WINDOW,
        PARALLEL_PAIR_AXIS,
        HYPER_ARRANGE,
        SPATIAL_SETTINGS,
        DESKTOP_SETTINGS,
        OPEN_CANVAS_OVERVIEW,
        OPEN_CANVAS_LAYOUT,
        FOCUS_WORKBENCH,
        REVEAL_DOCK,
        HIDE_DOCK,
        REPLACE_TILE,
        OPEN_ON_PHYSICAL,
        BACK_APP,
        WORKSPACE_FULLSCREEN,
        PIN_PARALLEL_MENUS,
        RAIL_ACTIVITY,
        APPEARANCE,
        SCENE_PRESETS,
        TRANSFER_SHELF,
        KEEP_SCREEN_ON,
        POWER_OVERLAY,
        DOCK_VISIBLE,
        DOCK_SETTINGS,
        NOTIFICATION_ROUTING,
        FLOATING_HUB_SETTINGS,
        APP_COMBINATIONS,
        SHORTCUTS,
        EXTERNAL_DISPLAY,
        CUSTOMIZE_MENU,
        DESKTOP_TILE, DESKTOP_CASCADE, RAIL_ADD, RAIL_BADGES,
        INPUT_METHOD, STARTUP, SUPPORT,
        MORE_SETTINGS
    }

    enum RailPosition {
        TOP("顶部", "顶部栏"),
        BOTTOM("底部", "底部栏"),
        LEFT("左侧", "左侧栏"),
        RIGHT("右侧", "右侧栏"),
        HIDDEN("隐藏", "已隐藏");

        final String shortLabel;
        final String summaryLabel;

        RailPosition(String shortLabel, String summaryLabel) {
            this.shortLabel = shortLabel;
            this.summaryLabel = summaryLabel;
        }

        static List<RailPosition> options() {
            return Collections.unmodifiableList(Arrays.asList(LEFT, RIGHT, TOP, BOTTOM));
        }

        static RailPosition resolve(WorkspaceStyle style, boolean phonePortrait) {
            WorkspaceStyle s = style == null ? WorkspaceStyle.DEFAULT : style;
            if (s.railHidden) return HIDDEN;
            WorkspaceStyle.RailEdge edge = s.edgeFor(phonePortrait);
            if (edge == WorkspaceStyle.RailEdge.TOP) return TOP;
            if (edge == WorkspaceStyle.RailEdge.BOTTOM) return BOTTOM;
            return s.railRight ? RIGHT : LEFT;
        }

        static WorkspaceStyle apply(WorkspaceStyle style, RailPosition target, boolean phonePortrait) {
            WorkspaceStyle s = style == null ? WorkspaceStyle.DEFAULT : style;
            if (target == null) return s;
            if (target == HIDDEN) return s.withRailHidden(true);
            WorkspaceStyle.RailEdge edge = switch (target) {
                case TOP -> WorkspaceStyle.RailEdge.TOP;
                case BOTTOM -> WorkspaceStyle.RailEdge.BOTTOM;
                default -> WorkspaceStyle.RailEdge.SIDE;
            };
            boolean right = edge == WorkspaceStyle.RailEdge.SIDE ? target == RIGHT : s.railRight;
            return s.withRailPosition(false, phonePortrait ? edge : s.phonePortraitEdge,
                    right, phonePortrait ? s.railEdge : edge);
        }
    }

    enum DirectTab {
        RAIL("应用栏"),
        PRIMARY("主窗");

        final String label;

        DirectTab(String label) {
            this.label = label;
        }
    }

    enum CardStyleOption {
        DEFAULT(WorkspaceStyle.CARDS_DEFAULT, "默认"),
        COMPACT(WorkspaceStyle.CARDS_COMPACT, "紧凑"),
        ICONS(WorkspaceStyle.CARDS_ICONS, "仅图标"),
        CUSTOM(WorkspaceStyle.CARDS_CUSTOM, "自定义");

        final int mode;
        final String label;

        CardStyleOption(int mode, String label) {
            this.mode = mode;
            this.label = label;
        }

        static CardStyleOption resolve(int cardMode) {
            for (CardStyleOption opt : values()) {
                if (opt.mode == cardMode) return opt;
            }
            return DEFAULT;
        }
    }

    enum RailTiltOption {
        TILTED(false, "3D 倾斜"),
        FLAT(true, "平面平放");

        final boolean flat;
        final String label;

        RailTiltOption(boolean flat, String label) {
            this.flat = flat;
            this.label = label;
        }

        static RailTiltOption resolve(boolean flatRail) {
            return flatRail ? FLAT : TILTED;
        }
    }

    /** Pure primary window aspect-ratio presets (fullscreen is toggled independently via the dedicated toggle). */
    enum AspectOption {
        AUTO(0f, "自动", "自动适配"),
        RATIO_16_9(16f / 9f, "16:9", "16:9 横向居中"),
        RATIO_9_16(9f / 16f, "9:16", "9:16 竖向居中"),
        RATIO_16_10(1.6f, "16:10", "16:10 居中"),
        RATIO_4_3(4f / 3f, "4:3", "4:3 居中"),
        RATIO_1_1(1f, "1:1", "1:1 居中");

        final float ratio;
        final String label;
        final String summary;

        AspectOption(float ratio, String label, String summary) {
            this.ratio = ratio;
            this.label = label;
            this.summary = summary;
        }

        static AspectOption resolve(float aspectRatio) {
            for (AspectOption opt : values()) {
                if (Math.abs(opt.ratio - aspectRatio) < .01f) return opt;
            }
            return AUTO;
        }

        static AspectOption resolve(float aspectRatio, boolean ignoredFullscreen) {
            return resolve(aspectRatio);
        }
    }

    /** Only the main menu needs live layout details. The settings panel shares its command list. */
    record LayoutInfo(int count, boolean landscape, boolean verticalRibbon) {
        static final LayoutInfo UNKNOWN = new LayoutInfo(0, false, false);

    }

    static final class Row {
        static final int WARN_BORDER = WorkbenchUi.SCOPE_BG;

        final Command command;
        final String label;
        final String badge;
        final String subtitle;
        final boolean toggle;
        final boolean checked;
        final boolean enabled;
        final boolean warmHint;
        final int slotIndex;

        Row(Command command, String label, boolean toggle, boolean checked) {
            this(command, label, null, null, toggle, checked, true, false, -1);
        }

        Row(Command command, String label, boolean toggle, boolean checked, boolean enabled) {
            this(command, label, null, null, toggle, checked, enabled, false, -1);
        }

        Row(Command command, String label, String badge, String subtitle,
            boolean toggle, boolean checked, boolean enabled, boolean warmHint) {
            this(command, label, badge, subtitle, toggle, checked, enabled, warmHint, -1);
        }

        Row(Command command, String label, String badge, String subtitle,
            boolean toggle, boolean checked, boolean enabled, boolean warmHint, int slotIndex) {
            this.command = command;
            this.label = label;
            this.badge = badge;
            this.subtitle = subtitle;
            this.toggle = toggle;
            this.checked = checked;
            this.enabled = enabled;
            this.warmHint = warmHint;
            this.slotIndex = slotIndex;
        }

        Row withSlotIndex(int index) {
            return new Row(command, label, badge, subtitle, toggle, checked, enabled, warmHint, index);
        }

        boolean isFloatingDock() { return command == Command.HIDE_DOCK || command == Command.REVEAL_DOCK; }
        boolean activeBackground() { return toggle && checked && enabled; }
        int backgroundColor() { return activeBackground() ? WorkbenchUi.STATUS_ON_BG : WorkbenchUi.TILE; }
        int borderColor() {
            if (activeBackground()) return 0x665ce0a0;
            if (warmHint && enabled) return WARN_BORDER;
            return WorkbenchUi.LINE;
        }
        int iconColor() { return activeBackground() ? WorkbenchUi.SUCCESS : WorkbenchUi.INK; }
        int labelColor() { return activeBackground() ? WorkbenchUi.SUCCESS : WorkbenchUi.INK; }
        int subtitleColor() { return WorkbenchUi.MUTED_READABLE; }
        int badgeFillColor() { return activeBackground() ? WorkbenchUi.STATUS_ON_BG : 0x1cffffff; }
        int badgeTextColor() { return activeBackground() ? WorkbenchUi.SUCCESS : (warmHint ? WorkbenchUi.SCOPE_INK : WorkbenchUi.MUTED_READABLE); }

        String contentDescription(String description) {
            String detail = description != null && !description.isEmpty() ? description : (subtitle != null ? subtitle : "");
            return label + "，" + (toggle ? (checked ? "已开启" : "已关闭") + "，" : "") + detail;
        }
    }

    /** Phone landscape and other short-wide viewports switch to a balanced two-column control center. */
    static boolean useTwoColumnLayout(int usableWidthDp, int usableHeightDp) {
        return usableWidthDp >= TWO_COLUMN_MIN_WIDTH_DP && usableHeightDp < TWO_COLUMN_MAX_HEIGHT_DP;
    }

    /** Reserve room for All Settings below the expanded rail controls on short phones. */
    static boolean useCompactSpacing(int usableHeightDp, boolean twoColumn, boolean directControls) {
        return twoColumn || (directControls && usableHeightDp > 0 && usableHeightDp < 850);
    }

    private final WorkspaceMode mode;
    private final boolean hasApp;
    private final boolean fullscreen;
    private final boolean stageEnlarged;
    private final boolean supportsTopRail;
    private final boolean customHeroEditable;
    private final RailPosition railPosition;
    private final List<RailPosition> availableRailPositions;
    private final CardStyleOption cardStyle;
    private final RailTiltOption railTilt;
    private final AspectOption aspectOption;
    private final Row modeRow;
    private final List<Row> heroRows;
    private final List<Row> quickActionRows;
    private final List<Row> moreRows;

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive) {
        this(hasApp, multiMember, fullscreen, railActive, PlatformCapabilities.ANDROID_11, true, WorkspaceMode.STAGE,
                false, ScreenOnMode.PRIMARY, false, true, WorkspaceStyle.DEFAULT, false, MenuSlots.DEFAULT, true);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, WorkspaceMode mode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail) {
        this(hasApp, multiMember, fullscreen, railActive, sdkInt, cardCommands, mode,
                showPairAxis, screenOnMode, powerOverlay, parallelMenusPinned, style, supportsTopRail,
                MenuSlots.DEFAULT, true);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, WorkspaceMode mode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail,
                          MenuSlots slots, boolean dockVisible) {
        this(hasApp, multiMember, fullscreen, railActive, sdkInt, cardCommands, mode,
                showPairAxis, screenOnMode, powerOverlay, parallelMenusPinned, style, supportsTopRail,
                slots, dockVisible, false);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, WorkspaceMode mode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail,
                          MenuSlots slots, boolean dockVisible, boolean stageEnlarged) {
        this(hasApp, multiMember, fullscreen, railActive, sdkInt, cardCommands, mode,
                showPairAxis, screenOnMode, powerOverlay, parallelMenusPinned, style, supportsTopRail,
                slots, dockVisible, stageEnlarged, LayoutInfo.UNKNOWN);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, WorkspaceMode mode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail,
                          MenuSlots slots, boolean dockVisible, boolean stageEnlarged, LayoutInfo layout) {
        this(hasApp, multiMember, fullscreen, railActive, sdkInt, cardCommands, mode,
                showPairAxis, screenOnMode, powerOverlay, parallelMenusPinned, style, supportsTopRail,
                slots, dockVisible, stageEnlarged, layout,
                mode == WorkspaceMode.STAGE && dockVisible && !fullscreen && !stageEnlarged);
    }

    StageMenuPresentation(boolean hasApp, boolean multiMember, boolean fullscreen, boolean railActive,
                          int sdkInt, boolean cardCommands, WorkspaceMode mode,
                          boolean showPairAxis, ScreenOnMode screenOnMode, boolean powerOverlay,
                          boolean parallelMenusPinned, WorkspaceStyle style, boolean supportsTopRail,
                          MenuSlots slots, boolean dockVisible, boolean stageEnlarged, LayoutInfo layout,
                          boolean persistentDockActive) {
        this.mode = mode == null ? WorkspaceMode.DEFAULT : mode;
        this.hasApp = hasApp;
        this.fullscreen = fullscreen;
        this.stageEnlarged = this.mode == WorkspaceMode.STAGE && stageEnlarged;
        this.supportsTopRail = supportsTopRail;
        WorkspaceStyle resolvedStyle = style == null ? WorkspaceStyle.DEFAULT : style;
        boolean parallel = this.mode == WorkspaceMode.PARALLEL;
        boolean stage = this.mode == WorkspaceMode.STAGE;
        boolean pc = this.mode == WorkspaceMode.PC_DESKTOP;
        this.customHeroEditable = stage || parallel;

        this.railPosition = RailPosition.resolve(resolvedStyle, supportsTopRail);
        this.availableRailPositions = RailPosition.options();
        this.cardStyle = CardStyleOption.resolve(resolvedStyle.cardMode);
        this.railTilt = RailTiltOption.resolve(resolvedStyle.flatRail);
        this.aspectOption = AspectOption.resolve(resolvedStyle.aspectRatio);

        modeRow = entry(Command.WORKSPACE_MODE, WorkspaceModeSpec.of(this.mode).label);
        Row active = railActivityRow(railActive, false, sdkInt);
        if (this.mode == WorkspaceMode.WORKBENCH_WINDOWS || this.mode == WorkspaceMode.OPEN_CANVAS || this.mode == WorkspaceMode.SPATIAL_CANVAS)
            active = new Row(Command.RAIL_ACTIVITY, "全部活跃", true, railActive, active.enabled);
        Row full = fullscreenRow(fullscreen, hasApp, !stage);
        Row dock = dockVisibleRow(dockVisible);
        if (customHeroEditable) {
            MenuSlots projected = StageMenuCustomization.forMenu(slots, parallel);
            List<Row> cards = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                MenuSlotAction action = parallel ? projected.parallelHero(i) : projected.stageHero(i);
                Row card = switch (action) {
                    case RAIL_ACTIVITY -> active;
                    case WORKSPACE_FULLSCREEN -> full;
                    case DOCK_VISIBLE -> dock;
                    case POWER_OVERLAY -> powerOverlayRow(powerOverlay);
                    case KEEP_SCREEN_ON -> entry(Command.KEEP_SCREEN_ON, "息屏策略");
                    case APPEARANCE -> entry(Command.APPEARANCE, "背景与壁纸");
                    case DOCK_SETTINGS -> entry(Command.DOCK_SETTINGS, "Dock 设置");
                    case SHORTCUTS -> entry(Command.SHORTCUTS, "手势与拖放");
                    default -> throw new AssertionError(action);
                };
                cards.add(card.withSlotIndex(i));
            }
            heroRows = Collections.unmodifiableList(cards);
        } else if (pc) {
            boolean available = hasApp || layout.count() > 0;
            heroRows = Arrays.asList(new Row(Command.DESKTOP_TILE, "平铺窗口", false, false, available),
                    new Row(Command.DESKTOP_CASCADE, "层叠窗口", false, false, available));
        } else {
            heroRows = this.mode == WorkspaceMode.ONE_STEP ? Arrays.asList(active, full) : Arrays.asList(full, dock);
        }
        quickActionRows = Arrays.asList(entry(Command.APP_COMBINATIONS, "应用组合"),
                entry(Command.SCENE_PRESETS, "场景预设"), entry(Command.TRANSFER_SHELF, "暂存架"),
                entry(Command.MORE_SETTINGS, "全部设置"));

        // This directory is independent of shortcut choices, including unavailable legacy slots.
        List<Row> settings = new ArrayList<>();
        settings.add(entry(Command.APPEARANCE, "背景与壁纸"));
        if (stage || this.mode == WorkspaceMode.ONE_STEP) {
            settings.add(new Row(Command.SPLIT_CARD, "分屏卡片", false, false, hasApp && cardCommands));
            if (multiMember) settings.add(entry(Command.LAYOUT, "布局方式"));
        }
        if (stage) {
            settings.add(entry(Command.RAIL_ADD, "应用栏末尾加号"));
            settings.add(entry(Command.RAIL_BADGES, "预览角标"));
        }
        if (pc) settings.add(entry(Command.DESKTOP_SETTINGS, "桌面设置"));
        settings.add(entry(Command.DOCK_SETTINGS, "底部 Dock 栏"));
        settings.add(entry(Command.FLOATING_HUB_SETTINGS, "贴边把手与胶囊"));
        settings.add(entry(Command.CUSTOMIZE_MENU, "主菜单快捷键"));
        if (parallel) settings.add(parallelMenusRow(parallelMenusPinned));
        settings.add(entry(Command.EXTERNAL_DISPLAY, "外接显示器"));
        if (!pc) settings.add(full);
        if (!parallel && !pc) settings.add(active);
        settings.add(entry(Command.KEEP_SCREEN_ON, "息屏策略"));
        settings.add(powerOverlayRow(powerOverlay));
        settings.add(entry(Command.SHORTCUTS, "手势与拖放"));
        settings.add(entry(Command.INPUT_METHOD, "输入法宽度兼容"));
        if (sdkInt >= 31) settings.add(entry(Command.NOTIFICATION_ROUTING, "通知跳转"));
        settings.add(entry(Command.STARTUP, "启动时加载"));
        settings.add(entry(Command.SUPPORT, "诊断、更新与反馈"));
        moreRows = Collections.unmodifiableList(settings);
    }

    private static Row entry(Command command, String label) {
        return new Row(command, label, false, false);
    }

    static boolean selectable(ParallelLayout.Preset preset, int cards) {
        return cards >= 2 && (preset == ParallelLayout.Preset.FOUR_GRID || preset.tileCount <= cards);
    }

    static String screenOnLabel(ScreenOnMode mode, int sdkInt) {
        if (sdkInt < 33 && mode != ScreenOnMode.ALWAYS) return "按系统超时息屏";
        switch (mode) {
            case PRIMARY: return "跟随主应用";
            case VISIBLE: return "跟随所有可见应用";
            case ALWAYS: return "始终常亮";
            default: throw new AssertionError(mode);
        }
    }

    WorkspaceMode mode() { return mode; }
    boolean parallelMode() { return mode == WorkspaceMode.PARALLEL; }
    boolean hasApp() { return hasApp; }
    boolean showsBackButton() { return hasApp; }
    boolean showsStageDirectControls() { return mode == WorkspaceMode.STAGE; }
    boolean customHeroEditable() { return customHeroEditable; }
    boolean supportsTopRail() { return supportsTopRail; }
    RailPosition railPosition() { return railPosition; }
    List<RailPosition> availableRailPositions() { return availableRailPositions; }
    CardStyleOption cardStyle() { return cardStyle; }
    boolean cardStyleEnabled() { return showsStageDirectControls() && railPosition != RailPosition.HIDDEN; }
    RailTiltOption railTilt() { return railTilt; }
    boolean railTiltEnabled() { return cardStyleEnabled() && cardStyle != CardStyleOption.ICONS; }
    AspectOption aspectOption() { return aspectOption; }
    boolean aspectRatioEnabled() { return showsStageDirectControls(); }
    boolean aspectOptionEnabled(AspectOption option) {
        return showsStageDirectControls() && option != null;
    }
    boolean stageEnlarged() { return stageEnlarged; }
    static boolean canEnlargeStage(WorkspaceStyle style, boolean fullscreen, boolean stageEnlarged) {
        if (stageEnlarged) return true;
        WorkspaceStyle s = style == null ? WorkspaceStyle.DEFAULT : style;
        return !(s.railHidden && fullscreen);
    }
    String aspectRatioSummary() {
        if (fullscreen) return "工作台全屏";
        if (stageEnlarged) return "临时放大";
        return aspectOption.summary;
    }
    Row modeRow() { return modeRow; }

    static Row parallelMenusRow(boolean pinned) {
        return new Row(Command.PIN_PARALLEL_MENUS, "三点常驻", pinned ? "已开" : "关",
                pinned ? "窗口顶部始终显示" : "随 Dock 展开显示", true, pinned, true, false);
    }

    static Row railActivityRow(boolean railActive, boolean parallelMode, int sdkInt) {
        if (PlatformCapabilities.isRailActivityEditable(parallelMode, sdkInt)) {
            return new Row(Command.RAIL_ACTIVITY, "应用栏活跃",
                    railActive ? "实时" : "省电",
                    railActive ? "实时运行中 · 耗电略增" : "退栏自动暂停",
                    true, railActive, true, !railActive);
        }
        return new Row(Command.RAIL_ACTIVITY, "应用栏活跃",
                "常开", "当前系统保持实时运行",
                true, railActive, false, false);
    }

    static String fullscreenDescription(boolean fullscreen) {
        return fullscreen ? "已隐藏系统栏与 Dock" : "隐藏系统栏与 Dock";
    }

    static Row fullscreenRow(boolean fullscreen, boolean hasApp, boolean parallelMode) {
        return fullscreenRow(fullscreen, hasApp, parallelMode, parallelMode ? "沉浸全屏" : "工作台全屏");
    }

    static Row fullscreenRow(boolean fullscreen, boolean hasApp, boolean immersive, String label) {
        String sub = immersive
                ? (fullscreen ? "已隐藏顶部状态栏" : "隐藏顶部状态栏")
                : fullscreenDescription(fullscreen);
        return new Row(Command.WORKSPACE_FULLSCREEN, label,
                fullscreen ? "已开" : "关", sub,
                true, fullscreen, hasApp || fullscreen, false);
    }

    private static Row dockVisibleRow(boolean visible) {
        // Fullscreen hides only the persistent Dock. Its floating counterpart stays available.
        return new Row(Command.DOCK_VISIBLE, "底栏 Dock", true, visible);
    }

    static Row powerOverlayRow(boolean powerOverlay) {
        return new Row(Command.POWER_OVERLAY, "功耗浮标",
                powerOverlay ? "已开" : "关",
                powerOverlay ? "角落显示实时功耗温度" : "点此开启悬浮监测",
                true, powerOverlay, true, false);
    }

    List<Row> heroRows() { return heroRows; }
    List<Row> quickActionRows() { return quickActionRows; }
    List<Row> moreRows() { return moreRows; }

    static String memorySummary(long availableKb, long totalKb, boolean hasReport) {
        if (availableKb >= 0 && totalKb > 0) {
            long shownAvailable = Math.min(availableKb, totalKb);
            if (shownAvailable >= 1024 * 1024 && totalKb >= 1024 * 1024) {
                return String.format(java.util.Locale.ROOT, "%.1f / %.1f GB", shownAvailable / 1048576d, totalKb / 1048576d);
            }
            if (shownAvailable < 1024 * 1024 && totalKb < 1024 * 1024) {
                return Math.round(shownAvailable / 1024d) + " / " + Math.round(totalKb / 1024d) + " MB";
            }
            return compactMemorySize(shownAvailable) + " / " + compactMemorySize(totalKb);
        }
        return hasReport ? "暂不可用" : "正在采样";
    }

    private static String compactMemorySize(long kb) {
        if (kb < 0) return "暂不可用";
        return kb >= 1024 * 1024 ? String.format(java.util.Locale.ROOT, "%.1f GB", kb / 1048576d) : Math.round(kb / 1024d) + " MB";
    }

    static String memorySize(long kb) {
        if (kb < 0) return "暂不可用";
        return kb >= 1024 * 1024 ? String.format(java.util.Locale.ROOT, "%.2f GB", kb / 1048576d) : Math.round(kb / 1024d) + " MB";
    }
}
