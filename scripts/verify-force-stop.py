#!/usr/bin/env python3
"""Force-stop check (PRD 2.3 and 4.3; milestone M1, lines 2 and 3).

Drives the real app on the headless lead emulator through adb: starts a workout,
types values into several fields without ticking anything, kills the app, reopens
it, and checks that every typed value is still shown and that the timer counts from
the workout's start, not from the reopening.

    scripts/verify-force-stop.py            build is not included: install the APK first

Exits 0 when everything matches, 1 on any mismatch. The app's data on the lead
emulator is cleared at the start.
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

SERIAL = os.environ.get("ANDROID_SERIAL", "emulator-5554")
SDK = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Library/Android/sdk"))
ADB = os.path.join(SDK, "platform-tools", "adb")
PACKAGE = "app.setlist"
ACTIVITY = f"{PACKAGE}/.MainActivity"
KILLED_FOR_SECONDS = 8


DUMP = "/sdcard/setlist-ui.xml"


def adb(*args: str, check: bool = True) -> str:
    """Runs one adb command with a time limit, so a stuck device cannot hang the check."""
    try:
        result = subprocess.run(
            [ADB, "-s", SERIAL, *args], capture_output=True, text=True, check=check, timeout=30,
        )
    except subprocess.TimeoutExpired:
        raise SystemExit(f"FAIL: adb {' '.join(args)} did not finish in 30 s")
    except subprocess.CalledProcessError as error:
        raise SystemExit(f"FAIL: adb {' '.join(args)}: {error.stderr.strip()}")
    return result.stdout


def nodes():
    """Every node on screen as (text, content description, centre x, centre y).

    The dump file is deleted first and the dump must report success, so a failed
    dump can never be answered from an older screen (for example the one from
    before the force stop).
    """
    for _ in range(10):
        adb("shell", "rm", "-f", DUMP)
        dumped = adb("shell", "uiautomator", "dump", DUMP, check=False)
        if "dumped to" in dumped:
            break
        time.sleep(0.5)
    else:
        raise SystemExit("FAIL: could not read the screen (uiautomator dump kept failing)")
    root = ET.fromstring(adb("shell", "cat", DUMP))
    found = []
    for node in root.iter("node"):
        match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if not match:
            continue
        x1, y1, x2, y2 = map(int, match.groups())
        found.append((node.get("text", ""), node.get("content-desc", ""), (x1 + x2) // 2, (y1 + y2) // 2))
    return found


def find(label: str, timeout: float = 10.0):
    """Centre of the first node whose text or description equals label."""
    deadline = time.time() + timeout
    while True:
        for text, desc, x, y in nodes():
            if text == label or desc == label:
                return x, y
        if time.time() > deadline:
            raise SystemExit(f"FAIL: '{label}' is not on screen")
        time.sleep(0.5)


def tap(label: str, pause: float = 1.0):
    x, y = find(label)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(pause)


def type_into(label: str, value: str):
    tap(label, 0.6)
    adb("shell", "input", "text", value)
    time.sleep(0.4)


def field_text(label: str) -> str:
    """Text shown in the set field described by label."""
    x, y = find(label)
    for text, desc, nx, ny in nodes():
        if text and (nx, ny) == (x, y):
            return text
    return ""


def timer_seconds() -> int:
    for text, _, _, _ in nodes():
        if re.fullmatch(r"\d+:\d\d(:\d\d)?", text):
            parts = [int(p) for p in text.split(":")]
            seconds = 0
            for part in parts:
                seconds = seconds * 60 + part
            return seconds
    raise SystemExit("FAIL: no timer on screen")


def main() -> int:
    typed = {
        "Weight, set 1": "61.5",
        "Reps, set 1": "7",
        "Weight, set 2": "70",
        "Reps, set 2": "12",
    }

    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "pm", "clear", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    tap("Start workout", 1.5)
    started_at = time.time()
    tap("Add exercise", 1.0)
    if not any(desc == "Weight, set 1" for _, desc, _, _ in nodes()):
        # The exercise picker is open: choose the first strength exercise.
        tap("Bench Press", 1.0)
    tap("Add set", 1.0)
    for label, value in typed.items():
        type_into(label, value)
    adb("shell", "input", "keyevent", "4")  # hide the keyboard; nothing is ticked
    time.sleep(0.5)

    before = timer_seconds()
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "rm", "-f", DUMP)
    time.sleep(KILLED_FOR_SECONDS)
    # A plain reopen, as from the launcher: Home offers to resume the workout.
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    tap("Resume workout", 1.0)
    find("Weight, set 1")

    failures = []
    for label, value in typed.items():
        shown = field_text(label)
        if shown != value:
            failures.append(f"{label}: typed {value}, shows '{shown}' after the kill")

    after = timer_seconds()
    since_start = time.time() - started_at
    if after < before + KILLED_FOR_SECONDS:
        failures.append(f"timer went from {before}s to {after}s across a {KILLED_FOR_SECONDS}s kill")
    if abs(after - since_start) > 4:
        failures.append(f"timer shows {after}s but the workout started {since_start:.0f}s ago")

    # Leave the emulator clean.
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "pm", "clear", PACKAGE)

    if failures:
        for failure in failures:
            print("FAIL:", failure)
        return 1
    print(f"OK: {len(typed)} typed values and the timer ({before}s -> {after}s) survived a force stop")
    return 0


if __name__ == "__main__":
    sys.exit(main())
