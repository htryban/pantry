package com.trydent.pantry.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.Recipe

/** Recipe picture: local photo, else the page image URL, else a placeholder. */
@Composable
fun RecipeImage(recipe: Recipe, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val repo = PantryApp.repo
    val model: Any? = remember(recipe.photo, recipe.imageUrl) {
        repo.photoFile(recipe.photo) ?: recipe.imageUrl.takeIf { it.isNotBlank() }
    }
    if (model == null) {
        Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.RestaurantMenu, null, tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .5f),
                modifier = Modifier.fillMaxSize(.3f))
        }
    } else {
        AsyncImage(model, contentDescription, modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentScale = ContentScale.Crop)
    }
}
