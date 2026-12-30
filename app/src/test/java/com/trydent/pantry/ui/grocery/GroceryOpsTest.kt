package com.trydent.pantry.ui.grocery

import com.trydent.pantry.core.food.IngredientParser
import com.trydent.pantry.data.InMemoryRepository
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.ui.common.stepServings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GroceryOpsTest {
    private fun repo(vararg texts: String) = InMemoryRepository().also { r ->
        runBlocking { r.deleteGroceryItems(r.grocery.value.map { it.id }); r.saveGroceryItems(texts.mapIndexed { i, t -> GroceryItem("g$i", t, order = i) }) }
    }
    private fun InMemoryRepository.texts() = grocery.value.filter { !it.deleted }.sortedBy { it.order }.map { it.text }

    @Test fun addingARecipeKeepsWhatIsThere() = runBlocking {
        val r = repo("TOMATO SAUCE", "• cumin", "milk")
        GroceryOps.addIngredients(r, "x", listOf(IngredientParser.parse("2 cups milk"), IngredientParser.parse("3 eggs")))
        assertEquals(setOf("TOMATO SAUCE", "• cumin", "2 cups milk", "3 eggs"), r.texts().toSet())
    }

    @Test fun typedDuplicates() = runBlocking {
        val r = repo("• cumin", "2 lemons", "1 can beans")
        assertEquals(GroceryOps.Added.THERE, GroceryOps.addManual(r, "Cumin"))
        assertEquals(GroceryOps.Added.MERGED, GroceryOps.addManual(r, "3 lemons"))
        assertEquals(GroceryOps.Added.NEW, GroceryOps.addManual(r, "- bread"))
        assertEquals(listOf("• cumin", "5 lemons", "1 can beans", "bread"), r.texts())
    }

    @Test fun edit() = runBlocking {
        val r = repo("milk")
        GroceryOps.edit(r, r.grocery.value.first(), "2 cans tuna")
        val g = r.grocery.value.single { !it.deleted }
        assertEquals("2 cans tuna", g.text); assertEquals(2.0, g.quantity!!, 0.0); assertEquals("g0", g.id)
    }

    @Test fun servingsSteps() {
        assertEquals(5.0, stepServings(4.0, 1)!!, 0.0); assertEquals(3.0, stepServings(4.0, -1)!!, 0.0)
        assertEquals(2.0, stepServings(2.5, -1)!!, 0.0); assertEquals(3.0, stepServings(2.5, 1)!!, 0.0)
        assertNull(stepServings(1.0, -1)); assertNull(stepServings(0.5, -1)); assertEquals(1.0, stepServings(0.5, 1)!!, 0.0)
    }
}
