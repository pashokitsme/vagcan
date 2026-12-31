package dev.vagcan.dash.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Dark Operate-mode automotive instrument palette tuned for high contrast and zero visual noise.
 */
object VagcanColors {
    val Canvas = Color(0xFF0B0F14)
    val Surface = Color(0xFF131A22)
    val SurfaceSecondary = Color(0xFF1A232E)
    val Outline = Color(0xFF263241)
    val OutlineSubtle = Color(0xFF1D2733)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val Accent = Color(0xFF38BDF8)
    val AccentContainer = Color(0xFF0F293A)
    val OnAccent = Color(0xFF04131C)

    val Ok = Color(0xFF22C55E)
    val OkContainer = Color(0xFF0E291A)
    val Warning = Color(0xFFF59E0B)
    val WarningContainer = Color(0xFF2E210A)
    val Error = Color(0xFFEF4444)
    val ErrorContainer = Color(0xFF331419)
}

/**
 * Tabular monospace text styles (`tnum`) for live telemetry numerals, CAN IDs, DIDs, MTU,
 * VINs, MAC addresses, and DTC hex codes so rapidly updating values never jitter horizontally.
 */
object VagcanType {
    val telemetryHero = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    )

    val telemetryMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = "tnum",
    )

    val telemetryGauge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = "tnum",
    )

    val monoTitle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum",
    )

    val monoBody = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    )

    val monoSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFeatureSettings = "tnum",
    )
}

private val VagcanDarkColorScheme = darkColorScheme(
    primary = VagcanColors.Accent,
    onPrimary = VagcanColors.OnAccent,
    primaryContainer = VagcanColors.AccentContainer,
    onPrimaryContainer = VagcanColors.Accent,
    secondary = VagcanColors.TextSecondary,
    onSecondary = VagcanColors.Canvas,
    secondaryContainer = VagcanColors.SurfaceSecondary,
    onSecondaryContainer = VagcanColors.TextPrimary,
    background = VagcanColors.Canvas,
    onBackground = VagcanColors.TextPrimary,
    surface = VagcanColors.Surface,
    onSurface = VagcanColors.TextPrimary,
    surfaceVariant = VagcanColors.SurfaceSecondary,
    onSurfaceVariant = VagcanColors.TextSecondary,
    outline = VagcanColors.Outline,
    outlineVariant = VagcanColors.OutlineSubtle,
    error = VagcanColors.Error,
    onError = VagcanColors.TextPrimary,
    errorContainer = VagcanColors.ErrorContainer,
    onErrorContainer = VagcanColors.Error,
)

private val VagcanTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

@Composable
fun VagcanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VagcanDarkColorScheme,
        typography = VagcanTypography,
        content = content,
    )
}
