package cn.paperfly.workbench;

import static cn.paperfly.workbench.OneStepSharePolicy.DeliveryMode.*;
import static cn.paperfly.workbench.OneStepSharePolicy.TargetKind.*;
import static cn.paperfly.workbench.OneStepTrayState.ItemKind.*;
import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class OneStepSharePolicyTest {
    private final OneStepTrayState tray = new OneStepTrayState();

    @Test public void emptyAndUnsafeOnlyPayloadsAreRejected() {
        assertNull(OneStepSharePolicy.plan(null, APP, null, false));
        assertNull(OneStepSharePolicy.plan(List.of(), ACTION_SYSTEM_SHARE, null, false));
        var bad = tray.addStashItem(FILE, "文件", null, "file:///private/document", null, null, 1);
        assertNull(OneStepSharePolicy.plan(List.of(bad), APP, null, false));
        assertNull(OneStepSharePolicy.plan(List.of(bad), ACTION_PASTE, null, false));
    }

    @Test public void searchUsesVerifiedHandlerAndAppSemantics() {
        var items = List.of(tray.addClipboardText("https://example.org/article", "网页", 1));
        var browser = capability("夸克", true, false, false, false, true);
        var plan = OneStepSharePolicy.plan(items, APP, browser, false);
        assertEquals(INTENT_WEB_SEARCH, plan.primaryMode);
        assertEquals(OneStepSharePolicy.WEB_SEARCH, plan.intentAction);
        assertEquals(CLIPBOARD_PASTE, plan.fallbackMode);
        assertEquals("用 夸克 搜索", plan.actionLabel);
        assertEquals(items.get(0).text, plan.text);
        assertFalse(plan.needsUriGrant);
        assertTrue(plan.focusTargetAfter);

        var browserWithoutHandler = capability("夸克", true, false, false, false, false);
        assertEquals(INTENT_SEND, OneStepSharePolicy.plan(items, APP, browserWithoutHandler, false).primaryMode);
        var searchOnly = capability("第三方应用", false, false, false, false, true);
        assertEquals(INTENT_WEB_SEARCH, OneStepSharePolicy.plan(items, APP, searchOnly, false).primaryMode);
    }

    @Test public void notesAndChatReceivePlainTextWithDifferentLabels() {
        var items = List.of(tray.addClipboardText("摘录", null, 1));
        var notes = capability("便签", true, false, false, false, true);
        var send = OneStepSharePolicy.plan(items, APP, notes, false);
        assertEquals(INTENT_SEND, send.primaryMode);
        assertEquals("保存到 便签", send.actionLabel);
        assertEquals("text/plain", send.mimeType);
        assertEquals(OneStepSharePolicy.SEND, send.intentAction);
        var chat = capability("微信", true, true, false, false, false);
        assertEquals("发送到 微信", OneStepSharePolicy.plan(items, APP, chat, false).actionLabel);
    }

    @Test public void primaryWindowAndExplicitPasteExposeDistinctActions() {
        var items = List.of(tray.addClipboardText("搜索内容", null, 1));
        var both = capability("夸克", true, false, false, false, true);
        var primary = OneStepSharePolicy.plan(items, PRIMARY_WINDOW, both, false);
        assertEquals(INTENT_SEND, primary.primaryMode);
        assertEquals("发送到当前应用", primary.actionLabel);
        var preferPaste = OneStepSharePolicy.plan(items, PRIMARY_WINDOW, both, true);
        assertEquals(CLIPBOARD_PASTE, preferPaste.primaryMode);
        assertEquals("粘贴到输入框", preferPaste.actionLabel);
        assertNull(preferPaste.intentAction);
        assertTrue(preferPaste.focusTargetAfter);
        var unsupported = capability("其他应用", false, false, false, false, false);
        assertEquals(CLIPBOARD_PASTE, OneStepSharePolicy.plan(items, PRIMARY_WINDOW, unsupported, false).primaryMode);
        var targetedPaste = OneStepSharePolicy.plan(items, APP, both, true);
        assertEquals(CLIPBOARD_PASTE, targetedPaste.primaryMode);
        assertEquals("粘贴到 夸克", targetedPaste.actionLabel);
        var explicit = OneStepSharePolicy.plan(items, ACTION_PASTE, null, false);
        assertEquals(CLIPBOARD_PASTE, explicit.primaryMode);
        assertEquals("复制并粘贴", explicit.actionLabel);
    }

    @Test public void capturedImageAndFileUseGrantsForIntentDelivery() {
        var capture = tray.addStashItem(CAPTURE, "摘录", null, "content://workbench.onestep/capture.png",
                "image/png", null, 1);
        var file = tray.addStashItem(FILE, "文件", null, "content://files/document/77", "application/pdf", null, 2);
        var target = capability("微信", true, true, true, true, false);
        var send = OneStepSharePolicy.plan(List.of(capture), APP, target, false);
        assertEquals(INTENT_SEND, send.primaryMode);
        assertEquals("image/*", send.mimeType);
        assertEquals(List.of(capture.contentUri), send.uris);
        assertTrue(send.needsUriGrant);
        assertThrows(UnsupportedOperationException.class, () -> send.uris.clear());
        assertEquals("application/pdf", OneStepSharePolicy.plan(List.of(file), APP, target, false).mimeType);

        var unsupported = capability("浏览器", true, false, false, false, true);
        var paste = OneStepSharePolicy.plan(List.of(capture), APP, unsupported, false);
        assertEquals(CLIPBOARD_PASTE, paste.primaryMode);
        assertEquals(SYSTEM_CHOOSER, paste.fallbackMode);
        assertFalse(paste.needsUriGrant);
    }

    @Test public void multipleImagesUseAllUniqueStreamsOrDowngradeToFirstImage() {
        var first = tray.addClipboardUri("content://media/external/images/1", "image/png", null, 1);
        var second = tray.addClipboardUri("content://media/external/images/2", "image/png", null, 2);
        var items = List.of(first, second, first);
        var all = OneStepSharePolicy.plan(items, APP, capability("微信", true, true, true, false, false), false);
        assertEquals(INTENT_SEND_MULTIPLE, all.primaryMode);
        assertEquals(OneStepSharePolicy.SEND_MULTIPLE, all.intentAction);
        assertEquals(List.of(first.contentUri, second.contentUri), all.uris);
        var single = OneStepSharePolicy.plan(items, APP, capability("聊天", true, true, false, false, false), false);
        assertEquals(INTENT_SEND, single.primaryMode);
        assertEquals(SYSTEM_CHOOSER, single.fallbackMode);
        assertEquals(List.of(first.contentUri), single.uris);
        var chooser = OneStepSharePolicy.plan(items, APP, capability("记录", true, false, false, false, false), false);
        assertEquals(SYSTEM_CHOOSER, chooser.primaryMode);
        assertEquals(all.uris, chooser.uris);
        assertEquals("系统分享", chooser.actionLabel);
        assertFalse(chooser.focusTargetAfter);
        assertTrue(chooser.needsUriGrant);
        assertEquals(all.uris, OneStepSharePolicy.plan(items, ACTION_SYSTEM_SHARE, null, true).uris);
    }

    @Test public void shareActionsAndUriSyntaxUseStrictAllowlists() {
        for (String allowed : List.of(OneStepSharePolicy.SEND, OneStepSharePolicy.SEND_MULTIPLE,
                OneStepSharePolicy.WEB_SEARCH)) assertTrue(OneStepSharePolicy.isAllowedShareAction(allowed));
        assertFalse(OneStepSharePolicy.isAllowedShareAction("android.intent.action.VIEW"));
        assertFalse(OneStepSharePolicy.isAllowedShareAction(OneStepSharePolicy.SEND + " "));
        assertFalse(OneStepSharePolicy.isAllowedShareAction(null));
        assertTrue(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.VIEW, "https://example.com/a", null));
        assertTrue(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.VIEW, "geo:0,0?q=%E5%9B%BD%E8%B4%B8", null));
        assertTrue(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.SEARCH, "天气", null));
        assertTrue(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.PROCESS_TEXT, "hello", null));
        assertFalse(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.VIEW, "file:///etc/hosts", null));
        assertFalse(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.VIEW, "javascript:alert(1)", null));
        assertFalse(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.VIEW, "https://example.com", new String[]{"content://a/b"}));
        assertFalse(OneStepSharePolicy.isAllowedTransferAction(OneStepSharePolicy.SEARCH, "   ", null));
        assertTrue(OneStepSharePolicy.isSafeShareUri("content://media/external/images/media/1"));
        assertTrue(OneStepSharePolicy.isSafeShareUri("content://cn.example.files/document/dir%2Fmy%20file.jpg"));
        for (String invalid : List.of("file:///sdcard/a", "http://example.org/a", "content:/a", "content:///a",
                "content://authority/a b", "content://authority/a\u00a0b", "content://authority/a\nb",
                "content://authority/a%00b", "content://authority/a%0ab", "content://10@authority/a",
                "content://10%40authority/a", "content://authority:123/a", "content://authority/a%zz",
                "content://authority/" + "a".repeat(4096))) {
            assertFalse(invalid, OneStepSharePolicy.isSafeShareUri(invalid));
        }
    }

    @Test public void mimeTypesAreCanonicalAndRejectParametersAndInvalidWildcards() {
        assertEquals("image/png", OneStepSharePolicy.sanitizeMimeType("Image/PNG"));
        assertEquals("image/*", OneStepSharePolicy.sanitizeMimeType("image/*"));
        assertEquals("application/vnd.sample+json", OneStepSharePolicy.sanitizeMimeType("application/vnd.sample+json"));
        assertEquals("*/*", OneStepSharePolicy.sanitizeMimeType(null));
        for (String invalid : List.of("*/*", "*/png", "image/p*g", "image", "image/", " image/png", "image/png\n",
                "text/plain; charset=UTF-8")) assertEquals("*/*", OneStepSharePolicy.sanitizeMimeType(invalid));
    }

    private static OneStepSharePolicy.TargetAppCapability capability(String label, boolean text, boolean image,
                                                                    boolean multiple, boolean file, boolean search) {
        return new OneStepSharePolicy.TargetAppCapability("cn.example.target", label, 0, text, image, multiple, file, search);
    }
}
