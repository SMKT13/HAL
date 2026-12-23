package `in`.smkt.vimana.ui.common

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** CSV files are small; anything larger is almost surely the wrong file and is refused before it fills memory. */
const val MAX_CSV_BYTES = 10L * 1024 * 1024

/** Reads a text file chosen by the owner, off the screen thread, refusing files over [max] bytes. */
suspend fun readCsv(resolver: ContentResolver, uri: Uri, max: Long = MAX_CSV_BYTES): String = withContext(Dispatchers.IO) {
    val stream = resolver.openInputStream(uri) ?: throw IOException("Could not open the file")
    stream.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw IOException("The file is too large for a CSV import")
            out.write(buf, 0, n)
        }
        out.toByteArray().decodeToString()
    }
}

private const val BUFFER = 64 * 1024

/**
 * Where a chosen file is read or written. It belongs to the activity, not the screen: after a long pick the app lock
 * removes the screen just as the file arrives, and a screen's own scope would drop the work.
 */
@Composable
fun rememberFileScope(): CoroutineScope {
    val screen = rememberCoroutineScope()
    return (LocalActivity.current as? ComponentActivity)?.lifecycleScope ?: screen
}

/**
 * A "choose a CSV file" launcher. The file is read in the background; [onText] gets its text on the screen thread,
 * and [onError] a plain message if it could not be read.
 */
@Composable
fun rememberCsvPicker(onError: (String) -> Unit = {}, onText: (String) -> Unit): ManagedActivityResultLauncher<Array<String>, Uri?> {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberFileScope()
    return rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    onText(readCsv(resolver, uri))
                } catch (e: IOException) {
                    onError(e.message ?: "Could not read the file")
                }
            }
        }
    }
}
