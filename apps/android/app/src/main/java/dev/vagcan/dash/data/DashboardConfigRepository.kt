package dev.vagcan.dash.data

import dev.vagcan.dash.core.DashSeedBoundAlarmData
import dev.vagcan.dash.core.DashSeedChannelData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DashSeedPageData
import dev.vagcan.dash.core.ProfileHandle
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Atomic per-VIN JSON persistence for [DashboardConfig] under `filesDir/dashboards/<vin>.json`,
 * plus data-driven seeding from `CarProfile.dash` (or proven linear profile channels when absent).
 */
class DashboardConfigRepository(
    private val dashboardsDir: File,
) {
    private val lock = Any()

    fun load(vin: String): Result<DashboardConfig?> {
        val safeVin = ProfileRepository.validateVin(vin).getOrElse { return Result.failure(it) }
        return synchronized(lock) {
            val file = configFile(safeVin)
            if (!file.isFile) return@synchronized Result.success(null)
            try {
                val decoded = json.decodeFromString(DashboardConfig.serializer(), file.readText())
                Result.success(decoded)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    fun loadOrSeed(profile: ProfileHandle): Result<DashboardConfig> {
        val vin = profile.summary().vin
        val safeVin = ProfileRepository.validateVin(vin).getOrElse { return Result.failure(it) }
        return synchronized(lock) {
            val existing = load(safeVin).getOrNull()
            if (existing != null && existing.pages.isNotEmpty()) {
                val enriched = enrichMissingSetpoints(existing, profile.dashSeed())
                if (enriched != existing) {
                    save(enriched)
                }
                return@synchronized Result.success(enriched)
            }
            val seeded = seedFromProfile(profile)
            save(seeded).map { seeded }
        }
    }

    fun save(config: DashboardConfig): Result<Unit> {
        val safeVin = ProfileRepository.validateVin(config.vin).getOrElse { return Result.failure(it) }
        return synchronized(lock) {
            try {
                val normalized = config.copy(
                    version = DashboardConfig.CURRENT_VERSION,
                    vin = safeVin,
                )
                val payload = json.encodeToString(DashboardConfig.serializer(), normalized)
                    .toByteArray(Charsets.UTF_8)
                ProfileRepository.writeAtomically(configFile(safeVin), payload)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    fun resetToSeed(profile: ProfileHandle): Result<DashboardConfig> {
        val seeded = seedFromProfile(profile)
        return save(seeded).map { seeded }
    }

    fun deleteForVin(vin: String): Result<Boolean> {
        val safeVin = ProfileRepository.validateVin(vin).getOrElse { return Result.failure(it) }
        return synchronized(lock) {
            val file = configFile(safeVin)
            if (!file.exists()) {
                Result.success(false)
            } else if (file.delete()) {
                Result.success(true)
            } else {
                Result.failure(IOException("Failed to delete dashboard config for VIN $safeVin"))
            }
        }
    }

    private fun configFile(vin: String): File = File(dashboardsDir, "$vin.json")

    companion object {
        private const val MAX_STARTER_SLOTS = 4
        private const val SCALING_LINEAR = "linear"

        val json: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        /**
         * Build an initial [DashboardConfig] strictly from the imported profile:
         * - When [ProfileHandle.dashSeed] is present, maps its `Values` / `Chart` pages,
         *   resolved `requestId`/`responseId` channels, snapped cadences (`20`/`5`/`1` Hz),
         *   and `DashSeedBoundAlarmData` hysteresis bounds.
         * - Otherwise, creates one `"Live"` page populated with up to 4 proven linear channels
         *   from the first unit (or an empty `"Live"` page if none exist).
         */
        fun seedFromProfile(profile: ProfileHandle): DashboardConfig {
            val vin = profile.summary().vin
            val seed = profile.dashSeed()
            if (seed != null && seed.pages.isNotEmpty()) {
                return buildFromDashSeed(vin, seed)
            }
            return buildStarterConfig(vin, profile)
        }

        private fun buildFromDashSeed(vin: String, seed: DashSeedData): DashboardConfig {
            val alarmsByKey = HashMap<Pair<Int, Int>, MergedBounds>()
            for (alarm in seed.boundAlarms) {
                val key = alarm.pageIndex to alarm.channelIndex
                val prev = alarmsByKey[key]
                alarmsByKey[key] = MergedBounds(
                    maxAt = alarm.maxAt ?: prev?.maxAt,
                    maxOff = alarm.maxOff ?: prev?.maxOff,
                    minAt = alarm.minAt ?: prev?.minAt,
                    minOff = alarm.minOff ?: prev?.minOff,
                )
            }

            val pages = seed.pages.mapIndexed { pageIdx, seedPage ->
                val pageId = "page-${pageIdx + 1}"
                when (seedPage) {
                    is DashSeedPageData.Values -> {
                        val slots = seedPage.channelIndices.mapIndexedNotNull { slotIdx, chIdx ->
                            val ch = seed.channels.getOrNull(chIdx) ?: return@mapIndexedNotNull null
                            slotFromSeedChannel(
                                id = "$pageId-slot-${slotIdx + 1}",
                                channel = ch,
                                allChannels = seed.channels,
                                style = WidgetStyle.NUMERIC,
                                chartMin = null,
                                chartMax = null,
                                bounds = alarmsByKey[pageIdx to chIdx],
                            )
                        }
                        DashboardPage(
                            id = pageId,
                            title = seedPage.title.ifBlank { "Page ${pageIdx + 1}" },
                            showVoltsStrip = seedPage.volts,
                            slots = slots,
                        )
                    }

                    is DashSeedPageData.Chart -> {
                        val ch = seed.channels.getOrNull(seedPage.channelIndex)
                        val slots = if (ch != null) {
                            listOf(
                                slotFromSeedChannel(
                                    id = "$pageId-slot-1",
                                    channel = ch,
                                    allChannels = seed.channels,
                                    style = WidgetStyle.CHART,
                                    chartMin = seedPage.min,
                                    chartMax = seedPage.max,
                                    bounds = alarmsByKey[pageIdx to seedPage.channelIndex],
                                ),
                            )
                        } else {
                            emptyList()
                        }
                        DashboardPage(
                            id = pageId,
                            title = seedPage.title.ifBlank { "Chart ${pageIdx + 1}" },
                            showVoltsStrip = seedPage.volts,
                            slots = slots,
                        )
                    }
                }
            }

            return DashboardConfig(
                version = DashboardConfig.CURRENT_VERSION,
                vin = vin,
                pages = pages,
                activePageId = pages.firstOrNull()?.id,
            )
        }

        private fun slotFromSeedChannel(
            id: String,
            channel: DashSeedChannelData,
            allChannels: List<DashSeedChannelData>,
            style: WidgetStyle,
            chartMin: Double?,
            chartMax: Double?,
            bounds: MergedBounds?,
        ): ChannelSlot {
            val target = channel.setpoint?.let { allChannels.getOrNull(it) }
            return ChannelSlot(
                id = id,
                requestId = channel.requestId,
                responseId = channel.responseId,
                did = channel.did,
                bitOffset = channel.bitOffset,
                bitLength = channel.bitLength,
                label = channel.label,
                unitText = channel.unitText,
                decimals = channel.decimals,
                cadenceHz = ChannelSlot.snapCadenceHz(channel.hz),
                widgetStyle = style,
                chartMin = chartMin,
                chartMax = chartMax,
                alarmMaxAt = bounds?.maxAt,
                alarmMaxOff = bounds?.maxOff,
                alarmMinAt = bounds?.minAt,
                alarmMinOff = bounds?.minOff,
                setpointRequestId = target?.requestId,
                setpointResponseId = target?.responseId,
                setpointDid = target?.did,
                setpointBitOffset = target?.bitOffset,
                setpointBitLength = target?.bitLength,
            )
        }

        private fun enrichMissingSetpoints(
            config: DashboardConfig,
            seed: DashSeedData?,
        ): DashboardConfig {
            if (seed == null || seed.channels.isEmpty()) return config
            val targetsByKey = HashMap<Triple<Int, Int, Int>, DashSeedChannelData>()
            for (ch in seed.channels) {
                val target = ch.setpoint?.let { seed.channels.getOrNull(it) } ?: continue
                targetsByKey[Triple(ch.requestId, ch.did, ch.bitOffset)] = target
            }
            if (targetsByKey.isEmpty()) return config

            var changed = false
            val updatedPages = config.pages.map { page ->
                val updatedSlots = page.slots.map { slot ->
                    if (slot.hasSetpoint) return@map slot
                    val target = targetsByKey[Triple(slot.requestId, slot.did, slot.bitOffset)]
                        ?: return@map slot
                    changed = true
                    slot.copy(
                        setpointRequestId = target.requestId,
                        setpointResponseId = target.responseId,
                        setpointDid = target.did,
                        setpointBitOffset = target.bitOffset,
                        setpointBitLength = target.bitLength,
                    )
                }
                page.copy(slots = updatedSlots)
            }
            return if (changed) config.copy(pages = updatedPages) else config
        }

        private fun buildStarterConfig(vin: String, profile: ProfileHandle): DashboardConfig {
            val firstUnit = profile.units().firstOrNull()
            val starterChannels = if (firstUnit != null) {
                profile.channelsForUnit(firstUnit.requestId)
                    .filter { it.proven && it.scalingKind.equals(SCALING_LINEAR, ignoreCase = true) }
                    .take(MAX_STARTER_SLOTS)
            } else {
                emptyList()
            }

            val slots = starterChannels.mapIndexed { idx, ch ->
                ChannelSlot(
                    id = "page-1-slot-${idx + 1}",
                    requestId = ch.requestId,
                    responseId = ch.responseId,
                    did = ch.did,
                    bitOffset = ch.bitOffset,
                    bitLength = ch.bitLength,
                    label = ch.name,
                    unitText = ch.unitText,
                    decimals = 1,
                    cadenceHz = ChannelSlot.DEFAULT_CADENCE_HZ,
                    widgetStyle = WidgetStyle.NUMERIC,
                )
            }

            val page = DashboardPage(
                id = "page-1",
                title = "Live",
                showVoltsStrip = true,
                slots = slots,
            )
            return DashboardConfig(
                version = DashboardConfig.CURRENT_VERSION,
                vin = vin,
                pages = listOf(page),
                activePageId = page.id,
            )
        }

        private data class MergedBounds(
            val maxAt: Double?,
            val maxOff: Double?,
            val minAt: Double?,
            val minOff: Double?,
        )
    }
}
