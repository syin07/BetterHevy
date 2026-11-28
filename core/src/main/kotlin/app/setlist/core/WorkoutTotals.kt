package app.setlist.core

/** One set as the totals see it. [showsDistance] is true when its exercise has a Distance column. */
data class TotalsSet(val done: Boolean, val values: SetValues, val showsDistance: Boolean)

data class WorkoutTotals(val setsCompleted: Int, val volumeKg: Double, val distanceM: Double) {
    companion object {
        /**
         * Sets completed; volume = weight times reps over completed sets that have both;
         * distance = distance over completed sets of exercises that show a Distance column.
         */
        fun of(sets: List<TotalsSet>): WorkoutTotals {
            var count = 0
            var volume = 0.0
            var distance = 0.0
            for (s in sets) {
                if (!s.done) continue
                count++
                val w = s.values.weightKg
                val r = s.values.reps
                if (w != null && r != null && w.isFinite()) volume += w * r
                val d = s.values.distanceM
                if (s.showsDistance && d != null && d.isFinite()) distance += d
            }
            return WorkoutTotals(count, volume, distance)
        }
    }
}
