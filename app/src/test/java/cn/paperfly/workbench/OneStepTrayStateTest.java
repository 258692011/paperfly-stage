package cn.paperfly.workbench;

import static cn.paperfly.workbench.OneStepTrayState.ItemKind.CAPTURE;
import static cn.paperfly.workbench.OneStepTrayState.ItemKind.FILE;
import static cn.paperfly.workbench.OneStepTrayState.ItemKind.IMAGE;
import static cn.paperfly.workbench.OneStepTrayState.ItemKind.LINK;
import static cn.paperfly.workbench.OneStepTrayState.ItemKind.TEXT;
import static cn.paperfly.workbench.OneStepTrayState.Tab.CLIPBOARD;
import static cn.paperfly.workbench.OneStepTrayState.Tab.IMAGES;
import static cn.paperfly.workbench.OneStepTrayState.Tab.STASH;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class OneStepTrayStateTest {
    private final OneStepTrayState tray = new OneStepTrayState();

    @Test public void clipboardTrimsRejectsEmptyAndClassifiesLinks() {
        assertEquals(CLIPBOARD, tray.activeTab());
        tray.setActiveTab(IMAGES);
        assertEquals(IMAGES, tray.activeTab());
        assertNull(tray.addClipboardText(null, "剪贴板", 1));
        assertNull(tray.addClipboardText(" \t\n", "剪贴板", 2));
        var plain = tray.addClipboardText("  摘录  ", "剪贴板", 3);
        assertEquals(TEXT, plain.kind);
        assertEquals("摘录", plain.text);
        assertTrue(plain.hasText());
        assertFalse(plain.hasUri());
        assertEquals(LINK, tray.addClipboardText("HTTPS://example.org", "网页", 4).kind);
        assertEquals(List.of("HTTPS://example.org", "摘录"),
                tray.itemsForTab(CLIPBOARD).stream().map(item -> item.text).toList());
    }

    @Test public void duplicateClipboardItemsMoveToFrontWithSameIdAndPin() {
        var first = tray.addClipboardText("文本", "旧来源", 1);
        assertTrue(tray.togglePin(first.id));
        var other = tray.addClipboardText("另一段", "来源", 2);
        var duplicate = tray.addClipboardText(" 文本 ", "新来源", 3);
        assertEquals(first.id, duplicate.id);
        assertTrue(duplicate.pinned);
        assertFalse(first.pinned);
        assertEquals("新来源", duplicate.sourceLabel);
        assertEquals(3, duplicate.timestampMs);
        assertEquals(List.of(duplicate, other), tray.itemsForTab(CLIPBOARD));
        assertEquals(List.of(duplicate), tray.itemsForTab(STASH));

        String uri = "content://media/external/images/1";
        var picture = tray.addClipboardUri(uri, "image/png", "图片", 4);
        assertTrue(picture.isVisual());
        assertTrue(tray.togglePin(picture.id));
        var updated = tray.addClipboardUri(uri, "image/*", "新图片名", 5);
        assertEquals(picture.id, updated.id);
        assertEquals("新图片名", updated.title);
        assertTrue(updated.pinned);
        assertEquals(IMAGE, updated.kind);
        assertEquals(FILE, tray.addClipboardUri("content://files/1", "application/pdf", null, 6).kind);
        assertNull(tray.addClipboardUri(" ", "image/png", null, 7));
    }

    @Test public void clipboardEvictsOldUnpinnedAndKeepsAnAllPinnedHistory() {
        var pinned = tray.addClipboardText("置顶", null, 0);
        tray.togglePin(pinned.id);
        var oldestUnpinned = tray.addClipboardText("最旧未置顶", null, 1);
        for (int i = 2; i <= OneStepTrayState.MAX_CLIPBOARD; i++) {
            tray.addClipboardText("内容 " + i, null, i);
        }
        assertEquals(OneStepTrayState.MAX_CLIPBOARD, tray.countForTab(CLIPBOARD));
        assertNotNull(tray.findById(pinned.id));
        assertNull(tray.findById(oldestUnpinned.id));
        for (var item : tray.itemsForTab(CLIPBOARD)) {
            if (!item.pinned) assertTrue(tray.togglePin(item.id));
        }
        assertNull(tray.addClipboardText("无空位", null, 30));
        assertEquals(0, tray.clearUnpinnedClipboard());
        assertTrue(tray.togglePin(pinned.id));
        assertEquals(1, tray.clearUnpinnedClipboard());
        assertEquals(OneStepTrayState.MAX_CLIPBOARD - 1, tray.countForTab(CLIPBOARD));
    }

    @Test public void stashMergesPinsAndDeduplicatesByPayloadInTimestampOrder() {
        var clip = tray.addClipboardText("重复", "来源", 2);
        tray.togglePin(clip.id);
        var newest = tray.addClipboardText("另一条置顶", null, 7);
        tray.togglePin(newest.id);
        var saved = tray.addStashItem(TEXT, "中转", "重复", null, "text/plain", "摘录", 3);
        var capture = tray.addStashItem(CAPTURE, "摘取", null,
                "content://workbench.onestep/a.png", "image/png", null, 4);
        assertTrue(capture.isVisual());
        assertEquals(List.of(tray.findById(newest.id), capture, saved), tray.itemsForTab(STASH));
        assertEquals(3, tray.countForTab(STASH));
        assertTrue(tray.togglePin(newest.id));
        assertEquals(List.of(capture, saved), tray.itemsForTab(STASH));
        assertTrue(tray.removeItem(saved.id));
        assertEquals(clip.id, tray.itemsForTab(STASH).get(1).id);
        assertFalse(tray.removeItem(saved.id));
        assertFalse(tray.togglePin("unknown"));
    }

    @Test public void stashPreservesPinnedItemsAndUpdatesDuplicatesAtCapacity() {
        var pin = tray.addStashItem(TEXT, "置顶", "内容", null, "text/plain", null, 0);
        tray.togglePin(pin.id);
        var oldest = tray.addStashItem(TEXT, "未置顶", "最旧", null, "text/plain", null, 1);
        for (int i = 2; i <= OneStepTrayState.MAX_STASH; i++) {
            tray.addStashItem(TEXT, "未置顶", "暂存 " + i, null, "text/plain", null, i);
        }
        assertNull(tray.findById(oldest.id));
        var duplicate = tray.addStashItem(TEXT, "更新", "内容", null, "text/plain", null, 100);
        assertTrue(duplicate.pinned);
        assertEquals(pin.id, duplicate.id);
        assertEquals(duplicate, tray.itemsForTab(STASH).get(0));
        assertEquals(OneStepTrayState.MAX_STASH, tray.countForTab(STASH));
    }

    @Test public void imagesHaveStableSortedSelectionAndImmutableSnapshots() {
        var old = image(1);
        var middle = image(3);
        var newest = image(5);
        tray.replaceRecentImages(List.of(old, newest, middle));
        assertFalse(tray.toggleImageSelection("unknown"));
        assertTrue(tray.toggleImageSelection(old.id));
        assertTrue(tray.toggleImageSelection(newest.id));
        Set<String> selection = tray.selectedImageIds();
        assertEquals(Set.of(old.id, newest.id), selection);
        assertEquals(List.of(newest, old), tray.selectedOrSingle(old));
        assertEquals(List.of(middle), tray.selectedOrSingle(middle));
        assertThrows(UnsupportedOperationException.class, () -> selection.clear());
        assertThrows(UnsupportedOperationException.class, () -> tray.itemsForTab(IMAGES).clear());
        assertTrue(tray.removeItem(newest.id));
        assertEquals(Set.of(old.id), tray.selectedImageIds());
        assertEquals(Set.of(old.id, newest.id), selection);

        var replacement = new ArrayList<OneStepTrayState.TrayItem>();
        for (int i = 1; i <= 40; i++) replacement.add(image(i));
        tray.replaceRecentImages(replacement);
        assertEquals(OneStepTrayState.MAX_IMAGES, tray.countForTab(IMAGES));
        assertEquals("image-40", tray.itemsForTab(IMAGES).get(0).id);
        assertTrue(tray.selectedImageIds().isEmpty());
        assertTrue(tray.toggleImageSelection("image-40"));
        assertTrue(tray.toggleImageSelection("image-40"));
        assertTrue(tray.selectedImageIds().isEmpty());
        tray.toggleImageSelection("image-9");
        tray.clearImageSelection();
        assertTrue(tray.selectedImageIds().isEmpty());
    }

    private static OneStepTrayState.TrayItem image(int index) {
        return new OneStepTrayState.TrayItem("image-" + index, IMAGE, "图片", null,
                "content://media/external/images/" + index, "image/png", index, false, "图库");
    }
}
