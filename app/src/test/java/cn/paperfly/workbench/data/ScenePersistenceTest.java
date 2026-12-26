package cn.paperfly.workbench.data;

import cn.paperfly.workbench.LegacyWorkspaceFixture;
import cn.paperfly.workbench.model.*;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScenePersistenceTest {
    private static final class Disk implements WorkspaceStorage {
        String document;
        int writes;
        boolean fail;
        public String read() { return document; }
        public String legacyComponents() { return "[\"a/.Main\",\"b/.Main\",\"c/.Main\"]"; }
        public void write(String value) throws IOException {
            if (fail) throw new IOException("disk full");
            writes++;
            document = value;
        }
    }

    private static ScenePreset video(WorkspaceDefinition draft) {
        return new ScenePreset("video", "追剧", ScenePreset.Kind.VIDEO, 2, 61,
                Arrays.asList(draft.cards.get(1), draft.cards.get(0)));
    }

    @Test public void migrationPreservesV28ModeAndProtectsUnreadableDocuments() throws Exception {
        Disk disk = new Disk();
        WorkspaceLibrary original = new WorkspaceRepository(disk).load();
        WorkspaceCodec codec = new WorkspaceCodec();
        JSONObject old = LegacyWorkspaceFixture.downgrade(new JSONObject(codec.encode(
                original.withMenuPreferences(MenuPreferences.DEFAULT.withWorkspaceMode(WorkspaceMode.ONE_STEP)))), 28);
        disk.document = old.toString();
        disk.fail = true;
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        assertThrows(IOException.class, repo::load);
        assertEquals(old.toString(), disk.document);
        disk.fail = false;
        WorkspaceLibrary migrated = repo.load();
        assertTrue(migrated.scenes.saved.isEmpty());
        assertEquals(WorkspaceMode.ONE_STEP, migrated.menuPreferences.workspaceMode);
        assertEquals(WorkspaceCodec.SCHEMA_VERSION, new JSONObject(disk.document).getInt("schemaVersion"));
        // A schema 28 document without workspaceMode is a valid historical 1.x schema 28 file;
        // corrupted workspaceMode on v28 or missing workspaceMode on 2.0 (v29+/current) must still be rejected.
        JSONObject badMode28 = new JSONObject(old.toString());
        badMode28.getJSONObject("menuPreferences").put("workspaceMode", "UNKNOWN");
        reject(badMode28);
        JSONObject missingMode29 = LegacyWorkspaceFixture.downgrade(new JSONObject(disk.document), 29);
        missingMode29.getJSONObject("menuPreferences").remove("workspaceMode");
        reject(missingMode29);
        JSONObject missingModeCurrent = new JSONObject(disk.document);
        missingModeCurrent.getJSONObject("menuPreferences").remove("workspaceMode");
        reject(missingModeCurrent);
        reject(new JSONObject(disk.document).put("schemaVersion", WorkspaceCodec.SCHEMA_VERSION + 1));
        JSONObject missing = new JSONObject(disk.document);
        missing.remove("scenes");
        reject(missing);
    }

    private static void reject(JSONObject value) throws Exception {
        Disk disk = new Disk();
        disk.document = value.toString();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        assertThrows(IOException.class, repo::load);
        assertThrows(IOException.class, () -> repo.updateScenes(s -> s.withActive(null)));
        assertEquals(value.toString(), disk.document);
        assertEquals(0, disk.writes);
    }

    @Test public void layoutOnlyBoundAndCombinationAreIndependentAcrossRestart() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition draft = repo.load().current;
        WorkspaceDefinition recipe = repo.saveAs(draft, "组合");
        ScenePreset layout = ScenePreset.template(ScenePreset.Kind.GAME).saveAs("布局", false);
        ScenePreset saved = video(draft).saveAs("看剧", true);
        repo.updateScenes(s -> s.add(layout).add(saved));
        assertSame(draft, repo.load().current);
        WorkspaceLibrary started = repo.applyScene(draft, saved);
        assertEquals(WorkspaceMode.PARALLEL, started.menuPreferences.workspaceMode);
        assertEquals(3, started.current.cards.size());
        assertSame(draft.cards.get(1), started.current.cards.get(0));
        repo.setDesktopGestures(DesktopGestures.THREE);
        repo.setImeWidthCompat("ime", ImeWidthCompatChoice.AUTO);
        WorkspaceLibrary after = new WorkspaceRepository(disk).load();
        assertEquals(61, after.scenes.active.percent);
        assertEquals(saved.id, after.scenes.active.id);
        assertTrue(after.scenes.saved.get(0).cards.isEmpty());
        assertEquals(recipe.cards.get(0).id, after.saved.get(0).cards.get(0).id);
        assertEquals("b/b.Main", after.scenes.saved.get(1).cards.get(0).focusedWindowId);
        repo.activate(recipe.id);
        assertNull(repo.load().scenes.active);
        assertEquals(2, repo.load().scenes.saved.size());
    }

    @Test public void stableSplitAndUnavailableCloneAreNeverFlattenedOrDiscarded() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition initial = repo.load().current;
        AppTarget primary = initial.cards.get(0).apps.get(0);
        AppTarget clone = new AppTarget("a/.Main", 999);
        WorkspaceCard group = new WorkspaceCard("split", Arrays.asList(primary, clone), clone.id, .7f, 2);
        WorkspaceDefinition split = initial.withCards(Arrays.asList(group, initial.cards.get(1)));
        WorkspaceCard missing = WorkspaceCard.single("missing", new AppTarget("offline/.Main"));
        ScenePreset preset = new ScenePreset("game", "游戏", ScenePreset.Kind.GAME, 3, 70,
                Arrays.asList(initial.cards.get(1), initial.cards.get(0), missing)).saveAs("挂机", true);
        repo.updateScenes(s -> s.add(preset));
        WorkspaceLibrary applied = repo.applyScene(split, preset);
        assertSame(group, applied.current.cards.get(1));
        assertSame(group, applied.scenes.active.cards.get(1));
        WorkspaceLibrary after = new WorkspaceRepository(disk).load();
        assertEquals(group.paneWeights, after.current.cards.get(1).paneWeights);
        assertEquals(clone.id, after.current.cards.get(1).focusedWindowId);
        assertEquals("missing", after.scenes.saved.get(0).cards.get(2).id);
        repo.saveCurrent(after.current.withCards(Collections.singletonList(group)));
        assertNull(repo.load().scenes.active);
        assertEquals(3, repo.load().scenes.saved.get(0).cards.size());
    }

    @Test public void rejectedWriteDoesNotPublishActiveStateAndRetryIsAtomic() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceLibrary before = repo.load();
        String document = disk.document;
        disk.fail = true;
        assertThrows(IOException.class, () -> repo.applyScene(before.current, video(before.current)));
        assertSame(before, repo.load());
        assertEquals(document, disk.document);
        disk.fail = false;
        repo.applyScene(before.current, video(before.current));
        assertEquals("video", new WorkspaceRepository(disk).load().scenes.active.id);
    }

    @Test public void cropScopeAndCorruptSceneProtection() throws Exception {
        Disk disk = new Disk();
        WorkspaceRepository repo = new WorkspaceRepository(disk);
        WorkspaceDefinition draft = repo.load().current;
        ScenePreset one = video(draft).saveAs("a", true), two = video(draft).saveAs("b", true);
        repo.updateScenes(s -> s.add(one).add(two));
        SceneLibrary first = repo.applyScene(draft, one).scenes;
        CropRegion box = new CropRegion(.1f,0,.9f,1);
        String key = first.cropKey("a/a.Main",0,1);
        assertNotEquals(key, first.cropKey("a/a.Main",999,1));
        assertNotEquals(key, first.cropKey("a/a.Main",0,2));
        repo.updateScenes(s -> s.crop(key,box));
        SceneLibrary second = repo.applyScene(draft, two).scenes;
        assertNotEquals(key, second.cropKey("a/a.Main",0,1));
        assertEquals(box, new WorkspaceRepository(disk).load().scenes.crops.get(key));
        JSONObject bad = new JSONObject(disk.document);
        bad.getJSONObject("scenes").getJSONObject("crops").put(key,new JSONArray("[0,0,2,1]"));
        reject(bad);
        bad = new JSONObject(disk.document);
        bad.getJSONObject("scenes").getJSONObject("active").getJSONArray("cardIds").put(0,"gone");
        reject(bad);
        bad = new JSONObject(disk.document);
        bad.getJSONObject("scenes").getJSONArray("saved").getJSONObject(1).put("id",one.id);
        reject(bad);
        bad = new JSONObject(disk.document);
        bad.getJSONObject("scenes").getJSONArray("saved").getJSONObject(0).put("percent","70");
        reject(bad);
        repo.updateScenes(s -> s.remove(one.id));
        assertTrue(new WorkspaceRepository(disk).load().scenes.crops.isEmpty());
    }
}
