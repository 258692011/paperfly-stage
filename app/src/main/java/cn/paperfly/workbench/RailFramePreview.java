package cn.paperfly.workbench;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** One in-memory frame, captured before hiding a task can clear its real display buffer. */
final class RailFramePreview extends View {
    private static final int MAX_BUFFER_EDGE = 512;

    static boolean stationary(long frameNs, long nowNs) {
        return frameNs > 0 && nowNs - frameNs >= 70_000_000L;
    }

    interface PixelSampler {
        int pixelAt(int x, int y);
    }

    private final Bitmap image;
    private final Rect source;
    private final int contentWidth, contentHeight;
    private final RectF destination = new RectF();
    private final Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    static boolean hasReadablePixels(int right, int bottom, PixelSampler sampler) {
        if (right <= 0 || bottom <= 0 || sampler == null) return false;
        int cols = Math.min(5, right);
        int rows = Math.min(5, bottom);
        for (int row = 0; row < rows; row++) {
            int y = Math.min(bottom - 1, (int) (((row + 0.5f) * bottom) / rows));
            for (int col = 0; col < cols; col++) {
                int x = Math.min(right - 1, (int) (((col + 0.5f) * right) / cols));
                if (sampler.pixelAt(x, y) != 0) return true;
            }
        }
        return false;
    }

    static RailFramePreview capture(TextureView texture, int canvasWidth, int canvasHeight) {
        int width = texture.getWidth(), height = texture.getHeight();
        if (!texture.isAvailable() || width <= 0 || height <= 0) return null;

        float scale = Math.min(1f, (float) MAX_BUFFER_EDGE / Math.max(width, height));
        Bitmap image;
        try {
            image = texture.getBitmap(Math.max(1, Math.round(width * scale)),
                    Math.max(1, Math.round(height * scale)));
        } catch (IllegalStateException unavailable) {
            return null;
        }
        return fromBitmap(texture, image, canvasWidth, canvasHeight);
    }

    /** Called on the UI thread while TextureView still owns the checked SurfaceTexture. */
    static PreviewCopy<Surface, Bitmap> prepare(SurfaceTexture texture, int width, int height,
            Handler main, Executor worker, Consumer<Bitmap> deliver) {
        try {
            PreviewCopy<Surface, Bitmap> copy = new PreviewCopy<>() {
                @Override Bitmap allocate() {
                    float scale = Math.min(1f, (float) MAX_BUFFER_EDGE / Math.max(width, height));
                    return Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                            Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
                }
                @Override void request(Surface source, Bitmap image, Consumer<Boolean> complete) {
                    PixelCopy.request(source, image, result -> complete.accept(result == PixelCopy.SUCCESS), main);
                }
                @Override void release(Surface source) { source.release(); }
                @Override void recycle(Bitmap image) { image.recycle(); }
                @Override void deliver(Bitmap image) { deliver.accept(image); }
            };
            copy.submit(worker, new Surface(texture));
            return copy;
        } catch (RuntimeException | OutOfMemoryError unavailable) {
            return null;
        }
    }

    /**
     * Lightweight asynchronous 16x16 GPU readback used only when a woken window produced zero
     * post-wake frame callbacks after soft grace, distinguishing a healthy static app whose
     * texture retained its image from a cleared/blank VirtualDisplay buffer.
     */
    static PreviewCopy<Surface, Bitmap> probeReadable(SurfaceTexture texture,
            Handler main, Executor worker, Consumer<Boolean> deliver) {
        if (texture == null || main == null || worker == null || deliver == null) return null;
        try {
            PreviewCopy<Surface, Bitmap> copy = new PreviewCopy<>() {
                @Override Bitmap allocate() {
                    return Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
                }
                @Override void request(Surface source, Bitmap image, Consumer<Boolean> complete) {
                    PixelCopy.request(source, image, result -> complete.accept(result == PixelCopy.SUCCESS), main);
                }
                @Override void release(Surface source) { source.release(); }
                @Override void recycle(Bitmap image) { image.recycle(); }
                @Override void deliver(Bitmap image) {
                    boolean readable = false;
                    try {
                        readable = hasReadablePixels(image.getWidth(), image.getHeight(), image::getPixel);
                    } finally {
                        image.recycle();
                    }
                    deliver.accept(readable);
                }
            };
            copy.submit(worker, new Surface(texture));
            return copy;
        } catch (RuntimeException | OutOfMemoryError unavailable) {
            return null;
        }
    }

    static RailFramePreview fromBitmap(TextureView texture, Bitmap image, int canvasWidth, int canvasHeight) {
        if (image == null) return null;
        int width = texture.getWidth(), height = texture.getHeight();
        if (width <= 0 || height <= 0) {
            image.recycle();
            return null;
        }
        // Stable canvases use the upper-left part of a square TextureView.
        int contentWidth = Math.min(width, canvasWidth);
        int contentHeight = Math.min(height, canvasHeight);
        int right = Math.max(1, Math.round((float) image.getWidth() * contentWidth / width));
        int bottom = Math.max(1, Math.round((float) image.getHeight() * contentHeight / height));
        if (!hasReadablePixels(right, bottom, image::getPixel)) {
            // TextureView can return the unchanged transparent bitmap on a failed readback.
            image.recycle();
            return null;
        }
        // Video SurfaceView / RGBX readbacks can leave zero alpha in the video rect while
        // TextureView itself is opaque; render the captured bitmap opaquely to match.
        image.setHasAlpha(false);
        return new RailFramePreview(texture, image, new Rect(0, 0, right, bottom),
                contentWidth, contentHeight);
    }

    private RailFramePreview(TextureView texture, Bitmap image, Rect source,
            int contentWidth, int contentHeight) {
        super(texture.getContext());
        this.image = image;
        this.source = source;
        this.contentWidth = contentWidth;
        this.contentHeight = contentHeight;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        float scale = Math.min((float) getWidth() / contentWidth, (float) getHeight() / contentHeight);
        float left = (getWidth() - contentWidth * scale) / 2f;
        float top = (getHeight() - contentHeight * scale) / 2f;
        destination.set(left, top, getWidth() - left, getHeight() - top);
        canvas.drawBitmap(image, source, destination, imagePaint);
    }
}
