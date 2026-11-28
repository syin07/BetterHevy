package app.setlist.ui.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.setlist.WriteQueue
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.ExerciseRepository
import app.setlist.data.filteredBy
import app.setlist.data.model.Exercise
import app.setlist.data.model.ExerciseListItem
import app.setlist.data.model.NameResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/** The exercises to list, or [Loading] until the first read. */
sealed interface PickerList {
    data object Loading : PickerList
    data class Items(val items: List<ExerciseListItem>) : PickerList
}

/** Why a name was refused. */
enum class NameError(val message: String) {
    Blank("Enter a name"),
    Taken("An exercise with this name already exists"),
}

@OptIn(ExperimentalCoroutinesApi::class)
class ExercisePickerViewModel(
    private val exercises: ExerciseRepository,
    private val writes: WriteQueue,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _category = MutableStateFlow<Category?>(null)
    val category: StateFlow<Category?> = _category.asStateFlow()

    private val _showArchived = MutableStateFlow(false)
    val showArchived: StateFlow<Boolean> = _showArchived.asStateFlow()

    val list: StateFlow<PickerList> = combine(
        _showArchived.flatMapLatest { exercises.observeLibrary(includeArchived = it) },
        _query,
        _category,
    ) { all, query, category -> PickerList.Items(all.filteredBy(query, category)) as PickerList }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PickerList.Loading)

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setCategory(value: Category?) {
        _category.value = value
    }

    fun setShowArchived(value: Boolean) {
        _showArchived.value = value
    }

    /** Creates the exercise; [onResult] gets its id, or the reason it was refused, on the main thread. */
    fun create(
        name: String,
        category: Category,
        columns: List<FieldType>,
        onResult: (id: Long?, error: NameError?) -> Unit,
    ) {
        if (name.isBlank()) {
            onResult(null, NameError.Blank)
            return
        }
        writes.post(
            write = { exercises.create(name, category, columns) },
            then = { id -> onResult(id, if (id == null) NameError.Taken else null) },
        )
    }

    /**
     * Renames and recategorizes, writing only what changed; [onResult] gets the refusal,
     * or null when saved.
     */
    fun edit(current: Exercise, name: String, category: Category, onResult: (NameError?) -> Unit) {
        writes.post(
            write = {
                val result = if (name.trim() != current.name) exercises.rename(current.id, name) else NameResult.Ok
                if (result == NameResult.Ok && category != current.category) {
                    exercises.setCategory(current.id, category)
                }
                result
            },
            then = {
                onResult(
                    when (it) {
                        NameResult.Ok -> null
                        NameResult.Blank -> NameError.Blank
                        NameResult.Taken -> NameError.Taken
                    },
                )
            },
        )
    }

    fun setArchived(id: Long, archived: Boolean) {
        writes.post { exercises.setArchived(id, archived) }
    }

    /** [onResult] gets false, on the main thread, when the database refused (it has history). */
    fun delete(id: Long, onResult: (Boolean) -> Unit) {
        writes.post(write = { exercises.delete(id) }, then = onResult)
    }
}
