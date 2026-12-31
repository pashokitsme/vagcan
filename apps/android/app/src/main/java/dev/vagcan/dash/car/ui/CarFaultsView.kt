package dev.vagcan.dash.car.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.FaultScanState
import dev.vagcan.dash.ble.UnitFaultResult
import dev.vagcan.dash.ble.UnitFaultStatus
import dev.vagcan.dash.car.CarDashboardController
import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

/**
 * Strictly read-only Android Auto ECU DTC surface (`UDS 0x19 0x02 0x08`) styled identically
 * to the VAG Virtual Cockpit Operate telemetry grid.
 *
 * Groups faults per control unit (ECUs with active/confirmed faults first), displays user-friendly
 * ODX/VCDS descriptions prominently alongside SAE/VAG code, status, and optional freeze-frame
 * mileage/timestamp when present. Zero fault-clearing or write controls.
 */
@Composable
fun CarFaultsView(
    faultScan: FaultScanState,
    connectionState: BleConnectionState,
    faultPageIndex: Int,
    faultPageCount: Int,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    val isConnected = connectionState == BleConnectionState.CONNECTED
    val sortedResults = remember(faultScan.results) {
        sortFaultResults(faultScan.results)
    }

    val perPage = CarDashboardController.DEFAULT_FAULTS_PER_PAGE
    val pageStart = (faultPageIndex * perPage).coerceAtLeast(0)
    val pageItems = if (pageStart < sortedResults.size) {
        sortedResults.subList(pageStart, minOf(pageStart + perPage, sortedResults.size))
    } else {
        emptyList()
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 10.dp),
    ) {
        if (faultScan.scanning) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = VagcanColors.Accent,
                trackColor = VagcanColors.SurfaceSecondary,
            )
        }

        if (pageItems.isEmpty()) {
            val (title, body) = when {
                faultScan.scanning -> {
                    "Scanning vehicle ECUs\u2026" to
                        (faultScan.progressText ?: "Reading stored fault codes sequentially across profile control units.")
                }

                connectionState == BleConnectionState.SCANNING ||
                    connectionState == BleConnectionState.CONNECTING ||
                    connectionState == BleConnectionState.HANDSHAKING ||
                    connectionState == BleConnectionState.RECONNECTING -> {
                    "Searching for vagcan-dash\u2026" to
                        "Waiting for BLE connection to run read-only ECU fault scan."
                }

                !isConnected -> {
                    "Adapter not connected" to
                        "Connect to vagcan-dash to read ECU fault codes."
                }

                else -> {
                    "Ready to scan" to
                        "Tap Scan above to read stored fault codes across profile ECUs."
                }
            }
            CarEmptyStatePanel(
                title = title,
                body = body,
                isCompact = isCompact,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val compactLayout = isCompact || maxWidth < 640.dp || maxHeight < 280.dp
                val gap = if (compactLayout) 8.dp else 12.dp
                val columns = if (pageItems.size == 1) 1 else 2
                val chunkedRows = pageItems.chunked(columns)

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    chunkedRows.forEach { rowItems ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            rowItems.forEach { result ->
                                CarUnitFaultCard(
                                    result = result,
                                    compact = compactLayout,
                                    maxVisibleDtcs = if (compactLayout) 2 else 3,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                            repeat((columns - rowItems.size).coerceAtLeast(0)) {
                                Spacer(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CarUnitFaultCard(
    result: UnitFaultResult,
    compact: Boolean,
    maxVisibleDtcs: Int,
    modifier: Modifier = Modifier,
) {
    val hasFaults = result.status == UnitFaultStatus.OK && result.faults.isNotEmpty()
    val hasActiveFault = result.faults.any { it.isActive }
    val statusColor = when (result.status) {
        UnitFaultStatus.OK -> when {
            result.faults.isEmpty() -> VagcanColors.Ok
            hasActiveFault -> VagcanColors.Error
            else -> VagcanColors.Warning
        }

        UnitFaultStatus.PENDING -> VagcanColors.Accent
        UnitFaultStatus.NO_ANSWER -> VagcanColors.TextSecondary
        UnitFaultStatus.REFUSED -> VagcanColors.Warning
        UnitFaultStatus.BUS_ERROR,
        UnitFaultStatus.ERROR,
        -> VagcanColors.Error
    }
    val statusLabel = when (result.status) {
        UnitFaultStatus.OK -> when (result.faults.size) {
            0 -> "OK"
            1 -> "1 fault"
            else -> "${result.faults.size} faults"
        }

        UnitFaultStatus.PENDING -> "Scanning\u2026"
        UnitFaultStatus.NO_ANSWER -> "No answer"
        UnitFaultStatus.REFUSED -> "Refused"
        UnitFaultStatus.BUS_ERROR -> "Bus error"
        UnitFaultStatus.ERROR -> "Error"
    }

    val borderColor = when {
        hasActiveFault -> VagcanColors.Error.copy(alpha = 0.7f)
        hasFaults -> VagcanColors.Warning.copy(alpha = 0.55f)
        else -> VagcanColors.Outline
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = VagcanColors.Surface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Text(
                        text = result.unitName,
                        style = if (compact) {
                            MaterialTheme.typography.titleSmall
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        color = VagcanColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = String.format(Locale.US, "0x%03X", result.requestId),
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextMuted,
                        maxLines = 1,
                    )
                }

                Text(
                    text = statusLabel,
                    style = VagcanType.monoSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = statusColor,
                    maxLines = 1,
                )
            }

            if (hasFaults) {
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                val visible = result.faults.take(maxVisibleDtcs)
                visible.forEachIndexed { idx, dtc ->
                    if (idx > 0) {
                        HorizontalDivider(color = VagcanColors.OutlineSubtle.copy(alpha = 0.5f))
                    }
                    CarFaultDtcRow(dtc = dtc, compact = compact)
                }
                val hiddenCount = result.faults.size - visible.size
                if (hiddenCount > 0) {
                    Text(
                        text = "+$hiddenCount more",
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextMuted,
                        maxLines = 1,
                    )
                }
            } else if (result.status != UnitFaultStatus.OK && !result.error.isNullOrBlank()) {
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                Text(
                    text = result.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = VagcanColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (result.status == UnitFaultStatus.OK) {
                Text(
                    text = "No faults",
                    style = MaterialTheme.typography.bodySmall,
                    color = VagcanColors.TextMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CarFaultDtcRow(
    dtc: DecodedDtcData,
    compact: Boolean,
) {
    val rawHex = dtc.rawCodeHex.uppercase(Locale.US)
    val primaryCode = dtc.displayCode?.takeIf { it.isNotBlank() } ?: rawHex
    val titleText = dtc.text?.takeIf { it.isNotBlank() } ?: "Raw DTC $rawHex"

    val metaParts = buildList {
        add(primaryCode)
        dtc.mileageKm?.let { km ->
            add(String.format(Locale.US, "%,d km", km).replace(',', ' '))
        }
        dtc.timestampText?.takeIf { it.isNotBlank() }?.let { add(it) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = titleText,
            style = if (compact) {
                MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
            } else {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            },
            color = if (dtc.text.isNullOrBlank()) VagcanColors.TextSecondary else VagcanColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = metaParts.joinToString(" \u00b7 "),
                style = VagcanType.monoSmall,
                color = VagcanColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (dtc.isActive) {
                    FaultStatusBadge(
                        label = "Active",
                        textColor = VagcanColors.Error,
                        containerColor = VagcanColors.ErrorContainer,
                    )
                } else if (dtc.isConfirmed) {
                    FaultStatusBadge(
                        label = "Stored",
                        textColor = VagcanColors.Warning,
                        containerColor = VagcanColors.WarningContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun FaultStatusBadge(
    label: String,
    textColor: Color,
    containerColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = containerColor,
    ) {
        Text(
            text = label,
            style = VagcanType.monoSmall,
            color = textColor,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            maxLines = 1,
        )
    }
}

private fun sortFaultResults(results: List<UnitFaultResult>): List<UnitFaultResult> =
    results.sortedWith(
        compareBy<UnitFaultResult> { result ->
            when {
                result.status == UnitFaultStatus.OK && result.faults.any { it.isActive } -> 0
                result.status == UnitFaultStatus.OK && result.faults.isNotEmpty() -> 1
                result.status == UnitFaultStatus.ERROR || result.status == UnitFaultStatus.BUS_ERROR -> 2
                result.status == UnitFaultStatus.REFUSED -> 3
                result.status == UnitFaultStatus.PENDING -> 4
                result.status == UnitFaultStatus.NO_ANSWER -> 5
                else -> 6
            }
        }.thenBy { it.requestId },
    )
