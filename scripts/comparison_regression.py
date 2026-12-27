"""Exercise real paired touch streams and pinned tiles on the disposable WorkbenchRegression36 AVD."""
import json
from pathlib import Path
import re
import tempfile
import time
from xml.etree import ElementTree

import mode_regression as qa

READER = "cn.paperfly.workbench.reader"
A, B, C = (READER + "." + letter for letter in "abc")
READERS = {pkg: pkg + "/" + READER + ".ReaderActivity" for pkg in (A, B, C)}
APKS = {pkg: qa.ROOT / f"validation/reader/build/outputs/apk/page{key}/debug/reader-page{key}-debug.apk"
        for pkg, key in zip(READERS, "ABC")}


def workspace(mode, fullscreen=False, grouped=False):
    library = json.loads(qa.fixture(READERS))
    current = library["current"]
    current["options"].update(recentApps=[], dockEntries=[
        dict(kind="app", component=component) for component in READERS.values()])
    first, second, third = current["cards"]
    current["cards"] = [first, second]
    if grouped or mode in ("STAGE", "ONE_STEP"):
        extra = third if grouped else second
        first["apps"] += extra["apps"]
        first["paneWeights"] = {app["id"]: .5 for app in first["apps"]}
        first["placements"].update(extra["placements"])
        first["placements"][extra["focusedWindowId"]]["order"] = 1
        if grouped:
            first["axis"] = 2
        else:
            current["cards"] = [first]
    library["menuPreferences"].update(workspaceMode=mode, parallelMode=mode == "PARALLEL",
                                      workspaceFullscreen=fullscreen)
    return json.dumps(library)


def identities(state, focus, tasks, mode, members, tiles, portrait, presented=(), fullscreen=False):
    """Reject hidden additions, swapped identities and differences between UI and actual focus."""
    if not state or state["mode"] != mode or state["full"] != fullscreen or focus not in members:
        return None
    if (state["size"][0] < state["size"][1]) != portrait:
        return None
    windows = state["windows"]
    if set(windows) != set(members) or [p for p, w in windows.items() if w["inputFocused"]] != [focus]:
        return None
    if len(tasks.get(qa.HOST, [])) != 1 or tasks[qa.HOST][0][0] != 0:
        return None
    if any(display for p in READERS.keys() - set(members) for display, _ in tasks.get(p, [])):
        return None
    tile_by_app = {pkg: i for i, item in enumerate(tiles)
                   for pkg in (item if isinstance(item, tuple) else (item,))}
    if tiles and focus not in tile_by_app:
        return None
    result = {}
    for pkg, w in windows.items():
        if w["component"] != READERS[pkg] or w["windowId"] != READERS[pkg] or not w["cardId"]:
            return None
        if tiles and w["parallelTile"] != tile_by_app.get(pkg, -1):
            return None
        if (w["display"] <= 0 or len(tasks.get(pkg, [])) != 1
                or (not w["frames"] and w["component"] not in presented)):
            return None
        display, task = tasks[pkg][0]
        if display != w["display"]:
            return None
        result[pkg] = (display, task, w["cardId"])
    if any(len({item[i] for item in result.values()}) != len(result) for i in (0, 1)):
        return None
    expected_cards = 1 if mode in ("STAGE", "ONE_STEP") else len(result)
    for group in tiles:
        if isinstance(group, tuple):
            if len({result[p][2] for p in group}) != 1:
                return None
            expected_cards -= len(group) - 1
    return result if len({item[2] for item in result.values()}) == expected_cards else None


def pinned_dock_center(tree, package, visible=()):
    # Shared focus can expose the reader rather than the Dock to uiautomator.
    # This fixture pins A, B, C first. Recent apps shift their entire row.
    def bounds(view):
        pattern = view + r"\{\S+ V\S* \S+ (\d+),(\d+)-(\d+),(\d+)"
        return [tuple(map(int, coords)) for coords in re.findall(pattern, tree)]

    scenes, docks = bounds("StageScene"), bounds("StageDock")
    strips, tiles = bounds(r"StageDock\$\d+"), bounds(r"StageDock\$Tile")
    if len(scenes) != 1 or len(docks) != 1 or len(strips) != 1 or len(tiles) < len(READERS):
        return None
    # In tiled mode the visible windows precede pinned apps outside the grid.
    order = list(visible) + [pkg for pkg in READERS if pkg not in visible]
    left, top, right, bottom = tiles[order.index(package)]
    if not (left < right <= strips[0][2] - strips[0][0] and top < bottom):
        return None
    return (scenes[0][0] + docks[0][0] + strips[0][0] + (left + right) // 2,
            scenes[0][1] + docks[0][1] + strips[0][1] + (top + bottom) // 2)


def check_streams(log, expected, baseline, clicked=None, horizontal=False):
    """Check all observed events, including stray DOWNs, clicks and activity recreation."""
    streams = {}
    for line in log.splitlines():
        if READER + "." not in line:
            continue
        match = re.search(r"([\w.]+) (\w+) task=(\d+) y=(\d+) taps=(\d+) gesture=(\d*)$", line)
        if not match:
            raise AssertionError(line)
        package, kind, task, y, taps, gesture = match.groups()
        if package not in expected or int(task) != baseline[package][1]:
            raise AssertionError("Unexpected input recipient or new task: " + line)
        streams.setdefault(package, []).append((kind, gesture, int(y), int(taps)))
    for pkg, gesture in expected.items():
        events = streams.get(pkg, [])
        # Horizontal motion may be treated as a click by the original row. No event
        # of any kind is allowed to reach its peer.
        local_click = pkg == clicked or (horizontal and pkg == A and len(events) == 3)
        kinds = ["down", "end"] + (["click"] if local_click else [])
        if [event[0] for event in events] != kinds or events[1][1] != gesture:
            raise AssertionError(f"Expected {pkg} {kinds} {gesture}, got {streams}")
        if not horizontal and gesture in ("021", "0561") and events[1][2] <= events[0][2]:
            raise AssertionError(f"List did not move: {events}")
        if events[-1][3] - events[0][3] != int(local_click):
            raise AssertionError(f"Unexpected click count: {events}")
    return streams


class Comparison:
    def __init__(self, device, host, report):
        self.device, self.shell, self.focus = device, device.shell, host.focus
        self.host = host
        self.report = report
        self.steps = report["steps"]

    def launch(self, mode, fullscreen=False, grouped=False, open_label="open"):
        self.mode, self.baseline = mode, {}
        self.fullscreen = fullscreen
        self.prefix = mode + (" fullscreen " if fullscreen else " ")
        self.members = (A, B)
        self.tiles = (A, B) if mode in ("PARALLEL", "OPEN_CANVAS") else ()
        if grouped:
            self.prefix += "split card "
            self.members, self.tiles = (A, B, C), ((A, C), B)
        self.shell("log -t WorkbenchLoad comparison-start")
        self.device.launch(workspace(mode, fullscreen, grouped))
        return self.check(open_label)

    def check(self, label, focus=None, portrait=False, condition=lambda windows: True):
        name = self.prefix + label
        print(name, flush=True)
        previous = None

        def stable():
            nonlocal previous
            xml = self.shell(f"run-as {qa.HOST} cat shared_prefs/workspace.xml")
            state = qa.scene(xml, apps={p: READERS[p] for p in self.members})
            actual = self.focus()
            records = qa.tasks(self.shell("dumpsys activity activities"), READERS)
            # The last saved scene may precede the first texture update. Require independent
            # evidence from this launch rather than causing a disk write on the first frame.
            presented = ()
            if state and any(not w["frames"] for w in state["windows"].values()):
                log = self.shell("logcat -d -v brief -s WorkbenchLoad")
                if "comparison-start" in log:
                    presented = re.findall(r" FRAME id=\d+ (\S+)", log.rsplit("comparison-start", 1)[1])
            self.report["last"] = dict(step=name, state=state, focus=actual, tasks=records)
            current = identities(state, actual, records, self.mode, self.members, self.tiles, portrait,
                                 presented, self.fullscreen)
            if not current or (focus and actual != focus) or not condition(state["windows"]):
                previous = None
                return None
            if previous != (current, actual):
                previous = current, actual
                return None
            if any(current.get(pkg) != value for pkg, value in self.baseline.items()):
                raise AssertionError(f"Changed display, task or card: {self.baseline} -> {current}")
            self.baseline = current
            self.steps[name] = dict(focus=actual, tasks=current, tiles=self.tiles, size=state["size"],
                                    fullscreen=state["full"])
            return state["windows"]

        return qa.wait_for(name, stable, 25)

    def tap(self, x, y):
        self.shell(f"input -d 0 tap {x} {y}")
        time.sleep(.6)

    def menu(self, x, y, label, unavailable=None):
        self.tap(x, y)
        self.action(label, unavailable)
        qa.wait_for("dismiss " + label, lambda: self.focus() in self.members)
        time.sleep(.45)

    def action(self, label, unavailable=None):
        qa.wait_for("menu " + label, lambda: self.focus() == qa.HOST)
        tree = self.shell("rm -f /data/local/tmp/wb-ui.xml && "
                          "uiautomator dump /data/local/tmp/wb-ui.xml >/dev/null && "
                          "cat /data/local/tmp/wb-ui.xml && rm /data/local/tmp/wb-ui.xml")
        nodes = [n for n in ElementTree.fromstring(tree).iter("node") if n.get("package") == qa.HOST]
        matches = [n for n in nodes if n.get("text") == label]
        if self.mode == "STAGE" and label == "回到原布局":
            # Only the menu tile is selected. A rail shortcut has the same label.
            matches = [n for n in nodes if n.get("content-desc") == label and n.get("selected") == "true"]
        if unavailable:
            if not any(unavailable + " · 暂不可用" in n.get("content-desc", "") for n in nodes):
                raise AssertionError("Host has not marked the enlarged window unavailable")
            # The floating button has the same text. The menu row owns the click on its label.
            matches = [n for n in matches if n.get("clickable") == "false"]
        if len(matches) != 1:
            raise AssertionError(f"Missing or ambiguous action: {label}")
        left, top, right, bottom = map(int, re.findall(r"\d+", matches[0].get("bounds")))
        self.tap((left + right) // 2, (top + bottom) // 2)

    def gesture(self, label, command, expected, focus=A, clicked=None, horizontal=False):
        self.shell("log -t ReaderProbe start-sample")
        output = self.shell(command)
        if command.startswith("am instrument") and "INSTRUMENTATION_CODE: -1" not in output:
            raise AssertionError(output)
        time.sleep(.6)
        self.check(label, focus)
        log = self.shell("logcat -d -v brief -s ReaderProbe")
        if "start-sample" not in log:
            raise AssertionError("Missing input evidence")
        self.steps[self.prefix + label]["events"] = check_streams(
            log.rsplit("start-sample", 1)[1], expected, self.baseline, clicked, horizontal)

    def swipe(self, label, x=620, focus=A, paired=True):
        self.gesture(label, f"input -d 0 swipe {x} 1250 {x} 540 610",
                     {A: "021", B: "021"} if paired else {focus: "021"}, focus)

    def fullscreen_zoom(self):
        self.launch("PARALLEL", fullscreen=True)
        self.tap(1900, 670)
        self.check("focus neighbor", B)
        self.menu(640, 22, "临时放大")
        self.tiles = (A,)
        enlarged = lambda w: w[A]["corners"][2] > 2450
        self.check("zoom", A, condition=enlarged)
        self.shell("log -t ReaderNavigation sample-back")
        self.tap(1280, 22)
        qa.wait_for("window menu", lambda: self.focus() == qa.HOST)
        self.shell("input -d 0 keyevent BACK")
        self.check("back dismisses menu", A, condition=enlarged)
        before = self.shell("logcat -d -v brief -s ReaderNavigation")
        if "sample-back" not in before or " back task=" in before.rsplit("sample-back", 1)[1]:
            raise AssertionError("Menu dismissal also sent Back to a reader")
        self.shell("input -d 0 keyevent BACK")
        self.check("back stays enlarged", A, condition=enlarged)
        log = self.shell("logcat -d -v brief -s ReaderNavigation")
        received = re.findall(r"(\S+) back task=(\d+)", log.rsplit("sample-back", 1)[-1])
        if "sample-back" not in log or received != [(A, str(self.baseline[A][1]))]:
            raise AssertionError(f"Expected a single Back in enlarged A: {log}")
        self.tap(180, 1690)
        self.tiles = (A, B)
        self.check("restore keeps fullscreen", B, condition=lambda w: w[A]["corners"][2] < 1300)

    def custom_viewport(self):
        if self.mode == "WORKBENCH_WINDOWS":
            self.menu(636, 72, "宽屏")
            self.check("wide A", A, condition=lambda w: w[A]["width"] == 1702
                       and w[B]["width"] == 850)
            self.tap(2200, 670)
            before = self.check("focus narrow B", B, condition=lambda w: w[A]["corners"][0] == 0)
            self.menu(849, 72, "临时放大")
        else:
            self.shell("input -d 0 swipe 1280 890 1800 890 725")
            self.check("7 to 3", A, condition=lambda w: 1760 < w[A]["corners"][2] < 1780)
            self.tap(2120, 670)
            before = self.check("focus narrow B", B)
            self.menu(885, 72, "放大窗口")
        self.check("zoom wide A", A, condition=lambda w: w[A]["corners"][2] > 2100)
        self.tap(180, 1690)
        self.check("restore custom viewport", B,
                   condition=lambda w: all(w[p]["corners"] == before[p]["corners"] for p in before))

    def grouped_canvas(self):
        self.launch("OPEN_CANVAS", grouped=True)
        self.tap(620, 1300)
        self.check("focus second member", C)
        self.menu(1920, 72, "放大窗口")
        self.check("enlarge neighbor", B, condition=lambda w: w[B]["corners"][0] < 450)
        self.tap(180, 1690)
        self.check("return to second member", C, condition=lambda w: w[B]["corners"][0] > 1200)

    def interrupt_ribbon(self, name, start, end):
        def visible(view, state):
            tree = self.shell(f"dumpsys activity {qa.HOST}/cn.paperfly.workbench.StageActivity")
            return re.search(view + r"\{\S+ " + state, tree)

        def pauses():
            log = self.shell("logcat -b events -d -s wm_on_paused_called")
            return log.count("cn.paperfly.workbench.StageActivity")

        # An empty relay briefly pauses the host, then finishes without importing anything.
        # Keep the pointer down until the actual views (not just diagnostics) have recovered.
        before = pauses()
        try:
            self.shell(f"input -d 0 motionevent DOWN {start}; input -d 0 motionevent MOVE {end}")
            view, state = ("ResizeVeilOverlay", "V") if name == "resize" else ("HyperRibbonDividers", "G")
            qa.wait_for(name + " preview", lambda: visible(view, state))
            self.shell(f"am start --display 0 -n {qa.HOST}/cn.paperfly.workbench.ShareRelayActivity")
            qa.wait_for(name + " paused", lambda: pauses() > before)
            qa.wait_for(name + " restored", lambda: visible("HyperRibbonDividers", "V")
                        and visible("ResizeVeilOverlay", "G") and self.focus() in self.members)
        finally:
            self.shell(f"input -d 0 motionevent CANCEL {end}")

    def ribbon_entry(self):
        self.mode = "WORKBENCH_WINDOWS"
        self.prefix = "ribbon entry "
        self.baseline, self.tiles, self.fullscreen, self.members = {}, (), False, (A,)
        definition = json.loads(workspace(self.mode))
        definition["current"]["cards"] = definition["current"]["cards"][:1]
        definition["menuPreferences"]["workspaceMode"] = "STAGE"
        self.shell("log -t WorkbenchLoad comparison-start")
        self.device.launch(json.dumps(definition))
        qa.wait_for("stage reader", lambda: self.focus() == A)
        self.tap(155, 95)
        self.host.menu_action("连排分屏，")

        def check_panes(label, focus=None, portrait=False, **kwargs):
            windows = self.check(label, focus, portrait, **kwargs)
            # Scene diagnostics can predate a static app's next frame. Check the actual
            # VirtualDisplay, including after closing C, without forcing another save.
            for pane in windows.values():
                display = int(pane["display"])
                width = round(pane["width"])
                height = self.steps[self.prefix + label]["size"][1]
                if pane["corners"][1] != 0 or pane["corners"][5] != height:
                    raise AssertionError(f"{label} pane does not fill scene height {height}: {pane['corners']}")

                def matches():
                    size = self.shell(f"wm size -d {display}")
                    match = re.search(r"Physical size: (\d+)x(\d+)", size)
                    return match and abs(int(match[1]) - width) <= 1 and int(match[2]) == height

                qa.wait_for(f"{label} display {display} size {width}x{height}", matches)
            return windows

        single = check_panes("one live pane", A, condition=lambda w:
                            w[A]["corners"][:2] == [0, 0] and abs(w[A]["corners"][2] - 1276) <= 1)
        left = single[A]["corners"]
        self.tap(1900, 880)
        self.host.picker_button("关闭")
        check_panes("cancel keeps the slot", A, condition=lambda w: w[A]["corners"] == left)
        self.tap(1900, 880)
        self.host.picker_button("对照 B，添加应用")
        self.members = (A, B)

        def pair(windows, width):
            a, b = windows[A], windows[B]
            return (a["corners"][0] == 0 and b["corners"][2] == width
                    and abs(a["corners"][2] - (width / 2 - 4)) <= 1
                    and abs(b["corners"][0] - (width / 2 + 4)) <= 1
                    and abs(a["width"] - b["width"]) < 2)

        check_panes("fill right pane", B, condition=lambda w: pair(w, 2560) and w[A]["corners"] == left)
        self.shell("input -d 0 swipe 1280 880 1540 880 730")
        check_panes("complementary pair", condition=lambda w:
                    w[A]["width"] == 1702 and w[B]["width"] == 850)
        self.shell("input -d 0 swipe 1707 880 1447 880 730")
        check_panes("drag back to equal pair", condition=lambda w: pair(w, 2560))
        for name, start, end in [("resize", "1280 880", "1530 880"), ("lift", "636 72", "1670 160")]:
            self.interrupt_ribbon(name, start, end)
            check_panes(name + " interrupted", condition=lambda w: pair(w, 2560))
        self.menu(1280, 880, "交换左右位置")
        check_panes("swap pair", condition=lambda w: w[B]["x"] < w[A]["x"])
        self.menu(1280, 880, "交换左右位置")
        check_panes("restore pair order", condition=lambda w: pair(w, 2560))
        self.shell("wm user-rotation lock 1")
        check_panes("portrait pair", portrait=True, condition=lambda w: pair(w, 1800))
        self.menu(900, 1240, "同步滑动")
        check_panes("portrait divider menu", portrait=True, condition=lambda w: pair(w, 1800))
        self.shell("wm user-rotation lock 0")
        check_panes("landscape pair", condition=lambda w: pair(w, 2560))
        self.tap(636, 72)
        self.action("添加应用")
        self.host.picker_button("对照 C，添加应用")
        self.members = (A, B, C)
        check_panes("append third", C, condition=lambda w: w[A]["x"] < w[B]["x"] < w[C]["x"]
                   and all(abs(v["width"] - 768) < 2 for v in w.values())
                   and all(abs(w[right]["corners"][0] - w[left]["corners"][2] - 8) <= 1
                           for left, right in ((A, B), (B, C))))
        self.menu(2056, 72, "关闭此应用")
        self.members = (A, B)
        self.baseline = {pkg: self.baseline[pkg] for pkg in self.members}
        check_panes("return to pair", condition=lambda w: pair(w, 2560))
        self.launch(self.mode, fullscreen=True)
        check_panes("two equal panes", condition=lambda w: pair(w, 2560))
        self.shell("wm user-rotation lock 1")
        check_panes("two portrait panes", portrait=True, condition=lambda w: pair(w, 1800))
        self.shell("wm user-rotation lock 0")
        check_panes("restore two panes", condition=lambda w: pair(w, 2560))

    def ribbon_replace(self):
        self.launch("WORKBENCH_WINDOWS", open_label="open for replacement")
        self.shell("input -d 0 swipe 1280 880 1540 880 730")
        before = self.check("unequal panes before replacement", condition=lambda w:
                            w[A]["width"] == 1702 and w[B]["width"] == 850)
        _, task, card = self.baseline[B]
        right = round(before[B]["x"] + before[B]["width"] / 2)
        self.tap(right, 72)
        self.action("替换应用")
        self.host.menu_action("对照 C，替换应用")
        self.members = (A, C)
        self.baseline = {A: self.baseline[A]}
        self.check("replace narrow pane", C, condition=lambda w:
                   w[C]["cardId"] == card and w[C]["corners"] == before[B]["corners"]
                   and w[A]["corners"] == before[A]["corners"])
        records = qa.tasks(self.shell("dumpsys activity activities"), READERS)
        if records.get(B) != [(0, task)]:
            raise AssertionError(f"Replaced task did not return to the background: {records}")

    def ribbon_dock(self):
        self.launch("WORKBENCH_WINDOWS", open_label="open for Dock drops")

        def dropped(label, focus):
            self.tap(66, 1690)
            tree_cmd = f"dumpsys activity {qa.HOST}/cn.paperfly.workbench.StageActivity"
            x, y = qa.wait_for(label + " Dock tile", lambda: pinned_dock_center(self.shell(tree_cmd), focus))
            target = 1710 if focus == C else x
            self.shell(f"input -d 0 swipe {x} {y} {target} 890 750")
            self.check(label, focus, condition=lambda windows:
                       windows[A]["x"] < windows[C]["x"] < windows[B]["x"]
                       and all(abs(w["width"] - 768) < 2 for w in windows.values()))
            tree = self.shell(tree_cmd)
            if not re.search(r"DockDragOverlay\{\S+ G", tree):
                raise AssertionError(f"Drag overlay still visible after {label}")

        self.members = (A, B, C)
        dropped("drag in third pane", C)
        dropped("drag existing pane", A)
        self.shell("wm user-rotation lock 1; sleep .1; wm user-rotation lock 0")
        self.check("rapid rotation keeps all panes", condition=lambda w:
                   w[A]["x"] < w[C]["x"] < w[B]["x"] and all(abs(v["width"] - 768) < 2 for v in w.values()))
        self.shell("input -d 0 swipe 1280 72 385 156 760")
        self.check("lift middle pane to first", C, condition=lambda w:
                   w[C]["x"] < w[A]["x"] < w[B]["x"] and all(abs(v["width"] - 768) < 2 for v in w.values()))

    def unavailable_ribbon(self):
        self.launch("WORKBENCH_WINDOWS", open_label="open for unavailable target")
        self.tap(1900, 670)
        before = self.check("before outage", B)
        self.menu(636, 72, "临时放大")
        self.check("zoom before outage", A, condition=lambda w: w[A]["corners"][2] > 2100)
        name = self.prefix + "restore from menu with A unavailable"

        def restored():
            xml = self.shell(f"run-as {qa.HOST} cat shared_prefs/workspace.xml")
            state = qa.scene(xml, apps={p: READERS[p] for p in self.members})
            tasks = qa.tasks(self.shell("dumpsys activity activities"), READERS)
            focus = self.focus()
            self.report["last"] = dict(step=name, state=state, tasks=tasks, focus=focus)
            if not state or state["mode"] != self.mode or state["full"] or focus != B:
                return False
            windows = state["windows"]
            # Disabling A can retire its task. B must retain its own display and task.
            return (tasks.get(B) == [self.baseline[B][:2]] and windows[B]["inputFocused"]
                    and not windows[A]["inputFocused"] and "暂不可用" in windows[A]["name"]
                    and all(windows[p][k] == before[p][k] for p in self.members
                            for k in ("component", "windowId", "cardId", "display", "corners")))

        # Only Reader A, installed by this script in the owned disposable AVD.
        try:
            self.shell(f"pm disable-user --user 0 {A}")
            qa.wait_for("no guest has focus", lambda: self.focus() == qa.HOST)
            self.menu(1280, 72, "回到原布局", unavailable=A)
            print(name, flush=True)
            qa.wait_for(name, restored)
            time.sleep(.5)
            if not restored():
                raise AssertionError("Ribbon lost focus or changed after restoration")
            self.steps[name] = self.report["last"]
        finally:
            with qa.cleanup_step(self.report, "enable reader A"):
                self.shell(f"pm enable --user 0 {A}")

    def tap_parallel_dock_app(self, package):
        tree_cmd = f"dumpsys activity {qa.HOST}/cn.paperfly.workbench.StageActivity"
        def locate():
            return pinned_dock_center(self.shell(tree_cmd), package, self.tiles)
        center = locate()
        if center is None:
            self.tap(64, 1592)  # Left half of the default handle on the 320 dpi fixture.
            center = qa.wait_for("tiled Dock app " + package, locate)
        self.tap(*center)

    def parallel(self):
        self.launch("PARALLEL")
        self.swipe("default off", paired=False)
        for name, end, duration in (("slide along divider", 1120, 260), ("hold divider", 882, 760)):
            self.shell(f"input -d 0 swipe 1280 882 1280 {end} {duration}")
            time.sleep(.55)  # Check after the double-tap window has closed.
            self.check(name, A, condition=lambda w: abs(w[A]["corners"][2] - 1276) < 12)
        self.menu(1280, 882, "同步滑动")
        self.gesture("tap", "input -d 0 tap 590 670", {A: "01"}, clicked=A)
        self.gesture("horizontal stays local", "input -d 0 swipe 415 660 863 660 450",
                     {A: "021"}, horizontal=True)
        self.gesture("short release cancels", "input -d 0 swipe 620 1140 620 1050 240",
                     {A: "021", B: "023"})
        self.swipe("left to right")
        self.swipe("right to left", 1900, B)
        for name, expected in (("two", {A: "0561"}), ("join", {A: "02561", B: "023"}),
                               ("cancel", {A: "023", B: "023"}), ("hold", {A: "021"})):
            self.gesture(name, f"am instrument -w -e gesture {name} {C}/{READER}.ReaderGestures", expected)
        self.swipe("resumed after cancel")
        self.shell("input -d 0 swipe 1280 880 1792 880 600")
        self.check("7 to 3", condition=lambda w: abs(w[A]["corners"][2] - 1788) < 12)
        self.swipe("unequal widths")
        self.shell("input -d 0 tap 1792 880; sleep .08; input -d 0 tap 1792 880")
        self.check("double tap resets", condition=lambda w: abs(w[A]["corners"][2] - 1276) < 12)
        self.menu(1280, 882, "同步滑动")
        self.swipe("turned off", paired=False)
        self.menu(1280, 882, "同步滑动")
        self.menu(640, 69, "固定此格")
        self.menu(1915, 69, "固定此格")
        self.tap_parallel_dock_app(C)
        self.check("both fixed refuse C")
        self.menu(1915, 69, "固定此格")
        self.tap_parallel_dock_app(C)
        self.members, self.tiles = (A, B, C), (A, C)
        self.check("C replaces B", C)
        self.swipe("replacement never inherits link", paired=False)
        self.tap(1910, 640)
        self.menu(640, 69, "临时放大")
        self.tiles = (A,)
        self.check("zoom", A, condition=lambda w: w[A]["corners"][2] > 2450)
        self.shell("wm user-rotation lock 1")
        self.check("rotate zoom", A, portrait=True)
        self.tap(178, 2443)
        self.tiles = (A, C)
        self.check("restore original focus", C, portrait=True,
                   condition=lambda w: w[C]["corners"][1] > 1100)
        self.shell("wm user-rotation lock 0")
        self.check("restore landscape", C, condition=lambda w: w[C]["corners"][0] > 1200)
        self.tap_parallel_dock_app(B)
        self.tiles = (A, B)
        self.check("B returns with original task", B)

    def stage_split_zoom(self, windows):
        # The non-fullscreen tablet fixture has a 48px status bar and 2px/dp.
        def right_menu(panes, label):
            left, top, right = panes[B]["corners"][:3]
            self.menu(round((left + right) / 2), round(top + 48 + 16), label)

        original = self.steps[self.prefix + "open"]["focus"]
        edge = windows[A]["corners"][2]
        right_menu(windows, "临时放大")
        enlarged = self.check("enlarged split member", B,
                              condition=lambda w: w[A]["corners"][2] < edge - 180)
        right_menu(enlarged, "回到原布局")
        restored = self.check("restored split member", original,
                              condition=lambda w: abs(w[A]["corners"][2] - edge) < 8)
        return round((restored[A]["corners"][2] + restored[B]["corners"][0]) / 2)

    def run(self):
        self.parallel()
        for mode, x, y in (("STAGE", None, 830), ("ONE_STEP", 959, 954),
                           ("WORKBENCH_WINDOWS", 1280, 882), ("OPEN_CANVAS", 636, 72)):
            windows = self.launch(mode)
            if mode == "STAGE":
                x = self.stage_split_zoom(windows)
            elif mode == "ONE_STEP":
                original = self.steps[self.prefix + "open"]["focus"]
                self.menu(x, y, "临时放大右侧窗口")
                panes = self.check("enlarged split member", B,
                                   condition=lambda w: w[A]["corners"][2] < x - 180)
                divider = round((panes[A]["corners"][2] + panes[B]["corners"][0]) / 2)
                self.menu(divider, y, "回到原布局")
                self.check("restored split member", original,
                           condition=lambda w: abs(w[A]["corners"][2] - x) < 8)
            self.menu(x, y, "同步滑动")
            self.swipe("linked")
            if mode == "ONE_STEP":
                self.shell("input -d 0 swipe 959 954 1262 954 570")
                self.check("split resize", condition=lambda w: abs(w[A]["corners"][2] - 1262) < 8)
                self.swipe("after resize")
            elif mode in ("WORKBENCH_WINDOWS", "OPEN_CANVAS"):
                self.tap(1900, 670)
                self.check("focus neighbor", B)
                if mode == "OPEN_CANVAS":
                    self.menu(x, y, "放大窗口")
                else:
                    self.menu(636, 72, "临时放大")
                self.check("expanded", A, condition=lambda w: w[A]["corners"][2] > 2100)
                self.swipe("no input into hidden peer", paired=False)
                self.tap(180, 1690)
                self.check("restore layout and focus", B,
                           condition=lambda w: 1250 < w[A]["corners"][2] < 1290)
                self.swipe("restore does not relink", paired=False)
                self.custom_viewport()
        self.fullscreen_zoom()
        self.grouped_canvas()
        self.ribbon_entry()
        self.ribbon_replace()
        self.ribbon_dock()
        self.unavailable_ribbon()


def run(folder, report):
    if not all(apk.is_file() for apk in (qa.APK, *APKS.values())):
        raise RuntimeError("Run ./gradlew :app:assembleDebug :reader:assembleDebug first")
    with qa.isolated_avd(folder, report, tuple(READERS)) as (device, host):
        device.shell("wm user-rotation lock 0")
        device.adb("install", "-r", str(qa.APK), timeout=90)
        for apk in APKS.values():
            device.adb("install", str(apk), timeout=90)
        Comparison(device, host, report).run()


if __name__ == "__main__":
    base = qa.ROOT / ".runtime/comparison-regression"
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
