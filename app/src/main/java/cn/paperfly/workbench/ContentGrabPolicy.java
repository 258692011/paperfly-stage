package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java heuristics for deep long-press universal content grabbing:
 * 1. Smart avoidance of voice-record buttons, video-player surfaces, and game canvases.
 * 2. Selection of the best text and/or visual image region under the finger.
 * 3. Extraction of actionable sub-segments (full text, URLs, addresses, phone numbers, sentences).
 */
final class ContentGrabPolicy {
    static final int MIN_IMAGE_EDGE_PX = 36;
    static final float DRAG_RELEASE_SLOP_DP = 16f;
    static final float HOLD_MOVE_SLOP_DP = 16f;
    static final int MAX_SEGMENTS = 8;

    enum PrimaryKind {
        NONE,
        TEXT,
        IMAGE
    }

    enum SegmentKind {
        FULL_TEXT,
        SELECTED_TEXT,
        URL,
        ADDRESS,
        PHONE,
        SNIPPET
    }

    static final class RectInt {
        final int left;
        final int top;
        final int right;
        final int bottom;

        RectInt(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        int width() { return Math.max(0, right - left); }
        int height() { return Math.max(0, bottom - top); }
        long area() { return (long) width() * (long) height(); }
        boolean isEmpty() { return right <= left || bottom <= top; }

        RectInt clampTo(int maxW, int maxH) {
            if (maxW <= 0 || maxH <= 0) return new RectInt(0, 0, 0, 0);
            int l = Math.max(0, Math.min(maxW, left));
            int t = Math.max(0, Math.min(maxH, top));
            int r = Math.max(l, Math.min(maxW, right));
            int b = Math.max(t, Math.min(maxH, bottom));
            return new RectInt(l, t, r, b);
        }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof RectInt that)) return false;
            return left == that.left && top == that.top && right == that.right && bottom == that.bottom;
        }

        @Override public int hashCode() {
            int r = left;
            r = 31 * r + top;
            r = 31 * r + right;
            return 31 * r + bottom;
        }
    }

    /** Lightweight snapshot of a single AccessibilityNodeInfo captured in the privileged service. */
    static final class NodeSnapshot {
        final String text;
        final String selectedText;
        final String contentDesc;
        final String className;
        final String viewId;
        final RectInt bounds;
        final boolean clickable;
        final boolean longClickable;
        final boolean editable;
        final boolean scrollable;
        final boolean fromPopupWindow;

        NodeSnapshot(String text, String selectedText, String contentDesc, String className,
                     String viewId, RectInt bounds, boolean clickable, boolean longClickable,
                     boolean editable, boolean scrollable, boolean fromPopupWindow) {
            this.text = clean(text);
            this.selectedText = clean(selectedText);
            this.contentDesc = clean(contentDesc);
            this.className = className == null ? "" : className;
            this.viewId = viewId == null ? "" : viewId;
            this.bounds = bounds == null ? new RectInt(0, 0, 0, 0) : bounds;
            this.clickable = clickable;
            this.longClickable = longClickable;
            this.editable = editable;
            this.scrollable = scrollable;
            this.fromPopupWindow = fromPopupWindow;
        }

        boolean hasText() { return !text.isEmpty(); }
        boolean hasSelectedText() { return !selectedText.isEmpty(); }
        boolean hasContentDesc() { return !contentDesc.isEmpty(); }
    }

    static final class TextSegment {
        final SegmentKind kind;
        final String label;
        final String value;

        TextSegment(SegmentKind kind, String label, String value) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.label = label == null ? "" : label;
            this.value = value == null ? "" : value;
        }
    }

    static final class GrabResult {
        final boolean avoided;
        final PrimaryKind primaryKind;
        final String primaryText;
        final RectInt primaryBounds;
        final RectInt imageBounds;
        final List<TextSegment> segments;
        final String detectedUrl;
        final String detectedAddress;
        final String detectedPhone;

        GrabResult(boolean avoided, PrimaryKind primaryKind, String primaryText,
                   RectInt primaryBounds, RectInt imageBounds, List<TextSegment> segments,
                   String detectedUrl, String detectedAddress, String detectedPhone) {
            this.avoided = avoided;
            this.primaryKind = Objects.requireNonNull(primaryKind, "primaryKind");
            this.primaryText = primaryText == null ? "" : primaryText;
            this.primaryBounds = primaryBounds;
            this.imageBounds = imageBounds;
            this.segments = segments == null ? Collections.emptyList() : Collections.unmodifiableList(segments);
            this.detectedUrl = detectedUrl;
            this.detectedAddress = detectedAddress;
            this.detectedPhone = detectedPhone;
        }

        boolean hasContent() {
            return !avoided && primaryKind != PrimaryKind.NONE;
        }

        boolean hasText() {
            return !primaryText.isEmpty();
        }

        boolean hasImage() {
            return imageBounds != null && imageBounds.width() >= MIN_IMAGE_EDGE_PX
                    && imageBounds.height() >= MIN_IMAGE_EDGE_PX;
        }
    }

    private static final GrabResult AVOIDED = new GrabResult(
            true, PrimaryKind.NONE, "", null, null, Collections.emptyList(), null, null, null);
    private static final GrabResult EMPTY = new GrabResult(
            false, PrimaryKind.NONE, "", null, null, Collections.emptyList(), null, null, null);

    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?<!\\d)(?:\\+?86[-\\s]?)?(?:1[3-9]\\d{9}|0\\d{2,3}-?\\d{7,8}|400-?\\d{3}-?\\d{4})(?!\\d)");
    private static final Pattern ADDRESS_KEYWORD = Pattern.compile(
            "(?:省|市|区|县|镇|街道|路|大道|巷|弄|号|广场|大厦|中心|大楼|园区|小区|花园|机场|火车站|高铁站|地铁站|医院|大学|酒店|宾馆)");
    private static final Pattern SENTENCE_SPLIT = Pattern.compile("[\\r\\n]+|(?<=[。！？!?；;])\\s*");

    private static final String[] VOICE_KEYWORDS = {
            "按住说话", "按住 说话", "松开结束", "松开发送", "按住拍", "按住录制", "按住录音",
            "hold to talk", "push to talk", "hold to record", "record voice", "voice message button"
    };
    private static final String[] VOICE_ID_HINTS = {
            "voice_btn", "voice_record", "record_btn", "chatting_voice", "ptt_", "audio_record", "hold_talk"
    };
    private static final String[] VIDEO_OR_GAME_CLASSES = {
            "SurfaceView", "GLSurfaceView", "VideoView", "PlayerView", "StyledPlayerView",
            "IjkVideoView", "DanmakuView", "UnityPlayer", "GameActivity", "Cocos2dx"
    };
    private static final String[] IMAGE_CLASSES = {
            "ImageView", "PhotoView", "SubsamplingScaleImageView", "SimpleDraweeView",
            "DraweeView", "WxImageView", "MultiTouchImageView", "BigImageView", "Fresco"
    };
    private static final String[] GENERIC_CHINESE_ACTION_NOISE = {
            "返回", "更多", "关闭", "确定", "取消", "发送", "复制", "转发", "收藏", "删除",
            "多选", "引用", "搜一搜", "翻译", "提醒", "撤回", "听筒播放", "扬声器播放",
            "语音", "表情", "更多功能", "切换到键盘", "切换到按住说话"
    };

    private ContentGrabPolicy() {}

    /** Strict package ownership verification for inspected accessibility roots. */
    static boolean matchesExpectedPackage(String nodePackage, String expectedPackage) {
        if (expectedPackage == null || expectedPackage.isEmpty()) return false;
        if (nodePackage == null || nodePackage.isEmpty()) return false;
        return expectedPackage.equals(nodePackage);
    }

    /**
     * Evaluates hit nodes at finger coordinates and optional nearby sibling/container nodes.
     * {@code hitNodes} should be ordered deepest/smallest first.
     */
    static GrabResult extract(List<NodeSnapshot> hitNodes, List<NodeSnapshot> containerNodes,
                              int canvasW, int canvasH, float displayDensity) {
        if (canvasW <= 0 || canvasH <= 0) return EMPTY;
        List<NodeSnapshot> mainHits = filterPreferredWindow(hitNodes);
        if (mainHits.isEmpty()) return EMPTY;

        long canvasArea = (long) canvasW * (long) canvasH;
        if (shouldAvoidAutoGrab(mainHits, canvasArea, displayDensity)) {
            return AVOIDED;
        }

        // 1. Find best text node directly under finger.
        NodeSnapshot bestTextNode = findBestTextNode(mainHits);
        String primaryText = "";
        RectInt textBounds = null;
        if (bestTextNode != null) {
            primaryText = bestTextNode.hasSelectedText() ? bestTextNode.selectedText
                    : bestTextNode.hasText() ? bestTextNode.text : bestTextNode.contentDesc;
            textBounds = bestTextNode.bounds.clampTo(canvasW, canvasH);
        }

        // 2. Find best image node under finger (or inside immediate card container if finger hit a visual card).
        NodeSnapshot bestImageNode = findBestImageNode(mainHits, canvasW, canvasH, displayDensity);
        if (bestImageNode == null && containerNodes != null && !containerNodes.isEmpty()) {
            bestImageNode = findBestImageNode(filterPreferredWindow(containerNodes), canvasW, canvasH, displayDensity);
        }
        RectInt imageBounds = bestImageNode == null ? null : bestImageNode.bounds.clampTo(canvasW, canvasH);
        if (imageBounds != null && (imageBounds.width() < MIN_IMAGE_EDGE_PX || imageBounds.height() < MIN_IMAGE_EDGE_PX)) {
            imageBounds = null;
        }

        // 3. If no direct text under finger, see if the enclosing card container has meaningful title/body text.
        List<String> extraTexts = new ArrayList<>();
        if (containerNodes != null && !containerNodes.isEmpty()) {
            for (NodeSnapshot sibling : filterPreferredWindow(containerNodes)) {
                if (sibling == bestTextNode || sibling == null) continue;
                String candidate = sibling.hasText() ? sibling.text : sibling.contentDesc;
                if (isMeaningfulText(candidate, sibling) && !candidate.equals(primaryText)) {
                    extraTexts.add(candidate);
                }
            }
        }
        if (primaryText.isEmpty() && imageBounds == null && !extraTexts.isEmpty()) {
            primaryText = extraTexts.get(0);
            for (NodeSnapshot sibling : filterPreferredWindow(containerNodes)) {
                String candidate = sibling.hasText() ? sibling.text : sibling.contentDesc;
                if (primaryText.equals(candidate)) {
                    textBounds = sibling.bounds.clampTo(canvasW, canvasH);
                    break;
                }
            }
        }

        if (primaryText.isEmpty() && imageBounds == null) {
            return EMPTY;
        }

        PrimaryKind kind;
        RectInt primaryBounds;
        if (!primaryText.isEmpty()) {
            // If the user explicitly pressed directly on a large ImageView whose only text is a short generic desc,
            // treat the image as primary while still offering the text in the selection box.
            if (imageBounds != null && bestImageNode != null && mainHits.contains(bestImageNode)
                    && (bestTextNode == null || !bestTextNode.hasText()) && primaryText.length() <= 12) {
                kind = PrimaryKind.IMAGE;
                primaryBounds = imageBounds;
            } else {
                kind = PrimaryKind.TEXT;
                primaryBounds = textBounds != null && !textBounds.isEmpty() ? textBounds : imageBounds;
            }
        } else {
            kind = PrimaryKind.IMAGE;
            primaryBounds = imageBounds;
        }

        String combinedForEntities = primaryText;
        String url = extractFirstUrl(combinedForEntities);
        if (url == null) {
            for (String extra : extraTexts) {
                url = extractFirstUrl(extra);
                if (url != null) break;
            }
        }
        String phone = extractFirstPhone(combinedForEntities);
        String address = detectAddress(combinedForEntities);

        List<TextSegment> segments = buildSegments(bestTextNode, primaryText, extraTexts, url, address, phone);
        return new GrabResult(false, kind, primaryText, primaryBounds, imageBounds, segments, url, address, phone);
    }

    /**
     * When an app popped up a floating menu bar (e.g. WeChat's 复制/转发 popup) over the main chat window,
     * prefer the underlying main application window nodes so we grab the actual message bubble instead of "复制".
     */
    private static List<NodeSnapshot> filterPreferredWindow(List<NodeSnapshot> nodes) {
        if (nodes == null || nodes.isEmpty()) return Collections.emptyList();
        List<NodeSnapshot> mainWindowNodes = new ArrayList<>(nodes.size());
        for (NodeSnapshot n : nodes) {
            if (n != null && !n.fromPopupWindow) mainWindowNodes.add(n);
        }
        return mainWindowNodes.isEmpty() ? nodes : mainWindowNodes;
    }

    /** Returns true when auto-grab should stand down so push-to-talk, video 2x speed, and games stay intact. */
    static boolean shouldAvoidAutoGrab(List<NodeSnapshot> hits, long canvasArea, float density) {
        if (hits == null || hits.isEmpty()) return true;
        float d = density > 0f ? density : 3f;
        int checked = Math.min(4, hits.size());
        for (int i = 0; i < checked; i++) {
            NodeSnapshot node = hits.get(i);
            if (node == null) continue;
            if (isVoiceRecordControl(node)) return true;
        }

        NodeSnapshot deepest = hits.get(0);
        // If ANY hit layer is a large video/game surface (>= 35% of display area), avoid auto-grabbing
        // even when subtitles, transparent player controls, or a surface contentDesc sit above it,
        // unless the user specifically pressed an editable text box.
        if (deepest != null && !deepest.editable) {
            for (NodeSnapshot n : hits) {
                if (n != null && isVideoOrGameSurface(n)
                        && (canvasArea <= 0 || n.bounds.area() >= canvasArea * 0.35)) {
                    return true;
                }
            }
        }

        // If the deepest hit node itself is a tiny clickable icon/chrome button (<= 58dp square)
        // with no meaningful text or media image of its own, stand down even if an enclosing
        // toolbar/header container carries a title text.
        if (deepest != null && deepest.clickable && !deepest.longClickable) {
            float maxEdgeDp = Math.max(deepest.bounds.width(), deepest.bounds.height()) / d;
            boolean deepestHasText = isMeaningfulText(deepest.hasText() ? deepest.text : deepest.contentDesc, deepest);
            boolean deepestIsImage = isCandidateImage(deepest, canvasArea, d);
            if (maxEdgeDp <= 58f && !deepestHasText && !deepestIsImage) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVoiceRecordControl(NodeSnapshot node) {
        String lowerId = node.viewId.toLowerCase(Locale.ROOT);
        for (String hint : VOICE_ID_HINTS) {
            if (lowerId.contains(hint)) return true;
        }
        String combined = (node.text + " " + node.contentDesc).toLowerCase(Locale.ROOT);
        for (String kw : VOICE_KEYWORDS) {
            if (combined.contains(kw)) return true;
        }
        return false;
    }

    static boolean isVideoOrGameClassName(String className) {
        if (className == null || className.isEmpty()) return false;
        for (String pattern : VIDEO_OR_GAME_CLASSES) {
            if (className.contains(pattern)) return true;
        }
        return false;
    }

    private static boolean isVideoOrGameSurface(NodeSnapshot node) {
        return node != null && isVideoOrGameClassName(node.className);
    }

    private static boolean isImageClass(String className) {
        if (className == null || className.isEmpty()) return false;
        for (String pattern : IMAGE_CLASSES) {
            if (className.contains(pattern)) return true;
        }
        return false;
    }

    private static NodeSnapshot findBestTextNode(List<NodeSnapshot> hits) {
        // First pass: prefer explicit active text selection or real text() on deepest nodes.
        for (NodeSnapshot node : hits) {
            if (node == null || isVoiceRecordControl(node)) continue;
            if (node.hasSelectedText()) return node;
            if (node.hasText() && isMeaningfulText(node.text, node)) return node;
        }
        // Second pass: fall back to rich contentDescription (common in WeChat/Xiaohongshu/Bilibili cards).
        for (NodeSnapshot node : hits) {
            if (node == null || isVoiceRecordControl(node)) continue;
            if (node.hasContentDesc() && isMeaningfulText(node.contentDesc, node)) return node;
        }
        return null;
    }

    private static NodeSnapshot findBestImageNode(List<NodeSnapshot> nodes, int canvasW, int canvasH, float density) {
        long canvasArea = (long) canvasW * (long) canvasH;
        float d = density > 0f ? density : 3f;
        for (NodeSnapshot node : nodes) {
            if (node == null || isVoiceRecordControl(node) || isVideoOrGameSurface(node)) continue;
            if (isCandidateImage(node, canvasArea, d)) {
                return node;
            }
        }
        return null;
    }

    private static boolean isCandidateImage(NodeSnapshot node, long canvasArea, float density) {
        if (!isImageClass(node.className)) return false;
        int w = node.bounds.width();
        int h = node.bounds.height();
        if (w < MIN_IMAGE_EDGE_PX || h < MIN_IMAGE_EDGE_PX) return false;
        float minEdgeDp = Math.min(w, h) / density;
        float maxEdgeDp = Math.max(w, h) / density;
        // Skip small UI icons / avatars <= 48dp square unless it's clearly a media thumbnail/photo.
        if (maxEdgeDp <= 48f) return false;
        if (minEdgeDp < 36f) return false;
        // Full-screen photo viewers are valid images; ignore degenerate 0-area or full chrome backdrops.
        return canvasArea <= 0 || node.bounds.area() <= canvasArea;
    }

    private static boolean isMeaningfulText(String text, NodeSnapshot node) {
        if (text == null) return false;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return false;
        // Single punctuation or control character is not worth grabbing.
        if (trimmed.length() == 1 && !Character.isLetterOrDigit(trimmed.charAt(0))) return false;
        // Filter out tiny chrome button labels like "返回", "发送", "更多", "复制" when the node is a plain button.
        boolean isButtonLike = node != null && (node.className.contains("Button") || node.className.contains("ImageView"));
        if (trimmed.length() <= 8) {
            for (String noise : GENERIC_CHINESE_ACTION_NOISE) {
                if (noise.equals(trimmed) && (isButtonLike || (node != null && node.clickable && !node.longClickable))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static List<TextSegment> buildSegments(NodeSnapshot primaryNode, String primaryText,
                                                   List<String> extraTexts, String url,
                                                   String address, String phone) {
        List<TextSegment> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        if (primaryNode != null && primaryNode.hasSelectedText()) {
            addSegment(out, seen, SegmentKind.SELECTED_TEXT, "选中文字", primaryNode.selectedText);
        }
        if (primaryText != null && !primaryText.isEmpty()) {
            addSegment(out, seen, SegmentKind.FULL_TEXT, "整段文字", primaryText);
        }
        if (url != null && !url.isEmpty()) {
            addSegment(out, seen, SegmentKind.URL, "链接", url);
        }
        if (address != null && !address.isEmpty() && !address.equals(primaryText)) {
            addSegment(out, seen, SegmentKind.ADDRESS, "地址", address);
        }
        if (phone != null && !phone.isEmpty() && !phone.equals(primaryText)) {
            addSegment(out, seen, SegmentKind.PHONE, "号码", phone);
        }
        // Split multi-line / multi-sentence text into quick selectable snippets.
        if (primaryText != null && primaryText.length() > 18) {
            String[] parts = SENTENCE_SPLIT.split(primaryText);
            if (parts.length > 1) {
                int idx = 1;
                for (String raw : parts) {
                    if (out.size() >= MAX_SEGMENTS) break;
                    String part = raw.trim();
                    if (part.length() < 3 || part.equals(primaryText)) continue;
                    if (addSegment(out, seen, SegmentKind.SNIPPET, "片段 " + idx, part)) {
                        idx++;
                    }
                }
            }
        }
        // Include nearby sibling text (e.g. card title + subtitle).
        if (extraTexts != null) {
            int idx = 1;
            for (String extra : extraTexts) {
                if (out.size() >= MAX_SEGMENTS) break;
                if (addSegment(out, seen, SegmentKind.SNIPPET, "卡片文字 " + idx, extra)) {
                    idx++;
                }
            }
        }
        return out;
    }

    private static boolean addSegment(List<TextSegment> out, Set<String> seen,
                                      SegmentKind kind, String label, String value) {
        if (out.size() >= MAX_SEGMENTS || value == null) return false;
        String clean = value.trim();
        if (clean.isEmpty() || !seen.add(clean)) return false;
        out.add(new TextSegment(kind, label, clean));
        return true;
    }

    static String extractFirstUrl(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = URL_PATTERN.matcher(text);
        if (!m.find()) return null;
        String raw = m.group();
        // Strip common trailing Chinese/ASCII punctuation that sticks to URLs in chat messages.
        while (!raw.isEmpty()) {
            char last = raw.charAt(raw.length() - 1);
            if (last == '.' || last == ',' || last == ';' || last == ':' || last == ')' || last == ']'
                    || last == '>' || last == '"' || last == '\'' || last == '!' || last == '?'
                    || last == '，' || last == '。' || last == '；' || last == '！' || last == '？'
                    || last == '）' || last == '】' || last == '》') {
                raw = raw.substring(0, raw.length() - 1);
            } else {
                break;
            }
        }
        return raw.length() >= 10 ? raw : null;
    }

    static String extractFirstPhone(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = PHONE_PATTERN.matcher(text);
        return m.find() ? m.group().trim() : null;
    }

    static String detectAddress(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.length() < 4 || trimmed.length() > 240) return null;
        // Split by lines and sentences so an address followed by a URL in another sentence is still detected.
        String[] parts = SENTENCE_SPLIT.split(trimmed);
        for (String part : parts) {
            String candidate = part.trim();
            if (candidate.length() < 4 || candidate.length() > 64) continue;
            if (candidate.contains("http://") || candidate.contains("https://")) continue;
            if (ADDRESS_KEYWORD.matcher(candidate).find()) {
                return candidate;
            }
        }
        return null;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
