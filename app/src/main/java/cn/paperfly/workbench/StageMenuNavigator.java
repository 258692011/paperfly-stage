package cn.paperfly.workbench;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Each screen holds only the route to its parent. Reopening builds the parent
 * from current state and restores its own route, without keeping old Views alive.
 */
final class StageMenuNavigator {
    record Parent(String title, Runnable reopen) {
        Parent {
            if (title == null || title.isEmpty()) title = "上一级";
            Objects.requireNonNull(reopen);
        }
    }

    private Parent parent;
    private Runnable inline;

    void parent(Parent route) { parent = route; }
    void inline(Runnable action) { inline = action; }

    boolean back(Consumer<Runnable> afterDismiss) {
        if (inline != null) {
            inline.run();
            return true;
        }
        if (parent == null) return false;
        afterDismiss.accept(parent.reopen());
        return true;
    }
}
