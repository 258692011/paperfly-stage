package cn.paperfly.workbench;

import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

public class LenovoCloneLaunchTest {
    private static final BooleanSupplier UNUSED = () -> {
        throw new AssertionError("Unnecessary clone profile query");
    };

    @Test public void verifiedLenovoCloneDoesNotDependOnProfileNumberOrOwnerLookup() {
        assertTrue(LenovoCloneLaunch.shouldRoute("LENOVO", 0, 900, UNUSED));
        assertTrue(LenovoCloneLaunch.shouldRoute("Lenovo", 0, 901, UNUSED));
        assertTrue(LenovoCloneLaunch.shouldRoute("lenovo", 0, 10, UNUSED));
        assertFalse(LenovoCloneLaunch.shouldRoute("lenovo", 0, -1, UNUSED));
    }

    @Test public void ownerOnlyNeedsRoutingForAPackageWithAClone() {
        assertTrue(LenovoCloneLaunch.shouldRoute("LENOVO", 0, 0, () -> true));
        assertFalse(LenovoCloneLaunch.shouldRoute("LENOVO", 0, 0, () -> false));
        assertFalse(LenovoCloneLaunch.shouldRoute("HONOR", 0, 128, UNUSED));
        assertFalse(LenovoCloneLaunch.shouldRoute("Xiaomi", 0, 0, UNUSED));
        assertFalse(LenovoCloneLaunch.shouldRoute(null, 0, 10, UNUSED));
    }

    public static final class ZuiIntent {
        public static final int ZUI_FLAG_NO_NEED_CHECK_CLONE = 8;
        int flags = 2;
        public void addZuiFlags(int value) { flags |= value; }
    }

    @Test public void usesDeclaredZuiFlagAndPreservesOtherFlags() throws Exception {
        ZuiIntent intent = new ZuiIntent();
        LenovoCloneLaunch.markUserSelected(intent);
        assertEquals(10, intent.flags);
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
        assertEquals("root", LenovoCloneLaunch.callingPackage(0, "android"));
        assertEquals("com.android.shell", LenovoCloneLaunch.callingPackage(2000, "com.android.shell"));
    }

    @Test public void missingApiBeforeStartAllowsFallback() throws Exception {
        assertFalse(LenovoCloneLaunch.tryStart(() -> {
            LenovoCloneLaunch.markUserSelected(new Object());
            throw new AssertionError("Should not reach dispatch");
        }));
        assertFalse(LenovoCloneLaunch.tryStart(() -> { throw new NoSuchMethodException(); }));
        assertFalse(LenovoCloneLaunch.tryStart(() -> { throw new ClassNotFoundException(); }));
        assertFalse(LenovoCloneLaunch.tryStart(() -> { throw new IllegalAccessException(); }));
    }

    @Test public void onlyAcceptedActivityStartsProceedToRootVerification() throws Exception {
        for (int status : new int[]{0, 2, 3}) {
            assertTrue(LenovoCloneLaunch.tryStart(() -> status));
        }
        for (int status : new int[]{-94, 1, 102}) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> LenovoCloneLaunch.tryStart(() -> status));
            assertTrue(failure.getMessage().contains(Integer.toString(status)));
        }
    }

    @Test public void failureAfterSubmissionNeverRequestsFallback() {
        AtomicInteger calls = new AtomicInteger();
        InvocationTargetException error = new InvocationTargetException(new SecurityException());
        assertSame(error, assertThrows(InvocationTargetException.class, () ->
                LenovoCloneLaunch.tryStart(() -> {
                    calls.incrementAndGet();
                    throw error;
                })));
        assertEquals(1, calls.get());
    }
}
