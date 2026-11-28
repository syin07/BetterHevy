package app.setlist.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.Clock
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.data.RoutineRepository
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.WorkoutDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the workout detail screen shows. */
sealed interface DetailState {
    data object Loading : DetailState

    /** The workout does not exist (any more): the screen closes. */
    data object Gone : DetailState

    /** @param version how many queued writes [detail] is known to include (see WriteQueue). */
    data class Ready(val detail: WorkoutDetail, val version: Long) : DetailState
}

/** Outcome of asking to change a workout's start and end. */
enum class TimesResult(val message: String?) {
    Saved(null),
    EndNotAfterStart("The end must be after the start."),
    InFuture("A workout cannot end in the future."),
}

/**
 * One finished workout, editable in place. Every edit is posted to the [WriteQueue] at
 * once (PRD 2.3), so leaving the screen or killing the app mid-edit loses nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutDetailViewModel(
    private val workoutId: Long,
    private val workouts: WorkoutRepository,
    private val routines: RoutineRepository,
    settings: SettingsRepository,
    private val writes: WriteQueue,
    private val clock: Clock,
) : ViewModel() {

    val state: StateFlow<DetailState> =
        writes.versioned(workouts.workoutTablesChanged) { workouts.getWorkout(workoutId) }
            .map { (version, detail) ->
                if (detail == null) DetailState.Gone else DetailState.Ready(detail, version)
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState.Loading)

    /** Null until loaded. */
    val units: StateFlow<UnitPrefs?> = settings.unitPrefs
        .map<UnitPrefs, UnitPrefs?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True while a workout is in progress: Repeat workout is then unavailable. */
    val workoutActive: StateFlow<Boolean> = workouts.activeWorkout
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var repeatPending = false

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        writes.post { workouts.renameWorkout(workoutId, trimmed) }
    }

    /** Saves new start and end times. [onResult] is called on the main thread. */
    fun saveTimes(startedAt: Long, finishedAt: Long, onResult: (TimesResult) -> Unit) {
        if (finishedAt <= startedAt) {
            onResult(TimesResult.EndNotAfterStart)
            return
        }
        if (finishedAt > clock.nowMillis()) {
            onResult(TimesResult.InFuture)
            return
        }
        writes.post(
            write = { workouts.setWorkoutTimes(workoutId, startedAt, finishedAt) },
            then = { ok -> onResult(if (ok) TimesResult.Saved else TimesResult.EndNotAfterStart) },
        )
    }

    fun setWorkoutNote(note: String) {
        writes.post { workouts.setWorkoutNote(workoutId, note) }
    }

    fun setExerciseNote(workoutExerciseId: Long, note: String) {
        writes.post { workouts.setExerciseNote(workoutExerciseId, note) }
    }

    /**
     * Writes one typed value and returns the write's sequence number. A set that is not
     * done (one added to this workout and still empty) is marked done by its first value,
     * since every set of a finished workout counts.
     */
    fun setField(setId: Long, field: FieldType, value: Double?, done: Boolean): Long =
        writes.post {
            workouts.setField(setId, field, value)
            if (!done && value != null) workouts.setDone(setId, true)
        }

    fun deleteSet(setId: Long) {
        writes.post { workouts.deleteSet(setId) }
    }

    /** Adds a set and marks it done in the same write (an empty row cannot be marked, see the repository). */
    fun addSet(workoutExerciseId: Long) {
        writes.post {
            val id = workouts.addSet(workoutExerciseId)
            workouts.setDone(id, true)
        }
    }

    fun removeExercise(workoutExerciseId: Long) {
        writes.post { workouts.removeExercise(workoutExerciseId) }
    }

    /** The screen closes itself when the workout is gone ([DetailState.Gone]). */
    fun deleteWorkout() {
        writes.post { workouts.deleteWorkout(workoutId) }
    }

    /** Saves the workout's exercises as a routine; [onResult] gets the new id or null (no exercises). */
    fun saveAsRoutine(name: String, onResult: (Long?) -> Unit) {
        writes.post(
            write = { routines.createFromWorkout(workoutId, name.trim()) },
            then = onResult,
        )
    }

    /** Starts a new workout like this one, then calls [onStarted]. A second call before it is done does nothing. */
    fun repeat(onStarted: () -> Unit) {
        if (repeatPending) return
        repeatPending = true
        writes.post(
            write = {
                try {
                    workouts.repeatWorkout(workoutId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Reported to the user; null lets `then` reset the pending flag.
                    writes.report(e)
                    null
                }
            },
            then = { id ->
                repeatPending = false
                if (id != null) onStarted()
            },
        )
    }
}

/** Totals shown under the detail header. Null means "no set has it, show nothing". */
data class WorkoutTotals(
    val sets: Int,
    val volumeKg: Double?,
    val distanceM: Double?,
    val durationS: Double?,
) {
    companion object {
        /**
         * Volume counts sets with weight and reps; distance and time count only for
         * exercises that show a Distance or Duration column, so a value derived behind
         * the scenes (a calculated duration of a Speed exercise) is not added twice.
         */
        fun of(detail: WorkoutDetail): WorkoutTotals {
            var sets = 0
            var volume: Double? = null
            var distance: Double? = null
            var duration: Double? = null
            for (card in detail.exercises) {
                for (set in card.sets) {
                    sets++
                    val w = set.values.weightKg
                    val r = set.values.reps
                    if (w != null && r != null) volume = (volume ?: 0.0) + w * r
                    if (FieldType.DISTANCE in card.columns) {
                        set.values.distanceM?.let { distance = (distance ?: 0.0) + it }
                    }
                    if (FieldType.DURATION in card.columns) {
                        set.values.durationS?.let { duration = (duration ?: 0.0) + it }
                    }
                }
            }
            return WorkoutTotals(sets, volume, distance, duration)
        }
    }
}
