DONE. Version 1.2 (milestone M8, Edit columns in the routine editor) is finished on top of the released versions 1.0 and 1.1. Every milestone checklist item in `docs/PRD.md` (M0 to M8) that an agent can do is merged to `main` through the merge gate, and the full test suite passes on `main` (2026-11-29: unit tests, lint, the no-INTERNET check and 516 emulator tests, 0 failures; run on the code the release was built from, fad0fc5, and again on the head of `main` after the documentation commit that follows it). The signed app file is `~/setlist-release/Setlist-1.2.170.apk`; it installs over the 1.0 or the 1.1 that is on the phone and keeps everything.

# Status

## Version 1.2 (M8): Edit columns in the routine editor

From the user's second feedback (2026-11-29): he wants to choose an exercise's columns while planning a routine, not only during a workout. PRD sections 4.5 and 4.10 describe it; the checklist is PRD section 6, M8.

What he can do now:

- In the routine editor every exercise card has **Edit columns** beside **Add set**. It opens the same dialog as in a workout: add, remove and reorder columns (one to five).
- Save in that dialog changes the exercise's columns everywhere at once: in this routine, in other routines, and in a workout in progress. It does not wait for the routine's Save, and the dialog says so.
- The card's table follows at once and keeps what he typed. A new column can be planned straight away; with two of distance, time and speed planned, the third is worked out.
- Planned values of a column he removes are kept and come back if he adds the column again, also after saving.

| Issue | Module | What | State |
| --- | --- | --- | --- |
| SAN-199 | `ui` | Routine editor: Edit columns on each exercise card | Done (merge 734d152) |
| SAN-200 | `app` (lead) | Version 1.2: checks, docs, signed release | Done (merge fad0fc5) |

The M8 checklist of PRD section 6, line by line, against what is on `main`:

| PRD M8 item | Merged with | Shown by |
| --- | --- | --- |
| Each exercise card in the routine editor has Edit columns (add, remove, reorder, one to five); the table follows at once; the change is stored for the exercise everywhere without the routine's Save | SAN-199 | `RoutineEditorColumnsTest` (the button, dialog and note; adding a column stores it at once; reordering; the same exercise twice; `theColumnChangeReachesOtherRoutinesAndAWorkoutInProgressWithoutTheRoutinesSave`) |
| Planned values of a removed column are kept, not shown and not used in calculation, and come back with the column, including values typed before the removal; a column change alone does not ask about unsaved changes | SAN-199 | `RoutineEditorColumnsTest` (removing and re-adding before Save, after Save and after reopening; a hidden column takes no part in calculation; a column change alone leaves the editor clean); `RoutinePlanRepositoryTest` (a carried hidden value is stored; without one the stored value stays) |
| The draft and an open columns dialog survive rotation and process death; nothing clipped at 130% font size | SAN-199 | `RoutineEditorColumnsTest` (the open dialog survives recreation; the card's buttons and the dialog's content at 130% with four and five columns); by hand: the process killed with the dialog open, the dialog and the draft came back |
| A new signed release installs over 1.0 and over 1.1 with routines, planned values, finished workouts and a workout in progress intact | SAN-200 | `scripts/verify-upgrade.py --to ~/setlist-release/Setlist-1.2.170.apk`: OK from `Setlist-1.0.125.apk` and, with `--from`, from `Setlist-1.1.157.apk` |
| Full test suite passes on main; `docs/STATUS.md` begins with DONE | SAN-200 | `scripts/check.sh` on `main`: OK, 516 emulator tests, 0 failures; this file |

Both issues went through the merge gate of `docs/WORKFLOW.md`: the full suite on the branch after rebasing on `main`, new tests, the feature run on the headless emulator by the lead, every acceptance criterion ticked on the issue, a PASS from the independent reviewer, and the docs updated.

How M8 was verified, beyond the test suite:

- `scripts/verify-upgrade.py --to ~/setlist-release/Setlist-1.2.170.apk`, from 1.0 and from 1.1. From 1.1 the released app is given two routines with planned values (60 × 8 and 62.5 × 6 for Bench Press; a run of 1.00 in 5:00, the speed calculated), a finished workout and a workout started from a routine. After the update the routines' sheets read the same, the workout in progress still shows its typed values and its plan, and Edit columns adds an Incline column to the run that takes a planned value.
- `scripts/verify-force-stop.py` on the release build: typed values, the note, the timer, a routine's planned values and the workout started from it survive a force stop.
- By hand on the emulator, with screenshots on SAN-199 and SAN-200: a routine with a run; Incline added with Edit columns and planned; a column removed and added back with its values; the routine started and its sets logged with one tap each; the editor and the dialog at 130% font size.
- The independent reviewer sent the editor change back once: saving the routine in the instant after re-adding a column could have stored empty over that column's stored planned value. Save and Edit columns now wait until the editor has caught up with the change.

Product and design choices made in M8 (decision 0018):

- Edit columns is a button on each card, not a menu entry.
- The columns dialog's Save applies at once to the exercise everywhere, as in a workout; leaving the editor without saving the routine does not undo it.
- A value typed and then hidden by removing its column is saved with the routine and comes back with the column.
- A column change on its own is not an unsaved change of the routine.
- The version name is now `1.2.<number>`. No change to the database or the backup format.

## Version 1.1 (M7): planned values in routines

From the user's first feedback (2026-11-28): set a routine's reps, speed and so on before the workout, so that during it he only ticks sets. PRD sections 4.10, 4.2, 4.3 and 4.6 describe it; the checklist is PRD section 6, M7.

What he can do now:

- In the routine editor every exercise has a row per set. He types what he plans in the exercise's own columns (weight and reps, or distance, time and speed, and so on), adds a set (it copies the row above), removes one with the × on its right. Two of distance, time and speed give the third.
- Tapping a routine on Home shows every set with its plan, with **Edit** beside **Start**. After Save or Cancel in the editor he is back on that sheet.
- A workout started from a routine shows the planned values greyed, ahead of last time's. One tap on a set's checkbox logs it. Anything can still be typed over.
- The plan is copied into the workout at the start: editing or deleting the routine later, or the app being killed, does not change the workout in progress.
- Routines made in 1.0 keep their exercises and set counts and start with nothing planned. Backups made by 1.0 still import; new backups carry the plans.

| Issue | Module | What | State |
| --- | --- | --- | --- |
| SAN-194 | `data` (lead: schema) | Routines store a planned value for every set; database version 2 with a migration; backup format version 2 | Done (merge aa1d596) |
| SAN-195 | `data` | Starting a routine shows its planned values as placeholders; one tap logs a planned set | Done (merge 2524426) |
| SAN-196 | `ui` | Routine editor: a set table per exercise | Done (merge 96b1481) |
| SAN-197 | `ui` | Home: the routine's sheet lists planned values, with Edit beside Start | Done (merge eb344ca) |
| SAN-198 | `app` (lead) | End-to-end check, upgrade over 1.0, docs, signed release | Done (merge 18d1047) |

The M7 checklist of PRD section 6, line by line, against what is on `main`:

| PRD M7 item | Merged with | Shown by |
| --- | --- | --- |
| Each set of a routine can hold a planned value for each column; 1.0 routines keep exercises and set counts (migration test) | SAN-194 | `MigrationTest.version1To2KeepsRoutinesAndTheirSetCounts`; `RoutinePlanRepositoryTest` (`plannedValuesAreStoredAndReadBack`, `everyFieldCanBePlanned`, `anExerciseHasOneToTwentySets`) |
| Routine editor: a set table per exercise; add a set copying the row above; remove a set; formats, units and auto-calculation of a workout; the draft survives rotation and process death | SAN-196 | `RoutineEditorPlanTest` (`aNewExerciseStartsWithThreeEmptyRowsAndItsColumns`, `addSetCopiesTheRowAboveAndStopsAtTwenty`, `removeSetRemovesTheRightRowAndIsDisabledOnTheLastOne`, `typedValuesAreStoredInSiUnitsWithTheUnitSettingApplied`, `aWrongDurationIsRejectedAsOnTheWorkoutScreen`, `theThirdOfDistanceDurationAndSpeedIsCalculatedAndTypedValuesWin`, `theDraftWithTypedValuesSurvivesRecreation`, `theDraftIsRestoredFromTheSavedState`); by hand: the app process killed with the editor open, the draft came back |
| A routine's sheet on Home lists every set with its planned values and has Edit beside Start | SAN-197 | `RoutineSheetTest` (`theSheetListsEverySetWithItsPlannedValuesAndDashesForEmptyOnes`, `editOpensTheEditorAndSavingComesBackToTheOpenSheetWithNewValues`, `startStillStartsTheWorkoutWithTheRoutinesRows`) |
| Starting a routine shows planned values as placeholders ahead of last time's, with the distance, duration and speed rule; ticking a planned set logs it with one tap | SAN-195 | `PlaceholdersTest` (JVM); `WorkoutPlanRepositoryTest` (`planBeatsLastTimePerField`, `onePlannedOfTheThreeKeepsLastTimesOthersOut`, `plannedDistanceAndDurationShowTwelveKmhAndTicksLogThem`); `RoutinePlanWorkoutUiTest` |
| A workout in progress keeps its plan when the routine is edited or deleted, and after a force stop | SAN-195, SAN-198 | `WorkoutPlanRepositoryTest` (`editingTheRoutineAfterTheStartChangesNothing`, `deletingTheRoutineAfterTheStartChangesNothing`); `scripts/verify-force-stop.py` |
| Duplicate copies planned values; Save as routine leaves them empty; a removed column's planned values are kept and unused | SAN-194, SAN-195, SAN-196 | `RoutinePlanRepositoryTest` (`duplicateCopiesPlannedValuesIncludingThoseOfRemovedColumns`, `saveAsRoutineLeavesEveryPlannedValueEmpty`, `aRemovedColumnsPlannedValuesAreKeptUnseenAndComeBack`); `WorkoutPlanRepositoryTest.removingAColumnHidesItsPlanAndAddingItBackShowsItAgain`; `RoutineEditorPlanTest.aValueHiddenByARemovedColumnSurvivesEditingTheRoutine` |
| Export then import restores planned values (automated test); the frozen version 1 backup still imports | SAN-194 | `BackupRepositoryTest` (`exportThenImportRestoresPlannedValues`, `frozenVersion2BackupImportsWithItsPlannedValues`, `frozenVersion1BackupStillImports`) |
| A new signed release installs over version 1.0 with routines, finished workouts and a workout in progress intact | SAN-198 | `scripts/verify-upgrade.py --to ~/setlist-release/Setlist-1.1.157.apk`: OK |
| Full test suite passes on main; `docs/STATUS.md` begins with DONE | SAN-198 | `scripts/check.sh` on `main`: OK, 492 emulator tests, 0 failures; this file |

Each of the five issues went through the merge gate of `docs/WORKFLOW.md`: the full suite on the branch after rebasing on `main`, new tests, the feature run on the headless emulator by the lead, every acceptance criterion ticked on the issue, a PASS from the independent reviewer, and the docs updated. The PRD keeps its checklist boxes unticked for every milestone; this table and the tracker hold the state.

How M7 was verified, beyond the test suite:

- `scripts/verify-upgrade.py --to ~/setlist-release/Setlist-1.1.157.apk`: the released `Setlist-1.0.125.apk` is installed and used (two routines with 4, 2 and 3 sets, a finished workout, a workout started from a routine left in progress with typed values), then 1.1.157 is installed over it. Both routines with their exercises and set counts, the finished workout with its logged set, the workout in progress with its rows and typed values are intact, and the migrated routine takes planned values.
- `scripts/verify-force-stop.py`: typed values, the note and the timer survive a force stop; so do a routine's planned values and a workout started from it, and one tap after the kill logs the planned set.
- `scripts/perf-check.py` with 500 workouts and 20,000 sets on the release build: cold start 0.25 to 0.30 s, the same as 1.0 (decision 0014).
- By hand on the release build, with screenshots on SAN-198: Bench Press planned as 60 kg × 8, 62.5 × 6, 65 × 4 and Treadmill run as 1.00 km in 5:00 and 12.0 km/h for 2:00; the sheet shows them; Start; five ticks without typing; Finish; History shows the same numbers (5 sets, 1,115 kg, 1.40 km).
- Every branch was reviewed by an independent reviewer agent. Sent back first: the routine editor (a hidden column's value could feed a calculation; the 130% test measured a wider card than the screen has) and the routine's sheet (its 130% test did not run at 130%).

Product and design choices made in M7 (decisions 0016 and 0017):

- A planned value is a placeholder in the workout, ahead of last time's value; it is not a logged value until the set is ticked.
- The workout takes a copy of the plan at the start; editing the routine later does not touch a workout in progress.
- Distance, time and speed are taken together: when the routine plans any of them for a set, last time's values are not used for the others.
- Save as routine leaves planned values empty, so routines made that way keep following last time's values, as in 1.0.
- A set is removed in the editor with a × button, not by swiping.
- A set with nothing planned shows a dash on the routine's sheet.
- Not included: offering to write a finished workout's values back into its routine. A planned value stays as typed until he edits the routine.
- The version name is now `1.1.<number>`.

## Version 1.0 (M0 to M6)

Released 2026-11-28 as `~/setlist-release/Setlist-1.0.125.apk` (commit f3dea2d; 420 emulator tests at the time).

## What was built

Setlist, as the PRD describes it: a fully offline workout logger for one Pixel phone.

- Workout logging with each exercise's own columns, placeholders from last time, tick to fill, calculated distance, duration and speed, notes, drag to reorder, a rest timer, an ongoing notification. Everything typed survives the app being killed.
- A library of 65 exercises with search, categories and recents; custom exercises; Edit columns from the workout screen and, since 1.2, from the routine editor.
- Routines with every set planned ahead (1.1), History by month with editable workout details, Save as routine, Repeat workout.
- Progress: workouts and time per week, a trend line per exercise, a graph per exercise with metric and range.
- Personal records with badges and confetti, the weekly streak, a summary after each workout with a comparison line, the 20:00 reminder.
- Settings: units, default rest time, switches, export and import of everything as one file.

## How to get it onto the phone

The signed app file is `~/setlist-release/Setlist-1.2.170.apk` (built from commit fad0fc5). If version 1.0 or 1.1 is already on the phone, install this file over it the same way (do not uninstall first): workouts, routines with their planned values and a workout in progress are kept. To build a fresh one, run `scripts/release.sh` from `main`. `README.md` has the steps for installing by USB and by sending the file to the phone, and for updating later.

## For the owner (PRD section 7; none of these blocked the build)

1. **Copy `~/setlist-release/` to a safe place.** It holds the signing key (`setlist.jks`, `keystore.properties`). Without it, a future version cannot update the installed app; the way out would be Export backup, uninstall, install, Import backup.
2. Install the app file on the Pixel following `README.md`. For the update to 1.2: Export backup on the phone first (Settings), then install `Setlist-1.2.170.apk` over the installed app.
3. One pass on the real phone, for what a headless emulator cannot show:
   - The rest timer's vibration at zero with the phone locked or in a pocket (the emulator's log shows the vibration played with alarm usage, but nobody felt it).
   - The haptic tick and the confetti when a set breaks a record.
   - Scrolling History and Progress once there is real data (the emulator draws in software, so its frame times say nothing; cold start measured 0.3 to 0.7 s with 500 workouts).
   - A look at each screen in the hand, in light and dark. New in 1.1: the routine editor's table with the keyboard open, and the routine's sheet. New in 1.2: Edit columns on a routine's exercise card, and its dialog.
4. Feedback after a week comes in as "Product change: ..." messages: the PRD is updated first, then issues are created.

## How it was verified

- `scripts/check.sh` on `main`: unit tests, lint, debug build, the no-INTERNET check on the merged manifests, and the emulator tests on a headless emulator (420 for 1.0, 492 for 1.1, 516 for 1.2).
- `scripts/verify-force-stop.py`: typed values, the workout note and the timer survive a force stop.
- `scripts/verify-upgrade.py`: a newer release installs over an older one with a finished workout, routines and a workout in progress intact (it starts from the released 1.0 file, or from the file given with `--from`; from 1.1 or later it also plans values and checks them).
- `scripts/release.sh`: the release is signed with the pinned key and asks for no internet permission.
- By hand on the emulator (steps and screenshots at default and 130% font scale are on each tracker issue): every screen; the 20:00 reminder with the clock set to 19:59; the rest timer in the background; export and import through the system file picker; a real restart of the emulator (the reminder alarm and the workout notification came back without opening the app); 500 workouts and 20,000 sets imported and browsed.
- Every merged branch was reviewed by an independent reviewer agent; several were sent back first (import during a workout, the rest timer's background vibration, the summary's Done button under the navigation bar, catch-up reminders, drag reorder twice).

## Known limits and choices worth knowing

All decisions are in `docs/decisions/` (0001 to 0018). The ones a user might notice:

- The 20:00 reminder is decided once, when the alarm fires. If the phone is off at 20:00 there is none that day.
- A backup does not carry three phone-specific settings (reminder bookkeeping, whether the notification permission was asked) or a running rest timer.
- Importing a backup is refused while a workout is in progress, and replaces everything.
- Personal records are not recalculated by an import; they are as exported, and update the next time a set of that exercise is ticked or edited.
- A record celebrates when its set is ticked; unticking and ticking again celebrates again. With system animations switched off there is no confetti, only the haptic tick.
- In a workout, a greyed third of distance, time and speed is worked out again when the set is ticked. If he typed one of the three himself, the logged third follows what he typed, not the greyed number (as in 1.0).
- An unsaved draft in the routine editor survives rotation and the system closing the app in the background. It does not survive a force stop or swiping the app away from the recent apps: nothing is stored until Save.
- In the routine editor, a planned value that he empties and whose column he then removes is not remembered as emptied: the old value shows again if the column is added back.
- For an instant after the columns dialog's Save (and when the editor opens or comes back to the front), the routine's Save and Edit columns are greyed while the editor catches up.
- The release is not shrunk (about 28 MB) so that it is exactly the code the tests ran.
- Design references: Mobbin needs a paid plan, so the screens follow the PRD and Material 3 (decision 0006).

## If work resumes

- Product changes: update `docs/PRD.md` first, then create issues in the tracker and run the loop in `docs/WORKFLOW.md`.
- Commands are in `CLAUDE.md`. The two headless emulators are stopped; `scripts/emulator.sh start` brings them back (`setlist_lead` = emulator-5554 for hands-on, `setlist_test` = emulator-5556 for automated tests).
- A schema change needs a new database version, a `Migration` and a migration test; the backup format then needs a new version, an upgrade step in `BackupUpgrade` and a frozen sample (the database and the backup format are both at version 2; decision 0016 shows the whole path).
- Before a release, run `scripts/verify-upgrade.py` twice: as it is (from the released 1.0 file) and with `--from` the newest released file (`Setlist-1.2.170.apk` after this release), so the update from what is really installed is checked.
- The next release must come from `scripts/release.sh` on a clean `main` with the same key; the script refuses any other key.

## Blockers

None.

## Tracker

Linear project "BetterHevy" (team SAN): https://linear.app/sandyyin/project/betterhevy-7ddf3ccaa41d. Milestones M0 to M8. Every M0 to M6 issue is Done with its merge commit, and UI issues carry the steps run by hand and screenshots. M7 has SAN-194 to SAN-198 and M8 has SAN-199 and SAN-200, all Done, each with its merge commit, the steps run by hand and, for the screens, screenshots at default and 130% font size.

## Machine state

Checked 2026-11-29 (Apple silicon Mac):

- JDK 17: Homebrew `openjdk@17`. `./gw` selects it.
- Android SDK: `~/Library/Android/sdk` (command-line tools, platform-tools, emulator, platforms 37.0 and 37.2, build-tools 37.0.0, system images for API 37 and API 29).
- Emulators (headless only): AVDs `setlist_lead` and `setlist_test`.
- Release key and the signed app file: `~/setlist-release/` (outside the repo, never committed).
- Git remote `origin` is on GitHub; `main` is pushed.
