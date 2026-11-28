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

# One run at a time, enforced with a kernel file lock held by a small perl wrapper
# around this script. The kernel releases it when the wrapper exits, however it
# exits, so there is no stale lock to clean up and no takeover race. The lock file
# is in a fixed per-user place, so every worktree and shell agrees on it.
if [ "${SETLIST_EMU_LOCKED:-}" != "1" ]; then
  LOCK_HOME="$HOME/.cache/setlist"
  mkdir -p "$LOCK_HOME"
  export SETLIST_EMU_LOCKED=1
  exec perl -e '
    use Fcntl qw(:flock);
    my $lock = shift;
    open(my $fh, ">>", $lock) or die "cannot open $lock: $!";
    unless (flock($fh, LOCK_EX | LOCK_NB)) {
      print "Waiting for another emulator test run to finish...\n";
      flock($fh, LOCK_EX) or die "cannot lock $lock: $!";
    }
    # Keep holding the lock until the test run itself has ended.
    $SIG{INT} = $SIG{TERM} = "IGNORE";
    my $rc = system { $ARGV[0] } @ARGV;
    exit($rc == -1 ? 1 : ($rc & 127) ? 128 + ($rc & 127) : $rc >> 8);
  ' "$LOCK_HOME/emu-test.flock" "$DIR/emu-test.sh" "$@"
fi

# Worktrees created before the file lock existed still run a version of this script
# that uses a lock directory. Take that lock too, so old and new versions exclude each
# other. (Remove this block once no such worktree is left.)
OLD_LOCK="$HOME/.cache/setlist/emu-test.lock"
while ! mkdir "$OLD_LOCK" 2>/dev/null; do
  holder="$(cat "$OLD_LOCK/pid" 2>/dev/null || echo "")"
  if [ -n "$holder" ] && ! kill -0 "$holder" 2>/dev/null; then
    rm -rf "$OLD_LOCK"
    continue
  fi
  sleep 5
done
echo $$ > "$OLD_LOCK/pid"
trap 'rm -rf "$OLD_LOCK"' EXIT

# Start (or create) the emulator while holding the lock, so two runs cannot both do it.
"$DIR/emulator.sh" start test

export ANDROID_SERIAL="$SETLIST_TEST_SERIAL"
# If an earlier run was killed outright, its app may still be running on the device.
perl -e 'alarm shift; exec @ARGV' 15 adb -s "$ANDROID_SERIAL" shell am force-stop app.setlist >/dev/null 2>&1 || true
perl -e 'alarm shift; exec @ARGV' 15 adb -s "$ANDROID_SERIAL" shell am force-stop app.setlist.test >/dev/null 2>&1 || true
cd "$ROOT"

# A hard time limit for the whole run. The two-minute per-test timeout does not stop a
# test that hangs in set-up or tear-down, and one such run once held this emulator (and
# every other worktree's tests) for an hour. When the limit passes, the app and its
# tests are stopped on the device, which makes the run end as failed; if it still does
# not end, it is killed. Override with SETLIST_EMU_TIMEOUT (seconds).
if [ "$#" -gt 0 ]; then
  LIMIT="${SETLIST_EMU_TIMEOUT:-900}"
  set -- ./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=$1"
else
  LIMIT="${SETLIST_EMU_TIMEOUT:-1800}"
  set -- ./gradlew :app:connectedDebugAndroidTest
fi
exec perl -e '
  my ($limit, $serial, @cmd) = @ARGV;
  my $pid = fork();
  die "cannot start the test run: $!" unless defined $pid;
  if ($pid == 0) { setpgrp(0, 0); exec @cmd; exit 127; }
  local $SIG{ALRM} = sub {
    print STDERR "emu-test: FAILED: no result after ${limit} s; stopping the run\n";
    for my $package ("app.setlist.test", "app.setlist") {
      system("perl", "-e", "alarm 15; exec \@ARGV", "adb", "-s", $serial, "shell", "am", "force-stop", $package);
    }
    for (1 .. 60) { exit 124 if waitpid($pid, 1) == $pid; sleep 1; }   # 1 = WNOHANG
    kill "TERM", -$pid; sleep 5; kill "KILL", -$pid;
    exit 124;
  };
  alarm $limit;
  waitpid($pid, 0);
  exit(($? & 127) ? 128 + ($? & 127) : $? >> 8);
' "$LIMIT" "$ANDROID_SERIAL" "$@"
