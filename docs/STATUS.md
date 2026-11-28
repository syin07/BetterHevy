# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M1: Workout logging. M0 (skeleton) is merged.

What works in the app today: start a workout from Home, add Bench Press, type weight and reps, tick the set, finish, and see the workout in History. The workout, its timer and every typed value survive the app being force-stopped.

## In flight

| Issue | Branch | Worker | State |
| --- | --- | --- | --- |
| SAN-183 Harden the write path, prep for parallel M1 work | `m1-prep` (worktree `.claude/worktrees/m1-prep`) | lead | Review round 2 (first round: BLOCK, fixed) |
| SAN-188 Automated force-stop check | `san-188-force-stop` (based on `m1-prep`) | lead | Passes on the emulator; waits for `m1-prep` to merge, then review |
| SAN-190 Entry formats and unit conversion (`FieldCodec`) | `worktree-agent-ab345d843853842c2` | implementer | Review round 2 (first round: BLOCK on pace format, fixed) |

Merged so far: M0 (SAN-138 to 142, merge c11017d), SAN-189 auto-calculation logic (merge eb440fd).

## Next up

Order for M1 (issue numbers are the detailed issues; each blocks one or more of the coarse lines SAN-143 to 151):

1. After `m1-prep` merges, start three workers: SAN-180 (data: edit a workout in progress, placeholders, tick-fill), SAN-181 (data: exercise library management), SAN-182 (ongoing notification and one-time permission request).
2. Then: SAN-184 (exercise picker and management screens, needs 181), SAN-185 (workout screen: reorder, remove, swipe-delete, rename, discard, needs 180), SAN-186 (placeholders, tick-fill and notes on screen, needs 180; same files as 185, so run it after 185), SAN-187 (rest timer, needs 181 and 182).
3. Lead after SAN-190 merges: switch duration and pace cells to the numeric keypad (digits-only entry) in `SetFieldInput`.
4. M2 wiring issues still to write: save sets through `AutoCalc` and show calculated values in italics (review notes are on SAN-155); Edit columns screen; unit settings feeding `UnitPrefs` (today the workout screen hard-codes metric).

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
- 0004: two headless emulators; emulator tests queue through `scripts/emu-test.sh`.
- 0005: typed values are written at once through an ordered write queue.
- 0006: product choices: empty exercise cards are dropped on finish; 65 built-in exercises; no Mobbin references; reopening lands on Home.

## How to run, test and build

See the Commands table in `CLAUDE.md`. In short:

- Build: `./gw :app:assembleDebug`
- All checks: `scripts/check.sh`
- Run on the headless emulator: `scripts/emulator.sh start lead`, then install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`.
