package com.trydent.pantry.ui.cook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trydent.pantry.PantryApp
import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.ui.common.RecipeView
import com.trydent.pantry.ui.common.formatDuration
import com.trydent.pantry.ui.detail.stepAnnotated
import com.trydent.pantry.ui.dev.FoodSafe
import com.trydent.pantry.ui.timer.LocalStartTimer
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun CookScreen(id: String, factor: Double, system: UnitSystem, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val recipe = PantryApp.repo.recipes.collectAsState().value.firstOrNull { it.id == id }
    if (recipe == null) { LaunchedEffect(Unit) { onClose() }; return }
    val view = remember(recipe, factor, system) { RecipeView(recipe, factor, system) }
    val checks by com.trydent.pantry.ui.common.fileRepo.checkedIngredients(id).collectAsState()
    val startTimer = LocalStartTimer.current

    val stepIdx = remember(view) { view.steps.indices.filter { !view.steps[it].isHeader } }
    val sectionFor = remember(view) {
        var cur = ""
        view.steps.map { if (it.isHeader) { cur = it.text; "" } else cur }
    }
    val total = stepIdx.size + 2
    val pager = rememberPagerState { total }

    val view0 = LocalView.current
    DisposableEffect(Unit) { view0.keepScreenOn = true; onDispose { view0.keepScreenOn = false } }

    val progress by animateFloatAsState(pager.currentPage / (total - 1).coerceAtLeast(1).toFloat(), label = "p")

    Scaffold(
        topBar = {
            Column {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Exit cooking mode") }
                    Column(Modifier.weight(1f)) {
                        Text(recipe.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            when (pager.currentPage) { 0 -> "Ingredients prep"; total - 1 -> "Done"; else -> "Step ${pager.currentPage} of ${stepIdx.size}" },
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
        },
        bottomBar = {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    enabled = pager.currentPage > 0, modifier = Modifier.weight(1f).height(56.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null); Spacer(Modifier.width(8.dp)); Text("Back")
                }
                if (pager.currentPage < total - 1) Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    modifier = Modifier.weight(1f).height(56.dp)) {
                    Text(if (pager.currentPage == 0) "Start" else "Next"); Spacer(Modifier.width(8.dp)); Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                } else Button(onClick = onClose, modifier = Modifier.weight(1f).height(56.dp)) { Text("Finish") }
            }
        },
    ) { pad ->
        HorizontalPager(pager, Modifier.padding(pad).fillMaxSize(), beyondViewportPageCount = 1) { page ->
            Box(
                Modifier.fillMaxSize().pointerInput(page, total) {
                    detectTapGestures { o ->
                        val target = when { o.x < size.width * 0.25f -> page - 1; o.x > size.width * 0.75f -> page + 1; else -> page }
                        if (target != page && target in 0 until total) scope.launch { pager.animateScrollToPage(target) }
                    }
                },
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.widthIn(max = 1100.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    when (page) {
                        0 -> PrepPage(view, checks) { i, c -> com.trydent.pantry.ui.common.fileRepo.setChecked(id, i, c) }
                        total - 1 -> DonePage(recipe.name)
                        else -> {
                            val si = stepIdx[page - 1]
                            val step = view.steps[si]
                            val wide = LocalConfiguration.current.screenWidthDp >= 700
                            val onTimer = { l: String, s: Int -> startTimer("${recipe.name} · $l", s) }
                            val text: @Composable ColumnScope.() -> Unit = {
                                if (sectionFor[si].isNotBlank()) Text(sectionFor[si], style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    stepAnnotated(step, onTimer),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = if (wide) 32.sp else 28.sp, lineHeight = if (wide) 46.sp else 40.sp),
                                )
                            }
                            val side: @Composable ColumnScope.() -> Unit = {
                                if (step.timers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    step.timers.forEach { sp ->
                                        val secs = maxOf(sp.maxSeconds, sp.minSeconds)
                                        AssistChip(
                                            onClick = { onTimer(sp.label, secs) },
                                            label = { Text("Timer ${formatDuration(secs.toLong())}") },
                                            leadingIcon = { Icon(Icons.Default.Timer, null, Modifier.size(18.dp)) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        )
                                    }
                                }
                                val used = view.fullIngredients(si)
                                val partial = view.partialIngredients(si)
                                if (used.isNotEmpty() || partial.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), shape = RoundedCornerShape(20.dp)) {
                                    Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (used.isNotEmpty()) {
                                            Text("You'll use", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            used.forEach { Text(view.ingredientTexts[it], style = MaterialTheme.typography.titleMedium) }
                                        }
                                        if (partial.isNotEmpty()) Text(
                                            "Part of: " + partial.joinToString(", ") { view.parsed[it].name.ifBlank { view.ingredientTexts[it] } },
                                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                                Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(20.dp), content = text)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp), content = side)
                            } else { text(); side() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.PrepPage(view: RecipeView, checks: Set<Int>, onToggle: (Int, Boolean) -> Unit) {
    Text("Get ready", style = MaterialTheme.typography.headlineMedium)
    Text("Check off what you've got out. Swipe left to start.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    view.scaled.forEachIndexed { i, p ->
        if (p.isHeader) Text(FoodSafe.headerText(p.raw), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        else {
            val c = i in checks
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable { onToggle(i, !c) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(c, null, Modifier.padding(end = 12.dp))
                Text(view.ingredientTexts[i], style = MaterialTheme.typography.titleMedium, textDecoration = if (c) TextDecoration.LineThrough else null)
            }
        }
    }
}

@Composable
private fun ColumnScope.DonePage(name: String) {
    Spacer(Modifier.height(48.dp))
    Icon(Icons.Default.CheckCircle, null, Modifier.size(96.dp).align(Alignment.CenterHorizontally), tint = MaterialTheme.colorScheme.primary)
    Text("All done!", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Text("Enjoy your $name.", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}
