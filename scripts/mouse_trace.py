"""Small, mouse-only evdev traces. Never replay key codes from an arbitrary recording."""
import re

DOWN = (1, 272, 1)
UP = (1, 272, 0)
GESTURES = {
    "click": [(0, DOWN), (95, UP)],
    "context": [(0, (1, 273, 1)), (115, (1, 273, 0))],
    "type": [(0, DOWN), (95, UP)],
    "wheel": [(0, (2, 8, -1))],
    "drag": [(0, DOWN), (130, (2, 0, 4))] + [(22, (2, 0, 4))] * 16 + [(105, UP)],
}


def read_drag(lines):
    """Strict subset of getevent -qt from a single mouse, one horizontal drag."""
    reports = []
    pending = None
    previous = None
    for line in lines:
        match = re.fullmatch(r"\[\s*(\d+\.\d+)\]\s+([\da-f]{4})\s+([\da-f]{4})\s+([\da-f]{8})",
                             line.strip())
        if not match:
            raise ValueError("expected single-device getevent -qt")
        stamp = round(float(match[1]) * 1000)
        event = tuple(int(s, 16) for s in match.groups()[1:])
        if event[:2] == (4, 4):  # MSC_SCAN, never replay
            continue
        if event != (0, 0, 0):
            if pending is not None:
                raise ValueError("multiple events per report")
            pending = event
            continue
        if pending is None:
            raise ValueError("empty report")
        delay = stamp - previous if previous is not None else 0
        if not 0 <= delay <= 1000:
            raise ValueError("invalid time interval")
        reports.append((delay, pending))
        previous, pending = stamp, None

    if (pending is not None or not 4 <= len(reports) <= 256 or reports[0][1] != DOWN
            or reports[-1][1] != UP or sum(t for t, _ in reports) > 5000):
        raise ValueError("expected one complete primary drag")
    distance = 0
    for _, (kind, axis, delta) in reports[1:-1]:
        if (kind, axis) != (2, 0) or not 1 <= delta <= 20:
            raise ValueError("only small rightward mouse movements supported")
        distance += delta
    if not 15 <= distance <= 120:
        raise ValueError("drag outside fixture range")
    return reports
