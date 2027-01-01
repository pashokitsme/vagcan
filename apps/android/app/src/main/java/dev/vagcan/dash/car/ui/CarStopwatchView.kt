package dev.vagcan.dash.car.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vagcan.dash.car.StopwatchPhase
import dev.vagcan.dash.car.StopwatchSnapshot
import dev.vagcan.dash.ui.theme.VagcanColors
import dev.vagcan.dash.ui.theme.VagcanType
import java.util.Locale

/**
 * VAG Virtual Cockpit `0–100` acceleration timing surface driven strictly by ESP32 `boardAtMs`
 * samples from [dev.vagcan.dash.car.StopwatchEngine].
 *
 * Shows honest empty states when unconfigured or unmeasured, and `--` whenever disconnected or
 * no launch fit is available. Never hardcodes any speed DID.
 */
@Composable
fun CarStopwatchView(
    snapshot: StopwatchSnapshot,
    isConnected: Boolean,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    when (snapshot.phase) {
        StopwatchPhase.UNCONFIGURED -> {
            CarEmptyStatePanel(
                title = "No stopwatch configured in this car profile",
                body = "Add a [stopwatch] section in dash.toml and re-export your .vagprofile to enable 0\u2013100 timing.",
                isCompact = isCompact,
                modifier = modifier,
            )
            return
        }

        StopwatchPhase.NOT_MEASURED -> {
            CarEmptyStatePanel(
                title = "Speed calibration not measured yet",
                body = "The profile's stopwatch speed factor (km_h_per_unit) or target marks are missing or zero.",
                isCompact = isCompact,
                modifier = modifier,
            )
            return
        }

        else -> Unit
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compactLayout = isCompact || maxWidth < 640.dp || maxHeight < 280.dp
        val narrowSurface = maxWidth < 540.dp
        val gap = if (compactLayout) 10.dp else 14.dp

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            StopwatchHeroCard(
                snapshot = snapshot,
                isConnected = isConnected,
                compact = compactLayout,
                narrowSurface = narrowSurface,
                modifier = Modifier
                    .weight(1.18f)
                    .fillMaxHeight(),
            )

            StopwatchSplitsColumn(
                snapshot = snapshot,
                compact = compactLayout,
                narrowSurface = narrowSurface,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun StopwatchHeroCard(
    snapshot: StopwatchSnapshot,
    isConnected: Boolean,
    compact: Boolean,
    narrowSurface: Boolean,
    modifier: Modifier = Modifier,
) {
    val isAborted = snapshot.phase == StopwatchPhase.DONE && snapshot.run?.aborted == true
    val (phaseLabel, phaseTextColor, phaseBgColor, cardBorder) = resolvePhaseStyle(
        phase = snapshot.phase,
        aborted = isAborted,
    )

    val heroSeconds: Double? = when {
        snapshot.phase == StopwatchPhase.RUNNING -> snapshot.liveElapsedSec
        snapshot.phase == StopwatchPhase.DONE && !isAborted -> {
            val primaryTarget = snapshot.primaryTargetKmh
            snapshot.run?.marks?.firstOrNull { it.targetKmh == primaryTarget }?.elapsedSec
                ?: snapshot.run?.marks?.lastOrNull()?.elapsedSec
        }

        else -> null
    }

    val heroText = heroSeconds?.takeIf { it.isFinite() }?.let {
        String.format(Locale.US, "%.2f", it)
    } ?: "--"

    val speedText = if (isConnected && snapshot.speedKmh != null && snapshot.speedKmh.isFinite()) {
        String.format(Locale.US, "%.0f", snapshot.speedKmh)
    } else {
        "--"
    }

    val guidance = when {
        !isConnected -> "Disconnected \u2014 waiting for BLE link"
        snapshot.phase == StopwatchPhase.ARMED -> "Launch to begin acceleration run"
        snapshot.phase == StopwatchPhase.RUNNING -> "Accelerating through configured marks"
        isAborted -> "Run aborted \u2014 hold at 0 km/h or tap Reset"
        snapshot.phase == StopwatchPhase.DONE -> "Hold at 0 km/h for 1 s or tap Reset"
        else -> "Hold steady at 0 km/h for 1 s to arm"
    }

    val hasActivePhaseBorder = snapshot.phase == StopwatchPhase.ARMED || snapshot.phase == StopwatchPhase.RUNNING
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = VagcanColors.Surface,
        border = if (hasActivePhaseBorder) BorderStroke(1.5.dp, cardBorder) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 12.dp else 18.dp, vertical = if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = phaseBgColor,
                    border = BorderStroke(1.dp, phaseTextColor.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = phaseLabel,
                        style = VagcanType.monoBody.copy(
                            fontSize = when {
                                narrowSurface -> 16.sp
                                compact -> 18.sp
                                else -> 20.sp
                            },
                            lineHeight = when {
                                narrowSurface -> 20.sp
                                compact -> 22.sp
                                else -> 25.sp
                            },
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = phaseTextColor,
                        modifier = Modifier.padding(
                            horizontal = if (narrowSurface) 10.dp else 12.dp,
                            vertical = if (narrowSurface) 4.dp else 5.dp,
                        ),
                        maxLines = 1,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val heroSize = when {
                    narrowSurface -> 48.sp
                    compact -> 62.sp
                    else -> 76.sp
                }
                Text(
                    text = heroText,
                    style = VagcanType.telemetryHero.copy(
                        fontSize = heroSize,
                        lineHeight = (heroSize.value + 4f).sp,
                    ),
                    color = when {
                        heroSeconds == null -> VagcanColors.TextSecondary
                        snapshot.phase == StopwatchPhase.RUNNING -> VagcanColors.Accent
                        snapshot.phase == StopwatchPhase.DONE && !isAborted -> VagcanColors.Ok
                        else -> VagcanColors.TextPrimary
                    },
                    maxLines = 1,
                )
                if (heroSeconds != null) {
                    Text(
                        text = "s",
                        style = when {
                            narrowSurface -> MaterialTheme.typography.titleMedium.copy(fontSize = 22.sp, lineHeight = 26.sp)
                            compact -> MaterialTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 32.sp)
                            else -> MaterialTheme.typography.headlineSmall.copy(fontSize = 34.sp, lineHeight = 38.sp)
                        },
                        color = VagcanColors.TextSecondary,
                        modifier = Modifier.padding(bottom = if (compact) 6.dp else 8.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
                HorizontalDivider(color = VagcanColors.OutlineSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val speedSize = when {
                            narrowSurface -> 28.sp
                            compact -> 36.sp
                            else -> 44.sp
                        }
                        Text(
                            text = speedText,
                            style = VagcanType.telemetryMedium.copy(
                                fontSize = speedSize,
                                lineHeight = (speedSize.value + 4f).sp,
                            ),
                            color = if (speedText == "--") VagcanColors.TextSecondary else VagcanColors.TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = "km/h",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = when {
                                    narrowSurface -> 16.sp
                                    compact -> 20.sp
                                    else -> 22.sp
                                },
                                lineHeight = when {
                                    narrowSurface -> 20.sp
                                    compact -> 24.sp
                                    else -> 26.sp
                                },
                            ),
                            color = VagcanColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }

                Text(
                    text = guidance,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = when {
                            narrowSurface -> 15.sp
                            compact -> 17.sp
                            else -> 19.sp
                        },
                        lineHeight = when {
                            narrowSurface -> 19.sp
                            compact -> 21.sp
                            else -> 24.sp
                        },
                    ),
                    color = VagcanColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StopwatchSplitsColumn(
    snapshot: StopwatchSnapshot,
    compact: Boolean,
    narrowSurface: Boolean,
    modifier: Modifier = Modifier,
) {
    val gap = if (compact) 8.dp else 10.dp
    val markResultsByTarget = snapshot.run?.marks?.associateBy { it.targetKmh }.orEmpty()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        snapshot.marks.forEach { targetKmh ->
            val elapsed = markResultsByTarget[targetKmh]?.elapsedSec
            val formatted = elapsed?.takeIf { it.isFinite() }?.let {
                String.format(Locale.US, "%.2f s", it)
            } ?: "--"
            val crossed = elapsed != null && elapsed.isFinite()

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(16.dp),
                color = VagcanColors.Surface,
                border = if (crossed) BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.45f)) else null,
            ) {
                if (narrowSurface) {
                    // Stack label above time on Coolwalk split-screen so 34 sp values never hard-clip.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "0\u2013$targetKmh km/h",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 16.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = VagcanColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatted,
                            style = VagcanType.telemetryMedium.copy(
                                fontSize = 28.sp,
                                lineHeight = 32.sp,
                            ),
                            color = if (crossed) VagcanColors.TextPrimary else VagcanColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = if (compact) 14.dp else 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "0\u2013$targetKmh km/h",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = if (compact) 22.sp else 25.sp,
                                lineHeight = if (compact) 27.sp else 30.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = VagcanColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        )
                        Text(
                            text = formatted,
                            style = if (compact) {
                                VagcanType.telemetryMedium.copy(fontSize = 34.sp, lineHeight = 38.sp)
                            } else {
                                VagcanType.telemetryHero.copy(fontSize = 42.sp, lineHeight = 46.sp)
                            },
                            color = if (crossed) VagcanColors.TextPrimary else VagcanColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (snapshot.primaryTargetKmh != null) {
            val bestText = snapshot.bestPrimaryMarkSec?.takeIf { it.isFinite() }?.let {
                String.format(Locale.US, "%.2f s", it)
            } ?: "--"
            val hasBest = snapshot.bestPrimaryMarkSec != null && snapshot.bestPrimaryMarkSec.isFinite()

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        when {
                            narrowSurface -> 48.dp
                            compact -> 58.dp
                            else -> 68.dp
                        },
                    ),
                shape = RoundedCornerShape(16.dp),
                color = if (hasBest) VagcanColors.AccentContainer else VagcanColors.SurfaceSecondary,
                border = if (hasBest) BorderStroke(1.dp, VagcanColors.Accent.copy(alpha = 0.45f)) else null,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = if (narrowSurface) 12.dp else if (compact) 14.dp else 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Best 0\u2013${snapshot.primaryTargetKmh}",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = when {
                                narrowSurface -> 16.sp
                                compact -> 20.sp
                                else -> 22.sp
                            },
                            lineHeight = when {
                                narrowSurface -> 20.sp
                                compact -> 24.sp
                                else -> 27.sp
                            },
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (hasBest) VagcanColors.Accent else VagcanColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    Text(
                        text = bestText,
                        style = when {
                            narrowSurface -> VagcanType.monoTitle.copy(fontSize = 20.sp, lineHeight = 24.sp)
                            compact -> VagcanType.monoTitle.copy(fontSize = 28.sp, lineHeight = 32.sp)
                            else -> VagcanType.telemetryMedium.copy(fontSize = 34.sp, lineHeight = 38.sp)
                        },
                        color = if (hasBest) VagcanColors.Accent else VagcanColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private data class PhaseVisualStyle(
    val label: String,
    val textColor: Color,
    val containerColor: Color,
    val borderColor: Color,
)

private fun resolvePhaseStyle(
    phase: StopwatchPhase,
    aborted: Boolean,
): PhaseVisualStyle = when {
    phase == StopwatchPhase.ARMED -> PhaseVisualStyle(
        label = "READY / GO",
        textColor = VagcanColors.Ok,
        containerColor = VagcanColors.OkContainer,
        borderColor = VagcanColors.Ok.copy(alpha = 0.7f),
    )

    phase == StopwatchPhase.RUNNING -> PhaseVisualStyle(
        label = "RUNNING",
        textColor = VagcanColors.Accent,
        containerColor = VagcanColors.AccentContainer,
        borderColor = VagcanColors.Accent.copy(alpha = 0.7f),
    )

    phase == StopwatchPhase.DONE && aborted -> PhaseVisualStyle(
        label = "ABORTED",
        textColor = VagcanColors.Warning,
        containerColor = VagcanColors.WarningContainer,
        borderColor = VagcanColors.Warning.copy(alpha = 0.65f),
    )

    phase == StopwatchPhase.DONE -> PhaseVisualStyle(
        label = "DONE",
        textColor = VagcanColors.Ok,
        containerColor = VagcanColors.OkContainer,
        borderColor = VagcanColors.Ok.copy(alpha = 0.6f),
    )

    else -> PhaseVisualStyle(
        label = "HOLD AT 0",
        textColor = VagcanColors.TextSecondary,
        containerColor = VagcanColors.SurfaceSecondary,
        borderColor = VagcanColors.Outline,
    )
}
