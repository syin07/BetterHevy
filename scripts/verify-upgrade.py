#!/usr/bin/env python3
"""Upgrade check (PRD 2.3 and milestone M6, line 2).

Builds the signed release APK twice from the current code, as version code 1 and as
version code 2, then on the headless lead emulator: installs version 1, logs a
finished workout, saves a routine and leaves a second workout in progress with typed
values, installs version 2 over it (no uninstall), and checks that the finished
workout, the routine and the workout in progress with its typed values are all
still there.

    scripts/verify-upgrade.py

Exits 0 when everything is intact, 1 otherwise. The app is uninstalled from the lead
emulator at the start and at the end, whatever the outcome (a release build and a
debug build are signed with different keys and cannot replace each other), so any
app data on that emulator is lost. Needs the release key (run scripts/release.sh once).
"""

import os
import shutil
import subprocess
import sys
import tempfile
import time

from adbui import ACTIVITY, PACKAGE, adb, field_text, find, on_screen, tap, texts, type_into

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APK = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk")


def build(version_code: int, to: str):
    """Builds the signed release APK with the given version code."""
    print(f"Building the release APK with version code {version_code}...")
    result = subprocess.run(
        [os.path.join(ROOT, "gw"), ":app:assembleRelease", f"-Psetlist.versionCode={version_code}"],
        capture_output=True, text=True, cwd=ROOT,
    )
    if result.returncode != 0:
        print(result.stdout[-2000:], result.stderr[-2000:])
        raise SystemExit("FAIL: the release build failed (is there a release key? run scripts/release.sh once)")
    shutil.copy(APK, to)


def installed_version() -> str:
    for line in adb("shell", "dumpsys", "package", PACKAGE).splitlines():
        if "versionCode=" in line:
            return line.strip().split("versionCode=")[1].split()[0]
    return "?"


def hide_keyboard():
    adb("shell", "input", "keyevent", "4")
    time.sleep(0.5)


def history_rows():
    """The texts of the History list that name a workout or its contents."""
    return [t for t in texts() if "workout" in t.lower() or "exercise" in t.lower()]


def main() -> int:
    work = tempfile.mkdtemp(prefix="setlist-upgrade-")
    try:
        return check(work)
    finally:
        # Always leave the lead emulator without the release build: a debug build is
        # signed with another key and could not be installed over it.
        adb("uninstall", PACKAGE, check=False)
        shutil.rmtree(work, ignore_errors=True)


def check(work: str) -> int:
    v1, v2 = os.path.join(work, "v1.apk"), os.path.join(work, "v2.apk")
    build(1, v1)
    build(2, v2)

    adb("uninstall", PACKAGE, check=False)
    adb("install", v1, timeout=120)
    if installed_version() != "1":
        raise SystemExit(f"FAIL: expected version code 1 installed, found {installed_version()}")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS", check=False)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)

    # A routine.
    tap("New routine", 1.5)
    type_into("Routine name", "Upgrade%sroutine")
    hide_keyboard()
    tap("Add exercise", 1.5)
    tap("Bench Press", 1.5)
    tap("Save", 1.5)
    find("Upgrade routine")

    # A finished workout.
    tap("Start workout", 1.5)
    tap("Add exercise", 1.5)
    tap("Bench Press", 1.5)
    type_into("Weight, set 1", "61.5")
    type_into("Reps, set 1", "7")
    hide_keyboard()
    tap("Set 1 done", 0.8)
    tap("Finish", 1.0)
    if on_screen("Finish workout?"):
        tap("Finish", 1.5)
    time.sleep(1.5)
    # Whatever the app shows after finishing, get back to Home.
    if not on_screen("Home"):
        adb("shell", "input", "keyevent", "4")
        time.sleep(1.0)
    tap("Home", 1.0)

    # A workout in progress with typed, unticked values.
    tap("Start workout", 1.5)
    tap("Add exercise", 1.5)
    tap("Arnold Press", 1.5)
    typed = {"Weight, set 1": "22.5", "Reps, set 1": "11"}
    for label, value in typed.items():
        type_into(label, value)
    hide_keyboard()

    # What History shows before the update (with the workout in progress still open).
    tap("Close workout view", 1.0)
    tap("History", 1.5)
    history_before = history_rows()
    if not any("1 exercise" in t for t in history_before):
        raise SystemExit(f"FAIL: the finished workout is not in History before the update: {history_before}")

    # The update: install version 2 over version 1, keeping the data.
    adb("install", "-r", v2, timeout=120)
    version = installed_version()
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    time.sleep(1.5)

    failures = []
    if version != "2":
        failures.append(f"version code after the update is {version}, expected 2")
    if not on_screen("Upgrade routine"):
        failures.append("the routine is gone after the update")
    if on_screen("Resume workout"):
        tap("Resume workout", 1.5)
        for label, value in typed.items():
            shown = field_text(label)
            if shown != value:
                failures.append(f"{label}: typed {value}, shows '{shown}' after the update")
        tap("Close workout view", 1.0)
    else:
        failures.append("the workout in progress is gone after the update")
    tap("History", 1.5)
    history_after = history_rows()
    if history_after != history_before:
        failures.append(f"History changed across the update: {history_before} -> {history_after}")

    if failures:
        for failure in failures:
            print("FAIL:", failure)
        return 1
    print("OK: version 2 installed over version 1; the finished workout, the routine and the "
          "workout in progress with its typed values are intact")
    return 0


if __name__ == "__main__":
    sys.exit(main())
