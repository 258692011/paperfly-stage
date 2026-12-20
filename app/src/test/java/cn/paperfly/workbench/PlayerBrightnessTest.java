package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PlayerBrightnessTest {
    @Test public void onlyBilibiliDisplaysWithCallbackSupportOptIn() {
        assertTrue(PlayerBrightness.supported(36, "tv.danmaku.bili"));
        assertTrue(PlayerBrightness.supported(37, "tv.danmaku.bilibilihd"));
        assertFalse(PlayerBrightness.supported(35, "tv.danmaku.bili"));
        assertFalse(PlayerBrightness.supported(36, "tv.danmaku.bili.other"));
        assertFalse(PlayerBrightness.supported(36, null));
    }

    @Test public void neverBlackOutHostOrRetainAnInvalidRequest() {
        for (float value : new float[]{Float.NaN, -1f, 0f, 1.01f, Float.POSITIVE_INFINITY}) {
            assertEquals(-1f, PlayerBrightness.override(value), 0f);
        }
        assertEquals(.02f, PlayerBrightness.override(.001f), 0f);
        assertEquals(.4f, PlayerBrightness.override(.4f), 0f);
        assertEquals(1f, PlayerBrightness.override(1f), 0f);
    }

    private final PlayerBrightness player = new PlayerBrightness();

    @Test public void openingTappingOrRefocusingCannotDimHost() {
        assertFalse(player.update(6, .05f, 10));
        assertEquals(-1f, player.retainOnly(6), 0f);
        player.down(6, 20, 90, 100);
        player.move(6, 21, 86, 8, 50);
        assertFalse(player.update(6, .08f, 60));
        assertEquals(-1f, player.retainOnly(6), 0f);
        assertEquals(-1f, player.retainOnly(7), 0f);
        assertFalse(player.update(6, .1f, 70));
        assertEquals(-1f, player.retainOnly(6), 0f);
    }

    private void swipe() {
        player.down(6, 20, 90, 100);
        player.move(6, 22, 70, 8, 100);
        player.move(6, 24, 50, 8, 120);
    }

    @Test public void onlyRecentPlayerChangesDuringLeftSwipeApplyAndResetIsAlwaysAllowed() {
        swipe();
        assertFalse(player.update(6, .05f, 99));
        assertFalse(player.update(7, .05f, 110));
        assertTrue(player.update(6, .8f, 110));
        assertTrue(player.update(6, .4f, 220));
        assertFalse(player.update(6, .02f, 550));
        assertEquals(.4f, player.retainOnly(6), 0f);
        assertTrue(player.update(6, 0f, 800));
        assertEquals(-1f, player.retainOnly(6), 0f);
    }

    @Test public void tappingControlsKeepsManualBrightnessUntilPlayerResetsIt() {
        swipe();
        assertTrue(player.update(6, .4f, 130));
        player.down(6, 20, 90, 100);
        assertFalse(player.update(6, .05f, 150));
        assertEquals(.4f, player.retainOnly(6), 0f);
        assertTrue(player.update(6, 0f, 160));
        assertEquals(PlayerBrightness.SYSTEM, player.retainOnly(6), 0f);
    }

    @Test public void duplicateSampleMaintainsRampWithoutReapplyingBrightness() {
        swipe();
        assertTrue(player.update(6, .4f, 130));
        assertFalse(player.update(6, .4f, 350));
        assertTrue(player.update(6, .6f, 570));
        assertEquals(.6f, player.retainOnly(6), 0f);
    }

    @Test public void invalidStartOrEmptyCanvasCannotAuthorizeBrightness() {
        player.down(6, -1, 90, 100);
        player.move(6, 0, 20, 8, 100);
        assertFalse(player.update(6, .1f, 110));
        player.down(6, 0, 90, 0);
        player.move(6, 0, 20, 8, 150);
        assertFalse(player.update(6, .1f, 160));
    }

    @Test public void followsContinuousRampAfterLiftButStopsOnResetOrDeadline() {
        swipe();
        for (int i = 1; i <= 10; i++)
            assertTrue(player.update(6, i / 12f, 120 + 200 * i));
        assertFalse(player.update(6, .05f, 2200));
        swipe();
        assertTrue(player.update(6, .3f, 160));
        assertTrue(player.update(6, 0f, 180));
        assertFalse(player.update(6, .1f, 200));
        assertEquals(-1f, player.retainOnly(6), 0f);
    }

    @Test public void leavingOrReplacingDisplayDiscardsOverrideAndLateCallbacks() {
        for (int next : new int[]{-1, 7}) {
            swipe();
            assertTrue(player.update(6, .1f, 125));
            assertEquals(-1f, player.retainOnly(next), 0f);
            assertFalse(player.update(6, .2f, 130));
            assertEquals(-1f, player.retainOnly(6), 0f);
        }
    }

    @Test public void rightSideHorizontalCancelledAndNewTouchesCannotAuthorizeChanges() {
        player.down(6, 80, 90, 100);
        player.move(6, 80, 20, 8, 100);
        assertFalse(player.update(6, .3f, 110));
        player.down(6, 20, 90, 100);
        player.move(6, 45, 88, 8, 100);
        player.move(6, 45, 10, 8, 110);
        assertFalse(player.update(6, .3f, 120));
        swipe();
        player.cancel(6);
        player.move(6, 20, 10, 8, 140);
        assertFalse(player.update(6, .3f, 150));
        swipe();
        player.down(6, 20, 90, 100);
        assertFalse(player.update(6, .3f, 150));
    }
}
