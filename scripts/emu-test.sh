#!/bin/sh
# Runs the emulator (instrumented) tests on the shared headless test emulator.
# Only one run at a time across all worktrees: a lock directory serialises them,
# because every worktree installs the same application id.
#
#   scripts/emu-test.sh                         all emulator tests
#   scripts/emu-test.sh app.setlist.SomeTest    one class (or Class#method)
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
. "$DIR/env.sh"

# The lock lives in a fixed per-user place, so every worktree and shell agrees on it.
LOCK_HOME="$HOME/.cache/setlist"
LOCK="$LOCK_HOME/emu-test.lock"
mkdir -p "$LOCK_HOME"
waited=0
while ! mkdir "$LOCK" 2>/dev/null; do
  holder="$(cat "$LOCK/pid" 2>/dev/null || echo "")"
  if [ -n "$holder" ] && ! kill -0 "$holder" 2>/dev/null; then
    # The holder died. Take the stale lock over atomically: only one waiter can win
    # the rename, and it re-checks the pid inside what it renamed before deleting,
    # so a lock another run has just taken is never removed.
    stale="$LOCK.stale.$$"
    if mv "$LOCK" "$stale" 2>/dev/null; then
      if [ "$(cat "$stale/pid" 2>/dev/null || echo "")" = "$holder" ]; then
        rm -rf "$stale"
      else
        mv "$stale" "$LOCK" 2>/dev/null || rm -rf "$stale"
      fi
    fi
    continue
  fi
  if [ "$waited" -eq 0 ]; then echo "Waiting for another emulator test run to finish..."; fi
  waited=$((waited + 5))
  if [ "$waited" -gt 3600 ]; then echo "Gave up waiting for the emulator lock" >&2; exit 1; fi
  sleep 5
done
echo $$ > "$LOCK/pid"
# Released only when this script exits. On INT or TERM the shell first waits for the
# running Gradle command to end, so the lock is never freed while tests still run.
trap 'rm -rf "$LOCK"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# Start (or create) the emulator while holding the lock, so two runs cannot both do it.
"$DIR/emulator.sh" start test

export ANDROID_SERIAL="$SETLIST_TEST_SERIAL"
# If an earlier run was killed outright, its app may still be running on the device.
adb -s "$ANDROID_SERIAL" shell am force-stop app.setlist >/dev/null 2>&1 || true
adb -s "$ANDROID_SERIAL" shell am force-stop app.setlist.test >/dev/null 2>&1 || true
cd "$ROOT"
if [ "$#" -gt 0 ]; then
  ./gradlew :app:connectedDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$1"
else
  ./gradlew :app:connectedDebugAndroidTest
fi
