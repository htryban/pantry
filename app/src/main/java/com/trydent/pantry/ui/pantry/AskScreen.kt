package com.trydent.pantry.ui.pantry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.ai.*
import com.trydent.pantry.model.CategoryKind
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.ai.friendlyAiError
import com.trydent.pantry.ui.common.Prefs
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.common.centerPad
import com.trydent.pantry.ui.dev.FoodSafe
import com.trydent.pantry.ui.grocery.GroceryOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Session-only state of the Ask screen (nothing is stored). */
class AskViewModel : ViewModel() {
    var query by mutableStateOf("")
    /** 0 = not chosen this session; the screen falls back to the remembered value. */
    var servings by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var result by mutableStateOf<Suggestions?>(null)
    var error by mutableStateOf<AiResult.Failure?>(null)
    var askedFor by mutableStateOf("")
    var categoryIds by mutableStateOf(setOf<String>())
    private var job: Job? = null

    /** [kinds]: the names of the category chips that are on. */
    fun ask(chef: PantryChef, query: String, kinds: List<String>, servings: Int, pantry: List<PantryItem>, recipes: List<Recipe>, categories: List<com.trydent.pantry.model.Category>) {
        job?.cancel()
        loading = true; error = null; askedFor = (listOf(query) + kinds).filter { it.isNotBlank() }.joinToString(", ")
        val request = AskLogic.request(query, kinds)
        job = viewModelScope.launch {
            try {
                val briefs = withContext(Dispatchers.Default) { AskLogic.rankForAi(recipes, pantry, categories, request).map(AskLogic::brief) }
                val r = chef.suggest(request.ifBlank { "Anything that works" }, servings, pantry, briefs)
                result = withContext(Dispatchers.Default) { IdeaCheck.settle(r, pantry, recipes, servings) }
            } catch (e: AiException) {
                result = null; error = e.failure
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                result = null; error = AiResult.BadResponse(e.message ?: "Something went wrong")
            } finally { loading = false }
        }
    }

    fun cancel() { job?.cancel(); loading = false }

}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AskScreen(onBack: () -> Unit, onOpenRecipe: (String) -> Unit, onAiSettings: () -> Unit, vm: AskViewModel = viewModel()) {
    val repo = PantryApp.repo
    val ctx = LocalContext.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx.applicationContext) }
    val store = remember { AiConfigStore(ctx.applicationContext) }
    val config by store.config.collectAsState(AiConfig())
    val recipes by repo.recipes.collectAsState()
    val pantry by repo.pantry.collectAsState()
    val categories by repo.categories.collectAsState()
    val savedServings by prefs.askServings.collectAsState(4)
    val servings = if (vm.servings > 0) vm.servings else savedServings
    val snackbar = remember { SnackbarHostState() }
    var preview by remember { mutableStateOf<Suggestion?>(null) }
    /** Title to recipe id, for ideas saved from here. */
    var savedIds by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
    val aiOn = config.isConfigured

    val (ready, almost) = remember(recipes, pantry, categories, vm.query, vm.categoryIds) {
        AskLogic.local(recipes, pantry, categories, vm.query, vm.categoryIds)
    }

    fun say(msg: String, action: String? = null, onAction: () -> Unit = {}) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(msg, action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onAction()
        }
    }

    fun ask() {
        val chef = Ai.clientFor(config)?.let { PantryChef(it) } ?: return
        focus.clearFocus()
        vm.ask(chef, vm.query.trim(), categories.filter { it.id in vm.categoryIds }.sortedBy { it.kind }.map { it.name }, servings, pantry, recipes, categories)
    }

    fun save(s: Suggestion) {
        val r = s.toRecipe()?.let { it.copy(categoryIds = AskLogic.categoriesFor(s, categories, vm.categoryIds)) } ?: return
        scope.launch {
            repo.saveRecipe(r)
            savedIds = savedIds + (s.title to r.id)
            say("Saved \"${r.name}\" to your recipes", "Open") { onOpenRecipe(r.id) }
        }
    }

    fun addMissing(s: Suggestion) {
        scope.launch {
            // [missing] was checked against the pantry and scaled to the servings asked for (IdeaCheck)
            val n = GroceryOps.addIngredients(repo, s.savedRecipeId.takeIf { it.isNotBlank() }, s.missing.map { FoodSafe.parse(it) })
            say(if (n == 0) "Nothing to add" else "Added $n item${if (n == 1) "" else "s"} to the grocery list")
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text("What can I make?") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(top = pad.calculateTopPadding()).fillMaxSize()) {
            val side = centerPad(maxWidth, 720.dp)
            LazyColumn(
                contentPadding = PaddingValues(start = side + 16.dp, end = side + 16.dp, top = 8.dp, bottom = pad.calculateBottomPadding() + 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("query") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            vm.query, { vm.query = it }, Modifier.fillMaxWidth(), minLines = 1, maxLines = 3,
                            placeholder = { Text(if (aiOn) "e.g. Italian, something quick for 4" else "Filter by name or cuisine, e.g. pasta") },
                            leadingIcon = { Icon(if (aiOn) Icons.Default.AutoAwesome else Icons.Default.Search, null) },
                            trailingIcon = { if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = "" }) { Icon(Icons.Default.Close, "Clear") } },
                            keyboardOptions = KeyboardOptions(imeAction = if (aiOn) ImeAction.Send else ImeAction.Search),
                            keyboardActions = KeyboardActions(onSend = { if (!vm.loading) ask() }),
                        )
                        if (aiOn) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Servings", style = MaterialTheme.typography.labelLarge)
                            IconButton(onClick = { val n = (servings - 1).coerceAtLeast(1); vm.servings = n; scope.launch { prefs.setAskServings(n) } }, enabled = servings > 1) {
                                Icon(Icons.Default.Remove, "Fewer servings")
                            }
                            Text("$servings", style = MaterialTheme.typography.titleMedium)
                            IconButton(onClick = { val n = (servings + 1).coerceAtMost(30); vm.servings = n; scope.launch { prefs.setAskServings(n) } }, enabled = servings < 30) {
                                Icon(Icons.Default.Add, "More servings")
                            }
                            Spacer(Modifier.weight(1f))
                            if (vm.loading) OutlinedButton(onClick = vm::cancel) { Text("Cancel") }
                            else Button(onClick = ::ask) { Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Ask") }
                        }
                    }
                }
                item("cats") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 0.dp)) {
                        for (kind in listOf(CategoryKind.CUISINE, CategoryKind.MEAL, CategoryKind.OTHER)) {
                            items(categories.filter { it.kind == kind }.sortedBy { it.order }, key = { it.id }) { c ->
                                FilterChip(c.id in vm.categoryIds, {
                                    vm.categoryIds = if (c.id in vm.categoryIds) vm.categoryIds - c.id else vm.categoryIds + c.id
                                }, label = { Text(c.name) })
                            }
                        }
                    }
                }

                if (aiOn) {
                    if (vm.loading) item("loading") {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text("Thinking up ideas for ${vm.askedFor.ifBlank { "what you have" }}...", style = MaterialTheme.typography.bodyMedium)
                                Text("Local models can take a minute.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    vm.error?.let { f ->
                        item("error") {
                            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(friendlyAiError(f), color = MaterialTheme.colorScheme.onErrorContainer)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = ::ask) { Text("Retry") }
                                        if (f is AiResult.Auth || f is AiResult.NotConfigured) TextButton(onClick = onAiSettings) { Text("Check AI settings") }
                                    }
                                }
                            }
                        }
                    }
                    vm.result?.let { r ->
                        if (r.note.isNotBlank()) item("note") { Text(r.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (r.isEmpty) item("none") { Text("No ideas came back. Try rewording, or add more to your pantry.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        suggestionSection("Make now", "make", r.makeNow, savedIds, ::save, ::addMissing, { preview = it }, onOpenRecipe)
                        suggestionSection("Quick shopping trip", "trip", r.quickTrip, savedIds, ::save, ::addMissing, { preview = it }, onOpenRecipe)
                        suggestionSection("With swaps", "swap", r.withSwaps, savedIds, ::save, ::addMissing, { preview = it }, onOpenRecipe)
                    }
                }

                item("local-h") {
                    Text("From your recipes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                }
                if (recipes.isEmpty()) item("no-recipes") { Text("Save some recipes first and they'll show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else if (pantry.isEmpty()) item("no-pantry") { Text("Add what you have to the pantry to see what you can make.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else if (ready.isEmpty() && almost.isEmpty()) item("no-local") {
                    Text(if (vm.query.isNotBlank() || vm.categoryIds.isNotEmpty()) "No saved recipe matches that and your pantry." else "Nothing is within two ingredients of your pantry yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (pantry.isNotEmpty() && ready.isEmpty() && almost.isEmpty()) {
                    val closest = AskLogic.closest(recipes, pantry, categories, vm.query, vm.categoryIds)
                    if (closest.isNotEmpty()) {
                        item("closest-h") { Text("Closest", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                        items(closest, key = { "c-" + it.recipe.id }) { LocalCard(it, onOpenRecipe) }
                    }
                }
                if (ready.isNotEmpty()) {
                    item("ready-h") { Text("Ready to make (${ready.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                    items(ready, key = { "r-" + it.recipe.id }) { LocalCard(it, onOpenRecipe) }
                }
                if (almost.isNotEmpty()) {
                    item("almost-h") { Text("Almost (${almost.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
                    items(almost, key = { "a-" + it.recipe.id }) { LocalCard(it, onOpenRecipe) }
                }

                if (!aiOn) item("ai-cta") {
                    Card(Modifier.fillMaxWidth().padding(top = 8.dp).clickable(onClick = onAiSettings),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.AutoAwesome, null)
                            Column(Modifier.weight(1f)) {
                                Text("Want ideas beyond your saved recipes?", style = MaterialTheme.typography.titleSmall)
                                Text("Set up the optional AI assistant", style = MaterialTheme.typography.bodyMedium)
                            }
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        }
    }

    preview?.let { s ->
        ModalBottomSheet(onDismissRequest = { preview = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.title, style = MaterialTheme.typography.headlineSmall)
                val meta = listOf(s.cuisine, s.recipe.servings.takeIf { it.isNotBlank() }?.let { "Serves ${it.replace(Regex("(?i)^serves\\s+|\\s*servings?$"), "")}" },
                    s.recipe.prepTime.takeIf { it.isNotBlank() }?.let { "Prep $it" }, s.recipe.cookTime.takeIf { it.isNotBlank() }?.let { "Cook $it" })
                    .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.description.isNotBlank()) Text(s.description)
                Text("Ingredients", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                s.recipe.ingredients.forEach { Text("• $it") }
                Text("Directions", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                s.recipe.directions.forEachIndexed { i, d -> Text("${i + 1}. $d") }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val id = savedIds[s.title]
                    Button(onClick = { preview = null; if (id == null) save(s) else onOpenRecipe(id) }) {
                        Text(if (id == null) "Save to recipes" else "Open saved recipe")
                    }
                    if (s.missing.isNotEmpty()) FilledTonalButton(onClick = { addMissing(s) }) { Text("Add missing to grocery") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.suggestionSection(
    title: String, id: String, list: List<Suggestion>, savedIds: Map<String, String>,
    onSave: (Suggestion) -> Unit, onAddMissing: (Suggestion) -> Unit, onView: (Suggestion) -> Unit, onOpen: (String) -> Unit,
) {
    if (list.isEmpty()) return
    item("$id-h") { Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp)) }
    items(list.size, key = { "$id-$it" }) { i -> SuggestionCard(list[i], savedIds[list[i].title], onSave, onAddMissing, onView, onOpen) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionCard(
    s: Suggestion, saved: String?, onSave: (Suggestion) -> Unit, onAddMissing: (Suggestion) -> Unit,
    onView: (Suggestion) -> Unit, onOpen: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (s.isSaved) AssistChip(onClick = {}, label = { Text("Saved recipe") }, leadingIcon = { Icon(Icons.Default.Bookmark, null, Modifier.size(16.dp)) })
            }
            if (s.cuisine.isNotBlank()) Text(s.cuisine, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (s.description.isNotBlank()) Text(s.description, style = MaterialTheme.typography.bodyMedium)
            if (s.missing.isNotEmpty()) {
                Text("Need", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { s.missing.forEach { SuggestionChip(onClick = {}, label = { Text(it) }) } }
            }
            s.substitutions.forEach { sub ->
                Text("Use ${sub.use} instead of ${sub.instead}" + if (sub.note.isNotBlank()) " (${sub.note})" else "", style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.isSaved) Button(onClick = { onOpen(s.savedRecipeId) }) { Text("Open") }
                else {
                    Button(onClick = { onView(s) }) { Text("View") }
                    if (saved == null) OutlinedButton(onClick = { onSave(s) }) { Text("Save to recipes") }
                    else OutlinedButton(onClick = { onOpen(saved) }) { Text("Open saved recipe") }
                }
                if (s.missing.isNotEmpty()) TextButton(onClick = { onAddMissing(s) }) {
                    Icon(Icons.Default.AddShoppingCart, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add missing to grocery")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalCard(p: LocalPick, onOpen: (String) -> Unit) {
    Card(Modifier.fillMaxWidth().clickable { onOpen(p.recipe.id) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.recipe.name, style = MaterialTheme.typography.titleMedium)
            if (p.missingNames.isEmpty()) Text(if (p.match.low > 0) "Everything on hand (${p.match.low} running low)" else "Everything on hand",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                Text("Missing", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { p.missingNames.forEach { SuggestionChip(onClick = { onOpen(p.recipe.id) }, label = { Text(it) }) } }
            }
        }
    }
}
