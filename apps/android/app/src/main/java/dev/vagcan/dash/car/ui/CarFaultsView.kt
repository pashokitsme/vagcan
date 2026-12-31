package dev.vagcan.dash.car.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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

private sealed interface FaultListEntry {
    data class DtcRow(
        val unitLabel: String,
        val dtc: DecodedDtcData,
    ) : FaultListEntry

    data class UnitStatusRow(
        val unitLabel: String,
        val status: UnitFaultStatus,
        val detail: String,
    ) : FaultListEntry
}

/**
 * Strictly read-only Android Auto ECU DTC list (`UDS 0x19 0x02 0x08`) styled in the VAG Virtual
 * Cockpit Operate design language.
 *
 * Displays active and stored faults as clean full-width list rows grouped/sorted by ECU
 * (Active first, then Stored, then scan errors), with user-friendly ODX/VCDS descriptions,
 * SAE/VAG code, ECU label, and optional freeze-frame mileage/timestamp. Zero fault-clearing
 * or UDS write controls.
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
    val flattened = remember(faultScan.results) {
        buildFaultListEntries(faultScan.results)
    }
    val okUnitCount = remember(faultScan.results) {
        faultScan.results.count { it.status == UnitFaultStatus.OK && it.faults.isEmpty() }
    }

    val perPage = CarDashboardController.DEFAULT_FAULTS_PER_PAGE
    val pageStart = (faultPageIndex * perPage).coerceAtLeast(0)
    val pageItems = if (pageStart < flattened.size) {
        flattened.subList(pageStart, minOf(pageStart + perPage, flattened.size))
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

        if (faultScan.results.isEmpty()) {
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
        } else if (flattened.isEmpty()) {
            CarAllCleanFaultsPanel(
                unitCount = faultScan.results.size,
                isCompact = isCompact,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                shape = RoundedCornerShape(12.dp),
                color = VagcanColors.Surface,
                border = BorderStroke(1.dp, VagcanColors.Outline),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    pageItems.forEachIndexed { idx, entry ->
                        if (idx > 0) {
                            HorizontalDivider(color = VagcanColors.OutlineSubtle)
                        }
                        when (entry) {
                            is FaultListEntry.DtcRow -> FaultListDtcRow(
                                entry = entry,
                                compact = isCompact,
                            )

                            is FaultListEntry.UnitStatusRow -> FaultListUnitStatusRow(
                                entry = entry,
                                compact = isCompact,
                            )
                        }
                    }
                }
            }

            if (okUnitCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(VagcanColors.Ok),
                    )
                    Text(
                        text = "$okUnitCount other ${if (okUnitCount == 1) "ECU" else "ECUs"} clean (0 faults)",
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CarAllCleanFaultsPanel(
    unitCount: Int,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(if (isCompact) 0.92f else 0.72f),
            shape = RoundedCornerShape(12.dp),
            color = VagcanColors.Surface,
            border = BorderStroke(1.dp, VagcanColors.Ok.copy(alpha = 0.55f)),
        ) {
            Row(
                modifier = Modifier.padding(if (isCompact) 16.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(VagcanColors.Ok),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "No stored faults",
                        style = if (isCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        color = VagcanColors.TextPrimary,
                    )
                    Text(
                        text = "All $unitCount scanned ECUs reported 0 faults.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun FaultListDtcRow(
    entry: FaultListEntry.DtcRow,
    compact: Boolean,
) {
    val dtc = entry.dtc
    val rawHex = dtc.rawCodeHex.uppercase(Locale.US)
    val primaryCode = dtc.displayCode?.takeIf { it.isNotBlank() } ?: rawHex
    val titleText = dtc.text?.takeIf { it.isNotBlank() } ?: "Raw DTC $rawHex"
    val dotColor = if (dtc.isActive) VagcanColors.Error else VagcanColors.Warning

    val metaParts = buildList {
        add(entry.unitLabel)
        add(primaryCode)
        dtc.mileageKm?.let { km ->
            add(String.format(Locale.US, "%,d km", km).replace(',', ' '))
        }
        dtc.timestampText?.takeIf { it.isNotBlank() }?.let { add(it) }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 8.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = titleText,
                style = if (compact) {
                    MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                } else {
                    MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium)
                },
                color = if (dtc.text.isNullOrBlank()) VagcanColors.TextSecondary else VagcanColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = metaParts.joinToString(" \u00b7 "),
                style = VagcanType.monoSmall,
                color = VagcanColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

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

@Composable
private fun FaultListUnitStatusRow(
    entry: FaultListEntry.UnitStatusRow,
    compact: Boolean,
) {
    val color = when (entry.status) {
        UnitFaultStatus.REFUSED -> VagcanColors.Warning
        UnitFaultStatus.NO_ANSWER -> VagcanColors.TextSecondary
        else -> VagcanColors.Error
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 8.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = entry.unitLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = VagcanColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = entry.detail,
            style = VagcanType.monoSmall,
            color = color,
            maxLines = 1,
        )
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
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

private fun formatUnitLabel(result: UnitFaultResult): String {
    val hex = String.format(Locale.US, "0x%03X", result.requestId)
    val name = result.unitName.trim()
    return when {
        name.isEmpty() -> "ECU $hex"
        name.contains(hex, ignoreCase = true) -> name
        else -> "$name ($hex)"
    }
}

private fun buildFaultListEntries(results: List<UnitFaultResult>): List<FaultListEntry> {
    val sorted = results.sortedWith(
        compareBy<UnitFaultResult> { result ->
            when {
                result.status == UnitFaultStatus.OK && result.faults.any { it.isActive } -> 0
                result.status == UnitFaultStatus.OK && result.faults.isNotEmpty() -> 1
                result.status == UnitFaultStatus.ERROR || result.status == UnitFaultStatus.BUS_ERROR -> 2
                result.status == UnitFaultStatus.REFUSED -> 3
                result.status == UnitFaultStatus.NO_ANSWER -> 4
                else -> 5
            }
        }.thenBy { it.requestId },
    )

    val entries = ArrayList<FaultListEntry>()
    for (unit in sorted) {
        val label = formatUnitLabel(unit)
        when (unit.status) {
            UnitFaultStatus.OK -> {
                for (dtc in unit.faults.sortedByDescending { it.isActive }) {
                    entries.add(FaultListEntry.DtcRow(unitLabel = label, dtc = dtc))
                }
            }

            UnitFaultStatus.PENDING -> Unit
            UnitFaultStatus.NO_ANSWER -> entries.add(
                FaultListEntry.UnitStatusRow(label, unit.status, "No answer"),
            )

            UnitFaultStatus.REFUSED -> entries.add(
                FaultListEntry.UnitStatusRow(label, unit.status, unit.error ?: "Refused"),
            )

            UnitFaultStatus.BUS_ERROR -> entries.add(
                FaultListEntry.UnitStatusRow(label, unit.status, unit.error ?: "Bus error"),
            )

            UnitFaultStatus.ERROR -> entries.add(
                FaultListEntry.UnitStatusRow(label, unit.status, unit.error ?: "Error"),
            )
        }
    }
    return entries
}
