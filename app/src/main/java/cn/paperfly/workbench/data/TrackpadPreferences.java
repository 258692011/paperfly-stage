package cn.paperfly.workbench.data;

import cn.paperfly.workbench.model.TrackpadConfig;
import cn.paperfly.workbench.model.TrackpadConfig.Action;
import cn.paperfly.workbench.model.TrackpadConfig.Preset;
import cn.paperfly.workbench.model.TrackpadConfig.SwipeDirection;
import org.json.JSONException;
import org.json.JSONObject;

/** Versioned sub-document in external_display_prefs. Never changes a saved workspace. */
public final class TrackpadPreferences {
    private static final int VERSION = 1;

    private TrackpadPreferences() {}

    /** A missing key is the legacy external settings format. Null denotes protected data. */
    public static TrackpadConfig decode(String raw) {
        if (raw == null) return TrackpadConfig.DEFAULT;
        try {
            JSONObject obj = new JSONObject(raw);
            if (!Integer.valueOf(VERSION).equals(obj.get("version"))) return null;
            Action[] actions = new Action[SwipeDirection.values().length];
            for (SwipeDirection dir : SwipeDirection.values()) {
                actions[dir.ordinal()] = Action.valueOf(obj.getString(dir.name()));
            }
            return new TrackpadConfig(Preset.valueOf(obj.getString("preset")),
                    (Boolean)obj.get("inertia"), (Boolean)obj.get("pinch"), (Boolean)obj.get("smartZoom"),
                    (Boolean)obj.get("haptics"), (Boolean)obj.get("pure"), (Boolean)obj.get("tutorialSeen"), actions);
        } catch (JSONException | IllegalArgumentException | ClassCastException e) {
            return null;
        }
    }

    public static String encode(TrackpadConfig config) {
        try {
            JSONObject obj = new JSONObject().put("version", VERSION).put("preset", config.preset.name())
                    .put("inertia", config.inertia).put("pinch", config.pinch).put("smartZoom", config.smartZoom)
                    .put("haptics", config.haptics).put("pure", config.pure).put("tutorialSeen", config.tutorialSeen);
            for (SwipeDirection dir : SwipeDirection.values()) obj.put(dir.name(), config.action(dir).name());
            return obj.toString();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
