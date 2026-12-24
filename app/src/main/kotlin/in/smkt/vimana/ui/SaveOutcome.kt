package `in`.smkt.vimana.ui

import kotlinx.coroutines.CancellationException

/**
 * Runs one database write and returns what to tell the owner: [success], or why nothing was saved. A failure (for example
 * a storage error) is shown instead of crashing the app; nothing is half-written because each write is one transaction.
 */
suspend fun saveOutcome(success: String, block: suspend () -> Unit): String =
    runCatching { block() }.fold({ success }) { e ->
        if (e is CancellationException) throw e
        "Not saved: ${e.message ?: e.javaClass.simpleName}"
    }
