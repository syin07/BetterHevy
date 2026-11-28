package app.setlist.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.setlist.MainActivity
import app.setlist.R
import app.setlist.core.Clock
import app.setlist.core.shouldPostSkipDay
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * The 20:00 decision (PRD 4.8), apart from the alarm plumbing so it can be tested with
 * a controllable clock. [run] posts the notification when every condition holds.
 */
class SkipDayCheck(
    context: Context,
    private val settings: SettingsRepository,
    private val workouts: WorkoutRepository,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val canPost: () -> Boolean = { WorkoutNotifier.defaultCanPost(context) },
    private val notificationId: Int = NotificationChannels.NOTIFICATION_SKIP_DAY,
) {
    private val context = context.applicationContext
    private val mutex = Mutex()

    /**
     * The once-a-day decision, made by the 20:00 alarm and nothing else (PRD 4.8). Runs at
     * or after 20:00 only; the first such run of a local day decides (post or not) and
     * records the day as evaluated, so later runs the same day do nothing. Starting the
     * app, a reboot or switching the setting never decide. If the phone was off at
     * 20:00, that day simply gets no notification. Returns true when it posted.
     */
    suspend fun run(): Boolean = mutex.withLock {
        val now = Instant.ofEpochMilli(clock.nowMillis()).atZone(zone())
        // An alarm delivered late, after midnight, must not decide for the wrong day.
        if (now.toLocalTime() < TRIGGER_TIME) return false
        val today = now.toLocalDate()
        if (settings.skipDayLastEvaluated() == today) return false
        val enabled = settings.skipDayEnabled()
        val from = today.atStartOfDay(now.zone).toInstant().toEpochMilli()
        val until = today.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
        val finishedToday = workouts.hasFinishedWorkoutBetween(from, until)
        val active = workouts.getActiveWorkout() != null
        val alreadyPosted = settings.skipDayLastPosted() == today
        val allowed = canPost()
        settings.setSkipDayLastEvaluated(today)
        if (!shouldPostSkipDay(enabled, allowed, finishedToday, active, alreadyPosted)) return false
        if (!post()) return false
        settings.setSkipDayLastPosted(today)
        true
    }

    @SuppressLint("MissingPermission") // canPost() checks it.
    private fun post(): Boolean = try {
        NotificationChannels.ensureCreated(context)
        NotificationManagerCompat.from(context).notify(notificationId, build())
        true
    } catch (e: SecurityException) {
        false // Permission withdrawn between the check and the post.
    }

    internal fun build() = NotificationCompat.Builder(context, NotificationChannels.REMINDERS)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(TEXT) // The sentence once; the system header shows the app name.
        .setAutoCancel(true)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                notificationId, // request code: see ARCHITECTURE.md, UI
                openHomeIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    companion object {
        /** The exact notification text (PRD 4.8). */
        const val TEXT = "did ur fatass skip today?"

        val TRIGGER_TIME: LocalTime = LocalTime.of(20, 0)

        fun openHomeIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_HOME)
    }
}
