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

    // ---- merging scanned items (barcodes, photos)
    private fun stock(name: String, q: Double? = null, unit: String? = null, status: PantryStatus = PantryStatus.IN_STOCK) =
        PantryOps.newItem(name, PantryLocation.PANTRY, status = status, quantity = q, unit = unit).copy(id = "id-$name")
    private fun one(item: ReceiptItem, existing: PantryItem?, add: Boolean) =
        ReceiptMerge.plan(listOf(item), listOfNotNull(existing), newId = { "new" }, add = add, source = if (add) "barcode" else "receipt")
    private fun result(plan: ReceiptMergePlan) = (plan.updated + plan.created).single()

    @Test fun addingScansAddsToAPlainCount() {
        val r = result(one(ReceiptItem("milk", quantity = 2.0), stock("Milk", 3.0), add = true))
        assertEquals(5.0, r.quantity!!, 0.0); assertNull(r.unit); assertEquals("id-Milk", r.id)
        // Receipts and fridge photos replace instead.
        assertEquals(2.0, result(one(ReceiptItem("milk", quantity = 2.0), stock("Milk", 3.0), add = false)).quantity!!, 0.0)
    }

    @Test fun anOutItemStartsFromTheNewAmount() {
        val r = result(one(ReceiptItem("milk", quantity = 2.0), stock("Milk", 3.0, status = PantryStatus.OUT), add = true))
        assertEquals(2.0, r.quantity!!, 0.0); assertEquals(PantryStatus.IN_STOCK, r.status)
    }

    @Test fun lowItemsAreAddedToAndComeBackInStock() {
        val r = result(one(ReceiptItem("milk", quantity = 1.0), stock("Milk", 1.0, status = PantryStatus.LOW), add = true))
        assertEquals(2.0, r.quantity!!, 0.0); assertEquals(PantryStatus.IN_STOCK, r.status)
    }

    @Test fun anItemWithoutAQuantityStaysWithoutOne() {
        val r = result(one(ReceiptItem("milk", quantity = 2.0), stock("Milk"), add = true))
        assertNull(r.quantity); assertEquals(PantryStatus.IN_STOCK, r.status)
        // As a receipt it gets the amount, as before.
        assertEquals(2.0, result(one(ReceiptItem("milk", quantity = 2.0), stock("Milk"), add = false)).quantity!!, 0.0)
    }

    @Test fun aPlainCountNeverOverwritesAnAmountWithAUnit() {
        for (add in listOf(true, false)) {
            val r = result(one(ReceiptItem("flour", quantity = 1.0), stock("Flour", 5.0, "lb", PantryStatus.LOW), add))
            assertEquals(5.0, r.quantity!!, 0.0); assertEquals("lb", r.unit); assertEquals(PantryStatus.IN_STOCK, r.status)
        }
    }

    @Test fun aWeighedItemReplacesOrAddsByUnit() {
        assertEquals(1.5, result(one(ReceiptItem("flour", quantity = 1.5, unit = "lb"), stock("Flour", 5.0, "lb"), add = false)).quantity!!, 0.0)
        assertEquals(6.5, result(one(ReceiptItem("flour", quantity = 1.5, unit = "lb"), stock("Flour", 5.0, "lb"), add = true)).quantity!!, 0.0)
        // Different units can't be added up: the new amount wins.
        val r = result(one(ReceiptItem("flour", quantity = 2.0, unit = "kg"), stock("Flour", 5.0, "lb"), add = true))
        assertEquals(2.0, r.quantity!!, 0.0); assertEquals("kg", r.unit)
    }

    @Test fun newItemsGetTheSource() {
        val plan = one(ReceiptItem("oat milk", quantity = 2.0, size = "32 oz", location = PantryLocation.FRIDGE), null, add = true)
        val c = plan.created.single()
        assertEquals("barcode", c.source); assertEquals("Oat milk", c.name); assertEquals(2.0, c.quantity!!, 0.0); assertEquals("32 oz", c.note)
        assertEquals("photo", ReceiptMerge.plan(listOf(ReceiptItem("jam")), emptyList(), add = true, source = "photo").created.single().source)
        assertEquals("receipt", ReceiptMerge.plan(listOf(ReceiptItem("jam")), emptyList()).created.single().source)
    }

    @Test fun twoRowsForTheSameItemAreAddedTogether() {
        val rows = listOf(ReceiptItem("whole milk", quantity = 1.0), ReceiptItem("Whole Milk", quantity = 2.0), ReceiptItem("eggs", quantity = 1.0))
        val plan = ReceiptMerge.plan(rows, emptyList(), newId = { "n" })
        assertEquals(listOf("Whole milk", "Eggs"), plan.created.map { it.name })
        assertEquals(3.0, plan.created[0].quantity!!, 0.0)
        // Different units: the second row is dropped, as before.
        val mixed = ReceiptMerge.plan(listOf(ReceiptItem("flour", quantity = 2.0, unit = "lb"), ReceiptItem("flour", quantity = 1.0)), emptyList())
        assertEquals(1, mixed.created.size); assertEquals(2.0, mixed.created[0].quantity!!, 0.0); assertEquals("lb", mixed.created[0].unit)
        // Added to what is there: the two rows first, then the pantry.
        val r = result(ReceiptMerge.plan(rows.take(2), listOf(stock("Whole milk", 1.0)), add = true))
        assertEquals(4.0, r.quantity!!, 0.0)
    }

    @Test fun hintsSayWhatWillHappen() {
        val have = listOf(stock("Milk", 2.0), stock("Flour", 5.0, "lb"), stock("Salt"), stock("Eggs", 12.0, status = PantryStatus.OUT))
        val items = listOf(
            ReceiptItem("milk", quantity = 1.0), ReceiptItem("flour", quantity = 1.0), ReceiptItem("salt", quantity = 1.0),
            ReceiptItem("eggs", quantity = 6.0), ReceiptItem("pasta", quantity = 1.0), ReceiptItem("  "),
        )
        val add = ReceiptMerge.hints(items, have, add = true)
        assertEquals("You have 2, will be 3", add[0])
        assertEquals("Already in your pantry", add[1])    // a plain count leaves "5 lb" alone
        assertEquals("Already in your pantry", add[2])    // no quantity to add to
        assertEquals("You're out, will be 6", add[3])
        assertNull(add[4]); assertNull(add[5])
        // As a receipt the amounts are replaced.
        assertEquals("You have 2, will be 1", ReceiptMerge.hints(items, have, add = false)[0])
    }

    @Test fun hintsAgreeWithThePlan() {
        val have = listOf(stock("Milk", 2.0), stock("Flour", 5.0, "lb"), stock("Eggs", 12.0, status = PantryStatus.OUT), stock("Rice", 1.0))
        val items = listOf(
            ReceiptItem("milk", quantity = 2.0), ReceiptItem("flour", quantity = 1.0), ReceiptItem("eggs", quantity = 6.0),
            ReceiptItem("rice", quantity = 1.0, unit = "lb"), ReceiptItem("milk", quantity = 1.0),
        )
        for (add in listOf(true, false)) {
            val hints = ReceiptMerge.hints(items, have, add)
            val plan = ReceiptMerge.plan(items, have, add = add)
            for (u in plan.updated) {
                val i = items.indexOfFirst { PantryOps.newItem(it.name, PantryLocation.PANTRY).key == u.key }
                val before = have.first { it.id == u.id }
                val text = hints[i]!!
                when {
                    u.quantity == before.quantity && u.unit == before.unit && before.status != PantryStatus.OUT -> assertEquals("Already in your pantry", text)
                    else -> assertTrue("$text vs ${u.quantity}", text.endsWith("will be ${PantryOps.quantityText(u.quantity, u.unit)}"))
                }
            }
        }
    }

    @Test fun duplicateRowsAndUntickedRowsInHints() {
        val have = listOf(stock("Milk", 2.0))
        val items = listOf(ReceiptItem("milk", quantity = 1.0), ReceiptItem("milk", quantity = 1.0), ReceiptItem("flour", quantity = 1.0), ReceiptItem("flour", quantity = 1.0, unit = "lb"))
        val h = ReceiptMerge.hints(items, have, add = true)
        assertEquals("You have 2, will be 4", h[0]); assertEquals("Counted with the row above", h[1])
        assertNull(h[2]); assertEquals("Not added: same item as the row above", h[3])
        // An unticked row is described as if added alone, and doesn't count towards the ticked ones.
        val unticked = ReceiptMerge.hints(items, have, add = true, included = { it != 1 })
        assertEquals("You have 2, will be 3", unticked[0]); assertEquals("You have 2, will be 3", unticked[1])
    }
}
