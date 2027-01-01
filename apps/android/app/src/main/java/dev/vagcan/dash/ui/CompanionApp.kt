package dev.vagcan.dash.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanTheme
import dev.vagcan.dash.ui.theme.VagcanType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompanionApp(
    viewModel: CompanionViewModel,
    onRequestPermissions: () -> Unit,
    onScanQr: () -> Unit,
    onPickProfileFile: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            val safeMessage = CompanionViewModel.sanitizeUserMessage(message)
            if (safeMessage.isNotEmpty()) {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = safeMessage,
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }

    VagcanTheme {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = VagcanColors.Canvas,
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "vagcan",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = VagcanColors.TextPrimary,
                                )
                                uiState.activeProfile?.vin?.let { vin ->
                                    Text(
                                        text = vin.takeLast(8),
                                        style = VagcanType.monoSmall,
                                        color = VagcanColors.TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        },
                        actions = {
                            Row(
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { viewModel.selectTab(CompanionTab.STATUS) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(connectionStateColor(uiState.telemetry.connectionState)),
                                )
                                Text(
                                    text = connectionStateLabel(uiState.telemetry.connectionState),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VagcanColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = VagcanColors.Canvas,
                            titleContentColor = VagcanColors.TextPrimary,
                        ),
                    )
                    HorizontalDivider(color = VagcanColors.OutlineSubtle)
                }
            },
            bottomBar = {
                Column {
                    HorizontalDivider(color = VagcanColors.OutlineSubtle)
                    NavigationBar(
                        containerColor = VagcanColors.Surface,
                        tonalElevation = 0.dp,
                    ) {
                        CompanionTab.entries.forEach { tab ->
                            val selected = uiState.selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab),
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = VagcanColors.Accent,
                                    selectedTextColor = VagcanColors.Accent,
                                    indicatorColor = VagcanColors.AccentContainer,
                                    unselectedIconColor = VagcanColors.TextSecondary,
                                    unselectedTextColor = VagcanColors.TextSecondary,
                                ),
                            )
                        }
                    }
                }
            },
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = VagcanColors.SurfaceSecondary,
                        contentColor = VagcanColors.TextPrimary,
                        actionColor = VagcanColors.Accent,
                        shape = RoundedCornerShape(10.dp),
                    )
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (uiState.missingBlePermissions) {
                    PermissionBanner(onGrantPermissions = onRequestPermissions)
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (uiState.selectedTab) {
                        CompanionTab.STATUS -> DashboardTab(
                            uiState = uiState,
                            onConnect = {
                                if (uiState.missingBlePermissions) {
                                    onRequestPermissions()
                                } else {
                                    viewModel.connect()
                                }
                            },
                            onDisconnect = { viewModel.disconnectNow() },
                            onOpenBoardPicker = {
                                if (uiState.missingBlePermissions) {
                                    onRequestPermissions()
                                } else {
                                    viewModel.openBoardPicker()
                                }
                            },
                            onCloseBoardPicker = { viewModel.closeBoardPicker() },
                            onRescanBoards = {
                                if (uiState.missingBlePermissions) {
                                    onRequestPermissions()
                                } else {
                                    viewModel.startBoardScan()
                                }
                            },
                            onSelectBoard = { address, name -> viewModel.selectBoard(address, name) },
                            onScanQr = onScanQr,
                            onPickProfileFile = onPickProfileFile,
                            onImportUrl = { rawUrl -> viewModel.importFromUrl(rawUrl) },
                            onDismissImportError = { viewModel.dismissImportError() },
                            onSelectProfile = { vin -> viewModel.selectProfile(vin) },
                            onDeleteProfile = { vin -> viewModel.deleteProfile(vin) },
                            onTogglePreviewMode = { enabled -> viewModel.setPreviewMode(enabled) },
                        )

                        CompanionTab.PAGES -> PagesEditorTab(
                            uiState = uiState,
                            onSelectPage = { pageId -> viewModel.selectPage(pageId) },
                            onCreatePage = { title -> viewModel.createPage(title) },
                            onRenamePage = { pageId, title -> viewModel.renamePage(pageId, title) },
                            onDeletePage = { pageId -> viewModel.deletePage(pageId) },
                            onResetPagesFromProfile = { viewModel.resetPagesFromProfile() },
                            onAddChannelSlot = { pageId, channel -> viewModel.addChannelSlot(pageId, channel) },
                            onRemoveChannelSlot = { pageId, slotId -> viewModel.removeChannelSlot(pageId, slotId) },
                            onMoveChannelSlot = { pageId, slotId, delta -> viewModel.moveChannelSlot(pageId, slotId, delta) },
                            onUpdateChannelSlot = { pageId, slotId, cadenceHz, style, label ->
                                viewModel.updateChannelSlot(pageId, slotId, cadenceHz, style, label)
                            },
                            onNavigateToStatus = { viewModel.selectTab(CompanionTab.STATUS) },
                        )

                        CompanionTab.LIVE -> LiveReadingsTab(
                            uiState = uiState,
                            onSelectPage = { pageId -> viewModel.selectPage(pageId) },
                            onConnect = {
                                if (uiState.missingBlePermissions) {
                                    onRequestPermissions()
                                } else {
                                    viewModel.connect()
                                }
                            },
                            onNavigateToStatus = { viewModel.selectTab(CompanionTab.STATUS) },
                            onNavigateToPages = { viewModel.selectTab(CompanionTab.PAGES) },
                        )

                        CompanionTab.FAULTS -> FaultsTab(
                            uiState = uiState,
                            onScanFaults = { includeAll -> viewModel.scanFaults(includeAll) },
                            onNavigateToStatus = { viewModel.selectTab(CompanionTab.STATUS) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionBanner(onGrantPermissions: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(12.dp),
        color = VagcanColors.WarningContainer,
        border = BorderStroke(1.dp, VagcanColors.Warning.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BluetoothDisabled,
                    contentDescription = null,
                    tint = VagcanColors.Warning,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Bluetooth permissions needed to connect to vagcan-dash.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VagcanColors.TextPrimary,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onGrantPermissions,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Grant permissions", color = VagcanColors.Warning)
            }
        }
    }
}

@Composable
internal fun EmptyStatePanel(
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(VagcanColors.Canvas)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = VagcanColors.Surface,
            border = BorderStroke(1.dp, VagcanColors.Outline),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = VagcanColors.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VagcanColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VagcanColors.Accent,
                        contentColor = VagcanColors.OnAccent,
                    ),
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun tabIcon(tab: CompanionTab): ImageVector = when (tab) {
    CompanionTab.STATUS -> Icons.Rounded.Bluetooth
    CompanionTab.PAGES -> Icons.Rounded.Tune
    CompanionTab.LIVE -> Icons.Rounded.Speed
    CompanionTab.FAULTS -> Icons.Rounded.HealthAndSafety
}
