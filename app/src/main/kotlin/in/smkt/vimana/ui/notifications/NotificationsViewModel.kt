package `in`.smkt.vimana.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.smkt.vimana.AppContainer
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import `in`.smkt.vimana.core.market.MarketKeys

class NotificationsViewModel(private val c: AppContainer) : ViewModel() {
    val items = c.database.notifications().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val unread = c.database.notifications().observeUnread().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    fun markAllRead() = viewModelScope.launch { c.database.notifications().markAllRead() }
    /** Latest stored HAL spot quote, for the small ticker in the top bar. */
    val spot = c.database.market().observeQuotes()
        .map { q -> q.firstOrNull { it.instrumentKey == MarketKeys.SPOT } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** NIFTY 50 for the foot of the tablet sidebar. Read only. */
    val nifty = c.database.market().observeQuotes()
        .map { q -> q.firstOrNull { it.instrumentKey == MarketKeys.NIFTY_50 } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
