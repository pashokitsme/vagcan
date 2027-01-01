package dev.vagcan.dash.ble

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IdleLeaseControllerTest {

    @Test
    fun refCountsSourcesAndFiresIdleExpiredAfter12sGraceWindow() = runTest {
        var becameActiveCount = 0
        var idleExpiredCount = 0

        val controller = IdleLeaseController(
            scope = this,
            gracePeriodMs = BleConstants.IDLE_GRACE_MS,
            onBecameActive = { becameActiveCount++ },
            onIdleExpired = { idleExpiredCount++ },
        )

        controller.acquire(ClientSource.PHONE_UI)
        assertEquals(1, becameActiveCount)
        assertEquals(0, idleExpiredCount)
        assertTrue(controller.isActive())

        controller.acquire(ClientSource.ANDROID_AUTO)
        assertEquals(1, becameActiveCount)
        assertEquals(setOf(ClientSource.PHONE_UI, ClientSource.ANDROID_AUTO), controller.activeSources())

        controller.release(ClientSource.PHONE_UI)
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(0, idleExpiredCount)
        assertTrue(controller.isActive())

        controller.release(ClientSource.ANDROID_AUTO)
        assertTrue(controller.isGraceTimerRunning())

        advanceTimeBy(11_999L)
        runCurrent()
        assertEquals(0, idleExpiredCount)
        assertTrue(controller.isActive())

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, idleExpiredCount)
        assertFalse(controller.isActive())
        assertFalse(controller.isGraceTimerRunning())
    }

    @Test
    fun reAcquiringDuringGraceWindowCancelsPendingTimerAndKeepsLinkAlive() = runTest {
        var becameActiveCount = 0
        var idleExpiredCount = 0

        val controller = IdleLeaseController(
            scope = this,
            gracePeriodMs = BleConstants.IDLE_GRACE_MS,
            onBecameActive = { becameActiveCount++ },
            onIdleExpired = { idleExpiredCount++ },
        )

        controller.acquire(ClientSource.PHONE_UI)
        assertEquals(1, becameActiveCount)

        controller.release(ClientSource.PHONE_UI)
        advanceTimeBy(6_000L)
        runCurrent()
        assertEquals(0, idleExpiredCount)

        controller.acquire(ClientSource.ANDROID_AUTO)
        assertEquals(1, becameActiveCount)
        assertFalse(controller.isGraceTimerRunning())

        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(0, idleExpiredCount)
        assertTrue(controller.isActive())
    }

    @Test
    fun forceDisconnectNowFiresImmediateTeardownAndClearsLeases() = runTest {
        var becameActiveCount = 0
        var idleExpiredCount = 0

        val controller = IdleLeaseController(
            scope = this,
            gracePeriodMs = BleConstants.IDLE_GRACE_MS,
            onBecameActive = { becameActiveCount++ },
            onIdleExpired = { idleExpiredCount++ },
        )

        controller.acquire(ClientSource.PHONE_UI)
        controller.acquire(ClientSource.ANDROID_AUTO)
        assertEquals(1, becameActiveCount)

        controller.forceDisconnectNow()
        assertEquals(1, idleExpiredCount)
        assertTrue(controller.activeSources().isEmpty())
        assertFalse(controller.isActive())
        assertFalse(controller.isGraceTimerRunning())

        // Subsequent acquire after teardown cleanly restarts the session.
        controller.acquire(ClientSource.PHONE_UI)
        assertEquals(2, becameActiveCount)
    }
}
