# Architecture

How Setlist is put together. Product behavior is in `docs/PRD.md`; reasons for choices are in `docs/decisions/`.

## Shape

```
core/                     Gradle module :core. Pure Kotlin, no Android.
  app.setlist.core        FieldType, Category, SetValues, Units, FieldCodec,
                          BuiltInExercises, Clock, time formatting, naming.
app/                      Gradle module :app. The Android application.
  app.setlist             SetlistApp, AppContainer, WriteQueue, MainActivity   (lead)
  app.setlist.data        Repositories and mappers
  app.setlist.data.db     Room: Entities, Daos, Relations, SetlistDatabase, Migrations
  app.setlist.data.model  Plain models the repositories return
  app.setlist.ui          SetlistRoot (navigation, tabs, active workout bar)   (lead)
  app.setlist.ui.<x>      One package per screen: home, workout, history, progress, settings
  app.setlist.ui.common   Shared composables: SetFieldInput, EmptyState, appViewModel, TestTags
  app.setlist.ui.theme    Colors and theme
  app.setlist.platform    Notifications, alarms, receivers (from M1)
  schemas/                Exported Room schema, one JSON file per database version
scripts/                  Emulator, test and check scripts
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
- `autoMask` marks values that were auto-calculated rather than typed. `prType` names the personal record a set holds. Both are filled in by later milestones.
- Deleting a workout cascades to its cards and sets. An exercise used in any workout cannot be deleted (RESTRICT). Deleting an exercise removes it from routines (CASCADE).
- Journal mode is TRUNCATE with `synchronous = FULL`: every commit is on disk before it returns (decision 0003).
- Schema changes: bump `SetlistDatabase.VERSION`, add a `Migration` to `Migrations.ALL`, add a case to `MigrationTest`, commit the new `app/schemas/.../N.json`. Destructive fallback is never configured.
- The built-in exercise library is inserted once at first start by `ExerciseRepository.seedBuiltInsIfNeeded()`.

## Repositories

Screens talk only to repositories, obtained from `AppContainer`:

- `WorkoutRepository`: the active workout (`activeWorkout`), a workout with its cards and sets (`observeWorkout`), finished workouts, and every workout write (`startWorkout`, `addExercise`, `addSet`, `setField`, `setDone`, `finishWorkout`, `deleteWorkout`).
- `ExerciseRepository`: the exercise list, lookups, creation, seeding.
- `SettingsRepository`: string key-value access.

Reads are `Flow`s from Room and update on their own after any write.

## Writes

Every typed value goes to the database at once (decision 0005):

1. `SetFieldInput` parses the text with `FieldCodec` and calls `onValueChange(siValue)` for each valid edit.
2. The view model calls `container.writes.post { workouts.setField(...) }`.
3. `WriteQueue` runs writes strictly in order on the app-wide scope, so a write is never cancelled with a screen and never overtakes an earlier one.

Code that must read its own writes (for example before finishing) calls `writes.drain()` first.

## UI

- Single activity, Compose, Material 3. `SetlistTheme` follows system light/dark and uses dynamic color on Android 12+, with a fixed fallback palette.
- `SetlistRoot` owns one `NavHost`. The four tabs (`home`, `history`, `progress`, `settings`) show the bottom bar. Any other route is full-screen above the tabs; `workout` is the active workout. While a workout is active and a tab is showing, a bar above the bottom navigation shows its name and timer.
- View models are created with `appViewModel { SomeViewModel(it.workouts, it.writes) }` and expose `StateFlow`s.
- Timers are computed from stored timestamps (`rememberElapsedSeconds`), so they are right after a restart.

## Testing

| Kind | Where | Runs on |
| --- | --- | --- |
| Logic | `core/src/test` | JVM (`./gw :core:test`) |
| Repositories, migrations, install checks | `app/src/androidTest/.../data`, `AppInstallTest` | Headless emulator |
| UI flows | `app/src/androidTest/.../ui` | Headless emulator, real database, reset by `TestSupport.resetApp()` |

`AppInstallTest` checks that the installed app does not request `INTERNET` and that the database syncs every commit. Emulator setup is in decision 0004.
