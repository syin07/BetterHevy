# 0004: Two headless emulators, one test run at a time

Date: 2026-11-28

## Context

Testing must never take focus on the owner's screen (PRD 3). Up to three workers build in separate git worktrees at once, and every worktree installs the same application id, so two emulator test runs on one device would uninstall each other's app.

## Decision

- Two emulators, both started with `-no-window` by `scripts/emulator.sh`, using the Android 17 (API 37) AOSP arm64 image and a Pixel 6 profile:
  - `emulator-5554` ("lead"): the lead installs the debug APK here and drives it through `adb` for the merge gate and screenshots.
  - `emulator-5556` ("test"): automated emulator tests from any worktree.
- `scripts/emu-test.sh` is the only way to run emulator tests. It holds a kernel file lock (`~/.cache/setlist/emu-test.flock`) for the whole run, so runs from different worktrees queue instead of colliding, and a crashed run leaves nothing to clean up.
- Emulator tests reset the app with `TestSupport.resetApp()` or use an in-memory database.
- Data-layer tests run on the emulator against real SQLite, not on the JVM with Robolectric.

## Alternatives rejected

- **One emulator per worker.** Three emulators plus three Gradle daemons is too heavy for a machine the owner is also using.
- **Robolectric for UI and database tests.** Fast, but it is not the real SQLite or the real Compose runtime, and the PRD asks for emulator tests.
- **Gradle Managed Devices.** They share AVDs across concurrent builds in ways that are hard to reason about.
