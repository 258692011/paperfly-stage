package cn.paperfly.workbench.model;

/** Independent opt-ins, separate from the gestures inside a workspace. */
public enum DesktopGestures {
    OFF(false, false, false),
    THREE(true, false, false),
    CORNER(false, true, false),
    PINCH(false, false, true),
    THREE_CORNER(true, true, false),
    THREE_PINCH(true, false, true),
    CORNER_PINCH(false, true, true),
    ALL(true, true, true);

    public final boolean three, corner, pinch;

    DesktopGestures(boolean three, boolean corner, boolean pinch) {
        this.three = three;
        this.corner = corner;
        this.pinch = pinch;
    }

    public static DesktopGestures of(boolean three, boolean corner, boolean pinch) {
        for (DesktopGestures mode : values()) {
            if (mode.three == three && mode.corner == corner && mode.pinch == pinch) return mode;
        }
        throw new AssertionError("Missing gesture combination");
    }
}
