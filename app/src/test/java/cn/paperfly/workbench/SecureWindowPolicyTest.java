package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SecureWindowPolicyTest {
    private static final int NOT_VISIBLE = 0x2;
    private static final int SENSITIVE = 0x40000;

    @Test public void classifiesFlagSecureAppAndSubWindowsOnVirtualDisplay() {
        assertEquals(SecureWindowPolicy.KIND_APP_WINDOW, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 1, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        assertEquals(SecureWindowPolicy.KIND_APP_WINDOW, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 1000, 1f, 600, 400, NOT_VISIBLE, SENSITIVE));
        assertEquals(SecureWindowPolicy.KIND_APP_WINDOW, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 2038, 1f, 600, 400, NOT_VISIBLE, SENSITIVE));
    }

    @Test public void classifiesSensitiveForPrivacyWithoutFlagSecure() {
        assertEquals(SecureWindowPolicy.KIND_APP_WINDOW, SecureWindowPolicy.classifyWindow(
                15, SENSITIVE, 0, 2, 1f, 800, 1200, NOT_VISIBLE, SENSITIVE));
    }

    @Test public void classifiesSecureImeDistinctlyAndMergesWithAppWindowPrecedence() {
        int ime = SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 2011, 1f, 1080, 700, NOT_VISIBLE, SENSITIVE);
        assertEquals(SecureWindowPolicy.KIND_SECURE_IME, ime);
        assertEquals(SecureWindowPolicy.KIND_SECURE_IME,
                SecureWindowPolicy.mergeKind(SecureWindowPolicy.KIND_NONE, ime));
        assertEquals(SecureWindowPolicy.KIND_APP_WINDOW,
                SecureWindowPolicy.mergeKind(ime, SecureWindowPolicy.KIND_APP_WINDOW));
    }

    @Test public void ignoresDisplayZeroInvisibleZeroSizedOrSystemChromeLayers() {
        // Physical display 0
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                0, 0, SecureWindowPolicy.FLAG_SECURE, 1, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        // Invisible via InputConfig.NOT_VISIBLE
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, NOT_VISIBLE, SecureWindowPolicy.FLAG_SECURE, 1, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        // Zero alpha
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 1, 0f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        // Empty frame
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 1, 1f, 0, 1920, NOT_VISIBLE, SENSITIVE));
        // Unprotected window
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, 0x81810120, 1, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        // Internal/system chrome window types (0, 2000 status bar, 2015 secure overlay, 2022 input sink)
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 0, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 2000, 1f, 1080, 100, NOT_VISIBLE, SENSITIVE));
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 2015, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
        assertEquals(SecureWindowPolicy.KIND_NONE, SecureWindowPolicy.classifyWindow(
                12, 0, SecureWindowPolicy.FLAG_SECURE, 2022, 1f, 1080, 1920, NOT_VISIBLE, SENSITIVE));
    }

    @Test public void trackerSuppressesUntilLeavingSecurePageOrNavigatingToNewActivity() {
        SecureWindowPolicy.Tracker tracker = new SecureWindowPolicy.Tracker();
        assertFalse(tracker.shouldShow());

        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, "com.dragon.read/.VerifyCodeActivity");
        assertTrue(tracker.shouldShow());
        assertEquals(SecureWindowPolicy.KIND_APP_WINDOW, tracker.kind());

        tracker.dismiss();
        assertFalse(tracker.shouldShow());

        // Same protected activity stays suppressed
        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, "com.dragon.read/.VerifyCodeActivity");
        assertFalse(tracker.shouldShow());

        // Navigating to a different protected activity re-arms prompt
        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, "com.dragon.read/.PayPasswordActivity");
        assertTrue(tracker.shouldShow());

        // Dismiss again, then leave protected page and come back to the same activity -> re-arms
        tracker.dismiss();
        assertFalse(tracker.shouldShow());
        tracker.observe(SecureWindowPolicy.KIND_NONE, "com.dragon.read/.MainActivity");
        assertFalse(tracker.shouldShow());
        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, "com.dragon.read/.PayPasswordActivity");
        assertTrue(tracker.shouldShow());
    }

    @Test public void dismissingSecureKeyboardDoesNotMuteProtectionOfWholePage() {
        SecureWindowPolicy.Tracker tracker = new SecureWindowPolicy.Tracker();
        String page = "example.app/.Form";
        tracker.observe(SecureWindowPolicy.KIND_SECURE_IME, page);
        tracker.dismiss();
        tracker.observe(SecureWindowPolicy.KIND_SECURE_IME, page);
        assertFalse(tracker.shouldShow());
        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, page);
        assertTrue(tracker.shouldShow());
        assertFalse(tracker.permitsPreview(tracker.previewTicket()));
        tracker.dismiss();
        tracker.observe(SecureWindowPolicy.KIND_SECURE_IME, page);
        assertTrue(tracker.shouldShow());
    }

    @Test public void queuedPreviewCannotSurviveEvenBriefProtectionOrSecureIme() {
        SecureWindowPolicy.Tracker tracker = new SecureWindowPolicy.Tracker();
        for (int kind : new int[] { SecureWindowPolicy.KIND_APP_WINDOW, SecureWindowPolicy.KIND_SECURE_IME }) {
            long queued = tracker.previewTicket();
            tracker.observe(SecureWindowPolicy.KIND_NONE, "ordinary");
            assertTrue(tracker.permitsPreview(queued));
            tracker.observe(kind, "protected");
            assertFalse(tracker.permitsPreview(queued));
            long blocked = tracker.previewTicket();
            assertFalse(tracker.permitsPreview(blocked));
            tracker.observe(SecureWindowPolicy.KIND_NONE, "ordinary");
            assertFalse(tracker.permitsPreview(queued));
            assertFalse(tracker.permitsPreview(blocked));
            assertTrue(tracker.permitsPreview(tracker.previewTicket()));
        }
    }

    @Test public void queuedPreviewStaysInvalidAcrossHandoffReclaimAndReset() {
        SecureWindowPolicy.Tracker tracker = new SecureWindowPolicy.Tracker();
        long queued = tracker.previewTicket();
        tracker.onHandoffTriggered();
        assertFalse(tracker.permitsPreview(queued));
        queued = tracker.previewTicket();
        tracker.onReclaimed();
        assertFalse(tracker.permitsPreview(queued));
        queued = tracker.previewTicket();
        tracker.reset();
        assertFalse(tracker.permitsPreview(queued));
    }

    @Test public void trackerClearsStateOnHandoffAndReclaim() {
        SecureWindowPolicy.Tracker tracker = new SecureWindowPolicy.Tracker();
        tracker.observe(SecureWindowPolicy.KIND_SECURE_IME, "com.dragon.read/.VerifyCodeActivity");
        assertTrue(tracker.shouldShow());

        tracker.onHandoffTriggered();
        assertFalse(tracker.shouldShow());
        assertEquals(SecureWindowPolicy.KIND_NONE, tracker.kind());

        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, "com.dragon.read/.VerifyCodeActivity");
        tracker.dismiss();
        tracker.onReclaimed();
        assertFalse(tracker.shouldShow());

        // If user returns before finishing verification, fresh probe shows prompt again
        tracker.observe(SecureWindowPolicy.KIND_APP_WINDOW, "com.dragon.read/.VerifyCodeActivity");
        assertTrue(tracker.shouldShow());
    }

    @Test public void dumpSecurityCheckDetectsProtectedClearAndFailsClosedWhenUnavailable() {
        String clearDump =
                "  Window #0 Window{111 u0 com.tencent.mm/.ui.LauncherUI}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true mViewVisibility=0x0\n"
                        + "    mAttrs={(0,0)(fillxfill) fl=#81810100}\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearDump, 7));
        // Wrong displayId -> fails closed (UNAVAILABLE)
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearDump, 8));
        // Display 7 must not match Display 70
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearDump.replace("mDisplayId=7", "mDisplayId=70"), 7));

        // Explicit FLAG_SECURE string
        String flagSecureDump =
                "  Window #0 Window{222 u0 com.bank.app/.LoginActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true\n"
                        + "    mAttrs={(0,0)(fillxfill) fl=#81812100 FLAG_SECURE}\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.PROTECTED,
                SecureWindowPolicy.inspectWindowDumpForDisplay(flagSecureDump, 7));

        // Hex-only FLAG_SECURE bit (0x2000) without text label
        String hexSecureDump =
                "  Window #0 Window{333 u0 com.bank.app/.PayActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true\n"
                        + "    mAttrs={(0,0)(fillxfill) fl=#01002100}\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.PROTECTED,
                SecureWindowPolicy.inspectWindowDumpForDisplay(hexSecureDump, 7));

        // Missing or empty dump -> fail closed
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(null, 7));
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay("", 7));
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearDump, 0));
    }

    @Test public void dumpSecurityCheckFailsClosedOnTruncationMissingFieldsAndHandlesMultilineSecureAndMultiWindow() {
        String clearWin =
                "  Window #0 Window{111 u0 com.example.app/.MainActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true mViewVisibility=0x0\n"
                        + "    mAttrs={(0,0)(fillxfill) fl=#81810100}\n";

        // 1. Truncated dump flag or marker -> fail closed (UNAVAILABLE) even when earlier window looked clear
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearWin, 7, true));
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearWin + "\n[输出超过上限，已截断]", 7, false));

        // 2. Missing mAttrs or unclosed mAttrs -> fail closed (UNAVAILABLE)
        String missingAttrs =
                "  Window #0 Window{112 u0 com.example.app/.MainActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(missingAttrs, 7, false));

        String unclosedAttrs =
                "  Window #0 Window{113 u0 com.example.app/.MainActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true\n"
                        + "    mAttrs={(0,0)(fillxfill) fl=LAYOUT_IN_SCREEN\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(unclosedAttrs, 7, false));

        // 3. Missing explicit visibility fields -> fail closed (UNAVAILABLE)
        String missingVisibility =
                "  Window #0 Window{114 u0 com.example.app/.MainActivity}:\n"
                        + "    mDisplayId=7\n"
                        + "    mAttrs={(0,0)(fillxfill) fl=#81810100}\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(missingVisibility, 7, false));

        // 4. Multi-line symbolic SECURE inside mAttrs -> PROTECTED (and must not confuse INSECURE)
        String multilineSecure =
                "  Window #0 Window{115 u0 com.bank.app/.VerifyActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true\n"
                        + "    mAttrs={(0,0)(fillxfill)\n"
                        + "      fl=LAYOUT_IN_SCREEN\n"
                        + "      SECURE HARDWARE_ACCELERATED\n"
                        + "    }\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.PROTECTED,
                SecureWindowPolicy.inspectWindowDumpForDisplay(multilineSecure, 7, false));

        String nonMatchingSubstring =
                "  Window #0 Window{116 u0 com.example.app/.NormalActivity}:\n"
                        + "    mDisplayId=7 mHasSurface=true isVisible=true\n"
                        + "    mAttrs={(0,0)(fillxfill) ty=BASE_APPLICATION title=INSECURE_DEMO}\n";
        assertEquals(SecureWindowPolicy.DisplaySecurityState.VERIFIED_CLEAR,
                SecureWindowPolicy.inspectWindowDumpForDisplay(nonMatchingSubstring, 7, false));

        // 5. Same display with multiple visible windows: one clear + one protected -> PROTECTED
        assertEquals(SecureWindowPolicy.DisplaySecurityState.PROTECTED,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearWin + multilineSecure, 7, false));

        // 6. Same display with one clear + one incomplete visible window -> UNAVAILABLE
        assertEquals(SecureWindowPolicy.DisplaySecurityState.UNAVAILABLE,
                SecureWindowPolicy.inspectWindowDumpForDisplay(clearWin + missingAttrs, 7, false));

        // 7. Truncated dump that already observed a protected window still reports PROTECTED
        assertEquals(SecureWindowPolicy.DisplaySecurityState.PROTECTED,
                SecureWindowPolicy.inspectWindowDumpForDisplay(multilineSecure, 7, true));
    }
}
