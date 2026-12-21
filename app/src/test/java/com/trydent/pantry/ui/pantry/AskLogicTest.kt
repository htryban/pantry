package com.trydent.pantry.ui.pantry

import com.trydent.pantry.core.receipt.ReceiptItem
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.CategoryKind
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryLocation
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe
import org.junit.Assert.*
import org.junit.Test

class AskLogicTest {
    private fun pantry(vararg names: String) = names.mapIndexed { i, n -> PantryOps.newItem(n, PantryLocation.PANTRY).copy(id = "p$i") }
    private val italian = Category("c1", "Italian", CategoryKind.CUISINE)
    private val carbonara = Recipe("r1", "Carbonara", ingredients = listOf("200 g spaghetti", "2 eggs", "100 g bacon"), categoryIds = listOf("c1"))
    private val salad = Recipe("r2", "Greek salad", ingredients = listOf("1 cucumber", "2 tomatoes", "100 g feta", "olives", "red onion"))
    private val toast = Recipe("r3", "Egg toast", ingredients = listOf("2 eggs", "2 slices bread"))

    @Test fun tokensDropFillerWords() {
        assertEquals(listOf("italian"), AskLogic.tokens("Italian, something quick for 4"))
    }

    @Test fun localSectionsSplitReadyAndAlmost() {
        val p = pantry("spaghetti", "eggs", "bacon", "bread")
        val (ready, almost) = AskLogic.local(listOf(carbonara, salad, toast), p, listOf(italian))
        assertEquals(listOf("r3", "r1").toSet(), ready.map { it.recipe.id }.toSet())
        assertTrue(almost.isEmpty())
        val (r2, a2) = AskLogic.local(listOf(carbonara, toast), pantry("spaghetti", "eggs", "bread"), listOf(italian))
        assertEquals(listOf("r3"), r2.map { it.recipe.id })
        assertEquals(listOf("r1"), a2.map { it.recipe.id })
        assertEquals(1, a2[0].match.missing)
        assertTrue(a2[0].missingNames.single().contains("bacon"))
    }

    @Test fun filtersByCategoryAndText() {
        val p = pantry("spaghetti", "eggs", "bacon", "bread")
        val all = listOf(carbonara, toast)
        assertEquals(listOf("r1"), AskLogic.local(all, p, listOf(italian), categoryIds = setOf("c1")).first.map { it.recipe.id })
        assertEquals(listOf("r1"), AskLogic.local(all, p, listOf(italian), query = "italian dinner").first.map { it.recipe.id })
        assertEquals(listOf("r3"), AskLogic.local(all, p, listOf(italian), query = "toast").first.map { it.recipe.id })
    }

    @Test fun rankForAiPrefersCoverageAndTextMatch() {
        val p = pantry("eggs", "bread")
        val ranked = AskLogic.rankForAi(listOf(salad, carbonara, toast), p, listOf(italian), "")
        assertEquals("r3", ranked.first().id)
        val byText = AskLogic.rankForAi(listOf(salad, carbonara, toast), p, listOf(italian), "italian")
        assertEquals("r1", byText.first().id)
        assertEquals(2, AskLogic.rankForAi(listOf(salad, carbonara, toast), p, listOf(italian), "", limit = 2).size)
    }

    @Test fun briefHasIngredientKeys() {
        val b = AskLogic.brief(carbonara)
        assertEquals("r1", b.id)
        assertTrue(b.ingredientKeys.any { it.contains("spaghetti") })
        assertTrue(b.ingredientKeys.any { it.contains("egg") })
    }

    @Test fun receiptMergeUpdatesExistingAndCreatesNew() {
        val existing = PantryOps.newItem("Eggs", PantryLocation.FRIDGE, status = PantryStatus.OUT).copy(id = "e1")
        val plan = ReceiptMerge.plan(
            listOf(
                ReceiptItem("eggs", quantity = 12.0, unit = null),
                ReceiptItem("crushed tomatoes", quantity = 2.0, size = "28 oz", location = PantryLocation.PANTRY),
                ReceiptItem("Crushed Tomatoes"),
                ReceiptItem("  "),
            ),
            listOf(existing), newId = { "new" },
        )
        assertEquals(1, plan.updated.size)
        assertEquals(PantryStatus.IN_STOCK, plan.updated[0].status)
        assertEquals("e1", plan.updated[0].id)
        assertEquals(12.0, plan.updated[0].quantity!!, 0.0)
        assertEquals(1, plan.created.size)
        assertEquals("Crushed tomatoes", plan.created[0].name)
        assertEquals("receipt", plan.created[0].source)
        assertEquals("28 oz", plan.created[0].note)
        assertEquals(2, plan.count)
    }

    @Test fun closestWhenNothingIsNear() {
        // Greek salad misses 4 of 5 with only red onion; carbonara (all missing) is never "closest".
        val c = AskLogic.closest(listOf(carbonara, salad), pantry("red onion"), listOf(italian))
        assertEquals(listOf("r2"), c.map { it.recipe.id })
        assertEquals(4, c[0].match.missing)
    }
}
