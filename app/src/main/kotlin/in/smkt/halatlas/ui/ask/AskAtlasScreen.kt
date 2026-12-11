package `in`.smkt.halatlas.ui.ask

import androidx.compose.runtime.Composable
import `in`.smkt.halatlas.ui.common.EmptyState

@Composable
fun AskAtlasScreen() {
    EmptyState(
        "Ask Atlas",
        "Ask questions about HAL, your positions and your hedge. Answers will use only data held in the app; nothing is sent outside your device without your consent.",
    )
}
