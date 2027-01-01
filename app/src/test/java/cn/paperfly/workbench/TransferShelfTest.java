package cn.paperfly.workbench;

import cn.paperfly.workbench.model.TransferPayload;
import org.junit.Test;
import java.util.List;

import static org.junit.Assert.*;

public class TransferShelfTest {
    private final TransferShelf shelf = new TransferShelf();
    private static final String OWNER = BuildConfig.APPLICATION_ID;
    private static final String ROOT = "content://" + OWNER + ".transfer/";

    @Test public void absentAndMalformedCacheUrisHaveNoMetadata() {
        for (String uri : new String[]{null, "", "content://" + OWNER + ".transfer", ROOT,
                ROOT + "/file.txt", ROOT + "../file.txt", ROOT + "file.txt?query=1",
                "content://other.provider/file.txt"}) {
            assertNull(TransferFileProvider.storedName(uri));
            assertNull(TransferFileProvider.storedType(uri));
        }
    }

    private boolean deposit(String text, String... streams) {
        List<String> uris = List.of(streams);
        TransferPayload payload = new TransferPayload("test",
                TransferPolicy.classifyKind(uris, "*/*", text), "*/*", text,
                uris, "", "com.source", "source");
        return shelf.deposit(payload, u -> TransferPolicy.mimeForFileName(u),
                u -> u.substring(u.lastIndexOf('/') + 1), shelf.size());
    }

    @Test public void disablingPausesDepositsAndExportsWithoutDiscardingTheBatch() {
        assertTrue(shelf.enabled());
        assertTrue(deposit("caption", ROOT + "photo.jpg"));
        var original = shelf.items();
        shelf.toggle(original.get(0).id);
        shelf.toggle(original.get(1).id);
        shelf.setEnabled(false);
        assertFalse(deposit("new text", ROOT + "other.jpg"));
        assertNull(shelf.export(null));
        assertNull(shelf.export(original.get(0).id));
        assertEquals(2, shelf.size());
        shelf.setEnabled(true);
        assertEquals(original.get(0).id, shelf.items().get(0).id);
        assertEquals(original.get(1).id, shelf.items().get(1).id);
        assertEquals("caption", shelf.export(null).text);
        assertEquals(List.of(ROOT + "photo.jpg"), shelf.export(null).uris);
        assertTrue(deposit("next"));
    }

    @Test public void disabledShelfStillReleasesFilesOnSessionExit() {
        assertTrue(deposit(null, ROOT + "doc.pdf"));
        shelf.setEnabled(false);
        assertEquals(List.of(ROOT + "doc.pdf"), shelf.clear());
        assertEquals(0, shelf.size());
        assertTrue(new TransferShelf().enabled());
    }

    @Test public void onlyTopCenterAcceptsDepositAtAnyDensity() {
        assertTrue(TransferShelf.atEdge(500, 88, 1000, 2));
        assertFalse(TransferShelf.atEdge(500, 89, 1000, 2));
        assertFalse(TransferShelf.atEdge(0, 20, 1000, 2));
        assertFalse(TransferShelf.atEdge(500, -1, 1000, 2));
        assertFalse(TransferShelf.atEdge(0, 0, 0, 2));
    }

    @Test public void captionAndMixedStreamsCanBeSentIndividuallyOrTogether() {
        assertTrue(deposit("  caption  ", ROOT + "photo.jpg", ROOT + "plan.pdf"));
        var rows = shelf.items();
        assertEquals(3, rows.size());
        assertEquals("  caption  ", rows.get(0).text);
        assertEquals("photo.jpg", rows.get(1).title);
        assertTrue(rows.get(1).isVisual());
        assertFalse(rows.get(2).isVisual());
        shelf.toggle(rows.get(2).id);
        shelf.toggle(rows.get(0).id);
        TransferPayload photo = shelf.export(rows.get(1).id);
        assertEquals(TransferPayload.Kind.IMAGE, photo.kind);
        assertEquals("image/jpeg", photo.mimeType);
        assertEquals(TransferPayload.ACTION_SEND, photo.shareAction());
        assertNull(photo.text);
        shelf.toggle(rows.get(1).id);
        TransferPayload all = shelf.export(rows.get(0).id);
        assertEquals("  caption  ", all.text);
        assertEquals(List.of(ROOT + "plan.pdf", ROOT + "photo.jpg"), all.uris);
        assertEquals("*/*", all.mimeType);
        assertEquals(TransferPayload.Kind.FILES, all.kind);
        assertEquals(TransferPayload.ACTION_SEND_MULTIPLE, all.shareAction());
        assertNull(all.sourceWindowId);
        assertEquals(3, shelf.size());
        assertEquals(ROOT + "plan.pdf", shelf.remove(rows.get(2).id));
        assertEquals(2, shelf.selectedCount());
        assertEquals(List.of(ROOT + "photo.jpg"), shelf.clear());
        assertNull(shelf.export(null));
        assertEquals(0, shelf.selectedCount());
        assertTrue(shelf.items().isEmpty());
    }

    @Test public void duplicateDepositsPreserveIdentityAndFullTrayRejectsEntireGroups() {
        assertTrue(deposit("A"));
        String id = shelf.items().get(0).id;
        assertTrue(deposit("A"));
        assertEquals(id, shelf.items().get(0).id);
        for (int i = 1; i < OneStepTrayState.MAX_STASH - 1; i++) assertTrue(deposit("item" + i));
        assertFalse(deposit("too many", ROOT + "new.pdf"));
        assertEquals(OneStepTrayState.MAX_STASH - 1, shelf.size());
        assertEquals("A", shelf.export(id).text);
        assertTrue(deposit("A", ROOT + "new.pdf"));
        assertEquals(OneStepTrayState.MAX_STASH, shelf.size());
        assertFalse(deposit(null, "file:///private"));
        assertFalse(deposit(null, "content://999@media/photos/secret"));
    }

    @Test public void selectionRespectsOrderAndNeverSilentlyTruncatesTextOrAttachments() {
        assertTrue(deposit("a"));
        assertTrue(deposit("b"));
        shelf.toggle(shelf.items().get(1).id);
        shelf.toggle(shelf.items().get(0).id);
        assertEquals("a\nb", shelf.export(null).text);
        assertTrue(deposit("x".repeat(TransferPayload.MAX_TEXT_LENGTH)));
        shelf.toggle(shelf.items().get(0).id);
        shelf.toggle(shelf.items().get(1).id);
        assertThrows(IllegalArgumentException.class, () -> shelf.export(null));
        shelf.clear();
        for (int i = 0; i < 10; i++) assertTrue(deposit(null, ROOT + i + ".jpg"));
        for (var item : shelf.items()) shelf.toggle(item.id);
        assertThrows(IllegalArgumentException.class, () -> shelf.export(null));
        shelf.toggle(shelf.items().get(0).id);
        assertEquals(9, shelf.export(null).uris.size());
    }

    @Test public void noSingleReceiverIsOfferedForMultipleFiles() {
        assertTrue(deposit(null, ROOT + "photo.jpg", ROOT + "drawing.png"));
        for (var item : shelf.items()) shelf.toggle(item.id);
        TransferPayload group = shelf.export(null);
        assertEquals("image/*", group.mimeType);
        var target = new TransferPolicy.DropTarget(1, TransferPolicy.DropTarget.Kind.LIVE_WINDOW, "a",
                "com.receiver", 0, 12, "receiver", 0, 0, 500, 500);
        var single = new TransferPolicy.ResolvedReceiver("com.receiver", "com.receiver.Single", "single", TransferPayload.ACTION_SEND);
        var options = TransferPolicy.buildMenuOptions(group, target, List.of(single));
        assertEquals(1, options.size());
        assertEquals(TransferPolicy.ActionOption.Kind.SYSTEM_CHOOSER, options.get(0).kind);
        var multi = new TransferPolicy.ResolvedReceiver("com.receiver", "com.receiver.Multi", "multi", TransferPayload.ACTION_SEND_MULTIPLE);
        options = TransferPolicy.buildMenuOptions(group, target, List.of(single, multi));
        assertEquals(2, options.size());
        assertEquals(TransferPayload.ACTION_SEND_MULTIPLE, options.get(0).action);
        assertEquals(TransferPolicy.ActionOption.Kind.SYSTEM_CHOOSER, options.get(1).kind);
    }

    @Test public void rejectsOwnFilePathsAndCrossUserAuthoritiesOnImport() {
        assertTrue(TransferPolicy.canImport("content://media/external/p", "media", OWNER));
        assertTrue(TransferPolicy.canImport("content://cn.paperfly.workbench.probe.files/a",
                "cn.paperfly.workbench.probe.files", OWNER));
        assertFalse(TransferPolicy.canImport("file:///data/private", "", OWNER));
        assertFalse(TransferPolicy.canImport("content://10@media/p", "10@media", OWNER));
        assertFalse(TransferPolicy.canImport(ROOT + "p", OWNER + ".transfer", OWNER));
        for (String pkg : List.of("cn.paperfly.workbench", "cn.paperfly.workbench.v2")) {
            for (String suffix : List.of("", ".updates", ".transfer", ".bridge", ".shizuku")) {
                String authority = pkg + suffix;
                assertFalse(TransferPolicy.canImport("content://" + authority + "/a", authority, OWNER));
            }
        }
    }

    @Test public void recipientOnlySeesSafeFileNames() {
        assertEquals("图纸.pdf", TransferPolicy.safeDisplayName("../archive/图纸.pdf"));
        assertEquals("readme.txt", TransferPolicy.safeDisplayName("..\\readme.txt"));
        assertNull(TransferPolicy.safeDisplayName(".."));
        assertNull(TransferPolicy.safeDisplayName("/private/"));
        assertNull(TransferPolicy.safeDisplayName("readme\n.txt"));
        assertNull(TransferPolicy.safeDisplayName("file\u202egpj.exe"));
        assertNull(TransferPolicy.safeDisplayName("x".repeat(256)));
    }
}
