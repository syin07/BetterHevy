package app.setlist.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives BOOT_COMPLETED. Starting the process is enough: SetlistApp runs
 * AppContainer.onAppStart(), which starts the notifier and posts the notification
 * again if a workout is in progress.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
