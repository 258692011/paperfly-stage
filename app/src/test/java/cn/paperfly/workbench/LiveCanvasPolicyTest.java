package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveCanvasPolicyTest {
    @Test public void projectionWaitIncludesTimeAlreadySpentQueryingWindowManager(){
        assertEquals(48L,LiveCanvasPolicy.remainingProjectionWaitMs(0L,37));
        assertEquals(40L,LiveCanvasPolicy.remainingProjectionWaitMs(8L,37));
        assertEquals(0L,LiveCanvasPolicy.remainingProjectionWaitMs(55L,37));
        assertEquals(16L,LiveCanvasPolicy.remainingProjectionWaitMs(8L,36));
    }

    @Test public void onlyOrdinaryAndroid16BackgroundRestoresNeedInsetsRefresh() {
        assertTrue(LiveCanvasPolicy.refreshInsetsOnResume(36, true, false, false));
        assertFalse(LiveCanvasPolicy.refreshInsetsOnResume(35, true, false, false));
        assertFalse(LiveCanvasPolicy.refreshInsetsOnResume(37, true, false, false));
        assertFalse(LiveCanvasPolicy.refreshInsetsOnResume(36, false, false, false));
        assertFalse(LiveCanvasPolicy.refreshInsetsOnResume(36, true, true, false));
        assertFalse(LiveCanvasPolicy.refreshInsetsOnResume(36, true, false, true));
    }

    @Test public void displayReplacementOnlyWaitsForTheRemainingHandoffInterval(){
        assertEquals(50,LiveCanvasPolicy.remainingSurfaceHandoffMs(0));
        assertEquals(19,LiveCanvasPolicy.remainingSurfaceHandoffMs(31));
        assertEquals(0,LiveCanvasPolicy.remainingSurfaceHandoffMs(50));
        assertEquals(0,LiveCanvasPolicy.remainingSurfaceHandoffMs(200));
    }

    @Test public void unknownAndUnverifiedDevicesDefaultToOrdinaryVirtualDisplayForImeCompatibility(){
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("HONOR",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("HONOR","HES-W00",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Xiaomi","violin",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Xiaomi","dali",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Xiaomi","piano",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Xiaomi","uke",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Xiaomi","violin",36));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB710FU",35));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB710FU",34));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Lenovo",36));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("vivo",37));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("OPPO","OPD2404",36));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB323FU",35));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB323FU",30));
    }

    @Test public void verifiedLenovoApi36TabletsKeepStableCanvasWithBilibiliException(){
        assertTrue(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB323FU",36));
        assertTrue(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB323FU",36,"tv.danmaku.bili"));
        assertFalse(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB322FC",36,"tv.danmaku.bili"));
        assertTrue(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB322FC",36,"tv.danmaku.bilibilihd"));
        assertTrue(LiveCanvasPolicy.stableCanvasAllowed("Lenovo","TB322FC",36,"com.tencent.tmgp.pubgmhd"));
        assertTrue(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Lenovo","TB322FC",36,"tv.danmaku.bili"));
    }

    @Test public void xiaomiApi37PlusBuildsReceiveTaskRevealTransition() {
        assertTrue(LiveCanvasPolicy.needsTaskRevealTransition("Xiaomi", "piano", 37));
        assertTrue(LiveCanvasPolicy.needsTaskRevealTransition("Xiaomi", "dali", 37));
        assertTrue(LiveCanvasPolicy.needsTaskRevealTransition("Xiaomi", "violin", 37));
        assertTrue(LiveCanvasPolicy.needsTaskRevealTransition("Redmi", "dali", 37));
        assertTrue(LiveCanvasPolicy.needsTaskRevealTransition("Xiaomi", "dali", 38));
        assertFalse(LiveCanvasPolicy.needsTaskRevealTransition("Xiaomi", "piano", 36));
        assertFalse(LiveCanvasPolicy.needsTaskRevealTransition("Xiaomi", "dali", 36));
        assertFalse(LiveCanvasPolicy.needsTaskRevealTransition("Honor", "piano", 37));
        assertFalse(LiveCanvasPolicy.needsTaskRevealTransition("Lenovo", "TB323FU", 37));
        assertEquals("TRANSIT_CHANGE", LiveCanvasPolicy.taskRevealTransitionField());
    }

    @Test public void xiaomiApi36PlusDetachesVirtualDisplaySurfaceBeforeResizeToPreventDisplayZeroGhost() {
        assertTrue(LiveCanvasPolicy.needsSurfaceDetachForResize("Xiaomi", 37));
        assertTrue(LiveCanvasPolicy.needsSurfaceDetachForResize("xiaomi", 36));
        assertTrue(LiveCanvasPolicy.needsSurfaceDetachForResize("Redmi", 36));
        assertTrue(LiveCanvasPolicy.needsSurfaceDetachForResize("Redmi", 37));
        assertFalse(LiveCanvasPolicy.needsSurfaceDetachForResize("Xiaomi", 35));
        assertFalse(LiveCanvasPolicy.needsSurfaceDetachForResize("HONOR", 37));
        assertFalse(LiveCanvasPolicy.needsSurfaceDetachForResize("OPPO", 37));
        assertFalse(LiveCanvasPolicy.needsSurfaceDetachForResize("Lenovo", 36));
        assertFalse(LiveCanvasPolicy.needsSurfaceDetachForResize(null, 37));
    }

    @Test public void bothBilibiliVariantsUseTheOptionalPerDisplaySizeOverride(){
        assertTrue(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Honor","HES-W00",37,"tv.danmaku.bilibilihd"));
        assertTrue(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",36,"tv.danmaku.bili"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",35,"tv.danmaku.bili"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",37,"com.tencent.mm"));
    }

    @Test public void pad7sProOverridesOnlyAppsVerifiedToFillItsPhysicalDisplay(){
        assertTrue(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",37,"com.quark.browser"));
        assertTrue(LiveCanvasPolicy.ignoreActivitySizeRestrictions("xiaomi","VIOLIN",37,"com.tencent.qqmusic"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",37,"com.aliyun.tongyi"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",37,"com.tencent.qqmusicpad"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","violin",36,"com.quark.browser"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Xiaomi","piano",37,"com.tencent.qqmusic"));
        assertFalse(LiveCanvasPolicy.ignoreActivitySizeRestrictions("Honor","violin",37,"com.quark.browser"));
    }

    @Test public void syntheticStatusBarInsetTargetsWeChatAcrossOemsOnApi34Plus() {
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("HONOR", 34, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("Honor", 36, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("honor", 37, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("OPPO", 37, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("Xiaomi", 37, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("Redmi", 37, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("OnePlus", 36, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("vivo", 37, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset("Lenovo", 36, "com.tencent.mm"));
        assertTrue(LiveCanvasPolicy.needsSyntheticStatusBarInset(null, 36, "com.tencent.mm"));

        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("HONOR", 33, "com.tencent.mm"));
        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("OPPO", 33, "com.tencent.mm"));
        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("HONOR", 30, "com.tencent.mm"));
        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("HONOR", 36, "com.tencent.mm.fake"));
        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("OPPO", 37, "tv.danmaku.bili"));
        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("HONOR", 36, null));
        assertFalse(LiveCanvasPolicy.needsSyntheticStatusBarInset("HONOR", 36, ""));

        assertTrue(LiveCanvasPolicy.prefersPortraitStatusBarInset("HONOR", 37, "com.tencent.mm"));
        assertFalse(LiveCanvasPolicy.prefersPortraitStatusBarInset("OPPO", 37, "com.tencent.mm"));
        assertFalse(LiveCanvasPolicy.prefersPortraitStatusBarInset("Xiaomi", 37, "com.tencent.mm"));
    }

    @Test public void syntheticStatusBarTopInsetRespectsHonorPortraitAndGenericOrientation() {
        // YLP-W00 (Honor MagicPad 3 Pro 13.3): landscape status bar is 78 px, portrait is 93 px.
        assertEquals(93, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(78, 93, 2136, true));
        assertEquals(93, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(93, 93, 3200, true));
        // HES-W00 (Honor WIN 8.8): landscape 80 px, portrait 120 px.
        assertEquals(120, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(80, 120, 1440, true));
        // Non-Honor device (e.g. OPPO OPD2515): prefers current virtual display orientation height.
        assertEquals(101, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(101, 105, 1514, false));
        assertEquals(105, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(0, 105, 1514, false));
        // Fallbacks when one orientation lookup is unavailable.
        assertEquals(93, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(0, 93, 2136, true));
        assertEquals(78, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(78, -1, 2136, true));
        // Invalid or empty inputs resolve to 0 (skip injection cleanly).
        assertEquals(0, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(0, 0, 2136, false));
        assertEquals(0, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(-5, -1, 2136, true));
        assertEquals(0, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(93, 93, 0, true));
        assertEquals(0, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(93, 93, -100, true));
        // Guard against corrupted dimension values exceeding 25% of display height.
        assertEquals(360, LiveCanvasPolicy.resolveSyntheticStatusBarTopInset(900, 900, 1440, true));
    }

    @Test public void insetTypeNameFormatsKnownAndFallbackTypes() {
        assertEquals("statusBars", LiveCanvasPolicy.insetTypeName(LiveCanvasPolicy.INSET_TYPE_STATUS_BARS));
        assertEquals("captionBar", LiveCanvasPolicy.insetTypeName(LiveCanvasPolicy.INSET_TYPE_CAPTION_BAR));
        assertEquals("type(8)", LiveCanvasPolicy.insetTypeName(8));
    }

    @Test public void abortsDisplayReleaseOnlyWhenInsetRemovalAndTerminationBothFail() {
        assertTrue(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(false, true));
        assertFalse(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(false, false));
        assertFalse(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(true, true));
        assertFalse(LiveCanvasPolicy.shouldAbortDisplayReleaseOnInsetFailure(true, false));
    }

    @Test public void legacyResizeReattachRestoresImeAndRecoversAcrossFaults() throws Exception {
        // 1. Detach failure: IME still restored, attachment remains true, no redundant reattach.
        boolean[] attached = {true};
        boolean[] imeRestored = {false};
        boolean[] reattachCalled = {false};
        try {
            LiveCanvasPolicy.runLegacyResizeReattach(
                    attached[0], () -> true,
                    () -> { throw new IllegalStateException("detach-fail"); },
                    () -> fail("pause must not run after detach failure"),
                    () -> fail("resize must not run after detach failure"),
                    () -> reattachCalled[0] = true,
                    v -> attached[0] = v,
                    () -> imeRestored[0] = true);
            fail("Expected detach exception");
        } catch (IllegalStateException expected) {
            assertEquals("detach-fail", expected.getMessage());
        }
        assertTrue(attached[0]);
        assertFalse(reattachCalled[0]);
        assertTrue(imeRestored[0]);

        // 2. Resize failure: surface reattached, IME still restored, primary exception propagated.
        attached[0] = true;
        imeRestored[0] = false;
        reattachCalled[0] = false;
        try {
            LiveCanvasPolicy.runLegacyResizeReattach(
                    attached[0], () -> true,
                    () -> {}, () -> {},
                    () -> { throw new IllegalStateException("resize-fail"); },
                    () -> reattachCalled[0] = true,
                    v -> attached[0] = v,
                    () -> imeRestored[0] = true);
            fail("Expected resize exception");
        } catch (IllegalStateException expected) {
            assertEquals("resize-fail", expected.getMessage());
        }
        assertTrue(attached[0]);
        assertTrue(reattachCalled[0]);
        assertTrue(imeRestored[0]);

        // 3. Reattach failure: stays detached, IME still restored, next resize retries and recovers.
        attached[0] = true;
        imeRestored[0] = false;
        try {
            LiveCanvasPolicy.runLegacyResizeReattach(
                    attached[0], () -> true,
                    () -> {}, () -> {}, () -> {},
                    () -> { throw new IllegalStateException("reattach-fail"); },
                    v -> attached[0] = v,
                    () -> imeRestored[0] = true);
            fail("Expected reattach exception");
        } catch (IllegalStateException expected) {
            assertEquals("reattach-fail", expected.getMessage());
        }
        assertFalse(attached[0]);
        assertTrue(imeRestored[0]);

        // Next resize sees detached state with valid surface and reattaches cleanly without detaching again.
        imeRestored[0] = false;
        boolean[] detachCalled = {false};
        boolean[] resizeCalled = {false};
        reattachCalled[0] = false;
        LiveCanvasPolicy.runLegacyResizeReattach(
                attached[0], () -> true,
                () -> detachCalled[0] = true,
                () -> fail("pause skipped when already detached"),
                () -> resizeCalled[0] = true,
                () -> reattachCalled[0] = true,
                v -> attached[0] = v,
                () -> imeRestored[0] = true);
        assertFalse(detachCalled[0]);
        assertTrue(resizeCalled[0]);
        assertTrue(reattachCalled[0]);
        assertTrue(attached[0]);
        assertTrue(imeRestored[0]);
    }
}
