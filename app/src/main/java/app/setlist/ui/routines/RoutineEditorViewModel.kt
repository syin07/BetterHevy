package app.setlist.ui.routines

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.data.ExerciseRepository
import app.setlist.data.RoutineRepository
import app.setlist.data.model.RoutineEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One exercise row of the routine being edited. */
data class DraftExercise(val exerciseId: Long, val name: String, val setCount: Int)

/** The routine being edited, as the screen shows it. */
data class RoutineDraft(val name: String = "", val exercises: List<DraftExercise> = emptyList())

sealed interface EditorState {
    data object Loading : EditorState

    /** The routine to edit no longer exists. */
    data object Missing : EditorState

    data class Ready(val draft: RoutineDraft, val dirty: Boolean, val saving: Boolean, val error: Boolean) : EditorState
}

const val MIN_SETS = 1
const val MAX_SETS = 20

/**
 * State of the routine editor. The draft lives here, and in the [SavedStateHandle], so it
 * survives the exercise picker, activity recreation and process death (PRD 4.2).
 * [routineId] is null for a new routine.
 */
class RoutineEditorViewModel(
    private val routineId: Long?,
    private val routines: RoutineRepository,
    private val exercises: ExerciseRepository,
    private val writes: WriteQueue,
    private val handle: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow<EditorState>(EditorState.Loading)
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private var original = RoutineDraft()
    private var draft = RoutineDraft()
    private var saving = false
    private var error = false

    init {
        val saved = handle.read(DRAFT)
        if (saved != null) {
            draft = saved
            original = handle.read(ORIGINAL) ?: RoutineDraft()
            publish()
        } else if (routineId == null) {
            publish()
            persist()
        } else {
            viewModelScope.launch {
                val routine = routines.get(routineId)
                if (routine == null) {
                    _state.value = EditorState.Missing
                } else {
                    original = RoutineDraft(
                        routine.name,
                        routine.exercises.map { DraftExercise(it.exerciseId, it.name, it.setCount) },
                    )
                    draft = original
                    persist()
                    publish()
                    dropMissingExercises()
                }
            }
        }
    }

    /**
     * Drops draft rows whose exercise no longer exists (deleted elsewhere). Called when the
     * editor resumes, which also covers a draft restored after process death.
     */
    fun dropMissingExercises() {
        viewModelScope.launch {
            val ids = draft.exercises.map { it.exerciseId }.distinct()
            val missing = ids.filter { exercises.get(it) == null }.toSet()
            if (missing.isNotEmpty()) {
                change { d -> d.copy(exercises = d.exercises.filter { it.exerciseId !in missing }) }
            }
        }
    }

    fun setName(name: String) = change { it.copy(name = name) }

    fun addExercise(exerciseId: Long) {
        viewModelScope.launch {
            val exercise = exercises.get(exerciseId) ?: return@launch
            change { it.copy(exercises = it.exercises + DraftExercise(exerciseId, exercise.name, DEFAULT_SETS)) }
        }
    }

    fun setCount(index: Int, count: Int) = change { d ->
        d.copy(
            exercises = d.exercises.mapIndexed { i, e ->
                if (i == index) e.copy(setCount = count.coerceIn(MIN_SETS, MAX_SETS)) else e
            },
        )
    }

    fun remove(index: Int) = change { d -> d.copy(exercises = d.exercises.filterIndexed { i, _ -> i != index }) }

    fun move(index: Int, by: Int) = change { d ->
        val target = index + by
        if (index !in d.exercises.indices || target !in d.exercises.indices) {
            d
        } else {
            val list = d.exercises.toMutableList()
            list.add(target, list.removeAt(index))
            d.copy(exercises = list)
        }
    }

    /** Saves through the write queue, then calls [onSaved]. A blank name or a second tap does nothing. */
    fun save(onSaved: () -> Unit) {
        val current = draft
        if (saving || current.name.isBlank() || _state.value !is EditorState.Ready) return
        saving = true
        error = false
        publish()
        val entries = current.exercises.map { RoutineEntry(it.exerciseId, it.setCount) }
        writes.post(
            write = {
                try {
                    if (routineId == null) {
                        routines.create(current.name, entries) != null
                    } else {
                        routines.update(routineId, current.name, entries)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Reported to the user, and the screen stays so nothing typed is lost.
                    writes.report(e)
                    false
                }
            },
            then = { ok ->
                if (ok) {
                    onSaved()
                } else {
                    saving = false
                    error = true
                    publish()
                }
            },
        )
    }

    private fun change(f: (RoutineDraft) -> RoutineDraft) {
        if (_state.value !is EditorState.Ready) return
        draft = f(draft)
        persist()
        publish()
    }

    private fun publish() {
        _state.value = EditorState.Ready(draft, dirty = draft != original, saving = saving, error = error)
    }

    private fun persist() {
        handle.write(DRAFT, draft)
        handle.write(ORIGINAL, original)
    }

    private companion object {
        const val DEFAULT_SETS = 3
        const val DRAFT = "draft"
        const val ORIGINAL = "original"

        fun SavedStateHandle.write(prefix: String, d: RoutineDraft) {
            this["${prefix}_name"] = d.name
            this["${prefix}_ids"] = d.exercises.map { it.exerciseId }.toLongArray()
            this["${prefix}_counts"] = d.exercises.map { it.setCount }.toIntArray()
            this["${prefix}_names"] = ArrayList(d.exercises.map { it.name })
        }

        fun SavedStateHandle.read(prefix: String): RoutineDraft? {
            val name = get<String>("${prefix}_name") ?: return null
            val ids = get<LongArray>("${prefix}_ids") ?: return null
            val counts = get<IntArray>("${prefix}_counts") ?: return null
            val names = get<ArrayList<String>>("${prefix}_names") ?: return null
            return RoutineDraft(name, ids.indices.map { DraftExercise(ids[it], names[it], counts[it]) })
        }
    }
}
