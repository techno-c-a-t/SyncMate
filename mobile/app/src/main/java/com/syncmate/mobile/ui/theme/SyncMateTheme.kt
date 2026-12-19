package com.syncmate.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BgApp = Color(0xFF0B1120)
val BgSurface = Color(0xFF111827)
val BgSurfaceAlt = Color(0xFF1A2438)
val BgSurfaceHover = Color(0xFF22304A)
val BorderColor = Color(0xFF26334D)

val Accent = Color(0xFF22C55E)
val AccentHover = Color(0xFF16A34A)
val AccentSoft = Color(0x2622C55E)

val Info = Color(0xFF38BDF8)
val InfoSoft = Color(0x2638BDF8)

val Warning = Color(0xFFF59E0B)
val WarningSoft = Color(0x26F59E0B)

val Danger = Color(0xFFEF4444)
val DangerSoft = Color(0x26EF4444)

val Purple = Color(0xFFA855F7)
val PurpleSoft = Color(0x26A855F7)

val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

val AvatarPaletteHex = listOf(
    "#22C55E",
    "#38BDF8",
    "#A855F7",
    "#F59E0B",
    "#EF4444",
    "#EC4899"
)

@Immutable
data class SyncMateExtendedColors(
    val bgApp: Color = BgApp,
    val bgSurface: Color = BgSurface,
    val bgSurfaceAlt: Color = BgSurfaceAlt,
    val bgSurfaceHover: Color = BgSurfaceHover,
    val border: Color = BorderColor,
    val accent: Color = Accent,
    val accentSoft: Color = AccentSoft,
    val info: Color = Info,
    val infoSoft: Color = InfoSoft,
    val warning: Color = Warning,
    val warningSoft: Color = WarningSoft,
    val danger: Color = Danger,
    val dangerSoft: Color = DangerSoft,
    val purple: Color = Purple,
    val purpleSoft: Color = PurpleSoft,
    val textPrimary: Color = TextPrimary,
    val textSecondary: Color = TextSecondary,
    val textMuted: Color = TextMuted
)

val LocalSyncMateColors = staticCompositionLocalOf { SyncMateExtendedColors() }

private val SyncMateDarkColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF04210E),
    primaryContainer = AccentSoft,
    onPrimaryContainer = Accent,
    secondary = Info,
    onSecondary = Color(0xFF042030),
    secondaryContainer = InfoSoft,
    onSecondaryContainer = Info,
    tertiary = Purple,
    onTertiary = Color(0xFF1F0933),
    tertiaryContainer = PurpleSoft,
    onTertiaryContainer = Purple,
    background = BgApp,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgSurfaceAlt,
    onSurfaceVariant = TextSecondary,
    outline = BorderColor,
    outlineVariant = Color(0xFF1E293B),
    error = Danger,
    onError = Color(0xFFFFFFFF),
    errorContainer = DangerSoft,
    onErrorContainer = Danger
)

val SyncMateTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
        color = TextPrimary
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
        color = TextPrimary
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = TextPrimary
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = TextPrimary
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        color = TextPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = TextSecondary
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = TextPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = TextSecondary
    )
)

object SyncMateTheme {
    val colors: SyncMateExtendedColors
        @Composable get() = LocalSyncMateColors.current
}

@Composable
fun SyncMateTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalSyncMateColors provides SyncMateExtendedColors()) {
        MaterialTheme(
            colorScheme = SyncMateDarkColorScheme,
            typography = SyncMateTypography,
            content = content
        )
    }
}

fun parseHexColor(hex: String?, fallback: Color = Accent): Color {
    if (hex.isNullOrBlank()) return fallback
    return try {
        val cleaned = hex.trim().removePrefix("#")
        val parsed = when (cleaned.length) {
            6 -> cleaned.toLong(16) or 0xFF000000L
            8 -> cleaned.toLong(16)
            else -> return fallback
        }
        Color(parsed)
    } catch (_: Exception) {
        fallback
    }
}
