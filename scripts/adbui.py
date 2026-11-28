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
