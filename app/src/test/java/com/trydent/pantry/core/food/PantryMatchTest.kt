package com.trydent.pantry.core.food

import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe
import org.junit.Assert.assertEquals
import org.junit.Test

class PantryMatchTest {
    private fun item(name: String, status: PantryStatus = PantryStatus.IN_STOCK, staple: Boolean = false) =
        PantryItem(id = name, name = name, status = status, staple = staple)

    private fun st(line: String, vararg pantry: PantryItem) = PantryMatch.match(line, pantry.toList()).status

    @Test fun keyNormalises() {
        assertEquals("crushed tomato", PantryMatch.key("2 cans Crushed Tomatoes"))
        assertEquals("tomato", PantryMatch.key("Tomatoes"))
        assertEquals("leaf", PantryMatch.key("leaves"))
        assertEquals("berry", PantryMatch.key("berries"))
        assertEquals("garlic", PantryMatch.key("3 cloves garlic, minced"))
        assertEquals("onion", PantryMatch.key("1 large onion, finely chopped"))
        assertEquals("flour", PantryMatch.key("1/3 cup all-purpose flour, sifted"))
        assertEquals("salt", PantryMatch.key("kosher salt"))
        assertEquals("pepper", PantryMatch.key("freshly ground black pepper"))
        assertEquals("salt", PantryMatch.key("Salt, to taste"))
        assertEquals("", PantryMatch.key("  "))
    }

    @Test fun exactAndPlural() {
        assertEquals(MatchStatus.HAVE, st("2 eggs", item("Eggs")))
        assertEquals(MatchStatus.HAVE, st("1 cup milk", item("milk")))
        assertEquals(MatchStatus.HAVE, st("2 tomatoes", item("tomato")))
    }

    @Test fun pantryMoreSpecificMatches() {
        assertEquals(MatchStatus.HAVE, st("1 can crushed tomatoes", item("crushed tomato")))
        assertEquals(MatchStatus.HAVE, st("1 lb boneless skinless chicken breasts", item("chicken breast")))
        assertEquals(MatchStatus.HAVE, st("2 tbsp extra-virgin olive oil", item("Olive oil")))
        assertEquals(MatchStatus.HAVE, st("1 tsp ground cinnamon", item("cinnamon")))
        assertEquals(MatchStatus.HAVE, st("1 tomato", item("cherry tomatoes")))
    }

    @Test fun secondAmountAndShortPasta() {
        assertEquals(MatchStatus.HAVE, st("4 cloves garlic / 4 tsp minced", item("Garlic")))
        assertEquals(MatchStatus.HAVE, st("8 oz short pasta", item("Pasta")))
        assertEquals(MatchStatus.MISSING, st("2 lb short ribs", item("Pasta")))
    }

    @Test fun negatives() {
        assertEquals(MatchStatus.MISSING, st("2 tbsp tomato paste", item("tomato")))
        assertEquals(MatchStatus.MISSING, st("1 tsp garlic powder", item("garlic")))
        assertEquals(MatchStatus.MISSING, st("2 tbsp butter", item("peanut butter")))
        assertEquals(MatchStatus.MISSING, st("1 cup cream cheese", item("cheese")))
        assertEquals(MatchStatus.MISSING, st("1 cup chicken broth", item("beef broth")))
        assertEquals(MatchStatus.MISSING, st("1 cup crushed tomatoes", item("tomato")))
        assertEquals(MatchStatus.MISSING, st("1 cup sugar"))
    }

    @Test fun synonyms() {
        assertEquals(MatchStatus.HAVE, st("2 scallions, sliced", item("green onions")))
        assertEquals(MatchStatus.HAVE, st("2 green onions", item("scallion")))
        assertEquals(MatchStatus.HAVE, st("1/4 cup chopped cilantro", item("coriander leaf")))
        assertEquals(MatchStatus.HAVE, st("1 can garbanzo beans", item("chickpeas")))
        assertEquals(MatchStatus.HAVE, st("1 cup confectioners' sugar", item("powdered sugar")))
        assertEquals(MatchStatus.HAVE, st("1 cup icing sugar", item("Powdered sugar")))
        assertEquals(MatchStatus.HAVE, st("1 zucchini", item("courgette")))
    }

    @Test fun staples() {
        assertEquals(MatchStatus.STAPLE, st("1 tsp kosher salt"))
        assertEquals(MatchStatus.STAPLE, st("1/2 tsp freshly ground black pepper"))
        assertEquals(MatchStatus.STAPLE, st("2 cups water"))
        assertEquals(MatchStatus.STAPLE, st("1 cup ice"))
        assertEquals(MatchStatus.STAPLE, st("Salt and pepper, to taste"))
        assertEquals(MatchStatus.MISSING, st("1 tsp sea salt", item("salt", PantryStatus.OUT)))
        assertEquals(MatchStatus.HAVE, st("1 tsp salt", item("sea salt")))
        assertEquals(MatchStatus.STAPLE, st("2 tbsp olive oil", item("olive oil", PantryStatus.OUT, staple = true)))
    }

    @Test fun statuses() {
        assertEquals(MatchStatus.LOW, st("1 cup flour", item("flour", PantryStatus.LOW)))
        assertEquals(MatchStatus.MISSING, st("1 cup flour", item("flour", PantryStatus.OUT)))
        // an in-stock duplicate wins over an out one
        assertEquals(MatchStatus.HAVE, st("1 cup flour", item("flour", PantryStatus.OUT), item("all-purpose flour")))
    }

    @Test fun headersAndBlank() {
        assertEquals(MatchStatus.HEADER, st("For the sauce:"))
        assertEquals(MatchStatus.HEADER, st("#Topping#"))
        assertEquals(MatchStatus.HEADER, st(""))
    }

    @Test fun deletedItemsIgnored() {
        val gone = item("flour").copy(deleted = true)
        assertEquals(MatchStatus.MISSING, st("1 cup flour", gone))
    }

    @Test fun summaryCounts() {
        val r = Recipe(
            id = "r", ingredients = listOf("For the sauce:", "1 can crushed tomatoes", "2 cloves garlic", "1 tsp salt", "1 cup flour", "2 tbsp tomato paste"),
        )
        val p = listOf(item("crushed tomato"), item("flour", PantryStatus.LOW))
        val m = PantryMatch.summary(r, p)
        assertEquals(2, m.have)            // tomatoes + salt
        assertEquals(1, m.low)
        assertEquals(2, m.missing)
        assertEquals(5, m.total)
        assertEquals(listOf(2, 5), m.missingIndices)
        assertEquals(listOf(4), m.lowIndices)
        assertEquals(m, PantryMatch.summary(r, PantryMatch.index(p)))
    }

    @Test fun emptyPantryMissesEverythingButStaples() {
        val r = Recipe(id = "r", ingredients = listOf("1 egg", "salt"))
        val m = PantryMatch.summary(r, emptyList())
        assertEquals(1, m.missing); assertEquals(1, m.have)
    }
}
