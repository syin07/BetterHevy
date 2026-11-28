package app.setlist.platform

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.setlist.ui.common.appContainer
import kotlinx.coroutines.launch

/**
 * Returns a function that asks for the notification permission the first time it is
 * called (Android 13+, not yet granted), then always calls its argument. The ask is
 * recorded before the dialog opens, so it happens once whatever the answer (PRD 4.3).
 */
@Composable
fun rememberNotificationPermissionGate(): (then: () -> Unit) -> Unit {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = remember { arrayOfNulls<() -> Unit>(1) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        container.workoutNotifier.refresh()
        val then = pending[0]
        pending[0] = null
        then?.invoke()
    }

    return remember(launcher, container) {
        { then: () -> Unit ->
            val needsAsk = Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (!needsAsk) {
                then()
            } else {
                scope.launch {
                    if (container.settings.notificationPermissionAsked()) {
                        then()
                    } else {
                        pending[0] = then
                        container.writes.run { container.settings.setNotificationPermissionAsked() }
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }
}
