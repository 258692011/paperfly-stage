package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class SpatialDisplayPolicyTest {
    @Test public void onlyPublicPhysicalPresentationSinksAreEligible() {
        assertTrue(SpatialDisplayPolicy.allowed(3, true, true, false, "HDMI", true));
        assertFalse(SpatialDisplayPolicy.allowed(0, true, true, false, "HDMI", true));
        assertFalse(SpatialDisplayPolicy.allowed(3, false, true, false, "HDMI", true));
        assertFalse(SpatialDisplayPolicy.allowed(3, true, false, false, "HDMI", true));
        assertFalse(SpatialDisplayPolicy.allowed(3, true, true, true, "HDMI", true));
        assertFalse(SpatialDisplayPolicy.allowed(3, true, true, false, "OpenWorkbench 2", true));
        assertFalse(SpatialDisplayPolicy.allowed(3, true, true, false, "HDMI", false));
    }

    @Test public void unnamedSinkDoesNotOfferOrAuthorizeAMove() {
        assertFalse(SpatialDisplayPolicy.allowed(3, true, true, false, null, true));
        assertFalse(SpatialDisplayPolicy.allowed(3, true, true, false, "", true));
    }

    @Test public void requireExactSessionAndVisibleHostOnEveryScreen() {
        String name = "cn.paperfly.workbench.StageActivity";
        assertTrue(SpatialDisplayPolicy.matchesStage(18, 0, "app", 18, 0, true, "app", name));
        assertFalse(SpatialDisplayPolicy.matchesStage(18, 0, "app", 18, 1, true, "app", name));
        assertFalse(SpatialDisplayPolicy.matchesStage(18, 0, "app", 19, 0, true, "app", name));
        assertFalse(SpatialDisplayPolicy.matchesStage(18, 0, "app", 18, 0, false, "app", name));
        assertFalse(SpatialDisplayPolicy.matchesStage(18, 0, "app", 18, 0, true, "clone", name));
        assertFalse(SpatialDisplayPolicy.matchesStage(18, 0, "app", 18, 0, true, "app", "MainActivity"));
        assertFalse(SpatialDisplayPolicy.matchesStage(-1, 0, "app", -1, 0, true, "app", name));
    }
}
