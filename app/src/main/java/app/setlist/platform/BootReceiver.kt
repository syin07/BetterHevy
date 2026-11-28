package app.setlist.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.setlist.SetlistApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIME_SET and TIMEZONE_CHANGED. Starting
 * the process is enough for the workout notifier: SetlistApp runs
 * AppContainer.onAppStart(). The receiver stays alive (goAsync) until the notifier has
 * applied its first state, so the process is not frozen before the notification is
 * posted again, and until the skip-day alarm is scheduled again (PRD 4.8). It never
 * posts the skip-day notification; only the alarm does.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as SetlistApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeoutOrNull(8_000) {
                    // The alarm first: it must not wait behind the notifier.
                    container.skipDay.reschedule()
                    container.workoutNotifier.awaitFirstApply()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
