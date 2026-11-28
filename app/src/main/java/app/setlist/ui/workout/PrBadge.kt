package app.setlist.ui.workout

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.setlist.core.FieldType
import app.setlist.core.RecordType
import app.setlist.ui.progress.recordLabel

/** The readable name of a stored record, or null if [prType] is not a record this version knows. */
internal fun prName(prType: String?, columns: List<FieldType>): String? {
    val type = RecordType.entries.firstOrNull { it.name == prType } ?: return null
    return recordLabel(type, columns)
}

/** "PR · Heaviest weight": its own short line under a set row, so the row's cells keep their width. */
@Composable
internal fun PrBadge(name: String, tag: String, startPadding: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Text(
        "PR · $name",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = startPadding, bottom = 2.dp)
            .testTag(tag)
            .semantics { contentDescription = "Personal record: $name" },
    )
}
