package cn.paperfly.workbench;

import cn.paperfly.workbench.ContentGrabPolicy.GrabResult;
import cn.paperfly.workbench.ContentGrabPolicy.NodeSnapshot;
import cn.paperfly.workbench.ContentGrabPolicy.PrimaryKind;
import cn.paperfly.workbench.ContentGrabPolicy.RectInt;
import cn.paperfly.workbench.ContentGrabPolicy.SegmentKind;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class ContentGrabPolicyTest {
    @Test public void inProgressSpeechAndSpeedPromptsLeaveTheOriginalTouchAlone() {
        for (String hint : List.of("松开\u00a0结束，上滑取消，左滑转文字", "按\u200b住\n说话", "松开手指发送语音，上滑取消",
                "松开 发送语音", "上滑取消，松开发送", "长按空格说话", "正在 2.0 倍速播放",
                "2倍速播放中", "长按点赞，一键三连", "一键三连", "点赞 12.4万", "已点赞，128，按钮",
                "点赞，长按一键三连")) {
            NodeSnapshot control = node(hint, "", "", "android.widget.TextView", "",
                    0, 620, 1000, 740, true, true, false);
            NodeSnapshot description = node("", "", hint, "android.view.View", "",
                    0, 620, 1000, 740, true, true, false);
            for (NodeSnapshot hit : List.of(control, description)) {
                assertTrue(hint, ContentGrabPolicy.extract(List.of(hit), List.of(), 1000, 1000, 2).avoided);
            }
        }
    }

    @Test public void aRecordingOverlayMustWinOverTheUnderlyingMessageAndNearbyImage() {
        NodeSnapshot record = node("松开结束", "", "", "android.widget.Button", "",
                0, 620, 1000, 740, true, true, true);
        NodeSnapshot body = node("普通消息", "", "", "android.widget.TextView", "",
                20, 640, 150, 700, true, true, false);
        NodeSnapshot image = node("", "", "", "android.widget.ImageView", "image",
                0, 0, 800, 800, true, false, false);
        assertTrue(ContentGrabPolicy.extract(List.of(body, record), List.of(image), 1000, 1000, 2).avoided);
        assertTrue(ContentGrabPolicy.extract(List.of(body, body, body, body, record), List.of(), 1000, 1000, 2).avoided);
        assertEquals("普通消息", ContentGrabPolicy.extract(List.of(body), List.of(record), 1000, 1000, 2).primaryText);
    }

    @Test public void promptsInTheMiddleOfAPostAreStillGrabbable() {
        for (String article : List.of("一键三连的说明", "正在 2.0 倍速播放的教程", "请大家一键三连",
                "测试上滑取消，松开发送", "长按点赞的操作方法", "普通消息里的松开手指发送语音", "点赞 12 万的教程")) {
            NodeSnapshot body = node(article, "", "", "android.widget.TextView", "body",
                    0, 0, 1000, 400, true, true, false);
            assertEquals(article, ContentGrabPolicy.extract(List.of(body), List.of(), 1000, 1000, 2).primaryText);
        }
    }

    @Test public void spacedHoldLabelsKeepTheirSuffixBoundaryWithoutMatchingArticleText() {
        for (String hint : List.of("按住说话 轻触切换", "按住说话　轻触切换", "按 住　说 话  轻触切换", "松 手 发 送，上滑取消")) {
            NodeSnapshot text = node(hint, "", "", "android.widget.TextView", "",
                    20, 600, 700, 800, true, true, false);
            NodeSnapshot description = node("", "", hint, "android.view.View", "",
                    20, 600, 700, 800, true, true, false);
            for (NodeSnapshot control : List.of(text, description)) {
                assertTrue(hint, ContentGrabPolicy.extract(List.of(control), List.of(), 1000, 1000, 2).avoided);
            }
        }
        for (String body : List.of("按住说话的操作步骤", "这里介绍按住说话 和轻触切换", "按 住 说 话时应注意什么")) {
            NodeSnapshot article = node(body, "", "", "android.widget.TextView", "body",
                    0, 0, 1000, 400, true, true, false);
            assertEquals(body, ContentGrabPolicy.extract(List.of(article), List.of(), 1000, 1000, 2).primaryText);
        }
    }

    @Test public void recordingButtonsAndLargeVideoTexturesKeepNativeHoldButArticlesRemainSelectable() {
        for (String hint : Arrays.asList("按　住 说 话", "松手发送，上滑取消", "长按加速", "Hold to talk")) {
            NodeSnapshot button = node(hint, "", "", "android.widget.TextView", "",
                    20, 600, 700, 800, true, true, false);
            assertTrue(hint, ContentGrabPolicy.shouldAvoidAutoGrab(List.of(button), 1000000, 2));
        }
        NodeSnapshot article = node("这里介绍长按加速和按住说话的操作", "", "", "android.widget.TextView", "body",
                0, 0, 1000, 400, true, true, false);
        assertFalse(ContentGrabPolicy.shouldAvoidAutoGrab(List.of(article), 1000000, 2));
        for (String id : List.of("player_view", "video_surface", "photo")) {
            NodeSnapshot layer = node("", "", "", "android.view.TextureView", id, 0, 0, 1000, 700,
                    true, false, false);
            assertEquals(!id.equals("photo"), ContentGrabPolicy.shouldAvoidAutoGrab(List.of(article, layer), 1000000, 2));
        }
    }


    private static NodeSnapshot node(String text, String selected, String desc, String cls, String id,
                                     int l, int t, int r, int b, boolean click, boolean longClick, boolean popup) {
        return new NodeSnapshot(text, selected, desc, cls, id, new RectInt(l, t, r, b),
                click, longClick, false, false, popup);
    }

    @Test public void weChatBubbleExtractionReadsThroughPopupOverlayAndExtractsUrlAndAddress() {
        // Popup menu button ("复制") overlaps top of bubble, while main window has the real chat bubble.
        NodeSnapshot popupCopy = node("复制", "", "", "android.widget.TextView", "menu_copy",
                120, 400, 240, 480, true, false, true);
        NodeSnapshot chatBubble = node(
                "明天下午三点在朝阳区国贸大厦见！详情看 https://example.com/meeting?id=42，联系 13800138000。",
                "", "", "com.tencent.mm.ui.widget.MMNeat7extView", "chatting_content_itv",
                100, 440, 920, 620, true, true, false);

        GrabResult res = ContentGrabPolicy.extract(
                Arrays.asList(popupCopy, chatBubble), Collections.emptyList(), 1080, 2200, 3f);

        assertFalse(res.avoided);
        assertTrue(res.hasContent());
        assertEquals(PrimaryKind.TEXT, res.primaryKind);
        assertTrue(res.primaryText.contains("朝阳区国贸大厦"));
        assertEquals("https://example.com/meeting?id=42", res.detectedUrl);
        assertEquals("13800138000", res.detectedPhone);
        assertNotNull(res.detectedAddress);
        assertEquals(new RectInt(100, 440, 920, 620), res.primaryBounds);

        boolean hasFull = false, hasUrl = false, hasPhone = false;
        for (ContentGrabPolicy.TextSegment seg : res.segments) {
            if (seg.kind == SegmentKind.FULL_TEXT) hasFull = true;
            if (seg.kind == SegmentKind.URL && "https://example.com/meeting?id=42".equals(seg.value)) hasUrl = true;
            if (seg.kind == SegmentKind.PHONE && "13800138000".equals(seg.value)) hasPhone = true;
        }
        assertTrue(hasFull);
        assertTrue(hasUrl);
        assertTrue(hasPhone);
    }

    @Test public void activeTextSelectionTakesPriorityOverWholeParagraph() {
        NodeSnapshot edit = node("第一句话，第二句重点内容，第三句话。", "第二句重点内容", "",
                "android.widget.EditText", "editor", 50, 200, 980, 500, true, true, false);
        GrabResult res = ContentGrabPolicy.extract(
                Collections.singletonList(edit), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(res.hasContent());
        assertEquals(PrimaryKind.TEXT, res.primaryKind);
        assertEquals("第二句重点内容", res.primaryText);
        assertEquals(SegmentKind.SELECTED_TEXT, res.segments.get(0).kind);
    }

    @Test public void avoidsWeChatVoiceRecordButtonVideoPlayerAndTinyNavButtons() {
        // 1. WeChat "按住 说话"
        NodeSnapshot voiceBtn = node("按住 说话", "", "", "android.widget.Button", "chatting_voice_btn",
                200, 2000, 880, 2140, true, true, false);
        GrabResult voiceRes = ContentGrabPolicy.extract(
                Collections.singletonList(voiceBtn), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(voiceRes.avoided);
        assertFalse(voiceRes.hasContent());

        // 2. Bilibili / Douyin full-screen video player SurfaceView (long-press 2x speed)
        NodeSnapshot videoSurface = node("", "", "", "android.view.SurfaceView", "player_surface",
                0, 0, 1080, 1920, false, false, false);
        GrabResult videoRes = ContentGrabPolicy.extract(
                Collections.singletonList(videoSurface), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(videoRes.avoided);
        assertFalse(videoRes.hasContent());

        // 3. Tiny back button ("返回", <= 56dp)
        NodeSnapshot backBtn = node("", "", "返回", "android.widget.ImageButton", "back",
                0, 0, 132, 132, true, false, false);
        GrabResult backRes = ContentGrabPolicy.extract(
                Collections.singletonList(backBtn), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(backRes.avoided);
        assertFalse(backRes.hasContent());
    }

    @Test public void photoViewerAndFeedCardExposeImageAndPairedText() {
        // Full-screen photo ImageView (NOT SurfaceView!) -> grabbed as IMAGE.
        NodeSnapshot photo = node("", "", "", "com.tencent.mm.ui.base.WxImageView", "photo_view",
                0, 120, 1080, 1900, true, true, false);
        GrabResult photoRes = ContentGrabPolicy.extract(
                Collections.singletonList(photo), Collections.emptyList(), 1080, 2200, 3f);
        assertFalse(photoRes.avoided);
        assertEquals(PrimaryKind.IMAGE, photoRes.primaryKind);
        assertTrue(photoRes.hasImage());
        assertEquals(new RectInt(0, 120, 1080, 1900), photoRes.imageBounds);

        // Social feed card: user pressed title text, container also holds a large cover ImageView + duplicate/extra texts.
        NodeSnapshot title = node("周末露营装备清单推荐", "", "", "android.widget.TextView", "note_title",
                40, 620, 500, 700, true, false, false);
        NodeSnapshot dupTitle = node("周末露营装备清单推荐", "", "", "android.widget.TextView", "note_title_dup",
                40, 620, 500, 700, false, false, false);
        NodeSnapshot subtitle = node("含帐篷睡袋与炉具对比", "", "", "android.widget.TextView", "note_sub",
                40, 710, 500, 770, false, false, false);
        NodeSnapshot cover = node("", "", "", "android.widget.ImageView", "note_cover",
                40, 120, 500, 600, false, false, false);
        GrabResult cardRes = ContentGrabPolicy.extract(
                Collections.singletonList(title), Arrays.asList(cover, dupTitle, subtitle), 1080, 2200, 3f);
        assertEquals(PrimaryKind.TEXT, cardRes.primaryKind);
        assertEquals("周末露营装备清单推荐", cardRes.primaryText);
        assertTrue(cardRes.hasImage());
        assertEquals(new RectInt(40, 120, 500, 600), cardRes.imageBounds);
        assertEquals(2, cardRes.segments.size());
        assertEquals("卡片文字 1", cardRes.segments.get(1).label);
        assertEquals("含帐篷睡袋与炉具对比", cardRes.segments.get(1).value);
    }

    @Test public void urlExtractionStripsTrailingChineseAndAsciiPunctuation() {
        assertEquals("https://open.example.cn/a/b?x=1",
                ContentGrabPolicy.extractFirstUrl("打开这个链接（https://open.example.cn/a/b?x=1），谢谢！"));
        assertNull(ContentGrabPolicy.extractFirstUrl("没有网址的普通消息"));
    }

    @Test public void packageMatchingRequiresExactExpectedPackage() {
        assertTrue(ContentGrabPolicy.matchesExpectedPackage("com.tencent.mm", "com.tencent.mm"));
        assertFalse(ContentGrabPolicy.matchesExpectedPackage("com.other.app", "com.tencent.mm"));
        assertFalse(ContentGrabPolicy.matchesExpectedPackage("", "com.tencent.mm"));
        assertFalse(ContentGrabPolicy.matchesExpectedPackage(null, "com.tencent.mm"));
        assertFalse(ContentGrabPolicy.matchesExpectedPackage("com.tencent.mm", ""));
        assertFalse(ContentGrabPolicy.matchesExpectedPackage("com.tencent.mm", null));
    }

    @Test public void avoidsVideoAndGameOverlaysAndTinyHeaderIconsEvenWithParentText() {
        // 1. Video SurfaceView with subtitle TextView layered above it -> still avoided!
        NodeSnapshot subtitle = node("这是一句视频字幕", "", "", "android.widget.TextView", "subtitle",
                120, 1400, 960, 1480, false, false, false);
        NodeSnapshot videoLayer = node("", "", "视频播放器", "android.view.SurfaceView", "player",
                0, 0, 1080, 1920, false, false, false);
        GrabResult videoWithSub = ContentGrabPolicy.extract(
                Arrays.asList(subtitle, videoLayer), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(videoWithSub.avoided);
        assertFalse(videoWithSub.hasContent());

        // 2. Game GLSurfaceView with HUD text above -> avoided!
        NodeSnapshot hud = node("HP 100%", "", "", "android.widget.TextView", "hud_hp",
                40, 40, 240, 100, false, false, false);
        NodeSnapshot gameCanvas = node("", "", "", "android.opengl.GLSurfaceView", "unity_surface",
                0, 0, 1080, 2200, false, false, false);
        GrabResult gameWithHud = ContentGrabPolicy.extract(
                Arrays.asList(hud, gameCanvas), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(gameWithHud.avoided);

        // 3. Tiny clickable back icon (<= 58dp) inside a header container carrying title text -> avoided!
        NodeSnapshot tinyIcon = node("", "", "返回", "android.widget.ImageView", "nav_back",
                12, 24, 140, 152, true, false, false);
        NodeSnapshot headerContainer = node("聊天详情页标题", "", "", "android.widget.LinearLayout", "toolbar",
                0, 0, 1080, 180, false, false, false);
        GrabResult tinyOverHeader = ContentGrabPolicy.extract(
                Arrays.asList(tinyIcon, headerContainer), Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(tinyOverHeader.avoided);

        // 4. Deeply layered UI (18 hit nodes) with a large video SurfaceView preserved at the tail -> still avoided!
        assertTrue(ContentGrabPolicy.isVideoOrGameClassName("android.view.SurfaceView"));
        assertTrue(ContentGrabPolicy.isVideoOrGameClassName("com.google.android.exoplayer2.ui.StyledPlayerView"));
        assertFalse(ContentGrabPolicy.isVideoOrGameClassName("android.widget.TextView"));
        java.util.ArrayList<NodeSnapshot> deepStack = new java.util.ArrayList<>();
        deepStack.add(subtitle);
        for (int i = 0; i < 16; i++) {
            deepStack.add(node("", "", "", "android.widget.FrameLayout", "layer_" + i,
                    0, 0, 1080, 1920, false, false, false));
        }
        deepStack.add(videoLayer);
        GrabResult deepVideo = ContentGrabPolicy.extract(deepStack, Collections.emptyList(), 1080, 2200, 3f);
        assertTrue(deepVideo.avoided);
    }

    @Test public void filtersBottomSheetScrimAndRecognizesCustomWeiboLeafImage() {
        // 1. Bilibili bottom sheet backdrop ("关闭工作表" / touch_outside) must never be grabbed as text.
        NodeSnapshot touchOutside = new NodeSnapshot("", "", "关闭工作表", "android.view.View", "touch_outside",
                new RectInt(0, 0, 906, 2236), true, false, false, false, false, 0);
        NodeSnapshot commentText = new NodeSnapshot("这条评论说得非常有道理，必须点赞支持！", "", "",
                "android.widget.TextView", "comment_content",
                new RectInt(120, 1500, 860, 1620), false, false, false, false, false, 0);
        GrabResult commentWithScrim = ContentGrabPolicy.extract(
                Arrays.asList(touchOutside, commentText), Collections.emptyList(), 906, 2236, 2.5f);
        assertTrue(commentWithScrim.hasContent());
        assertEquals(PrimaryKind.TEXT, commentWithScrim.primaryKind);
        assertEquals("这条评论说得非常有道理，必须点赞支持！", commentWithScrim.primaryText);

        // Even if only the scrim is present, never return "关闭工作表".
        GrabResult scrimOnly = ContentGrabPolicy.extract(
                Collections.singletonList(touchOutside), Collections.emptyList(), 906, 2236, 2.5f);
        assertFalse(scrimOnly.hasContent());

        // 2. Popup menu action label "分享" must be filtered out instead of overriding real content.
        NodeSnapshot shareBtn = new NodeSnapshot("分享", "", "", "android.widget.TextView", "share_item",
                new RectInt(100, 1800, 260, 1920), true, false, false, false, true, 0);
        GrabResult shareOnly = ContentGrabPolicy.extract(
                Collections.singletonList(shareBtn), Collections.emptyList(), 906, 2236, 2.5f);
        assertFalse(shareOnly.hasContent());

        // 3. Weibo custom/obfuscated photo view (plain android.view.View, childCount=0, clickable) -> grabbed as IMAGE!
        NodeSnapshot weiboPhoto = new NodeSnapshot("", "", "", "android.view.View", "mblog_pic_item",
                new RectInt(40, 500, 640, 1100), true, true, false, false, false, 0);
        GrabResult photoGrab = ContentGrabPolicy.extract(
                Collections.singletonList(weiboPhoto), Collections.emptyList(), 906, 2236, 2.5f);
        assertTrue(photoGrab.hasContent());
        assertEquals(PrimaryKind.IMAGE, photoGrab.primaryKind);
        assertTrue(photoGrab.hasImage());
        assertEquals(new RectInt(40, 500, 640, 1100), photoGrab.imageBounds);

        // 4. Full-screen PhotoView/ImageView with short contentDesc ("第1张" / "图片") must STILL be grabbed as IMAGE!
        NodeSnapshot fullPhoto = new NodeSnapshot("", "", "第1张", "com.sina.weibo.ui.PhotoView", "photo_preview",
                new RectInt(0, 100, 906, 2100), true, true, false, false, false, 0);
        GrabResult fullPhotoGrab = ContentGrabPolicy.extract(
                Collections.singletonList(fullPhoto), Collections.emptyList(), 906, 2236, 2.5f);
        assertTrue(fullPhotoGrab.hasContent());
        assertEquals(PrimaryKind.IMAGE, fullPhotoGrab.primaryKind);
        assertTrue(fullPhotoGrab.hasImage());

        // 5. Obfuscated clickable photo tile with NO image class or id -> grabbed via visual media leaf fallback.
        NodeSnapshot obfuscatedTile = new NodeSnapshot("", "", "", "android.view.View", "item_a",
                new RectInt(40, 500, 460, 920), true, false, false, false, false, 0);
        GrabResult tileGrab = ContentGrabPolicy.extract(
                Collections.singletonList(obfuscatedTile), Collections.emptyList(), 906, 2236, 2.5f);
        assertTrue(tileGrab.hasContent());
        assertEquals(PrimaryKind.IMAGE, tileGrab.primaryKind);

        // 6. Non-clickable blank spacer, clickable full-screen background, player control overlay, and empty FrameLayout -> NONE!
        NodeSnapshot blankSpacer = new NodeSnapshot("", "", "", "android.view.View", "item_b",
                new RectInt(40, 500, 460, 920), false, false, false, false, false, 0);
        assertFalse(ContentGrabPolicy.extract(
                Collections.singletonList(blankSpacer), Collections.emptyList(), 906, 2236, 2.5f).hasContent());

        NodeSnapshot clickableFullBg = new NodeSnapshot("", "", "", "android.view.View", "page_root",
                new RectInt(0, 0, 906, 2236), true, false, false, false, false, 0);
        assertFalse(ContentGrabPolicy.extract(
                Collections.singletonList(clickableFullBg), Collections.emptyList(), 906, 2236, 2.5f).hasContent());

        NodeSnapshot playerOverlay = new NodeSnapshot("", "", "", "android.view.View", "player_control_layer",
                new RectInt(40, 400, 860, 900), true, true, false, false, false, 0);
        assertFalse(ContentGrabPolicy.extract(
                Collections.singletonList(playerOverlay), Collections.emptyList(), 906, 2236, 2.5f).hasContent());

        NodeSnapshot emptyLayout = new NodeSnapshot("", "", "", "android.widget.FrameLayout", "card_box",
                new RectInt(40, 500, 460, 920), true, false, false, false, false, 0);
        assertFalse(ContentGrabPolicy.extract(
                Collections.singletonList(emptyLayout), Collections.emptyList(), 906, 2236, 2.5f).hasContent());
    }
}
