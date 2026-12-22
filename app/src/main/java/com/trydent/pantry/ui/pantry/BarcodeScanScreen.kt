package com.trydent.pantry.ui.pantry

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.receipt.Barcode
import com.trydent.pantry.core.receipt.ProductLookup
import com.trydent.pantry.core.receipt.ProductLookupException
import com.trydent.pantry.core.receipt.ProductMemory
import com.trydent.pantry.core.receipt.ReceiptItem
import com.trydent.pantry.core.receipt.RememberedProduct
import com.trydent.pantry.core.receipt.ScanGate
import com.trydent.pantry.model.PantryLocation
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.buzz
import com.trydent.pantry.ui.common.centerPad
import com.trydent.pantry.ui.common.openAppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

private enum class Phase { LOOKUP, FOUND, UNKNOWN, STORE, FAILED }

/** One scanned package. The fields are state because the lookup fills them in while the user may already be typing. */
@Stable
private class ScanItem(val id: Int, val ean: String) {
    var name by mutableStateOf("")
    var size by mutableStateOf("")
    var place by mutableStateOf(PantryLocation.PANTRY)
    var count by mutableIntStateOf(1)
    var phase by mutableStateOf(Phase.LOOKUP)
    var failure by mutableStateOf<String?>(null)
    /** The user typed the name / moved it: that wins over a late lookup result and is remembered for next time. */
    var nameEdited by mutableStateOf(false)
    var placeEdited by mutableStateOf(false)
    val edited get() = nameEdited || placeEdited
    var job: Job? = null

    fun asItem() = ReceiptItem(name = name.trim(), quantity = count.toDouble(), size = size, location = place)
}

private sealed interface BarcodeStage {
    /** Camera on: one package after another, nothing to tap in between. */
    data object Scan : BarcodeStage
    /** Camera off: check names, amounts and places, then add them all. */
    data object Review : BarcodeStage
    data class Done(val message: String) : BarcodeStage
}

private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val OFF_URL = "https://world.openfoodfacts.org"

/**
 * Point the camera at one package after another: the phone buzzes for each barcode and lists it (name looked up in
 * Open Food Facts, or from names the user typed before). "Done" ends the scanning and opens the list for review,
 * where the user fixes what's wrong and adds everything to the pantry in one tap.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BarcodeScanScreen(onBack: () -> Unit) {
    val repo = PantryApp.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val snackbar = remember { SnackbarHostState() }
    val pantry by repo.pantry.collectAsState()

    val rows = remember { mutableStateListOf<ScanItem>() }
    var stage by remember { mutableStateOf<BarcodeStage>(BarcodeStage.Scan) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var cameraProblem by remember { mutableStateOf<String?>(null) }
    var overlay by remember { mutableStateOf<String?>(null) }
    var overlayTick by remember { mutableIntStateOf(0) }
    var nextId by remember { mutableIntStateOf(1) }
    val gate = remember { ScanGate() }
    val lookup = remember { ProductLookup() }
    val memory = remember { ProductMemory(File(ctx.applicationContext.filesDir, "product_names.json")) }
    val limiter = remember { Semaphore(2) }

    // ---- camera permission
    fun cameraGranted() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(cameraGranted()) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) permanentlyDenied = ctx.findActivity()?.let { !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } ?: true
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = cameraGranted() }

    // ---- lookups: remembered names first, then Open Food Facts, two at a time
    fun fill(row: ScanItem, name: String, size: String, place: PantryLocation) {
        // A name typed while the lookup ran wins; clearing it again lets the found one in.
        if (!row.nameEdited || row.name.isBlank()) { row.name = name; row.nameEdited = false }
        if (!row.placeEdited) row.place = place
        row.size = size
        row.phase = Phase.FOUND
    }
    fun startLookup(row: ScanItem) {
        row.phase = Phase.LOOKUP; row.failure = null
        row.job?.cancel()
        row.job = scope.launch {
            if (Barcode.isStoreLabel(row.ean)) { row.phase = Phase.STORE; return@launch }
            limiter.withPermit {
                val known = withContext(Dispatchers.IO) { memory.get(row.ean) }
                if (known != null) { fill(row, known.name, known.size, known.location); return@withPermit }
                try {
                    val p = lookup.read(row.ean)
                    if (p != null) fill(row, p.name, p.size, p.location) else row.phase = Phase.UNKNOWN
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ProductLookupException) {
                    row.phase = Phase.FAILED; row.failure = e.message
                } catch (e: Exception) {
                    row.phase = Phase.FAILED; row.failure = "Couldn't look this up."
                }
            }
        }
    }
    fun flash(text: String) { overlay = text; overlayTick++ }
    LaunchedEffect(overlayTick) { if (overlay != null) { delay(1600); overlay = null } }

    val accepting = stage is BarcodeStage.Scan && granted && !confirmDiscard
    fun onCode(code: String) {
        if (!gate.offer(code, accepting)) return
        ctx.buzz()   // as soon as the code is read: the name lookup no longer needs the camera
        val existing = rows.firstOrNull { it.ean == code }
        if (existing != null) {
            existing.count++
            flash("${existing.name.ifBlank { "Scanned again" }}  x${existing.count}")
            return
        }
        val row = ScanItem(nextId++, code)
        rows.add(0, row)
        flash("Got it. Next one!")
        startLookup(row)
    }
    fun remove(row: ScanItem) {
        row.job?.cancel(); rows.remove(row)
        if (rows.isEmpty() && stage is BarcodeStage.Review) stage = BarcodeStage.Scan
    }
    /** To the review list, items that need a name first. */
    fun review() {
        val (nameless, fine) = rows.partition { it.name.isBlank() && it.phase != Phase.LOOKUP }
        rows.clear(); rows.addAll(nameless + fine)
        stage = BarcodeStage.Review
    }

    val named = rows.filter { it.name.isNotBlank() }
    val hints = ReceiptMerge.hints(rows.map { it.asItem() }, pantry, add = true, included = { rows[it].name.isNotBlank() })

    fun addAll() {
        val chosen = rows.filter { it.name.isNotBlank() }
        if (chosen.isEmpty()) return
        val plan = ReceiptMerge.plan(chosen.map { it.asItem() }, repo.pantry.value, add = true, source = "barcode")
        scope.launch {
            repo.savePantryItems(plan.updated + plan.created)
            val remember = chosen.filter { it.edited && !Barcode.isStoreLabel(it.ean) }
                .map { RememberedProduct(it.ean, it.name.trim(), it.size, it.place) }
            if (remember.isNotEmpty()) withContext(Dispatchers.IO) { memory.remember(remember) }
            chosen.forEach { it.job?.cancel() }
            rows.removeAll(chosen)
            stage = BarcodeStage.Done(plan.summary("updated ${plan.updated.size} you already had"))
        }
    }

    fun leave() {
        when {
            stage is BarcodeStage.Review -> stage = BarcodeStage.Scan
            stage is BarcodeStage.Scan && rows.isNotEmpty() -> confirmDiscard = true
            else -> onBack()
        }
    }
    BackHandler(onBack = ::leave)

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard ${rows.size} scanned item${if (rows.size == 1) "" else "s"}?") },
        text = { Text("They haven't been added to your pantry yet.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; rows.forEach { it.job?.cancel() }; onBack() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep") } },
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text(if (stage is BarcodeStage.Review) "Check your items" else "Scan barcodes") },
                navigationIcon = { IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val st = stage) {
                    is BarcodeStage.Done -> Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.CheckCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(st.message, style = MaterialTheme.typography.titleMedium)
                        if (rows.isNotEmpty()) Text("${rows.size} without a name ${if (rows.size == 1) "wasn't" else "weren't"} added.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onBack) { Text("Done") }
                            if (rows.isNotEmpty()) OutlinedButton(onClick = { stage = BarcodeStage.Review }) { Text(if (rows.size == 1) "Name it" else "Name them") }
                            OutlinedButton(onClick = { gate.reset(); stage = BarcodeStage.Scan }) { Text("Scan more") }
                        }
                    }
                    BarcodeStage.Review -> ReviewList(
                        Modifier.fillMaxSize(), rows, hints, onRemove = ::remove, onRetry = ::startLookup,
                        onOpenSource = { runCatching { uriHandler.openUri(OFF_URL) } },
                    )
                    BarcodeStage.Scan -> if (!granted) PermissionNeeded(permanentlyDenied) {
                        if (permanentlyDenied) openAppSettings(ctx) else ask.launch(Manifest.permission.CAMERA)
                    } else BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = maxWidth >= 600.dp
                        val areaHeight = maxHeight
                        val camera: @Composable (Modifier) -> Unit = { m ->
                            CameraPane(m, ::onCode, { cameraProblem = it }, overlay, showHint = rows.isEmpty())
                        }
                        val list: @Composable (Modifier) -> Unit = { m ->
                            ScannedList(m, rows, cameraProblem, onRemove = ::remove, onOpenSource = { runCatching { uriHandler.openUri(OFF_URL) } })
                        }
                        if (wide) Row(Modifier.fillMaxSize()) {
                            camera(Modifier.weight(1f).fillMaxHeight().padding(12.dp))
                            list(Modifier.weight(1f).fillMaxHeight())
                        } else Column(Modifier.fillMaxSize()) {
                            camera(Modifier.fillMaxWidth().height(areaHeight * 0.55f).padding(horizontal = 12.dp, vertical = 8.dp))
                            list(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
            val scanning = stage is BarcodeStage.Scan && granted
            if (scanning || stage is BarcodeStage.Review) Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (scanning) {
                        val total = rows.sumOf { it.count }
                        Text(if (total == 0) "" else "$total scanned. Keep going, or tap Done.", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(enabled = rows.isNotEmpty(), onClick = ::review) { Text("Done") }
                    } else {
                        TextButton(onClick = { stage = BarcodeStage.Scan }) { Text("Scan more") }
                        val unnamed = rows.size - named.size
                        Text(if (unnamed > 0) "$unnamed still without a name" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(enabled = named.isNotEmpty(), onClick = ::addAll) { Text("Add ${named.size} to pantry") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionNeeded(permanent: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.QrCodeScanner, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Pantry needs the camera to read barcodes. Nothing is recorded; each barcode is read on this phone.", textAlign = TextAlign.Center)
        Button(onClick = onClick) { Text(if (permanent) "Open settings" else "Allow camera") }
    }
}

@Composable
private fun CameraPane(modifier: Modifier, onCode: (String) -> Unit, onProblem: (String) -> Unit, overlay: String?, showHint: Boolean) {
    val onDark = Color.White
    val scrim = Color.Black.copy(alpha = 0.6f)
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
        BarcodeCamera(onCode, onProblem, Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.Center).fillMaxWidth(0.8f).fillMaxHeight(0.5f).border(2.dp, onDark.copy(alpha = 0.85f), RoundedCornerShape(16.dp)))
        if (overlay != null) Text(overlay, Modifier.align(Alignment.TopCenter).padding(12.dp).background(scrim, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp), color = onDark)
        if (showHint) Text("Point the camera at a barcode", Modifier.align(Alignment.BottomCenter).padding(12.dp).background(scrim, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp), color = onDark)
    }
}

/** What has been scanned so far, newest first: just enough to see that it worked, or to drop a mistake. */
@Composable
private fun ScannedList(modifier: Modifier, rows: List<ScanItem>, problem: String?, onRemove: (ScanItem) -> Unit, onOpenSource: () -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(rows.size) { if (rows.isNotEmpty()) state.animateScrollToItem(0) }
    LazyColumn(modifier, state = state, contentPadding = PaddingValues(start = 20.dp, end = 8.dp, bottom = 16.dp)) {
        problem?.let { p -> item("problem") { Text(p, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) } }
        if (rows.isEmpty()) item("empty") {
            Column(Modifier.padding(top = 8.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Scan one item after another. The phone buzzes when it has one, so you can go straight to the next. Tap Done at the end to check the list.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Each barcode number is looked up in Open Food Facts, a free public database, to find the product name. Nothing else is sent.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(rows, key = { it.id }) { r ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val name = r.name.ifBlank {
                    when (r.phase) {
                        Phase.LOOKUP -> "Looking it up..."
                        Phase.STORE -> "Store label, name it at the end"
                        Phase.FAILED -> "Couldn't look it up, name it at the end"
                        else -> "Not in the database, name it at the end"
                    }
                }
                Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (r.name.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                if (r.count > 1) Text("x${r.count}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                if (r.phase == Phase.LOOKUP) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                IconButton(onClick = { onRemove(r) }) { Icon(Icons.Default.Close, "Remove ${r.name.ifBlank { "this item" }}") }
            }
        }
        item("source") { SourceCredit(onOpenSource, Modifier.padding(vertical = 12.dp)) }
    }
}

@Composable
private fun SourceCredit(onClick: () -> Unit, modifier: Modifier = Modifier) = Text(
    "Product names from Open Food Facts", Modifier.clickable(onClick = onClick).then(modifier),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
)

/** The scanned items with everything editable. */
@Composable
private fun ReviewList(
    modifier: Modifier, rows: List<ScanItem>, hints: List<String?>,
    onRemove: (ScanItem) -> Unit, onRetry: (ScanItem) -> Unit, onOpenSource: () -> Unit,
) = BoxWithConstraints(modifier) {
    val side = centerPad(maxWidth, 720.dp)
    LazyColumn(contentPadding = PaddingValues(start = side + 8.dp, end = side + 8.dp, bottom = 16.dp)) {
        item("hint") {
            Text("Tap a name to fix it, or the place to move it. Then add them all.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(rows.size, key = { rows[it].id }) { i ->
            val r = rows[i]
            ScanRow(
                name = r.name, onName = { r.name = it; r.nameEdited = true },
                location = r.place, onLocation = { r.place = it; r.placeEdited = true },
                details = r.size,
                placeholder = when (r.phase) {
                    Phase.LOOKUP -> "Looking it up..."
                    Phase.FOUND -> null
                    Phase.UNKNOWN -> "Not in the database. What is it?"
                    Phase.STORE -> "Store label. What is it?"
                    Phase.FAILED -> "What is it?"
                },
                count = r.count, onCount = { r.count = it }, onRemove = { onRemove(r) },
                busy = r.phase == Phase.LOOKUP,
                status = if (r.phase == Phase.FAILED) r.failure else null,
                onRetry = if (r.phase == Phase.FAILED) ({ onRetry(r) }) else null,
                note = hints.getOrNull(i),
            )
        }
        item("source") { SourceCredit(onOpenSource, Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) }
    }
}
