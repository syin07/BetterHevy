# 0018: Edit columns in the routine editor

## Context

After version 1.1 the user asked to choose an exercise's columns while planning a routine. Until then Edit columns was only in the exercise card's menu during a workout (PRD 4.5), so planning a run by speed when the exercise had no Speed column meant starting a workout first. PRD 4.5 and 4.10 now say the routine editor has Edit columns too (milestone M8, SAN-199). Two things pull against each other there: an exercise's columns belong to the exercise everywhere (PRD 4.5), while the routine editor stores nothing until Save (PRD 4.10).

## Decision

- **Where.** Each exercise card in the routine editor has an **Edit columns** button on its bottom row, beside Add set. It is visible without opening a menu, and the card's header keeps its three buttons (move up, move down, remove).
- **What it opens.** The workout screen's columns dialog (`EditColumnsDialog` with the shared `ColumnsEditor`): add, remove, reorder, one to five columns.
- **When it applies.** The dialog's own Save stores the columns at once through the write queue (`ExerciseRepository.setColumns`), for that exercise everywhere, exactly as in a workout. It does not wait for the routine's Save, and leaving the editor without saving does not undo it. In the routine editor the dialog carries one sentence that says so, above the list and outside its scrolling area.
- **The draft follows.** After the write the editor refreshes its draft from the stored exercise, with the code that already followed a column change made elsewhere (decision 0017): every card of that exercise changes, typed values stay, calculation uses only what is shown, and a column that comes back shows what the draft or the stored routine holds for it.
- **Not an unsaved change.** A column change is already stored, so on its own it never makes the editor ask before leaving. Unsaved typed values still do, also when their column is hidden now.
- **Hidden values are saved.** A value typed in the editor and then hidden by removing its column is saved with the routine and comes back with the column. `RoutineRepository` stores, for a field the columns do not show, the value the saved entry carries, and the stored row's value when the entry has none. Before this the entry's hidden values were dropped at Save, which could not be reached from the editor often enough to matter; with Edit columns one tap away it can.
- **One thing at a time.** Between the dialog's Save and the draft having followed, the routine's Save and every Edit columns button are disabled (typing is not). A routine saved in that gap would be written with the new columns from a draft that does not yet hold what the stored routine has for a column that came back, and would store empty over it. The gap is short, but the column write also recomputes the exercise's records, so it is not nothing. The view model keeps a count of column writes and draft refreshes in flight (`EditorState.Ready.columnsPending`); the refresh on opening and on every resume counts too, so a draft restored after the app was killed cannot be saved before it is in step. The count is not kept in the saved state.
- **Refreshes run one at a time.** The whole read-and-apply of a refresh is under a lock, so a refresh that read the columns before a column write committed always applies before the refresh that follows the write, never after it.
- **A tap that can be ignored.** While a refresh is in flight (a few database reads after a rotation or a return to the app), the dialog's Save closes the dialog without storing its choice. It is too short to hit by hand; the choice has to be made again.
- **A cleared value is not remembered as cleared.** If he empties a cell and then removes that cell's column, the routine still holds the old value for it, and it shows again if the column is added back. Remembering "cleared" for a column that is no longer there would need a second mark per value in the draft, the saved state and the save call, for a case that takes three deliberate steps to reach and loses nothing.
- **Focus.** Opening the dialog first takes the focus away from the cell being typed in, as Save does, so a half-typed entry is settled before the columns change.
- **No schema or backup change.** The columns are the exercise's existing columns. Version name: releases from this milestone are `1.2.<version code>`.

## Alternatives rejected

- **Holding the column change in the draft until the routine's Save:** an exercise's columns are not part of a routine. The same exercise can be on two cards, in other routines and in a workout in progress; a pending change would have to be shown in some places and not in others, and discarded with the draft. Applying at once is what the workout screen already does and what PRD 4.5 says.
- **Per-routine columns:** a different product. PRD 4.5 gives an exercise one set of columns everywhere.
- **A three-dots menu on the card, as on the workout screen:** a menu would hold one or two entries and hide the one thing this change is about. A visible button needs no discovery, and the editor card's bottom row has room for it.
- **A fourth icon button in the card's header:** leaves too little room for a long exercise name at 130% font size, and an icon for "columns" is not self-explanatory.
