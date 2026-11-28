package app.setlist

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.setlist.ui.SetlistRoot
import app.setlist.ui.theme.SetlistTheme

/** The single activity (PRD 3). Everything else is Compose. */
class MainActivity : ComponentActivity() {
    /** Where a notification tap asked to go; consumed by [SetlistRoot]. */
    private var openRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openRequest = intent?.getStringExtra(EXTRA_OPEN)
        setContent {
            SetlistTheme {
                SetlistRoot(openRequest = openRequest, onOpenRequestHandled = { openRequest = null })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Recovers a swiped-away notification or a permission granted in system Settings.
        val app = applicationContext as SetlistApp
        app.activityResumed = true
        app.container.workoutNotifier.refresh()
        // A "Rest over" notification is no use once the app is in front.
        app.container.restTimer.onForeground()
    }

    override fun onPause() {
        (applicationContext as SetlistApp).activityResumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN)?.let { openRequest = it }
    }

    companion object {
        /** Intent extra naming the screen a notification opens. */
        const val EXTRA_OPEN = "app.setlist.OPEN"

        /** Open the active workout (falls back to Home if none is active). */
        const val OPEN_WORKOUT = "workout"

        /** Open the Home tab. */
        const val OPEN_HOME = "home"
    }
}
