# 0005: How typed values reach the database

Date: 2026-11-28 (revised the same day after the M0 review)

## Context

PRD 2.3 requires every typed value to be written immediately. Writing on each keystroke creates two hazards: writes landing out of order ("6" after "60"), and a stale read of an earlier write overwriting what the user has typed since.

## Decision

- `WriteQueue` (in `AppContainer`) runs all user-initiated writes one at a time, in order, on a scope that outlives screens. View models call `writes.post { repository.something() }`, or `writes.run { }` when they need the result. They do not run writes on `viewModelScope`. This includes starting and finishing a workout and the first-start seeding of the exercise library.
- Every queued write has a sequence number. `WriteQueue.completed` is how many have finished. `WriteQueue.versioned(changes) { read() }` produces snapshots tagged with the number of writes they are known to include.
- `SetFieldInput` is the one composable for a set cell. `onValueChange` returns the sequence number of the write it queued, and the cell is given the `version` of the snapshot its value came from. While the snapshot is older than the cell's newest write, the cell ignores it. From then on the stored value wins: if it differs from the text, something else changed it (tick-fill, auto-calculation, a unit change) and the text follows.
- `WorkoutRepository.setField` updates a single column, so edits to different fields of one row never overwrite each other.
- Text that does not parse yet (for example `5:` in a duration) is not written; the last valid value stays stored.
- A write that fails is emitted on `WriteQueue.failures` and shown as a snackbar by `SetlistRoot`.
- `FieldCodec` in `:core` is the only place display units are applied.

## Alternatives rejected

- **Debounced saves, or saving on focus loss or on tick.** Fewer writes, but a kill inside the window loses data.
- **Remembering the values a cell has sent and treating a matching read as an echo** (the first M0 version). It cannot tell a late echo from a real change to a value that was typed earlier, and it goes stale when the database merges two reads into one. The review of M0 found both; `SetFieldSyncTest` covers them.
