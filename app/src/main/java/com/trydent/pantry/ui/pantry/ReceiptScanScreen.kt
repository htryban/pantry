package com.trydent.pantry.ui.pantry

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.ai.*
import com.trydent.pantry.core.receipt.ProductLookup
import com.trydent.pantry.core.receipt.ProductLookupException
import com.trydent.pantry.core.receipt.ReceiptCleanup
import com.trydent.pantry.core.receipt.ReceiptItem
import com.trydent.pantry.core.receipt.ReceiptOcr
import com.trydent.pantry.core.receipt.ReceiptParser
import com.trydent.pantry.model.PantryLocation
import com.trydent.pantry.ui.ai.friendlyAiError
import com.trydent.pantry.ui.common.Prefs
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.centerPad
import com.trydent.pantry.ui.common.loadJpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

private class Row(val item: ReceiptItem, val checked: Boolean)

private sealed interface Stage {
    data object Choose : Stage
    data object Working : Stage
    data class Review(val notice: String?, val found: Int = 0, val asked: Int = 0) : Stage
    data class Done(val message: String) : Stage
    data class Failed(val message: String) : Stage
}

private fun PantryLocation.short() = when (this) {
    PantryLocation.PANTRY -> "Pantry"; PantryLocation.FRIDGE -> "Fridge"; PantryLocation.FREEZER -> "Freezer"
    PantryLocation.SPICES -> "Spices"; PantryLocation.OTHER -> "Other"
}

private fun recompress(jpeg: ByteArray, quality: Int = 80): ByteArray = runCatching {
    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
}.getOrDefault(jpeg)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptScanScreen(onBack: () -> Unit, onAiSettings: () -> Unit) {
    val repo = PantryApp.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx.applicationContext) }
    val store = remember { AiConfigStore(ctx.applicationContext) }
    val config by store.config.collectAsState(AiConfig())
    val useAi by prefs.receiptAi.collectAsState(true)
    val useBarcodes by prefs.receiptBarcodes.collectAsState(true)
    val uriHandler = LocalUriHandler.current
    var progress by remember { mutableStateOf("Reading the receipt...") }
    val snackbar = remember { SnackbarHostState() }

    var stage by remember { mutableStateOf<Stage>(Stage.Choose) }
    val rows = remember { mutableStateListOf<Row>() }
    var rawText by remember { mutableStateOf("") }
    var showRaw by remember { mutableStateOf(false) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }
    val aiOn = config.isConfigured

    fun process(uri: Uri) {
        lastUri = uri
        progress = "Reading the receipt..."
        stage = Stage.Working
        scope.launch {
            val lines = try { ReceiptOcr.recognize(ctx, uri) } catch (e: Exception) {
                stage = Stage.Failed("Couldn't read that image: ${e.message ?: "unknown error"}"); return@launch
            }
            rawText = lines.joinToString("\n")
            if (lines.none { it.isNotBlank() }) { stage = Stage.Failed("Couldn't read any items. Try a flatter, well-lit photo."); return@launch }
            val vocab = withContext(Dispatchers.Default) { PantryOps.ingredientNames(repo.recipes.value) + repo.pantry.value.map { it.name } }
            val parsed = withContext(Dispatchers.Default) { ReceiptParser.parse(lines, vocab) }
            val chef = if (aiOn && useAi) Ai.clientFor(config)?.let { PantryChef(it) } else null
            val res = ReceiptCleanup.run(
                parsed,
                lookup = if (useBarcodes) { codes -> progress = "Looking up barcodes..."; ProductLookup().find(codes) } else null,
                aiLines = chef?.let { c -> { text -> progress = "Cleaning up with AI..."; c.parseReceipt(text, null) } },
                aiFull = chef?.let { c -> {
                    progress = "Cleaning up with AI..."
                    val jpeg = loadJpeg(ctx, uri, 1600)?.let { withContext(Dispatchers.Default) { recompress(it) } }
                    c.parseReceipt(rawText, jpeg)
                } },
            )
            val items = res.items
            val notices = ArrayList<String>()
            res.lookupError?.let { e ->
                val m = (e as? ProductLookupException)?.message ?: "Couldn't look up the barcodes."
                notices.add(if (res.foundCount > 0) m else if (chef != null && res.aiError == null && !res.aiEmpty) "$m Showing the AI reading instead." else "$m Showing the basic reading instead.")
            }
            res.aiError?.let { e ->
                notices.add(if (e is AiException) "AI cleanup failed (${friendlyAiError(e.failure)}) Showing the basic reading instead." else "AI cleanup failed. Showing the basic reading instead.")
            }
            if (res.aiEmpty) notices.add("The AI found no items, so this is the basic reading.")
            val notice = notices.joinToString("\n").ifEmpty { null }
            if (items.isEmpty()) { stage = Stage.Failed("Couldn't read any items. Try a flatter, well-lit photo."); return@launch }
            rows.clear(); rows.addAll(items.map { Row(it, it.defaultSelected) })
            stage = Stage.Review(notice, res.foundCount, res.askedCount)
        }
    }

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = captureUri
        if (ok && u != null) process(u)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) process(uri) }

    fun takePhoto() {
        runCatching {
            val f = File(ctx.cacheDir, "capture").apply { mkdirs() }.let { File(it, "receipt-${System.currentTimeMillis()}.jpg") }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            captureUri = uri
            take.launch(uri)
        }
    }

    val checkedCount = rows.count { it.checked }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("Scan receipt") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
        bottomBar = {
            if (stage is Stage.Review) Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { stage = Stage.Choose }) { Text("Rescan") }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = checkedCount > 0, onClick = {
                        val plan = ReceiptMerge.plan(rows.filter { it.checked }.map { it.item }, repo.pantry.value)
                        scope.launch {
                            repo.savePantryItems(plan.updated + plan.created)
                            stage = Stage.Done(buildString {
                                append("Added ${plan.created.size} new item${if (plan.created.size == 1) "" else "s"}")
                                if (plan.updated.isNotEmpty()) append(" and marked ${plan.updated.size} existing in stock")
                            })
                        }
                    }) { Text("Add $checkedCount to pantry") }
                }
            }
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val side = centerPad(maxWidth, 720.dp)
            when (val st = stage) {
                Stage.Choose -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.ReceiptLong, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Add groceries from a receipt", style = MaterialTheme.typography.titleLarge)
                    Text("Lay it flat in good light. Text is read on this phone; you review everything before it's added.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::takePhoto) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Take photo") }
                        FilledTonalButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Choose image")
                        }
                    }
                    Row(Modifier.fillMaxWidth().clickable { scope.launch { prefs.setReceiptBarcodes(!useBarcodes) } }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Look up barcodes")
                            Text("Sends item barcodes to Open Food Facts, a free public database, to get proper names. Skips items the receipt marks as non-food and sends nothing else from it.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(useBarcodes, { scope.launch { prefs.setReceiptBarcodes(it) } })
                    }
                    if (aiOn) Row(Modifier.fillMaxWidth().clickable { scope.launch { prefs.setReceiptAi(!useAi) } }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Clean up with AI")
                            Text(if (useBarcodes) "Sends the lines the barcodes can't identify to ${config.provider?.label}, or the whole receipt text and a small photo if no barcodes are found."
                                else "Sends the receipt text and a small copy of the photo to ${config.provider?.label}.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(useAi, { scope.launch { prefs.setReceiptAi(it) } })
                    } else TextButton(onClick = onAiSettings) { Text("Optional: set up AI to read receipts more accurately") }
                }
                Stage.Working -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(progress)
                }
                is Stage.Failed -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(st.message, style = MaterialTheme.typography.bodyLarge)
                    if (rawText.isNotBlank()) Text(rawText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { stage = Stage.Choose }) { Text("Try again") }
                        lastUri?.let { u -> OutlinedButton(onClick = { process(u) }) { Text("Retry this image") } }
                    }
                }
                is Stage.Done -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(st.message, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onBack) { Text("Done") }
                        OutlinedButton(onClick = { stage = Stage.Choose }) { Text("Scan another") }
                    }
                }
                is Stage.Review -> LazyColumn(
                    contentPadding = PaddingValues(start = side + 8.dp, end = side + 8.dp, bottom = 24.dp),
                ) {
                    st.notice?.let { n -> item("notice") { Text(n, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.tertiary) } }
                    if (st.found > 0) item("found") {
                        Text("Found ${st.found} of ${st.asked} barcodes. Product names from Open Food Facts.",
                            Modifier.clickable { runCatching { uriHandler.openUri("https://world.openfoodfacts.org") } }.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    item("hint") {
                        Text("Tick what to add. Tap a name to fix it, or the place to move it.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    itemsIndexed(rows, key = { i, _ -> i }) { i, row ->
                        val it = row.item
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                            Checkbox(row.checked, { c -> rows[i] = Row(it, c) })
                            Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                OutlinedTextField(
                                    it.name, { n -> rows[i] = Row(it.copy(name = n), row.checked) }, Modifier.fillMaxWidth(), singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                )
                                val sub = listOf(PantryOps.quantityText(it.quantity, it.unit), it.size).filter { s -> s.isNotBlank() }.joinToString(" · ")
                                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (it.raw.isNotBlank() && it.raw.lowercase() != it.name.lowercase())
                                    Text(it.raw, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                            }
                            val entries = PantryLocation.entries
                            AssistChip(
                                onClick = { rows[i] = Row(it.copy(location = entries[(entries.indexOf(it.location) + 1) % entries.size]), row.checked) },
                                label = { Text(it.location.short()) }, modifier = Modifier.padding(top = 8.dp, end = 4.dp),
                            )
                        }
                    }
                    item("raw") {
                        TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "Hide raw text" else "Show raw text") }
                        if (showRaw) Text(rawText, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
