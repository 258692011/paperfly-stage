package cn.paperfly.workbench;

import cn.paperfly.workbench.model.FloatingHubConfig;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.List;
import org.junit.Test;
import static cn.paperfly.workbench.StageChromePolicy.GlobalControl.*;
import static cn.paperfly.workbench.WindowActionSpec.Command.*;
import static org.junit.Assert.*;

public final class WindowActionSpecTest {
    @Test public void oneAnchorPerModeEvenWithLegacyCornerPlacements() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            var expected = switch (mode) {
                case STAGE -> STAGE_BAR;
                case ONE_STEP -> ONE_STEP_HEADER;
                case PC_DESKTOP -> NONE; // The taskbar owns its menu.
                default -> FLOATING_HUB;
            };
            for (var placement : FloatingHubConfig.Placement.values()) {
                for (int flags = 0; flags < 16; flags++) {
                    assertEquals(expected, StageChromePolicy.globalControl(mode, (flags&1)!=0,
                            (flags&2)!=0, (flags&4)!=0, (flags&8)!=0, placement, true));
                }
            }
            assertEquals(NONE, StageChromePolicy.globalControl(mode, false,false,false,false));
        }
        assertEquals(.22f, StageChromePolicy.handleFraction(0), 0);
        assertEquals(.33f, StageChromePolicy.handleFraction(.33f), 0);
        assertEquals(.42f, StageChromePolicy.handleFraction(1), 0);
    }

    @Test public void commonKeysAndExclusiveCommandsFollowModeAndCapability() {
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            var spec = new WindowActionSpec(mode,false,false,true,true,false,false,false,false);
            assertEquals(List.of(ENLARGE, REPLACE, ACTIVE, PHYSICAL), spec.common());
            assertEquals(switch (mode) {
                case STAGE -> List.of(BACK_TO_RAIL, MERGE);
                case ONE_STEP -> List.of(SWAP_SIDE, MERGE);
                case PARALLEL -> List.of(PIN, SYNC_SCROLL, SYNC_TAP);
                case WORKBENCH_WINDOWS, OPEN_CANVAS -> List.of(WIDTH, MOVE);
                case PC_DESKTOP -> List.of(PIN, MINIMIZE, RELOAD);
                case SPATIAL_CANVAS -> List.of(SLICE);
            }, spec.specific());
            var old = new WindowActionSpec(mode,true,true,false,false,true,true,true,true);
            assertEquals(List.of(ENLARGE, REPLACE, PHYSICAL), old.common());
            assertEquals(mode == WorkspaceMode.SPATIAL_CANVAS, old.specific().contains(RESTORE_SLICE));
            assertEquals(mode == WorkspaceMode.STAGE, old.specific().contains(DIRECTED));
        }
    }

    @Test public void onlyConsecutiveNearbyTapsOnSamePairEqualizeOnce() {
        var taps = new DividerDoubleTap();
        assertFalse(taps.release(10,1,2,"a","b",300,12));
        assertFalse(taps.release(320,1,2,"a","b",300,12));
        assertFalse(taps.release(420,1,2,"b","c",300,12));
        assertFalse(taps.release(520,15,2,"b","c",300,12));
        assertTrue(taps.release(620,18,4,"b","c",300,12));
        assertFalse(taps.release(720,18,4,"b","c",300,12));
        taps.clear();
        assertFalse(taps.release(820,18,4,"b","c",300,12));
    }
}
