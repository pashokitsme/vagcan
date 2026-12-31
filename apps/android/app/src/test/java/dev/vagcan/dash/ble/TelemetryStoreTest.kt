package dev.vagcan.dash.ble

import dev.vagcan.dash.VagcanApp
import dev.vagcan.dash.core.DashSeedBoundAlarmData
import dev.vagcan.dash.core.DashSeedChannelData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DashSeedDriftAlarmData
import dev.vagcan.dash.core.DecodedReadingData
import dev.vagcan.dash.core.DecodedValueData
import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.DashboardPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryStoreTest {
    private fun numericReading(did: Int, value: Double): DecodedReadingData = DecodedReadingData(
        did = did,
        bitOffset = 0,
        bitLength = 16,
        name = "Synth Speed",
        unitText = "km/h",
        value = DecodedValueData.Number(value),
    )

    @Test
    fun readingEventsDeliverAllTwentyRapidDecodedSamplesWithoutConflation() = runTest {
        var nowMs = 1_000L
        val store = TelemetryStore(clockMs = { nowMs })
        val received = ArrayList<TelemetryReadingEvent>()

        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.readingEvents.collect { received.add(it) }
        }

        for (i in 0 until 20) {
            val boardAtMs = 5_000L + i * 50L
            nowMs = 1_000L + i * 50L
            store.recordDecodedReadings(
                requestId = 0x7E0,
                did = 0x1001,
                boardAtMs = boardAtMs,
                decoded = listOf(numericReading(0x1001, i * 5.0)),
            )
        }

        collector.cancel()

        assertEquals(20, received.size)
        for (i in 0 until 20) {
            val event = received[i] as TelemetryReadingEvent.Decoded
            assertEquals(0x7E0, event.requestId)
            assertEquals(0x1001, event.did)
            assertEquals(5_000L + i * 50L, event.boardAtMs)
            val reading = event.readings.single()
            assertEquals(DecodedValueData.Number(i * 5.0), reading.value)
        }
    }

    @Test
    fun clearReadingsForDidWithBoardAtMsClearsStateAndEmitsUnavailableEvenWhenAlreadyAbsent() = runTest {
        val store = TelemetryStore(clockMs = { 10_000L })
        val received = ArrayList<TelemetryReadingEvent>()

        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.readingEvents.collect { received.add(it) }
        }

        store.recordDecodedReadings(
            requestId = 0x7E0,
            did = 0x1001,
            boardAtMs = 1_000L,
            decoded = listOf(numericReading(0x1001, 42.0)),
        )
        assertTrue(store.state.value.readings.containsKey(ReadingKey(0x7E0, 0x1001, 0)))

        // First clear removes cached reading and emits Unavailable(1_050L)
        store.clearReadingsForDid(requestId = 0x7E0, did = 0x1001, boardAtMs = 1_050L)
        assertTrue(store.state.value.readings.isEmpty())

        // Second consecutive clear with no cached reading STILL emits Unavailable(1_100L)
        store.clearReadingsForDid(requestId = 0x7E0, did = 0x1001, boardAtMs = 1_100L)
        assertTrue(store.state.value.readings.isEmpty())

        collector.cancel()

        assertEquals(3, received.size)
        assertTrue(received[0] is TelemetryReadingEvent.Decoded)
        assertEquals(TelemetryReadingEvent.Unavailable(0x7E0, 0x1001, 1_050L), received[1])
        assertEquals(TelemetryReadingEvent.Unavailable(0x7E0, 0x1001, 1_100L), received[2])
    }

    @Test
    fun clearReadingsForDidWithNullBoardAtMsClearsStateWithoutEmittingEvent() = runTest {
        val store = TelemetryStore(clockMs = { 10_000L })
        val received = ArrayList<TelemetryReadingEvent>()

        store.recordDecodedReadings(
            requestId = 0x7E0,
            did = 0x1001,
            boardAtMs = 2_000L,
            decoded = listOf(numericReading(0x1001, 88.0)),
        )

        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.readingEvents.collect { received.add(it) }
        }

        store.clearReadingsForDid(requestId = 0x7E0, did = 0x1001)

        collector.cancel()

        assertTrue(store.state.value.readings.isEmpty())
        assertTrue(received.isEmpty())
    }

    @Test
    fun buildDesiredSubscriptionsIsolatesStopwatchOverrideAndCollectsPageAlarmsAndVolts() {
        val activeSlot = ChannelSlot(
            id = "s-active",
            requestId = 0x7E0,
            responseId = 0x7E8,
            did = 0x1001,
            bitOffset = 0,
            bitLength = 16,
            label = "Actual",
            unitText = "bar",
            cadenceHz = 20,
        )
        val otherPageAlarmSlot = ChannelSlot(
            id = "s-other-alarm",
            requestId = 0x7E1,
            responseId = 0x7E9,
            did = 0x2005,
            bitOffset = 0,
            bitLength = 16,
            label = "Temp",
            unitText = "C",
            cadenceHz = 5,
            alarmMaxAt = 120.0,
        )
        val otherPageNoAlarmSlot = ChannelSlot(
            id = "s-other-plain",
            requestId = 0x7E1,
            responseId = 0x7E9,
            did = 0x2006,
            bitOffset = 0,
            bitLength = 16,
            label = "Plain",
            unitText = "",
            cadenceHz = 5,
        )
        val config = DashboardConfig(
            vin = "SYNTHVIN000000001",
            activePageId = "p1",
            pages = listOf(
                DashboardPage(id = "p1", title = "Main", showVoltsStrip = true, slots = listOf(activeSlot)),
                DashboardPage(id = "p2", title = "Other", showVoltsStrip = false, slots = listOf(otherPageAlarmSlot, otherPageNoAlarmSlot)),
            ),
        )
        val seed = DashSeedData(
            channels = listOf(
                DashSeedChannelData(0x7E0, 0x7E8, 0x1001, 0, 16, 1, "bar", "Actual", true, 5.0),
                DashSeedChannelData(0x7E0, 0x7E8, 0x1002, 0, 16, 1, "bar", "Specified", true, 5.0),
                DashSeedChannelData(0x7E0, 0x7E8, 0x1003, 0, 8, 1, "V", "Batt", true, 1.0),
                DashSeedChannelData(0x7E2, 0x7EA, 0x3001, 0, 16, 0, "C", "BoundBg", true, 1.0),
                DashSeedChannelData(0x7E3, 0, 0x4001, 0, 16, 0, "u", "InvalidResp", true, 1.0),
            ),
            pages = emptyList(),
            boundAlarms = listOf(
                DashSeedBoundAlarmData(channelIndex = 3, pageIndex = 1, maxAt = 100.0, maxOff = 95.0, minAt = null, minOff = null),
                DashSeedBoundAlarmData(channelIndex = 4, pageIndex = 1, maxAt = 10.0, maxOff = 8.0, minAt = null, minOff = null),
            ),
            stripVoltsChannel = 2,
            stopwatchSpeedChannel = 0,
            driftAlarms = listOf(
                DashSeedDriftAlarmData(
                    channelIndex = 0,
                    specifiedChannelIndex = 1,
                    pageIndex = 0,
                    percent = 15.0,
                    offPercent = 10.0,
                    holdMs = 1_000L,
                    minSetpoint = 1.0,
                ),
            ),
        )

        // Stopwatch override returns ONLY the timing subscription
        val timingOverride = DesiredSubscription(
            key = DidKey(0x7E0, 0x7E8, 0x1001),
            periodMs = 50,
            priority = SubscriptionPriorityData.TIMING,
        )
        assertEquals(
            listOf(timingOverride),
            VagcanApp.buildDesiredSubscriptions(config, seed, timingOverride),
        )

        // Telemetry mode includes active page, active-page drift specified at fastest cadence (50 ms),
        // background bound/drift alarms at 1000 ms, other-page alarm slots at 1000 ms, and strip volts,
        // while excluding other-page non-alarm slots and invalid responseId <= 0 channels.
        val desired = VagcanApp.buildDesiredSubscriptions(config, seed, null)
        val diff = SubscriptionDiffEngine().diffDesired(desired)
        val byDid = diff.toSubscribe.associateBy { it.key.did }

        assertEquals(50, byDid[0x1001]?.periodMs)
        assertEquals(50, byDid[0x1002]?.periodMs) // active page drift specified promoted to active fastest cadence
        assertEquals(1_000, byDid[0x3001]?.periodMs) // background DashSeed bound alarm
        assertEquals(1_000, byDid[0x2005]?.periodMs) // other-page slot with alarmMaxAt
        assertEquals(1_000, byDid[0x1003]?.periodMs) // showVoltsStrip
        assertTrue(0x2006 !in byDid) // other-page slot without alarms excluded
        assertTrue(0x4001 !in byDid) // responseId <= 0 skipped
    }
}
