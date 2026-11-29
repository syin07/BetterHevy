# 0017: Planned values on screen: the routine editor, the routine's sheet and the workout placeholders

## Context

Decision 0016 settled how planned values are stored. PRD 4.10, 4.2 and 4.3 say what the screens do with them but leave details open: how a set row is removed in the editor, what an unplanned value looks like on the sheet, what happens to the sheet when Edit is tapped, and how the plan and last time's values combine in a workout row. These are the choices made while building SAN-195, SAN-196 and SAN-197.

## Decision

Workout rows (SAN-195):

- A row's greyed placeholder comes from one pure function, `Placeholders.merge` in `core`, used both for what the row shows and for what a tick fills in, so the two cannot disagree.
- The row's plan is first restricted to the exercise's current columns. Weight, reps, incline and RPE take the planned value, else last time's. Distance, duration and speed come together: all from the plan when it has any of them, otherwise all from last time.
- A row without a plan behaves exactly as in 1.0.
- A calculated placeholder (the third of distance, duration and speed) is derived again when the row is ticked, as in 1.0. If he typed one of the three himself, the logged third follows what he typed, not the greyed number.
- The plan stays on a ticked row after the workout is finished. Nothing reads it there.

Routine editor (SAN-196):

- The cells are the workout screen's `SetFieldInput`, fed from the editor's draft through an edit counter in place of the write queue's sequence numbers. Formats, keypads and rejected entries are therefore the same by construction.
- A set is removed with a × button where the workout row has its checkbox: visible and under the thumb. It is disabled on an exercise's last row. Add set copies the row above and stops at 20.
- Rows and exercises have their own keys in the draft, saved with it, so typed text never moves to another row.
- The draft keeps each stored set's id and gives it back on Save; that is what keeps the planned values of removed columns (decision 0016).
- The draft holds every stored value, but the editor calculates and shows only what the columns show (`AutoCalc.restrictTo`, `withHidden`), so what is on screen is what Save stores.
- When an exercise's columns change elsewhere while the editor is open, the editor follows on resume. That is not an unsaved change. A column that comes back is filled from the stored routine where the draft has nothing for it.
- Save first takes the focus away from the cell being typed in, so a half-typed entry is settled before the draft is read. While a save is running the cells and buttons are disabled.
- If the saved draft cannot be read after the app was killed, the editor opens the stored routine (or an empty new one) instead of failing.
- The exercise cards use the workout screen's 8 dp side padding, so five columns fit at 130% font size on the widths the workout screen was measured at.

Routine's sheet on Home (SAN-197):

- One block per exercise: the name, a header row with the column names and units, and a read-only row per set. A value that is not planned shows as an en dash in the muted colour, never as 0. A calculated value is in italics. Each row reads to a screen reader as "Set 1: Weight 60 kg, Reps 8" or "Set 3: nothing planned".
- Edit and Start are pinned under the scrolling list, Edit on the left (tonal), Start on the right (filled). Edit stays enabled while a workout is in progress; Start does not.
- Tapping Edit takes the sheet off the screen at once and opens the editor. The sheet's routine is remembered, and the sheet is shown again when Home comes back, after Save or Cancel, with the saved values.
- The sheet is shown once the unit settings are loaded, so it never shows a number in the wrong unit.

Version name: releases from this milestone are `1.1.<version code>`.

## Alternatives rejected

- **Swipe to remove a set in the editor, as on the workout screen:** hidden, and easy to trigger while scrolling a long routine with one hand. The workout row needs its right edge for the checkbox; the editor row does not.
- **Animating the sheet away before opening the editor:** tried first. Back or a rotation during the animation could still open the editor or leave an invisible sheet in front of Home. A plain flag has no such states.
- **Showing a planned value as the cell's value in the workout:** it would count as typed (decision 0016).
- **Mixing a planned distance with last time's duration and speed:** the three would not belong to the same run, and the calculated one would be wrong. PRD 4.10 takes them together.
- **Separate text fields for the editor:** a second implementation of the entry formats to keep in step with the workout screen.
