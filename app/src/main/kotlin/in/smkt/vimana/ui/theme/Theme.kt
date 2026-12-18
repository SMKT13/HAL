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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.R
import `in`.smkt.vimana.data.settings.ThemeMode

/**
 * Colours with financial meaning. Gain and loss also differ in lightness so they stay
 * distinguishable for red-green colour-vision deficiencies; text always adds a +/− sign too.
 */
@Immutable
data class VimanaColors(
    val gain: Color, val loss: Color, val neutral: Color, val warning: Color, val stale: Color,
    /** Indicator lines and informational accents (sky blue in the desk look). */
    val info: Color,
    /** Soft tinted backgrounds for gain/loss pills. */
    val gainSoft: Color, val lossSoft: Color,
    val isLight: Boolean,
    /** Screen ground, accent (both ends equal in the flat look), card fill and its hairline border. */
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

// HAL Equity Desk look (owner's choice, 2026-12-18): Tailwind slate ground, bordered slate cards,
// emerald gain, red loss, sky for indicators, amber for warnings and selection. No gradients or glow.
private val SlateDark = VimanaColors(
    gain = Color(0xFF34D399), loss = Color(0xFFF87171), neutral = Color(0xFF94A3B8),
    warning = Color(0xFFFBBF24), stale = Color(0xFFFBBF24), info = Color(0xFF38BDF8),
    gainSoft = Color(0xFF022C22), lossSoft = Color(0xFF450A0A),
    isLight = false,
    backdrop = SolidColor(Color(0xFF020617)),
    accent = Color(0xFF34D399), accent2 = Color(0xFF34D399),
    cardFill = Color(0xFF0F172A), cardBorder = Color(0xFF1E293B), barFill = Color(0xFF020617),
)

// AMOLED: pure black ground for battery, darker cards, same hairlines.
private val SlateAmoled = SlateDark.copy(
    backdrop = SolidColor(Color.Black),
    cardFill = Color(0xFF070B16), barFill = Color.Black,
)

// Slate light: white cards with slate hairlines on a near-white ground. Gain, loss and warning use the
// deeper shades that pass 4.5:1 on white.
private val SlateLight = VimanaColors(
    gain = Color(0xFF047857), loss = Color(0xFFDC2626), neutral = Color(0xFF475569),
    warning = Color(0xFFB45309), stale = Color(0xFFB45309), info = Color(0xFF0369A1),
    gainSoft = Color(0xFFD1FAE5), lossSoft = Color(0xFFFEE2E2),
    isLight = true,
    backdrop = SolidColor(Color(0xFFF8FAFC)),
    accent = Color(0xFF047857), accent2 = Color(0xFF047857),
    cardFill = Color(0xFFFFFFFF), cardBorder = Color(0xFFE2E8F0), barFill = Color(0xFFFFFFFF),
)

val LocalVimanaColors = staticCompositionLocalOf { SlateDark }

// Primary is the main button: white on dark themes, slate-900 on light, as on the desk.
private val Light = lightColorScheme(
    primary = Color(0xFF0F172A),
    onPrimary = Color(0xFFF8FAFC),
    primaryContainer = Color(0xFFE2E8F0),
    onPrimaryContainer = Color(0xFF0F172A),
    secondary = Color(0xFF475569),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF1F5F9),
    onSecondaryContainer = Color(0xFF0F172A),
    tertiary = Color(0xFF0369A1),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F5F9),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF8FAFC),
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF1E293B),
    onPrimaryContainer = Color(0xFFF8FAFC),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF082F49),
    background = Color(0xFF020617),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0F172A),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF020617),
    surfaceContainerLow = Color(0xFF0B1222),
    surfaceContainer = Color(0xFF0F172A),
    surfaceContainerHigh = Color(0xFF1E293B),
    surfaceContainerHighest = Color(0xFF334155),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
)

private val Amoled = Dark.copy(
    background = Color.Black,
    surface = Color(0xFF070B16),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF04070F),
    surfaceContainer = Color(0xFF070B16),
    surfaceContainerHigh = Color(0xFF151E30),
    surfaceContainerHighest = Color(0xFF263347),
    surfaceVariant = Color(0xFF151E30),
)

/** Body and labels: DM Sans. */
val DmSans = FontFamily(
    Font(R.font.dm_sans_regular, FontWeight.Normal),
    Font(R.font.dm_sans_medium, FontWeight.Medium),
    Font(R.font.dm_sans_semibold, FontWeight.SemiBold),
    Font(R.font.dm_sans_bold, FontWeight.Bold),
)

/** Headings and titles: Plus Jakarta Sans (500 to 700; lighter requests use 500). */
val JakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
)

/** Every number: IBM Plex Mono (400 to 600; bold requests use 600), so figures line up like a terminal. */
val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

// Headings in Plus Jakarta Sans, body and labels in DM Sans, tabular figures on every style.
private val VimanaTypography = Typography().let { t ->
    fun TextStyle.head() = copy(fontFamily = JakartaSans, fontFeatureSettings = TNUM)
    fun TextStyle.body() = copy(fontFamily = DmSans, fontFeatureSettings = TNUM)
    Typography(
        displayLarge = t.displayLarge.head(), displayMedium = t.displayMedium.head(),
        displaySmall = t.displaySmall.head().copy(fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = (-1).sp),
        headlineLarge = t.headlineLarge.head(), headlineMedium = t.headlineMedium.head(),
        headlineSmall = t.headlineSmall.head().copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleLarge = t.titleLarge.head().copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = t.titleMedium.head().copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        titleSmall = t.titleSmall.head().copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.body(),
        bodyMedium = t.bodyMedium.body().copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = t.bodySmall.body(),
        labelLarge = t.labelLarge.body(),
        labelMedium = t.labelMedium.body().copy(fontWeight = FontWeight.Medium),
        labelSmall = t.labelSmall.body(),
    )
}

private const val TNUM = "tnum"

// Desk corners: 6dp tags, 8 to 10dp controls, 12dp cards.
private val VimanaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

/** Numbers in IBM Plex Mono with tabular figures, so columns of prices, Greeks and P&L line up. */
val NumberStyle = TextStyle(fontFamily = PlexMono, fontFeatureSettings = "tnum")

fun ThemeMode.isLight() = this == ThemeMode.LIGHT

@Composable
fun VimanaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val scheme = when (mode) { ThemeMode.LIGHT -> Light; ThemeMode.DARK -> Dark; ThemeMode.AMOLED -> Amoled }
    val colors = when (mode) { ThemeMode.LIGHT -> SlateLight; ThemeMode.DARK -> SlateDark; ThemeMode.AMOLED -> SlateAmoled }
    CompositionLocalProvider(LocalVimanaColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = VimanaTypography, shapes = VimanaShapes, content = content)
    }
}
