package app.setlist

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ApplicationProvider
import app.setlist.core.Clock
import app.setlist.core.DistanceUnit
import app.setlist.core.WeightUnit
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.runBlocking

/** Shared helpers for emulator tests. */
object TestSupport {
    val app: SetlistApp get() = ApplicationProvider.getApplicationContext()

    /**
     * Puts the installed app back to a fresh-install state: every table emptied and
     * the built-in exercise library seeded again. Call from @Before in UI tests,
     * before launching the activity.
     */
    fun resetApp() = runBlocking {
        val container = app.container
        container.writes.run {
            // A rest and its alarm from an earlier test must not fire inside this one.
            container.restTimer.onWorkoutEnded()
            container.database.clearAllTables()
            container.exercises.seedBuiltInsIfNeeded()
            // UI tests must never meet the system permission dialog.
            container.settings.setNotificationPermissionAsked()
            // UI tests must not depend on the emulator's locale.
            container.settings.setWeightUnit(WeightUnit.KG)
            container.settings.setDistanceUnit(DistanceUnit.KM)
        }
    }

    /** A throwaway database for repository tests. Close it in @After. */
    fun inMemoryDatabase(): SetlistDatabase = SetlistDatabase.inMemory(app)
}

/** A clock tests can move. */
class FakeClock(var now: Long = 1_750_000_000_000L) : Clock {
    override fun nowMillis(): Long = now

    fun advanceSeconds(seconds: Long) {
        now += seconds * 1000
    }
}

fun ComposeTestRule.waitForTag(tag: String, timeoutMillis: Long = 10_000) =
    waitFor(hasTestTag(tag), timeoutMillis)

fun ComposeTestRule.waitFor(matcher: SemanticsMatcher, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
}

fun ComposeTestRule.waitUntilGone(matcher: SemanticsMatcher, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) { onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
}
