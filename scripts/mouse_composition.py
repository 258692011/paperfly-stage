"""Measure the workbench's part of a short external-display drag offline.

Capture gfx + view atrace for cn.paperfly.workbench around a single drag and
reset/dump that process's gfxinfo framestats around the same gesture. Keep
the whole gesture in both buffers. With perfetto (tested with 0.60.0), run
    python3 scripts/mouse_composition.py wb.trace host.gfx
The default empty window title is the unnamed Presentation on the API 36
fixture. Supply --window for a different exact title. This measures host
work from the first TextureView draw in each frame, not physical presentation
or the age of the app buffer. Compare video separately for pointer alignment.
"""
import argparse
import csv
import json
from pathlib import Path
import re
import statistics


TEXTURE_DRAWS = """
SELECT p.pid, to_monotonic(s.ts) AS start, f.name AS frame_name, d.name AS window_name, f.id AS frame_id
FROM slice s
JOIN thread_track k ON k.id=s.track_id
JOIN thread t USING(utid)
JOIN process p USING(upid)
-- Ignore nested "doFrame - resynced to ..." spans. Framestats uses the outer token.
LEFT JOIN ancestor_slice(s.id) f ON f.name GLOB 'Choreographer#doFrame [0-9]*'
LEFT JOIN ancestor_slice(s.id) d ON d.name GLOB 'draw-VRI*'
WHERE p.name='cn.paperfly.workbench' AND s.name='TextureView#draw()'
ORDER BY s.ts
"""
DATA_LOSS = "SELECT name FROM stats WHERE severity='data_loss' AND value>0"


def frame_stats(text, window):
    processes = re.findall(r'Graphics info for pid (\d+) \[cn\.paperfly\.workbench\]', text)
    sections = re.split(r'^Window: *([^\r\n]*)\r?$', text, flags=re.MULTILINE)
    selected = [body for title, body in zip(sections[1::2], sections[2::2]) if title == window]
    if len(processes) != 1 or len(selected) != 1:
        raise ValueError('expected one workbench process and one matching window')
    blocks = selected[0].split('---PROFILEDATA---')
    if len(blocks) != 3:
        raise ValueError('expected one complete framestats block')
    frames = {}
    for row in csv.DictReader(blocks[1].strip().splitlines()):
        token = int(row['FrameTimelineVsyncId'])
        if token in frames:
            raise ValueError('ambiguous vsync ID')
        frames[token] = row
    return int(processes[0]), frames


def measure(draws, gfx, window):
    pid, frames = frame_stats(gfx, window)
    first = {}
    for draw in draws:
        if draw.pid != pid or not draw.window_name:
            raise ValueError('workbench restarted or missing window ancestry')
        if draw.window_name != f'draw-VRI[{window}]':
            continue
        match = re.fullmatch(r'Choreographer#doFrame (\d+)', draw.frame_name or '')
        if not match or draw.start is None:
            raise ValueError('missing vsync or monotonic clock')
        token = int(match[1])
        if token not in frames or token <= 0:
            raise ValueError('unmatched texture frame, check both capture intervals')
        row = frames[token]
        if int(row['Flags']) or not (0 < int(row['DrawStart']) <= draw.start <= int(row['SyncQueued'])
                                     < int(row['GpuCompleted']) <= int(row['FrameCompleted']) < 2**63 - 1):
            raise ValueError('flagged frame or inconsistent frame timestamps')
        if token in first and first[token].frame_id != draw.frame_id:
            raise ValueError('multiple doFrame calls for one vsync')
        if token not in first or draw.start < first[token].start:
            first[token] = draw
    if len(first) < 2:
        raise ValueError('not enough matched texture frames')

    def elapsed(end):
        ms = [(int(frames[token][end]) - draw.start) / 1e6 for token, draw in first.items()]
        return dict(median=round(statistics.median(ms), 2),
                    p95=round(statistics.quantiles(ms, n=100, method='inclusive')[94], 2))

    return dict(textureFrames=len(first), textureToGpuCompletedMs=elapsed('GpuCompleted'),
                textureToFrameCompletedMs=elapsed('FrameCompleted'))


def analyze(trace, gfx, window):
    if list(trace.query(DATA_LOSS)):
        raise ValueError('Perfetto reported data loss')
    return measure(trace.query(TEXTURE_DRAWS), gfx, window)


if __name__ == '__main__':
    from perfetto.trace_processor import TraceProcessor

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('trace')
    parser.add_argument('framestats', type=Path)
    parser.add_argument('--window', default='')
    args = parser.parse_args()
    with TraceProcessor(trace=args.trace) as processor:
        print(json.dumps(analyze(processor, args.framestats.read_text(), args.window), indent=2))
