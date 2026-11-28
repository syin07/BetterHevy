package app.setlist.ui.history

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class TimeEditTest {
    private val utc = ZoneId.of("UTC")
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun ms(dt: LocalDateTime, zone: ZoneId) = dt.atZone(zone).toInstant().toEpochMilli()

    @Test
    fun aNewTimeOnTheSameDayStartsAtSecondZero() {
        val start = ms(LocalDateTime.of(2024, 10, 2, 7, 30, 17, 250_000_000), utc)
        assertEquals(ms(LocalDateTime.of(2024, 10, 2, 8, 5), utc), withTime(start, LocalTime.of(8, 5), utc))
    }

    @Test
    fun anUnchangedHourAndMinuteKeepSecondsAndMilliseconds() {
        val start = ms(LocalDateTime.of(2024, 10, 2, 7, 30, 17, 250_000_000), utc)
        assertEquals(start, withTime(start, LocalTime.of(7, 30), utc))
    }

    @Test
    fun aNewDateKeepsTheTimeOfDayWithSecondsAndMilliseconds() {
        val end = ms(LocalDateTime.of(2024, 10, 2, 8, 30, 17, 250_000_000), utc)
        val expected = ms(LocalDateTime.of(2024, 10, 5, 8, 30, 17, 250_000_000), utc)
        assertEquals(expected, withDate(end, LocalDate.of(2024, 10, 5), utc))
        assertEquals(end, withDate(end, LocalDate.of(2024, 10, 2), utc))
    }

    @Test
    fun aWorkoutCrossingMidnightMovesEachEndOnItsOwnDay() {
        val start = ms(LocalDateTime.of(2024, 10, 2, 23, 40, 5), utc)
        val end = ms(LocalDateTime.of(2024, 10, 3, 0, 20, 9), utc)
        // Changing the end time stays on the end's day (3 Oct).
        assertEquals(ms(LocalDateTime.of(2024, 10, 3, 0, 45), utc), withTime(end, LocalTime.of(0, 45), utc))
        // Changing the start date moves only the start.
        assertEquals(ms(LocalDateTime.of(2024, 10, 1, 23, 40, 5), utc), withDate(start, LocalDate.of(2024, 10, 1), utc))
    }

    @Test
    fun daylightSavingDaysKeepWallClockTimeAndSeconds() {
        // Berlin: clocks went forward on 31 Mar 2024 and back on 27 Oct 2024.
        val before = ms(LocalDateTime.of(2024, 3, 30, 18, 5, 33), berlin)
        assertEquals(
            ms(LocalDateTime.of(2024, 4, 1, 18, 5, 33), berlin),
            withDate(before, LocalDate.of(2024, 4, 1), berlin),
        )
        val oct = ms(LocalDateTime.of(2024, 10, 26, 6, 15, 59), berlin)
        assertEquals(
            ms(LocalDateTime.of(2024, 10, 28, 6, 15, 59), berlin),
            withDate(oct, LocalDate.of(2024, 10, 28), berlin),
        )
        // A time in the repeated hour of 27 Oct (the second 02:30): unchanged input is returned as it was.
        val repeated = ms(LocalDateTime.of(2024, 10, 27, 2, 30, 10), berlin) + 3600_000L
        assertEquals(repeated, withDate(repeated, LocalDate.of(2024, 10, 27), berlin))
        assertEquals(repeated, withTime(repeated, LocalTime.of(2, 30), berlin))
    }
}
