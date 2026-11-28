package app.setlist.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.media.AudioAttributes
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.setlist.R
import app.setlist.core.Clock
import app.setlist.core.RestCountdown
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The rest countdown after a ticked set (PRD 4.3). The countdown is two settings keys (end
 * time and total length), so it is right after a restart and nothing has to keep running.
 * In the foreground the workout screen's ticker calls [onElapsed] at zero; in the background
 * an exact alarm does (decision 0007: no service, no WorkManager). Whichever comes first
 * consumes the stored countdown, so the end is signalled once.
 *
 * The keys are this phone's system bookkeeping, written directly rather than through the
 * user write queue (like the skip-day dates). All operations take one lock, so they apply
 * in the order they were called.
 */
class RestTimer(
    context: Context,
    private val settings: SettingsRepository,
    private val workouts: WorkoutRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val alarms: AlarmSetter = AndroidAlarmSetter(context),
    private val isForeground: () -> Boolean = { false },
    private val canPost: () -> Boolean = { WorkoutNotifier.defaultCanPost(context) },
    private val vibrate: () -> Unit = defaultVibrate(context),
    private val notificationId: Int = NotificationChannels.NOTIFICATION_REST_TIMER,
    private val requestCode: Int = NotificationChannels.NOTIFICATION_REST_TIMER,
    private val alarmIntent: Intent = Intent(context, RestTimerReceiver::class.java),
) {
    private val context = context.applicationContext
    private val mutex = Mutex()

    /** The stored countdown, or null when no rest is running. Not filtered by time. */
    val state: Flow<RestCountdown?> = settings.observeRestCountdown()

    private var collector: Job? = null

    /** Process start: ends a rest whose workout is gone. Never vibrates or posts. */
    fun onAppStart() {
        collector?.cancel()
        collector = scope.launch {
            workouts.activeWorkout.collect { if (it == null) onWorkoutEnded() }
        }
    }

    /** Stops following the active workout (tests that swap the container). */
    fun stop() {
        collector?.cancel()
        collector = null
    }

    /** Starts (or restarts) a countdown of [seconds]; removes a "Rest over" notification. */
    suspend fun start(seconds: Int) = mutex.withLock {
        if (seconds <= 0) return@withLock
        if (workouts.getActiveWorkout() == null) return@withLock
        cancelNotification()
        val countdown = RestCountdown.start(seconds, clock.nowMillis())
        settings.setRestCountdown(countdown)
        schedule(countdown)
    }

    /** −15 s or +15 s. Reaching zero ends the rest as if it had run out. */
    suspend fun adjust(deltaSeconds: Int) = mutex.withLock {
        val current = settings.restCountdown() ?: return@withLock
        val next = current.adjusted(deltaSeconds, clock.nowMillis())
        if (next == null) {
            // Ended by the adjustment: handled in this same critical section, so a start
            // queued meanwhile can neither be wiped nor have its alarm cancelled.
            onElapsedLocked(force = true)
        } else {
            settings.setRestCountdown(next)
            schedule(next)
        }
    }

    /** Ends the rest without a signal. */
    suspend fun skip() = mutex.withLock { clearLocked() }

    /** Finishing or discarding the workout: ends the rest, cancels the alarm and the notification. */
    suspend fun onWorkoutEnded() = mutex.withLock {
        clearLocked()
        cancelNotification()
    }

    /**
     * The countdown reached zero (the foreground ticker or the alarm). Consumes the stored
     * countdown, vibrates once, and posts "Rest over" when the app is in the background.
     * Does nothing when the countdown is gone or was moved later (a stale alarm). A countdown
     * more than [LATE_MILLIS] over is cleared silently: a late alarm must not signal late.
     */
    suspend fun onElapsed(force: Boolean = false) = mutex.withLock { onElapsedLocked(force) }

    private suspend fun onElapsedLocked(force: Boolean) {
        val current = settings.restCountdown() ?: return
        val now = clock.nowMillis()
        if (!force && !current.isOver(now)) return
        clearLocked()
        if (!force && now - current.endsAtMillis > LATE_MILLIS) return
        val workout = workouts.getActiveWorkout() ?: return
        try {
            vibrate()
        } catch (e: RuntimeException) {
            Log.e(TAG, "vibration failed", e)
        }
        if (!isForeground() && canPost()) post(workout.name)
    }

    /**
     * Drops a stored countdown that is already over without signalling: a rest that ended
     * while nobody was watching is simply gone (no late vibration). Re-checked under the lock,
     * so a countdown started meanwhile is left alone.
     */
    suspend fun discardEnded() = mutex.withLock {
        val current = settings.restCountdown() ?: return@withLock
        if (current.isOver(clock.nowMillis())) clearLocked()
    }

    /** The app came to the foreground: the "Rest over" notification is no longer needed. */
    fun onForeground() = cancelNotification()

    // For callers on the main thread: these return at once and the work runs in call order.

    fun adjustAsync(deltaSeconds: Int) = launchOrdered { adjust(deltaSeconds) }

    fun skipAsync() = launchOrdered { skip() }

    fun elapsedAsync() = launchOrdered { onElapsed() }

    fun discardEndedAsync() = launchOrdered { discardEnded() }

    private fun launchOrdered(block: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "rest timer failed", e)
            }
        }
    }

    private suspend fun clearLocked() {
        settings.clearRestCountdown()
        cancelAlarm()
    }

    private fun pendingIntent(flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        requestCode,
        alarmIntent,
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun schedule(countdown: RestCountdown) {
        val pending = pendingIntent(PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val at = countdown.endsAtMillis
        try {
            if (alarms.canScheduleExact()) alarms.setExact(at, pending) else alarms.setInexact(at, pending)
        } catch (e: SecurityException) {
            alarms.setInexact(at, pending)
        }
    }

    private fun cancelAlarm() {
        val pending = pendingIntent(PendingIntent.FLAG_NO_CREATE) ?: return
        alarms.cancel(pending)
        pending.cancel()
    }

    /** True while an alarm is registered. */
    fun isAlarmScheduled(): Boolean = pendingIntent(PendingIntent.FLAG_NO_CREATE) != null

    private fun cancelNotification() {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    @SuppressLint("MissingPermission") // canPost() checks it.
    private fun post(workoutName: String) {
        try {
            NotificationChannels.ensureCreated(context)
            NotificationManagerCompat.from(context).notify(notificationId, build(workoutName))
        } catch (e: SecurityException) {
            // Permission withdrawn between the check and the post: nothing to show.
        }
    }

    internal fun build(workoutName: String) = NotificationCompat.Builder(context, NotificationChannels.REST_TIMER)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(TITLE)
        .setContentText("Back to $workoutName")
        .setAutoCancel(true)
        .setSilent(true) // The app vibrates once itself; the channel must not buzz a second time.
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                notificationId, // request code: see ARCHITECTURE.md, UI
                WorkoutNotifier.openWorkoutIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    companion object {
        private const val TAG = "RestTimer"

        /** The exact notification title (PRD 4.3). */
        const val TITLE = "Rest over"

        const val VIBRATION_MILLIS = 500L

        /** A rest ending later than this after its end time is not signalled. */
        const val LATE_MILLIS = 30_000L

        fun defaultVibrate(context: Context): () -> Unit {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
            if (vibrator == null) return {}
            val player = object : VibratorPlayer {
                @RequiresApi(33)
                override fun vibrate(effect: VibrationEffect, attributes: VibrationAttributes) =
                    vibrator.vibrate(effect, attributes)

                @Suppress("DEPRECATION")
                override fun vibrate(effect: VibrationEffect, attributes: AudioAttributes) =
                    vibrator.vibrate(effect, attributes)
            }
            return { vibrateAlarm(player, Build.VERSION.SDK_INT) }
        }
    }
}

/** What a vibration is sent to; tests record the attributes it is asked with. */
interface VibratorPlayer {
    @RequiresApi(33)
    fun vibrate(effect: VibrationEffect, attributes: VibrationAttributes)

    fun vibrate(effect: VibrationEffect, attributes: AudioAttributes)
}

/**
 * One half-second vibration with alarm usage. Android ignores vibrations from a background
 * process unless their usage is on its allow list, and the "Rest over" notification is silent.
 */
@SuppressLint("NewApi") // The SDK level is injected so tests can reach both branches.
fun vibrateAlarm(player: VibratorPlayer, sdk: Int) {
    val effect = VibrationEffect.createOneShot(RestTimer.VIBRATION_MILLIS, VibrationEffect.DEFAULT_AMPLITUDE)
    if (sdk >= 33) {
        player.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
    } else {
        player.vibrate(
            effect,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
        )
    }
}
