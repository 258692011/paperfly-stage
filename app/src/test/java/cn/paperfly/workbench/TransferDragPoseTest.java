package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.*;

public class TransferDragPoseTest {
    private final TransferDragPose pose = new TransferDragPose();

    @Test public void fitImageKeepsBothOrientationsAndThinImagesNonempty() {
        pose.fitImage(640, 360, 224, 166);
        assertEquals(224, pose.imageWidth);
        assertEquals(126, pose.imageHeight);
        pose.fitImage(300, 600, 222, 166);
        assertEquals(83, pose.imageWidth);
        assertEquals(166, pose.imageHeight);
        pose.fitImage(1, 2000, 222, 166);
        assertEquals(1, pose.imageWidth);
    }

    @Test public void headerKeepsIconsVisibleAndUsesTheRealShelfKey() {
        pose.topInset = 104;
        pose.dockCenterX = 180;
        pose.place(1024, 600, 1, 270, 21, 220, 160, 160, 40, true, 0);
        assertTrue(pose.cardY - 80 >= 104);
        assertTrue(pose.labelFits && pose.labelY - 20 >= 104);
        pose.placeCard(1024, 600, 1, 180, 21, 220, 160, true, 1);
        assertEquals(180, pose.cardX, .01f);
        assertEquals(104, pose.cardY - 80 * .62f, .01f);
    }

    @Test public void wideSceneFlipsLabelAtRightEdge() {
        pose.place(1024, 600, 1, 0, 0, 220, 160, 160, 40, true, 0);
        assertEquals(126, pose.cardX, .01f);
        assertEquals(140, pose.cardY, .01f);
        assertTrue(pose.labelFits && pose.labelX > pose.cardX);
        pose.place(1024, 600, 1, 1024, 600, 220, 160, 160, 40, true, 0);
        assertEquals(898, pose.cardX, .01f);
        assertTrue(pose.labelFits && pose.labelX < pose.cardX);
    }

    @Test public void labelKeepsItsSideUntilItRunsOutOfRoom() {
        pose.enterTarget(1280, 730);
        for (int x : new int[]{730, 860, 985, 639}) {
            pose.place(1280, 720, 1, x, 420, 220, 150, 168, 40, true, 0);
            assertTrue(pose.labelX < pose.cardX);
        }
        pose.place(1280, 720, 1, 125, 420, 220, 150, 168, 40, true, 0);
        assertTrue(pose.labelX > pose.cardX);
    }

    @Test public void movingOnlyCardPreservesTargetSideAndRespectsShelfAndEdges() {
        pose.enterTarget(1280, 730);
        pose.placeCard(1280, 720, 1, 5, 8, 220, 150, true, 0);
        assertEquals(126, pose.cardX, .01f);
        assertEquals(135, pose.cardY, .01f);
        pose.place(1280, 720, 1, 640, 420, 220, 150, 168, 40, true, 0);
        assertTrue(pose.labelX < pose.cardX);
        pose.placeCard(1280, 720, 1, 610, 15, 220, 150, true, 1);
        assertEquals(640, pose.cardX, .01f);
        assertEquals(106.5f, pose.cardY, .01f);
        pose.placeCard(360, 740, 1, 360, 0, 190, 128, false, 0);
        assertEquals(249, pose.cardX, .01f);
        assertEquals(80, pose.cardY, .01f);
    }

    @Test public void narrowSceneKeepsHintClearOfPhotoFingerAndShelf() {
        for (int y = 0; y <= 740; y += 10) {
            pose.place(360, 740, 1, 180, y, 190, 128, 160, 40, true, 0);
            assertTrue(pose.labelFits);
            assertTrue(Math.abs(pose.labelY - pose.cardY) >= 64 + 20 + 16);
            assertTrue(Math.abs(pose.labelY - y) >= 36 + 20);
            assertTrue(pose.labelY - 20 >= 60 && pose.labelY + 20 <= 732);
        }
        pose.place(320, 208, 1, 160, 170, 180, 95, 160, 40, true, 0);
        assertFalse(pose.labelFits);
    }

    @Test public void shelfSharesTheHitAreaButOnlyAttractsThePreview() {
        for (int width : new int[] {360, 1280}) {
            float left = width / 2f - TransferShelf.halfWidth(width, 2);
            assertTrue(TransferShelf.atEdge(left, 88, width, 2));
            assertFalse(TransferShelf.atEdge(left - 1, 88, width, 2));
            assertFalse(TransferShelf.atEdge(left, 89, width, 2));
        }
        pose.place(1280, 720, 2, 510, 40, 300, 180, 200, 80, true, .5f);
        assertEquals(575, pose.cardX, .01f);
        pose.place(1280, 720, 2, 510, 40, 300, 180, 200, 80, true, 1);
        assertEquals(640, pose.cardX, .01f);
        assertEquals(120, pose.cardY - 90 * .62f, .01f);
    }
}
