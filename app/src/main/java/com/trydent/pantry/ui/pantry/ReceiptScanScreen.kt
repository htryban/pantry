package com.trydent.pantry.ui.pantry

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.ai.*
import com.trydent.pantry.core.receipt.Product
import com.trydent.pantry.core.receipt.ProductLookup
import com.trydent.pantry.core.receipt.ProductLookupException
import com.trydent.pantry.core.receipt.ReceiptCleanup
import com.trydent.pantry.core.receipt.ReceiptItem
import com.trydent.pantry.core.receipt.ReceiptOcr
import com.trydent.pantry.core.receipt.ReceiptParser
import com.trydent.pantry.ui.ai.friendlyAiError
import com.trydent.pantry.ui.common.Prefs
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.centerPad
import com.trydent.pantry.ui.common.deleteCapture
import com.trydent.pantry.ui.common.loadJpeg
import com.trydent.pantry.ui.common.recompress
import com.trydent.pantry.ui.common.rememberPhotoCapture
import com.trydent.pantry.ui.common.showCameraDenied
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class ReceiptLine(val item: ReceiptItem, val checked: Boolean)

private sealed interface ReceiptStage {
    data object Choose : ReceiptStage
    data object Working : ReceiptStage
    /** [aiFailed]: the AI pass can be tried again. */
    data class Review(val notice: String?, val found: Int = 0, val asked: Int = 0, val aiFailed: Boolean = false) : ReceiptStage
    data class Done(val message: String) : ReceiptStage
    data class Failed(val message: String) : ReceiptStage
}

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

    var stage by remember { mutableStateOf<ReceiptStage>(ReceiptStage.Choose) }
    val rows = remember { mutableStateListOf<ReceiptLine>() }
    var rawText by remember { mutableStateOf("") }
    var showRaw by remember { mutableStateOf(false) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    val aiOn = config.isConfigured
    // What the scan came up with, to tell whether the user has changed anything since, and its products, for a second AI try.
    var scanned by remember { mutableStateOf<List<ReceiptItem>>(emptyList()) }
    var products by remember { mutableStateOf<Map<String, Product>?>(null) }

    fun process(uri: Uri, retryAi: Boolean = false) {
        if (!retryAi) products = null
        // A photo we took is temporary: the one before it is no longer needed.
        if (lastUri != uri) deleteCapture(ctx, lastUri)
        lastUri = uri
        progress = "Reading the receipt..."
        stage = ReceiptStage.Working
        scope.launch {
            val lines = try { ReceiptOcr.recognize(ctx, uri) } catch (e: Exception) {
                stage = ReceiptStage.Failed("Couldn't read that image: ${e.message ?: "unknown error"}"); return@launch
            }
            rawText = lines.joinToString("\n")
            if (lines.none { it.isNotBlank() }) { stage = ReceiptStage.Failed("Couldn't read any items. Try a flatter, well-lit photo."); return@launch }
            val vocab = withContext(Dispatchers.Default) { PantryOps.ingredientNames(repo.recipes.value) + repo.pantry.value.map { it.name } }
            val parsed = withContext(Dispatchers.Default) { ReceiptParser.parse(lines, vocab) }
            val chef = if (aiOn && useAi) Ai.clientFor(config)?.let { PantryChef(it) } else null
            val res = ReceiptCleanup.run(
                parsed,
                lookup = if (useBarcodes) { codes -> products ?: run { progress = "Looking up barcodes..."; ProductLookup().find(codes).also { products = it } } } else null,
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
                val why = if (e is AiException) friendlyAiError(e.failure) else "AI cleanup failed."
                notices.add(why + if (res.foundCount > 0) " Items the barcodes didn't identify show the receipt's own wording." else " Showing the basic reading instead.")
            }
            if (res.aiEmpty) notices.add("The AI found no items, so this is the basic reading.")
            val notice = notices.joinToString("\n").ifEmpty { null }
            if (items.isEmpty()) { stage = ReceiptStage.Failed("Couldn't read any items. Try a flatter, well-lit photo."); return@launch }
            rows.clear(); rows.addAll(items.map { ReceiptLine(it, it.defaultSelected) })
            scanned = items
            stage = ReceiptStage.Review(notice, res.foundCount, res.askedCount, aiFailed = res.aiError != null)
        }
    }

    val takePhoto = rememberPhotoCapture("receipt", onDenied = { scope.launch { snackbar.showCameraDenied(ctx) } }) { process(it) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) process(uri) }

    val checkedCount = rows.count { it.checked }
    fun leave() { deleteCapture(ctx, lastUri); lastUri = null; onBack() }
    BackHandler(onBack = ::leave)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("Scan receipt") },
                navigationIcon = { IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
        bottomBar = {
            if (stage is ReceiptStage.Review) Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { stage = ReceiptStage.Choose }) { Text("Rescan") }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = checkedCount > 0, onClick = {
                        val plan = ReceiptMerge.plan(rows.filter { it.checked }.map { it.item }, repo.pantry.value)
                        scope.launch {
                            repo.savePantryItems(plan.updated + plan.created)
                            deleteCapture(ctx, lastUri); lastUri = null
                            stage = ReceiptStage.Done(plan.summary())
                        }
                    }) { Text("Add $checkedCount to pantry") }
                }
            }
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val side = centerPad(maxWidth, 720.dp)
            when (val st = stage) {
                ReceiptStage.Choose -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.ReceiptLong, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Add groceries from a receipt", style = MaterialTheme.typography.titleLarge)
                    Text("Lay it flat in good light. Text is read on this phone; you review everything before it's added.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = takePhoto) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Take photo") }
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
                ReceiptStage.Working -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(progress)
                }
                is ReceiptStage.Failed -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(st.message, style = MaterialTheme.typography.bodyLarge)
                    if (rawText.isNotBlank()) Text(rawText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { stage = ReceiptStage.Choose }) { Text("Try again") }
                        lastUri?.let { u -> OutlinedButton(onClick = { process(u) }) { Text("Retry this image") } }
                    }
                }
                is ReceiptStage.Done -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(st.message, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::leave) { Text("Done") }
                        OutlinedButton(onClick = { stage = ReceiptStage.Choose }) { Text("Scan another") }
                    }
                }
                is ReceiptStage.Review -> LazyColumn(
                    contentPadding = PaddingValues(start = side + 8.dp, end = side + 8.dp, bottom = 24.dp),
                ) {
                    st.notice?.let { n -> item("notice") { Text(n, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.tertiary) } }
                    // Trying again replaces the list, so it is only offered while nothing has been changed.
                    if (st.aiFailed && rows.map { it.item } == scanned && rows.all { it.checked == it.item.defaultSelected }) item("again") {
                        TextButton(onClick = { lastUri?.let { process(it, retryAi = true) } }) { Text("Try the AI again") }
                    }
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
                        ScanRow(
                            name = it.name, onName = { n -> rows[i] = ReceiptLine(it.copy(name = n), row.checked) },
                            location = it.location, onLocation = { l -> rows[i] = ReceiptLine(it.copy(location = l), row.checked) },
                            details = listOf(PantryOps.quantityText(it.quantity, it.unit), it.size).filter { s -> s.isNotBlank() }.joinToString(" · "),
                            raw = it.raw, checked = row.checked, onChecked = { c -> rows[i] = ReceiptLine(it, c) },
                        )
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
