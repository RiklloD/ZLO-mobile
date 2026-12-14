package com.zlo.mobile.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class ZloSemanticColors(
    val surfaceCanvas: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val statusNeedsInput: Color,
    val statusNeedsInputBg: Color,
    val statusWorking: Color,
    val statusWorkingBg: Color,
    val statusDone: Color,
    val statusDoneBg: Color,
    val statusFailed: Color,
    val statusFailedBg: Color,
    val statusLimited: Color,
    val statusLimitedBg: Color,
    val statusPinned: Color,
    val diffAdded: Color,
    val diffAddedBg: Color,
    val diffRemoved: Color,
    val diffRemovedBg: Color,
    val codeBg: Color,
)

private val DarkSemantic = ZloSemanticColors(
    surfaceCanvas = Color(0xFF0A0C10),
    surfaceCard = Color(0xFF12161E),
    surfaceElevated = Color(0xFF1A202C),
    hairline = Color(0xFF232B3A),
    textPrimary = Color(0xFFF3F5F8),
    textSecondary = Color(0xFF9AA4B5),
    textTertiary = Color(0xFF6B768A),
    statusNeedsInput = Color(0xFFFFB020),
    statusNeedsInputBg = Color(0x29FFB020),
    statusWorking = Color(0xFF63A4FF),
    statusWorkingBg = Color(0x2463A4FF),
    statusDone = Color(0xFF34D399),
    statusDoneBg = Color(0x2234D399),
    statusFailed = Color(0xFFF87171),
    statusFailedBg = Color(0x26F87171),
    statusLimited = Color(0xFFC084FC),
    statusLimitedBg = Color(0x24C084FC),
    statusPinned = Color(0xFF818CF8),
    diffAdded = Color(0xFF4ADE80),
    diffAddedBg = Color(0x2222C55E),
    diffRemoved = Color(0xFFF87171),
    diffRemovedBg = Color(0x24EF4444),
    codeBg = Color(0xFF0D1117),
)

private val LightSemantic = ZloSemanticColors(
    surfaceCanvas = Color(0xFFF6F7FA),
    surfaceCard = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEEF1F6),
    hairline = Color(0xFFE0E5EE),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textTertiary = Color(0xFF7B879B),
    statusNeedsInput = Color(0xFFD97706),
    statusNeedsInputBg = Color(0x1FD97706),
    statusWorking = Color(0xFF2563EB),
    statusWorkingBg = Color(0x1A2563EB),
    statusDone = Color(0xFF059669),
    statusDoneBg = Color(0x1A059669),
    statusFailed = Color(0xFFDC2626),
    statusFailedBg = Color(0x1ADC2626),
    statusLimited = Color(0xFF7C3AED),
    statusLimitedBg = Color(0x1A7C3AED),
    statusPinned = Color(0xFF4F46E5),
    diffAdded = Color(0xFF15803D),
    diffAddedBg = Color(0x1A16A34A),
    diffRemoved = Color(0xFFB91C1C),
    diffRemovedBg = Color(0x1ADC2626),
    codeBg = Color(0xFFF1F4F9),
)

private val ZloDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7C9CFF),
    onPrimary = Color(0xFF08142E),
    primaryContainer = Color(0xFF1D2D57),
    onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = Color(0xFF8FA7C7),
    onSecondary = Color(0xFF0F1B2B),
    secondaryContainer = Color(0xFF1F2A3B),
    onSecondaryContainer = Color(0xFFD7E2F2),
    tertiary = Color(0xFF34D399),
    background = DarkSemantic.surfaceCanvas,
    onBackground = DarkSemantic.textPrimary,
    surface = DarkSemantic.surfaceCanvas,
    onSurface = DarkSemantic.textPrimary,
    surfaceVariant = DarkSemantic.surfaceCard,
    onSurfaceVariant = DarkSemantic.textSecondary,
    surfaceContainerLowest = Color(0xFF07090C),
    surfaceContainerLow = Color(0xFF0E1219),
    surfaceContainer = DarkSemantic.surfaceCard,
    surfaceContainerHigh = DarkSemantic.surfaceElevated,
    surfaceContainerHighest = Color(0xFF222A39),
    outline = DarkSemantic.hairline,
    outlineVariant = Color(0xFF1B2230),
    error = DarkSemantic.statusFailed,
    onError = Color(0xFF2B0707),
)

private val ZloLightColorScheme = lightColorScheme(
    primary = Color(0xFF3B66F5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE4FF),
    onPrimaryContainer = Color(0xFF0E2366),
    secondary = Color(0xFF475569),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF1E293B),
    tertiary = Color(0xFF059669),
    background = LightSemantic.surfaceCanvas,
    onBackground = LightSemantic.textPrimary,
    surface = LightSemantic.surfaceCanvas,
    onSurface = LightSemantic.textPrimary,
    surfaceVariant = LightSemantic.surfaceCard,
    onSurfaceVariant = LightSemantic.textSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF9FAFC),
    surfaceContainer = LightSemantic.surfaceCard,
    surfaceContainerHigh = LightSemantic.surfaceElevated,
    surfaceContainerHighest = Color(0xFFE4E9F2),
    outline = LightSemantic.hairline,
    outlineVariant = Color(0xFFEAEFF6),
    error = LightSemantic.statusFailed,
    onError = Color.White,
)

val ZloTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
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
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val LocalZloColors = staticCompositionLocalOf { DarkSemantic }

object ZloTheme {
    val colors: ZloSemanticColors
        @Composable get() = LocalZloColors.current
}

@Composable
fun ZloMobileTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val semantic = if (darkTheme) DarkSemantic else LightSemantic
    val scheme = if (darkTheme) ZloDarkColorScheme else ZloLightColorScheme
    CompositionLocalProvider(LocalZloColors provides semantic) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ZloTypography,
            content = content,
        )
    }
}
