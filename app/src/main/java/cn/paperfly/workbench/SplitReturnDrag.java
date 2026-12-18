package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceCard;

/** A divider owns only its adjacent pair. Once picked, the source stays fixed across the other pane. */
final class SplitReturnDrag {
    final StageLayout.Bounds first, second, rail;
    final String firstId, secondId;
    private final boolean horizontal;
    private final float down, threshold;
    private StageLayout.Bounds selected;
    private boolean waiting;

    SplitReturnDrag(WorkspaceCard card, int boundary, StageLayout.Bounds area, boolean horizontal,
                    float gap, StageLayout.Bounds rail, float down, float threshold) {
        this.horizontal = horizontal;
        this.rail = rail;
        this.down = down;
        this.threshold = threshold;
        int axis = horizontal ? 1 : 2;
        first = PaneLayout.member(area, boundary, card.weights, axis, gap);
        second = PaneLayout.member(area, boundary + 1, card.weights, axis, gap);
        firstId = card.apps.get(boundary).id;
        secondId = card.apps.get(boundary + 1).id;
    }

    boolean waiting() { return waiting; }
    StageLayout.Bounds selected() { return selected; }

    boolean waitForPick() {
        if (selected != null || waiting) return false;
        waiting = true;
        return true;
    }

    boolean pick(float x, float y) {
        if (selected != null) return true;
        if (!waiting && Math.abs((horizontal ? x : y) - down) < threshold) return false;
        if (inside(first, x, y)) selected = first;
        else if (inside(second, x, y)) selected = second;
        if (selected != null) waiting = false;
        return selected != null;
    }

    String drop(float x, float y) {
        if (selected == null || !inside(rail, x, y)) return null;
        return selected == first ? firstId : secondId;
    }

    private static boolean inside(StageLayout.Bounds b, float x, float y) {
        return x >= b.left && x < b.right && y >= b.top && y < b.bottom;
    }
}
