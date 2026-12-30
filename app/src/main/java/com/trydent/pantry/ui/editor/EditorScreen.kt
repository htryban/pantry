package com.trydent.pantry.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.trydent.pantry.PantryApp
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.common.fileRepo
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
        val before = id?.let { repo.recipe(it) }
        if (before == null || (before.ingredients == recipe.ingredients && before.directions == recipe.directions)) repo.saveRecipe(recipe)
        else {
            // Lines moved: check marks and step amounts are stored by line number, so they move along.
            val ing = EditKeep.map(before.ingredients, recipe.ingredients)
            val links = EditKeep.links(recipe.stepLinks, EditKeep.map(before.directions, recipe.directions), ing)
            val checked = fileRepo.checkedIngredients(recipe.id).value
            repo.saveRecipe(recipe.copy(stepLinks = links))
            if (checked.isNotEmpty()) {
                fileRepo.clearChecked(recipe.id)
                checked.mapNotNull { ing.getOrNull(it) }.forEach { fileRepo.setChecked(recipe.id, it, true) }
            }
        }
        if (photo != null) repo.setPhoto(recipe.id, photo)
        else if (remove) repo.clearPhoto(recipe.id)
        onDone(recipe.id)
    }
}
