package com.trydent.pantry.ui.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.ui.graphics.vector.ImageVector

/** The app's tabs, in dock order. */
enum class Tab(val label: String, val selectedIcon: ImageVector, val icon: ImageVector) {
    Recipes("Recipes", Icons.Filled.MenuBook, Icons.Outlined.MenuBook),
    Pantry("Pantry", Icons.Filled.Kitchen, Icons.Outlined.Kitchen),
    Grocery("Grocery", Icons.Filled.ShoppingCart, Icons.Outlined.ShoppingCart),
    Settings("Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
}

/**
 * How the tabs are laid out for a window: [rail] (unfolded, tablets, a phone on its side) puts the dock
 * across the top or down the right [side]; otherwise it is the pill along the bottom. A [short] window
 * (a phone on its side) always uses the side and has no toggle.
 */
data class NavLayout(val rail: Boolean, val side: Boolean, val short: Boolean) {
    val dockOnTop get() = rail && !side
    val canToggle get() = rail && !short
}

const val RailMinWidthDp = 600f
const val ShortHeightDp = 480f
/** The recipes tab shows the list next to the open recipe when its own area is at least this wide. */
const val ListDetailMinWidthDp = 600f

fun navLayout(widthDp: Float, heightDp: Float, dockSidePref: Boolean): NavLayout {
    val short = heightDp < ShortHeightDp
    val rail = widthDp >= RailMinWidthDp
    return NavLayout(rail = rail, side = dockSidePref || short, short = short)
}

fun listDetail(bodyWidthDp: Float) = bodyWidthDp >= ListDetailMinWidthDp
