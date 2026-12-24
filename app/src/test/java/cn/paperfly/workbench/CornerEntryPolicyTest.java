package cn.paperfly.workbench;

import cn.paperfly.workbench.model.DesktopGestures;
import cn.paperfly.workbench.model.DesktopGestures.Scope;
import org.junit.Test;
import static org.junit.Assert.*;

public class CornerEntryPolicyTest {
    private static CornerEntryPolicy.Target app(DesktopGestures mode, String name) {
        return CornerEntryPolicy.target(mode, 7, 0, 0, true, 1, 1, name);
    }

    @Test public void onlyExplicitGlobalScopesCarryIntoOtherApps() {
        for (DesktopGestures mode : DesktopGestures.values()) {
            CornerEntryPolicy.Target home = CornerEntryPolicy.target(mode, 5, 0, 0, true, 2, 0, "home");
            if (mode == DesktopGestures.OFF) assertNull(home);
            else {
                assertTrue(home.desktop());
                assertEquals(mode, home.gestures());
            }
            CornerEntryPolicy.Target target = app(mode, "test.app");
            if (!mode.hasGlobal()) assertNull(target);
            else {
                assertFalse(target.desktop());
                assertFalse(target.gestures().three);
                assertEquals(mode.cornerScope == Scope.GLOBAL, target.gestures().corner);
                assertEquals(mode.pinchScope == Scope.GLOBAL, target.gestures().pinch);
                assertNotEquals(target, CornerEntryPolicy.target(mode, 8, 0, 0, true, 1, 1, "test.app"));
                assertNotEquals(target, app(mode, "other"));
            }
            assertFalse(DesktopGestures.of(mode.three, mode.corner, mode.pinch).hasGlobal());
        }
        assertThrows(IllegalArgumentException.class, () -> Scope.from(false, true));
    }

    @Test public void everyCombinationCanBeSelectedAndFallsBackWithoutAddingGestures() {
        for (Scope corner : Scope.values()) for (Scope pinch : Scope.values()) {
            for (boolean three : new boolean[]{false, true}) {
                DesktopGestures mode = DesktopGestures.of(three, corner, pinch);
                assertEquals(three, mode.three);
                assertEquals(corner != Scope.OFF, mode.corner);
                assertEquals(pinch != Scope.OFF, mode.pinch);
                assertEquals(corner == Scope.GLOBAL || pinch == Scope.GLOBAL, mode.hasGlobal());
                DesktopGestures fallback = mode.narrowerScope();
                assertEquals(DesktopGestures.of(three, mode.corner, mode.pinch), fallback.narrowerScope());
                assertEquals(pinch == Scope.GLOBAL && corner == Scope.GLOBAL, fallback.hasGlobal());
                assertFalse(fallback.inApps().pinch);
                assertEquals(mode.corner, fallback.corner);
                assertEquals(mode.pinch, fallback.pinch);
                assertEquals(three, fallback.three);
            }
        }
        assertEquals(DesktopGestures.CORNER, DesktopGestures.ALL_GLOBAL_CORNER.inApps());
        assertEquals(DesktopGestures.PINCH, DesktopGestures.ALL_GLOBAL_PINCH.inApps());
        assertNull(app(DesktopGestures.GLOBAL_PINCH, "cn.paperfly.workbench"));
        assertNull(app(DesktopGestures.GLOBAL_PINCH, "cn.paperfly.workbench.v2"));
    }

    @Test public void ignoresNonOwnerInvisibleOrAmbiguousTasksAndSystemPrompts() {
        DesktopGestures mode = DesktopGestures.ALL_GLOBAL_CORNER;
        for (String pkg : new String[] {null, "", "android", "cn.paperfly.workbench", "cn.paperfly.workbench.v2", "com.android.systemui",
                "com.google.android.permissioncontroller", "com.android.packageinstaller",
                "com.android.credentialmanager"}) assertNull(app(mode, pkg));
        assertNull(CornerEntryPolicy.target(mode, -1, 0, 0, true, 1, 1, "app"));
        assertNull(CornerEntryPolicy.target(mode, 2, 1, 0, true, 1, 1, "app"));
        assertNull(CornerEntryPolicy.target(mode, 2, 0, 10, true, 1, 1, "app"));
        assertNull(CornerEntryPolicy.target(mode, 2, 0, 0, false, 1, 1, "app"));
        for (int modeId : new int[]{0, 2, 3, 4, 5, 6})
            assertNull(CornerEntryPolicy.target(mode, 2, 0, 0, true, 1, modeId, "app"));
        for (int type : new int[]{0, 3, 4, 5})
            assertNull(CornerEntryPolicy.target(mode, 2, 0, 0, true, type, 1, "app"));
    }
}
