package com.trydent.pantry.core.importer

import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.common.RecipeView
import com.trydent.pantry.ui.common.shareText
import org.junit.Assert.*
import org.junit.Test

class TextRecipeTest {
    private val guac = Recipe(
        id = "x", name = "Guacamole", sourceUrl = "https://example.com/guac", servings = "4 servings", servingsCount = 4.0, prepTime = "10 min",
        ingredients = listOf("3 ripe avocados", "1 lime, juiced", "For the top:", "2 tbsp cilantro, chopped"),
        directions = listOf("Mash the avocados.", "To finish:", "Stir in 2 tbsp cilantro."), notes = "Eat it today.",
    )

    @Test fun readsWhatPantryShares() {
        val r = TextRecipe.parse(shareText(RecipeView(guac, 1.0, UnitSystem.ORIGINAL)))!!
        assertEquals("Guacamole", r.name)
        assertEquals("https://example.com/guac", r.sourceUrl)
        assertEquals(4.0, r.servingsCount!!, 0.0)
        assertEquals("10 min", r.prepTime)
        assertEquals(guac.ingredients, r.ingredients)
        assertEquals(guac.directions, r.directions)
        assertEquals("Eat it today.", r.notes)
    }

    @Test fun sharesTheAmountsOnScreen() {
        val t = shareText(RecipeView(guac, 2.0, UnitSystem.ORIGINAL))
        assertTrue(t, "Servings: 8" in t)
        assertTrue(t, "- 6 ripe avocados" in t)
        assertTrue(t, "4 tbsp cilantro" in t || "¼ cup cilantro" in t)
        assertFalse(t, "Servings: 4" in t)
    }

    @Test fun readsCopiedText() {
        val r = TextRecipe.parse("**Pancakes**\nServes 4\n\nINGREDIENTS:\n• 1 cup flour\n• 1 egg\n\nMethod\nStep 1: Mix.\n2) Fry for 2 minutes.\n")!!
        assertEquals("Pancakes", r.name)
        assertEquals(4.0, r.servingsCount!!, 0.0)
        assertEquals(listOf("1 cup flour", "1 egg"), r.ingredients)
        assertEquals(listOf("Mix.", "Fry for 2 minutes."), r.directions)
    }

    @Test fun otherTextIsNotARecipe() {
        assertNull(TextRecipe.parse("Look at this https://example.com/recipe"))
        assertNull(TextRecipe.parse("The ingredients are great, try it"))
        assertNull(TextRecipe.parse("Ingredients\n"))
    }
}
