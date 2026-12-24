package cn.paperfly.workbench;

/**
 * Logical canvases depend on the scene and chosen arrangement, never focus, overview,
 * or a live preview. A pair fills its cross axis. The three-window arrangements retain
 * their original zoom levels.
 * - Supports up to 2 simultaneous interactive dividers (3-column's 2 vertical dividers, and
 *   2+1 / 3-expanded's vertical + horizontal dividers), including seam dividers on expanded
 *   windows so users can drag back toward center to shrink a window to half-screen.
 */
final class OpenCanvasLayout {
    static final float GAP_DP = 8f;
    static final float EDGE_MARGIN_DP = 8f;
    static final float TRIO_TSTACK_SCALE = 0.908f;
    static final float TRIO_2D_SCALE = 0.920f;
    static final float OVERVIEW_PADDING_DP = 22f;
    static final float OVERVIEW_TOP_BAR_DP = 56f;
    static final float SPLIT_BREAKTHROUGH_LOW = 0.16f;
    static final float SPLIT_BREAKTHROUGH_HIGH = 0.84f;
    static final float TRI_EXPAND_WIDTH_RATIO = 0.58f;
    static final float TSTACK_EXPAND_THRESHOLD = 0.70f;
    static final float SEAM_SHRINK_LOW = 0.25f;
    static final float SEAM_SHRINK_HIGH = 0.75f;
    private static final float PEEK_VISIBLE_THRESHOLD = 0.58f;
    private static final float THUMBNAIL_SCALE_THRESHOLD = 0.65f;

    enum PeekEdge { NONE, LEFT, RIGHT, TOP, BOTTOM }

    enum DividerRole {
        SPLIT_2,
        HALF_NEXT_TO_FULL,
        SEAM_EXPANDED,
        TRI_COLUMN,
        TSTACK_TOP_PAIR,
        TSTACK_ROW
    }

    enum DragAction {
        NONE,
        SET_PAIR_POSITION,
        EXPAND_SLOT,
        SHRINK_SLOT,
        FOCUS_SLOT
    }

    static final class DividerSpec {
        final StageLayout.Bounds bounds;
        final int firstSlot;
        final int secondSlot;
        final boolean verticalBar;
        final DividerRole role;

        DividerSpec(StageLayout.Bounds bounds, int firstSlot, int secondSlot,
                    boolean verticalBar, DividerRole role) {
            this.bounds = bounds;
            this.firstSlot = firstSlot;
            this.secondSlot = secondSlot;
            this.verticalBar = verticalBar;
            this.role = role;
        }
    }

    static final class DividerDragOutcome {
        final StageLayout.Bounds[] previewRects;
        final float dividerCoord;
        final String hintText;
        final DragAction action;
        final int targetSlot;
        final float pairPosition;

        DividerDragOutcome(StageLayout.Bounds[] previewRects, float dividerCoord, String hintText,
                           DragAction action, int targetSlot) {
            this(previewRects, dividerCoord, hintText, action, targetSlot, Float.NaN);
        }

        private DividerDragOutcome(StageLayout.Bounds[] previewRects, float dividerCoord, String hintText,
                                   DragAction action, int targetSlot, float pairPosition) {
            this.previewRects = previewRects;
            this.dividerCoord = dividerCoord;
            this.hintText = hintText;
            this.action = action;
            this.targetSlot = targetSlot;
            this.pairPosition = pairPosition;
        }

        boolean highlighted() { return hintText != null && !hintText.isEmpty(); }
    }

    private final int sceneWidth;
    private final int sceneHeight;
    private final float density;
    private final boolean portrait;
    private final boolean stacked;
    private final float gap;
    private final float edgeMargin;
    private final int slotCount;
    private final int focusedSlot;
    private final boolean overview;
    private final boolean[] expanded;
    private final OpenCanvasPair pair;
    private final StageLayout.Bounds[] canvasPanes;
    private final StageLayout.Bounds[] screenRects;
    private final PeekEdge[] peekEdges;
    private final boolean[] thumbnails;
    private final DividerSpec[] dividers;

    OpenCanvasLayout(int width, int height, float density, int slotCount, int focusedSlot,
                     boolean overview, boolean[] expandedFlags, OpenCanvasPair pair) {
        if (width < 0 || height < 0 || !Float.isFinite(density) || density <= 0f
                || slotCount < 0 || slotCount > OpenCanvasSession.MAX_VISIBLE) {
            throw new IllegalArgumentException("Invalid OpenCanvas dimensions");
        }
        this.sceneWidth = width;
        this.sceneHeight = height;
        this.density = density;
        this.portrait = height > width;
        this.stacked = slotCount == 2 && pair.stacked(width, height);
        this.slotCount = slotCount;
        this.focusedSlot = slotCount == 0 ? -1 : Math.max(0, Math.min(slotCount - 1, focusedSlot));
        this.overview = overview && slotCount >= 2;
        this.pair = pair;

        this.expanded = new boolean[slotCount];
        int expCount = 0;
        for (int i = 0; i < slotCount; i++) {
            this.expanded[i] = expandedFlags != null && i < expandedFlags.length && expandedFlags[i];
            if (this.expanded[i]) expCount++;
        }

        float minSide = Math.max(0f, Math.min(width, height));
        this.gap = Math.min(Math.round(GAP_DP * density), Math.max(0f, minSide - 4f) / 6f);
        this.edgeMargin = Math.min(Math.round(EDGE_MARGIN_DP * density), Math.max(0f, minSide - 4f) / 6f);

        this.canvasPanes = new StageLayout.Bounds[slotCount];
        this.screenRects = new StageLayout.Bounds[slotCount];
        this.peekEdges = new PeekEdge[slotCount];
        this.thumbnails = new boolean[slotCount];

        float W = Math.max(1f, width);
        float H = Math.max(1f, height);

        // 1. Compute logical canvas sizes (NEVER depends on focusedSlot, or overview!)
        computeCanvasPanes(W, H, expCount);

        // 2. Compute screen rects, overview rects, and dividers.
        DividerSpec[] builtDividers = new DividerSpec[0];

        if (slotCount == 1) {
            screenRects[0] = new StageLayout.Bounds(0f, 0f, W, H);
        } else if (this.overview && width > 0 && height > 0) {
            computeOverviewRects(W, H, expCount);
        } else if (slotCount == 2) {
            float first = extent(canvasPanes[0]), second = extent(canvasPanes[1]);
            // Only the viewport moves on a peek tap. Anchor the focused pane on its outer edge.
            float end = expCount == 0 || this.focusedSlot == 0 ? first : (stacked ? H : W) - gap - second;
            screenRects[0] = pairRect(end - first, end);
            screenRects[1] = pairRect(end + gap, end + gap + second);
            builtDividers = new DividerSpec[]{
                    new DividerSpec(pairRect(end, end + gap), 0, 1, !stacked, DividerRole.SPLIT_2)
            };
        } else if (slotCount == 3) {
            if (expCount == 0) {
                // 3-column (or 3-row in portrait) equal split at 1.0x with TWO dividers! (OPPO 20_three_half_init.png!)
                if (portrait) {
                    float h = canvasPanes[0].height();
                    screenRects[0] = new StageLayout.Bounds(0f, 0f, W, h);
                    screenRects[1] = new StageLayout.Bounds(0f, h + gap, W, h * 2f + gap);
                    screenRects[2] = new StageLayout.Bounds(0f, (h + gap) * 2f, W, H);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(0f, h, W, h + gap), 0, 1, false, DividerRole.TRI_COLUMN),
                            new DividerSpec(new StageLayout.Bounds(0f, h * 2f + gap, W, (h + gap) * 2f), 1, 2, false, DividerRole.TRI_COLUMN)
                    };
                } else {
                    float w = canvasPanes[0].width();
                    screenRects[0] = new StageLayout.Bounds(0f, 0f, w, H);
                    screenRects[1] = new StageLayout.Bounds(w + gap, 0f, w * 2f + gap, H);
                    screenRects[2] = new StageLayout.Bounds((w + gap) * 2f, 0f, W, H);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(w, 0f, w + gap, H), 0, 1, true, DividerRole.TRI_COLUMN),
                            new DividerSpec(new StageLayout.Bounds(w * 2f + gap, 0f, (w + gap) * 2f, H), 1, 2, true, DividerRole.TRI_COLUMN)
                    };
                }
            } else if (expCount == 1) {
                // 1 FULL + 2 HALF -> Classic 2+1 T-stack (上二下一) at ~0.908x! (OPPO 16/17_three_apps!)
                int bot = firstExpandedSlot();
                int topA = firstNonExpandedSlot(-1);
                int topB = firstNonExpandedSlot(topA);
                float s = TRIO_TSTACK_SCALE;
                float rowW = W * s;
                float rowH = H * s;
                float sideM = (W - rowW) / 2f;
                float halfW = (rowW - gap) / 2f;
                if (this.focusedSlot == bot) {
                    float botTop = H - edgeMargin - rowH;
                    float topBot = botTop - gap;
                    float topTop = topBot - rowH;
                    screenRects[topA] = new StageLayout.Bounds(sideM, topTop, sideM + halfW, topBot);
                    screenRects[topB] = new StageLayout.Bounds(sideM + halfW + gap, topTop, sideM + rowW, topBot);
                    screenRects[bot] = new StageLayout.Bounds(sideM, botTop, sideM + rowW, H - edgeMargin);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(sideM, topBot, sideM + rowW, botTop),
                                    topA, bot, false, DividerRole.TSTACK_ROW)
                    };
                } else {
                    float topTop = edgeMargin;
                    float topBot = topTop + rowH;
                    float botTop = topBot + gap;
                    screenRects[topA] = new StageLayout.Bounds(sideM, topTop, sideM + halfW, topBot);
                    screenRects[topB] = new StageLayout.Bounds(sideM + halfW + gap, topTop, sideM + rowW, topBot);
                    screenRects[bot] = new StageLayout.Bounds(sideM, botTop, sideM + rowW, botTop + rowH);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(sideM + halfW, topTop, sideM + halfW + gap, topBot),
                                    topA, topB, true, DividerRole.TSTACK_TOP_PAIR),
                            new DividerSpec(new StageLayout.Bounds(sideM, topBot, sideM + rowW, botTop),
                                    topA, bot, false, DividerRole.TSTACK_ROW)
                    };
                }
            } else if (expCount == 2) {
                // 2 FULL + 1 HALF -> 2D Canvas (左二右一)! (OPPO 24a & 24b!)
                int rightHalf = firstNonExpandedSlot(-1);
                int leftTop = firstExpandedSlot();
                int leftBot = nextExpandedSlot(leftTop);
                float s = TRIO_2D_SCALE;
                float wExp = W * s;
                float hExp = H * s;

                if (this.focusedSlot == rightHalf) {
                    // OPPO 24b: zoom out to show ALL THREE live windows at once (左二右一)!
                    float padX = Math.max(edgeMargin, W * 0.014f);
                    float padY = edgeMargin;
                    float availH = Math.max(2f, H - padY * 2f);
                    float availW = Math.max(2f, W - padX * 2f - gap);
                    float leftColW = availW * 0.5f;
                    float rightColW = availW - leftColW;
                    float cellH = Math.max(1f, (availH - gap) / 2f);
                    float thumbScale = Math.min(leftColW / W, cellH / H);
                    float thumbW = W * thumbScale;
                    float thumbH = H * thumbScale;
                    float leftX = padX + (leftColW - thumbW) / 2f;
                    float topY = padY + (availH - (thumbH * 2f + gap)) / 2f;
                    screenRects[leftTop] = new StageLayout.Bounds(leftX, topY, leftX + thumbW, topY + thumbH);
                    screenRects[leftBot] = new StageLayout.Bounds(leftX, topY + thumbH + gap, leftX + thumbW, topY + thumbH * 2f + gap);
                    screenRects[rightHalf] = new StageLayout.Bounds(padX + leftColW + gap, padY,
                            padX + leftColW + gap + rightColW, padY + availH);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(padX + leftColW, padY,
                                    padX + leftColW + gap, padY + availH), leftTop, rightHalf, true, DividerRole.HALF_NEXT_TO_FULL)
                    };
                } else if (this.focusedSlot == leftTop) {
                    // OPPO 24a: Top-Left focused (0.92x), Bottom-Left peeks bottom, Right-Half peeks right!
                    float halfW = canvasPanes[rightHalf].width();
                    screenRects[leftTop] = new StageLayout.Bounds(0f, 0f, wExp, hExp);
                    screenRects[leftBot] = new StageLayout.Bounds(0f, hExp + gap, wExp, hExp * 2f + gap);
                    screenRects[rightHalf] = new StageLayout.Bounds(wExp + gap, 0f, wExp + gap + halfW, H);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(wExp, 0f, wExp + gap, hExp),
                                    leftTop, rightHalf, true, DividerRole.SEAM_EXPANDED),
                            new DividerSpec(new StageLayout.Bounds(0f, hExp, wExp, hExp + gap),
                                    leftTop, leftBot, false, DividerRole.TSTACK_ROW)
                    };
                } else {
                    // Bottom-Left focused (symmetric to 24a)
                    float halfW = canvasPanes[rightHalf].width();
                    float botTop = H - hExp;
                    screenRects[leftBot] = new StageLayout.Bounds(0f, botTop, wExp, H);
                    screenRects[leftTop] = new StageLayout.Bounds(0f, botTop - gap - hExp, wExp, botTop - gap);
                    screenRects[rightHalf] = new StageLayout.Bounds(wExp + gap, 0f, wExp + gap + halfW, H);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(wExp, botTop, wExp + gap, H),
                                    leftBot, rightHalf, true, DividerRole.SEAM_EXPANDED),
                            new DividerSpec(new StageLayout.Bounds(0f, botTop - gap, wExp, botTop),
                                    leftTop, leftBot, false, DividerRole.TSTACK_ROW)
                    };
                }
            } else {
                // 3 FULL -> 2D 3-Full Canvas (上二下一三大窗)! (OPPO 25b, 25c, 25d!)
                // Slot 0 = Top-Left, Slot 1 = Top-Right, Slot 2 = Bottom.
                if (this.focusedSlot == 2) {
                    // OPPO 25b: Bottom focused (~0.908x), Top-Left & Top-Right BOTH peek at top (~0.452x)!
                    float s = TRIO_TSTACK_SCALE;
                    float rowW = W * s;
                    float rowH = H * s;
                    float sideM = (W - rowW) / 2f;
                    float botTop = H - edgeMargin - rowH;
                    float halfW = (rowW - gap) / 2f;
                    float topScale = halfW / W;
                    float topH = H * topScale;
                    float topBot = botTop - gap;
                    screenRects[0] = new StageLayout.Bounds(sideM, topBot - topH, sideM + halfW, topBot);
                    screenRects[1] = new StageLayout.Bounds(sideM + halfW + gap, topBot - topH, sideM + rowW, topBot);
                    screenRects[2] = new StageLayout.Bounds(sideM, botTop, sideM + rowW, H - edgeMargin);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(sideM, topBot, sideM + rowW, botTop),
                                    0, 2, false, DividerRole.TSTACK_ROW)
                    };
                } else if (this.focusedSlot == 0) {
                    // OPPO 25c: Top-Left focused (~0.920x), Top-Right peeks right, Bottom peeks bottom!
                    float s = TRIO_2D_SCALE;
                    float wExp = W * s;
                    float hExp = H * s;
                    screenRects[0] = new StageLayout.Bounds(0f, 0f, wExp, hExp);
                    screenRects[1] = new StageLayout.Bounds(wExp + gap, 0f, wExp * 2f + gap, hExp);
                    screenRects[2] = new StageLayout.Bounds(0f, hExp + gap, wExp, hExp * 2f + gap);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(wExp, 0f, wExp + gap, hExp),
                                    0, 1, true, DividerRole.SEAM_EXPANDED),
                            new DividerSpec(new StageLayout.Bounds(0f, hExp, wExp, hExp + gap),
                                    0, 2, false, DividerRole.TSTACK_ROW)
                    };
                } else {
                    // OPPO 25d: Top-Right focused (~0.920x), Top-Left peeks left, Bottom peeks bottom!
                    float s = TRIO_2D_SCALE;
                    float wExp = W * s;
                    float hExp = H * s;
                    float l1 = W - wExp;
                    screenRects[1] = new StageLayout.Bounds(l1, 0f, W, hExp);
                    screenRects[0] = new StageLayout.Bounds(l1 - gap - wExp, 0f, l1 - gap, hExp);
                    screenRects[2] = new StageLayout.Bounds(l1, hExp + gap, W, hExp * 2f + gap);
                    builtDividers = new DividerSpec[]{
                            new DividerSpec(new StageLayout.Bounds(l1 - gap, 0f, l1, hExp),
                                    0, 1, true, DividerRole.SEAM_EXPANDED),
                            new DividerSpec(new StageLayout.Bounds(l1, hExp, W, hExp + gap),
                                    1, 2, false, DividerRole.TSTACK_ROW)
                    };
                }
            }
        }

        for (int i = 0; i < slotCount; i++) {
            peekEdges[i] = this.overview ? PeekEdge.NONE : detectPeekEdge(screenRects[i], width, height);
            // Even a partly clipped pane that is more than 58% visible needs a way back in.
            if (slotCount == 2 && !this.overview && expCount > 0 && i != this.focusedSlot) {
                peekEdges[i] = stacked ? (i == 0 ? PeekEdge.TOP : PeekEdge.BOTTOM)
                        : (i == 0 ? PeekEdge.LEFT : PeekEdge.RIGHT);
            }
            float scaleW = canvasPanes[i].width() > 0f ? screenRects[i].width() / canvasPanes[i].width() : 1f;
            thumbnails[i] = !this.overview && peekEdges[i] == PeekEdge.NONE && scaleW < THUMBNAIL_SCALE_THRESHOLD;
        }

        this.dividers = this.overview ? new DividerSpec[0] : builtDividers;
    }

    private StageLayout.Bounds pairRect(float start, float end) {
        return stacked ? new StageLayout.Bounds(0f, start, Math.max(1, sceneWidth), end)
                : new StageLayout.Bounds(start, 0f, end, Math.max(1, sceneHeight));
    }

    private float extent(StageLayout.Bounds rect) {
        return stacked ? rect.height() : rect.width();
    }

    private void computeCanvasPanes(float W, float H, int expCount) {
        if (slotCount == 0) return;
        if (slotCount == 1) {
            canvasPanes[0] = new StageLayout.Bounds(0f, 0f, W, H);
            return;
        }
        if (slotCount == 2) {
            float usable = Math.max(2f, (stacked ? H : W) - gap);
            // Round-trip the complementary share so swapping twice cannot move a
            // native-pixel canvas across a floor/rounding boundary.
            float second = 1f - pair.split();
            canvasPanes[0] = pairRect(0, Math.max(1f, usable * (expanded[0] ? pair.firstLarge() : 1f - second)));
            canvasPanes[1] = pairRect(0, Math.max(1f, usable * (expanded[1] ? pair.secondLarge() : second)));
            return;
        }
        // slotCount == 3
        if (expCount == 0) {
            float thirdPrimary = Math.max(1f, ((portrait ? H : W) - gap * 2f) / 3f);
            for (int i = 0; i < 3; i++) {
                canvasPanes[i] = portrait
                        ? new StageLayout.Bounds(0f, 0f, W, thirdPrimary)
                        : new StageLayout.Bounds(0f, 0f, thirdPrimary, H);
            }
        } else {
            float halfW = Math.max(1f, (W - gap) / 2f);
            for (int i = 0; i < 3; i++) {
                canvasPanes[i] = new StageLayout.Bounds(0f, 0f, expanded[i] ? W : halfW, H);
            }
        }
    }

    private void computeOverviewRects(float W, float H, int expCount) {
        // Place all windows in their virtual 2D layout, then fit into Overview viewport!
        StageLayout.Bounds[] virtual = new StageLayout.Bounds[slotCount];
        if (slotCount == 2) {
            float start = extent(canvasPanes[0]) + gap;
            virtual[0] = canvasPanes[0];
            virtual[1] = pairRect(start, start + extent(canvasPanes[1]));
        } else if (expCount == 0) {
            float cursor = 0f;
            for (int i = 0; i < 3; i++) {
                if (portrait) {
                    float h = canvasPanes[i].height();
                    virtual[i] = new StageLayout.Bounds(0f, cursor, W, cursor + h);
                    cursor += h + gap;
                } else {
                    float w = canvasPanes[i].width();
                    virtual[i] = new StageLayout.Bounds(cursor, 0f, cursor + w, H);
                    cursor += w + gap;
                }
            }
        } else if (expCount == 1) {
            int bot = firstExpandedSlot();
            int topA = firstNonExpandedSlot(-1);
            int topB = firstNonExpandedSlot(topA);
            float halfW = (W - gap) / 2f;
            virtual[topA] = new StageLayout.Bounds(0f, 0f, halfW, H);
            virtual[topB] = new StageLayout.Bounds(halfW + gap, 0f, W, H);
            virtual[bot] = new StageLayout.Bounds(0f, H + gap, W, H * 2f + gap);
        } else if (expCount == 2) {
            int rightHalf = firstNonExpandedSlot(-1);
            int leftTop = firstExpandedSlot();
            int leftBot = nextExpandedSlot(leftTop);
            float totalH = H * 2f + gap;
            float rightW = totalH * (canvasPanes[rightHalf].width() / H);
            virtual[leftTop] = new StageLayout.Bounds(0f, 0f, W, H);
            virtual[leftBot] = new StageLayout.Bounds(0f, H + gap, W, totalH);
            virtual[rightHalf] = new StageLayout.Bounds(W + gap, 0f, W + gap + rightW, totalH);
        } else {
            // 3 expanded: 2 on top + 1 full-width centered on bottom
            virtual[0] = new StageLayout.Bounds(0f, 0f, W, H);
            virtual[1] = new StageLayout.Bounds(W + gap, 0f, W * 2f + gap, H);
            float botLeft = (W * 2f + gap - W) / 2f;
            virtual[2] = new StageLayout.Bounds(botLeft, H + gap, botLeft + W, H * 2f + gap);
        }

        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < slotCount; i++) {
            if (virtual[i].left < minX) minX = virtual[i].left;
            if (virtual[i].top < minY) minY = virtual[i].top;
            if (virtual[i].right > maxX) maxX = virtual[i].right;
            if (virtual[i].bottom > maxY) maxY = virtual[i].bottom;
        }
        float unionW = Math.max(1f, maxX - minX);
        float unionH = Math.max(1f, maxY - minY);
        float pad = Math.min(Math.round(OVERVIEW_PADDING_DP * density), Math.min(W, H) * 0.1f);
        float topBar = Math.min(Math.round(OVERVIEW_TOP_BAR_DP * density), H * 0.22f);
        float availW = Math.max(1f, W - pad * 2f);
        float availH = Math.max(1f, H - topBar - pad * 2f);
        float scale = Math.min(0.86f, Math.min(availW / unionW, availH / unionH));
        float scaledW = unionW * scale;
        float scaledH = unionH * scale;
        float originX = (W - scaledW) / 2f;
        float originY = topBar + pad + (availH - scaledH) / 2f;
        for (int i = 0; i < slotCount; i++) {
            StageLayout.Bounds vr = virtual[i];
            screenRects[i] = new StageLayout.Bounds(
                    originX + (vr.left - minX) * scale,
                    originY + (vr.top - minY) * scale,
                    originX + (vr.right - minX) * scale,
                    originY + (vr.bottom - minY) * scale);
        }
    }

    /**
     * Resolves live preview geometry + commit action while dragging divider {@code dividerIndex}
     * to screen-local coordinate {@code pointerCoord} (X for vertical bar, Y for horizontal bar).
     * - SPLIT_2: continuous sizing, then slide the smaller pane out at its minimum size.
     * - TRI_COLUMN: dragging pushes neighbors off-screen at their exact 1/3 width (zero squishing!), showing "松手放大窗口" past 58%.
     * - SEAM_EXPANDED: dragging back into middle (25%..75%) shrinks focused FULL window back to HALF ("松手恢复半屏");
     *   dragging all the way across expands+focuses the peeking neighbor ("松手进入虚拟屏").
     * - HALF_NEXT_TO_FULL: dragging toward FULL expands HALF to FULL ("松手进入虚拟屏"); toward HALF focuses FULL; middle snaps back without squishing.
     * - TSTACK_TOP_PAIR: dragging past 70% pushes neighbor off-screen and shows "松手放大窗口" to enter 2-expanded 2D canvas.
     * - TSTACK_ROW: dragging vertically toward center when bottom FULL is focused shrinks it back to 3-column ("松手恢复三列");
     *   otherwise switches focus to the other row.
     */
    DividerDragOutcome resolveDividerDrag(int dividerIndex, float pointerCoord) {
        if (dividerIndex < 0 || dividerIndex >= dividers.length || slotCount < 2) {
            return new DividerDragOutcome(screenRects.clone(), pointerCoord, null, DragAction.NONE, -1);
        }
        DividerSpec div = dividers[dividerIndex];
        StageLayout.Bounds[] preview = screenRects.clone();
        float primary = div.verticalBar ? Math.max(1f, sceneWidth) : Math.max(1f, sceneHeight);
        float clampedCoord = Math.max(gap, Math.min(primary - gap, pointerCoord));
        float rawFrac = clampedCoord / primary;
        float halfGap = gap / 2f;

        switch (div.role) {
            case SPLIT_2: {
                float usable = Math.max(2f, primary - gap);
                float position = OpenCanvasPair.position((clampedCoord - halfGap) / usable);
                float end = position * usable;
                float min = usable * OpenCanvasPair.MIN_SPLIT;
                // A pane that was already off-screen must not jump to the center
                // when the handle is picked up. Keep its inner edge under the finger.
                float firstMin = isPeeking(0) ? extent(canvasPanes[0]) : min;
                float secondMin = isPeeking(1) ? extent(canvasPanes[1]) : min;
                preview[0] = pairRect(Math.min(0f, end - firstMin), end);
                preview[1] = pairRect(end + gap, Math.max(primary, end + gap + secondMin));
                String hint = position == .3f ? "3 : 7" : position == .5f ? "5 : 5" : position == .7f ? "7 : 3" : null;
                return new DividerDragOutcome(preview, end + halfGap, hint,
                        DragAction.SET_PAIR_POSITION, -1, position);
            }
            case HALF_NEXT_TO_FULL: {
                // 3-app 2-expanded (24b): left column has 2 FULL thumbnails, right column has 1 HALF!
                int rightHalf = div.secondSlot;
                float delta = clampedCoord - (div.bounds.left + div.bounds.right) / 2f;
                for (int i = 0; i < 3; i++) {
                    StageLayout.Bounds r = screenRects[i];
                    if (i == rightHalf) {
                        preview[i] = new StageLayout.Bounds(Math.max(gap, r.left + delta), r.top, r.right, r.bottom);
                    } else {
                        preview[i] = new StageLayout.Bounds(r.left + delta, r.top, r.right + delta, r.bottom);
                    }
                }
                if (rawFrac <= SPLIT_BREAKTHROUGH_LOW) {
                    return new DividerDragOutcome(preview, clampedCoord, "松手放大窗口",
                            DragAction.EXPAND_SLOT, rightHalf);
                }
                if (rawFrac >= SPLIT_BREAKTHROUGH_HIGH) {
                    return new DividerDragOutcome(preview, clampedCoord, "松手切换大窗",
                            DragAction.FOCUS_SLOT, div.firstSlot);
                }
                return new DividerDragOutcome(preview, clampedCoord, null, DragAction.NONE, -1);
            }
            case SEAM_EXPANDED: {
                // Focused window is FULL, neighbor is peeking on the other side of the seam!
                int first = div.firstSlot;
                int second = div.secondSlot;
                boolean focusedIsFirst = focusedSlot == first;
                StageLayout.Bounds rFirst = screenRects[first];
                StageLayout.Bounds rSecond = screenRects[second];
                if (div.verticalBar) {
                    if (focusedIsFirst) {
                        float wSecond = rSecond.width();
                        float newRight = Math.max(rFirst.left + primary * 0.2f, clampedCoord - halfGap);
                        preview[first] = new StageLayout.Bounds(rFirst.left, rFirst.top, newRight, rFirst.bottom);
                        preview[second] = new StageLayout.Bounds(newRight + gap, rSecond.top, newRight + gap + wSecond, rSecond.bottom);
                    } else {
                        float wFirst = rFirst.width();
                        float newLeft = Math.min(rSecond.right - primary * 0.2f, clampedCoord + halfGap);
                        preview[second] = new StageLayout.Bounds(newLeft, rSecond.top, rSecond.right, rSecond.bottom);
                        preview[first] = new StageLayout.Bounds(newLeft - gap - wFirst, rFirst.top, newLeft - gap, rFirst.bottom);
                    }
                } else {
                    if (focusedIsFirst) {
                        float hSecond = rSecond.height();
                        float newBot = Math.max(rFirst.top + primary * 0.2f, clampedCoord - halfGap);
                        preview[first] = new StageLayout.Bounds(rFirst.left, rFirst.top, rFirst.right, newBot);
                        preview[second] = new StageLayout.Bounds(rSecond.left, newBot + gap, rSecond.right, newBot + gap + hSecond);
                    } else {
                        float hFirst = rFirst.height();
                        float newTop = Math.min(rSecond.bottom - primary * 0.2f, clampedCoord + halfGap);
                        preview[second] = new StageLayout.Bounds(rSecond.left, newTop, rSecond.right, rSecond.bottom);
                        preview[first] = new StageLayout.Bounds(rFirst.left, newTop - gap - hFirst, rFirst.right, newTop - gap);
                    }
                }
                int neighbor = focusedIsFirst ? second : first;
                boolean crossedOpposite = focusedIsFirst ? rawFrac <= SPLIT_BREAKTHROUGH_LOW : rawFrac >= SPLIT_BREAKTHROUGH_HIGH;
                if (crossedOpposite) {
                    return new DividerDragOutcome(preview, clampedCoord,
                            expanded[neighbor] ? "松手切换大窗" : "松手进入虚拟屏",
                            expanded[neighbor] ? DragAction.FOCUS_SLOT : DragAction.EXPAND_SLOT, neighbor);
                }
                if (rawFrac >= SEAM_SHRINK_LOW && rawFrac <= SEAM_SHRINK_HIGH) {
                    return new DividerDragOutcome(preview, clampedCoord, "松手恢复半屏",
                            DragAction.SHRINK_SLOT, focusedSlot);
                }
                return new DividerDragOutcome(preview, clampedCoord, null, DragAction.NONE, -1);
            }
            case TRI_COLUMN: {
                // OPPO 21a-21d: 3-column 1/3 | 1/3 | 1/3 — pushed neighbors NEVER squish, they slide off-screen at exact 1/3 width!
                float origDivCenter = div.verticalBar
                        ? (div.bounds.left + div.bounds.right) / 2f
                        : (div.bounds.top + div.bounds.bottom) / 2f;
                float delta = clampedCoord - origDivCenter;
                int leftSlot = div.firstSlot;
                int rightSlot = div.secondSlot;
                if (delta >= 0f) {
                    // Growing leftSlot rightward; push every slot > leftSlot rightward keeping exact 1/3 size!
                    if (div.verticalBar) {
                        preview[leftSlot] = new StageLayout.Bounds(screenRects[leftSlot].left, 0f,
                                screenRects[leftSlot].right + delta, sceneHeight);
                        for (int i = leftSlot + 1; i < 3; i++) {
                            preview[i] = new StageLayout.Bounds(screenRects[i].left + delta, 0f,
                                    screenRects[i].right + delta, sceneHeight);
                        }
                    } else {
                        preview[leftSlot] = new StageLayout.Bounds(0f, screenRects[leftSlot].top,
                                sceneWidth, screenRects[leftSlot].bottom + delta);
                        for (int i = leftSlot + 1; i < 3; i++) {
                            preview[i] = new StageLayout.Bounds(0f, screenRects[i].top + delta,
                                    sceneWidth, screenRects[i].bottom + delta);
                        }
                    }
                    float newExtent = div.verticalBar ? preview[leftSlot].width() : preview[leftSlot].height();
                    if (newExtent >= primary * TRI_EXPAND_WIDTH_RATIO) {
                        return new DividerDragOutcome(preview, clampedCoord, "松手放大窗口",
                                DragAction.EXPAND_SLOT, leftSlot);
                    }
                } else {
                    // Growing rightSlot leftward; push every slot < rightSlot leftward keeping exact 1/3 size!
                    if (div.verticalBar) {
                        preview[rightSlot] = new StageLayout.Bounds(screenRects[rightSlot].left + delta, 0f,
                                screenRects[rightSlot].right, sceneHeight);
                        for (int i = 0; i < rightSlot; i++) {
                            preview[i] = new StageLayout.Bounds(screenRects[i].left + delta, 0f,
                                    screenRects[i].right + delta, sceneHeight);
                        }
                    } else {
                        preview[rightSlot] = new StageLayout.Bounds(0f, screenRects[rightSlot].top + delta,
                                sceneWidth, screenRects[rightSlot].bottom);
                        for (int i = 0; i < rightSlot; i++) {
                            preview[i] = new StageLayout.Bounds(0f, screenRects[i].top + delta,
                                    sceneWidth, screenRects[i].bottom + delta);
                        }
                    }
                    float newExtent = div.verticalBar ? preview[rightSlot].width() : preview[rightSlot].height();
                    if (newExtent >= primary * TRI_EXPAND_WIDTH_RATIO) {
                        return new DividerDragOutcome(preview, clampedCoord, "松手放大窗口",
                                DragAction.EXPAND_SLOT, rightSlot);
                    }
                }
                return new DividerDragOutcome(preview, clampedCoord, null, DragAction.NONE, -1);
            }
            case TSTACK_TOP_PAIR: {
                // 1-expanded 2+1 top pair vertical divider: push neighbor off-screen, release past 70% expands to 2-expanded (左二右一)!
                int topA = div.firstSlot;
                int topB = div.secondSlot;
                float origDivCenter = (div.bounds.left + div.bounds.right) / 2f;
                float delta = clampedCoord - origDivCenter;
                StageLayout.Bounds rA = screenRects[topA];
                StageLayout.Bounds rB = screenRects[topB];
                if (delta >= 0f) {
                    preview[topA] = new StageLayout.Bounds(rA.left, rA.top, rA.right + delta, rA.bottom);
                    preview[topB] = new StageLayout.Bounds(rB.left + delta, rB.top, rB.right + delta, rB.bottom);
                    if (rawFrac >= TSTACK_EXPAND_THRESHOLD) {
                        return new DividerDragOutcome(preview, clampedCoord, "松手放大窗口",
                                DragAction.EXPAND_SLOT, topA);
                    }
                } else {
                    preview[topB] = new StageLayout.Bounds(rB.left + delta, rB.top, rB.right, rB.bottom);
                    preview[topA] = new StageLayout.Bounds(rA.left + delta, rA.top, rA.right + delta, rA.bottom);
                    if (rawFrac <= 1f - TSTACK_EXPAND_THRESHOLD) {
                        return new DividerDragOutcome(preview, clampedCoord, "松手放大窗口",
                                DragAction.EXPAND_SLOT, topB);
                    }
                }
                return new DividerDragOutcome(preview, clampedCoord, null, DragAction.NONE, -1);
            }
            case TSTACK_ROW: {
                // Horizontal divider between Top Row and Bottom Row: drag vertically to pan to the other row!
                float origDivY = (div.bounds.top + div.bounds.bottom) / 2f;
                float deltaY = clampedCoord - origDivY;
                boolean topRowFocused = focusedSlot != div.secondSlot;
                for (int i = 0; i < slotCount; i++) {
                    StageLayout.Bounds r = screenRects[i];
                    // Keep rightHalf stationary in 2-expanded 2D mode
                    if (expandedCount() == 2 && !expanded[i]) continue;
                    preview[i] = new StageLayout.Bounds(r.left, r.top + deltaY, r.right, r.bottom + deltaY);
                }
                if (topRowFocused && rawFrac <= 0.72f) {
                    return new DividerDragOutcome(preview, clampedCoord, "松手切换下方大窗",
                            DragAction.FOCUS_SLOT, div.secondSlot);
                }
                if (!topRowFocused && rawFrac >= 0.28f) {
                    return new DividerDragOutcome(preview, clampedCoord, "松手切换上方窗口",
                            DragAction.FOCUS_SLOT, div.firstSlot);
                }
                return new DividerDragOutcome(preview, clampedCoord, null, DragAction.NONE, -1);
            }
            default:
                return new DividerDragOutcome(preview, clampedCoord, null, DragAction.NONE, -1);
        }
    }

    private int expandedCount() {
        int n = 0;
        for (boolean e : expanded) if (e) n++;
        return n;
    }

    private int firstExpandedSlot() {
        for (int i = 0; i < slotCount; i++) if (expanded[i]) return i;
        return 0;
    }

    private int nextExpandedSlot(int after) {
        for (int i = after + 1; i < slotCount; i++) if (expanded[i]) return i;
        return firstExpandedSlot();
    }

    private int firstNonExpandedSlot(int exclude) {
        for (int i = 0; i < slotCount; i++) if (i != exclude && !expanded[i]) return i;
        return 0;
    }

    private static PeekEdge detectPeekEdge(StageLayout.Bounds rect, int sceneW, int sceneH) {
        if (sceneW <= 0 || sceneH <= 0 || rect.width() <= 0f || rect.height() <= 0f) return PeekEdge.NONE;
        float visL = Math.max(0f, rect.left);
        float visT = Math.max(0f, rect.top);
        float visR = Math.min(sceneW, rect.right);
        float visB = Math.min(sceneH, rect.bottom);
        float visW = Math.max(0f, visR - visL);
        float visH = Math.max(0f, visB - visT);
        float visArea = visW * visH;
        float fullArea = rect.width() * rect.height();
        if (visArea <= 0f) return PeekEdge.NONE;
        if (visArea / fullArea >= PEEK_VISIBLE_THRESHOLD) return PeekEdge.NONE;

        float overflowLeft = Math.max(0f, -rect.left);
        float overflowRight = Math.max(0f, rect.right - sceneW);
        float overflowTop = Math.max(0f, -rect.top);
        float overflowBottom = Math.max(0f, rect.bottom - sceneH);
        float maxOverflow = Math.max(Math.max(overflowLeft, overflowRight), Math.max(overflowTop, overflowBottom));
        if (maxOverflow <= 1f) return PeekEdge.NONE;
        if (maxOverflow == overflowLeft) return PeekEdge.LEFT;
        if (maxOverflow == overflowRight) return PeekEdge.RIGHT;
        if (maxOverflow == overflowTop) return PeekEdge.TOP;
        return PeekEdge.BOTTOM;
    }

    int slotCount() { return slotCount; }

    int focusedSlot() { return focusedSlot; }

    boolean isOverview() { return overview; }

    boolean isPortrait() { return portrait; }

    StageLayout.Bounds canvasPane(int slot) { return canvasPanes[slot]; }

    StageLayout.Bounds screenBounds(int slot) { return screenRects[slot]; }

    PeekEdge peekEdge(int slot) { return peekEdges[slot]; }

    boolean isPeeking(int slot) {
        return !overview && slot >= 0 && slot < slotCount && peekEdges[slot] != PeekEdge.NONE;
    }

    /** True when a slot is shown fully on screen as a scaled-down live thumbnail (e.g. left column in 2-expanded 24b). */
    boolean isThumbnail(int slot) {
        return !overview && slot >= 0 && slot < slotCount && thumbnails[slot];
    }

    int dividerCount() { return dividers.length; }

    DividerSpec divider(int index) { return dividers[index]; }

    boolean hasDivider() { return dividers.length > 0; }

    StageLayout.Bounds visibleSlice(int slot) {
        StageLayout.Bounds r = screenRects[slot];
        float l = Math.max(0f, Math.min(sceneWidth, r.left));
        float t = Math.max(0f, Math.min(sceneHeight, r.top));
        float ri = Math.max(l, Math.min(sceneWidth, r.right));
        float b = Math.max(t, Math.min(sceneHeight, r.bottom));
        return new StageLayout.Bounds(l, t, ri, b);
    }

    int slotAt(float x, float y) {
        for (int i = 0; i < slotCount; i++) {
            StageLayout.Bounds r = screenRects[i];
            if (x >= r.left && x < r.right && y >= r.top && y < r.bottom) return i;
        }
        return -1;
    }

    OpenCanvasLayout focusedOn(int slot) {
        return new OpenCanvasLayout(sceneWidth, sceneHeight, density, slotCount, slot,
                false, expanded, pair);
    }

    boolean matches(int width, int height, float density, OpenCanvasSession session) {
        if (sceneWidth != width || sceneHeight != height || this.density != density
                || slotCount != session.size() || focusedSlot != session.focusedSlot()
                || overview != session.isOverview() || pair != session.pair()) return false;
        for (int i = 0; i < slotCount; i++) {
            if (expanded[i] != session.isExpanded(i)) return false;
        }
        return true;
    }
}
