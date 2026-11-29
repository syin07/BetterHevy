# 0016: Planned values in routines (database version 2, backup format version 2)

## Context

The user's first feedback after 1.0: he wants to set a routine's reps, speed and so on before the workout, so that during it he only ticks sets. PRD section 4.10 and milestone M7 define the feature. In 1.0 a routine exercise only had a set count (`routine_exercises.setCount`), and a workout's greyed placeholders came only from the last finished workout.

Two things had to be stored: the planned values of each set of a routine, and the copy of that plan that a started workout carries (PRD 4.10: the workout is not changed by editing or deleting the routine afterwards, and it survives the app being killed).

## Decision

Product choices (made when the PRD was changed):

- A planned value is a placeholder in the workout, ahead of last time's value. It becomes a logged value only when the set is ticked.
- The workout takes a copy of the plan at the start; editing or deleting the routine later does not touch a workout in progress.
- Save as routine leaves planned values empty, so such a routine keeps following last time's values, as in 1.0.
- Not included: offering to write a finished workout's values back into its routine. A planned value stays as typed until he edits the routine.

Storage (one schema change for the whole milestone, database version 2):

- **`routine_sets`**: one row per set of a routine exercise (`routineExerciseId`, `position`), with the same nullable SI quantities as a workout set (`weightKg`, `reps`, `distanceM`, `durationS`, `speedMps`, `inclinePct`, `rpe`) and an `autoMask` with the same meaning. It replaces `routine_exercises.setCount`; the count is the number of rows.
- **`sets.plan*`**: eight columns on the workout set row (`planWeightKg` … `planRpe`, `planAutoMask`) holding the plan that row was started with. A row added during the workout, and every row from 1.0, has none.
- **Migration 1 to 2**: each routine exercise gets `setCount` empty `routine_sets` rows (1 to 20), `routine_exercises` is rebuilt without `setCount` (SQLite on Android 10 cannot drop a column), and `sets` gains the plan columns. Nothing else is touched. Covered by `MigrationTest.version1To2KeepsRoutinesAndTheirSetCounts`.

Rules:

- **Removed columns.** Like a workout set, a routine set keeps every quantity it was ever given. A routine is read in its exercises' current columns: `AutoCalc.restrictTo` leaves out the other fields and re-derives the calculated third value from what is left, so a hidden value is neither shown nor used. On save, a set passed back with its row id keeps what that row holds for fields that are not columns now (`AutoCalc.withHidden`). The values return when the column is added again. Duplicate copies the stored rows, hidden values included.
- **A typed value stays typed.** If distance and duration are typed for a set while a typed planned speed is hidden, the row then stores three typed values, and when the Speed column returns all three are shown as typed and nothing is recalculated. A workout set behaves the same way; it is the rule "a typed value always wins" and is left as it is.
- **Calculated values.** A planned third of distance, duration and speed is stored with its `autoMask` bit, the same way as on a workout set, so the editor shows it in italics and a typed value always wins.
- **A plan is never read as a logged value.** History, graphs, records and the summary read only the value columns of done sets; the plan columns are read only to build placeholders.
- **Limits.** 1 to 20 sets per exercise, enforced where routines are written and tolerated where they are read (a stored exercise with no rows reads as one empty set).

Backup format version 2:

- `routine_sets` is a new table in the file, `routine_exercises` has no `setCount`, and `sets` carries the plan columns.
- A version 1 file is brought up to version 2 in memory by `BackupUpgrade` before the usual checks: each routine exercise's `setCount` becomes that many empty routine sets, and every set gets an empty plan. A version 1 file is still rejected for anything it was rejected for before.
- `setlist-backup-v1.json` stays frozen; `setlist-backup-v2.json` is a real export frozen next to it, and a test checks that importing and exporting it again gives the same document.
- A file with a version above 2 is refused without changes, as before.

## Alternatives rejected

- **Keeping `setCount` and adding `routine_sets` beside it:** two sources of truth for how many sets an exercise has.
- **A separate `workout_plans` table keyed by set:** more joins on the hottest read in the app (the workout snapshot) for no gain; the plan belongs to the row and goes when the row goes (swipe to delete, discard, finish).
- **Reading the plan from the routine through `workouts.routineId` while the workout runs:** editing or deleting the routine would change a workout in progress, which PRD 4.10 rules out.
- **Writing the plan into the set's value columns at the start:** the values would count as typed. Unticked rows would stop being empty, "a row with no values cannot be ticked" would break, and a plan could reach History.
- **Dropping a removed column's planned values:** PRD 4.10 says they come back when the column does, the same promise logged values already have.
- **Handing screens every stored value and trusting them to show only the columns:** a hidden typed speed would take part in the editor's auto-calculation. The repository returns only what the columns show instead.
