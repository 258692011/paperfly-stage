package cn.paperfly.workbench;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Manages an optional low-latency SurfaceControl mirror layer hosted in a zero-buffer SurfaceView
 * child of an AppWindow. The AppWindow's TextureView stays attached underneath as the continuous
 * VirtualDisplay consumer and seamless fallback during window motion, drags, and 3D rail pose.
 */
final class LiveDisplayMirror {
    interface Fetcher {
        void fetch(int displayId, float localCornerRadiusPx, int generation);
    }

    private final FrameLayout host;
    private final SurfaceView surfaceView;
    private final Rect cropRect = new Rect();
    private SurfaceControl mirrorControl;
    private int mirroredDisplayId = -1;
    private float mirroredCornerRadiusPx = -1f;
    private int cropWidth;
    private int cropHeight;
    private boolean active;
    private boolean hostSurfaceReady;
    private boolean attachedToHost;
    private int appliedCropWidth;
    private int appliedCropHeight;
    private int requestGeneration;
    private int inFlightGeneration = -1;
    private int inFlightDisplayId = -1;
    private float inFlightCornerRadiusPx = -1f;
    private Runnable onAttached;

    LiveDisplayMirror(Context context, FrameLayout host) {
        this.host = host;
        this.surfaceView = new SurfaceView(context);
        // Keep the transparent region in the host draw instead of announcing a fully
        // transparent rectangle to the compositor before the mirror is attached.
        this.surfaceView.setWillNotDraw(false);
        this.surfaceView.setClickable(false);
        this.surfaceView.setFocusable(false);
        this.surfaceView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // Disable SurfaceView's opaque black backing ColorLayer so rounded MirrorLayer corners
        // blend cleanly against translucent system wallpaper backdrops.
        this.surfaceView.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        this.surfaceView.setVisibility(View.GONE);
        this.surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) {
                hostSurfaceReady = true;
                attachedToHost = false;
                if (active) {
                    applyMirrorTransaction(true);
                }
            }

            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                hostSurfaceReady = true;
                if (active) {
                    applyMirrorTransaction(true);
                }
            }

            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                hostSurfaceReady = false;
                attachedToHost = false;
                // SurfaceView removes its own SurfaceControl with the next host draw.
                // Keep the mirror parented until then: a separate hide/reparent here
                // would expose the old transparent hole before TextureView draws.
                appliedCropWidth = 0;
                appliedCropHeight = 0;
            }
        });
        int insertIndex = Math.min(1, host.getChildCount());
        host.addView(this.surfaceView, insertIndex,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    boolean isActive() {
        return active && attachedToHost;
    }

    boolean isAttachedTo(int displayId, int width, int height) {
        return isActive() && displayId == mirroredDisplayId
                && width == appliedCropWidth && height == appliedCropHeight;
    }

    boolean isPendingAttachment() {
        return active && !attachedToHost;
    }

    void setOnAttached(Runnable callback) {
        this.onAttached = callback;
    }

    boolean isEngaged() {
        return active || surfaceView.getVisibility() == View.VISIBLE;
    }

    boolean isCurrentRequest(int generation) {
        return generation == requestGeneration;
    }

    void sync(boolean eligible, int displayId, int width, int height, float localCornerRadiusPx, Fetcher fetcher) {
        if (!eligible || displayId <= 0 || width <= 0 || height <= 0) {
            if (displayId <= 0 || (mirroredDisplayId > 0 && mirroredDisplayId != displayId)) {
                releaseControl();
            } else {
                deactivate();
            }
            return;
        }
        if (mirroredDisplayId > 0 && mirroredDisplayId != displayId) {
            releaseControl();
        }
        cropWidth = width;
        cropHeight = height;
        boolean hasValidControl = mirrorControl != null && mirrorControl.isValid();
        boolean needsFetch = LiveMirrorPolicy.needsMirrorFetch(
                mirroredDisplayId, displayId, mirroredCornerRadiusPx, localCornerRadiusPx, hasValidControl);
        if (needsFetch) {
            // While waiting for an initial mirror or a corner-radius update, keep TextureView visible
            // so corners and framing never flash before the updated MirrorLayer is ready.
            deactivate();
            boolean sameInFlight = inFlightGeneration == requestGeneration
                    && inFlightDisplayId == displayId
                    && !LiveMirrorPolicy.cornerRadiusChanged(inFlightCornerRadiusPx, localCornerRadiusPx);
            if (!sameInFlight && fetcher != null) {
                int gen = ++requestGeneration;
                inFlightGeneration = gen;
                inFlightDisplayId = displayId;
                inFlightCornerRadiusPx = localCornerRadiusPx;
                fetcher.fetch(displayId, localCornerRadiusPx, gen);
            }
            return;
        }
        activate();
    }

    void onMirrorFetched(int generation, int displayId, float localCornerRadiusPx,
            SurfaceControl control, boolean stillEligible, int width, int height, float currentLocalRadiusPx) {
        if (generation == inFlightGeneration) {
            inFlightGeneration = -1;
            inFlightDisplayId = -1;
            inFlightCornerRadiusPx = -1f;
        }
        if (control == null || !control.isValid()) {
            if (control != null) control.release();
            return;
        }
        if (generation != requestGeneration
                || !stillEligible
                || displayId <= 0
                || LiveMirrorPolicy.cornerRadiusChanged(localCornerRadiusPx, currentLocalRadiusPx)) {
            control.release();
            return;
        }
        SurfaceControl previous = mirrorControl;
        boolean wasAttached = attachedToHost;
        mirrorControl = control;
        mirroredDisplayId = displayId;
        mirroredCornerRadiusPx = localCornerRadiusPx;
        cropWidth = width;
        cropHeight = height;
        attachedToHost = false;
        activate();
        if (previous != null) {
            if (wasAttached) {
                detachSpecificControl(previous);
            }
            previous.release();
        }
    }

    void deactivate() {
        if (!active && surfaceView.getVisibility() == View.GONE) return;
        active = false;
        if (surfaceView.getVisibility() != View.GONE) {
            surfaceView.setVisibility(View.GONE);
        }
    }

    void releaseControl() {
        requestGeneration++;
        inFlightGeneration = -1;
        inFlightDisplayId = -1;
        inFlightCornerRadiusPx = -1f;
        active = false;
        attachedToHost = false;
        appliedCropWidth = 0;
        appliedCropHeight = 0;
        if (surfaceView.getVisibility() != View.GONE) {
            surfaceView.setVisibility(View.GONE);
        }
        if (mirrorControl != null) {
            detachSpecificControl(mirrorControl);
            mirrorControl.release();
            mirrorControl = null;
        }
        mirroredDisplayId = -1;
        mirroredCornerRadiusPx = -1f;
    }

    void destroy() {
        releaseControl();
        if (surfaceView.getParent() == host) {
            host.removeView(surfaceView);
        }
    }

    private void activate() {
        if (mirrorControl == null || !mirrorControl.isValid()) {
            deactivate();
            return;
        }
        active = true;
        if (surfaceView.getVisibility() != View.VISIBLE) {
            surfaceView.setVisibility(View.VISIBLE);
        }
        if (hostSurfaceReady) {
            applyMirrorTransaction(false);
        }
    }

    private void applyMirrorTransaction(boolean force) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (!active || !hostSurfaceReady || mirrorControl == null || !mirrorControl.isValid()) return;
        SurfaceControl hostSc = surfaceView.getSurfaceControl();
        if (hostSc == null || !hostSc.isValid()) return;
        if (!force && attachedToHost && appliedCropWidth == cropWidth && appliedCropHeight == cropHeight) {
            return;
        }
        cropRect.set(0, 0, cropWidth, cropHeight);
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.reparent(mirrorControl, hostSc);
            tx.setPosition(mirrorControl, 0f, 0f);
            tx.setCrop(mirrorControl, cropRect);
            tx.setLayer(mirrorControl, 1);
            tx.setVisibility(mirrorControl, true);
            // This SurfaceView has no buffer producer of its own; apply directly rather than
            // binding to a SurfaceView frame that will never be queued.
            tx.apply();
            boolean newlyAttached = !attachedToHost;
            attachedToHost = true;
            appliedCropWidth = cropWidth;
            appliedCropHeight = cropHeight;
            if (newlyAttached && onAttached != null) {
                onAttached.run();
            }
        } catch (RuntimeException ignored) {
            attachedToHost = false;
            deactivate();
        }
    }

    private static void detachSpecificControl(SurfaceControl control) {
        if (control == null || !control.isValid()) return;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.setVisibility(control, false);
            tx.reparent(control, null);
            tx.apply();
        } catch (RuntimeException ignored) {}
    }
}
