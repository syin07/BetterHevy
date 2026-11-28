package app.setlist.platform

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ties the skip-day check and alarm together (PRD 4.8). One instance lives in the
 * AppContainer as `container.skipDay`. Only the alarm ([onAlarm]) ever runs the check;
 * every other entry point only schedules or cancels the alarm and never posts.
 */
class SkipDayController(
    private val check: suspend () -> Unit,
    private val scheduler: SkipDayScheduler,
    private val scope: CoroutineScope,
) {
    /**
     * The alarm fired. The next alarm is scheduled first (and cannot be cancelled by a
     * timeout), then the check runs. Failures are logged, never thrown.
     */
    suspend fun onAlarm() {
        reschedule()
        try {
            check()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "skip-day check failed", e)
        }
    }

    /**
     * Process start, device boot, app update, clock or time zone change: schedules or
     * cancels the alarm according to the setting. Never posts.
     */
    suspend fun reschedule() {
        try {
            withContext(NonCancellable) { scheduler.sync() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "skip-day scheduling failed", e)
        }
    }

    fun onAppStart() {
        scope.launch { reschedule() }
    }

    /**
     * Schedules or cancels the alarm after the setting changed. It re-reads the setting,
     * so the write must have landed: the Settings screen calls
     * `writes.post(write = { settings.setSkipDayEnabled(x) }, then = { container.skipDay.onSettingChanged() })`.
     */
    fun onSettingChanged() {
        scope.launch { reschedule() }
    }

    private companion object {
        const val TAG = "SkipDay"
    }
}
