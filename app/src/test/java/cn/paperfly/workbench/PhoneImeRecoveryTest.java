package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.TimeZone;
import org.junit.Test;

public class PhoneImeRecoveryTest {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    @Test
    public void supportedOnAndroid14AndAbove() {
        assertFalse(PhoneImeRecovery.supported(33));
        assertTrue(PhoneImeRecovery.supported(34));
        assertTrue(PhoneImeRecovery.supported(36));
        assertTrue(PhoneImeRecovery.supported(37));
    }

    @Test
    public void probeRemainingDelayRespectsNewTapWindow() {
        long tapAt = 10_000L;
        assertEquals(290L, PhoneImeRecovery.probeRemainingDelayMs(tapAt, tapAt + 10L, 300L));
        assertEquals(100L, PhoneImeRecovery.probeRemainingDelayMs(tapAt, tapAt + 200L, 300L));
        assertEquals(0L, PhoneImeRecovery.probeRemainingDelayMs(tapAt, tapAt + 350L, 300L));
        // Multi-window 350ms recheck must never push back a pending tap (even when an old probe returns at +680ms).
        assertEquals(290L, PhoneImeRecovery.effectiveProbeDelayMs(tapAt, tapAt + 10L, 300L, 350L));
        assertEquals(100L, PhoneImeRecovery.effectiveProbeDelayMs(tapAt, tapAt + 200L, 300L, 350L));
        assertEquals(0L, PhoneImeRecovery.effectiveProbeDelayMs(tapAt, tapAt + 680L, 300L, 350L));
    }

    @Test
    public void recoversWeChatCancelledShowAndSuppressesBlankSpaceTap() {
        String dump = buildDump(
                407, 10341, 0,
                "",
                entry(67738, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:3eabdeba",
                        "2026-12-30 15:17:41.221", 512381891L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        // Tap right before the cancelled SHOW_SOFT_INPUT -> recover!
        assertTrue(state.observe(parse(dump, 407, 0, "com.tencent.mm"),
                512381850L, 0L, 512382150L, 0L));

        // Subsequent blank-space tap with no new tracker entry -> stay closed!
        assertFalse(state.observe(parse(dump, 407, 0, "com.tencent.mm"),
                512385000L, 0L, 512385300L, 0L));

        // User dismisses keyboard and taps the same WeChat editor again -> new entry #67739 -> recover!
        String dump2 = buildDump(
                407, 10341, 0,
                "",
                entry(67738, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:3eabdeba",
                        "2026-12-30 15:17:41.221", 512381891L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
                + entry(67739, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:df1d4391",
                        "2026-12-30 15:17:48.001", 512388671L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        assertTrue(state.observe(parse(dump2, 407, 0, "com.tencent.mm"),
                512388620L, 0L, 512388920L, 0L));
    }

    @Test
    public void blankTap50msAfterUnconsumedFailedShowDoesNotClaimPriorShow() {
        // Elapsed clock (API 37): unconsumed failed show at 512381891, blank tap 50ms later at 512381941.
        String dump = buildDump(
                407, 10341, 0,
                "",
                entry(67738, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:3eabdeba",
                        "2026-12-30 15:17:41.221", 512381891L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        PhoneImeRecovery.TrackerState elapsedState = new PhoneImeRecovery.TrackerState();
        assertFalse(elapsedState.observe(parse(dump, 407, 0, "com.tencent.mm"),
                512381941L, 0L, 512382241L, 0L));

        // Wall clock fallback (API 34-36): unconsumed failed show at 15:17:41.221, blank tap 50ms later.
        String api36Dump =
                "Input Method Manager Service state:\n"
                + "  mImeTrackerService#History:\n"
                + "    mLiveEntries: 0 elements\n"
                + "    mEntries: 1 elements\n"
                + "      #42 TYPE_SHOW - STATUS_CANCEL - com.tencent.mm:1234abcd (3ms):\n"
                + "        startTime=2026-12-30 15:17:41.221 ORIGIN_CLIENT\n"
                + "        reason=SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES\n"
                + "        requestWindowName=not set\n"
                + "  UserId=0\n"
                + "    mBindingController:\n"
                + "      mCurDisplayId=0\n"
                + "    mCurClient=ClientState{b514b46 mUid=10341 mPid=15687 mSelfReportedDisplayId=12}\n";
        long entryWallMs = utcMillis(2026, 12, 30, 15, 17, 41, 221);
        PhoneImeRecovery.TrackerState wallState = new PhoneImeRecovery.TrackerState();
        assertFalse(wallState.observe(parse(api36Dump, 12, 0, "com.tencent.mm"),
                90000L, entryWallMs + 50L, 90300L, entryWallMs + 350L));
    }

    @Test
    public void recoversBilibiliAttachAbortedEvenWhenSystemServerEmitsHide() {
        // Real Xiaomi 18 failure: ATTACH_NEW_INPUT aborted, followed 5ms later by system_server TYPE_HIDE on display 0.
        String dump = buildDump(
                408, 10337, 0,
                "",
                entry(67637, "TYPE_SHOW", "STATUS_FAIL", "tv.danmaku.bili:c0cec869",
                        "2026-12-30 15:16:43.075", 512323745L, "ORIGIN_SERVER",
                        "ATTACH_NEW_INPUT PHASE_SERVER_ABORT_SHOW_IME_POST_LAYOUT", 0, 408)
                + entry(67640, "TYPE_HIDE", "STATUS_SUCCESS", "system_server:32528c4f",
                        "2026-12-30 15:16:43.080", 512323750L, "ORIGIN_SERVER",
                        "IME_REQUESTED_CHANGED_LISTENER PHASE_SERVER_NOTIFY_IME_VISIBILITY_CHANGED_FROM_CLIENT", -10000, 0)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertTrue(state.observe(parse(dump, 408, 0, "tv.danmaku.bili"),
                512323650L, 0L, 512324000L, 0L));
    }

    @Test
    public void suppressesWhenAppOrImeExplicitlyHidesAfterShowIncludingActiveImeHide() {
        // App explicitly calls HIDE_SOFT_INPUT (e.g. WeChat switching to emoji/voice panel).
        String appHideDump = buildDump(
                407, 10341, 0,
                "",
                entry(67720, "TYPE_SHOW", "STATUS_FAIL", "com.tencent.mm:cdc42dea",
                        "2026-12-30 15:17:25.062", 512365732L, "ORIGIN_SERVER",
                        "ATTACH_NEW_INPUT PHASE_SERVER_ABORT_SHOW_IME_POST_LAYOUT", 0, 407)
                + entry(67723, "TYPE_HIDE", "STATUS_TIMEOUT", "com.tencent.mm:bfda0d3f",
                        "2026-12-30 15:17:25.133", 512365803L, "ORIGIN_CLIENT",
                        "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertFalse(state.observe(parse(appHideDump, 407, 0, "com.tencent.mm"),
                512365700L, 0L, 512366000L, 0L));

        // User presses keyboard's own dismiss button (completed ORIGIN_IME hide).
        String imeHideDump = buildDump(
                407, 10341, 0,
                "",
                entry(67740, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:aaa",
                        "2026-12-30 15:17:30.000", 512370000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_SERVER_ALREADY_VISIBLE", 0, 407)
                + entry(67741, "TYPE_HIDE", "STATUS_SUCCESS", "com.bytedance.android.doubaoime:bbb",
                        "2026-12-30 15:17:30.050", 512370050L, "ORIGIN_IME",
                        "HIDE_SOFT_INPUT_FROM_IME PHASE_CLIENT_ANIMATION_FINISHED_HIDE", 0, 0)
        );
        assertFalse(state.observe(parse(imeHideDump, 407, 0, "com.tencent.mm"),
                512369950L, 0L, 512370250L, 0L));

        // Active (STATUS_RUN) ORIGIN_IME hide right after a failed SHOW must also suppress recovery.
        String activeImeHideDump = buildDump(
                407, 10341, 0,
                entry(67745, "TYPE_HIDE", "STATUS_RUN", "com.bytedance.android.doubaoime:live",
                        "2026-12-30 15:17:35.050", 512375050L, "ORIGIN_IME",
                        "HIDE_SOFT_INPUT_FROM_IME PHASE_WM_HIDE_IME_RUNNER", 0, 0),
                entry(67744, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:ccc",
                        "2026-12-30 15:17:35.000", 512375000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        assertFalse(state.observe(parse(activeImeHideDump, 407, 0, "com.tencent.mm"),
                512374950L, 0L, 512375250L, 0L));
    }

    @Test
    public void suppressesWhenShowStillActiveOrAlreadySucceeded() {
        String activeShowDump = buildDump(
                407, 10341, 0,
                entry(67750, "TYPE_SHOW", "STATUS_RUN", "com.tencent.mm:active",
                        "2026-12-30 15:18:00.100", 512400100L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_WM_SHOW_IME_RUNNER", 0, 407),
                entry(67749, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:prev",
                        "2026-12-30 15:18:00.050", 512400050L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertFalse(state.observe(parse(activeShowDump, 407, 0, "com.tencent.mm"),
                512400000L, 0L, 512400300L, 0L));

        String hostSucceededDump = buildDump(
                408, 10337, 0,
                "",
                entry(67704, "TYPE_SHOW", "STATUS_CANCEL", "tv.danmaku.bili:aaa",
                        "2026-12-30 15:17:18.109", 512358779L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_SERVER_ABORT_SHOW_IME_POST_LAYOUT", 0, 408)
                + entry(67705, "TYPE_SHOW", "STATUS_SUCCESS", "cn.paperfly.workbench:d531b13d",
                        "2026-12-30 15:17:18.399", 512359069L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT_BY_INSETS_API PHASE_CLIENT_ANIMATION_FINISHED_SHOW", 0, 0)
        );
        assertFalse(state.observe(parse(hostSucceededDump, 408, 0, "tv.danmaku.bili"),
                512358750L, 0L, 512359100L, 0L));
    }

    @Test
    public void supportsAndroid16FormatWithoutDisplayOrElapsedTimestamp() {
        String api36Dump =
                "Input Method Manager Service state:\n"
                + "  mImeTrackerService#History:\n"
                + "    mLiveEntries: 0 elements\n"
                + "    mEntries: 1 elements\n"
                + "      #42 TYPE_SHOW - STATUS_CANCEL - com.tencent.mm:1234abcd (3ms):\n"
                + "        startTime=2026-12-30 15:17:41.221 ORIGIN_CLIENT\n"
                + "        reason=SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES\n"
                + "        requestWindowName=not set\n"
                + "  UserId=0\n"
                + "    mBindingController:\n"
                + "      mCurDisplayId=0\n"
                + "    mCurClient=ClientState{b514b46 mUid=10341 mPid=15687 mSelfReportedDisplayId=12}\n";

        long entryWallMs = utcMillis(2026, 12, 30, 15, 17, 41, 221);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        // Tap happened BEFORE entryWallMs -> recover via wall clock fallback!
        assertTrue(state.observe(parse(api36Dump, 12, 0, "com.tencent.mm"),
                90000L, entryWallMs - 40L, 90300L, entryWallMs + 260L));

        // Old entry before tap -> ignore!
        PhoneImeRecovery.TrackerState fresh = new PhoneImeRecovery.TrackerState();
        assertFalse(fresh.observe(parse(api36Dump, 12, 0, "com.tencent.mm"),
                95000L, entryWallMs + 500L, 95300L, entryWallMs + 800L));
    }

    @Test
    public void rejectsWrongDisplayUserPackageOrExternalImeDisplay() {
        String dump = buildDump(
                407, 10341, 0,
                "",
                entry(100, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:aa",
                        "2026-12-30 15:17:41.221", 500000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertFalse(state.observe(parse(dump, 408, 0, "com.tencent.mm"), 499950L, 0L, 500250L, 0L));
        assertFalse(state.observe(parse(dump, 407, 10, "com.tencent.mm"), 499950L, 0L, 500250L, 0L));
        assertFalse(state.observe(parse(dump, 407, 0, "tv.danmaku.bili"), 499950L, 0L, 500250L, 0L));

        // When keyboard is configured for external app window (mCurDisplayId=407, not 0), never recover on phone!
        String localDisplayDump = buildDump(
                407, 10341, 407,
                "",
                entry(100, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:aa",
                        "2026-12-30 15:17:41.221", 500000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        assertFalse(state.observe(parse(localDisplayDump, 407, 0, "com.tencent.mm"),
                499950L, 0L, 500250L, 0L));
    }

    @Test
    public void supportsClonedUserAppInsideUserId0Controller() {
        // Dual WeChat (userId=999 -> uid=99910341) managed under IMMS UserId=0.
        String dump = buildDump(
                410, 99910341, 0,
                "",
                entry(205, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:clone",
                        "2026-12-30 15:17:41.221", 600000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 999, 410)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertTrue(state.observe(parse(dump, 410, 999, "com.tencent.mm"),
                599950L, 0L, 600250L, 0L));
    }

    @Test
    public void ignoresNonActionableRestoreReasonsAndHandlesCounterWrap() {
        String restoreOnly = buildDump(
                407, 10341, 0,
                "",
                entry(500, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:restore",
                        "2026-12-30 15:17:41.221", 700000L, "ORIGIN_SERVER",
                        "SHOW_RESTORE_IME_VISIBILITY PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        );
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertFalse(state.observe(parse(restoreOnly, 407, 0, "com.tencent.mm"),
                699950L, 0L, 700250L, 0L));

        // Handle entry #500 then simulate tracker ID reset to #3 after restart.
        String high = buildDump(407, 10341, 0, "",
                entry(500, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:a",
                        "2026-12-30 15:17:41.221", 700000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407));
        assertTrue(state.observe(parse(high, 407, 0, "com.tencent.mm"),
                699950L, 0L, 700250L, 0L));

        String wrapped = buildDump(407, 10341, 0, "",
                entry(3, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:b",
                        "2026-12-30 15:17:50.000", 709000L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407));
        assertTrue(state.observe(parse(wrapped, 407, 0, "com.tencent.mm"),
                708950L, 0L, 709250L, 0L));
    }

    @Test
    public void streamDecoderHandlesChunkSplitsTruncatedIdentityAndByteCap() {
        // 1. Cross-chunk CRLF splits decode identically to whole-line parsing.
        String normalDump = buildDump(
                407, 10341, 0,
                "",
                entry(801, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:ok",
                        "2026-12-30 15:17:41.221", 512381891L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
        ).replace("\n", "\r\n");
        PhoneImeRecovery.Snapshot splitSnap = streamDecode(normalDump, 407, 0, "com.tencent.mm",
                PhoneImeRecovery.MAX_BYTES, PhoneImeRecovery.MAX_LINE_BYTES, 7);
        assertNotNull(splitSnap);
        assertTrue(new PhoneImeRecovery.TrackerState().observe(splitSnap,
                512381850L, 0L, 512382150L, 0L));

        // 2. Truncated userId/displayId line on a DIFFERENT display must invalidate that entry (not fall back to wildcard).
        StringBuilder padding = new StringBuilder();
        for (int i = 0; i < 120; i++) padding.append(' ');
        String truncatedIdentityDump = buildDump(
                407, 10341, 0,
                "",
                "      #802 TYPE_SHOW - STATUS_CANCEL - com.tencent.mm:other (2ms):\n"
                + "        startTime=2026-12-30 15:17:41.221 (timestamp=512381891) ORIGIN_CLIENT\n"
                + "        reason=SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES\n"
                + "        userId=10 displayId=999" + padding + "\n"
        );
        PhoneImeRecovery.Snapshot truncIdSnap = streamDecode(truncatedIdentityDump, 407, 0, "com.tencent.mm",
                PhoneImeRecovery.MAX_BYTES, 100, 64);
        assertNotNull(truncIdSnap);
        assertFalse(new PhoneImeRecovery.TrackerState().observe(truncIdSnap,
                512381850L, 0L, 512382150L, 0L));

        // 3. Overlong entry header must not attach body lines to a previous entry.
        String overlongHeaderDump = buildDump(
                407, 10341, 0,
                "",
                "      #803 TYPE_SHOW - STATUS_CANCEL - com.tencent.mm:bad" + padding + " (2ms):\n"
                + "        startTime=2026-12-30 15:17:41.221 (timestamp=512381891) ORIGIN_CLIENT\n"
                + "        reason=SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES\n"
                + "        userId=0 displayId=407\n"
        );
        PhoneImeRecovery.Snapshot overlongHdrSnap = streamDecode(overlongHeaderDump, 407, 0, "com.tencent.mm",
                PhoneImeRecovery.MAX_BYTES, 100, 64);
        assertNotNull(overlongHdrSnap);
        assertFalse(new PhoneImeRecovery.TrackerState().observe(overlongHdrSnap,
                512381850L, 0L, 512382150L, 0L));

        // 4. Early EOF before UserId section -> clientMatched is false -> fails closed.
        String earlyEof = "Input Method Manager Service state:\n"
                + "  mImeTrackerService#History:\n"
                + "    mCompletedEntries: 1 elements\n"
                + entry(804, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:eof",
                        "2026-12-30 15:17:41.221", 512381891L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407);
        PhoneImeRecovery.Snapshot eofSnap = streamDecode(earlyEof, 407, 0, "com.tencent.mm",
                PhoneImeRecovery.MAX_BYTES, PhoneImeRecovery.MAX_LINE_BYTES, 32);
        assertNotNull(eofSnap);
        assertFalse(new PhoneImeRecovery.TrackerState().observe(eofSnap,
                512381850L, 0L, 512382150L, 0L));

        // 5. Total bytes exceeding cap -> fails closed with null snapshot.
        assertNull(streamDecode(normalDump, 407, 0, "com.tencent.mm", 64, 64, 32));

        // 6. Overlong unrelated line inside UserId=0 (like mFocusedWindowPerceptible) must not break mCurClient.
        String longUserLineDump = "Input Method Manager Service state:\n"
                + "  mImeTrackerService#History:\n"
                + "    mActiveEntries: 0 elements\n"
                + "    mCompletedEntries: 1 elements\n"
                + entry(805, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:ok",
                        "2026-12-30 15:17:41.221", 512381891L, "ORIGIN_CLIENT",
                        "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407)
                + "  UserId=0\n"
                + "    mBindingController:\n"
                + "      mCurDisplayId=0\n"
                + "    mFocusedWindowPerceptible={" + padding + padding + "}\n"
                + "    mCurClient=ClientState{b514b46 mUid=10341 mPid=15687 mSelfReportedDisplayId=407}\n";
        PhoneImeRecovery.Snapshot longUserSnap = streamDecode(longUserLineDump, 407, 0, "com.tencent.mm",
                PhoneImeRecovery.MAX_BYTES, 120, 64);
        assertNotNull(longUserSnap);
        assertTrue(new PhoneImeRecovery.TrackerState().observe(longUserSnap,
                512381850L, 0L, 512382150L, 0L));
    }

    private static PhoneImeRecovery.Snapshot parse(String dump, int display, int user, String pkg) {
        PhoneImeRecovery.Parser parser = new PhoneImeRecovery.Parser(display, user, pkg, UTC);
        for (String line : dump.split("\n")) {
            parser.acceptLine(line);
        }
        return parser.build();
    }

    private static PhoneImeRecovery.Snapshot streamDecode(String dump, int display, int user, String pkg,
                                                          int maxBytes, int maxLineBytes, int chunkSize) {
        byte[] all = dump.getBytes(StandardCharsets.UTF_8);
        PhoneImeRecovery.StreamDecoder decoder =
                new PhoneImeRecovery.StreamDecoder(display, user, pkg, UTC, maxBytes, maxLineBytes);
        for (int off = 0; off < all.length; off += chunkSize) {
            int len = Math.min(chunkSize, all.length - off);
            byte[] slice = new byte[len];
            System.arraycopy(all, off, slice, 0, len);
            if (!decoder.feed(slice, len)) return null;
        }
        return decoder.finish();
    }

    private static String buildDump(int display, int uid, int curDisplayId,
                                    String activeEntries, String completedEntries) {
        return "Input Method Manager Service state:\n"
                + "  mImeTrackerService#History:\n"
                + "    mActiveEntries: " + (activeEntries.isEmpty() ? "0" : "1") + " elements\n"
                + activeEntries
                + "    mCompletedEntries: 10 elements\n"
                + completedEntries
                + "  UserId=0\n"
                + "    mBindingController:\n"
                + "      mCurDisplayId=" + curDisplayId + "\n"
                + "    mCurClient=ClientState{b514b46 mUid=" + uid + " mPid=15687 mSelfReportedDisplayId=" + display + "}\n";
    }

    private static String entry(int id, String type, String status, String tag,
                                String startTime, long elapsedMs, String origin,
                                String reasonPhase, int userId, int displayId) {
        return "      #" + id + " " + type + " - " + status + " - " + tag + " (2ms):\n"
                + "        startTime=" + startTime + " (timestamp=" + elapsedMs + ") " + origin + "\n"
                + "        reason=" + reasonPhase + "\n"
                + "        userId=" + userId + " displayId=" + displayId + "\n"
                + "        requestWindowName=not set\n";
    }

    private static long utcMillis(int y, int m, int d, int h, int min, int s, int ms) {
        java.util.GregorianCalendar cal = new java.util.GregorianCalendar(UTC);
        cal.clear();
        cal.set(y, m - 1, d, h, min, s);
        cal.set(java.util.Calendar.MILLISECOND, ms);
        return cal.getTimeInMillis();
    }

    // Android 16 can cancel the tracker token before the original keyboard actually appears.
    // The first key had already arrived at +312 ms when host recovery stole focus at +607 ms.
    private static PhoneImeRecovery.Snapshot postLayoutCancel(String following) {
        String show = entry(34, "TYPE_SHOW", "STATUS_CANCEL", "qa.editor:abcd",
                "2026-12-30 15:17:41.221", 10083, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_WM_ABORT_SHOW_IME_POST_LAYOUT", 0, 407);
        String dump = buildDump(407, 10341, 0, "", show + following)
                .replace(" (timestamp=10083)", "")
                .replace("        userId=0 displayId=407\n", "");
        return parse(dump, 407, 0, "qa.editor");
    }

    @Test public void postLayoutCancellationKeepsFirstKeyConnectedAndStillRecoversIfStuck() {
        long wall = utcMillis(2026, 12, 30, 15, 17, 41, 138);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot cancelled = postLayoutCancel("");
        assertFalse(state.observe(cancelled, 10000, wall, 10610, wall + 610));
        assertTrue(PhoneImeRecovery.mayRecheck(cancelled, 10000, wall, 10610, wall + 610));
        // Only if the keyboard is still hidden will the engine make this second observation.
        assertTrue(state.observe(cancelled, 10000, wall, 10910, wall + 910));
        assertFalse(state.observe(cancelled, 10000, wall, 10911, wall + 911));
    }

    @Test public void confirmationBelongsToTheSameTapAndCancelledRequest() {
        long wall = utcMillis(2026, 12, 30, 15, 17, 41, 138);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot cancelled = postLayoutCancel("");
        assertFalse(state.observe(cancelled, 10000, wall, 10610, wall + 610));
        String newer = entry(35, "TYPE_SHOW", "STATUS_CANCEL", "qa.editor:efab",
                "2026-12-30 15:17:41.921", 10783, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_WM_ABORT_SHOW_IME_POST_LAYOUT", 0, 407);
        PhoneImeRecovery.Snapshot replaced = postLayoutCancel(newer);
        // A fresh editor opening at the last check must not lose its first key either.
        assertFalse(state.observe(replaced, 10000, wall, 10910, wall + 910));
        assertFalse(state.observe(replaced, 10700, wall + 700, 11310, wall + 1310));
        state.reset();
        assertFalse(state.observe(replaced, 10700, wall + 700, 11311, wall + 1311));
        assertTrue(state.observe(replaced, 10700, wall + 700, 11610, wall + 1610));
    }

    @Test public void wallClockOnlyTapsDoNotShareAPostLayoutConfirmation() {
        long wall = utcMillis(2026, 12, 30, 15, 17, 41, 138);
        PhoneImeRecovery.Snapshot cancelled = postLayoutCancel("");
        for (long missingElapsed : new long[] { 0, -1 }) {
            PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
            assertFalse(state.observe(cancelled, missingElapsed, wall, 0, wall + 610));
            // Both taps precede the same request, but only the second is being rechecked.
            assertFalse(state.observe(cancelled, missingElapsed, wall + 50, 0, wall + 660));
            assertTrue(state.observe(cancelled, missingElapsed, wall + 50, 0, wall + 960));
        }
    }

    @Test public void definiteFailureAtSamePhaseKeepsImmediateRecovery() {
        long wall = utcMillis(2026, 12, 30, 15, 17, 41, 138);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        String failed = entry(35, "TYPE_SHOW", "STATUS_FAIL", "qa.editor:efab",
                "2026-12-30 15:17:41.281", 10143, "ORIGIN_SERVER",
                "ATTACH_NEW_INPUT PHASE_WM_ABORT_SHOW_IME_POST_LAYOUT", 0, 407);
        assertTrue(state.observe(postLayoutCancel(failed), 10000, wall, 10610, wall + 610));
    }

    @Test public void recheckHonorsCompletionOrDismissalWhileFirstKeyIsBeingCommitted() {
        long wall = utcMillis(2026, 12, 30, 15, 17, 41, 138);
        for (boolean shown : new boolean[] { true, false }) {
            PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
            assertFalse(state.observe(postLayoutCancel(""), 10000, wall, 10610, wall + 610));
            String later = entry(35, shown ? "TYPE_SHOW" : "TYPE_HIDE", "STATUS_SUCCESS",
                    "qa.editor:efab", "2026-12-30 15:17:41.921", 10783, "ORIGIN_CLIENT",
                    shown ? "SHOW_SOFT_INPUT" : "HIDE_SOFT_INPUT", 0, 407);
            assertFalse(state.observe(postLayoutCancel(later), 10000, wall, 10910, wall + 910));
            assertFalse(state.observe(postLayoutCancel(""), 10000, wall, 10912, wall + 912));
        }
    }

    @Test public void slowSearchCanFailAfterInitialLayoutButIsOnlyRecoveredOnce() {
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot empty = parse(buildDump(407, 10341, 0, "", ""), 407, 0, "qa.editor");
        long tap = 512381000L;
        assertFalse(state.observe(empty, tap, 0, tap + 300, 0));
        assertTrue(PhoneImeRecovery.mayRecheck(empty, tap, 0, tap + 300, 0));
        assertFalse(PhoneImeRecovery.mayRecheck(null, tap, 0, tap + 300, 0));
        assertFalse(PhoneImeRecovery.mayRecheck(empty, tap, 0, tap + 1000, 0));
        String failed = entry(92, "TYPE_SHOW", "STATUS_FAIL", "qa.editor:a",
                "2026-12-30 15:17:41.221", tap + 450, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 407);
        PhoneImeRecovery.Snapshot late = parse(buildDump(407, 10341, 0, "", failed), 407, 0, "qa.editor");
        assertTrue(state.observe(late, tap, 0, tap + 700, 0));
        assertFalse(state.observe(late, tap, 0, tap + 701, 0));
    }

    @Test public void recheckEndsOnSuccessOrAnExplicitDismissal() {
        for (String origin : new String[]{"ORIGIN_IME", "ORIGIN_CLIENT", "ORIGIN_SERVER"}) {
            boolean shown = "ORIGIN_SERVER".equals(origin);
            String record = entry(91, shown ? "TYPE_SHOW" : "TYPE_HIDE", "STATUS_SUCCESS",
                    "qa.editor:1", "2026-12-30 15:17:41.221", 512381120L, origin,
                    shown ? "SHOW_SOFT_INPUT" : "HIDE_SOFT_INPUT", 0, 407);
            PhoneImeRecovery.Snapshot result = parse(buildDump(407, 10341, 0, "", record), 407, 0, "qa.editor");
            assertFalse(PhoneImeRecovery.mayRecheck(result, 512381000L, 0, 512381300L, 0));
            assertTrue(PhoneImeRecovery.mayRecheck(result, 512381200L, 0, 512381500L, 0));
        }
    }

    @Test public void activeShowAtFirstCheckMayBeCancelledByFinalCheck() {
        long tap = 512400000L;
        String pending = entry(21, "TYPE_SHOW", "STATUS_RUN", "qa.editor:1",
                "2026-12-30 15:18:00.100", tap + 440, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_WM_SHOW_IME_RUNNER", 0, 407);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot active = parse(buildDump(407, 10341, 0, pending, ""), 407, 0, "qa.editor");
        assertTrue(active.activeShow);
        assertFalse(state.observe(active, tap, 0, tap + 500, 0));
        assertTrue(PhoneImeRecovery.mayRecheck(active, tap, 0, tap + 500, 0));
        PhoneImeRecovery.Snapshot cancelled = parse(buildDump(407, 10341, 0, "",
                pending.replace("STATUS_RUN", "STATUS_CANCEL")), 407, 0, "qa.editor");
        assertTrue(state.observe(cancelled, tap, 0, tap + 800, 0));
        assertFalse(state.observe(cancelled, tap, 0, tap + 801, 0));
    }

    @Test public void staleActiveHideOrShowFromPriorInteractionDoesNotBlockNewTap() {
        // Real Xiaomi 18 HyperOS 4 / API 37 failure: a prior client TYPE_HIDE stays in mActiveEntries
        // for 10s until STATUS_TIMEOUT, while the user taps WeChat search again 2s later.
        long priorHideAt = 519353031L;
        long tapAt = 519356000L;
        String staleActiveHide = entry(68677, "TYPE_HIDE", "STATUS_RUN", "com.tencent.mm:7f6ba883",
                "2026-12-31 01:13:52.361", priorHideAt, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 438);
        String newCancelledShow = entry(68692, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:4806678a",
                "2026-12-31 01:13:55.396", tapAt + 66L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 438);
        PhoneImeRecovery.Snapshot snap = parse(
                buildDump(438, 10341, 0, staleActiveHide, newCancelledShow), 438, 0, "com.tencent.mm");
        assertTrue(snap.activeHide);
        assertTrue(PhoneImeRecovery.mayRecheck(snap, tapAt, 0, tapAt + 500L, 0));
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        assertTrue(state.observe(snap, tapAt, 0, tapAt + 500L, 0));

        // Same for a stale active SHOW from a prior interaction that lingered until 10s timeout.
        String staleActiveShow = entry(68678, "TYPE_SHOW", "STATUS_RUN", "com.tencent.mm:b5249bbe",
                "2026-12-31 01:13:52.400", priorHideAt + 39L, "ORIGIN_SERVER",
                "ATTACH_NEW_INPUT PHASE_WM_SHOW_IME_RUNNER", 0, 438);
        String secondCancelledShow = entry(68693, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:d1642beb",
                "2026-12-31 01:13:56.669", tapAt + 1338L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 438);
        PhoneImeRecovery.Snapshot snap2 = parse(
                buildDump(438, 10341, 0, staleActiveShow, secondCancelledShow), 438, 0, "com.tencent.mm");
        assertTrue(snap2.activeShow);
        assertTrue(state.observe(snap2, tapAt + 1250L, 0, tapAt + 1750L, 0));
    }

    @Test public void activeEntryTapBoundaryAndCoexistenceWithNewActiveShow() {
        long tapAt = 519360000L;
        String hideBeforeTap = entry(68700, "TYPE_HIDE", "STATUS_RUN", "com.tencent.mm:old",
                "2026-12-31 01:14:00.000", tapAt - 1L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 438);
        String failedShow = entry(68701, "TYPE_SHOW", "STATUS_CANCEL", "com.tencent.mm:new",
                "2026-12-31 01:14:00.050", tapAt + 50L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 438);

        // tap - 1ms stale active HIDE must not block recovery.
        PhoneImeRecovery.Snapshot beforeTap = parse(
                buildDump(438, 10341, 0, hideBeforeTap, failedShow), 438, 0, "com.tencent.mm");
        assertTrue(PhoneImeRecovery.mayRecheck(beforeTap, tapAt, 0, tapAt + 500L, 0));
        assertTrue(new PhoneImeRecovery.TrackerState().observe(beforeTap, tapAt, 0, tapAt + 500L, 0));

        // Active HIDE right at tap time must block both recheck and recovery.
        String hideAtTap = entry(68702, "TYPE_HIDE", "STATUS_RUN", "com.tencent.mm:at",
                "2026-12-31 01:14:00.001", tapAt, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 438);
        PhoneImeRecovery.Snapshot atTap = parse(
                buildDump(438, 10341, 0, hideAtTap, failedShow), 438, 0, "com.tencent.mm");
        assertFalse(PhoneImeRecovery.mayRecheck(atTap, tapAt, 0, tapAt + 500L, 0));
        assertFalse(new PhoneImeRecovery.TrackerState().observe(atTap, tapAt, 0, tapAt + 500L, 0));

        // Coexistence: stale active HIDE + in-flight new SHOW defers recovery until that SHOW cancels.
        String inflightShow = entry(68703, "TYPE_SHOW", "STATUS_RUN", "com.tencent.mm:inflight",
                "2026-12-31 01:14:00.100", tapAt + 100L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_WM_SHOW_IME_RUNNER", 0, 438);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot coexisting = parse(
                buildDump(438, 10341, 0, hideBeforeTap + inflightShow, failedShow), 438, 0, "com.tencent.mm");
        assertTrue(PhoneImeRecovery.mayRecheck(coexisting, tapAt, 0, tapAt + 500L, 0));
        assertFalse(state.observe(coexisting, tapAt, 0, tapAt + 500L, 0));

        PhoneImeRecovery.Snapshot afterCancel = parse(
                buildDump(438, 10341, 0, hideBeforeTap, failedShow + inflightShow.replace("STATUS_RUN", "STATUS_CANCEL")),
                438, 0, "com.tencent.mm");
        assertTrue(state.observe(afterCancel, tapAt, 0, tapAt + 800L, 0));
        assertFalse(state.observe(afterCancel, tapAt, 0, tapAt + 801L, 0));
    }

    @Test public void recoversStuckClientHideWhenUserTapsNonEditorInsideApp() {
        // Real Xiaomi 18 HyperOS 4 failure: app requests HIDE_SOFT_INPUT or HIDE_CLOSE_CURRENT_SESSION
        // when user taps outside the editor inside the app, but the hide hangs in mActiveEntries for 10s.
        long tapAt = 519400000L;
        String stuckHide = entry(69467, "TYPE_HIDE", "STATUS_RUN", "com.xunmeng.pinduoduo:8489f4fd",
                "2026-12-31 02:14:17.849", tapAt + 35L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 459);
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot snap = parse(
                buildDump(459, 10333, 0, stuckHide, ""), 459, 0, "com.xunmeng.pinduoduo");
        assertTrue(state.observeHide(snap, tapAt, 0, tapAt + 220L, 0));
        // Monotonic watermark prevents re-hiding from the same entry on a later tap.
        assertFalse(state.observeHide(snap, tapAt, 0, tapAt + 221L, 0));

        // If a newer SHOW follows the HIDE, do not hide the keyboard.
        String closeSessionHide = entry(69485, "TYPE_HIDE", "STATUS_RUN", "com.t3tools.t3code:5e91e06a",
                "2026-12-31 02:14:24.651", tapAt + 5000L, "ORIGIN_CLIENT",
                "HIDE_CLOSE_CURRENT_SESSION PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 459);
        String newerShow = entry(69486, "TYPE_SHOW", "STATUS_RUN", "com.t3tools.t3code:newshow",
                "2026-12-31 02:14:24.700", tapAt + 5049L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_WM_SHOW_IME_RUNNER", 0, 459);
        PhoneImeRecovery.Snapshot superseded = parse(
                buildDump(459, 10333, 0, closeSessionHide + newerShow, ""), 459, 0, "com.t3tools.t3code");
        PhoneImeRecovery.TrackerState vetoState = new PhoneImeRecovery.TrackerState();
        assertFalse(vetoState.observeHide(superseded, tapAt + 4980L, 0, tapAt + 5200L, 0));
        // Once vetoed by a newer SHOW, the same HIDE id must not fire even if SHOW leaves the snapshot.
        PhoneImeRecovery.Snapshot hideAlone = parse(
                buildDump(459, 10333, 0, closeSessionHide, ""), 459, 0, "com.t3tools.t3code");
        assertFalse(vetoState.observeHide(hideAlone, tapAt + 4980L, 0, tapAt + 5250L, 0));
        // Standalone HIDE_CLOSE_CURRENT_SESSION on a fresh tracker recovers.
        assertTrue(new PhoneImeRecovery.TrackerState().observeHide(hideAlone, tapAt + 4980L, 0, tapAt + 5250L, 0));
    }

    @Test public void observeHideEnforcesStatusClientMatchAndWatermarkEdges() {
        long tapAt = 519410000L;
        String successHide = entry(70001, "TYPE_HIDE", "STATUS_SUCCESS", "com.xunmeng.pinduoduo:ok",
                "2026-12-31 02:15:00.040", tapAt + 40L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_ANIMATION_FINISHED_HIDE", 0, 459);
        String otherHide = entry(70002, "TYPE_HIDE", "STATUS_UNKNOWN", "com.xunmeng.pinduoduo:unk",
                "2026-12-31 02:15:00.045", tapAt + 45L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 459);
        String failedHide = entry(70003, "TYPE_HIDE", "STATUS_FAIL", "com.xunmeng.pinduoduo:fail",
                "2026-12-31 02:15:00.050", tapAt + 50L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_SERVER_UPDATE_CLIENT_VISIBILITY", 0, 459);

        // Completed SUCCESS / OTHER must not trigger hide recovery.
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(459, 10333, 0, "", successHide + otherHide), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));

        // Completed FAIL / TIMEOUT triggers hide recovery, unless client mismatches or dump truncated.
        assertTrue(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(459, 10333, 0, "", failedHide), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(460, 10333, 0, "", failedHide), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(459, 110333, 0, "", failedHide), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));
        String truncated = "Input Method Manager Service state:\n  mImeTrackerService#History:\n"
                + "    mActiveEntries: 0 elements\n    mCompletedEntries: 1 elements\n" + failedHide;
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(truncated, 459, 0, "com.xunmeng.pinduoduo"), tapAt, 0, tapAt + 220L, 0));

        // Hide before tap must not fire.
        String oldHide = entry(70000, "TYPE_HIDE", "STATUS_RUN", "com.xunmeng.pinduoduo:old",
                "2026-12-31 02:14:59.999", tapAt - 1L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 459);
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(459, 10333, 0, oldHide, ""), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));

        // Completed SHOW after active HIDE, and active SHOW after completed HIDE, both suppress hide.
        String activeHide = entry(70010, "TYPE_HIDE", "STATUS_RUN", "com.xunmeng.pinduoduo:ah",
                "2026-12-31 02:15:00.040", tapAt + 40L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES", 0, 459);
        String completedShow = entry(70011, "TYPE_SHOW", "STATUS_SUCCESS", "com.xunmeng.pinduoduo:cs",
                "2026-12-31 02:15:00.080", tapAt + 80L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_CLIENT_ANIMATION_FINISHED_SHOW", 0, 459);
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(459, 10333, 0, activeHide, completedShow), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));
        String activeShow = entry(70012, "TYPE_SHOW", "STATUS_RUN", "com.xunmeng.pinduoduo:as",
                "2026-12-31 02:15:00.090", tapAt + 90L, "ORIGIN_CLIENT",
                "SHOW_SOFT_INPUT PHASE_WM_SHOW_IME_RUNNER", 0, 459);
        assertFalse(new PhoneImeRecovery.TrackerState().observeHide(
                parse(buildDump(459, 10333, 0, activeShow, failedHide), 459, 0, "com.xunmeng.pinduoduo"),
                tapAt, 0, tapAt + 220L, 0));

        // Tracker id rollback and explicit reset allow handling lower ids again.
        PhoneImeRecovery.TrackerState state = new PhoneImeRecovery.TrackerState();
        PhoneImeRecovery.Snapshot s1 = parse(
                buildDump(459, 10333, 0, "", failedHide), 459, 0, "com.xunmeng.pinduoduo");
        assertTrue(state.observeHide(s1, tapAt, 0, tapAt + 220L, 0));
        String wrappedHide = entry(12, "TYPE_HIDE", "STATUS_FAIL", "com.xunmeng.pinduoduo:wrap",
                "2026-12-31 02:15:00.050", tapAt + 50L, "ORIGIN_CLIENT",
                "HIDE_SOFT_INPUT PHASE_SERVER_UPDATE_CLIENT_VISIBILITY", 0, 459);
        PhoneImeRecovery.Snapshot wrapped = parse(
                buildDump(459, 10333, 0, "", wrappedHide), 459, 0, "com.xunmeng.pinduoduo");
        assertTrue(state.observeHide(wrapped, tapAt, 0, tapAt + 220L, 0));
        state.reset();
        assertTrue(state.observeHide(s1, tapAt, 0, tapAt + 220L, 0));
    }
}
