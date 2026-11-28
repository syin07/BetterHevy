#!/bin/sh
# Headless Android emulators for Setlist. Never opens a window.
#
#   scripts/emulator.sh start [lead|test|all]   boot (creates the AVD if missing)
#   scripts/emulator.sh stop  [lead|test|all]
#   scripts/emulator.sh status
#
# lead = emulator-5554, driven by hand through adb by the lead.
# test = emulator-5556, used by scripts/emu-test.sh for automated tests.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
. "$DIR/env.sh"

IMAGE="system-images;android-37.0;default;arm64-v8a"
DEVICE="pixel_6"
LOG_DIR="${TMPDIR:-/tmp}/setlist-emulator"
mkdir -p "$LOG_DIR"

# Runs a command with a time limit (macOS has no `timeout`), so a stuck adb cannot hang us.
limited() {
  seconds="$1"
  shift
  perl -e 'alarm shift; exec @ARGV' "$seconds" "$@"
}

avd_name() { [ "$1" = "lead" ] && echo "setlist_lead" || echo "setlist_test"; }
port_of() { [ "$1" = "lead" ] && echo 5554 || echo 5556; }

ensure_avd() {
  name="$(avd_name "$1")"
  if ! emulator -list-avds 2>/dev/null | grep -qx "$name"; then
    echo "Creating AVD $name"
    echo no | avdmanager create avd -n "$name" -k "$IMAGE" -d "$DEVICE" >/dev/null
    cfg="$HOME/.android/avd/$name.avd/config.ini"
    {
      echo "hw.keyboard=yes"
      echo "hw.ramSize=2048"
      echo "disk.dataPartition.size=2G"
      echo "showDeviceFrame=no"
    } >> "$cfg"
  fi
}

start_one() {
  which="$1"
  name="$(avd_name "$which")"
  port="$(port_of "$which")"
  serial="emulator-$port"
  # Any state counts (device, offline, still booting): never launch a second one.
  if adb devices | grep -q "^$serial[[:space:]]"; then
    echo "$serial already running"
  else
    ensure_avd "$which"
    echo "Starting $name on $serial (headless)"
    nohup emulator -avd "$name" -port "$port" -no-window -no-audio -no-boot-anim \
      -no-snapshot -gpu swiftshader_indirect -netdelay none -netspeed full \
      > "$LOG_DIR/$name.log" 2>&1 &
  fi
  # Wait for adb to see it, without hanging forever if the emulator failed to start.
  i=0
  until adb devices | grep -q "^$serial[[:space:]]*device$"; do
    i=$((i + 1))
    if [ "$i" -gt 90 ]; then
      echo "$serial did not appear; see $LOG_DIR/$name.log" >&2
      exit 1
    fi
    sleep 2
  done
  i=0
  until [ "$(limited 10 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
    i=$((i + 1))
    if [ "$i" -gt 180 ]; then
      echo "Timed out waiting for $serial to boot; see $LOG_DIR/$name.log" >&2
      exit 1
    fi
    sleep 2
  done
  # Animations off so UI tests and screenshots are stable.
  limited 15 adb -s "$serial" shell settings put global window_animation_scale 0
  limited 15 adb -s "$serial" shell settings put global transition_animation_scale 0
  limited 15 adb -s "$serial" shell settings put global animator_duration_scale 0
  limited 15 adb -s "$serial" shell input keyevent 82 >/dev/null 2>&1 || true
  echo "$serial ready"
}

stop_one() {
  serial="emulator-$(port_of "$1")"
  if adb devices | grep -q "^$serial[[:space:]]"; then
    adb -s "$serial" emu kill >/dev/null 2>&1 || true
    echo "$serial stopped"
  else
    echo "$serial not running"
  fi
}

each() {
  action="$1"
  target="${2:-all}"
  case "$target" in
    lead|test) "$action" "$target" ;;
    all) "$action" lead; "$action" test ;;
    *) echo "unknown target: $target" >&2; exit 2 ;;
  esac
}

case "${1:-status}" in
  start) each start_one "${2:-all}" ;;
  stop) each stop_one "${2:-all}" ;;
  status) adb devices ;;
  *) echo "usage: $0 start|stop|status [lead|test|all]" >&2; exit 2 ;;
esac
