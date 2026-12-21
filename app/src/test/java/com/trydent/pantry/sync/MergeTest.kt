package com.trydent.pantry.sync

import com.trydent.pantry.model.Category
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.Recipe
import org.junit.Assert.*
import org.junit.Test

class MergeTest {
    private fun r(ts: Long, name: String = "a", deleted: Boolean = false) = Recipe(id = "1", name = name, updatedAt = ts, deleted = deleted)

    @Test fun newerWins() {
        assertEquals(Winner.REMOTE, Merge.recipe(r(1), r(2)))
        assertEquals(Winner.LOCAL, Merge.recipe(r(2), r(1)))
        assertEquals(Winner.REMOTE, Merge.recipe(null, r(1)))
        assertEquals(Winner.SAME, Merge.recipe(r(1), r(1)))
    }

    @Test fun tieBreakIsDeterministicAndPrefersTombstone() {
        assertEquals(Winner.REMOTE, Merge.recipe(r(5), r(5, deleted = true)))
        assertEquals(Winner.LOCAL, Merge.recipe(r(5, deleted = true), r(5)))
        val a = r(5, "x"); val b = r(5, "y")
        assertNotEquals(Merge.recipe(a, b), Merge.recipe(b, a))
    }

    @Test fun categoriesMergeItemByItem() {
        val l = listOf(Category("a", "A", updatedAt = 5), Category("b", "B", updatedAt = 1))
        val rm = listOf(Category("b", "B2", updatedAt = 2), Category("c", "C", updatedAt = 1), Category("a", "A-old", updatedAt = 1))
        val m = Merge.categories(l, rm).associateBy { it.id }
        assertEquals("A", m["a"]!!.name); assertEquals("B2", m["b"]!!.name); assertEquals("C", m["c"]!!.name)
    }

    @Test fun tombstonePurgeAfter90Days() {
        val now = 200L * 24 * 3600 * 1000
        val old = GroceryItem("x", "t", deleted = true, updatedAt = now - Merge.TOMBSTONE_TTL_MS - 1)
        val fresh = GroceryItem("y", "t", deleted = true, updatedAt = now - 1000)
        val live = GroceryItem("z", "t", updatedAt = 0)
        val m = Merge.grocery(listOf(old, live), listOf(fresh), now).map { it.id }
        assertEquals(listOf("z", "y"), m)
        assertEquals(3, Merge.grocery(listOf(old, live), listOf(fresh)).size)
    }

    @Test fun pantryMergesItemByItemAndPurgesTombstones() {
        val now = 200L * 24 * 3600 * 1000
        val l = listOf(PantryItem("a", "A", updatedAt = 5), PantryItem("b", "B", updatedAt = 1))
        val rm = listOf(PantryItem("b", "B2", updatedAt = 2), PantryItem("a", "A-old", updatedAt = 1), PantryItem("c", "C", updatedAt = 1))
        val m = Merge.pantry(l, rm).associateBy { it.id }
        assertEquals("A", m["a"]!!.name); assertEquals("B2", m["b"]!!.name); assertEquals("C", m["c"]!!.name)
        val old = PantryItem("x", "t", deleted = true, updatedAt = now - Merge.TOMBSTONE_TTL_MS - 1)
        val fresh = PantryItem("y", "t", deleted = true, updatedAt = now - 1000)
        assertEquals(listOf("y"), Merge.pantry(listOf(old), listOf(fresh), now).map { it.id })
        // a newer tombstone beats the live copy
        val dead = Merge.pantry(listOf(PantryItem("a", "A", updatedAt = 1)), listOf(PantryItem("a", "A", updatedAt = 2, deleted = true)))
        assertTrue(dead.single().deleted)
    }
}
