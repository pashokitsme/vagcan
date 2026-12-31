package dev.vagcan.dash.car

import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.FaultScanState
import dev.vagcan.dash.ble.LiveReading
import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.ble.TelemetryReadingEvent
import dev.vagcan.dash.ble.TelemetryState
import dev.vagcan.dash.ble.UnitFaultResult
import dev.vagcan.dash.ble.UnitFaultStatus
import dev.vagcan.dash.core.DecodedReadingData
import dev.vagcan.dash.core.DecodedValueData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.LoadedProfileEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Strictly opt-in, 100% profile-driven preview data generator for testing Android Auto UI on DHU
 * without a live ESP32-C3 / vehicle.
 *
 * - Reads ONLY real channels, units, alarm thresholds, stopwatch config, and ODX/VCDS DTC texts
 *   from the currently imported `.vagprofile` + `DashboardConfig` (zero hardcoded vehicle data).
 * - OFF by default; when active, [CarDashboardState.isPreviewMode] displays an amber `PREVIEW`
 *   badge so synthetic preview values can never be mistaken for live ECU telemetry.
 */
class CarPreviewFeed(
    scope: CoroutineScope,
    private val previewEnabled: StateFlow<Boolean>,
    private val dashboardConfig: StateFlow<DashboardConfig?>,
    private val activeProfile: StateFlow<LoadedProfileEntry?>,
    private val currentMode: () -> CarDashboardMode,
) : AutoCloseable {

    private val feedJob = SupervisorJob(scope.coroutineContext[Job])
    private val feedScope = CoroutineScope(scope.coroutineContext + feedJob + Dispatchers.Default)

    private val _telemetry = MutableStateFlow(TelemetryState())
    val telemetry: StateFlow<TelemetryState> = _telemetry.asStateFlow()

    private val _readingEvents = MutableSharedFlow<TelemetryReadingEvent>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val readingEvents: SharedFlow<TelemetryReadingEvent> = _readingEvents.asSharedFlow()

    private val histories = HashMap<ReadingKey, ArrayDeque<Double>>()
    private var cachedFaultVin: String? = null
    private var cachedFaults: List<UnitFaultResult> = emptyList()
    private var boardAtMs: Long = 1_000L
    private var stopwatchCycleStartMs: Long = 1_000L
    private var lastMode: CarDashboardMode = CarDashboardMode.TELEMETRY

    init {
        feedScope.launch {
            while (isActive) {
                if (!previewEnabled.value) {
                    histories.clear()
                    cachedFaultVin = null
                    cachedFaults = emptyList()
                    delay(200L)
                    continue
                }
                tickOnce()
                delay(TICK_MS)
            }
        }
    }

    fun resetStopwatchCycle() {
        stopwatchCycleStartMs = boardAtMs
    }

    fun refreshFaults() {
        cachedFaultVin = null
    }

    override fun close() {
        feedJob.cancel()
    }

    private fun tickOnce() {
        boardAtMs += TICK_MS
        val wallMs = System.currentTimeMillis()
        val profile = activeProfile.value
        val config = dashboardConfig.value
        val mode = currentMode()
        if (mode == CarDashboardMode.STOPWATCH && lastMode != CarDashboardMode.STOPWATCH) {
            stopwatchCycleStartMs = boardAtMs
        }
        lastMode = mode

        val vin = profile?.meta?.vin
        if (profile != null && cachedFaultVin != vin) {
            cachedFaults = buildPreviewFaults(profile)
            cachedFaultVin = vin
        } else if (profile == null) {
            cachedFaults = emptyList()
            cachedFaultVin = null
        }

        val readings = LinkedHashMap<ReadingKey, LiveReading>()
        val tSec = boardAtMs / 1000.0

        // Synthesize smooth 20 Hz readings for every real slot in the imported DashboardConfig.
        val activePageSlotIds = config?.activePage()?.slots?.mapTo(HashSet()) { it.id }.orEmpty()
        val allSlots = config?.pages?.flatMap { it.slots }.orEmpty()
        var alarmSlotAssigned = false
        for ((index, slot) in allSlots.withIndex()) {
            val key = ReadingKey(slot.requestId, slot.did, slot.bitOffset)
            if (readings.containsKey(key)) continue

            val (baseMin, baseMax) = inferRange(slot)
            val span = (baseMax - baseMin).coerceAtLeast(1.0)
            val phase = index * 1.17
            val freq = 0.14 + (index % 5) * 0.045
            val wave = 0.5 + 0.34 * sin(2.0 * PI * freq * tSec + phase) +
                0.08 * sin(2.0 * PI * (freq * 2.7) * tSec + phase * 1.9)
            var value = baseMin + span * wave.coerceIn(0.05, 0.95)

            // Only nudge one alarmed slot on the CURRENT active page so preview never hijacks
            // page navigation while browsing across pages.
            val alarmMax = slot.alarmMaxAt
            if (!alarmSlotAssigned &&
                slot.id in activePageSlotIds &&
                alarmMax != null &&
                alarmMax.isFinite()
            ) {
                alarmSlotAssigned = true
                val cyclePos = (boardAtMs % 24_000L)
                if (cyclePos in 12_000L..15_500L) {
                    value = alarmMax + (abs(alarmMax) * 0.04).coerceAtLeast(1.5)
                }
            }

            val historyQueue = histories.getOrPut(key) { ArrayDeque(HISTORY_CAP) }
            if (historyQueue.size >= HISTORY_CAP) {
                historyQueue.removeFirst()
            }
            historyQueue.addLast(value)

            val formatted = "%.${slot.decimals.coerceIn(0, 4)}f".format(Locale.US, value)
            readings[key] = LiveReading(
                valueText = formatted,
                numericValue = value,
                stateLabel = null,
                unitText = slot.unitText,
                boardAtMs = boardAtMs,
                receivedAtMs = wallMs,
                history = historyQueue.toList(),
            )

            // Also synthesize the paired target / setpoint reading when the profile defines one.
            val spReq = slot.setpointRequestId
            val spDid = slot.setpointDid
            val spOff = slot.setpointBitOffset
            if (spReq != null && spDid != null && spOff != null) {
                val spKey = ReadingKey(spReq, spDid, spOff)
                if (!readings.containsKey(spKey)) {
                    val targetWave = 0.5 + 0.34 * sin(2.0 * PI * freq * (tSec + 0.35) + phase)
                    val targetVal = (baseMin + span * targetWave.coerceIn(0.08, 0.96))
                    val spHistory = histories.getOrPut(spKey) { ArrayDeque(HISTORY_CAP) }
                    if (spHistory.size >= HISTORY_CAP) {
                        spHistory.removeFirst()
                    }
                    spHistory.addLast(targetVal)
                    readings[spKey] = LiveReading(
                        valueText = "%.${slot.decimals.coerceIn(0, 4)}f".format(Locale.US, targetVal),
                        numericValue = targetVal,
                        stateLabel = null,
                        unitText = slot.unitText,
                        boardAtMs = boardAtMs,
                        receivedAtMs = wallMs,
                        history = spHistory.toList(),
                    )
                }
            }
        }

        // Populate battery volts strip if profile dash seed defines one.
        val seed = profile?.handle?.dashSeed()
        val voltsCh = seed?.stripVoltsChannel?.let { seed.channels.getOrNull(it) }
        if (voltsCh != null) {
            val vKey = ReadingKey(voltsCh.requestId, voltsCh.did, voltsCh.bitOffset)
            if (!readings.containsKey(vKey)) {
                val vVal = 14.2 + 0.12 * sin(tSec * 0.6)
                readings[vKey] = LiveReading(
                    valueText = String.format(Locale.US, "%.1f", vVal),
                    numericValue = vVal,
                    stateLabel = null,
                    unitText = voltsCh.unitText.ifBlank { "V" },
                    boardAtMs = boardAtMs,
                    receivedAtMs = wallMs,
                    history = listOf(vVal),
                )
            }
        }

        // Emit Stopwatch speed samples strictly on boardAtMs when in Stopwatch mode.
        val sw = seed?.stopwatch
        if (mode == CarDashboardMode.STOPWATCH && sw != null && sw.kmHPerUnit > 0.0) {
            val kmh = computePreviewStopwatchSpeedKmh(boardAtMs - stopwatchCycleStartMs)
            val rawUnits = kmh / sw.kmHPerUnit
            _readingEvents.tryEmit(
                TelemetryReadingEvent.Decoded(
                    requestId = sw.requestId,
                    did = sw.did,
                    boardAtMs = boardAtMs,
                    readings = listOf(
                        DecodedReadingData(
                            did = sw.did,
                            bitOffset = sw.bitOffset,
                            bitLength = sw.bitLength,
                            name = sw.label,
                            unitText = sw.unitText,
                            value = DecodedValueData.Number(rawUnits),
                        ),
                    ),
                ),
            )
        }

        val activeCount = config?.activePage()?.slots?.size ?: 0
        _telemetry.value = TelemetryState(
            connectionState = BleConnectionState.CONNECTED,
            deviceName = "vagcan-preview",
            negotiatedMtu = 247,
            quietOledActive = true,
            activeSubscriptionCount = activeCount.coerceAtLeast(1),
            readingsPerSecond = 20.0,
            readings = readings,
            faultScan = FaultScanState(
                scanning = false,
                progressText = null,
                scannedAtMs = wallMs,
                includeAllStatus = false,
                results = cachedFaults,
            ),
        )
    }

    private fun computePreviewStopwatchSpeedKmh(elapsedMs: Long): Double {
        val cycleMs = elapsedMs.coerceAtLeast(0L) % 15_500L
        return when {
            // Standstill arming hold (1.6 s at 0 km/h -> READY / GO)
            cycleMs < 1_800L -> 0.0
            // Smooth 0 -> 114 km/h acceleration pull (~3.4 s to 60, ~7.2 s to 100)
            cycleMs < 10_000L -> {
                val t = (cycleMs - 1_800L) / 1000.0
                (16.8 * t - 0.36 * t * t).coerceIn(0.0, 118.0)
            }
            // Hold at cruise then decelerate cleanly before next loop
            cycleMs < 14_000L -> 112.0
            else -> 0.0
        }
    }

    private fun inferRange(slot: ChannelSlot): Pair<Double, Double> {
        val cMin = slot.chartMin
        val cMax = slot.chartMax
        if (cMin != null && cMax != null && cMax > cMin) {
            return cMin to cMax
        }
        val aMin = slot.alarmMinAt
        val aMax = slot.alarmMaxAt
        if (aMin != null && aMax != null && aMax > aMin) {
            return aMin to aMax
        }
        if (aMax != null && aMax > 0.0) {
            return (aMax * 0.25) to (aMax * 0.92)
        }
        val unit = slot.unitText.trim().lowercase(Locale.ROOT)
        return when {
            unit.contains("°c") || unit == "c" -> 78.0 to 104.0
            unit == "v" || unit == "mv" -> if (unit == "mv") 13800.0 to 14400.0 else 13.6 to 14.5
            unit.contains("bar") && !unit.contains("mbar") -> 0.9 to 2.2
            unit.contains("mbar") || unit.contains("hpa") -> 980.0 to 2250.0
            unit.contains("rpm") || unit.contains("/min") -> 750.0 to 4800.0
            unit.contains("km/h") -> 40.0 to 115.0
            unit == "%" -> 12.0 to 82.0
            unit.contains("nm") -> 40.0 to 260.0
            unit.contains("g/s") -> 4.0 to 95.0
            unit.contains("°") -> -4.0 to 18.0
            else -> 10.0 to 90.0
        }
    }

    private fun buildPreviewFaults(profile: LoadedProfileEntry): List<UnitFaultResult> {
        val units = profile.handle.units()
        val sampleMeta = listOf(
            124_850 to "2026-12-30 18:42",
            124_612 to "2026-12-28 09:15",
            123_940 to "2026-12-21 14:07",
            123_105 to "2026-12-14 20:33",
        )
        var faultyUnitsAssigned = 0
        var metaCursor = 0

        return units.map { unit ->
            val unitLabel = buildString {
                if (unit.number != null) {
                    append(String.format(Locale.US, "%02X ", unit.number))
                }
                append(unit.name?.takeIf { it.isNotBlank() } ?: String.format(Locale.US, "ECU 0x%03X", unit.requestId))
            }
            val sampled = if (faultyUnitsAssigned < 3 && unit.dtcCount > 0) {
                val raw = profile.handle.sampleDtcs(unit.requestId, if (faultyUnitsAssigned == 0) 2 else 1)
                if (raw.isNotEmpty()) {
                    faultyUnitsAssigned++
                    raw.map { dtc ->
                        val (km, ts) = sampleMeta[metaCursor++ % sampleMeta.size]
                        dtc.copy(mileageKm = km, timestampText = ts)
                    }
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }
            UnitFaultResult(
                requestId = unit.requestId,
                responseId = unit.responseId,
                unitName = unitLabel,
                status = UnitFaultStatus.OK,
                faults = sampled,
            )
        }
    }

    companion object {
        private const val TICK_MS = 50L
        private const val HISTORY_CAP = 60
    }
}
