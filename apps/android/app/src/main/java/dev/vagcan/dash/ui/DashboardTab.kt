package dev.vagcan.dash.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.BleConstants
import dev.vagcan.dash.ble.DiscoveredBoard
import dev.vagcan.dash.ble.TelemetryState
import dev.vagcan.dash.core.ProfileSummaryData
import dev.vagcan.dash.data.QrImportUrl
import dev.vagcan.dash.data.StoredProfileMeta
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardTab(
    uiState: CompanionUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenBoardPicker: () -> Unit,
    onCloseBoardPicker: () -> Unit,
    onRescanBoards: () -> Unit,
    onSelectBoard: (address: String, name: String?) -> Unit,
    onScanQr: () -> Unit,
    onPickProfileFile: () -> Unit,
    onImportUrl: (String) -> Unit,
    onDismissImportError: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onTogglePreviewMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var manualUrlDialogOpen by rememberSaveable { mutableStateOf(false) }
    var deleteCandidateVin by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(VagcanColors.Canvas),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "ble_card") {
            BleConnectionCard(
                telemetry = uiState.telemetry,
                previewMode = uiState.previewMode,
                onConnect = onConnect,
                onDisconnect = onDisconnect,
                onOpenBoardPicker = onOpenBoardPicker,
                onTogglePreviewMode = onTogglePreviewMode,
            )
        }

        item(key = "active_profile_card") {
            ActiveProfileCard(
                profile = uiState.activeProfile,
                hasDashSeed = uiState.hasDashSeed,
                importInProgress = uiState.importInProgress,
                importStatus = uiState.importStatus,
                importError = uiState.importError,
                onDismissImportError = onDismissImportError,
                onScanQr = onScanQr,
                onPickProfileFile = onPickProfileFile,
                onOpenManualUrl = { manualUrlDialogOpen = true },
            )
        }

        if (uiState.profiles.isNotEmpty()) {
            item(key = "stored_profiles_card") {
                StoredProfilesCard(
                    profiles = uiState.profiles,
                    activeVin = uiState.activeProfile?.vin,
                    onSelectProfile = onSelectProfile,
                    onRequestDelete = { vin -> deleteCandidateVin = vin },
                )
            }
        }
    }

    if (uiState.boardPickerOpen) {
        BoardPickerSheet(
            telemetry = uiState.telemetry,
            onDismiss = onCloseBoardPicker,
            onRescan = onRescanBoards,
            onSelectBoard = onSelectBoard,
        )
    }

    if (manualUrlDialogOpen) {
        ManualUrlImportDialog(
            onDismiss = { manualUrlDialogOpen = false },
            onSubmit = { url ->
                manualUrlDialogOpen = false
                onImportUrl(url)
            },
        )
    }

    val pendingDeleteVin = deleteCandidateVin
    if (pendingDeleteVin != null) {
        AlertDialog(
            onDismissRequest = { deleteCandidateVin = null },
            containerColor = VagcanColors.Surface,
            titleContentColor = VagcanColors.TextPrimary,
            textContentColor = VagcanColors.TextSecondary,
            title = { Text("Delete profile?") },
            text = {
                Text(
                    "Remove offline profile $pendingDeleteVin and its saved dashboard pages from this phone?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteCandidateVin = null
                        onDeleteProfile(pendingDeleteVin)
                    },
                ) {
                    Text("Delete", color = VagcanColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidateVin = null }) {
                    Text("Cancel", color = VagcanColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun BleConnectionCard(
    telemetry: TelemetryState,
    previewMode: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenBoardPicker: () -> Unit,
    onTogglePreviewMode: (Boolean) -> Unit,
) {
    val isActiveLink = telemetry.connectionState == BleConnectionState.CONNECTED ||
        telemetry.connectionState == BleConnectionState.CONNECTING ||
        telemetry.connectionState == BleConnectionState.HANDSHAKING ||
        telemetry.connectionState == BleConnectionState.RECONNECTING
    val isConnected = telemetry.connectionState == BleConnectionState.CONNECTED

    val statusColor = connectionStateColor(telemetry.connectionState)
    val statusLabel = connectionStateLabel(telemetry.connectionState)
    val boardName = telemetry.deviceName ?: telemetry.savedBoardName ?: "No board selected"
    val boardMac = telemetry.deviceAddress ?: telemetry.savedBoardAddress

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleLarge,
                        color = VagcanColors.TextPrimary,
                    )
                }

                if (telemetry.quietOledActive && isConnected) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = VagcanColors.AccentContainer,
                        border = BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.45f)),
                    ) {
                        Text(
                            text = "Quiet OLED",
                            style = VagcanType.monoSmall,
                            color = VagcanColors.Accent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = boardName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!boardMac.isNullOrBlank()) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VagcanColors.TextMuted,
                    )
                    Text(
                        text = boardMac,
                        style = VagcanType.monoBody,
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = VagcanColors.OutlineSubtle)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricCell(
                    label = "MTU",
                    value = telemetry.negotiatedMtu?.toString() ?: "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = "Rate",
                    value = if (isConnected) {
                        String.format(Locale.US, "%.1f rdg/s", telemetry.readingsPerSecond)
                    } else {
                        "--"
                    },
                    modifier = Modifier.weight(1.3f),
                )
                MetricCell(
                    label = "Subs",
                    value = if (isConnected) telemetry.activeSubscriptionCount.toString() else "--",
                    modifier = Modifier.weight(0.8f),
                )
            }

            val hasHello = !telemetry.helloImage.isNullOrBlank() ||
                !telemetry.helloVersion.isNullOrBlank() ||
                !telemetry.helloPlanId.isNullOrBlank()
            if (hasHello) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                Spacer(modifier = Modifier.height(10.dp))
                val helloParts = buildList {
                    telemetry.helloImage?.takeIf { it.isNotBlank() }?.let { add(it) }
                    telemetry.helloVersion?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                    telemetry.helloPlanId?.takeIf { it.isNotBlank() }?.let { add("plan $it") }
                }
                Text(
                    text = helloParts.joinToString(" · "),
                    style = VagcanType.monoSmall,
                    color = VagcanColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val errorText = telemetry.lastError?.takeIf { it.isNotBlank() }
            if (errorText != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(VagcanColors.ErrorContainer)
                        .border(1.dp, VagcanColors.Error.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = VagcanColors.Error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = CompanionViewModel.sanitizeUserMessage(errorText),
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextPrimary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isActiveLink) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, VagcanColors.Error.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = VagcanColors.Error,
                        ),
                    ) {
                        Text("Disconnect", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Button(
                        onClick = onConnect,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VagcanColors.Accent,
                            contentColor = VagcanColors.OnAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Connect", style = MaterialTheme.typography.labelLarge)
                    }
                }

                OutlinedButton(
                    onClick = onOpenBoardPicker,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, VagcanColors.Outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = VagcanColors.TextPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.BluetoothSearching,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Select board", style = MaterialTheme.typography.labelLarge)
                }
            }

            if (!isConnected) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Android Auto preview data",
                            style = MaterialTheme.typography.bodyMedium,
                            color = VagcanColors.TextPrimary,
                        )
                        Text(
                            text = "Test UI on DHU using active profile channels and DTCs",
                            style = MaterialTheme.typography.bodySmall,
                            color = VagcanColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = previewMode,
                        onCheckedChange = onTogglePreviewMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = VagcanColors.OnAccent,
                            checkedTrackColor = VagcanColors.Warning,
                            uncheckedThumbColor = VagcanColors.TextSecondary,
                            uncheckedTrackColor = VagcanColors.SurfaceSecondary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveProfileCard(
    profile: ProfileSummaryData?,
    hasDashSeed: Boolean,
    importInProgress: Boolean,
    importStatus: String?,
    importError: String?,
    onDismissImportError: () -> Unit,
    onScanQr: () -> Unit,
    onPickProfileFile: () -> Unit,
    onOpenManualUrl: () -> Unit,
) {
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
                    text = "Active profile",
                    style = MaterialTheme.typography.titleLarge,
                    color = VagcanColors.TextPrimary,
                )
                if (profile != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = VagcanColors.SurfaceSecondary,
                        border = BorderStroke(1.dp, VagcanColors.Outline),
                    ) {
                        Text(
                            text = profile.sourceKind.uppercase(Locale.US),
                            style = VagcanType.monoSmall,
                            color = VagcanColors.Accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (profile != null) {
                Text(
                    text = profile.vin,
                    style = VagcanType.monoTitle,
                    color = VagcanColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val metaParts = buildList {
                    profile.project?.takeIf { it.isNotBlank() }?.let { add(it) }
                    if (profile.exportedAt.isNotBlank()) add(profile.exportedAt.take(19).replace('T', ' '))
                    if (hasDashSeed) add("dash.toml seed")
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextSecondary,
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MetricCell(
                        label = "ECUs",
                        value = profile.unitCount.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "Channels",
                        value = profile.channelCount.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "DTCs",
                        value = profile.dtcCount.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Text(
                    text = "No vehicle profile loaded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VagcanColors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Run vagcan export-profile --qr on your laptop, then scan the QR code or import a .vagprofile bundle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VagcanColors.TextSecondary,
                )
            }

            if (importInProgress) {
                Spacer(modifier = Modifier.height(12.dp))
                if (!importStatus.isNullOrBlank()) {
                    Text(
                        text = importStatus,
                        style = VagcanType.monoSmall,
                        color = VagcanColors.Accent,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp)),
                    color = VagcanColors.Accent,
                    trackColor = VagcanColors.SurfaceSecondary,
                )
            }

            if (!importError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(VagcanColors.ErrorContainer)
                        .border(1.dp, VagcanColors.Error.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = VagcanColors.Error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = CompanionViewModel.sanitizeUserMessage(importError),
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismissImportError,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss import error",
                            tint = VagcanColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val primaryQr = profile == null
                if (primaryQr) {
                    Button(
                        onClick = onScanQr,
                        enabled = !importInProgress,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VagcanColors.Accent,
                            contentColor = VagcanColors.OnAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Scan QR", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onScanQr,
                        enabled = !importInProgress,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = VagcanColors.Accent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Scan QR", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }

                OutlinedButton(
                    onClick = onPickProfileFile,
                    enabled = !importInProgress,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, VagcanColors.Outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = VagcanColors.TextPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import file", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onOpenManualUrl,
                    enabled = !importInProgress,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, VagcanColors.Outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = VagcanColors.TextPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Enter URL", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun StoredProfilesCard(
    profiles: List<StoredProfileMeta>,
    activeVin: String?,
    onSelectProfile: (String) -> Unit,
    onRequestDelete: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = VagcanColors.Surface,
        border = BorderStroke(1.dp, VagcanColors.Outline),
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            Text(
                text = "Stored profiles (${profiles.size})",
                style = MaterialTheme.typography.titleMedium,
                color = VagcanColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))

            profiles.forEachIndexed { index, meta ->
                if (index > 0) {
                    HorizontalDivider(
                        color = VagcanColors.OutlineSubtle,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                val isActive = meta.vin == activeVin
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable {
                            if (!isActive) onSelectProfile(meta.vin)
                        }
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = meta.vin,
                                style = VagcanType.monoBody,
                                color = if (isActive) VagcanColors.Accent else VagcanColors.TextPrimary,
                            )
                            if (isActive) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Active profile",
                                    tint = VagcanColors.Ok,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${meta.sourceKind.uppercase(Locale.US)} · ${meta.unitCount} ECUs · ${meta.channelCount} ch",
                            style = MaterialTheme.typography.bodySmall,
                            color = VagcanColors.TextSecondary,
                        )
                    }

                    IconButton(
                        onClick = { onRequestDelete(meta.vin) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete profile ${meta.vin}",
                            tint = VagcanColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoardPickerSheet(
    telemetry: TelemetryState,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onSelectBoard: (address: String, name: String?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isScanning = telemetry.connectionState == BleConnectionState.SCANNING
    val savedAddress = telemetry.savedBoardAddress
    val savedAlreadyListed = savedAddress != null &&
        telemetry.discoveredDevices.any { it.address.equals(savedAddress, ignoreCase = true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VagcanColors.Surface,
        contentColor = VagcanColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Select BLE board",
                    style = MaterialTheme.typography.titleLarge,
                    color = VagcanColors.TextPrimary,
                )
                TextButton(
                    onClick = onRescan,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = VagcanColors.Accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Rescan", color = VagcanColors.Accent)
                }
            }

            if (isScanning) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp)),
                    color = VagcanColors.Accent,
                    trackColor = VagcanColors.SurfaceSecondary,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (savedAddress != null && !savedAlreadyListed) {
                BoardRow(
                    name = telemetry.savedBoardName ?: BleConstants.BOARD_NAME,
                    address = savedAddress,
                    rssi = null,
                    isSaved = true,
                    onClick = { onSelectBoard(savedAddress, telemetry.savedBoardName) },
                )
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
            }

            if (telemetry.discoveredDevices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(
                                color = VagcanColors.Accent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text(
                            text = if (isScanning) {
                                "Scanning for ${BleConstants.BOARD_NAME}…"
                            } else {
                                "No boards found nearby. Power the ESP32-C3 and tap Rescan."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = VagcanColors.TextSecondary,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    itemsIndexed(
                        items = telemetry.discoveredDevices,
                        key = { _, item -> item.address },
                    ) { index, board: DiscoveredBoard ->
                        if (index > 0) {
                            HorizontalDivider(color = VagcanColors.OutlineSubtle)
                        }
                        val isSaved = savedAddress != null &&
                            board.address.equals(savedAddress, ignoreCase = true)
                        BoardRow(
                            name = board.name ?: BleConstants.BOARD_NAME,
                            address = board.address,
                            rssi = board.rssi,
                            isSaved = isSaved,
                            onClick = { onSelectBoard(board.address, board.name) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardRow(
    name: String,
    address: String,
    rssi: Int?,
    isSaved: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    color = VagcanColors.TextPrimary,
                )
                if (isSaved) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = VagcanColors.AccentContainer,
                    ) {
                        Text(
                            text = "Saved",
                            style = VagcanType.monoSmall,
                            color = VagcanColors.Accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = address,
                style = VagcanType.monoSmall,
                color = VagcanColors.TextSecondary,
            )
        }

        if (rssi != null) {
            Text(
                text = "$rssi dBm",
                style = VagcanType.monoBody,
                color = VagcanColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun ManualUrlImportDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var urlInput by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VagcanColors.Surface,
        titleContentColor = VagcanColors.TextPrimary,
        textContentColor = VagcanColors.TextSecondary,
        title = { Text("Import from LAN URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Paste the local URL printed by vagcan export-profile --qr.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VagcanColors.TextSecondary,
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        validationError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "http://192.168.x.x:port/profile/VIN?t=...",
                            style = VagcanType.monoSmall,
                            color = VagcanColors.TextSecondary,
                        )
                    },
                    textStyle = VagcanType.monoSmall.copy(color = VagcanColors.TextPrimary),
                    isError = validationError != null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VagcanColors.Accent,
                        unfocusedBorderColor = VagcanColors.Outline,
                        errorBorderColor = VagcanColors.Error,
                        cursorColor = VagcanColors.Accent,
                    ),
                )
                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.Error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = QrImportUrl.parse(urlInput)
                    if (parsed.isSuccess) {
                        onSubmit(urlInput.trim())
                    } else {
                        validationError = CompanionViewModel.sanitizeUserMessage(
                            parsed.exceptionOrNull()?.message ?: "Invalid LAN import URL",
                        )
                    }
                },
            ) {
                Text("Import", color = VagcanColors.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = VagcanColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = VagcanColors.TextSecondary,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = VagcanType.monoTitle,
            color = VagcanColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun connectionStateColor(state: BleConnectionState): Color = when (state) {
    BleConnectionState.CONNECTED -> VagcanColors.Ok
    BleConnectionState.CONNECTING,
    BleConnectionState.HANDSHAKING,
    BleConnectionState.SCANNING,
    -> VagcanColors.Accent

    BleConnectionState.RECONNECTING,
    BleConnectionState.PERMISSION_REQUIRED,
    -> VagcanColors.Warning

    BleConnectionState.ERROR -> VagcanColors.Error
    BleConnectionState.DISCONNECTED -> VagcanColors.TextMuted
}

internal fun connectionStateLabel(state: BleConnectionState): String = when (state) {
    BleConnectionState.CONNECTED -> "Connected"
    BleConnectionState.CONNECTING -> "Connecting"
    BleConnectionState.HANDSHAKING -> "Handshaking"
    BleConnectionState.SCANNING -> "Scanning"
    BleConnectionState.RECONNECTING -> "Reconnecting"
    BleConnectionState.PERMISSION_REQUIRED -> "Permission required"
    BleConnectionState.ERROR -> "Error"
    BleConnectionState.DISCONNECTED -> "Disconnected"
}
