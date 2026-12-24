package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Regression tests for StageMenu custom-rail and primary-scale slider drag cancellation. */
public final class StageMenuSliderDragTest {

    @Test
    public void relayoutCancellationSuppressesSubsequentUserProgressUntilFreshTouchForBothSliders() {
        StageMenu.SliderDragController customSlider = new StageMenu.SliderDragController();
        StageMenu.SliderDragController scaleSlider = new StageMenu.SliderDragController();
        for (StageMenu.SliderDragController controller : new StageMenu.SliderDragController[]{customSlider, scaleSlider}) {
            controller.onTouchDown();
            controller.onStartTracking();
            assertTrue(controller.isDragging());
            assertEquals(StageMenu.SliderDragController.ProgressAction.PREVIEW,
                    controller.onProgressChanged(false, true));

            // Relayout cancels the active preview while the finger stays down on the SeekBar.
            assertTrue(controller.cancelActiveDrag());
            assertFalse(controller.isDragging());
            assertFalse(controller.cancelActiveDrag());

            // Programmatic sync during relayout is ignored.
            assertEquals(StageMenu.SliderDragController.ProgressAction.IGNORE,
                    controller.onProgressChanged(true, false));

            // Continued finger movement while still touching must NOT preview or commit.
            assertEquals(StageMenu.SliderDragController.ProgressAction.IGNORE,
                    controller.onProgressChanged(false, true));
            assertEquals(StageMenu.SliderDragController.ProgressAction.IGNORE,
                    controller.onProgressChanged(false, true));

            // Lifting the finger ends the cancelled gesture without committing.
            assertFalse(controller.onStopTracking());

            // A fresh touch after lifting works normally and commits on release.
            controller.onTouchDown();
            controller.onStartTracking();
            assertEquals(StageMenu.SliderDragController.ProgressAction.PREVIEW,
                    controller.onProgressChanged(false, true));
            assertTrue(controller.onStopTracking());
        }
    }

    @Test
    public void actionCancelSuppressesSubsequentProgressAndKeyboardStillCommitsWhenIdle() {
        StageMenu.SliderDragController controller = new StageMenu.SliderDragController();
        // Idle keyboard / accessibility adjustment commits directly.
        assertEquals(StageMenu.SliderDragController.ProgressAction.COMMIT,
                controller.onProgressChanged(false, true));

        // Programmatic non-user updates update labels without committing.
        assertEquals(StageMenu.SliderDragController.ProgressAction.UPDATE_LABEL_ONLY,
                controller.onProgressChanged(false, false));

        // ACTION_CANCEL during drag suppresses stray progress and prevents commit on stop.
        controller.onTouchDown();
        controller.onStartTracking();
        controller.onTouchCancel();
        assertEquals(StageMenu.SliderDragController.ProgressAction.IGNORE,
                controller.onProgressChanged(false, true));
        assertFalse(controller.onStopTracking());

        // After cancellation clears on stop, idle keyboard/a11y input works again.
        assertEquals(StageMenu.SliderDragController.ProgressAction.COMMIT,
                controller.onProgressChanged(false, true));
    }

    @Test
    public void freshTouchDownRecoversEvenIfStopTrackingNeverFiredAfterRelayoutCancel() {
        StageMenu.SliderDragController controller = new StageMenu.SliderDragController();
        controller.onTouchDown();
        controller.onStartTracking();
        assertTrue(controller.cancelActiveDrag());
        assertEquals(StageMenu.SliderDragController.ProgressAction.IGNORE,
                controller.onProgressChanged(false, true));

        controller.onTouchDown();
        controller.onStartTracking();
        assertEquals(StageMenu.SliderDragController.ProgressAction.PREVIEW,
                controller.onProgressChanged(false, true));
        assertTrue(controller.onStopTracking());
    }
}
