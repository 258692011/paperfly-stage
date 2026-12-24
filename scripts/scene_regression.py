"""Scene, crop and secure-window integration checks. Disposable WorkbenchRegression36 AVD only."""
import json
from pathlib import Path
import re
import tempfile
import time

import mode_regression as qa
from comparison_regression import A, B, READERS, APKS, Comparison


class SceneCheck(Comparison):
    def library(self):
        return json.loads(self.shell(f"run-as {qa.HOST} cat files/workspaces.json"))

    def open_grabber(self, x):
        # Migrated workspaces show the three-dot buttons even while the Dock is closed.
        self.tap(x, 69)

    def restart(self, data):
        self.baseline.clear()
        self.device.launch(json.dumps(data))
        return self.check("restart", A, condition=lambda w: abs(w[A]["corners"][2] - 1536) < 14)

    def verify_point(self, app, u, v):
        w = self.report["last"]["state"]["windows"][app]
        corners = w["corners"]
        x, y = round((corners[0] + corners[2]) / 2), round((corners[1] + corners[5]) / 2) + 48
        self.shell("log -t ReaderSample start-sample")
        self.tap(x, y)
        log = self.shell("logcat -d -v brief -s ReaderSample").rsplit("start-sample", 1)[-1]
        points = re.findall(r"(\S+) point ([\d.]+) ([\d.]+)", log)
        if len(points) != 1 or points[0][0] != app:
            raise AssertionError(f"Unexpected recipients for a single tap: {points}")
        px, py = float(points[0][1]) / w["logicalWidth"], float(points[0][2]) / w["logicalHeight"]
        self.report.setdefault("taps", []).append([app, px, py])
        if abs(px - u) > .025 or abs(py - v) > .025:
            raise AssertionError(f"Expected {(u, v)}, received {(px, py)}")

    def run(self):
        self.launch("PARALLEL")
        data = self.library()
        if data["schemaVersion"] != 30:
            raise AssertionError("Fixture not migrated")
        # In a fresh AVD only, save a reusable scene with an off-centre slice. A centre tap must
        # reach (0.3, 0.65) of the real app regardless of its display's shape and buffer size.
        cards = data["current"]["cards"]
        preset = dict(id="test", name="对照", kind="VIDEO", slots=2, percent=60)
        key = "4:test:2:0:" + READERS[A]
        data["scenes"] = dict(active=dict(preset, cardIds=[card["id"] for card in cards]),
                              saved=[dict(preset, cards=cards)], crops={key: [.05, .4, .55, .9]})
        self.restart(data)
        self.verify_point(A, .3, .65)
        self.shell("wm user-rotation lock 1")
        self.check("portrait ignores landscape crop", A, portrait=True)
        self.verify_point(A, .5, .5)
        self.shell("wm user-rotation lock 0")
        self.check("landscape restores crop", A)
        self.verify_point(A, .3, .65)
        self.open_grabber(768)
        self.action("还原完整窗口")
        self.check("uncrop same task", A)
        self.verify_point(A, .5, .5)
        qa.wait_for("crop removed", lambda: not self.library()["scenes"]["crops"])
        self.open_grabber(768)
        self.action("自由拼装")
        self.action("1:1")
        self.action("完成")
        self.check("recrop same task", A)
        regions = qa.wait_for("updated crop", lambda: self.library()["scenes"]["crops"])
        if set(regions) != {key} or self.library()["scenes"]["saved"] != data["scenes"]["saved"]:
            raise AssertionError("Editing the crop changed the saved layout or another identity")
        # B's synthetic title enables FLAG_SECURE. Check the host refuses editing on that display.
        self.shell("log -t ReaderSample secured-start; input -d 0 swipe 1900 175 1900 175 1050")
        log = self.shell("logcat -d -v brief -s ReaderSample").rsplit("secured-start", 1)[-1]
        if B + " protected" not in log:
            raise AssertionError("Test activity did not mark its window secure: " + log)
        self.check("protected page", B)
        time.sleep(2)
        self.open_grabber(2048)
        self.action("自由拼装")
        self.check("secure editor refused", B)
        if self.library()["scenes"]["crops"] != regions:
            raise AssertionError("Protected display changed the crop library")


def run(report):
    if not all(path.is_file() for path in (qa.APK, APKS[A], APKS[B])):
        raise RuntimeError("Run ./gradlew :app:assembleDebug :reader:assembleDebug first")
    base = qa.ROOT / ".runtime/scene-regression"
    base.mkdir(parents=True, exist_ok=True)
    folder = Path(tempfile.mkdtemp(dir=base))
    print(folder, flush=True)
    try:
        with qa.isolated_avd(folder, report, (A, B)) as (device, host):
            device.shell("wm user-rotation lock 0")
            for path in (qa.APK, APKS[A], APKS[B]):
                device.adb("install", str(path), timeout=90)
            SceneCheck(device, host, report).run()
        report["passed"] = True
        print("PASS")
    except Exception as error:
        report["error"] = str(error)
        raise
    finally:
        (folder / "report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    run({"steps": {}, "passed": False})
