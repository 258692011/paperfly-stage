import json
import unittest

import comparison_regression as comparison
from comparison_regression import A, B, C, READERS
import mode_regression as qa


class ComparisonRegressionTest(unittest.TestCase):
    def setUp(self):
        self.tasks = {A: [(5, 31)], B: [(6, 32)], C: [(7, 33)], qa.HOST: [(0, 30)]}
        self.windows = {
            p: dict(inputFocused=p == A, display=self.tasks[p][0][0], component=READERS[p],
                    windowId=READERS[p], frames=30, parallelTile=tile, cardId="card-" + p)
            for p, tile in ((A, 0), (B, -1), (C, 1))}
        self.state = dict(mode="PARALLEL", windows=self.windows, size=(2560, 1688), full=False)

    def sample(self, focus=A):
        return comparison.identities(self.state, focus, self.tasks, "PARALLEL", (A, B, C), (A, C), False)

    def test_dock_drop_tracks_the_pinned_row_when_recents_shift_it(self):
        tree = """
            StageScene{a V.E...... ........ 0,48-2560,1736}
              StageDock{b V.E...... ........ 848,1564-1712,1676}
                StageDock$1{c VFED..... ........ 12,8-436,104}
                  StageDock$Tile{d VFE...CLX ........ 0,0-96,96}
                  StageDock$Tile{e VFE...CLX ..S..... 104,0-200,96}
                  StageDock$Tile{f VFE...CLX ........ 208,0-304,96}
                  StageDock$Tile{g VFE...CLX ........ 328,0-424,96}
        """
        self.assertEqual((1116, 1668), comparison.pinned_dock_center(tree, C))
        self.assertEqual((908, 1668), comparison.pinned_dock_center(tree, A))
        tiled = tree.replace("848,1564-1712,1676", "196,1488-1060,1600")
        self.assertEqual((464, 1592), comparison.pinned_dock_center(tiled, B, (A, C)))
        self.assertEqual((360, 1592), comparison.pinned_dock_center(tiled, C, (A, C)))
        self.assertIsNone(comparison.pinned_dock_center(tree.replace("b V.", "b G."), C))

    def test_hidden_task_must_retain_its_own_display(self):
        self.assertEqual((6, 32, "card-" + B), self.sample()[B])
        self.tasks[B] = [(0, 32)]
        self.assertIsNone(self.sample())
        self.windows[B]["display"] = 5
        self.tasks[B] = [(5, 32)]
        self.assertIsNone(self.sample())

    def test_reject_wrong_focus_hidden_focus_or_duplicate_card(self):
        self.assertIsNone(self.sample(C))
        self.windows[A]["inputFocused"] = False
        self.windows[B]["inputFocused"] = True
        self.assertIsNone(self.sample(B))
        self.windows[A]["inputFocused"] = True
        self.windows[B]["inputFocused"] = False
        self.windows[C]["cardId"] = self.windows[A]["cardId"]
        self.assertIsNone(self.sample())

    def test_zero_frame_snapshot_needs_evidence_for_that_exact_component(self):
        self.windows[C]["frames"] = 0
        args = self.state, A, self.tasks, "PARALLEL", (A, B, C), (A, C), False
        self.assertIsNone(comparison.identities(*args, [READERS[A]]))
        self.assertIsNotNone(comparison.identities(*args, [READERS[C]]))

    def test_fullscreen_must_not_change_during_temporary_zoom(self):
        self.assertTrue(json.loads(comparison.workspace("PARALLEL", True))["menuPreferences"]["workspaceFullscreen"])
        args = self.state, A, self.tasks, "PARALLEL", (A, B, C), (A, C), False
        self.assertIsNone(comparison.identities(*args, fullscreen=True))
        self.state["full"] = True
        self.assertIsNone(comparison.identities(*args))
        self.assertIsNotNone(comparison.identities(*args, fullscreen=True))

    def test_grouped_slot_requires_the_same_card_and_exact_member_focus(self):
        data = json.loads(comparison.workspace("OPEN_CANVAS", grouped=True))
        self.assertEqual([[READERS[A], READERS[C]], [READERS[B]]],
                         [[a["id"] for a in c["apps"]] for c in data["current"]["cards"]])
        self.state["mode"] = "OPEN_CANVAS"
        self.windows[B]["parallelTile"] = 1
        self.windows[C].update(parallelTile=0, cardId=self.windows[A]["cardId"], inputFocused=True)
        self.windows[A]["inputFocused"] = False
        args = self.tasks, "OPEN_CANVAS", (A, B, C), ((A, C), B), False
        self.assertIsNotNone(comparison.identities(self.state, C, *args))
        self.assertIsNone(comparison.identities(self.state, A, *args))
        self.windows[C]["cardId"] = "flattened"
        self.assertIsNone(comparison.identities(self.state, C, *args))

    def test_fixtures_have_normalized_weights_and_no_open_c(self):
        for mode in ("STAGE", "ONE_STEP", "PARALLEL", "OPEN_CANVAS", "WORKBENCH_WINDOWS"):
            data = json.loads(comparison.workspace(mode))
            cards = data["current"]["cards"]
            self.assertEqual([READERS[A], READERS[B]], [a["component"] for c in cards for a in c["apps"]])
            self.assertEqual([1] * len(cards), [sum(c["paneWeights"].values()) for c in cards])
            self.assertEqual(mode, data["menuPreferences"]["workspaceMode"])
        self.assertIn(qa.SETTINGS, qa.APPS)

    def test_cancelled_peer_cannot_report_an_up_click_or_stray_down(self):
        baseline = self.sample()
        events = (f"{A} down task=31 y=0 taps=1 gesture=0\n"
                  f"{B} down task=32 y=0 taps=0 gesture=0\n"
                  f"{A} end task=31 y=42 taps=1 gesture=02561\n"
                  f"{B} end task=32 y=14 taps=0 gesture=023")
        expected = {A: "02561", B: "023"}
        self.assertIn(B, comparison.check_streams(events, expected, baseline))
        for faulty in (events.replace("023", "021"), events.replace("task=32", "task=39"),
                       events + f"\n{C} down task=33 y=0 taps=0 gesture=0",
                       events + f"\n{B} click task=32 y=14 taps=1 gesture=023"):
            with self.assertRaises(AssertionError):
                comparison.check_streams(faulty, expected, baseline)

    def test_instrumentation_crash_is_a_regression_failure(self):
        event = f"I am_crash: [108,0,{C},123,java.lang.AssertionError]"
        self.assertEqual([event], qa.crash_events(event, READERS))
