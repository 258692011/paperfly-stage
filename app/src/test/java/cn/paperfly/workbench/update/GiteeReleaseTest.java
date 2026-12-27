package cn.paperfly.workbench.update;

import static org.junit.Assert.*;

import java.net.URI;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class GiteeReleaseTest {
    private static final String VERSION="2.0.3";
    private static final String NAME="OpenWorkbench-2.0.3-public-debug.apk";
    private static final String BASE="https://gitee.com/judydragon/paperfly-stage";
    private static final String URL=BASE+"/releases/download/v2.0.3/"+NAME;
    private static final String HASH="a".repeat(64);
    private static final String BODY="更新说明\r\n\r\nAPK SHA-256  \r\n`"+HASH+"`\r\n";

    private JSONObject asset() throws Exception {
        return new JSONObject().put("name",NAME).put("browser_download_url",URL);
    }
    private JSONObject release() throws Exception {
        return new JSONObject().put("tag_name","v"+VERSION).put("id",42).put("prerelease",false)
                .put("assets",new JSONArray().put(asset())).put("body",BODY);
    }
    private UpdateRelease parse(JSONObject metadata, JSONArray files) throws Exception {
        return GiteeRelease.parse(metadata.toString(),"1.4.19",url->{
            assertEquals("https://gitee.com/api/v5/repos/judydragon/paperfly-stage/releases/42/attach_files",url.toString());
            return files.toString();
        });
    }

    @Test public void usesAttachmentSizeAndStripsMirrorDigest() throws Exception {
        UpdateRelease selected=parse(release(),new JSONArray().put(asset().put("size",14641450)));
        assertEquals(UpdateSource.GITEE,selected.source);
        assertEquals(HASH,selected.sha256);
        assertEquals("更新说明",selected.notes);
        assertEquals(14641450,selected.size);
        assertEquals(URL,selected.url.toString());
        assertTrue(selected.matchesArchive("2.0.3",145,144));
        assertFalse(selected.matchesArchive("2.0.3",145,145));
    }

    @Test public void skipsAttachmentLookupForCurrentAndOlder() throws Exception {
        for(String installed:new String[]{VERSION,"2.0.10"}){
            assertNull(GiteeRelease.parse(release().toString(),installed,url->{throw new AssertionError();}));
        }
    }

    @Test public void rejectsIncompleteReleasesBeforeMakingFurtherRequests() throws Exception {
        for(Object[] bad:new Object[][]{{"tag_name","v2.0.3-rc1"},{"tag_name","v2.0.03"},{"prerelease",true},
                {"draft",true},{"id","/other"},{"body","notes "+HASH},{"body",BODY+"extra"},
                {"body",BODY.replace(HASH,"bad")},{"assets",new JSONArray().put(asset()).put(asset())},
                {"assets",new JSONArray().put(asset().put("browser_download_url",URL+"?extra"))}}){
            String json=release().put((String)bad[0],bad[1]).toString();
            assertThrows(Exception.class,()->GiteeRelease.parse(json,"1.4.19",url->{throw new AssertionError();}));
        }
    }

    @Test public void requiresUniqueMatchingAttachmentAndBoundedSize() throws Exception {
        for(JSONArray files:new JSONArray[]{new JSONArray(),new JSONArray().put(asset()),
                new JSONArray().put(asset().put("size",1)).put(asset()),
                new JSONArray().put(asset().put("size",1).put("browser_download_url",URL.replace("judydragon","other"))),
                new JSONArray().put(asset().put("size",UpdateRelease.MAX_APK_BYTES+1))}){
            assertThrows(Exception.class,()->parse(release(),files));
        }
    }

    @Test public void limitsBothGiteeDownloadHops() {
        String first=BASE+"/attach_files/123/download/"+NAME;
        String cdn="https://foruda.gitee.com/attach_file/456/openworkbench-2.0.3-public-debug.apk?signature=example";
        assertEquals(URI.create(first),GiteeRelease.downloadRedirect(first,VERSION,0));
        assertEquals(URI.create(cdn),GiteeRelease.downloadRedirect(cdn,VERSION,1));
        assertThrows(IllegalArgumentException.class,()->GiteeRelease.downloadRedirect(first,VERSION,1));
        assertThrows(IllegalArgumentException.class,()->GiteeRelease.downloadRedirect(cdn,VERSION,2));
        for(String invalid:new String[]{null,first+"?x",first.replace("judydragon","unknown"),
                cdn.replace("https:", "http:"),cdn.replace(".com/",".com.evil.test/"),cdn.replace(".com/",".com:8080/"),
                cdn.replace("://","://someone@"),cdn+"#x",cdn.replace("/456/","/../"),cdn.replace("/456/","/%2e%2e/"),
                cdn.replace("2.0.3","2.0.4"),cdn.replace("foruda","other")}){
            assertThrows(IllegalArgumentException.class,()->GiteeRelease.downloadRedirect(invalid,VERSION,0));
        }
    }
}
