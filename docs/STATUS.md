M7 IN PROGRESS. Version 1.0 (M0 to M6) is finished and released. M7 (planned values in routines, PRD section 4.10): the storage (SAN-194), the workout placeholders (SAN-195), the routine editor (SAN-196) and the routine's sheet on Home (SAN-197) are merged, so the feature is complete on `main`. Left: SAN-198 (branch `san-198-release`): the end-to-end, force-stop, upgrade and performance checks, the docs, and the signed release. When M7 is merged, replace this paragraph with DONE.

# Status

## Current milestone: M7, planned values in routines

From the user's first feedback (2026-11-28): set a routine's reps, speed and so on before the workout, so that during it he only ticks sets. PRD sections 4.10, 4.2, 4.3 and 4.6 were changed first; the checklist is PRD section 6, M7.

| Issue | Module | What | State |
| --- | --- | --- | --- |
| SAN-194 | `data` (lead: schema) | Routines store a planned value for every set; database version 2 with a migration; backup format version 2 | Done (merge aa1d596, 2026-11-29) |
| SAN-195 | `data` | Starting a routine shows its planned values as placeholders; one tap logs a planned set | Done (merge 2524426, 2026-11-29) |
| SAN-196 | `ui` | Routine editor: a set table per exercise | Done (merge 96b1481, 2026-11-29) |
| SAN-197 | `ui` | Home: the routine's sheet lists planned values, with Edit beside Start | Done (merge eb344ca, 2026-11-29) |
| SAN-198 | `app` (lead) | End-to-end check, upgrade over 1.0, docs, signed release | In progress |

Left for SAN-198 from the reviews of SAN-195: the doc comment of `WorkoutRepository.startFromRoutine` still says "setCount empty rows"; `Mappers.kt` sorts the columns once per set instead of once per card; `docs/ARCHITECTURE.md` should say that ticked rows of finished workouts keep their plan columns and nothing reads them.

What SAN-194 left for the others: the models and rules are in `docs/ARCHITECTURE.md` under "Routines and planned values". Until SAN-196 merges, the routine editor still saves set counts only, so saving a routine in it empties that routine's planned values (only a duplicate or an imported version 2 backup can have any yet). `scripts/verify-upgrade.py` still builds both versions from the current code; SAN-198 changes it to start from the released 1.0 file. That path was checked by hand for SAN-194: `~/setlist-release/Setlist-1.0.125.apk` with two routines, a finished workout and a workout in progress, then a release build of the new code installed over it, everything intact.

Product choices made when the PRD was changed (decision 0016):

- A planned value is a placeholder in the workout, ahead of last time's value; it is not a logged value until the set is ticked.
- The workout takes a copy of the plan at the start; editing the routine later does not touch a workout in progress.
- Save as routine leaves planned values empty, so routines made that way keep following last time's values, as in 1.0.
- Not included: offering to write a finished workout's values back into its routine. A planned value stays as typed until he edits the routine.

## Version 1.0 (M0 to M6)

Every milestone checklist item in `docs/PRD.md` (M0 to M6) that an agent can do is merged to `main` through the merge gate, and the full test suite passes on `main` (2026-11-28, commit f3dea2d: unit tests, lint, the no-INTERNET check and 420 emulator tests, 0 failures).

## What was built

Setlist, as the PRD describes it: a fully offline workout logger for one Pixel phone.

- Workout logging with each exercise's own columns, placeholders from last time, tick to fill, calculated distance, duration and speed, notes, drag to reorder, a rest timer, an ongoing notification. Everything typed survives the app being killed.
- A library of 65 exercises with search, categories and recents; custom exercises; Edit columns from the workout screen.
- Routines, History by month with editable workout details, Save as routine, Repeat workout.
- Progress: workouts and time per week, a trend line per exercise, a graph per exercise with metric and range.
- Personal records with badges and confetti, the weekly streak, a summary after each workout with a comparison line, the 20:00 reminder.
- Settings: units, default rest time, switches, export and import of everything as one file.

## How to get it onto the phone

The signed app file is `~/setlist-release/Setlist-1.0.125.apk` (built from commit f3dea2d). To build a fresh one, run `scripts/release.sh` from `main`. `README.md` has the steps for installing by USB and by sending the file to the phone, and for updating later.

## For the owner (PRD section 7; none of these blocked the build)

1. **Copy `~/setlist-release/` to a safe place.** It holds the signing key (`setlist.jks`, `keystore.properties`). Without it, a future version cannot update the installed app; the way out would be Export backup, uninstall, install, Import backup.
2. Install the app file on the Pixel following `README.md`.
3. One pass on the real phone, for what a headless emulator cannot show:
   - The rest timer's vibration at zero with the phone locked or in a pocket (the emulator's log shows the vibration played with alarm usage, but nobody felt it).
   - The haptic tick and the confetti when a set breaks a record.
   - Scrolling History and Progress once there is real data (the emulator draws in software, so its frame times say nothing; cold start measured 0.3 to 0.7 s with 500 workouts).
   - A look at each screen in the hand, in light and dark.
4. Feedback after a week comes in as "Product change: ..." messages: the PRD is updated first, then issues are created.

## How it was verified

- `scripts/check.sh` on `main`: unit tests, lint, debug build, the no-INTERNET check on the merged manifests, and 420 emulator tests on a headless emulator.
- `scripts/verify-force-stop.py`: typed values, the workout note and the timer survive a force stop.
- `scripts/verify-upgrade.py`: a newer release installs over an older one with a finished workout, a routine and a workout in progress intact.
- `scripts/release.sh`: the release is signed with the pinned key and asks for no internet permission.
- By hand on the emulator (steps and screenshots at default and 130% font scale are on each tracker issue): every screen; the 20:00 reminder with the clock set to 19:59; the rest timer in the background; export and import through the system file picker; a real restart of the emulator (the reminder alarm and the workout notification came back without opening the app); 500 workouts and 20,000 sets imported and browsed.
- Every merged branch was reviewed by an independent reviewer agent; several were sent back first (import during a workout, the rest timer's background vibration, the summary's Done button under the navigation bar, catch-up reminders, drag reorder twice).

## Known limits and choices worth knowing

All decisions are in `docs/decisions/` (0001 to 0016). The ones a user might notice:

- The 20:00 reminder is decided once, when the alarm fires. If the phone is off at 20:00 there is none that day.
- A backup does not carry three phone-specific settings (reminder bookkeeping, whether the notification permission was asked) or a running rest timer.
- Importing a backup is refused while a workout is in progress, and replaces everything.
- Personal records are not recalculated by an import; they are as exported, and update the next time a set of that exercise is ticked or edited.
- A record celebrates when its set is ticked; unticking and ticking again celebrates again. With system animations switched off there is no confetti, only the haptic tick.
- The release is not shrunk (about 28 MB) so that it is exactly the code the tests ran.
- Design references: Mobbin needs a paid plan, so the screens follow the PRD and Material 3 (decision 0006).

## If work resumes

- Product changes: update `docs/PRD.md` first, then create issues in the tracker and run the loop in `docs/WORKFLOW.md`.
- Commands are in `CLAUDE.md`. The two headless emulators are stopped; `scripts/emulator.sh start` brings them back (`setlist_lead` = emulator-5554 for hands-on, `setlist_test` = emulator-5556 for automated tests).
- A schema change needs a new database version, a `Migration` and a migration test; the backup format then needs a version 2 reader that still accepts the frozen version 1 sample.
- The next release must come from `scripts/release.sh` on a clean `main` with the same key; the script refuses any other key.

## Blockers

None.

## Tracker

Linear project "BetterHevy" (team SAN): https://linear.app/sandyyin/project/betterhevy-7ddf3ccaa41d. Milestones M0 to M7. Every M0 to M6 issue is Done with its merge commit, and UI issues carry the steps run by hand and screenshots. M7 has SAN-194 to SAN-198.

## Machine state

Checked 2026-11-29 (Apple silicon Mac):

- JDK 17: Homebrew `openjdk@17`. `./gw` selects it.
- Android SDK: `~/Library/Android/sdk` (command-line tools, platform-tools, emulator, platforms 37.0 and 37.2, build-tools 37.0.0, system images for API 37 and API 29).
- Emulators (headless only): AVDs `setlist_lead` and `setlist_test`.
- Release key and the signed app file: `~/setlist-release/` (outside the repo, never committed).
- Git remote `origin` is on GitHub; `main` is pushed.
