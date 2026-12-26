package cn.paperfly.workbench;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;

/** Gives fallback IME a host layer. This child has no editor and cannot receive touch. */
final class HostImeLayer implements AutoCloseable {
    private static final int LAYER_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
    private static final long REBIND_TIMEOUT_MS = 1200;
    private final View decor, anchor;
    private final WindowManager manager;
    private boolean closed, attached;
    private final Runnable attach = this::attach;
    private Runnable afterRebind;
    private final Runnable finish = this::finishRebind;

    HostImeLayer(Activity activity) {
        decor = activity.getWindow().getDecorView();
        manager = activity.getWindowManager();
        anchor = new View(activity) {
            @Override public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                if (hasFocus && afterRebind != null) postOnAnimation(finish);
            }
        };
        anchor.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        decor.post(attach);
    }

    private void attach() {
        if (closed || attached || decor.getWindowToken() == null) return;
        // In steady state both flags make this child a layering target only.
        // The actual host remains focusable + ALT_FOCUSABLE_IM for physical navigation.
        // Without an eligible child, fallback IME can stay parented to the hidden home Activity.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                LAYER_FLAGS | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        params.token = decor.getWindowToken();
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle("Workbench IME layer");
        manager.addView(anchor, params);
        attached = true;
    }

    boolean rebinding() { return afterRebind != null; }

    // A fallback IME can keep the old cutout offset, clipping its edge after rotation.
    boolean needsRotationRefresh(int orientation) {
        if (orientation == Configuration.ORIENTATION_UNDEFINED || decor.getWidth() == 0
                || (orientation == Configuration.ORIENTATION_PORTRAIT) == (decor.getHeight() > decor.getWidth()))
            return false;
        WindowInsets insets = decor.getRootWindowInsets();
        return WindowCompat.isImeVisible(insets) && insets.getDisplayCutout() != null;
    }

    // A focused editor can keep its old IME token across a display policy change. Briefly
    // make the existing non-touchable child a non-editor target so Android drops that binding.
    boolean rebind(Runnable restoreFocus) {
        if (closed || !attached || !anchor.isAttachedToWindow() || afterRebind != null) return false;
        afterRebind = restoreFocus;
        setRebinding(true);
        // Some ROMs never deliver window focus. Never leave the child focusable.
        anchor.postDelayed(finish, REBIND_TIMEOUT_MS);
        return true;
    }

    private void setRebinding(boolean rebinding) {
        WindowManager.LayoutParams params = (WindowManager.LayoutParams) anchor.getLayoutParams();
        params.flags = rebinding ? params.flags & ~LAYER_FLAGS : params.flags | LAYER_FLAGS;
        params.softInputMode = rebinding ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                : WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED;
        manager.updateViewLayout(anchor, params);
    }

    void cancelRebind() {
        if (afterRebind == null) return;
        afterRebind = null;
        anchor.removeCallbacks(finish);
        if (anchor.isAttachedToWindow()) setRebinding(false);
    }

    private void finishRebind() {
        Runnable callback = afterRebind;
        if (callback == null) return;
        cancelRebind();
        callback.run();
    }

    @Override public void close() {
        closed = true;
        afterRebind = null;
        anchor.removeCallbacks(finish);
        decor.removeCallbacks(attach);
        if (attached) { manager.removeViewImmediate(anchor); attached = false; }
    }
}
