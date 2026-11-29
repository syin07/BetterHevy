# Setlist

A personal, fully offline workout logging app for one Google Pixel phone (Kotlin, Jetpack Compose, Room). The product is defined in `docs/PRD.md`; how it is built is defined in `docs/WORKFLOW.md`. Read both in full before acting. `docs/STATUS.md` says where the build currently stands.

## Ownership charter (summary)

1. The lead agent owns the codebase and every technical decision; the owner does not review code or architecture.
2. Decide, don't ask: for anything the PRD leaves open, pick what best fits PRD section 1, log it in `docs/decisions/`, list it in `docs/STATUS.md`, and keep building.
3. The PRD's hard constraints (section 2) are never traded away: Pixel/Android 10+, fully offline with no `INTERNET` permission, no data loss, English only, free to build and run.
4. Verify by running the app on the headless emulator, not by reading code; keep `README.md`, `docs/ARCHITECTURE.md` and `docs/STATUS.md` accurate for cold-start sessions.
5. Delegate only through the `implementer` and `reviewer` agents, merge only through the merge gate in `docs/WORKFLOW.md`, and report to the owner in product terms.

## Module map

Details are in `docs/ARCHITECTURE.md`. Issues carry one of these labels; a worker stays inside its module.

| Label | Where | What |
| --- | --- | --- |
| `core` | `core/` (Gradle module `:core`, pure Kotlin, package `app.setlist.core`) | Field types, units, parsing and formatting (`FieldCodec`), built-in exercise list, and all pure logic: auto-calculation, metrics, records, streak. JVM tests only. |
| `data` | `app/src/main/java/app/setlist/data/` | Room entities, DAOs, migrations (`data/db`), repositories and the models they return (`data/model`). |
| `ui` | `app/src/main/java/app/setlist/ui/<feature>/` | One package per screen: composables and their view model. Shared pieces in `ui/common`. |
| `app` | `app/src/main/java/app/setlist/platform/`, `scripts/`, Gradle files | Notifications, alarms, receivers, build and release. |
| lead only | `SetlistApp`, `AppContainer`, `WriteQueue`, `MainActivity`, `ui/SetlistRoot.kt`, `data/db/Entities.kt`, `Migrations.kt`, `gradle/libs.versions.toml`, `AndroidManifest.xml` | Wiring, navigation, schema, dependencies, permissions. Workers change these only when their brief says so. |

Conventions every change follows:

- Stored quantities are SI (kg, m, s, m/s). Only `FieldCodec` converts to display units.
- User-initiated writes go through `container.writes.post { ... }` or `writes.run { ... }` (`WriteQueue`), never `viewModelScope`. See "Writes" in `docs/ARCHITECTURE.md`.
- Set cells use `ui/common/SetFieldInput`, fed with versioned snapshots. Rows and cells with text state are wrapped in `key(...)`. Screens never see Room entities.
- A schema change needs a new version, a `Migration`, a migration test and the lead's say. No destructive fallback, ever. The backup format then needs a new version too, an upgrade step in `BackupUpgrade` and a frozen sample (decision 0016 shows the whole path).
- A routine's planned values and a workout row's plan are never logged values: only done sets' value columns count for History, graphs, records and the summary.
- The manifest never gets `android.permission.INTERNET`.
- UI test tags live in `ui/common/TestTags.kt`. UI text is inline English.
- Enum constant names (`FieldType`, `Category`) are stored in the database: never rename them.

## Commands

Run from the repo root. `./gw` is `./gradlew` with this machine's JDK 17 and Android SDK set; always use it.

| Task | Command |
| --- | --- |
| Build debug APK | `./gw :app:assembleDebug` (output: `app/build/outputs/apk/debug/app-debug.apk`) |
| Type check and lint | `./gw :app:lintDebug` |
| Unit tests (JVM) | `./gw :core:test :app:testDebugUnitTest` |
| Emulator tests (headless) | `scripts/emu-test.sh` (all) or `scripts/emu-test.sh app.setlist.ui.ThinPathTest` (one class) |
| Everything before a merge | `scripts/check.sh` (add `--no-emu` to skip emulator tests) |
| Start headless emulators | `scripts/emulator.sh start` (`lead` = emulator-5554, `test` = emulator-5556); `stop`, `status` |
| Install and open on the lead emulator | `adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk && adb -s emulator-5554 shell am start -n app.setlist/.MainActivity` (after `. scripts/env.sh`) |
| Force-stop check (typed values, the timer, a routine's planned values and a workout started from it survive a kill) | `scripts/verify-force-stop.py` (drives the app installed on emulator-5554 through adb; clears its data) |
| Screenshot from the lead emulator | `scripts/shot.sh <name>` (writes `screenshots/<name>.png`, not committed) |
| Signed release APK | `scripts/release.sh` from a clean `main` (creates the key in `~/setlist-release/` on first use; writes `~/setlist-release/Setlist-<version>.apk`; refuses a key other than the one pinned in `scripts/release-cert.sha256`) |
| Upgrade check (the current code installs over a released version with data intact) | `scripts/verify-upgrade.py` (installs `~/setlist-release/Setlist-1.0.125.apk`, or the file given with `--from`, uses it, then installs a release build of the current code over it, or the already built file given with `--to`; from 1.1 or later it also plans values in the routines and checks them after the update; run it from 1.0 and from the newest released file before a release; drives emulator-5554 and uninstalls the app there at the start and at the end, so its data on that emulator is lost) |
| Performance check on the installed app | `scripts/make-large-backup.py base.json out.json` (a 500-workout backup from an exported one), push it to the emulator's Downloads, then `scripts/perf-check.py <file name>` (imports it through Settings on emulator-5554 and prints cold start and screen timings; see decision 0014) |
| No-INTERNET check on the merged manifests | `scripts/check-manifest.sh` (part of `scripts/check.sh`) |

Emulator tests from every worktree share `emulator-5556`; `scripts/emu-test.sh` queues them. Every emulator test has a two-minute timeout (`timeout_msec` in `app/build.gradle.kts`): a test that runs longer fails, so keep large-data tests well under that. While several worktrees are active, run only your own test classes and `scripts/check.sh --no-emu`; the lead runs the full suite at the merge gate. Never run `connectedDebugAndroidTest` directly, and never use `emulator-5554` for automated tests.

## Testing must never take focus on the owner's screen

- Run the Android emulator headless only (`-no-window`). Never open an emulator window or Android Studio in the foreground.
- Take screenshots through `adb` or Compose screenshot tests.
- Anything that truly needs an on-screen check is saved for one pass the owner triggers.

## Never commit

- The release keystore or its passwords. They live outside the repo in `~/setlist-release/` (PRD M6).
