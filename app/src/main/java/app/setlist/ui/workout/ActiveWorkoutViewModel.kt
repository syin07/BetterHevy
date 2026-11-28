package app.setlist.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.data.ExerciseRepository
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.FinishResult
import app.setlist.data.model.WorkoutDetail
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the active workout screen shows. */
sealed interface ActiveWorkoutState {
    data object Loading : ActiveWorkoutState

    /** No workout is active (it was finished or discarded): the screen closes. */
    data object None : ActiveWorkoutState

    /**
     * @param version how many queued writes [detail] is known to include. Set fields
     *   use it to ignore snapshots older than their own latest edit.
     * @param units the user's display units; changing them re-renders without touching stored values.
     */
    data class Active(val detail: WorkoutDetail, val version: Long, val units: UnitPrefs) : ActiveWorkoutState
}

/** What the Finish button leads to. */
sealed interface FinishPrompt {
    /** Ask for confirmation; [discardedSets] unticked rows will be dropped. */
    data class Confirm(val discardedSets: Int) : FinishPrompt

    /** Nothing is ticked: the workout cannot be finished. */
    data object NothingToFinish : FinishPrompt
}

/**
 * Every edit is posted to the [WriteQueue] at once, so it is on disk within
 * milliseconds and survives the screen or the process going away (PRD 2.3).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveWorkoutViewModel(
    private val workouts: WorkoutRepository,
    private val writes: WriteQueue,
    private val exercises: ExerciseRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<ActiveWorkoutState> = workouts.activeWorkout
        .map { it?.id }
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(ActiveWorkoutState.None)
            } else {
                // Units are a read-only input: combined here so a change re-renders the cards.
                // The exercises' columns are part of the snapshot (the tables are watched).
                combine(
                    writes.versioned(workouts.workoutTablesChanged) { workouts.getWorkout(id) },
                    settings.unitPrefs,
                ) { (version, detail), units ->
                    if (detail == null) ActiveWorkoutState.None else ActiveWorkoutState.Active(detail, version, units)
                }
                    .distinctUntilChanged()
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveWorkoutState.Loading)

    private val _finishPrompt = MutableStateFlow<FinishPrompt?>(null)
    val finishPrompt: StateFlow<FinishPrompt?> = _finishPrompt.asStateFlow()

    private fun activeWorkoutId(): Long? = (state.value as? ActiveWorkoutState.Active)?.detail?.workout?.id

    fun addSet(workoutExerciseId: Long) {
        writes.post { workouts.addSet(workoutExerciseId) }
    }

    /** Writes one typed value. Returns the write's sequence number (see WriteQueue). */
    fun setField(setId: Long, field: FieldType, value: Double?): Long =
        writes.post { workouts.setField(setId, field, value) }

    /** Saves a workout note as typed. Returns the write's sequence number. */
    fun setWorkoutNote(note: String): Long {
        val workoutId = activeWorkoutId() ?: return -1L
        return writes.post { workouts.setWorkoutNote(workoutId, note) }
    }

    fun setExerciseNote(workoutExerciseId: Long, note: String): Long =
        writes.post { workouts.setExerciseNote(workoutExerciseId, note) }

    /** Changes an exercise's columns everywhere; values in removed columns are kept. */
    fun setColumns(exerciseId: Long, columns: List<FieldType>) {
        writes.post { exercises.setColumns(exerciseId, columns) }
    }

    fun setDone(setId: Long, done: Boolean) {
        writes.post { workouts.setDone(setId, done) }
    }

    fun requestFinish() {
        val workoutId = activeWorkoutId() ?: return
        // Counted inside the queue, so every edit made before the tap is included.
        writes.post(
            write = {
                if (workouts.countDoneSets(workoutId) == 0) {
                    FinishPrompt.NothingToFinish
                } else {
                    FinishPrompt.Confirm(workouts.countOpenSets(workoutId))
                }
            },
            then = { _finishPrompt.value = it },
        )
    }

    fun dismissFinishPrompt() {
        _finishPrompt.value = null
    }

    /** Moves a card; returns the write's sequence number so the screen can hold its local order. */
    fun moveExercise(from: Int, to: Int): Long {
        val workoutId = activeWorkoutId() ?: return -1L
        return writes.post { workouts.moveExercise(workoutId, from, to) }
    }

    fun removeExercise(workoutExerciseId: Long) {
        writes.post { workouts.removeExercise(workoutExerciseId) }
    }

    fun deleteSet(setId: Long) {
        writes.post { workouts.deleteSet(setId) }
    }

    fun renameWorkout(name: String) {
        val workoutId = activeWorkoutId() ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        writes.post { workouts.renameWorkout(workoutId, trimmed) }
    }

    /** Deletes the workout with everything in it; the screen closes when the state becomes None. */
    fun discardWorkout() {
        val workoutId = activeWorkoutId() ?: return
        _finishPrompt.value = null
        writes.post { workouts.deleteWorkout(workoutId) }
    }

    /**
     * Finishes the workout through the write queue, so it runs after every pending
     * edit and is not cut short if this screen goes away first. [onFinished] is
     * called on the main thread once the workout is finished.
     */
    fun confirmFinish(onFinished: () -> Unit) {
        val workoutId = activeWorkoutId() ?: return
        _finishPrompt.value = null
        writes.post(
            write = { workouts.finishWorkout(workoutId) },
            then = { if (it is FinishResult.Finished) onFinished() },
        )
    }
}
