package app.setlist.core

/**
 * Default name of a workout started without a routine (PRD 4.3): by start time,
 * before 12:00, 12:00 to 17:00, after 17:00.
 */
fun defaultWorkoutName(hourOfDay: Int): String = when {
    hourOfDay < 12 -> "Morning workout"
    hourOfDay < 17 -> "Afternoon workout"
    else -> "Evening workout"
}
