package app.setlist.platform

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.ui.common.TestTags
import app.setlist.waitFor
import app.setlist.waitForTag
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The workout notification through the real screens, with and without permission. */
@RunWith(AndroidJUnit4::class)
class NoPermissionFlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestSupport.app.container
    private val manager = TestSupport.app.getSystemService(NotificationManager::class.java)

    private fun posted() =
        manager.activeNotifications.firstOrNull { it.id == NotificationChannels.NOTIFICATION_WORKOUT }

    @Before
    fun setUp() {
        TestSupport.resetApp()
        manager.cancel(NotificationChannels.NOTIFICATION_WORKOUT)
    }

    @After
    fun tearDown() {
        container.canPostOverride = null
        finishMainActivities()
        TestSupport.resetApp()
        manager.cancel(NotificationChannels.NOTIFICATION_WORKOUT)
    }

    /** Closes activities started outside an ActivityScenario (the notification tap). */
    private fun finishMainActivities() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            listOf(Stage.RESUMED, Stage.PAUSED, Stage.STOPPED)
                .flatMap { monitor.getActivitiesInStage(it) }
                .filterIsInstance<MainActivity>()
                .forEach { it.finish() }
        }
        instrumentation.waitForIdleSync()
    }

    @Test
    fun loggingAndFinishingWorkWithoutPermissionAndPostNothing() {
        container.canPostOverride = false
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag(TestTags.START_WORKOUT).performClick()
            compose.waitForTag(TestTags.ADD_EXERCISE)
            compose.onNodeWithTag(TestTags.ADD_EXERCISE).performClick()
            compose.waitForTag(TestTags.pickerItem("Bench Press"))
            compose.onNodeWithTag(TestTags.pickerItem("Bench Press")).performClick()
            val weight = TestTags.setField(0, 0, "WEIGHT")
            val reps = TestTags.setField(0, 0, "REPS")
            compose.waitForTag(weight)
            compose.onNodeWithTag(weight).performTextInput("60")
            compose.onNodeWithTag(reps).performTextInput("8")
            val done = TestTags.setDone(0, 0)
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithTag(done).assertIsEnabled() }.isSuccess
            }
            compose.onNodeWithTag(done).performClick()
            compose.onNodeWithTag(TestTags.WORKOUT_FINISH).performClick()
            compose.waitForTag(TestTags.CONFIRM)
            compose.onNodeWithTag(TestTags.CONFIRM).performClick()
            compose.waitForTag(TestTags.SUMMARY_DONE)
            compose.onNodeWithTag(TestTags.SUMMARY_DONE).performClick()
            compose.waitForTag(TestTags.TAB_HISTORY)
            compose.onNodeWithTag(TestTags.TAB_HISTORY).performClick()
            compose.waitForTag(TestTags.HISTORY_ITEM)
            assertNull(posted())
        }
        runBlocking {
            assertEquals(1, container.workouts.finishedWorkouts.first().size)
        }
    }

    @Test
    fun tappingTheNotificationOpensTheWorkout() {
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                TestSupport.app.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        runBlocking { container.writes.run { container.workouts.startWorkout("Tap target") } }
        val end = System.currentTimeMillis() + 10_000
        while (posted() == null && System.currentTimeMillis() < end) Thread.sleep(50)
        val notification = posted()!!.notification

        notification.contentIntent.send()
        compose.waitForTag(TestTags.WORKOUT_SCREEN)
        compose.waitFor(hasText("Tap target"))
    }
}
