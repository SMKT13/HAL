package `in`.smkt.vimana.ui.analysis

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import `in`.smkt.vimana.ui.common.SectionCollapse

/** Market cards that fold away. Titles are the cards' own titles. */
internal val COLLAPSIBLE = setOf(
    "Fundamentals", "Defence peers", "Financials", "Shareholding and order book", "Material developments",
)

/** Open when first seen: the Company page holds these alone (1.12.0). */
internal val OPEN_BY_DEFAULT = setOf("Fundamentals", "Defence peers", "Financials", "Shareholding and order book", "Material developments")

private const val PREFS = "vimana_ui"
private const val KEY = "market.open."

/** Open state of each collapsible Market card, kept on this phone between launches. Display only. */
@Composable
internal fun rememberMarketSections(): (String) -> SectionCollapse? {
    val prefs = LocalContext.current.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val open = remember { mutableStateMapOf<String, Boolean>() }
    return remember(prefs) {
        { title ->
            if (title !in COLLAPSIBLE) {
                null
            } else {
                val now = open[title] ?: prefs.getBoolean(KEY + title, title in OPEN_BY_DEFAULT)
                SectionCollapse(now) {
                    open[title] = !now
                    prefs.edit { putBoolean(KEY + title, !now) }
                }
            }
        }
    }
}
