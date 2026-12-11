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
import androidx.compose.ui.graphics.Color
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
)

private val DarkFinance = VimanaColors(
    gain = Color(0xFF3DD68C), loss = Color(0xFFFF6B6B), neutral = Color(0xFF9AA4B2),
    warning = Color(0xFFFFB74D), stale = Color(0xFFFFB74D),
    gainSoft = Color(0xFF3DD68C).copy(alpha = 0.14f), lossSoft = Color(0xFFFF6B6B).copy(alpha = 0.14f),
    isLight = false,
)

private val LightFinance = VimanaColors(
    gain = Color(0xFF0A8F5C), loss = Color(0xFFD93A3A), neutral = Color(0xFF6B7280),
    warning = Color(0xFFB45309), stale = Color(0xFFB45309),
    gainSoft = Color(0xFFE6F6EE), lossSoft = Color(0xFFFDECEC),
    isLight = true,
)

val LocalVimanaColors = staticCompositionLocalOf { DarkFinance }

// Brand: deep navy and the logo's cyan trail.
private val Light = lightColorScheme(
    primary = Color(0xFF0B5FA5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F0FB),
    onPrimaryContainer = Color(0xFF0A2A47),
    secondary = Color(0xFF51606F),
    secondaryContainer = Color(0xFFEDF1F5),
    onSecondaryContainer = Color(0xFF1B2733),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFF3F5F8),
    onSurfaceVariant = Color(0xFF5B6472),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFBFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF5F7FA),
    surfaceContainerHighest = Color(0xFFEEF1F5),
    outline = Color(0xFFD1D6DE),
    outlineVariant = Color(0xFFE8EBF0),
    error = Color(0xFFD93A3A),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF4FC3F7),
    onPrimary = Color(0xFF00243A),
    primaryContainer = Color(0xFF12324A),
    onPrimaryContainer = Color(0xFFCDE8FA),
    secondary = Color(0xFFB0BEC5),
    secondaryContainer = Color(0xFF1E2A36),
    onSecondaryContainer = Color(0xFFDCE6EF),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE6E9EE),
    surface = Color(0xFF0F1115),
    onSurface = Color(0xFFE6E9EE),
    surfaceVariant = Color(0xFF1E232B),
    onSurfaceVariant = Color(0xFFA9B2BF),
    surfaceContainerLowest = Color(0xFF0B0D10),
    surfaceContainerLow = Color(0xFF13161B),
    surfaceContainer = Color(0xFF171B21),
    surfaceContainerHigh = Color(0xFF1E232B),
    surfaceContainerHighest = Color(0xFF262C35),
    outline = Color(0xFF3A424E),
    outlineVariant = Color(0xFF252B33),
    error = Color(0xFFFF6B6B),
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

private val VimanaTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 34.sp, letterSpacing = (-0.5).sp, fontFeatureSettings = "tnum"),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.Medium),
    )
}

private val VimanaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** Tabular figures keep columns of numbers aligned. */
val NumberStyle = TextStyle(fontFamily = FontFamily.Default, fontFeatureSettings = "tnum")

fun ThemeMode.isLight() = this == ThemeMode.LIGHT

@Composable
fun VimanaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val scheme = when (mode) { ThemeMode.LIGHT -> Light; ThemeMode.DARK -> Dark; ThemeMode.AMOLED -> Amoled }
    CompositionLocalProvider(LocalVimanaColors provides if (mode.isLight()) LightFinance else DarkFinance) {
        MaterialTheme(colorScheme = scheme, typography = VimanaTypography, shapes = VimanaShapes, content = content)
    }
}
