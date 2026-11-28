package app.setlist.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.FieldType
import app.setlist.data.ExerciseRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.FinishResult
import app.setlist.data.model.WorkoutDetail
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the active workout screen shows. */
sealed interface ActiveWorkoutState {
    data object Loading : ActiveWorkoutState

    /** No workout is active (it was finished or discarded): the screen closes. */
    data object None : ActiveWorkoutState

    data class Active(val detail: WorkoutDetail) : ActiveWorkoutState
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
    private val exercises: ExerciseRepository,
    private val writes: WriteQueue,
) : ViewModel() {

    val state: StateFlow<ActiveWorkoutState> = workouts.activeWorkout
        .map { it?.id }
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(ActiveWorkoutState.None)
            } else {
                workouts.observeWorkout(id).map { detail ->
                    if (detail == null) ActiveWorkoutState.None else ActiveWorkoutState.Active(detail)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveWorkoutState.Loading)

    private val _finishPrompt = MutableStateFlow<FinishPrompt?>(null)
    val finishPrompt: StateFlow<FinishPrompt?> = _finishPrompt.asStateFlow()

    private fun activeWorkoutId(): Long? = (state.value as? ActiveWorkoutState.Active)?.detail?.workout?.id

    /** M0 thin path: adds the built-in Bench Press. The exercise picker replaces this in M1. */
    fun addHardCodedExercise() {
        val workoutId = activeWorkoutId() ?: return
        writes.post {
            val exercise = exercises.findByName("Bench Press") ?: return@post
            workouts.addExercise(workoutId, exercise.id)
        }
    }

    fun addSet(workoutExerciseId: Long) = writes.post { workouts.addSet(workoutExerciseId) }

    fun setField(setId: Long, field: FieldType, value: Double?) =
        writes.post { workouts.setField(setId, field, value) }

    fun setDone(setId: Long, done: Boolean) = writes.post { workouts.setDone(setId, done) }

    fun requestFinish() {
        val workoutId = activeWorkoutId() ?: return
        viewModelScope.launch {
            writes.drain()
            _finishPrompt.value = if (workouts.countDoneSets(workoutId) == 0) {
                FinishPrompt.NothingToFinish
            } else {
                FinishPrompt.Confirm(workouts.countOpenSets(workoutId))
            }
        }
    }

    fun dismissFinishPrompt() {
        _finishPrompt.value = null
    }

    fun confirmFinish(onFinished: () -> Unit) {
        val workoutId = activeWorkoutId() ?: return
        _finishPrompt.value = null
        viewModelScope.launch {
            writes.drain()
            if (workouts.finishWorkout(workoutId) is FinishResult.Finished) onFinished()
        }
    }
}
