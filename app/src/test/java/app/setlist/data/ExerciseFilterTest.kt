package app.setlist.data

import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.model.Exercise
import app.setlist.data.model.ExerciseListItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ExerciseFilterTest {
    private fun item(id: Long, name: String, category: Category) = ExerciseListItem(
        Exercise(id, name, category, false, null, listOf(FieldType.REPS)),
        lastUsedAt = null,
        hasHistory = false,
    )

    private val items = listOf(
        item(1, "Squat", Category.LEGS),
        item(2, "Bench Press", Category.CHEST),
        item(3, "Incline Bench Press", Category.CHEST),
        item(4, "Leg Press", Category.LEGS),
    )

    private fun List<ExerciseListItem>.ids() = map { it.exercise.id }

    @Test
    fun queryIgnoresCaseAndSurroundingSpaces() {
        assertEquals(listOf(2L, 3L), items.filteredBy("  BENCH ", null).ids())
    }

    @Test
    fun categoryOnly() {
        assertEquals(listOf(1L, 4L), items.filteredBy("", Category.LEGS).ids())
    }

    @Test
    fun queryAndCategoryTogether() {
        assertEquals(listOf(4L), items.filteredBy("press", Category.LEGS).ids())
    }

    @Test
    fun blankQueryAndNoCategoryKeepEverythingInOrder() {
        assertEquals(listOf(1L, 2L, 3L, 4L), items.filteredBy("   ", null).ids())
    }

    @Test
    fun orderIsPreserved() {
        assertEquals(listOf(3L, 2L), items.reversed().filteredBy("bench", Category.CHEST).ids())
    }
}
