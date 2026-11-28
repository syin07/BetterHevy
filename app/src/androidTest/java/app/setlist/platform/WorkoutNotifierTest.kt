package app.setlist.platform

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.setlist.FakeClock
import app.setlist.MainActivity
import app.setlist.TestSupport
import app.setlist.core.Category
import app.setlist.core.FieldType
import app.setlist.data.ExerciseRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.model.FinishResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutNotifierTest {
    private val context: Context = TestSupport.app
    private val manager = context.getSystemService(NotificationManager::class.java)
    private lateinit var db: SetlistDatabase
    private lateinit var workouts: WorkoutRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        TestSupport.resetApp()
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        manager.cancel(TEST_ID)
        db = TestSupport.inMemoryDatabase()
        val clock = FakeClock(System.currentTimeMillis() - 60_000)
        workouts = WorkoutRepository(db, clock)
        exercises = ExerciseRepository(db, clock)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        manager.cancel(TEST_ID)
        db.close()
    }

    private fun notifier(canPost: () -> Boolean = { WorkoutNotifier.defaultCanPost(context) }) =
        WorkoutNotifier(context, workouts, scope, canPost, TEST_ID)

    private fun workoutNotification() = manager.activeNotifications.firstOrNull { it.id == TEST_ID }

    private fun title() = workoutNotification()?.notification?.extras?.getCharSequence("android.title")?.toString()

    private fun waitUntil(message: String, timeoutMillis: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < end) {
            if (condition()) return
            Thread.sleep(50)
        }
        throw AssertionError("Timed out: $message")
    }

    @Test
    fun notificationFollowsTheWorkoutThroughRenameAndFinish() = runBlocking {
        notifier().start()

        val id = workouts.startWorkout("Leg day")
        waitUntil("posted with the workout name") { title() == "Leg day" }
        val posted = workoutNotification()!!.notification
        assertEquals(NotificationChannels.WORKOUT, posted.channelId)
        assertTrue(posted.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(true, posted.extras.getBoolean("android.showChronometer"))
        assertEquals(workouts.activeWorkout.first()!!.startedAt, posted.`when`)

        workouts.renameWorkout(id, "Push day")
        waitUntil("renamed") { title() == "Push day" }

        val bench = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        workouts.addExercise(id, bench)
        val setId = workouts.observeWorkout(id).first()!!.exercises.single().sets.single().id
        workouts.setField(setId, FieldType.WEIGHT, 60.0)
        workouts.setField(setId, FieldType.REPS, 5.0)
        workouts.setDone(setId, true)
        assertTrue(workouts.finishWorkout(id) is FinishResult.Finished)
        waitUntil("gone after finish") { workoutNotification() == null }

        val second = workouts.startWorkout("Pull day")
        waitUntil("posted again") { title() == "Pull day" }
        workouts.deleteWorkout(second)
        waitUntil("gone after delete") { workoutNotification() == null }
    }

    @Test
    fun withoutPermissionNothingIsPostedAndNothingThrows() = runBlocking {
        notifier(canPost = { false }).start()

        val id = workouts.startWorkout("Quiet day")
        workouts.renameWorkout(id, "Still quiet")
        val bench = exercises.create("Bench Press", Category.CHEST, listOf(FieldType.WEIGHT, FieldType.REPS))!!
        workouts.addExercise(id, bench)
        val setId = workouts.observeWorkout(id).first()!!.exercises.single().sets.single().id
        workouts.setField(setId, FieldType.REPS, 5.0)
        workouts.setDone(setId, true)
        assertTrue(workouts.finishWorkout(id) is FinishResult.Finished)

        Thread.sleep(1_000)
        assertNull(workoutNotification())
    }

    @Test
    fun refreshPostsOnceThePermissionIsAvailable() = runBlocking {
        var allowed = false
        val notifier = notifier(canPost = { allowed })
        notifier.start()
        workouts.startWorkout("Late grant")
        Thread.sleep(500)
        assertNull(workoutNotification())

        allowed = true
        notifier.refresh()
        waitUntil("posted after refresh") { title() == "Late grant" }
    }

    @Test
    fun tappingOpensTheActiveWorkout() {
        val intent = WorkoutNotifier.openWorkoutIntent(context)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(MainActivity.OPEN_WORKOUT, intent.getStringExtra(MainActivity.EXTRA_OPEN))

        val workout = runBlocking {
            workouts.startWorkout("Tap me")
            workouts.activeWorkout.first()!!
        }
        assertNotNull(notifier(canPost = { false }).build(workout).contentIntent)
    }

    @Test
    fun notificationComesBackWhenTheProcessStartsAgainWithAWorkoutInProgress() = runBlocking {
        workouts.startWorkout("Survivor")
        // A fresh notifier, as after a restart: nothing was posted before it.
        val restarted = notifier()
        restarted.start()
        restarted.awaitFirstApply()
        waitUntil("posted after restart") { title() == "Survivor" }
    }

    @Test
    fun bootReceiverIsRegisteredForBootCompleted() {
        val receivers = context.packageManager.queryBroadcastReceivers(
            Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(context.packageName),
            0,
        )
        assertTrue(receivers.any { it.activityInfo.name == BootReceiver::class.java.name })
    }

    private companion object {
        /** Not the app's own id, so the installed app's notifier cannot cancel it. */
        const val TEST_ID = 100
    }
}
