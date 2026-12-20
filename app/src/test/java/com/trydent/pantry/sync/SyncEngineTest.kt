package com.trydent.pantry.sync

import com.trydent.pantry.data.LocalStore
import com.trydent.pantry.data.SyncState
import com.trydent.pantry.model.Recipe
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class FakeRemote : RemoteFiles {
    val files = LinkedHashMap<String, Pair<RemoteFile, ByteArray>>() // id -> file
    var failNext = false
    private var n = 0
    var modified = "2020-01-01T00:00:00.000Z"
    private fun check() { if (failNext) { failNext = false; throw IOException("offline") } }
    override suspend fun list(): List<RemoteFile> { check(); return files.values.map { it.first } }
    override suspend fun download(id: String): ByteArray { check(); return files[id]!!.second }
    override suspend fun create(name: String, mime: String, bytes: ByteArray): RemoteFile {
        check(); val f = RemoteFile("id${n++}", name, "1", modified); files[f.id] = f to bytes; return f
    }
    override suspend fun update(id: String, mime: String, bytes: ByteArray): RemoteFile {
        check(); val old = files[id] ?: throw DriveHttpException(404, "nf")
        val f = old.first.copy(version = (old.first.version.toInt() + 1).toString()); files[id] = f to bytes; return f
    }
    override suspend fun delete(id: String) { check(); files.remove(id) }
    fun byName(n: String) = files.values.firstOrNull { it.first.name == n }
}

class SyncEngineTest {
    private val dirs = mutableListOf<File>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var t = 1_800_000_000_000L
    private fun device(): Pair<LocalStore, SyncEngine> {
        val d = Files.createTempDirectory("pantry").toFile().also { dirs += it }
        val s = LocalStore(File(d, "store"), scope, clock = { t++ })
        return s to SyncEngine(s, clock = { t++ })
    }
    @After fun cleanup() { dirs.forEach { it.deleteRecursively() }; scope.cancel() }

    @Test fun twoDevicesConverge() = runBlocking {
        val remote = FakeRemote()
        val (a, ea) = device(); val (b, eb) = device()
        a.awaitLoaded(); b.awaitLoaded()
        a.saveRecipe(Recipe(id = "r1", name = "Soup")); a.setPhoto("r1", byteArrayOf(1, 2, 3))
        assertTrue(ea.sync(remote, "me@x"))
        assertNotNull(remote.byName("recipe-r1.json")); assertNotNull(remote.byName(a.recipe("r1")!!.photo!!))
        assertTrue(eb.sync(remote, "me@x"))
        assertEquals("Soup", b.recipe("r1")!!.name)
        assertNotNull(b.photoFile(b.recipe("r1")!!.photo))
        // b edits, a pulls
        b.saveRecipe(b.recipe("r1")!!.copy(name = "Better soup")); assertTrue(eb.sync(remote, "me@x"))
        assertTrue(ea.sync(remote, "me@x")); assertEquals("Better soup", a.recipe("r1")!!.name)
        // a deletes, b follows; photo disappears from Drive
        a.deleteRecipe("r1"); assertTrue(ea.sync(remote, "me@x"))
        remote.modified = "2020-01-01T00:00:00.000Z"
        assertTrue(eb.sync(remote, "me@x")); assertNull(b.recipe("r1"))
        assertTrue(remote.files.values.none { it.first.name.startsWith("photo-") })
        assertTrue(a.syncState.value is SyncState.Synced)
    }

    @Test fun offlineKeepsLocalEditsDirty() = runBlocking {
        val remote = FakeRemote(); val (a, ea) = device(); a.awaitLoaded()
        a.saveRecipe(Recipe(id = "r1", name = "Soup"))
        remote.failNext = true
        assertFalse(ea.sync(remote, "me@x"))
        assertTrue(a.syncState.value is SyncState.Error)
        assertEquals("Soup", a.recipe("r1")!!.name); assertEquals(setOf("r1"), a.metaSnapshot().dirtyRecipes)
        assertTrue(ea.sync(remote, "me@x"))
        assertTrue(a.metaSnapshot().dirtyRecipes.isEmpty())
    }

    @Test fun categoriesMergeAcrossDevices() = runBlocking {
        val remote = FakeRemote(); val (a, ea) = device(); val (b, eb) = device(); a.awaitLoaded(); b.awaitLoaded()
        a.saveCategory(com.trydent.pantry.model.Category("c1", "Italian", com.trydent.pantry.model.CategoryKind.CUISINE))
        ea.sync(remote, "me@x")
        b.saveCategory(com.trydent.pantry.model.Category("c2", "Thai", com.trydent.pantry.model.CategoryKind.CUISINE))
        eb.sync(remote, "me@x"); ea.sync(remote, "me@x")
        assertEquals(setOf("c1", "c2"), a.categories.value.map { it.id }.filter { it.startsWith("c") }.toSet())
        assertEquals(a.categories.value.map { it.id }.toSet(), b.categories.value.map { it.id }.toSet().also { eb.sync(remote, "me@x") }.let { b.categories.value.map { c -> c.id }.toSet() })
    }

    @Test fun pendingImportHandlerIsCalled() = runBlocking {
        val remote = FakeRemote(); val (a, ea) = device(); val (b, eb) = device(); a.awaitLoaded(); b.awaitLoaded()
        a.saveRecipe(Recipe(id = "w", sourceUrl = "https://e.com", pendingImport = true)); ea.sync(remote, "me@x")
        eb.pendingImportHandler = { r -> b.saveRecipe(r.copy(name = "Imported", pendingImport = false)) }
        eb.sync(remote, "me@x")
        assertEquals("Imported", b.recipe("w")!!.name)
        ea.sync(remote, "me@x"); assertEquals("Imported", a.recipe("w")!!.name)
    }
}
