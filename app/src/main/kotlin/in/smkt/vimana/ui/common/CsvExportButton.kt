package `in`.smkt.vimana.ui.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Saves a CSV through the system file picker (choose Drive, Downloads, etc.). [build] runs only once a file is chosen. */
@Composable
fun CsvExportButton(label: String, fileName: String, build: () -> String) {
    val ctx = LocalContext.current
    var result by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        result = runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(build().toByteArray(Charsets.UTF_8)) } ?: error("Could not open the file")
            "Saved $fileName"
        }.getOrElse { "Not saved: ${it.message ?: it.javaClass.simpleName}" }
    }
    TextButton(onClick = { launcher.launch(fileName) }) { Text(label) }
    result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
