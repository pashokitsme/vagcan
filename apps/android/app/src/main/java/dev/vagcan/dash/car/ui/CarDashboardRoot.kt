package dev.vagcan.dash.car.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.LiveReading
import dev.vagcan.dash.car.CarDashboardMode
import dev.vagcan.dash.car.CarDashboardState
import dev.vagcan.dash.car.SurfaceViewport
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

/**
 * Top-level VAG Virtual Cockpit Operate root composable rendered on Android Auto's
 * `VirtualDisplay` surface.
 *
 * Paints `#0B0F14` edge-to-edge, respects `stableArea`/`visibleArea` safe insets so the
 * `NavigationTemplate` `ActionStrip` overlay never clips content, renders the compact Operate
 * header bar and optional pulsing alarm banner, and routes between Telemetry, `0–100` Stopwatch,
 * and Strictly Read-Only Faults.
 */
@Composable
fun CarDashboardRoot(
    state: CarDashboardState,
    viewport: SurfaceViewport,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val insets = viewport.liveInsetsPx()
    val isCompact = viewport.isCompact()
    val outerMargin = if (isCompact) 10.dp else 16.dp

    val leftPad by animateDpAsState(
        targetValue = with(density) { insets.left.toDp() } + outerMargin,
        animationSpec = tween(durationMillis = 200),
        label = "inset_left",
    )
    // NavigationTemplate's ActionStrip floats over the top-right (`y ≈ 10..76 dp`) in fullscreen
    // and auto-hides while driving. Sizing the header bar to match the ActionStrip height (while
    // keeping all header info left-aligned) ensures:
    //  - 0 px overlap with cards or voltage when the strip appears,
    //  - 0 px layout jump when the strip auto-hides,
    //  - compact 38 dp header in Coolwalk split-screen where no ActionStrip is shown.
    val topPad = if (isCompact) 10.dp else 14.dp
    val stableTopPx = viewport.stableArea?.top ?: viewport.visibleArea?.top ?: 0
    val stableTopDp = with(density) { stableTopPx.toDp() }
    val headerHeight = if (isCompact) {
        (stableTopDp - topPad).coerceIn(38.dp, 68.dp)
    } else {
        (stableTopDp - topPad).coerceIn(46.dp, 76.dp)
    }
    val rightPad by animateDpAsState(
        targetValue = with(density) { insets.right.toDp() } + outerMargin,
        animationSpec = tween(durationMillis = 200),
        label = "inset_right",
    )
    val bottomPad by animateDpAsState(
        targetValue = with(density) { insets.bottom.toDp() } + (if (isCompact) 10.dp else 14.dp),
        animationSpec = tween(durationMillis = 200),
        label = "inset_bottom",
    )

    val isConnected = state.connectionState == BleConnectionState.CONNECTED

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(VagcanColors.Canvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = leftPad,
                    top = topPad,
                    end = rightPad,
                    bottom = bottomPad,
                ),
        ) {
            CarTopHeaderBar(
                state = state,
                isCompact = isCompact,
                barHeight = headerHeight,
            )

            Spacer(modifier = Modifier.height(if (isCompact) 8.dp else 10.dp))
            HorizontalDivider(color = VagcanColors.OutlineSubtle)
            Spacer(modifier = Modifier.height(if (isCompact) 8.dp else 12.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (!state.hasProfile) {
                    CarEmptyStatePanel(
                        title = "No vehicle profile loaded",
                        body = "Import a .vagprofile in the vagcan phone app to display live telemetry, 0\u2013100 timing, and ECU fault diagnostics.",
                        isCompact = isCompact,
                    )
                } else {
                    when (state.mode) {
                        CarDashboardMode.TELEMETRY -> CarTelemetryGrid(
                            page = state.displayedPage,
                            readings = state.readings,
                            channelHighlights = state.channelHighlights,
                            isConnected = isConnected,
                            isCompact = isCompact,
                        )

                        CarDashboardMode.STOPWATCH -> CarStopwatchView(
                            snapshot = state.stopwatch,
                            isConnected = isConnected,
                            isCompact = isCompact,
                        )

                        CarDashboardMode.FAULTS -> CarFaultsView(
                            faultScan = state.faultScan,
                            connectionState = state.connectionState,
                            faultPageIndex = state.faultPageIndex,
                            faultPageCount = state.faultPageCount,
                            isCompact = isCompact,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CarTopHeaderBar(
    state: CarDashboardState,
    isCompact: Boolean,
    barHeight: androidx.compose.ui.unit.Dp,
) {
    val titleText = when (state.mode) {
        CarDashboardMode.TELEMETRY -> state.displayedPage?.title ?: "Dashboard"
        CarDashboardMode.STOPWATCH -> "0\u2013100 Stopwatch"
        CarDashboardMode.FAULTS -> "ECU Faults"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        // Left-aligned header cluster: stays completely clear of Android Auto's floating
        // top-right ActionStrip so nothing is ever obscured or shifts on auto-hide.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 10.dp else 14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = titleText,
                style = if (isCompact) {
                    MaterialTheme.typography.titleLarge.copy(
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                } else {
                    MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                color = VagcanColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )

            if (state.mode == CarDashboardMode.TELEMETRY && state.pages.size > 1) {
                PageIndicatorCluster(
                    activeIndex = state.activePageIndex,
                    pageCount = state.pages.size,
                    isCompact = isCompact,
                )
            }

            if (state.mode == CarDashboardMode.TELEMETRY &&
                state.hasProfile &&
                state.displayedPage?.showVoltsStrip == true
            ) {
                VoltsPill(reading = state.voltsReading, isCompact = isCompact)
            }

            if (state.mode == CarDashboardMode.TELEMETRY && state.faultScan.results.isNotEmpty()) {
                val totalFaults = state.faultScan.results.sumOf { it.faults.size }
                if (totalFaults > 0) {
                    val hasActiveFault = state.faultScan.results.any { unit ->
                        unit.faults.any { it.isActive }
                    }
                    FaultCountPill(
                        count = totalFaults,
                        hasActive = hasActiveFault,
                        isCompact = isCompact,
                    )
                }
            }

            if (state.mode == CarDashboardMode.FAULTS) {
                val faultSummary = buildFaultHeaderSummary(state)
                if (faultSummary != null) {
                    Text(
                        text = faultSummary,
                        style = VagcanType.monoSmall,
                        color = VagcanColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (state.isPreviewMode) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = VagcanColors.WarningContainer,
                    border = BorderStroke(1.dp, VagcanColors.Warning.copy(alpha = 0.7f)),
                ) {
                    Text(
                        text = "PREVIEW",
                        style = VagcanType.monoSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = VagcanColors.Warning,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                }
            }

            if (state.connectionState != BleConnectionState.CONNECTED) {
                DisconnectedStatusPill(connectionState = state.connectionState)
            }
        }
    }
}

@Composable
private fun PageIndicatorCluster(
    activeIndex: Int,
    pageCount: Int,
    isCompact: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!isCompact && pageCount <= 8) {
            for (i in 0 until pageCount) {
                val isCurrent = i == activeIndex
                Box(
                    modifier = Modifier
                        .width(if (isCurrent) 16.dp else 6.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (isCurrent) VagcanColors.Accent else VagcanColors.Outline),
                )
            }
            Spacer(modifier = Modifier.width(3.dp))
        }
        Text(
            text = "${activeIndex + 1}/$pageCount",
            style = VagcanType.monoBody.copy(
                fontSize = if (isCompact) 15.sp else 18.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = VagcanColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun VoltsPill(
    reading: LiveReading?,
    isCompact: Boolean,
) {
    val text = formatVoltsText(reading)
    val isLive = reading != null
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = VagcanColors.Surface,
        border = BorderStroke(1.dp, VagcanColors.Outline),
    ) {
        Text(
            text = text,
            style = VagcanType.monoBody.copy(
                fontSize = if (isCompact) 15.sp else 18.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = if (isLive) VagcanColors.TextPrimary else VagcanColors.TextSecondary,
            modifier = Modifier.padding(
                horizontal = if (isCompact) 8.dp else 11.dp,
                vertical = if (isCompact) 4.dp else 5.dp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun FaultCountPill(
    count: Int,
    hasActive: Boolean,
    isCompact: Boolean,
) {
    val accent = if (hasActive) VagcanColors.Error else VagcanColors.Warning
    val container = if (hasActive) VagcanColors.ErrorContainer else VagcanColors.WarningContainer
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (isCompact) 8.dp else 10.dp,
                vertical = if (isCompact) 4.dp else 5.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (isCompact) 7.dp else 8.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = "$count",
                style = VagcanType.monoBody.copy(
                    fontSize = if (isCompact) 15.sp else 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = accent,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DisconnectedStatusPill(
    connectionState: BleConnectionState,
) {
    val dotColor = carConnectionColor(connectionState)
    val label = carConnectionLabel(connectionState)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = VagcanType.monoSmall,
            color = VagcanColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CarEmptyStatePanel(
    title: String,
    body: String,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(if (isCompact) 0.92f else 0.72f),
            shape = RoundedCornerShape(12.dp),
            color = VagcanColors.Surface,
            border = BorderStroke(1.dp, VagcanColors.Outline),
        ) {
            Column(
                modifier = Modifier.padding(if (isCompact) 16.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = if (isCompact) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                    color = VagcanColors.TextPrimary,
                )
                Text(
                    text = body,
                    style = if (isCompact) {
                        MaterialTheme.typography.bodySmall
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    color = VagcanColors.TextSecondary,
                )
            }
        }
    }
}

private fun buildFaultHeaderSummary(state: CarDashboardState): String? {
    val scan = state.faultScan
    return when {
        scan.scanning -> scan.progressText ?: "Reading ECUs\u2026"
        scan.results.isNotEmpty() -> {
            val totalFaults = scan.results.sumOf { it.faults.size }
            val unitPart = "${scan.results.size} ECUs"
            val faultPart = if (totalFaults == 1) "1 fault" else "$totalFaults faults"
            if (state.faultPageCount > 1) {
                "$unitPart \u00b7 $faultPart \u00b7 ${state.faultPageIndex + 1}/${state.faultPageCount}"
            } else {
                "$unitPart \u00b7 $faultPart"
            }
        }
        else -> "Read-only"
    }
}

private fun formatVoltsText(reading: LiveReading?): String {
    if (reading == null) return "-- V"
    val numeric = reading.numericValue
    val unit = reading.unitText.takeIf { it.isNotBlank() } ?: "V"
    return if (numeric != null && numeric.isFinite()) {
        String.format(Locale.US, "%.1f %s", numeric, unit)
    } else {
        "${reading.valueText.ifBlank { "--" }} $unit"
    }
}

private fun carConnectionColor(state: BleConnectionState): Color = when (state) {
    BleConnectionState.CONNECTED -> VagcanColors.Ok
    BleConnectionState.SCANNING,
    BleConnectionState.CONNECTING,
    BleConnectionState.HANDSHAKING,
    BleConnectionState.RECONNECTING,
    -> VagcanColors.Warning

    BleConnectionState.PERMISSION_REQUIRED,
    BleConnectionState.ERROR,
    -> VagcanColors.Error

    BleConnectionState.DISCONNECTED -> VagcanColors.TextSecondary
}

private fun carConnectionLabel(state: BleConnectionState): String = when (state) {
    BleConnectionState.DISCONNECTED -> "Disconnected"
    BleConnectionState.SCANNING -> "Searching BLE\u2026"
    BleConnectionState.CONNECTING -> "Connecting\u2026"
    BleConnectionState.HANDSHAKING -> "Handshaking\u2026"
    BleConnectionState.CONNECTED -> "Connected"
    BleConnectionState.RECONNECTING -> "Reconnecting\u2026"
    BleConnectionState.PERMISSION_REQUIRED -> "Permission needed"
    BleConnectionState.ERROR -> "BLE error"
}
