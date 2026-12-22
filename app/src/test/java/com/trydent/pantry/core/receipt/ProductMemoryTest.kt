package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProductMemoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun file() = File(tmp.root, "sub/product_names.json")
    private fun p(ean: String, name: String = "thing $ean") = RememberedProduct(ean, name, "12 oz", PantryLocation.FRIDGE)

    @Test fun rememberedNamesSurviveARestart() {
        ProductMemory(file()).remember(listOf(p("0000000000017", "made-up granola"), p("0000000000024")))
        val again = ProductMemory(file())
        assertEquals(RememberedProduct("0000000000017", "made-up granola", "12 oz", PantryLocation.FRIDGE), again.get("0000000000017"))
        assertNull(again.get("0000000000031"))
        assertEquals(2, again.size())
        assertFalse(File(file().path + ".tmp").exists())   // the temp file of the atomic write is gone
    }

    @Test fun laterNameReplacesEarlier() {
        val m = ProductMemory(file())
        m.remember(listOf(p("0000000000017", "old name")))
        m.remember(listOf(p("0000000000017", "  new name  ")))
        assertEquals("new name", ProductMemory(file()).get("0000000000017")!!.name)
        assertEquals(1, m.size())
    }

    @Test fun blankEntriesAreIgnored() {
        val m = ProductMemory(file())
        m.remember(listOf(p("0000000000017", "  "), p("", "no code")))
        assertEquals(0, m.size())
    }

    @Test fun oldestAreDroppedBeyondTheCap() {
        val m = ProductMemory(file(), max = 3)
        m.remember((1..3).map { p("000000000000$it") })
        m.remember(listOf(p("0000000000001", "seen again")))   // moves to the newest end
        m.remember(listOf(p("0000000000009")))
        val again = ProductMemory(file(), max = 3)
        assertEquals(3, again.size())
        assertNull(again.get("0000000000002"))               // the oldest one went
        assertNotNull(again.get("0000000000001"))
        assertNotNull(again.get("0000000000003"))
        assertNotNull(again.get("0000000000009"))
    }

    @Test fun corruptFileReadsAsEmptyAndHeals() {
        file().apply { parentFile!!.mkdirs(); writeText("{ this is not json") }
        val m = ProductMemory(file())
        assertNull(m.get("0000000000017"))
        assertEquals(0, m.size())
        m.remember(listOf(p("0000000000017")))
        assertNotNull(ProductMemory(file()).get("0000000000017"))
    }

    @Test fun missingFileReadsAsEmpty() = assertEquals(0, ProductMemory(File(tmp.root, "nope.json")).size())
}
