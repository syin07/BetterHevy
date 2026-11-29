# BetterHevy: PRD

A personal workout logging app for one person, running on his Google Pixel phone.

"Setlist" is the app's name. The owner of this project is the person who commissioned the app; the user is his friend, who will use it at the gym and on runs.

**Status of this document:** every product decision is made. There are no open questions. Anything not covered here is the lead agent's call: pick the option that best fits section 1, log it in `docs/decisions/`, and keep building. Never stop to ask the owner about a product or technical detail.

---

## 1. Goals

1. Logging a set during a workout takes one or two taps and never loses data.
2. Each exercise can have its own set columns, so a run can be logged as distance, time and speed while a bench press is logged as weight and reps.
3. He can see his progress over time as graphs.
4. The app is a little bit fun to use. This is the lowest priority goal and must never slow down logging.

### Non-goals

- No accounts, no server, no sync, no social features.
- No iPhone, tablet, watch or web version.
- No GPS tracking of runs. Runs are logged by typing numbers (for example from a treadmill display).
- No coaching, workout recommendations or AI features.

## 2. Hard constraints

The lead may not trade these away.

1. **Runs on a Google Pixel phone.** Minimum Android 10 (API 29), targeting the current stable Android SDK. Phone only, portrait only.
2. **Fully offline.** The app does not request the `INTERNET` permission. No analytics, no crash reporting services, no ads.
3. **No data loss.**
   - Every value typed during a workout is written to the database immediately, not on "finish".
   - An in-progress workout survives the app being killed, the phone restarting and the battery dying.
   - Every schema change ships with a tested migration. Destructive migration fallbacks are forbidden.
   - Every release is signed with the same key so updates install over the old version and keep its data.
4. **English only**, single user, no sign-in screen.
5. **Free to build and run.** No paid services, SDKs or licenses.

## 3. Technical baseline

The owner has no full-stack or Android experience and will not review code or architecture. The lead owns the codebase and all technical decisions. The stack below is a recommendation, not a constraint; change it if there is a good reason and log why.

| Area | Choice |
| --- | --- |
| Language and UI | Kotlin, Jetpack Compose, Material 3, single activity |
| Theme | Follows system light/dark; Material You dynamic color with a fixed fallback palette |
| Storage | Room (SQLite) on device |
| Async | Coroutines and Flow |
| Charts | Vico, or Compose Canvas if Vico does not fit |
| Dependency injection | Manual (a small app container); no DI framework unless needed |
| Build | Gradle with Kotlin DSL, version catalog, JDK 17 |
| Tests | JUnit on the JVM for logic, Room migration tests, Compose UI tests on an emulator |
| Backup | Android Auto Backup enabled, plus manual JSON export/import (section 4.9) |

Storage units: all quantities are stored in SI units (kilograms, metres, seconds, metres per second) and converted for display only.

**Testing without taking over the owner's screen:** run the Android emulator headless (`-no-window`) and take screenshots through `adb` or Compose screenshot tests. Never open an emulator window or Android Studio in the foreground. This replaces the Playwright steps of the generic UI workflow.

**Design references:** if the Mobbin MCP is connected, follow one or two shipped workout-logging apps per screen for layout and flow, apply this app's own theme, and record the references in `docs/design-references.md`. If it is not connected, design from this PRD and common Material patterns.

**Task tracker:** Linear if its MCP server is connected. Otherwise track issues in `docs/BACKLOG.md`. Do not ask which to use.

**Development machine:** the owner's Mac. If the Android SDK command-line tools, an emulator image or JDK 17 are missing, install them. Only a step that needs the owner's password or sign-in counts as a blocker.

## 4. Features

### 4.1 Navigation

Bottom navigation with four tabs: **Home**, **History**, **Progress**, **Settings**. An active workout opens as a full-screen view above the tabs. While a workout is active and that view is closed, a bar above the bottom navigation shows the workout name and running timer; tapping it reopens the workout.

### 4.2 Home

- A large primary button, **Start workout**, which starts an empty timed workout immediately.
- Below it, the list of saved routines. Tapping a routine shows its exercises, every set with its planned values (section 4.10), an **Edit** button that opens the routine editor and a **Start** button that starts a timed workout pre-filled with that routine.
- A **New routine** action and, per routine, edit, duplicate and delete (delete asks for confirmation).
- The weekly streak (section 4.8) and a one-line summary of the last workout.
- If a workout is already active, the primary button reads **Resume workout** instead. Only one workout can be active at a time.

### 4.3 Active workout

- **Timer.** Shows elapsed time since the workout started, computed from the stored start timestamp so it is correct after the app is killed. There is no pause.
- **Ongoing notification.** While a workout is active, a notification shows the workout name and elapsed time; tapping it opens the workout. The app asks for notification permission the first time a workout starts. If he declines, everything else still works and the app does not ask again.
- **Name.** Defaults to the routine name, or to "Morning workout", "Afternoon workout" or "Evening workout" by start time (before 12:00, 12:00 to 17:00, after 17:00). Editable.
- **Add exercise.** Opens the exercise picker (section 4.4). Exercises appear as cards in the order added and can be reordered by drag, or removed (confirmation if the card has any completed sets).
- **Sets.** Each exercise card is a table: one row per set, one column per field configured for that exercise (section 4.5), plus a set number and a done checkbox.
  - **Add set** appends a row.
  - Empty fields show greyed placeholder text: the value planned for that set in the routine the workout was started from, if there is one (section 4.10), otherwise the value from the same set number of the most recent finished workout containing that exercise.
  - Ticking the checkbox on a row with empty fields fills them from the placeholders. If a field has no placeholder and no value, it stays empty.
  - A row with no values and no placeholders cannot be ticked.
  - Ticked rows can be unticked and edited. Rows are deleted by swiping left.
  - Numeric fields open the numeric keypad. Duration fields accept `mm:ss` or `h:mm:ss`.
- **Rest timer.** Ticking a set starts a rest countdown shown at the bottom of the screen with −15 s, +15 s and Skip controls. Default 90 seconds, set per exercise in the exercise's settings, with an "Off" option. When it reaches zero the phone vibrates and, if the app is in the background, a notification appears. Exercises whose columns contain neither Weight nor Reps default to Off.
- **Notes.** One free-text note per workout and one per exercise within a workout.
- **Finish.** Asks for confirmation. Rows that are not ticked are discarded; the dialog says how many. A workout with no ticked sets cannot be finished, only discarded. After finishing, the summary screen appears (section 4.8).
- **Discard workout.** In the overflow menu, with confirmation. Deletes the workout entirely.

### 4.4 Exercises

- The app ships with a built-in library of about 60 common exercises, each with a name, a category (Chest, Back, Shoulders, Arms, Legs, Core, Cardio, Other) and default columns. Running, Treadmill run, Cycling, Rowing machine and Walking are included in Cardio.
- The picker is searchable by name and filterable by category, and lists recently used exercises first.
- He can create a custom exercise (name, category, columns), and rename, re-categorise or archive any exercise. Archiving hides an exercise from the picker but keeps its history and graphs. Exercises with history cannot be deleted; exercises without history can.
- Exercise names are unique, ignoring case.

### 4.5 Custom set columns

This is the user's specific request and the feature that most needs to be right.

Each exercise has an ordered list of one to five columns chosen from these fields:

| Field | Display unit | Entry format |
| --- | --- | --- |
| Weight | kg or lb (setting) | decimal |
| Reps | count | whole number |
| Distance | km or mi (setting) | decimal, up to 2 places |
| Duration | time | `mm:ss` or `h:mm:ss` |
| Speed | km/h or mph (follows distance unit) | decimal, 1 place |
| Pace | min/km or min/mi (follows distance unit) | `mm:ss` |
| Incline | % | decimal, 1 place |
| RPE | 1 to 10 | whole or half number |

Rules:

- **Defaults.** Strength exercises: Weight, Reps. Bodyweight exercises (for example pull-ups, push-ups): Reps. Running, Treadmill run and Walking: Distance, Duration, Speed. Cycling and Rowing machine: Distance, Duration. Timed holds (for example plank): Duration.
- **Editing.** **Edit columns** lets him add, remove and reorder columns. It is in the exercise card's menu during a workout and on each exercise's card in the routine editor (section 4.10). The change applies to that exercise everywhere, from then on.
- **Removing a column never deletes data.** Values already logged in that field are kept. A finished workout's detail view shows the exercise's current columns plus any other field that has a value in that workout.
- **Auto-calculation.** Distance, Duration and Speed (or Pace) are linked. When a row has typed values for two of them and the third is a visible, empty column, the third is filled with the calculated value and shown in italics. A typed value always wins over a calculated one. Speed and Pace are two views of the same stored quantity; if both columns are present, typing either updates the other.
- **Running example.** With columns Distance, Duration, Speed he can log an interval as "1.00 km, 5:00" and see 12.0 km/h filled in, or as "12.0 km/h, 2:00" and see 0.40 km filled in.

### 4.6 History

- A reverse-chronological list of finished workouts grouped by month, each showing name, date, duration, number of exercises and number of personal records.
- Tapping a workout opens its detail: every exercise, every set, notes and totals.
- From the detail view he can edit anything (name, start and end time, sets, notes), delete the workout (confirmation), **Save as routine** (the exercises and set counts, with no planned values; section 4.10), or **Repeat workout**, which starts a new workout with the same exercises and set counts.
- Editing or deleting a past workout recalculates personal records and graphs.

### 4.7 Progress (graphs)

- The Progress tab opens on an overview:
  - Workouts per week, bar chart, last 12 weeks.
  - Total workout time per week, bar chart, last 12 weeks.
  - A list of every exercise he has logged, most recent first, each showing a small trend line of its default metric.
- Tapping an exercise opens its graph screen: a line chart with one point per finished workout that includes the exercise, a metric selector and a range selector (1M, 3M, 6M, 1Y, All; default 3M). Tapping a point shows its date and value. Below the chart: the exercise's personal records and its recent sets.
- Metrics offered depend on which fields the exercise has data for:

| Has data for | Metrics (first is the default) |
| --- | --- |
| Weight and Reps | Estimated one-rep max, Heaviest weight, Volume (sum of weight × reps), Most reps in a set |
| Reps only | Most reps in a set, Total reps |
| Distance | Total distance, Longest set distance |
| Distance and Duration (or Speed or Pace) | Best speed, Average speed, Total distance, Total duration (shown as pace when the exercise has a Pace column and no Speed column) |
| Duration only | Longest duration, Total duration |

- Estimated one-rep max uses the Epley formula, `weight × (1 + reps / 30)`, for sets of 2 to 12 reps; a 1-rep set counts as its own weight; sets above 12 reps are ignored for this metric.
- An exercise with fewer than two workouts shows its single value and the text "Log this exercise again to see a trend."

### 4.8 Fun

Kept small on purpose. None of it may add a tap to logging a set.

- **Personal records.** When a ticked set beats his all-time best for that exercise, a short confetti burst plays on the row, the phone gives a haptic tick and the row gets a PR badge naming the record. Record types: heaviest weight, best estimated one-rep max, most reps (reps-only exercises), longest distance, best speed, longest duration (duration-only exercises). At most one celebration per set, even if it breaks several records. No celebration the first time an exercise is ever logged. PR badges also appear in History.
- **Weekly streak.** Home shows the number of consecutive weeks (Monday to Sunday) with at least one finished workout. A week in progress with no workout yet does not break the streak until it ends.
- **Workout summary.** After finishing, a summary card shows duration, sets completed, total volume lifted, total distance covered and records broken, plus one playful comparison line picked from a bundled table: total volume compared with a familiar object ("That's about 2 grand pianos") or total distance compared with a familiar length. Rule: use the largest object in the table that is not heavier (or longer) than the total, and state how many of it. If the workout has both, use volume. The table has at least 15 weight entries and 10 distance entries, written by the lead.
- **Skip-day notification.** Every day at 20:00 local time, if no workout has been finished that calendar day and no workout is currently active, the app posts a notification with exactly this text: "did ur fatass skip today?" Tapping it opens Home. It is sent at most once per day, keeps working after the phone restarts, and is scheduled on-device (no server). It uses the notification permission requested in 4.3; if that permission was declined, no notification is sent and the app does not ask again. On by default, with its own switch in Settings.
- Confetti and haptics can be switched off in Settings.

### 4.9 Settings

- Weight unit: kg or lb. Distance unit: km or mi. On first launch both follow the phone's locale (imperial for United States locales, metric otherwise).
- Default rest time.
- Celebrations on or off.
- Skip-day notification on or off.
- **Export backup:** writes every piece of app data to one versioned JSON file through the system file picker.
- **Import backup:** reads such a file and replaces all current data after a confirmation that states this. Import is all-or-nothing: an invalid or newer-version file changes nothing and shows an error.
- About: app version.

### 4.10 Planned values in routines

Added from the user's first feedback: he wants to set a routine's reps, speed and so on before the workout, so that during the workout he only ticks sets.

- **What a routine holds.** A name and an ordered list of exercises. Each exercise has 1 to 20 sets, and each set can hold a planned value for each of that exercise's columns. Every planned value is optional.
- **Routine editor.** Each exercise is a card with the same table as on the workout screen, without the done checkbox: one row per set, one column per field of that exercise.
  - Fields use the same units, entry formats and keypads as in a workout (section 4.5), and the same auto-calculation, with calculated values in italics.
  - **Add set** appends a row that copies the planned values of the row above. A row can be removed while more than one is left. A new exercise starts with three empty rows.
  - Nothing is stored until **Save**. Leaving with unsaved changes asks first.
  - **Edit columns** on a card opens the same columns dialog as in a workout (section 4.5), so he can choose what to plan (for example add Speed to a run) without starting a workout first. The dialog's own Save changes that exercise's columns everywhere at once: it does not wait for the routine's Save, and leaving the editor without saving does not undo it. The dialog says so. The card's table follows at once and keeps what he has typed. A column change on its own is not an unsaved change of the routine.
- **Starting.** The workout takes a copy of the routine's plan when it starts. Editing or deleting the routine afterwards does not change a workout already in progress.
- **In the workout.** A planned value is shown as its field's greyed placeholder, ahead of the value from last time. A field with no planned value shows the value from last time, as before.
  - Ticking a row fills it from its placeholders (section 4.3), so a planned set is logged with one tap. Any field can still be typed over.
  - Distance, Duration and Speed (or Pace) are taken together. When the routine plans any of them for a set, last time's values are not used for the others in that set. When it plans two of them, the third is calculated.
  - A set added during the workout has no plan and shows the values from last time.
  - A planned value is not a logged value. Rows that are not ticked are discarded on finish as before, and plans never appear in History, graphs or records.
- **Columns and units.** Planned values are stored in SI units and follow the unit settings. When a column is removed from an exercise, its planned values are kept but not shown or used; they come back if the column is added again. That includes a value typed in the editor before its column was removed there: it is saved with the routine.
- **Other ways to make a routine.** Duplicate copies the planned values. **Save as routine** (section 4.6) saves the exercises and set counts with every planned value empty, so that routine keeps following last time's values until he plans something. **Repeat workout** is unchanged.
- **Existing data.** Routines made before this change keep their exercises and set counts and have no planned values. Backup files exported before this change still import; new backup files include planned values.

## 5. Quality bar

- Cold start to a usable Home screen in under 2 seconds on a Pixel 6 class device or emulator.
- Lists and charts stay smooth with 500 finished workouts and 20,000 sets in the database (test with a generated dataset).
- All touch targets are at least 48 dp. The active workout screen is usable one-handed, with the done checkbox on the right edge.
- Text respects the system font size up to 130% without clipped or overlapping content on the active workout screen.
- No crash on rotation lock, process death or permission denial.

## 6. Milestones

Each item is an acceptance criterion the agent can verify by running the app on a headless emulator or by automated tests.

### M0: Skeleton (lead alone)

- [ ] Repo with Gradle build, lint, unit test and emulator test commands documented in `CLAUDE.md`.
- [ ] Room database with the full schema for exercises, columns, workouts, workout exercises, sets and routines, and a migration test harness.
- [ ] Four-tab navigation shell with themed empty screens.
- [ ] One thin path works end to end: start a workout, add a hard-coded exercise, tick one Weight × Reps set, finish, and see the workout in History.
- [ ] A debug APK builds from the command line.

### M1: Workout logging

- [ ] Start, resume, finish and discard a workout as specified in 4.2 and 4.3.
- [ ] Timer is correct after force-stopping and reopening the app mid-workout.
- [ ] Every typed value is still present after force-stopping the app mid-workout.
- [ ] Ongoing notification appears with permission and the app works without it.
- [ ] Add, reorder and remove exercises; add, tick, untick, edit and delete sets.
- [ ] Placeholders from the previous workout appear and are filled in on tick.
- [ ] Rest timer with per-exercise duration, ±15 s, Skip, vibration and background notification.
- [ ] Workout and exercise notes.
- [ ] Built-in exercise library, picker with search, category filter and recents; create, rename, archive and delete exercises under the rules in 4.4.

### M2: Custom columns

- [ ] Edit columns for any exercise: add, remove, reorder, one to five columns, all eight fields.
- [ ] Default columns per exercise type match 4.5.
- [ ] Removing a column keeps its data, and past workouts still show it.
- [ ] Auto-calculation among Distance, Duration, Speed and Pace matches 4.5, covered by unit tests including both running examples.
- [ ] Unit settings convert display values without changing stored values (round-trip unit test).
- [ ] Duration and pace entry accept and reject the right formats.

### M3: Routines and history

- [ ] Create, edit, duplicate and delete routines (name, ordered exercises, set count per exercise).
- [ ] Starting a routine pre-fills its exercises and empty set rows.
- [ ] History list and workout detail as in 4.6.
- [ ] Edit and delete past workouts; Save as routine; Repeat workout.

### M4: Progress

- [ ] Overview charts and exercise list with trend lines.
- [ ] Exercise graph screen with every metric in 4.7 offered only when its data exists, and all five ranges.
- [ ] Metric calculations covered by unit tests, including the one-rep max rules.
- [ ] Graphs update after a past workout is edited or deleted.
- [ ] Performance criteria in section 5 hold with the generated large dataset.

### M5: Fun, settings and backup

- [ ] Personal record detection for every record type, with the "first time" and "one per set" rules, covered by unit tests.
- [ ] Confetti, haptic and PR badges; the celebrations setting disables confetti and haptics.
- [ ] Weekly streak with the week-in-progress rule, covered by unit tests.
- [ ] Summary screen with the comparison line.
- [ ] Skip-day notification: posted at 20:00 with the exact text on a day with no finished workout, not posted on a day with a finished or active workout, at most once per day, still scheduled after a device restart, and not posted when its setting is off (decision logic covered by unit tests, delivery checked on the emulator).
- [ ] All settings in 4.9.
- [ ] Export then import on a fresh install restores identical data (automated test). Invalid and newer-version files are rejected without changes.

### M6: Release

- [ ] Release keystore generated at `~/setlist-release/setlist.jks`, outside the repo, with its passwords in `~/setlist-release/keystore.properties`. Neither is ever committed.
- [ ] Signed release APK builds with one command and installs over a previous version on the emulator with data intact.
- [ ] App icon and name in place.
- [ ] The merged manifest contains no `INTERNET` permission (automated check).
- [ ] `README.md` explains, for a non-developer, how to build the APK and install it on a Pixel by USB and by sending the file to the phone.
- [ ] Full test suite passes on main; `docs/STATUS.md` begins with DONE.

### M7: Planned values in routines

Section 4.10. Built on top of the released version 1.0.

- [ ] Each set of a routine can hold a planned value for each of its exercise's columns. Routines from version 1.0 keep their exercises and set counts through the update (migration test).
- [ ] The routine editor shows a set table per exercise: add a set (copying the row above), remove a set, and type planned values with the formats, units and auto-calculation of a workout. The draft survives rotation and process death.
- [ ] A routine's sheet on Home lists every set with its planned values and has Edit beside Start.
- [ ] Starting a routine shows its planned values as placeholders ahead of last time's values, with the Distance, Duration and Speed rule in 4.10. Ticking a planned set logs it with one tap.
- [ ] A workout in progress keeps its plan when the routine is edited or deleted, and after the app is force-stopped.
- [ ] Duplicate copies planned values; Save as routine leaves them empty; a removed column's planned values are kept and unused.
- [ ] Export then import restores planned values (automated test), and the frozen version 1 backup file still imports.
- [ ] A new signed release installs over version 1.0 on the emulator with routines, finished workouts and a workout in progress intact.
- [ ] Full test suite passes on main; `docs/STATUS.md` begins with DONE.

### M8: Edit columns in the routine editor

Sections 4.5 and 4.10. From the user's second feedback: he wants to choose an exercise's columns while planning a routine, not only during a workout. Built on top of version 1.1.

- [ ] Each exercise card in the routine editor has Edit columns: add, remove and reorder, one to five columns. The card's table follows at once, and the change is stored for that exercise everywhere without the routine's Save.
- [ ] Planned values of a removed column are kept, not shown and not used in calculation, and come back when the column is added again, including values typed in the editor before the column was removed. A column change alone does not make the editor ask about unsaved changes.
- [ ] The draft and an open columns dialog survive rotation and process death. Nothing is clipped at 130% font size.
- [ ] A new signed release installs over version 1.0 and over version 1.1 on the emulator with routines, planned values, finished workouts and a workout in progress intact.
- [ ] Full test suite passes on main; `docs/STATUS.md` begins with DONE.

## 7. Owner-only items

These never block the build and the agent must not wait for them.

- Copy `~/setlist-release/` to a safe place. If the keystore is lost, future updates cannot install over the existing app without export and import.
- Install the APK on the friend's Pixel following the README.
- Have the friend use it for a week and report back. Feedback comes in as "Product change: ..." messages; the PRD is updated first, then issues are created.

## 8. Deferred: do not start or ask about these

Supersets and circuits, warm-up and drop-set markers, plate calculator, body weight and measurement tracking, GPS run tracking, Health Connect integration, Wear OS, home-screen widgets, cloud sync or accounts, CSV export, a mascot or pet, sharing, exercise instructions or images, languages other than English, tablets and landscape.
