package cn.paperfly.workbench;

import android.app.Activity;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;

/** Offer a host move only to a physical, public presentation display identified by the OS. */
final class SpatialDisplayPanel {
    private SpatialDisplayPanel() {}

    static WorkbenchDialog create(Activity host, SpatialCanvasController controller, SpatialCanvasSession board,
            StageExternalDisplay externalDisplay, Runnable openExternalPanel) {
        WorkbenchDialog panel = new WorkbenchDialog(host, "星图白板 · " + Math.round(board.zoom() * 100) + "%",
                "拖标题移动，拖右下角调大小。滚轮滚动应用，空白区或 Ctrl+滚轮缩放白板。", 360);
        panel.row(WorkbenchIcon.Kind.SPATIAL_CANVAS, "鸟瞰白板", "轻点任意窗口回到精读", false, false, controller::fitBoard);
        if (board.focusedId() != null)
            panel.row(WorkbenchIcon.Kind.RESIZE, "精读当前窗口", "居中并按屏幕大小适配", false, false,
                    () -> controller.align(board.focusedId()));
        panel.row(WorkbenchIcon.Kind.PLUS, "放大视野", "Ctrl + Alt + =", false, false, () -> controller.zoom(1.25f));
        panel.row(WorkbenchIcon.Kind.COLLAPSE, "缩小视野", "Ctrl + Alt + −", false, false, () -> controller.zoom(.8f));
        panel.switchRow(WorkbenchIcon.Kind.LAYOUT_GRID, "显示小地图", "轻点或拖动地图移动视口", !controller.compact(), controller::toggleMap);
        panel.divider();
        if (openExternalPanel != null) {
            panel.row(WorkbenchIcon.Kind.DISPLAY, "外接显示器 · 扩展大屏",
                    "所有模式无缝投屏，本机变伴侣触控板与键盘", false, false, openExternalPanel);
        }
        boolean external = false;
        if (Build.VERSION.SDK_INT >= 31 && host.getDisplay() != null) {
            DisplayManager manager = host.getSystemService(DisplayManager.class);
            int current = host.getDisplay().getDisplayId();
            if (current != Display.DEFAULT_DISPLAY) {
                panel.row(WorkbenchIcon.Kind.PHYSICAL_SCREEN, "移回本机屏幕", null, false, false,
                        () -> externalDisplay.move(Display.DEFAULT_DISPLAY));
                external = true;
            }
            if (manager != null) for (Display candidate : manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
                if (candidate.getDisplayId() == current || !externalDisplay.canMove(candidate)) continue;
                int id = candidate.getDisplayId();
                panel.row(WorkbenchIcon.Kind.PHYSICAL_SCREEN, "移到外屏（系统接管）· " + candidate.getName(),
                        "由系统移动工作台，保留应用虚拟显示器", false, false, () -> externalDisplay.move(id));
                external = true;
            }
        }
        if (!external && openExternalPanel == null) {
            panel.body.addView(WorkbenchUi.text(host, "未发现允许扩展的有线显示器。系统镜像投屏也支持星图手势。", 12, WorkbenchUi.MUTED));
        }
        return panel;
    }

}
