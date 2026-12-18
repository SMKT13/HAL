package `in`.smkt.vimana.ui.common

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

/** Durations kept short: motion should explain a change, never make the owner wait. */
object Motion {
    const val FAST = 180
    const val ROLL = 260
    const val FILL = 900
}

/** True when the phone's "Remove animations" (animator duration scale 0) is on; all motion here is then skipped. */
@Composable
fun reduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * A figure that rolls up when it rises and down when it falls, so a refresh shows which way it moved.
 * [value] decides the direction; [text] is what is shown. Same value, no motion.
 */
@Composable
fun RollingText(
    value: Long?, text: String, style: TextStyle, modifier: Modifier = Modifier,
    color: Color = Color.Unspecified, fontWeight: FontWeight? = null,
) {
    // One line always: a wide figure (IBM Plex Mono on a 320dp phone) shrinks to fit instead of wrapping.
    val fit = style.fontSize.takeIf { it.isSp && it.value > MIN_FIT_SP }
        ?.let { TextAutoSize.StepBased(minFontSize = MIN_FIT_SP.sp, maxFontSize = it, stepSize = 1.sp) }
    if (reduceMotion()) {
        Text(text, modifier, style = style, color = color, fontWeight = fontWeight, maxLines = 1, autoSize = fit)
        return
    }
    AnimatedContent(
        targetState = Rolling(value, text),
        // While old and new figures cross, TalkBack should hear only the new one.
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        contentAlignment = Alignment.CenterStart, label = "rolling",
        transitionSpec = { roll() },
    ) { s -> Text(s.text, style = style, color = color, fontWeight = fontWeight, maxLines = 1, autoSize = fit) }
}

private const val MIN_FIT_SP = 16f

private data class Rolling(val value: Long?, val text: String)

private fun AnimatedContentTransitionScope<Rolling>.roll(): ContentTransform {
    val a = initialState.value
    val b = targetState.value
    val up = a != null && b != null && b > a
    val down = a != null && b != null && b < a
    if (!up && !down) return noMotion()
    val sign = if (up) 1 else -1
    return (slideInVertically(tween(Motion.ROLL)) { h -> sign * h / 2 } + fadeIn(tween(Motion.ROLL)))
        .togetherWith(slideOutVertically(tween(Motion.ROLL)) { h -> -sign * h / 2 } + fadeOut(tween(Motion.ROLL)))
        .using(SizeTransform(clip = true))
}

private fun noMotion() = EnterTransition.None togetherWith ExitTransition.None

/** Grows from 0 to [target] the first time it is shown, then follows changes. Instant when motion is reduced. */
@Composable
fun fillIn(target: Float): State<Float> {
    val still = reduceMotion()
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    return animateFloatAsState(
        if (started || still) target else 0f,
        animationSpec = if (still) tween(0) else tween(Motion.FILL),
        label = "fill",
    )
}
