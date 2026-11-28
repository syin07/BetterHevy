# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M1 to M5 are being built side by side. The logic and data of every milestone are merged; the screens are landing one by one.

What works in the app on main today: start a workout (the app asks once for notification permission), see an ongoing notification with its name and time, add any exercise from a searchable picker (or create one with its own columns), type values on the numeric keypad, tick sets, finish, and see the workout in History. Create, edit, duplicate and delete routines on Home and start a workout from one. Home shows the weekly streak and the last workout. A reminder is posted at 20:00 on a day without a workout. The workout, its timer and every typed value survive a force stop (`scripts/verify-force-stop.py`). Under the surface and not yet on screen: placeholders and tick-fill, auto-calculation, unit settings, progress charts, personal record badges, backup export and import.

Merged so far (each through the gate: full check, hands-on run where there is something to see, reviewer PASS):

| Issue | What |
| --- | --- |
| SAN-138 to 142 | M0 skeleton |
| SAN-183, SAN-188 | Write path: ordered write queue, versioned snapshots, failed writes shown, force-stop check, numeric keypad for durations |
| SAN-180, SAN-181 | M1 data: edit a workout in progress, placeholders, tick-fill; exercise library management |
| SAN-182 | M1: ongoing workout notification, one-time permission request |
| SAN-184 | M1: exercise picker with search, category filter and recents; create and manage exercises |
| SAN-189, SAN-190, SAN-191 | M2 logic and data: auto-calculation, entry formats and unit conversion, auto-calculation on save, unit settings |
| Lead | An abandoned edit of a calculated value gives the cell back to the calculation; two-minute timeout per emulator test |
| SAN-193 | M3 data: routines, start from a routine, repeat a workout, edit past workouts |
| SAN-158, SAN-159 | M3: routines on Home, routine editor, start from a routine; weekly streak and last-workout line on Home |
| SAN-164, SAN-165 | M4 logic and data: progress metrics, weekly totals, logged exercises, exercise history (fast with 500 workouts and 20,000 sets) |
| SAN-192, SAN-167 | M5 logic and data: personal records stored and kept right after edits, weekly streak, comparison line, skip-day rule |
| SAN-171 | M5: skip-day reminder at 20:00 (delivery checked on the emulator with its clock set to 19:59) |
| SAN-173 (data part) | M5 data: backup export and all-or-nothing import |

## In flight

| Issue | Branch | Worker | State |
| --- | --- | --- | --- |
| SAN-185 Workout screen: reorder, remove, swipe-delete, rename, discard | `worktree-agent-ade3bdd9fc4ffca51` | implementer | Third attempt after two BLOCKs on drag reorder; the worker is chasing one test that failed 1 run in 5. Then review round 3. If it fails again the lead takes it over. |
| SAN-162, SAN-163 Progress overview and exercise graph | `worktree-agent-a6ce9b70a3d76f0fd` | implementer | Reviewer PASS; applying follow-ups (axis labels clear of the line, single-point and empty ranges). Then the lead's full check, screenshots and merge. |
| SAN-172, SAN-173 Settings screen with export and import | worker running | implementer | In progress |

## Next up

1. After SAN-185 merges: SAN-186 (placeholders, tick-fill and notes on the workout screen, plus calculated values in italics, units from settings and Edit columns from the card menu) and SAN-187 (rest timer). Both touch `ui/workout`; run them in parallel only with clear file boundaries.
2. M3 History: list grouped by month with record counts, workout detail and editing, delete, Save as routine, Repeat workout (SAN-160, SAN-161).
3. M5 screens: celebrations (confetti, haptic, record badges; SAN-168) and the workout summary with the comparison line (SAN-170).
4. M4: the lead's performance pass with the large dataset on the installed app (cold start under 2 s, smooth lists; SAN-166).
5. M6: release keystore in `~/setlist-release/`, signed release build, icon, README for a non-developer, final checks.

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
- 0010: the skip-day reminder is decided once, when the 20:00 alarm fires, and never as a catch-up (a phone that is off at 20:00 gets none that day); a new exercise in a routine starts with 3 sets (1 to 20).

## How to run, test and build

See the Commands table in `CLAUDE.md`. In short:

- Build: `./gw :app:assembleDebug`
- All checks: `scripts/check.sh`
- Run on the headless emulator: `scripts/emulator.sh start lead`, then install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`.
