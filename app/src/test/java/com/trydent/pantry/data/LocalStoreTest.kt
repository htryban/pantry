package com.trydent.pantry.data

import com.trydent.pantry.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class LocalStoreTest {
    private val dirs = mutableListOf<File>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var t = 1_000_000L

    private fun open(dir: File = Files.createTempDirectory("pantry").toFile().also { dirs += it }) =
        LocalStore(File(dir, "store"), scope, clock = { t++ }) to dir

    @After fun cleanup() { dirs.forEach { it.deleteRecursively() }; scope.cancel() }

    @Test fun seedsMealCategoriesOnce() = runBlocking {
        val (s, dir) = open(); s.awaitLoaded()
        assertEquals(listOf("Breakfast", "Lunch", "Dinner", "Dessert", "Snack", "Side"), s.categories.value.map { it.name })
        assertTrue(s.categories.value.all { it.kind == CategoryKind.MEAL })
        s.deleteCategory("meal-snack")
        val (s2, _) = open(dir); s2.awaitLoaded()
        assertEquals(5, s2.categories.value.size) // tombstone survives; not re-seeded
    }

    @Test fun saveReloadAndTombstone() = runBlocking {
        val (s, dir) = open(); s.awaitLoaded()
        s.saveRecipe(Recipe(id = "r1", name = "Soup", ingredients = listOf("1 cup water"), stepLinks = mapOf(0 to listOf(0))))
        val saved = s.recipe("r1")!!
        assertTrue(saved.updatedAt > 0 && saved.createdAt > 0)
        val (s2, _) = open(dir); s2.awaitLoaded()
        assertEquals(saved, s2.recipe("r1"))
        assertEquals(setOf("r1"), s2.metaSnapshot().dirtyRecipes)
        s2.deleteRecipe("r1")
        assertTrue(s2.recipes.value.isEmpty())
        assertNull(s2.recipe("r1"))
        assertTrue(File(dir, "store/recipe-r1.json").readText().contains("\"deleted\":true"))
    }

    @Test fun photoNamedByHashAndOldOneRemoved() = runBlocking {
        val (s, dir) = open(); s.awaitLoaded()
        s.saveRecipe(Recipe(id = "r1", name = "x"))
        s.setPhoto("r1", byteArrayOf(1, 2, 3))
        val p1 = s.recipe("r1")!!.photo!!
        assertTrue(Regex("photo-r1-[0-9a-f]{8}\\.jpg").matches(p1))
        assertNotNull(s.photoFile(p1))
        s.setPhoto("r1", byteArrayOf(9, 9))
        val p2 = s.recipe("r1")!!.photo!!
        assertNotEquals(p1, p2); assertNull(s.photoFile(p1)); assertNotNull(s.photoFile(p2))
        s.clearPhoto("r1"); assertNull(s.photoFile(p2))
    }

    @Test fun importMapsCategoryNames() = runBlocking {
        val (s, _) = open(); s.awaitLoaded()
        s.importRecipes(listOf(
            Triple(Recipe(id = "a", name = "A"), byteArrayOf(1), listOf("dinner", "Italian", "Weeknight")),
            Triple(Recipe(id = "b", name = "B"), null, listOf("ITALIAN")),
        ))
        val cats = s.categories.value
        assertEquals(1, cats.count { it.name == "Dinner" })
        assertEquals(CategoryKind.CUISINE, cats.first { it.name.equals("italian", true) }.kind)
        assertEquals(CategoryKind.OTHER, cats.first { it.name == "Weeknight" }.kind)
        assertEquals(s.recipe("a")!!.categoryIds.size, 3)
        assertEquals(1, cats.count { it.name.equals("italian", true) })
        assertNotNull(s.recipe("a")!!.photo)
    }

    @Test fun checkedIsLocalOnlyAndPersisted() = runBlocking {
        val (s, dir) = open(); s.awaitLoaded()
        s.setChecked("r", 2, true); s.setChecked("r", 0, true); s.setChecked("r", 2, false)
        assertEquals(setOf(0), s.checkedIngredients("r").value)
        delay(300)
        val (s2, _) = open(dir); s2.awaitLoaded()
        assertEquals(setOf(0), s2.checkedIngredients("r").value)
        s2.clearChecked("r"); assertTrue(s2.checkedIngredients("r").value.isEmpty())
    }

    @Test fun backupRoundTrip() = runBlocking {
        val (s, _) = open(); s.awaitLoaded()
        s.saveRecipe(Recipe(id = "r1", name = "Soup")); s.setPhoto("r1", byteArrayOf(5, 6, 7))
        s.saveRecipe(Recipe(id = "r2", name = "Gone")); s.deleteRecipe("r2")
        s.saveGroceryItems(listOf(GroceryItem("g1", "milk")))
        val out = ByteArrayOutputStream(); s.exportBackup(out)
        val (s2, _) = open(); s2.awaitLoaded()
        assertEquals(1, s2.restoreBackup(ByteArrayInputStream(out.toByteArray())))
        assertEquals("Soup", s2.recipe("r1")!!.name)
        assertNotNull(s2.photoFile(s2.recipe("r1")!!.photo))
        assertEquals(1, s2.grocery.value.size)
        // restoring an older backup over newer local data keeps the newer
        s2.saveRecipe(s2.recipe("r1")!!.copy(name = "Soup 2"))
        assertEquals(0, s2.restoreBackup(ByteArrayInputStream(out.toByteArray())))
        assertEquals("Soup 2", s2.recipe("r1")!!.name)
    }

    @Test fun mergeRemoteKeepsNewerLocalAndMarksDirty() = runBlocking {
        val (s, _) = open(); s.awaitLoaded()
        s.saveRecipe(Recipe(id = "r1", name = "mine"))
        val local = s.recipe("r1")!!
        s.mergeRemoteRecipe(local.copy(name = "theirs", updatedAt = local.updatedAt - 1))
        assertEquals("mine", s.recipe("r1")!!.name)
        s.mergeRemoteRecipe(local.copy(name = "theirs", updatedAt = local.updatedAt + 10))
        assertEquals("theirs", s.recipe("r1")!!.name)
        assertTrue("r1" !in s.metaSnapshot().dirtyRecipes)
    }

    @Test fun pantrySaveDeleteBackupRoundTrip() = runBlocking {
        val (s, dir) = open(); s.awaitLoaded()
        s.savePantryItems(listOf(PantryItem("p1", "Crushed Tomatoes"), PantryItem("p2", "Flour", key = "flour")))
        assertEquals("crushed tomato", s.pantry.value.first { it.id == "p1" }.key)
        assertTrue(s.metaSnapshot().dirtyPantry)
        val out = ByteArrayOutputStream(); s.exportBackup(out)
        s.deletePantryItems(listOf("p2"))
        assertEquals(listOf("p1"), s.pantry.value.map { it.id })
        val (s2, _) = open(dir); s2.awaitLoaded()
        assertEquals(listOf("p1"), s2.pantry.value.map { it.id })
        // the backup predates the delete, so the tombstone wins on restore
        s2.restoreBackup(ByteArrayInputStream(out.toByteArray()))
        assertEquals(listOf("p1"), s2.pantry.value.map { it.id })
        val (s3, _) = open(); s3.awaitLoaded()
        s3.restoreBackup(ByteArrayInputStream(out.toByteArray()))
        assertEquals(setOf("p1", "p2"), s3.pantry.value.map { it.id }.toSet())
    }
}
