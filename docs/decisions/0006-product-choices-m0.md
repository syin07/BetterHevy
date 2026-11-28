# 0006: Product choices made during M0

Date: 2026-11-28

Choices the PRD leaves open, picked to fit PRD section 1.

- **Exercise cards with no ticked set are removed when a workout finishes.** The PRD says unticked rows are discarded; a card left with zero rows would be an empty entry in History and in graphs. The finish dialog's count is still the number of rows.
- **Built-in library: 65 exercises** ("about 60" in the PRD), listed in `core/.../BuiltInExercises.kt`. It is inserted once on first start. After that it is the user's: renamed, archived or deleted built-ins are never re-created.
- **Design references: none from Mobbin.** The Mobbin connector is installed but requires a paid plan, and the build must be free (PRD 2.5). Screens follow the PRD and standard Material 3 patterns. See `docs/design-references.md`.
- **Reopening the app with a workout in progress lands on Home**, with the Resume workout button and the bar above the tabs, rather than jumping straight into the workout.
- **Duration and pace entry** use the numeric keypad with digits only: `130` is 1:30 and `13000` is 1:30:00. Typing a colon also works where the keyboard has one.
- **Accepted pace range: 0:30 to 600:00 per km** (0:48 to 965:36 per mile). Outside it a pace could not be shown and typed again in both unit systems.
- **Limits on typed values:** weight up to 9999.99 kg, distance up to 9999.99 mi, speed up to 999.9 mph, reps up to 9999, incline 0 to 100.
- **Distance always shows two decimals and speed one** (`1.00 km`, `12.0 km/h`), as in the PRD's examples.
