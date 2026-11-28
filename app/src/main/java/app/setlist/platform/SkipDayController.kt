package app.setlist.platform

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Ties the skip-day check and alarm together (PRD 4.8). One instance lives in the
 * AppContainer as `container.skipDay`.
 */
class SkipDayController(
    private val check: SkipDayCheck,
    private val scheduler: SkipDayScheduler,
    private val scope: CoroutineScope,
) {
    /**
     * Process start, device boot, app update, clock or time zone change: runs the check
     * once (it only posts from 20:00 on, when nothing was posted today), then schedules
     * the next alarm.
     */
    suspend fun catchUpAndSchedule() {
        try {
            check.run()
        } finally {
            scheduler.sync()
        }
    }

    /** The alarm fired: check, then schedule the next day. */
    suspend fun onAlarm() = catchUpAndSchedule()

    fun onAppStart() {
        scope.launch { catchUpAndSchedule() }
    }

    /** Call after the Settings switch was written: schedules or cancels the alarm. */
    fun onSettingChanged() {
        scope.launch { scheduler.sync() }
    }
}
