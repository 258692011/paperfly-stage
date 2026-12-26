package cn.paperfly.workbench;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.DragAndDropPermissions;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import cn.paperfly.workbench.model.TransferPayload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mounts lightweight 2x2 px transparent overlay catchers on active public VirtualDisplays
 * inside the host app process to intercept Android global drag-and-drop sessions cleanly.
 * Catchers remain 2x2 px (preserving in-app internal drag) until expanded on cross-window exit.
 */
final class VirtualDisplayDragCatcher {
    private static final String TAG = "WorkbenchTransfer";

    interface Listener {
        boolean onNativeDragStarted(int displayId, String windowId, String packageName,
                                    String primaryMime, String label);
        void onPayloadCaptured(int displayId, TransferPayload payload, Bitmap preview);
        void onCaptureFailed(int displayId, String reason);
        void onNativeDragEnded(int displayId, boolean hadDrop);
    }

    private static final class Entry {
        final int displayId;
        String windowId;
        String packageName;
        final WindowManager wm;
        final View view;
        final WindowManager.LayoutParams lp;
        boolean expanded;
        boolean droppedInSession;
        int captureGeneration;

        Entry(int displayId, String windowId, String packageName,
              WindowManager wm, View view, WindowManager.LayoutParams lp) {
            this.displayId = displayId;
            this.windowId = windowId;
            this.packageName = packageName;
            this.wm = wm;
            this.view = view;
            this.lp = lp;
        }
    }

    private final Activity hostActivity;
    private final Listener listener;
    private final TransferImport cache;
    private final Map<Integer, Entry> entries = new HashMap<>();
    private boolean destroyed;

    VirtualDisplayDragCatcher(Activity hostActivity, Listener listener, TransferImport cache) {
        this.cache = cache;
        this.hostActivity = hostActivity;
        this.listener = listener;
    }

    static boolean canUseOverlayCatcher(Context context) {
        return context != null && Settings.canDrawOverlays(context);
    }

    /** Synchronizes catchers to match currently active, non-paused live displays. */
    void syncDisplays(Map<Integer, String> displayToWindowId, Map<Integer, String> displayToPackage) {
        if (destroyed) return;
        if (!canUseOverlayCatcher(hostActivity)) {
            detachAll();
            return;
        }
        Set<Integer> stale = new HashSet<>(entries.keySet());
        stale.removeAll(displayToWindowId.keySet());
        for (int displayId : stale) detach(displayId);

        DisplayManager dm = hostActivity.getSystemService(DisplayManager.class);
        if (dm == null) return;
        for (Map.Entry<Integer, String> pair : displayToWindowId.entrySet()) {
            int displayId = pair.getKey();
            String windowId = pair.getValue();
            String pkg = displayToPackage.get(displayId);
            Entry existing = entries.get(displayId);
            if (existing != null) {
                existing.windowId = windowId;
                existing.packageName = pkg;
                continue;
            }
            Display display = dm.getDisplay(displayId);
            if (display == null) continue;
            attach(display, windowId, pkg);
        }
    }

    boolean isAttached(int displayId) {
        return entries.containsKey(displayId);
    }

    /** Use the actual location, including RTL gravity and display insets. */
    boolean capturePoint(int displayId, String windowId, int[] out) {
        Entry entry = entries.get(displayId);
        if (destroyed || entry == null || !entry.windowId.equals(windowId)
                || !entry.view.isShown() || entry.view.getWidth() < 2 || entry.view.getHeight() < 2) return false;
        entry.view.getLocationOnScreen(out);
        out[0] += entry.view.getWidth() / 2;
        out[1] += entry.view.getHeight() / 2;
        return true;
    }

    /** Expands the target display's catcher to full screen to receive a synthetic drop. */
    boolean expandForCapture(int displayId) {
        Entry entry = entries.get(displayId);
        if (entry == null || destroyed) return false;
        if (entry.expanded) return true;
        try {
            entry.lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            entry.lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            entry.wm.updateViewLayout(entry.view, entry.lp);
            entry.expanded = true;
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "expandForCapture failed display=" + displayId + ": " + error.getClass().getSimpleName());
            detach(displayId);
            return false;
        }
    }

    void shrink(int displayId) {
        Entry entry = entries.get(displayId);
        if (entry == null || !entry.expanded) return;
        try {
            entry.lp.width = 2;
            entry.lp.height = 2;
            entry.wm.updateViewLayout(entry.view, entry.lp);
            entry.expanded = false;
        } catch (Throwable error) {
            detach(displayId);
        }
    }

    void shrinkAll() {
        for (Entry entry : new ArrayList<>(entries.values())) {
            entry.captureGeneration++;
            shrink(entry.displayId);
        }
    }

    void detach(int displayId) {
        Entry entry = entries.remove(displayId);
        if (entry == null) return;
        try {
            entry.wm.removeViewImmediate(entry.view);
        } catch (Throwable ignored) {}
    }

    void detachAll() {
        for (int displayId : new ArrayList<>(entries.keySet())) detach(displayId);
    }

    void destroy() {
        destroyed = true;
        detachAll();
    }

    private void attach(Display display, String windowId, String packageName) {
        int displayId = display.getDisplayId();
        try {
            Context displayCtx = hostActivity.createDisplayContext(display);
            int type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            Context winCtx = Build.VERSION.SDK_INT >= 30
                    ? displayCtx.createWindowContext(type, null)
                    : displayCtx;
            WindowManager wm = winCtx.getSystemService(WindowManager.class);
            if (wm == null) return;
            View catcher = new View(winCtx);
            // WMS WindowState.isPotentialDragTarget() skips windows that never drew a frame.
            catcher.setBackgroundColor(0x01000000);
            catcher.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    2, 2, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = 0;
            lp.y = 0;
            lp.setTitle("WorkbenchDragCatcher:" + displayId);
            Entry entry = new Entry(displayId, windowId, packageName, wm, catcher, lp);
            catcher.setOnDragListener((v, event) -> onDrag(entry, event));
            wm.addView(catcher, lp);
            entries.put(displayId, entry);
        } catch (Throwable error) {
            Log.w(TAG, "attach catcher skipped display=" + displayId + ": " + error.getClass().getSimpleName());
        }
    }

    private boolean onDrag(Entry entry, DragEvent event) {
        if (destroyed) return false;
        int action = event.getAction();
        if (action == DragEvent.ACTION_DRAG_STARTED) {
            entry.captureGeneration++;
            entry.droppedInSession = false;
            ClipDescription desc = event.getClipDescription();
            String primaryMime = firstMime(desc);
            String label = desc != null && desc.getLabel() != null ? desc.getLabel().toString() : "";
            if (BuildConfig.DEBUG) Log.i(TAG, "DRAG_STARTED display=" + entry.displayId + " win=" + entry.windowId + " mime=" + primaryMime);
            boolean accepted = listener.onNativeDragStarted(entry.displayId, entry.windowId, entry.packageName, primaryMime, label);
            return accepted;
        }
        if (action == DragEvent.ACTION_DROP) {
            entry.droppedInSession = true;
            if (BuildConfig.DEBUG) Log.i(TAG, "ACTION_DROP display=" + entry.displayId + " x=" + event.getX() + " y=" + event.getY());
            DragAndDropPermissions perms = null;
            try {
                perms = hostActivity.requestDragAndDropPermissions(event);
            } catch (Throwable error) {
                Log.w(TAG, "requestDragAndDropPermissions failed: " + error.getClass().getSimpleName());
            }
            ClipData clip = event.getClipData();
            String primaryMime = firstMime(event.getClipDescription());
            shrink(entry.displayId);
            captureClipAsync(entry, clip, primaryMime, perms);
            return true;
        }
        if (action == DragEvent.ACTION_DRAG_ENDED) {
            shrink(entry.displayId);
            boolean hadDrop = entry.droppedInSession;
            entry.droppedInSession = false;
            if (BuildConfig.DEBUG) Log.i(TAG, "DRAG_ENDED display=" + entry.displayId + " hadDrop=" + hadDrop + " result=" + event.getResult());
            listener.onNativeDragEnded(entry.displayId, hadDrop);
            return true;
        }
        return true;
    }

    private void captureClipAsync(Entry entry, ClipData clip, String primaryMime, DragAndDropPermissions perms) {
        if (clip == null || clip.getItemCount() == 0) {
            if (perms != null) {
                try { perms.release(); } catch (Throwable ignored) {}
            }
            listener.onCaptureFailed(entry.displayId, "拖拽内容为空");
            return;
        }
        final List<Uri> uris = new ArrayList<>();
        StringBuilder textBuilder = new StringBuilder();
        for (int i = 0; i < clip.getItemCount(); i++) {
            ClipData.Item item = clip.getItemAt(i);
            if (item == null) continue;
            if (item.getUri() != null && uris.size() <= TransferPayload.MAX_URIS) {
                uris.add(item.getUri());
            }
            CharSequence seq = item.getText();
            if (seq != null && seq.length() > 0 && textBuilder.length() <= TransferPayload.MAX_TEXT_LENGTH) {
                if (textBuilder.length() > 0) textBuilder.append('\n');
                int room = TransferPayload.MAX_TEXT_LENGTH + 1 - textBuilder.length();
                textBuilder.append(seq, 0, Math.min(room, seq.length()));
            }
        }
        String text = textBuilder.length() == 0 ? null : textBuilder.toString();
        int generation = entry.captureGeneration;
        String srcPkg = entry.packageName;
        String srcWinId = entry.windowId;
        int displayId = entry.displayId;
        cache.capture(uris, primaryMime, text, srcPkg, srcWinId, () -> {
            if (perms != null) {
                try { perms.release(); } catch (RuntimeException ignored) {}
            }
        }, (payload, preview) -> {
            if (!current(entry, generation, srcWinId, srcPkg)) {
                cache.discard(payload.uris);
                return;
            }
            listener.onPayloadCaptured(displayId, payload, preview);
        }, error -> {
            if (current(entry, generation, srcWinId, srcPkg)) listener.onCaptureFailed(displayId, error);
        });
    }

    private boolean current(Entry entry, int generation, String windowId, String pkg) {
        return !destroyed && entries.get(entry.displayId) == entry && generation == entry.captureGeneration
                && windowId.equals(entry.windowId) && pkg.equals(entry.packageName);
    }

    private static String firstMime(ClipDescription desc) {
        if (desc == null || desc.getMimeTypeCount() == 0) return "*/*";
        String first = desc.getMimeType(0);
        return first == null || first.isEmpty() ? "*/*" : first;
    }
}
