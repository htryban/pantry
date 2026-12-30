package com.trydent.pantry.ui.pantry

import com.trydent.pantry.core.ai.GeneratedRecipe
import com.trydent.pantry.core.ai.Substitution
import com.trydent.pantry.core.ai.Suggestion
import com.trydent.pantry.core.ai.Suggestions
import com.trydent.pantry.model.*
import org.junit.Assert.*
import org.junit.Test

class IdeaCheckTest {
    private fun item(name: String, status: PantryStatus = PantryStatus.IN_STOCK) = PantryItem(id = name, name = name, status = status)
    private val pantry = listOf(item("Chicken breast"), item("Penne"), item("Garlic"), item("Avocado"), item("Olive oil"), item("Butter", PantryStatus.OUT), item("Yogurt"))
    private fun idea(title: String, vararg lines: String, missing: List<String> = emptyList(), subs: List<Substitution> = emptyList()) =
        Suggestion(title = title, missing = missing, substitutions = subs, recipe = GeneratedRecipe(ingredients = lines.toList(), directions = listOf("Cook.")))
    private fun settle(s: Suggestions, recipes: List<Recipe> = emptyList(), servings: Int = 4) = IdeaCheck.settle(s, pantry, recipes, servings)

    @Test fun makeNowThatNeedsShoppingMoves() {
        val r = settle(Suggestions(makeNow = listOf(idea("A", "1 lb penne", "2 cloves garlic"), idea("B", "1 lb penne", "1 tbsp butter", "1 cup heavy cream"))))
        assertEquals(listOf("A"), r.makeNow.map { it.title })
        assertEquals(listOf("1 tbsp butter", "1 cup heavy cream"), r.quickTrip.single().missing)
    }

    @Test fun thingsOnHandAreNotOnTheShoppingList() {
        val r = settle(Suggestions(quickTrip = listOf(idea("A", "1 lb chicken breast", "1 avocado, sliced", missing = listOf("1 lb chicken breast")))))
        assertEquals("A", r.makeNow.single().title)
        assertTrue(r.makeNow.single().missing.isEmpty())
    }

    @Test fun savedRecipesUseTheirOwnLinesAtTheServingsAsked() {
        val saved = Recipe(id = "s", name = "Fajita Pasta", servingsCount = 4.0, ingredients = listOf("1 lb chicken breasts", "2 cups chicken broth", "8 oz penne"))
        val r = settle(Suggestions(quickTrip = listOf(Suggestion(title = "Fajita Pasta", savedRecipeId = "s", missing = listOf("1 lb chicken breast")))), listOf(saved), 8)
        assertEquals(listOf("4 cups chicken broth"), r.quickTrip.single().missing)
    }

    @Test fun swaps() {
        val r = settle(Suggestions(withSwaps = listOf(
            idea("Same", "1 lb chicken breast", subs = listOf(Substitution("chicken breast", "1 lb chicken breast"))),
            idea("Good", "1 lb penne", "1 cup sour cream", subs = listOf(Substitution("yogurt", "sour cream"))),
            idea("Water", "2 cups water", "1 avocado", subs = listOf(Substitution("yogurt", "1 cup water"))),
            idea("Two", "1 lb penne", "1 cup alfredo sauce", subs = listOf(Substitution("Yogurt and garlic", "alfredo sauce"))),
            idea("Not here", "1 lb penne", "1 cup sour cream", subs = listOf(Substitution("creme fraiche", "sour cream"))),
        )))
        assertEquals(listOf("Same", "Water"), r.makeNow.map { it.title }); assertTrue(r.makeNow.all { it.substitutions.isEmpty() })
        assertEquals(listOf("Good", "Two"), r.withSwaps.map { it.title })
        assertEquals("Not here", r.quickTrip.single().title)
    }

    @Test fun flourIsNotBread() {
        val pantry = listOf(PantryItem(id = "f", name = "All-purpose flour"), PantryItem(id = "e", name = "Eggs"))
        val toast = idea("Toast", "2 eggs", "1 loaf sliced bread", subs = listOf(Substitution("All-purpose flour", "1 loaf of sliced bread")))
        val thick = idea("Soup", "2 eggs", "1 tbsp cornstarch", subs = listOf(Substitution("All-purpose flour", "cornstarch")))
        val r = IdeaCheck.settle(Suggestions(withSwaps = listOf(toast, thick)), pantry, emptyList(), 4)
        assertEquals(listOf("1 loaf sliced bread"), r.quickTrip.single().missing)
        assertEquals("Soup", r.withSwaps.single().title)
    }

    @Test fun swapsDropCopiedPantryColumns() {
        val json = """{"makeNow":[],"quickTrip":[],"withSwaps":[{"title":"Bake","recipe":{"ingredients":["1 jar marinara sauce"],"directions":["Bake."]},"substitutions":[{"use":"Crushed tomatoes | 1 can","instead":"Marinara sauce","note":""}]}],"note":""}"""
        val s = com.trydent.pantry.core.ai.PantryChef.parseSuggestions(json, emptySet())
        assertEquals("Crushed tomatoes", s.withSwaps.single().substitutions.single().use)
    }

    @Test fun oilOptionalAndLongLists() {
        val r = settle(Suggestions(makeNow = listOf(
            idea("Oil", "2 tbsp vegetable oil", "1 lb penne", "fresh basil, for garnish"),
            idea("Far", "1 squid", "1 daikon", "2 sheets nori", "1 cup dashi", "3 tbsp miso"),
        ), quickTrip = listOf(idea("oil", "1 lb penne"))))
        assertEquals(listOf("Oil"), r.makeNow.map { it.title })
        assertTrue(r.quickTrip.isEmpty())
    }

    @Test fun request() {
        assertEquals("quick. Kind of dish: Italian, Dinner", AskLogic.request("quick", listOf("Italian", "Dinner")))
        assertEquals("Italian", AskLogic.request("", listOf("Italian")))
        assertEquals("italian soup", AskLogic.request("italian soup", listOf("Italian")))
    }
}
