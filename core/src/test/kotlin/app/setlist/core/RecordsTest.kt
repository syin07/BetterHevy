package app.setlist.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class RecordsTest {
    private fun lift(w: Double, r: Int) = SetValues(weightKg = w, reps = r)

    /** Record for [set] in a second workout after one earlier workout of [first]. */
    private fun second(first: List<SetValues>, set: SetValues) =
        Records.recordFor(listOf(first), emptyList(), set)

    @Test fun heaviestWeight() {
        // 100x1 -> 1RM 100; 101x1 -> weight and 1RM both; heaviest wins by order.
        assertEquals(RecordType.HEAVIEST_WEIGHT, second(listOf(lift(100.0, 1)), lift(101.0, 1)))
    }

    @Test fun best1RmOnly() {
        // Earlier 100x5 (1RM 116.67). 90x10 -> 120 beats 1RM but not weight.
        assertEquals(RecordType.BEST_1RM, second(listOf(lift(100.0, 5)), lift(90.0, 10)))
    }

    @Test fun mostReps() {
        assertEquals(RecordType.MOST_REPS, second(listOf(SetValues(reps = 10)), SetValues(reps = 11)))
    }

    @Test fun longestDistance() {
        val first = listOf(SetValues(distanceM = 5000.0))
        assertEquals(RecordType.LONGEST_DISTANCE, second(first, SetValues(distanceM = 5001.0)))
    }

    @Test fun bestSpeedOnly() {
        val first = listOf(SetValues(distanceM = 5000.0, durationS = 1500.0)) // 3.33 m/s
        // Shorter distance, faster.
        assertEquals(RecordType.BEST_SPEED, second(first, SetValues(distanceM = 1000.0, durationS = 250.0)))
        // Stored speed wins over distance/duration.
        assertEquals(RecordType.BEST_SPEED, second(first, SetValues(speedMps = 4.0)))
        // Zero stored speed falls back to distance / duration.
        assertEquals(
            RecordType.BEST_SPEED,
            second(first, SetValues(speedMps = 0.0, distanceM = 1000.0, durationS = 200.0)),
        )
    }

    @Test fun longestDurationOnly() {
        assertEquals(RecordType.LONGEST_DURATION, second(listOf(SetValues(durationS = 60.0)), SetValues(durationS = 61.0)))
    }

    @Test fun tiesDoNotBreak() {
        assertNull(second(listOf(lift(100.0, 5)), lift(100.0, 5)))
        assertNull(second(listOf(SetValues(reps = 10)), SetValues(reps = 10)))
        assertNull(second(listOf(SetValues(durationS = 60.0)), SetValues(durationS = 60.0)))
    }

    @Test fun firstWorkoutNeverGetsOne() {
        val w = listOf(lift(50.0, 5), lift(60.0, 5), lift(70.0, 5))
        assertEquals(listOf(listOf(null, null, null)), Records.assign(listOf(w)))
        assertNull(Records.recordFor(emptyList(), w.take(2), w[2]))
    }

    @Test fun firstValueForATypeIsNotARecord() {
        // The earlier workout was weighted only; a reps-only set has no earlier MOST_REPS value.
        assertNull(second(listOf(lift(100.0, 5)), SetValues(reps = 30)))
        // Earlier run had no weight; a lift has nothing to beat.
        assertNull(second(listOf(SetValues(distanceM = 1000.0, durationS = 300.0)), lift(20.0, 5)))
    }

    @Test fun severalBrokenGivesFirstInOrder() {
        // Beats weight, 1RM and nothing else.
        assertEquals(RecordType.HEAVIEST_WEIGHT, second(listOf(lift(100.0, 5)), lift(110.0, 5)))
        // Beats distance and speed and duration is attached: distance comes before speed.
        val first = listOf(SetValues(distanceM = 1000.0, durationS = 400.0))
        assertEquals(
            RecordType.LONGEST_DISTANCE,
            second(first, SetValues(distanceM = 2000.0, durationS = 500.0)),
        )
    }

    @Test fun laterSetInSameWorkoutMustBeatEarlierOne() {
        val earlier = listOf(listOf(lift(100.0, 5)))
        val workout = listOf(lift(110.0, 5), lift(105.0, 5), lift(110.0, 5), lift(111.0, 5))
        val got = workout.indices.map { Records.recordFor(earlier, workout.take(it), workout[it]) }
        assertEquals(
            listOf(RecordType.HEAVIEST_WEIGHT, null, null, RecordType.HEAVIEST_WEIGHT),
            got,
        )
    }

    @Test fun repsOnlyVersusWeightedReps() {
        // A weighted set with many reps does not count as most reps.
        assertNull(second(listOf(SetValues(reps = 10)), lift(5.0, 50)))
        // A reps-only set does not beat weight records.
        assertNull(second(listOf(lift(100.0, 5)), SetValues(reps = 100)))
        // Reps above 12 give no 1RM, but weight can still be a record.
        assertEquals(RecordType.HEAVIEST_WEIGHT, second(listOf(lift(50.0, 15)), lift(60.0, 15)))
        assertNull(second(listOf(lift(50.0, 15)), lift(50.0, 20)))
    }

    @Test fun durationOnlyVersusRunDuration() {
        val run = listOf(SetValues(distanceM = 1000.0, durationS = 3600.0))
        assertNull(second(run, SetValues(durationS = 7200.0)))
        assertNull(second(listOf(SetValues(durationS = 60.0)), SetValues(distanceM = 1000.0, durationS = 600.0)))
    }

    @Test fun zeroAndNonFiniteIgnored() {
        val first = listOf(lift(100.0, 5))
        assertNull(second(first, lift(0.0, 5)))
        assertNull(second(first, lift(Double.NaN, 5)))
        assertNull(second(first, lift(Double.POSITIVE_INFINITY, 5)))
        assertNull(second(first, lift(-5.0, 5)))
        assertNull(second(first, lift(200.0, 0)))
        assertNull(second(listOf(SetValues(reps = 10)), SetValues(reps = 0)))
        assertNull(second(listOf(SetValues(durationS = 60.0)), SetValues(durationS = Double.POSITIVE_INFINITY)))
        // Non-finite earlier values do not become the bar.
        assertEquals(
            RecordType.HEAVIEST_WEIGHT,
            second(listOf(lift(Double.POSITIVE_INFINITY, 5), lift(50.0, 5)), lift(60.0, 5)),
        )
        // Zero distance with a duration yields no speed.
        assertNull(second(listOf(SetValues(distanceM = 100.0, durationS = 50.0)), SetValues(distanceM = 0.0, durationS = 10.0)))
    }

    @Test fun oneRepMaxRule() {
        // 1 rep: the weight itself. 12 reps: w * 1.4. 13 reps: no estimate.
        // Earlier 100x1 (1RM 100, weight 100): 71.5x12 -> 100.1 breaks 1RM only.
        assertEquals(RecordType.BEST_1RM, second(listOf(lift(100.0, 1)), lift(71.5, 12)))
        assertNull(second(listOf(lift(100.0, 1)), lift(71.5, 13)))
    }

    @Test fun assignAgreesWithRecordForOnRandomHistory() {
        val rnd = Random(42)
        fun randomSet(): SetValues = when (rnd.nextInt(5)) {
            0 -> SetValues(weightKg = rnd.nextInt(1, 20) * 5.0, reps = rnd.nextInt(0, 16))
            1 -> SetValues(reps = rnd.nextInt(1, 30))
            2 -> SetValues(distanceM = rnd.nextInt(1, 20) * 500.0, durationS = rnd.nextInt(1, 20) * 300.0)
            3 -> SetValues(durationS = rnd.nextInt(1, 20) * 30.0)
            else -> SetValues(weightKg = rnd.nextInt(1, 5) * 10.0, reps = rnd.nextInt(1, 13), speedMps = rnd.nextInt(0, 6).toDouble())
        }
        val history = List(8) { List(rnd.nextInt(1, 6)) { randomSet() } }
        val assigned = Records.assign(history)
        var nonNull = 0
        for (i in history.indices) {
            assertEquals(history[i].size, assigned[i].size)
            for (j in history[i].indices) {
                val expected = Records.recordFor(history.take(i), history[i].take(j), history[i][j])
                assertEquals("workout $i set $j", expected, assigned[i][j])
                if (expected != null) nonNull++
            }
        }
        org.junit.Assert.assertTrue(nonNull > 0)
    }

    @Test
    fun aWeightedSetWithADurationNeverGetsTheDurationRecord() {
        val first = listOf(SetValues(weightKg = 50.0, reps = 5, durationS = 30.0))
        val second = SetValues(weightKg = 50.0, reps = 5, durationS = 90.0)
        assertEquals(null, Records.recordFor(listOf(first), emptyList(), second))
    }

    @Test
    fun speedOutranksDurationWhenASetHasBothAndNoDistance() {
        val first = listOf(SetValues(durationS = 60.0, speedMps = 2.0))
        val second = SetValues(durationS = 120.0, speedMps = 3.0)
        assertEquals(RecordType.BEST_SPEED, Records.recordFor(listOf(first), emptyList(), second))
    }

    @Test fun bestsOverSets() {
        val b = Records.bests(
            listOf(lift(100.0, 5), lift(90.0, 10), SetValues(reps = 12), SetValues(distanceM = 5000.0, durationS = 1500.0)),
        )
        assertEquals(100.0, b[RecordType.HEAVIEST_WEIGHT]!!, 1e-9)
        assertEquals(120.0, b[RecordType.BEST_1RM]!!, 1e-9)
        assertEquals(12.0, b[RecordType.MOST_REPS]!!, 1e-9)
        assertEquals(5000.0, b[RecordType.LONGEST_DISTANCE]!!, 1e-9)
        assertEquals(5000.0 / 1500.0, b[RecordType.BEST_SPEED]!!, 1e-9)
        assertEquals(false, b.containsKey(RecordType.LONGEST_DURATION))
    }

    @Test fun bestsEmptyAndDurationOnly() {
        assertEquals(emptyMap<RecordType, Double>(), Records.bests(emptyList()))
        assertEquals(mapOf(RecordType.LONGEST_DURATION to 60.0), Records.bests(listOf(SetValues(durationS = 60.0))))
    }
}
