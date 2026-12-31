package dev.vagcan.dash.car.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import dev.vagcan.dash.car.ActiveAlarmBanner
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
    val topPad by animateDpAsState(
        targetValue = with(density) { insets.top.toDp() } + (if (isCompact) 6.dp else 10.dp),
        animationSpec = tween(durationMillis = 200),
        label = "inset_top",
    )
    val rightPad by animateDpAsState(
        targetValue = with(density) { insets.right.toDp() } + outerMargin,
        animationSpec = tween(durationMillis = 200),
        label = "inset_right",
    )
    val bottomPad by animateDpAsState(
        targetValue = with(density) { insets.bottom.toDp() } + (if (isCompact) 8.dp else 12.dp),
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
            )

            Spacer(modifier = Modifier.height(if (isCompact) 4.dp else 6.dp))
            HorizontalDivider(color = VagcanColors.OutlineSubtle)

            val banner = if (state.mode == CarDashboardMode.TELEMETRY) {
                state.activeAlarmBanner
            } else {
                null
            }
            if (banner != null) {
                Spacer(modifier = Modifier.height(if (isCompact) 6.dp else 8.dp))
                CarAlarmBannerStrip(
                    banner = banner,
                    isCompact = isCompact,
                )
            }

            Spacer(modifier = Modifier.height(if (isCompact) 6.dp else 10.dp))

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
) {
    val barHeight = if (isCompact) 34.dp else 42.dp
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
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: Active view / page title + page indicator
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 12.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
        ) {
            Text(
                text = titleText,
                style = if (isCompact) {
                    MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
                } else {
                    MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                },
                color = VagcanColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (state.mode == CarDashboardMode.TELEMETRY && state.pages.size > 1) {
                PageIndicatorCluster(
                    activeIndex = state.activePageIndex,
                    pageCount = state.pages.size,
                    isCompact = isCompact,
                )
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

            if (state.mode == CarDashboardMode.TELEMETRY && state.alarmTakingOverPage) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = VagcanColors.ErrorContainer,
                    border = BorderStroke(1.dp, VagcanColors.Error),
                ) {
                    Text(
                        text = "ALERT",
                        style = VagcanType.monoSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = VagcanColors.Error,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Right: Optional battery volts strip + VIN tail (wide) + BLE / Quiet OLED status
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 10.dp),
        ) {
            if (state.mode == CarDashboardMode.TELEMETRY &&
                state.hasProfile &&
                state.displayedPage?.showVoltsStrip == true
            ) {
                VoltsPill(reading = state.voltsReading)
            }

            if (!isCompact && !state.profileVin.isNullOrBlank()) {
                val vinTail = "\u2026${state.profileVin.takeLast(6)}"
                Text(
                    text = vinTail,
                    style = VagcanType.monoSmall,
                    color = VagcanColors.TextMuted,
                    maxLines = 1,
                )
            }

            ConnectionStatusCluster(
                connectionState = state.connectionState,
                quietOledActive = state.quietOledActive,
                isCompact = isCompact,
            )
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
            text = "${activeIndex + 1} / $pageCount",
            style = VagcanType.monoSmall,
            color = VagcanColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun VoltsPill(reading: LiveReading?) {
    val text = formatVoltsText(reading)
    val isLive = reading != null
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = VagcanColors.Surface,
        border = BorderStroke(1.dp, VagcanColors.Outline),
    ) {
        Text(
            text = text,
            style = VagcanType.monoSmall,
            color = if (isLive) VagcanColors.TextPrimary else VagcanColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun ConnectionStatusCluster(
    connectionState: BleConnectionState,
    quietOledActive: Boolean,
    isCompact: Boolean,
) {
    val isConnected = connectionState == BleConnectionState.CONNECTED
    val dotColor = carConnectionColor(connectionState)
    val label = carConnectionLabel(connectionState)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isConnected && quietOledActive) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = VagcanColors.AccentContainer,
                border = BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = if (isCompact) "OLED Quiet" else "Quiet OLED",
                    style = VagcanType.monoSmall,
                    color = VagcanColors.Accent,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    maxLines = 1,
                )
            }
        }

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
                color = if (isConnected) VagcanColors.TextPrimary else VagcanColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CarAlarmBannerStrip(
    banner: ActiveAlarmBanner,
    isCompact: Boolean,
) {
    val emphasisAlpha by animateFloatAsState(
        targetValue = when {
            banner.isHolding -> 0.85f
            banner.isHighlighted -> 1.0f
            else -> 0.45f
        },
        animationSpec = tween(durationMillis = 150),
        label = "alarm_banner_alpha",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = VagcanColors.ErrorContainer.copy(alpha = 0.55f + 0.45f * emphasisAlpha),
        border = BorderStroke(1.5.dp, VagcanColors.Error.copy(alpha = emphasisAlpha)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (isCompact) 10.dp else 14.dp,
                    vertical = if (isCompact) 5.dp else 7.dp,
                ),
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
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(VagcanColors.Error.copy(alpha = emphasisAlpha)),
                )
                Text(
                    text = banner.label,
                    style = if (isCompact) {
                        MaterialTheme.typography.labelLarge
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    color = VagcanColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val formattedValue = if (banner.unitText.isNotBlank()) {
                    "${banner.valueText} ${banner.unitText}"
                } else {
                    banner.valueText
                }
                Text(
                    text = formattedValue,
                    style = if (isCompact) VagcanType.monoTitle else VagcanType.telemetryMedium,
                    color = VagcanColors.Error,
                    maxLines = 1,
                )
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = VagcanColors.Error.copy(alpha = 0.18f),
                ) {
                    Text(
                        text = if (banner.isHolding) "HOLD" else "ALARM",
                        style = VagcanType.monoSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = VagcanColors.Error,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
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
