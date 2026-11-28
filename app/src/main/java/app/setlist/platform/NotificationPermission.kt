package app.setlist.platform

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.setlist.WriteQueue
import app.setlist.data.SettingsRepository
import app.setlist.ui.common.appContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The ask-once decision (PRD 4.3), apart from the Android plumbing so it can be tested.
 * [run] asks for the permission the first time it is called on Android 13+ when it is
 * not granted, then always calls `then`.
 */
class NotificationPermissionGate(
    private val sdkInt: Int,
    private val isGranted: () -> Boolean,
    private val settings: SettingsRepository,
    private val writes: WriteQueue,
    private val requestPermission: (onResult: (Boolean) -> Unit) -> Unit,
    private val refresh: () -> Unit,
) {
    @Volatile
    private var asked = false

    suspend fun run(then: () -> Unit) {
        if (sdkInt < 33 || isGranted()) return then()
        if (asked) return then()
        val stored = try {
            settings.notificationPermissionAsked()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            true // Cannot tell: do not nag, do not block the start.
        }
        // Checked again: a second call may have asked while this one was reading.
        if (stored || asked) return then()
        // In memory first: the write below is only queued, so a fast second call
        // would otherwise still read "not asked" from the database.
        asked = true
        // Recorded before the dialog opens, so it is asked once whatever the answer.
        // Through the queue: a failure reaches the snackbar and never blocks the start.
        writes.post { settings.setNotificationPermissionAsked() }
        requestPermission {
            refresh()
            then()
        }
    }
}

/**
 * Returns a function that asks for the notification permission the first time it is
 * called, then always calls its argument. [onResumeAfterRecreation] runs instead if the
 * activity was recreated while the dialog was up (the original continuation is lost).
 */
@Composable
fun rememberNotificationPermissionGate(onResumeAfterRecreation: () -> Unit = {}): (then: () -> Unit) -> Unit {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var startPending by rememberSaveable { mutableStateOf(false) }
    val resume by rememberUpdatedState(onResumeAfterRecreation)
    val callback = remember { arrayOfNulls<(Boolean) -> Unit>(1) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val live = callback[0]
        callback[0] = null
        if (live != null) {
            live(granted)
        } else {
            container.workoutNotifier.refresh()
            if (startPending) {
                startPending = false
                resume()
            }
        }
    }

    val gate = remember(launcher, container) {
        NotificationPermissionGate(
            sdkInt = Build.VERSION.SDK_INT,
            isGranted = {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            },
            settings = container.settings,
            writes = container.writes,
            requestPermission = { onResult ->
                startPending = true
                callback[0] = onResult
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            refresh = { container.workoutNotifier.refresh() },
        )
    }

    return { then ->
        scope.launch {
            gate.run {
                startPending = false
                then()
            }
        }
    }
}
