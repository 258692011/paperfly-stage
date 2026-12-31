import copy
from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from threading import Event
import unittest
from unittest.mock import Mock, patch

from mouse_acceptance import GESTURES, Session, move_timing, position, route, run
from mouse_drag_frames import positions, summarize
from mouse_trace import read_drag
from mouse_verdict import FIELDS, PACKAGES, Unverified, roundtrip_verdict, verdict


def blank(key):
    return dict({k: 0 for k in FIELDS}, pkg=PACKAGES[key], session=key, events=[], editorEvents=[], seq=0,
                display=3 if key == "a" else 4, time=10, hover="", focus=False, text="")


class VerdictTest(unittest.TestCase):
    def setUp(self):
        self.start = {k: blank(k) for k in PACKAGES}
        self.start["a"]["hover"] = "button"
        self.end = copy.deepcopy(self.start)
        for target in self.end.values():
            target["time"] = 600
        self.events = [[1, 40, 0, 8194, 1, 0, 65, 90, 3], [2, 40, 11, 8194, 1, 1, 65, 90, 3],
                       [3, 140, 12, 8194, 0, 1, 65, 90, 3], [4, 140, 1, 8194, 0, 0, 65, 90, 3]]
        self.end["a"].update(events=self.events, seq=4, clicks=1)

    def check(self, action="click"):
        return verdict(self.start, self.end, "a", action)

    def test_click_requires_one_callback_without_effects_on_peer(self):
        self.assertFalse(self.check())
        for count in (0, 2):
            self.end["a"]["clicks"] = count
            self.assertTrue(self.check())
        self.end["a"]["clicks"] = 1
        for field in ("clicks", "edits", "moves", "changes", "keys"):
            self.end["b"][field] += 1
            self.assertTrue(self.check())
            self.end["b"][field] -= 1

    def test_missing_release_extra_up_wrong_tool_source_button_order_and_coordinate(self):
        for index, column, invalid in [(3, 2, 12), (2, 2, 1), (0, 8, 1), (2, 3, 4098),
                                       (2, 5, 2), (1, 1, 30), (3, 6, 110)]:
            with self.subTest(index=index, column=column):
                old = self.events[index][column]
                self.events[index][column] = invalid
                self.assertTrue(self.check())
                self.events[index][column] = old
        self.end["a"]["seq"] += 1
        self.events.append([5, *self.events[-1][1:]])
        self.assertTrue(self.check())

    def test_unavailable_evidence_is_not_a_product_failure_or_pass(self):
        for key, value in (("session", "recreated"), ("seq", 6), ("time", 90), ("display", 4)):
            with self.subTest(field=key):
                old = self.end["a"][key]
                self.end["a"][key] = value
                with self.assertRaises(Unverified):
                    self.check()
                self.end["a"][key] = old
        self.start["a"]["hover"] = ""
        with self.assertRaises(Unverified):
            self.check()

    def test_ime_commit_without_key_callbacks_requires_new_text_and_focus(self):
        self.start["a"]["hover"] = "editor"
        self.start["b"]["focus"] = True
        target = self.end["a"]
        target.update(clicks=0, edits=1, changes=2, firstChange=450, text="xy", focus=True,
                      editorEvents=[[450, "change"], [490, "change"]])
        for count in (0, 1, 2):
            target["keys"] = count
            self.assertFalse(self.check("type"))
        for key, value in (("changes", 0), ("firstChange", 30), ("text", "y"), ("focus", False),
                           ("edits", 2), ("keys", 3)):
            old = target[key]
            target[key] = value
            self.assertTrue(self.check("type"))
            target[key] = old
        self.end["b"]["focus"] = True
        self.assertTrue(self.check("type"))

    def test_first_key_focus_loss_fails_even_when_full_text_arrives(self):
        self.start["a"]["hover"] = "editor"
        target = self.end["a"]
        # Reconstruct the interrupted input session relative to mouse UP at 140 ms.
        target.update(time=1400, clicks=0, edits=1, changes=1, firstChange=1016, text="xy", focus=True,
                      editorEvents=[[70, "focus"], [152, "connection"], [452, "preIme"],
                                    [747, "blur"], [955, "focus"], [956, "connection"],
                                    [983, "preIme"], [1016, "change"]])
        self.assertIn("editor lost window focus after release", self.check("type"))
        # A focus transition before UP while switching windows is allowed.
        target["editorEvents"][0:4] = [[61, "blur"], [70, "focus"], [152, "connection"]]
        self.assertFalse(self.check("type"))

    def test_missing_or_truncated_focus_history_is_unverified(self):
        self.start["a"]["hover"] = "editor"
        target = self.end["a"]
        target.update(clicks=0, edits=1, changes=1, firstChange=450, text="xy", focus=True)
        for history in (None, [], [[40, "focus"]] * 32, [[450, "change"], [330, "focus"]]):
            target["editorEvents"] = history
            with self.assertRaises(Unverified):
                self.check("type")

    def test_drag_needs_motion_progress_and_stop_without_click(self):
        self.start["a"]["hover"] = "slider"
        self.events[-1][6] += 100
        self.end["a"].update(clicks=0, starts=1, stops=1, moves=4, progress=30)
        self.assertFalse(self.check("drag"))
        for key in ("starts", "stops", "moves", "progress", "clicks"):
            old = self.end["a"][key]
            self.end["a"][key] = int(key == "clicks")
            self.assertTrue(self.check("drag"))
            self.end["a"][key] = old

    def test_coordinate_return_needs_excursion_release_and_peer_isolation(self):
        down = [1, 40, 0, 8194, 1, 0, 737, 245, 3]
        up = [2, 440, 1, 8194, 0, 0, 737, 245, 3]
        a = self.end["a"]
        a.update(events=[down, up], seq=2, clicks=0, starts=1, stops=1, moves=80,
                 progress=79, minDragX=285)
        self.assertFalse(roundtrip_verdict(self.start, self.end))
        for column, value in [(1, 39), (3, 4098), (6, 486), (7, 247), (8, 1)]:
            old = up[column]
            up[column] = value
            self.assertTrue(roundtrip_verdict(self.start, self.end))
            up[column] = old
        for key in ("starts", "stops", "moves", "progress", "minDragX"):
            old = a[key]
            a[key] = 737 if key == "minDragX" else 0
            self.assertTrue(roundtrip_verdict(self.start, self.end))
            a[key] = old
        self.end["b"]["moves"] = 1
        self.assertTrue(roundtrip_verdict(self.start, self.end))
        self.end["b"]["moves"] = 0
        down[6] = 525
        with self.assertRaises(Unverified):
            roundtrip_verdict(self.start, self.end)

    def test_scroll_must_move_content_without_changing_focus(self):
        self.start["a"]["hover"] = "list"
        self.end["a"].update(clicks=0, seq=1, events=[[1, 40, 8, 8194, 0, 0, 9, 10, 3]])
        self.assertTrue(self.check("wheel"))
        self.end["a"]["scroll"] = 22
        self.assertFalse(self.check("wheel"))
        self.end["b"]["focus"] = True
        self.assertTrue(self.check("wheel"))


class DragEvidenceTest(unittest.TestCase):
    def setUp(self):
        dispatch = [v for i in range(1, 87) for v in (i * 20, i * 20 + 4)]
        self.trace = "INSTRUMENTATION_RESULT: moveDispatch=" + json.dumps(dispatch)
        self.target = dict(time=1900, moves=3, minDragX=260, events=[[1, 5], [2, 1800]],
                           moveSamples=[[20, 32, 732], [857, 875, 260], [1720, 1740, 737]])

    def test_timing_pairs_exact_timestamps_and_excludes_driver_queue(self):
        timing = move_timing(self.trace, self.target)
        self.assertEqual(timing, dict(sent=86, received=3, matched=2, driverWaitMedianMs=4,
                                      dispatchToAppMedianMs=12))

    def test_system_trace_excludes_superseded_and_unmatched_draws(self):
        trace = self.trace.replace("moveDispatch", "systemDispatch")
        target = dict(self.target, moveDraws=[0, 900, 1751])
        self.assertEqual(move_timing(trace, target, True),
                         dict(sent=86, received=3, matched=2, drawn=1,
                              systemToAppMedianMs=12, systemToDrawMedianMs=27))
        with self.assertRaises(Unverified):
            move_timing(trace, target)
        with self.assertRaises(Unverified):
            move_timing(self.trace, target, True)

    def test_system_trace_requires_consistent_and_complete_draw_evidence(self):
        trace = self.trace.replace("moveDispatch", "systemDispatch")
        for draws in (None, [900], [0, 900, 0], [31, 900, 1751], [876, 900, 1751], [1000, 900, 1751],
                      [33, 900, 1901], [33, False, 1751]):
            with self.subTest(draws=draws), self.assertRaises(Unverified):
                move_timing(trace, dict(self.target, moveDraws=draws), True)

    def test_truncated_reversed_and_stale_timing_are_unverified(self):
        for trace in ("", self.trace + "\n" + self.trace, self.trace.replace("20, 24,", "20, 19,")):
            with self.assertRaises(Unverified):
                move_timing(trace, self.target)
        for key, value in (("moves", 4), ("time", 1200), ("minDragX", 220)):
            with self.assertRaises(Unverified):
                move_timing(self.trace, dict(self.target, **{key: value}))
        for invalid in ([20, 22, 732], [20, 33, 732], [880, 31, 260]):
            with self.assertRaises(Unverified):
                move_timing(self.trace, dict(self.target, moveSamples=[self.target["moveSamples"][0],
                                                                      invalid, [1720, 1740, 737]]))

    def test_frame_gaps_do_not_cancel_or_include_stationary_samples(self):
        samples = [[4, 800, 785], [5, 710, 720], [6, 500, 540], [7, 323, 323],
                   [8, 323, 323], [9, 530, 500], [10, 700, 690], [11, 800, 796]]
        result = summarize(samples, 323)
        self.assertEqual(result["movingFrames"], 4)
        self.assertEqual(result["medianGapPx"], 20)
        self.assertEqual(result["maxGapPx"], 40)
        for partial in (samples[:5], samples[:3] + samples[5:], samples[3:]):
            with self.assertRaises(Unverified):
                summarize(partial, 323)

    def test_frame_requires_a_unique_arrow_and_pressed_thumb(self):
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow required for optional frame analysis")
        frame = Image.new("RGB", (1600, 900), "white")
        self.assertIsNone(positions(frame))
        frame.paste((0, 140, 120), (480, 428, 496, 429))
        with self.assertRaises(Unverified):
            positions(frame)
        frame.paste((20, 24, 32), (501, 454, 514, 462))
        self.assertEqual(positions(frame), (500, 487.5))
        frame.paste((20, 24, 32), (621, 454, 634, 462))
        with self.assertRaises(Unverified):
            positions(frame)


class CaptureTest(unittest.TestCase):
    def test_invalid_input_creates_no_run_directory(self):
        script = Path(__file__).resolve().with_name("mouse_acceptance.py")
        for steps, message in (([], "empty plan"), ([["a", "drag", 1, 1]], "expected single-device")):
            with self.subTest(steps=steps), tempfile.TemporaryDirectory() as root:
                plan = Path(root) / "plan.json"
                plan.write_text(json.dumps(dict(size=[1600, 900], steps=steps)), encoding="utf-8")
                drag = Path(root) / "drag.txt"
                drag.write_text("invalid recording", encoding="utf-8")
                process = subprocess.run([sys.executable, str(script), "--serial", "testdev",
                                          "--plan", str(plan), "--drag", str(drag)],
                                         cwd=root, text=True, capture_output=True, timeout=10)
                self.assertNotEqual(0, process.returncode)
                self.assertIn(message, process.stderr)
                self.assertFalse((Path(root) / ".runtime").exists())

    def test_drag_round_trip_and_bad_inputs(self):
        lines = []
        stamp = 0
        for delay, (kind, code, value) in GESTURES["drag"]:
            stamp += delay
            lines.extend([f"[ {stamp / 1000:.6f}] {kind:04x} {code:04x} {value:08x}",
                          f"[ {stamp / 1000:.6f}] 0000 0000 00000000"])
        self.assertEqual(read_drag(lines), GESTURES["drag"])
        for bad in (lines[:-1], lines[2:], lines[::-1], lines + lines, [lines[0].replace("0110", "001e"),
                    *lines[1:]], [*lines[:2], lines[2].replace("00000004", "ffffffff"), *lines[3:]]):
            with self.assertRaises(ValueError):
                read_drag(bad)

    def test_route_belongs_to_our_device(self):
        dump = ("  Device 15: Workbench QA Mouse\n    AssociatedDisplayUniqueIdByPort: overlay:1\n"
                "      DisplayId: 9\n  Device 16: Other\n      DisplayId: 8\n"
                "name='c00 cn.paperfly.workbench', mDeviceStates=15:[hoveringPointers="
                "[Pointer(id=0, MOUSE) at (130.4, 72.5)]]")
        self.assertEqual(route(dump), (15, 9))
        self.assertEqual(position(dump, 15), (130.4, 72.5))
        with self.assertRaises(Unverified):
            route(dump.replace("overlay:1", "<none>"))
        with self.assertRaises(Unverified):
            position(dump, 16)

    def test_shared_line_does_not_mix_pointer_positions(self):
        line = ("name='c00 cn.paperfly.workbench', mDeviceStates=15:[touchingPointers=[], "
                "hoveringPointers=[]], 16:[hoveringPointers=[Pointer(id=0, MOUSE) at (55, 72)]]")
        with self.assertRaises(Unverified):
            position(line, 15)
        self.assertEqual(position(line, 16), (55, 72))
        both = line.replace("hoveringPointers=[]", "hoveringPointers=[Pointer(id=0, MOUSE) at (4, 6)]")
        self.assertEqual(position(both, 15), (4, 6))

    def test_pipe_failure_still_reaps_mouse_and_checks_removal(self):
        session = Session("testdev", None)
        session.mouse = Mock()
        session.mouse.stdin.close.side_effect = BrokenPipeError()
        session.mouse.wait.return_value = 1
        session.shell = Mock(return_value="")
        with self.assertRaises(Unverified):
            session.close()
        session.mouse.wait.assert_called_once_with(timeout=5)
        session.shell.assert_called_once_with("dumpsys", "input")

    def test_timeout_still_checks_removal_after_kill(self):
        session = Session("testdev", None)
        session.mouse = Mock()
        session.mouse.wait.side_effect = [subprocess.TimeoutExpired("uinput", 5), -9]
        session.shell = Mock(return_value="")
        with self.assertRaises(Unverified):
            session.close()
        session.mouse.kill.assert_called_once()
        self.assertEqual(session.mouse.wait.call_count, 2)
        session.shell.assert_called_once_with("dumpsys", "input")

    def test_frames_published_after_collector_stops_even_on_error(self):
        started = Event()
        def frame(*args, **kwargs):
            started.set()
            return b"not a screenshot"

        session = Session("testdev", None)
        session.shell = Mock(return_value='Display 25 (Virtual display): displayName="Overlay #1"')
        evidence = {}
        with patch("mouse_acceptance.subprocess.check_output", side_effect=frame):
            with self.assertRaisesRegex(Unverified, "incomplete external frame"):
                with session.frames(evidence):
                    self.assertTrue(started.wait(2))
                    published_during_capture = "frames" in evidence
        self.assertFalse(published_during_capture)
        self.assertEqual(evidence["frames"], [])

    def test_stop_at_first_error_and_preserve_cleanup(self):
        plan = dict(size=[1600, 900], steps=[["a", "click", 130, 292], ["b", "type", 850, 190]])
        for result, code in ((["missed"], 1), (Unverified("missing"), 2), ([], 0)):
            with tempfile.TemporaryDirectory() as root:
                session = Mock(folder=Path(root), commands=[])
                session.prepare.return_value = {}
                session.step.side_effect = [result, []]
                with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                    self.assertEqual(run(session, plan, GESTURES), code)
                session.close.assert_called_once()
                saved = json.loads((Path(root) / "result.json").read_text())
                self.assertEqual(len(saved["steps"]), 1 if code else 2)
                self.assertEqual(saved["status"], ("PASS", "FAIL", "UNVERIFIED")[code])
