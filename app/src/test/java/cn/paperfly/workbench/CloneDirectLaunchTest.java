package cn.paperfly.workbench;

import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

public class CloneDirectLaunchTest {
    private static final BooleanSupplier UNUSED = () -> {
        throw new AssertionError("Unnecessary clone profile query");
    };

    @Test public void verifiedCloneRoutesWithoutOwnerLookup() {
        assertEquals(CloneDirectLaunch.Target.LENOVO_ZUI,
                CloneDirectLaunch.routeFor("LENOVO", "Lenovo", 0, 900, UNUSED));
        assertEquals(CloneDirectLaunch.Target.LENOVO_ZUI,
                CloneDirectLaunch.routeFor("Lenovo", null, 0, 901, UNUSED));
        assertEquals(CloneDirectLaunch.Target.VIVO_ORIGINOS,
                CloneDirectLaunch.routeFor("vivo", "vivo", 0, 999, UNUSED));
        assertEquals(CloneDirectLaunch.Target.VIVO_ORIGINOS,
                CloneDirectLaunch.routeFor("vivo", "iQOO", 0, 999, UNUSED));
        assertEquals(CloneDirectLaunch.Target.VIVO_ORIGINOS,
                CloneDirectLaunch.routeFor("iQOO", "iQOO", 0, 999, UNUSED));
        assertEquals(CloneDirectLaunch.Target.VIVO_ORIGINOS,
                CloneDirectLaunch.routeFor("unknown", "iQOO", 0, 999, UNUSED));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor("lenovo", "lenovo", 0, -1, UNUSED));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor("vivo", "vivo", -1, 999, UNUSED));
    }

    @Test public void ownerOnlyNeedsRoutingForAPackageWithAClone() {
        assertEquals(CloneDirectLaunch.Target.LENOVO_ZUI,
                CloneDirectLaunch.routeFor("LENOVO", "Lenovo", 0, 0, () -> true));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor("LENOVO", "Lenovo", 0, 0, () -> false));
        assertEquals(CloneDirectLaunch.Target.VIVO_ORIGINOS,
                CloneDirectLaunch.routeFor("vivo", "vivo", 0, 0, () -> true));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor("vivo", "vivo", 0, 0, () -> false));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor("HONOR", "HONOR", 0, 128, UNUSED));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor("Xiaomi", "Redmi", 0, 0, UNUSED));
        assertEquals(CloneDirectLaunch.Target.NONE,
                CloneDirectLaunch.routeFor(null, null, 0, 10, UNUSED));
    }

    public static final class ZuiIntent {
        public static final int ZUI_FLAG_NO_NEED_CHECK_CLONE = 8;
        int flags = 2;
        public void addZuiFlags(int value) { flags |= value; }
    }

    public static final class VivoIntent {
        int targetUserId = -10000;
        public void setTargetUserId(int value) { targetUserId = value; }
        public int getTargetUserId() { return targetUserId; }
    }

    public static final class NullVivoIntentImpl {
        public void setTargetUserId(int value) { /* mVivoIntent == null */ }
        public int getTargetUserId() { return -10000; }
    }

    @Test public void usesDeclaredZuiFlagAndPreservesOtherFlags() throws Exception {
        ZuiIntent intent = new ZuiIntent();
        CloneDirectLaunch.markUserSelected(CloneDirectLaunch.Target.LENOVO_ZUI, intent, 900);
        assertEquals(10, intent.flags);
    }

    @Test public void setsAndVerifiesVivoTargetUserId() throws Exception {
        VivoIntent cloneIntent = new VivoIntent();
        CloneDirectLaunch.markUserSelected(CloneDirectLaunch.Target.VIVO_ORIGINOS, cloneIntent, 999);
        assertEquals(999, cloneIntent.targetUserId);

        VivoIntent ownerIntent = new VivoIntent();
        CloneDirectLaunch.markUserSelected(CloneDirectLaunch.Target.VIVO_ORIGINOS, ownerIntent, 0);
        assertEquals(0, ownerIntent.targetUserId);
    }

    @Test public void nullVivoIntentBackendTriggersFallbackInsteadOfUnmarkedDispatch() throws Exception {
        assertFalse(CloneDirectLaunch.tryStart(() -> {
            CloneDirectLaunch.markUserSelected(CloneDirectLaunch.Target.VIVO_ORIGINOS, new NullVivoIntentImpl(), 999);
            throw new AssertionError("Should not reach dispatch when targetUserId did not stick");
        }));
    }

    @Test public void unavailableProfileDoesNotHideAnotherVerifiedClone() {
        List<CloneApplications.Profile> profiles = List.of(
                new CloneApplications.Profile(900, "one"), new CloneApplications.Profile(901, "two"));
        assertTrue(CloneApplications.anyPublicClone(profiles, user -> {
            if (user == 900) throw new SecurityException();
            return user == 901;
        }));
        assertFalse(CloneApplications.anyPublicClone(profiles, user -> {
            throw new ReflectiveOperationException();
        }));
        assertFalse(CloneApplications.anyPublicClone(profiles, user -> false));
    }

    @Test public void rootAndShellUseTheirOwnAttribution() {
        assertEquals("root", CloneDirectLaunch.callingPackage(0, "android"));
        assertEquals("com.android.shell", CloneDirectLaunch.callingPackage(2000, "com.android.shell"));
    }

    @Test public void missingApiBeforeStartAllowsFallback() throws Exception {
        assertFalse(CloneDirectLaunch.tryStart(() -> {
            CloneDirectLaunch.markUserSelected(CloneDirectLaunch.Target.LENOVO_ZUI, new Object(), 900);
            throw new AssertionError("Should not reach dispatch");
        }));
        assertFalse(CloneDirectLaunch.tryStart(() -> {
            CloneDirectLaunch.markUserSelected(CloneDirectLaunch.Target.VIVO_ORIGINOS, new Object(), 999);
            throw new AssertionError("Should not reach dispatch");
        }));
        assertFalse(CloneDirectLaunch.tryStart(() -> { throw new NoSuchMethodException(); }));
        assertFalse(CloneDirectLaunch.tryStart(() -> { throw new ClassNotFoundException(); }));
        assertFalse(CloneDirectLaunch.tryStart(() -> { throw new IllegalAccessException(); }));
    }

    @Test public void onlyAcceptedActivityStartsProceedToRootVerification() throws Exception {
        for (int status : new int[]{0, 2, 3}) {
            assertTrue(CloneDirectLaunch.tryStart(() -> status));
        }
        for (int status : new int[]{-94, 1, 102}) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> CloneDirectLaunch.tryStart(() -> status));
            assertTrue(failure.getMessage().contains(Integer.toString(status)));
        }
    }

    @Test public void failureAfterSubmissionNeverRequestsFallback() {
        AtomicInteger calls = new AtomicInteger();
        InvocationTargetException error = new InvocationTargetException(new SecurityException());
        assertSame(error, assertThrows(InvocationTargetException.class, () ->
                CloneDirectLaunch.tryStart(() -> {
                    calls.incrementAndGet();
                    throw error;
                })));
        assertEquals(1, calls.get());
    }
}
