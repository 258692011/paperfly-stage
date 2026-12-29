package cn.paperfly.workbench;

import cn.paperfly.workbench.model.TransferPayload;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class TransferPolicyTest {

    @Test public void headerLauncherBindsOnlyToARealWindowOfTheSameUserAndPackage() {
        TransferPolicy.DropTarget icon = TransferPolicy.DropTarget.launcher(
                "org.notes/.Main", "org.notes", 10, "笔记", 120, 6, 158, 40);
        assertNull(icon.windowId);
        assertEquals("org.notes/.Main", icon.launcherComponent);
        assertFalse(icon.acceptsWindow(null));
        assertFalse(icon.acceptsWindow(icon));
        assertFalse(icon.acceptsWindow(new TransferPolicy.DropTarget(1, TransferPolicy.DropTarget.Kind.LIVE_WINDOW,
                "main", "org.notes", 0, 4, "笔记", 0, 50, 400, 600)));
        assertFalse(icon.acceptsWindow(new TransferPolicy.DropTarget(2, TransferPolicy.DropTarget.Kind.LIVE_WINDOW,
                "other", "org.other", 10, 5, "其他", 0, 50, 400, 600)));
        assertTrue(icon.acceptsWindow(new TransferPolicy.DropTarget(3, TransferPolicy.DropTarget.Kind.LAZY_RAIL,
                "clone", "org.notes", 10, -1, "笔记", 0, 50, 400, 600)));
    }

    @Test public void headerLauncherOffersTargetActionsBeforeOpeningAWindow() {
        TransferPolicy.DropTarget icon = TransferPolicy.DropTarget.launcher(
                "org.notes/.Main", "org.notes", 10, "笔记", 120, 6, 158, 40);
        TransferPayload text = new TransferPayload("id", TransferPayload.Kind.TEXT, "text/plain",
                "hello", null, "hello", "org.source", "source");
        List<TransferPolicy.ActionOption> options = TransferPolicy.buildMenuOptions(text, icon,
                Collections.singletonList(new TransferPolicy.ResolvedReceiver(
                        "org.notes", "org.notes.Receive", "保存", TransferPayload.ACTION_SEND)));
        assertEquals(2, options.size());
        assertEquals(TransferPolicy.ActionOption.Kind.PASTE_TEXT, options.get(0).kind);
        assertTrue(options.get(0).subtitle.contains("打开 笔记"));
        assertTrue(options.get(0).subtitle.contains("输入焦点"));
        assertEquals(TransferPolicy.ActionOption.Kind.LAUNCH_COMPONENT, options.get(1).kind);
        assertEquals("org.notes.Receive", options.get(1).activityClass);
        assertTrue(options.get(1).subtitle.contains("打开 笔记"));
        assertEquals(10, options.get(1).userId);
    }

    @Test public void payloadClassifiesTextSingleAndMultipleStreams() {
        TransferPayload text = new TransferPayload(
                "t1", TransferPayload.Kind.TEXT, "text/plain", "hello world",
                null, "hello world", "com.example.src", "win-1");
        assertTrue(text.isSingleText());
        assertFalse(text.hasStreams());
        assertFalse(text.isMultiple());
        assertEquals(1, text.itemCount());
        assertEquals(TransferPayload.ACTION_SEND, text.shareAction());

        TransferPayload singleImg = new TransferPayload(
                "i1", TransferPayload.Kind.IMAGE, "image/jpeg", null,
                Collections.singletonList("content://cn.paperfly.workbench.transfer/a.jpg"),
                "a.jpg", "com.zui.gallery", "win-1");
        assertFalse(singleImg.isSingleText());
        assertTrue(singleImg.hasStreams());
        assertFalse(singleImg.isMultiple());
        assertEquals(TransferPayload.ACTION_SEND, singleImg.shareAction());

        List<String> twelve = new ArrayList<>();
        for (int i = 0; i < 12; i++) twelve.add("content://cn.paperfly.workbench.transfer/p" + i + ".jpg");
        TransferPayload multi = new TransferPayload(
                "m1", TransferPayload.Kind.IMAGES, "image/jpeg", null,
                twelve, "9 张图片", "com.zui.gallery", "win-1");
        assertTrue(multi.isMultiple());
        assertEquals(TransferPayload.MAX_URIS, multi.uris.size());
        assertEquals(TransferPayload.ACTION_SEND_MULTIPLE, multi.shareAction());
    }

    @Test public void sourceBoundsExitPreservesInAppDrag() {
        assertFalse(TransferPolicy.hasExitedSourceBounds(200f, 300f, 100f, 100f, 500f, 600f, 24f));
        assertFalse(TransferPolicy.hasExitedSourceBounds(520f, 300f, 100f, 100f, 500f, 600f, 24f));
        assertTrue(TransferPolicy.hasExitedSourceBounds(525f, 300f, 100f, 100f, 500f, 600f, 24f));
        assertTrue(TransferPolicy.hasExitedSourceBounds(75f, 300f, 100f, 100f, 500f, 600f, 24f));
        assertTrue(TransferPolicy.hasExitedSourceBounds(250f, 625f, 100f, 100f, 500f, 600f, 24f));
    }

    @Test public void edgeScrollDetectsLeftRightAndInterior() {
        assertEquals(-1, TransferPolicy.edgeScrollDirection(40f, 2000f, 100f));
        assertEquals(0, TransferPolicy.edgeScrollDirection(500f, 2000f, 100f));
        assertEquals(1, TransferPolicy.edgeScrollDirection(1950f, 2000f, 100f));
    }

    @Test public void activityClassValidationRejectsUnsafeInput() {
        assertTrue(TransferPolicy.isValidActivityClass("com.tencent.mm.ui.tools.ShareImgUI"));
        assertTrue(TransferPolicy.isValidActivityClass("com.sina.weibo.composerinde.ComposerDispatchActivity"));
        assertFalse(TransferPolicy.isValidActivityClass(null));
        assertFalse(TransferPolicy.isValidActivityClass(""));
        assertFalse(TransferPolicy.isValidActivityClass("RelativeOnly"));
        assertFalse(TransferPolicy.isValidActivityClass("com.foo.Bar; rm -rf /"));
        assertFalse(TransferPolicy.isValidActivityClass("com.foo..Bar"));
    }

    @Test public void menuOptionsForWeChatImageShowAllDistinctReceivers() {
        TransferPayload img = new TransferPayload(
                "i1", TransferPayload.Kind.IMAGE, "image/jpeg", null,
                Collections.singletonList("content://cn.paperfly.workbench.transfer/pic.jpg"),
                "pic.jpg", "com.zui.gallery", "win-src");
        TransferPolicy.DropTarget wechat = new TransferPolicy.DropTarget(
                0, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-wx",
                "com.tencent.mm", 0, 12, "微信", 600f, 0f, 1200f, 800f);
        List<TransferPolicy.ResolvedReceiver> receivers = Arrays.asList(
                new TransferPolicy.ResolvedReceiver("com.tencent.mm", "com.tencent.mm.ui.tools.ShareImgUI", "发送给朋友", TransferPayload.ACTION_SEND),
                new TransferPolicy.ResolvedReceiver("com.tencent.mm", "com.tencent.mm.ui.tools.ShareToTimeLineUI", "分享到朋友圈", TransferPayload.ACTION_SEND),
                new TransferPolicy.ResolvedReceiver("com.tencent.mm", "com.tencent.mm.ui.tools.AddFavoriteUI", "添加到微信收藏", TransferPayload.ACTION_SEND),
                new TransferPolicy.ResolvedReceiver("com.tencent.mm", "com.tencent.mm.ui.tools.ShareImgUI", "重复项应去重", TransferPayload.ACTION_SEND),
                new TransferPolicy.ResolvedReceiver("com.other.app", "com.other.app.EvilUI", "跨包应过滤", TransferPayload.ACTION_SEND)
        );
        List<TransferPolicy.ActionOption> options = TransferPolicy.buildMenuOptions(img, wechat, receivers);
        assertEquals(3, options.size());
        assertEquals("发送给朋友", options.get(0).label);
        assertEquals("com.tencent.mm.ui.tools.ShareImgUI", options.get(0).activityClass);
        assertEquals("分享到朋友圈", options.get(1).label);
        assertEquals("com.tencent.mm.ui.tools.ShareToTimeLineUI", options.get(1).activityClass);
        assertEquals("添加到微信收藏", options.get(2).label);
    }

    @Test public void menuOptionsForPureTextOffersDirectPasteFirst() {
        TransferPayload text = new TransferPayload(
                "t1", TransferPayload.Kind.TEXT, "text/plain", "测试文字",
                null, "测试文字", "com.notes", "win-src");
        TransferPolicy.DropTarget weibo = new TransferPolicy.DropTarget(
                1, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-wb",
                "com.sina.weibo", 0, 15, "微博", 600f, 0f, 1200f, 800f);
        List<TransferPolicy.ResolvedReceiver> receivers = Collections.singletonList(
                new TransferPolicy.ResolvedReceiver("com.sina.weibo", "com.sina.weibo.composerinde.ComposerDispatchActivity", "发微博", TransferPayload.ACTION_SEND));
        List<TransferPolicy.ActionOption> options = TransferPolicy.buildMenuOptions(text, weibo, receivers);
        assertEquals(2, options.size());
        assertEquals(TransferPolicy.ActionOption.Kind.PASTE_TEXT, options.get(0).kind);
        assertTrue(options.get(0).subtitle.contains("目标输入框"));
        assertEquals(TransferPolicy.ActionOption.Kind.LAUNCH_COMPONENT, options.get(1).kind);
        assertEquals("发微博", options.get(1).label);
    }

    @Test public void menuOptionsFallsBackToSystemChooserWhenNoReceiversExist() {
        TransferPayload file = new TransferPayload(
                "f1", TransferPayload.Kind.FILE, "application/pdf", null,
                Collections.singletonList("content://cn.paperfly.workbench.transfer/doc.pdf"),
                "doc.pdf", "com.files", "win-src");
        TransferPolicy.DropTarget target = new TransferPolicy.DropTarget(
                2, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-calc",
                "com.android.calculator2", 0, 9, "计算器", 0f, 0f, 500f, 500f);
        List<TransferPolicy.ActionOption> options = TransferPolicy.buildMenuOptions(file, target, Collections.emptyList());
        assertEquals(1, options.size());
        assertEquals(TransferPolicy.ActionOption.Kind.SYSTEM_CHOOSER, options.get(0).kind);
    }

    @Test public void hitTestExcludesSourceAndPrefersTopmostTarget() {
        TransferPolicy.DropTarget src = new TransferPolicy.DropTarget(
                3, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-1",
                "com.zui.gallery", 0, 10, "图库", 0f, 0f, 600f, 800f);
        TransferPolicy.DropTarget back = new TransferPolicy.DropTarget(
                4, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-2",
                "com.sina.weibo", 0, 11, "微博", 500f, 0f, 1200f, 800f);
        TransferPolicy.DropTarget front = new TransferPolicy.DropTarget(
                5, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-3",
                "com.tencent.mm", 0, 12, "微信", 550f, 100f, 1000f, 600f);
        List<TransferPolicy.DropTarget> targets = Arrays.asList(src, back, front);

        assertNull(TransferPolicy.hitTest(targets, 200f, 200f, "win-1"));
        TransferPolicy.DropTarget hitOverlap = TransferPolicy.hitTest(targets, 700f, 300f, "win-1");
        assertNotNull(hitOverlap);
        assertEquals("win-3", hitOverlap.windowId);
        TransferPolicy.DropTarget hitBack = TransferPolicy.hitTest(targets, 1100f, 300f, "win-1");
        assertNotNull(hitBack);
        assertEquals("win-2", hitBack.windowId);
    }

    @Test public void mimeAndExtensionInferenceHandlesCommonMedia() {
        assertEquals("jpg", TransferPolicy.inferExtension("image/jpeg", null));
        assertEquals("pdf", TransferPolicy.inferExtension("application/octet-stream", "report.PDF"));
        assertEquals("image/webp", TransferPolicy.mimeForFileName("sticker.webp"));
        assertEquals("text/plain", TransferPolicy.sanitizeMimeType("text/plain; charset=utf-8", false));
        assertEquals("3 张图片", TransferPolicy.summarize(TransferPayload.Kind.IMAGES, null, 3, "a.jpg"));
        assertEquals("1 张图片", TransferPolicy.summarize(TransferPayload.Kind.IMAGE, null, 1, "f5761be94u83f166d0e0b4c9a123.jpg"));
        assertEquals("季度报告.pdf", TransferPolicy.summarize(TransferPayload.Kind.FILE, null, 1, "季度报告.pdf"));
    }

    @Test public void menuOptionsOrderRichTextActionsAndRejectUnsafeViewSchemes() {
        TransferPayload msg = new TransferPayload(
                "t2", TransferPayload.Kind.TEXT, "text/plain", "看这里 https://example.com/news",
                null, "看这里 https://example.com/news", "com.tencent.mm", "win-src");
        TransferPolicy.DropTarget browser = new TransferPolicy.DropTarget(
                7, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "win-browser",
                "com.quark.browser", 0, 18, "夸克", 500f, 0f, 1080f, 800f);
        List<TransferPolicy.ResolvedReceiver> receivers = Arrays.asList(
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.ShareActivity", "发送到夸克", TransferPayload.ACTION_SEND),
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.ProcessTextActivity", "夸克问AI", OneStepSharePolicy.PROCESS_TEXT),
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.SearchActivity", "搜索文字 · 夸克", OneStepSharePolicy.WEB_SEARCH),
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.SearchActivity", "应用内搜索 · 夸克", OneStepSharePolicy.SEARCH),
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.ViewActivity", "打开链接 · 夸克", OneStepSharePolicy.VIEW, "https://example.com/news"),
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.BadView", "恶意文件", OneStepSharePolicy.VIEW, "file:///etc/hosts"),
                new TransferPolicy.ResolvedReceiver("com.quark.browser", "com.quark.browser.BadJs", "恶意脚本", OneStepSharePolicy.VIEW, "javascript:alert(1)")
        );
        List<TransferPolicy.ActionOption> options = TransferPolicy.buildMenuOptions(msg, browser, receivers);
        // Expected order: PASTE_TEXT -> VIEW (https) -> WEB_SEARCH (deduped with SEARCH) -> PROCESS_TEXT -> SEND
        assertEquals(5, options.size());
        assertEquals(TransferPolicy.ActionOption.Kind.PASTE_TEXT, options.get(0).kind);
        assertEquals(OneStepSharePolicy.VIEW, options.get(1).action);
        assertEquals("https://example.com/news", options.get(1).overrideText);
        assertEquals(OneStepSharePolicy.WEB_SEARCH, options.get(2).action);
        assertEquals(OneStepSharePolicy.PROCESS_TEXT, options.get(3).action);
        assertEquals(TransferPayload.ACTION_SEND, options.get(4).action);
    }
}
