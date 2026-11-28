package app.setlist.core

/** Whether the 20:00 skip-day notification should be posted now (PRD 4.8). */
fun shouldPostSkipDay(
    enabled: Boolean,
    notificationsAllowed: Boolean,
    finishedWorkoutToday: Boolean,
    workoutActive: Boolean,
    alreadyPostedToday: Boolean,
): Boolean = enabled && notificationsAllowed && !finishedWorkoutToday && !workoutActive && !alreadyPostedToday
