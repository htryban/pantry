package com.trydent.pantry.ui.imports

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.importer.PaprikaImporter
import com.trydent.pantry.ui.common.fileRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PaprikaImportState internal constructor(val start: () -> Unit, val offer: (Uri) -> Unit)

/** Returns a handle whose [PaprikaImportState.start] opens the file picker; progress/summary dialogs render here. */
@Composable
fun rememberPaprikaImport(): PaprikaImportState {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }   // progress text
    var summary by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Uri?>(null) }
    fun run(uri: Uri) {
        status = "Reading file..."
        scope.launch {
            summary = try {
                val items = withContext(Dispatchers.IO) {
                    PaprikaImporter.read(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
                }
                status = "Saving ${items.size} recipes..."
                fileRepo.importRecipes(items.map { Triple(it.recipe, it.photoJpeg, it.categoryNames) })
                val n = items.size
                "Imported $n recipe${if (n == 1) "" else "s"}"
            } catch (e: Throwable) {
                "Import failed: ${e.message ?: "unreadable file"}"
            }
            status = null
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run(uri)
    }
    confirm?.let { u ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Import recipes?") },
            text = { Text("Add the recipes from this Paprika export to Pantry?") },
            confirmButton = { TextButton(onClick = { confirm = null; run(u) }) { Text("Import") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
    status?.let {
        AlertDialog(onDismissRequest = {}, confirmButton = {}, title = { Text("Importing from Paprika") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it)
            }
        })
    }
    summary?.let {
        AlertDialog(onDismissRequest = { summary = null }, title = { Text("Paprika import") }, text = { Text(it) },
            confirmButton = { TextButton(onClick = { summary = null }) { Text("OK") } })
    }
    return remember { PaprikaImportState({ picker.launch(arrayOf("*/*")) }, { confirm = it }) }
}
