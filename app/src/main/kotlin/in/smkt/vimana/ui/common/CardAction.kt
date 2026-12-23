package `in`.smkt.vimana.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/**
 * A text action inside a card, in the link blue and lined up with the card's text. A plain TextButton takes the primary
 * colour, which is the text colour in this theme, so it read as a sentence instead of something to tap. Dialogs keep TextButton.
 */
@Composable
fun CardAction(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) = TextButton(
    onClick, modifier, enabled,
    colors = ButtonDefaults.textButtonColors(contentColor = LocalVimanaColors.current.info),
    contentPadding = PaddingValues(start = 0.dp, end = 12.dp), content = content,
)
