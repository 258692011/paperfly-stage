package cn.paperfly.workbench;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;

import cn.paperfly.workbench.DesktopAutoHideTaskbar.PendingTimer;
import cn.paperfly.workbench.DesktopAutoHideTaskbar.TouchDecision;
import cn.paperfly.workbench.data.WorkspaceCodec;
import cn.paperfly.workbench.model.MenuPreferences;
import cn.paperfly.workbench.model.WindowPreferences;
import cn.paperfly.workbench.model.WindowPreferences.Option;
import cn.paperfly.workbench.model.WorkspaceDefinition;
import cn.paperfly.workbench.model.WorkspaceLibrary;
import cn.paperfly.workbench.model.WorkspaceStyle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class DesktopAutoHideTaskbarTest {
    private static final float SCENE_W = 1920f;
    private static final float SCENE_BOTTOM = 1080f;
    private static final float BAR_H = 120f;
    private static final float DP = 2f;
    private static final float SLOP = 16f;

    @Test public void mouseHoverRevealsAfterDwellAndHidesAfterLeaveDelay() {
        DesktopAutoHideTaskbar bar = new DesktopAutoHideTaskbar();
        assertTrue(bar.syncActive(true));
        assertFalse(bar.isVisible());

        // Hover at bottom edge starts dwell timer.
        bar.onPointerHover(500f, SCENE_BOTTOM - 2f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 1000L);
        assertEquals(PendingTimer.DWELL_REVEAL, bar.pendingTimer());
        assertEquals(1000L + DesktopAutoHideTaskbar.HOVER_DWELL_MS, bar.pendingDeadlineMs());
        assertEquals(0f, bar.target(), 0.001f);

        // Moving away before dwell cancels timer without revealing.
        bar.onPointerHover(500f, 500f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 1050L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertEquals(0f, bar.target(), 0.001f);

        // Dwell completes -> target becomes 1 and animates open.
        bar.onPointerHover(500f, SCENE_BOTTOM - 1f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 2000L);
        bar.onTimerFired(2000L + DesktopAutoHideTaskbar.HOVER_DWELL_MS);
        assertEquals(1f, bar.target(), 0.001f);
        assertTrue(bar.needsAnimation());
        stepToCompletion(bar);
        assertEquals(1f, bar.progress(), 0.001f);
        assertEquals(BAR_H, bar.visibleHeight(BAR_H), 0.1f);
        assertTrue(bar.isInteractive(BAR_H));

        // Moving within keep slop keeps bar open.
        float insideKeep = SCENE_BOTTOM - BAR_H - DesktopAutoHideTaskbar.HOVER_KEEP_SLOP_DP * DP + 1f;
        bar.onPointerHover(500f, insideKeep, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 2500L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());

        // Leaving bar region schedules auto-hide.
        bar.onPointerHover(500f, 400f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 3000L);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        assertEquals(3000L + DesktopAutoHideTaskbar.HOVER_HIDE_DELAY_MS, bar.pendingDeadlineMs());
        bar.onTimerFired(3000L + DesktopAutoHideTaskbar.HOVER_HIDE_DELAY_MS);
        assertEquals(0f, bar.target(), 0.001f);

        // Re-entering bottom edge mid-hide immediately re-reveals without waiting for dwell.
        bar.stepAnimation(40f);
        assertTrue(bar.progress() > 0.05f);
        bar.onPointerHover(500f, SCENE_BOTTOM - 1f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 3400L);
        assertEquals(1f, bar.target(), 0.001f);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
    }

    @Test public void hoverIgnoredWhileDragging() {
        DesktopAutoHideTaskbar bar = new DesktopAutoHideTaskbar();
        bar.syncActive(true);
        bar.onPointerHover(400f, SCENE_BOTTOM - 1f, true, true, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 1000L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertEquals(0f, bar.target(), 0.001f);
    }

    @Test public void bottomEdgeSwipeTracksCommitsAndDismissesOnTapOutside() {
        DesktopAutoHideTaskbar bar = new DesktopAutoHideTaskbar();
        bar.syncActive(true);

        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(600f, SCENE_BOTTOM - 10f, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, SLOP, 1000L));
        assertTrue(bar.isTrackingOrConsuming());

        // Upward drag past slop claims gesture and tracks progress.
        assertEquals(TouchDecision.CLAIM_NOW, bar.onTouchMove(602f, SCENE_BOTTOM - 40f));
        assertTrue(bar.isTouchClaimed());
        assertTrue(bar.openedByTouch());
        assertEquals(30f / BAR_H, bar.progress(), 0.01f);

        // Pulling past commit fraction commits reveal and schedules touch auto-hide.
        assertEquals(TouchDecision.CONSUME, bar.onTouchMove(602f, SCENE_BOTTOM - 80f));
        assertTrue(bar.onTouchEnd(602f, SCENE_BOTTOM - 80f, false, 1100L));
        assertEquals(1f, bar.target(), 0.001f);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        assertEquals(1100L + DesktopAutoHideTaskbar.TOUCH_HIDE_DELAY_MS, bar.pendingDeadlineMs());
        stepToCompletion(bar);

        // Tapping inside taskbar holds it open and clears timer, then reschedules on touch end.
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(600f, SCENE_BOTTOM - 30f, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, SLOP, 2000L));
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertFalse(bar.onTouchEnd(600f, SCENE_BOTTOM - 30f, false, 2050L));
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());

        // Tapping above taskbar immediately dismisses it without consuming the app tap.
        assertEquals(TouchDecision.PASS,
                bar.onTouchDown(600f, 300f, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, SLOP, 2100L));
        assertEquals(0f, bar.target(), 0.001f);
    }

    @Test public void horizontalSwipeOrSecondPointerDoesNotReveal() {
        DesktopAutoHideTaskbar bar = new DesktopAutoHideTaskbar();
        bar.syncActive(true);

        bar.onTouchDown(500f, SCENE_BOTTOM - 10f, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, SLOP, 1000L);
        assertEquals(TouchDecision.PASS, bar.onTouchMove(550f, SCENE_BOTTOM - 14f));
        assertFalse(bar.isTrackingOrConsuming());

        bar.onTouchDown(500f, SCENE_BOTTOM - 10f, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, SLOP, 2000L);
        assertEquals(TouchDecision.CLAIM_NOW, bar.onTouchMove(500f, SCENE_BOTTOM - 40f));
        assertTrue(bar.onPointerDown());
        assertEquals(0f, bar.target(), 0.001f);
        assertEquals(TouchDecision.CONSUME, bar.onTouchMove(500f, SCENE_BOTTOM - 90f));
        assertTrue(bar.onTouchEnd(500f, SCENE_BOTTOM - 90f, false, 2100L));
        assertEquals(0f, bar.target(), 0.001f);
        stepToCompletion(bar);

        // Canceling touch tracking (e.g. when a bottom window resize grip takes the DOWN)
        // yields the gesture completely so upward resize drags are never stolen.
        bar.onTouchDown(500f, SCENE_BOTTOM - 10f, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, SLOP, 3000L);
        assertTrue(bar.isTrackingOrConsuming());
        bar.cancelTouchTracking();
        assertFalse(bar.isTrackingOrConsuming());
        assertEquals(TouchDecision.PASS, bar.onTouchMove(500f, SCENE_BOTTOM - 80f));
        assertFalse(bar.onTouchEnd(500f, SCENE_BOTTOM - 80f, false, 3100L));
        assertEquals(0f, bar.target(), 0.001f);
    }

    @Test public void menuLockKeepsRevealedBarOpenWithoutForcingHiddenBarOpen() {
        DesktopAutoHideTaskbar bar = new DesktopAutoHideTaskbar();
        bar.syncActive(true);

        // Locking while hidden (e.g. desktop settings opened from wallpaper) must NOT reveal the taskbar.
        bar.setMenuLocked(true, 1000L);
        assertEquals(0f, bar.target(), 0.001f);
        assertFalse(bar.isVisible());
        bar.setMenuLocked(false, 1200L);

        // Locking during hover dwell must cancel pending reveal so the taskbar stays hidden.
        bar.onPointerHover(300f, SCENE_BOTTOM - 1f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 1300L);
        assertEquals(PendingTimer.DWELL_REVEAL, bar.pendingTimer());
        bar.setMenuLocked(true, 1350L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        bar.onTimerFired(1300L + DesktopAutoHideTaskbar.HOVER_DWELL_MS);
        assertEquals(0f, bar.target(), 0.001f);
        assertFalse(bar.isVisible());
        bar.setMenuLocked(false, 1500L);

        // Reveal via hover, then lock while open (e.g. start menu or taskbar right-click menu).
        bar.onPointerHover(300f, SCENE_BOTTOM - 1f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 2000L);
        bar.onTimerFired(2000L + DesktopAutoHideTaskbar.HOVER_DWELL_MS);
        stepToCompletion(bar);
        bar.setMenuLocked(true, 2300L);

        // Leaving bar region while menu is locked must not hide it.
        bar.onPointerHover(300f, 200f, true, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 2400L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertEquals(1f, bar.target(), 0.001f);

        // Unlocking resumes auto-hide countdown.
        bar.setMenuLocked(false, 2500L);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        bar.onTimerFired(2500L + DesktopAutoHideTaskbar.HOVER_HIDE_DELAY_MS);
        assertEquals(0f, bar.target(), 0.001f);
    }

    @Test public void rightClickMenuMoveIntoPopupAndCloseHidesBarWithoutExtraMouseMove() {
        DesktopAutoHideTaskbar bar = new DesktopAutoHideTaskbar();
        bar.syncActive(true);

        // 1. Hover bottom edge -> reveal taskbar.
        bar.onPointerHover(320f, SCENE_BOTTOM - 1f, true, false, false, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 1000L);
        bar.onTimerFired(1000L + DesktopAutoHideTaskbar.HOVER_DWELL_MS);
        stepToCompletion(bar);
        assertEquals(1f, bar.target(), 0.001f);

        // 2. Right-click taskbar icon -> menu opens and locks overlay.
        bar.setMenuLocked(true, 1300L);

        // 3. Move pointer up into the popup menu (above taskbar) while suppressReveal is active.
        bar.onPointerHover(320f, SCENE_BOTTOM - BAR_H - 120f, true, false, true, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 1400L);
        assertEquals(1f, bar.target(), 0.001f);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());

        // 4. Click "Close window" -> menu dismisses and unlocks while pointer stays stationary.
        bar.setMenuLocked(false, 1600L);
        assertEquals(PendingTimer.AUTO_HIDE, bar.pendingTimer());
        assertEquals(1600L + DesktopAutoHideTaskbar.HOVER_HIDE_DELAY_MS, bar.pendingDeadlineMs());

        // 5. After leave delay without any further mouse move, taskbar auto-hides.
        bar.onTimerFired(1600L + DesktopAutoHideTaskbar.HOVER_HIDE_DELAY_MS);
        assertEquals(0f, bar.target(), 0.001f);
        stepToCompletion(bar);
        assertFalse(bar.isVisible());

        // Hovering bottom edge while a popover/dialog suppresses reveal must NOT pop up a hidden taskbar.
        bar.onPointerHover(320f, SCENE_BOTTOM - 1f, true, false, true, SCENE_W, SCENE_BOTTOM, BAR_H, DP, 2500L);
        assertEquals(PendingTimer.NONE, bar.pendingTimer());
        assertEquals(0f, bar.target(), 0.001f);
    }

    @Test public void schema54RoundTripMigrationAndFutureVersionProtection() throws Exception {
        WorkspaceCodec codec = new WorkspaceCodec();
        WorkspaceLibrary base = new WorkspaceLibrary(
                new WorkspaceDefinition("current", "当前工作台", Collections.emptyList(), WorkspaceStyle.DEFAULT),
                Collections.emptyList());
        MenuPreferences prefs = base.menuPreferences.withWindows(
                base.menuPreferences.windows.with(Option.AUTO_HIDE_TASKBAR, true));
        WorkspaceLibrary withAutoHide = base.withMenuPreferences(prefs);

        String encoded = codec.encode(withAutoHide);
        JSONObject json = new JSONObject(encoded);
        assertEquals(54, WorkspaceCodec.SCHEMA_VERSION);
        assertEquals(54, json.getInt("schemaVersion"));

        WorkspaceLibrary decoded = codec.decode(encoded);
        assertTrue(decoded.menuPreferences.windows.enabled(Option.AUTO_HIDE_TASKBAR));

        // Schema 53 migrates cleanly with AUTO_HIDE_TASKBAR disabled by default.
        JSONObject legacy53 = LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 53);
        WorkspaceLibrary migrated = codec.decode(legacy53.toString());
        assertFalse(migrated.menuPreferences.windows.enabled(Option.AUTO_HIDE_TASKBAR));

        // Schema 53 carrying AUTO_HIDE_TASKBAR is rejected as invalid format.
        JSONObject invalid53 = LegacyWorkspaceFixture.downgrade(new JSONObject(encoded), 53);
        invalid53.getJSONObject("menuPreferences").getJSONObject("windows")
                .put("options", new JSONArray().put("AUTO_HIDE_TASKBAR"));
        assertThrows(IOException.class, () -> codec.decode(invalid53.toString()));

        // Future schema version is rejected.
        JSONObject future = new JSONObject(encoded).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1);
        assertThrows(IOException.class, () -> codec.decode(future.toString()));
    }

    private static void stepToCompletion(DesktopAutoHideTaskbar bar) {
        for (int i = 0; i < 40 && bar.needsAnimation(); i++) {
            bar.stepAnimation(16f);
        }
        assertFalse(bar.needsAnimation());
    }
}
