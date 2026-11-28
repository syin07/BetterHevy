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

"$DIR/emulator.sh" start test

LOCK="${TMPDIR:-/tmp}/setlist-emu-test.lock"
waited=0
while ! mkdir "$LOCK" 2>/dev/null; do
  holder="$(cat "$LOCK/pid" 2>/dev/null || echo "")"
  if [ -n "$holder" ] && ! kill -0 "$holder" 2>/dev/null; then
    rm -rf "$LOCK"
    continue
  fi
  if [ "$waited" -eq 0 ]; then echo "Waiting for another emulator test run to finish..."; fi
  waited=$((waited + 5))
  if [ "$waited" -gt 3600 ]; then echo "Gave up waiting for the emulator lock" >&2; exit 1; fi
  sleep 5
done
echo $$ > "$LOCK/pid"
trap 'rm -rf "$LOCK"' EXIT INT TERM

export ANDROID_SERIAL="$SETLIST_TEST_SERIAL"
cd "$ROOT"
if [ "$#" -gt 0 ]; then
  ./gradlew :app:connectedDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$1"
else
  ./gradlew :app:connectedDebugAndroidTest
fi
