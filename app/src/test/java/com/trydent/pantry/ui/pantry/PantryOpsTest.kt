package com.trydent.pantry.ui.pantry

import com.trydent.pantry.model.Recipe
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryLocation
import org.junit.Assert.assertEquals
import org.junit.Test

class PantryOpsTest {
    @Test fun parsesQuickAdd() {
        val d = PantryOps.parseDraft("2 cans crushed tomatoes")
        assertEquals("Crushed tomatoes", d.name); assertEquals(2.0, d.quantity!!, 0.0); assertEquals("can", d.unit)
        val e = PantryOps.parseDraft("Flour")
        assertEquals("Flour", e.name); assertEquals(null, e.quantity)
    }

    @Test fun guessesLocation() {
        assertEquals(PantryLocation.FRIDGE, PantryOps.guessLocation("Milk"))
        assertEquals(PantryLocation.FRIDGE, PantryOps.guessLocation("eggs"))
        assertEquals(PantryLocation.FRIDGE, PantryOps.guessLocation("Ground beef"))
        assertEquals(PantryLocation.FREEZER, PantryOps.guessLocation("frozen peas"))
        assertEquals(PantryLocation.FREEZER, PantryOps.guessLocation("Ice cream"))
        assertEquals(PantryLocation.SPICES, PantryOps.guessLocation("ground cinnamon"))
        assertEquals(PantryLocation.SPICES, PantryOps.guessLocation("Dried oregano"))
        assertEquals(PantryLocation.SPICES, PantryOps.guessLocation("Garlic powder"))
        assertEquals(PantryLocation.SPICES, PantryOps.guessLocation("Black pepper"))
        assertEquals(PantryLocation.PANTRY, PantryOps.guessLocation("Olive oil"))
        assertEquals(PantryLocation.PANTRY, PantryOps.guessLocation("Chicken broth"))
        assertEquals(PantryLocation.PANTRY, PantryOps.guessLocation("Peanut butter"))
        assertEquals(PantryLocation.PANTRY, PantryOps.guessLocation("Rice"))
    }

    @Test fun quantityText() {
        assertEquals("2 cans", PantryOps.quantityText(2.0, "can"))
        assertEquals("1 can", PantryOps.quantityText(1.0, "can"))
        assertEquals("3", PantryOps.quantityText(3.0, null))
        assertEquals("1 ½ cups", PantryOps.quantityText(1.5, "cup"))
        assertEquals("", PantryOps.quantityText(null, null))
    }

    @Test fun suggestionsDedupeAndSkipOwned() {
        val recipes = listOf(
            Recipe("a", ingredients = listOf("For the sauce:", "2 cups all-purpose flour", "1 tomato", "3 tomatoes")),
            Recipe("b", ingredients = listOf("1 cup flour", "1 tbsp tomato paste")),
        )
        val names = PantryOps.ingredientNames(recipes)
        assertEquals(setOf("All-purpose flour", "Tomato", "Tomato paste").size, names.size - names.count { it == "Flour" })
        assertEquals(listOf("Tomato paste"), PantryOps.suggest("tomato p", names, emptyList()))
        val owned = listOf(PantryItem("1", "tomatoes"))
        assertEquals(listOf("Tomato paste"), PantryOps.suggest("tomato", names, owned))
    }
}
