#!/usr/bin/env python3
"""Force-stop check (PRD 2.3 and 4.3; milestone M1, lines 2 and 3).

Drives the real app on the headless lead emulator through adb: starts a workout,
types values into several fields and a workout note without ticking anything, kills
the app, reopens it, and checks that every typed value and the note are still shown and that the timer counts from
the workout's start, not from the reopening.

Then the same for a routine with planned values (PRD 4.10; milestone M7): plans values
in the routine editor, saves, starts the routine, kills the app, reopens it, and checks
that the routine still holds its planned values, that the workout still shows them as
greyed placeholders, and that one tap on the checkbox logs them.

    scripts/verify-force-stop.py            build is not included: install the APK first

Exits 0 when everything matches, 1 on any mismatch. The app's data on the lead
emulator is cleared at the start.
"""

import sys
import time

from adbui import (
    ACTIVITY, DUMP, PACKAGE, adb, back, descriptions, field_text, find, nodes, pick_exercise,
    is_checked, set_field, tap, timer_seconds, type_into,
    require_lead_emulator,
)

KILLED_FOR_SECONDS = 8
NOTE = "kept after kill"


def main() -> int:
    require_lead_emulator()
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

    # Say what the first part found before the second part starts: the second part
    # stops the script if a screen it needs never appears.
    for failure in failures:
        print("FAIL:", failure)
    printed = len(failures)
    try:
        failures += planned_routine_check()
    except SystemExit as stopped:
        failures.append(str(stopped))

    # Leave the emulator clean.
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "pm", "clear", PACKAGE)

    if failures:
        for failure in failures[printed:]:
            print("FAIL:", failure)
        return 1
    print(f"OK: {len(typed)} typed values, the workout note and the timer ({before}s -> {after}s) survived a force stop; "
          "so did a routine's planned values and the workout started from it")
    return 0


def planned_routine_check():
    """A routine's planned values, and a workout started from it, across a force stop."""
    failures = []
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "pm", "clear", PACKAGE)
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS", check=False)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    find("Start workout", timeout=30)

    # Plan two sets in the routine editor; the third row stays empty.
    planned = {"Weight, set 1": "60", "Reps, set 1": "8", "Weight, set 2": "62.5", "Reps, set 2": "6"}
    tap("New routine", 1.5)
    type_into("Routine name", "Planned%sroutine")
    back()
    pick_exercise("Bench Press")
    for label, value in planned.items():
        type_into(label, value)
    back()
    tap("Save", 1.5)

    # Start it from its sheet: nothing is typed and nothing is ticked.
    tap("Planned routine", 1.5)
    on_sheet = descriptions("Set 1: Weight 60")
    if not on_sheet or "Reps 8" not in on_sheet[0]:
        failures.append(f"the routine's sheet does not show the planned first set: {descriptions('Set ')}")
    tap("Start", 2.0)
    find("Weight, set 1")
    for label, value in planned.items():
        typed_now, greyed = set_field(label)
        if typed_now != "" or greyed != value:
            failures.append(f"{label}: planned {value}, before the kill the field holds '{typed_now}' with placeholder '{greyed}'")

    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "rm", "-f", DUMP)
    time.sleep(KILLED_FOR_SECONDS)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    tap("Resume workout", 1.0)
    find("Weight, set 1")

    # The workout still carries its plan: greyed, not logged.
    for label, value in planned.items():
        typed_now, greyed = set_field(label)
        if typed_now != "" or greyed != value:
            failures.append(f"{label}: planned {value}, after the kill the field holds '{typed_now}' with placeholder '{greyed}'")
    for label in ("Weight, set 3", "Reps, set 3"):
        if set_field(label) != ("", ""):
            failures.append(f"{label}: nothing was planned, after the kill it shows {set_field(label)}")
    if is_checked("Set 1 done"):
        failures.append("set 1 is ticked after the kill although nothing was ticked")
    # One tap logs the planned set.
    tap("Set 1 done", 1.0)
    if not is_checked("Set 1 done"):
        failures.append("set 1 could not be ticked after the kill")
    for label in ("Weight, set 1", "Reps, set 1"):
        logged = set_field(label)[0]
        if logged != planned[label]:
            failures.append(f"{label}: ticking after the kill logged '{logged}', expected {planned[label]}")

    # The routine still holds its plan.
    tap("Close workout view", 1.0)
    tap("Planned routine", 1.5)  # the routine's card; the bar of the workout in progress is further down
    after = descriptions("Set ")
    planned_rows = (
        len(after) == 3
        and all(part in after[0] for part in ("Weight 60", "Reps 8"))
        and all(part in after[1] for part in ("Weight 62.5", "Reps 6"))
        and after[2] == "Set 3: nothing planned"
    )
    if not planned_rows:
        failures.append(f"the routine's planned values after the kill: {after}")
    return failures


if __name__ == "__main__":
    sys.exit(main())
