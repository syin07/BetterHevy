# Status

(Write DONE here, or a blocker for the owner, when a stopping condition is met.)

## Current milestone

M1 to M5 are being built side by side. The logic and data of every milestone are merged; the screens are landing one by one.

What works in the app on main today: start a workout (the app asks once for notification permission), see an ongoing notification with its name and time, add any exercise from a searchable picker (or create one with its own columns), type values on the numeric keypad, tick sets, reorder exercises by dragging, remove them, swipe a set away, rename or discard the workout, finish, and see the workout in History. Create, edit, duplicate and delete routines on Home and start a workout from one. Home shows the weekly streak and the last workout. Progress shows workouts and time per week, every logged exercise with a trend line, and a graph per exercise with selectable metric and range, records and recent sets. A reminder is posted at 20:00 on a day without a workout. The workout, its timer and every typed value survive a force stop (`scripts/verify-force-stop.py`). Under the surface and not yet on screen: placeholders and tick-fill, auto-calculation, unit settings on the workout screen, personal record badges, backup export and import.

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
| SAN-164, SAN-165 | M4 logic and data: progress metrics, weekly totals, logged exercises, exercise history (fast with 500 workouts and 20,000 sets) |
| SAN-162, SAN-163 | M4: Progress overview charts, exercise list with trend lines, exercise graph screen |
| SAN-192, SAN-167 | M5 logic and data: personal records stored and kept right after edits, weekly streak, comparison line, skip-day rule |
| SAN-171 | M5: skip-day reminder at 20:00 (delivery checked on the emulator with its clock set to 19:59) |
| SAN-172, SAN-173 | M5: Settings (units, default rest, celebrations, skip-day switch, export and import through the system file picker, About); backups leave out three phone-specific settings |
| SAN-174 to SAN-178 | M6: release key outside the repo and pinned by fingerprint, `scripts/release.sh`, upgrade check, no-INTERNET check, icon, README |

## In flight

State when the lead's session paused on 2026-11-28 (usage limit). Nothing below is merged yet.

| Issue | Branch | State and next step |
| --- | --- | --- |
| SAN-160, SAN-161 History: list by month, detail, edit, delete, Save as routine, Repeat | `worktree-agent-af09138d5f2850796` (bdb1cf1, rebased on main) | Reviewer PASS, follow-ups done by the worker. The lead's full check was running (log `/tmp/claude-501/history-check.log`; rerun `scripts/check.sh` in the worktree if it is gone). Then hands-on with screenshots at default and 130%, attach to SAN-160, merge. |
| SAN-186 Workout screen: placeholders, tick-fill, notes, units, italics for calculated values, Edit columns, five columns at 130% | `worktree-agent-a22fe0a5fb48328be` (d1ef052) | Reviewer PASS. Non-blocking follow-ups still to apply: make the tap-while-saving test hold the write queue; give the five-column test a fixed 411 dp width and 1 dp of header slack; use the small 12 sp text only when the font scale needs it; cap note length (2,000 characters); test removing a column whose cell has focus. Then rebase (`TestTags.kt` conflict: keep both sides), full check, hands-on, screenshots, merge. |
| SAN-170 Workout summary after finishing | `worktree-agent-aaff19548ea783a2f` | Review round 1 BLOCK (the Done button sits under the system navigation bar). The worker was applying the fixes; when it reports, send the branch back to the same reviewer, then the lead's gate. |
| SAN-187 Rest timer | worker's own worktree under `.claude/worktrees/` | Worker in progress (first round). Then reviewer, then the lead's gate. It touches `ui/workout` at a few points; rebase it after SAN-186 merges. |

Merged in this session after the table above was last written: SAN-172 and SAN-173 (Settings with export and import; ceb6f31) and the M6 release work SAN-174 to SAN-178 (0b2d719). Release key: `~/setlist-release/` (owner must copy that folder somewhere safe).

## Next up

1. Finish the four branches above through the merge gate, in this order: History, SAN-186, SAN-170, SAN-187.
2. SAN-168: celebrations (confetti, haptic, record badges on the workout screen; the Settings switch already stores `celebrations_enabled`), after SAN-186.
3. SAN-166: performance pass on the release build. First numbers with 500 workouts and 20,000 sets (import `scripts/make-large-backup.py` output through Settings): import about 5 s; cold start 0.4 to 1.5 s (0.4 to 0.6 s with an empty database). Scrolling frame times on the headless emulator are the same with an empty database as with the large one (about 60 ms median: the emulator renders in software), so they say nothing about the data; record this in a decision and rely on the timed emulator tests (History rows in 160 ms, detail in 0.5 s, Progress within 3 s).
4. Tracker: close the coarse issues whose work is merged (SAN-144, 145, 146, 151, 153, 157 now; SAN-148, 150, 152, 154, 155, 156 after SAN-186; SAN-149 after SAN-187; SAN-160, 161, 170, 168, 166 as they merge).
5. Docs: add Settings, History detail, summary and rest timer to `docs/ARCHITECTURE.md`; log decisions for the summary's behaviour, the History empty-row rule, device-local settings keys and the performance method.
6. Final: full suite on main, `scripts/verify-upgrade.py`, `scripts/release.sh` from clean main, then `docs/STATUS.md` begins with DONE.

Lead emulator (emulator-5554) note: a release build with the large history is installed. Run `adb -s emulator-5554 uninstall app.setlist` before installing a debug build there.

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
- 0011 (with the release branch): release build signed with one key outside the repo, pinned by its public fingerprint; no code shrinking; version code from the commit count.
- 0010: the skip-day reminder is decided once, when the 20:00 alarm fires, and never as a catch-up (a phone that is off at 20:00 gets none that day); a new exercise in a routine starts with 3 sets (1 to 20).

## How to run, test and build

See the Commands table in `CLAUDE.md`. In short:

- Build: `./gw :app:assembleDebug`
- All checks: `scripts/check.sh`
- Run on the headless emulator: `scripts/emulator.sh start lead`, then install `app/build/outputs/apk/debug/app-debug.apk` with `adb -s emulator-5554 install -r`.
