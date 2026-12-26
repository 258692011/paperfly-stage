package cn.paperfly.workbench;

/** Width budget for the PC taskbar in measured pixels on the current output. */
final class DesktopTaskbarLayout {
    static final int COMPACT_BUTTON_DP = 31;
    static final int COMPACT_TASK_DP = 34;

    // Leave one task reachable; additional running and pinned icons scroll.
    static int trayBudget(int width, int margins, int controls, int firstTask) {
        return Math.max(0, width - margins - controls - firstTask);
    }

    // The bell sits beside the clock on wide screens and below it on narrow ones.
    static int clockLines(boolean wide, int height, int time, int date, int bell) {
        if (!wide) return time + bell <= height ? 1 : 0;
        if (time > height) return 0;
        return time + date <= height ? 2 : 1;
    }

    private DesktopTaskbarLayout() {}
}
