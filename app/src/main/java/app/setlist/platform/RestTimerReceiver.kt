package app.setlist.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.setlist.SetlistApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Receives the exact alarm set for the end of a rest (PRD 4.3). */
class RestTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as SetlistApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeoutOrNull(8_000) { container.restTimer.onElapsed() }
            } finally {
                pending.finish()
            }
        }
    }
}
