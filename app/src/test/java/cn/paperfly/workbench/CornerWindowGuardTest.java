package cn.paperfly.workbench;

import android.os.InputConfig;
import android.view.InputWindowHandle;
import android.window.WindowInfosListener;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class CornerWindowGuardTest {
    private int changes;
    private CornerWindowGuard guard;
    private final InputWindowHandle app = window("app", 1);

    private static InputWindowHandle window(String pkg, int type) {
        InputWindowHandle handle = new InputWindowHandle(0, 0, 0, type, 1f);
        handle.packageName = pkg;
        handle.ownerUid = 10123;
        return handle;
    }

    @Before public void start() throws Exception {
        WindowInfosListener.resetTestState();
        guard = new CornerWindowGuard(() -> changes++);
    }

    @After public void finish() {
        guard.close();
        WindowInfosListener.resetTestState();
    }

    private CornerWindowGuard.Window send(InputWindowHandle... handles) {
        guard.onWindowInfosChanged(handles, null);
        return guard.current();
    }

    @Test public void stableWindowIsReusedButAnInterruptionInvalidatesAnInFlightSwipe() throws Exception {
        WindowInfosListener.setOnRegisterHook(listener -> send(app));
        guard.attach();
        CornerWindowGuard.Window first = guard.current();
        assertNotNull(first);
        assertSame(first, send(window("app", 2)));
        InputWindowHandle ime = window("keyboard", 2011);
        ime.inputConfig = InputConfig.NOT_FOCUSABLE;
        assertNull(send(ime, app));
        assertNull(send(app, ime));
        assertNotSame(first, send(app));
        assertEquals(3, changes);
        assertEquals("second", send(window("second", 1)).packageName());
        assertEquals(4, changes);
        guard.close();
        guard.close();
        assertEquals(1, WindowInfosListener.unregisterCount());
        assertEquals(0, WindowInfosListener.activeCount());
        assertNull(send(app));
        assertEquals(4, changes);
    }

    @Test public void newRegistrationRequiresFreshWindowEvenWhenTheSameAppReturns() throws Exception {
        guard.attach();
        CornerWindowGuard previous = guard;
        CornerWindowGuard.Window first = send(app);
        assertNotNull(first);
        assertTrue(previous.close());

        guard = new CornerWindowGuard(() -> changes++);
        guard.attach();
        previous.onWindowInfosChanged(new InputWindowHandle[]{app}, null);
        assertNull(previous.current());
        assertNull(guard.current());
        assertEquals(1, changes);
        CornerWindowGuard.Window second = send(app);
        assertEquals(first, second);
        assertNotSame(first, second);
        assertEquals(2, changes);
    }

    @Test public void pausesForProtectedOrAmbiguousPhysicalWindows() throws Exception {
        guard.attach();
        assertNull(send());
        assertNull(send((InputWindowHandle[]) null));
        assertNull(send(window(null, 1)));
        assertNull(send(window("another", 2), app));
        assertNull(send(window("app", 3)));
        assertNull(send(window("overlay", 2038), app));
        assertNull(send(window("ime", 2012), app));
        InputWindowHandle extra = window("app", 2);
        extra.ownerUid++;
        assertNull(send(app, extra));
        extra.ownerUid = 1010123;
        assertNull(send(extra));
        extra.inputConfig = InputConfig.NOT_FOCUSABLE;
        assertNotNull(send(app, extra));
        extra.layoutParamsFlags = SecureWindowPolicy.FLAG_SECURE;
        assertNull(send(app, extra));
        extra.layoutParamsFlags = 0;
        extra.inputConfig |= InputConfig.SENSITIVE_FOR_PRIVACY;
        assertNull(send(extra, app));
        extra.displayId = 1;
        assertNotNull(send(extra, app));
        extra.displayId = 0;
        extra.inputConfig |= InputConfig.NOT_VISIBLE;
        assertNotNull(send(app, extra));
    }

    @Test public void wallpaperContainerCannotTakeFocusButProtectionStillWins() throws Exception {
        guard.attach();
        InputWindowHandle wallpaper = window("", 0);
        wallpaper.inputConfig = InputConfig.NO_INPUT_CHANNEL;
        assertNull(send(wallpaper));
        assertSame(send(app), send(app, wallpaper));
        wallpaper.layoutParamsFlags = SecureWindowPolicy.FLAG_SECURE;
        assertNull(send(app, wallpaper));
        wallpaper.layoutParamsFlags = 0;
        wallpaper.layoutParamsType = 2011;
        assertNull(send(app, wallpaper));
    }

    @Test public void failedUnregisterIsInertAndCanBeRetried() throws Exception {
        guard.attach();
        assertNotNull(send(app));
        WindowInfosListener.setUnregisterFailure(new IllegalStateException("transient"));
        assertFalse(guard.close());
        assertNull(send(app));
        assertEquals(1, changes);
        WindowInfosListener.setUnregisterFailure(null);
        assertTrue(guard.close());
        assertEquals(0, WindowInfosListener.activeCount());
    }

    @Test public void failedRegistrationDoesNotLeaveAnActiveCallback() {
        WindowInfosListener.setOnRegisterHook(listener -> {
            send(app);
            throw new IllegalStateException("registration interrupted");
        });
        assertThrows(ReflectiveOperationException.class, guard::attach);
        assertEquals(0, WindowInfosListener.activeCount());
        assertNull(send(app));
    }
}
