package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.TrackpadConfig;
import cn.paperfly.workbench.model.TrackpadConfig.Action;
import cn.paperfly.workbench.model.TrackpadConfig.Option;
import cn.paperfly.workbench.model.TrackpadConfig.Preset;
import cn.paperfly.workbench.model.TrackpadConfig.SwipeDirection;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrackpadPreferencesTest {
    @Test public void oldExternalSettingsStartWithMacDefaultsAndGuide() {
        TrackpadConfig config = TrackpadPreferences.decode(null);
        assertSame(Preset.MAC, config.preset);
        assertFalse(config.tutorialSeen);
        assertFalse(config.pure);
        assertFalse(config.dragPriority);
        assertSame(Action.NEXT, config.action(SwipeDirection.LEFT));
        assertSame(Action.PREVIOUS, config.action(SwipeDirection.RIGHT));
        assertSame(Action.FULLSCREEN, config.action(SwipeDirection.UP));
        assertSame(Action.MENU, config.action(SwipeDirection.DOWN));
    }

    @Test public void roundTripRoutesByNameAndNeverMutatesTheOriginal() {
        TrackpadConfig original = TrackpadConfig.DEFAULT;
        TrackpadConfig changed = original.withPreset(Preset.COMPATIBLE)
                .with(Option.PURE, true).with(Option.INERTIA, false).with(Option.HAPTICS, false)
                .with(Option.PINCH, false).with(Option.SMART_ZOOM, false).with(Option.TUTORIAL_SEEN, true)
                .withAction(SwipeDirection.UP, Action.SHELF).withAction(SwipeDirection.RIGHT, Action.NONE);
        TrackpadConfig restored = TrackpadPreferences.decode(TrackpadPreferences.encode(changed));
        assertSame(Preset.COMPATIBLE, restored.preset);
        assertTrue(restored.pure && restored.tutorialSeen);
        assertFalse(restored.inertia || restored.haptics || restored.pinch || restored.smartZoom);
        assertSame(Action.SHELF, restored.action(SwipeDirection.UP));
        assertSame(Action.NONE, restored.action(SwipeDirection.RIGHT));
        assertSame(Action.MENU, restored.action(SwipeDirection.DOWN));
        assertSame(Action.FULLSCREEN, original.action(SwipeDirection.UP));
        assertFalse(original.pure);
    }

    @Test public void migrationNeverGrantsConsentAndChangesPreserveTheExplicitChoice() throws Exception {
        TrackpadConfig chosen = TrackpadConfig.DEFAULT.with(Option.DRAG_PRIORITY, true)
                .withPreset(Preset.CLASSIC).withAction(SwipeDirection.UP, Action.BACK).with(Option.PURE, true);
        JSONObject raw = new JSONObject(TrackpadPreferences.encode(chosen));
        assertTrue(TrackpadPreferences.decode(raw.toString()).dragPriority);
        raw.put("version", 1);
        assertFalse(TrackpadPreferences.decode(raw.toString()).dragPriority);
        raw.remove("dragPriority");
        TrackpadConfig legacy = TrackpadPreferences.decode(raw.toString());
        assertFalse(legacy.dragPriority);
        assertTrue(legacy.pure);
        assertSame(Preset.CLASSIC, legacy.preset);
        assertSame(Action.BACK, legacy.action(SwipeDirection.UP));
        JSONObject migrated = new JSONObject(TrackpadPreferences.encode(legacy));
        assertEquals(2, migrated.getInt("version"));
        assertFalse(migrated.getBoolean("dragPriority"));
        assertFalse(TrackpadPreferences.decode(TrackpadPreferences.encode(
                chosen.with(Option.DRAG_PRIORITY, false))).dragPriority);
    }

    @Test public void damagedAndFutureValuesCannotBecomeWritableDefaults() throws Exception {
        String encoded = TrackpadPreferences.encode(TrackpadConfig.DEFAULT);
        assertNull(TrackpadPreferences.decode("{"));
        assertNull(TrackpadPreferences.decode("{}"));
        assertNull(TrackpadPreferences.decode(new JSONObject(encoded).put("version", 3).toString()));
        assertNull(TrackpadPreferences.decode(new JSONObject(encoded).put("dragPriority", "true").toString()));
        assertNull(TrackpadPreferences.decode(new JSONObject(encoded).put("dragPriority", (Object)null).toString()));
        assertNull(TrackpadPreferences.decode(new JSONObject(encoded).put("pure", "false").toString()));
        assertNull(TrackpadPreferences.decode(new JSONObject(encoded).put("LEFT", "FUTURE").toString()));
    }
}
