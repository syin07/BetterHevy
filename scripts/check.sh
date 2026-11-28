#!/bin/sh
# Everything the merge gate needs from the build: compile, JVM unit tests, lint,
# debug APK, the no-INTERNET check on the merged manifests, and (unless --no-emu) the emulator tests on the headless test emulator.
#
#   scripts/check.sh            full check
#   scripts/check.sh --no-emu   skip emulator tests
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
cd "$ROOT"
./gw :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
"$DIR/check-manifest.sh"
if [ "${1:-}" != "--no-emu" ]; then
  "$DIR/emu-test.sh"
fi
echo "check: OK"
