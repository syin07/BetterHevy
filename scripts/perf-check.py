#!/usr/bin/env python3
"""Performance check on the installed app (PRD 5), on the headless lead emulator.

    scripts/perf-check.py <backup file name in the emulator's Downloads>

Imports the given backup through Settings (so the app must be installed, ideally the
release build, and no workout may be in progress), then prints:

- cold start time, five runs (`am start -W`, milliseconds to the first frame);
- how long History, a workout's detail, Progress and an exercise graph take to show
  their content after the tap (wall clock, including about 0.3 s of adb overhead);
- frame times while scrolling History and Progress (`dumpsys gfxinfo`).

Make the backup files with scripts/make-large-backup.py and push them with
`adb -s emulator-5554 push <file> /sdcard/Download/`. Run it once with a small history
and once with the large one: the emulator draws in software, so only the difference
between the two says anything about the data.
"""

import re
import sys
import time

from adbui import ACTIVITY, PACKAGE, adb, find, nodes, on_screen, tap


def wait_for(predicate, timeout=30.0):
    start = time.time()
    while time.time() - start < timeout:
        if predicate():
            return time.time() - start
        time.sleep(0.05)
    raise SystemExit("FAIL: the screen did not show the expected content")


def frame_stats():
    out = adb("shell", "dumpsys", "gfxinfo", PACKAGE)
    keys = ["Total frames rendered", "Janky frames", "50th percentile", "90th percentile", "95th percentile"]
    return "; ".join(line.strip() for line in out.splitlines() if any(line.strip().startswith(k) for k in keys))


def scroll(times):
    adb("shell", "dumpsys", "gfxinfo", PACKAGE, "reset")
    for _ in range(times):
        adb("shell", "input", "swipe", "540", "1700", "540", "500", "150")
        time.sleep(0.7)
    return frame_stats()


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    backup = sys.argv[1]

    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    find("Settings", timeout=30)
    tap("Settings", 1.5)
    adb("shell", "input", "swipe", "540", "1800", "540", "900", "300")
    time.sleep(1)
    tap("Import backup", 2.5)
    tap(backup, 3.0)
    started = time.time()
    tap("Replace everything", 0.1)
    wait_for(lambda: any(text.startswith("Backup restored") for text, _, _, _ in nodes()), 120)
    restored = next(text for text, _, _, _ in nodes() if text.startswith("Backup restored"))
    print(f"import: {time.time() - started:.1f} s ({restored})")

    times = []
    for _ in range(5):
        adb("shell", "am", "force-stop", PACKAGE)
        time.sleep(1.5)
        out = adb("shell", "am", "start", "-W", "-n", ACTIVITY)
        times.append(int(re.search(r"TotalTime: (\d+)", out).group(1)))
        time.sleep(2)
    print(f"cold start (ms): {times}")

    find("History")
    x, y = find("History")
    adb("shell", "input", "tap", str(x), str(y))
    shown = wait_for(lambda: any("exercise" in text for text, _, _, _ in nodes()))
    print(f"History list shown after {shown:.2f} s")
    print("History scroll:", scroll(6))

    # A row well inside the list, so the tap cannot land on a month header or the top bar.
    first = next((x, y) for text, _, x, y in nodes() if "exercise" in text and 800 < y < 1700)
    adb("shell", "input", "tap", str(first[0]), str(first[1]))
    shown = wait_for(lambda: any(text.startswith("Duration") for text, _, _, _ in nodes()))
    print(f"workout detail shown after {shown:.2f} s")
    adb("shell", "input", "keyevent", "4")
    time.sleep(1)

    x, y = find("Progress")
    adb("shell", "input", "tap", str(x), str(y))
    shown = wait_for(lambda: on_screen("Workouts per week"))
    print(f"Progress shown after {shown:.2f} s")
    print("Progress scroll:", scroll(4))
    name = next((text, x, y) for text, _, x, y in nodes() if text in ("Running", "Bench Press", "Squat", "Deadlift"))
    adb("shell", "input", "tap", str(name[1]), str(name[2]))
    shown = wait_for(lambda: on_screen("Personal records"))
    print(f"exercise graph ({name[0]}) shown after {shown:.2f} s")
    adb("shell", "input", "keyevent", "4")
    return 0


if __name__ == "__main__":
    sys.exit(main())
