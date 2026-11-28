package app.setlist.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.setlist.R
import app.setlist.core.Category
import app.setlist.data.model.ExerciseListItem
import app.setlist.ui.common.TestTags
import app.setlist.ui.common.appViewModel

/** Which dialog is open; kept in saveable state as plain strings and a number. */
private const val DIALOG_NONE = ""
private const val DIALOG_CREATE = "create"
private const val DIALOG_EDIT = "edit"
private const val DIALOG_DELETE = "delete"

/** Lets the first call through and drops the rest, for as long as the screen is shown. */
private class OnlyOnce {
    private var used = false
    fun run(block: () -> Unit) {
        if (used) return
        used = true
        block()
    }
}

/**
 * Full-screen exercise picker (PRD 4.3, 4.4): recents first, search, category filter, and
 * creating and managing exercises.
 *
 * @param onPicked an exercise was chosen (or just created).
 * @param onClose leave without picking.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerScreen(onPicked: (exerciseId: Long) -> Unit, onClose: () -> Unit) {
    val vm = appViewModel { ExercisePickerViewModel(it.exercises, it.writes) }
    val list by vm.list.collectAsStateWithLifecycle()
    // Search, filter and dialogs survive recreation and process death.
    var query by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val category = categoryName?.let { Category.valueOf(it) }
    LaunchedEffect(Unit) {
        vm.setQuery(query)
        vm.setCategory(category)
        vm.setShowArchived(showArchived)
    }
    var dialogKind by rememberSaveable { mutableStateOf(DIALOG_NONE) }
    var dialogId by rememberSaveable { mutableLongStateOf(0L) }
    var createCategory by rememberSaveable { mutableStateOf(Category.OTHER.name) }
    var deleteError by remember { mutableStateOf(false) }
    fun closeDialog() {
        dialogKind = DIALOG_NONE
        deleteError = false
    }

    // At most one pick or close per time the picker is shown: the leaving screen still
    // takes taps during its exit transition.
    val once = remember { OnlyOnce() }
    val pick: (Long) -> Unit = { id -> once.run { onPicked(id) } }
    val close: () -> Unit = { once.run(onClose) }
    BackHandler(onBack = close)

    Scaffold(
        modifier = Modifier.testTag(TestTags.PICKER_SCREEN),
        topBar = {
            TopAppBar(
                title = { Text("Add exercise") },
                navigationIcon = {
                    IconButton(onClick = close, modifier = Modifier.testTag(TestTags.PICKER_BACK)) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    vm.setQuery(it)
                },
                singleLine = true,
                label = { Text("Search exercises") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            query = ""
                            vm.setQuery("")
                        }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear search")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag(TestTags.PICKER_SEARCH),
            )
            LazyRow(
                modifier = Modifier.testTag(TestTags.PICKER_CHIPS),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") {
                    FilterChip(
                        selected = category == null,
                        onClick = {
                            categoryName = null
                            vm.setCategory(null)
                        },
                        label = { Text("All") },
                        modifier = Modifier.testTag(TestTags.pickerChip("ALL")),
                    )
                }
                items(Category.entries, key = { it.name }) { c ->
                    FilterChip(
                        selected = category == c,
                        onClick = {
                            categoryName = c.name
                            vm.setCategory(c)
                        },
                        label = { Text(c.label) },
                        modifier = Modifier.testTag(TestTags.pickerChip(c.name)),
                    )
                }
            }
            when (val l = list) {
                PickerList.Loading -> Box(Modifier.fillMaxSize())
                is PickerList.Items -> LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize().testTag(TestTags.PICKER_LIST),
                ) {
                    item(key = "new") {
                        Button(
                            onClick = {
                                createCategory = (category ?: Category.OTHER).name
                                dialogKind = DIALOG_CREATE
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .heightIn(min = 48.dp)
                                .testTag(TestTags.PICKER_NEW),
                        ) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                            Text("New exercise", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    item(key = "archived") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = showArchived,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        showArchived = it
                                        vm.setShowArchived(it)
                                    },
                                )
                                .padding(horizontal = 16.dp)
                                .testTag(TestTags.PICKER_SHOW_ARCHIVED),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = showArchived, onCheckedChange = null)
                            Text("Show archived", modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                    if (l.items.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                "No exercises match. Try another search, or create a new exercise.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp).testTag(TestTags.PICKER_EMPTY),
                            )
                        }
                    }
                    items(l.items, key = { it.exercise.id }) { item ->
                        ExerciseRow(
                            item = item,
                            onPick = { pick(item.exercise.id) },
                            onEdit = {
                                dialogId = item.exercise.id
                                dialogKind = DIALOG_EDIT
                            },
                            onArchive = { vm.setArchived(item.exercise.id, !item.exercise.archived) },
                            onDelete = {
                                dialogId = item.exercise.id
                                deleteError = false
                                dialogKind = DIALOG_DELETE
                            },
                        )
                    }
                }
            }
        }
    }

    val items = (list as? PickerList.Items)?.items.orEmpty()
    val target = items.firstOrNull { it.exercise.id == dialogId }
    when (dialogKind) {
        DIALOG_CREATE -> ExerciseFormDialog(
            title = "New exercise",
            confirmLabel = "Create",
            initialName = "",
            initialCategory = Category.valueOf(createCategory),
            showColumns = true,
            onDismiss = ::closeDialog,
            onSubmit = { name, cat, columns, onError ->
                vm.create(name, cat, columns) { id, error ->
                    if (id != null) {
                        closeDialog()
                        pick(id)
                    } else if (error != null) {
                        onError(error)
                    }
                }
            },
        )
        DIALOG_EDIT -> if (target != null) ExerciseFormDialog(
            title = "Edit exercise",
            confirmLabel = "Save",
            initialName = target.exercise.name,
            initialCategory = target.exercise.category,
            showColumns = false,
            onDismiss = ::closeDialog,
            onSubmit = { name, cat, _, onError ->
                vm.edit(target.exercise, name, cat) { error ->
                    if (error == null) closeDialog() else onError(error)
                }
            },
        )
        DIALOG_DELETE -> if (target != null) DeleteExerciseDialog(
            name = target.exercise.name,
            error = if (deleteError) "This exercise has history. Archive it instead." else null,
            onConfirm = {
                vm.delete(target.exercise.id) { deleted ->
                    if (deleted) closeDialog() else deleteError = true
                }
            },
            onDismiss = ::closeDialog,
        )
    }
}

@Composable
private fun ExerciseRow(
    item: ExerciseListItem,
    onPick: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val exercise = item.exercise
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = !exercise.archived, onClickLabel = "Add ${exercise.name}", onClick = onPick)
            .padding(start = 16.dp, end = 4.dp)
            .testTag(TestTags.pickerItem(exercise.name)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).padding(vertical = 8.dp).alpha(if (exercise.archived) 0.6f else 1f),
        ) {
            Text(
                exercise.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (exercise.archived) "${exercise.category.label} · Archived" else exercise.category.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag(TestTags.pickerMenu(exercise.name))) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More for ${exercise.name}")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Edit") },
                    onClick = { menuOpen = false; onEdit() },
                    modifier = Modifier.testTag(TestTags.MENU_EDIT),
                )
                DropdownMenuItem(
                    text = { Text(if (exercise.archived) "Unarchive" else "Archive") },
                    onClick = { menuOpen = false; onArchive() },
                    modifier = Modifier.testTag(TestTags.MENU_ARCHIVE),
                )
                if (!item.hasHistory) {
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        onClick = { menuOpen = false; onDelete() },
                        modifier = Modifier.testTag(TestTags.MENU_DELETE),
                    )
                }
            }
        }
    }
}
