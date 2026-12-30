package com.trydent.pantry.ui.nav

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import com.trydent.pantry.ui.common.LocalBottomOverlay
import com.trydent.pantry.ui.common.LocalDockOnTop
import com.trydent.pantry.ui.common.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import androidx.compose.foundation.background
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
import com.trydent.pantry.ui.pantry.PantryScreen
import com.trydent.pantry.ui.pantry.AskScreen
import com.trydent.pantry.ui.pantry.BarcodeScanScreen
import com.trydent.pantry.ui.pantry.PhotoScanScreen
import com.trydent.pantry.ui.pantry.ReceiptScanScreen
import com.trydent.pantry.ui.ai.AiSettingsScreen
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
@Serializable data object Ask : Route
@Serializable data object AiSettings : Route
@Serializable data object ReceiptScan : Route
@Serializable data object BarcodeScan : Route
@Serializable data object PhotoScan : Route

private val navConfig = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(Home::class, Home.serializer())
            subclass(Detail::class, Detail.serializer())
            subclass(Editor::class, Editor.serializer())
            subclass(ImportUrl::class, ImportUrl.serializer())
            subclass(Cook::class, Cook.serializer())
            subclass(Categories::class, Categories.serializer())
            subclass(Ask::class, Ask.serializer())
            subclass(AiSettings::class, AiSettings.serializer())
            subclass(ReceiptScan::class, ReceiptScan.serializer())
            subclass(BarcodeScan::class, BarcodeScan.serializer())
            subclass(PhotoScan::class, PhotoScan.serializer())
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
            // A whole recipe as text (say, shared from another Pantry) is read as it is, even when it names its web page.
            val whole = com.trydent.pantry.core.importer.TextRecipe.parse(sharedText) != null
            push(ImportUrl(if (whole) sharedText else url ?: sharedText.trim()))
            onSharedConsumed()
        }
    }

    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { Prefs(ctx.applicationContext) }
    val initialSide = remember { runBlocking { prefs.dockSide.first() } }
    val dockSide by prefs.dockSide.collectAsState(initialSide)
    val scope = rememberCoroutineScope()

    ProvideTimers {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val layout = navLayout(maxWidth.value, maxHeight.value, dockSide)
            NavDisplay(
                backStack = stack,
                onBack = { pop() },
                entryProvider = entryProvider {
                    entry<Home> {
                        HomeScreen(
                            layout = layout,
                            onToggleDock = { scope.launch { prefs.setDockSide(!dockSide) } },
                            onOpen = { push(Detail(it)) },
                            onNew = { push(Editor(null)) },
                            onImportUrl = { push(ImportUrl(null)) },
                            onEdit = { push(Editor(it)) },
                            onCook = { id, f, s -> push(Cook(id, f, s)) },
                            onCategories = { push(Categories) },
                            onAsk = { push(Ask) },
                            onScanReceipt = { push(ReceiptScan) },
                            onScanBarcodes = { push(BarcodeScan) },
                            onScanPhoto = { push(PhotoScan) },
                            onAiSettings = { push(AiSettings) },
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
                    entry<Ask> { AskScreen(onBack = ::pop, onOpenRecipe = { push(Detail(it)) }, onAiSettings = { push(AiSettings) }) }
                    entry<AiSettings> { AiSettingsScreen(onBack = ::pop) }
                    entry<ReceiptScan> { ReceiptScanScreen(onBack = ::pop, onAiSettings = { push(AiSettings) }) }
                    entry<BarcodeScan> { BarcodeScanScreen(onBack = ::pop) }
                    entry<PhotoScan> { PhotoScanScreen(onBack = ::pop, onAiSettings = { push(AiSettings) }) }
                },
            )
            // Under the dock when it is a pill across the top (only the Home screen has the dock).
            val pillDrop by animateDpAsState(
                if (stack.lastOrNull() is Home && layout.dockOnTop) Dock.PillHeight + Dock.Margin else 0.dp, label = "timers drop")
            TimersPill(Modifier.align(Alignment.TopCenter).padding(top = pillDrop))
        }
    }
}

@Composable
private fun HomeScreen(
    layout: NavLayout, onToggleDock: () -> Unit,
    onOpen: (String) -> Unit, onNew: () -> Unit, onImportUrl: () -> Unit, onEdit: (String) -> Unit,
    onCook: (String, Double, UnitSystem) -> Unit, onCategories: () -> Unit,
    onAsk: () -> Unit, onScanReceipt: () -> Unit, onScanBarcodes: () -> Unit, onScanPhoto: () -> Unit, onAiSettings: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Recipes) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var addSheet by remember { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    val density = LocalDensity.current
    val sys = WindowInsets.systemBars
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The recipes tab's own room: the window less the card down the side.
        val bodyWidth = if (layout.rail && layout.side) maxWidth - Dock.CardWidth - Dock.Margin * 2 else maxWidth
        val split = listDetail(bodyWidth.value)
        // Folded while a recipe was open beside the list: it opens as its own screen, so the user keeps their place.
        LaunchedEffect(split) {
            val id = selected
            if (!split && id != null) { selected = null; onOpen(id) }
        }
        BackHandler(enabled = split && tab == Tab.Recipes && selected != null) { selected = null }

        // The add button rides in the card's bottom corner when the dock is on the side and the tabs leave room for it;
        // otherwise the recipes pane has its own.
        val tabsBottom = (maxHeight + 68.dp * Tab.entries.size) / 2
        val fabTop = maxHeight - with(density) { sys.getBottom(density).toDp() } - 20.dp - 56.dp
        val cornerFab: (@Composable () -> Unit)? =
            if (layout.rail && layout.side && tab == Tab.Recipes && tabsBottom + 8.dp <= fabTop) {
                { FloatingActionButton(onClick = { addSheet = true }) { Icon(Icons.Default.Add, "Add recipe") } }
            } else null

        CompositionLocalProvider(LocalDockOnTop provides layout.dockOnTop) {
            NavFrame(
                rail = layout.rail,
                side = layout.side,
                cornerFab = cornerFab,
                tabs = Tab.entries,
                selected = tab,
                onSelect = { tab = it },
                actions = emptyList(),
                onToggle = if (layout.canToggle) onToggleDock else null,
            ) {
                holder.SaveableStateProvider(tab.name) {
                    when (tab) {
                        Tab.Recipes -> if (split) {
                            Row(Modifier.fillMaxSize()) {
                                RecipesPane(selected, onOpen = { selected = it }, onNew = onNew, onImportUrl = onImportUrl,
                                    onEditCategories = onCategories, addSheet = addSheet, onAddSheet = { addSheet = it },
                                    showFab = cornerFab == null,
                                    modifier = Modifier.width((bodyWidth * 0.4f).coerceIn(360.dp, 420.dp)).fillMaxHeight())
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
                        } else RecipesPane(null, onOpen = onOpen, onNew = onNew, onImportUrl = onImportUrl, onEditCategories = onCategories,
                            addSheet = addSheet, onAddSheet = { addSheet = it }, showFab = cornerFab == null)
                        Tab.Pantry -> PantryScreen(onScanReceipt = onScanReceipt, onScanBarcodes = onScanBarcodes, onScanPhoto = onScanPhoto, onAsk = onAsk)
                        Tab.Grocery -> GroceryScreen()
                        Tab.Settings -> SettingsScreen(onCategories = onCategories, onAiSettings = onAiSettings)
                    }
                }
            }
        }
    }
}

/**
 * The tabs and the screens (after Trydent Files). Folded, the tabs are a floating pill along the bottom and the
 * screens run on under it (their lists pad for it, see [LocalBottomOverlay]). On a window that gets a rail
 * (unfolded, tablets) they're a dock that is either a pill across the top or a card down the right side, and the
 * dock's own button moves it between the two (see [WideDock]). The screens keep one slot either way, so folding,
 * unfolding and moving the dock keep their state; they jump to their new room at once and the dock travels over them.
 */
@Composable
private fun NavFrame(
    rail: Boolean,
    side: Boolean,
    cornerFab: (@Composable () -> Unit)?,
    tabs: List<Tab>,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    actions: List<DockAction>,
    onToggle: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val sys = WindowInsets.systemBars
    val topInset = sys.getTop(density)
    val bottomInset = sys.getBottom(density)
    val navBarDp = with(density) { bottomInset.toDp() }
    val bottomRoom = Dock.bottomRoom(navBarDp)
    val rightInset = sys.getRight(density, LayoutDirection.Ltr)
    val onSide = !rail || side
    // 0 = across the top, 1 = down the side. Springs between them; folding or unfolding just sets it.
    val move = remember { Animatable(if (onSide) 1f else 0f) }
    LaunchedEffect(side) { if (rail) move.animateTo(if (side) 1f else 0f, Dock.motion()) }
    LaunchedEffect(rail) { move.snapTo(if (onSide) 1f else 0f) }
    // The screens as drawn, for the dock to frost while it moves over them.
    val screensLayer = rememberGraphicsLayer()
    var screensOrigin by remember { mutableStateOf(IntOffset.Zero) }
    // The insets the dock takes care of, so the screens don't pad for them again.
    val covered = when {
        !rail -> WindowInsets(0)
        side -> WindowInsets.systemBars.only(WindowInsetsSides.End)
        else -> WindowInsets.systemBars.only(WindowInsetsSides.Top)
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val margin = with(density) { Dock.Margin.roundToPx() }
            val card = with(density) {
                IntRect(w - rightInset - margin - Dock.CardWidth.roundToPx(), topInset + margin, w - rightInset - margin, h - bottomInset - margin)
            }
            Layout(
                contents = listOf(
                    {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .consumeWindowInsets(covered)
                                .clipToBounds()
                                .drawWithContent {
                                    screensLayer.record { this@drawWithContent.drawContent() }
                                    drawLayer(screensLayer)
                                },
                        ) {
                            CompositionLocalProvider(LocalBottomOverlay provides if (rail) 0.dp else bottomRoom, content = content)
                        }
                    },
                    {
                        if (rail) WideDock(
                            progress = { move.value },
                            side = side,
                            tabs = tabs,
                            selected = selected,
                            onSelect = onSelect,
                            actions = actions,
                            onToggle = onToggle,
                            card = card,
                            pillTop = topInset + margin,
                            backdrop = screensLayer,
                            backdropOrigin = { screensOrigin },
                        ) else BottomDock(tabs, selected, onSelect)
                    },
                    { if (rail && side) cornerFab?.let { f -> Box { f() } } },
                ),
                modifier = Modifier.fillMaxSize(),
            ) { (screens, dock, corner), c ->
                when {
                    !rail -> {
                        val body = screens.first().measure(Constraints.fixed(w, h))
                        val bar = dock.first().measure(c.copy(minWidth = 0, minHeight = 0))
                        layout(w, h) {
                            screensOrigin = IntOffset.Zero
                            body.placeRelative(0, 0)
                            bar.place((w - bar.width) / 2, h - Dock.bottomGap(navBarDp).roundToPx() - bar.height)
                        }
                    }
                    else -> {
                        val bodyTop = if (side) 0 else topInset + margin + Dock.PillHeight.roundToPx() + 4.dp.roundToPx()
                        val bodyW = if (side) (card.left - margin).coerceAtLeast(0) else w
                        val body = screens.first().measure(Constraints.fixed(bodyW, (h - bodyTop).coerceAtLeast(0)))
                        val bar = dock.first().measure(Constraints.fixed(w, h))
                        // The button sits at the bottom of the card, centred on it.
                        val fabSize = 56.dp.roundToPx()
                        val bottomY = card.bottom - 12.dp.roundToPx()
                        val centerX = card.left + card.width / 2
                        val fab = if (cornerFab != null && side) corner.firstOrNull()?.measure(
                            Constraints(maxWidth = (centerX + fabSize / 2).coerceAtLeast(0), maxHeight = bottomY.coerceAtLeast(0)),
                        ) else null
                        layout(w, h) {
                            screensOrigin = IntOffset(0, bodyTop)
                            body.place(0, bodyTop)
                            bar.place(0, 0)
                            fab?.place(centerX + fabSize / 2 - fab.width, bottomY - fab.height)
                        }
                    }
                }
            }
        }
    }
}
