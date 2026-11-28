package app.setlist.ui.workout

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.FieldType
import app.setlist.core.UnitPrefs
import app.setlist.core.effectiveRestSeconds
import app.setlist.data.ExerciseRepository
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.FinishResult
import app.setlist.data.model.WorkoutDetail
import app.setlist.platform.RestTimer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.ConcurrentHashMap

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
    private val restTimer: RestTimer,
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
                    .onEach { checkPendingCelebrations(it) }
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
        // A rest starts only when a set that was open really becomes done.
        val exerciseId = if (done) exerciseIdOfOpenSet(setId) else null
        if (!done) pendingCelebrations.remove(setId)
        // At most one pending celebration per set: a double tap on an open set celebrates once.
        val pending = if (exerciseId != null && !pendingCelebrations.containsKey(setId)) PendingCelebration() else null
        if (pending != null) pendingCelebrations[setId] = pending
        val seq = writes.post {
            val changed = workouts.setDone(setId, done)
            if (changed && exerciseId != null) startRest(exerciseId)
            // Celebration (PRD 4.8): only the setting is read here; the stored record is read
            // from the snapshot that includes this write.
            if (changed && pending != null) {
                try {
                    pending.enabled = settings.celebrationsEnabled()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("ActiveWorkout", "could not read the celebrations setting", e)
                }
            }
        }
        pending?.seq = seq
    }

    private class PendingCelebration {
        @Volatile var seq = Long.MAX_VALUE

        @Volatile var enabled = false
    }

    private val pendingCelebrations = ConcurrentHashMap<Long, PendingCelebration>()

    private val _celebrations = MutableSharedFlow<CelebrationEvent>(extraBufferCapacity = 16)

    /** One event per tick that left its set holding a record. Nothing is replayed to late collectors. */
    val celebrations: SharedFlow<CelebrationEvent> = _celebrations.asSharedFlow()

    /** Looks at each pending tick in the first snapshot that includes its write. */
    private fun checkPendingCelebrations(s: ActiveWorkoutState) {
        if (pendingCelebrations.isEmpty()) return
        if (s !is ActiveWorkoutState.Active) return
        val sets = s.detail.exercises.flatMap { it.sets }.associateBy { it.id }
        pendingCelebrations.entries.toList().forEach { (setId, pending) ->
            if (s.version < pending.seq) return@forEach
            pendingCelebrations.remove(setId)
            val set = sets[setId] ?: return@forEach
            val record = set.prType
            if (pending.enabled && set.done && record != null) _celebrations.tryEmit(CelebrationEvent(setId, record))
        }
    }

    private fun exerciseIdOfOpenSet(setId: Long): Long? =
        (state.value as? ActiveWorkoutState.Active)?.detail?.exercises
            ?.firstOrNull { card -> card.sets.any { it.id == setId && !it.done } }
            ?.exerciseId

    /** Runs inside the queued write, after the tick has landed. Never fails the tick. */
    private suspend fun startRest(exerciseId: Long) {
        try {
            val exercise = exercises.get(exerciseId) ?: return
            val seconds = effectiveRestSeconds(exercise.restSeconds, exercise.columns, settings.defaultRestSeconds())
            if (seconds > 0) restTimer.start(seconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("ActiveWorkout", "could not start the rest timer", e)
        }
    }

    private suspend fun endRest() {
        try {
            restTimer.onWorkoutEnded()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("ActiveWorkout", "could not end the rest timer", e)
        }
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
        pendingCelebrations.remove(setId)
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
        pendingCelebrations.clear()
        writes.post {
            workouts.deleteWorkout(workoutId)
            endRest()
        }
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
            write = {
                val result = workouts.finishWorkout(workoutId)
                if (result is FinishResult.Finished) {
                    pendingCelebrations.clear()
                    endRest()
                }
                result
            },
            then = { if (it is FinishResult.Finished) onFinished() },
        )
    }
}
