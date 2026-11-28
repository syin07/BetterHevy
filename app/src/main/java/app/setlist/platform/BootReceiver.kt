package app.setlist.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.setlist.SetlistApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives BOOT_COMPLETED. Starting the process is enough: SetlistApp runs
 * AppContainer.onAppStart(), which starts the notifier. The receiver stays alive
 * (goAsync) until the notifier has applied its first state, so the process is not
 * frozen before the notification is posted again.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as SetlistApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeoutOrNull(5_000) { container.workoutNotifier.awaitFirstApply() }
            } finally {
                pending.finish()
            }
        }
    }
}
