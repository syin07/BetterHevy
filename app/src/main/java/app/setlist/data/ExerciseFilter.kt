package app.setlist.data

import app.setlist.core.Category
import app.setlist.data.model.ExerciseListItem

/**
 * Keeps items whose name contains [query] (trimmed, ignoring case) and whose category
 * matches, keeping the incoming order. A blank query or null category does not filter.
 */
fun List<ExerciseListItem>.filteredBy(query: String, category: Category?): List<ExerciseListItem> {
    val needle = query.trim()
    return filter { item ->
        (category == null || item.exercise.category == category) &&
            (needle.isEmpty() || item.exercise.name.contains(needle, ignoreCase = true))
    }
}
