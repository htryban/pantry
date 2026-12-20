package com.trydent.pantry.core.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PaprikaImporterTest {
    private fun gz(s: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(s.toByteArray()) } }.toByteArray()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
    private val one = """{"uid":"ABC-1","name":"Test Stew","ingredients":"For the stew:\n1 lb beef\n2 carrots\n","directions":"Brown beef.\n\nAdd carrots.\nSimmer.",
        "description":"Hearty","notes":"Better next day","nutritional_info":"300 kcal","servings":"4-6 servings","difficulty":"Easy","prep_time":"10 min","cook_time":"1 hr",
        "total_time":"1 hr 10 min","rating":4,"source":"Granny","source_url":"https://x.com/stew","image_url":"https://x.com/s.jpg",
        "photo_data":"${Base64.getEncoder().encodeToString(jpeg)}","categories":[" Dinner ","Italian"],"created":"2024-03-05 12:30:00"}"""

    @Test fun zipOfGzippedJson() {
        val zip = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z ->
                z.putNextEntry(ZipEntry("Test Stew.paprikarecipe")); z.write(gz(one)); z.closeEntry()
                z.putNextEntry(ZipEntry("Two.paprikarecipe")); z.write(gz("""{"uid":"X2","name":"Two","ingredients":"a","directions":"b","photo_data":null,"categories":[]}""")); z.closeEntry()
            }
        }.toByteArray()
        val list = PaprikaImporter.read(zip)
        assertEquals(2, list.size)
        val r = list[0]
        assertEquals("Test Stew", r.recipe.name)
        assertEquals(listOf("For the stew:", "1 lb beef", "2 carrots"), r.recipe.ingredients)
        assertEquals(listOf("Brown beef.", "Add carrots.", "Simmer."), r.recipe.directions)
        assertEquals(4.0, r.recipe.servingsCount!!, 0.0)
        assertEquals(4, r.recipe.rating)
        assertEquals(listOf("Dinner", "Italian"), r.categoryNames)
        assertEquals("Granny", r.recipe.sourceName)
        assertEquals(jpeg.toList(), r.photoJpeg!!.toList())
        assertNull(list[1].photoJpeg)
        // stable id across re-import
        assertEquals(r.recipe.id, PaprikaImporter.read(zip)[0].recipe.id)
    }

    @Test fun singleGzippedRecipe() {
        val list = PaprikaImporter.read(gz(one))
        assertEquals(1, list.size)
        assertEquals("Test Stew", list[0].recipe.name)
    }

    @Test fun realExportIfPresent() {
        val f = File("/root/phone/pantry-work/private/user-paprika-export.paprikarecipes")
        assumeTrue(f.exists())
        val list = PaprikaImporter.read(f.readBytes())
        println("real export: ${list.size} recipes, ${list.count { it.photoJpeg != null }} photos")
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.recipe.name.isNotBlank() })
        assertTrue(list.all { it.recipe.ingredients.isNotEmpty() })
        assertTrue(list.all { it.recipe.directions.isNotEmpty() })
        assertEquals(list.size, list.map { it.recipe.id }.toSet().size)
        list.firstOrNull { it.photoJpeg != null }?.let { assertTrue(ImageCodec.isJpeg(it.photoJpeg!!)) }
        assertNotNull(list.first().recipe.createdAt)
    }
}
