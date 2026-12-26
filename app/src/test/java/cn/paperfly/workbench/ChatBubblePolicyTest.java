package cn.paperfly.workbench;

import static org.junit.Assert.*;
import cn.paperfly.workbench.ContentGrabPolicy.RectInt;
import java.util.Arrays;
import org.junit.Test;

public class ChatBubblePolicyTest {
    private static final int WIDTH = 360;
    private final int[] pixels = new int[WIDTH * 420];

    private void fill(int l, int t, int r, int b, int color) {
        for (int y = t; y < b; y++) Arrays.fill(pixels, y * WIDTH + l, y * WIDTH + r, color);
    }

    private RectInt find(int x, int y) {
        return ChatBubblePolicy.find(pixels, WIDTH, 420, x, y, 1f);
    }

    @Test public void rejectsOtherAppsHeadersAvatarsAndVoiceBar() {
        assertFalse(ChatBubblePolicy.eligible("com.tencent.mm.fake", 120, 220, 360, 640, 1));
        assertFalse(ChatBubblePolicy.eligible("com.tencent.mm", 120, 45, 360, 640, 1));
        assertFalse(ChatBubblePolicy.eligible("com.tencent.mm", 35, 110, 360, 640, 1));
        assertFalse(ChatBubblePolicy.eligible("com.tencent.mm", 160, 585, 360, 640, 1));
        assertTrue(ChatBubblePolicy.eligible("com.tencent.mm", 120, 220, 360, 640, 1));
    }

    @Test public void lightIncomingExcludesAvatarAndNeighbors() {
        Arrays.fill(pixels, 0xededed);
        fill(10, 100, 50, 140, 0xabc123);
        fill(62, 100, 244, 143, 0xffffff);
        fill(80, 111, 189, 127, 0);
        fill(62, 154, 259, 206, 0xffffff);
        RectInt r = find(119, 120);
        assertEquals(new RectInt(62, 100, 244, 143), r);
        assertTrue(ChatBubblePolicy.textBackground(pixels, WIDTH, r));
        assertNull(find(40, 120));
        assertNull(find(120, 148));
        assertNull(find(250, 120));
    }

    @Test public void darkOutgoingAndPhoto() {
        Arrays.fill(pixels, 0x111111);
        fill(109, 72, 298, 121, 0x2b2b2b);
        assertEquals(new RectInt(109, 72, 298, 121), find(122, 95));
        fill(120, 150, 298, 210, 0x6acdee);
        fill(120, 210, 298, 270, 0x397e40);
        RectInt image = find(124, 250);
        assertEquals(new RectInt(120, 150, 298, 270), image);
        assertFalse(ChatBubblePolicy.textBackground(pixels, WIDTH, image));
    }

    @Test public void rejectsCroppedBubblesOverlaysAndUncertainBackground() {
        fill(64, 0, 230, 140, 0xffffff);
        assertNull(find(99, 22));
        fill(0, 165, WIDTH, 230, 0xffffff);
        assertNull(find(99, 179));
        fill(60, 266, 242, 319, 0xffffff);
        fill(350, 260, WIDTH, 310, 0x515151);
        assertNull(find(100, 280));
        assertNull(find(50, 500));
    }

    @Test public void ocrCanBeCheckedAgainstTheSameCrop() {
        RectInt r = new RectInt(100, 100, 500, 199);
        ContentGrabPolicy.GrabResult grab = ContentGrabPolicy.fromBubble(r, "详情 https://example.org");
        assertTrue(grab.bubbleCapture);
        assertEquals(ContentGrabPolicy.PrimaryKind.TEXT, grab.primaryKind);
        assertEquals("https://example.org", grab.detectedUrl);
        assertEquals(r, grab.imageBounds);
        assertEquals(ContentGrabPolicy.PrimaryKind.IMAGE, ContentGrabPolicy.fromBubble(r, "").primaryKind);
    }
}
