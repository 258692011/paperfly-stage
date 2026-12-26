package cn.paperfly.workbench;

import org.junit.Test;

import java.lang.reflect.InvocationTargetException;

import static org.junit.Assert.*;

public final class SystemBarPanelsTest {
    public static final class Bar {
        int notifications;
        int settings;
        boolean reject;

        public void expandNotificationsPanel() { notifications++; }
        public void expandSettingsPanel(String tile) {
            assertNull(tile);
            if (reject) throw new SecurityException();
            settings++;
        }
    }

    @Test public void eachActionExpandsOnlyItsOwnPanel() throws Exception {
        Bar bar = new Bar();
        SystemBarPanels.expand(Bar.class, bar, false);
        assertEquals(1, bar.notifications);
        assertEquals(0, bar.settings);
        SystemBarPanels.expand(Bar.class, bar, true);
        assertEquals(1, bar.notifications);
        assertEquals(1, bar.settings);
    }

    @Test public void unsupportedOrRejectedQuickSettingsNeverOpensNotifications() {
        Bar bar = new Bar();
        assertThrows(NoSuchMethodException.class, () -> SystemBarPanels.expand(Object.class, bar, true));
        bar.reject = true;
        InvocationTargetException error = assertThrows(InvocationTargetException.class,
                () -> SystemBarPanels.expand(Bar.class, bar, true));
        assertTrue(error.getCause() instanceof SecurityException);
        assertEquals(0, bar.notifications);
    }
}
