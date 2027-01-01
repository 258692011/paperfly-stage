import unittest
from types import SimpleNamespace
from unittest.mock import Mock

from mouse_composition import analyze, measure


HEADER = """** Graphics info for pid 42 [cn.paperfly.workbench] **
Window: StageActivity
---PROFILEDATA---
---PROFILEDATA---
Window:
---PROFILEDATA---
Flags,FrameTimelineVsyncId,DrawStart,SyncQueued,GpuCompleted,FrameCompleted,
"""
GFX = HEADER + """0,11,1000000,4000000,8000000,9000000,
0,12,10000000,13000000,21000000,23000000,
---PROFILEDATA---
"""


def draw(token, ms, window='', pid=42):
    return SimpleNamespace(pid=pid, window_name=f'draw-VRI[{window}]',
                           frame_name=f'Choreographer#doFrame {token}', frame_id=token,
                           start=ms * 1000000)


class CompositionTest(unittest.TestCase):
    def test_earliest_texture_draw_per_host_frame(self):
        result = measure([draw(11, 3), draw(11, 2), draw(12, 11), draw(13, 30, 'StageActivity')], GFX, '')
        self.assertEqual(2, result['textureFrames'])
        self.assertEqual(dict(median=8, p95=9.8), result['textureToGpuCompletedMs'])
        self.assertEqual(dict(median=9.5, p95=11.75), result['textureToFrameCompletedMs'])

    def test_rejects_unmatched_or_ambiguous_frames_instead_of_skipping(self):
        for invalid in [draw(13, 30), draw(11, 6), draw(11, 2, pid=67), draw(12, 8)]:
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                measure([draw(11, 2), draw(12, 11), invalid], GFX, '')
        duplicate = draw(11, 3)
        duplicate.frame_id = 99
        with self.assertRaises(ValueError):
            measure([draw(11, 2), draw(12, 11), duplicate], GFX, '')

    def test_rejects_wrong_window_incomplete_and_flagged_stats(self):
        for gfx in [GFX.replace('StageActivity', ''), GFX.replace('Window:\n', 'Window: Other\n'),
                    GFX.replace('0,11,', '1,11,'), GFX.replace('0,12,', '0,11,'),
                    GFX.replace('8000000,', '0,'), GFX[:-6]]:
            with self.subTest(gfx=gfx), self.assertRaises(ValueError):
                measure([draw(11, 2), draw(12, 11)], gfx, '')

    def test_rejects_trace_loss_before_querying_frames(self):
        trace = Mock()
        trace.query.return_value = ['ftrace_cpu_has_data_loss']
        with self.assertRaisesRegex(ValueError, 'data loss'):
            analyze(trace, GFX, '')
        self.assertEqual(1, trace.query.call_count)
