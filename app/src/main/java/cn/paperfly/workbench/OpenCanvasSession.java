package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Session state for up to three live cards. Pairs share one divider on either axis
 * and remember the expanded extent of each card. Three-card arrangements:
 *   * 3 apps, 0 expanded: 3-column equal split (1/3 | 1/3 | 1/3) at 1.0x with two dividers.
 *   * 3 apps, 1 expanded: 2+1 T-stack (2 HALF on top row + 1 FULL on bottom row at ~0.908x).
 *   * 3 apps, 2 expanded: 2D canvas (2 FULL stacked on left + 1 HALF on right; focusing left zooms
 *     to ~0.920x with bottom & right peeks; focusing right zooms out to show all 3 live!).
 *   * 3 apps, 3 expanded: 3 FULL 2D canvas (2 on top + 1 on bottom; whichever is focused, the other
 *     two BOTH peek simultaneously for 1-tap switching!).
 * - Supports 4-finger Panoramic Overview without resizing any VirtualDisplay.
 */
final class OpenCanvasSession {
    static final int MAX_VISIBLE = 3;
    enum SplitRatio {
        LEFT_NARROW(.3f), EQUAL(.5f), LEFT_WIDE(.7f);

        final float fraction;

        SplitRatio(float fraction) { this.fraction = fraction; }
    }

    private List<String> available = Collections.emptyList();
    private final List<String> visible = new ArrayList<>(MAX_VISIBLE);
    private final boolean[] expanded = new boolean[MAX_VISIBLE];
    private int focusedSlot = 0;
    private boolean overview = false;
    private OpenCanvasPair pair = OpenCanvasPair.DEFAULT;
    private record Expansion(String target, String focus, String member) {}
    private Expansion expansion;

    void sync(List<String> orderedCardIds) {
        sync(orderedCardIds, null);
    }

    // A picker replacement is registered before its first layout. Do not let the
    // auto-fill pass turn it into an already-visible card (a swap).
    void sync(List<String> orderedCardIds, String pendingReplacementId) {
        if (orderedCardIds == null) orderedCardIds = Collections.emptyList();
        if (available.equals(orderedCardIds)) {
            clampFocus();
            return;
        }
        String previousFocusedId = focusedCardId();
        List<String> prevVisible = new ArrayList<>(visible);
        boolean[] prevExpanded = expanded.clone();
        List<String> previouslyAvailable = available;
        available = new ArrayList<>(orderedCardIds);
        visible.retainAll(available);
        for (String cardId : available) {
            if (visible.size() == MAX_VISIBLE) break;
            if (!cardId.equals(pendingReplacementId) && !previouslyAvailable.contains(cardId) && !visible.contains(cardId)) {
                visible.add(cardId);
            }
        }
        if (visible.isEmpty() && !available.isEmpty()) {
            for (String cardId : available) {
                if (visible.size() == MAX_VISIBLE) break;
                visible.add(cardId);
            }
        }
        for (int i = 0; i < MAX_VISIBLE; i++) {
            if (i < visible.size()) {
                int oldIdx = prevVisible.indexOf(visible.get(i));
                expanded[i] = oldIdx >= 0 && oldIdx < MAX_VISIBLE && prevExpanded[oldIdx];
            } else {
                expanded[i] = false;
            }
        }
        if (previousFocusedId != null) {
            int restored = visible.indexOf(previousFocusedId);
            if (restored >= 0) focusedSlot = restored;
        }
        if (!prevVisible.equals(visible)) pair = OpenCanvasPair.DEFAULT.withAxis(pair.axis());
        if (expansion != null && (size() < 2 || indexOf(expansion.target) < 0)) expansion = null;
        clampFocus();
    }

    void clear() {
        available = Collections.emptyList();
        visible.clear();
        for (int i = 0; i < MAX_VISIBLE; i++) expanded[i] = false;
        focusedSlot = 0;
        overview = false;
        pair = OpenCanvasPair.DEFAULT;
        expansion = null;
    }

    int size() { return visible.size(); }

    int indexOf(String cardId) { return cardId == null ? -1 : visible.indexOf(cardId); }

    private List<String> visibleSnapshot = Collections.emptyList();

    List<String> visibleCardIds() {
        if (!visible.equals(visibleSnapshot)) {
            visibleSnapshot = Collections.unmodifiableList(new ArrayList<>(visible));
        }
        return visibleSnapshot;
    }

    private OpenCanvasLayout restingLayout;

    OpenCanvasLayout layout(int width, int height, float density) {
        if (restingLayout == null || !restingLayout.matches(width, height, density, this)) {
            restingLayout = new OpenCanvasLayout(width, height, density, size(), focusedSlot(),
                    isOverview(), expanded, pair);
        }
        return restingLayout;
    }

    int focusedSlot() { return visible.isEmpty() ? -1 : focusedSlot; }

    String focusedCardId() {
        return focusedSlot >= 0 && focusedSlot < visible.size() ? visible.get(focusedSlot) : null;
    }

    boolean isOverview() { return overview && visible.size() >= 2; }

    boolean setOverview(boolean enabled) {
        boolean next = enabled && visible.size() >= 2;
        if (overview == next) return false;
        overview = next;
        return true;
    }

    boolean toggleOverview() { return setOverview(!isOverview()); }

    boolean isExpanded(int slot) {
        return slot >= 0 && slot < visible.size() && expanded[slot];
    }

    int expandedCount() {
        int n = 0;
        for (int i = 0; i < visible.size(); i++) if (expanded[i]) n++;
        return n;
    }

    boolean[] expandedSnapshot() {
        boolean[] copy = new boolean[visible.size()];
        for (int i = 0; i < copy.length; i++) copy[i] = expanded[i];
        return copy;
    }

    // Remember just the change made by the window menu. Never replay a list of
    // members over subsequent closes, moves, or an explicit arrangement.
    boolean expandTemporarily(String cardId, String focusedMember) {
        int slot = indexOf(cardId);
        if (slot < 0 || size() < 2 || isExpanded(slot) || isOverview()) return false;
        Expansion origin = new Expansion(cardId, focusedCardId(), focusedMember);
        setExpanded(slot, true);
        expansion = origin;
        return true;
    }

    boolean canRestoreExpansion() { return expansion != null; }

    String returnMember() { return expansion == null ? null : expansion.member; }

    boolean restoresExpansion(String cardId) {
        return expansion != null && expansion.target.equals(cardId);
    }

    boolean restoreExpansion() {
        Expansion origin = expansion;
        expansion = null;
        if (origin == null || !setExpanded(indexOf(origin.target), false)) return false;
        overview = false;
        focusCard(origin.focus);
        return true;
    }

    boolean setExpanded(int slot, boolean value) {
        if (slot < 0 || slot >= visible.size()) return false;
        if (expanded[slot] == value) return false;
        expansion = null;
        expanded[slot] = value;
        if (value) {
            overview = false;
            focusedSlot = slot;
        }
        clampFocus();
        return true;
    }

    boolean toggleExpanded(int slot) {
        if (slot < 0 || slot >= visible.size()) return false;
        return setExpanded(slot, !expanded[slot]);
    }

    /** Preset: set exact expanded count (0..visible.size()), prioritizing focusedSlot first. */
    boolean applyExpandedCount(int targetCount) {
        int count = visible.size();
        if (count < 2) return false;
        int clamped = Math.max(0, Math.min(count, targetCount));
        boolean[] next = new boolean[count];
        int remaining = clamped;
        if (remaining > 0 && focusedSlot >= 0 && focusedSlot < count) {
            next[focusedSlot] = true;
            remaining--;
        }
        for (int i = 0; i < count && remaining > 0; i++) {
            if (!next[i]) {
                next[i] = true;
                remaining--;
            }
        }
        boolean changed = false;
        for (int i = 0; i < count; i++) {
            if (expanded[i] != next[i]) {
                expanded[i] = next[i];
                changed = true;
            }
        }
        if (clamped == 0 && pair.split() != .5f) {
            pair = pair.at(.5f);
            changed = true;
        }
        if (overview) {
            overview = false;
            changed = true;
        }
        if (changed) expansion = null;
        clampFocus();
        return changed;
    }

    boolean expandAll() { return applyExpandedCount(visible.size()); }

    boolean shrinkAll() { return applyExpandedCount(0); }

    OpenCanvasPair pair() { return pair; }

    boolean setPairAxis(OpenCanvasPair.Axis axis) {
        if (size() != 2 || axis == null || pair.axis() == axis) return false;
        pair = pair.withAxis(axis);
        overview = false;
        return true;
    }

    boolean setSplitRatio(SplitRatio ratio) {
        return ratio != null && setDividerPosition(ratio.fraction);
    }

    // The layout has already applied the magnetic stops, exactly once.
    boolean setDividerPosition(float position) {
        if (size() != 2 || !Float.isFinite(position)) return false;
        position = Math.max(OpenCanvasPair.MIN_PEEK, Math.min(1f - OpenCanvasPair.MIN_PEEK, position));
        OpenCanvasPair next = pair.at(position);
        int large = position > OpenCanvasPair.MAX_SPLIT ? 0 : position < OpenCanvasPair.MIN_SPLIT ? 1 : -1;
        boolean changed = overview || !next.equals(pair);
        if (large < 0) {
            changed |= expanded[0] || expanded[1];
            expanded[0] = expanded[1] = false;
        } else {
            changed |= !expanded[large] || focusedSlot != large;
            expanded[large] = true;
            focusedSlot = large;
        }
        if (changed) {
            pair = next;
            overview = false;
            expansion = null;
        }
        return changed;
    }

    String layoutSummary() {
        int count = visible.size();
        if (count <= 1) return "单窗全景";
        int expCount = expandedCount();
        if (count == 2) {
            if (expCount == 2) return "双大窗虚拟屏";
            if (expCount == 1) return "单窗展开";
            if (pair.split() == .5f) return "5:5 等分";
            if (pair.split() == .3f) return "3:7 分屏";
            if (pair.split() == .7f) return "7:3 分屏";
            return "自由比例分屏";
        }
        if (expCount == 0) return "三列并排";
        if (expCount == 1) return "品字 2+1";
        if (expCount == 2) return "左二右一";
        return "三大窗全景";
    }

    boolean acceptsInput(String cardId) {
        return !isOverview() && cardId != null && cardId.equals(focusedCardId());
    }

    // A Dock drop with room adds a hidden card, even when released over another tile.
    String dropTarget(String sourceId, String hitId) {
        return size() < MAX_VISIBLE && indexOf(sourceId) < 0 ? null : hitId;
    }

    boolean acceptsDrop(String sourceId, String targetId) {
        return CardPlacement.acceptsDrop(visible, MAX_VISIBLE, sourceId, targetId);
    }

    boolean needsReplacementTarget(String cardId) {
        return CardPlacement.needsTarget(visible, MAX_VISIBLE, cardId);
    }

    boolean focusSlot(int slot) {
        if (slot < 0 || slot >= visible.size()) return false;
        boolean changed = focusedSlot != slot;
        focusedSlot = slot;
        return changed;
    }

    boolean focusCard(String cardId) {
        int slot = indexOf(cardId);
        return slot >= 0 && focusSlot(slot);
    }

    boolean selectFromOverview(int slot) {
        if (slot < 0 || slot >= visible.size()) return false;
        boolean wasOverview = overview;
        overview = false;
        boolean focusChanged = focusSlot(slot);
        return wasOverview || focusChanged;
    }

    boolean cycleFocus(boolean reverse) {
        int count = visible.size();
        if (count < 2) return false;
        int next = (focusedSlot + (reverse ? count - 1 : 1)) % count;
        overview = false;
        return focusSlot(next);
    }

    boolean reveal(String cardId, String preferredId) {
        String fallback = indexOf(preferredId) >= 0 ? preferredId : focusedCardId();
        return select(CardPlacement.select(visible, MAX_VISIBLE, cardId, fallback, false));
    }

    boolean replaceSlot(String cardId, String targetCardId) {
        return select(CardPlacement.select(visible, MAX_VISIBLE, cardId, targetCardId, true));
    }

    private boolean select(CardPlacement placement) {
        if (placement == null) return false;
        if (placement.action() == CardPlacement.Action.SWAP) {
            if (!swapSlots(indexOf(placement.source()), indexOf(placement.target()))) return false;
        } else if (!placement.apply(available, visible, MAX_VISIBLE)) {
            return false;
        }
        overview = false;
        focusedSlot = indexOf(placement.source());
        if (placement.action() != CardPlacement.Action.FOCUS) expansion = null;
        if (placement.action() == CardPlacement.Action.APPEND) {
            expanded[focusedSlot] = false;
            pair = OpenCanvasPair.DEFAULT.withAxis(pair.axis());
        }
        return placement.action() != CardPlacement.Action.FOCUS;
    }

    boolean swapSlots(int firstSlot, int secondSlot) {
        if (firstSlot < 0 || secondSlot < 0 || firstSlot >= visible.size()
                || secondSlot >= visible.size() || firstSlot == secondSlot) {
            return false;
        }
        expansion = null;
        Collections.swap(visible, firstSlot, secondSlot);
        // In 2-app mode, preserve each app's own expanded size as it moves left <-> right (matches OPPO 14c).
        // In 3-app 2D topologies (1-expanded / 2-expanded), slot geometry is grouped by expanded[],
        // so keeping expanded[] anchored to the slot lets dragging a window onto a different-sized slot
        // genuinely swap their visual positions!
        if (visible.size() == 2) {
            pair = pair.swapped();
            boolean tmp = expanded[firstSlot];
            expanded[firstSlot] = expanded[secondSlot];
            expanded[secondSlot] = tmp;
        }
        if (focusedSlot == firstSlot) focusedSlot = secondSlot;
        else if (focusedSlot == secondSlot) focusedSlot = firstSlot;
        clampFocus();
        return true;
    }

    boolean swapWithNeighbor(int slot) {
        if (visible.size() < 2 || slot < 0 || slot >= visible.size()) return false;
        int neighbor = slot + 1 < visible.size() ? slot + 1 : slot - 1;
        return swapSlots(slot, neighbor);
    }

    private void clampFocus() {
        if (visible.isEmpty()) {
            focusedSlot = 0;
            overview = false;
            return;
        }
        if (focusedSlot < 0) focusedSlot = 0;
        if (focusedSlot >= visible.size()) focusedSlot = visible.size() - 1;
        if (visible.size() < 2) overview = false;
    }
}
