"""Exercise overlapping PC windows on a private read-only WorkbenchRegression36 tablet."""
from itertools import combinations
import json
import os
from pathlib import Path
import re
import tempfile

import mode_regression as qa
from comparison_regression import A, B, C, APKS, READERS, Comparison

MODE = "PC_DESKTOP"
# WorkbenchRegression36 is a 320 dpi tablet. PC mode hides the system status and navigation
# bars by default. Only free and half-snapped windows reserve the 48 dp taskbar.
W, H, INSET = 2560, 1800, 0
TITLE = 72
TASKBAR = 96


def bounds(window):
    corners = window["corners"]
    return tuple(round(corners[i]) for i in (0, 1, 4, 5))


def unchanged(windows, previous, apps=READERS):
    return all(abs(a - b) <= 2 for pkg in apps
               for a, b in zip(bounds(windows[pkg]), bounds(previous[pkg])))


def fits(windows, width, height):
    for window in windows.values():
        left, top, right, bottom = bounds(window)
        if not (0 <= left < right <= width and TITLE <= top < bottom <= height - TASKBAR):
            return False
    return True


def tiled(windows):
    if not fits(windows, W, H):
        return False
    for a, b in combinations(windows.values(), 2):
        left, top, right, bottom = bounds(a)
        x, y, r, btm = bounds(b)
        if not (right <= x or r <= left or bottom <= y - TITLE or btm <= top - TITLE):
            return False
    return True


class Desktop(Comparison):
    def start(self, fullscreen=False):
        data = json.loads(qa.fixture(READERS))
        data["menuPreferences"].update(workspaceMode=MODE, workspaceFullscreen=fullscreen)
        data["current"]["options"].update(recentApps=[], dockEntries=[
            dict(kind="app", component=component) for component in READERS.values()])
        self.mode, self.fullscreen = MODE, fullscreen
        self.members, self.tiles, self.baseline = tuple(READERS), (), {}
        self.prefix = "fullscreen " if fullscreen else ""
        self.shell("log -t WorkbenchLoad comparison-start")
        self.device.launch(json.dumps(data))
        # A new test install may still be binding the helper when am start returns.
        qa.wait_for("desktop diagnostics", lambda: self.shell(
            f"run-as {qa.HOST} sh -c 'if test -s shared_prefs/workspace.xml; then echo ready; fi'"))
        initial = self.check("open", A, condition=lambda w: fits(w, W, H))
        if any(initial[p]["cardId"] != "qa-" + p for p in READERS):
            raise AssertionError("Desktop changed the original card identities")
        return initial

    def screenshot(self, name):
        path = "/data/local/tmp/wb-desktop.png"
        try:
            self.shell("screencap -p " + path)
            self.device.adb("pull", path, str(self.folder / (name + ".png")))
        finally:
            self.shell("rm -f " + path)

    def visibility(self, app, expected):
        display, task, _ = self.baseline[app]

        def sample():
            dump = self.shell("dumpsys activity activities")
            match = re.search(r"\* Task\{\S+ #" + str(task) + r" [^\n]*?\bvisible=(true|false)\b", dump)
            return (qa.tasks(dump, READERS).get(app) == [(display, task)] and match
                    and (match[1] == "true") == expected)

        qa.wait_for(f"task {task} visible={expected}", sample)
        self.report.setdefault("visibility", []).append(dict(app=app, display=display,
                                                              task=task, visible=expected))

    def title_button(self, windows, offset_dp):
        _, top, right, _ = bounds(windows[A])
        self.tap(right - 2 * offset_dp, top + INSET - TITLE // 2)

    def settle_canvas(self, target, *, taskbar):
        left, top, right, bottom = target
        expected = "V" if taskbar else "I"

        def matches():
            tree = self.shell(f"dumpsys activity {qa.HOST}/.StageActivity")
            if re.findall(r"DesktopTaskbar\{\S+ ([VIG])", tree) != [expected]:
                return False
            sizes = re.findall(r"StageActivity\$AppWindow\{\S+ V\S+ \S+ 0,0-(\d+),(\d+)", tree)
            return any(abs(int(w) - (right - left)) <= 2 and abs(int(h) - (bottom - top)) <= 2
                       for w, h in sizes)

        qa.wait_for(f"PC taskbar visible={taskbar}, canvas={target}", matches)
        # live_scene can retain the letterboxed preview. Select the title after the
        # actual buffer has changed to sample its final corners without moving it.
        if top + INSET >= TITLE:
            self.tap(left + 260, top + INSET - TITLE // 2)

    def taskbar_center_left(self, count=3):
        # Start(42dp) + Add(40dp) + Arrange(40dp) + Sep(9dp) + count * TaskSlot(46dp) at 320dpi (2px/dp).
        width = (42 + 40 + 40 + (9 if count else 0) + count * 46) * 2
        return (W - width) // 2

    def taskbar_start(self, count=3):
        self.tap(self.taskbar_center_left(count) + 42, H - TASKBAR // 2)

    def taskbar_add(self, count=3):
        self.tap(self.taskbar_center_left(count) + (42 + 20) * 2, H - TASKBAR // 2)

    def taskbar_arrange_pos(self, count=3):
        return self.taskbar_center_left(count) + (42 + 40 + 20) * 2, H - TASKBAR // 2

    def taskbar(self, app, count=3):
        index = tuple(READERS).index(app)
        x = self.taskbar_center_left(count) + (42 + 40 + 40 + 9 + index * 46 + 23) * 2
        self.tap(x, H - TASKBAR // 2)

    def show_desktop(self):
        self.tap(W - 14, H - TASKBAR // 2)

    def home_and_back(self, before):
        self.shell("input -d 0 keyevent HOME")
        expected = {pkg: [(0, ids[1])] for pkg, ids in self.baseline.items()}

        def handed_back():
            actual = qa.tasks(self.shell("dumpsys activity activities"), READERS)
            return self.focus() == qa.HOME and all(actual.get(p) == ids for p, ids in expected.items())

        qa.wait_for("launcher and task handoff", handed_back)
        self.steps["home"] = expected
        self.shell(f"am start -n {qa.HOST}/cn.paperfly.workbench.MainActivity")
        return self.check("reclaimed", A, condition=lambda w: unchanged(w, before))

    def overlap(self, initial):
        # B is raised above A. A's exposed left strip must accept the very first click.
        # Tapping the intersection immediately afterwards must reach only A, now on top.
        self.taskbar(B)
        self.check("taskbar raises B", B, condition=lambda w: unchanged(w, initial))
        left, top, right, bottom = bounds(initial[A])
        bx, by, br, bb = bounds(initial[B])
        if not (left + 80 < bx < right - 80 and min(bottom, bb) - max(top, by) > 400):
            raise AssertionError("Expected overlapping windows with A exposed on the left")
        y = (max(top, by) + min(bottom, bb)) // 2 + INSET
        for name, x in (("raise A by content", (left + bx) // 2),
                        ("overlap goes to A", (bx + min(right, br)) // 2)):
            self.gesture(name, f"input -d 0 tap {x} {y}", {A: "01"}, clicked=A)
        current = self.report["last"]["state"]["windows"]
        if not unchanged(current, initial) or any(
                current[p][k] != initial[p][k] for p in READERS for k in ("logicalWidth", "logicalHeight")):
            raise AssertionError("Changing the foreground window changed a canvas")

    def move_and_resize(self, initial):
        left, top, right, bottom = bounds(initial[A])
        x, y = left + 260, top + INSET - TITLE // 2
        dx, dy = 180, 100
        self.shell(f"input -d 0 swipe {x} {y} {x + dx} {y + dy} 540")
        moved = self.check("drag title", A, condition=lambda w: unchanged(w, initial, (B, C))
                           and all(abs(a - b) <= 2 for a, b in zip(
                               bounds(w[A]), (left + dx, top + dy, right + dx, bottom + dy))))
        left, top, right, bottom = bounds(moved[A])
        x, y = right - 24, bottom + INSET - 24
        self.shell(f"input -d 0 swipe {x} {y} {x - 224} {y - 144} 540")
        target = (left, top, right - 224, bottom - 144)
        self.settle_canvas(target, taskbar=True)
        return self.check("resize corner", A, condition=lambda w: unchanged(w, moved, (B, C))
                          and all(abs(a - b) <= 2 for a, b in zip(bounds(w[A]), target)))

    def maximize_and_restore(self, resized):
        self.title_button(resized, 60)
        target = (0, 0, W, H)
        self.settle_canvas(target, taskbar=False)
        large = self.check("maximize", A, condition=lambda w: bounds(w[A]) == target
                           and unchanged(w, resized, (B, C)))
        self.screenshot("maximized")
        self.gesture("tap former taskbar", f"input -d 0 tap {W // 2} {H - TASKBAR // 2}",
                     {A: "01"}, clicked=A)
        # Pull down from the top edge to reveal the auto-hidden maximized title bar, then restore.
        # On API 36 tablet (24dp status bar = 48px), touch-revealed title bar sits at 48..48+TITLE.
        self.shell(f"input -d 0 swipe {W // 2} 56 {W // 2} {TITLE + 140} 260")
        self.tap(W - 2 * 60, 48 + TITLE // 2)
        self.settle_canvas(bounds(resized[A]), taskbar=True)
        return self.check("original geometry", A, condition=lambda w: unchanged(w, resized))

    def snap_left(self, before):
        left, top, _, _ = bounds(before[A])
        x, y = left + 260, top + INSET - TITLE // 2
        self.shell(f"input -d 0 swipe {x} {y} 24 530 540")

        def left_half(windows):
            left, top, right, bottom = bounds(windows[A])
            return (left < 40 and top < TITLE + 40 and abs(right - W // 2) < 40
                    and bottom > H - 160 and unchanged(windows, before, (B, C)))

        return self.check("snap to left edge", A, condition=left_half)

    def run(self, folder, host):
        self.folder = folder
        initial = self.start()
        if tuple(self.report["last"]["state"]["size"]) != (W, H):
            raise AssertionError(f"PC mode did not hide status bar: size={self.report['last']['state']['size']}")
        self.screenshot("desktop")
        # Start button opens the unified workbench menu (replacing the old floating ball).
        self.taskbar_start()
        qa.wait_for("start menu", lambda: self.focus() == qa.HOST)
        self.screenshot("start_menu")
        self.shell("input -d 0 keyevent BACK")
        self.check("dismiss start menu", A, condition=lambda w: unchanged(w, initial))
        # The taskbar's plus must open the application picker without replacing a slot.
        self.taskbar_add()
        host.picker_button("关闭")
        self.check("dismiss taskbar picker", A, condition=lambda w: unchanged(w, initial))
        self.overlap(initial)
        resized = self.move_and_resize(initial)
        restored = self.maximize_and_restore(resized)
        self.title_button(restored, 100)
        self.check("minimize", condition=lambda w: not w[A]["inputFocused"])
        self.visibility(A, False)
        self.screenshot("minimized")
        self.taskbar(A)
        self.check("taskbar restores A", A, condition=lambda w: unchanged(w, restored))
        self.visibility(A, True)
        # Show Desktop sliver minimizes all visible windows and restores them on second tap.
        self.show_desktop()
        for app in READERS:
            self.visibility(app, False)
        self.screenshot("show_desktop")
        self.show_desktop()
        self.check("show desktop restores windows", A, condition=lambda w: unchanged(w, restored))
        for app in READERS:
            self.visibility(app, True)
        self.shell("wm user-rotation lock 1")
        self.check("portrait", A, portrait=True,
                   condition=lambda w: fits(w, *self.report["last"]["state"]["size"]))
        self.screenshot("portrait")
        self.shell("wm user-rotation lock 0")
        landscape = self.check("landscape", A, condition=lambda w: unchanged(w, restored))
        resumed = self.home_and_back(landscape)
        self.snap_left(resumed)
        x, y = self.taskbar_arrange_pos()
        self.menu(x, y, "平铺窗口")
        self.check("tile windows", A, condition=tiled)
        self.screenshot("tiled")
        self.menu(x, y, "层叠窗口")
        cascade = self.check("cascade windows", A, condition=lambda w: unchanged(w, initial))
        self.title_button(cascade, 20)
        _, task, _ = self.baseline[A]
        self.members = (B, C)
        self.baseline = {p: self.baseline[p] for p in self.members}
        self.check("close only A", condition=lambda w: unchanged(w, cascade, self.members))
        if self.report["last"]["tasks"].get(A) != [(0, task)]:
            raise AssertionError("Closed app was not returned to display 0 with its original task")
        self.start(fullscreen=True)
        self.screenshot("fullscreen")
        self.shell("wm user-rotation lock 1")
        self.check("portrait", A, portrait=True, condition=lambda w: fits(w, 1800, 2560))


def run(report):
    if not all(path.is_file() for path in (qa.APK, *APKS.values())):
        raise RuntimeError("Run ./gradlew :app:assembleDebug :reader:assembleDebug first")
    base = qa.ROOT / ".runtime/desktop-regression"
    base.mkdir(parents=True, exist_ok=True)
    folder = Path(tempfile.mkdtemp(dir=base))
    print(folder, flush=True)
    qa.PORT = int(os.environ.get("WORKBENCH_EMU_PORT", "5590"))
    try:
        with qa.isolated_avd(folder, report, tuple(READERS)) as (device, host):
            device.shell("wm user-rotation lock 0")
            for path in (qa.APK, *APKS.values()):
                device.adb("install", "-r", str(path), timeout=90)
            check = Desktop(device, host, report)
            try:
                check.run(folder, host)
            except Exception:
                with qa.cleanup_step(report, "failure screenshot"):
                    report["focus_dump"] = check.shell("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'")
                    check.screenshot("failure")
                raise
        report["passed"] = True
        print("PASS")
    except Exception as error:
        report["error"] = str(error)
        raise
    finally:
        (folder / "report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    run({"steps": {}, "passed": False})
