package cn.paperfly.workbench.model;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Global display choices. Neither a saved combination nor a task owns these preferences. */
public final class WindowPreferences {
    public enum Option {
        ONE_STEP_LEFT, HIDE_RAIL_ADD, HIDE_RAIL_BADGES, HORIZONTAL_HUB,
        HIDE_DESKTOP_ADD, COMPACT_DESKTOP_TITLE, LIGHTEN_WALLPAPER
    }

    public enum IconSize { SMALL, STANDARD, LARGE }

    public record AppKey(String packageName, int userId) {
        public AppKey {
            WorkspaceLibrary.validatePackageName(packageName);
            if (userId < 0) throw new IllegalArgumentException("Invalid app user");
        }

        /** Earlier component lists accept names that cannot safely key a preference. */
        public static AppKey forTarget(AppTarget target) {
            try {
                return new AppKey(target.packageName, target.userId);
            } catch (IllegalArgumentException legacyName) {
                return null;
            }
        }
    }

    /** Aspect of the free content area, excluding the title and any temporary snap bounds. */
    public record Ratio(float aspect, boolean locked) {
        public Ratio {
            if (!Float.isFinite(aspect) || aspect < .01f || aspect > 100f)
                throw new IllegalArgumentException("Invalid desktop aspect");
        }
    }

    public static final WindowPreferences DEFAULT = new WindowPreferences(
            Collections.emptySet(), IconSize.STANDARD, Collections.emptyMap(), Collections.emptySet());

    public final Set<Option> options;
    public final IconSize iconSize;
    public final Map<AppKey, Ratio> desktopRatios;
    public final Set<AppKey> preserveLongPress;

    public WindowPreferences(Set<Option> options, IconSize iconSize, Map<AppKey, Ratio> ratios,
                             Set<AppKey> preserveLongPress) {
        EnumSet<Option> copy = EnumSet.noneOf(Option.class);
        copy.addAll(options);
        this.options = Collections.unmodifiableSet(copy);
        this.iconSize = Objects.requireNonNull(iconSize);
        Map<AppKey, Ratio> entries = new LinkedHashMap<>();
        for (Map.Entry<AppKey, Ratio> entry : ratios.entrySet())
            entries.put(Objects.requireNonNull(entry.getKey()), Objects.requireNonNull(entry.getValue()));
        desktopRatios = Collections.unmodifiableMap(entries);
        LinkedHashSet<AppKey> protectedApps = new LinkedHashSet<>();
        for (AppKey app : preserveLongPress) protectedApps.add(Objects.requireNonNull(app));
        this.preserveLongPress = Collections.unmodifiableSet(protectedApps);
    }

    public boolean enabled(Option option) { return options.contains(option); }

    public WindowPreferences with(Option option, boolean enabled) {
        if (enabled(option) == enabled) return this;
        EnumSet<Option> next = EnumSet.noneOf(Option.class);
        next.addAll(options);
        if (enabled) next.add(option);
        else next.remove(option);
        return new WindowPreferences(next, iconSize, desktopRatios, preserveLongPress);
    }

    public WindowPreferences withIconSize(IconSize value) {
        return value == iconSize ? this : new WindowPreferences(options, value, desktopRatios, preserveLongPress);
    }

    public WindowPreferences withRatio(AppKey key, Ratio value) {
        Objects.requireNonNull(key);
        if (Objects.equals(desktopRatios.get(key), value)) return this;
        Map<AppKey, Ratio> next = new LinkedHashMap<>(desktopRatios);
        if (value == null) next.remove(key);
        else next.put(key, value);
        return new WindowPreferences(options, iconSize, next, preserveLongPress);
    }

    public WindowPreferences withPreservedLongPress(AppKey key, boolean preserve) {
        Objects.requireNonNull(key);
        if (preserveLongPress.contains(key) == preserve) return this;
        Set<AppKey> next = new LinkedHashSet<>(preserveLongPress);
        if (preserve) next.add(key);
        else next.remove(key);
        return new WindowPreferences(options, iconSize, desktopRatios, next);
    }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof WindowPreferences that
                && options.equals(that.options) && iconSize == that.iconSize
                && desktopRatios.equals(that.desktopRatios) && preserveLongPress.equals(that.preserveLongPress);
    }

    @Override public int hashCode() { return Objects.hash(options, iconSize, desktopRatios, preserveLongPress); }
}
