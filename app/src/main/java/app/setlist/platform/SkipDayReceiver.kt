package app.setlist.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.setlist.SetlistApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Receives the 20:00 alarm: runs the check, then schedules the next day. */
class SkipDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as SetlistApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                withTimeoutOrNull(8_000) { container.skipDay.onAlarm() }
            } finally {
                pending.finish()
            }
        }
    }
}
