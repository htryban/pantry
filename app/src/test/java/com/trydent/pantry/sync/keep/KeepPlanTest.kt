package com.trydent.pantry.sync.keep

import com.trydent.pantry.model.GroceryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepPlanTest {
    /** Both lists, with a Keep that can refuse edits. */
    private class World {
        val pantry = LinkedHashMap<String, GroceryItem>()
        val keep = LinkedHashMap<String, KeepLine>()
        var links = emptyList<KeepLink>()
        var now = 1_000_000L
        var keepWorks = true
        private var n = 0

        fun item(text: String, id: String = "g${n++}", checked: Boolean = false) = id.also { pantry[it] = GroceryItem(it, text, checked = checked) }
        fun line(text: String, checked: Boolean = false) = "k${n++}".also { keep[it] = KeepLine(it, text, checked) }
        fun remove(id: String) { pantry[id] = pantry.getValue(id).copy(deleted = true) }
        fun check(id: String, on: Boolean = true) { pantry[id] = pantry.getValue(id).copy(checked = on) }
        fun checkLine(id: String, on: Boolean = true) { keep[id] = keep.getValue(id).copy(checked = on) }

        fun round(): KeepPlan {
            val p = KeepPlan.make(pantry.values.toList(), keep.values.toList(), links, now)
            p.save.forEach { pantry[it.id] = it }
            p.delete.forEach(::remove)
            links = p.links
            if (keepWorks) {
                p.add.forEach { line(it) }
                p.check.forEach { checkLine(it) }
                p.uncheck.forEach { checkLine(it, false) }
            }
            return p
        }

        /** One sync, as KeepSync does it, then proof that it settled. */
        fun sync() {
            round(); round()
            if (!keepWorks) return
            val again = round()
            assertFalse("still editing Keep: $again", again.editsKeep)
            assertFalse("still editing Pantry: $again", again.editsPantry)
        }

        fun open() = pantry.values.filter { !it.deleted && !it.checked }.map { it.text }
        fun openLines() = keep.values.filter { !it.checked }.map { it.text }
    }

    @Test fun firstSyncJoinsBothLists() = World().run {
        item("2 lemons"); val milk = item("Milk"); line("eggs"); line("milk "); line("old thing", checked = true)
        sync()
        assertEquals(listOf("2 lemons", "Milk", "eggs"), open())
        assertEquals(listOf("eggs", "milk ", "2 lemons"), openLines())
        assertEquals(1, pantry.values.count { it.text.equals("milk", true) })
        assertEquals("Milk", pantry.getValue(milk).text)
    }

    @Test fun geminiAddsALine() = World().run {
        sync()
        val k = line("3 avocados"); sync()
        val g = pantry.getValue("keep-$k")
        assertEquals("3 avocados", g.text); assertEquals(3.0, g.quantity!!, 0.0); assertEquals("Produce", g.aisle)
    }

    @Test fun checkingWorksBothWays() = World().run {
        val a = item("rice"); val b = item("beans"); sync()
        check(a); sync()
        assertEquals(listOf("beans"), openLines())
        checkLine(keep.values.single { it.text == "beans" }.id); sync()
        assertTrue(pantry.getValue(b).checked)
        checkLine(keep.values.single { it.text == "rice" }.id, false); sync()
        assertFalse(pantry.getValue(a).checked)
        check(b, false); sync()
        assertEquals(listOf("rice", "beans"), openLines())
    }

    @Test fun removedInPantryIsTickedNotDeletedInKeep() = World().run {
        val a = item("rice"); sync(); remove(a); sync()
        assertEquals(1, keep.size); assertTrue(openLines().isEmpty()); assertTrue(open().isEmpty()); assertTrue(links.isEmpty())
    }

    @Test fun clearedItemComesBackWhenUntickedInKeep() = World().run {
        val a = item("rice"); sync(); check(a); sync(); remove(a); sync()
        checkLine(keep.keys.single(), false); sync()
        assertEquals(listOf("rice"), open())
    }

    @Test fun removedInKeepIsRemovedInPantry() = World().run {
        item("rice"); item("beans"); sync()
        keep.remove(keep.values.single { it.text == "rice" }.id); sync()
        assertEquals(listOf("beans"), open()); assertEquals(listOf("beans"), openLines())
    }

    @Test fun losingPantryDataDoesNotTickTheKeepList() = World().run {
        item("rice"); item("beans"); sync()
        pantry.clear(); sync()
        assertEquals(listOf("rice", "beans"), open()); assertEquals(listOf("rice", "beans"), openLines())
    }

    @Test fun newAmountInPantryReplacesTheLine() = World().run {
        val a = item("1 lemon"); sync()
        pantry[a] = pantry.getValue(a).copy(text = "3 lemons"); sync()
        assertEquals(listOf("3 lemons"), openLines()); assertEquals(listOf("3 lemons"), open()); assertEquals(2, keep.size)
    }

    @Test fun rewordedInKeepUpdatesPantry() = World().run {
        val a = item("1 lemon"); sync()
        val k = keep.keys.single(); keep[k] = keep.getValue(k).copy(text = "4 limes"); sync()
        assertEquals("4 limes", pantry.getValue(a).text); assertEquals(4.0, pantry.getValue(a).quantity!!, 0.0); assertEquals(1, keep.size)
    }

    @Test fun boughtBeforeIsUntickedInsteadOfAddedAgain() = World().run {
        line("milk", checked = true); line("bread", checked = true); val a = item("Milk")
        sync()
        assertEquals(2, keep.size); assertEquals(listOf("milk"), openLines()); assertFalse(pantry.getValue(a).checked)
        check(a); sync(); assertTrue(openLines().isEmpty())
    }

    @Test fun aLineOnItsWayIsNotSentTwice() = World().run {
        keepWorks = false
        val a = item("rice"); sync(); now += 60_000; sync()
        assertEquals(0, round().add.size)
        // it turns up late
        line("rice"); keepWorks = true; sync()
        assertEquals(1, keep.size); assertEquals(listOf("rice"), open()); assertFalse(pantry.getValue(a).checked)
    }

    @Test fun aLostLineIsSentAgain() = World().run {
        keepWorks = false; item("rice"); sync()
        keepWorks = true; now += KeepPlan.RESEND_MS + 1; sync()
        assertEquals(listOf("rice"), openLines())
    }

    @Test fun failedTickIsRetried() = World().run {
        val a = item("rice"); sync()
        keepWorks = false; check(a); sync()
        assertTrue(pantry.getValue(a).checked)
        keepWorks = true; sync()
        assertTrue(openLines().isEmpty()); assertTrue(pantry.getValue(a).checked)
    }

    @Test fun removedBeforeItArrived() = World().run {
        keepWorks = false; val a = item("rice"); sync(); remove(a); sync()
        line("rice"); keepWorks = true; sync()
        assertTrue(openLines().isEmpty()); assertTrue(open().isEmpty())
    }

    @Test fun checkedGroceriesAreNotSent() = World().run {
        item("rice", checked = true); sync(); assertTrue(keep.isEmpty())
    }

    @Test fun sameTextTwiceInKeepStaysTwo() = World().run {
        line("milk"); line("milk"); sync()
        assertEquals(2, open().size); assertEquals(2, openLines().size)
    }

    @Test fun blankLinesAreSkipped() = World().run {
        line(""); line("  "); sync(); assertTrue(open().isEmpty())
    }
}
