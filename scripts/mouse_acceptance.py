#!/usr/bin/env python3
"""Replay one ordinary PC mouse session on a prepared, isolated Android emulator."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager, nullcontext
from threading import Event
import json
import math
from pathlib import Path
import re
import statistics
import subprocess
import sys
import tempfile
import time
from xml.etree import ElementTree

from mouse_trace import GESTURES, read_drag
from mouse_verdict import FIELDS, PACKAGES, TARGETS, Unverified, roundtrip_verdict, verdict, windows

HOST = "cn.paperfly.workbench"
NAME = "Workbench QA Mouse"


def move_timing(output, target, system_input=False):
    """Keep the system input boundary distinct from direct Activity dispatch."""
    field = "systemDispatch" if system_input else "moveDispatch"
    lines = re.findall(rf"^INSTRUMENTATION_RESULT: {field}=(.+)$", output, re.M)
    if len(lines) != 1:
        raise Unverified("missing or ambiguous MOVE dispatch trace")
    pairs = json.loads(lines[0])
    samples = target["moveSamples"]
    if (not isinstance(pairs, list) or len(pairs) != 2 * 86 or any(type(v) is not int for v in pairs)
            or not samples or len(samples) != target["moves"] or len(target["events"]) != 2):
        raise Unverified("incomplete MOVE trace")
    down, up = (e[1] for e in target["events"])
    sent = {}
    last = down
    for event, dispatch in zip(pairs[::2], pairs[1::2]):
        if not last < event <= dispatch <= up:
            raise Unverified("invalid MOVE dispatch order")
        sent[event] = dispatch
        last = dispatch
    # Android can batch or resample a MOVE. Never pair by index or nearest time.
    delays = []
    last_event = last_arrival = down
    for event, arrival, x in samples:
        if (any(type(v) is not int for v in (event, arrival, x))
                or not last_event < event <= arrival <= target["time"] or arrival < last_arrival
                or (event in sent and sent[event] > arrival)):
            raise Unverified("invalid MOVE receipt order")
        if event in sent:
            delays.append(arrival - sent[event])
        last_event, last_arrival = event, arrival
    if not delays or min(s[2] for s in samples) != target["minDragX"]:
        raise Unverified("missing MOVE timestamp matches or leftward excursion")
    if system_input:
        draws = target.get("moveDraws")
        if not isinstance(draws, list) or len(draws) != len(samples):
            raise Unverified("missing slider draw samples")
        rendered = []
        last_draw = down
        for index, ((event, arrival, _), draw) in enumerate(zip(samples, draws)):
            # The control records only the latest MOVE. A later receipt
            # supersedes that sample before any subsequent draw.
            until = samples[index + 1][1] if index + 1 < len(samples) else target["time"]
            if type(draw) is not int or (draw and not max(arrival, last_draw) <= draw <= until):
                raise Unverified("invalid slider draw time")
            if draw:
                last_draw = draw
                if event in sent:
                    rendered.append(draw - sent[event])
        if not rendered:
            raise Unverified("no matched slider draw")
        return dict(sent=len(sent), received=len(samples), matched=len(delays),
                    systemToAppMedianMs=statistics.median(delays), drawn=len(rendered),
                    systemToDrawMedianMs=statistics.median(rendered))
    return dict(sent=len(sent), received=len(samples), matched=len(delays),
                driverWaitMedianMs=statistics.median(d - t for t, d in sent.items()),
                dispatchToAppMedianMs=statistics.median(delays))


def route(dump):
    match = re.search(r"  Device (\d+): " + NAME + r"\n((?:    .*\n)+)", dump)
    if not match:
        raise Unverified("test mouse not registered")
    device, block = match.groups()
    display = re.search(r"\n      DisplayId: (\d+)\n", block)
    if not display or not re.search(r"AssociatedDisplayUniqueIdByPort: overlay:\d+\n", block):
        raise Unverified("mouse not assigned to simulated external screen")
    if int(display[1]) <= 0:
        raise Unverified("not an external display")
    return int(device), int(display[1])


def position(dump, device):
    # InputDispatcher can print several devices on one window line. Isolate the
    # requested state before looking for a pointer, even when its hover list is empty.
    pattern = r"name='[^'\n]* cn\.paperfly\.workbench',.*?mDeviceStates=(.*)"
    for states in re.findall(pattern, dump):
        for state in re.split(r"\],\s*(?=-?\d+:\[)", states):
            if not state.startswith(f"{device}:["):
                continue
            match = re.search(r"hoveringPointers=\[Pointer\(id=0, MOUSE\) at \(([\d.]+), ([\d.]+)\)", state)
            if match:
                return tuple(float(v) for v in match.groups())
    raise Unverified("cannot verify system cursor over Workbench")


class Session:
    def __init__(self, serial, folder):
        self.adb = ["adb", "-s", serial]
        self.folder = folder
        self.mouse = None
        self.commands = []
        self.last = None

    def shell(self, *args):
        return subprocess.check_output(self.adb + ["shell", *args], timeout=8, text=True)

    def snapshot(self):
        result = {}
        for key, pkg in PACKAGES.items():
            raw = self.shell("dumpsys", "activity", pkg, "mouse-state")
            records = re.findall(r"^\s*MOUSE_STATE (.+)$", raw, re.M)
            if len(records) != 1:
                raise Unverified("expected one live activity for " + pkg)
            result[key] = json.loads(records[0])
        windows(result)
        return result

    def check_desktop(self, size):
        if self.shell("getprop", "ro.kernel.qemu").strip() != "1":
            raise Unverified("use an isolated emulator")
        root = ElementTree.fromstring(self.shell("run-as", HOST, "cat", "shared_prefs/workspace.xml"))
        if root.findtext("./string[@name='live_mode']") != "PC_DESKTOP":
            raise Unverified("open PC desktop first")
        sizes = {item.get("name"): item.get("value") for item in root.findall("./int")}
        actual = [int(sizes["scene_" + k]) for k in ("width", "height")]
        if size != actual:
            raise Unverified("desktop size differs from plan")
        scene = json.loads(root.findtext("./string[@name='live_scene']"))
        state = self.snapshot()
        expected = {v["pkg"]: v["display"] for v in state.values()}
        if len(scene) != 2 or {v["component"].split("/")[0]: v["display"] for v in scene} != expected:
            raise Unverified("desktop must contain only Mouse A and Mouse B")
        if NAME in self.shell("dumpsys", "input"):
            raise Unverified("another test mouse is present")
        self.last = state

    def prepare(self, size):
        self.check_desktop(size)
        self.mouse = subprocess.Popen(self.adb + ["shell", "-T", "uinput", "-"],
                                      stdin=subprocess.PIPE, text=True)
        self.emit(command="register", name=NAME, vid=1155, pid=6502, bus="bluetooth",
                  configuration=[dict(type=100, data=[1, 2]), dict(type=101, data=[272, 273]),
                                 dict(type=102, data=[0, 1, 8])])
        deadline = time.monotonic() + 8
        while True:
            try:
                self.route = route(self.shell("dumpsys", "input"))
                break
            except Unverified:
                if self.mouse.poll() is not None or time.monotonic() >= deadline:
                    raise
                time.sleep(.15)
        self.inject(2, 0, 1)
        time.sleep(.25)
        return dict(builds=self.builds(), device=self.route[0], display=self.route[1], size=size,
                    sdk=self.shell("getprop", "ro.build.version.sdk").strip(),
                    path="uinput-overlay", initial=self.last)

    def builds(self, *extras):
        builds = {}
        for pkg in [HOST, *PACKAGES.values(), *extras]:
            apk = self.shell("pm", "path", pkg).strip().removeprefix("package:")
            if not re.fullmatch(r"/data/app/[-a-zA-Z0-9/_.=~]+/base.apk", apk):
                raise Unverified("expected a single debug APK")
            builds[pkg] = self.shell("sha256sum", apk).split()[0]
        return builds

    def emit(self, **command):
        self.commands.append([time.monotonic_ns(), command])
        self.mouse.stdin.write(json.dumps(dict(id=2, **command)) + "\n")
        self.mouse.stdin.flush()

    def inject(self, *events):
        self.emit(command="inject", events=[*events, 0, 0, 0])

    def check_route(self):
        dump = self.shell("dumpsys", "input")
        if route(dump) != self.route or f"Pointer Display ID: {self.route[1]}\n" not in dump:
            raise Unverified("mouse route changed")
        return dump

    def aim(self, x, y):
        # Only move the virtual mouse. Never adjust Android's speed or force display routing.
        for attempt in range(9):
            px, py = position(self.check_route(), self.route[0])
            dx, dy = x - px, y - py
            if math.hypot(dx, dy) <= 5:
                return px, py
            scale = min(.44, 120 / math.hypot(dx, dy))
            self.inject(2, 0, round(dx * scale), 2, 1, round(dy * scale))
            time.sleep(.12)
        raise Unverified("cannot reach requested cursor position")

    def capture_drag(self, dump, count):
        # Only read our temporary uinput mouse node. Never read keyboards or other devices.
        node = re.search(r"\n    \d+: " + NAME + r"\n      Classes: CURSOR \| EXTERNAL\n"
                         r"      Path: (/dev/input/event\d+)\n      Enabled: true\n"
                         r"      Descriptor: [^\n]+\n      Location: uinput:2:1155:6502\n", dump)
        if not node:
            raise Unverified("cannot verify virtual mouse node")
        proc = subprocess.Popen(self.adb + ["shell", "timeout", "8", "getevent", "-qt", "-c",
                                           str(2 * count), node[1]], stdout=subprocess.PIPE, text=True)
        time.sleep(.15)
        return proc

    def step(self, record, gesture):
        key, action, x, y = record["step"]
        record["position"] = self.aim(x, y)
        before = record["before"] = self.snapshot()
        for k, state in before.items():
            prev = self.last[k]
            if any(prev[f] != state[f] for f in FIELDS + ("session", "display", "seq", "focus")):
                raise Unverified("state changed between steps: " + k)
        if before[key]["hover"] != TARGETS[action]:
            raise Unverified("expected " + key + " / " + TARGETS[action] + " under pointer")
        if action == "type" and (before[key]["text"] or before[key]["changes"]):
            raise Unverified("start with an empty editor")
        dump = self.check_route()
        if math.dist(position(dump, self.route[0]), record["position"]) > 1:
            raise Unverified("pointer moved before action")
        capture = self.capture_drag(dump, len(gesture)) if action == "drag" else None
        try:
            for delay, report in gesture:
                if delay:
                    time.sleep(delay / 1000)
                self.inject(*report)
        finally:
            if capture:
                try:
                    raw, _ = capture.communicate(timeout=2)
                except subprocess.TimeoutExpired:
                    capture.kill()
                    capture.wait()
                    raise Unverified("drag capture timed out")
                path = self.folder / ("drag-%d.txt" % record["id"])
                path.write_text(raw, encoding="utf-8")
                captured = read_drag(raw.splitlines())
                if capture.returncode or [v for _, v in captured] != [v for _, v in gesture]:
                    raise Unverified("recorded drag does not match input")
                record["recording"] = path.name
        if action == "type":
            # Deliberately do not wait for the editor to gain focus or target its display.
            time.sleep(.28)
            record["keyboardRequestNs"] = time.monotonic_ns()
            self.shell("input", "keyboard", "text", "xy")
        time.sleep(.9)
        after = record["after"] = self.snapshot()
        self.check_route()
        errors = verdict(before, after, key, action)
        if action == "drag" and not errors:
            end = record["end"] = position(self.check_route(), self.route[0])
            self.inject(2, 0, 14)
            time.sleep(.35)
            released = record["released"] = self.snapshot()
            moved = record["moved"] = position(self.check_route(), self.route[0])
            if moved[0] <= end[0]:
                raise Unverified("no cursor movement observed after release")
            errors.extend(verdict(before, released, key, action))
            if any(after[key][k] != released[key][k] for k in ("progress", "moves")):
                errors.append("drag continued after release")
        self.last = record.get("released", after)
        return errors

    @contextmanager
    def frames(self, evidence):
        # This extra load is opt-in. Only capture a single, unambiguous simulated display.
        listing = self.shell("dumpsys", "SurfaceFlinger", "--display-id")
        ids = re.findall(r'Display (\d+) \(Virtual display\): displayName="Overlay #\d+"', listing)
        if len(ids) != 1:
            raise Unverified("expected one simulated SurfaceFlinger display")
        stop = Event()
        samples = []

        def collect():
            while not stop.is_set():
                stamp = time.monotonic_ns()
                raw = subprocess.check_output(self.adb + ["exec-out", "screencap", "-p", "-d", ids[0]],
                                              timeout=6)
                if not raw.startswith(b"\x89PNG") or not raw.endswith(b"IEND\xaeB`\x82"):
                    raise Unverified("incomplete external frame")
                name = f"external-{len(samples):04d}.png"
                (self.folder / name).write_bytes(raw)
                samples.append([stamp, name])
                stop.wait(.08)

        with ThreadPoolExecutor(max_workers=1) as pool:
            task = pool.submit(collect)
            try:
                yield
            finally:
                stop.set()
                try:
                    task.result()
                finally:
                    evidence["frames"] = samples
        for row in evidence["steps"]:
            if sum(row["beginNs"] <= t <= row["endNs"] for t, _ in samples) < 2:
                raise Unverified("insufficient external frames for step " + str(row["id"]))

    def close(self):
        if not self.mouse:
            return
        issues = []
        try:
            self.mouse.stdin.close()
        except OSError:
            issues.append("failed to close uinput pipe")
        try:
            if self.mouse.wait(timeout=5):
                issues.append("uinput exited abnormally")
        except subprocess.TimeoutExpired:
            self.mouse.kill()
            self.mouse.wait()
            issues.append("uinput cleanup timed out")
        for _ in range(10):
            if NAME not in self.shell("dumpsys", "input"):
                break
            time.sleep(.15)
        else:
            issues.append("virtual mouse still present")
        if issues:
            raise Unverified(", ".join(issues))


class CoordinateSession(Session):
    """Fixed phone coordinates with no relative axes. No kernel routing claims."""

    def __init__(self, serial, folder, system_input=False):
        super().__init__(serial, folder)
        self.system_input = system_input

    def prepare(self, size):
        self.check_desktop(size)
        if any(v["seq"] or v["moves"] or v["progress"] != 25 or v["text"] for v in self.last.values()):
            raise Unverified("start with two fresh probes on the default desktop")
        path = "phone-system-coordinates" if self.system_input else "phone-activity-coordinates"
        return dict(builds=self.builds(HOST + ".test"), size=size, path=path,
                    sdk=self.shell("getprop", "ro.build.version.sdk").strip(), initial=self.last)

    def step(self, record, gesture):
        record["before"] = self.last
        cmd = ["am", "instrument", "-w", "--no-restart"]
        if self.system_input:
            cmd += ["-e", "input", "system"]
        cmd.append(HOST + ".test/.MouseRoundTrip")
        self.commands.append([time.monotonic_ns(), cmd])
        result = record["instrumentation"] = subprocess.check_output(
            self.adb + ["shell", *cmd], text=True, timeout=30)
        if ("INSTRUMENTATION_CODE: -1" not in result.splitlines()
                or "INSTRUMENTATION_RESULT: trace=sent, check probe events" not in result.splitlines()):
            raise Unverified("coordinate trace did not complete")
        after = record["after"] = self.snapshot()
        errors = roundtrip_verdict(self.last, after)
        if not errors:
            record["moveTiming"] = move_timing(result, after["a"], self.system_input)
        return errors


def run(session, plan, gestures, frames=False):
    evidence = dict(plan=plan, steps=[], status="UNVERIFIED", commands=session.commands)
    path = session.folder / "result.json"

    def save():
        path.write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")

    try:
        evidence["setup"] = session.prepare(plan["size"])
        with session.frames(evidence) if frames else nullcontext():
            for step in plan["steps"]:
                row = dict(id=len(evidence["steps"]) + 1, step=step, status="UNVERIFIED",
                           beginNs=time.monotonic_ns())
                evidence["steps"].append(row)
                save()
                errors = session.step(row, gestures[step[1]])
                row.update(status="FAIL" if errors else "PASS", errors=errors, endNs=time.monotonic_ns())
                print(row["id"], *step, row["status"], *errors, flush=True)
                save()
                if errors:
                    evidence["status"] = "FAIL"
                    break
        if evidence["status"] != "FAIL" and evidence["steps"]:
            evidence["status"] = "PASS"
    except (Unverified, subprocess.SubprocessError, OSError, ValueError, KeyError, TypeError,
            IndexError, ElementTree.ParseError) as e:
        evidence["reason"] = str(e)
        print(e, file=sys.stderr)
    finally:
        try:
            session.close()
        except (Unverified, subprocess.SubprocessError, OSError) as e:
            evidence["cleanup"] = str(e)
            if evidence["status"] != "FAIL":
                evidence["status"] = "UNVERIFIED"
            print(e, file=sys.stderr)
        save()
    return {"PASS": 0, "FAIL": 1, "UNVERIFIED": 2}[evidence["status"]]


def result_folder():
    Path(".runtime").mkdir(exist_ok=True)
    folder = Path(tempfile.mkdtemp(prefix="mouse-", dir=".runtime"))
    print(folder, flush=True)
    return folder


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--plan", type=Path)
    parser.add_argument("--roundtrip", action="store_true", help="fixed phone coordinate trace (androidTest)")
    parser.add_argument("--system-input", action="store_true", help="send --roundtrip via Android on display 0")
    parser.add_argument("--frames", action="store_true", help="save external frames for visual review")
    parser.add_argument("--drag", type=Path, help="single-device getevent -qt recording")
    args = parser.parse_args()
    if args.system_input and not args.roundtrip:
        parser.error("--system-input requires --roundtrip")
    if args.roundtrip and (args.plan or args.drag):
        parser.error("--roundtrip uses its own fixed plan and trace")
    if args.roundtrip:
        plan = {"size": [1600, 900], "steps": [["a", "roundtrip", 800, 450]]}
        return run(CoordinateSession(args.serial, result_folder(), args.system_input),
                   plan, {"roundtrip": None}, args.frames)
    plan = json.loads((args.plan or Path("validation/mouse/desktop.json")).read_text(encoding="utf-8"))
    width, height = plan["size"]
    if not plan["steps"]:
        parser.error("empty plan")
    for key, action, x, y in plan["steps"]:
        if (key not in PACKAGES or action not in TARGETS or not 0 <= x < width or not 0 <= y < height):
            parser.error("invalid step")
    gestures = GESTURES.copy()
    if args.drag:
        gestures["drag"] = read_drag(args.drag.read_text(encoding="utf-8").splitlines())
    return run(Session(args.serial, result_folder()), plan, gestures, args.frames)


if __name__ == "__main__":
    sys.exit(main())
