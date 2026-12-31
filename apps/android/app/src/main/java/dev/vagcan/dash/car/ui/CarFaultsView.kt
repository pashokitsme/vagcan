package dev.vagcan.dash.car.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vagcan.dash.ble.FaultScanState
import dev.vagcan.dash.ble.UnitFaultResult
import dev.vagcan.dash.ble.UnitFaultStatus
import dev.vagcan.dash.car.CarDashboardController
import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

/**
 * Strictly read-only Android Auto ECU DTC surface (`UDS 0x19 0x02 0x08`).
 *
 * Non-scrollable paginated card layout (paired with the `More` ActionStrip control when results
 * span multiple viewports). Exposes ZERO fault-clearing, erase, coding, or UDS write controls.
 */
@Composable
fun CarFaultsView(
    faultScan: FaultScanState,
    isConnected: Boolean,
    faultPageIndex: Int,
    faultPageCount: Int,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    val totalFaults = remember(faultScan.results) {
        faultScan.results.sumOf { it.faults.size }
    }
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
        // Top summary & strictly read-only badge strip
        CarFaultsSummaryStrip(
            faultScan = faultScan,
            isConnected = isConnected,
            totalFaults = totalFaults,
            faultPageIndex = faultPageIndex,
            faultPageCount = faultPageCount,
            isCompact = isCompact,
        )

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
                        (faultScan.progressText ?: "Querying profile control units sequentially with read-only UDS 0x19 02 08.")
                }

                !isConnected -> {
                    "Disconnected" to
                        "Connect to vagcan-dash to run a strictly read-only ECU fault scan."
                }

                else -> {
                    "No fault scan results yet" to
                        "Tap Scan in the action strip to inspect ECU fault codes across every profile control unit."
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
                val columns = when {
                    pageItems.size == 1 -> 1
                    else -> 2
                }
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
                                    maxVisibleDtcs = if (compactLayout) 1 else 2,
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
private fun CarFaultsSummaryStrip(
    faultScan: FaultScanState,
    isConnected: Boolean,
    totalFaults: Int,
    faultPageIndex: Int,
    faultPageCount: Int,
    isCompact: Boolean,
) {
    val summaryText = when {
        faultScan.scanning -> faultScan.progressText ?: "Scanning ECUs over UDS 0x19 02 08\u2026"
        faultScan.results.isNotEmpty() -> {
            val base = "${faultScan.results.size} ECUs \u00b7 $totalFaults faults"
            if (faultPageCount > 1) {
                "$base \u00b7 Page ${faultPageIndex + 1} / $faultPageCount"
            } else {
                base
            }
        }

        !isConnected -> "Disconnected \u2014 connect to vagcan-dash to scan ECUs"
        else -> "Tap Scan in the action strip to inspect ECU fault codes"
    }

    val readOnlyCode = if (faultScan.includeAllStatus) "0x19 02 FF" else "0x19 02 08"

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = summaryText,
            style = if (faultScan.results.isNotEmpty()) VagcanType.monoBody else MaterialTheme.typography.bodySmall,
            color = VagcanColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
        )

        Surface(
            shape = RoundedCornerShape(6.dp),
            color = VagcanColors.AccentContainer,
            border = BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.45f)),
        ) {
            Text(
                text = if (isCompact) "Read-only" else "Read-only \u00b7 $readOnlyCode",
                style = VagcanType.monoSmall,
                color = VagcanColors.Accent,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                maxLines = 1,
            )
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
        UnitFaultStatus.OK -> if (result.faults.size == 1) "1 fault" else "${result.faults.size} faults"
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
                    style = VagcanType.monoSmall,
                    color = statusColor,
                    maxLines = 1,
                )
            }

            if (hasFaults) {
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                val visible = result.faults.take(maxVisibleDtcs)
                visible.forEach { dtc ->
                    CarFaultDtcRow(dtc = dtc, compact = compact)
                }
                val hiddenCount = result.faults.size - visible.size
                if (hiddenCount > 0) {
                    Text(
                        text = "+$hiddenCount more DTC${if (hiddenCount == 1) "" else "s"} (inspect full list in phone app)",
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                    text = "No stored fault codes",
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
    val description = dtc.text?.takeIf { it.isNotBlank() } ?: "Raw DTC $rawHex"

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = primaryCode,
                style = if (compact) VagcanType.monoBody else VagcanType.monoTitle,
                color = VagcanColors.TextPrimary,
                maxLines = 1,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (dtc.isActive) {
                    FaultStatusBadge(
                        label = "Active",
                        textColor = VagcanColors.Error,
                        containerColor = VagcanColors.ErrorContainer,
                    )
                }
                if (dtc.isConfirmed) {
                    FaultStatusBadge(
                        label = "Confirmed",
                        textColor = VagcanColors.Warning,
                        containerColor = VagcanColors.WarningContainer,
                    )
                }
            }
        }

        Text(
            text = description,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
            color = if (dtc.text.isNullOrBlank()) VagcanColors.TextSecondary else VagcanColors.TextPrimary,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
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
