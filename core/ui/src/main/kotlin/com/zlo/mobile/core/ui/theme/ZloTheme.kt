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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.ui.R

@Immutable
data class ZloSemanticColors(
    val dark: Boolean,
    val surfaceCanvas: Color,
    val shell: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val danger: Color,
    val warning: Color,
    val success: Color,
) {
    private val line = if (dark) Color.White else Color.Black
    val hairline = line.copy(alpha = if (dark) .08f else .09f)
    val borderStrong = line.copy(alpha = if (dark) .14f else .16f)
    val statusNeedsInput = if (dark) accent else Color(0xFFB44108)
    val statusWorking = warning
    val statusDone = success
    val statusFailed = danger
    val statusLimited = warning
    val statusPinned = textSecondary
    val statusNeedsInputBg = statusNeedsInput.copy(alpha = .09f)
    val statusWorkingBg = statusWorking.copy(alpha = .08f)
    val statusDoneBg = success.copy(alpha = .09f)
    val statusFailedBg = danger.copy(alpha = .09f)
    val statusLimitedBg = statusWorkingBg
    val diffAdded = success
    val diffAddedBg = statusDoneBg
    val diffRemoved = danger
    val diffRemovedBg = statusFailedBg
    val codeBg = if (dark) surfaceCard else shell

    internal val material = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = textPrimary, onPrimary = surfaceCanvas,
        secondary = textPrimary, onSecondary = surfaceCanvas,
        tertiary = textPrimary, onTertiary = surfaceCanvas,
        primaryContainer = surfaceElevated, onPrimaryContainer = textPrimary,
        secondaryContainer = surfaceElevated, onSecondaryContainer = textPrimary,
        tertiaryContainer = surfaceElevated, onTertiaryContainer = textPrimary,
        background = surfaceCanvas, onBackground = textPrimary,
        surface = surfaceCanvas, onSurface = textPrimary,
        surfaceVariant = surfaceCard, onSurfaceVariant = textSecondary,
        surfaceContainerLowest = surfaceCanvas, surfaceContainerLow = surfaceCard,
        surfaceContainer = surfaceCard, surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfaceElevated, surfaceTint = Color.Transparent,
        surfaceDim = shell, surfaceBright = surfaceCard,
        inverseSurface = textPrimary, inverseOnSurface = surfaceCanvas, inversePrimary = surfaceCanvas,
        outline = textTertiary, outlineVariant = borderStrong, scrim = Color.Black,
        error = danger, onError = surfaceCanvas,
        errorContainer = statusFailedBg.compositeOver(surfaceCard), onErrorContainer = textPrimary,
    )
}

private val Dark = ZloSemanticColors(
    true, Color(0xFF050505), Color(0xFF050505), Color(0xFF0F0F0F), Color(0xFF1A1A1A),
    Color(0xFFEDEDED), Color(0xFF9E9E9E), Color(0xFF666666),
    Color(0xFFFF8A4C), Color(0xFFF87171), Color(0xFFFBBF24), Color(0xFF4ADE80),
)
private val Light = ZloSemanticColors(
    false, Color(0xFFFDFDFC), Color(0xFFF3F2EF), Color(0xFFFFFFFF), Color(0xFFE9E8E4),
    Color(0xFF1C1B1A), Color(0xFF5F5E5A), Color(0xFF8F8D88),
    Color(0xFFE8590C), Color(0xFFDC2626), Color(0xFFB45309), Color(0xFF15803D),
)

val Geist = FontFamily(
    Font(R.font.geist),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)
val GeistMono = FontFamily(Font(R.font.geist_mono))

private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = Geist, fontWeight = weight, fontSize = size.sp, lineHeight = height.sp,
    letterSpacing = (if (size >= 18) -.5 else -.1).sp,
)

val ZloTypography = Typography(
    displayLarge = type(48, 54, FontWeight.SemiBold),
    displayMedium = type(40, 46, FontWeight.SemiBold),
    displaySmall = type(34, 40, FontWeight.SemiBold),
    headlineLarge = type(30, 36, FontWeight.SemiBold),
    headlineMedium = type(26, 32, FontWeight.SemiBold),
    headlineSmall = type(22, 28, FontWeight.SemiBold),
    titleLarge = type(19, 26, FontWeight.SemiBold),
    titleMedium = type(16, 22, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.Medium),
    bodyLarge = type(16, 24), bodyMedium = type(14, 21), bodySmall = type(13, 18),
    labelLarge = type(14, 20, FontWeight.Medium), labelMedium = type(12, 16, FontWeight.Medium),
    labelSmall = type(11, 16).copy(fontFamily = GeistMono),
)

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val gutter = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
}

object Radius {
    val small = 6.dp
    val field = 10.dp
    val card = 14.dp
    val sheet = 22.dp
}

val LocalZloColors = staticCompositionLocalOf { Dark }

object ZloTheme {
    val hairline = .5.dp
    val stroke = 1.dp
    val colors: ZloSemanticColors
        @Composable get() = LocalZloColors.current
}

@Composable
fun ZloMobileTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val semantic = if (darkTheme) Dark else Light
    CompositionLocalProvider(LocalZloColors provides semantic) {
        MaterialTheme(colorScheme = semantic.material, typography = ZloTypography, content = content)
    }
}
