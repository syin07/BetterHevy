#!/usr/bin/env python3
"""Upgrade check (PRD 2.3; milestones M6, M7 and M8).

Installs a released version on the headless lead emulator (1.0 unless --from names
another file), uses it the way the user has (two routines with different set counts,
a finished workout, and a workout started from a routine left in progress with typed
values), then installs a release build of the current code over it, without
uninstalling, and checks that everything is still there. That update runs the
database migrations on a database that the released app really created.

When the released version already plans values in routines (1.1 and later), the
routines are given planned values too, and the check covers them: the routines'
sheets read the same after the update, and the workout in progress still shows its
plan. After the update the check uses Edit columns in the routine editor (M8).

    scripts/verify-upgrade.py                  from ~/setlist-release/Setlist-1.0.125.apk
    scripts/verify-upgrade.py --from OLD.apk   from another released file
    scripts/verify-upgrade.py --to NEW.apk     to a release file that is already built
                                               (for example the one scripts/release.sh made)

Exits 0 when everything is intact, 1 otherwise. The app is uninstalled from the lead
emulator at the start and at the end, whatever the outcome (a release build and a
debug build are signed with different keys and cannot replace each other), so any
app data on that emulator is lost. Needs the release key in ~/setlist-release/.

If the released file is gone, rebuild it from the commit it was made from:
    git worktree add /tmp/setlist-1.0 f3dea2d && cd /tmp/setlist-1.0 \\
      && ./gw :app:assembleRelease -Psetlist.versionCode=125
and pass app/build/outputs/apk/release/app-release.apk from there with --from.
"""

import os
import shutil
import subprocess
import sys
import tempfile
import time

from adbui import (
    ACTIVITY, PACKAGE, adb, back, descriptions, find, find_all, on_screen, pick_exercise, require_lead_emulator, set_field,
    tap, tap_nth, texts, type_into,
)

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APK = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk")
RELEASED = os.path.expanduser("~/setlist-release/Setlist-1.0.125.apk")


def build(version_code: int, to: str):
    """Builds the signed release APK of the current code with the given version code."""
    print(f"Building the release APK of the current code with version code {version_code}...")
    result = subprocess.run(
        [os.path.join(ROOT, "gw"), ":app:assembleRelease", f"-Psetlist.versionCode={version_code}"],
        capture_output=True, text=True, cwd=ROOT,
    )
    if result.returncode != 0:
        print(result.stdout[-2000:], result.stderr[-2000:])
        raise SystemExit("FAIL: the release build failed (is there a release key? run scripts/release.sh once)")
    shutil.copy(APK, to)


def installed_version() -> int:
    for line in adb("shell", "dumpsys", "package", PACKAGE).splitlines():
        if "versionCode=" in line:
            return int(line.strip().split("versionCode=")[1].split()[0])
    return -1


def history_rows():
    """The texts of the History list that name a workout or its contents."""
    return [t for t in texts() if "workout" in t.lower() or "exercise" in t.lower()]


def option(name: str):
    """The value given after the option, or None when the option is not used."""
    if name not in sys.argv:
        return None
    index = sys.argv.index(name) + 1
    if index >= len(sys.argv):
        raise SystemExit(f"{name} needs a file\n{__doc__}")
    return sys.argv[index]


def main() -> int:
    require_lead_emulator()
    old = option("--from") or RELEASED
    prebuilt = option("--to")
    if not os.path.isfile(old):
        raise SystemExit(f"FAIL: the released app file {old} is not there (see the top of this script)")
    if prebuilt is not None and not os.path.isfile(prebuilt):
        raise SystemExit(f"FAIL: the new app file {prebuilt} is not there")
    work = tempfile.mkdtemp(prefix="setlist-upgrade-")
    try:
        return check(old, prebuilt, work)
    finally:
        # Always leave the lead emulator without the release build: a debug build is
        # signed with another key and could not be installed over it.
        adb("uninstall", PACKAGE, check=False)
        shutil.rmtree(work, ignore_errors=True)


def sheet_sets():
    """The set lines of the routine sheet that is open ("Set 1: Weight 60 kg, Reps 8")."""
    return [t for t in texts() if t.startswith("Set ") and ":" in t]


def use_the_old_version():
    """What the user has done in the released version before the update arrives.

    Returns the values typed into the workout in progress, and, when the released
    version plans values in routines, what each routine's sheet says about its sets
    (None for version 1.0, which has no such sheet).
    """
    # A routine with set counts that are not the default: Bench Press 4 sets, Squat 2 sets.
    tap("New routine", 1.5)
    type_into("Routine name", "Upgrade%sroutine")
    back()
    pick_exercise("Bench Press")
    # 1.0 has a set counter per exercise; 1.1 and later have a row per set with planned values.
    plans = on_screen("Add set")
    pick_exercise("Squat")
    if plans:
        tap_nth("Add set", 0, 0.8)
        tap("Remove set 3 of Squat", 0.8)
        # The first match of a label is Bench Press, the first card.
        for label, value in (("Weight, set 1", "60"), ("Reps, set 1", "8"), ("Weight, set 2", "62.5"), ("Reps, set 2", "6")):
            type_into(label, value)
        back()
    else:
        tap_nth("+", 0, 0.6)
        tap_nth("−", 1, 0.6)
    tap("Save", 1.5)
    find("Upgrade routine")

    # A second routine, for a run: Treadmill run, 3 sets.
    tap("New routine", 1.5)
    type_into("Routine name", "Run%sday")
    back()
    pick_exercise("Treadmill run")
    if plans:
        # 1.00 km in 5:00; the speed (12.0 km/h) is calculated.
        type_into("Distance, set 1", "1")
        type_into("Duration, set 1", "5:00")
        back()
    tap("Save", 1.5)
    find("Run day")

    sheets = None
    if plans:
        sheets = {}
        for routine in ("Upgrade routine", "Run day"):
            tap_nth(routine, 0, 1.5)
            sheets[routine] = sheet_sets()
            back()
        if not any("Weight 60" in line for line in sheets["Upgrade routine"]) or \
                not any("Distance 1" in line and "Speed" in line for line in sheets["Run day"]):
            raise SystemExit(f"FAIL: the planned values are not on the routines' sheets before the update: {sheets}")

    # A finished workout.
    tap("Start workout", 1.5)
    pick_exercise("Bench Press")
    type_into("Weight, set 1", "61.5")
    type_into("Reps, set 1", "7")
    back()
    tap("Set 1 done", 0.8)
    tap("Finish", 1.0)
    if on_screen("Finish workout?"):
        tap("Finish", 1.5)
    time.sleep(1.5)
    # Whatever the app shows after finishing, get back to Home.
    if not on_screen("Home"):
        back(1.0)
    tap("Home", 1.0)

    # A workout started from the first routine, left in progress with typed, unticked values.
    tap("Upgrade routine", 1.5)
    tap("Start", 2.0)
    typed = {"Weight, set 1": "22.5", "Reps, set 1": "11"}
    for label, value in typed.items():
        type_into(label, value)
    back()
    tap("Close workout view", 1.0)
    return typed, sheets


def check(old: str, prebuilt, work: str) -> int:
    new = os.path.join(work, "new.apk")
    if prebuilt is not None:
        shutil.copy(prebuilt, new)
        adb("uninstall", PACKAGE, check=False)
        adb("install", new, timeout=180)
        new_code = installed_version()
        print(f"The new version is the given file (version code {new_code}).")
    else:
        new_code = int(subprocess.run(
            ["git", "rev-list", "--count", "HEAD"], capture_output=True, text=True, cwd=ROOT, check=True,
        ).stdout.strip())
        build(new_code, new)

    adb("uninstall", PACKAGE, check=False)
    adb("install", old, timeout=180)
    old_code = installed_version()
    print(f"Installed the released version (version code {old_code}).")
    if old_code >= new_code:
        raise SystemExit(f"FAIL: the current code's version code {new_code} is not above the released {old_code}")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS", check=False)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    find("Start workout", timeout=30)

    typed, sheets = use_the_old_version()

    # What History shows before the update (with the workout in progress still open).
    tap("History", 1.5)
    history_before = history_rows()
    if not any("1 exercise" in t for t in history_before):
        raise SystemExit(f"FAIL: the finished workout is not in History before the update: {history_before}")

    # The update: install the new version over the old one, keeping the data.
    adb("logcat", "-c")
    adb("install", "-r", new, timeout=180)
    version = installed_version()
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    time.sleep(2.0)

    failures = []
    if version != new_code:
        failures.append(f"version code after the update is {version}, expected {new_code}")

    # History is unchanged, and the finished workout still holds what was logged.
    tap("History", 1.5)
    history_after = history_rows()
    if history_after != history_before:
        failures.append(f"History changed across the update: {history_before} -> {history_after}")
    finished = next((t for t in texts() if "workout" in t.lower() and t != "No workouts yet"), None)
    if finished is None:
        failures.append("the finished workout is not in History after the update")
    else:
        tap_nth(finished, 0, 2.0)
        logged = (set_field("Weight, set 1")[0], set_field("Reps, set 1")[0])
        if logged != ("61.5", "7"):
            failures.append(f"the finished workout's set shows {logged} after the update, logged 61.5 and 7")
        if len(descriptions("Weight, set ")) != 1 or not on_screen("Bench Press"):
            failures.append(f"the finished workout's exercises or sets changed: {texts()}")
        back(1.5)
    tap("Home", 1.5)

    # The workout in progress: typed values and the routine's rows (4 and 2).
    if on_screen("Resume workout"):
        tap("Resume workout", 1.5)
        for label, value in typed.items():
            shown = set_field(label)[0]
            if shown != value:
                failures.append(f"{label}: typed {value}, holds '{shown}' after the update")
        # Bench Press with four rows, then Squat with two, in that order.
        cards = [t for t in texts() if t in ("Bench Press", "Squat")]
        rows = descriptions("Weight, set ")
        want_rows = [f"Weight, set {n}" for n in (1, 2, 3, 4, 1, 2)]
        if cards != ["Bench Press", "Squat"] or rows != want_rows:
            failures.append(f"the workout in progress shows {cards} with rows {rows} after the update, "
                            f"expected Bench Press and Squat with {want_rows}")
        if sheets is not None:
            # The plan the workout took at its start: set 2 was planned as 62.5 kg for 6.
            plan = (set_field("Weight, set 2"), set_field("Reps, set 2"))
            if plan != (("", "62.5"), ("", "6")):
                failures.append(f"set 2 of the workout in progress shows {plan} after the update, "
                                "expected nothing typed and the planned 62.5 and 6 greyed")
            # Set 3 had no plan, and the one finished workout had a single set: nothing to show.
            unplanned = (set_field("Weight, set 3"), set_field("Reps, set 3"))
            if unplanned != (("", ""), ("", "")):
                failures.append(f"set 3 of the workout in progress shows {unplanned} after the update, "
                                "expected it empty: it was not planned")
        tap("Close workout view", 1.0)
    else:
        failures.append("the workout in progress is gone after the update")

    # The routines: same exercises in the same order, same set counts, and the same plan
    # (nothing planned when the released version could not plan).
    for routine, expected in (("Upgrade routine", [("Bench Press", 4), ("Squat", 2)]), ("Run day", [("Treadmill run", 3)])):
        if not on_screen(routine):
            failures.append(f"the routine '{routine}' is gone after the update")
            continue
        tap_nth(routine, 0, 1.5)
        shown = texts()
        names = [t for t in shown if t in [name for name, _ in expected]]
        sets = [t for t in shown if t.startswith("Set ") and ":" in t]
        want_sets = [f"Set {n + 1}: nothing planned" for _, count in expected for n in range(count)]
        if sheets is not None:
            want_sets = sheets[routine]
            if len(want_sets) != sum(count for _, count in expected):
                failures.append(f"'{routine}' had {len(want_sets)} set lines before the update, expected {expected}")
        if names != [name for name, _ in expected]:
            failures.append(f"'{routine}' lists {names} after the update, expected {[n for n, _ in expected]}")
        if sets != want_sets:
            failures.append(f"'{routine}' shows sets {sets} after the update, expected {want_sets}")
        back()

    # The routine from the released version takes planned values: type them in the editor
    # (set 3 is empty whatever the released version was), and the sheet shows them.
    if on_screen("Upgrade routine"):
        tap_nth("Upgrade routine", 0, 1.5)
        tap("Edit", 2.0)
        type_into("Weight, set 3", "50")
        type_into("Reps, set 3", "5")
        back()
        tap("Save", 2.0)
        planned = [t for t in texts() if t.startswith("Set 3: Weight 50")]
        if not planned or "Reps 5" not in planned[0]:
            failures.append(f"a planned value typed after the update is not on the routine's sheet: {descriptions('Set ')}")
        back()

    # Edit columns in the routine editor (M8): give the run an Incline column, plan a value
    # in it, and the sheet shows it beside what was planned before.
    if on_screen("Run day"):
        tap_nth("Run day", 0, 1.5)
        before = sheet_sets()
        if before:
            tap("Edit", 2.0)
        if not before:
            failures.append("the run's sheet lists no sets after the update, so Edit columns was not tried")
        elif not on_screen("Edit columns"):
            failures.append("the routine editor has no Edit columns button after the update")
            back()
        else:
            tap("Edit columns", 1.5)
            find("Columns for Treadmill run")
            tap("Incline", 0.8)
            # The dialog's Save is the lowest one on screen; the editor's own is in the top bar.
            x, y = max(find_all("Save"), key=lambda centre: centre[1])
            adb("shell", "input", "tap", str(x), str(y))
            time.sleep(2.0)
            type_into("Incline, set 1", "2")
            back()
            tap("Save", 2.0)
            after = sheet_sets()
            want = before[0].replace("Set 1: nothing planned", "Set 1: ")
            if not after or "Incline 2" not in after[0] or not after[0].startswith(want.rstrip()):
                failures.append(f"after Edit columns in the routine editor, the run's sheet shows {after}; "
                                f"before it showed {before}, and set 1 should now also hold Incline 2")
            if after[1:] != before[1:]:
                failures.append(f"Edit columns changed the run's other sets: {before} -> {after}")
        back()

    crashes = adb("logcat", "-d", "-s", "AndroidRuntime:E").strip()
    if "FATAL EXCEPTION" in crashes:
        failures.append("the app crashed after the update:\n" + crashes[-1500:])

    if failures:
        for failure in failures:
            print("FAIL:", failure)
        return 1
    plan_note = (" The routines' planned values and the plan of the workout in progress are intact too."
                 if sheets is not None else "")
    print(f"OK: version code {new_code} installed over the released version {old_code}; both routines with their "
          "exercises and set counts, the finished workout with its logged set, and the workout in progress with its "
          "rows and typed values are intact; the routine accepts planned values, and Edit columns in the routine "
          "editor adds a column that can be planned." + plan_note)
    return 0


if __name__ == "__main__":
    sys.exit(main())
