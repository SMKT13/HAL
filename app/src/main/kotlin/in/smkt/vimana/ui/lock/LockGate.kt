package `in`.smkt.vimana.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import `in`.smkt.vimana.ui.common.ErrorText

/**
 * Shows [content] only when the app is unlocked. While locked, the content is not composed at all, so nothing private
 * (open dialogs included) is on screen or readable by other apps; its saved state is kept for after the unlock.
 *
 * @param enabled the setting, or null while it is still being read, when nothing is shown
 * @param hasScreenLock false when the phone no longer has a PIN; the lock is then skipped, because nothing could open it
 */
@Composable
fun LockGate(
    enabled: Boolean?,
    lock: AppLock,
    hasScreenLock: () -> Boolean,
    error: String?,
    onUnlock: () -> Unit,
    content: @Composable () -> Unit,
) {
    val saved = rememberSaveableStateHolder()
    val closed = enabled == true && lock.locked
    val canUnlock = remember(closed) { !closed || hasScreenLock() }
    when {
        enabled == null -> Surface(Modifier.fillMaxSize()) {}
        closed && canUnlock -> LockScreen(error, onUnlock)
        else -> saved.SaveableStateProvider("app") { content() }
    }
}

@Composable
private fun LockScreen(error: String?, onUnlock: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    // Ask once when the lock appears. After a cancel, the button asks again.
    LaunchedEffect(Unit) { owner.lifecycle.withResumed { onUnlock() } }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Vimana is locked", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text("Use your fingerprint or your phone's PIN.", textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { ErrorText(it) }
            Button(onClick = onUnlock) { Text("Unlock") }
        }
    }
}
