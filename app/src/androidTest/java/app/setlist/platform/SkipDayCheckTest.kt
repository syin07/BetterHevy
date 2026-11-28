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
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.db.SetlistDatabase
import app.setlist.data.db.WorkoutEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class SkipDayCheckTest {
    private val context: Context = TestSupport.app
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val zone = ZoneId.of("Europe/Berlin")
    private lateinit var db: SetlistDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeClock()
    private var canPost = true

    private fun millis(date: LocalDate, hour: Int, minute: Int = 0) =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private val day = LocalDate.of(2026, 6, 10)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        manager.cancel(TEST_ID)
        db = TestSupport.inMemoryDatabase()
        settings = SettingsRepository(db.settingsDao())
        workouts = WorkoutRepository(db, clock)
        clock.now = millis(day, 20)
        canPost = true
    }

    @After
    fun tearDown() {
        manager.cancel(TEST_ID)
        db.close()
    }

    private fun check() = SkipDayCheck(context, settings, workouts, clock, { zone }, { canPost }, TEST_ID)

    private fun posted() = manager.activeNotifications.firstOrNull { it.id == TEST_ID }

    private suspend fun insertFinished(startedAt: Long, finishedAt: Long) {
        db.workoutDao().insertWorkout(WorkoutEntity(name = "Done", startedAt = startedAt, finishedAt = finishedAt))
    }

    @Test
    fun postsAtTwentyWithExactText() = runBlocking {
        assertTrue(check().run())
        val n = posted()!!.notification
        assertEquals("did ur fatass skip today?", n.extras.getCharSequence("android.title").toString())
        assertNull(n.extras.getCharSequence("android.text"))
        assertEquals(NotificationChannels.REMINDERS, n.channelId)
        assertTrue(n.flags and android.app.Notification.FLAG_AUTO_CANCEL != 0)
        assertEquals(day, settings.skipDayLastPosted())
    }

    @Test
    fun notBeforeTwenty() = runBlocking {
        clock.now = millis(day, 19, 59)
        assertFalse(check().run())
        assertNull(posted())
    }

    @Test
    fun notWhenAWorkoutWasFinishedToday() = runBlocking {
        insertFinished(millis(day, 17), millis(day, 18))
        assertFalse(check().run())
        assertNull(posted())
    }

    @Test
    fun postsWhenTheOnlyFinishedWorkoutWasYesterday() = runBlocking {
        val yesterday = day.minusDays(1)
        insertFinished(millis(yesterday, 18), millis(yesterday, 19))
        assertTrue(check().run())
        assertNotNull(posted())
    }

    @Test
    fun aWorkoutFinishedJustAfterMidnightCountsForThatDay() = runBlocking {
        insertFinished(millis(day.minusDays(1), 23, 30), millis(day, 0, 30))
        assertFalse(check().run())
    }

    @Test
    fun notWhileAWorkoutIsActive() = runBlocking {
        workouts.startWorkout("Now")
        assertFalse(check().run())
        assertNull(posted())
    }

    @Test
    fun notWhenTheSettingIsOff() = runBlocking {
        settings.setSkipDayEnabled(false)
        assertFalse(check().run())
        assertNull(posted())
    }

    @Test
    fun onByDefaultAndSettingRoundTrips() = runBlocking {
        assertTrue(settings.skipDayEnabled())
        settings.setSkipDayEnabled(false)
        assertFalse(settings.skipDayEnabled())
        settings.setSkipDayEnabled(true)
        assertTrue(settings.skipDayEnabled())
    }

    @Test
    fun notWithoutPermission() = runBlocking {
        canPost = false
        assertFalse(check().run())
        assertNull(posted())
        assertNull(settings.skipDayLastPosted())
    }

    @Test
    fun notTwiceOnTheSameDay() = runBlocking {
        val check = check()
        assertTrue(check.run())
        manager.cancel(TEST_ID)
        clock.now = millis(day, 22)
        assertFalse(check.run())
        assertNull(posted())
    }

    @Test
    fun postsAgainTheNextDay() = runBlocking {
        val check = check()
        assertTrue(check.run())
        manager.cancel(TEST_ID)
        clock.now = millis(day.plusDays(1), 20)
        assertTrue(check.run())
        assertNotNull(posted())
        assertEquals(day.plusDays(1), settings.skipDayLastPosted())
    }

    @Test
    fun aLateRunAfterMidnightDoesNotPostForThePreviousDay() = runBlocking {
        clock.now = millis(day.plusDays(1), 0, 20)
        assertFalse(check().run())
        assertNull(posted())
    }

    @Test
    fun aLateRunTheSameEveningStillPosts() = runBlocking {
        clock.now = millis(day, 23, 10)
        assertTrue(check().run())
    }

    @Test
    fun theNotificationOpensHome() {
        val intent = SkipDayCheck.openHomeIntent(context)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(MainActivity.OPEN_HOME, intent.getStringExtra(MainActivity.EXTRA_OPEN))
        assertNotNull(check().build().contentIntent)
    }

    @Test
    fun theReceiverActionsAreRegistered() {
        for (action in listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )) {
            val receivers = context.packageManager.queryBroadcastReceivers(
                Intent(action).setPackage(context.packageName),
                0,
            )
            assertTrue(action, receivers.any { it.activityInfo.name == BootReceiver::class.java.name })
        }
    }

    @Test
    fun aWorkoutActiveAtTwentyThenDiscardedDoesNotPostLater() = runBlocking {
        val id = workouts.startWorkout("Now")
        val check = check()
        assertFalse(check.run())
        workouts.deleteWorkout(id)
        clock.now = millis(day, 20, 40)
        assertFalse(check.run())
        assertNull(posted())
    }

    @Test
    fun settingOffAtTwentyThenOnDoesNotPostLaterThatEvening() = runBlocking {
        settings.setSkipDayEnabled(false)
        val check = check()
        assertFalse(check.run())
        settings.setSkipDayEnabled(true)
        clock.now = millis(day, 21)
        assertFalse(check.run())
        assertNull(posted())
    }

    @Test
    fun aRunBeforeTwentyDoesNotMarkTheDayEvaluated() = runBlocking {
        val check = check()
        clock.now = millis(day, 19, 30)
        assertFalse(check.run())
        assertNull(settings.skipDayLastEvaluated())
        clock.now = millis(day, 20)
        assertTrue(check.run())
        assertEquals(day, settings.skipDayLastEvaluated())
    }

    private companion object {
        /** Not the app's own id, so the installed app cannot interfere. */
        const val TEST_ID = 101
    }
}
