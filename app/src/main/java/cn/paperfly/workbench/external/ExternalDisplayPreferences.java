package cn.paperfly.workbench.external;

import android.content.Context;
import cn.paperfly.workbench.data.TrackpadPreferences;
import cn.paperfly.workbench.model.TrackpadConfig;
import android.content.SharedPreferences;
import cn.paperfly.workbench.model.WorkspaceMode;

/** Lightweight private preferences for external monitor projection and companion input. */
public final class ExternalDisplayPreferences {
    private static final String PREFS_NAME = "external_display_prefs";
    private static final String KEY_MODE = "preferred_mode";
    private static final String KEY_SCALE = "display_scale";
    private static final String KEY_ASPECT_MODE = "aspect_mode";
    private static final String KEY_CAP_4K = "cap_4k_canvas";
    private static final String KEY_SENSITIVITY = "touchpad_sensitivity";
    private static final String KEY_NATURAL_SCROLL = "natural_scroll";
    private static final String KEY_PROMPT_ON_CONNECT = "prompt_on_connect";
    private static final String KEY_EXTERNAL_WORKSPACE_MODE = "external_workspace_mode";
    private static final String KEY_APP_SCALE_PREFIX = "app_scale_";

    private static final String KEY_TRACKPAD = "trackpad";
    private final SharedPreferences prefs;
    private boolean protectedTrackpad;
    private TrackpadConfig trackpad;

    public TrackpadConfig trackpad() {
        if (trackpad == null) {
            try {
                trackpad = TrackpadPreferences.decode(prefs.getString(KEY_TRACKPAD, null));
            } catch (ClassCastException ignored) {
                // A non-string value also belongs to an unknown or damaged format.
            }
            protectedTrackpad = trackpad == null;
            if (protectedTrackpad) trackpad = TrackpadConfig.DEFAULT;
        }
        return trackpad;
    }

    public boolean setTrackpad(TrackpadConfig value) {
        trackpad();
        trackpad = value;
        if (protectedTrackpad) return false;
        prefs.edit().putString(KEY_TRACKPAD, TrackpadPreferences.encode(value)).apply();
        return true;
    }

    public ExternalDisplayPreferences(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public ExternalDisplayPolicy.Mode preferredMode() {
        return ExternalDisplayPolicy.Mode.fromKey(prefs.getString(KEY_MODE, ExternalDisplayPolicy.Mode.EXTENDED.key));
    }

    public void setPreferredMode(ExternalDisplayPolicy.Mode mode) {
        prefs.edit().putString(KEY_MODE, (mode == null ? ExternalDisplayPolicy.Mode.EXTENDED : mode).key).apply();
    }

    public ExternalDisplayPolicy.DisplayScale displayScale() {
        return ExternalDisplayPolicy.DisplayScale.fromKey(
                prefs.getString(KEY_SCALE, ExternalDisplayPolicy.DisplayScale.STANDARD.key));
    }

    public void setDisplayScale(ExternalDisplayPolicy.DisplayScale scale) {
        prefs.edit().putString(KEY_SCALE, (scale == null ? ExternalDisplayPolicy.DisplayScale.STANDARD : scale).key).apply();
    }

    public ExternalDisplayPolicy.AspectMode aspectMode() {
        return ExternalDisplayPolicy.AspectMode.fromKey(
                prefs.getString(KEY_ASPECT_MODE, ExternalDisplayPolicy.AspectMode.AUTO.key));
    }

    public void setAspectMode(ExternalDisplayPolicy.AspectMode mode) {
        prefs.edit().putString(KEY_ASPECT_MODE, (mode == null ? ExternalDisplayPolicy.AspectMode.AUTO : mode).key).apply();
    }

    public boolean capFourKCanvas() {
        return prefs.getBoolean(KEY_CAP_4K, true);
    }

    public void setCapFourKCanvas(boolean enabled) {
        prefs.edit().putBoolean(KEY_CAP_4K, enabled).apply();
    }

    public float touchpadSensitivity() {
        return Math.max(0.5f, Math.min(2.0f, prefs.getFloat(KEY_SENSITIVITY, 1.15f)));
    }

    public void setTouchpadSensitivity(float value) {
        prefs.edit().putFloat(KEY_SENSITIVITY, Math.max(0.5f, Math.min(2.0f, value))).apply();
    }

    public boolean naturalScroll() {
        return prefs.getBoolean(KEY_NATURAL_SCROLL, true);
    }

    public void setNaturalScroll(boolean natural) {
        prefs.edit().putBoolean(KEY_NATURAL_SCROLL, natural).apply();
    }

    public boolean promptOnConnect() {
        return prefs.getBoolean(KEY_PROMPT_ON_CONNECT, true);
    }

    public void setPromptOnConnect(boolean prompt) {
        prefs.edit().putBoolean(KEY_PROMPT_ON_CONNECT, prompt).apply();
    }

    /** Null means follow the phone's current mode; otherwise auto-switch on extended connect. */
    public WorkspaceMode externalWorkspaceMode() {
        return ExternalDisplayPolicy.resolveExternalWorkspaceMode(
                prefs.getString(KEY_EXTERNAL_WORKSPACE_MODE, WorkspaceMode.PC_DESKTOP.name()));
    }

    public void setExternalWorkspaceMode(WorkspaceMode mode) {
        prefs.edit().putString(KEY_EXTERNAL_WORKSPACE_MODE,
                ExternalDisplayPolicy.workspaceModeKey(mode)).apply();
    }

    public ExternalDisplayPolicy.AppScalePreset appScalePreset(String packageName) {
        if (packageName == null || packageName.isEmpty()) return ExternalDisplayPolicy.AppScalePreset.AUTO;
        return ExternalDisplayPolicy.AppScalePreset.fromKey(
                prefs.getString(KEY_APP_SCALE_PREFIX + packageName, ExternalDisplayPolicy.AppScalePreset.AUTO.key));
    }

    public void setAppScalePreset(String packageName, ExternalDisplayPolicy.AppScalePreset preset) {
        if (packageName == null || packageName.isEmpty()) return;
        SharedPreferences.Editor editor = prefs.edit();
        if (preset == null || preset == ExternalDisplayPolicy.AppScalePreset.AUTO) {
            editor.remove(KEY_APP_SCALE_PREFIX + packageName);
        } else {
            editor.putString(KEY_APP_SCALE_PREFIX + packageName, preset.key);
        }
        editor.apply();
    }
}
