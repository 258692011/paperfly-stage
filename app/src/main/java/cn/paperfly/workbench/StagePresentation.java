package cn.paperfly.workbench;

import cn.paperfly.workbench.model.ParallelLayoutPreferences;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Transient presentation only. Never changes card ownership, focus, order or saved configuration. */
final class StagePresentation {
    private boolean workspaceFullscreen;
    private boolean primaryCanvasRequested;
    private boolean parallelMode;
    private boolean parallelControlsVisible;
    private boolean parallelMenusPinned = cn.paperfly.workbench.model.MenuPreferences.DEFAULT.parallelMenusPinned;
    enum WindowMenus { HIDDEN, PINNED, WITH_DOCK }
    private boolean parallelEdgeHidden;
    private int parallelPairAxis=ParallelLayout.PAIR_AUTO;
    private final ParallelLayout.Preset[] parallelPresets=new ParallelLayout.Preset[5];
    private final float[][] parallelFractions=new float[ParallelLayout.Preset.values().length][ParallelLayout.Axis.values().length];

    StagePresentation() {
        resetAllParallelFractions();
    }

    private void resetAllParallelFractions() {
        for (ParallelLayout.Preset preset : ParallelLayout.Preset.values()) {
            resetFractionsFor(preset);
        }
    }

    boolean workspaceFullscreen() { return workspaceFullscreen; }
    static boolean parkBackgroundSurfaces(String manufacturer,String device,int sdk) {
        // ZUXOS can freeze the host while its virtual displays still write to its buffers.
        return LiveCanvasPolicy.lenovoY700Gen4OnApi36(manufacturer,device,sdk);
    }
    static boolean reclaimTasksAfterStop(boolean ending,boolean started,boolean changingConfigurations) {
        return !ending&&started&&!changingConfigurations;
    }
    static boolean shouldPrepareBackgroundHandoff(boolean ending,boolean started,boolean changingConfigurations,
            boolean externalPicker,boolean alreadyPrepared,boolean parkSurfaces) {
        return !alreadyPrepared&&!externalPicker&&!parkSurfaces
                &&reclaimTasksAfterStop(ending,started,changingConfigurations);
    }
    /**
     * Screen-off stops StageActivity without onUserLeaveHint. Pausing active tasks in place avoids
     * un-hiding every rail app and migrating all N tasks to Display 0 and back on every lock/unlock.
     */
    static boolean shouldPauseForScreenOff(boolean ending,boolean started,boolean changingConfigurations,
            boolean externalPicker,boolean alreadyPrepared,boolean parkSurfaces,boolean interactive) {
        return !interactive&&shouldPrepareBackgroundHandoff(
                ending,started,changingConfigurations,externalPicker,alreadyPrepared,parkSurfaces);
    }
    static boolean shouldSnapshotOnStop(boolean ending,boolean started,boolean changingConfigurations,
            boolean externalPicker,boolean alreadyPrepared,boolean parkSurfaces,boolean interactive) {
        return interactive&&shouldPrepareBackgroundHandoff(
                ending,started,changingConfigurations,externalPicker,alreadyPrepared,parkSurfaces);
    }
    boolean immersive() { return workspaceFullscreen; }
    boolean showsDock() { return !workspaceFullscreen; }
    boolean parallelMode() { return parallelMode; }
    boolean parallelControlsVisible() { return parallelMode&&parallelControlsVisible; }
    boolean parallelMenusPinned() { return parallelMenusPinned; }
    void setParallelMenusPinned(boolean pinned) { parallelMenusPinned = pinned; }
    WindowMenus windowMenus() {
        if (!parallelMode) return WindowMenus.HIDDEN;
        if (parallelControlsVisible) return WindowMenus.WITH_DOCK;
        return parallelMenusPinned ? WindowMenus.PINNED : WindowMenus.HIDDEN;
    }
    boolean setParallelControlsVisible(boolean visible) {
        if (!parallelMode||parallelControlsVisible==visible) return false;
        parallelControlsVisible=visible;
        return true;
    }
    boolean parallelEdgeHidden() { return parallelEdgeHidden; }
    void toggleParallelEdge() { parallelEdgeHidden=!parallelEdgeHidden; }
    float parallelFraction(ParallelLayout.Preset preset, ParallelLayout.Axis axis) {
        if (preset == null) return ParallelLayout.defaultFraction(null, axis);
        return parallelFractions[preset.ordinal()][axis.ordinal()];
    }
    void copyParallelFractions(ParallelLayout.Preset preset, float[] out) {
        if (preset == null) {
            for (ParallelLayout.Axis axis : ParallelLayout.Axis.values()) {
                out[axis.ordinal()] = ParallelLayout.defaultFraction(null, axis);
            }
            return;
        }
        System.arraycopy(parallelFractions[preset.ordinal()], 0, out, 0, out.length);
    }
    int parallelPairAxis() { return parallelPairAxis; }
    boolean setParallelPairAxis(int axis) {
        if (axis<ParallelLayout.PAIR_AUTO||axis>ParallelLayout.PAIR_STACKED||parallelPairAxis==axis) return false;
        parallelPairAxis=axis;
        return true;
    }
    ParallelLayout.Preset parallelPreset(int tileCount) {
        return tileCount>=2&&tileCount<=4?parallelPresets[tileCount]:null;
    }
    boolean setParallelPreset(int tileCount, ParallelLayout.Preset preset) {
        if (tileCount<2||tileCount>4) return false;
        if (preset!=null&&preset.tileCount!=tileCount) return false;
        if (parallelPresets[tileCount]==preset) return false;
        parallelPresets[tileCount]=preset;
        if (tileCount==2) {
            parallelPairAxis=preset==null?ParallelLayout.PAIR_AUTO
                    :preset==ParallelLayout.Preset.PAIR_TOP_BOTTOM
                    ?ParallelLayout.PAIR_STACKED:ParallelLayout.PAIR_SIDE_BY_SIDE;
        }
        return true;
    }
    void restoreParallelPreset(int tileCount, ParallelLayout.Preset preset) {
        if (tileCount<2||tileCount>4) return;
        if (preset!=null&&preset.tileCount!=tileCount) return;
        parallelPresets[tileCount]=preset;
        if (tileCount==2) {
            parallelPairAxis=preset==null?ParallelLayout.PAIR_AUTO
                    :preset==ParallelLayout.Preset.PAIR_TOP_BOTTOM
                    ?ParallelLayout.PAIR_STACKED:ParallelLayout.PAIR_SIDE_BY_SIDE;
        }
    }
    void restoreParallelLayouts(ParallelLayoutPreferences preferences) {
        for (int count = 2; count <= 4; count++) parallelPresets[count] = null;
        parallelPairAxis = ParallelLayout.PAIR_AUTO;
        resetAllParallelFractions();
        if (preferences == null) return;
        for (int count = 2; count <= 4; count++) {
            ParallelLayout.Preset saved = ParallelLayout.Preset.byName(preferences.presetFor(count), count);
            if (saved != null) restoreParallelPreset(count, saved);
        }
        for (ParallelLayout.Preset preset : ParallelLayout.Preset.values()) {
            if (preferences.fractions.containsKey(preset.name())) {
                setParallelFractions(preset, preferences.fractionsFor(preset.name()));
            }
        }
    }
    ParallelLayoutPreferences parallelLayoutPreferences() {
        Map<Integer, String> savedPresets = new LinkedHashMap<>();
        for (int count = 2; count <= 4; count++) {
            if (parallelPresets[count] != null) savedPresets.put(count, parallelPresets[count].name());
        }
        Map<String, List<Float>> savedFractions = new LinkedHashMap<>();
        for (ParallelLayout.Preset preset : ParallelLayout.Preset.values()) {
            float[] row = parallelFractions[preset.ordinal()];
            List<Float> list = new ArrayList<>(row.length);
            for (float v : row) list.add(v);
            savedFractions.put(preset.name(), list);
        }
        return new ParallelLayoutPreferences(savedPresets, savedFractions);
    }
    void resetFractionsFor(ParallelLayout.Preset preset) {
        if (preset == null) return;
        float[] row = parallelFractions[preset.ordinal()];
        for (ParallelLayout.Axis axis : ParallelLayout.Axis.values()) {
            row[axis.ordinal()]=ParallelLayout.defaultFraction(preset, axis);
        }
    }
    boolean setParallelMode(boolean enabled) {
        if(parallelMode==enabled)return false;
        parallelMode=enabled;
        parallelControlsVisible=false;
        return true;
    }
    boolean setParallelFraction(ParallelLayout.Preset preset, ParallelLayout.Axis axis, float value) {
        if (preset == null) return false;
        float[] row = parallelFractions[preset.ordinal()];
        boolean changed = false;
        if (preset.usesTriColumns() && axis == ParallelLayout.Axis.COLUMNS) {
            float first = ParallelLayout.clampTriFirst(value);
            float second = ParallelLayout.clampTriSecond(row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()], first);
            if (row[ParallelLayout.Axis.COLUMNS.ordinal()] != first) {
                row[ParallelLayout.Axis.COLUMNS.ordinal()] = first;
                changed = true;
            }
            if (row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()] != second) {
                row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()] = second;
                changed = true;
            }
            return changed;
        }
        if (preset.usesTriColumns() && axis == ParallelLayout.Axis.SECOND_COLUMNS) {
            float second = ParallelLayout.clampTriSecond(value, row[ParallelLayout.Axis.COLUMNS.ordinal()]);
            if (row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()] == second) return false;
            row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()] = second;
            return true;
        }
        if (preset == ParallelLayout.Preset.FOUR_LEFT_MAIN && axis == ParallelLayout.Axis.TRAILING_ROWS) {
            float first = ParallelLayout.clampTriFirst(value);
            float second = ParallelLayout.clampTriSecond(row[ParallelLayout.Axis.SECOND_ROWS.ordinal()], first);
            if (row[ParallelLayout.Axis.TRAILING_ROWS.ordinal()] != first) {
                row[ParallelLayout.Axis.TRAILING_ROWS.ordinal()] = first;
                changed = true;
            }
            if (row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] != second) {
                row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] = second;
                changed = true;
            }
            return changed;
        }
        if (preset == ParallelLayout.Preset.FOUR_RIGHT_MAIN && axis == ParallelLayout.Axis.ROWS) {
            float first = ParallelLayout.clampTriFirst(value);
            float second = ParallelLayout.clampTriSecond(row[ParallelLayout.Axis.SECOND_ROWS.ordinal()], first);
            if (row[ParallelLayout.Axis.ROWS.ordinal()] != first) {
                row[ParallelLayout.Axis.ROWS.ordinal()] = first;
                changed = true;
            }
            if (row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] != second) {
                row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] = second;
                changed = true;
            }
            return changed;
        }
        if (preset.usesTriRows() && axis == ParallelLayout.Axis.SECOND_ROWS) {
            float firstRow = preset == ParallelLayout.Preset.FOUR_LEFT_MAIN
                    ? row[ParallelLayout.Axis.TRAILING_ROWS.ordinal()]
                    : row[ParallelLayout.Axis.ROWS.ordinal()];
            float second = ParallelLayout.clampTriSecond(value, firstRow);
            if (row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] == second) return false;
            row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] = second;
            return true;
        }
        float fraction = ParallelLayout.clampFraction(value);
        if (row[axis.ordinal()] == fraction) return false;
        row[axis.ordinal()] = fraction;
        return true;
    }
    boolean resetParallelAxis(ParallelLayout.Preset preset, ParallelLayout.Axis axis) {
        if (preset == null || axis == null) return false;
        if (preset.usesTriColumns() && axis.isColumn()) {
            boolean changed = setParallelFraction(preset, ParallelLayout.Axis.COLUMNS,
                    ParallelLayout.defaultFraction(preset, ParallelLayout.Axis.COLUMNS));
            changed |= setParallelFraction(preset, ParallelLayout.Axis.SECOND_COLUMNS,
                    ParallelLayout.defaultFraction(preset, ParallelLayout.Axis.SECOND_COLUMNS));
            return changed;
        }
        if (preset.usesTriRows() && !axis.isColumn()) {
            ParallelLayout.Axis firstRow = preset == ParallelLayout.Preset.FOUR_LEFT_MAIN
                    ? ParallelLayout.Axis.TRAILING_ROWS : ParallelLayout.Axis.ROWS;
            boolean changed = setParallelFraction(preset, firstRow, ParallelLayout.defaultFraction(preset, firstRow));
            changed |= setParallelFraction(preset, ParallelLayout.Axis.SECOND_ROWS,
                    ParallelLayout.defaultFraction(preset, ParallelLayout.Axis.SECOND_ROWS));
            return changed;
        }
        return setParallelFraction(preset, axis, ParallelLayout.defaultFraction(preset, axis));
    }
    boolean setParallelFractions(ParallelLayout.Preset preset, float[] values) {
        if (preset == null || values == null || values.length != ParallelLayout.Axis.values().length) return false;
        boolean changed = false;
        changed |= setParallelFraction(preset, ParallelLayout.Axis.COLUMNS, values[ParallelLayout.Axis.COLUMNS.ordinal()]);
        changed |= setParallelFraction(preset, ParallelLayout.Axis.ROWS, values[ParallelLayout.Axis.ROWS.ordinal()]);
        changed |= setParallelFraction(preset, ParallelLayout.Axis.TRAILING_ROWS, values[ParallelLayout.Axis.TRAILING_ROWS.ordinal()]);
        if (preset.usesTriColumns()) {
            changed |= setParallelFraction(preset, ParallelLayout.Axis.SECOND_COLUMNS, values[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()]);
        } else {
            float fallback = ParallelLayout.defaultFraction(preset, ParallelLayout.Axis.SECOND_COLUMNS);
            float[] row = parallelFractions[preset.ordinal()];
            if (row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()] != fallback) {
                row[ParallelLayout.Axis.SECOND_COLUMNS.ordinal()] = fallback;
                changed = true;
            }
        }
        if (preset.usesTriRows()) {
            changed |= setParallelFraction(preset, ParallelLayout.Axis.SECOND_ROWS, values[ParallelLayout.Axis.SECOND_ROWS.ordinal()]);
        } else {
            float fallback = ParallelLayout.defaultFraction(preset, ParallelLayout.Axis.SECOND_ROWS);
            float[] row = parallelFractions[preset.ordinal()];
            if (row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] != fallback) {
                row[ParallelLayout.Axis.SECOND_ROWS.ordinal()] = fallback;
                changed = true;
            }
        }
        return changed;
    }
    static float previewAlpha(float gestureAlpha,boolean visible,boolean iconCard,boolean activityPaused) { return visible&&!iconCard?gestureAlpha:0; }
    static boolean describesRailPause(boolean visible,boolean side,boolean iconCard,boolean activityPaused) { return visible&&side&&!iconCard&&activityPaused; }
    static int cardCornerRadiusDp(boolean parallelMode, boolean immersive, boolean primaryCard, boolean localImeVisible) {
        if (immersive && primaryCard) return 0;
        // Local virtual displays have no navigation-bar bottom inset; a large 18dp corner shaves
        // the bottom-left and bottom-right keys of docked keyboards.
        if (localImeVisible && (primaryCard || parallelMode)) return 4;
        if (parallelMode) return 10;
        return primaryCard ? 18 : 14;
    }
    void deferPrimaryCanvas(boolean wasPrimary) {
        deferPrimaryCanvas(wasPrimary, false);
    }
    void deferPrimaryCanvas(boolean wasPrimary, boolean hasStaleCanvas) {
        if((workspaceFullscreen||hasStaleCanvas)&&!wasPrimary)primaryCanvasRequested=true;
    }
    boolean takePrimaryCanvasRequest() {
        boolean requested=primaryCanvasRequested;
        clearPrimaryCanvasRequest();
        return requested;
    }
    void clearPrimaryCanvasRequest() { primaryCanvasRequested=false; }

    boolean setWorkspaceFullscreen(boolean value) {
        if (workspaceFullscreen == value) return false;
        workspaceFullscreen = value;
        clearPrimaryCanvasRequest();
        return true;
    }
}
