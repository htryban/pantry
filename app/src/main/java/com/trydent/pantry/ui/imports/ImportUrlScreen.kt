package com.trydent.pantry.ui.imports

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import com.trydent.pantry.ui.common.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.importer.ImportedRecipe
import com.trydent.pantry.core.importer.RecipeScraper
import com.trydent.pantry.core.importer.TextRecipe
import com.trydent.pantry.ui.dev.FoodSafe
import com.trydent.pantry.ui.editor.RecipeDraft
import com.trydent.pantry.ui.editor.RecipeFormScreen
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.common.fileRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private sealed interface ImportState {
    data object Input : ImportState
    data object Loading : ImportState
    data class Failed(val message: String) : ImportState
    data class Review(val item: ImportedRecipe) : ImportState
}

/** Paste a URL -> scrape -> review/edit -> save. [initialUrl] comes from the share sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportUrlScreen(
    initialUrl: String?,
    onClose: () -> Unit,
    onManual: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(initialUrl.orEmpty()) }
    var state by remember { mutableStateOf<ImportState>(ImportState.Input) }

    /** Reads [text] as a recipe if it is one: something shared or copied that isn't just a link. */
    fun readText(text: String): Boolean {
        val r = TextRecipe.parse(text) ?: return false
        url = ""
        state = ImportState.Review(ImportedRecipe(r, null, emptyList()))
        return true
    }

    fun run() {
        val target = FoodSafe.findUrl(url.trim()) ?: url.trim().takeIf { it.isNotEmpty() }?.let { if (it.startsWith("http")) it else "https://$it" }
        if (target == null) return
        url = target
        state = ImportState.Loading
        scope.launch {
            state = try {
                val item = withContext(Dispatchers.IO) { RecipeScraper.fetch(target) }
                ImportState.Review(item)
            } catch (e: Throwable) {
                ImportState.Failed(friendly(e))
            }
        }
    }

    // Auto-start for shared URLs; prefill from the clipboard otherwise.
    LaunchedEffect(Unit) {
        if (!initialUrl.isNullOrBlank()) { if (!readText(initialUrl)) run() }
        else {
            delay(250) // clipboard is readable only once the window has focus
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull()
            FoodSafe.findUrl(clip.orEmpty())?.let { if (url.isBlank()) url = it }
        }
    }

    AnimatedContent(state, label = "import") { st ->
        when (st) {
            is ImportState.Review -> {
                val draft = remember(st.item) { RecipeDraft(st.item.recipe, st.item.photoJpeg) }
                // categoryNames from the page become categories only if they already exist
                LaunchedEffect(draft) {
                    val cats = PantryApp.repo.categories.value
                    st.item.categoryNames.forEach { nm ->
                        cats.firstOrNull { it.name.equals(nm, true) }?.let { if (it.id !in draft.categoryIds) draft.categoryIds.add(it.id) }
                    }
                }
                RecipeFormScreen("Review recipe", "Save", draft, onClose = { state = ImportState.Input }) { recipe, photo, remove ->
                    fileRepo.importRecipes(listOf(Triple(recipe.copy(photo = null, imageUrl = if (photo != null || remove) "" else recipe.imageUrl), photo, emptyList<String>())))
                    onSaved(recipe.id)
                }
            }
            else -> Scaffold(topBar = {
                TopAppBar(title = { Text("Import a recipe") },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close") } })
            }) { pad ->
                BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = com.trydent.pantry.ui.common.centerPad(maxWidth, 720.dp)).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when (st) {
                        ImportState.Loading -> Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            CircularProgressIndicator()
                            Text("Reading the recipe...", style = MaterialTheme.typography.titleMedium)
                            Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        else -> {
                            Text("Paste a link and Pantry pulls out just the ingredients and directions. You can also copy a whole recipe as text, from a message or a note, and tap the paste button.", style = MaterialTheme.typography.bodyLarge)
                            OutlinedTextField(
                                url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Recipe link") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { run() }),
                                trailingIcon = {
                                    IconButton(onClick = {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { if (!readText(it)) url = FoodSafe.findUrl(it) ?: it }
                                    }) { Icon(Icons.Default.ContentPaste, "Paste") }
                                },
                            )
                            if (st is ImportState.Failed) {
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                        Column {
                                            Text("Couldn't import that page", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                            Text(st.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = ::run, enabled = url.isNotBlank()) { Text(if (st is ImportState.Failed) "Try again" else "Import") }
                                if (st is ImportState.Failed) OutlinedButton(onClick = onManual) { Text("Enter manually") }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

private fun friendly(e: Throwable): String = when {
    e is NotImplementedError -> "The importer isn't available in this build yet."
    e is java.net.UnknownHostException -> "No connection to that site. Check the link and your network."
    e is java.net.SocketTimeoutException -> "The site took too long to respond."
    !e.message.isNullOrBlank() -> e.message!!
    else -> "Something went wrong while reading the page."
}
