package app.setlist.ui.history

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * [ms] moved to [date], keeping its time of day to the millisecond. The same date gives
 * back [ms] itself, which also keeps the right side of a daylight-saving overlap.
 */
internal fun withDate(ms: Long, date: LocalDate, zone: ZoneId): Long {
    val current = Instant.ofEpochMilli(ms).atZone(zone)
    if (current.toLocalDate() == date) return ms
    return current.toLocalTime().atDate(date).atZone(zone).toInstant().toEpochMilli()
}

/**
 * [ms] moved to [time] on the same day. If hour and minute are unchanged the instant is
 * returned as it was, seconds and milliseconds included; a changed time starts at second zero.
 */
internal fun withTime(ms: Long, time: LocalTime, zone: ZoneId): Long {
    val current = Instant.ofEpochMilli(ms).atZone(zone)
    if (current.hour == time.hour && current.minute == time.minute) return ms
    return time.atDate(current.toLocalDate()).atZone(zone).toInstant().toEpochMilli()
}
