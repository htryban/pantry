package com.trydent.pantry.ui.nav

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import androidx.savedstate.serialization.SavedStateConfiguration
import android.net.Uri
import com.trydent.pantry.ui.imports.rememberPaprikaImport
import androidx.navigation3.ui.NavDisplay
import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.ui.categories.CategoriesScreen
import com.trydent.pantry.ui.cook.CookScreen
import com.trydent.pantry.ui.detail.RecipeDetailScreen
import com.trydent.pantry.ui.dev.FoodSafe
import com.trydent.pantry.ui.editor.EditorScreen
import com.trydent.pantry.ui.grocery.GroceryScreen
import com.trydent.pantry.ui.imports.ImportUrlScreen
import com.trydent.pantry.ui.recipes.RecipesPane
import com.trydent.pantry.ui.settings.SettingsScreen
import com.trydent.pantry.ui.timer.ProvideTimers
import com.trydent.pantry.ui.timer.TimersPill

@Serializable sealed interface Route : NavKey
@Serializable data object Home : Route
@Serializable data class Detail(val id: String) : Route
@Serializable data class Editor(val id: String?) : Route
@Serializable data class ImportUrl(val url: String?) : Route
@Serializable data class Cook(val id: String, val factor: Double, val system: UnitSystem) : Route
@Serializable data object Categories : Route

private val navConfig = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(Home::class, Home.serializer())
            subclass(Detail::class, Detail.serializer())
            subclass(Editor::class, Editor.serializer())
            subclass(ImportUrl::class, ImportUrl.serializer())
            subclass(Cook::class, Cook.serializer())
            subclass(Categories::class, Categories.serializer())
        }
    }
}

/** App root: back stack, share-sheet intake and the always-on timers pill. */
@Composable
fun PantryRoot(sharedText: String?, onSharedConsumed: () -> Unit, openedFile: Uri? = null, onFileConsumed: () -> Unit = {}) {
    val stack = rememberNavBackStack(navConfig, Home)
    val paprika = rememberPaprikaImport()
    LaunchedEffect(openedFile) { if (openedFile != null) { paprika.offer(openedFile); onFileConsumed() } }
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            val url = FoodSafe.findUrl(sharedText)
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
            push(ImportUrl(url ?: sharedText.trim()))
            onSharedConsumed()
        }
    }

    ProvideTimers {
        Box(Modifier.fillMaxSize()) {
            NavDisplay(
                backStack = stack,
                onBack = { pop() },
                entryProvider = entryProvider {
                    entry<Home> {
                        HomeScreen(
                            onOpen = { push(Detail(it)) },
                            onNew = { push(Editor(null)) },
                            onImportUrl = { push(ImportUrl(null)) },
                            onEdit = { push(Editor(it)) },
                            onCook = { id, f, s -> push(Cook(id, f, s)) },
                            onCategories = { push(Categories) },
                        )
                    }
                    entry<Detail> { r ->
                        RecipeDetailScreen(r.id, onBack = ::pop, onEdit = { push(Editor(r.id)) },
                            onCook = { f, s -> push(Cook(r.id, f, s)) }, onDeleted = ::pop)
                    }
                    entry<Editor> { r ->
                        EditorScreen(r.id, onClose = ::pop, onDone = { id ->
                            // after creating, replace the editor with the detail view
                            pop(); if (r.id == null) push(Detail(id))
                        })
                    }
                    entry<ImportUrl> { r ->
                        ImportUrlScreen(r.url, onClose = ::pop,
                            onManual = { pop(); push(Editor(null)) },
                            onSaved = { id -> pop(); push(Detail(id)) })
                    }
                    entry<Cook> { r -> CookScreen(r.id, r.factor, r.system, onClose = ::pop) }
                    entry<Categories> { CategoriesScreen(onBack = ::pop) }
                },
            )
            TimersPill(Modifier.align(Alignment.TopCenter))
        }
    }
}

private enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val iconOff: androidx.compose.ui.graphics.vector.ImageVector) {
    Recipes("Recipes", Icons.Filled.MenuBook, Icons.Outlined.MenuBook),
    Grocery("Grocery", Icons.Filled.ShoppingCart, Icons.Outlined.ShoppingCart),
    Settings("Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
}

@Composable
private fun HomeScreen(
    onOpen: (String) -> Unit, onNew: () -> Unit, onImportUrl: () -> Unit, onEdit: (String) -> Unit,
    onCook: (String, Double, UnitSystem) -> Unit, onCategories: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Recipes) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 700.dp
        Scaffold(
            bottomBar = {
                if (!wide) NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(tab == t, { tab = t }, { Icon(if (tab == t) t.icon else t.iconOff, null) }, label = { Text(t.label) })
                    }
                }
            },
        ) { pad ->
            Row(Modifier.fillMaxSize().padding(if (wide) PaddingValues(0.dp) else pad)) {
                if (wide) NavigationRail {
                    Spacer(Modifier.weight(1f))
                    Tab.entries.forEach { t ->
                        NavigationRailItem(tab == t, { tab = t }, { Icon(if (tab == t) t.icon else t.iconOff, null) }, label = { Text(t.label) })
                    }
                    Spacer(Modifier.weight(1f))
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (tab) {
                        Tab.Recipes -> if (wide) {
                            Row(Modifier.fillMaxSize()) {
                                RecipesPane(selected, onOpen = { selected = it }, onNew = onNew, onImportUrl = onImportUrl,
                                    onEditCategories = onCategories, modifier = Modifier.width(400.dp).fillMaxHeight())
                                VerticalDivider()
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    val id = selected
                                    if (id == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("Select a recipe", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else key(id) {
                                        RecipeDetailScreen(id, onBack = null, onEdit = { onEdit(id) },
                                            onCook = { f, s -> onCook(id, f, s) }, onDeleted = { selected = null })
                                    }
                                }
                            }
                        } else RecipesPane(null, onOpen = onOpen, onNew = onNew, onImportUrl = onImportUrl, onEditCategories = onCategories)
                        Tab.Grocery -> GroceryScreen()
                        Tab.Settings -> SettingsScreen(onCategories = onCategories)
                    }
                }
            }
        }
    }
}
