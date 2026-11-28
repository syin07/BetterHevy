package app.setlist.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Consecutive weeks with a finished workout, counting back from the week of [today]. */
fun weeklyStreak(finishedWorkoutDates: Collection<LocalDate>, today: LocalDate): Int {
    fun monday(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weeks = finishedWorkoutDates.filter { !it.isAfter(today) }.map(::monday).toSet()
    var week = monday(today)
    if (week !in weeks) week = week.minusWeeks(1)
    var count = 0
    while (week in weeks) {
        count++
        week = week.minusWeeks(1)
    }
    return count
}
