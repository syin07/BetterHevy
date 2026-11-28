# 0006: Product choices made during M0

Date: 2026-11-28

Choices the PRD leaves open, picked to fit PRD section 1.

- **Exercise cards with no ticked set are removed when a workout finishes.** The PRD says unticked rows are discarded; a card left with zero rows would be an empty entry in History and in graphs. The finish dialog's count is still the number of rows.
- **Built-in library: 65 exercises** ("about 60" in the PRD), listed in `core/.../BuiltInExercises.kt`. It is inserted once on first start. After that it is the user's: renamed, archived or deleted built-ins are never re-created.
- **Design references: none from Mobbin.** The Mobbin connector is installed but requires a paid plan, and the build must be free (PRD 2.5). Screens follow the PRD and standard Material 3 patterns. See `docs/design-references.md`.
- **Reopening the app with a workout in progress lands on Home**, with the Resume workout button and the bar above the tabs, rather than jumping straight into the workout.
- **Duration entry in M0** uses the text keyboard so a colon can be typed. M2 replaces this with digit-only entry on the numeric keypad.
