package dev.vagcan.dash.ble

import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.core.DecodedReadingData
import dev.vagcan.dash.core.DecodedValueData
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Coarse BLE link lifecycle state surfaced to both Phone companion UI and Android Auto.
 */
enum class BleConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    HANDSHAKING,
    CONNECTED,
    RECONNECTING,
    PERMISSION_REQUIRED,
    ERROR,
}

/**
 * Nearby BLE peripheral discovered via dual OR'd scan filters (`NUS_SERVICE` or `"vagcan-dash"`).
 */
data class DiscoveredBoard(
    val name: String?,
    val address: String,
    val rssi: Int,
    val lastSeenMs: Long,
)

/**
 * Composite key identifying one decoded telemetry sub-field within a UDS `0x22` DID response.
 */
data class ReadingKey(
    val requestId: Int,
    val did: Int,
    val bitOffset: Int,
)

/**
 * Latest decoded reading for one channel slot. Absent entries in [TelemetryState.readings] render
 * as `--` (never invented defaults).
 */
data class LiveReading(
    val valueText: String,
    val numericValue: Double?,
    val stateLabel: String?,
    val unitText: String,
    val boardAtMs: Long,
    val receivedAtMs: Long,
    val history: List<Double> = emptyList(),
)

/**
 * Outcome of a single ECU's sequential read-only UDS `0x19 0x02` DTC query.
 */
enum class UnitFaultStatus {
    PENDING,
    OK,
    NO_ANSWER,
    REFUSED,
    BUS_ERROR,
    ERROR,
}

/**
 * Per-ECU fault scan record published to the Read-Only Faults UI.
 */
data class UnitFaultResult(
    val requestId: Int,
    val responseId: Int = 0,
    val unitName: String,
    val status: UnitFaultStatus,
    val faults: List<DecodedDtcData> = emptyList(),
    val error: String? = null,
)

/**
 * Snapshot of the active or most recent sequential read-only DTC scan.
 */
data class FaultScanState(
    val scanning: Boolean = false,
    val progressText: String? = null,
    val scannedAtMs: Long? = null,
    val includeAllStatus: Boolean = false,
    val results: List<UnitFaultResult> = emptyList(),
)

/**
 * Immutable process-wide telemetry snapshot emitted by [TelemetryStore].
 */
data class TelemetryState(
    val connectionState: BleConnectionState = BleConnectionState.DISCONNECTED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val savedBoardAddress: String? = null,
    val savedBoardName: String? = null,
    val negotiatedMtu: Int? = null,
    val helloImage: String? = null,
    val helloVersion: String? = null,
    val helloPlanId: String? = null,
    val quietOledActive: Boolean = false,
    val activeSubscriptionCount: Int = 0,
    val readingsPerSecond: Double = 0.0,
    val rxFrameErrors: Long = 0L,
    val lastError: String? = null,
    val discoveredDevices: List<DiscoveredBoard> = emptyList(),
    val readings: Map<ReadingKey, LiveReading> = emptyMap(),
    val faultScan: FaultScanState = FaultScanState(),
)

/**
 * Lossless per-reading event emitted by [TelemetryStore.readingEvents] carrying ESP32 `boardAtMs`
 * timestamps without [StateFlow] conflation.
 */
sealed interface TelemetryReadingEvent {
    val requestId: Int
    val did: Int
    val boardAtMs: Long

    data class Decoded(
        override val requestId: Int,
        override val did: Int,
        override val boardAtMs: Long,
        val readings: List<DecodedReadingData>,
    ) : TelemetryReadingEvent

    data class Unavailable(
        override val requestId: Int,
        override val did: Int,
        override val boardAtMs: Long,
    ) : TelemetryReadingEvent
}

/**
 * Thread-safe process singleton store holding BLE connection metadata, discovered boards, live
 * decoded readings (with bounded 60-sample sparkline history and rolling 1 s rate window), and
 * sequential read-only fault scan results.
 */
class TelemetryStore(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val _state = MutableStateFlow(TelemetryState())
    val state: StateFlow<TelemetryState> = _state.asStateFlow()

    private val _readingEvents = MutableSharedFlow<TelemetryReadingEvent>(
        extraBufferCapacity = READING_EVENTS_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val readingEvents: SharedFlow<TelemetryReadingEvent> = _readingEvents.asSharedFlow()

    private val readingTimestampsMs = ArrayDeque<Long>()

    fun setSavedBoard(address: String?, name: String?) = synchronized(lock) {
        _state.value = _state.value.copy(
            savedBoardAddress = address,
            savedBoardName = name,
        )
    }

    fun setConnectionState(
        connectionState: BleConnectionState,
        deviceName: String? = _state.value.deviceName,
        deviceAddress: String? = _state.value.deviceAddress,
        error: String? = null,
    ) = synchronized(lock) {
        _state.value = _state.value.copy(
            connectionState = connectionState,
            deviceName = deviceName,
            deviceAddress = deviceAddress,
            lastError = error,
        )
    }

    fun setNegotiatedMtu(mtu: Int?) = synchronized(lock) {
        _state.value = _state.value.copy(negotiatedMtu = mtu)
    }

    fun setHelloReply(
        image: String,
        version: String,
        planId: String?,
    ) = synchronized(lock) {
        _state.value = _state.value.copy(
            helloImage = image,
            helloVersion = version,
            helloPlanId = planId,
            lastError = null,
        )
    }

    fun setActiveSubscriptionCount(count: Int) = synchronized(lock) {
        val safeCount = count.coerceAtLeast(0)
        _state.value = _state.value.copy(
            activeSubscriptionCount = safeCount,
            quietOledActive = safeCount > 0,
        )
    }

    fun recordDiscoveredBoard(board: DiscoveredBoard) = synchronized(lock) {
        val current = _state.value.discoveredDevices
        val updated = current
            .filterNot { it.address.equals(board.address, ignoreCase = true) }
            .plus(board)
            .sortedByDescending { it.rssi }
        _state.value = _state.value.copy(discoveredDevices = updated)
    }

    fun clearDiscoveredBoards() = synchronized(lock) {
        _state.value = _state.value.copy(discoveredDevices = emptyList())
    }

    fun recordDecodedReadings(
        requestId: Int,
        did: Int,
        boardAtMs: Long,
        decoded: List<DecodedReadingData>,
        receivedAtMs: Long = clockMs(),
    ) {
        synchronized(lock) {
            if (decoded.isEmpty()) return

            readingTimestampsMs.addLast(receivedAtMs)
            pruneRateWindowLocked(receivedAtMs)

            val current = _state.value
            val nextReadings = LinkedHashMap(current.readings)
            for (item in decoded) {
                val key = ReadingKey(
                    requestId = requestId,
                    did = did,
                    bitOffset = item.bitOffset,
                )
                val prevHistory = nextReadings[key]?.history.orEmpty()
                val numeric: Double?
                val label: String?
                val valueText: String
                val nextHistory: List<Double>
                when (val v = item.value) {
                    is DecodedValueData.Number -> {
                        numeric = v.value
                        label = null
                        valueText = formatNumber(v.value)
                        nextHistory = appendBoundedHistory(prevHistory, v.value)
                    }

                    is DecodedValueData.State -> {
                        numeric = null
                        label = v.label
                        valueText = v.label
                        nextHistory = prevHistory
                    }
                }
                nextReadings[key] = LiveReading(
                    valueText = valueText,
                    numericValue = numeric,
                    stateLabel = label,
                    unitText = item.unitText,
                    boardAtMs = boardAtMs,
                    receivedAtMs = receivedAtMs,
                    history = nextHistory,
                )
            }

            _state.value = current.copy(
                readings = nextReadings,
                readingsPerSecond = readingTimestampsMs.size.toDouble(),
            )
            _readingEvents.tryEmit(
                TelemetryReadingEvent.Decoded(
                    requestId = requestId,
                    did = did,
                    boardAtMs = boardAtMs,
                    readings = decoded.toList(),
                ),
            )
        }
    }

    /**
     * Clears readings for `(requestId, did)` when the board reports `NoAnswer`, `Refused`, or
     * `BusError`, ensuring absent values render as `--` rather than stale or invented numbers.
     * When [boardAtMs] is provided, also emits a lossless [TelemetryReadingEvent.Unavailable]
     * event unconditionally so consecutive unanswered frames preserve their ESP32 timestamps.
     */
    fun clearReadingsForDid(
        requestId: Int,
        did: Int,
        boardAtMs: Long? = null,
    ) {
        synchronized(lock) {
            val current = _state.value
            val filtered = current.readings.filterKeys { key ->
                key.requestId != requestId || key.did != did
            }
            if (filtered.size != current.readings.size) {
                _state.value = current.copy(readings = filtered)
            }
            if (boardAtMs != null) {
                _readingEvents.tryEmit(
                    TelemetryReadingEvent.Unavailable(
                        requestId = requestId,
                        did = did,
                        boardAtMs = boardAtMs,
                    ),
                )
            }
        }
    }

    fun clearAllReadings() = synchronized(lock) {
        readingTimestampsMs.clear()
        _state.value = _state.value.copy(
            readings = emptyMap(),
            readingsPerSecond = 0.0,
        )
    }

    fun incrementRxFrameErrors(detail: String? = null) = synchronized(lock) {
        val current = _state.value
        _state.value = current.copy(
            rxFrameErrors = current.rxFrameErrors + 1L,
            lastError = detail ?: current.lastError,
        )
    }

    fun updateFaultScan(transform: (FaultScanState) -> FaultScanState) = synchronized(lock) {
        val current = _state.value
        _state.value = current.copy(faultScan = transform(current.faultScan))
    }

    fun clearSessionTelemetry(
        nextState: BleConnectionState,
        error: String? = null,
    ) = synchronized(lock) {
        readingTimestampsMs.clear()
        val current = _state.value
        _state.value = current.copy(
            connectionState = nextState,
            negotiatedMtu = null,
            helloImage = null,
            helloVersion = null,
            helloPlanId = null,
            quietOledActive = false,
            activeSubscriptionCount = 0,
            readingsPerSecond = 0.0,
            readings = emptyMap(),
            lastError = error,
        )
    }

    private fun pruneRateWindowLocked(nowMs: Long) {
        val cutoff = nowMs - RATE_WINDOW_MS
        while (readingTimestampsMs.isNotEmpty() && readingTimestampsMs.first() < cutoff) {
            readingTimestampsMs.removeFirst()
        }
    }

    private fun appendBoundedHistory(previous: List<Double>, value: Double): List<Double> {
        if (!value.isFinite()) return previous
        val start = if (previous.size >= MAX_HISTORY_SAMPLES) {
            previous.size - MAX_HISTORY_SAMPLES + 1
        } else {
            0
        }
        val out = ArrayList<Double>(minOf(previous.size + 1, MAX_HISTORY_SAMPLES))
        for (i in start until previous.size) {
            out.add(previous[i])
        }
        out.add(value)
        return out
    }

    private fun formatNumber(value: Double): String {
        if (!value.isFinite()) return "--"
        val rounded = kotlin.math.round(value)
        return if (kotlin.math.abs(value - rounded) < 1e-6 && kotlin.math.abs(rounded) < 1e12) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }

    companion object {
        const val MAX_HISTORY_SAMPLES = 60
        private const val RATE_WINDOW_MS = 1_000L
        private const val READING_EVENTS_BUFFER_CAPACITY = 64
    }
}
