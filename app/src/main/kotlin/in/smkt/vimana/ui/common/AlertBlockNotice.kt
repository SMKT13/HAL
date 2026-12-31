package `in`.smkt.vimana.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import `in`.smkt.vimana.data.AlertBlock
import `in`.smkt.vimana.data.PhoneAlerts
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/** What blocks phone alerts while Vimana's own switch is on; read again each time you come back to the app. */
@Composable
fun alertBlock(switchedOn: Boolean): AlertBlock? {
    val ctx = LocalContext.current
    var block by remember { mutableStateOf(PhoneAlerts.block(ctx)) }
    LifecycleResumeEffect(ctx) {
        block = PhoneAlerts.block(ctx)
        onPauseOrDispose { }
    }
    return block.takeIf { switchedOn }
}

/** Says that Android is dropping the alerts, and opens the page where that is changed. */
@Composable
fun AlertBlockNotice(block: AlertBlock) {
    val ctx = LocalContext.current
    Text(
        when (block) {
            AlertBlock.APP -> "Android is blocking Vimana's notifications, so stop, target, price, closing and trend alerts will not reach your phone."
            AlertBlock.CHANNEL -> "The \"Trade plan alerts\" category is off in Android, " +
                "so stop, target, price, closing and trend alerts will not reach your phone."
        },
        style = MaterialTheme.typography.bodySmall, color = LocalVimanaColors.current.warning,
    )
    CardAction(onClick = { runCatching { ctx.startActivity(PhoneAlerts.settingsIntent(ctx)) } }) { Text(OPEN_ALERT_SETTINGS) }
}

const val ALERTS_BLOCKED_TITLE = "Phone alerts are blocked"
const val OPEN_ALERT_SETTINGS = "Open Android settings"
