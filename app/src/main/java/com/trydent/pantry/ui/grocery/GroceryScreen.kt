package com.trydent.pantry.ui.grocery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveShoppingCart
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.ui.common.LocalDockOnTop
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.fileRepo
import com.trydent.pantry.sync.keep.KeepStatus
import com.trydent.pantry.ui.pantry.PantryOps
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val aisleOrder = listOf("Produce", "Meat & Seafood", "Dairy & Eggs", "Bakery", "Pantry", "Spices",
    "Canned & Jarred", "Frozen", "Beverages", "Other")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroceryScreen(modifier: Modifier = Modifier) {
    val repo = PantryApp.repo
    val scope = rememberCoroutineScope()
    val items by repo.grocery.collectAsState()
    val files = fileRepo
    val keep by files.keep.status.collectAsState()
    val account by files.account.collectAsState()
    var refreshing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }
    val unchecked = items.filter { !it.checked }.sortedBy { it.order }
    val checked = items.filter { it.checked }.sortedBy { it.name }
    val grouped = unchecked.groupBy { it.aisle.ifBlank { "Other" } }
        .toSortedMap(compareBy({ aisleOrder.indexOf(it).let { i -> if (i < 0) 99 else i } }, { it }))

    fun add() {
        val t = text.trim()
        if (t.isEmpty()) return
        text = ""
        scope.launch { GroceryOps.addManual(repo, t) }
    }

    val canRefresh = keep != KeepStatus.Off || account != null
    /** Fetches what was added elsewhere: through Google Keep, and by other devices or the web app. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try { coroutineScope { launch { files.keep.refresh() }; launch { files.syncNow() } } } finally { refreshing = false }
        }
    }

    Scaffold(modifier, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxSize()
        .padding(top = pad.calculateTopPadding(), start = pad.calculateStartPadding(dir), end = pad.calculateEndPadding(dir))) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = if (LocalDockOnTop.current) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Grocery list", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            if (canRefresh) IconButton(onClick = ::refresh, enabled = !refreshing) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        val k = keep
        when (k) {
            is KeepStatus.Synced -> if (k.behind) "Google Keep couldn't fetch the latest changes. Try again, or open Keep." else
                "Synced with Google Keep at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(k.at))
            is KeepStatus.Problem -> "Not in sync with Google Keep: see Settings"
            else -> null
        }?.let {
            Text(it, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (checked.isNotEmpty()) Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    scope.launch {
                        val moved = PantryOps.moveCheckedToPantry(repo, checked)
                        val r = snackbar.showSnackbar("Moved ${moved.count} item${if (moved.count == 1) "" else "s"} to the pantry", "Undo")
                        if (r == SnackbarResult.ActionPerformed) PantryOps.undoMove(repo, moved)
                    }
                }) { Text("Move to pantry") }
                TextButton(onClick = { scope.launch { repo.deleteGroceryItems(checked.map { it.id }) } }) { Text("Clear checked") }
        }
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
            placeholder = { Text("Add an item, e.g. 2 lemons") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
            trailingIcon = { IconButton(onClick = ::add, enabled = text.isNotBlank()) { Icon(Icons.Default.Add, "Add item") } },
        )
        val list: @Composable () -> Unit = {
        if (items.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp).padding(bottom = pad.calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Default.ShoppingCart, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text("Nothing to buy", style = MaterialTheme.typography.titleLarge)
                Text("Add ingredients from any recipe, or type an item above.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
            grouped.forEach { (aisle, list) ->
                item(key = "h-$aisle") {
                    Text(aisle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 2.dp))
                }
                items(list, key = { it.id }) { g -> GroceryRow(g, { scope.launch { repo.saveGroceryItems(listOf(g.copy(checked = it))) } }, { scope.launch { repo.deleteGroceryItems(listOf(g.id)) } }) }
            }
            if (checked.isNotEmpty()) {
                item(key = "h-done") {
                    Text("In the cart", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 2.dp))
                }
                items(checked, key = { it.id }) { g -> GroceryRow(g, { scope.launch { repo.saveGroceryItems(listOf(g.copy(checked = it))) } }, { scope.launch { repo.deleteGroceryItems(listOf(g.id)) } }) }
            }
        }
        }
        if (canRefresh) PullToRefreshBox(refreshing, ::refresh, Modifier.fillMaxSize()) { list() } else list()
    }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroceryRow(g: GroceryItem, onChecked: (Boolean) -> Unit, onDelete: () -> Unit) {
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
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).heightIn(min = 52.dp)
                .clickable { onChecked(!g.checked) }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(g.checked, null, Modifier.padding(horizontal = 8.dp))
            Text(g.text, style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (g.checked) TextDecoration.LineThrough else null,
                color = if (g.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
    }
}
