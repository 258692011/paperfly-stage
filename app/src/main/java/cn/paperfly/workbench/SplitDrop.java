package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.List;

/** Insertion choices for one drag. Hit the visible panes, preview the resulting layout. */
final class SplitDrop {
    record Slot(int index, StageLayout.Bounds bounds, String label) {}

    final WorkspaceCard target;
    private final WorkspaceCard railSource;
    private final boolean horizontal;
    private final StageLayout.Bounds area;
    private final float[] centers;
    private final Slot[] slots;

    /** A rail drag carries the entire immutable source card. A Dock drag carries one member. */
    SplitDrop(WorkspaceCard target, List<Float> visibleWeights, WorkspaceCard railSource, StageLayout.SplitArea split) {
        this.target = target;
        this.railSource = railSource;
        int incoming = railSource == null ? 1 : railSource.apps.size();
        horizontal = split.horizontal();
        area = split.bounds();
        float gap = split.gap();
        int count = target.apps.size();
        centers = new float[count];
        slots = new Slot[count + 1];
        float origin = horizontal ? area.left : area.top;
        float length = horizontal ? area.width() : area.height();
        float oldSpace = length - gap * (count - 1);
        float newSpace = Math.max(0, length - gap * (count + incoming - 1));
        // SplitWeights.join and reconcile allocate space by member count.
        float retained = count / (float) (count + incoming);
        float span = newSpace * (1 - retained) + gap * (incoming - 1);
        float visibleBefore = 0, before = 0;
        for (int i = 0; i <= count; i++) {
            float offset = origin + i * gap;
            float start = offset + newSpace * retained * before;
            StageLayout.Bounds bounds = horizontal
                    ? new StageLayout.Bounds(start, area.top, start + span, area.bottom)
                    : new StageLayout.Bounds(area.left, start, area.right, start + span);
            String label = i == 0 ? (horizontal ? "放在左侧" : "放在上方")
                    : i == count ? (horizontal ? "放在右侧" : "放在下方") : "插入此处";
            slots[i] = new Slot(i, bounds, label);
            if (i < count) {
                float weight = visibleWeights.get(i);
                centers[i] = offset + oldSpace * (visibleBefore + weight * .5f);
                visibleBefore += weight;
                before += target.weights.get(i);
            }
        }
    }

    boolean matchesRailCards(WorkspaceCard source, WorkspaceCard primary) {
        return railSource != null && railSource == source && target == primary;
    }

    /** Reserve the outside fifth on all four edges for explicit rail directions.
     * Near a divider the current axis wins, including temporarily emphasized panes. */
    Slot middleAt(float x, float y) {
        if (centers.length < 2 || Math.abs(x - area.left - area.width() * .5f) > area.width() * .3f
                || Math.abs(y - area.top - area.height() * .5f) > area.height() * .3f) return null;
        Slot slot = at(x, y);
        return slot.index() == 0 || slot.index() == centers.length ? null : slot;
    }

    Slot at(float x, float y) {
        float position = horizontal ? x : y;
        int index = 0;
        while (index < centers.length && position >= centers[index]) index++;
        return slots[index];
    }
}
