package com.trydent.pantry.ui.editor

import androidx.compose.ui.text.input.ImeAction
import androidx.activity.compose.BackHandler
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.trydent.pantry.ui.common.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.CategoryKind
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.common.RecipeImage
import com.trydent.pantry.ui.common.deleteCapture
import com.trydent.pantry.ui.common.loadJpeg
import com.trydent.pantry.ui.common.rememberPhotoCapture
import com.trydent.pantry.ui.common.showCameraDenied
import com.trydent.pantry.ui.dev.FoodSafe
import kotlinx.coroutines.launch

/** Editable copy of a recipe; shared by the editor and the import review screen. */
class RecipeDraft(val base: Recipe, photo: ByteArray? = null) {
    private val firstPhoto = photo
    var name by mutableStateOf(base.name)
    var description by mutableStateOf(base.description)
    var ingredients by mutableStateOf(base.ingredients.joinToString("\n"))
    var directions by mutableStateOf(base.directions.joinToString("\n"))
    var notes by mutableStateOf(base.notes)
    var nutrition by mutableStateOf(base.nutrition)
    var servings by mutableStateOf(base.servings)
    var servingsCount by mutableStateOf(base.servingsCount?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "")
    var prepTime by mutableStateOf(base.prepTime)
    var cookTime by mutableStateOf(base.cookTime)
    var totalTime by mutableStateOf(base.totalTime)
    var sourceName by mutableStateOf(base.sourceName)
    var sourceUrl by mutableStateOf(base.sourceUrl)
    var rating by mutableIntStateOf(base.rating)
    val categoryIds: SnapshotStateList<String> = base.categoryIds.toMutableStateList()
    var newPhoto by mutableStateOf<ByteArray?>(photo)
    var removePhoto by mutableStateOf(false)

    /** The number scaling starts from follows what is written, until the user sets it to something else. */
    fun writeServings(text: String) {
        val now = servingsCount.trim().toDoubleOrNull()
        if (now == null || now == FoodSafe.servings(servings)) {
            servingsCount = FoodSafe.servings(text)?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: ""
        }
        servings = text
    }

    private val start = toRecipe()
    /** True when leaving now would lose something the user did. */
    val changed: Boolean get() = newPhoto !== firstPhoto || removePhoto || toRecipe() != start

    fun toRecipe(): Recipe {
        val lines = { s: String -> s.lines().map { it.trim() }.filter { it.isNotEmpty() } }
        val count = servingsCount.trim().toDoubleOrNull() ?: FoodSafe.servings(servings)
        return base.copy(
            name = name.trim(), description = description.trim(),
            ingredients = lines(ingredients), directions = lines(directions),
            notes = notes.trim(), nutrition = nutrition.trim(),
            servings = servings.trim(), servingsCount = count?.takeIf { it > 0 },
            prepTime = prepTime.trim(), cookTime = cookTime.trim(), totalTime = totalTime.trim(),
            sourceName = sourceName.trim(), sourceUrl = sourceUrl.trim(),
            categoryIds = categoryIds.toList(), rating = rating,
            photo = if (removePhoto) null else base.photo,
            // an imported page image is kept as a fallback until a photo replaces it
            imageUrl = if (removePhoto || newPhoto != null) "" else base.imageUrl,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeFormScreen(
    title: String,
    saveLabel: String,
    draft: RecipeDraft,
    onClose: () -> Unit,
    onSave: suspend (Recipe, ByteArray?, Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val categories by PantryApp.repo.categories.collectAsState()
    var saving by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    fun leave() { if (!saving && draft.changed) confirmLeave = true else onClose() }
    BackHandler(enabled = draft.changed) { leave() }
    val next = KeyboardOptions(imeAction = ImeAction.Next)
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    val snackbar = remember { SnackbarHostState() }

    val takePhoto = rememberPhotoCapture("cap", onDenied = { scope.launch { snackbar.showCameraDenied(ctx) } }) { uri ->
        scope.launch {
            loadJpeg(ctx, uri)?.let { draft.newPhoto = it; draft.removePhoto = false }
                ?: snackbar.showSnackbar("Could not read that photo")
            deleteCapture(ctx, uri)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            loadJpeg(ctx, uri)?.let { draft.newPhoto = it; draft.removePhoto = false }
                ?: snackbar.showSnackbar("Could not read that photo")
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close") } },
                actions = {
                    Button(
                        enabled = !saving && draft.name.isNotBlank(),
                        onClick = {
                            saving = true
                            scope.launch {
                                onSave(draft.toRecipe(), draft.newPhoto, draft.removePhoto)
                                saving = false
                            }
                        },
                        modifier = Modifier.padding(end = 12.dp),
                    ) { Text(saveLabel) }
                },
            )
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val wide = maxWidth >= 700.dp
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
                    .padding(horizontal = (if (wide) 32.dp else 16.dp) + com.trydent.pantry.ui.common.centerPad(maxWidth - (if (wide) 64.dp else 32.dp), 720.dp), vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Photo
                val photoModel: Any? = draft.newPhoto
                    ?: if (draft.removePhoto) null else PantryApp.repo.photoFile(draft.base.photo)
                    ?: draft.base.imageUrl.takeIf { it.isNotBlank() && !draft.removePhoto }
                Box(Modifier.fillMaxWidth().height(if (photoModel == null) 112.dp else if (wide) 260.dp else 200.dp).clip(RoundedCornerShape(24.dp))) {
                    if (photoModel != null) {
                        AsyncImage(photoModel, "Recipe photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else RecipeImage(Recipe(id = "", name = ""), Modifier.fillMaxSize())
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = takePhoto) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Take photo") }
                    FilledTonalButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Choose photo")
                    }
                    if (photoModel != null) TextButton(onClick = { draft.newPhoto = null; draft.removePhoto = true }) {
                        Icon(Icons.Default.Delete, null); Spacer(Modifier.width(8.dp)); Text("Remove")
                    }
                }

                OutlinedTextField(draft.name, { draft.name = it }, label = { Text("Name (needed to save)") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
                OutlinedTextField(draft.description, { draft.description = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 2, keyboardOptions = sentences)

                // Rating
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rating", Modifier.width(72.dp), style = MaterialTheme.typography.bodyLarge)
                    for (i in 1..5) {
                        IconButton(onClick = { draft.rating = if (draft.rating == i) 0 else i }) {
                            Icon(if (i <= draft.rating) Icons.Default.Star else Icons.Default.StarBorder, "$i stars",
                                tint = if (i <= draft.rating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draft.servings, draft::writeServings, label = { Text("Makes") }, placeholder = { Text("4 servings, 12 cookies") },
                        modifier = Modifier.weight(2f), singleLine = true, keyboardOptions = next)
                    OutlinedTextField(draft.servingsCount, { draft.servingsCount = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Serves") }, modifier = Modifier.weight(1f), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal, imeAction = ImeAction.Next))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draft.prepTime, { draft.prepTime = it }, label = { Text("Prep") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = next)
                    OutlinedTextField(draft.cookTime, { draft.cookTime = it }, label = { Text("Cook") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = next)
                    OutlinedTextField(draft.totalTime, { draft.totalTime = it }, label = { Text("Total") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = next)
                }

                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedTextField(draft.ingredients, { draft.ingredients = it }, label = { Text("Ingredients (one per line)") },
                            supportingText = { Text("Section headers: end a line with a colon") }, modifier = Modifier.weight(1f), minLines = 8)
                        OutlinedTextField(draft.directions, { draft.directions = it }, label = { Text("Directions (one step per line)") },
                            modifier = Modifier.weight(1f), minLines = 8, keyboardOptions = sentences)
                    }
                } else {
                    OutlinedTextField(draft.ingredients, { draft.ingredients = it }, label = { Text("Ingredients (one per line)") },
                        supportingText = { Text("Section headers: end a line with a colon") }, modifier = Modifier.fillMaxWidth(), minLines = 6)
                    OutlinedTextField(draft.directions, { draft.directions = it }, label = { Text("Directions (one step per line)") },
                        modifier = Modifier.fillMaxWidth(), minLines = 6, keyboardOptions = sentences)
                }
                OutlinedTextField(draft.notes, { draft.notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth(), minLines = 2, keyboardOptions = sentences)
                OutlinedTextField(draft.nutrition, { draft.nutrition = it }, label = { Text("Nutrition") }, modifier = Modifier.fillMaxWidth(), minLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draft.sourceName, { draft.sourceName = it }, label = { Text("Source name") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = next)
                    OutlinedTextField(draft.sourceUrl, { draft.sourceUrl = it }, label = { Text("Source URL") }, modifier = Modifier.weight(1.5f), singleLine = true)
                }

                CategoryPicker(categories, draft.categoryIds)
                Spacer(Modifier.height(48.dp))
            }
        }
    }

    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Discard your changes?") },
        text = { Text("What you typed here isn't saved yet.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; onClose() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryPicker(categories: List<Category>, selected: SnapshotStateList<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Categories", style = MaterialTheme.typography.titleMedium)
        if (categories.isEmpty()) Text("No categories yet. Add some under Settings > Manage categories.", style = MaterialTheme.typography.bodySmall)
        for (kind in listOf(CategoryKind.MEAL, CategoryKind.CUISINE, CategoryKind.OTHER)) {
            val list = categories.filter { it.kind == kind }.sortedBy { it.order }
            if (list.isEmpty()) continue
            Text(kind.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in list) FilterChip(
                    selected = c.id in selected,
                    onClick = { if (c.id in selected) selected.remove(c.id) else selected.add(c.id) },
                    label = { Text(c.name) },
                )
            }
        }
    }
}
