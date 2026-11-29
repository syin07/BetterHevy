# Architecture

How Setlist is put together. Product behavior is in `docs/PRD.md`; reasons for choices are in `docs/decisions/`.

## Shape

```
core/                     Gradle module :core. Pure Kotlin, no Android.
  app.setlist.core        FieldType, Category, SetValues, Units, FieldCodec,
                          BuiltInExercises, Clock, time formatting, naming.
app/                      Gradle module :app. The Android application.
  app.setlist             SetlistApp, AppContainer, WriteQueue, MainActivity   (lead)
  app.setlist.data        Repositories, mappers, backup format (and its upgrade steps), RecordsUpdater
  app.setlist.data.db     Room: Entities, one file per DAO, Relations, SetlistDatabase, Migrations
  app.setlist.data.model  Plain models the repositories return
  app.setlist.ui          SetlistRoot (navigation, tabs, active workout bar)   (lead)
  app.setlist.ui.<x>      One package per screen: home, workout, exercises (picker, dialogs,
                          ColumnsEditor), routines (editor), history, progress, settings
  app.setlist.ui.common   Shared composables: SetFieldInput, EmptyState, appViewModel, TestTags
  app.setlist.ui.theme    Colors and theme
  app.setlist.platform    WorkoutNotifier, NotificationChannels, NotificationPermissionGate,
                          SkipDay* (controller, scheduler, check, receiver), BootReceiver
  schemas/                Exported Room schema, one JSON file per database version
scripts/                  Emulator, test, check and release scripts (see the Commands table in CLAUDE.md)
```

Dependencies point one way: `ui` → `data` → `core`. `platform` uses `data` and `core`. `core` depends on nothing.

## Data

One Room database, `setlist.db`, version 2 (version 1 was release 1.0; decision 0016). Tables:

| Table | Holds |
| --- | --- |
| `exercises` | Name (unique ignoring case), category, archived flag, rest seconds (null = default, 0 = off). |
| `exercise_columns` | The ordered set columns of each exercise: `(exerciseId, field, position)`. |
| `workouts` | Name, start time, finish time (null while active), note, source routine id. |
| `workout_exercises` | The exercise cards of a workout, in order, each with a note. |
| `sets` | One row per set: position, done flag, completion time, one nullable column per quantity, `autoMask`, `prType`, and the plan the row was started with (`planWeightKg` … `planRpe`, `planAutoMask`; all empty for a row with no plan). |
| `routines`, `routine_exercises`, `routine_sets` | Saved routines: ordered exercises, each with 1 to 20 sets, each set with optional planned values (the same quantities and `autoMask` as a workout set). |
| `settings` | Key-value settings and small persistent state. Keys are in `SettingsKeys`. |

Rules:

- Quantities are SI: `weightKg`, `distanceM`, `durationS`, `speedMps` (Speed and Pace share it), plus `reps`, `inclinePct`, `rpe`. Times are epoch milliseconds.
- A set stores every quantity it ever had, whether or not the exercise still shows that column. Removing a column never deletes data.
- `autoMask` marks which of distance, duration and speed were auto-calculated rather than typed (`AutoCalc` in `core`; applied in `WorkoutRepository.setField`, on tick-fill and when an exercise's columns change). `prType` names the personal record a set holds; `RecordsUpdater` recomputes it for the affected exercises inside every write that can change a record (tick, edit, delete, finish). A backup import restores `prType` as stored.
- A routine set, like a workout set, keeps every quantity it was ever given. Planned values are read in the exercise's current columns only (`AutoCalc.restrictTo`); a removed column's values stay stored and come back with the column (PRD 4.10).
- A plan is never a logged value: History, graphs, records and the summary read only the value columns of done sets. The `plan*` columns of `sets` are read only to build placeholders.
- Deleting a workout cascades to its cards and sets. Deleting a routine cascades to its exercises and their sets. An exercise used in any workout cannot be deleted (RESTRICT). Deleting an exercise removes it from routines (CASCADE).
- Journal mode is TRUNCATE with `synchronous = FULL`: every commit is on disk before it returns (decision 0003).
- Schema changes: bump `SetlistDatabase.VERSION`, add a `Migration` to `Migrations.ALL`, add a case to `MigrationTest`, commit the new `app/schemas/.../N.json`. Destructive fallback is never configured.
- The built-in exercise library is inserted once at first start by `ExerciseRepository.seedBuiltInsIfNeeded()`.

## Repositories

Screens talk only to repositories, obtained from `AppContainer`:

- `WorkoutRepository`: the active workout, a workout with its cards and sets (`observeWorkout`, `getWorkout`, with placeholders from the last time), finished workouts, and every workout write: start (empty, from a routine, repeating a past workout), add, remove and move cards, add and delete sets, `setField` (through `AutoCalc`), `setDone` (tick-fill), notes, rename, times, finish, delete.
- `ExerciseRepository`: the library (search, category filter, recents), create, rename, category, columns, rest time, archive, delete, seeding.
- `RoutineRepository`: routines with their exercises, sets and planned values; create, update, duplicate, delete, create from a workout. See "Routines and planned values" below.
- `ProgressRepository`: weekly totals, logged exercises with a trend, one exercise's history. Collect its flows only while the screen is visible.
- `BackupRepository`: `export(out)` and all-or-nothing `import(input)` of one JSON file (format in decisions 0009 and 0016, now version 2). `BackupUpgrade` brings an older file up to the current format in memory before the checks. The frozen samples `setlist-backup-v1.json` and `setlist-backup-v2.json` in `app/src/androidTest/assets/backup/` are never edited. Import runs through `writes.run { }` with no workout screen open.
- `SettingsRepository`: units, default rest, switches, and small persistent state, as typed accessors over the key-value table. Keys in `DEVICE_LOCAL_KEYS` describe this phone only and are left out of backups (decision 0012).

Reads are `Flow`s from Room and update on their own after any write.

### Routines and planned values

The models (`data/model/RoutineModels.kt`):

```kotlin
data class RoutineSet(val id: Long = 0, val values: SetValues = SetValues.EMPTY, val autoMask: Int = 0)
data class RoutineExercise(exerciseId, name, category, columns: List<FieldType>, sets: List<RoutineSet>)  // setCount = sets.size
data class Routine(id, name, exercises)                      // Routine.MIN_SETS = 1, Routine.MAX_SETS = 20
data class RoutineEntry(exerciseId: Long, sets: List<RoutineSet>)   // also RoutineEntry(exerciseId, setCount): empty sets
```

- `RoutineSet.values` are SI and every one is optional. `autoMask` marks which of distance, duration and speed were calculated, as on a workout set: `AutoCalc.isAuto(autoMask, field)`.
- `routines` (Flow) and `get(id)` return each exercise with its current `columns` and its sets in order, never empty. `values` holds only fields among `columns` (a Pace column shows `speedMps`).
- `create(name, entries)` and `update(id, name, entries)` take the sets as given: an entry with no sets is stored with one empty set, sets beyond the 20th are left out, and the calculated third value is brought in step with the typed two.
- A screen that edits a routine keeps each `RoutineSet.id` it read and passes it back to `update`. That is what keeps the planned values of removed columns. A new row has id 0.
- Editing planned values in a draft uses the same pure function as a workout: `AutoCalc.applyEdit(values, autoMask, columns, field, newValue)` returns the row's new values and mask.
- `duplicate(id)` copies every set with everything it stores. `createFromWorkout` saves exercises and set counts with every planned value empty.

A workout's copy of the plan lives on its set rows (`SetEntity.planWeightKg` … `planAutoMask`), written by `WorkoutRepository.startFromRoutine` in the same transaction as the rows. Screens do not see it directly: it reaches them as `WorkoutSet.placeholder`, built by `Placeholders.merge` in `core` from the row's plan and the same-numbered row of the last finished workout (decision 0017). The same function feeds the tick-fill in `setDone`. Ticked rows of finished workouts keep their plan columns; nothing reads them.

## Writes

Every typed value goes to the database at once (decision 0005):

1. `SetFieldInput` parses the text with `FieldCodec` and calls `onValueChange(siValue)` for each valid edit.
2. The view model calls `container.writes.post { workouts.setField(...) }` and returns the write's sequence number.
3. `WriteQueue` runs writes strictly in order on the app-wide scope, so a write is never cancelled with a screen and never overtakes an earlier one.
4. The active workout screen reads its state as versioned snapshots: `writes.versioned(workouts.workoutTablesChanged) { workouts.getWorkout(id) }`. Each cell ignores snapshots older than its own newest write, then follows the stored value.

Rules:

- Anything the user does that changes data goes through `writes.post { }` or `writes.run { }`, including start, finish and discard. Never `viewModelScope` for a write.
- `writes.run { }` returns the result and runs after every earlier write, so it also serves to read your own writes. `writes.post(write = { ... }, then = { result -> ... })` runs the write and then calls back on the main thread without holding up the queue; use it for navigation after a write.
- Never call back into the main thread from inside a queued write with `withContext(Dispatchers.Main)`: it stalls the queue.
- Failed writes arrive on `writes.failures`; `SetlistRoot` shows them as a snackbar. `SetFieldInput` needs `writeSeqNow = { writes.posted }`.
- Rows and cells that hold text state are wrapped in `key(set.id)` and `key(field)`.

## UI

- Single activity, Compose, Material 3. `SetlistTheme` follows system light/dark and uses dynamic color on Android 12+, with a fixed fallback palette.
- `SetlistRoot` owns one `NavHost`. The four tabs (`home`, `history`, `progress`, `settings`) show the bottom bar. Any other route is full-screen above the tabs; `workout` is the active workout. While a workout is active and a tab is showing, a bar above the bottom navigation shows its name and timer.
- Full-screen routes: `workout`, `summary/{workoutId}`, `exercises/pick` (adds to the active workout), `routines/edit/{id}` (id -1 = new), `routines/pick` (hands the picked exercise back through the editor entry's saved state), `history/{workoutId}` (a past workout's detail, edited in place) and `progress/exercise/{exerciseId}` (one exercise's graph). `openWorkout()` returns to an existing workout entry instead of stacking a second one.
- A past workout's detail (`ui/history`) uses the same write path as the workout screen: versioned snapshots, `SetFieldInput`, every edit posted to the write queue. It has its own rows; it does not share composables with `ui/workout`.
- Charts (`ui/progress/ProgressCharts.kt`) are drawn with Compose `Canvas` (decision 0009); series are computed in the view models off the main thread.
- The workout screen (`ui/workout`) shows each exercise's own columns with sizes measured to fit (`CellStyle.kt`, decision 0013), placeholders, calculated values in italics, notes (`NoteField.kt`), Edit columns and Rest time from the card menu, and the rest bar as the screen's bottom bar. After Finish the route is replaced by `summary/{workoutId}` (`ui/summary`), which only reads. A done set that holds a record shows a badge; a tick that earns one sends a single celebration event from the view model (decision 0015), which the screen turns into confetti (`Confetti.kt`) and a haptic tick when the Celebrations setting is on.
- The routine editor (`ui/routines`, decisions 0010 and 0017) keeps its whole draft in the view model and the `SavedStateHandle`; nothing is stored until Save. Each exercise is a `RoutineExerciseCard`: the workout screen's table without the checkbox, with a remove button per row. Its cells are `SetFieldInput` fed from the draft: `RoutineEditorViewModel.setField` applies an edit synchronously through `AutoCalc` and returns its edit count, which stands in for the write queue's sequence number. Draft rows have their own keys and carry the stored set id back to `RoutineRepository.update`. Each card's **Edit columns** button (decision 0018) opens the workout screen's `EditColumnsDialog`; its Save goes through the write queue to `ExerciseRepository.setColumns` at once, without the routine's Save, and the draft is then refreshed from the stored exercise by the same code that follows a column change made elsewhere. A column change is not an unsaved change; values hidden by it stay in the draft and are saved with the routine.
- Home (`ui/home`) lists the routines. A routine's sheet (`RoutineSheet.kt`) shows every set with its planned values, read-only, with Edit and Start pinned below. `HomeScreen` keeps which sheet is open (`sheetId`) and hides it while the editor is open (`sheetHiddenForEdit`), so it is back when the editor closes.
- The table sizing in `ui/workout/CellStyle.kt` (`rememberCellStyle`, `headerLines`, the width constants) is `internal` and shared by the workout screen, the routine editor and the routine's sheet.
- Settings (`ui/settings`) stores each change at once. Export and import go through the system file picker; `exportTo` and `importFrom` in the view model do the file work on the app scope, and the import itself runs in `writes.run { }` after checking that no workout is in progress.
- View models are created with `appViewModel { SomeViewModel(it.workouts, it.writes) }` and expose `StateFlow`s.
- Timers are computed from stored timestamps (`rememberElapsedSeconds`), so they are right after a restart.
- A notification opens a screen by starting `MainActivity` with the extra `MainActivity.EXTRA_OPEN` (`OPEN_WORKOUT` or `OPEN_HOME`); `SetlistRoot` navigates there once.
- Every notification's `PendingIntent` uses its notification id as request code, so one notification's extras never overwrite another's.

## Platform

- Workout notification: a plain ongoing notification with a system chronometer, no foreground service (decision 0007). `WorkoutNotifier` follows `activeWorkout`.
- Rest timer (decision 0013): `platform/RestTimer` keeps the running countdown as an end time in the settings table, schedules an exact alarm for it (`RestTimerReceiver`), and at zero vibrates once with alarm usage and, when no activity is resumed (`SetlistApp.activityResumed`), posts the silent "Rest over" notification. A successful tick starts it from inside the tick's queued write; the effective rest for an exercise is `core`'s `effectiveRestSeconds`.
- Skip-day reminder (decision 0010): `SkipDayScheduler` sets one exact alarm for the next 20:00; `SkipDayReceiver` hands it to `SkipDayController.onAlarm()`, which schedules the next day and then runs `SkipDayCheck`. Nothing else runs the check. `BootReceiver` (boot, app update, clock and time-zone changes) only reschedules. After the Settings switch is written, call `container.skipDay.onSettingChanged()` from the write's `then`.

## Permissions

Declared in the manifest: `POST_NOTIFICATIONS` (asked once, at the first workout start), `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `USE_EXACT_ALARM` and, up to Android 12L, `SCHEDULE_EXACT_ALARM`. Never `INTERNET`.

## Testing

| Kind | Where | Runs on |
| --- | --- | --- |
| Logic (auto-calculation, placeholders, metrics, records, streak, formats) | `core/src/test` | JVM (`./gw :core:test`) |
| Repositories, migrations, install checks | `app/src/androidTest/.../data`, `AppInstallTest` | Headless emulator |
| Platform (notifications, alarms) | `app/src/androidTest/.../platform` | Headless emulator; alarms through a fake seam, notifications awaited, never read once |
| UI flows | `app/src/androidTest/.../ui` | Headless emulator, real database, reset by `TestSupport.resetApp()` |

`AppInstallTest` checks that the installed app does not request `INTERNET` and that the database syncs every commit. Emulator setup is in decision 0004. Every emulator test has a two-minute timeout. `LargeDataset.generate` seeds 500 workouts and 20,000 sets for performance tests.

## Release

`scripts/release.sh` builds the signed APK from a clean `main` (decision 0011). The signing key lives in `~/setlist-release/`, outside the repo; its public fingerprint is pinned in `scripts/release-cert.sha256`. `scripts/check-manifest.sh` (part of `scripts/check.sh`) fails if a merged manifest asks for `INTERNET`. `scripts/verify-upgrade.py` installs the released version 1.0 on the lead emulator, uses it, installs a release build of the current code over it and checks the data is intact; that runs the migrations on a database the released app created. `scripts/verify-force-stop.py` checks typed values, a routine's planned values and a workout started from it across a force stop. `scripts/make-large-backup.py` produces a 500-workout backup for performance checks.
