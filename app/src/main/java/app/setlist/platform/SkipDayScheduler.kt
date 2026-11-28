package app.setlist.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.setlist.core.Clock
import app.setlist.data.SettingsRepository
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Owns the one alarm for the next 20:00 local time (PRD 4.8). No service, no server. */
class SkipDayScheduler(
    context: Context,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val requestCode: Int = NotificationChannels.NOTIFICATION_SKIP_DAY,
) {
    private val context = context.applicationContext
    private val alarms = this.context.getSystemService(AlarmManager::class.java)

    private fun pendingIntent(flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, SkipDayReceiver::class.java),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Registers the alarm for the next 20:00. Replaces the previous one, so it is idempotent. */
    fun schedule() {
        val now = Instant.ofEpochMilli(clock.nowMillis()).atZone(zone())
        val at = nextTrigger(now).toInstant().toEpochMilli()
        val pending = pendingIntent(PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        try {
            if (exact) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    /** Removes the alarm. */
    fun cancel() {
        val pending = pendingIntent(PendingIntent.FLAG_NO_CREATE) ?: return
        alarms.cancel(pending)
        pending.cancel()
    }

    /** True while an alarm is registered. */
    fun isScheduled(): Boolean = pendingIntent(PendingIntent.FLAG_NO_CREATE) != null

    /** Schedules when the setting is on, cancels when it is off. */
    suspend fun sync() {
        if (settings.skipDayEnabled()) schedule() else cancel()
    }

    companion object {
        /**
         * Today at 20:00 if [now] is before it, otherwise tomorrow at 20:00. Works on local
         * dates, so the result is 20:00 local across daylight-saving changes.
         */
        fun nextTrigger(now: ZonedDateTime): ZonedDateTime {
            val today = now.toLocalDate().atTime(SkipDayCheck.TRIGGER_TIME).atZone(now.zone)
            if (now.isBefore(today)) return today
            return now.toLocalDate().plusDays(1).atTime(SkipDayCheck.TRIGGER_TIME).atZone(now.zone)
        }
    }
}
