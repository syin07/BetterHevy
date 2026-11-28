package app.setlist.ui.exercises

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.setlist.R
import app.setlist.core.FieldType
import app.setlist.ui.common.TestTags

/**
 * Edits an ordered list of one to five set columns: reorder, remove (never the last one)
 * and add any field not yet chosen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnsEditor(
    columns: List<FieldType>,
    onChange: (List<FieldType>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        columns.forEachIndexed { index, field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(TestTags.columnRow(field.name)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    field.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onChange(columns.swapped(index, index - 1)) },
                    enabled = index > 0,
                    modifier = Modifier.testTag(TestTags.columnUp(field.name)),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_expand_more),
                        contentDescription = "Move ${field.label} up",
                        modifier = Modifier.rotate(180f),
                    )
                }
                IconButton(
                    onClick = { onChange(columns.swapped(index, index + 1)) },
                    enabled = index < columns.lastIndex,
                    modifier = Modifier.testTag(TestTags.columnDown(field.name)),
                ) {
                    Icon(painterResource(R.drawable.ic_expand_more), contentDescription = "Move ${field.label} down")
                }
                IconButton(
                    onClick = { onChange(columns - field) },
                    enabled = columns.size > FieldType.MIN_COLUMNS,
                    modifier = Modifier.testTag(TestTags.columnRemove(field.name)),
                ) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove ${field.label}")
                }
            }
        }
        val available = FieldType.entries.filter { it !in columns }
        if (columns.size < FieldType.MAX_COLUMNS && available.isNotEmpty()) {
            Text("Add a column", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                available.forEach { field ->
                    AssistChip(
                        onClick = { onChange(columns + field) },
                        label = { Text(field.label) },
                        modifier = Modifier.testTag(TestTags.columnAdd(field.name)),
                    )
                }
            }
        } else if (columns.size >= FieldType.MAX_COLUMNS) {
            Text(
                "A set can have at most ${FieldType.MAX_COLUMNS} columns.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun List<FieldType>.swapped(a: Int, b: Int): List<FieldType> {
    if (a !in indices || b !in indices) return this
    return toMutableList().also {
        val t = it[a]
        it[a] = it[b]
        it[b] = t
    }
}
