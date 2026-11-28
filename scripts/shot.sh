#!/bin/sh
# Saves a screenshot from the lead emulator to screenshots/<name>.png (not committed).
#   scripts/shot.sh home            default serial is the lead emulator
#   ANDROID_SERIAL=emulator-5556 scripts/shot.sh home
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
. "$DIR/env.sh"
SERIAL="${ANDROID_SERIAL:-$SETLIST_LEAD_SERIAL}"
OUT="$(dirname "$DIR")/screenshots"
mkdir -p "$OUT"
adb -s "$SERIAL" exec-out screencap -p > "$OUT/$1.png"
echo "$OUT/$1.png"
