package `in`.smkt.vimana.ui.common

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the extra tools are shown (Settings, "Show extra tools"; 1.13.0). Off hides the Ideas tab, Today's idea card
 * and Market's Defence peers, Financials and Shareholding cards. Defaults to true so screens tested on their own show
 * everything; the app provides the stored setting.
 */
val LocalShowExtras = staticCompositionLocalOf { true }
