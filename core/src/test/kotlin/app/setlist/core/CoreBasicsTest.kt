package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreBasicsTest {
    @Test
    fun defaultWorkoutNameFollowsStartHour() {
        assertEquals("Morning workout", defaultWorkoutName(0))
        assertEquals("Morning workout", defaultWorkoutName(11))
        assertEquals("Afternoon workout", defaultWorkoutName(12))
        assertEquals("Afternoon workout", defaultWorkoutName(16))
        assertEquals("Evening workout", defaultWorkoutName(17))
        assertEquals("Evening workout", defaultWorkoutName(23))
    }

    @Test
    fun formatClockUsesHoursOnlyFromOneHour() {
        assertEquals("0:00", formatClock(0))
        assertEquals("0:59", formatClock(59))
        assertEquals("5:00", formatClock(300))
        assertEquals("59:59", formatClock(3599))
        assertEquals("1:00:00", formatClock(3600))
        assertEquals("1:01:05", formatClock(3665))
        assertEquals("0:00", formatClock(-5))
    }

    @Test
    fun timeFormattingDoesNotFollowThePhoneLocale() {
        val before = java.util.Locale.getDefault()
        try {
            // A locale whose default digits are not 0-9.
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG"))
            assertEquals("1:01:05", formatClock(3665))
            assertEquals("5:00", formatClock(300))
            assertEquals("1 h 05 min", formatDurationShort(65 * 60))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun formatDurationShortPicksAReadableUnit() {
        assertEquals("30 s", formatDurationShort(30))
        assertEquals("45 min", formatDurationShort(45 * 60))
        assertEquals("1 h 05 min", formatDurationShort(65 * 60))
    }

    @Test
    fun setValuesReadsAndWritesByField() {
        val values = SetValues.EMPTY
            .with(FieldType.WEIGHT, 60.0)
            .with(FieldType.REPS, 8.0)
            .with(FieldType.PACE, 3.0)
        assertEquals(60.0, values[FieldType.WEIGHT]!!, 0.0)
        assertEquals(8, values.reps)
        // Speed and Pace share one stored quantity.
        assertEquals(3.0, values[FieldType.SPEED]!!, 0.0)
        assertNull(values[FieldType.DISTANCE])
        assertTrue(SetValues.EMPTY.isEmpty)
        assertTrue(!values.isEmpty)
    }

    @Test
    fun builtInLibraryMatchesThePrd() {
        val all = BuiltInExercises.ALL
        assertTrue("about 60 exercises", all.size in 55..70)
        // Names are unique ignoring case.
        assertEquals(all.size, all.map { it.name.lowercase() }.toSet().size)
        // Every category has at least one exercise and every exercise has 1 to 5 columns.
        assertEquals(Category.entries.toSet(), all.map { it.category }.toSet())
        assertTrue(all.all { it.columns.size in FieldType.MIN_COLUMNS..FieldType.MAX_COLUMNS })

        val byName = all.associateBy { it.name }
        val run = listOf(FieldType.DISTANCE, FieldType.DURATION, FieldType.SPEED)
        for (name in listOf("Running", "Treadmill run", "Walking")) {
            assertEquals(Category.CARDIO, byName.getValue(name).category)
            assertEquals(run, byName.getValue(name).columns)
        }
        for (name in listOf("Cycling", "Rowing machine")) {
            assertEquals(Category.CARDIO, byName.getValue(name).category)
            assertEquals(listOf(FieldType.DISTANCE, FieldType.DURATION), byName.getValue(name).columns)
        }
        assertEquals(listOf(FieldType.WEIGHT, FieldType.REPS), byName.getValue("Bench Press").columns)
        assertEquals(listOf(FieldType.REPS), byName.getValue("Pull-up").columns)
        assertEquals(listOf(FieldType.REPS), byName.getValue("Push-up").columns)
        assertEquals(listOf(FieldType.DURATION), byName.getValue("Plank").columns)
    }
}
