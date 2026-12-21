package `in`.smkt.vimana.ui.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.ui.notifications.NotificationsViewModel
import `in`.smkt.vimana.ui.common.EmptyState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun NotificationsScreen(factory: ViewModelProvider.Factory) {
    val vm: NotificationsViewModel = viewModel(factory = factory)
    val items by vm.items.collectAsStateWithLifecycle()
    // Everything shown here counts as read once the screen is left; turning the phone is not leaving.
    val activity = androidx.activity.compose.LocalActivity.current
    OnLeave(changingConfig = { activity?.isChangingConfigurations == true }, onLeave = vm::markAllRead)
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.of("Asia/Kolkata")) }
    if (items.isEmpty()) {
        EmptyState(
            "No notifications yet",
            "Stop-loss, T1 and T2 alerts for your open trade plans, and news from the last day, appear here. Alerts only inform; Vimana never trades.",
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items, key = { it.id }) { n ->
            Card(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                colors = CardDefaults.cardColors(
                    containerColor = if (!n.read) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                ),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        kindLabel(n.kind) + " · " +
                            fmt.format(Instant.ofEpochMilli(n.atMillis)) + " IST" + if (!n.read) " · new" else "",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(n.title, style = MaterialTheme.typography.bodyMedium)
                    Text(n.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Runs [onLeave] when this leaves the screen, but not when the activity is only being recreated (rotation, theme). */
@Composable
internal fun OnLeave(changingConfig: () -> Boolean, onLeave: () -> Unit) {
    DisposableEffect(Unit) { onDispose { if (!changingConfig()) onLeave() } }
}

/** The tag above each alert. Price alerts used to show as "News". */
internal fun kindLabel(kind: String): String = when (kind) {
    "PLAN_EXIT" -> "Plan alert"
    `in`.smkt.vimana.data.AlertRepository.PRICE_ALERT -> "Price alert"
    `in`.smkt.vimana.data.AlertRepository.TREND_ALERT -> "Trend signal"
    else -> "News"
}
