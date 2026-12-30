import json
import unittest
from unittest.mock import Mock, patch
from xml.etree import ElementTree

import mode_regression as qa


class ModeRegressionTest(unittest.TestCase):
    def setUp(self):
        self.windows = []
        self.tasks = {qa.HOST: [(0, 30)]}
        for tile, (package, component) in enumerate(qa.APPS.items()):
            self.tasks[package] = [(tile + 2, tile + 31)]
            self.windows.append(dict(component=component, windowId=component, cardId="qa-" + package,
                                     display=tile + 2, focused=tile == 0, inputFocused=tile == 0,
                                     parallelTile=tile))
        self.state = self.snapshot()

    def snapshot(self, rejected=False):
        root = ElementTree.Element("map")
        for key, value in dict(live_mode="STAGE", live_fullscreen="false", scene_width="2560",
                               scene_height="1688", rail_add="{}",
                               live_scene=json.dumps(self.windows)).items():
            ElementTree.SubElement(root, "string", name=key).text = value
        state = qa.scene(ElementTree.tostring(root), rejected)
        if state:
            state["tasks"] = self.tasks
        return state

    def test_empty_first_read_is_not_a_valid_scene_and_corruption_remains_an_error(self):
        self.assertIsNone(qa.scene(""))
        self.assertIsNone(qa.scene(b"  "))
        with self.assertRaises(ElementTree.ParseError):
            qa.scene("<map></wrong>")

    def test_task_parser_distinguishes_host_from_main_and_other_activities(self):
        dump = """
Display #0 (activities from top to bottom):
    * Hist  #0: ActivityRecord{abc u0 cn.paperfly.workbench/.StageActivity t29}
    * Hist  #0: ActivityRecord{def u0 cn.paperfly.workbench/.MainActivity t28}
Display #3 (activities from top to bottom):
    * Hist  #0: ActivityRecord{123 u0 com.google.android.contacts/.PeopleActivity t32}
    * Hist  #1: ActivityRecord{456 u0 com.google.android.contacts/.Other t32}
"""
        self.assertEqual({qa.HOST: [(0, 29)], qa.CONTACTS: [(3, 32)]}, qa.tasks(dump))

    def test_recents_counts_stale_home_and_duplicate_stage_but_not_guests_or_hidden_routes(self):
        def card(package, name, running="true", excluded="false"):
            return (f"* RecentTaskInfo #0:\n    id=10 userId=0 hasTask={running}\n"
                    f"    realActivity={{{package}/{package}.{name}}}\n    isExcluded={excluded}\n")

        stage = card(qa.HOST, "StageActivity")
        dump = card(qa.SETTINGS, "Settings") + stage + card(qa.HOST, "WorkbenchUriActivity", excluded="true")
        self.assertEqual(["StageActivity"], qa.workbench_recents(dump))
        self.assertEqual(["StageActivity", "MainActivity"],
                         qa.workbench_recents(dump + card(qa.HOST, "MainActivity", running="false")))
        self.assertEqual(["StageActivity", "StageActivity"], qa.workbench_recents(dump + stage))

    def test_extra_and_duplicate_cards_fail(self):
        self.windows.append(self.windows[0])
        self.assertIsNone(self.snapshot())
        self.windows.pop(1)
        self.assertIsNone(self.snapshot())

    def test_focus_must_be_unique_and_match_android_and_selection(self):
        self.assertTrue(qa.identities(self.state, "STAGE", qa.SETTINGS))
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.CLOCK))
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS, qa.CLOCK))
        self.state["windows"][qa.CLOCK]["inputFocused"] = True
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS))

    def test_tile_collision_and_replaced_card_fail(self):
        self.state["mode"] = "OPEN_CANVAS"
        self.assertTrue(qa.identities(self.state, "OPEN_CANVAS", qa.SETTINGS))
        self.state["windows"][qa.CLOCK]["parallelTile"] = 0
        self.assertIsNone(qa.identities(self.state, "OPEN_CANVAS", qa.SETTINGS))
        self.state["mode"] = "STAGE"
        self.state["windows"][qa.CONTACTS]["cardId"] = "other"
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS))

    def test_task_must_belong_to_right_virtual_display(self):
        self.tasks[qa.CLOCK] = [(0, 32)]
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS))
        self.tasks[qa.CLOCK].append((3, 32))
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS))

    def test_lazy_launch_rejects_already_open_side_tasks(self):
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS, cold=True))
        for p in (qa.CLOCK, qa.CONTACTS):
            del self.tasks[p]
            self.state["windows"][p]["display"] = -1
        self.assertTrue(qa.identities(self.state, "STAGE", qa.SETTINGS, cold=True))

    def test_failed_launch_requires_a_retained_unfocused_card_and_no_task(self):
        self.assertIsNone(self.snapshot(rejected=True))
        self.windows.append(dict(component=qa.PROBE + "/.ProbeActivity", display=-1,
                                 focused=False, inputFocused=False))
        self.assertTrue(qa.identities(self.snapshot(True), "STAGE", qa.SETTINGS))
        self.tasks[qa.PROBE] = [(9, 38)]
        self.assertIsNone(qa.identities(self.snapshot(True), "STAGE", qa.SETTINGS))
        self.windows[-1]["display"] = 9
        self.assertIsNone(self.snapshot(True))

    def test_mode_flag_cannot_hide_previous_stage_geometry(self):
        self.state["mode"] = "OPEN_CANVAS"
        for index, w in enumerate(self.state["windows"].values()):
            w["width"] = 292 if index else 2216
        self.assertFalse(qa.initial_layout(self.state))
        for w in self.state["windows"].values():
            w["width"] = 842
        self.assertTrue(qa.initial_layout(self.state))

    def test_task_recreation_fails_even_with_reused_display(self):
        runner = qa.Regression(Mock(), {})
        runner.baseline = qa.identities(self.state, "STAGE", qa.SETTINGS)
        self.tasks[qa.CONTACTS] = [(4, 99)]
        with patch.object(qa, "scene", return_value=self.state), \
                patch.object(runner, "focus", return_value=qa.SETTINGS), \
                patch.object(runner, "tasks", return_value=self.tasks):
            with self.assertRaisesRegex(RuntimeError, "Task or display changed"):
                runner.check("simulated replacement")

    def test_shared_display_cannot_pass_even_if_the_system_and_snapshot_agree(self):
        self.tasks[qa.CLOCK] = [(2, 32)]
        self.state["windows"][qa.CLOCK]["display"] = 2
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS))

    def test_wrong_mode_and_wrong_orientation_fail(self):
        self.assertIsNone(qa.identities(self.state, "ONE_STEP", qa.SETTINGS))
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS, full=True))
        self.state["full"] = True
        self.assertIsNone(qa.identities(self.state, "STAGE", qa.SETTINGS, full=True, portrait=True))

    @patch.object(qa, "owns_ports", return_value=True)
    def test_rejects_wrong_avd_before_install(self, owned):
        process = Mock()
        process.poll.return_value = None
        device = qa.Emulator(process)
        device.adb = Mock()
        device.shell = Mock(side_effect=["1", "1\nOtherAVD\n36\nPhysical size: 2560x1800\nPhysical density: 320"])
        with self.assertRaisesRegex(RuntimeError, "Unexpected AVD profile"):
            device.boot()
        device.adb.assert_called_once_with("wait-for-device", timeout=90)

    @patch.object(qa, "owns_ports", return_value=False)
    @patch.object(qa.subprocess, "run")
    def test_never_sends_adb_to_unowned_emulator(self, run, owned):
        process = Mock()
        process.poll.return_value = None
        with self.assertRaisesRegex(RuntimeError, "ownership"):
            qa.Emulator(process).shell("input keyevent HOME")
        run.assert_not_called()


class RegressionCleanupTest(unittest.TestCase):
    def test_probe_crash_and_host_anr_match_only_the_process_field(self):
        probe = f"I am_crash: [3878,0,{qa.PROBE},123,IllegalArgumentException,...]"
        host = f"I am_anr  : [0,188,{qa.HOST}:service,123,timeout]"
        other = f"I am_crash: [188,0,{qa.HOST}.other,123,{qa.PROBE},...]"
        self.assertEqual([probe, host], qa.crash_events("\n".join([probe, other, host])))

    def run_with_broken_logcat(self, report, failure):
        def shell(command):
            if command.startswith("logcat -b events -d"):
                raise RuntimeError("logcat unavailable")
            return ""

        with qa.tempfile.TemporaryDirectory() as tmp, patch.object(qa, "Emulator") as emulator, \
                patch.object(qa, "Regression") as regression, patch.object(qa.subprocess, "Popen") as popen, \
                patch.object(qa.Path, "is_file", return_value=True):
            self.device = emulator.return_value
            self.device.boot.return_value = ["1", "0"]
            self.device.shell.side_effect = shell
            regression.return_value.focus.return_value = qa.HOME
            regression.return_value.run.side_effect = failure
            self.process = popen.return_value
            self.process.poll.return_value = None
            qa.run(qa.Path(tmp), report)

    def test_diagnostic_failure_preserves_original_error_and_later_cleanup(self):
        report = {}
        with self.assertRaisesRegex(RuntimeError, "original failure"):
            self.run_with_broken_logcat(report, RuntimeError("original failure"))
        self.assertEqual({"events": "logcat unavailable"}, report["cleanup_errors"])
        self.device.shell.assert_any_call("input -d 0 keyevent HOME")
        self.assertEqual(f"pm list packages {qa.PROBE}", self.device.shell.call_args.args[0])
        self.process.terminate.assert_called_once()

    def test_missing_crash_evidence_cannot_pass(self):
        with self.assertRaisesRegex(RuntimeError, "Incomplete cleanup: events"):
            self.run_with_broken_logcat({}, None)
