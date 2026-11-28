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
import androidx.compose.runtime.getValue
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

private sealed interface PickerDialog {
    data class Create(val category: Category) : PickerDialog
    data class Edit(val item: ExerciseListItem) : PickerDialog
    data class Delete(val item: ExerciseListItem) : PickerDialog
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
    val query by vm.query.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val showArchived by vm.showArchived.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<PickerDialog?>(null) }

    Scaffold(
        modifier = Modifier.testTag(TestTags.PICKER_SCREEN),
        topBar = {
            TopAppBar(
                title = { Text("Add exercise") },
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.testTag(TestTags.PICKER_BACK)) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = vm::setQuery,
                singleLine = true,
                label = { Text("Search exercises") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.setQuery("") }) {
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
                        onClick = { vm.setCategory(null) },
                        label = { Text("All") },
                        modifier = Modifier.testTag(TestTags.pickerChip("ALL")),
                    )
                }
                items(Category.entries, key = { it.name }) { c ->
                    FilterChip(
                        selected = category == c,
                        onClick = { vm.setCategory(c) },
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
                            onClick = { dialog = PickerDialog.Create(category ?: Category.OTHER) },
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
                                    onValueChange = vm::setShowArchived,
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
                            onPick = { onPicked(item.exercise.id) },
                            onEdit = { dialog = PickerDialog.Edit(item) },
                            onArchive = { vm.setArchived(item.exercise.id, !item.exercise.archived) },
                            onDelete = { dialog = PickerDialog.Delete(item) },
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        is PickerDialog.Create -> ExerciseFormDialog(
            title = "New exercise",
            confirmLabel = "Create",
            initialName = "",
            initialCategory = d.category,
            showColumns = true,
            onDismiss = { dialog = null },
            onSubmit = { name, cat, columns, onError ->
                vm.create(name, cat, columns) { id, error ->
                    if (id != null) {
                        dialog = null
                        onPicked(id)
                    } else if (error != null) {
                        onError(error)
                    }
                }
            },
        )
        is PickerDialog.Edit -> ExerciseFormDialog(
            title = "Edit exercise",
            confirmLabel = "Save",
            initialName = d.item.exercise.name,
            initialCategory = d.item.exercise.category,
            showColumns = false,
            onDismiss = { dialog = null },
            onSubmit = { name, cat, _, onError ->
                vm.edit(d.item.exercise.id, name, cat) { error ->
                    if (error == null) dialog = null else onError(error)
                }
            },
        )
        is PickerDialog.Delete -> DeleteExerciseDialog(
            name = d.item.exercise.name,
            onConfirm = {
                vm.delete(d.item.exercise.id)
                dialog = null
            },
            onDismiss = { dialog = null },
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
