package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.WorkspaceStyle;
import org.junit.Test;

import static org.junit.Assert.*;

public class ViewportPlannerTest {
    @Test public void alignedPhoneTurnRetainsOnlySafeReadingScale() {
        CanvasSize wide = CanvasSize.nativeDisplay(2436, 1228, 517);
        assertTrue(ViewportPlanner.canRetainAlignedDensity(wide, 497, 2436, 1120, 480));
        assertFalse(ViewportPlanner.canRetainAlignedDensity(wide, 410, 2436, 1120, 480));
        assertFalse(ViewportPlanner.canRetainAlignedDensity(wide, 497, 2560, 1800, 320));
        assertFalse(ViewportPlanner.canRetainAlignedDensity(wide, 530, 2436, 1120, 480));
        assertFalse(ViewportPlanner.canRetainAlignedDensity(
                CanvasSize.nativeDisplay(1120, 2436, 497), 517, 1120, 2436, 480));
    }

    @Test public void spatialProfileTurnsTheCanvasWithoutOverridingGameRestrictions() {
        AppCapabilitySignals game = new AppCapabilitySignals("game", "game/.Main",
                false, true, false, false, true, 35, 0);
        for (int width : new int[]{490, 1620}) {
            for (AppDisplayProfile.Mode mode : AppDisplayProfile.Mode.values()) {
                ViewportPlanner.Plan plan = ViewportPlanner.plan(width, 1148, width, 1148,
                        1920, 1350, 240, true, true, "generic", "pad", 36, game,
                        AppDisplayProfile.DEFAULT.withMode(mode), null, CanvasSize.DEFAULT_MAX_EDGE, true);
                float ratio = switch (mode) {
                    case PORTRAIT -> 9f / 16;
                    case MODERATE -> 3f / 4;
                    case LANDSCAPE -> 16f / 9;
                    default -> width / 1148f;
                };
                assertEquals(mode.name(), ratio, (float) plan.canvas().width / plan.canvas().height, .006f);
                assertFalse(plan.ignoreSizeRestrictions());
                assertTrue(ViewportPlanner.keepSpatialCanvas(true, false, false, mode, plan.shape(), plan.tier()));
                assertFalse(ViewportPlanner.keepSpatialCanvas(true, true, false, mode, plan.shape(), plan.tier()));
                assertFalse(ViewportPlanner.keepSpatialCanvas(true, false, true, mode, plan.shape(), plan.tier()));
            }
        }
    }

    @Test public void spatialEntryHonorsAnExplicitShapeButRetainsAutomaticAndNativeCanvases() {
        AppCapabilityProfiler.Tier tier = AppCapabilityProfiler.Tier.STRICT_PORTRAIT;
        assertFalse(ViewportPlanner.keepSpatialCanvas(true, false, false, AppDisplayProfile.Mode.PORTRAIT,
                ViewportPlanner.Shape.FULL_PANE, tier));
        assertTrue(ViewportPlanner.keepSpatialCanvas(true, false, false, AppDisplayProfile.Mode.AUTO,
                ViewportPlanner.Shape.LANDSCAPE_16_9, tier));
        assertTrue(ViewportPlanner.keepSpatialCanvas(true, false, false, AppDisplayProfile.Mode.LANDSCAPE,
                ViewportPlanner.Shape.FULL_PANE, AppCapabilityProfiler.Tier.SPECIAL_NATIVE));
        assertFalse(ViewportPlanner.keepSpatialCanvas(false, false, false, AppDisplayProfile.Mode.AUTO,
                ViewportPlanner.Shape.FULL_PANE, tier));
    }

    @Test public void explicitLandscapeFitsPortraitAndTinyPanesButDefersToNativeAndFreeform() {
        AppDisplayProfile profile = AppDisplayProfile.DEFAULT.withMode(AppDisplayProfile.Mode.LANDSCAPE);
        for (int width : new int[]{240, 900, 1680}) {
            ViewportPlanner.Plan plan = ViewportPlanner.plan(width, 1200, width, 1200, 1680, 2400, 360,
                    true, false, "generic", "phone", 36, LOCKED_PHONE_APP, profile, null);
            assertEquals(ViewportPlanner.Shape.LANDSCAPE_16_9, plan.shape());
            assertTrue(plan.canvas().height >= 320);
            assertEquals(16f / 9, (float) plan.canvas().width / plan.canvas().height, .005f);
        }
        assertEquals(ViewportPlanner.Shape.FULL_PANE, ViewportPlanner.plan(600, 1100, 600, 1100,
                1200, 2400, 360, true, true, "generic", "phone", 36, ADAPTIVE_APP, profile, null).shape());
        AppCapabilitySignals wechat = new AppCapabilitySignals("com.tencent.mm", "com.tencent.mm/.ui.LauncherUI",
                true, false, true, false, false, 34, 0f);
        ViewportPlanner.Plan special = ViewportPlanner.plan(700, 1300, 700, 1300, 2800, 1840, 420,
                true, false, "HONOR", "YLP-W00", 35, wechat, profile, null);
        assertEquals(AppCapabilityProfiler.Tier.SPECIAL_NATIVE, special.tier());
        assertEquals(2800, special.canvas().width);
        assertEquals(1840, special.canvas().height);
    }

    @Test public void explicitAspectModeAdaptsEveryParallelTileShapeWithoutAutoShrinking() {
        int[][] tiles = {{1280, 1500}, {600, 1500}, {2400, 750}, {500, 400}};
        for (int[] tile : tiles) {
            int w = tile[0], h = tile[1];
            ViewportPlanner.Plan autoPlan = ViewportPlanner.plan(w, h, w, h, 2560, 1600, 360,
                    true, false, "generic", "tablet", 36, LOCKED_PHONE_APP,
                    AppDisplayProfile.DEFAULT, null, CanvasSize.DEFAULT_MAX_EDGE, true);
            assertEquals(ViewportPlanner.Shape.FULL_PANE, autoPlan.shape());
            assertFalse(autoPlan.ignoreSizeRestrictions());

            ViewportPlanner.Plan fillPlan = ViewportPlanner.plan(w, h, w, h, 2560, 1600, 360,
                    true, false, "generic", "tablet", 36, LOCKED_PHONE_APP,
                    AppDisplayProfile.DEFAULT.withMode(AppDisplayProfile.Mode.FILL), null,
                    CanvasSize.DEFAULT_MAX_EDGE, true);
            assertEquals(ViewportPlanner.Shape.FULL_PANE, fillPlan.shape());
            assertTrue(fillPlan.ignoreSizeRestrictions());

            ViewportPlanner.Plan portraitPlan = ViewportPlanner.plan(w, h, w, h, 2560, 1600, 360,
                    true, false, "generic", "tablet", 36, LOCKED_PHONE_APP,
                    AppDisplayProfile.DEFAULT.withMode(AppDisplayProfile.Mode.PORTRAIT), null,
                    CanvasSize.DEFAULT_MAX_EDGE, true);
            assertEquals(ViewportPlanner.Shape.PORTRAIT_9_16, portraitPlan.shape());
            assertTrue(portraitPlan.canvas().portraitCompatibility);
            assertEquals(9f / 16f, (float) portraitPlan.canvas().width / portraitPlan.canvas().height, 0.01f);

            ViewportPlanner.Plan moderatePlan = ViewportPlanner.plan(w, h, w, h, 2560, 1600, 360,
                    true, false, "generic", "tablet", 36, LOCKED_PHONE_APP,
                    AppDisplayProfile.DEFAULT.withMode(AppDisplayProfile.Mode.MODERATE), null,
                    CanvasSize.DEFAULT_MAX_EDGE, true);
            assertEquals(ViewportPlanner.Shape.MODERATE_3_4, moderatePlan.shape());
            assertTrue(moderatePlan.canvas().portraitCompatibility);
            assertEquals(3f / 4f, (float) moderatePlan.canvas().width / moderatePlan.canvas().height, 0.01f);

            ViewportPlanner.Plan landscapePlan = ViewportPlanner.plan(w, h, w, h, 2560, 1600, 360,
                    true, false, "generic", "tablet", 36, LOCKED_PHONE_APP,
                    AppDisplayProfile.DEFAULT.withMode(AppDisplayProfile.Mode.LANDSCAPE), null,
                    CanvasSize.DEFAULT_MAX_EDGE, true);
            assertEquals(ViewportPlanner.Shape.LANDSCAPE_16_9, landscapePlan.shape());
            assertFalse(landscapePlan.canvas().portraitCompatibility);
            assertEquals(16f / 9f, (float) landscapePlan.canvas().width / landscapePlan.canvas().height, 0.01f);
        }
    }

    private static final AppCapabilitySignals LOCKED_PHONE_APP = new AppCapabilitySignals(
            "com.eg.android.AlipayGphone", "com.eg.android.AlipayGphone/.AlipayLogin",
            true, false, true, false, false, 34, 0f);
    private static final AppCapabilitySignals ADAPTIVE_APP = new AppCapabilitySignals(
            "cn.wps.moffice_eng", "cn.wps.moffice_eng/.documentmanager.PreStartActivity2",
            false, false, true, true, false, 34, 0f);

    private static ViewportPlanner.Plan narrowPlan(int width, int height) {
        return ViewportPlanner.plan(width, height, 1228, 2570, 1280, 2772, 520, true, true,
                "Xiaomi", "phone", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
    }

    @Test public void externalQualityScalesDpiAndPixelsTogetherAcrossSplitPanes() {
        for (int limit : new int[] {1920, 2560, 3840}) {
            for (int width : new int[] {1920, 3840}) {
                CanvasSize pane = ViewportPlanner.plan(width, 2160, 3840, 2160, 3840, 2160, 384,
                        true, false, "generic", "tablet", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT,
                        null, limit).canvas();
                assertEquals(width * limit / 3840, pane.width);
                assertEquals(2160 * limit / 3840, pane.height);
                assertEquals(limit / 10, pane.density);
            }
        }
        CanvasSize fallback = ViewportPlanner.plan(3840, 2160, 3840, 2160, 3840, 2160, 384,
                false, false, "generic", "tablet", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT,
                null, 3840).canvas();
        assertEquals(1920, fallback.width);
    }

    @Test public void legacyHelperAndUhdHelperKeepBudgetAndResizesOnTheSameScale() {
        for (int reported : new int[]{0, 3200, 3840, 8192}) {
            int expected = reported < 3840 ? 3200 : 3840;
            int edge = CanvasSize.serviceEdgeLimit(reported);
            assertEquals(expected, edge);
            CanvasSize reserved = CanvasSize.nativePaneWithin(3840, 2160, 384, 3840, 2160, edge);
            assertEquals(expected, reserved.width);
            assertEquals(expected * 9 / 16, reserved.height);
            for (int width : new int[]{3840, 3360}) {
                CanvasSize resized = ViewportPlanner.plan(width, 1960, width, 1960, 3840, 2160, 384,
                        true, false, "generic", "tablet", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT,
                        null, CanvasSize.renderEdgeLimit(edge, 0)).canvas();
                assertEquals(Math.min(width, expected), resized.width);
                CanvasSize samePane = CanvasSize.nativePaneWithin(width, 1960, 384, width, 1960, edge);
                assertEquals(samePane.width, resized.width);
                assertEquals(samePane.height, resized.height);
                assertTrue(CanvasSize.validLiveBounds(resized.width, resized.height));
            }
        }
    }

    @Test public void stableBufferCreatedOnFhdSurvivesUnplugFullscreenAndLocalRotation() {
        int fixed = CanvasSize.stableBufferEdge(1920, 1080, 1.33f, 2, WorkspaceStyle.DEFAULT);
        assertEquals(1920, fixed);
        assertEquals(fixed, CanvasSize.renderEdgeLimit(3840, fixed));
        assertEquals(1920, CanvasSize.renderEdgeLimit(1920, 3200));
        assertEquals(3200, CanvasSize.renderEdgeLimit(0, 0));
        assertEquals(3840, CanvasSize.renderEdgeLimit(3840, 0));
        int localLimit = CanvasSize.renderEdgeLimit(0, fixed);
        for (boolean portrait : new boolean[] {false, true}) {
            for (boolean fullscreen : new boolean[] {false, true}) {
                int w = portrait ? 1600 : 2560, h = portrait ? 2560 : 1600;
                StageLayout layout = new StageLayout(w, h, 2f, fullscreen, 2, WorkspaceStyle.DEFAULT);
                layout.dockInset = fullscreen ? 0 : Math.round(2f * layout.dockInsetDp());
                StageLayout.Bounds pane = layout.canvasTarget(0, 0);
                int width = (int) pane.width(), height = (int) pane.height();
                assertTrue(Math.max(width, height) > fixed);
                CanvasSize size = ViewportPlanner.plan(width, height, width, height, w, h, 320,
                        true, false, "lenovo", "TB323FU", 36, ADAPTIVE_APP,
                        AppDisplayProfile.DEFAULT, null, localLimit).canvas();
                assertTrue(size.width <= fixed && size.height <= fixed);
                assertEquals(width / (double) height, size.width / (double) size.height, 0.004);
            }
        }
    }

    private static CanvasSize phonePane(int width, int height) {
        return ViewportPlanner.compactPhonePane(narrowPlan(width, height), AppDisplayProfile.DEFAULT,
                true, true, width, height, 1280, 2772, 520, 520);
    }

    @Test public void phoneGridRestoresPhysicalDpiAndPreservesTheLogicalViewport() {
        CanvasSize before = narrowPlan(612, 1270).canvas();
        assertTrue(before.matches(612, 1270, 272, false));
        CanvasSize grid = phonePane(612, 1270);
        assertTrue(grid.matches(1170, 2428, 520, false));
        assertEquals(360, grid.width * 160 / grid.density);
        assertEquals(before.height * 160f / before.density, grid.height * 160f / grid.density, 1f);
        assertTrue(phonePane(1170, 1840).matches(1170, 1840, 520, false));
        assertTrue(phonePane(1228, 2570).matches(1228, 2570, 520, false));
    }

    @Test public void phonePaneFollowsDividerAspectAndCapsTallAndTinyWindows() {
        CanvasSize tall = phonePane(612, 2570);
        assertEquals(3200, tall.height);
        assertEquals(612f * 3200 / 2570, tall.width, 1f);
        assertTrue(tall.width * 160 / tall.density >= 360);
        // A divider can make a pane too thin to meet the 320px minimum within the long-edge cap.
        assertTrue(phonePane(220, 2552).matches(320, 2552, 142, false));
        CanvasSize tiny = phonePane(280, 590);
        assertTrue(tiny.matches(630, 1328, 280, false));
        CanvasSize shortPane = phonePane(1030, 686);
        assertEquals(narrowPlan(1030, 686).canvas().density * 1170f / 1030, shortPane.density, 1f);
        for (int width = 320; width < 1170; width++) {
            CanvasSize size = phonePane(width, 1267);
            assertEquals(0, size.width % 2);
            assertEquals(0, size.height % 2);
            assertTrue(size.width * 160 / size.density >= 360);
            assertEquals(width * (float) size.height / 1267, size.width, 2f);
        }
    }

    @Test public void allParallelPresetsUseEachTileWidthWithoutChangingWideNeighbours() {
        for (ParallelLayout.Preset preset : ParallelLayout.Preset.values()) {
            float[] fractions = new float[ParallelLayout.Axis.values().length];
            for (ParallelLayout.Axis axis : ParallelLayout.Axis.values()) {
                fractions[axis.ordinal()] = ParallelLayout.defaultFraction(preset, axis);
            }
            ParallelLayout layout = new ParallelLayout(1280, 2552, 3.25f, preset.tileCount,
                    fractions, ParallelLayout.PAIR_AUTO, preset);
            for (int i = 0; i < preset.tileCount; i++) {
                StageLayout.Bounds tile = layout.tile(i);
                int w = (int) tile.width(), h = (int) tile.height();
                CanvasSize base = narrowPlan(w, h).canvas();
                CanvasSize actual = phonePane(w, h);
                if (w >= 1170) {
                    assertTrue(preset.name(), actual.matches(base.width, base.height, base.density, false));
                } else {
                    assertTrue(preset.name(), actual.width > base.width);
                    assertTrue(preset.name(), actual.width * 160 / actual.density >= 360);
                    assertTrue(preset.name(), Math.max(actual.width, actual.height) <= 3200);
                    assertEquals(preset.name(), w * (float) actual.height / h, actual.width, 3f);
                }
            }
        }
    }

    @Test public void missingProfileUsesTheSamePhoneDefaultsAsPlanning() {
        ViewportPlanner.Plan plan = ViewportPlanner.plan(
                612, 1270, 1228, 2570, 1280, 2772, 520, true, true,
                "Xiaomi", "phone", 36, ADAPTIVE_APP, null, null);
        CanvasSize actual = ViewportPlanner.compactPhonePane(plan, null,
                true, true, 612, 1270, 1280, 2772, 520, 520);
        assertTrue(actual.matches(1170, 2428, 520, false));
    }

    @Test public void narrowPhonePaneKeepsTheObservedPortraitCanvas() {
        PortraitCompatibility.Window letterbox = new PortraitCompatibility.Window();
        letterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 300, 0, 660, 640), 960, 640);
        ViewportPlanner.Plan plan = ViewportPlanner.plan(
                960, 640, 1280, 2570, 1280, 2772, 520, true, false,
                "Xiaomi", "phone", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, letterbox);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, plan.shape());
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, AppDisplayProfile.DEFAULT,
                true, true, 960, 640, 1280, 2772, 520, 520));
    }

    @Test public void compactScalingRequiresDefaultNativeMultiPaneOnAnActualPhone() {
        ViewportPlanner.Plan plan = narrowPlan(612, 1270);
        AppDisplayProfile auto = AppDisplayProfile.DEFAULT;
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, auto,
                false, true, 612, 1270, 1280, 2772, 520, 520));
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, auto,
                true, false, 612, 1270, 1280, 2772, 520, 520));
        for (AppDisplayProfile profile : new AppDisplayProfile[]{
                auto.withMode(AppDisplayProfile.Mode.FILL), auto.withMode(AppDisplayProfile.Mode.PORTRAIT),
                auto.withMode(AppDisplayProfile.Mode.MODERATE), auto.withScale(AppDisplayProfile.Scale.LARGE),
                auto.withScale(AppDisplayProfile.Scale.COMPACT)}) {
            assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, profile,
                    true, true, 612, 1270, 1280, 2772, 520, 520));
        }
        // Zoomed mini-tablet, unfolded display and the exact 600dp boundary.
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, auto,
                true, true, 612, 1270, 1904, 3040, 540, 440));
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, auto,
                true, true, 612, 1270, 2184, 1968, 420, 420));
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, auto,
                true, true, 612, 1270, 1500, 2400, 400, 400));
        assertNotSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, auto,
                true, true, 612, 1270, 2772, 1280, 520, 520));
    }

    @Test public void launcherPortraitAppsStayFullPaneUntilRuntimeLetterboxAndRespectExplicitModes() {
        // Under AUTO without runtime letterbox observation, apps with a portrait launcher/splash
        // activity still open in full pane so tablet/landscape main activities and sw600dp checks work.
        ViewportPlanner.Plan autoPlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, autoPlan.shape());
        assertFalse(autoPlan.canvas().portraitCompatibility);
        assertEquals(1914, autoPlan.canvas().width);
        assertEquals(1352, autoPlan.canvas().height);
        assertFalse(autoPlan.ignoreSizeRestrictions());
        int smallestDp = Math.min(autoPlan.canvas().width, autoPlan.canvas().height) * 160 / autoPlan.canvas().density;
        assertTrue("Expected tablet sw>=600dp rescue even for portrait-launcher apps, got " + smallestDp,
                smallestDp >= 600);

        // Non-portrait non-resizeable OEM tablet app (e.g. OPPO App Market) opens full pane.
        AppCapabilitySignals oppoMarket = new AppCapabilitySignals(
                "com.heytap.market", "com.heytap.market/.activity.MainActivity",
                false, false, false, false, false, 36, 0f);
        ViewportPlanner.Plan marketPlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, oppoMarket, AppDisplayProfile.DEFAULT, null);
        assertEquals(AppCapabilityProfiler.Tier.UNIVERSAL_ADAPTIVE, marketPlan.tier());
        assertEquals(ViewportPlanner.Shape.FULL_PANE, marketPlan.shape());
        assertFalse(marketPlan.canvas().portraitCompatibility);
        assertEquals(1914, marketPlan.canvas().width);
        assertEquals(1352, marketPlan.canvas().height);

        // Explicit user PORTRAIT choice in Dock produces clean 9:16 portrait window.
        ViewportPlanner.Plan portraitPlan = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, LOCKED_PHONE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.STANDARD), null);
        assertEquals(ViewportPlanner.Shape.PORTRAIT_9_16, portraitPlan.shape());
        assertTrue(portraitPlan.canvas().portraitCompatibility);
        assertEquals(1786, portraitPlan.canvas().height);
        assertEquals(1004, portraitPlan.canvas().width);
        assertFalse(portraitPlan.ignoreSizeRestrictions());
        assertTrue(portraitPlan.canvas().width * 160 / portraitPlan.canvas().density >= 375);
        assertTrue(portraitPlan.canvas().height * 160 / portraitPlan.canvas().density >= 560);

        // Explicit user FILL choice unlocks orientation restrictions on API 36+.
        ViewportPlanner.Plan fillPlan = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, LOCKED_PHONE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.FILL, AppDisplayProfile.Scale.STANDARD), null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, fillPlan.shape());
        assertFalse(fillPlan.canvas().portraitCompatibility);
        assertEquals(2632, fillPlan.canvas().width);
        assertEquals(1786, fillPlan.canvas().height);
        assertTrue(fillPlan.ignoreSizeRestrictions());
    }

    @Test public void runtimeLetterboxUsesModerate3By4OnTabletsAndShortPanesAnd9By16OnTallPhones() {
        PortraitCompatibility.Window tabletLetterbox = new PortraitCompatibility.Window();
        tabletLetterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 577, 0, 1337, 1352), 1914, 1352);

        // Physical tablet (2520 x 1680 @ 420dpi -> sw=640dp): uses 3:4 moderate portrait so OEM
        // tablet split IMEs stay properly proportioned without vertical stretching.
        ViewportPlanner.Plan tabletPlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, tabletLetterbox);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, tabletPlan.shape());
        assertTrue(tabletPlan.canvas().portraitCompatibility);
        assertEquals(1014, tabletPlan.canvas().width);
        assertEquals(1352, tabletPlan.canvas().height);

        StageLayout.Bounds outer = new StageLayout.Bounds(520, 48, 2434, 1400);
        StageLayout.Bounds fitted = StageLayout.fitPortraitCanvas(
                outer, tabletPlan.canvas().width, tabletPlan.canvas().height, true);
        assertTrue(ViewportPlanner.shouldPromptExpandToFill(
                tabletPlan.tier(), tabletPlan.shape(), false, outer, fitted));
        assertFalse(ViewportPlanner.shouldPromptExpandToFill(
                tabletPlan.tier(), tabletPlan.shape(), true, outer, fitted));

        // Short landscape phone pane (height = 760px @ 320dpi -> 380dp < 420dp): 3:4 avoids narrow strip.
        PortraitCompatibility.Window phoneShortLetterbox = new PortraitCompatibility.Window();
        phoneShortLetterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 886, 0, 1314, 760), 2200, 760);
        ViewportPlanner.Plan shortPlan = ViewportPlanner.plan(
                2200, 760, 2200, 760, 2400, 1080, 320, true, false,
                "Xiaomi", "dali", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, phoneShortLetterbox);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, shortPlan.shape());
        assertTrue(shortPlan.canvas().portraitCompatibility);
        assertEquals(570, shortPlan.canvas().width);
        assertEquals(760, shortPlan.canvas().height);

        // Tall landscape non-tablet pane (device sw=500dp < 600dp, pane height=480dp >= 420dp): 9:16.
        PortraitCompatibility.Window tallPhoneLetterbox = new PortraitCompatibility.Window();
        tallPhoneLetterbox.observe(new PortraitCompatibility.ActivityLayout(
                "com.eg.android.AlipayGphone/.AlipayLogin", true, true, 700, 0, 1300, 1200), 2000, 1200);
        ViewportPlanner.Plan tallPhonePlan = ViewportPlanner.plan(
                2000, 1200, 2000, 1200, 2400, 1250, 400, true, false,
                "Xiaomi", "dali", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, tallPhoneLetterbox);
        assertEquals(ViewportPlanner.Shape.PORTRAIT_9_16, tallPhonePlan.shape());
        assertSame(tallPhonePlan.canvas(), ViewportPlanner.compactPhonePane(tallPhonePlan, AppDisplayProfile.DEFAULT,
                true, true, 2000, 1200, 2400, 1250, 400, 400));

        // 50/50 split on landscape tablet (1310 x 1786 -> width <= height): fills 100% of split pane!
        ViewportPlanner.Plan splitPlan = ViewportPlanner.plan(
                1310, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, LOCKED_PHONE_APP, AppDisplayProfile.DEFAULT, tabletLetterbox);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, splitPlan.shape());
        assertFalse(splitPlan.canvas().portraitCompatibility);
        assertEquals(1310, splitPlan.canvas().width);
        assertEquals(1786, splitPlan.canvas().height);
    }

    @Test public void rescuesTabletSw600dpBreakpointWhenInsetsDropPaneInto500To599dpWithoutTouchingPhones() {
        // Tablet device (2800 x 1840 @ 420dpi -> sw=700dp), normal pane height 1380px -> raw 525dp.
        ViewportPlanner.Plan rescuedLandscape = ViewportPlanner.plan(
                2180, 1380, 2180, 1380, 2800, 1840, 420, true, false,
                "HONOR", "YLP-W00", 35, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        int smallestDp = Math.min(rescuedLandscape.canvas().width, rescuedLandscape.canvas().height)
                * 160 / rescuedLandscape.canvas().density;
        assertTrue("Expected tablet sw>=600dp rescue, got " + smallestDp, smallestDp >= 600);
        assertTrue("Expected comfortable DPI >= 82% native", rescuedLandscape.canvas().density >= Math.round(420 * 0.82f));

        // Portrait tablet stacked split (device 2136 x 3200 @ 320dpi -> sw=1068dp), split pane 1750 x 1146 -> raw 573dp.
        ViewportPlanner.Plan rescuedSplit = ViewportPlanner.plan(
                1750, 1146, 1750, 2320, 2136, 3200, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        int splitSmallestDp = Math.min(rescuedSplit.canvas().width, rescuedSplit.canvas().height)
                * 160 / rescuedSplit.canvas().density;
        assertTrue("Expected stacked split sw>=600dp rescue, got " + splitSmallestDp, splitSmallestDp >= 600);

        // Phone device (1080 x 2400 @ 440dpi -> sw=392dp): pane 1500 x 1020 must NOT pretend to be a tablet.
        ViewportPlanner.Plan phonePlan = ViewportPlanner.plan(
                1500, 1020, 1500, 1020, 2400, 1080, 440, true, false,
                "Xiaomi", "dali", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        int phoneSmallestDp = Math.min(phonePlan.canvas().width, phonePlan.canvas().height)
                * 160 / phonePlan.canvas().density;
        assertTrue(phoneSmallestDp < 600);
    }

    @Test public void userContentScalesAndRuntimeLetterboxFallbackStayStableWithoutOscillation() {
        ViewportPlanner.Plan compact = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Scale.COMPACT), null);
        ViewportPlanner.Plan standard = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        ViewportPlanner.Plan large = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 36, ADAPTIVE_APP,
                new AppDisplayProfile(AppDisplayProfile.Mode.AUTO, AppDisplayProfile.Scale.LARGE), null);
        assertTrue(compact.canvas().density < standard.canvas().density);
        assertTrue(standard.canvas().density < large.canvas().density);

        // Adaptive manifest app opens a sub-activity that letterboxes at runtime on API 35 tablet.
        AppCapabilitySignals unmarkedApp = AppCapabilitySignals.unknown("org.example.mixed", "org.example.mixed/.Main");
        PortraitCompatibility.Window observed = new PortraitCompatibility.Window();
        observed.observe(new PortraitCompatibility.ActivityLayout(
                "org.example.mixed/.ScanQr", true, true, 816, 0, 1816, 1786), 2632, 1786);
        ViewportPlanner.Plan adapted = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 35, unmarkedApp, AppDisplayProfile.DEFAULT, observed);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, adapted.shape());

        // Subsequent observation inside the portrait canvas reports letterboxed=false; must NOT oscillate!
        observed.observe(new PortraitCompatibility.ActivityLayout(
                "org.example.mixed/.ScanQr", true, false, 0, 0, adapted.canvas().width, adapted.canvas().height),
                adapted.canvas().width, adapted.canvas().height);
        ViewportPlanner.Plan stillAdapted = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 35, unmarkedApp, AppDisplayProfile.DEFAULT, observed);
        assertEquals(ViewportPlanner.Shape.MODERATE_3_4, stillAdapted.shape());

        // Navigating back to an unrestricted activity clears portrait memory and restores FULL_PANE.
        observed.observe(new PortraitCompatibility.ActivityLayout(
                "org.example.mixed/.Main", false, false, 0, 0, adapted.canvas().width, adapted.canvas().height),
                adapted.canvas().width, adapted.canvas().height);
        ViewportPlanner.Plan restored = ViewportPlanner.plan(
                2632, 1786, 2632, 1786, 3200, 2136, 320, true, false,
                "Xiaomi", "piano", 35, unmarkedApp, AppDisplayProfile.DEFAULT, observed);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, restored.shape());

        // Non-portrait game stays FULL_PANE without tablet sw600dp DPI rescue distortion.
        AppCapabilitySignals nonPortraitGame = new AppCapabilitySignals(
                "com.limelight", "com.limelight/.PcView",
                false, false, true, false, true, 34, 0f);
        ViewportPlanner.Plan gamePlan = ViewportPlanner.plan(
                1914, 1352, 1914, 1352, 2520, 1680, 420, true, false,
                "OPPO", "OPD2515", 37, nonPortraitGame, AppDisplayProfile.DEFAULT, null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, gamePlan.shape());
        assertEquals(420, gamePlan.canvas().density);
    }

    @Test public void honorWeChatKeepsSpecialNativeCanvasRegardlessOfProfile() {
        AppCapabilitySignals wechat = new AppCapabilitySignals(
                "com.tencent.mm", "com.tencent.mm/.ui.LauncherUI",
                true, false, true, false, false, 34, 0f);
        ViewportPlanner.Plan plan = ViewportPlanner.plan(
                2180, 1380, 2180, 1380, 2800, 1840, 420, true, false,
                "HONOR", "YLP-W00", 35, wechat,
                new AppDisplayProfile(AppDisplayProfile.Mode.PORTRAIT, AppDisplayProfile.Scale.LARGE), null);
        assertEquals(AppCapabilityProfiler.Tier.SPECIAL_NATIVE, plan.tier());
        assertSame(plan.canvas(), ViewportPlanner.compactPhonePane(plan, AppDisplayProfile.DEFAULT,
                true, true, 612, 1270, 1280, 2772, 520, 520));
        assertEquals(2800, plan.canvas().width);
        assertEquals(1840, plan.canvas().height);
        assertEquals(420, plan.canvas().density);
        assertFalse(plan.canvas().portraitCompatibility);
    }

    @Test public void portraitTabletPaneKeepsNativeDensityWithoutSw600Rescue() {
        // Mini-tablet in portrait (e.g. OPPO Pad Mini / Y700 8.8", 1880x3008 @ 440dpi):
        // main pane after side rail is 1495x2744 (raw width ~543dp). Tall portrait panes
        // must keep native 440dpi instead of lowering to non-standard ~398dpi so portrait
        // apps (e.g. Douyin danmaku) avoid Activity/Application density mismatch.
        ViewportPlanner.Plan miniPortrait = ViewportPlanner.plan(
                1495, 2744, 1495, 2744, 1880, 3008, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(ViewportPlanner.Shape.FULL_PANE, miniPortrait.shape());
        assertEquals(440, miniPortrait.canvas().density);
    }

    @Test public void stabilizeDensityKeepsTabletRotationStableWhilePreservingPhoneLandscapeAndStackedSplitHeight() {
        // End-to-end mini-tablet sequence (1880x3008 @ 440dpi):
        // 1) Portrait open -> rotate to landscape -> rotate back to portrait: stays native 440dpi throughout.
        ViewportPlanner.Plan openPortrait = ViewportPlanner.plan(
                1495, 2744, 1495, 2744, 1880, 3008, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(440, openPortrait.canvas().density);
        ViewportPlanner.Plan rotatedToLandscape = ViewportPlanner.plan(
                2540, 1616, 2540, 1616, 3008, 1880, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize stableLand = ViewportPlanner.stabilizeDensity(
                rotatedToLandscape.canvas(), openPortrait.canvas().density, false, false, 3008, 1880, 440);
        assertEquals(440, stableLand.density);
        ViewportPlanner.Plan rotatedBackPortrait = ViewportPlanner.plan(
                1495, 2744, 1495, 2744, 1880, 3008, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize stablePortBack = ViewportPlanner.stabilizeDensity(
                rotatedBackPortrait.canvas(), stableLand.density, false, false, 1880, 3008, 440);
        assertEquals(440, stablePortBack.density);

        // 2) Landscape open (rescued to 430dpi for sw600dp) -> rotate to portrait -> rotate back:
        // stays 430dpi within the session to avoid CONFIG_DENSITY activity recreation.
        ViewportPlanner.Plan openLandscape = ViewportPlanner.plan(
                2540, 1616, 2540, 1616, 3008, 1880, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(430, openLandscape.canvas().density);
        CanvasSize landToPort = ViewportPlanner.stabilizeDensity(
                openPortrait.canvas(), openLandscape.canvas().density, false, false, 1880, 3008, 440);
        assertEquals(430, landToPort.density);

        // 3) Phone portrait (520dpi) -> phone landscape (2070x876): keeping 520dpi would crush
        // logical height to 269dp (< 380dp floor), so density MUST drop to preserve normal layout;
        // rotating back to portrait restores 520dpi instead of staying stuck at landscape DPI.
        ViewportPlanner.Plan phonePortrait = ViewportPlanner.plan(
                1228, 2206, 1228, 2206, 1280, 2772, 520, true, false,
                "Xiaomi", "dali", 37, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(520, phonePortrait.canvas().density);
        ViewportPlanner.Plan phoneLandscape = ViewportPlanner.plan(
                2070, 876, 2070, 876, 2772, 1280, 520, true, false,
                "Xiaomi", "dali", 37, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize phoneLandStabilized = ViewportPlanner.stabilizeDensity(
                phoneLandscape.canvas(), phonePortrait.canvas().density, false, false, 2772, 1280, 520);
        assertEquals(phoneLandscape.canvas().density, phoneLandStabilized.density);
        assertTrue(phoneLandStabilized.density < 520);
        CanvasSize phonePortRestored = ViewportPlanner.stabilizeDensity(
                phonePortrait.canvas(), phoneLandStabilized.density, false, false, 1280, 2772, 520);
        assertEquals(520, phonePortRestored.density);

        // 4) Stacked split on landscape tablet (2540x780, old 440dpi -> 283dp < 380dp floor):
        // must allow density drop so stacked split is not cramped.
        ViewportPlanner.Plan stackedSplit = ViewportPlanner.plan(
                2540, 780, 2540, 1616, 3008, 1880, 440, true, false,
                "OPPO", "OPD25xx", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        CanvasSize stackedStabilized = ViewportPlanner.stabilizeDensity(
                stackedSplit.canvas(), 440, false, true, 3008, 1880, 440);
        assertEquals(stackedSplit.canvas().density, stackedStabilized.density);
        assertTrue(stackedStabilized.density < 440);

        // 5) Narrow side-by-side split pane (700px wide, old 440dpi -> 254dp < 360dp): allow drop.
        CanvasSize narrowSplit = CanvasSize.nativeDisplay(700, 1600, 311);
        assertEquals(311, ViewportPlanner.stabilizeDensity(
                narrowSplit, 440, false, true, 1880, 3008, 440).density);

        // 6) Tablet expansion after closing neighbor (311dpi -> 440dpi): keep 311dpi to avoid relaunch.
        CanvasSize expanded = CanvasSize.nativeDisplay(1494, 1600, 440);
        assertEquals(311, ViewportPlanner.stabilizeDensity(
                expanded, 311, false, true, 1880, 3008, 440).density);

        // 7) Explicit user content-scale/profile change: allow density to update immediately.
        CanvasSize explicit = ViewportPlanner.stabilizeDensity(
                CanvasSize.nativeDisplay(1494, 2744, 506), 440, true, false, 1880, 3008, 440);
        assertEquals(506, explicit.density);
    }

    @Test public void stabilizeDensityRestoresPhoneDensityAfterNarrowTileOrSplitWithoutTriggeringTabletLayout() {
        // Issue #31: iQOO Neo8 Pro (1260x2800 @ 560dpi, sw=360dp).
        // A 602x1392 parallel tile or split pane drops density to 602 * 160 / 360 = 267dpi.
        ViewportPlanner.Plan narrowTile = ViewportPlanner.plan(
                602, 1392, 602, 1392, 1260, 2800, 560, true, false,
                "vivo", "V2302A", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(602, narrowTile.canvas().width);
        assertEquals(1392, narrowTile.canvas().height);
        assertEquals(267, narrowTile.canvas().density);

        // Returning to a full-width primary pane (1260x2344) must restore 560dpi (360dp width),
        // whether via normal reflow or live split/parallel expansion, instead of staying locked at
        // 267dpi (~755dp logical width, which crosses sw600dp and triggers tablet UI + tiny fonts).
        ViewportPlanner.Plan fullPrimary = ViewportPlanner.plan(
                1260, 2344, 1260, 2344, 1260, 2800, 560, true, false,
                "vivo", "V2302A", 36, ADAPTIVE_APP, AppDisplayProfile.DEFAULT, null);
        assertEquals(560, fullPrimary.canvas().density);
        for (boolean preserveExpansion : new boolean[]{false, true}) {
            CanvasSize restored = ViewportPlanner.stabilizeDensity(
                    fullPrimary.canvas(), narrowTile.canvas().density, false, preserveExpansion,
                    1260, 2800, 560);
            assertEquals(560, restored.density);
            assertTrue(restored.width * 160 / restored.density < 600);
        }

        // Mild phone fullscreen/chrome toggle (535dpi -> 560dpi, ~0.955x >= 0.82x and still < 600dp)
        // stays stable to avoid unnecessary activity recreation.
        CanvasSize mildToggle = ViewportPlanner.stabilizeDensity(
                fullPrimary.canvas(), 535, false, false, 1260, 2800, 560);
        assertEquals(535, mildToggle.density);

        // Tablet non-expansion reflow from an overly low parallel tile density (< 0.82x) also recovers.
        CanvasSize tabletFull = CanvasSize.nativeDisplay(2632, 1786, 320);
        assertEquals(320, ViewportPlanner.stabilizeDensity(
                tabletFull, 220, false, false, 3200, 2136, 320).density);
    }

    @Test public void gamesKeepStableNativeDensityAcrossPhonePanesRotationsAndBudgetFallback() {
        AppCapabilitySignals landscapeGame = new AppCapabilitySignals(
                "com.example.game", "com.example.game/.GameActivity",
                false, true, true, false, true, 35, 0f);
        // 1080x2400 @ 480dpi phone (sw=360dp): Stage portrait, Stage landscape, fullscreen,
        // Parallel tile, and PC window must all preserve native 480dpi instead of cycling
        // densityDpi across 458 / 360 / 454 / 317 and triggering CONFIG_DENSITY recreations.
        int[][] panes = {
                {1032, 774, 1080, 2400},
                {1914, 726, 2400, 1080},
                {1938, 1080, 2400, 1080},
                {1176, 368, 2400, 1080},
                {714, 536, 1080, 2400}
        };
        for (int[] p : panes) {
            ViewportPlanner.Plan plan = ViewportPlanner.plan(
                    p[0], p[1], p[0], p[1], p[2], p[3], 480, true, false,
                    "generic", "phone", 36, landscapeGame, AppDisplayProfile.DEFAULT, null);
            assertEquals("Expected native 480dpi for game pane " + p[0] + "x" + p[1], 480, plan.canvas().density);
            assertSame("Multi-pane compact phone supersampling must skip games",
                    plan.canvas(), ViewportPlanner.compactPhonePane(
                            plan, AppDisplayProfile.DEFAULT, true, true,
                            p[0], p[1], p[2], p[3], 480, 480, true));
        }

        // 1920-budget fallback or different planned density still stays pinned to previousDensity
        // for a running game unless user profile / physical display density explicitly changed.
        ViewportPlanner.Plan fallbackSmall = ViewportPlanner.plan(
                2000, 1120, 2000, 1120, 2560, 1600, 320, false, false,
                "generic", "tablet", 36, landscapeGame, AppDisplayProfile.DEFAULT, null);
        ViewportPlanner.Plan fallbackLarge = ViewportPlanner.plan(
                2560, 1600, 2560, 1600, 2560, 1600, 320, false, false,
                "generic", "tablet", 36, landscapeGame, AppDisplayProfile.DEFAULT, null);
        assertTrue(fallbackSmall.canvas().density != fallbackLarge.canvas().density);
        assertEquals(fallbackSmall.canvas().density, ViewportPlanner.stabilizeDensity(
                fallbackLarge.canvas(), fallbackSmall.canvas().density, false, false,
                2560, 1600, 320, true).density);
        assertEquals(fallbackLarge.canvas().density, ViewportPlanner.stabilizeDensity(
                fallbackLarge.canvas(), fallbackSmall.canvas().density, true, false,
                2560, 1600, 320, true).density);

        // Explicit user content scale override still applies to games.
        ViewportPlanner.Plan compactGame = ViewportPlanner.plan(
                1914, 726, 1914, 726, 2400, 1080, 480, true, false,
                "generic", "phone", 36, landscapeGame,
                AppDisplayProfile.DEFAULT.withScale(AppDisplayProfile.Scale.COMPACT), null);
        assertTrue(compactGame.canvas().density < 480);

        // Explicit IME width-alignment override (USER_ENABLED -> allowDensityChange=true) takes
        // precedence over game density stabilization when the user opts into width alignment.
        ImeCanvasCompat.Resolution explicitAlign = new ImeCanvasCompat.Resolution(
                "com.tencent.wetype", ImeCanvasCompat.Scope.ALL_ORIENTATIONS,
                ImeCanvasCompat.Source.USER_ENABLED, false);
        CanvasSize baselineGame = ViewportPlanner.plan(
                880, 1950, 880, 1950, 1080, 2400, 480, true, false,
                "generic", "phone", 36, landscapeGame, AppDisplayProfile.DEFAULT, null).canvas();
        assertEquals(480, baselineGame.density);
        CanvasSize alignedGame = ImeCanvasCompat.alignWidthIfNeeded(
                baselineGame, 1080, 2400, 480, true, true, false, true, explicitAlign);
        assertTrue(alignedGame.density > 480);
        assertEquals(alignedGame.density, ViewportPlanner.stabilizeDensity(
                alignedGame, 480, true, false, 1080, 2400, 480, true).density);
        assertEquals(480, ViewportPlanner.stabilizeDensity(
                alignedGame, 480, false, false, 1080, 2400, 480, true).density);
    }
}
