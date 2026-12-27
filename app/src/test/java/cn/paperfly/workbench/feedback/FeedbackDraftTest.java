package cn.paperfly.workbench.feedback;

import java.net.URL;
import java.net.URLConnection;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class FeedbackDraftTest {
    @Test public void headersOmitVersionsAndDevice() throws Exception {
        URLConnection request=new URLConnection(new URL("https://example.org")){
            @Override public void connect(){}
        };
        FeedbackClient.headers(request,"test");
        assertEquals("OpenWorkbench",request.getRequestProperty("User-Agent"));
        assertEquals(3,request.getRequestProperties().size());
        JSONObject ticket=FeedbackDraft.snapshot(new JSONObject(),"idea","hello","");
        assertEquals("",ticket.getString("device"));
    }

    @Test public void unchangedRetryKeepsOriginalDeviceTextAndNonceAcrossUpgrade() throws Exception {
        JSONObject sent=FeedbackDraft.snapshot(new JSONObject(),"bug","hello","Android 15 · 2.0.2");
        JSONObject restored=new JSONObject(sent.toString());
        String preview=FeedbackDraft.deviceText(restored,"Android 16 · 2.0.3");
        assertEquals("Android 15 · 2.0.2",preview);
        JSONObject retry=FeedbackDraft.snapshot(restored,"bug","hello",preview);
        assertSame(restored,retry);
        assertEquals(sent.getString("nonce"),retry.getString("nonce"));
        assertTrue(FeedbackDraft.matches(restored.toString(),sent));
        assertFalse(FeedbackDraft.matches(FeedbackDraft.snapshot(restored,"bug","hello","").toString(),sent));
    }

    @Test public void staleAcknowledgementNeverClearsAnotherDraft(){
        JSONObject older=FeedbackDraft.snapshot(new JSONObject(),"idea","one","");
        JSONObject newer=FeedbackDraft.snapshot(older,"idea","two","");
        assertFalse(FeedbackDraft.matches(newer.toString(),older));
        assertFalse(FeedbackDraft.matches("unreadable",older));
        assertTrue(FeedbackDraft.matches(newer.toString(),newer));
    }
}
