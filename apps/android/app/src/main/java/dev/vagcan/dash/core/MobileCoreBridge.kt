package dev.vagcan.dash.core

/**
 * Planner scheduling priority for a board-side BLE subscription.
 */
enum class SubscriptionPriorityData {
    NORMAL,
    TIMING,
}

/**
 * Canonical board-side radio guard limits exported by Rust `vag_uds_client::guard`.
 */
data class GuardLimitsData(
    val maxRequestBytes: Int,
    val maxSubscriptions: Int,
    val minPeriodMs: Int,
    val maxTimingSubscriptions: Int,
)

/**
 * Outcome carried inside a framed board `Answer` or `Reading` message.
 */
sealed interface LinkOutcomeData {
    data class Pdu(val bytes: ByteArray) : LinkOutcomeData {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Pdu && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    data object NoAnswer : LinkOutcomeData

    data class Refused(val reason: String) : LinkOutcomeData

    data class BusError(val reason: String) : LinkOutcomeData
}

/**
 * One decoded piece yielded by [LinkReassemblerHandle.push].
 */
sealed interface LinkPieceData {
    data class HelloReply(
        val image: String,
        val version: String,
        val planId: String?,
    ) : LinkPieceData

    data class Answer(
        val seq: Int,
        val outcome: LinkOutcomeData,
    ) : LinkPieceData

    data class Reading(
        val sub: Int,
        val atMs: Long,
        val outcome: LinkOutcomeData,
    ) : LinkPieceData

    data class Text(val bytes: ByteArray) : LinkPieceData {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Text && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    data class FrameError(val detail: String) : LinkPieceData
}

/**
 * High-level metadata summary of an imported `.vagprofile` bundle.
 */
data class ProfileSummaryData(
    val vin: String,
    val exportedAt: String,
    val sourceKind: String,
    val project: String?,
    val language: String,
    val faultLanguage: String?,
    val sha256: String,
    val unitCount: Int,
    val channelCount: Int,
    val dtcCount: Int,
    val hasDashPlan: Boolean,
)

/**
 * Summary of one identified control unit in a loaded `.vagprofile`.
 */
data class UnitSummaryData(
    val requestId: Int,
    val responseId: Int,
    val number: Int?,
    val name: String?,
    val partNumber: String?,
    val odxName: String?,
    val odxVersion: String?,
    val component: String?,
    val channelCount: Int,
    val dtcCount: Int,
) {
    /**
     * Human-readable ECU label resolved strictly from profile metadata:
     * source unit name (`ODIS`/`VCDS`) -> ECU self-reported `F197` component -> hex request ID.
     */
    fun displayLabel(): String {
        val label = name?.trim()?.takeIf { it.isNotEmpty() }
            ?: component?.trim()?.takeIf { it.isNotEmpty() }
        val addr = number?.let { String.format(java.util.Locale.US, "%02X", it) }
        val reqHex = String.format(java.util.Locale.US, "0x%03X", requestId)
        return when {
            addr != null && label != null -> "$addr $label"
            label != null -> label
            addr != null -> "ECU $addr ($reqHex)"
            else -> "ECU $reqHex"
        }
    }

    companion object {
        /**
         * Canonical VAG diagnostic unit order: numbered ECUs first (`01`, `02`, `03`, ..., `5F`, `76`),
         * then unnumbered ECUs by ascending CAN `requestId`.
         */
        val BY_NUMBER: Comparator<UnitSummaryData> = compareBy<UnitSummaryData>(
            { it.number == null },
            { it.number ?: Int.MAX_VALUE },
            { it.requestId },
        )
    }
}

/**
 * Catalog entry for one measurement channel on an ECU.
 */
data class ChannelSummaryData(
    val requestId: Int,
    val responseId: Int,
    val unitName: String?,
    val did: Int,
    val bitOffset: Int,
    val bitLength: Int,
    val name: String,
    val unitText: String,
    val textId: String?,
    val proven: Boolean,
    val scalingKind: String,
)

/**
 * Engineering value decoded from a UDS `0x22` measurement payload.
 */
sealed interface DecodedValueData {
    data class Number(val value: Double) : DecodedValueData

    data class State(val label: String) : DecodedValueData
}

/**
 * One decoded channel reading extracted from a UDS `0x22` response PDU.
 */
data class DecodedReadingData(
    val did: Int,
    val bitOffset: Int,
    val bitLength: Int,
    val name: String,
    val unitText: String,
    val value: DecodedValueData,
)

/**
 * One decoded fault entry from a UDS `0x19 0x02` response PDU.
 */
data class DecodedDtcData(
    val rawCodeHex: String,
    val displayCode: String?,
    val text: String?,
    val statusByte: Int,
    val isConfirmed: Boolean,
    val isActive: Boolean,
    val settled: Boolean,
    val mileageKm: Int? = null,
    val timestampText: String? = null,
)

/**
 * Dashboard channel seed entry exported from `CarProfile.dash`, carrying both CAN IDs.
 */
data class DashSeedChannelData(
    val requestId: Int,
    val responseId: Int,
    val did: Int,
    val bitOffset: Int,
    val bitLength: Int,
    val decimals: Int,
    val unitText: String,
    val label: String,
    val proven: Boolean,
    val hz: Double,
    val setpoint: Int? = null,
)

/**
 * Initial dashboard page seeded from `CarProfile.dash`.
 */
sealed interface DashSeedPageData {
    data class Values(
        val title: String,
        val channelIndices: List<Int>,
        val volts: Boolean,
    ) : DashSeedPageData

    data class Chart(
        val title: String,
        val channelIndex: Int,
        val min: Double,
        val max: Double,
        val volts: Boolean,
    ) : DashSeedPageData
}

/**
 * Hysteresis bound alarm seeded from `DashAlarmRule::Bounds`.
 */
data class DashSeedBoundAlarmData(
    val channelIndex: Int,
    val pageIndex: Int,
    val maxAt: Double?,
    val maxOff: Double?,
    val minAt: Double?,
    val minOff: Double?,
)

/**
 * Actual-vs-specified drift alarm seeded from `DashAlarmRule::Drift`.
 */
data class DashSeedDriftAlarmData(
    val channelIndex: Int,
    val specifiedChannelIndex: Int,
    val pageIndex: Int,
    val percent: Double,
    val offPercent: Double,
    val holdMs: Long,
    val minSetpoint: Double,
)

/**
 * Resolved stopwatch configuration exported from `CarProfile.dash.stopwatch`.
 */
data class DashSeedStopwatchData(
    val speedChannel: Int,
    val requestId: Int,
    val responseId: Int,
    val did: Int,
    val bitOffset: Int,
    val bitLength: Int,
    val signed: Boolean,
    val bigEndian: Boolean,
    val label: String,
    val unitText: String,
    val kmHPerUnit: Double,
    val marks: List<Int>,
)

/**
 * Hardware-agnostic dashboard seed exported from `CarProfile.dash`.
 */
data class DashSeedData(
    val channels: List<DashSeedChannelData>,
    val pages: List<DashSeedPageData>,
    val boundAlarms: List<DashSeedBoundAlarmData>,
    val stripVoltsChannel: Int?,
    val stopwatchSpeedChannel: Int?,
    val driftAlarms: List<DashSeedDriftAlarmData> = emptyList(),
    val stopwatch: DashSeedStopwatchData? = null,
)

/**
 * Stateful BLE NUS link frame reassembler handle.
 */
interface LinkReassemblerHandle : AutoCloseable {
    fun push(chunk: ByteArray): List<LinkPieceData>

    fun reset()

    override fun close()
}

/**
 * Immutable loaded `.vagprofile` handle backed by Rust `LoadedProfile`.
 */
interface ProfileHandle : AutoCloseable {
    fun summary(): ProfileSummaryData

    fun units(): List<UnitSummaryData>

    fun channelsForUnit(requestId: Int): List<ChannelSummaryData>

    fun allChannels(): List<ChannelSummaryData>

    fun dashSeed(): DashSeedData?

    fun decodeReadingPdu(
        requestId: Int,
        did: Int,
        pdu: ByteArray,
    ): Result<List<DecodedReadingData>>

    fun decodeDtcPdu(
        requestId: Int,
        pdu: ByteArray,
    ): Result<List<DecodedDtcData>>

    fun sampleDtcs(
        requestId: Int,
        limit: Int = 2,
    ): List<DecodedDtcData> = emptyList()

    override fun close()
}

/**
 * Bridge contract decoupling Kotlin layers and JVM unit tests from JNA / UniFFI native loading.
 */
interface MobileCoreBridge {
    fun guardLimits(): GuardLimitsData

    fun encodeHello(): ByteArray

    fun encodeUnsubscribe(sub: Int): ByteArray

    fun encodeReadDtcPdu(statusMask: Int): ByteArray

    fun encodeSubscribe(
        sub: Int,
        requestId: Int,
        responseId: Int,
        did: Int,
        periodMs: Int,
        priority: SubscriptionPriorityData = SubscriptionPriorityData.NORMAL,
    ): Result<ByteArray>

    fun encodeRequest(
        seq: Int,
        requestId: Int,
        responseId: Int,
        pdu: ByteArray,
    ): Result<ByteArray>

    fun newReassembler(): LinkReassemblerHandle

    fun loadProfile(
        gzipBytes: ByteArray,
        expectedSha256: String? = null,
    ): Result<ProfileHandle>
}
