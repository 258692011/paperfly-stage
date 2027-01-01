package cn.paperfly.workbench;

/** Only the same adjacent pair and a nearby second release count. No pending UI callbacks. */
final class DividerDoubleTap {
    private long last = -1;
    private float x, y;
    private String first, second;

    void clear() { last = -1; first = second = null; }

    boolean release(long now, float x, float y, String first, String second, int timeout, int slop) {
        float dx = x - this.x, dy = y - this.y;
        if (last >= 0 && now > last && now - last <= timeout
                && dx * dx + dy * dy <= (float) slop * slop
                && java.util.Objects.equals(this.first, first) && java.util.Objects.equals(this.second, second)) {
            clear();
            return true;
        }
        last = now;
        this.x = x;
        this.y = y;
        this.first = first;
        this.second = second;
        return false;
    }
}
