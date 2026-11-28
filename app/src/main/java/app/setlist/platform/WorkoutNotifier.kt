package app.setlist.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.setlist.MainActivity
import app.setlist.R
import app.setlist.data.WorkoutRepository
import app.setlist.data.model.Workout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Keeps one ongoing notification in step with the active workout (PRD 4.3): name as
 * title, a chronometer counting up from the start time. The system draws the
 * chronometer, so no service or periodic update is needed. Without permission nothing
 * is posted and nothing fails.
 */
class WorkoutNotifier(
    context: Context,
    private val workouts: WorkoutRepository,
    private val scope: CoroutineScope,
    private val canPost: () -> Boolean = { defaultCanPost(context) },
    private val notificationId: Int = NotificationChannels.NOTIFICATION_WORKOUT,
) {
    private val context = context.applicationContext
    private val latest = AtomicReference<Workout?>(null)
    private val lock = Any()

    /** Starts following the active workout. Call once. */
    fun start() {
        scope.launch {
            workouts.activeWorkout.collect { workout ->
                latest.set(workout)
                apply()
                firstApply.complete(Unit)
            }
        }
    }

    private val firstApply = CompletableDeferred<Unit>()

    /** Suspends until the first state has been applied after [start]. */
    suspend fun awaitFirstApply() = firstApply.await()

    /** Re-evaluates at once, for example after the permission dialog closed. */
    fun refresh() {
        scope.launch {
            // Before the first value there is nothing to decide, and cancelling would
            // flicker a notification that is still showing from before the restart.
            if (!firstApply.isCompleted) return@launch
            apply()
        }
    }

    @SuppressLint("MissingPermission") // canPost() checks it.
    private fun apply() {
        synchronized(lock) {
            try {
                val manager = NotificationManagerCompat.from(context)
                val workout = latest.get()
                if (workout == null || !workout.isActive || !canPost()) {
                    manager.cancel(notificationId)
                } else {
                    NotificationChannels.ensureCreated(context)
                    manager.notify(notificationId, build(workout))
                }
            } catch (e: SecurityException) {
                // Permission withdrawn between the check and the post: nothing to show.
            }
        }
    }

    internal fun build(workout: Workout): Notification {
        val pending = PendingIntent.getActivity(
            context,
            notificationId, // request code: see ARCHITECTURE.md, UI
            openWorkoutIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, NotificationChannels.WORKOUT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(workout.name)
            .setUsesChronometer(true)
            .setWhen(workout.startedAt)
            .setShowWhen(true)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setContentIntent(pending)
            .build()
    }

    companion object {
        /** The intent a tap on the notification fires. */
        fun openWorkoutIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_WORKOUT)

        /** True when the permission (Android 13+) is granted and notifications are enabled. */
        fun defaultCanPost(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            return NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }
}
