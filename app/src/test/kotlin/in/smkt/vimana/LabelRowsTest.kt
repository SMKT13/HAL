package `in`.smkt.vimana

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import `in`.smkt.vimana.core.signals.BriefingInputs
import `in`.smkt.vimana.core.signals.InputItem
import `in`.smkt.vimana.ui.common.ValueRow
import `in`.smkt.vimana.ui.signals.InputsCard
import `in`.smkt.vimana.ui.signals.keepItemsTogether
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Label/value rows on narrow phones. In 1.6.1 a long value ("Defence peers", "Your open positions") squeezed its label
 * into a column one letter wide, so the label wrapped letter by letter under the value. Labels must stay readable:
 * one line, never overlapping the value; short values stay on the label's line, long ones move under it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; legacy graphics gives every glyph a fake width
class LabelRowsTest {
    @get:Rule val rule = createComposeRule()

    private val inputs = BriefingInputs(listOf(
        InputItem("NIFTY 50", "+0.42%", "Last price vs previous close", null),
        InputItem("Defence peers", "BEL +0.19%, BDL −0.73%, MAZDOCK −0.63%, SOLARINDS +0.50%, COCHINSHIP −0.41%", "Each peer", null),
        InputItem("Your open positions", "HAL FUT 29 DEC +300, HAL 4400 PE 29 DEC +300, HAL 5000 PE 25 JAN +150",
            "Open legs from your recorded trades", null, private = true),
    ), 0.42, 2, 5)

    private fun show() = rule.setContent {
        MaterialTheme {
            Column(Modifier.padding(16.dp)) {
                InputsCard(inputs, marketOpen = false)
                ValueRow("Max loss if every stop is hit before charges", "−₹1,23,45,678 (−12.4% of the recovery gap)")
                ValueRow("Open P&L", "+₹4,250")
            }
        }
    }

    private fun box(text: String): DpRect = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    /** Briefing input values are shown with each list item kept on one line. */
    private fun shown(v: String) = keepItemsTogether(v)

    /** One line of bodyMedium is about 20dp; a squeezed label was hundreds of dp tall. */
    private fun assertReadable(label: String, value: String) {
        val l = box(label)
        val v = box(value)
        assertTrue("$label wraps: ${l.bottom - l.top}", l.bottom - l.top < 30.dp)
        assertTrue("$label squeezed: ${l.right - l.left}", l.right - l.left > 40.dp)
        val beside = l.right <= v.left
        val below = l.bottom <= v.top
        assertTrue("$label overlaps its value: $l vs $v", beside || below)
    }

    private fun checkAll() {
        show()
        assertReadable("Defence peers", shown("BEL +0.19%, BDL −0.73%, MAZDOCK −0.63%, SOLARINDS +0.50%, COCHINSHIP −0.41%"))
        assertReadable("Your open positions", shown("HAL FUT 29 DEC +300, HAL 4400 PE 29 DEC +300, HAL 5000 PE 25 JAN +150"))
        assertReadable("Max loss if every stop is hit before charges", "−₹1,23,45,678 (−12.4% of the recovery gap)")
        assertReadable("NIFTY 50", "+0.42%")
        // Each position stays whole on its line: three lines for three positions, none split in the middle.
        val positions = box(shown("HAL FUT 29 DEC +300, HAL 4400 PE 29 DEC +300, HAL 5000 PE 25 JAN +150"))
        assertTrue("positions take ${positions.bottom - positions.top}", positions.bottom - positions.top < 70.dp)
        assertReadable("Open P&L", "+₹4,250")
        // Short values stay beside their label, at the end of the row.
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val nifty = box("NIFTY 50")
        val niftyValue = box("+0.42%")
        assertEquals(nifty.top.value, niftyValue.top.value, 2f)
        assertTrue(niftyValue.right > root.right - 60.dp)
        // Long values go under the label and start where it starts.
        val peers = box("Defence peers")
        val peersValue = box(shown("BEL +0.19%, BDL −0.73%, MAZDOCK −0.63%, SOLARINDS +0.50%, COCHINSHIP −0.41%"))
        assertTrue(peersValue.top >= peers.bottom)
        assertEquals(peers.left.value, peersValue.left.value, 1f)
    }

    @Config(qualifiers = "w320dp-h700dp")
    @Test fun narrowPhone() = checkAll()

    @Config(qualifiers = "w393dp-h852dp")
    @Test fun usualPhone() = checkAll()

    @Config(qualifiers = "w600dp-h900dp")
    @Test fun tablet() = checkAll()
}
