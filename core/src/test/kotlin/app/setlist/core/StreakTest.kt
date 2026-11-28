package app.setlist.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class StreakTest {
    private fun d(s: String) = LocalDate.parse(s)

    // 2026-11-25 is a Wednesday; its week is Mon 11-23 to Sun 11-29.
    private val today = d("2026-11-25")

    @Test fun none() = assertEquals(0, weeklyStreak(emptyList(), today))

    @Test fun thisWeekOnly() = assertEquals(1, weeklyStreak(listOf(d("2026-11-24")), today))

    @Test fun thisWeekEmptyLastWeekCounts() =
        assertEquals(2, weeklyStreak(listOf(d("2026-11-17"), d("2026-11-10")), today))

    @Test fun gapEndsIt() =
        assertEquals(2, weeklyStreak(listOf(d("2026-11-24"), d("2026-11-17"), d("2026-11-03")), today))

    @Test fun gapRightAfterThisWeek() =
        assertEquals(1, weeklyStreak(listOf(d("2026-11-24"), d("2026-11-10")), today))

    @Test fun twoWeeksAgoOnlyIsZero() = assertEquals(0, weeklyStreak(listOf(d("2026-11-10")), today))

    @Test fun severalInOneWeekCountOnce() =
        assertEquals(1, weeklyStreak(listOf(d("2026-11-23"), d("2026-11-24"), d("2026-11-24")), today))

    @Test fun mondayAndSundayBoundaries() {
        // Sunday 11-22 belongs to the previous week, Monday 11-23 to this one.
        assertEquals(2, weeklyStreak(listOf(d("2026-11-22"), d("2026-11-23")), today))
        // Sunday today is still in the same week as Monday.
        assertEquals(1, weeklyStreak(listOf(d("2026-11-23")), d("2026-11-29")))
        // Monday today with only last Sunday: counts last week.
        assertEquals(1, weeklyStreak(listOf(d("2026-11-22")), d("2026-11-23")))
    }

    @Test fun yearBoundary() {
        // Thu 2026-01-01 sits in the week of Mon 2025-12-29.
        val dates = listOf(d("2026-01-02"), d("2025-12-30"), d("2025-12-22"), d("2025-12-15"))
        assertEquals(3, weeklyStreak(dates, d("2026-01-03")))
        assertEquals(1, weeklyStreak(listOf(d("2026-01-02"), d("2025-12-15")), d("2026-01-03")))
    }

    @Test fun futureDatesIgnored() {
        assertEquals(0, weeklyStreak(listOf(d("2026-12-01")), today))
        assertEquals(1, weeklyStreak(listOf(d("2026-11-24"), d("2026-12-01")), today))
    }
}
