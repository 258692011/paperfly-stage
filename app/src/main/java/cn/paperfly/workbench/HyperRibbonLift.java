package cn.paperfly.workbench;

/**
 * A lifted pane follows the pointer. Crossed neighbours make room using their existing
 * springs, while the session order stays unchanged until a valid release.
 */
final class HyperRibbonLift {
    private HyperRibbonSession.LayoutSnapshot layout;
    private String foreground;
    private int source, previous, destination;
    private StageMotion x, y;
    private double startX, startY, startCentre, inset;
    private float slop;

    boolean active() { return layout != null; }
    boolean showing() { return foreground != null; }
    boolean raised(String id) { return foreground != null && foreground.equals(id); }

    boolean begin(HyperRibbonSession.LayoutSnapshot snapshot, String id, StageMotion x, StageMotion y) {
        if (active() || snapshot.order.size() < 2 || !snapshot.isOnScreen(id)) return false;
        source = previous = destination = snapshot.order.indexOf(id);
        layout = snapshot;
        // Reordering should feel the same regardless of the visible seam width.
        slop = 4.5f * snapshot.density;
        inset = Math.min(22.5 * snapshot.density, snapshot.viewportWidth * .1);
        foreground = id;
        this.x = x;
        this.y = y;
        startX = x.value;
        startY = y.value;
        StageLayout.Bounds pane = bounds(source);
        // A new gesture can catch a pane while its previous placement is still settling.
        startCentre = (pane.left + pane.right) * .5 + startX - x.target;
        return true;
    }

    /** Returns true only when a new insertion slot needs to be previewed. */
    boolean move(float dx, float dy) {
        if (!active()) return false;
        StageLayout.Bounds original = bounds(source);
        double centre = startCentre + dx;
        double limited = Math.max(Math.min(inset, startCentre),
                Math.min(Math.max(layout.viewportWidth - inset, startCentre), centre));
        x.snap(startX + (limited - startCentre));
        double verticalRange = original.height() * .1;
        y.snap(Math.max(0, startY + Math.max(-verticalRange, Math.min(verticalRange, dy))));

        // Always compare with the original row, even after a neighbour has slid
        // across the pointer. A small dead band avoids toggling at a boundary.
        previous = destination;
        while (destination > 0 && visible(destination - 1)
                && centre < boundary(destination - 1) - slop) destination--;
        while (destination + 1 < layout.order.size() && visible(destination + 1)
                && centre > boundary(destination) + slop) destination++;
        return destination != previous;
    }

    private StageLayout.Bounds bounds(int index) {
        return layout.boundsOf(layout.order.get(index));
    }

    private boolean visible(int index) {
        return layout.isOnScreen(layout.order.get(index));
    }

    private float boundary(int left) {
        StageLayout.Bounds a = bounds(left), b = bounds(left + 1);
        // A partly visible neighbour must still be reachable from this display.
        return (Math.max(0f, a.left) + a.right + b.left + Math.min(layout.viewportWidth, b.right)) * .25f;
    }

    private float shift(float left, int slot) {
        StageLayout.Bounds origin = bounds(source);
        if (left < origin.left && left >= bounds(slot).left) return origin.width() + layout.gapPx;
        if (left > origin.left && left <= bounds(slot).left) return -origin.width() - layout.gapPx;
        return 0f;
    }

    /** Retarget by the delta so app-specific letterboxing and in-flight velocities survive. */
    void shiftSibling(String id, StageMotion motion) {
        if (!active() || raised(id)) return;
        StageLayout.Bounds b = layout.boundsOf(id);
        if (b == null) return;
        motion.target(motion.target + shift(b.left, destination) - shift(b.left, previous));
    }

    boolean finish(HyperRibbonSession session, HyperRibbonSession.LayoutSnapshot current, boolean commit) {
        if (!active()) return false;
        boolean changed = commit && layout == current && source != destination
                && session.moveToIndex(foreground, destination);
        // Retain stacking order while the host redirects the springs to the final layout.
        layout = null;
        x = y = null;
        return changed;
    }

    void settled() {
        if (!active()) foreground = null;
    }

    void clear() {
        layout = null;
        x = y = null;
        foreground = null;
    }
}
