package cn.paperfly.workbench;

import cn.paperfly.workbench.ContentGrabPolicy.RectInt;

/** Finds a single closed message on a plain chat background. All coordinates are sample pixels. */
final class ChatBubblePolicy {
    private ChatBubblePolicy() {}

    static boolean eligible(String pkg, int x, int y, int w, int h, float density) {
        return "com.tencent.mm".equals(pkg) && density > 0 && w > 0 && h > 0
                && x >= 48 * density && x < w - 48 * density
                && y >= 60 * density && y < h - 76 * density;
    }

    // Sample only the message column. Never guess a rectangle on a wallpaper, partial message,
    // blank area or full-width sheet. Avatar and input rows are not part of the exported crop.
    static RectInt find(int[] pixels, int w, int h, int x, int y, float d) {
        if (d <= 0 || w < 120 * d || h < 40 * d || pixels == null || (long) w * h != pixels.length
                || x < 0 || y < 0 || x >= w || y >= h) return null;
        int margin = Math.max(1, Math.round(3 * d));
        int bg = pixels[y * w + margin];
        int step = Math.max(1, Math.round(d));
        int side = Math.round(54 * d);
        if (x < side || x >= w - side) return null;
        int top = y, bottom = y;
        while (top > 0 && filledRow(pixels, w, top - 1, x, side, step, bg)) top--;
        while (bottom < h && filledRow(pixels, w, bottom, x, side, step, bg)) bottom++;
        if (top == 0 || bottom == h || bottom - top < d * 26 || bottom == y) return null;
        int left = x, right = x;
        int trim = Math.max(1, (bottom - top) / 8);
        while (left > margin && filledColumn(pixels, w, left - 1, top + trim, bottom - trim, step, bg)) left--;
        while (right < w - margin && filledColumn(pixels, w, right, top + trim, bottom - trim, step, bg)) right++;
        int near = Math.min(left, w - right);
        if (near < 48 * d || near > 94 * d || right - left < 26 * d || right == x) return null;
        int matching = 0, total = 0;
        for (int row = top; row < bottom; row += step) {
            if (!nearColor(pixels[row * w + margin], bg) || !nearColor(pixels[row * w + w - 1 - margin], bg))
                return null;
            for (int col = left; col < right; col += step) {
                total++;
                if (!nearColor(pixels[row * w + col], bg)) matching++;
            }
        }
        if (matching < total * .78f) return null;
        return new RectInt(left, top, right, bottom);
    }

    private static boolean filledRow(int[] p, int w, int y, int x, int side, int step, int bg) {
        int hits = 0;
        for (int i = Math.max(side, x - step * 12); i < Math.min(w - side, x + step * 12); i += step) {
            if (!nearColor(p[y * w + i], bg) && ++hits >= 5) return true;
        }
        return false;
    }

    private static boolean filledColumn(int[] p, int w, int x, int top, int bottom, int step, int bg) {
        int hits = 0;
        for (int i = top; i < bottom; i += step) {
            if (!nearColor(p[i * w + x], bg) && ++hits * step >= (bottom - top) * .45f) return true;
        }
        return false;
    }

    private static boolean nearColor(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) <= 9
                && Math.abs((a >> 8 & 255) - (b >> 8 & 255)) <= 9
                && Math.abs((a >> 16 & 255) - (b >> 16 & 255)) <= 9;
    }

    static boolean textBackground(int[] pixels, int width, RectInt r) {
        // Find the majority fill instead of sampling a point that may land on a character.
        int seed = 0, votes = 0;
        for (int y = r.top; y < r.bottom; y += 5) {
            for (int x = r.left; x < r.right; x += 5) {
                int color = pixels[y * width + x];
                if (votes == 0) seed = color;
                votes += nearColor(seed, color) ? 1 : -1;
            }
        }
        int count = 0, total = 0;
        for (int y = r.top; y < r.bottom; y += 3) {
            for (int x = r.left; x < r.right; x += 3) {
                if (nearColor(seed, pixels[y * width + x])) count++;
                total++;
            }
        }
        return count >= total * .62f;
    }
}
