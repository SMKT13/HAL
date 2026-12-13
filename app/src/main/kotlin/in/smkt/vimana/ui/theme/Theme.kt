package `in`.smkt.vimana.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.data.settings.ThemeMode

/**
 * Colours with financial meaning. Gain and loss also differ in lightness so they stay
 * distinguishable for red-green colour-vision deficiencies; text always adds a +/− sign too.
 */
@Immutable
data class VimanaColors(
    val gain: Color, val loss: Color, val neutral: Color, val warning: Color, val stale: Color,
    /** Soft tinted backgrounds for gain/loss pills. */
    val gainSoft: Color, val lossSoft: Color,
    val isLight: Boolean,
    /** Aurora look: screen backdrop, accent gradient ends, frosted card fill and hairline border. */
    val backdrop: Brush,
    val accent: Color,
    val accent2: Color,
    val cardFill: Color,
    val cardBorder: Color,
    /** Bars (top and bottom) drawn over the backdrop. */
    val barFill: Color,
) {
    val accentBrush: Brush get() = Brush.horizontalGradient(listOf(accent, accent2))
}

// Aurora "Jet": navy with the logo's cyan glow (owner's choice, 2026-12-12).
private val JetFinance = VimanaColors(
    gain = Color(0xFF34D399), loss = Color(0xFFFB7185), neutral = Color(0xFF8FA8BF),
    warning = Color(0xFFFFB74D), stale = Color(0xFFFFB74D),
    gainSoft = Color(0xFF34D399).copy(alpha = 0.16f), lossSoft = Color(0xFFFB7185).copy(alpha = 0.16f),
    isLight = false,
    backdrop = Brush.radialGradient(
        0f to Color(0xFF12385A), 0.45f to Color(0xFF0A1A2F), 1f to Color(0xFF060D1A),
        center = Offset(900f, -200f), radius = 2600f,
    ),
    accent = Color(0xFF22D3EE), accent2 = Color(0xFF3B82F6),
    cardFill = Color(0x0F78C8FF), cardBorder = Color(0x2478DCFF), barFill = Color(0xE60A1A2F),
)

// AMOLED: pure black for battery, with Jet accents and quieter cards.
private val AmoledFinance = JetFinance.copy(
    backdrop = SolidColor(Color.Black),
    cardFill = Color(0xFF0B0E12), cardBorder = Color(0x1A78DCFF), barFill = Color.Black,
)

// Aurora light: frosted cards on a soft indigo-to-cyan wash.
private val LightFinance = VimanaColors(
    gain = Color(0xFF059669), loss = Color(0xFFE11D48), neutral = Color(0xFF6A7096),
    warning = Color(0xFFB45309), stale = Color(0xFFB45309),
    gainSoft = Color(0xFFE3F6EE), lossSoft = Color(0xFFFDE8EE),
    isLight = true,
    backdrop = Brush.linearGradient(listOf(Color(0xFFEEF2FF), Color(0xFFF5F3FF), Color(0xFFECFEFF))),
    accent = Color(0xFF6366F1), accent2 = Color(0xFF06B6D4),
    cardFill = Color(0xC7FFFFFF), cardBorder = Color(0xE6FFFFFF), barFill = Color(0xCCFFFFFF),
)

val LocalVimanaColors = staticCompositionLocalOf { JetFinance }

// Brand: deep navy and the logo's cyan trail.
private val Light = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF51606F),
    secondaryContainer = Color(0xFFEDF1F5),
    onSecondaryContainer = Color(0xFF1B2733),
    background = Color(0xFFF1F3FF),
    onBackground = Color(0xFF141833),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141833),
    surfaceVariant = Color(0xFFF1F2FA),
    onSurfaceVariant = Color(0xFF5E6488),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F2FB),
    surfaceContainerHighest = Color(0xFFE7E9F7),
    outline = Color(0xFFCDD0E6),
    outlineVariant = Color(0xFFE4E6F3),
    error = Color(0xFFE11D48),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF22D3EE),
    onPrimary = Color(0xFF00222B),
    primaryContainer = Color(0x2922D3EE),
    onPrimaryContainer = Color(0xFFCFF7FD),
    secondary = Color(0xFF9FB6CC),
    secondaryContainer = Color(0xFF14283F),
    onSecondaryContainer = Color(0xFFDCEBF7),
    background = Color(0xFF081424),
    onBackground = Color(0xFFEAF6FF),
    surface = Color(0xFF0C1B2E),
    onSurface = Color(0xFFEAF6FF),
    surfaceVariant = Color(0xFF132A42),
    onSurfaceVariant = Color(0xFF8FA8BF),
    surfaceContainerLowest = Color(0xFF060D1A),
    surfaceContainerLow = Color(0xFF0A1728),
    surfaceContainer = Color(0xFF0E2034),
    surfaceContainerHigh = Color(0xFF132A42),
    surfaceContainerHighest = Color(0xFF1A3450),
    outline = Color(0xFF2B4A68),
    outlineVariant = Color(0xFF1A3046),
    error = Color(0xFFFB7185),
)

private val Amoled = Dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF060708),
    surfaceContainer = Color(0xFF0B0C0E),
    surfaceContainerHigh = Color(0xFF121418),
    surfaceContainerHighest = Color(0xFF1A1D22),
    surfaceVariant = Color(0xFF121418),
    outlineVariant = Color(0xFF1C2026),
)

// Tabular figures on every style, so prices, Greeks and P&L line up wherever they appear.
private val VimanaTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.tnum(), displayMedium = t.displayMedium.tnum(),
        headlineLarge = t.headlineLarge.tnum(), headlineMedium = t.headlineMedium.tnum(),
        bodyLarge = t.bodyLarge.tnum(), bodySmall = t.bodySmall.tnum(),
        labelLarge = t.labelLarge.tnum(), labelSmall = t.labelSmall.tnum(),
    ).let { u -> u.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = (-1).sp, fontFeatureSettings = "tnum"),
        headlineSmall = t.headlineSmall.copy(fontFeatureSettings = TNUM, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleLarge = t.titleLarge.copy(fontFeatureSettings = TNUM, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontFeatureSettings = TNUM, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        titleSmall = t.titleSmall.copy(fontFeatureSettings = TNUM, fontWeight = FontWeight.SemiBold),
        bodyMedium = t.bodyMedium.copy(fontFeatureSettings = TNUM, fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = TNUM),
    ) }
}

private const val TNUM = "tnum"
private fun TextStyle.tnum() = copy(fontFeatureSettings = TNUM)

private val VimanaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Tabular figures keep columns of numbers aligned. */
val NumberStyle = TextStyle(fontFamily = FontFamily.Default, fontFeatureSettings = "tnum")

fun ThemeMode.isLight() = this == ThemeMode.LIGHT

@Composable
fun VimanaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val scheme = when (mode) { ThemeMode.LIGHT -> Light; ThemeMode.DARK -> Dark; ThemeMode.AMOLED -> Amoled }
    val colors = when (mode) { ThemeMode.LIGHT -> LightFinance; ThemeMode.DARK -> JetFinance; ThemeMode.AMOLED -> AmoledFinance }
    CompositionLocalProvider(LocalVimanaColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = VimanaTypography, shapes = VimanaShapes, content = content)
    }
}
