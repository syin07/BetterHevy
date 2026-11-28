# Architecture

How Setlist is put together. Product behavior is in `docs/PRD.md`; reasons for choices are in `docs/decisions/`.

## Shape

```
core/                     Gradle module :core. Pure Kotlin, no Android.
  app.setlist.core        FieldType, Category, SetValues, Units, FieldCodec,
                          BuiltInExercises, Clock, time formatting, naming.
app/                      Gradle module :app. The Android application.
  app.setlist             SetlistApp, AppContainer, WriteQueue, MainActivity   (lead)
  app.setlist.data        Repositories, mappers, backup format, RecordsUpdater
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

One Room database, `setlist.db`, version 1. Tables:

| Table | Holds |
| --- | --- |
| `exercises` | Name (unique ignoring case), category, archived flag, rest seconds (null = default, 0 = off). |
| `exercise_columns` | The ordered set columns of each exercise: `(exerciseId, field, position)`. |
| `workouts` | Name, start time, finish time (null while active), note, source routine id. |
| `workout_exercises` | The exercise cards of a workout, in order, each with a note. |
| `sets` | One row per set: position, done flag, completion time, one nullable column per quantity, `autoMask`, `prType`. |
| `routines`, `routine_exercises` | Saved routines: ordered exercises with a set count each. |
| `settings` | Key-value settings and small persistent state. Keys are in `SettingsKeys`. |

Rules:

- Quantities are SI: `weightKg`, `distanceM`, `durationS`, `speedMps` (Speed and Pace share it), plus `reps`, `inclinePct`, `rpe`. Times are epoch milliseconds.
- A set stores every quantity it ever had, whether or not the exercise still shows that column. Removing a column never deletes data.
- `autoMask` marks which of distance, duration and speed were auto-calculated rather than typed (`AutoCalc` in `core`; applied in `WorkoutRepository.setField`, on tick-fill and when an exercise's columns change). `prType` names the personal record a set holds; `RecordsUpdater` recomputes it for the affected exercises inside every write that can change a record (tick, edit, delete, finish). A backup import restores `prType` as stored.
- Deleting a workout cascades to its cards and sets. An exercise used in any workout cannot be deleted (RESTRICT). Deleting an exercise removes it from routines (CASCADE).
- Journal mode is TRUNCATE with `synchronous = FULL`: every commit is on disk before it returns (decision 0003).
- Schema changes: bump `SetlistDatabase.VERSION`, add a `Migration` to `Migrations.ALL`, add a case to `MigrationTest`, commit the new `app/schemas/.../N.json`. Destructive fallback is never configured.
- The built-in exercise library is inserted once at first start by `ExerciseRepository.seedBuiltInsIfNeeded()`.

## Repositories

Screens talk only to repositories, obtained from `AppContainer`:

- `WorkoutRepository`: the active workout, a workout with its cards and sets (`observeWorkout`, `getWorkout`, with placeholders from the last time), finished workouts, and every workout write: start (empty, from a routine, repeating a past workout), add, remove and move cards, add and delete sets, `setField` (through `AutoCalc`), `setDone` (tick-fill), notes, rename, times, finish, delete.
- `ExerciseRepository`: the library (search, category filter, recents), create, rename, category, columns, rest time, archive, delete, seeding.
- `RoutineRepository`: routines with their exercises; create, update, duplicate, delete, create from a workout.
- `ProgressRepository`: weekly totals, logged exercises with a trend, one exercise's history. Collect its flows only while the screen is visible.
- `BackupRepository`: `export(out)` and all-or-nothing `import(input)` of one JSON file (format in decision 0009; the frozen version 1 sample is `app/src/androidTest/assets/backup/setlist-backup-v1.json`). Import runs through `writes.run { }` with no workout screen open.
- `SettingsRepository`: units, default rest, switches, and small persistent state, as typed accessors over the key-value table. Keys in `DEVICE_LOCAL_KEYS` describe this phone only and are left out of backups (decision 0012).

Reads are `Flow`s from Room and update on their own after any write.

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
| Logic | `core/src/test` | JVM (`./gw :core:test`) |
| Repositories, migrations, install checks | `app/src/androidTest/.../data`, `AppInstallTest` | Headless emulator |
| Platform (notifications, alarms) | `app/src/androidTest/.../platform` | Headless emulator; alarms through a fake seam, notifications awaited, never read once |
| UI flows | `app/src/androidTest/.../ui` | Headless emulator, real database, reset by `TestSupport.resetApp()` |

`AppInstallTest` checks that the installed app does not request `INTERNET` and that the database syncs every commit. Emulator setup is in decision 0004. Every emulator test has a two-minute timeout. `LargeDataset.generate` seeds 500 workouts and 20,000 sets for performance tests.

## Release

`scripts/release.sh` builds the signed APK from a clean `main` (decision 0011). The signing key lives in `~/setlist-release/`, outside the repo; its public fingerprint is pinned in `scripts/release-cert.sha256`. `scripts/check-manifest.sh` (part of `scripts/check.sh`) fails if a merged manifest asks for `INTERNET`. `scripts/verify-upgrade.py` installs one release build over another on the lead emulator and checks the data is intact. `scripts/make-large-backup.py` produces a 500-workout backup for performance checks.
