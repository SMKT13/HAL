package `in`.smkt.vimana.data

import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs one follow-up step of a larger job (alerts after a refresh, daily P&L, ...).
 * Returns null on success, or a short "name: reason" line that the caller must show to the user.
 * Cancellation is always rethrown, so a stopped job really stops.
 */
@Suppress("TooGenericExceptionCaught") // any failure of a follow-up step must be reported, not crash the refresh
suspend fun attempt(name: String, block: suspend () -> Unit): String? =
    try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "$name: ${e.message ?: e.javaClass.simpleName}"
    }
