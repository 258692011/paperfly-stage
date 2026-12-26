package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceCard;
import java.util.ArrayList;
import java.util.List;

/** A temporary redistribution inside a split card. No draft or recipe is replaced. */
final class SplitEmphasis {
    final WorkspaceCard original, enlarged;
    final String returnFocus;

    SplitEmphasis(WorkspaceCard card, int index) {
        if (card.effectiveFreeform() || card.apps.size() < 2 || index < 0 || index >= card.apps.size())
            throw new IllegalArgumentException("Invalid split member");
        original = card;
        returnFocus = card.focusedWindowId;
        List<Float> weights = new ArrayList<>(card.weights);
        float old = weights.get(index);
        // Preserve the relative sizes of the other panes. Leave every peer accessible.
        float chosen = Math.min(.92f, Math.max(.73f, old + (1f - old) * .35f));
        if (chosen <= old) throw new IllegalArgumentException("Already at maximum");
        for (int i = 0; i < weights.size(); i++)
            weights.set(i, i == index ? chosen : weights.get(i) * (1f - chosen) / (1f - old));
        enlarged = card.withSplit(weights, card.axis);
    }

    boolean applies(WorkspaceCard card) {
        return card != null && !card.effectiveFreeform() && card.id.equals(original.id)
                && card.axis == original.axis && card.apps.equals(original.apps)
                && card.paneWeights.equals(original.paneWeights);
    }
}
