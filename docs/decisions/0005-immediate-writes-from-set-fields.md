# 0005: How typed values reach the database

Date: 2026-11-28

## Context

PRD 2.3 requires every typed value to be written immediately. Writing on each keystroke creates two hazards: writes landing out of order ("6" after "60"), and the database's echo of an earlier write overwriting what the user has typed since.

## Decision

- `WriteQueue` (in `AppContainer`) runs all user-initiated writes one at a time, in order, on a scope that outlives screens. View models call `writes.post { repository.something() }`. They do not launch writes on `viewModelScope`.
- `WorkoutRepository.setField` updates a single column, so edits to different fields of one row never overwrite each other.
- `SetFieldInput` is the one composable for a set cell. The text being typed is the source of truth; a stored value replaces it only when it is an outside change (tick-fill, auto-calculation, unit change), not an echo of the field's own writes.
- Text that does not parse yet (for example `5:` in a duration) is not written; the last valid value stays stored.
- `FieldCodec` in `:core` is the only place display units are applied.

## Alternatives rejected

- **Debounced saves.** Fewer writes, but a kill inside the debounce window loses data.
- **Saving on focus loss or on tick.** Same problem, larger window.
