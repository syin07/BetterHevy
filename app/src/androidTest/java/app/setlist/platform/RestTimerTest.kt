package app.setlist.platform

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.setlist.FakeClock
import app.setlist.TestSupport
import app.setlist.data.SettingsKeys
import app.setlist.data.SettingsRepository
import app.setlist.data.WorkoutRepository
import app.setlist.data.db.SetlistDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

/** Records alarm calls instead of touching AlarmManager. */
private class FakeRestAlarms(var exact: Boolean = true) : AlarmSetter {
    val exactAt = mutableListOf<Long>()
    val inexactAt = mutableListOf<Long>()
    var cancels = 0
    override fun canScheduleExact() = exact
    override fun setExact(atMillis: Long, pending: PendingIntent) { exactAt += atMillis }
    override fun setInexact(atMillis: Long, pending: PendingIntent) { inexactAt += atMillis }
    override fun cancel(pending: PendingIntent) { cancels++ }
}

/** The rest timer controller (SAN-187) with a fake clock, fake alarms and a counted vibration. */
@RunWith(AndroidJUnit4::class)
class RestTimerTest {
    private val context: Context = TestSupport.app
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val clock = FakeClock()
    private val alarms = FakeRestAlarms()
    private lateinit var db: SetlistDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var scope: CoroutineScope
    private lateinit var timer: RestTimer
    private var vibrations = 0
    private var foreground = false
    private var canPost = true

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        cancelAndWait()
        db = TestSupport.inMemoryDatabase()
        settings = SettingsRepository(db.settingsDao())
        workouts = WorkoutRepository(db, clock)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        timer = RestTimer(
            context, settings, workouts, clock, scope,
            alarms = alarms,
            isForeground = { foreground },
            canPost = { canPost },
            vibrate = { vibrations++ },
            notificationId = TEST_ID,
            requestCode = TEST_ID,
            alarmIntent = Intent("app.setlist.test.INERT_REST").setPackage(context.packageName),
        )
        runBlocking { workouts.startWorkout("Leg day") }
    }

    @After
    fun tearDown() {
        timer.stop()
        runBlocking { timer.skip() }
        scope.cancel()
        cancelAndWait()
        db.close()
    }

    private fun find() = manager.activeNotifications.firstOrNull { it.id == TEST_ID }

    private fun awaitPosted(): android.service.notification.StatusBarNotification {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            find()?.let { return it }
            Thread.sleep(25)
        }
        throw AssertionError("notification $TEST_ID was not posted within 5 s")
    }

    private fun assertNotPosted() {
        val deadline = System.currentTimeMillis() + 500
        while (System.currentTimeMillis() < deadline) {
            if (find() != null) throw AssertionError("notification $TEST_ID is posted but should not be")
            Thread.sleep(25)
        }
    }

    private fun awaitGone() {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            if (find() == null) return
            Thread.sleep(25)
        }
        throw AssertionError("notification $TEST_ID was not removed within 5 s")
    }

    private fun cancelAndWait() {
        manager.cancel(TEST_ID)
        val deadline = System.currentTimeMillis() + 5_000
        while (find() != null && System.currentTimeMillis() < deadline) Thread.sleep(25)
        kotlin.check(find() == null) { "notification $TEST_ID could not be cancelled" }
    }

    @Test
    fun startStoresTheEndTimeAndSchedulesAnExactAlarm() = runBlocking<Unit> {
        timer.start(90)
        val stored = settings.restCountdown()!!
        assertEquals(clock.now + 90_000, stored.endsAtMillis)
        assertEquals(90, stored.totalSeconds)
        assertEquals(listOf(clock.now + 90_000), alarms.exactAt)
        assertTrue(timer.isAlarmScheduled())
        assertEquals("1750000090000", settings.get(SettingsKeys.REST_ENDS_AT))
    }

    @Test
    fun withoutExactAlarmsTheInexactCallIsUsed() = runBlocking<Unit> {
        alarms.exact = false
        timer.start(60)
        assertTrue(alarms.exactAt.isEmpty())
        assertEquals(listOf(clock.now + 60_000), alarms.inexactAt)
    }

    @Test
    fun startWithoutAnActiveWorkoutDoesNothing() = runBlocking<Unit> {
        val id = workouts.getActiveWorkout()!!.id
        workouts.deleteWorkout(id)
        timer.start(90)
        assertNull(settings.restCountdown())
        assertTrue(alarms.exactAt.isEmpty())
    }

    @Test
    fun aSecondStartRestartsTheCountdownAndMovesTheAlarm() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(30)
        timer.start(60)
        assertEquals(clock.now + 60_000, settings.restCountdown()!!.endsAtMillis)
        assertEquals(listOf(1_750_000_090_000L, clock.now + 60_000), alarms.exactAt)
    }

    @Test
    fun adjustMovesTheEndAndTheAlarm() = runBlocking<Unit> {
        timer.start(90)
        timer.adjust(15)
        assertEquals(clock.now + 105_000, settings.restCountdown()!!.endsAtMillis)
        timer.adjust(-15)
        timer.adjust(-15)
        assertEquals(clock.now + 75_000, settings.restCountdown()!!.endsAtMillis)
        assertEquals(clock.now + 75_000, alarms.exactAt.last())
        assertEquals(0, vibrations)
    }

    @Test
    fun adjustBelowZeroEndsTheRestLikeARunOut() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(80)
        timer.adjust(-15)
        assertNull(settings.restCountdown())
        assertEquals(1, vibrations)
        assertFalse(timer.isAlarmScheduled())
    }

    @Test
    fun adjustWithoutARestDoesNothing() = runBlocking<Unit> {
        timer.adjust(15)
        assertNull(settings.restCountdown())
        assertTrue(alarms.exactAt.isEmpty())
    }

    @Test
    fun skipEndsItSilentlyAndCancelsTheAlarm() = runBlocking<Unit> {
        timer.start(90)
        timer.skip()
        assertNull(settings.restCountdown())
        assertNull(settings.get(SettingsKeys.REST_TOTAL_SECONDS))
        assertTrue(alarms.cancels >= 1)
        assertFalse(timer.isAlarmScheduled())
        assertEquals(0, vibrations)
        assertNotPosted()
    }

    @Test
    fun endingTheWorkoutCancelsTheAlarmAndRemovesTheNotification() = runBlocking<Unit> {
        timer.start(10)
        clock.advanceSeconds(10)
        timer.onElapsed()
        awaitPosted()
        timer.start(90)
        awaitGone() // a new rest removes the old notification
        timer.onWorkoutEnded()
        assertNull(settings.restCountdown())
        assertFalse(timer.isAlarmScheduled())
        assertNotPosted()
    }

    @Test
    fun inTheBackgroundTheEndVibratesOnceAndPostsTheNotification() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(90)
        timer.onElapsed()
        assertEquals(1, vibrations)
        val n = awaitPosted().notification
        assertEquals("Rest over", n.extras.getCharSequence("android.title").toString())
        assertEquals("Back to Leg day", n.extras.getCharSequence("android.text").toString())
        assertEquals(NotificationChannels.REST_TIMER, n.channelId)
        assertTrue(n.flags and android.app.Notification.FLAG_AUTO_CANCEL != 0)
        assertNotNull(n.contentIntent)
        assertNull(settings.restCountdown())
        assertFalse(timer.isAlarmScheduled())
    }

    @Test
    fun theNotificationOpensTheWorkout() {
        val n = timer.build("Leg day")
        assertNotNull(n.contentIntent)
        val intent = WorkoutNotifier.openWorkoutIntent(context)
        assertEquals(app.setlist.MainActivity.OPEN_WORKOUT, intent.getStringExtra(app.setlist.MainActivity.EXTRA_OPEN))
    }

    @Test
    fun inTheForegroundTheEndVibratesButPostsNothing() = runBlocking<Unit> {
        foreground = true
        timer.start(90)
        clock.advanceSeconds(90)
        timer.onElapsed()
        assertEquals(1, vibrations)
        assertNotPosted()
    }

    @Test
    fun withoutNotificationPermissionNothingIsPostedButItStillVibrates() = runBlocking<Unit> {
        canPost = false
        timer.start(90)
        clock.advanceSeconds(90)
        timer.onElapsed()
        assertEquals(1, vibrations)
        assertNotPosted()
    }

    @Test
    fun theInAppCountdownAndTheAlarmSignalOnlyOnce() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(90)
        timer.onElapsed() // the foreground ticker
        timer.onElapsed() // the alarm arriving after it
        timer.onElapsed()
        assertEquals(1, vibrations)
        awaitPosted()
        manager.cancel(TEST_ID)
        awaitGone()
        timer.onElapsed()
        assertEquals(1, vibrations)
        assertNotPosted()
    }

    @Test
    fun anAlarmThatArrivesBeforeTheAdjustedEndIsIgnored() = runBlocking<Unit> {
        timer.start(90)
        timer.adjust(15)
        clock.advanceSeconds(90) // the cancelled 90 s alarm would have fired here
        timer.onElapsed()
        assertEquals(0, vibrations)
        assertNotNull(settings.restCountdown())
        assertNotPosted()
    }

    @Test
    fun aRestThatEndedWhileNobodyWatchedIsDroppedWithoutASignal() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(120)
        timer.discardEnded()
        assertNull(settings.restCountdown())
        assertEquals(0, vibrations)
        assertNotPosted()
    }

    @Test
    fun discardEndedLeavesARunningRestAlone() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(10)
        timer.discardEnded()
        assertNotNull(settings.restCountdown())
    }

    @Test
    fun comingToTheForegroundRemovesTheNotification() = runBlocking<Unit> {
        timer.start(10)
        clock.advanceSeconds(10)
        timer.onElapsed()
        awaitPosted()
        timer.onForeground()
        awaitGone()
    }

    @Test
    fun anAdjustmentThatEndsTheRestDoesNotWipeALaterStart() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(80)
        timer.adjust(-15) // ends it, inside one critical section
        timer.start(60)
        assertEquals(clock.now + 60_000, settings.restCountdown()!!.endsAtMillis)
        assertTrue(timer.isAlarmScheduled())
    }

    @Test
    fun aLateAlarmClearsTheRestWithoutASignal() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(90 + 31)
        timer.onElapsed()
        assertNull(settings.restCountdown())
        assertEquals(0, vibrations)
        assertNotPosted()
    }

    @Test
    fun anAlarmJustUnderThirtySecondsLateStillSignals() = runBlocking<Unit> {
        timer.start(90)
        clock.advanceSeconds(90 + 29)
        timer.onElapsed()
        assertEquals(1, vibrations)
        awaitPosted()
    }

    @Test
    fun startingTheAppEndsAStoredRestWhenNoWorkoutIsActive() = runBlocking<Unit> {
        timer.start(90)
        workouts.deleteWorkout(workouts.getActiveWorkout()!!.id)
        timer.onAppStart()
        val end = System.currentTimeMillis() + 5_000
        while (settings.restCountdown() != null && System.currentTimeMillis() < end) Thread.sleep(25)
        assertNull(settings.restCountdown())
        assertFalse(timer.isAlarmScheduled())
        assertEquals(0, vibrations)
        assertNotPosted()
    }

    @Test
    fun startingTheAppKeepsARestWhileAWorkoutIsActive() = runBlocking<Unit> {
        timer.start(90)
        timer.onAppStart()
        Thread.sleep(700)
        assertNotNull(settings.restCountdown())
        assertTrue(timer.isAlarmScheduled())
    }

    private class RecordingPlayer : VibratorPlayer {
        var usage33: Int? = null
        var audioUsage: Int? = null
        override fun vibrate(effect: android.os.VibrationEffect, attributes: android.os.VibrationAttributes) {
            usage33 = attributes.usage
        }
        override fun vibrate(effect: android.os.VibrationEffect, attributes: android.media.AudioAttributes) {
            audioUsage = attributes.usage
        }
    }

    @Test
    fun theLegacyVibrationUsesAlarmUsage() {
        val player = RecordingPlayer()
        vibrateAlarm(player, 30)
        assertEquals(android.media.AudioAttributes.USAGE_ALARM, player.audioUsage)
        assertNull(player.usage33)
    }

    @Test
    fun theApi33VibrationUsesAlarmUsage() {
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT >= 33)
        val player = RecordingPlayer()
        vibrateAlarm(player, 33)
        assertEquals(android.os.VibrationAttributes.USAGE_ALARM, player.usage33)
        assertNull(player.audioUsage)
    }

    private companion object {
        const val TEST_ID = 103
    }
}
