package `in`.smkt.vimana.ui.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Saves a CSV through the system file picker (choose Drive, Downloads, etc.). [build] runs only once a file is chosen. */
@Composable
fun CsvExportButton(label: String, fileName: String, build: () -> String) {
    val resolver = LocalContext.current.contentResolver
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        result = "Saving…"
        // Building and writing a long CSV happens in the background so the screen never freezes.
        scope.launch {
            result = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val text = build()
                    (resolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("Could not open the file"))
                        .use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
                "Saved $fileName"
            } catch (e: java.io.IOException) {
                "Not saved: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }
    TextButton(onClick = { launcher.launch(fileName) }) { Text(label) }
    result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
