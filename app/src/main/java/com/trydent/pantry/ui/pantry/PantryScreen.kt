package com.trydent.pantry.ui.pantry

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryLocation
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.ui.common.LocalDockOnTop
import com.trydent.pantry.ui.common.Prefs
import com.trydent.pantry.ui.common.Scaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StatusFilter(val label: String) { ALL("All"), LOW("Low"), OUT("Out") }

private fun PantryLocation.label() = when (this) {
    PantryLocation.PANTRY -> "Pantry"; PantryLocation.FRIDGE -> "Fridge"; PantryLocation.FREEZER -> "Freezer"
    PantryLocation.SPICES -> "Spices"; PantryLocation.OTHER -> "Other"
}

private fun PantryStatus.label() = when (this) {
    PantryStatus.IN_STOCK -> "In stock"; PantryStatus.LOW -> "Low"; PantryStatus.OUT -> "Out"
}

private fun PantryStatus.next() = when (this) {
    PantryStatus.IN_STOCK -> PantryStatus.LOW; PantryStatus.LOW -> PantryStatus.OUT; PantryStatus.OUT -> PantryStatus.IN_STOCK
}

private class EditorState(val item: PantryItem, val isNew: Boolean)

/**
 * The Pantry tab. The camera button in its header opens a menu with the scanning screens: [onScanBarcodes],
 * [onScanPhoto] and [onScanReceipt] (each entry only shows when its hook is non-null).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantryScreen(
    modifier: Modifier = Modifier, onScanReceipt: (() -> Unit)? = null, onScanBarcodes: (() -> Unit)? = null,
    onScanPhoto: (() -> Unit)? = null, onAsk: (() -> Unit)? = null,
) {
    val repo = PantryApp.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx.applicationContext) }
    val pantry by repo.pantry.collectAsState()
    val recipes by repo.recipes.collectAsState()
    val staplesDismissed by prefs.staplesCardDismissed.collectAsState(true)
    val snackbar = remember { SnackbarHostState() }

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    var quick by rememberSaveable { mutableStateOf("") }
    var editor by remember { mutableStateOf<EditorState?>(null) }
    var menu by remember { mutableStateOf(false) }
    var scanMenu by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun settle() { focus.clearFocus(); keyboard?.hide() }
    // The quick-add field would otherwise regain focus (and the keyboard) when the editor sheet goes away.
    var editorWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(editor) {
        if (editor != null) editorWasOpen = true
        else if (editorWasOpen) { editorWasOpen = false; kotlinx.coroutines.delay(250); settle() }
    }

    // Autocomplete source: ingredient names across the recipes (parsed off the main thread).
    val names by produceState(emptyList<String>(), recipes) { value = withContext(Dispatchers.Default) { PantryOps.ingredientNames(recipes) } }
    val suggestions = remember(quick, names, pantry) { PantryOps.suggest(quick, names + pantry.map { it.name }, pantry) }

    val q = query.trim().lowercase()
    val lowOut = pantry.filter { it.status != PantryStatus.IN_STOCK }
    val shown = pantry.filter {
        (filter == StatusFilter.ALL || (filter == StatusFilter.LOW && it.status == PantryStatus.LOW) || (filter == StatusFilter.OUT && it.status == PantryStatus.OUT)) &&
            (q.isEmpty() || it.name.lowercase().contains(q) || it.note.lowercase().contains(q))
    }
    val grouped = shown.groupBy { it.location }

    fun say(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }
    fun quickAdd() {
        val t = quick.trim()
        if (t.isEmpty()) return
        quick = ""
        val d = PantryOps.parseDraft(t)
        val existing = pantry.firstOrNull { PantryMatch.key(it.name) == PantryMatch.key(d.name) }
        scope.launch {
            if (existing != null) {
                repo.savePantryItems(listOf(existing.copy(status = PantryStatus.IN_STOCK, quantity = d.quantity ?: existing.quantity, unit = d.unit ?: existing.unit)))
                say("${existing.name} is already in the pantry; marked in stock")
            } else repo.savePantryItems(listOf(PantryOps.newItem(d.name, d.location, quantity = d.quantity, unit = d.unit)))
        }
    }
    fun delete(item: PantryItem) {
        scope.launch {
            repo.deletePantryItems(listOf(item.id))
            val r = snackbar.showSnackbar("Removed ${item.name}", "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) repo.savePantryItems(listOf(item))
        }
    }
    fun toGrocery(items: List<PantryItem>) {
        scope.launch {
            val n = PantryOps.addToGrocery(repo, items)
            say(if (n == 0) "Already on the grocery list" else "Added $n item${if (n == 1) "" else "s"} to the grocery list")
        }
    }

    Scaffold(modifier, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxSize()
                    .padding(top = pad.calculateTopPadding(), start = pad.calculateStartPadding(dir), end = pad.calculateEndPadding(dir)),
            ) {
                Row(Modifier.padding(start = 20.dp, end = 4.dp, top = if (LocalDockOnTop.current) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Pantry", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    if (onScanBarcodes != null || onScanPhoto != null || onScanReceipt != null) Box {
                        IconButton(onClick = { scanMenu = true }) { Icon(Icons.Default.PhotoCamera, "Scan") }
                        DropdownMenu(scanMenu, { scanMenu = false }) {
                            if (onScanBarcodes != null) DropdownMenuItem(
                                text = { Text("Scan barcodes") }, leadingIcon = { Icon(Icons.Default.QrCodeScanner, null) },
                                onClick = { scanMenu = false; onScanBarcodes() },
                            )
                            if (onScanPhoto != null) DropdownMenuItem(
                                text = { Text("Photo of food") }, leadingIcon = { Icon(Icons.Default.PhotoCamera, null) },
                                onClick = { scanMenu = false; onScanPhoto() },
                            )
                            if (onScanReceipt != null) DropdownMenuItem(
                                text = { Text("Scan receipt") }, leadingIcon = { Icon(Icons.Default.ReceiptLong, null) },
                                onClick = { scanMenu = false; onScanReceipt() },
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Add low & out items to grocery list") }, enabled = lowOut.isNotEmpty(),
                                leadingIcon = { Icon(Icons.Default.AddShoppingCart, null) },
                                onClick = { menu = false; toGrocery(lowOut) },
                            )
                        }
                    }
                }
                if (onAsk != null) Card(
                    onClick = onAsk, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.RestaurantMenu, null)
                        Column(Modifier.weight(1f)) {
                            Text("What can I make?", style = MaterialTheme.typography.titleMedium)
                            Text("Recipes from what you have", style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Default.ChevronRight, null)
                    }
                }
                OutlinedTextField(
                    quick, { quick = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), singleLine = true,
                    placeholder = { Text("Add an item, e.g. 2 cans crushed tomatoes") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { quickAdd() }),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = {
                                val d = PantryOps.parseDraft(quick)
                                editor = EditorState(PantryOps.newItem(d.name, d.location, quantity = d.quantity, unit = d.unit), true); quick = ""
                            }, enabled = quick.isNotBlank()) { Icon(Icons.Default.Tune, "Add with details") }
                            IconButton(onClick = ::quickAdd, enabled = quick.isNotBlank()) { Icon(Icons.Default.Add, "Add item") }
                        }
                    },
                )
                if (suggestions.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions, key = { it }) { s ->
                        SuggestionChip(onClick = { quick = ""; scope.launch { PantryOps.parseDraft(s).let { d -> repo.savePantryItems(listOf(PantryOps.newItem(d.name, d.location))) } } },
                            label = { Text(s) }, icon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) })
                    }
                }
                if (pantry.isNotEmpty()) {
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), singleLine = true, shape = CircleShape,
                        placeholder = { Text("Search pantry") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") } },
                    )
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusFilter.entries.forEach { f ->
                            val n = when (f) {
                                StatusFilter.ALL -> null
                                StatusFilter.LOW -> pantry.count { it.status == PantryStatus.LOW }
                                StatusFilter.OUT -> pantry.count { it.status == PantryStatus.OUT }
                            }
                            FilterChip(filter == f, { filter = f }, label = { Text(if (n != null && n > 0) "${f.label} ($n)" else f.label) })
                        }
                    }
                }

                LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = pad.calculateBottomPadding() + 24.dp)) {
                    if (pantry.isEmpty() && !staplesDismissed) item(key = "staples") {
                        StaplesCard(
                            onAdd = { scope.launch { val n = PantryOps.addCommonStaples(repo); prefs.setStaplesCardDismissed(true); say("Added $n staples") } },
                            onDismiss = { scope.launch { prefs.setStaplesCardDismissed(true) } },
                        )
                    }
                    if (pantry.isEmpty()) item(key = "empty") {
                        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Kitchen, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text("Your pantry is empty", style = MaterialTheme.typography.titleLarge)
                            Text("Add what you have on hand and recipes will show what you can make.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (shown.isEmpty()) item(key = "none") {
                        Text("Nothing matches.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(32.dp))
                    }
                    PantryLocation.entries.forEach { loc ->
                        val list = grouped[loc].orEmpty()
                        if (list.isEmpty()) return@forEach
                        val open = loc.name !in collapsed || q.isNotEmpty()
                        item(key = "h-${loc.name}") {
                            Row(
                                Modifier.fillMaxWidth().clickable { collapsed = if (loc.name in collapsed) collapsed - loc.name else collapsed + loc.name }
                                    .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${loc.label()} (${list.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) "Collapse" else "Expand",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (open) items(
                            list.sortedWith(compareBy({ it.status == PantryStatus.OUT }, { it.name.lowercase() })),
                            key = { it.id },
                        ) { item ->
                            PantryRow(
                                item,
                                onCycle = { scope.launch { repo.savePantryItems(listOf(item.copy(status = item.status.next()))) } },
                                onEdit = { editor = EditorState(item, false) },
                                onDelete = { delete(item) },
                                onGrocery = { toGrocery(listOf(item)) },
                            )
                        }
                    }
                }
            }
        }
    }

    editor?.let { st ->
        PantryEditor(
            st, onDismiss = { editor = null; settle() },
            onSave = { item -> editor = null; settle(); scope.launch { repo.savePantryItems(listOf(item)) } },
            onDelete = { editor = null; settle(); delete(st.item) },
        )
    }
}

@Composable
private fun StaplesCard(onAdd: () -> Unit, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Start with the basics?", style = MaterialTheme.typography.titleMedium)
            Text("Add common staples like salt, oil, flour, sugar, butter and eggs, then remove what you don't keep.",
                style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdd) { Text("Add common staples") }
                TextButton(onClick = onDismiss) { Text("No thanks") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PantryRow(item: PantryItem, onCycle: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onGrocery: () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        if (it != SwipeToDismissBoxValue.Settled) { onDelete(); true } else false
    })
    SwipeToDismissBox(
        state,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = if (state.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd) {
                Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        val out = item.status == PantryStatus.OUT
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).heightIn(min = 56.dp)
                .clickable(onClickLabel = "Edit", onClick = onEdit).padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp).alpha(if (out) 0.55f else 1f)) {
                Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOf(PantryOps.quantityText(item.quantity, item.unit), item.note, if (item.staple) "staple" else "")
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (out) IconButton(onClick = onGrocery) { Icon(Icons.Default.AddShoppingCart, "Add ${item.name} to grocery list") }
            StatusPill(item.status, onCycle)
        }
    }
}

@Composable
private fun StatusPill(status: PantryStatus, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (status) {
        PantryStatus.IN_STOCK -> cs.secondaryContainer to cs.onSecondaryContainer
        PantryStatus.LOW -> cs.tertiaryContainer to cs.onTertiaryContainer
        PantryStatus.OUT -> cs.surfaceContainerHighest to cs.error
    }
    // 48dp tall touch target around a compact pill.
    Box(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Change status", onClick = onClick).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Text(status.label(), style = MaterialTheme.typography.labelLarge, color = fg,
            modifier = Modifier.background(bg, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PantryEditor(st: EditorState, onDismiss: () -> Unit, onSave: (PantryItem) -> Unit, onDelete: () -> Unit) {
    val item = st.item
    var name by remember { mutableStateOf(item.name) }
    var location by remember { mutableStateOf(item.location) }
    var locTouched by remember { mutableStateOf(!st.isNew) }
    var status by remember { mutableStateOf(item.status) }
    var qty by remember { mutableStateOf(item.quantity?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty()) }
    var unit by remember { mutableStateOf(item.unit.orEmpty()) }
    var note by remember { mutableStateOf(item.note) }
    var staple by remember { mutableStateOf(item.staple) }

    fun save() {
        var n = name.trim()
        if (n.isEmpty()) return
        var q = qty.trim().replace(',', '.').toDoubleOrNull()
        var u = unit.trim().ifEmpty { null }
        if (st.isNew && q == null && u == null) {
            val d = PantryOps.parseDraft(n)
            if (d.quantity != null) { n = d.name; q = d.quantity; u = d.unit }
        }
        onSave(item.copy(name = n, key = PantryMatch.key(n), location = location, status = status, quantity = q, unit = u, note = note.trim(), staple = staple))
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (st.isNew) "Add to pantry" else "Edit item", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(name, { name = it; if (!locTouched) location = PantryOps.guessLocation(it) }, Modifier.fillMaxWidth(),
                label = { Text("Name") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
            Text("Where", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PantryLocation.entries.forEach { l -> FilterChip(location == l, { location = l; locTouched = true }, label = { Text(l.label()) }) }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                PantryStatus.entries.forEachIndexed { i, s ->
                    SegmentedButton(status == s, { status = s }, SegmentedButtonDefaults.itemShape(i, PantryStatus.entries.size)) { Text(s.label()) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(qty, { qty = it }, Modifier.weight(1f), label = { Text("Quantity") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next))
                OutlinedTextField(unit, { unit = it }, Modifier.weight(1f), label = { Text("Unit") }, placeholder = { Text("can, cup, lb") }, singleLine = true)
            }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, singleLine = true)
            Row(Modifier.fillMaxWidth().clickable { staple = !staple }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Staple", style = MaterialTheme.typography.bodyLarge)
                    Text("Always assumed on hand; never counted as missing.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(staple, { staple = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (!st.isNew) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(onClick = ::save, enabled = name.isNotBlank()) { Text("Save") }
            }
        }
    }
}
