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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vagcan.dash.ble.DidKey
import dev.vagcan.dash.core.ChannelSummaryData
import dev.vagcan.dash.core.UnitSummaryData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardPage
import dev.vagcan.dash.data.WidgetStyle
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesEditorTab(
    uiState: CompanionUiState,
    onSelectPage: (String) -> Unit,
    onCreatePage: (String) -> Unit,
    onRenamePage: (pageId: String, title: String) -> Unit,
    onDeletePage: (pageId: String) -> Unit,
    onResetPagesFromProfile: () -> Unit,
    onAddChannelSlot: (pageId: String, channel: ChannelSummaryData) -> Unit,
    onRemoveChannelSlot: (pageId: String, slotId: String) -> Unit,
    onMoveChannelSlot: (pageId: String, slotId: String, delta: Int) -> Unit,
    onUpdateChannelSlot: (pageId: String, slotId: String, cadenceHz: Int?, widgetStyle: WidgetStyle?, label: String?) -> Unit,
    onNavigateToStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = uiState.dashboardConfig
    val activePage = config?.activePage()

    if (uiState.activeProfile == null || config == null || activePage == null) {
        EmptyStatePanel(
            title = "No profile loaded",
            body = "Import a vehicle profile on the Status tab to configure dashboard pages and channel slots.",
            actionLabel = "Go to Status",
            onAction = onNavigateToStatus,
            modifier = modifier,
        )
        return
    }

    var createPageOpen by rememberSaveable { mutableStateOf(false) }
    var renamePageOpen by rememberSaveable { mutableStateOf(false) }
    var deletePageConfirmOpen by rememberSaveable { mutableStateOf(false) }
    var resetSeedConfirmOpen by rememberSaveable { mutableStateOf(false) }
    var channelPickerOpen by rememberSaveable { mutableStateOf(false) }
    var renameSlotTarget by remember { mutableStateOf<ChannelSlot?>(null) }

    val unitsByRequestId = remember(uiState.activeUnits) {
        uiState.activeUnits.associateBy { it.requestId }
    }
    val distinctDidCount = remember(activePage.slots) {
        activePage.slots.map { DidKey(it.requestId, it.responseId, it.did) }.toSet().size
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(VagcanColors.Canvas),
    ) {
        // Page selector strip
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(items = config.pages, key = { it.id }) { page ->
                val selected = page.id == activePage.id
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPage(page.id) },
                    label = {
                        Text(
                            text = page.title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = VagcanColors.Surface,
                        labelColor = VagcanColors.TextSecondary,
                        selectedContainerColor = VagcanColors.AccentContainer,
                        selectedLabelColor = VagcanColors.Accent,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = VagcanColors.Outline,
                        selectedBorderColor = VagcanColors.Accent.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.heightIn(min = 40.dp),
                )
            }
            item(key = "new_page_chip") {
                AssistChip(
                    onClick = { createPageOpen = true },
                    label = { Text("New page", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = VagcanColors.SurfaceSecondary,
                        labelColor = VagcanColors.TextPrimary,
                        leadingIconContentColor = VagcanColors.Accent,
                    ),
                    border = BorderStroke(1.dp, VagcanColors.Outline),
                    modifier = Modifier.heightIn(min = 40.dp),
                )
            }
        }

        // Selected page toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val limitColor = when {
                distinctDidCount >= uiState.maxSubscriptions -> VagcanColors.Error
                distinctDidCount >= uiState.maxSubscriptions - 4 -> VagcanColors.Warning
                else -> VagcanColors.TextSecondary
            }
            Text(
                text = "$distinctDidCount / ${uiState.maxSubscriptions} DIDs · ${activePage.slots.size} slots",
                style = VagcanType.monoSmall,
                color = limitColor,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (uiState.hasDashSeed) {
                    IconButton(
                        onClick = { resetSeedConfirmOpen = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset pages from dash.toml",
                            tint = VagcanColors.TextSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = { renamePageOpen = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Rename page",
                        tint = VagcanColors.TextSecondary,
                    )
                }
                IconButton(
                    onClick = { deletePageConfirmOpen = true },
                    enabled = config.pages.size > 1,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete page",
                        tint = if (config.pages.size > 1) VagcanColors.TextSecondary else VagcanColors.TextMuted.copy(alpha = 0.4f),
                    )
                }
            }
        }

        HorizontalDivider(color = VagcanColors.OutlineSubtle)

        // Channel slots list
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (activePage.slots.isEmpty()) {
                item(key = "empty_slots") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = VagcanColors.Surface,
                        border = BorderStroke(1.dp, VagcanColors.Outline),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "No channels on ${activePage.title}",
                                style = MaterialTheme.typography.titleMedium,
                                color = VagcanColors.TextPrimary,
                            )
                            Text(
                                text = "Add any measurement channel from the imported vehicle profile catalog below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = VagcanColors.TextSecondary,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = activePage.slots,
                    key = { _, slot -> slot.id },
                ) { index, slot ->
                    val unit = unitsByRequestId[slot.requestId]
                    SlotEditorCard(
                        slot = slot,
                        unitDisplay = formatUnitLabel(unit, slot.requestId),
                        canMoveUp = index > 0,
                        canMoveDown = index < activePage.slots.lastIndex,
                        onMoveUp = { onMoveChannelSlot(activePage.id, slot.id, -1) },
                        onMoveDown = { onMoveChannelSlot(activePage.id, slot.id, +1) },
                        onRemove = { onRemoveChannelSlot(activePage.id, slot.id) },
                        onSelectCadence = { hz ->
                            onUpdateChannelSlot(activePage.id, slot.id, hz, null, null)
                        },
                        onSelectStyle = { style ->
                            onUpdateChannelSlot(activePage.id, slot.id, null, style, null)
                        },
                        onRequestRenameLabel = { renameSlotTarget = slot },
                    )
                }
            }
        }

        // Sticky Add Channel footer
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = VagcanColors.Surface,
            border = BorderStroke(1.dp, VagcanColors.OutlineSubtle),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Button(
                    onClick = { channelPickerOpen = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VagcanColors.Accent,
                        contentColor = VagcanColors.OnAccent,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add channel", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }

    if (channelPickerOpen) {
        ChannelCatalogPickerSheet(
            page = activePage,
            units = uiState.activeUnits,
            catalogChannels = uiState.catalogChannels,
            onDismiss = { channelPickerOpen = false },
            onAddChannel = { ch -> onAddChannelSlot(activePage.id, ch) },
        )
    }

    if (createPageOpen) {
        TextPromptDialog(
            title = "New page",
            initialValue = "",
            placeholder = "Page name",
            confirmLabel = "Create",
            onDismiss = { createPageOpen = false },
            onConfirm = { name ->
                createPageOpen = false
                onCreatePage(name)
            },
        )
    }

    if (renamePageOpen) {
        TextPromptDialog(
            title = "Rename page",
            initialValue = activePage.title,
            placeholder = "Page name",
            confirmLabel = "Save",
            onDismiss = { renamePageOpen = false },
            onConfirm = { name ->
                renamePageOpen = false
                onRenamePage(activePage.id, name)
            },
        )
    }

    val editingSlot = renameSlotTarget
    if (editingSlot != null) {
        TextPromptDialog(
            title = "Rename channel label",
            initialValue = editingSlot.label,
            placeholder = "Channel label",
            confirmLabel = "Save",
            onDismiss = { renameSlotTarget = null },
            onConfirm = { label ->
                renameSlotTarget = null
                onUpdateChannelSlot(activePage.id, editingSlot.id, null, null, label)
            },
        )
    }

    if (deletePageConfirmOpen) {
        AlertDialog(
            onDismissRequest = { deletePageConfirmOpen = false },
            containerColor = VagcanColors.Surface,
            titleContentColor = VagcanColors.TextPrimary,
            textContentColor = VagcanColors.TextSecondary,
            title = { Text("Delete page?") },
            text = { Text("Delete \"${activePage.title}\" and its ${activePage.slots.size} channel slots?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletePageConfirmOpen = false
                        onDeletePage(activePage.id)
                    },
                ) {
                    Text("Delete", color = VagcanColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletePageConfirmOpen = false }) {
                    Text("Cancel", color = VagcanColors.TextSecondary)
                }
            },
        )
    }

    if (resetSeedConfirmOpen) {
        AlertDialog(
            onDismissRequest = { resetSeedConfirmOpen = false },
            containerColor = VagcanColors.Surface,
            titleContentColor = VagcanColors.TextPrimary,
            textContentColor = VagcanColors.TextSecondary,
            title = { Text("Reset pages from dash.toml?") },
            text = {
                Text("Replace all current pages for this VIN with the seed pages from the imported profile?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        resetSeedConfirmOpen = false
                        onResetPagesFromProfile()
                    },
                ) {
                    Text("Reset", color = VagcanColors.Warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { resetSeedConfirmOpen = false }) {
                    Text("Cancel", color = VagcanColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun SlotEditorCard(
    slot: ChannelSlot,
    unitDisplay: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onSelectCadence: (Int) -> Unit,
    onSelectStyle: (WidgetStyle) -> Unit,
    onRequestRenameLabel: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = VagcanColors.Surface,
        border = BorderStroke(1.dp, VagcanColors.Outline),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRequestRenameLabel)
                        .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Text(
                        text = slot.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = VagcanColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val didHex = String.format(Locale.US, "0x%04X", slot.did)
                    val meta = buildList {
                        add(unitDisplay)
                        add("DID $didHex")
                        if (slot.unitText.isNotBlank()) add(slot.unitText)
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Move up",
                        tint = if (canMoveUp) VagcanColors.TextPrimary else VagcanColors.TextMuted.copy(alpha = 0.35f),
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Move down",
                        tint = if (canMoveDown) VagcanColors.TextPrimary else VagcanColors.TextMuted.copy(alpha = 0.35f),
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove slot",
                        tint = VagcanColors.TextSecondary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = VagcanColors.OutlineSubtle)
            Spacer(modifier = Modifier.height(10.dp))

            // Cadence selector (20 Hz / 5 Hz / 1 Hz)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Rate",
                    style = MaterialTheme.typography.labelMedium,
                    color = VagcanColors.TextSecondary,
                    modifier = Modifier.width(44.dp),
                )
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChannelSlot.ALLOWED_CADENCES_HZ.asReversed().forEach { hz ->
                        SegmentedOption(
                            label = "$hz Hz",
                            selected = slot.cadenceHz == hz,
                            onClick = { onSelectCadence(hz) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Widget style selector (Numeric / Gauge / Chart)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Style",
                    style = MaterialTheme.typography.labelMedium,
                    color = VagcanColors.TextSecondary,
                    modifier = Modifier.width(44.dp),
                )
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        WidgetStyle.NUMERIC to "Numeric",
                        WidgetStyle.GAUGE to "Gauge",
                        WidgetStyle.CHART to "Chart",
                    ).forEach { (style, label) ->
                        SegmentedOption(
                            label = label,
                            selected = slot.widgetStyle == style,
                            onClick = { onSelectStyle(style) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) VagcanColors.AccentContainer else VagcanColors.SurfaceSecondary,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) VagcanColors.Accent.copy(alpha = 0.7f) else VagcanColors.Outline,
        ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) VagcanColors.Accent else VagcanColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelCatalogPickerSheet(
    page: DashboardPage,
    units: List<UnitSummaryData>,
    catalogChannels: List<ChannelSummaryData>,
    onDismiss: () -> Unit,
    onAddChannel: (ChannelSummaryData) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    var selectedUnitReqId by rememberSaveable { mutableStateOf<Int?>(null) }

    val existingCounts = remember(page.slots) {
        page.slots.groupingBy { Triple(it.requestId, it.did, it.bitOffset) }.eachCount()
    }

    val unitsWithChannels = remember(units, catalogChannels) {
        val presentReqIds = catalogChannels.mapTo(HashSet()) { it.requestId }
        units.filter { it.requestId in presentReqIds }.sortedWith(UnitSummaryData.BY_NUMBER)
    }

    val orderedChannels = remember(unitsWithChannels, catalogChannels) {
        val rankByRequestId = unitsWithChannels.withIndex().associate { (idx, u) -> u.requestId to idx }
        catalogChannels.sortedWith(
            compareBy<ChannelSummaryData>({ rankByRequestId[it.requestId] ?: Int.MAX_VALUE }, { it.did }, { it.bitOffset }),
        )
    }

    val filtered = remember(orderedChannels, query, selectedUnitReqId) {
        val needle = query.trim().lowercase(Locale.ROOT)
        val needleNoHexPrefix = needle.removePrefix("0x")
        orderedChannels.filter { ch ->
            if (selectedUnitReqId != null && ch.requestId != selectedUnitReqId) {
                return@filter false
            }
            if (needle.isEmpty()) return@filter true
            val didHex = String.format(Locale.US, "%04x", ch.did)
            val reqHex = String.format(Locale.US, "%03x", ch.requestId)
            ch.name.lowercase(Locale.ROOT).contains(needle) ||
                (ch.unitName?.lowercase(Locale.ROOT)?.contains(needle) == true) ||
                (ch.textId?.lowercase(Locale.ROOT)?.contains(needle) == true) ||
                didHex.contains(needleNoHexPrefix) ||
                reqHex.contains(needleNoHexPrefix)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VagcanColors.Surface,
        contentColor = VagcanColors.TextPrimary,
        modifier = Modifier.fillMaxHeight(0.92f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Add channel to ${page.title}",
                    style = MaterialTheme.typography.titleLarge,
                    color = VagcanColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Done", color = VagcanColors.Accent)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = {
                    Text(
                        "Search by name, unit, text ID, or DID (0x...)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VagcanColors.TextSecondary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = VagcanColors.TextSecondary,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = VagcanColors.TextSecondary,
                            )
                        }
                    }
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = VagcanColors.TextPrimary),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VagcanColors.Accent,
                    unfocusedBorderColor = VagcanColors.Outline,
                    cursorColor = VagcanColors.Accent,
                ),
            )

            if (unitsWithChannels.size > 1) {
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "unit_all") {
                        FilterChip(
                            selected = selectedUnitReqId == null,
                            onClick = { selectedUnitReqId = null },
                            label = { Text("All ECUs (${catalogChannels.size})", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = VagcanColors.SurfaceSecondary,
                                labelColor = VagcanColors.TextSecondary,
                                selectedContainerColor = VagcanColors.AccentContainer,
                                selectedLabelColor = VagcanColors.Accent,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedUnitReqId == null,
                                borderColor = VagcanColors.Outline,
                                selectedBorderColor = VagcanColors.Accent.copy(alpha = 0.65f),
                            ),
                        )
                    }
                    items(items = unitsWithChannels, key = { it.requestId }) { unit ->
                        val selected = selectedUnitReqId == unit.requestId
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedUnitReqId = if (selected) null else unit.requestId
                            },
                            label = {
                                Text(
                                    text = formatUnitLabel(unit, unit.requestId),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = VagcanColors.SurfaceSecondary,
                                labelColor = VagcanColors.TextSecondary,
                                selectedContainerColor = VagcanColors.AccentContainer,
                                selectedLabelColor = VagcanColors.Accent,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = VagcanColors.Outline,
                                selectedBorderColor = VagcanColors.Accent.copy(alpha = 0.65f),
                            ),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${filtered.size} channels",
                style = VagcanType.monoSmall,
                color = VagcanColors.TextSecondary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = VagcanColors.OutlineSubtle)

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No matching channels in imported profile.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VagcanColors.TextSecondary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(
                        items = filtered,
                        key = { idx, ch -> "${ch.requestId}-${ch.did}-${ch.bitOffset}-$idx" },
                    ) { index, ch ->
                        if (index > 0) {
                            HorizontalDivider(color = VagcanColors.OutlineSubtle)
                        }
                        val countOnPage = existingCounts[Triple(ch.requestId, ch.did, ch.bitOffset)] ?: 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 60.dp)
                                .clickable { onAddChannel(ch) }
                                .padding(vertical = 10.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = ch.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = VagcanColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                val reqHex = String.format(Locale.US, "0x%03X", ch.requestId)
                                val didHex = String.format(Locale.US, "0x%04X", ch.did)
                                val subtitle = buildList {
                                    ch.unitName?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    add("$reqHex · DID $didHex")
                                    if (ch.unitText.isNotBlank()) add(ch.unitText)
                                }.joinToString(" · ")
                                Text(
                                    text = subtitle,
                                    style = VagcanType.monoSmall,
                                    color = VagcanColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (ch.proven) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = VagcanColors.OkContainer,
                                    ) {
                                        Text(
                                            text = "Proven",
                                            style = VagcanType.monoSmall,
                                            color = VagcanColors.Ok,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (countOnPage > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = VagcanColors.AccentContainer,
                                    ) {
                                        Text(
                                            text = if (countOnPage == 1) "Added" else "x$countOnPage",
                                            style = VagcanType.monoSmall,
                                            color = VagcanColors.Accent,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextPromptDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VagcanColors.Surface,
        titleContentColor = VagcanColors.TextPrimary,
        textContentColor = VagcanColors.TextSecondary,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = {
                    Text(placeholder, color = VagcanColors.TextSecondary)
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = VagcanColors.TextPrimary),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VagcanColors.Accent,
                    unfocusedBorderColor = VagcanColors.Outline,
                    cursorColor = VagcanColors.Accent,
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.trim().isNotEmpty(),
            ) {
                Text(confirmLabel, color = VagcanColors.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = VagcanColors.TextSecondary)
            }
        },
    )
}

internal fun formatUnitLabel(unit: UnitSummaryData?, requestId: Int): String {
    return unit?.displayLabel() ?: String.format(Locale.US, "0x%03X", requestId)
}
