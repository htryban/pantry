package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

private fun never(): Nothing = throw AssertionError("must not be called")

class ReceiptCleanupTest {
    private val cola = "049000006340"       // -> 0049000006346
    private val nutella = "030176204220"   // 12-digit form of a made-up body
    private fun item(name: String, upc: String, food: Boolean? = true, raw: String = "$name $upc F 1.00") =
        ReceiptItem(name = name, quantity = 2.0, unit = null, size = "", confidence = 0.5f, raw = raw, flags = "F", food = food, upc = upc)

    private val colaItem = item("COCA COLA 12PK", cola)
    private val other = item("MYSTERY SNK", "012345000110")
    private val soap = item("SOAP BAR", "012345000440", food = false)
    private val plu = item("BANANAS", "000000004011", food = null)

    private fun product(ean: String, name: String) = Product(ean, name, "12 oz", PantryLocation.PANTRY)
    private val found = mapOf("0049000006346" to product("0049000006346", "coca-cola soda"))

    private fun run(
        items: List<ReceiptItem>,
        lookup: (suspend (Collection<String>) -> Map<String, Product>)? = null,
        aiLines: (suspend (String) -> List<ReceiptItem>)? = null,
        aiFull: (suspend () -> List<ReceiptItem>)? = null,
    ) = runBlocking { ReceiptCleanup.run(items, lookup, aiLines, aiFull) }

    @Test fun matchedItemsGetProductData() {
        val asked = ArrayList<Collection<String>>()
        val r = run(listOf(colaItem, other), lookup = { asked.add(it); found })
        assertEquals(listOf(setOf("0049000006346", "0012345000119")), asked.map { it.toSet() })
        assertEquals(1, r.foundCount); assertEquals(2, r.askedCount)
        val c = r.items[0]
        assertEquals("coca-cola soda", c.name); assertEquals("12 oz", c.size); assertEquals(0.9f, c.confidence)
        assertEquals(2.0, c.quantity); assertEquals(colaItem.raw, c.raw); assertEquals(cola, c.upc); assertEquals(true, c.food)
        assertEquals("MYSTERY SNK", r.items[1].name)
    }

    @Test fun nonFoodAndPluNeverSent() {
        var sent: Collection<String> = emptyList()
        val r = run(listOf(colaItem, soap, plu), lookup = { sent = it; found })
        assertEquals(setOf("0049000006346"), sent.toSet())
        assertEquals(1, r.askedCount)
        // only non-food/PLU lines: no request at all
        var calls = 0
        run(listOf(soap, plu), lookup = { calls++; emptyMap() })
        assertEquals(0, calls)
    }

    @Test fun leftoversOnlyGoToAi() {
        var text = ""
        val r = run(listOf(colaItem, other, soap), lookup = { found }, aiLines = { text = it; listOf(ReceiptItem(name = "granola bars", size = "10 oz", confidence = 0.85f, raw = other.raw, location = PantryLocation.PANTRY)) },
            aiFull = { never() })
        assertEquals(other.raw, text)
        assertEquals(2, r.items.size)    // non-food line dropped, never sent
        val o = r.items[1]
        assertEquals("granola bars", o.name); assertEquals("10 oz", o.size); assertEquals(0.85f, o.confidence)
        assertEquals(2.0, o.quantity); assertEquals(other.upc, o.upc); assertEquals("F", o.flags)
    }

    @Test fun noAiCallWhenNothingLeft() {
        var calls = 0
        run(listOf(colaItem, soap), lookup = { found }, aiLines = { calls++; emptyList() }, aiFull = { calls++; emptyList() })
        assertEquals(0, calls)
    }

    @Test fun replyMatchedByUpcOrByRawText() {
        val a = item("A SNACK", "012345000110"); val b = item("B SNACK", "", raw = "B  SNACK 2.00")
        val r = run(listOf(colaItem, a, b), lookup = { found }, aiLines = {
            listOf(
                ReceiptItem(name = "b snack", confidence = 0.85f, raw = "b snack 2.00"),
                ReceiptItem(name = "crackers", confidence = 0.85f, raw = "CRKR 012345000110 F 1.00"),
                ReceiptItem(name = "invented", confidence = 0.85f, raw = "never sent"),
            )
        })
        assertEquals(listOf("coca-cola soda", "crackers", "b snack"), r.items.map { it.name })
    }

    @Test fun unsureReplyEndsUnticked() {
        val r = run(listOf(colaItem, other), lookup = { found }, aiLines = { listOf(ReceiptItem(name = "smfd fibe or", confidence = 0.4f, raw = other.raw)) })
        val o = r.items[1]
        assertNull(o.food); assertFalse(o.defaultSelected)
        assertTrue(r.items[0].defaultSelected)
    }

    @Test fun missingReplyKeepsFoodDropsUnknown() {
        val a = item("KEEP ME", "012345000110", food = true); val b = item("DROP ME", "012345000220", food = null)
        val r = run(listOf(colaItem, a, b), lookup = { found }, aiLines = { emptyList() })
        assertEquals(listOf("coca-cola soda", "KEEP ME"), r.items.map { it.name })
    }

    @Test fun fullAiWhenNothingMatched() {
        val ai = listOf(ReceiptItem(name = "cola"))
        var calls = 0
        val r = run(listOf(colaItem, other), lookup = { emptyMap() }, aiLines = { never() }, aiFull = { calls++; ai })
        assertEquals(1, calls); assertEquals(ai, r.items); assertEquals(0, r.foundCount); assertEquals(2, r.askedCount)
        val r2 = run(listOf(colaItem), lookup = null, aiLines = { never() }, aiFull = { ai })
        assertEquals(ai, r2.items)
    }

    @Test fun fullAiEmptyKeepsBasicReading() {
        val r = run(listOf(colaItem), aiFull = { emptyList() })
        assertTrue(r.aiEmpty); assertEquals(listOf(colaItem), r.items)
    }

    @Test fun lookupFailureIsReportedAndAiStillRuns() {
        val err = ProductLookupException("Open Food Facts is busy right now.")
        val ai = listOf(ReceiptItem(name = "cola"))
        val r = run(listOf(colaItem), lookup = { throw err }, aiFull = { ai })
        assertSame(err, r.lookupError); assertEquals(ai, r.items)
        val r2 = run(listOf(colaItem), lookup = { throw err })
        assertSame(err, r2.lookupError); assertEquals(listOf(colaItem), r2.items)
    }

    @Test fun frozenOnTheReceiptStaysFrozen() {
        val r = run(listOf(colaItem.copy(location = PantryLocation.FREEZER)), lookup = { found })
        assertEquals(PantryLocation.FREEZER, r.items[0].location)
    }

    @Test fun partialLookupResultsAreKept() {
        val r = run(listOf(colaItem), lookup = { throw ProductLookupException("busy", found) })
        assertEquals("coca-cola soda", r.items[0].name); assertEquals(1, r.foundCount); assertNotNull(r.lookupError)
    }

    @Test fun aiFailureKeepsLookupResults() {
        val boom = IllegalStateException("x")
        val r = run(listOf(colaItem, other), lookup = { found }, aiLines = { throw boom })
        assertSame(boom, r.aiError)
        assertEquals(listOf("coca-cola soda", "MYSTERY SNK"), r.items.map { it.name })
        val r2 = run(listOf(colaItem), aiFull = { throw boom })
        assertSame(boom, r2.aiError); assertEquals(listOf(colaItem), r2.items)
    }

    @Test fun cancellationPropagates() {
        assertThrows(CancellationException::class.java) { run(listOf(colaItem), lookup = { throw CancellationException("c") }) }
        assertThrows(CancellationException::class.java) { run(listOf(colaItem), aiFull = { throw CancellationException("c") }) }
        assertThrows(CancellationException::class.java) { run(listOf(colaItem, other), lookup = { found }, aiLines = { throw CancellationException("c") }) }
    }
}
