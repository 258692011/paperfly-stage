package cn.paperfly.workbench.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Pure-Java persisted configuration for the unified edge floating hub capsule.
 * Always keeps {@link Action#MENU} so users can never lock themselves out of workspace settings.
 */
public final class FloatingHubConfig {
    public static final int MIN_ACTIONS = 1;
    public static final int MAX_ACTIONS = 4;
    public static final float MIN_VERTICAL_FRACTION = 0.12f;
    public static final float MAX_VERTICAL_FRACTION = 0.78f;
    public static final float DEFAULT_VERTICAL_FRACTION = 0.26f;

    public enum Action {
        MENU("主菜单", "必留 · 打开工作台控制中心"),
        SWITCH_MODE("切换模式", "打开 6 种多任务模式"),
        OPEN_ON_PHYSICAL("回到物理屏", "当前应用切回物理主屏"),
        DOCK("展开 Dock", "浮出底部应用栏"),
        ADD_APP("添加应用", "打开应用选择器"),
        FULLSCREEN("工作台全屏", "切换沉浸全屏"),
        BACK_APP("发送返回", "向当前应用发送一次返回"),
        TRANSFER_SHELF("跨窗暂存架", "打开跨窗传输中转站"),
        HOME("回到主页面", "回到工作台管理主页");

        public final String label;
        public final String detail;

        Action(String label, String detail) {
            this.label = label;
            this.detail = detail;
        }
    }

    public enum IdleStyle {
        /** Collapse to a 4.5dp slim silver bar along the screen edge when idle. */
        EDGE_BAR("收成贴边细条", "平时仅留极细微条，轻点或向内轻滑展开"),
        /** Keep the expanded capsule visible at reduced alpha when idle. */
        TRANSLUCENT_CAPSULE("保持半透明胶囊", "常驻屏幕边缘，一步直达快捷按钮");

        public final String label;
        public final String detail;

        IdleStyle(String label, String detail) {
            this.label = label;
            this.detail = detail;
        }
    }

    public static final List<Action> DEFAULT_ACTIONS = Collections.unmodifiableList(
            Arrays.asList(Action.MENU, Action.SWITCH_MODE, Action.ADD_APP));

    public static final FloatingHubConfig DEFAULT = new FloatingHubConfig(
            DEFAULT_ACTIONS, IdleStyle.EDGE_BAR, false, DEFAULT_VERTICAL_FRACTION);

    public final List<Action> actions;
    public final IdleStyle idleStyle;
    public final boolean dockedRight;
    public final float verticalFraction;

    public FloatingHubConfig(List<Action> actions, IdleStyle idleStyle,
                             boolean dockedRight, float verticalFraction) {
        Objects.requireNonNull(actions, "Floating hub actions required");
        Objects.requireNonNull(idleStyle, "Floating hub idle style required");
        if (!Float.isFinite(verticalFraction) || verticalFraction < 0f || verticalFraction > 1f) {
            throw new IllegalArgumentException("Invalid floating hub verticalFraction");
        }
        LinkedHashSet<Action> unique = new LinkedHashSet<>();
        for (Action action : actions) {
            if (action == null) throw new IllegalArgumentException("Null floating hub action");
            if (!unique.add(action)) throw new IllegalArgumentException("Duplicate floating hub action");
        }
        if (unique.size() < MIN_ACTIONS || unique.size() > MAX_ACTIONS) {
            throw new IllegalArgumentException("Floating hub actions count out of bounds: " + unique.size());
        }
        if (!unique.contains(Action.MENU)) {
            throw new IllegalArgumentException("Floating hub must retain MENU action");
        }
        this.actions = Collections.unmodifiableList(new ArrayList<>(unique));
        this.idleStyle = idleStyle;
        this.dockedRight = dockedRight;
        this.verticalFraction = clampVerticalFraction(verticalFraction);
    }

    public static float clampVerticalFraction(float fraction) {
        if (!Float.isFinite(fraction)) return DEFAULT_VERTICAL_FRACTION;
        return Math.max(MIN_VERTICAL_FRACTION, Math.min(MAX_VERTICAL_FRACTION, fraction));
    }

    public boolean contains(Action action) {
        return action != null && actions.contains(action);
    }

    /** Return actions with MENU pinned first (top in vertical capsules) while preserving relative order of others. */
    public List<Action> verticalOrderedActions() {
        if (!actions.isEmpty() && actions.get(0) == Action.MENU) return actions;
        List<Action> ordered = new ArrayList<>(actions.size());
        if (actions.contains(Action.MENU)) ordered.add(Action.MENU);
        for (Action action : actions) {
            if (action != Action.MENU) ordered.add(action);
        }
        return Collections.unmodifiableList(ordered);
    }

    /** Toggle an optional action in place, keeping MENU at the leading position. */
    public FloatingHubConfig toggleAction(Action action) {
        if (action == null || action == Action.MENU) return this;
        List<Action> next = new ArrayList<>(verticalOrderedActions());
        if (next.contains(action)) {
            next.remove(action);
        } else {
            if (next.size() >= MAX_ACTIONS) return this;
            next.add(action);
        }
        return new FloatingHubConfig(next, idleStyle, dockedRight, verticalFraction);
    }

    public FloatingHubConfig withActions(List<Action> next) {
        return new FloatingHubConfig(next, idleStyle, dockedRight, verticalFraction);
    }

    public FloatingHubConfig withIdleStyle(IdleStyle next) {
        Objects.requireNonNull(next, "Floating hub idle style required");
        return idleStyle == next ? this : new FloatingHubConfig(actions, next, dockedRight, verticalFraction);
    }

    public FloatingHubConfig withPosition(boolean nextDockedRight, float nextVerticalFraction) {
        float clamped = clampVerticalFraction(nextVerticalFraction);
        if (dockedRight == nextDockedRight && Math.abs(verticalFraction - clamped) < 0.0005f) return this;
        return new FloatingHubConfig(actions, idleStyle, nextDockedRight, clamped);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof FloatingHubConfig)) return false;
        FloatingHubConfig that = (FloatingHubConfig) other;
        return dockedRight == that.dockedRight
                && Float.compare(that.verticalFraction, verticalFraction) == 0
                && idleStyle == that.idleStyle
                && actions.equals(that.actions);
    }

    @Override
    public int hashCode() {
        int result = actions.hashCode();
        result = 31 * result + idleStyle.hashCode();
        result = 31 * result + (dockedRight ? 1 : 0);
        result = 31 * result + Float.floatToIntBits(verticalFraction);
        return result;
    }
}
