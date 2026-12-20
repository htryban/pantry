package com.trydent.pantry.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.Recipe
import java.util.UUID

/** Create (id == null) or edit a recipe. [onDone] receives the saved recipe id. */
@Composable
fun EditorScreen(id: String?, onClose: () -> Unit, onDone: (String) -> Unit) {
    val repo = PantryApp.repo
    val draft = remember(id) {
        val existing = id?.let { repo.recipe(it) }
        RecipeDraft(existing ?: Recipe(id = UUID.randomUUID().toString(), createdAt = System.currentTimeMillis()))
    }
    RecipeFormScreen(
        title = if (id == null) "New recipe" else "Edit recipe",
        saveLabel = "Save",
        draft = draft,
        onClose = onClose,
    ) { recipe, photo, remove ->
        repo.saveRecipe(recipe)
        if (photo != null) repo.setPhoto(recipe.id, photo)
        else if (remove) repo.clearPhoto(recipe.id)
        onDone(recipe.id)
    }
}
