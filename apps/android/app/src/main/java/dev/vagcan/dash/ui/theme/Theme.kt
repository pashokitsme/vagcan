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
 * Native Coolwalk Carbon palette — pure OLED black canvas, neutral graphite tonal surfaces,
 * zero blue-slate tint, and crisp semantic color strictly reserved for telemetry states.
 */
object VagcanColors {
    val Canvas = Color(0xFF000000)
    val Surface = Color(0xFF171717)
    val SurfaceSecondary = Color(0xFF232323)
    val Outline = Color(0xFF2E2E2E)
    val OutlineSubtle = Color(0xFF222222)

    val TextPrimary = Color(0xFFF5F5F5)
    val TextSecondary = Color(0xFF9E9E9E)
    val TextMuted = Color(0xFF6B6B6B)

    val Accent = Color(0xFFE5E5E5)
    val AccentContainer = Color(0xFF262626)
    val OnAccent = Color(0xFF0A0A0A)

    val Ok = Color(0xFF34D399)
    val OkContainer = Color(0xFF0E291F)
    val Warning = Color(0xFFF59E0B)
    val WarningContainer = Color(0xFF2B1F09)
    val Error = Color(0xFFEF4444)
    val ErrorContainer = Color(0xFF2D1111)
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

/**
 * Automotive head-unit typography scale tuned for ~70 cm viewing distance on Android Auto
 * surfaces (800×480 MIB2 through 1280×720+ wide displays), matching Coolwalk legibility
 * without altering the handheld phone typography in [VagcanTypography].
 */
private val VagcanCarTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 23.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 21.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 20.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
)

@Composable
fun VagcanTheme(
    carSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = VagcanDarkColorScheme,
        typography = if (carSurface) VagcanCarTypography else VagcanTypography,
        content = content,
    )
}
