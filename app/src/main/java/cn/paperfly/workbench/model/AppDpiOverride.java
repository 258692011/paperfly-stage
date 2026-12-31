package cn.paperfly.workbench.model;

import java.util.Objects;

/**
 * Per-application local DPI override, independent of external projection settings and saved
 * workspace combinations. Preset and explicit custom DPI are mutually exclusive.
 */
public final class AppDpiOverride {
    public static final int UNSET_DPI = 0;
    public static final int MIN_DPI = 100;
    public static final int MAX_DPI = 640;

    public enum Preset {
        AUTO("auto"),
        SMALLER("smaller"),
        LARGER("larger");

        public final String key;

        Preset(String key) {
            this.key = key;
        }

        public static Preset fromKey(String key) {
            if (key != null) {
                for (Preset preset : values()) {
                    if (preset.key.equals(key)) return preset;
                }
            }
            return null;
        }
    }

    public static final AppDpiOverride DEFAULT = new AppDpiOverride(Preset.AUTO, UNSET_DPI);

    public final Preset preset;
    public final int customDpi;

    private AppDpiOverride(Preset preset, int customDpi) {
        this.preset = Objects.requireNonNull(preset, "Preset required");
        this.customDpi = customDpi;
    }

    public static boolean isValidCustomDpi(int dpi) {
        return dpi >= MIN_DPI && dpi <= MAX_DPI;
    }

    public static AppDpiOverride ofPreset(Preset preset) {
        Preset normalized = preset == null ? Preset.AUTO : preset;
        return normalized == Preset.AUTO ? DEFAULT : new AppDpiOverride(normalized, UNSET_DPI);
    }

    public static AppDpiOverride ofCustomDpi(int dpi) {
        if (dpi == UNSET_DPI) return DEFAULT;
        if (!isValidCustomDpi(dpi)) throw new IllegalArgumentException("Invalid app DPI: " + dpi);
        return new AppDpiOverride(Preset.AUTO, dpi);
    }

    public boolean isDefault() {
        return preset == Preset.AUTO && customDpi == UNSET_DPI;
    }

    public boolean hasCustomDpi() {
        return customDpi >= MIN_DPI && customDpi <= MAX_DPI;
    }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof AppDpiOverride that
                && preset == that.preset && customDpi == that.customDpi;
    }

    @Override public int hashCode() {
        return Objects.hash(preset, customDpi);
    }

    @Override public String toString() {
        return hasCustomDpi() ? "AppDpiOverride{dpi=" + customDpi + "}"
                : "AppDpiOverride{preset=" + preset.key + "}";
    }
}
