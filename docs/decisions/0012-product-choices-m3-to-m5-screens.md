# 0012: Product choices in the History, Progress and Settings screens

## Context

The PRD leaves details of these screens open. Each choice below was made while building or reviewing them, and is covered by tests unless noted.

## Decision

History (PRD 4.6):

- Every edit in a past workout's detail is saved at once, like the workout screen, through the same write queue. There is no separate edit mode and no Save button.
- A finished workout never keeps a set that is not done and has no values. "Add set" in the detail creates such a row; it becomes done with its first typed value, and empty rows are removed when the detail is opened, when it is left, and before Save as routine and Repeat workout.
- Deleting the last set of an exercise asks to remove the exercise from the workout instead of leaving an empty card.
- The detail shows the exercise's current columns, then every other field that holds a value in that workout (PRD 4.5). Speed and Pace are one stored quantity: a stored speed with neither column current is shown as Speed.
- Editing the start or end time keeps the seconds of whichever part was not changed. An end at or before the start, or in the future, is refused.
- Totals: sets are completed sets; volume is weight times reps over sets that have both; distance and time count only for exercises that show a Distance or Duration column.
- Repeat workout is disabled while a workout is in progress.

Progress (PRD 4.7):

- Ranges are counted in days back from today: 1M = 30, 3M = 90, 6M = 180, 1Y = 365.
- A range holding exactly one workout shows its value and date with "Only one workout in this range."; an empty range says so. The PRD sentence "Log this exercise again to see a trend." is for an exercise with fewer than two workouts in total.
- A tap on the line chart selects the point nearest horizontally.
- Speed metrics and records read as pace when the exercise has a Pace column and no Speed column.

Settings and backup (PRD 4.9):

- An import is refused while a workout is in progress, checked inside the same queued write as the import; a pending "Replace all data?" confirmation is dropped when a workout starts.
- Three settings describe the phone, not the user's data, and never travel in a backup: the skip-day "last posted" and "last evaluated" dates and the "notification permission asked" flag (`DEVICE_LOCAL_KEYS`). Export leaves them out; import ignores them in a file and keeps the phone's own values. The backup format stays version 1.
- The picked file is read into memory before the import is queued (limit 32 MB), so a slow document provider cannot hold up other writes.
- The default rest time is set in 15-second steps from 0:15 to 10:00.

## Alternatives rejected

- An explicit edit mode for past workouts: more taps, and a second code path beside the one that is already tested for the workout screen.
- Recomputing personal records on import: an import must restore exactly what was exported (decision 0009); records are recomputed the next time a set of that exercise is edited or ticked.
- Carrying the "notification permission asked" flag to a new phone: the app would never ask there.
