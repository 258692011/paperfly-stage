package cn.paperfly.workbench.update;

import static cn.paperfly.workbench.update.UpdateSource.*;
import static org.junit.Assert.*;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class DailyReleaseTest {
    private static final String ORIGIN = "https://updates.example.org";
    private static final String VERSION = "2.0.4";
    private static final String HASH = "a".repeat(64);

    private JSONObject release(UpdateSource source) throws Exception {
        JSONObject file = new JSONObject().put("name", filename(VERSION)).put("size", 123)
                .put("browser_download_url", source.downloadUrl(VERSION).toString())
                .put("state", "uploaded").put("digest", "sha256:" + HASH);
        return new JSONObject().put("tag_name", "v" + VERSION).put("id", 123)
                .put("draft", false).put("prerelease", false).put("assets", new JSONArray().put(file))
                .put("body", "notes\nAPK SHA-256\n`" + HASH + "`");
    }

    private JSONObject bundle() throws Exception {
        JSONObject ge = release(GITEE);
        return new JSONObject().put("github", release(GITHUB))
                .put("gitee", new JSONObject().put("release", ge).put("files", ge.getJSONArray("assets")));
    }

    @Test public void oneFixedRequestForBothSourcesAndNoRequestToReportResults() throws Exception {
        List<URI> requests = new ArrayList<>();
        DailyRelease.Mirror mirror = uri -> { requests.add(uri); return bundle().toString(); };
        UpdateSource.Lookup direct = source -> { throw new AssertionError(); };
        UpdateSource.Result result = DailyRelease.check(ORIGIN, "2.0.3", mirror, direct, () -> false);
        assertEquals(List.of(URI.create(ORIGIN + "/v1/latest")), requests);
        assertEquals(AUTO, result.checked);
        assertEquals(GITEE, result.release.source);
        assertEquals(VERSION, result.release.version);
        assertNull(DailyRelease.check(ORIGIN, VERSION, mirror, direct, () -> false).release);
    }

    @Test public void emptyOriginOfflineOrInvalidResponseUsesOriginalBothSources() throws Exception {
        for (String origin : List.of("", ORIGIN)) {
            for (String response : List.of("offline", "<html>", "{}")) {
                List<UpdateSource> calls = new ArrayList<>();
                UpdateSource.Result result = DailyRelease.check(origin, "2.0.3", uri -> {
                    assertFalse(origin.isEmpty());
                    if (response.equals("offline")) throw new IOException();
                    return response;
                }, source -> { calls.add(source); return null; }, () -> false);
                assertEquals(List.of(GITEE, GITHUB), calls);
                assertEquals(AUTO, result.checked);
            }
        }
    }

    @Test public void incompleteOrInvalidSideAloneIsRetriedDirectly() throws Exception {
        for (UpdateSource missing : List.of(GITEE, GITHUB)) {
            JSONObject data = bundle();
            if (missing == GITEE) data.remove("gitee");
            else data.getJSONObject("github").getJSONArray("assets").getJSONObject(0)
                    .put("browser_download_url", "https://other.example.org");
            List<UpdateSource> calls = new ArrayList<>();
            UpdateSource.Result result = DailyRelease.check(ORIGIN, "2.0.3", uri -> data.toString(),
                    source -> { calls.add(source); throw new IOException(); }, () -> false);
            assertEquals(List.of(missing), calls);
            assertNotEquals(missing, result.release.source);
        }
    }

    @Test public void digestConflictFailsClosedAndCancellationDoesNotRetry() throws Exception {
        JSONObject data = bundle();
        data.getJSONObject("github").getJSONArray("assets").getJSONObject(0)
                .put("digest", "sha256:" + "b".repeat(64));
        UpdateSource.Lookup direct = source -> { throw new AssertionError(); };
        assertThrows(IllegalArgumentException.class, () -> DailyRelease.check(ORIGIN, "2.0.3",
                uri -> data.toString(), direct, () -> false));
        assertThrows(IOException.class, () -> DailyRelease.check(ORIGIN, VERSION,
                uri -> { throw new AssertionError(); }, direct, () -> true));
    }
}
