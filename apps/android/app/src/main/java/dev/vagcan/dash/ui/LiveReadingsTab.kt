package dev.vagcan.dash.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.LiveReading
import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.ble.TelemetryState
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.WidgetStyle
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

private sealed interface LiveRow {
    data class PairRow(val left: ChannelSlot, val right: ChannelSlot?) : LiveRow
    data class FullChartRow(val slot: ChannelSlot) : LiveRow
}

@Composable
fun LiveReadingsTab(
    uiState: CompanionUiState,
    onSelectPage: (String) -> Unit,
    onConnect: () -> Unit,
    onNavigateToStatus: () -> Unit,
    onNavigateToPages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = uiState.dashboardConfig
    val activePage = config?.activePage()

    if (uiState.activeProfile == null || config == null || activePage == null) {
        EmptyStatePanel(
            title = "No profile loaded",
            body = "Import a vehicle profile on the Status tab to view live decoded readings.",
            actionLabel = "Go to Status",
            onAction = onNavigateToStatus,
            modifier = modifier,
        )
        return
    }

    val telemetry = uiState.telemetry
    val isConnected = telemetry.connectionState == BleConnectionState.CONNECTED

    val rows = remember(activePage.slots) { buildLiveRows(activePage.slots) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(VagcanColors.Canvas),
    ) {
        LiveStatusStrip(
            telemetry = telemetry,
            onConnect = onConnect,
        )

        if (config.pages.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
            }
            HorizontalDivider(color = VagcanColors.OutlineSubtle)
        }

        if (activePage.slots.isEmpty()) {
            EmptyStatePanel(
                title = "No channels on ${activePage.title}",
                body = "Add channels in the Pages editor to start streaming live BLE readings.",
                actionLabel = "Edit pages",
                onAction = onNavigateToPages,
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = rows,
                key = { row ->
                    when (row) {
                        is LiveRow.FullChartRow -> "chart-${row.slot.id}"
                        is LiveRow.PairRow -> "pair-${row.left.id}-${row.right?.id ?: "none"}"
                    }
                },
            ) { row ->
                when (row) {
                    is LiveRow.FullChartRow -> {
                        val reading = lookupReading(telemetry, isConnected, row.slot)
                        ChartReadingCard(
                            slot = row.slot,
                            reading = reading,
                            isConnected = isConnected,
                        )
                    }

                    is LiveRow.PairRow -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SlotTile(
                                slot = row.left,
                                reading = lookupReading(telemetry, isConnected, row.left),
                                modifier = Modifier.weight(1f),
                            )
                            if (row.right != null) {
                                SlotTile(
                                    slot = row.right,
                                    reading = lookupReading(telemetry, isConnected, row.right),
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveStatusStrip(
    telemetry: TelemetryState,
    onConnect: () -> Unit,
) {
    val isConnected = telemetry.connectionState == BleConnectionState.CONNECTED
    val isConnecting = telemetry.connectionState == BleConnectionState.CONNECTING ||
        telemetry.connectionState == BleConnectionState.HANDSHAKING ||
        telemetry.connectionState == BleConnectionState.SCANNING ||
        telemetry.connectionState == BleConnectionState.RECONNECTING

    val summary = when {
        isConnected -> buildList {
            add("Connected")
            telemetry.negotiatedMtu?.let { add("MTU $it") }
            if (telemetry.quietOledActive) add("Quiet OLED")
            add(String.format(Locale.US, "%.1f rdg/s", telemetry.readingsPerSecond))
        }.joinToString(" · ")

        else -> connectionStateLabel(telemetry.connectionState)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = VagcanColors.Surface,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(connectionStateColor(telemetry.connectionState)),
                    )
                    Text(
                        text = summary,
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!isConnected && !isConnecting) {
                    TextButton(
                        onClick = onConnect,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Connect", color = VagcanColors.Accent)
                    }
                }
            }
            HorizontalDivider(color = VagcanColors.OutlineSubtle)
        }
    }
}

@Composable
private fun SlotTile(
    slot: ChannelSlot,
    reading: LiveReading?,
    modifier: Modifier = Modifier,
) {
    when (slot.widgetStyle) {
        WidgetStyle.GAUGE -> GaugeReadingCard(slot = slot, reading = reading, modifier = modifier)
        WidgetStyle.NUMERIC,
        WidgetStyle.CHART,
        -> NumericReadingCard(slot = slot, reading = reading, modifier = modifier)
    }
}

@Composable
private fun NumericReadingCard(
    slot: ChannelSlot,
    reading: LiveReading?,
    modifier: Modifier = Modifier,
) {
    val inAlarm = isAlarmTriggered(slot, reading)
    val valueText = formatSlotValue(slot, reading)
    val unitLabel = reading?.unitText?.takeIf { it.isNotBlank() } ?: slot.unitText
    val borderColor = if (inAlarm) VagcanColors.Error else VagcanColors.Outline
    val cardColor = if (inAlarm) VagcanColors.ErrorContainer else VagcanColors.Surface

    Surface(
        modifier = modifier.heightIn(min = 128.dp),
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        border = BorderStroke(if (inAlarm) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = slot.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = VagcanColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                inAlarm -> VagcanColors.Error
                                reading != null -> VagcanColors.Ok
                                else -> VagcanColors.TextMuted
                            },
                        ),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val isLongState = reading?.stateLabel != null && valueText.length > 8
                Text(
                    text = valueText,
                    style = if (isLongState) VagcanType.monoTitle else VagcanType.telemetryHero,
                    color = when {
                        inAlarm -> VagcanColors.Error
                        reading != null -> VagcanColors.TextPrimary
                        else -> VagcanColors.TextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (unitLabel.isNotBlank() && reading?.stateLabel == null) {
                    Text(
                        text = unitLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextSecondary,
                        modifier = Modifier.padding(bottom = 4.dp),
                        maxLines = 1,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "${slot.cadenceHz} Hz",
                style = VagcanType.monoSmall,
                color = VagcanColors.TextMuted,
            )
        }
    }
}

@Composable
private fun GaugeReadingCard(
    slot: ChannelSlot,
    reading: LiveReading?,
    modifier: Modifier = Modifier,
) {
    val inAlarm = isAlarmTriggered(slot, reading)
    val valueText = formatSlotValue(slot, reading)
    val unitLabel = reading?.unitText?.takeIf { it.isNotBlank() } ?: slot.unitText
    val numeric = reading?.numericValue
    val (minBound, maxBound) = resolveRange(slot, reading)
    val fraction = if (numeric != null && maxBound > minBound) {
        ((numeric - minBound) / (maxBound - minBound)).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }

    val borderColor = if (inAlarm) VagcanColors.Error else VagcanColors.Outline
    val cardColor = if (inAlarm) VagcanColors.ErrorContainer else VagcanColors.Surface
    val sweepColor = if (inAlarm) VagcanColors.Error else VagcanColors.Accent

    Surface(
        modifier = modifier.heightIn(min = 166.dp),
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        border = BorderStroke(if (inAlarm) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = slot.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                inAlarm -> VagcanColors.Error
                                reading != null -> VagcanColors.Ok
                                else -> VagcanColors.TextMuted
                            },
                        ),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier.size(112.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 9.dp.toPx()
                    val inset = strokePx / 2f + 2.dp.toPx()
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)

                    drawArc(
                        color = VagcanColors.Outline,
                        startAngle = 150f,
                        sweepAngle = 240f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )

                    if (numeric != null && fraction > 0f) {
                        drawArc(
                            color = sweepColor,
                            startAngle = 150f,
                            sweepAngle = 240f * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Text(
                        text = valueText,
                        style = VagcanType.telemetryGauge,
                        color = when {
                            inAlarm -> VagcanColors.Error
                            reading != null -> VagcanColors.TextPrimary
                            else -> VagcanColors.TextSecondary
                        },
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                    if (unitLabel.isNotBlank() && reading?.stateLabel == null) {
                        Text(
                            text = unitLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = VagcanColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val hasExplicitRange = (slot.chartMin != null && slot.chartMax != null) ||
                    (slot.alarmMinAt != null && slot.alarmMaxAt != null)
                if (hasExplicitRange) {
                    Text(
                        text = formatCompactBound(minBound),
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextMuted,
                    )
                    Text(
                        text = formatCompactBound(maxBound),
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextMuted,
                    )
                } else {
                    Text(
                        text = "${slot.cadenceHz} Hz",
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartReadingCard(
    slot: ChannelSlot,
    reading: LiveReading?,
    isConnected: Boolean,
) {
    val inAlarm = isAlarmTriggered(slot, reading)
    val valueText = formatSlotValue(slot, reading)
    val unitLabel = reading?.unitText?.takeIf { it.isNotBlank() } ?: slot.unitText
    val history = reading?.history.orEmpty()
    val borderColor = if (inAlarm) VagcanColors.Error else VagcanColors.Outline
    val cardColor = if (inAlarm) VagcanColors.ErrorContainer else VagcanColors.Surface
    val lineColor = if (inAlarm) VagcanColors.Error else VagcanColors.Accent

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        border = BorderStroke(if (inAlarm) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = slot.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                )
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = valueText,
                        style = VagcanType.telemetryMedium,
                        color = when {
                            inAlarm -> VagcanColors.Error
                            reading != null -> VagcanColors.TextPrimary
                            else -> VagcanColors.TextSecondary
                        },
                        maxLines = 1,
                    )
                    if (unitLabel.isNotBlank() && reading?.stateLabel == null) {
                        Text(
                            text = unitLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = VagcanColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val (chartMin, chartMax) = resolveChartRange(slot, history)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(VagcanColors.Canvas),
                contentAlignment = Alignment.Center,
            ) {
                if (history.size >= 2) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        val span = (chartMax - chartMin).takeIf { it > 1e-9 } ?: 1.0

                        // Reference hairlines
                        for (step in listOf(0f, 0.5f, 1f)) {
                            val y = h * step
                            drawLine(
                                color = VagcanColors.OutlineSubtle,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        // Optional alarm threshold lines
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        listOfNotNull(slot.alarmMaxAt, slot.alarmMinAt).forEach { bound ->
                            if (bound in chartMin..chartMax) {
                                val norm = ((bound - chartMin) / span).toFloat().coerceIn(0f, 1f)
                                val y = h * (1f - norm)
                                drawLine(
                                    color = VagcanColors.Error.copy(alpha = 0.55f),
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = dash,
                                )
                            }
                        }

                        val linePath = Path()
                        val fillPath = Path()
                        var lastPoint = Offset.Zero
                        val maxIdx = (history.size - 1).coerceAtLeast(1)

                        history.forEachIndexed { idx, sample ->
                            val x = w * (idx.toFloat() / maxIdx.toFloat())
                            val norm = ((sample - chartMin) / span).toFloat().coerceIn(0f, 1f)
                            val y = h * (1f - norm)
                            val pt = Offset(x, y)
                            if (idx == 0) {
                                linePath.moveTo(x, y)
                                fillPath.moveTo(x, h)
                                fillPath.lineTo(x, y)
                            } else {
                                linePath.lineTo(x, y)
                                fillPath.lineTo(x, y)
                            }
                            lastPoint = pt
                        }
                        fillPath.lineTo(lastPoint.x, h)
                        fillPath.close()

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    lineColor.copy(alpha = 0.18f),
                                    lineColor.copy(alpha = 0.0f),
                                ),
                            ),
                        )
                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(
                                width = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                        drawCircle(
                            color = lineColor,
                            radius = 3.5.dp.toPx(),
                            center = lastPoint,
                        )
                    }
                } else {
                    Text(
                        text = if (isConnected) "Waiting for samples…" else "Disconnected",
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextSecondary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val rangeText = if (history.isNotEmpty()) {
                    "min ${formatCompactBound(history.min())} · max ${formatCompactBound(history.max())}"
                } else if (slot.chartMin != null && slot.chartMax != null) {
                    "range ${formatCompactBound(slot.chartMin)}..${formatCompactBound(slot.chartMax)}"
                } else {
                    "--"
                }
                Text(
                    text = rangeText,
                    style = VagcanType.monoSmall,
                    color = VagcanColors.TextSecondary,
                )
                Text(
                    text = "${history.size} pts · ${slot.cadenceHz} Hz",
                    style = VagcanType.monoSmall,
                    color = VagcanColors.TextMuted,
                )
            }
        }
    }
}

private fun lookupReading(
    telemetry: TelemetryState,
    isConnected: Boolean,
    slot: ChannelSlot,
): LiveReading? {
    if (!isConnected) return null
    return telemetry.readings[ReadingKey(slot.requestId, slot.did, slot.bitOffset)]
}

private fun buildLiveRows(slots: List<ChannelSlot>): List<LiveRow> {
    val rows = ArrayList<LiveRow>()
    var pendingLeft: ChannelSlot? = null
    for (slot in slots) {
        if (slot.widgetStyle == WidgetStyle.CHART) {
            if (pendingLeft != null) {
                rows.add(LiveRow.PairRow(pendingLeft, null))
                pendingLeft = null
            }
            rows.add(LiveRow.FullChartRow(slot))
        } else {
            if (pendingLeft == null) {
                pendingLeft = slot
            } else {
                rows.add(LiveRow.PairRow(pendingLeft, slot))
                pendingLeft = null
            }
        }
    }
    if (pendingLeft != null) {
        rows.add(LiveRow.PairRow(pendingLeft, null))
    }
    return rows
}

private fun formatSlotValue(slot: ChannelSlot, reading: LiveReading?): String {
    if (reading == null) return "--"
    val numeric = reading.numericValue
    if (numeric != null && numeric.isFinite()) {
        val decimals = slot.decimals.coerceIn(0, 4)
        return String.format(Locale.US, "%.${decimals}f", numeric)
    }
    return reading.valueText.ifBlank { "--" }
}

private fun isAlarmTriggered(slot: ChannelSlot, reading: LiveReading?): Boolean {
    val value = reading?.numericValue ?: return false
    if (!value.isFinite()) return false
    val overMax = slot.alarmMaxAt != null && value >= slot.alarmMaxAt
    val underMin = slot.alarmMinAt != null && value <= slot.alarmMinAt
    return overMax || underMin
}

private fun resolveRange(slot: ChannelSlot, reading: LiveReading?): Pair<Double, Double> {
    if (slot.chartMin != null && slot.chartMax != null && slot.chartMax > slot.chartMin) {
        return slot.chartMin to slot.chartMax
    }
    if (slot.alarmMinAt != null && slot.alarmMaxAt != null && slot.alarmMaxAt > slot.alarmMinAt) {
        return slot.alarmMinAt to slot.alarmMaxAt
    }
    val history = reading?.history.orEmpty()
    if (history.size >= 2) {
        val lo = history.min()
        val hi = history.max()
        if (hi > lo) return lo to hi
    }
    if (slot.alarmMaxAt != null && slot.alarmMaxAt > 0.0) {
        return 0.0 to slot.alarmMaxAt
    }
    return 0.0 to 100.0
}

private fun resolveChartRange(slot: ChannelSlot, history: List<Double>): Pair<Double, Double> {
    if (slot.chartMin != null && slot.chartMax != null && slot.chartMax > slot.chartMin) {
        return slot.chartMin to slot.chartMax
    }
    if (history.isEmpty()) return 0.0 to 1.0
    val lo = history.min()
    val hi = history.max()
    val span = hi - lo
    return if (span < 1e-6) {
        (lo - 1.0) to (hi + 1.0)
    } else {
        val pad = span * 0.1
        (lo - pad) to (hi + pad)
    }
}

private fun formatCompactBound(value: Double): String {
    if (!value.isFinite()) return "--"
    val rounded = kotlin.math.round(value)
    return if (kotlin.math.abs(value - rounded) < 1e-6) {
        rounded.toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
