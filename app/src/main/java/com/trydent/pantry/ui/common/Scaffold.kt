package com.trydent.pantry.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.FabPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * How much of the screen's bottom the floating dock covers (folded: the pill along the bottom).
 * The screens run on under it, so what they show goes behind it; their bottom padding grows by it,
 * so a list can still scroll its last items out from behind.
 */
val LocalBottomOverlay = compositionLocalOf { 0.dp }

/** Unfolded with the tabs docked across the top: the screens sit right under the dock. */
val LocalDockOnTop = compositionLocalOf { false }

/**
 * Material's Scaffold, with the floating dock counted in its insets (see [LocalBottomOverlay]): a
 * screen's bottom padding, its floating button and snackbars keep clear of the dock. Every screen uses this one.
 *
 * With [avoidKeyboard] the whole screen, bottom bar included, ends above the open keyboard, so a field near the
 * bottom scrolls into view and the last rows can be reached.
 */
@Composable
fun Scaffold(
    modifier: Modifier = Modifier,
    avoidKeyboard: Boolean = true,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets.add(WindowInsets(bottom = LocalBottomOverlay.current)),
    content: @Composable (PaddingValues) -> Unit,
) = androidx.compose.material3.Scaffold(
    modifier = if (avoidKeyboard) modifier.imePadding() else modifier,
    topBar = topBar,
    bottomBar = bottomBar,
    snackbarHost = snackbarHost,
    floatingActionButton = floatingActionButton,
    floatingActionButtonPosition = floatingActionButtonPosition,
    containerColor = containerColor,
    contentColor = contentColor,
    contentWindowInsets = contentWindowInsets,
    content = content,
)

/** The horizontal room a column of this max width leaves on each side of a window [total] wide. */
fun centerPad(total: androidx.compose.ui.unit.Dp, max: androidx.compose.ui.unit.Dp) = ((total - max) / 2).coerceAtLeast(0.dp)
