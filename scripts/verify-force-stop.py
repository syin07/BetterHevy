#!/usr/bin/env python3
"""Force-stop check (PRD 2.3 and 4.3; milestone M1, lines 2 and 3).

Drives the real app on the headless lead emulator through adb: starts a workout,
types values into several fields and a workout note without ticking anything, kills
the app, reopens it, and checks that every typed value and the note are still shown and that the timer counts from
the workout's start, not from the reopening.

    scripts/verify-force-stop.py            build is not included: install the APK first

Exits 0 when everything matches, 1 on any mismatch. The app's data on the lead
emulator is cleared at the start.
"""

import sys
import time

from adbui import ACTIVITY, DUMP, PACKAGE, adb, field_text, find, nodes, tap, timer_seconds, type_into

KILLED_FOR_SECONDS = 8
NOTE = "kept after kill"


def main() -> int:
    typed = {
        "Weight, set 1": "61.5",
        "Reps, set 1": "7",
        "Weight, set 2": "70",
        "Reps, set 2": "12",
    }

    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "pm", "clear", PACKAGE)
    # Clearing the data also forgets the notification permission; grant it so the
    # one-time permission dialog does not cover the workout screen.
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS", check=False)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    find("Start workout", timeout=30)  # a first start after clearing data can be slow
    tap("Start workout", 1.5)
    started_at = time.time()
    tap("Add exercise", 1.0)
    if not any(desc == "Weight, set 1" for _, desc, _, _ in nodes()):
        # The exercise picker is open: choose the first strength exercise.
        tap("Bench Press", 1.0)
    tap("Add set", 1.0)
    for label, value in typed.items():
        type_into(label, value)
    type_into("Workout note", "kept%safter%skill")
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

    if not any(text == NOTE for text, _, _, _ in nodes()):
        failures.append(f"the workout note '{NOTE}' is not shown after the kill")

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
    print(f"OK: {len(typed)} typed values, the workout note and the timer ({before}s -> {after}s) survived a force stop")
    return 0


if __name__ == "__main__":
    sys.exit(main())
