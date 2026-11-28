package app.setlist.core

/** The constant names are stored in the database (sets.prType); never rename one. */
enum class RecordType(val label: String) {
    HEAVIEST_WEIGHT("Heaviest weight"),
    BEST_1RM("Best estimated 1RM"),
    MOST_REPS("Most reps"),
    LONGEST_DISTANCE("Longest distance"),
    BEST_SPEED("Best speed"),
    LONGEST_DURATION("Longest duration"),
}

object Records {
    /**
     * The record each completed set holds, for one exercise's whole history.
     * [workouts] is every workout containing the exercise, oldest first, each as its
     * completed sets in order. The result has the same shape; null means no record.
     */
    fun assign(workouts: List<List<SetValues>>): List<List<RecordType?>> {
        val best = HashMap<RecordType, Double>()
        return workouts.mapIndexed { i, sets ->
            sets.map { set ->
                val c = candidates(set)
                val result = if (i == 0) null else firstBroken(c, best)
                absorb(c, best)
                result
            }
        }
    }

    /**
     * The record a newly completed set breaks, given everything completed before it:
     * [earlierWorkouts] oldest first, and [earlierSetsThisWorkout] in order. Null when
     * it breaks none, or when [earlierWorkouts] is empty (first time the exercise is logged).
     */
    fun recordFor(
        earlierWorkouts: List<List<SetValues>>,
        earlierSetsThisWorkout: List<SetValues>,
        set: SetValues,
    ): RecordType? {
        if (earlierWorkouts.isEmpty()) return null
        val best = HashMap<RecordType, Double>()
        for (w in earlierWorkouts) for (s in w) absorb(candidates(s), best)
        for (s in earlierSetsThisWorkout) absorb(candidates(s), best)
        return firstBroken(candidates(set), best)
    }

    /**
     * The best value of each record type over [sets] (completed sets), using the same
     * per-set candidate rules as [assign]. Types no set qualifies for are absent.
     */
    fun bests(sets: List<SetValues>): Map<RecordType, Double> {
        val best = HashMap<RecordType, Double>()
        for (s in sets) absorb(candidates(s), best)
        return best
    }

    private fun firstBroken(c: Map<RecordType, Double>, best: Map<RecordType, Double>): RecordType? =
        RecordType.entries.firstOrNull { t ->
            val v = c[t]
            val b = best[t]
            v != null && b != null && v > b
        }

    private fun absorb(c: Map<RecordType, Double>, best: MutableMap<RecordType, Double>) {
        for ((t, v) in c) {
            val b = best[t]
            if (b == null || v > b) best[t] = v
        }
    }

    /** The positive, finite value this set offers for each record type it qualifies for. */
    private fun candidates(s: SetValues): Map<RecordType, Double> {
        val out = HashMap<RecordType, Double>()
        fun put(t: RecordType, v: Double?) {
            if (v != null && v.isFinite() && v > 0.0) out[t] = v
        }
        val w = s.weightKg
        val r = s.reps
        val d = s.distanceM
        val t = s.durationS
        if (w != null && r != null && r >= 1) {
            put(RecordType.HEAVIEST_WEIGHT, w)
            if (r <= 12) put(RecordType.BEST_1RM, if (r == 1) w else w * (1 + r / 30.0))
        }
        if (r != null && w == null) put(RecordType.MOST_REPS, r.toDouble())
        put(RecordType.LONGEST_DISTANCE, d)
        val sp = s.speedMps
        val speed = when {
            sp != null && sp > 0.0 -> sp
            d != null && t != null && t > 0.0 -> d / t
            else -> null
        }
        put(RecordType.BEST_SPEED, speed)
        if (t != null && d == null && w == null && r == null) put(RecordType.LONGEST_DURATION, t)
        return out
    }
}
