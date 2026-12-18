package `in`.smkt.vimana

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.common.PillTabs
import `in`.smkt.vimana.ui.common.RollingText
import `in`.smkt.vimana.ui.common.SectionCard
import `in`.smkt.vimana.ui.theme.NumberStyle
import `in`.smkt.vimana.ui.theme.VimanaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The 1.7.0 desk look uses wider fonts (IBM Plex Mono for figures). On a 320dp phone a card title once wrapped to a few
 * letters per line beside its caption, and the recovery figure broke over two lines. Both must stay readable.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement
@Config(qualifiers = "w320dp-h700dp")
class DeskLookTest {
    @get:Rule val rule = createComposeRule()

    private fun box(text: String): DpRect = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    @Test fun cardTitleIsNotSqueezedByItsCaption() {
        rule.setContent {
            VimanaTheme(ThemeMode.DARK) {
                Column(Modifier.padding(16.dp)) {
                    SectionCard("Futures & options", trailing = "Expiry 2027-01-07 · Sample · 18 Dec, 10:15") { Text("Body") }
                    SectionCard("Overview", trailing = "2 open") { Text("Body 2") }
                }
            }
        }
        val title = box("Futures & options")
        assertTrue("title wraps: ${title.bottom - title.top}", title.bottom - title.top < 34.dp)
        assertTrue("title squeezed: ${title.right - title.left}", title.right - title.left > 100.dp)
        // A long caption moves under the title; a short one stays on the title's line.
        val caption = box("Expiry 2027-01-07 · Sample · 18 Dec, 10:15")
        assertTrue("caption overlaps title", caption.top >= title.bottom)
        val short = box("2 open")
        val overview = box("Overview")
        assertTrue("short caption left its title's line", short.top < overview.bottom)
    }

    @Test fun bigFigureStaysOnOneLine() {
        rule.setContent {
            VimanaTheme(ThemeMode.DARK) {
                Box(Modifier.width(110.dp)) {
                    RollingText(15_974_000L, "₹1,59,740", MaterialTheme.typography.headlineMedium.merge(NumberStyle))
                }
            }
        }
        // The rolling wrapper carries the text for TalkBack; its bounds are the shown figure's.
        val figure = rule.onNodeWithText("₹1,59,740").getUnclippedBoundsInRoot()
        assertTrue("figure wraps: ${figure.bottom - figure.top}", figure.bottom - figure.top < 40.dp)
        assertTrue("figure overflows: ${figure.right - figure.left}", figure.right - figure.left <= 110.dp)
    }

    @Test fun segmentedControlSelects() {
        rule.setContent {
            VimanaTheme(ThemeMode.LIGHT) {
                var picked by remember { mutableStateOf("Positions") }
                PillTabs(listOf("Positions", "Risk", "Plans", "Journal"), picked, { it }, { picked = it })
            }
        }
        rule.onNodeWithText("Positions").assertIsSelected()
        rule.onNodeWithText("Journal").performClick()
        rule.onNodeWithText("Journal").assertIsSelected()
        val journal = box("Journal")
        assertTrue("label wraps: ${journal.bottom - journal.top}", journal.bottom - journal.top < 24.dp)
    }
}
