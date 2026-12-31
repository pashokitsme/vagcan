package dev.vagcan.dash.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.UnitFaultResult
import dev.vagcan.dash.ble.UnitFaultStatus
import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

/**
 * Strictly read-only ECU fault scanner (`UDS 0x19 0x02 0x08` Stored or `0x19 0x02 0xFF` All).
 *
 * Exposes zero fault-clearing, erase, coding, or UDS write controls anywhere.
 */
@Composable
fun FaultsTab(
    uiState: CompanionUiState,
    onScanFaults: (includeAllStatus: Boolean) -> Unit,
    onNavigateToStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.activeProfile == null) {
        EmptyStatePanel(
            title = "No profile loaded",
            body = "Import a vehicle profile on the Status tab to run a read-only ECU fault scan.",
            actionLabel = "Go to Status",
            onAction = onNavigateToStatus,
            modifier = modifier,
        )
        return
    }

    val faultScan = uiState.telemetry.faultScan
    val isConnected = uiState.telemetry.connectionState == BleConnectionState.CONNECTED
    var includeAllStatus by rememberSaveable { mutableStateOf(faultScan.includeAllStatus) }

    val totalFaults = faultScan.results.sumOf { it.faults.size }
    val canScan = isConnected && !faultScan.scanning

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(VagcanColors.Canvas),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "fault_controls") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = VagcanColors.Surface,
                border = BorderStroke(1.dp, VagcanColors.Outline),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "ECU fault scan",
                            style = MaterialTheme.typography.titleLarge,
                            color = VagcanColors.TextPrimary,
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = VagcanColors.AccentContainer,
                            border = BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = "Read-only",
                                style = VagcanType.monoSmall,
                                color = VagcanColors.Accent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Mode selector: Stored (0x08) vs All (0xFF)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FaultModeButton(
                            label = "Stored (0x08)",
                            selected = !includeAllStatus,
                            enabled = !faultScan.scanning,
                            onClick = { includeAllStatus = false },
                            modifier = Modifier.weight(1f),
                        )
                        FaultModeButton(
                            label = "All (0xFF)",
                            selected = includeAllStatus,
                            enabled = !faultScan.scanning,
                            onClick = { includeAllStatus = true },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { onScanFaults(includeAllStatus) },
                        enabled = canScan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VagcanColors.Accent,
                            contentColor = VagcanColors.OnAccent,
                            disabledContainerColor = VagcanColors.SurfaceSecondary,
                            disabledContentColor = VagcanColors.TextMuted,
                        ),
                    ) {
                        if (faultScan.scanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = VagcanColors.Accent,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scanning…", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ManageSearch,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan faults", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    when {
                        faultScan.scanning -> {
                            Text(
                                text = faultScan.progressText ?: "Querying profile ECUs over UDS 0x19 02…",
                                style = MaterialTheme.typography.bodySmall,
                                color = VagcanColors.TextSecondary,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp)),
                                color = VagcanColors.Accent,
                                trackColor = VagcanColors.SurfaceSecondary,
                            )
                        }

                        !isConnected -> {
                            Text(
                                text = "Connect to vagcan-dash on the Status tab before scanning ECUs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = VagcanColors.TextSecondary,
                            )
                        }

                        faultScan.results.isNotEmpty() -> {
                            val modeTag = if (faultScan.includeAllStatus) "All 0xFF" else "Stored 0x08"
                            Text(
                                text = "${faultScan.results.size} ECUs · $totalFaults faults · $modeTag",
                                style = VagcanType.monoSmall,
                                color = VagcanColors.TextSecondary,
                            )
                        }

                        else -> {
                            Text(
                                text = "Scans ${uiState.activeUnits.size} ECUs sequentially with read-only UDS 0x19 02.",
                                style = MaterialTheme.typography.bodySmall,
                                color = VagcanColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        if (faultScan.results.isEmpty() && !faultScan.scanning) {
            item(key = "faults_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = VagcanColors.Surface,
                    border = BorderStroke(1.dp, VagcanColors.Outline),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "No fault scan results yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = VagcanColors.TextPrimary,
                        )
                        Text(
                            text = "Tap Scan faults while connected to inspect stored or all DTCs across every profile control unit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VagcanColors.TextSecondary,
                        )
                    }
                }
            }
        } else {
            items(
                items = faultScan.results,
                key = { "${it.requestId}-${it.unitName}" },
            ) { result ->
                UnitFaultCard(result = result)
            }
        }
    }
}

@Composable
private fun FaultModeButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) VagcanColors.AccentContainer else VagcanColors.SurfaceSecondary,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) VagcanColors.Accent.copy(alpha = 0.7f) else VagcanColors.Outline,
        ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = label,
                style = VagcanType.monoBody,
                color = if (selected) VagcanColors.Accent else VagcanColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

/**
 * Grouped `rustc`-style per-ECU fault record card: heading with unit + hex ID + outcome,
 * followed by full unwrapped fault descriptions or honest raw 6-hex codes.
 */
@Composable
private fun UnitFaultCard(result: UnitFaultResult) {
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
    val statusText = when (result.status) {
        UnitFaultStatus.OK -> if (result.faults.size == 1) "1 fault" else "${result.faults.size} faults"
        UnitFaultStatus.PENDING -> "Scanning…"
        UnitFaultStatus.NO_ANSWER -> "No answer"
        UnitFaultStatus.REFUSED -> "Refused"
        UnitFaultStatus.BUS_ERROR -> "Bus error"
        UnitFaultStatus.ERROR -> "Error"
    }

    val borderColor = if (hasActiveFault) {
        VagcanColors.Error.copy(alpha = 0.6f)
    } else {
        VagcanColors.Outline
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = VagcanColors.Surface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = result.unitName,
                        style = MaterialTheme.typography.titleMedium,
                        color = VagcanColors.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = String.format(Locale.US, "0x%03X", result.requestId),
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextSecondary,
                    )
                }

                Text(
                    text = statusText,
                    style = VagcanType.monoBody,
                    color = statusColor,
                )
            }

            if (result.status != UnitFaultStatus.OK && !result.error.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = CompanionViewModel.sanitizeUserMessage(result.error),
                    style = MaterialTheme.typography.bodySmall,
                    color = VagcanColors.TextSecondary,
                )
            }

            if (hasFaults) {
                Spacer(modifier = Modifier.height(10.dp))
                result.faults.forEachIndexed { index, dtc ->
                    HorizontalDivider(color = VagcanColors.OutlineSubtle)
                    Spacer(modifier = Modifier.height(10.dp))
                    FaultEntryBlock(dtc = dtc)
                    if (index < result.faults.lastIndex) {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FaultEntryBlock(dtc: DecodedDtcData) {
    val rawHex = dtc.rawCodeHex.uppercase(Locale.US)
    val primaryCode = dtc.displayCode?.takeIf { it.isNotBlank() } ?: rawHex
    val statusHex = String.format(Locale.US, "0x%02X", dtc.statusByte and 0xFF)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = primaryCode,
                    style = VagcanType.monoTitle,
                    color = VagcanColors.TextPrimary,
                )
                if (!dtc.displayCode.isNullOrBlank() && !dtc.displayCode.equals(rawHex, ignoreCase = true)) {
                    Text(
                        text = rawHex,
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextSecondary,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (dtc.isActive) {
                    StatusPill(
                        label = "Active",
                        textColor = VagcanColors.Error,
                        containerColor = VagcanColors.ErrorContainer,
                    )
                }
                if (dtc.isConfirmed) {
                    StatusPill(
                        label = "Confirmed",
                        textColor = VagcanColors.Warning,
                        containerColor = VagcanColors.WarningContainer,
                    )
                }
                Text(
                    text = statusHex,
                    style = VagcanType.monoSmall,
                    color = VagcanColors.TextMuted,
                )
            }
        }

        val description = dtc.text?.takeIf { it.isNotBlank() }
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = VagcanColors.TextPrimary,
            )
        } else {
            Text(
                text = "Raw DTC $rawHex (no description in imported profile)",
                style = MaterialTheme.typography.bodySmall,
                color = VagcanColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    textColor: androidx.compose.ui.graphics.Color,
    containerColor: androidx.compose.ui.graphics.Color,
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
        )
    }
}
