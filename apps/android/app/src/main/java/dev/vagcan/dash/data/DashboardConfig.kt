package dev.vagcan.dash.data

import kotlinx.serialization.Serializable

/**
 * Versioned per-VIN dashboard configuration persisted under `filesDir/dashboards/<vin>.json`
 * and shared directly between the Phone companion UI (Phase 9) and Android Auto (Phase 10).
 */
@Serializable
data class DashboardConfig(
    val version: Int = CURRENT_VERSION,
    val vin: String,
    val pages: List<DashboardPage>,
    val activePageId: String? = null,
) {
    fun activePage(): DashboardPage? =
        pages.firstOrNull { it.id == activePageId } ?: pages.firstOrNull()

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * One configurable telemetry page containing ordered channel slots.
 */
@Serializable
data class DashboardPage(
    val id: String,
    val title: String,
    val showVoltsStrip: Boolean = true,
    val slots: List<ChannelSlot>,
)

/**
 * Display style for a channel slot across phone and Android Auto dashboards.
 */
@Serializable
enum class WidgetStyle {
    NUMERIC,
    GAUGE,
    CHART,
}

/**
 * One telemetry channel slot bound to a profile-resolved `(requestId, responseId, did, bitOffset, bitLength)`.
 */
@Serializable
data class ChannelSlot(
    val id: String,
    val requestId: Int,
    val responseId: Int,
    val did: Int,
    val bitOffset: Int,
    val bitLength: Int,
    val label: String,
    val unitText: String,
    val decimals: Int = 1,
    val cadenceHz: Int = DEFAULT_CADENCE_HZ,
    val widgetStyle: WidgetStyle = WidgetStyle.NUMERIC,
    val chartMin: Double? = null,
    val chartMax: Double? = null,
    val alarmMaxAt: Double? = null,
    val alarmMaxOff: Double? = null,
    val alarmMinAt: Double? = null,
    val alarmMinOff: Double? = null,
    val setpointRequestId: Int? = null,
    val setpointResponseId: Int? = null,
    val setpointDid: Int? = null,
    val setpointBitOffset: Int? = null,
    val setpointBitLength: Int? = null,
) {
    val hasSetpoint: Boolean
        get() = setpointRequestId != null && setpointDid != null && setpointBitOffset != null
    companion object {
        const val DEFAULT_CADENCE_HZ = 5
        val ALLOWED_CADENCES_HZ = listOf(1, 5, 10, 20)

        /**
         * Snap an arbitrary polling rate (e.g., `DashSeedChannel.hz`) to the nearest
         * supported UI cadence (`20`, `10`, `5`, or `1` Hz).
         */
        fun snapCadenceHz(hz: Double): Int {
            if (!hz.isFinite() || hz <= 0.0) return DEFAULT_CADENCE_HZ
            return when {
                hz >= 15.0 -> 20
                hz >= 7.5 -> 10
                hz >= 3.0 -> 5
                else -> 1
            }
        }
    }
}
