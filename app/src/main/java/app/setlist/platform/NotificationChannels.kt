package app.setlist.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Channel ids and fixed notification ids (PRD 4.3). The ids are never changed. */
object NotificationChannels {
    /** Ongoing workout notification: low importance, silent. */
    const val WORKOUT = "workout"

    /** Rest timer end: high importance, vibration. */
    const val REST_TIMER = "rest_timer"

    /** Skip-day reminders: default importance. */
    const val REMINDERS = "reminders"

    const val NOTIFICATION_WORKOUT = 1
    const val NOTIFICATION_REST_TIMER = 2
    const val NOTIFICATION_SKIP_DAY = 3

    /** Creates the channels. Safe to call any number of times. */
    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val workout = NotificationChannel(WORKOUT, "Workout in progress", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows the active workout and its elapsed time"
            setSound(null, null)
            enableVibration(false)
        }
        val rest = NotificationChannel(REST_TIMER, "Rest timer", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alerts you when a rest period ends"
            enableVibration(true)
        }
        val reminders = NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Reminders to train"
        }
        manager.createNotificationChannels(listOf(workout, rest, reminders))
    }
}
