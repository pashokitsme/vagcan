package dev.vagcan.dash.data

import dev.vagcan.dash.core.ChannelSummaryData
import dev.vagcan.dash.core.DashSeedBoundAlarmData
import dev.vagcan.dash.core.DashSeedChannelData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DashSeedDriftAlarmData
import dev.vagcan.dash.core.DashSeedPageData
import dev.vagcan.dash.core.DashSeedStopwatchData
import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.core.DecodedReadingData
import dev.vagcan.dash.core.ProfileHandle
import dev.vagcan.dash.core.ProfileSummaryData
import dev.vagcan.dash.core.UnitSummaryData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DashboardConfigTest {
    @Test
    fun dashboardConfigRoundTripsThroughJsonPreservingAllFields() {
        val original = DashboardConfig(
            version = 1,
            vin = "SYNTHVIN000000001",
            activePageId = "page-2",
            pages = listOf(
                DashboardPage(
                    id = "page-1",
                    title = "Main",
                    showVoltsStrip = true,
                    slots = listOf(
                        ChannelSlot(
                            id = "page-1-slot-1",
                            requestId = 0x7E0,
                            responseId = 0x7E8,
                            did = 0x1001,
                            bitOffset = 0,
                            bitLength = 16,
                            label = "Synth Speed",
                            unitText = "/min",
                            decimals = 0,
                            cadenceHz = 20,
                            widgetStyle = WidgetStyle.GAUGE,
                            alarmMaxAt = 6500.0,
                            alarmMaxOff = 6200.0,
                            alarmMinAt = 500.0,
                            alarmMinOff = 600.0,
                        ),
                    ),
                ),
                DashboardPage(
                    id = "page-2",
                    title = "Trend",
                    showVoltsStrip = false,
                    slots = listOf(
                        ChannelSlot(
                            id = "page-2-slot-1",
                            requestId = 0x7E0,
                            responseId = 0x7E8,
                            did = 0x1002,
                            bitOffset = 0,
                            bitLength = 16,
                            label = "Synth Temp",
                            unitText = "C",
                            decimals = 1,
                            cadenceHz = 1,
                            widgetStyle = WidgetStyle.CHART,
                            chartMin = -20.0,
                            chartMax = 140.0,
                        ),
                    ),
                ),
            ),
        )

        val encoded = DashboardConfigRepository.json.encodeToString(DashboardConfig.serializer(), original)
        val decoded = DashboardConfigRepository.json.decodeFromString(DashboardConfig.serializer(), encoded)
        assertEquals(original, decoded)
        assertEquals(1, decoded.version)
        assertEquals("page-2", decoded.activePage()?.id)
    }

    @Test
    fun seedsFromDashSeedPreservingResponseIdCadenceSnappingChartBoundsAndAlarms() {
        val seed = DashSeedData(
            channels = listOf(
                DashSeedChannelData(
                    requestId = 0x7E0,
                    responseId = 0x7E8,
                    did = 0x1001,
                    bitOffset = 0,
                    bitLength = 16,
                    decimals = 0,
                    unitText = "/min",
                    label = "Synth RPM",
                    proven = true,
                    hz = 18.0, // snaps to 20 Hz
                ),
                DashSeedChannelData(
                    requestId = 0x7E1,
                    responseId = 0x7E9,
                    did = 0x2002,
                    bitOffset = 8,
                    bitLength = 8,
                    decimals = 1,
                    unitText = "C",
                    label = "Synth Oil",
                    proven = true,
                    hz = 1.5, // snaps to 1 Hz
                ),
                DashSeedChannelData(
                    requestId = 0x7E0,
                    responseId = 0x7E8,
                    did = 0x1003,
                    bitOffset = 0,
                    bitLength = 16,
                    decimals = 2,
                    unitText = "bar",
                    label = "Synth Pressure",
                    proven = true,
                    hz = 6.0, // snaps to 5 Hz
                ),
            ),
            pages = listOf(
                DashSeedPageData.Values(
                    title = "Core",
                    channelIndices = listOf(0, 1, 2),
                    volts = true,
                ),
                DashSeedPageData.Chart(
                    title = "Pressure Chart",
                    channelIndex = 2,
                    min = 0.0,
                    max = 3.0,
                    volts = false,
                ),
            ),
            boundAlarms = listOf(
                DashSeedBoundAlarmData(
                    channelIndex = 0,
                    pageIndex = 0,
                    maxAt = 6500.0,
                    maxOff = 6200.0,
                    minAt = 500.0,
                    minOff = 600.0,
                ),
                DashSeedBoundAlarmData(
                    channelIndex = 2,
                    pageIndex = 1,
                    maxAt = 2.6,
                    maxOff = 2.4,
                    minAt = null,
                    minOff = null,
                ),
            ),
            stripVoltsChannel = null,
            stopwatchSpeedChannel = 0,
            driftAlarms = listOf(
                DashSeedDriftAlarmData(
                    channelIndex = 2,
                    specifiedChannelIndex = 0,
                    pageIndex = 1,
                    percent = 15.0,
                    offPercent = 10.0,
                    holdMs = 1000L,
                    minSetpoint = 1.0,
                ),
            ),
            stopwatch = DashSeedStopwatchData(
                speedChannel = 0,
                requestId = 0x7E0,
                responseId = 0x7E8,
                did = 0x1001,
                bitOffset = 0,
                bitLength = 16,
                signed = false,
                bigEndian = true,
                label = "Synth RPM",
                unitText = "/min",
                kmHPerUnit = 1.0,
                marks = listOf(60, 100),
            ),
        )

        val profile = FakeProfileHandle(vin = "SYNTHVIN000000001", seed = seed)
        val config = DashboardConfigRepository.seedFromProfile(profile)

        assertEquals(1, config.version)
        assertEquals("SYNTHVIN000000001", config.vin)
        assertEquals(2, config.pages.size)
        assertEquals("page-1", config.activePageId)

        val valuesPage = config.pages[0]
        assertEquals("Core", valuesPage.title)
        assertTrue(valuesPage.showVoltsStrip)
        assertEquals(3, valuesPage.slots.size)

        val slot0 = valuesPage.slots[0]
        assertEquals(0x7E0, slot0.requestId)
        assertEquals(0x7E8, slot0.responseId)
        assertEquals(0x1001, slot0.did)
        assertEquals(20, slot0.cadenceHz)
        assertEquals(WidgetStyle.NUMERIC, slot0.widgetStyle)
        assertEquals(6500.0, slot0.alarmMaxAt!!, 1e-9)
        assertEquals(6200.0, slot0.alarmMaxOff!!, 1e-9)
        assertEquals(500.0, slot0.alarmMinAt!!, 1e-9)
        assertEquals(600.0, slot0.alarmMinOff!!, 1e-9)

        val slot1 = valuesPage.slots[1]
        assertEquals(0x7E1, slot1.requestId)
        assertEquals(0x7E9, slot1.responseId)
        assertEquals(1, slot1.cadenceHz)
        assertNull(slot1.alarmMaxAt)

        val slot2 = valuesPage.slots[2]
        assertEquals(5, slot2.cadenceHz)

        val chartPage = config.pages[1]
        assertEquals("Pressure Chart", chartPage.title)
        assertFalse(chartPage.showVoltsStrip)
        assertEquals(1, chartPage.slots.size)
        val chartSlot = chartPage.slots[0]
        assertEquals(WidgetStyle.CHART, chartSlot.widgetStyle)
        assertEquals(0.0, chartSlot.chartMin!!, 1e-9)
        assertEquals(3.0, chartSlot.chartMax!!, 1e-9)
        assertEquals(0x7E8, chartSlot.responseId)
        assertEquals(2.6, chartSlot.alarmMaxAt!!, 1e-9)
        assertEquals(2.4, chartSlot.alarmMaxOff!!, 1e-9)
    }

    @Test
    fun seedsStarterPageFromUpToFourProvenLinearChannelsOrEmptyLivePageWhenDashSeedAbsent() {
        val unit0 = UnitSummaryData(0x7E0, 0x7E8, 1, "Unit A", null, null, null, null, 7, 0)
        val channels = listOf(
            // Unproven linear -> skipped
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1000, 0, 16, "Unproven", "u", null, false, "linear"),
            // Proven enum -> skipped
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1001, 0, 8, "State", "", null, true, "enum"),
            // Five proven linear -> first 4 picked
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1002, 0, 16, "Ch1", "u1", null, true, "linear"),
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1003, 0, 16, "Ch2", "u2", null, true, "linear"),
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1004, 0, 16, "Ch3", "u3", null, true, "linear"),
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1005, 0, 16, "Ch4", "u4", null, true, "linear"),
            ChannelSummaryData(0x7E0, 0x7E8, "Unit A", 0x1006, 0, 16, "Ch5", "u5", null, true, "linear"),
        )

        val profileWithProven = FakeProfileHandle(
            vin = "SYNTHVIN000000002",
            seed = null,
            unitsList = listOf(unit0),
            channelsByUnit = mapOf(0x7E0 to channels),
        )
        val starter = DashboardConfigRepository.seedFromProfile(profileWithProven)
        assertEquals(1, starter.pages.size)
        assertEquals("Live", starter.pages[0].title)
        assertEquals(listOf("Ch1", "Ch2", "Ch3", "Ch4"), starter.pages[0].slots.map { it.label })
        assertTrue(starter.pages[0].slots.all { it.responseId == 0x7E8 })

        val emptyProfile = FakeProfileHandle(
            vin = "SYNTHVIN000000003",
            seed = null,
            unitsList = listOf(unit0),
            channelsByUnit = mapOf(0x7E0 to channels.take(2)),
        )
        val emptyStarter = DashboardConfigRepository.seedFromProfile(emptyProfile)
        assertEquals(1, emptyStarter.pages.size)
        assertEquals("Live", emptyStarter.pages[0].title)
        assertTrue(emptyStarter.pages[0].slots.isEmpty())
    }

    @Test
    fun repositoryPersistsAtomicallyReloadsResetsAndDeletesPerVin() {
        val tempDir = Files.createTempDirectory("vagcan-dashboards-test").toFile()
        try {
            val repo = DashboardConfigRepository(tempDir)
            val profile = FakeProfileHandle(vin = "SYNTHVIN000000009", seed = null)

            assertNull(repo.load("SYNTHVIN000000009").getOrThrow())

            val seeded = repo.loadOrSeed(profile).getOrThrow()
            assertEquals("Live", seeded.pages.single().title)

            val edited = seeded.copy(
                pages = listOf(seeded.pages.single().copy(title = "Custom Page")),
            )
            assertTrue(repo.save(edited).isSuccess)

            val reloaded = repo.loadOrSeed(profile).getOrThrow()
            assertEquals("Custom Page", reloaded.pages.single().title)

            val reset = repo.resetToSeed(profile).getOrThrow()
            assertEquals("Live", reset.pages.single().title)

            assertTrue(repo.deleteForVin("SYNTHVIN000000009").getOrThrow())
            assertNull(repo.load("SYNTHVIN000000009").getOrThrow())

            // Path traversal VINs rejected
            assertTrue(repo.load("../escape").isFailure)
            assertTrue(repo.save(edited.copy(vin = "../escape")).isFailure)
            assertNotNull(repo.deleteForVin("../escape").exceptionOrNull())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private class FakeProfileHandle(
        private val vin: String,
        private val seed: DashSeedData?,
        private val unitsList: List<UnitSummaryData> = emptyList(),
        private val channelsByUnit: Map<Int, List<ChannelSummaryData>> = emptyMap(),
    ) : ProfileHandle {
        override fun summary(): ProfileSummaryData = ProfileSummaryData(
            vin = vin,
            exportedAt = "2026-12-31T14:00:00Z",
            sourceKind = "odis",
            project = "SYNTH",
            language = "en",
            faultLanguage = "en",
            sha256 = "0".repeat(64),
            unitCount = unitsList.size,
            channelCount = channelsByUnit.values.sumOf { it.size },
            dtcCount = 0,
            hasDashPlan = seed != null,
        )

        override fun units(): List<UnitSummaryData> = unitsList

        override fun channelsForUnit(requestId: Int): List<ChannelSummaryData> =
            channelsByUnit[requestId].orEmpty()

        override fun allChannels(): List<ChannelSummaryData> = channelsByUnit.values.flatten()

        override fun dashSeed(): DashSeedData? = seed

        override fun decodeReadingPdu(
            requestId: Int,
            did: Int,
            pdu: ByteArray,
        ): Result<List<DecodedReadingData>> = Result.success(emptyList())

        override fun decodeDtcPdu(requestId: Int, pdu: ByteArray): Result<List<DecodedDtcData>> =
            Result.success(emptyList())

        override fun close() {}
    }
}
