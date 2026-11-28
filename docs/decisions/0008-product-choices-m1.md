# 0008: Product choices made during M1 and its parallel work

Date: 2026-11-28

Choices the PRD leaves open, picked to fit PRD section 1.

- **Placeholders** come from the most recent finished workout that contains the exercise, by start time. If that workout had the exercise on more than one card, the first card is used. Rows are matched by order: the second row of today's card shows the second set of that card.
- **Ticking a set that is already ticked** changes nothing. Tick-fill never applies to a finished workout.
- **Exercise names** are unique ignoring case for accented letters too, not only A to Z.
- **An exercise is "used"** as soon as it is in any workout, including the one in progress. Such an exercise cannot be deleted, only archived.
- **Auto-calculated values cannot be cleared by hand** while both inputs are typed: clearing one recalculates it at once. To remove it, clear an input.
- **Zero distance with a positive duration** gives a calculated speed of 0; a zero duration or zero speed gives no calculation.
- **The summary comparison table** (16 weights from a house cat to a humpback whale, 12 distances from a blue whale to the Channel Tunnel) is in `core/.../Comparison.kt`. Counts are rounded to the nearest half below 5 and to whole numbers from 5 up.
- **Personal record priority** when one set breaks several: heaviest weight, best estimated one-rep max, most reps, longest distance, best speed, longest duration. A record needs an earlier value to beat, so the first time a kind of value is logged is never a record.
