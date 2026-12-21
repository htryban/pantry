package com.trydent.pantry.ui.categories

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import com.trydent.pantry.ui.common.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.CategoryKind
import kotlinx.coroutines.launch
import java.util.UUID

private val kinds = listOf(CategoryKind.MEAL to "Meal", CategoryKind.CUISINE to "Cuisine", CategoryKind.OTHER to "Other")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(onBack: () -> Unit) {
    val repo = PantryApp.repo
    val scope = rememberCoroutineScope()
    val cats by repo.categories.collectAsState()
    var editing by remember { mutableStateOf<Category?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Categories") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add") }) },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = com.trydent.pantry.ui.common.centerPad(maxWidth, 720.dp)).padding(bottom = 96.dp)) {
            for ((kind, label) in kinds) {
                val list = cats.filter { it.kind == kind }.sortedBy { it.order }
                Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp))
                if (list.isEmpty()) Text("None yet", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else ReorderableSection(list, onEdit = { editing = it }, onDelete = { deleting = it }) { ordered ->
                    scope.launch { ordered.forEachIndexed { i, c -> if (c.order != i) repo.saveCategory(c.copy(order = i)) } }
                }
            }
        }
        }
    }

    if (creating) CategoryDialog(null, onDismiss = { creating = false }) { name, kind ->
        creating = false
        scope.launch {
            val order = cats.filter { it.kind == kind }.maxOfOrNull { it.order }?.plus(1) ?: 0
            repo.saveCategory(Category(UUID.randomUUID().toString(), name, kind, order))
        }
    }
    editing?.let { c ->
        CategoryDialog(c, onDismiss = { editing = null }) { name, kind ->
            editing = null
            scope.launch {
                val order = if (kind != c.kind) (cats.filter { it.kind == kind }.maxOfOrNull { it.order }?.plus(1) ?: 0) else c.order
                repo.saveCategory(c.copy(name = name, kind = kind, order = order))
            }
        }
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Delete \"${c.name}\"?") },
            text = { Text("It will be removed from all recipes that use it.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        repo.recipes.value.filter { c.id in it.categoryIds }.forEach { repo.saveRecipe(it.copy(categoryIds = it.categoryIds - c.id)) }
                        repo.deleteCategory(c.id)
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ReorderableSection(list: List<Category>, onEdit: (Category) -> Unit, onDelete: (Category) -> Unit, onReordered: (List<Category>) -> Unit) {
    val local = remember(list) { list.toMutableStateList() }
    val rowPx = with(LocalDensity.current) { 64.dp.toPx() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    Column {
        local.forEach { c ->
            key(c.id) {
                val isDragging = dragging == c.id
                ListItem(
                    headlineContent = { Text(c.name) },
                    leadingContent = {
                        Icon(Icons.Default.DragHandle, "Drag to reorder ${c.name}",
                            Modifier.size(48.dp).padding(12.dp).pointerInput(c.id) {
                                detectDragGestures(
                                    onDragStart = { dragging = c.id; offset = 0f },
                                    onDragEnd = { dragging = null; offset = 0f; onReordered(local.toList()) },
                                    onDragCancel = { dragging = null; offset = 0f },
                                ) { change, drag ->
                                    change.consume()
                                    offset += drag.y
                                    val i = local.indexOfFirst { it.id == c.id }
                                    if (offset > rowPx / 2 && i < local.lastIndex) { local.add(i + 1, local.removeAt(i)); offset -= rowPx }
                                    else if (offset < -rowPx / 2 && i > 0) { local.add(i - 1, local.removeAt(i)); offset += rowPx }
                                }
                            })
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { onEdit(c) }) { Icon(Icons.Default.Edit, "Edit ${c.name}") }
                            IconButton(onClick = { onDelete(c) }) { Icon(Icons.Default.Delete, "Delete ${c.name}") }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface),
                    modifier = Modifier.height(64.dp).zIndex(if (isDragging) 1f else 0f).graphicsLayer { if (isDragging) translationY = offset },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDialog(existing: Category?, onDismiss: () -> Unit, onSave: (String, CategoryKind) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var kind by remember { mutableStateOf(existing?.kind ?: CategoryKind.MEAL) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New category" else "Edit category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    kinds.forEachIndexed { i, (k, l) ->
                        SegmentedButton(kind == k, { kind = k }, SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(l) }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), kind) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
