package dev.vagcan.dash.car.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vagcan.dash.ble.LiveReading
import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.car.AlarmEvaluator
import dev.vagcan.dash.car.AlarmHighlight
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardPage
import dev.vagcan.dash.data.WidgetStyle
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private sealed interface CarGridRow {
    data class FullChart(val slot: ChannelSlot) : CarGridRow
    data class TileRow(val slots: List<ChannelSlot>, val columns: Int) : CarGridRow
}

/**
 * Non-scrollable responsive VAG Virtual Cockpit telemetry grid adapting between `800×400`
 * Coolwalk split-screen and `1280×720+` fullscreen head units.
 *
 * Renders 60 fps interpolated Canvas gauges and sparklines from 10–20 Hz BLE telemetry,
 * pulsing `#EF4444` alarm borders, and honest `--` verbatim when disconnected or unanswered.
 */
@Composable
fun CarTelemetryGrid(
    page: DashboardPage?,
    readings: Map<ReadingKey, LiveReading>,
    channelHighlights: Map<ReadingKey, AlarmHighlight>,
    isConnected: Boolean,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    if (page == null || page.slots.isEmpty()) {
        CarEmptyStatePanel(
            title = if (page != null) "No channels on ${page.title}" else "No dashboard pages",
            body = "Add telemetry channels in the vagcan phone app Pages editor to display live readings.",
            isCompact = isCompact,
            modifier = modifier,
        )
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableWidth = maxWidth
        val compactLayout = isCompact || availableWidth < 640.dp || maxHeight < 300.dp
        val gap = if (compactLayout) 8.dp else 12.dp
        val columns = resolveColumns(
            slots = page.slots,
            compactLayout = compactLayout,
            wideEnoughForFour = maxWidth >= 860.dp,
        )
        val rows = remember(page.slots, columns) { buildCarGridRows(page.slots, columns) }
        val hasMixedRows = rows.any { it is CarGridRow.FullChart } && rows.any { it is CarGridRow.TileRow }
        val maxTileRowHeight = if (compactLayout) 168.dp else 216.dp
        val maxChartRowHeight = if (compactLayout) 360.dp else 520.dp
        val totalGaps = gap * (rows.size - 1).coerceAtLeast(0)
        val usableHeight = (maxHeight - totalGaps).coerceAtLeast(1.dp)
        // Allocate weighted shares so mixed Chart+Tile and 3/4-row pages never exceed maxHeight.
        val totalWeight = rows.sumOf { row ->
            if (row is CarGridRow.FullChart && hasMixedRows) 1.25 else 1.0
        }.toFloat().coerceAtLeast(1f)
        val unitRowHeight = usableHeight / totalWeight

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
        ) {
            rows.forEach { row ->
                when (row) {
                    is CarGridRow.FullChart -> {
                        val key = row.slot.toReadingKey()
                        val reading = if (isConnected) readings[key] else null
                        val setpointReading = if (isConnected) row.slot.toSetpointReadingKey()?.let { readings[it] } else null
                        val highlight = channelHighlights[key]
                        val chartWeight = if (hasMixedRows) 1.25f else 1.0f
                        val chartHeight = (unitRowHeight * chartWeight).coerceAtMost(maxChartRowHeight)
                        CarChartTile(
                            slot = row.slot,
                            reading = reading,
                            setpointReading = setpointReading,
                            highlight = highlight,
                            isConnected = isConnected,
                            compact = compactLayout,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(chartHeight),
                        )
                    }

                    is CarGridRow.TileRow -> {
                        val rowHeight = unitRowHeight.coerceAtMost(maxTileRowHeight)
                        val denseRow = rowHeight < 116.dp
                        val isSingleWideTile = row.slots.size == 1 && rows.size > 1
                        val narrowSurface = availableWidth < 500.dp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            row.slots.forEach { slot ->
                                val key = slot.toReadingKey()
                                val reading = if (isConnected) readings[key] else null
                                val setpointReading = if (isConnected) slot.toSetpointReadingKey()?.let { readings[it] } else null
                                val highlight = channelHighlights[key]
                                when (slot.widgetStyle) {
                                    WidgetStyle.GAUGE -> CarGaugeTile(
                                        slot = slot,
                                        reading = reading,
                                        setpointReading = setpointReading,
                                        highlight = highlight,
                                        compact = compactLayout,
                                        denseRow = denseRow,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )

                                    WidgetStyle.NUMERIC,
                                    WidgetStyle.CHART,
                                    -> CarNumericTile(
                                        slot = slot,
                                        reading = reading,
                                        setpointReading = setpointReading,
                                        highlight = highlight,
                                        compact = compactLayout,
                                        narrowSurface = narrowSurface,
                                        denseRow = denseRow,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                }
                            }
                            if (!isSingleWideTile) {
                                repeat((row.columns - row.slots.size).coerceAtLeast(0)) {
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
}

@Composable
private fun rememberAlarmVisualColors(highlight: AlarmHighlight?): Triple<Color, Color, Boolean> {
    val isAlarmed = highlight != null
    val isBlinking = highlight is AlarmHighlight.Blinking

    val pulseAlpha = if (isBlinking) {
        val transition = rememberInfiniteTransition(label = "alarm_tile_pulse")
        val anim by transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = AlarmEvaluator.BLINK_MS.toInt(),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "alarm_border_pulse",
        )
        anim
    } else {
        1.0f
    }

    val targetBorder = when {
        !isAlarmed -> VagcanColors.Outline
        isBlinking -> VagcanColors.Error.copy(alpha = pulseAlpha)
        else -> VagcanColors.Error
    }
    val targetCard = when {
        !isAlarmed -> VagcanColors.Surface
        isBlinking -> VagcanColors.ErrorContainer.copy(alpha = 0.45f + 0.55f * pulseAlpha)
        else -> VagcanColors.ErrorContainer
    }

    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(durationMillis = 120),
        label = "tile_border_color",
    )
    val cardColor by animateColorAsState(
        targetValue = targetCard,
        animationSpec = tween(durationMillis = 120),
        label = "tile_card_color",
    )
    return Triple(cardColor, borderColor, isAlarmed)
}

@Composable
private fun CarNumericTile(
    slot: ChannelSlot,
    reading: LiveReading?,
    setpointReading: LiveReading?,
    highlight: AlarmHighlight?,
    compact: Boolean,
    narrowSurface: Boolean = false,
    denseRow: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val (cardColor, borderColor, isAlarmed) = rememberAlarmVisualColors(highlight)
    val valueText = formatCarSlotValue(slot, reading)
    val unitLabel = reading?.unitText?.takeIf { it.isNotBlank() } ?: slot.unitText
    val isLongState = reading?.stateLabel != null && valueText.length > 8
    val boundHint = buildBoundHint(slot)

    val showRangeBar = remember(slot) { hasNumericRangeBar(slot) }
    val barBounds = resolveNumericBarBounds(slot, reading, setpointReading)
    val heroFontSize = when {
        isLongState -> if (denseRow) 18.sp else 24.sp
        denseRow && slot.hasSetpoint -> 28.sp
        denseRow && showRangeBar -> 32.sp
        denseRow -> 38.sp
        narrowSurface && slot.hasSetpoint -> 40.sp
        narrowSurface && showRangeBar -> 44.sp
        narrowSurface -> 48.sp
        compact && slot.hasSetpoint -> 46.sp
        compact && showRangeBar -> 52.sp
        compact -> 58.sp
        slot.hasSetpoint -> 58.sp
        showRangeBar -> 62.sp
        else -> 68.sp
    }
    val unitFontSize = when {
        denseRow -> 14.sp
        narrowSurface -> 18.sp
        compact -> 20.sp
        else -> 22.sp
    }
    val hintFontSize = if (denseRow) 12.sp else if (narrowSurface) 14.sp else 15.sp
    val valueColor = when {
        isAlarmed -> VagcanColors.Error
        reading != null -> VagcanColors.TextPrimary
        else -> VagcanColors.TextSecondary
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = if (isAlarmed) BorderStroke(2.dp, borderColor) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (compact) 14.dp else 20.dp,
                    vertical = when {
                        denseRow -> 5.dp
                        compact -> 10.dp
                        else -> 14.dp
                    },
                ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = slot.label,
                    style = when {
                        denseRow -> MaterialTheme.typography.labelSmall.copy(
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        compact -> MaterialTheme.typography.labelLarge
                        else -> MaterialTheme.typography.titleSmall
                    },
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
                if (isAlarmed) {
                    Text(
                        text = if (highlight is AlarmHighlight.Blinking) "ALARM" else "HOLD",
                        style = VagcanType.monoBody.copy(
                            fontSize = hintFontSize,
                            lineHeight = (hintFontSize.value + 4f).sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = VagcanColors.Error,
                        maxLines = 1,
                    )
                } else if (boundHint != null) {
                    Text(
                        text = boundHint,
                        style = VagcanType.monoBody.copy(
                            fontSize = hintFontSize,
                            lineHeight = (hintFontSize.value + 4f).sp,
                        ),
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = valueText,
                        style = VagcanType.telemetryHero.copy(
                            fontSize = heroFontSize,
                            lineHeight = (heroFontSize.value + 4f).sp,
                        ),
                        color = valueColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (unitLabel.isNotBlank() && reading?.stateLabel == null) {
                        Text(
                            text = unitLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = unitFontSize),
                            color = VagcanColors.TextSecondary,
                            modifier = Modifier.padding(bottom = if (compact) 5.dp else 8.dp),
                            maxLines = 1,
                        )
                    }
                }

                if (slot.hasSetpoint) {
                    Spacer(modifier = Modifier.height(if (denseRow) 1.dp else if (compact) 3.dp else 6.dp))
                    SetpointDriftSubline(
                        slot = slot,
                        reading = reading,
                        setpointReading = setpointReading,
                        isAlarmed = isAlarmed,
                        compact = compact,
                        narrowSurface = narrowSurface || denseRow,
                    )
                }
            }

            if (barBounds != null) {
                TelemetryRangeBar(
                    actual = reading?.numericValue,
                    setpoint = setpointReading?.numericValue,
                    minBound = barBounds.first,
                    maxBound = barBounds.second,
                    cadenceHz = slot.cadenceHz,
                    isAlarmed = isAlarmed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (compact) 2.dp else 4.dp),
                )
            }
        }
    }
}

@Composable
private fun CarGaugeTile(
    slot: ChannelSlot,
    reading: LiveReading?,
    setpointReading: LiveReading?,
    highlight: AlarmHighlight?,
    compact: Boolean,
    denseRow: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val (cardColor, borderColor, isAlarmed) = rememberAlarmVisualColors(highlight)
    val valueText = formatCarSlotValue(slot, reading)
    val unitLabel = reading?.unitText?.takeIf { it.isNotBlank() } ?: slot.unitText
    val numeric = reading?.numericValue
    val setpointNumeric = setpointReading?.numericValue?.takeIf { it.isFinite() }
    val (minBound, maxBound) = resolveCarRange(slot, reading, setpointReading)

    val targetFraction = if (numeric != null && numeric.isFinite() && maxBound > minBound) {
        ((numeric - minBound) / (maxBound - minBound)).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val targetSpecFraction = if (setpointNumeric != null && maxBound > minBound) {
        ((setpointNumeric - minBound) / (maxBound - minBound)).toFloat().coerceIn(0f, 1f)
    } else {
        null
    }

    val durationMs = (1_000 / slot.cadenceHz.coerceAtLeast(1)).coerceIn(50, 350)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = durationMs, easing = LinearOutSlowInEasing),
        label = "gauge_sweep_fraction",
    )
    val animatedSpecFraction by animateFloatAsState(
        targetValue = targetSpecFraction ?: 0f,
        animationSpec = tween(durationMillis = durationMs, easing = LinearOutSlowInEasing),
        label = "gauge_spec_fraction",
    )

    val sweepColor = when {
        isAlarmed -> VagcanColors.Error
        setpointNumeric == null && animatedFraction >= 0.90f -> VagcanColors.Warning
        else -> VagcanColors.Accent
    }
    val gaugeDriftColor = if (numeric != null && numeric.isFinite() && setpointNumeric != null) {
        driftSegmentColor(delta = numeric - setpointNumeric, target = setpointNumeric, isAlarmed = isAlarmed)
    } else {
        sweepColor
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = if (isAlarmed) BorderStroke(2.dp, borderColor) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = slot.label,
                    style = if (compact) {
                        MaterialTheme.typography.labelMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                )
                if (isAlarmed) {
                    Text(
                        text = if (highlight is AlarmHighlight.Blinking) "ALARM" else "HOLD",
                        style = VagcanType.monoBody.copy(
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = VagcanColors.Error,
                        maxLines = 1,
                    )
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val diameter = minOf(maxWidth, maxHeight).coerceAtLeast(32.dp)
                val gaugeFontSize = when {
                    diameter < 56.dp -> 14.sp
                    diameter < 86.dp -> 18.sp
                    compact -> 22.sp
                    diameter < 130.dp -> 26.sp
                    else -> 30.sp
                }

                Box(
                    modifier = Modifier.size(diameter),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokePx = (size.minDimension * 0.085f).coerceIn(6.dp.toPx(), 12.dp.toPx())
                        val inset = strokePx / 2f + 4.dp.toPx()
                        val arcSize = Size(
                            (size.width - inset * 2f).coerceAtLeast(1f),
                            (size.height - inset * 2f).coerceAtLeast(1f),
                        )
                        val topLeft = Offset(inset, inset)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = (arcSize.minDimension / 2f).coerceAtLeast(1f)

                        // Subtle radial tick marks around the 240° Virtual Cockpit arc
                        val tickCount = 8
                        for (i in 0..tickCount) {
                            val angleDeg = 150.0 + (240.0 * i / tickCount)
                            val rad = Math.toRadians(angleDeg)
                            val isMajor = i % 2 == 0
                            val outerR = radius - strokePx * 0.72f
                            val innerR = outerR - (if (isMajor) 5.dp.toPx() else 3.dp.toPx())
                            if (innerR > 0f) {
                                drawLine(
                                    color = if (isMajor) {
                                        VagcanColors.TextMuted.copy(alpha = 0.55f)
                                    } else {
                                        VagcanColors.Outline
                                    },
                                    start = Offset(
                                        x = center.x + (cos(rad) * innerR).toFloat(),
                                        y = center.y + (sin(rad) * innerR).toFloat(),
                                    ),
                                    end = Offset(
                                        x = center.x + (cos(rad) * outerR).toFloat(),
                                        y = center.y + (sin(rad) * outerR).toFloat(),
                                    ),
                                    strokeWidth = (if (isMajor) 1.5.dp else 1.dp).toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }

                        // Background 240° track
                        drawArc(
                            color = VagcanColors.SurfaceSecondary,
                            startAngle = 150f,
                            sweepAngle = 240f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )

                        // Active 60 fps interpolated sweep arc (+ colored drift zone & SPEC tick when paired)
                        if (numeric != null && numeric.isFinite()) {
                            if (targetSpecFraction != null) {
                                val lo = minOf(animatedFraction, animatedSpecFraction)
                                val hi = maxOf(animatedFraction, animatedSpecFraction)
                                if (lo > 0.002f) {
                                    drawArc(
                                        color = if (isAlarmed) VagcanColors.Error else VagcanColors.Accent,
                                        startAngle = 150f,
                                        sweepAngle = 240f * lo,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                    )
                                }
                                if (hi - lo > 0.004f) {
                                    drawArc(
                                        color = gaugeDriftColor,
                                        startAngle = 150f + 240f * lo,
                                        sweepAngle = 240f * (hi - lo),
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(
                                            width = strokePx,
                                            cap = if (lo <= 0.002f) StrokeCap.Round else StrokeCap.Butt,
                                        ),
                                    )
                                }
                                // Radial SPEC tick mark crossing the arc
                                val specRad = Math.toRadians((150f + 240f * animatedSpecFraction).toDouble())
                                val tickInner = (radius - strokePx * 0.78f).coerceAtLeast(1f)
                                val tickOuter = radius + strokePx * 0.78f
                                drawLine(
                                    color = if (isAlarmed) VagcanColors.Error else VagcanColors.TextPrimary,
                                    start = Offset(
                                        x = center.x + (cos(specRad) * tickInner).toFloat(),
                                        y = center.y + (sin(specRad) * tickInner).toFloat(),
                                    ),
                                    end = Offset(
                                        x = center.x + (cos(specRad) * tickOuter).toFloat(),
                                        y = center.y + (sin(specRad) * tickOuter).toFloat(),
                                    ),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            } else if (animatedFraction > 0.002f) {
                                val sweep = 240f * animatedFraction
                                drawArc(
                                    color = sweepColor,
                                    startAngle = 150f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                )

                                val tipRad = Math.toRadians((150f + sweep).toDouble())
                                drawCircle(
                                    color = VagcanColors.TextPrimary,
                                    radius = (strokePx * 0.32f).coerceAtLeast(2.dp.toPx()),
                                    center = Offset(
                                        x = center.x + (cos(tipRad) * radius).toFloat(),
                                        y = center.y + (sin(tipRad) * radius).toFloat(),
                                    ),
                                )
                            }
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = valueText,
                            style = VagcanType.telemetryGauge.copy(
                                fontSize = gaugeFontSize,
                                lineHeight = (gaugeFontSize.value + 4f).sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = when {
                                isAlarmed -> VagcanColors.Error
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
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hasExplicitRange = (slot.chartMin != null && slot.chartMax != null) ||
                    (slot.alarmMinAt != null && slot.alarmMaxAt != null)
                if (slot.hasSetpoint) {
                    val targetText = formatCarSlotValue(slot, setpointReading)
                    val drift = computeDriftDelta(reading, setpointReading)
                    Text(
                        text = "SPEC $targetText",
                        style = VagcanType.monoBody.copy(fontSize = 14.sp, lineHeight = 18.sp),
                        color = if (setpointReading != null) VagcanColors.TextSecondary else VagcanColors.TextMuted,
                        maxLines = 1,
                    )
                    Text(
                        text = formatSignedDrift(drift, slot.decimals),
                        style = VagcanType.monoBody.copy(fontSize = 14.sp, lineHeight = 18.sp),
                        color = driftToneColor(drift, setpointReading?.numericValue, isAlarmed),
                        maxLines = 1,
                    )
                } else if (!denseRow && hasExplicitRange) {
                    Text(
                        text = formatCarBound(minBound),
                        style = VagcanType.monoBody.copy(fontSize = 14.sp, lineHeight = 18.sp),
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                    )
                    Text(
                        text = formatCarBound(maxBound),
                        style = VagcanType.monoBody.copy(fontSize = 14.sp, lineHeight = 18.sp),
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CarChartTile(
    slot: ChannelSlot,
    reading: LiveReading?,
    setpointReading: LiveReading?,
    highlight: AlarmHighlight?,
    isConnected: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val (cardColor, borderColor, isAlarmed) = rememberAlarmVisualColors(highlight)
    val valueText = formatCarSlotValue(slot, reading)
    val unitLabel = reading?.unitText?.takeIf { it.isNotBlank() } ?: slot.unitText
    val history = reading?.history.orEmpty()
    val setpointHistory = setpointReading?.history.orEmpty()
    val lineColor = if (isAlarmed) VagcanColors.Error else VagcanColors.Accent
    val (chartMin, chartMax) = resolveCarChartRange(slot, history + setpointHistory)
    val span = (chartMax - chartMin).takeIf { it > 1e-9 } ?: 1.0

    val latestNorm = history.lastOrNull()?.let { sample ->
        ((sample - chartMin) / span).toFloat().coerceIn(0f, 1f)
    } ?: 0f
    val durationMs = (1_000 / slot.cadenceHz.coerceAtLeast(1)).coerceIn(50, 350)
    val animatedLatestNorm by animateFloatAsState(
        targetValue = latestNorm,
        animationSpec = tween(durationMillis = durationMs, easing = LinearOutSlowInEasing),
        label = "chart_head_norm",
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = if (isAlarmed) BorderStroke(2.dp, borderColor) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 8.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                ) {
                    if (isAlarmed) {
                        Text(
                            text = if (highlight is AlarmHighlight.Blinking) "ALARM" else "HOLD",
                            style = VagcanType.monoBody.copy(
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = VagcanColors.Error,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = slot.label,
                        style = if (compact) {
                            MaterialTheme.typography.titleSmall
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = valueText,
                        style = if (compact) {
                            VagcanType.telemetryMedium
                        } else {
                            VagcanType.telemetryHero
                        },
                        color = when {
                            isAlarmed -> VagcanColors.Error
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
                            modifier = Modifier.padding(bottom = if (compact) 2.dp else 4.dp),
                            maxLines = 1,
                        )
                    }
                    if (slot.hasSetpoint) {
                        val spText = formatCarSlotValue(slot, setpointReading)
                        val drift = computeDriftDelta(reading, setpointReading)
                        val driftText = formatSignedDrift(drift, slot.decimals)
                        Text(
                            text = "SPEC $spText",
                            style = VagcanType.monoBody.copy(fontSize = 15.sp, lineHeight = 19.sp),
                            color = if (setpointReading != null) VagcanColors.TextSecondary else VagcanColors.TextMuted,
                            modifier = Modifier.padding(start = 8.dp, bottom = if (compact) 2.dp else 4.dp),
                            maxLines = 1,
                        )
                        Text(
                            text = driftText,
                            style = VagcanType.monoBody.copy(fontSize = 15.sp, lineHeight = 19.sp),
                            color = driftToneColor(drift, setpointReading?.numericValue, isAlarmed),
                            modifier = Modifier.padding(start = 4.dp, bottom = if (compact) 2.dp else 4.dp),
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (compact) 6.dp else 8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(VagcanColors.Canvas),
                contentAlignment = Alignment.Center,
            ) {
                if (history.size >= 2) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        val w = size.width
                        val h = size.height

                        // Three subtle horizontal reference hairlines
                        for (step in listOf(0f, 0.5f, 1f)) {
                            val y = h * step
                            drawLine(
                                color = VagcanColors.OutlineSubtle,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        // Dashed alarm threshold lines when configured inside Y range
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        listOfNotNull(slot.alarmMaxAt, slot.alarmMinAt).forEach { bound ->
                            if (bound in chartMin..chartMax) {
                                val norm = ((bound - chartMin) / span).toFloat().coerceIn(0f, 1f)
                                val y = h * (1f - norm)
                                drawLine(
                                    color = VagcanColors.Error.copy(alpha = 0.65f),
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1.25.dp.toPx(),
                                    pathEffect = dash,
                                )
                            }
                        }

                        // Dashed setpoint / target curve when paired setpoint history is present
                        if (setpointHistory.size >= 2) {
                            val spPath = Path()
                            val spMaxIdx = (setpointHistory.size - 1).coerceAtLeast(1)
                            setpointHistory.forEachIndexed { idx, sample ->
                                val x = w * (idx.toFloat() / spMaxIdx.toFloat())
                                val norm = ((sample - chartMin) / span).toFloat().coerceIn(0f, 1f)
                                val y = h * (1f - norm)
                                if (idx == 0) spPath.moveTo(x, y) else spPath.lineTo(x, y)
                            }
                            drawPath(
                                path = spPath,
                                color = VagcanColors.Warning.copy(alpha = 0.8f),
                                style = Stroke(
                                    width = 1.75.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                                ),
                            )
                        }

                        val linePath = Path()
                        val fillPath = Path()
                        val maxIdx = (history.size - 1).coerceAtLeast(1)
                        var headPoint = Offset.Zero

                        history.forEachIndexed { idx, sample ->
                            val x = w * (idx.toFloat() / maxIdx.toFloat())
                            val norm = if (idx == history.lastIndex) {
                                animatedLatestNorm
                            } else {
                                ((sample - chartMin) / span).toFloat().coerceIn(0f, 1f)
                            }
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
                            headPoint = pt
                        }
                        fillPath.lineTo(headPoint.x, h)
                        fillPath.close()

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    lineColor.copy(alpha = 0.22f),
                                    lineColor.copy(alpha = 0.0f),
                                ),
                            ),
                        )
                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(
                                width = 2.25.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                        drawCircle(
                            color = lineColor,
                            radius = 4.dp.toPx(),
                            center = headPoint,
                        )
                        drawCircle(
                            color = VagcanColors.TextPrimary,
                            radius = 1.75.dp.toPx(),
                            center = headPoint,
                        )
                    }
                } else {
                    Text(
                        text = if (isConnected) "Waiting for samples\u2026" else "Disconnected",
                        style = MaterialTheme.typography.bodySmall,
                        color = VagcanColors.TextSecondary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (compact) 4.dp else 6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val rangeText = when {
                    history.isNotEmpty() -> {
                        "min ${formatCarBound(history.min())} \u00b7 max ${formatCarBound(history.max())}"
                    }

                    slot.chartMin != null && slot.chartMax != null -> {
                        "range ${formatCarBound(slot.chartMin)}..${formatCarBound(slot.chartMax)}"
                    }

                    else -> "--"
                }
                Text(
                    text = rangeText,
                    style = VagcanType.monoBody.copy(fontSize = 14.sp, lineHeight = 18.sp),
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                )
                Text(
                    text = "${history.size} pts \u00b7 ${slot.cadenceHz} Hz",
                    style = VagcanType.monoBody.copy(fontSize = 14.sp, lineHeight = 18.sp),
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun resolveColumns(
    slots: List<ChannelSlot>,
    compactLayout: Boolean,
    wideEnoughForFour: Boolean,
): Int {
    val nonChartCount = slots.count { it.widgetStyle != WidgetStyle.CHART }
    if (nonChartCount <= 1) return 1
    if (compactLayout) return 2
    return when {
        nonChartCount <= 4 -> 2
        nonChartCount <= 6 -> 3
        wideEnoughForFour -> 4
        else -> 3
    }
}

private fun buildCarGridRows(
    slots: List<ChannelSlot>,
    columns: Int,
): List<CarGridRow> {
    val rows = ArrayList<CarGridRow>()
    val bucket = ArrayList<ChannelSlot>(columns)
    for (slot in slots) {
        if (slot.widgetStyle == WidgetStyle.CHART) {
            if (bucket.isNotEmpty()) {
                rows.add(CarGridRow.TileRow(bucket.toList(), columns))
                bucket.clear()
            }
            rows.add(CarGridRow.FullChart(slot))
        } else {
            bucket.add(slot)
            if (bucket.size >= columns) {
                rows.add(CarGridRow.TileRow(bucket.toList(), columns))
                bucket.clear()
            }
        }
    }
    if (bucket.isNotEmpty()) {
        rows.add(CarGridRow.TileRow(bucket.toList(), columns))
    }
    return rows
}

private fun ChannelSlot.toReadingKey(): ReadingKey = ReadingKey(
    requestId = requestId,
    did = did,
    bitOffset = bitOffset,
)

private fun ChannelSlot.toSetpointReadingKey(): ReadingKey? {
    val req = setpointRequestId ?: return null
    val d = setpointDid ?: return null
    val off = setpointBitOffset ?: return null
    return ReadingKey(requestId = req, did = d, bitOffset = off)
}

private fun formatCarSlotValue(slot: ChannelSlot, reading: LiveReading?): String {
    if (reading == null) return "--"
    val numeric = reading.numericValue
    if (numeric != null && numeric.isFinite()) {
        val decimals = slot.decimals.coerceIn(0, 4)
        return String.format(Locale.US, "%.${decimals}f", numeric)
    }
    return reading.valueText.ifBlank { "--" }
}

private fun buildBoundHint(slot: ChannelSlot): String? {
    val parts = ArrayList<String>(2)
    slot.alarmMinAt?.takeIf { it.isFinite() }?.let { parts.add("min ${formatCarBound(it)}") }
    slot.alarmMaxAt?.takeIf { it.isFinite() }?.let { parts.add("max ${formatCarBound(it)}") }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" \u00b7 ")
}

private fun hasNumericRangeBar(slot: ChannelSlot): Boolean {
    val maxBound = slot.chartMax?.takeIf { it.isFinite() }
        ?: slot.alarmMaxAt?.takeIf { it.isFinite() && it > 0.0 }
    return maxBound != null || slot.hasSetpoint
}

private fun resolveNumericBarBounds(
    slot: ChannelSlot,
    reading: LiveReading?,
    setpointReading: LiveReading?,
): Pair<Double, Double>? {
    val explicitMax = slot.chartMax?.takeIf { it.isFinite() }
        ?: slot.alarmMaxAt?.takeIf { it.isFinite() && it > 0.0 }
    if (explicitMax != null) {
        val explicitMin = slot.chartMin?.takeIf { it.isFinite() && it < explicitMax }
            ?: slot.alarmMinAt?.takeIf { it.isFinite() && it < explicitMax }
            ?: 0.0
        if (explicitMax > explicitMin) {
            return explicitMin to explicitMax
        }
    }
    if (!slot.hasSetpoint) return null

    var observedPeak = 0.0
    fun consider(value: Double?) {
        if (value != null && value.isFinite() && value > observedPeak) {
            observedPeak = value
        }
    }
    consider(reading?.numericValue)
    consider(setpointReading?.numericValue)
    reading?.history?.forEach(::consider)
    setpointReading?.history?.forEach(::consider)
    val ceiling = if (observedPeak > 0.0) niceRangeCeiling(observedPeak) else 1.0
    return 0.0 to ceiling
}

private fun niceRangeCeiling(peak: Double): Double {
    val padded = peak * 1.15
    val step = when {
        padded < 5.0 -> 0.5
        padded < 20.0 -> 1.0
        padded < 200.0 -> 10.0
        else -> 100.0
    }
    return kotlin.math.ceil(padded / step) * step
}

@Composable
private fun TelemetryRangeBar(
    actual: Double?,
    setpoint: Double?,
    minBound: Double,
    maxBound: Double,
    cadenceHz: Int,
    isAlarmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val span = (maxBound - minBound).takeIf { it > 1e-9 } ?: 1.0
    val actualValid = actual != null && actual.isFinite()
    val specValid = setpoint != null && setpoint.isFinite()
    val targetActualFrac = if (actualValid) ((actual!! - minBound) / span).toFloat().coerceIn(0f, 1f) else 0f
    val targetSpecFrac = if (specValid) ((setpoint!! - minBound) / span).toFloat().coerceIn(0f, 1f) else 0f

    val durationMs = (1_000 / cadenceHz.coerceAtLeast(1)).coerceIn(50, 350)
    val animActual by animateFloatAsState(
        targetValue = targetActualFrac,
        animationSpec = tween(durationMillis = durationMs, easing = LinearOutSlowInEasing),
        label = "range_bar_actual",
    )
    val animSpec by animateFloatAsState(
        targetValue = targetSpecFrac,
        animationSpec = tween(durationMillis = durationMs, easing = LinearOutSlowInEasing),
        label = "range_bar_spec",
    )

    val driftColor = if (actualValid && specValid) {
        driftSegmentColor(delta = actual!! - setpoint!!, target = setpoint, isAlarmed = isAlarmed)
    } else {
        VagcanColors.Accent
    }
    val nominalColor = when {
        isAlarmed -> VagcanColors.Error
        !specValid && animActual >= 0.90f -> VagcanColors.Warning
        else -> VagcanColors.Accent
    }

    Canvas(
        modifier = modifier.height(12.dp),
    ) {
        val barStroke = 4.dp.toPx()
        val pad = barStroke / 2f
        val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
        val centerY = size.height / 2f

        // Full-width neutral track
        drawLine(
            color = VagcanColors.SurfaceSecondary,
            start = Offset(pad, centerY),
            end = Offset(pad + usableW, centerY),
            strokeWidth = barStroke,
            cap = StrokeCap.Round,
        )

        if (actualValid) {
            if (specValid) {
                val lo = minOf(animActual, animSpec)
                val hi = maxOf(animActual, animSpec)
                val loX = pad + usableW * lo
                val hiX = pad + usableW * hi

                // Nominal agreement portion [0 .. min(actual, SPEC)]
                if (lo > 0.002f) {
                    drawLine(
                        color = if (isAlarmed) VagcanColors.Error else VagcanColors.Accent,
                        start = Offset(pad, centerY),
                        end = Offset(loX, centerY),
                        strokeWidth = barStroke,
                        cap = StrokeCap.Round,
                    )
                }

                // Colored drift zone between actual and SPEC (both under-target and overshoot)
                if (hi - lo > 0.004f) {
                    drawLine(
                        color = driftColor,
                        start = Offset(loX, centerY),
                        end = Offset(hiX, centerY),
                        strokeWidth = barStroke,
                        cap = if (lo <= 0.002f) StrokeCap.Round else StrokeCap.Butt,
                    )
                }

                // Crisp vertical SPEC tick mark
                val specX = pad + usableW * animSpec
                val tickInset = 1.dp.toPx()
                drawLine(
                    color = if (isAlarmed) VagcanColors.Error else VagcanColors.TextPrimary,
                    start = Offset(specX, tickInset),
                    end = Offset(specX, size.height - tickInset),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else if (animActual > 0.002f) {
                drawLine(
                    color = nominalColor,
                    start = Offset(pad, centerY),
                    end = Offset(pad + usableW * animActual, centerY),
                    strokeWidth = barStroke,
                    cap = StrokeCap.Round,
                )
            }
        } else if (specValid) {
            // Actual unanswered yet, but SPEC is known — draw just the target tick
            val specX = pad + usableW * animSpec
            val tickInset = 1.dp.toPx()
            drawLine(
                color = VagcanColors.TextSecondary,
                start = Offset(specX, tickInset),
                end = Offset(specX, size.height - tickInset),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

private fun resolveCarRange(
    slot: ChannelSlot,
    reading: LiveReading?,
    setpointReading: LiveReading? = null,
): Pair<Double, Double> {
    if (slot.chartMin != null && slot.chartMax != null && slot.chartMax > slot.chartMin) {
        return slot.chartMin to slot.chartMax
    }
    if (slot.alarmMinAt != null && slot.alarmMaxAt != null && slot.alarmMaxAt > slot.alarmMinAt) {
        return slot.alarmMinAt to slot.alarmMaxAt
    }
    val history = reading?.history.orEmpty() + setpointReading?.history.orEmpty()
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

private fun resolveCarChartRange(slot: ChannelSlot, history: List<Double>): Pair<Double, Double> {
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

private fun formatCarBound(value: Double): String {
    if (!value.isFinite()) return "--"
    val rounded = kotlin.math.round(value)
    return if (abs(value - rounded) < 1e-6) {
        rounded.toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

@Composable
private fun SetpointDriftSubline(
    slot: ChannelSlot,
    reading: LiveReading?,
    setpointReading: LiveReading?,
    isAlarmed: Boolean,
    compact: Boolean,
    narrowSurface: Boolean,
) {
    val targetText = formatCarSlotValue(slot, setpointReading)
    val drift = computeDriftDelta(reading, setpointReading)
    val driftText = formatSignedDrift(drift, slot.decimals)
    val driftColor = driftToneColor(drift, setpointReading?.numericValue, isAlarmed)
    val labelStyle = if (narrowSurface) {
        MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 15.sp)
    } else if (compact) {
        MaterialTheme.typography.labelSmall
    } else {
        MaterialTheme.typography.labelMedium
    }
    val numSize = when {
        narrowSurface -> 14.sp
        compact -> 18.sp
        else -> 22.sp
    }
    val numStyle = VagcanType.monoTitle.copy(
        fontSize = numSize,
        lineHeight = (numSize.value + 3f).sp,
        fontWeight = FontWeight.SemiBold,
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (narrowSurface) 8.dp else 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = "SPEC",
                style = labelStyle,
                color = VagcanColors.TextSecondary,
                maxLines = 1,
            )
            Text(
                text = targetText,
                style = numStyle,
                color = if (setpointReading != null) VagcanColors.TextPrimary else VagcanColors.TextSecondary,
                maxLines = 1,
            )
        }
        Text(
            text = "\u00b7",
            style = numStyle,
            color = VagcanColors.Outline,
            maxLines = 1,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (!narrowSurface) {
                Text(
                    text = "DRIFT",
                    style = labelStyle,
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                )
            }
            Text(
                text = driftText,
                style = numStyle,
                color = driftColor,
                maxLines = 1,
            )
        }
    }
}

private fun computeDriftDelta(reading: LiveReading?, setpointReading: LiveReading?): Double? {
    val actual = reading?.numericValue ?: return null
    val target = setpointReading?.numericValue ?: return null
    if (!actual.isFinite() || !target.isFinite()) return null
    return actual - target
}

internal fun formatSignedDrift(delta: Double?, decimals: Int): String {
    if (delta == null || !delta.isFinite()) return "--"
    val d = decimals.coerceIn(0, 4)
    val zeroThreshold = 0.5 * 10.0.pow(-d.toDouble())
    val safeDelta = if (abs(delta) < zeroThreshold) 0.0 else delta
    val sign = if (safeDelta < 0.0) "-" else "+"
    return "$sign%.${d}f".format(Locale.US, abs(safeDelta))
}

private fun isNoticeableDrift(delta: Double, target: Double): Boolean =
    abs(delta) >= maxOf(abs(target) * 0.08, 0.05)

private fun driftToneColor(delta: Double?, target: Double?, isAlarmed: Boolean): Color = when {
    isAlarmed -> VagcanColors.Error
    delta == null -> VagcanColors.TextMuted
    isNoticeableDrift(delta, target ?: 0.0) -> VagcanColors.Warning
    else -> VagcanColors.TextPrimary
}

private fun driftSegmentColor(delta: Double, target: Double, isAlarmed: Boolean): Color = when {
    isAlarmed -> VagcanColors.Error
    isNoticeableDrift(delta, target) -> VagcanColors.Warning
    else -> VagcanColors.Ok
}
