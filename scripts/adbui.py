"""Small adb helpers shared by the scripts that drive the installed app on the headless
lead emulator (verify-force-stop.py, verify-upgrade.py). Nothing here opens a window."""

import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

SERIAL = os.environ.get("ANDROID_SERIAL", "emulator-5554")
SDK = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Library/Android/sdk"))
ADB = os.path.join(SDK, "platform-tools", "adb")
PACKAGE = "app.setlist"


def require_lead_emulator():
    """For the scripts that wipe the app's data: they may only run against an emulator, and
    never against the one the automated tests use. A phone's data would be lost for good."""
    if not SERIAL.startswith("emulator-") or SERIAL == "emulator-5556":
        raise SystemExit(f"FAIL: this check clears the app's data and only runs on the lead emulator "
                         f"(emulator-5554), not on {SERIAL}")
ACTIVITY = f"{PACKAGE}/.MainActivity"
DUMP = "/sdcard/setlist-ui.xml"


def adb(*args: str, check: bool = True, timeout: int = 30) -> str:
    """Runs one adb command with a time limit, so a stuck device cannot hang the check."""
    try:
        result = subprocess.run(
            [ADB, "-s", SERIAL, *args], capture_output=True, text=True, check=check, timeout=timeout,
        )
    except subprocess.TimeoutExpired:
        raise SystemExit(f"FAIL: adb {' '.join(args)} did not finish in {timeout} s")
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


def on_screen(label: str) -> bool:
    return any(text == label or desc == label for text, desc, _, _ in nodes())


def texts():
    """Every text and description currently on screen."""
    return [text or desc for text, desc, _, _ in nodes() if text or desc]


def find_all(label: str):
    """Centres of every node whose text or description equals label, top to bottom."""
    return [(x, y) for text, desc, x, y in nodes() if text == label or desc == label]


def tap_nth(label: str, index: int, pause: float = 1.0):
    """Taps the index-th node with this label (-1 is the last one on screen)."""
    deadline = time.time() + 10.0
    while True:
        hits = find_all(label)
        if len(hits) > (index if index >= 0 else -index - 1):
            break
        if time.time() > deadline:
            raise SystemExit(f"FAIL: '{label}' (number {index}) is not on screen")
        time.sleep(0.5)
    x, y = hits[index]
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(pause)


def back(pause: float = 0.8):
    """The system Back key: hides the keyboard, or leaves the screen."""
    adb("shell", "input", "keyevent", "4")
    time.sleep(pause)


def pick_exercise(name: str):
    """From a screen with an "Add exercise" button: opens the picker, searches and picks."""
    tap("Add exercise", 1.5)
    if on_screen("Clear search"):
        tap("Clear search", 0.6)
    type_into("Search exercises", name.replace(" ", "%s"))
    time.sleep(0.8)
    # The search field itself now holds the name; the list entry is the last match.
    tap_nth(name, -1, 1.5)


def descriptions(prefix: str):
    """Every text or description on screen that starts with prefix, top to bottom."""
    return [t for t in texts() if t.startswith(prefix)]


def _cells():
    """Every node on screen as (class, text, description, (x1, y1, x2, y2), checked)."""
    for _ in range(10):
        adb("shell", "rm", "-f", DUMP)
        dumped = adb("shell", "uiautomator", "dump", DUMP, check=False)
        if "dumped to" in dumped:
            break
        time.sleep(0.5)
    else:
        raise SystemExit("FAIL: could not read the screen (uiautomator dump kept failing)")
    found = []
    for node in ET.fromstring(adb("shell", "cat", DUMP)).iter("node"):
        match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if match:
            found.append((
                node.get("class", ""), node.get("text", ""), node.get("content-desc", ""),
                tuple(map(int, match.groups())), node.get("checked") == "true",
            ))
    return found


def set_field(label: str):
    """What the set field described by label holds, as (typed, placeholder).

    `typed` is the value in the field itself ("" when it is empty); `placeholder` is the
    greyed text an empty field shows ("" when there is none). A typed value is an editable
    text with the field's own bounds; a placeholder is a plain text drawn inside them.
    """
    cells = _cells()
    bounds = next((b for _, _, desc, b, _ in cells if desc == label), None)
    if bounds is None:
        raise SystemExit(f"FAIL: '{label}' is not on screen")
    x1, y1, x2, y2 = bounds
    typed = next((text for cls, text, _, b, _ in cells if cls.endswith("EditText") and b == bounds), "")
    inside = [
        text for cls, text, _, (a1, b1, a2, b2), _ in cells
        if text and cls.endswith("TextView") and a1 >= x1 and b1 >= y1 and a2 <= x2 and b2 <= y2
    ]
    return typed, ("" if typed else (inside[0] if inside else ""))


def placeholder_text(label: str) -> str:
    """The greyed text shown in the empty set field described by label ("" if none)."""
    return set_field(label)[1]


def is_checked(label: str) -> bool:
    """Whether the checkbox described by label is ticked."""
    return any(desc == label and checked for _, _, desc, _, checked in _cells())
