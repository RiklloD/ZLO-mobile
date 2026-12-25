package com.zlo.mobile.core.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.ui.R
import com.zlo.mobile.core.ui.kit.LocalInk
import com.zlo.mobile.core.ui.kit.LocalType
import com.zlo.mobile.core.ui.kit.Press

@Immutable
class ZloSemanticColors(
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
    val pressed = line.copy(alpha = if (dark) .07f else .05f)
    val scrim = Color.Black.copy(alpha = if (dark) .62f else .38f)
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
}

private val Dark = ZloSemanticColors(
    true, Color(0xFF050505), Color(0xFF050505), Color(0xFF0F0F0F), Color(0xFF1A1A1A),
    Color(0xFFEDEDED), Color(0xFF9E9E9E), Color(0xFF666666),
    Color(0xFFFF8A4C), Color(0xFFF87171), Color(0xFFFBBF24), Color(0xFF4ADE80),
)
private val Light = ZloSemanticColors(
    false, Color(0xFFFDFDFC), Color(0xFFFDFDFC), Color(0xFFF6F5F2), Color(0xFFECEBE7),
    Color(0xFF1C1B1A), Color(0xFF5F5E5A), Color(0xFF8F8D88),
    Color(0xFFE8590C), Color(0xFFDC2626), Color(0xFFB45309), Color(0xFF15803D),
)

val Geist = FontFamily(
    Font(R.font.geist),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)
val GeistMono = FontFamily(Font(R.font.geist_mono))

private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal, tracking: Double = -.1) = TextStyle(
    fontFamily = Geist, fontWeight = weight, fontSize = size.sp, lineHeight = height.sp, letterSpacing = tracking.sp,
)

/** Sizes are in sp and follow the person's own text size. */
@Immutable
class ZloType {
    val display = type(32, 38, FontWeight.SemiBold, -1.0)
    val headlineMedium = type(26, 32, FontWeight.SemiBold, -.8)
    val headlineSmall = type(24, 30, FontWeight.SemiBold, -.7)
    val titleLarge = type(19, 26, FontWeight.SemiBold, -.4)
    val titleMedium = type(16, 22, FontWeight.SemiBold, -.2)
    val titleSmall = type(14, 20, FontWeight.Medium)
    val bodyLarge = type(16, 24)
    val bodyMedium = type(14, 20)
    val bodySmall = type(13, 18, tracking = 0.0)
    val labelLarge = type(14, 20, FontWeight.Medium)
    val labelMedium = type(12, 16, FontWeight.Medium, 0.0)
    val labelSmall = type(11, 16, tracking = 0.0).copy(fontFamily = GeistMono)
}

private val Type = ZloType()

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

/** Motion answers a touch within a frame and is over before the next one. */
object Motion {
    const val QUICK = 110
    const val STEP = 170
    const val SHEET = 240
}

val LocalZloColors = staticCompositionLocalOf { Dark }

object ZloTheme {
    val hairline = .5.dp
    val stroke = 1.dp
    val type: ZloType get() = Type
    val colors: ZloSemanticColors
        @Composable get() = LocalZloColors.current
}

@Composable
fun ZloMobileTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) Dark else Light
    CompositionLocalProvider(
        LocalZloColors provides colors,
        LocalInk provides colors.textPrimary,
        LocalType provides Type.bodyLarge,
        LocalIndication provides Press,
        LocalTextSelectionColors provides TextSelectionColors(colors.textPrimary, colors.textPrimary.copy(alpha = .22f)),
        content = content,
    )
}
