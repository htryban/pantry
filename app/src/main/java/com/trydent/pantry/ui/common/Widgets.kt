package com.trydent.pantry.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.trydent.pantry.ui.theme.Accent
import com.trydent.pantry.ui.theme.LocalDarkTheme
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.Recipe

/** An icon on a rounded tile in one of the shared accent colors, as in Trydent Files' lists. */
@Composable
fun IconTile(icon: ImageVector, accent: Accent, modifier: Modifier = Modifier) {
    val tone = accent.tone(LocalDarkTheme.current)
    Box(modifier.size(40.dp).background(tone.container, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = tone.content)
    }
}

/** Recipe picture: local photo, else the page image URL, else a placeholder. */
@Composable
fun RecipeImage(recipe: Recipe, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val repo = PantryApp.repo
    val model: Any? = remember(recipe.photo, recipe.imageUrl) {
        repo.photoFile(recipe.photo) ?: recipe.imageUrl.takeIf { it.isNotBlank() }
    }
    if (model == null) {
        val cs = MaterialTheme.colorScheme
        BoxWithConstraints(
            modifier.background(Brush.linearGradient(listOf(cs.primaryContainer, cs.surfaceContainerHigh))),
            contentAlignment = Alignment.Center,
        ) {
            val letter = recipe.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase()
            Icon(Icons.Default.Restaurant, null, tint = cs.secondary.copy(alpha = .16f), modifier = Modifier.fillMaxSize(.7f))
            if (letter != null) Text(letter, color = cs.secondary,
                fontSize = (minOf(maxWidth, maxHeight).value * 0.4f).coerceIn(20f, 96f).sp, fontWeight = FontWeight.SemiBold)
        }
    } else {
        AsyncImage(model, contentDescription, modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentScale = ContentScale.Crop)
    }
}
