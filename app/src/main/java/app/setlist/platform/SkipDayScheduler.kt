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

/** The slice of AlarmManager the scheduler uses, so tests can observe it. */
interface AlarmSetter {
    fun canScheduleExact(): Boolean
    fun setExact(atMillis: Long, pending: PendingIntent)
    fun setInexact(atMillis: Long, pending: PendingIntent)
    fun cancel(pending: PendingIntent)
}

class AndroidAlarmSetter(context: Context) : AlarmSetter {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    override fun canScheduleExact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    override fun setExact(atMillis: Long, pending: PendingIntent) =
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)

    override fun setInexact(atMillis: Long, pending: PendingIntent) =
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)

    override fun cancel(pending: PendingIntent) = alarms.cancel(pending)
}

/** Owns the one alarm for the next 20:00 local time (PRD 4.8). No service, no server. */
class SkipDayScheduler(
    context: Context,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val requestCode: Int = NotificationChannels.NOTIFICATION_SKIP_DAY,
    private val alarms: AlarmSetter = AndroidAlarmSetter(context),
    private val intent: Intent = Intent(context, SkipDayReceiver::class.java),
) {
    private val context = context.applicationContext

    private fun pendingIntent(flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Registers the alarm for the next 20:00. Replaces the previous one, so it is idempotent. */
    fun schedule() {
        val now = Instant.ofEpochMilli(clock.nowMillis()).atZone(zone())
        val at = nextTrigger(now).toInstant().toEpochMilli()
        val pending = pendingIntent(PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if (alarms.canScheduleExact()) alarms.setExact(at, pending) else alarms.setInexact(at, pending)
        } catch (e: SecurityException) {
            alarms.setInexact(at, pending)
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
