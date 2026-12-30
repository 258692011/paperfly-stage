"""Run the multitasking smoke test on an isolated WorkbenchRegression36 AVD."""
import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
APK = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
PROBE_APK = ROOT / "validation/probe/build/outputs/apk/debug/probe-debug.apk"
PROBE = "cn.paperfly.workbench.probe"
AVD = "WorkbenchRegression36"
PORT = 5596
HOST = "cn.paperfly.workbench"
HOME = "com.google.android.apps.nexuslauncher"
SETTINGS = "com.android.settings"
CLOCK = "com.google.android.deskclock"
CONTACTS = "com.google.android.contacts"
FILES = "com.google.android.documentsui"
APPS = {
    SETTINGS: SETTINGS + "/com.android.settings.Settings",
    CLOCK: CLOCK + "/com.android.deskclock.DeskClock",
    CONTACTS: CONTACTS + "/com.android.contacts.activities.PeopleActivity",
}


def fixture(apps=None):
    cards = []
    for package, component in (APPS if apps is None else apps).items():
        cards.append(dict(id="qa-" + package, apps=[dict(component=component, id=component)],
                          focusedWindowId=component, paneWeights={component: 1}, axis=0,
                          freeform=False, placements={component: dict(
                              x=.08, y=.06, width=.84, height=.88, order=0)}))
    style = dict(backgroundStart=-15459029, backgroundMiddle=-14204855,
                 backgroundEnd=-15326927, portraitRailDp=112, landscapeRailDp=190,
                 maxRailFraction=.19, railRight=False, cardMode=1, primaryScale=1,
                 backgroundUri="", aspectRatio=16/9, wallpaperBackground=True,
                 topRailInPhonePortrait=False, railHidden=False)
    # Keep the recent-app count fixed for the floating Dock's exit button.
    options = dict(dockEntries=[], minimizedWindows=[], dockVisible=True, dockAutoHide=False,
                   recentApps=[PROBE + "/" + PROBE + ".ProbeActivity"])
    return json.dumps(dict(
        schemaVersion=23, saved=[], portraitChoices={}, displayProfiles={}, imeWidthCompat={},
        current=dict(id="current", name="QA", cards=cards, style=style, options=options),
        autoImportRecentApps=False, reloadAppPolicy="RESTORE_LAST",
        menuPreferences=dict(railKeepActive=False, workspaceFullscreen=False,
                             workspaceMode="STAGE", parallelMode=False, touchGesturesEnabled=True,
                             keepScreenOn=False, powerOverlay=False)))


def wait_for(label, probe, timeout=20):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        result = probe()
        if result:
            return result
        time.sleep(.4)
    raise RuntimeError("Timed out: " + label)


def owns_ports(pid):
    for port in (PORT, PORT + 1):
        result = subprocess.run(["lsof", "-nP", "-t", "-a", "-p", str(pid),
                                 f"-iTCP:{port}", "-sTCP:LISTEN"],
                                capture_output=True, text=True, timeout=5)
        if result.returncode or result.stdout.strip() != str(pid):
            return False
    return True


class Emulator:
    def __init__(self, process):
        self.process = process

    def adb(self, *args, data=None, timeout=20):
        if self.process.poll() is not None or not owns_ports(self.process.pid):
            raise RuntimeError("Lost ownership of emulator ports")
        return subprocess.run([SDK / "platform-tools/adb", "-H", "127.0.0.1", "-P", "5037",
                               "-s", f"emulator-{PORT}", *args], input=data, timeout=timeout,
                              check=True, text=True, stdout=subprocess.PIPE).stdout.strip()

    def shell(self, command, data=None):
        return self.adb("shell", "-T", command, data=data)

    def boot(self):
        def listening():
            if self.process.poll() is not None:
                raise RuntimeError("Emulator exited, see emulator.log")
            return owns_ports(self.process.pid)

        wait_for("own emulator ports", listening, 45)
        self.adb("wait-for-device", timeout=90)
        wait_for("boot", lambda: self.shell("getprop sys.boot_completed") == "1", 120)
        profile = self.shell("getprop ro.kernel.qemu; getprop ro.boot.qemu.avd_name; "
                             "getprop ro.build.version.sdk; wm size; wm density").splitlines()
        if profile != ["1", AVD, "36", "Physical size: 2560x1800", "Physical density: 320"]:
            raise RuntimeError(f"Unexpected AVD profile: {profile}")
        rotation = self.shell("settings get system accelerometer_rotation; "
                              "settings get system user_rotation").splitlines()
        if len(rotation) != 2 or rotation[0] not in ("0", "1") or rotation[1] not in ("0", "1", "2", "3"):
            raise RuntimeError("Cannot snapshot rotation")
        return rotation

    def prepare(self):
        self.shell("wm user-rotation lock 0")
        self.adb("install", "-r", str(APK), timeout=90)
        self.adb("install", str(PROBE_APK), timeout=90)
        self.shell(f"run-as {PROBE} sh -c 'mkdir -p files && touch files/exit-on-launch'")
        self.launch(fixture())

    def launch(self, workspace):
        self.shell(f"am force-stop {HOST}")
        self.shell(f"run-as {HOST} sh -c 'mkdir -p files && cat > files/workspaces.json'", workspace)
        self.shell(f"am start -n {HOST}/cn.paperfly.workbench.MainActivity")
        time.sleep(2)
        self.shell("sh", (ROOT / "app/src/main/assets/activate.sh").read_text())
        time.sleep(2)
        self.shell(f"am start -n {HOST}/cn.paperfly.workbench.MainActivity")


def tasks(dump, apps=None):
    """Only ActivityRecord history lines identify both task and actual owning display."""
    result = {}
    display = None
    for line in dump.splitlines():
        header = re.match(r"Display #(\d+) \(activities from top to bottom\):", line)
        if header:
            display = int(header[1])
        match = re.search(r"\* Hist\s+#\d+: ActivityRecord\{\S+ u0 ([\w.]+)/(\S+) t(\d+)\b", line)
        if display is None or not match:
            continue
        package, activity, task = match.groups()
        if package in (APPS if apps is None else apps) or package == PROBE or (package == HOST and activity.endswith(".StageActivity")):
            result.setdefault(package, set()).add((display, int(task)))
    return {key: sorted(values) for key, values in result.items()}


def workbench_recents(dump):
    """Count visible cards, including snapshots Android kept after the activity finished."""
    cards = []
    for entry in dump.split("* RecentTaskInfo #")[1:]:
        match = re.search(r"realActivity=\{" + re.escape(HOST) + r"/([^}]+)\}", entry)
        if match and "isExcluded=false" in entry:
            cards.append(match[1].rsplit(".", 1)[-1])
    return cards


def scene(xml, rejected=False, apps=None):
    # A cold start can expose the SharedPreferences file before its first write. The bounded
    # sampler must wait for a real scene, while still rejecting malformed, nonempty XML.
    if not xml.strip():
        return None
    prefs = {i.get("name"): i.text or i.get("value") for i in ElementTree.fromstring(xml)}
    entries = json.loads(prefs.get("live_scene", "[]"))
    windows = {w["component"].split("/")[0]: w for w in entries}
    if len(entries) != len(windows):
        return None
    failed = None
    if rejected:
        failed = windows.pop(PROBE, None)
        if not failed or failed["display"] != -1 or failed["focused"] or failed["inputFocused"]:
            return None
    if windows.keys() != (APPS if apps is None else apps).keys():
        return None
    return dict(rejected=failed, mode=prefs["live_mode"],
                full=prefs["live_fullscreen"] == "true",
                size=(int(prefs["scene_width"]), int(prefs["scene_height"])),
                add=json.loads(prefs["rail_add"]), windows=windows)


def identities(state, mode, focus, expected=None, full=False, portrait=False, cold=False):
    """Return the stable task/display mapping only for a fully consistent snapshot."""
    if not state or state["mode"] != mode or state["full"] != full:
        return None
    immersive = full or mode == "PC_DESKTOP"
    if state["size"] != ((1800, 2560) if portrait else (2560, 1800 if immersive else 1688)):
        return None
    windows = state["windows"]
    if focus not in APPS or (expected and focus != expected):
        return None
    if [p for p, w in windows.items() if w["inputFocused"]] != [focus]:
        return None
    if mode in ("STAGE", "ONE_STEP"):
        if [p for p, w in windows.items() if w["focused"]] != [focus]:
            return None
    if mode in ("PARALLEL", "OPEN_CANVAS"):
        if sorted(w["parallelTile"] for w in windows.values()) != [0, 1, 2]:
            return None
    active = {SETTINGS} if cold else set(APPS)
    records = state["tasks"]
    if set(records) != active | {HOST}:
        return None
    if any(len(items) != 1 for items in records.values()) or records[HOST][0][0] != 0:
        return None
    for package, w in windows.items():
        if (w["cardId"], w["component"], w["windowId"]) != ("qa-" + package, APPS[package], APPS[package]):
            return None
        if package in active:
            if w["display"] <= 0 or w["display"] != records[package][0][0]:
                return None
        elif w["display"] != -1:
            return None
    if len({windows[p]["display"] for p in active}) != len(active):
        return None
    return {p: items[0] for p, items in records.items()}


def initial_layout(state):
    # The mode flag can be saved before the old layout has animated out.
    windows = list(state["windows"].values())
    mode = state["mode"]
    if mode == "PC_DESKTOP":
        return (not state["add"]["visible"] and len({w["x"] for w in windows}) == len(windows)
                and all(1500 < w["width"] < 1550 and w["y"] > 80 for w in windows))
    if mode == "ONE_STEP":
        return sum(w["x"] > 1800 and w["width"] < 750 for w in windows) == 2
    if mode in ("WORKBENCH_WINDOWS", "OPEN_CANVAS"):
        return all(700 < w["width"] < 900 for w in windows)
    if mode == "PARALLEL":
        return all(1200 < w["width"] < 1300 for w in windows)
    return state["add"]["visible"] and any(w["width"] > 2000 for w in windows)


class Regression:
    def __init__(self, device, report):
        self.shell = device.shell
        self.report = report
        self.baseline = {}

    def focus(self):
        dump = self.shell("dumpsys window | grep mCurrentFocus")
        matches = re.findall(r"mCurrentFocus=Window\{\S+ u0 ([\w.]+)/", dump)
        return matches[0] if len(matches) == 1 else None

    def tasks(self):
        return tasks(self.shell("dumpsys activity activities"))

    def check(self, label, mode="STAGE", expected=None, *, condition=lambda s: True, rejected=False, **options):
        print(label, flush=True)

        def sample():
            xml = self.shell(f"run-as {HOST} sh -c 'if test -s shared_prefs/workspace.xml; "
                             "then cat shared_prefs/workspace.xml; fi'")
            state = scene(xml, rejected)
            self.report["last"] = state
            if not state:
                return None
            state.update(tasks=self.tasks(), focus=self.focus())
            current = identities(state, mode, state["focus"], expected, **options)
            if not current or not condition(state):
                return None
            if any(current.get(p) != ids for p, ids in self.baseline.items()):
                raise RuntimeError(f"Task or display changed at {label}: {current}")
            self.baseline = current
            return state

        # Recheck after animation and late opens. A single matching frame isn't enough.
        wait_for(label, sample)
        time.sleep(.8)
        stable = sample()
        if not stable:
            raise RuntimeError("Unstable state: " + label)
        self.report["steps"][label] = stable
        return stable

    def check_stage_recents(self):
        def single_stage():
            cards = workbench_recents(self.shell("dumpsys activity recents"))
            self.report["last_recents"] = cards
            return cards == ["StageActivity"]

        wait_for("a single workbench card in Recents", single_stage, timeout=5)

    def home_and_back(self):
        self.shell("input -d 0 keyevent HOME")
        handed_back = {p: [(0, ids[1])] for p, ids in self.baseline.items()}
        wait_for("launcher and task handoff", lambda: self.focus() == HOME and self.tasks() == handed_back)
        self.report["steps"]["home"] = handed_back
        self.shell(f"am start -n {HOST}/cn.paperfly.workbench.MainActivity")
        self.check("reclaimed", expected=CLOCK)
        self.check_stage_recents()

    def host_lists(self):
        # Shared focus can make uiautomator return the guest. Inspect Stage's own view tree.
        tree = self.shell(f"dumpsys activity {HOST}/cn.paperfly.workbench.StageActivity")
        if "View Hierarchy:" not in tree:
            raise RuntimeError("Stage hierarchy unavailable")
        return tree.count("android.widget.ScrollView{")

    def open_share(self, text):
        before = self.host_lists()
        self.shell(f"am start -n {HOST}/cn.paperfly.workbench.ShareRelayActivity -a android.intent.action.SEND "
                   f"-t text/plain --es android.intent.extra.TEXT {text}")
        wait_for("share target list", lambda: self.host_lists() == before + 1)
        time.sleep(.65)
        return before

    def cancel_share(self):
        before = self.open_share("RegressionProbe")
        # Wait for the entry animation and cancel on the backdrop, outside all recipients.
        self.shell("input tap 2000 970")
        wait_for("share list dismissed", lambda: self.host_lists() == before)
        self.check("share cancelled", expected=CLOCK)

    def transfer(self):
        self.check("cold transfer target", expected=SETTINGS, cold=True)
        self.shell(f"run-as {PROBE} rm files/exit-on-launch")
        # The probe is the second side card. Switch to Clock during its cold launch.
        self.open_share("CancelProbe")
        self.shell("input tap 1270 911; sleep .65; input tap 342 617; sleep .19; input tap 177 767")
        self.check("superseded transfer", expected=CLOCK)
        self.shell("input tap 177 940")
        self.check("probe selected", expected=PROBE)
        self.shell("input tap 610 591")
        wait_for("probe IME", lambda: "mInputShown=true" in self.shell("dumpsys input_method"))
        # The current primary comes last in the target picker.
        before = self.open_share("VerifyDelivery")
        self.shell("input tap 1270 1025; sleep .65; input tap 1430 515")
        wait_for("paste action dismissed", lambda: self.host_lists() == before)
        self.check("paste focus", expected=PROBE)
        ui = self.shell("rm -f /data/local/tmp/wb-ui.xml && "
                        "uiautomator dump /data/local/tmp/wb-ui.xml >/dev/null && "
                        "cat /data/local/tmp/wb-ui.xml")
        editors = [n.get("text") for n in ElementTree.fromstring(ui).iter("node")
                   if n.get("package") == PROBE and n.get("class") == "android.widget.EditText"]
        if editors != ["VerifyDelivery"]:
            raise RuntimeError("Expected exactly one paste in the probe editor")
        self.report["probe_paste_verified"] = True

    def menu_action(self, prefix):
        """Locate the actual control after layout changes, including scrollable phone menus."""
        wait_for("stage menu", lambda: self.focus() == HOST)
        for _ in range(3):
            tree = self.shell("uiautomator dump /data/local/tmp/wb-menu.xml >/dev/null && "
                              "cat /data/local/tmp/wb-menu.xml && rm /data/local/tmp/wb-menu.xml")
            nodes = [n for n in ElementTree.fromstring(tree).iter("node") if n.get("package") == HOST]
            matches = [n for n in nodes if n.get("content-desc", "").startswith(prefix)]
            if len(matches) == 1:
                x, y, right, bottom = map(int, re.findall(r"\d+", matches[0].get("bounds")))
                if right > x and bottom > y:
                    self.shell(f"input -d 0 tap {(x+right)//2} {(y+bottom)//2}")
                    time.sleep(.7)
                    return
            scroll = next((n for n in nodes if n.get("scrollable") == "true"), None)
            if scroll is None:
                break
            x, y, right, bottom = map(int, re.findall(r"\d+", scroll.get("bounds")))
            self.shell(f"input -d 0 swipe {(x+right)//2} {bottom-50} {(x+right)//2} {y+50} 400")
        raise AssertionError(f"Menu item unavailable: {prefix}")

    def picker_button(self, label):
        wait_for("picker focus", lambda: self.focus() == HOST)

        def locate():
            ui = self.shell("rm -f /data/local/tmp/wb-ui.xml && "
                            "uiautomator dump /data/local/tmp/wb-ui.xml >/dev/null && "
                            "cat /data/local/tmp/wb-ui.xml")
            root = ElementTree.fromstring(ui)
            if root.find(".//node[@text='添加应用']") is None:
                return None
            for node in root.iter("node"):
                if node.get("package") == HOST and node.get("content-desc") == label:
                    x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                    return (x+right)//2, (y+bottom)//2
            return None

        x, y = wait_for(label, locate)
        self.shell(f"input tap {x} {y}")

    def missing_task(self):
        def select_card(state, package):
            corners = state["windows"][package]["corners"]
            x = round((corners[0] + corners[4]) / 2)
            y = round((corners[1] + corners[5]) / 2)
            self.shell(f"input tap {x} {y}")

        self.check("cold probe", expected=SETTINGS, cold=True)
        self.shell(f"run-as {PROBE} rm files/exit-on-launch")
        self.shell("input tap 177 767; sleep .13; input tap 177 940")
        running = self.check("probe running", expected=PROBE)
        select_card(running, CLOCK)
        paused = self.check("probe moved to rail", expected=CLOCK)
        time.sleep(1.6)
        # This disposable app is installed by this run. Never stop a user's app to simulate task loss.
        self.shell(f"am force-stop {PROBE}")
        wait_for("probe task removed", lambda: PROBE not in self.tasks())
        display, task = self.baseline.pop(PROBE)
        select_card(paused, PROBE)
        self.check("recovered on original display", expected=PROBE)
        new_display, new_task = self.baseline[PROBE]
        if display != new_display or task == new_task:
            raise RuntimeError("Expected only the missing task to change identity")
        log = self.shell("logcat -d -s WorkbenchLive")
        restored = f"RAIL_EMPTY_RESTORE display={display} task={new_task}"
        if log.count(restored) != 1 or f"CLOSE display={display} " in log:
            raise RuntimeError("Expected exactly one in-place recovery without a window close")
        self.report["recovered_probe"] = dict(display=display, old_task=task, new_task=new_task)

    def reject_launch(self, primary):
        self.shell("input tap 2220 1370")
        self.picker_button("工作台验证，添加应用")

        def failed():
            log = self.shell("logcat -d -s WorkbenchLoad")
            start = re.search(r"START id=(\d+) rebind=false " + re.escape(PROBE + "/"), log)
            if start and f"OPENED id={start[1]} ok=false" in log[start.end():]:
                self.report["rejected_open"] = log[start.start():].splitlines()
                return True
            return False

        wait_for("probe launch rejected", failed)
        self.check("failed launch retains primary", "ONE_STEP", primary, rejected=True)

    def run(self):
        self.check("lazy launch", expected=SETTINGS, cold=True)
        self.check_stage_recents()
        self.shell("input tap 177 767; sleep .13; input tap 177 940")
        self.check("last selection wins", expected=FILES if FILES in APPS else CONTACTS,
                   condition=lambda s: s["add"]["visible"])
        self.report["cold_open"] = self.shell("logcat -d -s WorkbenchLoad WorkbenchScene").splitlines()
        self.shell("input tap 170 1123")
        self.picker_button("关闭")
        wait_for("picker dismissed", lambda: self.focus() in APPS)
        self.shell("input tap 170 940")
        self.check("picker dismissed and switched", expected=SETTINGS)
        self.shell("input tap 231 98; sleep .6")
        self.menu_action("主窗比例：全屏")
        self.shell("input -d 0 keyevent BACK")
        self.check("fullscreen", expected=SETTINGS, full=True)
        self.shell("wm user-rotation lock 1")
        self.check("portrait", expected=SETTINGS, full=True, portrait=True)
        self.shell("input tap 90 1110")
        self.check("portrait swap", expected=CLOCK, full=True, portrait=True)
        self.shell("input tap 82 2495; sleep .6")
        self.menu_action("主窗比例：16:9")
        self.shell("input -d 0 keyevent BACK; sleep 1; wm user-rotation lock 0")
        self.check("landscape restored", expected=CLOCK)
        self.home_and_back()
        self.cancel_share()

        for mode, label in (("PC_DESKTOP", "PC 多窗口"), ("PARALLEL", "多任务平铺"), ("WORKBENCH_WINDOWS", "连排分屏"),
                            ("OPEN_CANVAS", "全景屏"), ("ONE_STEP", "怀旧服")):
            self.shell("input tap 155 95; sleep .6")
            self.menu_action(label + "，")
            state = self.check(mode, mode, condition=initial_layout)
            ordered = sorted(state["windows"], key=lambda p: state["windows"][p]["x"])
            if mode == "WORKBENCH_WINDOWS":
                left = ordered[0]
                width = state["windows"][left]["width"]
                self.shell("input swipe 887 880 1150 880 700")
                self.check("divider resized", mode, left,
                           condition=lambda s: s["windows"][left]["width"] > width + 100)
            elif mode == "OPEN_CANVAS":
                self.shell("input tap 1280 73; sleep .6; input tap 1450 354")
                self.check("expanded middle tile", mode, ordered[1],
                           condition=lambda s: s["windows"][ordered[1]]["width"] > 2000)
            elif mode == "ONE_STEP":
                side = min((p for p in APPS if not state["windows"][p]["focused"]),
                           key=lambda p: state["windows"][p]["y"])
                self.shell("input tap 2200 430")
                self.check("one-step swap", mode, side)
                self.reject_launch(side)
                break
            if mode == "PARALLEL":
                # On the 320 dpi fixture the right half of the 80 dp handle exits directly.
                self.shell("input -d 0 tap 144 1592")
            elif mode == "PC_DESKTOP":
                # Open the integrated taskbar Start menu and return to Stage Manager.
                self.shell("input tap 1053 1752; sleep .6")
                self.menu_action("切回台前")
            else:
                self.shell("input tap 69 1690; sleep .5; input tap 1552 1668")
            self.check("exit " + mode, condition=initial_layout)


def crash_events(log, extra_packages=()):
    # API 36 am_crash and am_anr both put the process name in the third field.
    packages = {*APPS, HOST, PROBE, *extra_packages}
    failures = []
    for line in log.splitlines():
        event = re.search(r"\bam_(?:crash|anr)\s*:\s*\[\d+,\d+,([^,]+),", line)
        if event and event[1].split(":")[0] in packages:
            failures.append(line)
    return failures


@contextmanager
def cleanup_step(report, label):
    # The primary exception must propagate even when the emulator has gone away.
    try:
        yield
    except Exception as error:
        report.setdefault("cleanup_errors", {})[label] = str(error)


@contextmanager
def isolated_avd(folder, report, temporary_packages):
    """Only install temporary packages after proving ownership and checking they were absent."""
    with (folder / "emulator.log").open("w") as log:
        process = subprocess.Popen([SDK / "emulator/emulator", "-avd", AVD, "-port", str(PORT),
                                    "-read-only", "-no-snapshot", "-no-window", "-no-audio",
                                    "-gpu", "swiftshader_indirect"], stdout=log, stderr=log)
        try:
            device = Emulator(process)
            rotation = device.boot()
            report["rotation"] = rotation
            regression = Regression(device, report)
            wait_for("unlocked launcher", lambda: regression.focus() == HOME)
            report["initial_focus"] = HOME
            for package in temporary_packages:
                if device.shell(f"pm list packages {package}"):
                    raise RuntimeError(f"Use a clean test AVD without {package} installed")
            try:
                device.shell("logcat -b events -b main -c")
                yield device, regression
            finally:
                with cleanup_step(report, "events"):
                    events = device.shell("logcat -b events -d -s am_anr am_crash")
                    report["failures"] = crash_events(events, temporary_packages)
                with cleanup_step(report, "home"):
                    device.shell("input -d 0 keyevent HOME")
                with cleanup_step(report, "rotation"):
                    device.shell(f"settings put system user_rotation {rotation[1]} && "
                                 f"settings put system accelerometer_rotation {rotation[0]}")
                for package in temporary_packages:
                    with cleanup_step(report, "uninstall " + package):
                        if device.shell(f"pm list packages {package}") == f"package:{package}":
                            device.adb("uninstall", package)
            if report.get("failures"):
                raise RuntimeError("Crash or ANR detected")
        finally:
            with cleanup_step(report, "emulator"):
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=15)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait()
    if report.get("cleanup_errors"):
        raise RuntimeError("Incomplete cleanup: " + ", ".join(report["cleanup_errors"]))


def run(folder, report, *, transfer=False, missing_task=False):
    if not APK.is_file() or not PROBE_APK.is_file():
        raise RuntimeError("Run ./gradlew :app:assembleDebug :probe:assembleDebug first")
    with isolated_avd(folder, report, (PROBE,)) as (device, regression):
        device.prepare()
        if missing_task:
            regression.missing_task()
        elif transfer:
            regression.transfer()
        else:
            regression.run()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    profiles = parser.add_mutually_exclusive_group()
    profiles.add_argument("--files", action="store_true", help="Probe DocumentsUI instead of Contacts")
    profiles.add_argument("--transfer", action="store_true", help="Cancel a cold transfer and verify paste in the probe")
    profiles.add_argument("--missing-task", action="store_true", help="Recover a terminated paused probe in place")
    args = parser.parse_args()
    if args.transfer or args.missing_task:
        del APPS[CONTACTS]
        APPS[PROBE] = PROBE + "/" + PROBE + ".ProbeActivity"
    elif args.files:
        del APPS[CONTACTS]
        APPS[FILES] = FILES + "/com.android.documentsui.LauncherActivity"
    base = ROOT / ".runtime/mode-regression"
    base.mkdir(parents=True, exist_ok=True)
    folder = Path(tempfile.mkdtemp(dir=base))
    print(folder, flush=True)
    report = {"steps": {}, "passed": False, "apps": list(APPS)}
    try:
        run(folder, report, transfer=args.transfer, missing_task=args.missing_task)
        report["passed"] = True
        print("PASS")
    except Exception as error:
        report["error"] = str(error)
        raise
    finally:
        (folder / "report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False))
