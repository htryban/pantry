package com.trydent.pantry.ui.pantry

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.ai.*
import com.trydent.pantry.core.receipt.ReceiptItem
import com.trydent.pantry.ui.ai.friendlyAiError
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.centerPad
import com.trydent.pantry.ui.common.deleteCapture
import com.trydent.pantry.ui.common.loadJpeg
import com.trydent.pantry.ui.common.recompress
import com.trydent.pantry.ui.common.rememberPhotoCapture
import com.trydent.pantry.ui.common.showCameraDenied
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PHOTOS = 5

private class PhotoLine(val item: ReceiptItem, val checked: Boolean, val unsure: Boolean)

private sealed interface PhotoStage {
    data object Choose : PhotoStage
    data object Working : PhotoStage
    data object Review : PhotoStage
    data class Done(val message: String) : PhotoStage
    data class Failed(val message: String) : PhotoStage
}

/**
 * Photo of a pile of groceries, or of an open fridge, freezer or shelf -> the AI lists the food it sees -> the user
 * reviews the list -> pantry. Photos are sent to the chosen AI provider only when "Find food" is tapped.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhotoScanScreen(onBack: () -> Unit, onAiSettings: () -> Unit) {
    val repo = PantryApp.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { AiConfigStore(ctx.applicationContext) }
    val config by store.config.collectAsState(AiConfig())
    val pantry by repo.pantry.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val aiOn = config.isConfigured

    // Uris as strings so they survive the process being killed while the camera app is open.
    val photos = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        mutableStateListOf<String>()
    }
    var place by rememberSaveable { mutableStateOf(PhotoPlace.GROCERIES) }
    var stage by remember { mutableStateOf<PhotoStage>(PhotoStage.Choose) }
    var progress by remember { mutableStateOf("Preparing photos...") }
    val rows = remember { mutableStateListOf<PhotoLine>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var enlarged by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }

    // Photos that can't be read any more (a picked image whose access ended, a deleted capture) are dropped.
    LaunchedEffect(Unit) {
        val gone = withContext(Dispatchers.IO) {
            photos.filter { s -> runCatching { ctx.contentResolver.openInputStream(s.toUri())?.close() ?: error("none") }.isFailure }
        }
        photos.removeAll(gone)
    }

    fun say(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }
    fun addUris(list: List<Uri>) {
        val fresh = list.map { it.toString() }.distinct().filter { it !in photos }
        val room = MAX_PHOTOS - photos.size
        photos.addAll(fresh.take(room))
        if (fresh.size > room) say("Up to $MAX_PHOTOS photos at a time.")
    }
    fun discardPhotos() { photos.forEach { deleteCapture(ctx, it.toUri()) }; photos.clear() }
    fun removePhoto(s: String) { photos.remove(s); deleteCapture(ctx, s.toUri()) }

    val takePhoto = rememberPhotoCapture("food", onDenied = { scope.launch { snackbar.showCameraDenied(ctx) } }) { addUris(listOf(it)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { addUris(it) }

    fun find() {
        val chef = Ai.clientFor(config)?.let { PantryChef(it) }
        if (chef == null) { stage = PhotoStage.Failed("The AI assistant isn't set up yet."); return }
        progress = "Preparing photos..."
        stage = PhotoStage.Working
        val shown = photos.toList()
        job = scope.launch {
            try {
                // Decoding to a bitmap and re-encoding also drops the photo's EXIF data, including any location.
                val images = shown.mapNotNull { s ->
                    loadJpeg(ctx, s.toUri(), 2048)?.let { withContext(Dispatchers.Default) { recompress(it, 80) } }
                }
                if (images.isEmpty()) { stage = PhotoStage.Failed("Couldn't read those photos. Try taking them again."); return@launch }
                progress = "Looking for food..."
                val found = chef.identifyFood(images, place)
                if (found.isEmpty()) { stage = PhotoStage.Failed("Couldn't find any food in the photo. Try closer photos in better light."); return@launch }
                val lines = found.map { PhotoLine(it, it.defaultSelected, it.confidence < ReceiptItem.CONFIDENT) }
                rows.clear(); rows.addAll(lines.filter { !it.unsure } + lines.filter { it.unsure })
                stage = PhotoStage.Review
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                stage = PhotoStage.Failed(friendlyAiError(e.failure))
            } catch (e: Exception) {
                stage = PhotoStage.Failed("Something went wrong: ${e.message ?: "unknown error"}")
            }
        }
    }
    fun cancel() { job?.cancel(); job = null; stage = PhotoStage.Choose }

    val checkedCount = rows.count { it.checked }
    val addMode = place == PhotoPlace.GROCERIES
    fun leave() { job?.cancel(); discardPhotos(); onBack() }
    fun tryLeave() { if (stage is PhotoStage.Review && rows.isNotEmpty()) confirmDiscard = true else leave() }
    BackHandler(onBack = ::tryLeave)

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard ${rows.size} found item${if (rows.size == 1) "" else "s"}?") },
        text = { Text("They haven't been added to your pantry yet.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; leave() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep") } },
    )
    enlarged?.let { s ->
        Dialog(onDismissRequest = { enlarged = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { enlarged = null }, contentAlignment = Alignment.Center) {
                AsyncImage(s.toUri(), "Photo, tap to close", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("Add from a photo") },
                navigationIcon = { IconButton(onClick = ::tryLeave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
        bottomBar = {
            if (stage is PhotoStage.Review) Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { stage = PhotoStage.Choose }) { Text("Back to photos") }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = checkedCount > 0, onClick = {
                        val plan = ReceiptMerge.plan(rows.filter { it.checked }.map { it.item }, repo.pantry.value, add = addMode, source = "photo")
                        scope.launch {
                            repo.savePantryItems(plan.updated + plan.created)
                            discardPhotos()
                            rows.clear()
                            stage = PhotoStage.Done(if (addMode) plan.summary("updated ${plan.updated.size} you already had") else plan.summary())
                        }
                    }) { Text("Add $checkedCount to pantry") }
                }
            }
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val side = centerPad(maxWidth, 720.dp)
            when (val st = stage) {
                PhotoStage.Choose -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = side + 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!aiOn) {
                        Icon(Icons.Default.PhotoCamera, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Add food from a photo", style = MaterialTheme.typography.titleLarge)
                        Text("This uses the AI assistant to recognise food in your photos, so it needs an API key or a server of your own. Nothing is sent until you set it up and tap Find food.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = onAiSettings) { Text("Set up the AI assistant") }
                    } else {
                        Text("What's in the photo?", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PhotoPlace.entries.forEach { p -> FilterChip(selected = place == p, onClick = { place = p }, label = { Text(p.label) }) }
                        }
                        Text(if (addMode) "Photograph a pile of groceries, a counter or open bags. They are added to what you already have."
                            else "Photograph the open ${place.label.lowercase()}. What's in the photos replaces the amounts you have for those items.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = photos.size < MAX_PHOTOS, onClick = takePhoto) {
                                Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Take photo")
                            }
                            FilledTonalButton(enabled = photos.size < MAX_PHOTOS, onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Choose images")
                            }
                        }
                        if (photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(photos.toList(), key = { it }) { s ->
                                Box {
                                    AsyncImage(s.toUri(), "Photo to scan", Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).clickable { enlarged = s }, contentScale = ContentScale.Crop)
                                    // A 40dp corner to tap around a small round button.
                                    Box(Modifier.align(Alignment.TopEnd).size(40.dp).clickable(onClickLabel = "Remove photo") { removePhoto(s) }, contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Close, "Remove photo", Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(4.dp).size(16.dp), tint = Color.White)
                                    }
                                }
                            }
                        }
                        Text("Up to $MAX_PHOTOS photos. Several close photos work better than one from far away, and labels facing the camera help.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(enabled = photos.isNotEmpty(), onClick = ::find, modifier = Modifier.fillMaxWidth()) { Text("Find food") }
                        Text("When you tap Find food, ${photos.size.coerceAtLeast(1).let { if (it == 1) "the photo is" else "the photos are" }} sent to ${config.provider?.label}. Location data is removed first. You review everything before it's added.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                PhotoStage.Working -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(progress)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = ::cancel) { Text("Cancel") }
                }
                is PhotoStage.Failed -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(st.message, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::find) { Text("Try again") }
                        OutlinedButton(onClick = { stage = PhotoStage.Choose }) { Text("Change photos") }
                    }
                }
                is PhotoStage.Done -> Column(Modifier.padding(horizontal = side + 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(st.message, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::leave) { Text("Done") }
                        OutlinedButton(onClick = { stage = PhotoStage.Choose }) { Text("Another photo") }
                    }
                }
                PhotoStage.Review -> {
                    val hints = ReceiptMerge.hints(rows.map { it.item }, pantry, add = addMode, included = { rows[it].checked })
                    val firstUnsure = rows.indexOfFirst { it.unsure }
                    LazyColumn(contentPadding = PaddingValues(start = side + 8.dp, end = side + 8.dp, bottom = 24.dp)) {
                        item("photos") {
                            LazyRow(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(photos.toList(), key = { it }) { s ->
                                    AsyncImage(s.toUri(), "Photo, tap to enlarge", Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).clickable { enlarged = s }, contentScale = ContentScale.Crop)
                                }
                            }
                        }
                        item("hint") {
                            Text("Tick what to add. Tap a name to fix it, or the place to move it. Tap a photo to look at it.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        itemsIndexed(rows, key = { i, _ -> i }) { i, row ->
                            val it = row.item
                            Column {
                                if (i == firstUnsure) Text("Check these", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
                                ScanRow(
                                    name = it.name, onName = { n -> rows[i] = PhotoLine(it.copy(name = n), row.checked, row.unsure) },
                                    location = it.location, onLocation = { l -> rows[i] = PhotoLine(it.copy(location = l), row.checked, row.unsure) },
                                    details = it.size, raw = it.raw,
                                    checked = row.checked, onChecked = { c -> rows[i] = PhotoLine(it, c, row.unsure) },
                                    count = (it.quantity ?: 1.0).toInt().coerceAtLeast(1),
                                    onCount = { n -> rows[i] = PhotoLine(it.copy(quantity = n.toDouble()), row.checked, row.unsure) },
                                    onRemove = { rows.removeAt(i) },
                                    note = hints.getOrNull(i),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
