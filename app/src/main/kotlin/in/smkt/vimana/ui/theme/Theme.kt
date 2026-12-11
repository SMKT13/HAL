package `in`.smkt.vimana.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import `in`.smkt.vimana.data.settings.ThemeMode

/** Colours with financial meaning, chosen to stay distinguishable for common colour-vision deficiencies. */
@Immutable
data class VimanaColors(val gain: Color, val loss: Color, val neutral: Color, val warning: Color, val stale: Color)

val LocalVimanaColors = staticCompositionLocalOf { VimanaColors(Color(0xFF4CC38A), Color(0xFFFF6B6B), Color(0xFF9AA4B2), Color(0xFFFFB74D), Color(0xFFFFB74D)) }

private val Dark = darkColorScheme(
    primary = Color(0xFF4FC3F7),
    onPrimary = Color(0xFF00243A),
    primaryContainer = Color(0xFF12324A),
    onPrimaryContainer = Color(0xFFCDE8FA),
    secondary = Color(0xFFB0BEC5),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE6E9EE),
    surface = Color(0xFF0F1115),
    onSurface = Color(0xFFE6E9EE),
    surfaceVariant = Color(0xFF1E232B),
    onSurfaceVariant = Color(0xFFB4BCC8),
    surfaceContainer = Color(0xFF171B21),
    surfaceContainerHigh = Color(0xFF1E232B),
    surfaceContainerLow = Color(0xFF13161B),
    outline = Color(0xFF3A424E),
    outlineVariant = Color(0xFF2A3039),
    error = Color(0xFFFF6B6B),
)

private val Amoled = Dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainer = Color(0xFF0B0C0E),
    surfaceContainerLow = Color(0xFF060708),
    surfaceContainerHigh = Color(0xFF121418),
    surfaceVariant = Color(0xFF121418),
)

private val VimanaTypography = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp),
    )
}

/** Tabular figures keep columns of numbers aligned. */
val NumberStyle = TextStyle(fontFamily = FontFamily.Default, fontFeatureSettings = "tnum")

@Composable
fun VimanaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (mode == ThemeMode.AMOLED) Amoled else Dark,
        typography = VimanaTypography,
        content = content,
    )
}
