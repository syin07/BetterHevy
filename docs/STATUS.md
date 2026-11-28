# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M1 to M5 are being built side by side: the logic and data layers of every milestone are merged or in review; the screens follow as the workout screen's edit actions (SAN-185) clear review.

What works in the app on main today: start a workout (the app asks once for notification permission), see an ongoing notification with its name and time, add any exercise from a searchable picker (or create one with its own columns), type values on the numeric keypad, tick sets, finish, and see the workout in History. The workout, its timer and every typed value survive a force stop (`scripts/verify-force-stop.py`). Under the surface and not yet on screen: placeholders and tick-fill, auto-calculation of distance, duration and speed, unit settings, routines, progress metrics, personal record rules, weekly streak, backup export and import.

Merged so far (each through the gate: full check, hands-on run where there is something to see, reviewer PASS):

| Issue | What |
| --- | --- |
| SAN-138 to 142 | M0 skeleton |
| SAN-183, SAN-188 | Write path: ordered write queue, versioned snapshots, failed writes shown, force-stop check, numeric keypad for durations |
| SAN-180, SAN-181 | M1 data: edit a workout in progress, placeholders, tick-fill; exercise library management |
| SAN-182 | M1: ongoing workout notification, one-time permission request |
| SAN-184 | M1: exercise picker with search, category filter and recents; create and manage exercises |
| SAN-189, SAN-190, SAN-191 | M2 logic and data: auto-calculation, entry formats and unit conversion, auto-calculation on save, unit settings |
| SAN-193 | M3 data: routines, start from a routine, repeat a workout, edit past workouts |
| SAN-164 | M4 logic: progress metrics, weekly totals |
| SAN-192 | M5 logic: personal records, weekly streak, comparison line, skip-day rule |
| SAN-173 (data part) | M5 data: backup export and all-or-nothing import |

## In flight

| Issue | Branch | Worker | State |
| --- | --- | --- | --- |
| SAN-185 Workout screen: reorder, remove, swipe-delete, rename, discard | `worktree-agent-ade3bdd9fc4ffca51` | implementer | Third attempt after two BLOCKs on drag reorder (auto-scroll removed, swap rule rewritten); finishing its test runs, then review round 3. If it fails again the lead takes it over. |
| SAN-165 Progress data layer | `worktree-agent-aeade50a816db28bf` | implementer | In review. Measured with 500 workouts and 20,000 sets: logged exercises 100 ms, exercise history 14 ms, weekly totals 4 ms, History list 6 ms. |
| SAN-167 Save personal records and keep them right after edits | worker running | implementer | In progress |
| SAN-171 Skip-day notification scheduler | worker running | implementer | In progress |
| Lead: abandoned edit of a calculated value, per-test timeout | `lead-restore-calculated` (worktree `.claude/worktrees/lead-restore`) | lead | Review round 1 BLOCK (race with a pending write), fixed; tests re-running, then review round 2 |

## Next up

1. After SAN-185 merges: SAN-186 (placeholders, tick-fill and notes on the workout screen, plus calculated values in italics, units from settings and Edit columns from the card menu) and SAN-187 (rest timer). Both touch `ui/workout`; run them in parallel only with clear file boundaries.
2. M3 screens: routines on Home and the routine editor (reuses the exercise picker); History grouped by month, workout detail and editing, Save as routine, Repeat workout.
3. M4 screens: Progress overview and the exercise graph screen (Compose Canvas charts, decision 0009); the lead's performance pass with the large dataset on the installed app (cold start under 2 s, smooth lists).
4. M5 screens: celebrations (confetti, haptic, PR badges), weekly streak and last-workout line on Home, workout summary with the comparison line, Settings (units, default rest, celebrations, skip-day switch, export and import through the system file picker, About).
5. M6: release keystore in `~/setlist-release/`, signed release build, icon, README for a non-developer, final checks.

Tracker note: issues are moved to In Progress when a worker starts and to Done with the merge commit when merged. The In Review step is recorded in the table above rather than in Linear, to keep tracker traffic down.

Lessons recorded: (1) a merge command must be gated on the check's own "check: OK" line, never chained after a filter; (2) emulator tests have a two-minute per-test timeout (once `lead-restore-calculated` merges) because one hung test held the shared emulator for half an hour.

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

## How to run, test and build

See the Commands table in `CLAUDE.md`. In short:

- Build: `./gw :app:assembleDebug`
- All checks: `scripts/check.sh`
- Run on the headless emulator: `scripts/emulator.sh start lead`, then install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`.
