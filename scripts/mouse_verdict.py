"""Evaluate independent Android controls, not the number of injected events."""
PACKAGES = {k: "cn.paperfly.workbench.mouse." + k for k in ("a", "b")}
FIELDS = ("clicks", "contexts", "edits", "starts", "stops", "progress", "scroll", "text", "moves", "keys", "changes")
TARGETS = {"click": "button", "context": "button", "wheel": "list", "drag": "slider", "type": "editor"}


class Unverified(Exception):
    """Missing prerequisites/evidence must never turn into a pass."""


def windows(state):
    ids = set()
    for key, package in PACKAGES.items():
        window = state[key]
        if window["pkg"] != package or not window["session"] or window["display"] <= 0:
            raise Unverified("invalid test app or display")
        ids.add(window["display"])
    if len(ids) != 2:
        raise Unverified("expected two independent virtual displays")


def delta(before, after):
    if (before["session"] != after["session"] or before["display"] != after["display"]
            or before["time"] >= after["time"] or before["seq"] > after["seq"]):
        raise Unverified("activity restarted, moved or stale")
    events = [e for e in after["events"] if e[0] > before["seq"]]
    if [e[0] for e in events] != list(range(before["seq"] + 1, after["seq"] + 1)):
        raise Unverified("incomplete event history")
    if any(len(e) != 9 or not before["time"] <= e[1] <= after["time"] for e in events):
        raise Unverified("stale or incomplete event")
    return events


def editor_blurred(prior, target, release):
    """The editor can lose and regain focus even if the final string is correct."""
    old, new = prior.get("editorEvents"), target.get("editorEvents")
    if (not isinstance(old, list) or not isinstance(new, list)
            or len(new) >= 32 or new[:len(old)] != old):
        raise Unverified("missing or truncated editor history")
    last = prior["time"]
    blurred = False
    changes = 0
    for when, phase in new[len(old):]:
        if not last <= when <= target["time"]:
            raise Unverified("stale or reversed editor events")
        if phase == "change":
            changes += 1
        if when >= release and phase == "blur":
            blurred = True
        last = when
    if target["changes"] and changes != target["changes"]:
        raise Unverified("incomplete text change history")
    return blurred


def verdict(before, after, key, action):
    windows(before)
    windows(after)
    prior, target = before[key], after[key]
    other = "b" if key == "a" else "a"
    if prior["hover"] != TARGETS[action]:
        raise Unverified("pointer not over requested control")
    if action == "type" and prior["text"] != "":
        raise Unverified("editor was not empty")
    events = delta(prior, target)
    errors = []
    if delta(before[other], after[other]) or any(before[other][k] != after[other][k] for k in FIELDS):
        errors.append("other window changed or received input")
    if any((event[3] & 0x2002) != 0x2002 or event[8] != 3 for event in events):
        errors.append("mouse source/tool mismatch")
    # MOVE is coalesced separately. The test mouse advertises discrete button transitions.
    button = 2 if action == "context" else 1
    expected = ([(8, 0, 0)] if action == "wheel" else
                [(0, button, 0), (11, button, button), (12, 0, button), (1, 0, 0)])
    if [(e[2], e[4], e[5]) for e in events] != expected:
        errors.append("missing, extra or out-of-order button/scroll events")
    elif action != "wheel":
        if any(a[1] > b[1] for a, b in zip(events, events[1:])):
            errors.append("reversed timestamps")
        if action == "drag" and events[-1][6] <= events[0][6]:
            errors.append("rightward drag did not advance")
        if action != "drag" and any(abs(events[0][i] - events[-1][i]) > 1 for i in (6, 7)):
            errors.append("stationary release moved")
    changes = {"click": ("clicks",), "context": ("contexts",), "type": ("edits", "text", "keys", "changes"),
               "drag": ("starts", "stops", "moves", "progress"), "wheel": ("scroll",)}[action]
    for field in FIELDS:
        if field not in changes:
            valid = prior[field] == target[field]
        elif field == "keys":
            # InputConnection commits can bypass key listeners. Extra test key downs still fail.
            valid = 0 <= target[field] - prior[field] <= 2
        elif field == "changes":
            valid = (bool(events) and prior[field] == 0 and target[field] > 0
                     and events[-1][1] < target["firstChange"] <= target["time"])
        elif field == "text":
            valid = target[field] == "xy" and target["focus"] and not after[other]["focus"]
        elif field in ("scroll", "moves", "progress"):
            valid = target[field] > prior[field]
        else:
            valid = target[field] == prior[field] + 1
        if not valid:
            errors.append("unexpected " + field)
    if action == "type" and events and editor_blurred(prior, target, events[-1][1]):
        errors.append("editor lost window focus after release")
    if action == "wheel" and any(before[k]["focus"] != after[k]["focus"] for k in PACKAGES):
        errors.append("scroll changed editor focus")
    return errors


def roundtrip_verdict(before, after):
    """Compare application-local DOWN/UP and require a real leftward slider excursion."""
    windows(before)
    windows(after)
    prior, target = before["a"], after["a"]
    events = delta(prior, target)
    errors = []
    if delta(before["b"], after["b"]) or any(before["b"][k] != after["b"][k] for k in FIELDS):
        errors.append("other window changed or received input")
    if [(e[2:6], e[8]) for e in events] != [([0, 8194, 1, 0], 3), ([1, 8194, 0, 0], 3)]:
        errors.append("expected one primary mouse down and up")
    else:
        start, end = events
        if start[1] >= end[1]:
            errors.append("invalid drag timestamps")
        if abs(start[6] - 737) > 1 or abs(start[7] - 245) > 1:
            raise Unverified("unexpected initial pointer or window geometry")
        if not 0 <= target["minDragX"] <= start[6] - 250:
            errors.append("drag did not enter the compensated range")
        if abs(start[6] - end[6]) > 1 or abs(start[7] - end[7]) > 1:
            errors.append(f"release drift ({end[6] - start[6]}, {end[7] - start[7]}) px")
    if (target["starts"] != prior["starts"] + 1 or target["stops"] != prior["stops"] + 1
            or target["moves"] <= prior["moves"] or not 77 <= target["progress"] <= 81):
        errors.append("missing drag or unexpected final slider position")
    if any(prior[k] != target[k] for k in FIELDS if k not in ("starts", "stops", "moves", "progress")):
        errors.append("unrelated control changed")
    return errors
