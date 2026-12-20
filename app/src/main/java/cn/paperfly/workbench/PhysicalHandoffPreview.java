package cn.paperfly.workbench;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/** One disposable frame from the outgoing virtual display, never from the physical screen. */
final class PhysicalHandoffPreview {
    private static final int MAX_PIXELS = 1024 * 1024;
    private static final int PREPARE_TIMEOUT_MS = 64;
    private final Handler main;
    private volatile Runnable handoff;
    private final Runnable submit = this::submitOnce;

    private ImageView overlay;

    PhysicalHandoffPreview(Handler main) {
        this.main = main;
    }

    boolean attached() { return overlay != null; }

    // Some platform versions perform the copy synchronously. Never run it on the UI
    // thread or hold up the display queue if the producer stops sending buffers.
    void prepare(Executor executor, SurfaceTexture texture, int width, int height,
            FrameLayout parent, View cover, BooleanSupplier current, Runnable handoff) {
        this.handoff = handoff;
        main.postDelayed(submit, PREPARE_TIMEOUT_MS);
        executor.execute(() -> {
            if (this.handoff == null) return; // Timed out while waiting for the executor.
            Surface source = null;
            try {
                double scale = Math.min(1, Math.sqrt(MAX_PIXELS / ((double) width * height)));
                Bitmap image = Bitmap.createBitmap(Math.max(1, (int) (width * scale)),
                        Math.max(1, (int) (height * scale)), Bitmap.Config.ARGB_8888);
                source = new Surface(texture);
                Surface copySource = source;
                // Stable displays use only the upper-left canvas of their square buffer.
                PixelCopy.request(source, new Rect(0, 0, width, height), image, result -> {
                    copySource.release();
                    if (this.handoff == null) return;
                    if (result != PixelCopy.SUCCESS || !parent.isAttachedToWindow() || !current.getAsBoolean()) {
                        submitOnce();
                        return;
                    }
                    image.setHasAlpha(false);
                    overlay = new ImageView(parent.getContext());
                    overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    overlay.setBackgroundColor(0xff27303d);
                    overlay.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    overlay.setImageBitmap(image);
                    parent.addView(overlay, parent.indexOfChild(cover), new FrameLayout.LayoutParams(-1, -1));
                    // Keep the existing mirror below the image. Moving the task before
                    // this frame commits can expose the mirror's empty display for a frame.
                    ViewTreeObserver observer = parent.getViewTreeObserver();
                    if (parent.isHardwareAccelerated() && observer.isAlive()) {
                        observer.registerFrameCommitCallback(submit);
                    } else {
                        parent.postOnAnimation(submit);
                    }
                }, main);
            } catch (RuntimeException | OutOfMemoryError unavailable) {
                if (source != null) source.release();
                main.post(submit);
            }
        });
    }

    private void submitOnce() {
        Runnable action = handoff;
        if (action == null) return;
        handoff = null;
        main.removeCallbacks(submit);
        action.run();
    }

    void clear() {
        if (overlay == null) return;
        if (overlay.getParent() instanceof FrameLayout parent) parent.removeView(overlay);
        overlay.setImageDrawable(null);
        overlay = null;
    }
}
