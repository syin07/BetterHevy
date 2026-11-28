# 0015: Record badges and celebrations on the workout screen

## Context

PRD 4.8 asks for a confetti burst, a haptic tick and a badge naming the record when a ticked set beats the all-time best, at most once per set, never the first time an exercise is logged, with a Settings switch for confetti and haptics, and without adding a tap.

## Decision

- The data layer alone decides what is a record (`RecordsUpdater`, decision 0008). The screen never works one out.
- The badge ("PR · Heaviest weight") is shown under the row's cells for any done set with a stored record, whatever the Celebrations switch says. It follows the stored value: it goes when the set is unticked or no longer holds the record.
- A celebration belongs to a tick. When the user ticks an open set, the view model notes the tick; when the snapshot that includes that write arrives and the set is done and holds a record, it sends one event. Nothing is derived from comparing snapshots, so reopening the screen, recreation, an untick, an edit or another set's tick never celebrate. A double tap celebrates once. Unticking and ticking again is a new tick and may celebrate again.
- The Celebrations setting is read at the moment of the tick. Off means no confetti and no haptic.
- Records are counted in tick order (as in History): a heavier set ticked later gets its own badge and the earlier set keeps the one it earned.
- Confetti: 32 pieces in theme colours from the checkbox side, about one second, drawn with Compose inside the row's bounds, not intercepting touches, skipped when the system's animations are off (the haptic stays). An event that arrives while the screen is not in front is dropped.
- Haptic: one `CONFIRM` tick through the view (`VIRTUAL_KEY` below Android 11); it respects the system's touch-feedback setting.
- The rest timer starts first; the celebration can never delay or skip it.

## Alternatives rejected

- Deciding from snapshot differences in the UI: it would celebrate on reopen and when a record moves.
- An extra database read inside the tick's write to learn the record: it would sit in the write queue on every tick; the snapshot that the screen reads anyway already has the answer.
- A confetti library: a new dependency for thirty rectangles.
