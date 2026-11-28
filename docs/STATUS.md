# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M1 to M5 are being built side by side. The logic and data of every milestone are merged; the screens are landing one by one.

What works in the app on main today: everything in PRD sections 4.1 to 4.9 except the record celebrations (confetti, haptic tick and the record badge on the workout screen). The rest timer counts down after each ticked set, vibrates at zero and notifies in the background. Start a workout (empty, from a routine, or by repeating a past one), log sets in the exercise's own columns with last time's values as placeholders, tick to fill, calculated distance, duration and speed in italics, notes, reorder, remove, rename, discard, finish, and see a summary with a comparison line. History by month with editable workout details; Progress with weekly charts and a graph per exercise; routines; the weekly streak; the 20:00 reminder; Settings with units, default rest, switches, export and import. The workout, its timer, its notes and every typed value survive a force stop (`scripts/verify-force-stop.py`).

Merged so far (each through the gate: full check, hands-on run where there is something to see, reviewer PASS):

| Issue | What |
| --- | --- |
| SAN-138 to 142 | M0 skeleton |
| SAN-183, SAN-188 | Write path: ordered write queue, versioned snapshots, failed writes shown, force-stop check, numeric keypad for durations |
| SAN-180, SAN-181 | M1 data: edit a workout in progress, placeholders, tick-fill; exercise library management |
| SAN-182 | M1: ongoing workout notification, one-time permission request |
| SAN-184 | M1: exercise picker with search, category filter and recents; create and manage exercises |
| SAN-185 | M1: workout screen edit actions: drag reorder, move up and down, remove exercise, swipe-delete a set, rename, discard (third review round) |
| SAN-189, SAN-190, SAN-191 | M2 logic and data: auto-calculation, entry formats and unit conversion, auto-calculation on save, unit settings |
| Lead | An abandoned edit of a calculated value gives the cell back to the calculation; two-minute timeout per emulator test |
| SAN-193 | M3 data: routines, start from a routine, repeat a workout, edit past workouts |
| SAN-158, SAN-159 | M3: routines on Home, routine editor, start from a routine; weekly streak and last-workout line on Home |
| SAN-160, SAN-161 | M3: History by month, workout detail edited in place, delete, Save as routine, Repeat workout |
| SAN-186 | M1 and M2 on screen: placeholders, tick-fill, notes, units, calculated values in italics, Edit columns, five columns at 130% font scale |
| SAN-170 | M5: workout summary after finishing |
| SAN-187 | M1: rest timer (bar with −15 s, +15 s, Skip; per-exercise rest time; exact alarm, vibration and notification at zero) |
| SAN-164, SAN-165 | M4 logic and data: progress metrics, weekly totals, logged exercises, exercise history (fast with 500 workouts and 20,000 sets) |
| SAN-162, SAN-163 | M4: Progress overview charts, exercise list with trend lines, exercise graph screen |
| SAN-192, SAN-167 | M5 logic and data: personal records stored and kept right after edits, weekly streak, comparison line, skip-day rule |
| SAN-171 | M5: skip-day reminder at 20:00 (delivery checked on the emulator with its clock set to 19:59) |
| SAN-172, SAN-173 | M5: Settings (units, default rest, celebrations, skip-day switch, export and import through the system file picker, About); backups leave out three phone-specific settings |
| SAN-174 to SAN-178 | M6: release key outside the repo and pinned by fingerprint, `scripts/release.sh`, upgrade check, no-INTERNET check, icon, README |

## In flight

Nothing below is merged yet.

| Issue | Branch | State and next step |
| --- | --- | --- |
| SAN-168 Celebrations: confetti, haptic tick, record badges on the workout screen | `worktree-agent-a3d4f0184a381bb40` | Reviewer PASS twice (the trigger logic was reworked after round 1). Hands-on done by the lead (badge, confetti with Celebrations on, none with it off). The lead's full check failed once: `CelebrationsUiTest.aFastDoubleTapCelebratesOnce` timed out in the full suite; the worker is finding the cause. Then full check again, screenshots to the tracker, merge. |

Merged most recently: SAN-187 (rest timer; 2c014b1), SAN-186 (workout screen fields; 3304aaf), SAN-170 (workout summary; 2ccea3b), SAN-160 and SAN-161 (History; 61b4e8c), SAN-172 and SAN-173 (Settings; ceb6f31), the M6 release work SAN-174 to SAN-178 (0b2d719). Release key: `~/setlist-release/` (the owner must copy that folder somewhere safe).

## Next up

1. Finish the branch above through the merge gate.
2. Rest timer on a real phone: the vibration in the background cannot be tested on the emulator (it has no vibrator). This is one item for the owner's on-device pass.
3. SAN-166 is checked (decision 0014): cold start 0.3 to 0.7 s with 500 workouts and 20,000 sets on the release build; screens open equally fast with a small and a large history; scrolling frame times cannot be measured reliably on the software-rendered emulator, so smooth scrolling on a real Pixel is on the owner's on-device list.
4. Tracker: close SAN-149 and SAN-187 when the rest timer merges, SAN-168 with celebrations, SAN-166 after the performance pass, SAN-179 at the end.
5. Docs: add celebrations to `docs/ARCHITECTURE.md`; log the performance method and numbers in a decision.
6. Final: full suite on main, `scripts/verify-upgrade.py`, `scripts/release.sh` from clean main, then `docs/STATUS.md` begins with DONE.

Tracker note: issues are moved to In Progress when a worker starts and to Done with the merge commit when merged. The In Review step is recorded in the table above rather than in Linear, to keep tracker traffic down.

Lessons recorded: (1) a merge command must be gated on the check's own "check: OK" line, never chained after a filter; (2) emulator tests have a two-minute per-test timeout because one hung test held the shared emulator for half an hour; (3) while several worktrees are active, workers run only their own test classes and the lead runs the whole suite at the merge gate; (4) tests wait for a notification's state instead of reading the active list once.

## Blockers

None.

## Tracker

Linear project "BetterHevy" (team SAN): https://linear.app/sandyyin/project/betterhevy-7ddf3ccaa41d
Milestones M0 to M6. M0 issues SAN-138 to SAN-142. Coarse issues: M1 SAN-143 to 151, M2 SAN-152 to 157, M3 SAN-158 to 161, M4 SAN-162 to 166, M5 SAN-167 to 173, M6 SAN-174 to 179.

## Machine state

Checked 2026-11-28 (Apple silicon Mac):

- JDK 17: Homebrew `openjdk@17` at `/opt/homebrew/opt/openjdk@17`. `./gw` selects it.
- Android SDK: `~/Library/Android/sdk` (command-line tools, platform-tools, emulator, platforms 37.0 and 37.2, build-tools 37.0.0, system images for API 37 and API 29).
- Emulators (headless): AVDs `setlist_lead` (emulator-5554) and `setlist_test` (emulator-5556). Start with `scripts/emulator.sh start`.
- Git remote `origin` is on GitHub and `gh` is signed in.
- Mobbin connector: installed but needs a paid plan, so it is not used (decision 0006).

## Decisions and assumptions since last entry

All are in `docs/decisions/`:

- 0001: stack, two Gradle modules, application id `app.setlist`, versions.
- 0002: settings are stored in the database.
- 0003: database commits are fully synced (TRUNCATE journal).
- 0004: two headless emulators; emulator tests queue through `scripts/emu-test.sh` (kernel file lock).
- 0005: typed values are written at once through an ordered write queue; cells follow versioned snapshots; an abandoned invalid edit restores the old value.
- 0006: product choices: empty exercise cards are dropped on finish; 65 built-in exercises; no Mobbin references; reopening lands on Home; durations and paces are typed as digits on the numeric keypad; paces from 0:30 to 600:00 per km; limits on typed values; distance shows two decimals and speed one.

- 0007: the workout notification is a plain ongoing notification with a system chronometer, not a foreground service; permission is asked once, when a new workout starts.
- 0008: product choices in M1: placeholder source and matching, name uniqueness, what counts as a used exercise, auto-calculation edge cases, the comparison table, record priority.
- 0009: charts are drawn with Compose Canvas (no library); the backup is one hand-mapped JSON file, version 1, and an import restores exactly what was exported.
- 0015: record badges and celebrations (decided by the data layer, one event per tick, nothing celebrated on reopen).
- 0014: how performance was checked and what the numbers say (cold start well under 2 s; emulator frame times inconclusive).
- 0013: choices in the workout screen (measured cell sizes, notes), the summary and the rest timer (alarm-usage vibration, silent notification, late alarms end silently).
- 0012: choices in the History, Progress and Settings screens (edits saved at once, empty rows removed, phone-specific settings left out of backups, import refused during a workout).
- 0011: release build signed with one key outside the repo, pinned by its public fingerprint; no code shrinking; version code from the commit count.
- 0010: the skip-day reminder is decided once, when the 20:00 alarm fires, and never as a catch-up (a phone that is off at 20:00 gets none that day); a new exercise in a routine starts with 3 sets (1 to 20).

## How to run, test and build

See the Commands table in `CLAUDE.md`. In short:

- Build: `./gw :app:assembleDebug`
- All checks: `scripts/check.sh`
- Run on the headless emulator: `scripts/emulator.sh start lead`, then install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`.
