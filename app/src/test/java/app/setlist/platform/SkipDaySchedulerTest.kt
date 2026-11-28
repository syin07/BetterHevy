package app.setlist.platform

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SkipDaySchedulerTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val utc = ZoneId.of("UTC")

    private fun at(zone: ZoneId, y: Int, m: Int, d: Int, h: Int, min: Int = 0, s: Int = 0) =
        ZonedDateTime.of(LocalDateTime.of(y, m, d, h, min, s), zone)

    private fun assertNext(expected: ZonedDateTime, now: ZonedDateTime) {
        val next = SkipDayScheduler.nextTrigger(now)
        assertEquals(expected, next)
        assertEquals(20, next.hour)
        assertEquals(0, next.minute)
    }

    @Test
    fun beforeTwentyIsToday() = assertNext(at(utc, 2026, 5, 10, 20), at(utc, 2026, 5, 10, 7, 30))

    @Test
    fun justBeforeTwentyIsToday() = assertNext(at(utc, 2026, 5, 10, 20), at(utc, 2026, 5, 10, 19, 59, 59))

    @Test
    fun exactlyTwentyIsTomorrow() = assertNext(at(utc, 2026, 5, 11, 20), at(utc, 2026, 5, 10, 20))

    @Test
    fun afterTwentyIsTomorrow() = assertNext(at(utc, 2026, 5, 11, 20), at(utc, 2026, 5, 10, 23, 30))

    @Test
    fun midnightIsToday() = assertNext(at(utc, 2026, 5, 11, 20), at(utc, 2026, 5, 11, 0))

    @Test
    fun lastDayOfMonth() = assertNext(at(utc, 2026, 7, 1, 20), at(utc, 2026, 6, 30, 21))

    @Test
    fun lastDayOfYear() = assertNext(at(utc, 2027, 1, 1, 20), at(utc, 2026, 12, 31, 22))

    @Test
    fun leapDay() = assertNext(at(utc, 2028, 2, 29, 20), at(utc, 2028, 2, 28, 20, 1))

    @Test
    fun springForwardStaysAtTwentyLocal() {
        // Europe/Berlin springs forward on 2026-03-29: that day is 23 hours long.
        val from = at(berlin, 2026, 3, 28, 21)
        val next = SkipDayScheduler.nextTrigger(from)
        assertEquals(at(berlin, 2026, 3, 29, 20), next)
        assertEquals(23 * 3600L - 3600L, next.toEpochSecond() - from.toEpochSecond())
    }

    @Test
    fun springForwardDayItself() = assertNext(at(berlin, 2026, 3, 29, 20), at(berlin, 2026, 3, 29, 3, 30))

    @Test
    fun afterSpringForwardTwentyIsNextDay() = assertNext(at(berlin, 2026, 3, 30, 20), at(berlin, 2026, 3, 29, 20, 0, 1))

    @Test
    fun fallBackStaysAtTwentyLocal() {
        // Europe/Berlin falls back on 2026-10-25: that day is 25 hours long.
        val from = at(berlin, 2026, 10, 24, 21)
        val next = SkipDayScheduler.nextTrigger(from)
        assertEquals(at(berlin, 2026, 10, 25, 20), next)
        assertEquals(24 * 3600L, next.toEpochSecond() - from.toEpochSecond())
    }

    @Test
    fun fallBackDayItself() = assertNext(at(berlin, 2026, 10, 25, 20), at(berlin, 2026, 10, 25, 1))

    @Test
    fun afterFallBackTwentyIsNextDay() = assertNext(at(berlin, 2026, 10, 26, 20), at(berlin, 2026, 10, 25, 20, 30))
}
