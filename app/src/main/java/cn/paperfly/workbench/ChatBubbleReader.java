package cn.paperfly.workbench;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;

import cn.paperfly.workbench.ContentGrabPolicy.GrabResult;
import cn.paperfly.workbench.ContentGrabPolicy.RectInt;

/** One in-memory sample at a time. The recognizer only sees the isolated bubble, never the chat. */
final class ChatBubbleReader {
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new SynchronousQueue<>(), r -> new Thread(r, "workbench-bubble"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ChatBubbleReader() {}

    static void read(Bitmap sample, int canvasWidth, int top, int x, int y, float density,
                     Runnable onLocated, BiConsumer<GrabResult, Bitmap> done) {
        try {
            WORK.execute(() -> {
                Bitmap crop = null;
                GrabResult result = null;
                try {
                    int w = sample.getWidth(), h = sample.getHeight();
                    float scale = (float) w / canvasWidth;
                    int[] pixels = new int[w * h];
                    sample.getPixels(pixels, 0, w, 0, 0, w, h);
                    RectInt rect = ChatBubblePolicy.find(pixels, w, h, Math.round(x * scale),
                            Math.round((y - top) * scale), density * scale);
                    if (rect != null) {
                        RectInt bounds = new RectInt(Math.round(rect.left / scale), top + Math.round(rect.top / scale),
                                Math.round(rect.right / scale), top + Math.round(rect.bottom / scale));
                        crop = Bitmap.createBitmap(sample, rect.left, rect.top, rect.width(), rect.height());
                        sample.recycle();
                        MAIN.post(onLocated);
                        String text = ChatBubblePolicy.textBackground(pixels, w, rect) ? recognize(crop) : "";
                        result = ContentGrabPolicy.fromBubble(bounds, text);
                    }
                } catch (RuntimeException | LinkageError | OutOfMemoryError ignored) {
                    // No fallback to a larger screen region.
                } finally {
                    if (!sample.isRecycled()) sample.recycle();
                    Bitmap image = crop;
                    GrabResult grab = result;
                    MAIN.post(() -> done.accept(grab, image));
                }
            });
        } catch (RejectedExecutionException busy) {
            sample.recycle();
            done.accept(null, null);
        }
    }

    private static String recognize(Bitmap bubble) {
        try (TextRecognizer reader = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            // ML Kit may continue after a timeout. Give it a separate input so the caller
            // can immediately encode or recycle the crop without racing the recognizer.
            Bitmap input = bubble.copy(Bitmap.Config.ARGB_8888, false);
            if (input == null) return "";
            var task = reader.process(InputImage.fromBitmap(input, 0));
            task.addOnCompleteListener(Runnable::run, ignored -> input.recycle());
            return Tasks.await(task, 3, TimeUnit.SECONDS).getText().trim();
        } catch (TimeoutException timeout) {
            return "";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception | LinkageError unavailable) {
            // A readable image is still useful on devices without a working recognizer.
        }
        return "";
    }
}
