package cn.paperfly.workbench.activation;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ShizukuRecoveryTest {
    private final ShizukuRecovery<Object> recovery = new ShizukuRecovery<>();
    private final Object owner = new Object();
    private final Object helper = new Object();

    @Test public void onlyTheOriginalHelperCanClaimExactlyOnce() {
        recovery.attached(owner, helper, false);
        recovery.managerChanged(owner);
        assertFalse(recovery.claim(owner, new Object()));
        assertTrue(recovery.claim(owner, helper));
        assertFalse(recovery.claim(owner, helper));
        Object replacement = new Object();
        recovery.attached(owner, replacement, true);
        assertFalse(recovery.claim(owner, replacement));
    }

    @Test public void manualStopAndManagerChangesInvalidateTheOldService() {
        recovery.attached(owner, helper, false);
        recovery.cancel();
        assertFalse(recovery.claim(owner, helper));
        recovery.attached(owner, helper, false);
        recovery.managerChanged(null);
        assertFalse(recovery.claim(owner, helper));
        recovery.attached(owner, helper, false);
        assertFalse(recovery.claim(new Object(), helper));
        assertFalse(recovery.claim(owner, helper));
    }

    @Test public void anUnrelatedChannelIsNeverEligible() {
        assertFalse(recovery.claim(owner, helper));
        assertFalse(recovery.claim(null, null));
        recovery.attached(null, helper, false);
        assertFalse(recovery.claim(null, helper));
        recovery.attached(owner, helper, false);
        Object newer = new Object();
        recovery.attached(owner, newer, false);
        assertFalse(recovery.claim(owner, helper));
        assertTrue(recovery.claim(owner, newer));
    }
}
