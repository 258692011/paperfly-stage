package cn.paperfly.workbench;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.view.PixelCopy;
import android.view.Surface;
import java.util.function.Consumer;

/** Submit from a worker. A single bounded read of the logical content, including square buffers. */
final class StageFrameCopy {
    private StageFrameCopy() {}

    static void copy(SurfaceTexture source, int width, int height, int maxEdge,
                     Handler main, Consumer<Bitmap> result) {
        Surface surface = null;
        try {
            float scale = Math.min(1f, (float)maxEdge / Math.max(width, height));
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                    Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
            surface = new Surface(source);
            Surface owned = surface;
            PixelCopy.request(surface, new Rect(0, 0, width, height), bitmap, status -> {
                owned.release();
                if (status == PixelCopy.SUCCESS) {
                    bitmap.setHasAlpha(false);
                    result.accept(bitmap);
                } else {
                    bitmap.recycle();
                    result.accept(null);
                }
            }, main);
        } catch (RuntimeException | LinkageError | OutOfMemoryError unavailable) {
            if (surface != null) surface.release();
            main.post(() -> result.accept(null));
        }
    }
}
