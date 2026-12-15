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
    /** Screen ground, accent (both ends equal in the calm look), card fill and optional hairline border. */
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

// Calm dark (owner chose a Groww-like look, 2026-12-15): near-black ground, cards one step lighter,
// one green accent. No gradients or glow. Loss is a softer red that is lighter than gain's green background.
private val CalmDark = VimanaColors(
    gain = Color(0xFF3DDC97), loss = Color(0xFFFF7A7A), neutral = Color(0xFFA3A9B3),
    warning = Color(0xFFF5B451), stale = Color(0xFFF5B451),
    gainSoft = Color(0xFF1B2B24), lossSoft = Color(0xFF3A1E22),
    isLight = false,
    backdrop = SolidColor(Color(0xFF0F1115)),
    accent = Color(0xFF3DDC97), accent2 = Color(0xFF3DDC97),
    cardFill = Color(0xFF181B21), cardBorder = Color(0x00000000), barFill = Color(0xFF0F1115),
)

// AMOLED: pure black for battery, same accent, quieter cards.
private val AmoledFinance = CalmDark.copy(
    backdrop = SolidColor(Color.Black),
    cardFill = Color(0xFF101215), barFill = Color.Black,
)

// Calm light: white cards on a light grey ground, a deeper green accent that passes contrast on white.
private val LightFinance = VimanaColors(
    gain = Color(0xFF00875A), loss = Color(0xFFD63B3B), neutral = Color(0xFF5F6670),
    warning = Color(0xFFB45309), stale = Color(0xFFB45309),
    gainSoft = Color(0xFFE3F5EC), lossSoft = Color(0xFFFDE8E8),
    isLight = true,
    backdrop = SolidColor(Color(0xFFF4F5F7)),
    accent = Color(0xFF00875A), accent2 = Color(0xFF00875A),
    cardFill = Color(0xFFFFFFFF), cardBorder = Color(0xFFE6E8EC), barFill = Color(0xFFFFFFFF),
)

val LocalVimanaColors = staticCompositionLocalOf { CalmDark }

// Calm light and dark schemes. Primary is the single green accent.
private val Light = lightColorScheme(
    primary = Color(0xFF00875A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F5EC),
    onPrimaryContainer = Color(0xFF00391F),
    secondary = Color(0xFF5F6670),
    secondaryContainer = Color(0xFFEEF0F3),
    onSecondaryContainer = Color(0xFF1B1F24),
    background = Color(0xFFF4F5F7),
    onBackground = Color(0xFF15181D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15181D),
    surfaceVariant = Color(0xFFF1F2F4),
    onSurfaceVariant = Color(0xFF5F6670),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFAFB),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F2F4),
    surfaceContainerHighest = Color(0xFFE6E8EC),
    outline = Color(0xFFCDD1D7),
    outlineVariant = Color(0xFFE6E8EC),
    error = Color(0xFFD63B3B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF3DDC97),
    onPrimary = Color(0xFF00210F),
    primaryContainer = Color(0xFF1B2B24),
    onPrimaryContainer = Color(0xFFC6F6DD),
    secondary = Color(0xFFA3A9B3),
    secondaryContainer = Color(0xFF23272E),
    onSecondaryContainer = Color(0xFFE2E5E9),
    tertiary = Color(0xFF8AB4FF),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFECEEF1),
    surface = Color(0xFF15181D),
    onSurface = Color(0xFFECEEF1),
    surfaceVariant = Color(0xFF20242B),
    onSurfaceVariant = Color(0xFFA3A9B3),
    surfaceContainerLowest = Color(0xFF0B0D10),
    surfaceContainerLow = Color(0xFF13161A),
    surfaceContainer = Color(0xFF181B21),
    surfaceContainerHigh = Color(0xFF20242B),
    surfaceContainerHighest = Color(0xFF2A2E36),
    outline = Color(0xFF3A3F48),
    outlineVariant = Color(0xFF23272E),
    error = Color(0xFFFF7A7A),
)

private val Amoled = Dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF060708),
    surfaceContainer = Color(0xFF101215),
    surfaceContainerHigh = Color(0xFF181B21),
    surfaceContainerHighest = Color(0xFF23272E),
    surfaceVariant = Color(0xFF181B21),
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
    val colors = when (mode) { ThemeMode.LIGHT -> LightFinance; ThemeMode.DARK -> CalmDark; ThemeMode.AMOLED -> AmoledFinance }
    CompositionLocalProvider(LocalVimanaColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = VimanaTypography, shapes = VimanaShapes, content = content)
    }
}
