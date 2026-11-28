package app.setlist.core

/**
 * The rest after a ticked set that applies to an exercise, in seconds; 0 means Off (PRD 4.3).
 * The exercise's own setting wins (0 is Off); an exercise with neither Weight nor Reps
 * defaults to Off; otherwise the default from Settings applies.
 */
fun effectiveRestSeconds(ownSeconds: Int?, columns: Collection<FieldType>, defaultSeconds: Int): Int = when {
    ownSeconds != null -> ownSeconds.coerceAtLeast(0)
    FieldType.WEIGHT !in columns && FieldType.REPS !in columns -> 0
    else -> defaultSeconds.coerceAtLeast(0)
}

/**
 * A running rest countdown, derived from a stored end time so it is right after a restart.
 *
 * @param totalSeconds length the progress indicator is measured against.
 */
data class RestCountdown(val endsAtMillis: Long, val totalSeconds: Int) {
    fun remainingMillis(nowMillis: Long): Long = (endsAtMillis - nowMillis).coerceAtLeast(0)

    /** Whole seconds left, rounded up, so a fresh 90 s rest reads 1:30. */
    fun remainingSeconds(nowMillis: Long): Long = (remainingMillis(nowMillis) + 999) / 1000

    fun isOver(nowMillis: Long): Boolean = nowMillis >= endsAtMillis

    /** Fraction of the rest still to go, 1 at the start and 0 at the end. */
    fun progress(nowMillis: Long): Float =
        (remainingMillis(nowMillis) / (totalSeconds * 1000f)).coerceIn(0f, 1f)

    /**
     * The countdown moved by [deltaSeconds] (−15 or +15), or null when that leaves nothing
     * to wait for. The remaining time never exceeds [MAX_SECONDS].
     */
    fun adjusted(deltaSeconds: Int, nowMillis: Long): RestCountdown? {
        val remaining = (endsAtMillis - nowMillis) + deltaSeconds * 1000L
        if (remaining <= 0) return null
        val capped = remaining.coerceAtMost(MAX_SECONDS * 1000L)
        val seconds = ((capped + 999) / 1000).toInt()
        return RestCountdown(nowMillis + capped, maxOf(totalSeconds + deltaSeconds, seconds, 1))
    }

    companion object {
        const val STEP_SECONDS = 15
        const val MAX_SECONDS = 60 * 60 - 1
        const val DEFAULT_TOTAL_SECONDS = 90

        fun start(seconds: Int, nowMillis: Long): RestCountdown {
            val s = seconds.coerceIn(1, MAX_SECONDS)
            return RestCountdown(nowMillis + s * 1000L, s)
        }
    }
}
