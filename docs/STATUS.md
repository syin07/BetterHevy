# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M1: Workout logging, with the logic and data parts of M2, M4 and M5 running alongside it.

What works in the app on main today: start a workout (the app asks once for notification permission), see an ongoing notification with the workout name and time, add Bench Press, type values on the numeric keypad, tick sets, finish, and see the workout in History. The workout, its timer and every typed value survive a force stop (`scripts/verify-force-stop.py` checks this).

Merged so far (each through the gate: tests, hands-on run, reviewer PASS):

| Issue | What |
| --- | --- |
| SAN-138 to 142 | M0 skeleton |
| SAN-183, SAN-188 | Write path: ordered write queue, versioned snapshots, failed writes shown, force-stop check, numeric keypad for durations |
| SAN-189, SAN-190 | Logic: auto-calculation; entry formats and unit conversion for all eight fields |
| SAN-180, SAN-181 | Data layer: edit a workout in progress, placeholders, tick-fill; exercise library management |
| SAN-182 | Ongoing workout notification, one-time permission request |

## In flight

| Issue | Branch | Worker | State |
| --- | --- | --- | --- |
| SAN-185 Workout screen: reorder, remove, swipe-delete, rename, discard | `worktree-agent-ade3bdd9fc4ffca51` | implementer | Review round 1: BLOCK (drag reorder misbehaves with cards of different heights and in a scrolling list). Goes back to the worker. |
| SAN-184 Exercise picker and management screens | `worktree-agent-ae377881cafb49be3` | implementer | In review |
| SAN-191 Auto-calculation on save, unit settings (data) | worker running | implementer | In progress |
| SAN-164 Progress metric calculations (core) | worker running | implementer | In progress |
| SAN-192 Records, streak, comparison line, skip-day rule (core) | worker running | implementer | In progress |

## Next up

1. M1 still to start: SAN-186 (placeholders, tick-fill and notes on the workout screen; after SAN-185 merges, same files) and SAN-187 (rest timer; after SAN-185).
2. After SAN-184 and SAN-185 merge, the lead takes screenshots at default and 130% font scale and attaches them to the issues.
3. M2 screens: Edit columns from the card menu (reuses `ColumnsEditor` from SAN-184), calculated values in italics, units read from settings (the workout screen still hard-codes metric).
4. M3: routines (data, then screens), history detail and editing. M4 screens. M5 wiring. M6 release.

Tracker note: issues are moved to In Progress when a worker starts and to Done with the merge commit when merged. The In Review step is recorded in the table above rather than in Linear, to keep tracker traffic down.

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
