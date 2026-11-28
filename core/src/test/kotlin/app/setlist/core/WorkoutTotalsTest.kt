package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkoutTotalsTest {
    @Test fun emptyIsZero() {
        assertEquals(WorkoutTotals(0, 0.0, 0.0), WorkoutTotals.of(emptyList()))
    }

    @Test fun volumeCountsOnlyDoneSetsWithWeightAndReps() {
        val t = WorkoutTotals.of(
            listOf(
                TotalsSet(true, SetValues(weightKg = 60.0, reps = 8), false),
                TotalsSet(true, SetValues(weightKg = 100.0), false),
                TotalsSet(true, SetValues(reps = 12), false),
                TotalsSet(false, SetValues(weightKg = 200.0, reps = 5), false),
            ),
        )
        assertEquals(3, t.setsCompleted)
        assertEquals(480.0, t.volumeKg, 0.0)
        assertEquals(0.0, t.distanceM, 0.0)
    }

    @Test fun distanceNeedsADistanceColumnAndADoneSet() {
        val t = WorkoutTotals.of(
            listOf(
                TotalsSet(true, SetValues(distanceM = 5000.0), true),
                TotalsSet(true, SetValues(distanceM = 3000.0), false),
                TotalsSet(false, SetValues(distanceM = 1000.0), true),
            ),
        )
        assertEquals(2, t.setsCompleted)
        assertEquals(5000.0, t.distanceM, 0.0)
        assertEquals(0.0, t.volumeKg, 0.0)
    }
}
