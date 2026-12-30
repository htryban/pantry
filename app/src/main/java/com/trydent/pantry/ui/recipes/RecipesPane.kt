package com.trydent.pantry.ui.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.core.food.RecipeMatch
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.CategoryKind
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.common.RecipeImage
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.imports.rememberPaprikaImport

enum class SortOrder(val label: String) { RECENT("Recently added"), NAME("Name"), RATING("Rating") }

/** Pure filter/sort used by the grid (JVM-testable). */
fun filterRecipes(
    all: List<Recipe>, query: String, selected: Set<String>, categories: List<Category>,
    favoritesOnly: Boolean, sort: SortOrder,
): List<Recipe> {
    val q = query.trim().lowercase()
    val groups = categories.filter { it.id in selected }.groupBy { it.kind }.mapValues { e -> e.value.map { it.id }.toSet() }
    return all.asSequence().filter { r ->
        (!favoritesOnly || r.favorite) &&
            groups.values.all { ids -> r.categoryIds.any { it in ids } } &&
            (q.isEmpty() || r.name.lowercase().contains(q) || r.sourceName.lowercase().contains(q) ||
                r.sourceUrl.lowercase().contains(q) || r.ingredients.any { it.lowercase().contains(q) })
    }.sortedWith(when (sort) {
        SortOrder.RECENT -> compareByDescending<Recipe> { maxOf(it.createdAt, 0) }.thenByDescending { it.updatedAt }
        SortOrder.NAME -> compareBy { it.name.lowercase() }
        SortOrder.RATING -> compareByDescending<Recipe> { it.rating }.thenBy { it.name.lowercase() }
    }).toList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipesPane(
    selectedId: String?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onImportUrl: () -> Unit,
    onEditCategories: () -> Unit,
    addSheet: Boolean,
    onAddSheet: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** False when the dock carries the add button itself (the card down the side). */
    showFab: Boolean = true,
) {
    val repo = PantryApp.repo
    val recipes by repo.recipes.collectAsState()
    val categories by repo.categories.collectAsState()
    val pantry by repo.pantry.collectAsState()
    val loaded by com.trydent.pantry.ui.common.fileRepo.isLoaded.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(setOf<String>()) }
    var favs by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(SortOrder.RECENT) }
    var sortMenu by remember { mutableStateOf(false) }
    val paprika = rememberPaprikaImport()
    // 0 = off, 1 = "Can make" (nothing missing), 2 = "Almost" (1-2 missing). Only offered when the pantry has items.
    var pantryFilter by rememberSaveable { mutableStateOf(0) }
    // Off the main thread: the first pass over a few hundred recipes takes a noticeable moment.
    val matches: Map<String, RecipeMatch> by produceState(emptyMap(), recipes, pantry) {
        value = if (pantry.none { it.status != com.trydent.pantry.model.PantryStatus.OUT || it.staple }) emptyMap()
        else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            PantryMatch.index(pantry).let { idx -> recipes.associate { it.id to PantryMatch.summary(it, idx) } }
        }
    }
    val shown = remember(recipes, query, selected, categories, favs, sort, pantryFilter, matches) {
        filterRecipes(recipes, query, selected, categories, favs, sort).filter { r ->
            val m = matches[r.id]
            when {
                pantryFilter == 0 || m == null -> true
                pantryFilter == 1 -> m.missing == 0 && m.total > 0
                else -> m.missing in 1..2
            }
        }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { com.trydent.pantry.update.Updater.consumeJustUpdated()?.let { snackbar.showSnackbar("Updated to Pantry $it") } }

    Scaffold(
        modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        avoidKeyboard = false,   // only a search field at the top; the add button would jump up over the results
        floatingActionButton = {
            // The empty screen has its own buttons for adding.
            if (showFab && (recipes.isNotEmpty() || !loaded)) FloatingActionButton(onClick = { onAddSheet(true) }) { Icon(Icons.Default.Add, "Add recipe") }
        },
    ) { pad ->
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        // The list runs on to the bottom (under the dock when folded); its own padding keeps the last row clear.
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding(), start = pad.calculateStartPadding(dir), end = pad.calculateEndPadding(dir))) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    query, { query = it }, Modifier.weight(1f), singleLine = true, shape = CircleShape,
                    placeholder = { Text("Search recipes") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") } },
                )
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        SortOrder.entries.forEach { s ->
                            DropdownMenuItem(text = { Text(s.label) }, onClick = { sort = s; sortMenu = false },
                                leadingIcon = { if (s == sort) Icon(Icons.Default.Check, null) })
                        }
                    }
                }
            }
            com.trydent.pantry.ui.settings.UpdatePill(Modifier.padding(start = 16.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 6.dp)) {
                item {
                    FilterChip(favs, { favs = !favs }, label = { Text("Favorites") },
                        leadingIcon = { Icon(if (favs) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, Modifier.size(18.dp)) })
                }
                if (matches.isNotEmpty()) {
                    item {
                        FilterChip(pantryFilter == 1, { pantryFilter = if (pantryFilter == 1) 0 else 1 }, label = { Text("Can make") },
                            leadingIcon = { Icon(Icons.Default.Kitchen, null, Modifier.size(18.dp)) })
                    }
                    item { FilterChip(pantryFilter == 2, { pantryFilter = if (pantryFilter == 2) 0 else 2 }, label = { Text("Almost") }) }
                }
                for (kind in listOf(CategoryKind.MEAL, CategoryKind.CUISINE, CategoryKind.OTHER)) {
                    items(categories.filter { it.kind == kind }.sortedBy { it.order }, key = { it.id }) { c ->
                        FilterChip(c.id in selected, { selected = if (c.id in selected) selected - c.id else selected + c.id }, label = { Text(c.name) })
                    }
                }
                item { AssistChip(onClick = onEditCategories, label = { Text("Edit") }, leadingIcon = { Icon(Icons.Default.Edit, null, Modifier.size(18.dp)) }) }
            }

            if (recipes.isEmpty() && !loaded) {
                Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (recipes.isEmpty()) {
                EmptyState(onImportUrl, paprika.start, onNew, Modifier.padding(bottom = pad.calculateBottomPadding()))
            } else if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No recipes match.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { query = ""; selected = emptySet(); favs = false; pantryFilter = 0 }) { Text("Clear search and filters") }
                    }
                }
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = pad.calculateBottomPadding() + 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { it.id }) { r -> RecipeCard(r, r.id == selectedId, matches[r.id]?.takeIf { it.total > 0 }?.missing) { onOpen(r.id) } }
                }
            }
        }
    }

    if (addSheet) ModalBottomSheet(onDismissRequest = { onAddSheet(false) }) {
        Column(Modifier.padding(bottom = 24.dp)) {
            AddRow(Icons.Default.Language, "From a link or copied text") { onAddSheet(false); onImportUrl() }
            AddRow(Icons.Default.Edit, "Type it in") { onAddSheet(false); onNew() }
            AddRow(Icons.Default.Restaurant, "From Paprika export") { onAddSheet(false); paprika.start() }
        }
    }
}

@Composable
private fun AddRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.titleMedium) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick).heightIn(min = 56.dp),
    )
}

@Composable
private fun EmptyState(onUrl: () -> Unit, onPaprika: () -> Unit, onManual: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.MenuBook, null, Modifier.size(88.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("No recipes yet", style = MaterialTheme.typography.headlineSmall)
        Text("Save a recipe from any website, or bring your recipes over from Paprika.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        Spacer(Modifier.height(8.dp))
        Button(onClick = onUrl, Modifier.widthIn(min = 260.dp)) { Icon(Icons.Default.Language, null); Spacer(Modifier.width(8.dp)); Text("Import from a website") }
        FilledTonalButton(onClick = onPaprika, Modifier.widthIn(min = 260.dp)) { Icon(Icons.Default.Restaurant, null); Spacer(Modifier.width(8.dp)); Text("Import from Paprika") }
        TextButton(onClick = onManual) { Text("Type one in") }
    }
}

@Composable
fun RecipeCard(r: Recipe, selected: Boolean, missing: Int? = null, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Box {
            RecipeImage(r, Modifier.fillMaxWidth().aspectRatio(1.15f), null)
            if (missing != null) Text(
                if (missing == 0) "Can make" else "$missing missing",
                style = MaterialTheme.typography.labelMedium,
                color = if (missing == 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(if (missing == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = .88f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
            if (r.favorite) Icon(Icons.Default.Favorite, "Favorite", tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).background(Color.Black.copy(alpha = .35f), CircleShape).padding(5.dp))
        }
        Column(Modifier.padding(12.dp)) {
            Text(r.name.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
            if (r.rating > 0) Row(Modifier.padding(top = 4.dp)) {
                repeat(r.rating) { Icon(Icons.Default.Star, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }
            } else Spacer(Modifier.height(20.dp))
        }
    }
}
