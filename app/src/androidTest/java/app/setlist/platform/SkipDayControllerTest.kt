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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Records alarm calls instead of touching AlarmManager. */
private class FakeAlarms(var exact: Boolean = true) : AlarmSetter {
    val exactAt = mutableListOf<Long>()
    val inexactAt = mutableListOf<Long>()
    var cancels = 0
    override fun canScheduleExact() = exact
    override fun setExact(atMillis: Long, pending: PendingIntent) { exactAt += atMillis }
    override fun setInexact(atMillis: Long, pending: PendingIntent) { inexactAt += atMillis }
    override fun cancel(pending: PendingIntent) { cancels++ }
}

@RunWith(AndroidJUnit4::class)
class SkipDayControllerTest {
    private val context: Context = TestSupport.app
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 6, 10)
    private val clock = FakeClock()
    private val alarms = FakeAlarms()
    private lateinit var db: SetlistDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var scheduler: SkipDayScheduler
    private lateinit var scope: CoroutineScope

    private fun millis(hour: Int, minute: Int = 0) =
        LocalDateTime.of(day, LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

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
        scheduler = SkipDayScheduler(
            context, settings, clock, { zone }, TEST_ID, alarms,
            Intent("app.setlist.test.INERT").setPackage(context.packageName),
        )
        scheduler.cancel()
        alarms.cancels = 0
    }

    @After
    fun tearDown() {
        scheduler.cancel()
        scope.cancel()
        cancelAndWait()
        db.close()
    }

    private fun check() = SkipDayCheck(context, settings, workouts, clock, { zone }, { true }, TEST_ID)

    private fun controller(run: suspend () -> Unit = { check().run() }) =
        SkipDayController(run, scheduler, scope)

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out: $message")
    }

    // The notification manager posts and cancels asynchronously, so tests never read
    // the active list once and trust it: they wait for the state they expect.
    private fun find() = manager.activeNotifications.firstOrNull { it.id == TEST_ID }

    private fun awaitPosted(): android.service.notification.StatusBarNotification {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            find()?.let { return it }
            Thread.sleep(25)
        }
        throw AssertionError("notification $TEST_ID was not posted within 5 s")
    }

    /** Asserts nothing is (or becomes) posted: the id must stay absent for half a second. */
    private fun assertNotPosted() {
        val deadline = System.currentTimeMillis() + 500
        while (System.currentTimeMillis() < deadline) {
            if (find() != null) throw AssertionError("notification $TEST_ID is posted but should not be")
            Thread.sleep(25)
        }
    }

    private fun cancelAndWait() {
        manager.cancel(TEST_ID)
        val deadline = System.currentTimeMillis() + 5_000
        while (find() != null && System.currentTimeMillis() < deadline) Thread.sleep(25)
        kotlin.check(find() == null) { "notification $TEST_ID could not be cancelled" }
    }

    @Test
    fun alarmTimeIsNextTrigger() {
        clock.now = millis(7)
        scheduler.schedule()
        assertEquals(listOf(millis(20)), alarms.exactAt)
        clock.now = millis(20)
        scheduler.schedule()
        assertEquals(millis(20) + 24 * 3600_000L, alarms.exactAt.last())
    }

    @Test
    fun withoutExactAlarmsTheInexactCallIsUsed() {
        alarms.exact = false
        clock.now = millis(7)
        scheduler.schedule()
        assertTrue(alarms.exactAt.isEmpty())
        assertEquals(listOf(millis(20)), alarms.inexactAt)
    }

    @Test
    fun scheduleIsIdempotentAndCancelRemoves() {
        scheduler.schedule()
        scheduler.schedule()
        assertTrue(scheduler.isScheduled())
        scheduler.cancel()
        assertFalse(scheduler.isScheduled())
        assertEquals(1, alarms.cancels)
    }

    @Test
    fun syncFollowsTheSetting() = runBlocking<Unit> {
        scheduler.sync()
        assertTrue(scheduler.isScheduled())
        settings.setSkipDayEnabled(false)
        scheduler.sync()
        assertFalse(scheduler.isScheduled())
        settings.setSkipDayEnabled(true)
        scheduler.sync()
        assertTrue(scheduler.isScheduled())
    }

    @Test
    fun onAlarmSchedulesTomorrowAndPosts() = runBlocking<Unit> {
        clock.now = millis(20)
        controller().onAlarm()
        assertEquals(listOf(millis(20) + 24 * 3600_000L), alarms.exactAt)
        awaitPosted()
    }

    @Test
    fun onAlarmSchedulesEvenWhenTheCheckThrows() = runBlocking<Unit> {
        clock.now = millis(20)
        controller(run = { error("boom") }).onAlarm()
        assertEquals(1, alarms.exactAt.size)
        assertTrue(scheduler.isScheduled())
    }

    @Test
    fun startBootAndSettingChangedNeverPost() = runBlocking<Unit> {
        clock.now = millis(21) // after 20:00, nothing posted today
        val controller = controller()
        controller.onAppStart()
        waitUntil("scheduled by start") { alarms.exactAt.size >= 1 }
        controller.reschedule() // boot, update, time change
        settings.setSkipDayEnabled(false)
        controller.onSettingChanged()
        waitUntil("cancelled by setting change") { !scheduler.isScheduled() }
        settings.setSkipDayEnabled(true)
        controller.onSettingChanged()
        waitUntil("scheduled again") { scheduler.isScheduled() }
        assertNotPosted()
        assertNull(settings.skipDayLastPosted())
        assertNull(settings.skipDayLastEvaluated())
    }

    private companion object {
        const val TEST_ID = 102
    }
}
