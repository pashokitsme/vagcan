package dev.vagcan.dash.car

import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.DesiredSubscription
import dev.vagcan.dash.ble.DidKey
import dev.vagcan.dash.ble.FaultScanState
import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.ble.TelemetryStore
import dev.vagcan.dash.ble.UnitFaultResult
import dev.vagcan.dash.ble.UnitFaultStatus
import dev.vagcan.dash.core.ChannelSummaryData
import dev.vagcan.dash.core.DashSeedBoundAlarmData
import dev.vagcan.dash.core.DashSeedChannelData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DashSeedStopwatchData
import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.core.DecodedReadingData
import dev.vagcan.dash.core.DecodedValueData
import dev.vagcan.dash.core.ProfileHandle
import dev.vagcan.dash.core.ProfileSummaryData
import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.core.UnitSummaryData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.DashboardPage
import dev.vagcan.dash.data.LoadedProfileEntry
import dev.vagcan.dash.data.StoredProfileMeta
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CarDashboardStateTest {
    private class FakeProfileHandle(
        private val vin: String,
        private val seed: DashSeedData?,
    ) : ProfileHandle {
        override fun summary(): ProfileSummaryData = ProfileSummaryData(
            vin = vin,
            exportedAt = "2026-12-31T00:00:00Z",
            sourceKind = "odis",
            project = "SYNTH",
            language = "en",
            faultLanguage = "en",
            sha256 = "0".repeat(64),
            unitCount = 2,
            channelCount = 4,
            dtcCount = 10,
            hasDashPlan = seed != null,
        )

        override fun units(): List<UnitSummaryData> = emptyList()
        override fun channelsForUnit(requestId: Int): List<ChannelSummaryData> = emptyList()
        override fun allChannels(): List<ChannelSummaryData> = emptyList()
        override fun dashSeed(): DashSeedData? = seed
        override fun decodeReadingPdu(requestId: Int, did: Int, pdu: ByteArray): Result<List<DecodedReadingData>> =
            Result.success(emptyList())

        override fun decodeDtcPdu(requestId: Int, pdu: ByteArray): Result<List<DecodedDtcData>> =
            Result.success(emptyList())

        override fun close() = Unit
    }

    private class FakeHostActions(
        private val configFlow: MutableStateFlow<DashboardConfig?>,
    ) : CarHostActions {
        val pageCycleDeltas = ArrayList<Int>()
        val timingOverrides = ArrayList<DesiredSubscription?>()
        val faultScanCalls = ArrayList<Boolean>()
        var invalidationCount = 0

        override fun cycleActivePage(delta: Int) {
            pageCycleDeltas.add(delta)
            val cfg = configFlow.value ?: return
            if (cfg.pages.size <= 1) return
            val cur = cfg.pages.indexOfFirst { it.id == cfg.activePageId }.takeIf { it >= 0 } ?: 0
            val next = ((cur + delta) % cfg.pages.size + cfg.pages.size) % cfg.pages.size
            configFlow.value = cfg.copy(activePageId = cfg.pages[next].id)
        }

        override fun setStopwatchTimingSubscription(desired: DesiredSubscription?) {
            timingOverrides.add(desired)
        }

        override fun triggerFaultScan(includeAllStatus: Boolean) {
            faultScanCalls.add(includeAllStatus)
        }

        override fun onTemplateInvalidationNeeded() {
            invalidationCount += 1
        }
    }

    private fun testProfileEntry(
        vin: String = "SYNTHVIN000000001",
        withStopwatch: Boolean = true,
    ): LoadedProfileEntry {
        val seed = DashSeedData(
            channels = listOf(
                DashSeedChannelData(0x7E0, 0x7E8, 0x1001, 0, 16, 1, "C", "Engine Temp", true, 5.0),
                DashSeedChannelData(0x7E1, 0x7E9, 0x2001, 0, 16, 1, "C", "Oil Temp", true, 5.0),
                DashSeedChannelData(0x7E0, 0x7E8, 0x1005, 0, 16, 0, "km/h", "Speed", true, 20.0),
                DashSeedChannelData(0x7E0, 0x7E8, 0x1009, 0, 16, 1, "V", "Battery", true, 1.0),
            ),
            pages = emptyList(),
            boundAlarms = listOf(
                DashSeedBoundAlarmData(
                    channelIndex = 1,
                    pageIndex = 1,
                    maxAt = 120.0,
                    maxOff = 115.0,
                    minAt = null,
                    minOff = null,
                ),
            ),
            stripVoltsChannel = 3,
            stopwatchSpeedChannel = if (withStopwatch) 2 else null,
            stopwatch = if (withStopwatch) {
                DashSeedStopwatchData(
                    speedChannel = 2,
                    requestId = 0x7E0,
                    responseId = 0x7E8,
                    did = 0x1005,
                    bitOffset = 0,
                    bitLength = 16,
                    signed = false,
                    bigEndian = true,
                    label = "Speed",
                    unitText = "km/h",
                    kmHPerUnit = 1.0,
                    marks = listOf(60, 100),
                )
            } else {
                null
            },
        )
        val handle = FakeProfileHandle(vin, seed)
        val summary = handle.summary()
        return LoadedProfileEntry(
            meta = StoredProfileMeta(
                vin = summary.vin,
                exportedAt = summary.exportedAt,
                sourceKind = summary.sourceKind,
                project = summary.project,
                language = summary.language,
                faultLanguage = summary.faultLanguage,
                sha256 = summary.sha256,
                unitCount = summary.unitCount,
                channelCount = summary.channelCount,
                dtcCount = summary.dtcCount,
                hasDashPlan = summary.hasDashPlan,
                importedAtEpochMs = 1_000L,
            ),
            handle = handle,
        )
    }

    private fun testConfig(): DashboardConfig = DashboardConfig(
        vin = "SYNTHVIN000000001",
        activePageId = "page-1",
        pages = listOf(
            DashboardPage(
                id = "page-1",
                title = "Engine",
                showVoltsStrip = true,
                slots = listOf(
                    ChannelSlot(
                        id = "p1-s1",
                        requestId = 0x7E0,
                        responseId = 0x7E8,
                        did = 0x1001,
                        bitOffset = 0,
                        bitLength = 16,
                        label = "Engine Temp",
                        unitText = "C",
                        decimals = 1,
                    ),
                ),
            ),
            DashboardPage(
                id = "page-2",
                title = "Temps",
                showVoltsStrip = false,
                slots = listOf(
                    ChannelSlot(
                        id = "p2-s1",
                        requestId = 0x7E1,
                        responseId = 0x7E9,
                        did = 0x2001,
                        bitOffset = 0,
                        bitLength = 16,
                        label = "Oil Temp",
                        unitText = "C",
                        decimals = 1,
                        alarmMaxAt = 120.0,
                        alarmMaxOff = 115.0,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun surfaceViewportPrefersStableAreaClampsBoundsAndDetectsCompactVsWide() {
        // Coolwalk 800x400 with both stableArea and visibleArea -> prefers stableArea
        val coolwalk = SurfaceViewport(
            widthPx = 800,
            heightPx = 400,
            dpi = 160,
            visibleArea = IntRect(0, 0, 800, 400),
            stableArea = IntRect(80, 16, 780, 384),
        )
        val coolwalkInsets = coolwalk.safeInsetsPx()
        assertEquals(SafeInsetsPx(left = 80, top = 16, right = 20, bottom = 16, safeWidth = 700, safeHeight = 368), coolwalkInsets)
        // 700x368 dp -> not compact; shrink height under 360 dp -> compact
        assertFalse(coolwalk.isCompact())

        val coolwalkCompact = SurfaceViewport(
            widthPx = 800,
            heightPx = 400,
            dpi = 160,
            stableArea = IntRect(100, 40, 760, 370), // 660x330 dp -> height < 360 -> compact
        )
        assertTrue(coolwalkCompact.isCompact())

        // Wide fullscreen 1280x720 at 160 dpi
        val wide = SurfaceViewport(
            widthPx = 1280,
            heightPx = 720,
            dpi = 160,
            stableArea = IntRect(96, 24, 1256, 696),
        )
        assertEquals(SafeInsetsPx(96, 24, 24, 24, 1160, 672), wide.safeInsetsPx())
        assertFalse(wide.isCompact())

        // Empty stableArea falls back to visibleArea; out-of-bounds clamped cleanly
        val fallback = SurfaceViewport(
            widthPx = 800,
            heightPx = 400,
            dpi = 160,
            visibleArea = IntRect(-20, -10, 850, 420),
            stableArea = IntRect(0, 0, 0, 0),
        )
        assertEquals(SafeInsetsPx(0, 0, 0, 0, 800, 400), fallback.safeInsetsPx())

        // Both absent falls back to full width x height
        val raw = SurfaceViewport(widthPx = 800, heightPx = 400, dpi = 160)
        assertEquals(SafeInsetsPx(0, 0, 0, 0, 800, 400), raw.safeInsetsPx())
    }

    @Test
    fun stopwatchModeActivatesTimingOverrideDrivesFullRunAndClearsOnExitAndSessionStop() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 1_000L
        val store = TelemetryStore(clockMs = { nowMs })
        store.setConnectionState(BleConnectionState.CONNECTED)
        val configFlow = MutableStateFlow<DashboardConfig?>(testConfig())
        val profileFlow = MutableStateFlow<LoadedProfileEntry?>(testProfileEntry())
        val hostActions = FakeHostActions(configFlow)

        val controller = CarDashboardController(
            scope = backgroundScope,
            telemetryState = store.state,
            readingEvents = store.readingEvents,
            dashboardConfig = configFlow,
            activeProfile = profileFlow,
            hostActions = hostActions,
            clockMs = { nowMs },
            tickIntervalMs = 200L,
            dispatcher = dispatcher,
        )
        runCurrent()

        // Enter Stopwatch -> activates Priority::Timing at 50 ms on speed DID
        controller.toggleStopwatch()
        runCurrent()

        assertEquals(CarDashboardMode.STOPWATCH, controller.state.value.mode)
        assertEquals(
            DesiredSubscription(
                key = DidKey(requestId = 0x7E0, responseId = 0x7E8, did = 0x1005),
                periodMs = 50,
                priority = SubscriptionPriorityData.TIMING,
            ),
            hostActions.timingOverrides.last(),
        )

        // Feed lossless 20 Hz ESP32 boardAtMs events through TelemetryStore for a 0-100 run
        var boardAtMs = 0L
        while (boardAtMs <= 7_000L) {
            val sec = boardAtMs / 1000.0
            val speedKmh = if (sec <= 1.0) 0.0 else 20.0 * (sec - 1.0)
            nowMs += 50L
            store.recordDecodedReadings(
                requestId = 0x7E0,
                did = 0x1005,
                boardAtMs = boardAtMs,
                decoded = listOf(
                    DecodedReadingData(
                        did = 0x1005,
                        bitOffset = 0,
                        bitLength = 16,
                        name = "Speed",
                        unitText = "km/h",
                        value = DecodedValueData.Number(speedKmh),
                    ),
                ),
            )
            runCurrent()
            boardAtMs += 50L
        }

        val sw = controller.state.value.stopwatch
        assertEquals(StopwatchPhase.DONE, sw.phase)
        assertNotNull(sw.run)
        assertFalse(sw.run!!.aborted)
        assertNotNull(sw.run!!.marks[0].elapsedSec) // 0-60
        assertNotNull(sw.run!!.marks[1].elapsedSec) // 0-100
        assertNotNull(sw.bestPrimaryMarkSec)

        // Leave Stopwatch -> clears timing override to null and returns to TELEMETRY
        controller.toggleStopwatch()
        runCurrent()
        assertEquals(CarDashboardMode.TELEMETRY, controller.state.value.mode)
        assertNull(hostActions.timingOverrides.last())

        // Re-enter Stopwatch then stop AA session -> clears timing override to null
        controller.toggleStopwatch()
        runCurrent()
        assertNotNull(hostActions.timingOverrides.last())
        controller.onSessionStopped()
        runCurrent()
        assertNull(hostActions.timingOverrides.last())

        controller.close()
    }

    @Test
    fun crossPageAlarmTakesOverDisplayedPageNotifiesTemplateAndDismissRestoresUserPage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 1_000L
        val store = TelemetryStore(clockMs = { nowMs })
        store.setConnectionState(BleConnectionState.CONNECTED)
        val configFlow = MutableStateFlow<DashboardConfig?>(testConfig())
        val profileFlow = MutableStateFlow<LoadedProfileEntry?>(testProfileEntry())
        val hostActions = FakeHostActions(configFlow)

        val controller = CarDashboardController(
            scope = backgroundScope,
            telemetryState = store.state,
            readingEvents = store.readingEvents,
            dashboardConfig = configFlow,
            activeProfile = profileFlow,
            hostActions = hostActions,
            clockMs = { nowMs },
            tickIntervalMs = 200L,
            dispatcher = dispatcher,
        )
        runCurrent()

        assertEquals("page-1", controller.state.value.displayedPage?.id)
        assertFalse(controller.state.value.alarmTakingOverPage)
        val invalidationsBefore = hostActions.invalidationCount

        // Trigger Oil Temp bound alarm (maxAt = 120.0) belonging to page-2
        nowMs = 2_000L
        store.recordDecodedReadings(
            requestId = 0x7E1,
            did = 0x2001,
            boardAtMs = 5_000L,
            decoded = listOf(
                DecodedReadingData(
                    did = 0x2001,
                    bitOffset = 0,
                    bitLength = 16,
                    name = "Oil Temp",
                    unitText = "C",
                    value = DecodedValueData.Number(124.5),
                ),
            ),
        )
        runCurrent()

        val taken = controller.state.value
        assertEquals("page-2", taken.displayedPage?.id)
        assertEquals("page-1", configFlow.value?.activePageId) // persisted user page NOT overwritten
        assertTrue(taken.alarmTakingOverPage)
        assertNotNull(taken.activeAlarmBanner)
        assertEquals("Oil Temp", taken.activeAlarmBanner!!.label)
        assertEquals("124.5", taken.activeAlarmBanner!!.valueText)
        assertTrue(taken.templateSignature.hasActiveAlarm)
        assertTrue(hostActions.invalidationCount > invalidationsBefore)

        // Dismiss alarm restores user's page-1 without overwriting persisted config
        val invalidationsBeforeDismiss = hostActions.invalidationCount
        controller.dismissAlarm()
        runCurrent()

        val restored = controller.state.value
        assertEquals("page-1", restored.displayedPage?.id)
        assertFalse(restored.alarmTakingOverPage)
        assertNull(restored.activeAlarmBanner)
        assertFalse(restored.templateSignature.hasActiveAlarm)
        assertTrue(hostActions.invalidationCount > invalidationsBeforeDismiss)

        // Page navigation delegates to hostActions.cycleActivePage
        controller.nextPage()
        runCurrent()
        assertEquals(listOf(1), hostActions.pageCycleDeltas)
        assertEquals("page-2", controller.state.value.displayedPage?.id)

        controller.close()
    }

    @Test
    fun faultsModeTriggersReadOnlyScanAndPaginatesLargeEcuLists() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = TelemetryStore(clockMs = { 5_000L })
        store.setConnectionState(BleConnectionState.CONNECTED)
        val configFlow = MutableStateFlow<DashboardConfig?>(testConfig())
        val profileFlow = MutableStateFlow<LoadedProfileEntry?>(testProfileEntry())
        val hostActions = FakeHostActions(configFlow)

        val controller = CarDashboardController(
            scope = backgroundScope,
            telemetryState = store.state,
            readingEvents = store.readingEvents,
            dashboardConfig = configFlow,
            activeProfile = profileFlow,
            hostActions = hostActions,
            clockMs = { 5_000L },
            tickIntervalMs = 200L,
            faultsPerPage = 4,
            dispatcher = dispatcher,
        )
        runCurrent()

        // Entering FAULTS when connected and results empty triggers read-only 0x19 02 08 scan
        controller.toggleFaults()
        runCurrent()
        assertEquals(CarDashboardMode.FAULTS, controller.state.value.mode)
        assertEquals(listOf(false), hostActions.faultScanCalls)

        // 9 clean ECUs (0 faults) must stay on a single page (no phantom pagination over empty state)
        val cleanResults = (1..9).map { idx ->
            UnitFaultResult(
                requestId = 0x700 + idx,
                responseId = 0x708 + idx,
                unitName = "ECU $idx",
                status = UnitFaultStatus.OK,
            )
        }
        store.updateFaultScan {
            FaultScanState(
                scanning = false,
                scannedAtMs = 5_000L,
                results = cleanResults,
            )
        }
        runCurrent()
        assertEquals(1, controller.state.value.faultPageCount)
        assertEquals(0, controller.state.value.faultPageIndex)

        // Populate 9 actual DTCs across ECUs -> 3 pages (4, 4, 1)
        val results = (1..9).map { idx ->
            UnitFaultResult(
                requestId = 0x700 + idx,
                responseId = 0x708 + idx,
                unitName = "ECU $idx",
                status = UnitFaultStatus.OK,
                faults = listOf(
                    dev.vagcan.dash.core.DecodedDtcData(
                        rawCodeHex = String.format("%06X", idx),
                        displayCode = "P000$idx",
                        text = "Fault $idx",
                        statusByte = 0x09,
                        isActive = true,
                        isConfirmed = true,
                        settled = true,
                    ),
                ),
            )
        }
        store.updateFaultScan {
            FaultScanState(
                scanning = false,
                scannedAtMs = 5_100L,
                results = results,
            )
        }
        runCurrent()

        assertEquals(3, controller.state.value.faultPageCount)
        assertEquals(0, controller.state.value.faultPageIndex)

        controller.cycleFaultPage()
        assertEquals(1, controller.state.value.faultPageIndex)
        controller.nextFaultPage()
        assertEquals(2, controller.state.value.faultPageIndex)
        controller.nextFaultPage()
        assertEquals(0, controller.state.value.faultPageIndex)
        controller.prevFaultPage()
        assertEquals(2, controller.state.value.faultPageIndex)

        // Explicit rescan triggers read-only scan again and resets page index to 0
        controller.rescanFaults()
        assertEquals(0, controller.state.value.faultPageIndex)
        assertEquals(listOf(false, false), hostActions.faultScanCalls)

        // Verify CarHostActions exposes zero write or fault-clearing methods
        val methodNames = CarHostActions::class.java.declaredMethods.map { it.name.lowercase() }
        assertTrue(methodNames.none { it.contains("clear") || it.contains("erase") || it.contains("write") })

        controller.close()
    }

    @Test
    fun disconnectedStateExposesEmptyReadingsAndNoFakeTelemetry() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = TelemetryStore(clockMs = { 1_000L })
        // Populate stale reading while disconnected to verify controller strips readings honestly
        store.recordDecodedReadings(
            requestId = 0x7E0,
            did = 0x1001,
            boardAtMs = 500L,
            decoded = listOf(
                DecodedReadingData(
                    did = 0x1001,
                    bitOffset = 0,
                    bitLength = 16,
                    name = "Engine Temp",
                    unitText = "C",
                    value = DecodedValueData.Number(90.0),
                ),
            ),
        )
        store.setConnectionState(BleConnectionState.DISCONNECTED)

        val configFlow = MutableStateFlow<DashboardConfig?>(testConfig())
        val profileFlow = MutableStateFlow<LoadedProfileEntry?>(testProfileEntry())
        val hostActions = FakeHostActions(configFlow)

        val controller = CarDashboardController(
            scope = backgroundScope,
            telemetryState = store.state,
            readingEvents = store.readingEvents,
            dashboardConfig = configFlow,
            activeProfile = profileFlow,
            hostActions = hostActions,
            clockMs = { 1_000L },
            tickIntervalMs = 200L,
            dispatcher = dispatcher,
        )
        runCurrent()
        advanceTimeBy(400L)
        runCurrent()

        val state = controller.state.value
        assertEquals(BleConnectionState.DISCONNECTED, state.connectionState)
        assertTrue(state.readings.isEmpty())
        assertNull(state.voltsReading)
        assertFalse(state.alarmTakingOverPage)
        assertNull(state.activeAlarmBanner)
        assertNull(state.stopwatch.speedKmh)

        controller.close()
    }

    @Test
    fun periodicTickExpiresAlarmHoldAndProfileChangeClearsStopwatchOverride() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 1_000L
        val store = TelemetryStore(clockMs = { nowMs })
        store.setConnectionState(BleConnectionState.CONNECTED)
        val configFlow = MutableStateFlow<DashboardConfig?>(testConfig())
        val profileFlow = MutableStateFlow<LoadedProfileEntry?>(testProfileEntry())
        val hostActions = FakeHostActions(configFlow)

        val controller = CarDashboardController(
            scope = backgroundScope,
            telemetryState = store.state,
            readingEvents = store.readingEvents,
            dashboardConfig = configFlow,
            activeProfile = profileFlow,
            hostActions = hostActions,
            clockMs = { nowMs },
            tickIntervalMs = 200L,
            dispatcher = dispatcher,
        )
        runCurrent()

        // Volts reading resolves when connected and showVoltsStrip is true
        store.recordDecodedReadings(
            requestId = 0x7E0,
            did = 0x1009,
            boardAtMs = 100L,
            decoded = listOf(
                DecodedReadingData(
                    did = 0x1009,
                    bitOffset = 0,
                    bitLength = 16,
                    name = "Battery",
                    unitText = "V",
                    value = DecodedValueData.Number(14.2),
                ),
            ),
        )
        runCurrent()
        assertEquals(14.2, controller.state.value.voltsReading?.numericValue!!, 1e-9)

        // Trip Oil Temp alarm, then drop back to off (115.0) -> enters Holding
        nowMs = 2_000L
        store.recordDecodedReadings(
            requestId = 0x7E1,
            did = 0x2001,
            boardAtMs = 200L,
            decoded = listOf(
                DecodedReadingData(0x2001, 0, 16, "Oil Temp", "C", DecodedValueData.Number(122.0)),
            ),
        )
        runCurrent()
        assertEquals("page-2", controller.state.value.displayedPage?.id)

        nowMs = 2_500L
        store.recordDecodedReadings(
            requestId = 0x7E1,
            did = 0x2001,
            boardAtMs = 700L,
            decoded = listOf(
                DecodedReadingData(0x2001, 0, 16, "Oil Temp", "C", DecodedValueData.Number(114.0)),
            ),
        )
        runCurrent()
        assertTrue(controller.state.value.activeAlarmBanner!!.isHolding)

        // Advance wall clock past HOLD_MS (2_500 ms) and trigger periodic tick without any new BLE reading
        nowMs = 2_500L + AlarmEvaluator.HOLD_MS
        advanceTimeBy(200L)
        runCurrent()
        assertEquals("page-1", controller.state.value.displayedPage?.id)
        assertNull(controller.state.value.activeAlarmBanner)

        // Enter Stopwatch, then switch active profile -> override cleared and mode returns to TELEMETRY
        controller.toggleStopwatch()
        runCurrent()
        assertEquals(CarDashboardMode.STOPWATCH, controller.state.value.mode)
        assertNotNull(hostActions.timingOverrides.last())

        profileFlow.value = testProfileEntry(vin = "SYNTHVIN000000002", withStopwatch = false)
        runCurrent()
        assertNull(hostActions.timingOverrides.last())
        assertEquals(CarDashboardMode.TELEMETRY, controller.state.value.mode)
        assertEquals(StopwatchPhase.UNCONFIGURED, controller.state.value.stopwatch.phase)

        controller.close()
    }

    @Test
    fun unitDisplayLabelPrefersSourceNameThenComponentThenHexId() {
        val named = UnitSummaryData(
            requestId = 0x7E0,
            responseId = 0x7E8,
            number = 0x01,
            name = "Engine Electronics",
            partNumber = null,
            odxName = null,
            odxVersion = null,
            component = "1.8l R4 TFSI",
            channelCount = 10,
            dtcCount = 20,
        )
        assertEquals("01 Engine Electronics", named.displayLabel())

        val componentOnly = named.copy(requestId = 0x70A, number = null, name = null, component = "PDC 4 Kanal")
        assertEquals("PDC 4 Kanal", componentOnly.displayLabel())

        val hexOnly = named.copy(requestId = 0x70E, number = null, name = null, component = null)
        assertEquals("ECU 0x70E", hexOnly.displayLabel())

        val sorted = listOf(
            named.copy(requestId = 0x70A, number = 0x76, name = "Parking Assistance"),
            named.copy(requestId = 0x710, number = null, name = null),
            named.copy(requestId = 0x7E1, number = 0x02, name = "Transmission"),
            named.copy(requestId = 0x7E0, number = 0x01, name = "Engine"),
            named.copy(requestId = 0x773, number = 0x5F, name = "Information"),
        ).sortedWith(UnitSummaryData.BY_NUMBER)
        assertEquals(listOf(0x01, 0x02, 0x5F, 0x76, null), sorted.map { it.number })
    }

    @Test
    fun signedDriftAndCadenceSnappingMatchDashConventions() {
        assertEquals("+0.13", dev.vagcan.dash.car.ui.formatSignedDrift(0.13, 2))
        assertEquals("-0.22", dev.vagcan.dash.car.ui.formatSignedDrift(-0.22, 2))
        assertEquals("+0.00", dev.vagcan.dash.car.ui.formatSignedDrift(-0.001, 2))
        assertEquals("--", dev.vagcan.dash.car.ui.formatSignedDrift(null, 2))
        assertEquals("--", dev.vagcan.dash.car.ui.formatSignedDrift(Double.NaN, 2))

        assertEquals(1, ChannelSlot.snapCadenceHz(1.0))
        assertEquals(5, ChannelSlot.snapCadenceHz(5.0))
        assertEquals(10, ChannelSlot.snapCadenceHz(10.0))
        assertEquals(20, ChannelSlot.snapCadenceHz(20.0))
    }
}
