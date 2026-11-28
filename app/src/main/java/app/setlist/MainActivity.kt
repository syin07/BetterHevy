package app.setlist

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.setlist.ui.SetlistRoot
import app.setlist.ui.theme.SetlistTheme

/** The single activity (PRD 3). Everything else is Compose. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SetlistTheme {
                SetlistRoot()
            }
        }
    }
}
