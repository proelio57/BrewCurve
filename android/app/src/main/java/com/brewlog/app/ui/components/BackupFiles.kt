package com.brewlog.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.brewlog.app.LocalContainer
import com.brewlog.app.data.DataImporter
import com.brewlog.app.domain.tr
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lets the user pick a backup, recipe or Beanconqueror file, imports it and says what was added. Returns the function
 * that opens the file picker. Call it at the top of a screen, not in a list item: an item that scrolled away misses the result.
 */
@Composable
fun rememberFileImport(): () -> Unit {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            result = try {
                withContext(Dispatchers.IO) {
                    val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }
                    DataImporter.importData(bytes, container.repository, container.presets).message
                }
            } catch (e: Exception) {
                tr("Import failed: {error}", "error" to (e.localizedMessage ?: tr("Unknown error")))
            }
        }
    }
    result?.let { message ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text(tr("Import")) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { result = null }) { Text(tr("OK")) } },
        )
    }
    return { picker.launch("*/*") }
}

/** Saves everything as one backup file where the user wants it. Returns the function that asks for the place. */
@Composable
fun rememberBackupExport(): () -> Unit {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Written straight into a file: as shared text, a backup over about 1 MB (photos, curves) made Android end the app.
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    val json = DataImporter.exportBackup(container.repository)
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(json.toByteArray()) }
                }
                tr("Backup saved")
            } catch (e: Exception) {
                tr("Backup failed: {error}", "error" to (e.localizedMessage ?: tr("Unknown error")))
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    return { saver.launch("brewcurve-backup-${LocalDate.now()}.json") }
}
