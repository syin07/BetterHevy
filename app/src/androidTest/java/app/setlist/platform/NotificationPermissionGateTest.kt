package app.setlist.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.setlist.TestSupport
import app.setlist.data.SettingsKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationPermissionGateTest {
    private val container get() = TestSupport.app.container
    private var requests = 0
    private var thens = 0
    private var refreshes = 0

    @Before
    fun setUp() {
        TestSupport.resetApp()
        runBlocking { container.writes.run { container.settings.remove(SettingsKeys.NOTIFICATION_PERMISSION_ASKED) } }
    }

    private fun gate(sdk: Int = 34, granted: Boolean = false, answer: Boolean = false) =
        NotificationPermissionGate(
            sdkInt = sdk,
            isGranted = { granted },
            settings = container.settings,
            writes = container.writes,
            requestPermission = { onResult ->
                requests++
                onResult(answer)
            },
            refresh = { refreshes++ },
        )

    private suspend fun asked(): Boolean {
        container.writes.drain()
        return container.settings.notificationPermissionAsked()
    }

    @Test
    fun deniedIsAskedOnceAndRemembered() = runBlocking {
        val gate = gate(answer = false)
        gate.run { thens++ }
        assertEquals(1, requests)
        assertEquals(1, thens)
        assertTrue(asked())

        gate.run { thens++ }
        assertEquals(1, requests)
        assertEquals(2, thens)
    }

    @Test
    fun grantedAnswerRefreshesTheNotifierAndContinues() = runBlocking {
        gate(answer = true).run { thens++ }
        assertEquals(1, requests)
        assertEquals(1, refreshes)
        assertEquals(1, thens)
    }

    @Test
    fun neverAsksWhenAlreadyGrantedOrBelowAndroid13() = runBlocking {
        gate(granted = true).run { thens++ }
        gate(sdk = 32).run { thens++ }
        assertEquals(0, requests)
        assertEquals(2, thens)
        assertFalse(asked())
    }

    @Test
    fun twoQuickCallsAskOnlyOnce() = runBlocking {
        val gate = gate()
        // No waiting for the queued write of the first call in between.
        gate.run { thens++ }
        gate.run { thens++ }
        assertEquals(1, requests)
        assertEquals(2, thens)
    }

    @Test
    fun neverAsksWhenAlreadyAsked() = runBlocking {
        container.writes.run { container.settings.setNotificationPermissionAsked() }
        gate().run { thens++ }
        assertEquals(0, requests)
        assertEquals(1, thens)
    }
}
