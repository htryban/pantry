package com.trydent.pantry.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDecoration.Companion.LineThrough
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.food.MatchResult
import com.trydent.pantry.core.food.MatchStatus
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.common.*
import com.trydent.pantry.ui.common.Scaffold
import com.trydent.pantry.ui.dev.FoodSafe
import com.trydent.pantry.ui.grocery.GroceryOps
import com.trydent.pantry.ui.timer.LocalStartTimer
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun RecipeDetailScreen(
    id: String,
    onBack: (() -> Unit)?,
    onEdit: () -> Unit,
    onCook: (factor: Double, system: UnitSystem) -> Unit,
    onDeleted: () -> Unit,
) {
    val repo = PantryApp.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx.applicationContext) }
    val recipes by repo.recipes.collectAsState()
    val recipe = recipes.firstOrNull { it.id == id }
    val defaultSystem by prefs.unitSystem.collectAsState(UnitSystem.ORIGINAL)
    var systemOverride by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val system = systemOverride?.let { UnitSystem.valueOf(it) } ?: defaultSystem
    var factor by rememberSaveable(id) { mutableDoubleStateOf(1.0) }
    val checks by fileRepo.checkedIngredients(id).collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scroll = rememberScrollState()
    var fabExpanded by remember { mutableStateOf(true) }
    LaunchedEffect(scroll) {
        var last = 0
        snapshotFlow { scroll.value }.collect { v ->
            if (v > last + 12 && v > 40) fabExpanded = false else if (v < last - 12 || v <= 40) fabExpanded = true
            last = v
        }
    }
    val startTimer = LocalStartTimer.current
    var confirmDelete by remember { mutableStateOf(false) }
    var editingStep by remember { mutableStateOf<Int?>(null) }

    if (recipe == null) { Box(Modifier.fillMaxSize()); return }
    val view = remember(recipe, factor, system) { RecipeView(recipe, factor, system) }
    val pantry by repo.pantry.collectAsState()
    // Per ingredient line: have / low / missing against the pantry. Null when the pantry is empty (nothing to compare).
    val matches: List<MatchResult>? = remember(recipe.ingredients, pantry) {
        if (pantry.isEmpty()) null else PantryMatch.matchAll(recipe.ingredients, pantry)
    }
    val base = recipe.servingsCount ?: FoodSafe.servings(recipe.servings)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { scope.launch { repo.saveRecipe(recipe.copy(favorite = !recipe.favorite)) } }) {
                        Icon(if (recipe.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (recipe.favorite) "Remove from favorites" else "Add to favorites",
                            tint = if (recipe.favorite) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                    }
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Edit recipe") }
                    IconButton(onClick = {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, recipe.name).putExtra(Intent.EXTRA_TEXT, shareText(view)), null))
                    }) { Icon(Icons.Default.Share, "Share recipe") }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete recipe") }
                },
            )
        },
        floatingActionButton = {
            if (recipe.directions.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { onCook(factor, system) },
                icon = { Icon(Icons.Default.PlayArrow, null) },
                text = { Text("Start cooking") },
                expanded = fabExpanded,
            )
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            val hPad = if (wide) 32.dp else 16.dp
            Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            // Very wide panes keep a readable column in the middle.
            Column(Modifier.widthIn(max = 880.dp).fillMaxWidth().padding(bottom = 104.dp)) {
                RecipeImage(recipe, Modifier.padding(horizontal = hPad).fillMaxWidth().height(if (wide) 300.dp else 220.dp)
                    .clip(RoundedCornerShape(28.dp)), recipe.name)
                Column(Modifier.padding(horizontal = hPad, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(recipe.name, style = MaterialTheme.typography.headlineMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (i in 1..5) Icon(
                            if (i <= recipe.rating) Icons.Default.Star else Icons.Default.StarBorder, "Rate $i stars",
                            tint = if (i <= recipe.rating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).clickable {
                                scope.launch { repo.saveRecipe(recipe.copy(rating = if (recipe.rating == i) 0 else i)) }
                            }.padding(3.dp),
                        )
                    }
                    MetaRow(recipe) {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(recipe.sourceUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    if (recipe.description.isNotBlank()) Text(recipe.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ScalingControls(base, factor, { factor = it }, system) { systemOverride = it.name }
                }

                val ingredientsPanel: @Composable () -> Unit = {
                    IngredientsPanel(view, checks, matches,
                        onAddPantryGaps = { includeLow ->
                            scope.launch {
                                val items = view.scaled.filterIndexed { i, p ->
                                    val st = matches?.getOrNull(i)?.status
                                    !p.isHeader && (st == MatchStatus.MISSING || (includeLow && st == MatchStatus.LOW))
                                }
                                val n = GroceryOps.addIngredients(repo, recipe.id, items)
                                snackbar.showSnackbar(if (n == 0) "Nothing to add" else "Added $n item${if (n == 1) "" else "s"} to the grocery list")
                            }
                        },
                        onToggle = { i, c -> fileRepo.setChecked(id, i, c) },
                        onClear = { fileRepo.clearChecked(id) },
                        onAddToGrocery = {
                            scope.launch {
                                val items = view.scaled.filterIndexed { i, p -> !p.isHeader && i !in checks }
                                val n = GroceryOps.addIngredients(repo, recipe.id, items)
                                snackbar.showSnackbar(if (n == 0) "Nothing to add" else "Added $n item${if (n == 1) "" else "s"} to the grocery list")
                            }
                        })
                }
                val directionsPanel: @Composable () -> Unit = {
                    DirectionsPanel(view, onTimer = { label, secs -> startTimer("${recipe.name} · $label", secs) },
                        onLongPress = { editingStep = it })
                }
                if (wide) {
                    Row(Modifier.padding(horizontal = hPad), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Column(Modifier.weight(0.4f)) { ingredientsPanel() }
                        Column(Modifier.weight(0.6f)) { directionsPanel() }
                    }
                } else {
                    Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        ingredientsPanel(); directionsPanel()
                    }
                }
                if (recipe.notes.isNotBlank() || recipe.nutrition.isNotBlank()) {
                    Column(Modifier.padding(horizontal = hPad, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (recipe.notes.isNotBlank()) InfoCard("Notes", recipe.notes)
                        if (recipe.nutrition.isNotBlank()) InfoCard("Nutrition", recipe.nutrition)
                    }
                }
            }
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete recipe?") },
        text = { Text("\"${recipe.name}\" will be removed from all your devices.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; scope.launch { repo.deleteRecipe(id); onDeleted() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
    editingStep?.let { step ->
        StepLinksDialog(view, step, onDismiss = { editingStep = null }) { links ->
            editingStep = null
            scope.launch {
                val m = recipe.stepLinks.toMutableMap()
                if (links == null) m.remove(step) else m[step] = links
                repo.saveRecipe(recipe.copy(stepLinks = m))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaRow(r: Recipe, onSource: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("Prep" to r.prepTime, "Cook" to r.cookTime, "Total" to r.totalTime).filter { it.second.isNotBlank() }.forEach { (k, v) ->
            AssistChip(onClick = {}, label = { Text("$k ${com.trydent.pantry.core.food.TimeText.tidy(v)}") }, leadingIcon = { Icon(Icons.Default.Schedule, null, Modifier.size(18.dp)) })
        }
        if (r.sourceUrl.isNotBlank() || r.sourceName.isNotBlank()) {
            val label = r.sourceName.ifBlank { runCatching { Uri.parse(r.sourceUrl).host?.removePrefix("www.") }.getOrNull() ?: r.sourceUrl }
            AssistChip(onClick = onSource, enabled = r.sourceUrl.isNotBlank(), label = { Text(label, maxLines = 1) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open source", Modifier.size(18.dp)) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScalingControls(base: Double?, factor: Double, onFactor: (Double) -> Unit, system: UnitSystem, onSystem: (UnitSystem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Wraps: on a folded phone the chips don't fit beside the stepper.
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (base != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(end = 8.dp)) {
                val current = base * factor
                FilledTonalIconButton(onClick = { stepServings(current, -1)?.let { onFactor(it / base) } }, enabled = stepServings(current, -1) != null) { Icon(Icons.Default.Remove, "Fewer servings") }
                Column(Modifier.widthIn(min = 84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (abs(current - Math.round(current)) < 0.05) Math.round(current).toString() else "%.1f".format(current), style = MaterialTheme.typography.titleLarge)
                    Text("servings", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { stepServings(current, 1)?.let { onFactor(it / base) } }) { Icon(Icons.Default.Add, "More servings") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0.5 to "½×", 1.0 to "1×", 2.0 to "2×", 3.0 to "3×").forEach { (f, l) ->
                FilterChip(selected = abs(factor - f) < 0.001, onClick = { onFactor(f) }, label = { Text(l) })
            } }
        }
        SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            val opts = listOf(UnitSystem.ORIGINAL to "Original", UnitSystem.US to "US", UnitSystem.METRIC to "Metric")
            opts.forEachIndexed { i, (s, l) ->
                SegmentedButton(selected = system == s, onClick = { onSystem(s) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) }
            }
        }
    }
}

@Composable
private fun IngredientsPanel(view: RecipeView, checks: Set<Int>, matches: List<MatchResult>?, onAddPantryGaps: (includeLow: Boolean) -> Unit, onToggle: (Int, Boolean) -> Unit, onClear: () -> Unit, onAddToGrocery: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ingredients", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (checks.isNotEmpty()) TextButton(onClick = onClear) { Text("Clear checks") }
        }
        if (view.recipe.ingredients.isEmpty()) Text("No ingredients", color = MaterialTheme.colorScheme.onSurfaceVariant)
        view.scaled.forEachIndexed { i, p ->
            if (p.isHeader) {
                Text(FoodSafe.headerText(p.raw), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
            } else {
                val checked = i in checks
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { onToggle(i, !checked) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked, null, modifier = Modifier.padding(horizontal = 4.dp))
                    Text(view.ingredientTexts[i], style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (checked) LineThrough else null,
                        modifier = Modifier.alpha(if (checked) 0.5f else 1f).padding(vertical = 6.dp).weight(1f, fill = false))
                    when (matches?.getOrNull(i)?.status) {
                        MatchStatus.HAVE, MatchStatus.STAPLE -> Icon(Icons.Default.CheckCircle, "In your pantry",
                            Modifier.padding(start = 8.dp, end = 4.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        MatchStatus.LOW -> Icon(Icons.Default.RemoveCircle, "Running low",
                            Modifier.padding(start = 8.dp, end = 4.dp).size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                        else -> {}
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val missing = matches?.count { it.status == MatchStatus.MISSING } ?: 0
        val low = matches?.count { it.status == MatchStatus.LOW } ?: 0
        if (missing > 0) FilledTonalButton(onClick = { onAddPantryGaps(false) }) {
            Icon(Icons.Default.Kitchen, null); Spacer(Modifier.width(8.dp)); Text("Add missing to grocery list ($missing)")
        }
        if (low > 0) TextButton(onClick = { onAddPantryGaps(true) }) { Text("Add missing and running low (${missing + low})") }
        // With a pantry to compare against, the missing things are what one usually wants; this is the second choice.
        val all: @Composable RowScope.() -> Unit = {
            Icon(Icons.Default.AddShoppingCart, null); Spacer(Modifier.width(8.dp)); Text(if (checks.isEmpty()) "Add all to grocery list" else "Add unchecked to grocery list")
        }
        val any = view.parsed.any { !it.isHeader }
        if (missing > 0) TextButton(onClick = onAddToGrocery, enabled = any, content = all)
        else FilledTonalButton(onClick = onAddToGrocery, enabled = any, content = all)
    }
}

@Composable
fun stepAnnotated(step: StepRender, onTimer: (String, Int) -> Unit, baseStyle: SpanStyle = SpanStyle()): AnnotatedString {
    val primary = MaterialTheme.colorScheme.primary
    return remember(step, primary) {
        buildAnnotatedString {
            var pos = 0
            val events = (step.annotations.map { Triple(it.first, it.last + 1, null as com.trydent.pantry.core.food.TimerSpan?) } +
                step.timers.map { Triple(it.start, it.end, it as com.trydent.pantry.core.food.TimerSpan?) }).sortedBy { it.first }
            for ((s, e, t) in events) {
                if (s < pos || e > step.text.length) continue
                append(step.text.substring(pos, s))
                val seg = step.text.substring(s, e)
                if (t == null) withStyle(SpanStyle(color = primary, fontWeight = FontWeight.SemiBold)) { append(seg) }
                else withLink(LinkAnnotation.Clickable(
                    tag = "timer",
                    styles = TextLinkStyles(SpanStyle(color = primary, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)),
                    linkInteractionListener = { onTimer(t.label.ifBlank { seg }, maxOf(t.maxSeconds, t.minSeconds)) },
                )) { append(seg) }
                pos = e
            }
            append(step.text.substring(pos))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DirectionsPanel(view: RecipeView, onTimer: (String, Int) -> Unit, onLongPress: (Int) -> Unit) {
    Column {
        Text("Directions", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
        if (view.steps.isEmpty()) Text("No directions", color = MaterialTheme.colorScheme.onSurfaceVariant)
        var n = 0
        view.steps.forEachIndexed { i, step ->
            if (step.isHeader) {
                Text(step.text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
            } else {
                n++
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .combinedClickable(onClick = {}, onLongClick = { onLongPress(i) }, onLongClickLabel = "Edit ingredients for this step")
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(32.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text("$n", style = MaterialTheme.typography.labelLarge) }
                    }
                    Text(stepAnnotated(step, onTimer), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.1f), modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp).fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun StepLinksDialog(view: RecipeView, step: Int, onDismiss: () -> Unit, onSave: (List<Int>?) -> Unit) {
    val selected = remember { view.linkedIngredients(step).toMutableStateList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ingredients in this step") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Amounts of the checked ingredients are shown next to this step.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                view.parsed.forEachIndexed { i, p ->
                    if (p.isHeader) return@forEachIndexed
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { if (i in selected) selected.remove(i) else selected.add(i) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(i in selected, null)
                        Text(view.ingredientTexts[i], Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected.toList().sorted()) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (view.recipe.stepLinks.containsKey(step)) TextButton(onClick = { onSave(null) }) { Text("Reset to automatic") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
