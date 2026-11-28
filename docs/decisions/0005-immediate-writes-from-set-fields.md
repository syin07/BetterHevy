# 0005: How typed values reach the database

Date: 2026-11-28 (revised the same day after the M0 review)

## Context

PRD 2.3 requires every typed value to be written immediately. Writing on each keystroke creates two hazards: writes landing out of order ("6" after "60"), and a stale read of an earlier write overwriting what the user has typed since.

## Decision

- `WriteQueue` (in `AppContainer`) runs all user-initiated writes one at a time, in order, on a scope that outlives screens. View models call `writes.post { repository.something() }`, or `writes.run { }` when they need the result. They do not run writes on `viewModelScope`. This includes starting and finishing a workout and the first-start seeding of the exercise library.
- Every queued write has a sequence number. `WriteQueue.completed` is how many have finished. `WriteQueue.versioned(changes) { read() }` produces snapshots tagged with the number of writes they are known to include.
- `SetFieldInput` is the one composable for a set cell. `onValueChange` returns the sequence number of the write it queued, and the cell is given the `version` of the snapshot its value came from. While the snapshot is older than the cell's newest write, the cell ignores it. From then on the stored value wins: if it differs from the text, something else changed it (tick-fill, auto-calculation, a unit change) and the text follows.
- `WorkoutRepository.setField` runs in one transaction. An edit to weight, reps, incline or RPE updates that one column. An edit to distance, duration, speed or pace goes through `AutoCalc` and rewrites the row's three linked quantities and its `autoMask` together. Because every write is serialised by the queue, edits to different fields of one row never overwrite each other.
- Text that does not parse yet (for example `5:` in a duration) is not written. If the field is left while its text is not a valid entry, the whole edit is dropped: the value the field had when it got focus is shown and written back. This stops a valid first keystroke of an abandoned entry from replacing the old value. The old value is written back only if this field wrote during that focus and its last write is still what is stored; if something else has written the cell since, that value stands. Known limit: snapshot versions count writes across the whole queue, not per cell, so in two narrow cases the old value can still replace an outside write (the outside write is posted in the same instant the field loses focus with its own write still pending, or the outside write stores exactly what the field last wrote). Outside writes come from tick-fill (empty cells only) and from auto-calculation (cells that are empty or already calculated), which makes both cases hard to reach; per-cell write sequence numbers would close them if they ever matter.
- If the value was calculated when the edit began, an abandoned edit (under the same restore conditions as above) clears the cell instead of writing the old number back, so the calculation fills it again and it stays a calculated value; if an input was cleared meanwhile, the cell is left empty. A value this field has just typed and whose write is still on its way counts as typed, whatever the last snapshot says.
- Known limit: a typed cell that he clears (which recalculates it) and then abandons with invalid text keeps the calculated value; the earlier typed value is not brought back.
- Durations and paces are typed on the numeric keypad as digits (`130` is 1:30). A colon is accepted too.
- Snapshots are re-read when Room reports a table change and whenever a queued write finishes, so a write that fails or changes nothing still produces the snapshot its field is waiting for, and the field falls back to what is stored.
- A write that fails is delivered on `WriteQueue.failures` (kept until a screen collects it, delivered once) and shown as a snackbar by `SetlistRoot`.
- Callbacks after a write (`writes.post(write, then)`) run on the main thread without holding up the queue.
- `FieldCodec` in `:core` is the only place display units are applied.

## Alternatives rejected

- **Debounced saves, or saving on focus loss or on tick.** Fewer writes, but a kill inside the window loses data.
- **Remembering the values a cell has sent and treating a matching read as an echo** (the first M0 version). It cannot tell a late echo from a real change to a value that was typed earlier, and it goes stale when the database merges two reads into one. The review of M0 found both; `SetFieldSyncTest` covers them.
