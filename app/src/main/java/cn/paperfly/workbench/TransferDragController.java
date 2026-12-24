package cn.paperfly.workbench;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import cn.paperfly.workbench.model.TransferPayload;

import java.util.List;
import java.util.Map;

/**
 * Coordinates cross-window drag-and-drop and share-relay delivery across workspace modes.
 * Keeps the idle touch path to a single boolean check (isArmedOrActive()).
 */
final class TransferDragController implements VirtualDisplayDragCatcher.Listener, TransferRelayHub.Listener {
    private static final long SYNTHETIC_DROP_DELAY_MS = 45L;
    private static final long CAPTURE_TIMEOUT_MS = 6_000L;

    private final TransferShelf shelf = new TransferShelf();
    private final TransferImport cache;
    private final StageScene scene;
    private final TransferSceneAdapter adapter;
    private final VirtualDisplayDragCatcher catcher;
    private final TransferDragOverlay overlay;
    private final TransferActionMenu actionMenu;
    private final TransferTargetResolver resolver;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density;

    private TransferPolicy.State state = TransferPolicy.State.IDLE;
    private int armedDisplayId = -1;
    private String armedWindowId;
    private String armedMime;
    private boolean pendingShelf;
    private boolean fromShelf;
    private boolean retained;
    private boolean approachedFromBelow;

    private TransferPayload activePayload;
    private Bitmap activePreview;
    private TransferPolicy.DropTarget pendingDropTarget;
    private float pendingDropX;
    private float pendingDropY;
    private int generation;
    private TransferDelivery delivery;
    private Runnable shelfListener;
    private boolean destroyed;

    TransferDragController(Activity hostActivity, StageScene scene, TransferSceneAdapter adapter) {
        this.cache = new TransferImport(hostActivity);
        this.scene = scene;
        this.adapter = adapter;
        this.density = hostActivity.getResources().getDisplayMetrics().density;
        this.catcher = new VirtualDisplayDragCatcher(hostActivity, this, cache);
        this.overlay = new TransferDragOverlay(hostActivity);
        this.overlay.setTranslationZ(110f * density);
        this.scene.addView(this.overlay, new android.widget.FrameLayout.LayoutParams(-1, -1));
        this.actionMenu = new TransferActionMenu(scene);
        this.resolver = new TransferTargetResolver(hostActivity);
        TransferRelayHub.attach(this);
    }

    /** Ultra-fast hot-path guard for StageActivity.dispatchTouchEvent. */
    boolean isArmedOrActive() {
        return state != TransferPolicy.State.IDLE;
    }

    boolean showsMenu() { return actionMenu.isShowing(); }

    /** Returns true while dragging or showing transfer UI (pauses side-card auto-sleep). */
    boolean isActiveOverlay() {
        return state == TransferPolicy.State.CAPTURING
                || state == TransferPolicy.State.DRAGGING
                || state == TransferPolicy.State.ACTION_MENU
                || state == TransferPolicy.State.DELIVERING;
    }

    void setOneStepTheme(boolean enabled) {
        overlay.setOneStepTheme(enabled);
    }

    void setShelfListener(Runnable listener) {
        this.shelfListener = listener;
    }

    private void notifyShelfChanged() {
        if (shelfListener != null) shelfListener.run();
    }

    void syncCatchers(Map<Integer, String> displayToWindowId, Map<Integer, String> displayToPackage) {
        if (!destroyed) catcher.syncDisplays(displayToWindowId, displayToPackage);
    }

    /**
     * Intercepts physical screen touches only when a native VirtualDisplay drag is ARMED
     * (watching for source-window exit) or actively CAPTURING/DRAGGING across windows.
     */
    boolean onDispatchTouchEvent(MotionEvent ev, float sceneX, float sceneY) {
        if (delivery != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN) cancel();
        if (state == TransferPolicy.State.IDLE || state == TransferPolicy.State.ACTION_MENU
                || state == TransferPolicy.State.DELIVERING) {
            return false;
        }
        int action = ev.getActionMasked();
        float x = sceneX;
        float y = sceneY;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            cancel();
            return action != MotionEvent.ACTION_DOWN;
        }
        boolean toShelf = !fromShelf && TransferShelf.atEdge(x, y, scene.getWidth(), density);

        if (state == TransferPolicy.State.ARMED) {
            if (action == MotionEvent.ACTION_MOVE) {
                RectF srcBounds = adapter.sourceWindowBounds(armedWindowId);
                float slopPx = TransferPolicy.EXIT_SLOP_DP * density;
                // Keep native reordering intact. When a full-height source reaches the edge,
                // require a deliberate approach from below before taking over inside it.
                if (y > 60f * density) approachedFromBelow = true;
                boolean exited = srcBounds != null && TransferPolicy.hasExitedSourceBounds(
                        x, y, srcBounds.left, srcBounds.top, srcBounds.right, srcBounds.bottom, slopPx);
                if (exited || (toShelf && approachedFromBelow)) {
                    engageCrossWindowCapture(x, y);
                    return true;
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                // User dropped inside the source app itself; let app internal drag finish normally.
                resetToIdle();
            }
            return false;
        }

        // CAPTURING or DRAGGING: host owns the physical drag gesture now.
        if (action == MotionEvent.ACTION_MOVE) {
            TransferPolicy.DropTarget hit = toShelf ? null : adapter.hitTest(x, y, armedWindowId);
            overlay.update(x, y, hit);
            adapter.onHover(hit, x, y);
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            adapter.onDragEnded();
            if (toShelf) {
                if (activePayload != null) deposit();
                else {
                    pendingShelf = true;
                    overlay.updateContent("正在准备暂存…", "", 0, null);
                }
                return true;
            }
            TransferPolicy.DropTarget hit = adapter.hitTest(x, y, armedWindowId);
            if (hit == null) {
                resetToIdle();
                return true;
            }
            if (state == TransferPolicy.State.DRAGGING && activePayload != null) {
                openActionMenuForDrop(x, y, hit, activePayload, activePreview);
            } else {
                // Capture still copying a large file on background I/O thread; wait for completion.
                pendingDropTarget = hit;
                pendingDropX = x;
                pendingDropY = y;
                overlay.updateContent("正在准备发送…", hit.label, 0, activePreview);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            cancel();
            return true;
        }
        return true;
    }

    private void engageCrossWindowCapture(float x, float y) {
        int displayId = armedDisplayId;
        int[] canvas = adapter.sourceCanvasSize(displayId);
        if (displayId <= 0 || canvas == null || canvas.length < 2) {
            resetToIdle();
            return;
        }
        if (!catcher.expandForCapture(displayId)) {
            resetToIdle();
            return;
        }
        int myGen = ++generation;
        state = TransferPolicy.State.CAPTURING;
        pendingDropTarget = null;
        String initialSummary = friendlyArmedSummary(armedMime);
        overlay.show(x, y, initialSummary, "拖到窗口或顶部暂存架", 0, null);
        overlay.showShelfTarget(true);
        overlay.update(x, y, adapter.hitTest(x, y, armedWindowId));

        // Give SurfaceFlinger/WMS one frame to commit the expanded catcher bounds, then drop on source.
        final int cw = canvas[0];
        final int ch = canvas[1];
        main.postDelayed(() -> {
            if (destroyed || generation != myGen || state != TransferPolicy.State.CAPTURING) return;
            adapter.completeSyntheticDropOnSource(armedWindowId, displayId, cw, ch);
        }, SYNTHETIC_DROP_DELAY_MS);

        main.postDelayed(() -> {
            if (destroyed || generation != myGen || state != TransferPolicy.State.CAPTURING) return;
            catcher.shrink(displayId);
            resetToIdle();
            adapter.showNotice("未能捕获拖出内容，可改用「分享 → 传到工作台窗口」");
        }, CAPTURE_TIMEOUT_MS);
    }

    @Override public boolean onNativeDragStarted(int displayId, String windowId, String packageName,
                                                 String primaryMime, String label) {
        if (destroyed || state != TransferPolicy.State.IDLE) return false;
        // Android WMS broadcasts ACTION_DRAG_STARTED to catchers on ALL displays.
        // Only arm on the exact display currently holding the user's active finger touch!
        int activeTouchDisplay = adapter.activeTouchDisplayId();
        if (displayId != activeTouchDisplay || displayId <= 0) return false;
        state = TransferPolicy.State.ARMED;
        armedDisplayId = displayId;
        armedWindowId = windowId;
        armedMime = primaryMime;
        overlay.showShelfTarget(true);
        return true;
    }

    @Override public void onPayloadCaptured(int displayId, TransferPayload payload, Bitmap preview) {
        if (destroyed || displayId != armedDisplayId || state != TransferPolicy.State.CAPTURING) {
            cache.discard(payload.uris);
            return;
        }
        activePayload = payload;
        activePreview = preview;
        if (pendingShelf) {
            deposit();
            return;
        }
        if (pendingDropTarget != null) {
            TransferPolicy.DropTarget target = pendingDropTarget;
            float dx = pendingDropX;
            float dy = pendingDropY;
            pendingDropTarget = null;
            openActionMenuForDrop(dx, dy, target, payload, preview);
            return;
        }
        state = TransferPolicy.State.DRAGGING;
        overlay.updateContent(payload.summary, "拖到窗口或顶部暂存架", payload.itemCount(), preview);
    }

    @Override public void onCaptureFailed(int displayId, String reason) {
        if (destroyed || displayId != armedDisplayId) return;
        if (state == TransferPolicy.State.CAPTURING || state == TransferPolicy.State.DRAGGING) {
            resetToIdle();
            if (reason != null && !reason.isEmpty()) adapter.showNotice(reason);
        }
    }

    @Override public void onNativeDragEnded(int displayId, boolean hadDrop) {
        if (destroyed || displayId != armedDisplayId) return;
        if (state == TransferPolicy.State.ARMED) {
            resetToIdle();
        } else if (state == TransferPolicy.State.CAPTURING && !hadDrop && activePayload == null) {
            resetToIdle();
            adapter.showNotice("源应用未提供跨窗数据，可改用「分享 → 传到工作台窗口」");
        }
    }

    @Override public TransferImport cache() { return cache; }

    @Override public void onRelayedPayload(TransferPayload payload, Bitmap preview) {
        if (destroyed || payload == null || payload.isEmpty()) return;
        cancel();
        pickTarget(payload, preview);
    }

    private void pickTarget(TransferPayload payload, Bitmap preview) {
        List<TransferPolicy.DropTarget> targets = adapter.collectTargets(null);
        if (fromShelf && targets.isEmpty()) {
            adapter.showNotice("当前没有可用窗口，请在暂存架选择系统分享");
            showShelf();
            return;
        }
        state = TransferPolicy.State.ACTION_MENU;
        activePayload = payload;
        activePreview = preview;
        actionMenu.showTargetPicker(targets, adapter::iconForTarget, payload, preview, target -> {
            openActionMenuForDrop(target.centerX(), target.centerY(), target, payload, preview);
        }, fromShelf ? null : this::deposit, this::resetToIdle);
    }

    private void deposit() {
        retained = shelf.deposit(activePayload, TransferFileProvider::storedType,
                TransferFileProvider::storedName, android.os.SystemClock.elapsedRealtime());
        notifyShelfChanged();
        adapter.showNotice(retained ? "已放入跨窗暂存架 · " + shelf.size() + " 项，在工作台菜单取用"
                : "暂存架最多存放 " + OneStepTrayState.MAX_STASH + " 项，请先移除部分素材");
        resetToIdle();
    }

    int shelfCount() { return shelf.size(); }

    void showShelf() {
        if (destroyed) return;
        cancel();
        state = TransferPolicy.State.ACTION_MENU;
        actionMenu.showShelf(shelf, new TransferShelfPanel.Actions() {
            @Override public void send(String id, View dragOrigin, boolean system) {
                TransferPayload payload;
                try {
                    payload = shelf.export(id);
                } catch (IllegalArgumentException tooLarge) {
                    adapter.showNotice(tooLarge.getMessage());
                    return;
                }
                if (payload == null) return;
                if (system) {
                    cancel();
                    adapter.openSystemChooser(payload);
                    return;
                }
                fromShelf = true;
                if (dragOrigin == null) {
                    pickTarget(payload, null);
                    return;
                }
                int[] pos = new int[2];
                dragOrigin.getLocationOnScreen(pos);
                float x = pos[0] + dragOrigin.getWidth() * 0.5f;
                float y = pos[1] + dragOrigin.getHeight() * 0.5f;
                scene.getLocationOnScreen(pos);
                actionMenu.dismiss(false);
                state = TransferPolicy.State.DRAGGING;
                activePayload = payload;
                overlay.show(x - pos[0], y - pos[1], payload.summary, "拖到目标窗口松手",
                        payload.itemCount(), null);
            }

            @Override public void remove(String id) {
                String uri = shelf.remove(id);
                if (uri != null) cache.discard(java.util.Collections.singletonList(uri));
                notifyShelfChanged();
            }

            @Override public void clear() {
                cache.discard(shelf.clear());
                notifyShelfChanged();
            }
            @Override public void dismiss() { cancel(); }
        });
    }

    void endSession() {
        cancel();
        shelf.clear();
        notifyShelfChanged();
        cache.clear();
    }

    private void openActionMenuForDrop(float x, float y, TransferPolicy.DropTarget target,
                                       TransferPayload payload, Bitmap preview) {
        overlay.hide();
        state = TransferPolicy.State.ACTION_MENU;
        TransferTargetResolver.Result resolved = resolver.resolve(target.packageName, payload);
        List<TransferPolicy.ActionOption> options = TransferPolicy.buildMenuOptions(payload, target, resolved.receivers);
        Drawable targetIcon = adapter.iconForTarget(target);
        actionMenu.showActionMenu(x, y, target, targetIcon, payload, preview, options, resolved.icons,
                option -> executeOption(target, option, payload),
                this::resetToIdle);
    }

    private void executeOption(TransferPolicy.DropTarget target,
                               TransferPolicy.ActionOption option,
                               TransferPayload payload) {
        // Once handed to Android, the recipient can open the stream asynchronously.
        // Keep the copy until explicit removal or session teardown.
        if (option.kind == TransferPolicy.ActionOption.Kind.SYSTEM_CHOOSER) {
            retained = true;
            resetToIdle();
            adapter.openSystemChooser(payload);
            return;
        }
        TransferDelivery request = new TransferDelivery(target);
        delivery = request;
        state = TransferPolicy.State.DELIVERING;
        adapter.prepareTarget(request, () -> {
            if (delivery != request || !request.active()) return;
            if (option.kind == TransferPolicy.ActionOption.Kind.PASTE_TEXT) {
                adapter.pasteTextToTarget(request, payload.text, msg -> finish(request, msg));
            } else {
                retained = true;
                adapter.dispatchShareToTarget(request, option, payload, msg -> finish(request, msg));
            }
        }, error -> finish(request, error));
    }

    private void finish(TransferDelivery request, String message) {
        if (delivery != request || !request.close()) return;
        delivery = null;
        adapter.cancelPreparation(request);
        resetToIdle();
        if (!destroyed && message != null && !message.isEmpty()) adapter.showNotice(message);
    }

    void onWindowRemoved(int instance, String windowId) {
        if (state == TransferPolicy.State.ACTION_MENU || windowId.equals(armedWindowId)
                || (delivery != null && delivery.target.instance == instance)
                || (pendingDropTarget != null && pendingDropTarget.instance == instance)) cancel();
    }

    void onSelection(int instance) {
        if (delivery != null && delivery.target.instance != instance) cancel();
    }

    boolean handleBack() {
        if (state == TransferPolicy.State.IDLE) return false;
        cancel();
        return true;
    }

    void cancel() {
        if (delivery != null) {
            delivery.close();
            adapter.cancelPreparation(delivery);
            delivery = null;
        }
        generation++;
        actionMenu.dismiss(false);
        catcher.shrinkAll();
        resetToIdle();
    }

    private static String friendlyArmedSummary(String mime) {
        if (mime == null) return "跨窗拖放";
        String lower = mime.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("image/")) return "图片内容";
        if (lower.startsWith("video/")) return "视频内容";
        if (lower.startsWith("text/")) return "文字内容";
        return "跨窗文件";
    }

    private void resetToIdle() {
        if (state == TransferPolicy.State.CAPTURING) {
            catcher.shrink(armedDisplayId);
            adapter.cancelSourceTouch(armedWindowId, armedDisplayId);
        }
        adapter.onDragEnded();
        state = TransferPolicy.State.IDLE;
        armedDisplayId = -1;
        armedWindowId = null;
        armedMime = null;
        if (activePayload != null && !fromShelf && !retained) cache.discard(activePayload.uris);
        fromShelf = retained = pendingShelf = approachedFromBelow = false;
        shelf.deselect();
        activePayload = null;
        activePreview = null;
        pendingDropTarget = null;
        overlay.hide();
    }

    void destroy() {
        destroyed = true;
        TransferRelayHub.detach(this);
        endSession();
        catcher.destroy();
    }
}
