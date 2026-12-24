"""Five-window spatial canvas checks on a disposable WorkbenchRegression36 tablet."""
import json
from pathlib import Path
import re
import tempfile
import time

import mode_regression as qa
from comparison_regression import A, B, C, READERS, APKS, READER, Comparison, check_streams

APPS = {**READERS, qa.SETTINGS: qa.APPS[qa.SETTINGS], qa.CLOCK: qa.APPS[qa.CLOCK]}
MODE = "SPATIAL_CANVAS"


def workspace(fullscreen):
    data = json.loads(qa.fixture(APPS))
    data["menuPreferences"].update(workspaceMode=MODE, workspaceFullscreen=fullscreen)
    data["current"]["options"].update(recentApps=[], dockEntries=[
        dict(kind="app", component=c) for c in APPS.values()])
    return json.dumps(data)


def snapshot(state, dump, focus, visible, fullscreen, portrait):
    """Match persisted geometry with real focus, visibility and owning display for each task."""
    if not state or state["mode"] != MODE or state["full"] != fullscreen:
        return None
    if (state["size"][0] < state["size"][1]) != portrait:
        return None
    windows = state["windows"]
    focused = [pkg for pkg, w in windows.items() if w["inputFocused"]]
    if focused != ([] if focus == qa.HOST else [focus]):
        return None
    records = qa.tasks(dump, APPS)
    if len(records.get(qa.HOST, [])) != 1 or records[qa.HOST][0][0] != 0:
        return None
    flags = {int(task): flag == "true" for task, flag in
             re.findall(r"\* Task\{\S+ #(\d+) [^\n]*?\bvisible=(true|false)\b", dump)}
    actual, identities = set(), {}
    for pkg, w in windows.items():
        if (w["component"], w["windowId"], w["cardId"]) != (APPS[pkg], APPS[pkg], "qa-" + pkg):
            return None
        if w["display"] < 0:
            # A second cold start may retain the previous session's tasks behind the
            # stage on display zero. A visible task or an active guest is never cold.
            if any(display or flags.get(task, True) for display, task in records.get(pkg, ())):
                return None
            continue
        if w["display"] <= 0 or len(records.get(pkg, [])) != 1:
            return None
        display, task = records[pkg][0]
        if display != w["display"] or task not in flags:
            return None
        if flags[task]:
            actual.add(pkg)
        identities[pkg] = display, task
    if any(len({item[i] for item in identities.values()}) != len(identities) for i in (0, 1)):
        return None
    return identities if visible is None or actual == visible else None


class Spatial:
    def __init__(self, device, host, report, folder):
        self.device, self.shell, self.focus = device, device.shell, host.focus
        self.report, self.folder = report, folder
        self.baseline = {}
        self.fullscreen = False

    def check(self, label, focus, visible=None, condition=lambda w: True, portrait=False):
        print(label, flush=True)
        previous = None

        def sample():
            nonlocal previous
            xml = self.shell(f"run-as {qa.HOST} cat shared_prefs/workspace.xml")
            state = qa.scene(xml, apps=APPS)
            actual = self.focus()
            dump = self.shell("dumpsys activity activities")
            identities = snapshot(state, dump, actual, visible, self.fullscreen, portrait)
            self.report["last"] = dict(label=label, state=state, focus=actual,
                                       tasks=qa.tasks(dump, APPS), identities=identities)
            if not identities or actual != focus or not condition(state["windows"]):
                previous = None
                return None
            if previous != identities:
                previous = identities
                return None
            if any(identities.get(p) != ids for p, ids in self.baseline.items()):
                raise AssertionError(f"Task or display changed: {self.baseline} -> {identities}")
            self.baseline = identities
            self.report["steps"][label] = self.report["last"]
            return state["windows"]

        windows = qa.wait_for(label, sample)
        (self.folder / "report.json").write_text(json.dumps(self.report, indent=2))
        return windows

    def screenshot(self, name):
        path = "/data/local/tmp/wb-spatial.png"
        try:
            self.shell("screencap -p " + path)
            self.device.adb("pull", path, str(self.folder / (name + ".png")))
        finally:
            self.shell("rm -f " + path)

    def gesture(self, name):
        result = self.shell(f"am instrument -w -e gesture {name} {C}/{READER}.ReaderGestures")
        if "INSTRUMENTATION_CODE: -1" not in result:
            raise AssertionError(result)

    def overview(self, label):
        self.shell("input -d 0 tap 2418 250")
        qa.wait_for("settings open", lambda: self.focus() == qa.HOST)
        time.sleep(.45)
        self.shell("input -d 0 tap 1150 667")
        # After a minimap pan the previous snapshot can already be zoomed out and asleep.
        # Wait until every tile is back inside the board before using its centre for a tap.
        return self.check(label, qa.HOST, set(), lambda w: w[B]["width"] < 610 and all(
            0 <= t["x"] and t["x"] + t["width"] <= 2560 and 0 <= t["y"] and t["corners"][5] <= 1688
            for t in w.values()))

    def run(self):
        self.device.launch(workspace(False))
        initial = self.check("cold launch", A, {A, B})
        if set(self.baseline) != {A, B}:
            raise AssertionError("Offscreen apps should be deferred")
        actions = Comparison(self.device, self, self.report)
        actions.members = (A, B)
        actions.menu(round(initial[B]["x"]) + 24, round(initial[B]["y"]) + 16, "临时放大")
        self.check("temporary zoom", B, {B}, lambda w: w[B]["width"] > 2200)
        self.shell("input -d 0 tap 180 1690")
        self.check("restore view", A, {A, B},
                   lambda w: all(abs(w[p][key] - initial[p][key]) < 2
                                 for p in (A, B) for key in ("x", "y", "width")))
        self.shell("log -t ReaderProbe start-sample; input -d 0 tap 1100 820")
        time.sleep(.5)
        log = self.shell("logcat -d -v brief -s ReaderProbe").rsplit("start-sample", 1)[-1]
        self.report["input"] = check_streams(log, {A: "01"}, self.baseline, A)
        self.shell("input -d 0 swipe 700 490 350 245 500")
        moved = self.check("drag title", A, {A, B},
                           lambda w: abs(w[A]["x"] - initial[A]["x"] + 350) < 2
                           and abs(w[A]["y"] - initial[A]["y"] + 245) < 2)
        x = round(moved[A]["x"] + moved[A]["width"] + 12)
        y = round(moved[A]["y"] + moved[A]["width"] * moved[A]["logicalHeight"] / moved[A]["logicalWidth"] + 60)
        self.shell(f"input -d 0 swipe {x} {y} {x+280} {y+158} 500")
        grown = self.check("resize corner", A, {A, B}, lambda w: w[A]["width"] > 1500)
        for key in ("logicalWidth", "logicalHeight"):
            if grown[A][key] != initial[A][key]:
                raise AssertionError("Resizing recreated the logical canvas")
        self.screenshot("resize")
        self.gesture("pinch")
        zoomed = self.check("pinch", qa.HOST, {A},
                            lambda w: abs(w[A]["width"] / grown[A]["width"] - 2) < .04)
        self.gesture("two")
        self.check("two-finger pan", qa.HOST, condition=lambda w: abs(w[A]["y"] - zoomed[A]["y"] + 570) < 20)
        self.shell("input -d 0 keycombination KEYCODE_CTRL_LEFT KEYCODE_ALT_LEFT KEYCODE_0")
        self.check("keyboard overview", qa.HOST, set(), lambda w: w[B]["width"] < 610)
        self.screenshot("overview")
        self.shell("input -d 0 tap 2500 120")
        self.check("minimap", qa.HOST, set(), lambda w: w[B]["x"] < 1510)
        for pkg in (C, qa.SETTINGS, qa.CLOCK):
            board = self.overview("overview before " + pkg)
            w = board[pkg]
            x, y = round(w["x"] + w["width"] * .5), round(w["y"] + w["width"] * .25 + 48)
            self.shell(f"input -d 0 tap {x} {y}")
            self.check("read " + pkg, pkg, {pkg}, lambda windows: windows[pkg]["width"] > 2200)
        if set(self.baseline) != set(APPS):
            raise AssertionError("Expected all five apps on independent retained displays")
        self.shell("input mouse -d 0 scroll 1260 912 --axis VSCROLL,-4")
        before = self.check("mouse wheel", qa.HOST, condition=lambda w: 1300 < w[qa.CLOCK]["width"] < 1500)
        self.shell("input touchpad -d 0 scroll --axis HSCROLL,-2 --axis VSCROLL,2")
        self.check("touchpad", qa.HOST, condition=lambda w: w[qa.CLOCK]["x"] > before[qa.CLOCK]["x"] + 150)
        self.overview("all asleep")
        self.screenshot("five")
        self.shell("wm user-rotation lock 1")
        self.check("portrait", qa.HOST, set(), portrait=True,
                   condition=lambda w: all(0 <= tile["x"] and tile["x"] + tile["width"] <= 1800
                                           for tile in w.values()))
        self.screenshot("portrait")
        self.shell("wm user-rotation lock 0")
        self.check("landscape", qa.HOST, set())
        self.baseline, self.fullscreen = {}, True
        self.device.launch(workspace(True))
        self.check("fullscreen", A, {A, B})
        self.screenshot("fullscreen")


def run(folder, report, apk=qa.APK):
    if not all(p.is_file() for p in (apk, *APKS.values())):
        raise RuntimeError("Build :app:assembleDebug :reader:assembleDebug first")
    qa.PORT = 5592
    with qa.isolated_avd(folder, report, tuple(READERS)) as (device, host):
        device.shell("wm user-rotation lock 0")
        for reader in APKS.values():
            device.adb("install", str(reader), timeout=90)
        device.adb("install", "-r", str(apk), timeout=90)
        Spatial(device, host, report, folder).run()


if __name__ == "__main__":
    base = qa.ROOT / ".runtime/spatial"
    base.mkdir(parents=True, exist_ok=True)
    folder = Path(tempfile.mkdtemp(dir=base))
    print(folder, flush=True)
    report = {"steps": {}, "passed": False}
    try:
        run(folder, report)
        report["passed"] = True
        print("PASS")
    except Exception as error:
        report["error"] = str(error)
        raise
    finally:
        (folder / "report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False))
