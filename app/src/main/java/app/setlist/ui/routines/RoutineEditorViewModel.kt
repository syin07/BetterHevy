package app.setlist.ui.routines

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.AutoCalc
import app.setlist.core.FieldType
import app.setlist.core.SetValues
import app.setlist.data.ExerciseRepository
import app.setlist.data.RoutineRepository
import app.setlist.data.model.Routine
import app.setlist.data.model.RoutineEntry
import app.setlist.data.model.RoutineSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One planned set of an exercise being edited. [key] is the row's identity on screen (never
 * its index, so typed text cannot move to another row); [id] is the stored row, or 0 for a
 * row that is not stored yet, and is passed back unchanged on save.
 */
data class DraftSet(val key: Long, val id: Long, val values: SetValues, val autoMask: Int)

/** One exercise row of the routine being edited, with its columns and set rows. */
data class DraftExercise(
    val key: Long,
    val exerciseId: Long,
    val name: String,
    val columns: List<FieldType>,
    val sets: List<DraftSet>,
)

/**
 * What the columns show of [set]: values of hidden columns left out, and the calculated third
 * value derived from what is left. The cells show this, and Save stores exactly this for the
 * shown columns; the hidden values stay in the draft.
 */
fun DraftExercise.view(set: DraftSet): AutoCalc.Result = AutoCalc.restrictTo(set.values, set.autoMask, columns)

/** [set] re-derived for [newColumns]: hidden values are kept, calculation follows what is shown. */
private fun derive(set: DraftSet, newColumns: List<FieldType>): DraftSet {
    val old = AutoCalc.Result(set.values, set.autoMask)
    val r = AutoCalc.withHidden(AutoCalc.restrictTo(set.values, set.autoMask, newColumns), old, newColumns)
    return set.copy(values = r.values, autoMask = r.autoMask)
}

private fun quantity(f: FieldType) = if (f == FieldType.PACE) FieldType.SPEED else f

/** The routine being edited, as the screen shows it. */
data class RoutineDraft(val name: String = "", val exercises: List<DraftExercise> = emptyList())

sealed interface EditorState {
    data object Loading : EditorState

    /** The routine to edit no longer exists. */
    data object Missing : EditorState

    /**
     * @param version the number of value edits the [draft] includes (see `SetFieldInput`):
     *   a cell ignores a draft older than its own newest edit.
     */
    data class Ready(
        val draft: RoutineDraft,
        val dirty: Boolean,
        val saving: Boolean,
        val error: Boolean,
        val version: Long = 0,
        /** A column change is being stored and followed: Save and Edit columns wait for it. */
        val columnsPending: Boolean = false,
    ) : EditorState
}

const val MIN_SETS = Routine.MIN_SETS
const val MAX_SETS = Routine.MAX_SETS

/**
 * State of the routine editor. The draft lives here, and in the [SavedStateHandle], so it
 * survives the exercise picker, activity recreation and process death (PRD 4.2, 4.10).
 * [routineId] is null for a new routine.
 *
 * Value edits are applied to the draft synchronously ([setField]), so the state a cell sees
 * always includes its own edit; [editSeq] counts them and is published as the state's version.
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

    /** Column changes whose write or refresh has not finished. Not saved: after process death none is pending. */
    private var pendingColumns = 0
    private var nextKey = handle.get<Long>(NEXT_KEY) ?: 1L

    /** Number of value edits so far; the version of the published state. */
    var editSeq: Long = 0
        private set

    init {
        val saved = runCatching { handle.read(DRAFT) }.getOrNull()
        val savedOriginal = runCatching { handle.read(ORIGINAL) }.getOrNull()
        if (saved != null && savedOriginal != null) {
            draft = saved
            original = savedOriginal
            nextKey = maxOf(nextKey, (saved.exercises + savedOriginal.exercises).maxOfOrNull { e ->
                maxOf(e.key, e.sets.maxOfOrNull { it.key } ?: 0L)
            }?.plus(1) ?: 1L)
            publish()
        } else if (routineId == null) {
            publish()
            persistOriginal()
            persist()
        } else {
            viewModelScope.launch {
                val routine = routines.get(routineId)
                if (routine == null) {
                    _state.value = EditorState.Missing
                } else {
                    original = RoutineDraft(
                        routine.name,
                        routine.exercises.map { e ->
                            DraftExercise(
                                key = newKey(),
                                exerciseId = e.exerciseId,
                                name = e.name,
                                columns = e.columns,
                                sets = e.sets.map { DraftSet(newKey(), it.id, it.values, it.autoMask) },
                            )
                        },
                    )
                    draft = original
                    persistOriginal()
                    persist()
                    publish()
                    dropMissingExercises()
                }
            }
        }
    }

    private fun newKey(): Long = nextKey++

    /**
     * Drops draft rows whose exercise no longer exists (deleted elsewhere) and refreshes the
     * name and columns of the others, so the editor follows a column change made elsewhere.
     * Hidden values stay in the draft but take no part in calculation; a column that comes
     * back shows the stored planned value again. Called when the editor resumes, which also
     * covers a draft restored after process death.
     */
    fun dropMissingExercises() {
        // Counted like a column change: until the draft is known to be in step, Save waits.
        beginPending()
        viewModelScope.launch {
            try {
                followStoredExercises()
            } finally {
                endPending()
            }
        }
    }

    /**
     * Stores [columns] as the columns of the exercise on the card with [exerciseKey], for that
     * exercise everywhere and at once (PRD 4.10), through the write queue. When the write is
     * done, every card of the exercise follows (see [dropMissingExercises]) on the draft as it
     * is by then, so nothing typed meanwhile is lost. It is not an unsaved change of the routine.
     * Nothing happens if the card is gone, the editor is not ready, the routine is being saved
     * or the columns are the same.
     */
    fun setColumns(exerciseKey: Long, columns: List<FieldType>) {
        if (_state.value !is EditorState.Ready || saving || pendingColumns > 0) return
        val exercise = draft.exercises.firstOrNull { it.key == exerciseKey } ?: return
        if (exercise.columns == columns) return
        // Until the refresh has brought the stored planned values back into the draft, a Save
        // would store the draft's empty cells over them, and a second dialog would start from
        // the old columns. Both wait (see EditorState.Ready.columnsPending).
        beginPending()
        writes.post(
            write = {
                try {
                    exercises.setColumns(exercise.exerciseId, columns)
                } catch (e: Throwable) {
                    // A failed write never calls `then`: the count comes down here instead.
                    viewModelScope.launch { endPending() }
                    throw e
                }
            },
            then = {
                viewModelScope.launch {
                    try {
                        followStoredExercises()
                    } finally {
                        endPending()
                    }
                }
            },
        )
    }

    /** Raised when a column write or a refresh starts, lowered when it has ended. Main thread only. */
    private fun beginPending() {
        pendingColumns++
        if (_state.value is EditorState.Ready) publish()
    }

    private fun endPending() {
        if (pendingColumns > 0) pendingColumns--
        // Before the routine has loaded there is no Ready state to publish; the load publishes the count.
        if (_state.value is EditorState.Ready) publish()
    }

    /** One refresh at a time, so the last one to apply is the last one to have read. */
    private val refreshLock = Mutex()

    private suspend fun followStoredExercises() {
        // The lock covers the whole read-and-apply. A refresh that started before a column write
        // committed may read the old columns, but it applies them before any refresh that starts
        // after the commit has read (that one waits for the lock, FIFO), so the last refresh to
        // apply has always read the committed columns. The post-write refresh starts after the commit.
        refreshLock.withLock {
            val ids = draft.exercises.map { it.exerciseId }.distinct()
            val found = ids.associateWith { exercises.get(it) }
            val missing = found.filterValues { it == null }.keys
            val gains = draft.exercises.plus(original.exercises).any { e ->
                val cols = found[e.exerciseId]?.columns ?: return@any false
                cols.any { c -> e.columns.none { quantity(it) == quantity(c) } }
            }
            val stored: Map<Long, RoutineSet> = if (gains && routineId != null) {
                routines.get(routineId)?.exercises.orEmpty().flatMap { it.sets }.associateBy { it.id }
            } else {
                emptyMap()
            }
            fun refreshSet(set: DraftSet, e: DraftExercise, cols: List<FieldType>): DraftSet {
                var cur = set
                val gained = cols.filter { c -> e.columns.none { quantity(it) == quantity(c) } }.map { quantity(it) }.distinct()
                val fromStore = stored[set.id]
                if (fromStore != null) {
                    for (f in gained) {
                        if (cur.values[f] != null) continue
                        val r = AutoCalc.withHidden(
                            AutoCalc.Result(fromStore.values, fromStore.autoMask),
                            AutoCalc.Result(cur.values, cur.autoMask),
                            listOf(f),
                        )
                        cur = cur.copy(values = r.values, autoMask = r.autoMask)
                    }
                }
                return derive(cur, cols)
            }
            fun refresh(d: RoutineDraft, drop: Boolean) = d.copy(
                exercises = d.exercises.filter { !drop || it.exerciseId !in missing }.map { e ->
                    val current = found[e.exerciseId]
                    when {
                        current == null -> e
                        current.columns == e.columns -> e.copy(name = current.name)
                        else -> e.copy(
                            name = current.name,
                            columns = current.columns,
                            sets = e.sets.map { refreshSet(it, e, current.columns) },
                        )
                    }
                },
            )
            if (_state.value !is EditorState.Ready) return
            val refreshed = refresh(draft, drop = true)
            val refreshedOriginal = refresh(original, drop = false)
            if (refreshed == draft && refreshedOriginal == original) return
            // A column change made elsewhere is not an edit of the user's: it is no reason
            // to ask on leaving. A dropped exercise is.
            original = refreshedOriginal
            draft = refreshed
            persistOriginal()
            persist()
            publish()
        }
    }

    fun setName(name: String) = change { it.copy(name = name) }

    fun addExercise(exerciseId: Long) {
        viewModelScope.launch {
            val exercise = exercises.get(exerciseId) ?: return@launch
            change {
                it.copy(
                    exercises = it.exercises + DraftExercise(
                        key = newKey(),
                        exerciseId = exerciseId,
                        name = exercise.name,
                        columns = exercise.columns,
                        sets = List(DEFAULT_SETS) { DraftSet(newKey(), 0, SetValues.EMPTY, 0) },
                    ),
                )
            }
        }
    }

    /**
     * Applies one typed edit to a cell, with auto-calculation, and returns the new edit
     * count (the state published from now on has at least this version). An edit to a row
     * that is gone changes nothing.
     */
    fun setField(exerciseKey: Long, setKey: Long, field: FieldType, value: Double?): Long {
        if (_state.value !is EditorState.Ready) return editSeq
        val exercise = draft.exercises.firstOrNull { it.key == exerciseKey } ?: return editSeq
        val set = exercise.sets.firstOrNull { it.key == setKey } ?: return editSeq
        // Calculation sees only what the columns show; hidden values are kept as they are.
        val shown = AutoCalc.restrictTo(set.values, set.autoMask, exercise.columns)
        val edited = AutoCalc.applyEdit(shown.values, shown.autoMask, exercise.columns, field, value)
        val result = AutoCalc.withHidden(edited, AutoCalc.Result(set.values, set.autoMask), exercise.columns)
        editSeq++
        draft = draft.copy(
            exercises = draft.exercises.map { e ->
                if (e.key != exerciseKey) e else e.copy(
                    sets = e.sets.map { if (it.key == setKey) it.copy(values = result.values, autoMask = result.autoMask) else it },
                )
            },
        )
        persist()
        publish()
        return editSeq
    }

    /** Appends a row that copies the planned values of the last one. */
    fun addSet(exerciseKey: Long) = changeExercise(exerciseKey) { e ->
        val last = e.sets.lastOrNull()?.let { e.view(it) }
        if (e.sets.size >= MAX_SETS) {
            e
        } else {
            e.copy(sets = e.sets + DraftSet(newKey(), 0, last?.values ?: SetValues.EMPTY, last?.autoMask ?: 0))
        }
    }

    /** Removes a row while more than one is left. */
    fun removeSet(exerciseKey: Long, setKey: Long) = changeExercise(exerciseKey) { e ->
        if (e.sets.size <= MIN_SETS) e else e.copy(sets = e.sets.filter { it.key != setKey })
    }

    private fun changeExercise(exerciseKey: Long, f: (DraftExercise) -> DraftExercise) = change { d ->
        d.copy(exercises = d.exercises.map { if (it.key == exerciseKey) f(it) else it })
    }

    /** Removes an exercise by its key: a second tap for a key that is gone does nothing. */
    fun remove(exerciseKey: Long) = change { d -> d.copy(exercises = d.exercises.filter { it.key != exerciseKey }) }

    fun move(exerciseKey: Long, by: Int) = change { d ->
        val index = d.exercises.indexOfFirst { it.key == exerciseKey }
        val target = index + by
        if (index < 0 || target !in d.exercises.indices) {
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
        if (saving || pendingColumns > 0 || current.name.isBlank() || _state.value !is EditorState.Ready) return
        saving = true
        error = false
        publish()
        val entries = current.exercises.map { e ->
            RoutineEntry(e.exerciseId, e.sets.map { RoutineSet(it.id, it.values, it.autoMask) })
        }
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
        _state.value = EditorState.Ready(
            draft, dirty = draft != original, saving = saving, error = error, version = editSeq,
            columnsPending = pendingColumns > 0,
        )
    }

    private fun persist() {
        handle.write(DRAFT, draft)
        handle[NEXT_KEY] = nextKey
    }

    /** The original changes rarely (load, column refresh), so it is written only then. */
    private fun persistOriginal() = handle.write(ORIGINAL, original)

    private companion object {
        const val DEFAULT_SETS = 3
        const val DRAFT = "draft"
        const val ORIGINAL = "original"
        const val NEXT_KEY = "next_key"

        /** The stored quantities of a set, in the order they are saved. */
        val StoredFields = listOf(
            FieldType.WEIGHT, FieldType.REPS, FieldType.DISTANCE, FieldType.DURATION,
            FieldType.SPEED, FieldType.INCLINE, FieldType.RPE,
        )

        /**
         * A SavedStateHandle holds primitive arrays and ArrayLists of strings: the exercises
         * and the sets are written as parallel arrays, and an empty value as NaN.
         */
        fun SavedStateHandle.write(prefix: String, d: RoutineDraft) {
            val sets = d.exercises.flatMap { it.sets }
            this["${prefix}_name"] = d.name
            this["${prefix}_ids"] = d.exercises.map { it.exerciseId }.toLongArray()
            this["${prefix}_keys"] = d.exercises.map { it.key }.toLongArray()
            this["${prefix}_names"] = ArrayList(d.exercises.map { it.name })
            this["${prefix}_columns"] = ArrayList(d.exercises.map { e -> e.columns.joinToString(",") { it.name } })
            this["${prefix}_counts"] = d.exercises.map { it.sets.size }.toIntArray()
            this["${prefix}_set_ids"] = sets.map { it.id }.toLongArray()
            this["${prefix}_set_keys"] = sets.map { it.key }.toLongArray()
            this["${prefix}_set_masks"] = sets.map { it.autoMask }.toIntArray()
            this["${prefix}_set_values"] = DoubleArray(sets.size * StoredFields.size) { i ->
                sets[i / StoredFields.size].values[StoredFields[i % StoredFields.size]] ?: Double.NaN
            }
        }

        fun SavedStateHandle.read(prefix: String): RoutineDraft? {
            val name = get<String>("${prefix}_name") ?: return null
            val ids = get<LongArray>("${prefix}_ids") ?: return null
            val keys = get<LongArray>("${prefix}_keys") ?: return null
            val names = get<ArrayList<String>>("${prefix}_names") ?: return null
            val columns = get<ArrayList<String>>("${prefix}_columns") ?: return null
            val counts = get<IntArray>("${prefix}_counts") ?: return null
            val setIds = get<LongArray>("${prefix}_set_ids") ?: return null
            val setKeys = get<LongArray>("${prefix}_set_keys") ?: return null
            val masks = get<IntArray>("${prefix}_set_masks") ?: return null
            val values = get<DoubleArray>("${prefix}_set_values") ?: return null
            var next = 0
            val exercises = ids.indices.map { e ->
                val sets = List(counts[e]) {
                    val s = next++
                    var v = SetValues.EMPTY
                    StoredFields.forEachIndexed { f, field ->
                        val x = values[s * StoredFields.size + f]
                        if (!x.isNaN()) v = v.with(field, x)
                    }
                    DraftSet(setKeys[s], setIds[s], v, masks[s])
                }
                val cols = columns[e].split(",").filter { it.isNotEmpty() }.map { FieldType.valueOf(it) }
                DraftExercise(keys[e], ids[e], names[e], cols, sets)
            }
            return RoutineDraft(name, exercises)
        }
    }
}
