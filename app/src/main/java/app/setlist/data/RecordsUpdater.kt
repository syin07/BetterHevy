package app.setlist.data

import app.setlist.core.Records
import app.setlist.core.SetValues
import app.setlist.data.db.RecordSetRow
import app.setlist.data.db.SetlistDatabase

/**
 * Keeps `sets.prType` equal to what [Records.assign] gives for an exercise's whole
 * history (PRD 4.8). Call [recompute] inside the caller's transaction.
 */
internal class RecordsUpdater(db: SetlistDatabase) {
    private val dao = db.workoutDao()

    /** Rewrites only the rows whose stored record differs from the computed one. */
    suspend fun recompute(exerciseId: Long) {
        val rows = dao.getCompletedSetsOfExercise(exerciseId)
        if (rows.isEmpty()) return
        // Workouts: finished ones by start time then id, the active one last. Within a
        // workout: by completion time, then card position (the same exercise on several
        // cards), then set position. Moving cards therefore can change records.
        val byWorkout = rows.groupBy { it.workoutId }.values.sortedWith(
            compareBy<List<RecordSetRow>> { it[0].finishedAt == null }
                .thenBy { it[0].startedAt }
                .thenBy { it[0].workoutId },
        ).map { list ->
            list.sortedWith(
                compareBy<RecordSetRow> { it.completedAt == null }
                    .thenBy { it.completedAt ?: 0L }
                    .thenBy { it.cardPosition }
                    .thenBy { it.setPosition }
                    .thenBy { it.id },
            )
        }
        val assigned = Records.assign(
            byWorkout.map { list ->
                list.map { SetValues(it.weightKg, it.reps, it.distanceM, it.durationS, it.speedMps) }
            },
        )
        byWorkout.forEachIndexed { i, list ->
            list.forEachIndexed { j, row ->
                val want = assigned[i][j]?.name
                if (row.prType != want) dao.setPrType(row.id, want)
            }
        }
    }
}
