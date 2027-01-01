package cn.paperfly.workbench;

import android.content.Context;
import android.view.PointerIcon;
import android.view.View;
import cn.paperfly.workbench.external.ExternalPointerTarget.Shape;
import java.util.function.IntFunction;

/**
 * Maps {@link Shape} to native Android system {@link PointerIcon} instances with per-shape caching
 * so hover resolution on host UI views performs no repeated icon lookups or allocations.
 */
final class HostPointerIcons {
    static final int NO_TYPE = -1;

    private static final Cache<PointerIcon> SYSTEM_CACHE = new Cache<>();

    private HostPointerIcons() {}

    /** Pure Java mapping from external/host cursor shapes to Android PointerIcon system type constants. */
    static int systemType(Shape shape) {
        if (shape == null) return NO_TYPE;
        return switch (shape) {
            case ARROW -> PointerIcon.TYPE_ARROW;
            case HAND -> PointerIcon.TYPE_HAND;
            case GRAB -> PointerIcon.TYPE_GRAB;
            case HORIZONTAL -> PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW;
            case VERTICAL -> PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW;
            case DIAGONAL_DOWN -> PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW;
            case DIAGONAL_UP -> PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW;
        };
    }

    /** Resolves and caches the system PointerIcon for a Shape, or null when shape/context is null. */
    static PointerIcon forShape(Context context, Shape shape) {
        if (context == null || shape == null) return null;
        PointerIcon cached = SYSTEM_CACHE.peek(shape);
        if (cached != null) return cached;
        Context app = context.getApplicationContext();
        Context target = app != null ? app : context;
        return SYSTEM_CACHE.getOrCreate(shape, type -> PointerIcon.getSystemIcon(target, type));
    }

    static PointerIcon arrow(Context context) {
        return forShape(context, Shape.ARROW);
    }

    static PointerIcon hand(Context context) {
        return forShape(context, Shape.HAND);
    }

    /** Applies the cached hand pointer icon to a clickable leaf control (never a blank container). */
    static void setHand(View view) {
        setHand(view, true);
    }

    /** Applies the cached hand pointer icon when interactive, or clears it so blank/disabled views stay default. */
    static void setHand(View view, boolean interactive) {
        if (view != null) {
            view.setPointerIcon(shouldSetHand(interactive, view.isEnabled()) ? hand(view.getContext()) : null);
        }
    }

    /**
     * Pure-Java decision matching {@code ExternalPointerHit} so non-clickable container blank areas
     * never receive a non-null PointerIcon via {@code setPointerIcon}.
     */
    static boolean shouldSetHand(boolean clickable, boolean enabled) {
        return clickable && enabled;
    }

    /** Fixed-size array cache indexed by {@link Shape#ordinal()} for O(1), allocation-free lookups. */
    static final class Cache<T> {
        private final Object[] entries = new Object[Shape.values().length];

        @SuppressWarnings("unchecked")
        T peek(Shape shape) {
            return shape == null ? null : (T) entries[shape.ordinal()];
        }

        void put(Shape shape, T value) {
            if (shape != null) entries[shape.ordinal()] = value;
        }

        T getOrCreate(Shape shape, IntFunction<T> factory) {
            if (shape == null) return null;
            T cached = peek(shape);
            if (cached != null) return cached;
            T created = factory.apply(systemType(shape));
            put(shape, created);
            return created;
        }
    }
}
