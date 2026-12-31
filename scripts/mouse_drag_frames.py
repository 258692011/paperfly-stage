#!/usr/bin/env python3
"""Measure simultaneous cursor/thumb positions in the fixed Android 16 slider replay."""
import json
from pathlib import Path
import statistics
import sys

from mouse_verdict import Unverified, roundtrip_verdict


def positions(image):
    # Fixed AVD crop. The dark arrow starts 1 px inside its white outline.
    # The enlarged pressed thumb intersects y=428, above the progress track.
    if image.size != (1600, 900):
        raise Unverified("unexpected display resolution")
    crop = image.crop((250, 428, 860, 470)).convert("RGB")
    pixels = crop.load()
    arrow = [x for y in range(25, 42) for x in range(crop.width) if max(pixels[x, y]) < 70]
    thumb = [x for x in range(crop.width) if pixels[x, 0][0] < 30
             and pixels[x, 0][1] > 90 and pixels[x, 0][2] > 80]
    if not thumb:  # Before press or after release.
        return None
    if (not 8 <= len(thumb) <= 20 or thumb[-1] - thumb[0] + 1 != len(thumb)
            or not 80 <= len(arrow) <= 145 or not 10 <= max(arrow) - min(arrow) <= 15):
        raise Unverified("ambiguous pressed thumb or missing cursor")
    return min(arrow) + 249, (thumb[0] + thumb[-1]) / 2 + 250


def summarize(samples, turn_x):
    # Ignore the stationary endpoints when computing gaps, but require evidence
    # of reaching and settling at the turn before accepting the return leg.
    turns = [i for i, (_, tip, dot) in enumerate(samples)
             if abs(tip - turn_x) <= 2 and abs(dot - turn_x) <= 6]
    if not turns:
        raise Unverified("missing settled turn")
    outward = [row for row in samples[:turns[0]] if turn_x + 2 < row[1] < 798]
    back = [row for row in samples[turns[-1]+1:] if turn_x + 2 < row[1] < 798]
    for leg, sign in ((outward, -1), (back, 1)):
        if (len(leg) < 2 or sign * (leg[-1][1] - leg[0][1]) < 100
                or any(sign * (b[1] - a[1]) < 0 for a, b in zip(leg, leg[1:]))):
            raise Unverified("insufficient or reversed travel")
    gaps = [abs(tip - dot) for _, tip, dot in outward + back]
    return dict(movingFrames=len(gaps), medianGapPx=statistics.median(gaps),
                maxGapPx=max(gaps), frames=samples)


def analyze(path):
    from PIL import Image
    data = json.loads(path.read_text(encoding="utf-8"))
    if (data["status"] != "PASS" or data["setup"]["path"] != "phone-activity-coordinates"
            or data["setup"]["sdk"] != "36" or len(data["steps"]) != 1):
        raise Unverified("requires completed API 36 roundtrip replay")
    step = data["steps"][0]
    if (step["step"] != ["a", "roundtrip", 800, 450]
            or roundtrip_verdict(step["before"], step["after"])):
        raise Unverified("unexpected slider result")
    target = step["after"]["a"]
    turn_x = 800 - target["events"][-2][6] + target["minDragX"]
    samples = []
    previous = -1
    for index, (stamp, name) in enumerate(data["frames"]):
        if stamp <= previous or name != f"external-{index:04d}.png":
            raise Unverified("inconsistent frame sequence")
        previous = stamp
        with Image.open(path.parent / name) as image:
            pair = positions(image)
        if pair is not None:
            samples.append([index, *pair])
    return summarize(samples, turn_x)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("usage: mouse_drag_frames.py PATH/TO/result.json")
    try:
        print(json.dumps(analyze(Path(sys.argv[1]))))
    except (Unverified, ImportError, OSError, KeyError, IndexError, ValueError, TypeError) as error:
        print("UNVERIFIED", error, file=sys.stderr)
        sys.exit(2)
