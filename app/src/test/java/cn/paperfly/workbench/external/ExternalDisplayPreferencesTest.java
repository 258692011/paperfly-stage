package cn.paperfly.workbench.external;

import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayInfo;
import cn.paperfly.workbench.external.ExternalDisplayPolicy.DisplayModeInfo;
import java.util.Arrays;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExternalDisplayPreferencesTest {
    private static UUID key(String name, int displayId, DisplayModeInfo first, DisplayModeInfo... others) {
        java.util.List<DisplayModeInfo> modes = new java.util.ArrayList<>(Arrays.asList(others));
        modes.add(first);
        return ExternalDisplayPreferences.profileKey(new DisplayInfo(displayId, name, first.width,
                first.height, first.width, first.height, 160, first.refreshRate, first.modeId, 0, modes));
    }

    @Test public void monitorKeySurvivesHotplugAndModeChangeButSeparatesCapabilities() {
        DisplayModeInfo normal = new DisplayModeInfo(1, 3408, 2272, 60f);
        DisplayModeInfo fast = new DisplayModeInfo(2, 2560, 1440, 120f);
        UUID initial = key("Monitor", 1, normal, fast);
        assertEquals(initial, key("Monitor", 5, new DisplayModeInfo(41, 2560, 1440, 120.00001f),
                new DisplayModeInfo(42, 3408, 2272, 59.94f), normal));
        assertNotEquals(initial, key("Other monitor", 1, normal, fast));
        assertNotEquals(initial, key("Monitor", 1, normal));
        assertNotEquals(initial, key("Monitor", 1, normal, new DisplayModeInfo(2, 2560, 1440, 60f)));
    }
}
