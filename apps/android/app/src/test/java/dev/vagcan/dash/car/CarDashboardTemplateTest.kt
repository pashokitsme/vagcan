package dev.vagcan.dash.car

import androidx.car.app.model.Action
import androidx.car.app.navigation.model.NavigationTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CarDashboardTemplateTest {

    private val forbiddenWriteTerms = listOf("clear", "erase", "delete", "write", "code", "flash")

    @Test
    fun telemetrySinglePageDisablesPrevAndNextAndSatisfiesConstraints() {
        val signature = CarTemplateSignature(
            mode = CarDashboardMode.TELEMETRY,
            pageCount = 1,
            hasActiveAlarm = false,
            isConnected = true,
            faultScanning = false,
            faultPageCount = 1,
        )

        var prevClicks = 0
        var nextClicks = 0
        var swClicks = 0
        var faultClicks = 0
        val template = CarDashboardScreen.buildDashboardTemplate(
            signature = signature,
            callbacks = CarDashboardCallbacks(
                onPrevPage = { prevClicks++ },
                onNextPage = { nextClicks++ },
                onToggleStopwatch = { swClicks++ },
                onToggleFaults = { faultClicks++ },
            ),
        )

        val actions = assertCommonNavigationConstraints(template)
        assertEquals(4, actions.size)
        assertEquals(
            listOf(
                CarDashboardScreen.LABEL_PREV,
                CarDashboardScreen.LABEL_NEXT,
                CarDashboardScreen.LABEL_STOPWATCH,
                CarDashboardScreen.LABEL_FAULTS,
            ),
            actions.map { it.title?.toString() },
        )
        assertFalse(actions[0].isEnabled)
        assertFalse(actions[1].isEnabled)
        assertTrue(actions[2].isEnabled)
        assertTrue(actions[3].isEnabled)
        assertEquals(0, primaryCount(actions))

        actions[0].onClickDelegate?.sendClick(NoOpCallback)
        actions[1].onClickDelegate?.sendClick(NoOpCallback)
        actions[2].onClickDelegate?.sendClick(NoOpCallback)
        actions[3].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(0, prevClicks)
        assertEquals(0, nextClicks)
        assertEquals(1, swClicks)
        assertEquals(1, faultClicks)
    }

    @Test
    fun telemetryMultiPageEnablesPrevAndNextAndInvokesCallbacks() {
        val signature = CarTemplateSignature(
            mode = CarDashboardMode.TELEMETRY,
            pageCount = 3,
            hasActiveAlarm = false,
            isConnected = true,
        )

        var prevClicks = 0
        var nextClicks = 0
        val template = CarDashboardScreen.buildDashboardTemplate(
            signature = signature,
            callbacks = CarDashboardCallbacks(
                onPrevPage = { prevClicks++ },
                onNextPage = { nextClicks++ },
            ),
        )

        val actions = assertCommonNavigationConstraints(template)
        assertEquals(4, actions.size)
        assertTrue(actions[0].isEnabled)
        assertTrue(actions[1].isEnabled)

        actions[0].onClickDelegate?.sendClick(NoOpCallback)
        actions[1].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)
    }

    @Test
    fun telemetryAlarmActiveReplacesPrevWithPrimaryDismiss() {
        val signature = CarTemplateSignature(
            mode = CarDashboardMode.TELEMETRY,
            pageCount = 2,
            hasActiveAlarm = true,
            isConnected = true,
        )

        var dismissClicks = 0
        val template = CarDashboardScreen.buildDashboardTemplate(
            signature = signature,
            callbacks = CarDashboardCallbacks(
                onDismissAlarm = { dismissClicks++ },
            ),
        )

        val actions = assertCommonNavigationConstraints(template)
        assertEquals(4, actions.size)
        assertEquals(CarDashboardScreen.LABEL_DISMISS, actions[0].title?.toString())
        assertTrue((actions[0].flags and Action.FLAG_PRIMARY) != 0)
        assertEquals(1, primaryCount(actions))
        assertEquals(CarDashboardScreen.LABEL_NEXT, actions[1].title?.toString())
        assertTrue(actions[1].isEnabled)

        actions[0].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, dismissClicks)
    }

    @Test
    fun stopwatchModeExposesDashResetPrimaryStopwatchAndFaults() {
        val signature = CarTemplateSignature(
            mode = CarDashboardMode.STOPWATCH,
            pageCount = 2,
            hasActiveAlarm = false,
            isConnected = true,
        )

        var dashClicks = 0
        var resetClicks = 0
        var swClicks = 0
        var faultClicks = 0
        val template = CarDashboardScreen.buildDashboardTemplate(
            signature = signature,
            callbacks = CarDashboardCallbacks(
                onReturnToTelemetry = { dashClicks++ },
                onResetStopwatch = { resetClicks++ },
                onToggleStopwatch = { swClicks++ },
                onToggleFaults = { faultClicks++ },
            ),
        )

        val actions = assertCommonNavigationConstraints(template)
        assertEquals(4, actions.size)
        assertEquals(
            listOf(
                CarDashboardScreen.LABEL_DASH,
                CarDashboardScreen.LABEL_RESET,
                CarDashboardScreen.LABEL_STOPWATCH,
                CarDashboardScreen.LABEL_FAULTS,
            ),
            actions.map { it.title?.toString() },
        )
        assertTrue((actions[2].flags and Action.FLAG_PRIMARY) != 0)
        assertEquals(1, primaryCount(actions))

        actions[0].onClickDelegate?.sendClick(NoOpCallback)
        actions[1].onClickDelegate?.sendClick(NoOpCallback)
        actions[2].onClickDelegate?.sendClick(NoOpCallback)
        actions[3].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, dashClicks)
        assertEquals(1, resetClicks)
        assertEquals(1, swClicks)
        assertEquals(1, faultClicks)
    }

    @Test
    fun faultsModeSinglePageAndScanEnabledStatesAreEnforced() {
        // Connected & idle -> Scan enabled, button 3 is 0-100
        var scanClicks = 0
        val idleConnected = CarDashboardScreen.buildDashboardTemplate(
            signature = CarTemplateSignature(
                mode = CarDashboardMode.FAULTS,
                pageCount = 2,
                isConnected = true,
                faultScanning = false,
                faultPageCount = 1,
            ),
            callbacks = CarDashboardCallbacks(onRescanFaults = { scanClicks++ }),
        )
        val idleActions = assertCommonNavigationConstraints(idleConnected)
        assertEquals(
            listOf(
                CarDashboardScreen.LABEL_DASH,
                CarDashboardScreen.LABEL_SCAN,
                CarDashboardScreen.LABEL_STOPWATCH,
                CarDashboardScreen.LABEL_FAULTS,
            ),
            idleActions.map { it.title?.toString() },
        )
        assertTrue(idleActions[1].isEnabled)
        assertTrue((idleActions[3].flags and Action.FLAG_PRIMARY) != 0)
        assertEquals(1, primaryCount(idleActions))
        idleActions[1].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, scanClicks)

        // Disconnected -> Scan disabled
        val disconnected = CarDashboardScreen.buildDashboardTemplate(
            signature = CarTemplateSignature(
                mode = CarDashboardMode.FAULTS,
                isConnected = false,
                faultScanning = false,
                faultPageCount = 1,
            ),
            callbacks = CarDashboardCallbacks(onRescanFaults = { scanClicks++ }),
        )
        val disconnectedActions = assertCommonNavigationConstraints(disconnected)
        assertFalse(disconnectedActions[1].isEnabled)
        disconnectedActions[1].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, scanClicks)

        // Connected & already scanning -> Scan disabled
        val scanning = CarDashboardScreen.buildDashboardTemplate(
            signature = CarTemplateSignature(
                mode = CarDashboardMode.FAULTS,
                isConnected = true,
                faultScanning = true,
                faultPageCount = 1,
            ),
            callbacks = CarDashboardCallbacks(onRescanFaults = { scanClicks++ }),
        )
        val scanningActions = assertCommonNavigationConstraints(scanning)
        assertFalse(scanningActions[1].isEnabled)
        scanningActions[1].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, scanClicks)
    }

    @Test
    fun faultsModeMultiPageSwapsThirdButtonToMorePagination() {
        var moreClicks = 0
        val template = CarDashboardScreen.buildDashboardTemplate(
            signature = CarTemplateSignature(
                mode = CarDashboardMode.FAULTS,
                isConnected = true,
                faultScanning = false,
                faultPageCount = 3,
            ),
            callbacks = CarDashboardCallbacks(
                onNextFaultPage = { moreClicks++ },
            ),
        )

        val actions = assertCommonNavigationConstraints(template)
        assertEquals(
            listOf(
                CarDashboardScreen.LABEL_DASH,
                CarDashboardScreen.LABEL_SCAN,
                CarDashboardScreen.LABEL_MORE,
                CarDashboardScreen.LABEL_FAULTS,
            ),
            actions.map { it.title?.toString() },
        )
        actions[2].onClickDelegate?.sendClick(NoOpCallback)
        assertEquals(1, moreClicks)
    }

    @Test
    fun carAppApiLevel1OmitsApi4AndApi5FlagsWithoutCrashing() {
        val signatures = listOf(
            CarTemplateSignature(mode = CarDashboardMode.TELEMETRY, pageCount = 1),
            CarTemplateSignature(mode = CarDashboardMode.TELEMETRY, pageCount = 2, hasActiveAlarm = true),
            CarTemplateSignature(mode = CarDashboardMode.STOPWATCH, pageCount = 2),
            CarTemplateSignature(mode = CarDashboardMode.FAULTS, isConnected = false, faultPageCount = 2),
        )

        for (sig in signatures) {
            val template = CarDashboardScreen.buildDashboardTemplate(
                signature = sig,
                carAppApiLevel = 1,
            )
            val actions = assertCommonNavigationConstraints(template)
            assertEquals("API level 1 must omit FLAG_PRIMARY", 0, primaryCount(actions))
            assertTrue("API level 1 keeps default enabled=true", actions.all { it.isEnabled })
        }
    }

    @Test
    fun omittingActionStripThrowsIllegalStateException() {
        assertThrows(IllegalStateException::class.java) {
            NavigationTemplate.Builder().build()
        }
    }

    private fun assertCommonNavigationConstraints(template: NavigationTemplate): List<Action> {
        val strip = template.actionStrip
        assertNotNull("NavigationTemplate must include a non-null ActionStrip", strip)
        val actions = strip!!.actions
        assertTrue("ActionStrip must contain 1..4 actions (got ${actions.size})", actions.size in 1..4)
        assertTrue("ActionStrip must contain at most 1 FLAG_PRIMARY action", primaryCount(actions) <= 1)
        assertTrue("ActionStrip must never contain Action.APP_ICON", actions.none { it == Action.APP_ICON })

        for (action in actions) {
            val label = action.title?.toString().orEmpty().lowercase(Locale.US)
            for (forbidden in forbiddenWriteTerms) {
                assertFalse(
                    "Read-only ActionStrip must never contain '$forbidden' (found '$label')",
                    label.contains(forbidden),
                )
            }
        }
        return actions
    }

    private fun primaryCount(actions: List<Action>): Int =
        actions.count { (it.flags and Action.FLAG_PRIMARY) != 0 }

    private object NoOpCallback : androidx.car.app.OnDoneCallback {
        override fun onSuccess(response: androidx.car.app.serialization.Bundleable?) = Unit
        override fun onFailure(response: androidx.car.app.serialization.Bundleable) = Unit
    }
}
