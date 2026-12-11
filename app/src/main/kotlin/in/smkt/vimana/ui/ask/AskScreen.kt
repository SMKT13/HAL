package `in`.smkt.vimana.ui.ask

import androidx.compose.runtime.Composable
import `in`.smkt.vimana.ui.common.EmptyState

@Composable
fun AskScreen() {
    EmptyState(
        "Ask Vimana",
        "Ask questions about HAL, your positions and your hedge. Answers will use only data held in the app; nothing is sent outside your device without your consent.",
    )
}
