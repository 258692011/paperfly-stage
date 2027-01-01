package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.List;

/** Shared command order and mode boundaries, independent of Android views. */
record WindowActionSpec(WorkspaceMode mode, boolean enlarged, boolean keepActive,
                        boolean pauseSupported, boolean physical, boolean pinned,
                        boolean split, boolean directed, boolean cropped) {
    enum Command { ENLARGE, REPLACE, ACTIVE, PHYSICAL, PIN, SYNC_SCROLL, SYNC_TAP, WIDTH, MOVE,
        SLICE, RESTORE_SLICE, MINIMIZE, RELOAD, BACK_TO_RAIL, SWAP_SIDE, MERGE, DIRECTED }

    List<Command> common() {
        return pauseSupported ? List.of(Command.ENLARGE, Command.REPLACE, Command.ACTIVE, Command.PHYSICAL)
                : List.of(Command.ENLARGE, Command.REPLACE, Command.PHYSICAL);
    }

    List<Command> specific() {
        return switch (mode) {
            case STAGE -> split ? List.of(Command.BACK_TO_RAIL, Command.MERGE, Command.DIRECTED)
                    : List.of(Command.BACK_TO_RAIL, Command.MERGE);
            case ONE_STEP -> List.of(Command.SWAP_SIDE, Command.MERGE);
            case PARALLEL -> List.of(Command.PIN, Command.SYNC_SCROLL, Command.SYNC_TAP);
            case WORKBENCH_WINDOWS, OPEN_CANVAS -> List.of(Command.WIDTH, Command.MOVE);
            case PC_DESKTOP -> List.of(Command.PIN, Command.MINIMIZE, Command.RELOAD);
            case SPATIAL_CANVAS -> cropped ? List.of(Command.SLICE, Command.RESTORE_SLICE) : List.of(Command.SLICE);
        };
    }
}
