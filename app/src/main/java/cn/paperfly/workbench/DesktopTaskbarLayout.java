package cn.paperfly.workbench;

/** Space for the optional PC status, in measured pixels on the current output. */
final class DesktopTaskbarLayout {
    enum Status { HIDDEN, TITLE, COUNT, FULL }

    private DesktopTaskbarLayout() {}

    static Status status(int available, int height, int titleWidth, int titleHeight,
                         int subtitleHeight, int countWidth, int fullWidth) {
        if (titleWidth > available || titleHeight > height) return Status.HIDDEN;
        if (titleHeight + subtitleHeight > height || countWidth > available) return Status.TITLE;
        return fullWidth <= available ? Status.FULL : Status.COUNT;
    }

    // Keep the task buttons reachable before granting space to power and temperature.
    static int leftBudget(int width, int tray, int margins, int buttons, int taskSlot, int tasks) {
        int remaining = width - tray - margins - buttons - Math.min(3, tasks) * taskSlot;
        return Math.max(0, Math.min(width / 4, remaining));
    }
}
