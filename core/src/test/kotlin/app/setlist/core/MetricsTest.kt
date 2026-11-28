package app.setlist.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsTest {
    private val eps = 1e-9
    private fun s(w: Double? = null, r: Int? = null, d: Double? = null, t: Double? = null, sp: Double? = null) =
        SetValues(weightKg = w, reps = r, distanceM = d, durationS = t, speedMps = sp)

    private fun v(m: Metric, vararg sets: SetValues) = Metrics.value(m, sets.toList())

    @Test fun epley() {
        assertEquals(100.0, Metrics.estimatedOneRepMax(100.0, 1)!!, eps)
        assertEquals(100.0 * (1 + 2 / 30.0), Metrics.estimatedOneRepMax(100.0, 2)!!, eps)
        assertEquals(133.3333333333, Metrics.estimatedOneRepMax(100.0, 10)!!, 1e-6)
        assertEquals(140.0, Metrics.estimatedOneRepMax(100.0, 12)!!, eps)
        assertNull(Metrics.estimatedOneRepMax(100.0, 13))
        assertNull(Metrics.estimatedOneRepMax(100.0, 0))
        assertNull(Metrics.estimatedOneRepMax(null, 5))
        assertNull(Metrics.estimatedOneRepMax(100.0, null))
        assertEquals(0.0, Metrics.estimatedOneRepMax(0.0, 5)!!, eps)
        assertNull(Metrics.estimatedOneRepMax(Double.NaN, 5))
        assertNull(Metrics.estimatedOneRepMax(-5.0, 5))
    }

    @Test fun strengthWorkoutAllMetrics() {
        val a = arrayOf(s(w = 100.0, r = 10), s(w = 80.0, r = 8), s(w = 60.0, r = 15))
        assertEquals(133.3333333333, v(Metric.ESTIMATED_1RM, *a)!!, 1e-6)
        assertEquals(100.0, v(Metric.HEAVIEST_WEIGHT, *a)!!, eps)
        assertEquals(1000.0 + 640.0 + 900.0, v(Metric.VOLUME, *a)!!, eps)
        assertEquals(15.0, v(Metric.MOST_REPS, *a)!!, eps)
        assertEquals(33.0, v(Metric.TOTAL_REPS, *a)!!, eps)
    }

    @Test fun over12RepsIgnoredForEstimateOnly() {
        val only = listOf(s(w = 50.0, r = 20))
        assertNull(Metrics.value(Metric.ESTIMATED_1RM, only))
        assertEquals(1000.0, Metrics.value(Metric.VOLUME, only)!!, eps)
        assertEquals(20.0, Metrics.value(Metric.MOST_REPS, only)!!, eps)
        val mixed = listOf(s(w = 50.0, r = 20), s(w = 90.0, r = 1))
        assertEquals(90.0, Metrics.value(Metric.ESTIMATED_1RM, mixed)!!, eps)
    }

    @Test fun heaviestWeightWithoutReps() {
        assertEquals(40.0, v(Metric.HEAVIEST_WEIGHT, s(w = 40.0), s(w = 20.0))!!, eps)
        assertNull(v(Metric.VOLUME, s(w = 40.0)))
    }

    @Test fun repsOnly() {
        val a = arrayOf(s(r = 10), s(r = 12), s(r = 8))
        assertEquals(12.0, v(Metric.MOST_REPS, *a)!!, eps)
        assertEquals(30.0, v(Metric.TOTAL_REPS, *a)!!, eps)
        assertNull(v(Metric.ESTIMATED_1RM, *a))
        assertNull(v(Metric.VOLUME, *a))
    }

    @Test fun distanceOnly() {
        val a = arrayOf(s(d = 1000.0), s(d = 500.0))
        assertEquals(1500.0, v(Metric.TOTAL_DISTANCE, *a)!!, eps)
        assertEquals(1000.0, v(Metric.LONGEST_DISTANCE, *a)!!, eps)
        assertNull(v(Metric.BEST_SPEED, *a))
        assertNull(v(Metric.AVERAGE_SPEED, *a))
        assertNull(v(Metric.TOTAL_DURATION, *a))
    }

    @Test fun distanceWithDuration() {
        val a = arrayOf(s(d = 1000.0, t = 200.0), s(d = 1000.0, t = 250.0))
        assertEquals(5.0, v(Metric.BEST_SPEED, *a)!!, eps)
        assertEquals(2000.0 / 450.0, v(Metric.AVERAGE_SPEED, *a)!!, eps)
        assertEquals(450.0, v(Metric.TOTAL_DURATION, *a)!!, eps)
        assertEquals(2000.0, v(Metric.TOTAL_DISTANCE, *a)!!, eps)
    }

    @Test fun storedSpeedWinsAndSpeedWithoutDuration() {
        assertEquals(3.0, Metrics.speedOf(s(d = 1000.0, t = 200.0, sp = 3.0))!!, eps)
        assertEquals(5.0, Metrics.speedOf(s(d = 1000.0, t = 200.0, sp = 0.0))!!, eps)
        assertNull(Metrics.speedOf(s(d = 1000.0, t = 0.0)))
        assertNull(Metrics.speedOf(s(d = 1000.0)))
        // Set 1: 1000 m at 2 m/s -> 500 s. Set 2: 600 m in 200 s -> 3 m/s.
        val a = arrayOf(s(d = 1000.0, sp = 2.0), s(d = 600.0, t = 200.0))
        assertEquals(3.0, v(Metric.BEST_SPEED, *a)!!, eps)
        assertEquals(1600.0 / 700.0, v(Metric.AVERAGE_SPEED, *a)!!, eps)
        assertEquals(700.0, v(Metric.TOTAL_DURATION, *a)!!, eps)
    }

    @Test fun durationOnly() {
        val a = arrayOf(s(t = 60.0), s(t = 90.0))
        assertEquals(90.0, v(Metric.LONGEST_DURATION, *a)!!, eps)
        assertEquals(150.0, v(Metric.TOTAL_DURATION, *a)!!, eps)
    }

    @Test fun emptyAndBadInputs() {
        for (m in Metric.values()) assertNull(m.name, Metrics.value(m, emptyList()))
        val bad = listOf(
            s(w = Double.NaN, r = -1, d = Double.POSITIVE_INFINITY, t = -5.0, sp = Double.NaN),
            s(w = -1.0, d = Double.NEGATIVE_INFINITY, t = Double.NaN),
        )
        for (m in Metric.values()) assertNull(m.name, Metrics.value(m, bad))
        assertEquals(emptyList<Metric>(), Metrics.available(bad))
        assertEquals(emptyList<Metric>(), Metrics.available(emptyList()))
        assertNull(Metrics.speedOf(s(d = 10.0, t = Double.NaN)))
    }

    private val strength4 = listOf(Metric.ESTIMATED_1RM, Metric.HEAVIEST_WEIGHT, Metric.VOLUME, Metric.MOST_REPS)
    private val distTime4 =
        listOf(Metric.BEST_SPEED, Metric.AVERAGE_SPEED, Metric.TOTAL_DISTANCE, Metric.TOTAL_DURATION)

    @Test fun availableTable() {
        assertEquals(strength4, Metrics.available(listOf(s(w = 50.0, r = 5))))
        assertEquals(listOf(Metric.MOST_REPS, Metric.TOTAL_REPS), Metrics.available(listOf(s(r = 5))))
        assertEquals(distTime4, Metrics.available(listOf(s(d = 100.0, t = 20.0))))
        assertEquals(distTime4, Metrics.available(listOf(s(d = 100.0, sp = 2.0))))
        assertEquals(
            listOf(Metric.TOTAL_DISTANCE, Metric.LONGEST_DISTANCE),
            Metrics.available(listOf(s(d = 100.0))),
        )
        assertEquals(
            listOf(Metric.LONGEST_DURATION, Metric.TOTAL_DURATION),
            Metrics.available(listOf(s(t = 30.0))),
        )
    }

    @Test fun availableDefaultsAreFirst() {
        assertEquals(Metric.ESTIMATED_1RM, Metrics.available(listOf(s(w = 1.0, r = 1))).first())
        assertEquals(Metric.MOST_REPS, Metrics.available(listOf(s(r = 1))).first())
        assertEquals(Metric.BEST_SPEED, Metrics.available(listOf(s(d = 1.0, t = 1.0))).first())
        assertEquals(Metric.TOTAL_DISTANCE, Metrics.available(listOf(s(d = 1.0))).first())
        assertEquals(Metric.LONGEST_DURATION, Metrics.available(listOf(s(t = 1.0))).first())
    }

    @Test fun availableMixAndNoDuplicates() {
        val mixed = Metrics.available(listOf(s(w = 50.0, r = 5), s(t = 30.0)))
        assertEquals(strength4 + listOf(Metric.LONGEST_DURATION, Metric.TOTAL_DURATION), mixed)
        assertEquals(listOf(Metric.MOST_REPS, Metric.TOTAL_REPS), Metrics.available(listOf(s(w = 50.0), s(r = 5))))
        val withDist = Metrics.available(listOf(s(r = 5), s(d = 100.0), s(t = 30.0)))
        assertEquals(
            listOf(Metric.MOST_REPS, Metric.TOTAL_REPS, Metric.TOTAL_DISTANCE, Metric.LONGEST_DISTANCE),
            withDist,
        )
        val all = Metrics.available(listOf(s(w = 50.0, r = 5), s(d = 100.0, t = 20.0)))
        assertEquals(strength4 + distTime4, all)
        assertEquals(all.size, all.toSet().size)
    }

    private fun ms(z: ZoneId, y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(z).toInstant().toEpochMilli()

    private val utc = ZoneOffset.UTC

    @Test fun weeklyReturnsExactlyWeeksOldestFirst() {
        val r = weeklyTotals(emptyList(), LocalDate.of(2025, 1, 2), utc)
        assertEquals(12, r.size)
        assertEquals(LocalDate.of(2024, 12, 30), r.last().weekStart)
        assertEquals(LocalDate.of(2024, 10, 14), r.first().weekStart)
        assertTrue(r.all { it.workouts == 0 && it.totalSeconds == 0L })
        assertEquals(3, weeklyTotals(emptyList(), LocalDate.of(2025, 1, 2), utc, 3).size)
    }

    @Test fun mondayAndSundayOfSameWeekAndEmptyMiddle() {
        val today = LocalDate.of(2025, 1, 2)
        val mon = ms(utc, 2024, 12, 30, 0, 0)
        val sun = ms(utc, 2025, 1, 5, 23, 59)
        val older = ms(utc, 2024, 12, 2, 10, 0)
        val w = listOf(mon to mon + 3_600_000L, sun to sun + 1_800_000L, older to older + 60_000L)
        val r = weeklyTotals(w, today, utc).associateBy { it.weekStart }
        assertEquals(WeekTotal(LocalDate.of(2024, 12, 30), 2, 5400L), r[LocalDate.of(2024, 12, 30)])
        assertEquals(WeekTotal(LocalDate.of(2024, 12, 2), 1, 60L), r[LocalDate.of(2024, 12, 2)])
        assertEquals(WeekTotal(LocalDate.of(2024, 12, 16), 0, 0L), r[LocalDate.of(2024, 12, 16)])
    }

    @Test fun todayOnMondayAndSunday() {
        assertEquals(
            LocalDate.of(2025, 1, 6),
            weeklyTotals(emptyList(), LocalDate.of(2025, 1, 6), utc).last().weekStart,
        )
        val r = weeklyTotals(emptyList(), LocalDate.of(2025, 1, 12), utc)
        assertEquals(LocalDate.of(2025, 1, 6), r.last().weekStart)
        assertEquals(LocalDate.of(2024, 10, 21), r.first().weekStart)
    }

    @Test fun zoneShiftsWeek() {
        // Sunday 2025-01-05 23:30 UTC is Monday 2025-01-06 08:30 in Tokyo.
        val t = ms(utc, 2025, 1, 5, 23, 30)
        val inUtc = weeklyTotals(listOf(t to t + 1000), LocalDate.of(2025, 1, 8), utc)
        assertEquals(LocalDate.of(2025, 1, 6), inUtc.last().weekStart)
        assertEquals(0, inUtc.last().workouts)
        assertEquals(1, inUtc[inUtc.size - 2].workouts)
        val tokyo = weeklyTotals(listOf(t to t + 1000), LocalDate.of(2025, 1, 8), ZoneId.of("Asia/Tokyo"))
        assertEquals(1, tokyo.last().workouts)
        assertEquals(0, tokyo[tokyo.size - 2].workouts)
    }

    @Test fun outOfRangeAndBackwardsEnd() {
        val today = LocalDate.of(2025, 1, 2)
        val future = ms(utc, 2025, 1, 6, 9, 0)
        val ancient = ms(utc, 2024, 9, 1, 9, 0)
        val back = ms(utc, 2025, 1, 1, 9, 0)
        val r = weeklyTotals(
            listOf(future to future + 1000, ancient to ancient + 1000, back to back - 5000),
            today,
            utc,
        )
        assertEquals(1, r.sumOf { it.workouts })
        assertEquals(WeekTotal(LocalDate.of(2024, 12, 30), 1, 0L), r.last())
    }

    @Test
    fun estimatedOneRepMaxIsTheBestEstimateNotTheHeaviestSetsEstimate() {
        val sets = listOf(
            SetValues(weightKg = 100.0, reps = 1),
            SetValues(weightKg = 95.0, reps = 10),
        )
        assertEquals(95.0 * (1 + 10 / 30.0), Metrics.value(Metric.ESTIMATED_1RM, sets)!!, 1e-9)
        assertEquals(100.0, Metrics.value(Metric.HEAVIEST_WEIGHT, sets)!!, 1e-9)
    }

    @Test
    fun aZeroDurationDoesNotOfferSpeedMetrics() {
        val sets = listOf(SetValues(distanceM = 1000.0, durationS = 0.0))
        assertEquals(listOf(Metric.TOTAL_DISTANCE, Metric.LONGEST_DISTANCE), Metrics.available(sets))
    }

    @Test
    fun theOneRepMaxLabelUsesThePrdWording() {
        assertEquals("Estimated one-rep max", Metric.ESTIMATED_1RM.label)
    }
}
