package cn.paperfly.workbench;

import cn.paperfly.workbench.external.ExternalDisplayPolicy;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import cn.paperfly.workbench.model.OutputChoice;

/** A single, bounded output request. Only Android's reported signal can acknowledge it. */
final class ExternalOutputTrial {
    static final long APPLY_MS = 6000L;
    static final long CONFIRM_MS = 15000L;
    enum State { APPLYING, CONFIRMING, KEEP, RESTORE }

    final DisplayInfo before;
    final OutputChoice choice;
    final DisplayModeInfo target;
    private final boolean confirmed;
    private State state = State.APPLYING;
    private long deadline;

    ExternalOutputTrial(DisplayInfo baseline, DisplayInfo before, OutputChoice choice, boolean confirmed, long now) {
        this.before = before;
        this.choice = choice;
        this.confirmed = confirmed;
        deadline = now + APPLY_MS;
        switch (choice.kind) {
            case SYSTEM:
                target = null; // Remove both window preferences, letting Android pick the timing.
                break;
            case MANUAL:
                target = find(before, choice.width, choice.height, choice.refreshRate, false);
                break;
            default:
                target = recommend(baseline, before, choice.kind == OutputChoice.Kind.HIGH_REFRESH);
        }
    }

    boolean available() {
        return choice.kind == OutputChoice.Kind.SYSTEM || target != null;
    }

    long remaining(long now) { return Math.max(0L, deadline - now); }

    State observe(DisplayInfo actual, long now, boolean keep) {
        if (state == State.KEEP || state == State.RESTORE) return state;
        if (!available() || actual == null || actual.displayId != before.displayId || now >= deadline) {
            return state = State.RESTORE;
        }
        if (target != null && !matches(actual, target)) {
            if (state == State.CONFIRMING) state = State.RESTORE;
            return state;
        }
        if (state == State.APPLYING) {
            if (confirmed || (target != null && matches(before, target))) return state = State.KEEP;
            deadline = now + CONFIRM_MS;
            return state = State.CONFIRMING;
        }
        if (keep) state = State.KEEP;
        return state;
    }

    /** Resolve against the current mode table. Never send an ID belonging to another display. */
    DisplayModeInfo restoreMode(DisplayInfo actual) {
        if (actual == null || actual.displayId != before.displayId) return null;
        for (DisplayModeInfo mode : actual.supportedModes) {
            if (mode != null && mode.modeId > 0 && mode.modeId == before.activeModeId && matches(before, mode)) {
                return mode;
            }
        }
        return find(actual, before.signalWidth, before.signalHeight, before.refreshRate, true);
    }

    // Manual downshifts must not redefine the monitor's native aspect or resolution.
    static DisplayModeInfo recommend(DisplayInfo baseline, DisplayInfo actual, boolean fast) {
        DisplayModeInfo preferred = ExternalDisplayPolicy.chooseOutputMode(baseline, fast);
        if (preferred != null && baseline != actual && actual.displayId == baseline.displayId) {
            DisplayModeInfo live = find(actual, preferred.width, preferred.height, preferred.refreshRate, false);
            if (live != null) return live;
        }
        return baseline == actual ? preferred : ExternalDisplayPolicy.chooseOutputMode(actual, fast);
    }

    private static DisplayModeInfo find(DisplayInfo info, int width, int height, float refresh, boolean raw) {
        for (DisplayModeInfo mode : raw ? info.supportedModes : ExternalDisplayPolicy.outputModes(info)) {
            if (mode != null && mode.modeId > 0 && mode.width == width && mode.height == height
                    && Math.round(mode.refreshRate) == Math.round(refresh)) return mode;
        }
        return null;
    }

    private static boolean matches(DisplayInfo info, DisplayModeInfo mode) {
        return info.signalWidth == mode.width && info.signalHeight == mode.height
                && Math.round(info.refreshRate) == Math.round(mode.refreshRate);
    }
}
