package com.trydent.pantry.sync

import com.trydent.pantry.data.LocalStore
import com.trydent.pantry.data.PantryJson
import com.trydent.pantry.data.RemoteEntry
import com.trydent.pantry.data.SyncState
import com.trydent.pantry.model.CategoryList
import com.trydent.pantry.model.GroceryList
import com.trydent.pantry.model.PantryList
import com.trydent.pantry.model.Recipe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * pull -> merge -> push against a [RemoteFiles]. Local edits are never discarded on failure: dirty
 * flags stay set until the push that carries them succeeds, and a failed run just reports an error.
 */
class SyncEngine(
    private val store: LocalStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) {
    private val mutex = Mutex()

    /** Called for recipes queued by the web app (`pendingImport = true`). It should import the page and
     *  `saveRecipe` the result with `pendingImport = false`; failures are ignored and retried next sync. */
    @Volatile var pendingImportHandler: (suspend (Recipe) -> Unit)? = null

    /** Runs one full sync. Returns true on success. Errors are reported through [LocalStore.syncState]. */
    suspend fun sync(remote: RemoteFiles, account: String): Boolean = mutex.withLock {
        store.setSyncState(SyncState.Syncing)
        try {
            run(remote, account)
            store.setSyncState(SyncState.Synced(clock()))
            true
        } catch (e: CancellationException) {
            store.setSyncState(SyncState.Idle)
            throw e
        } catch (e: SignInRequired) {
            store.setSyncState(SyncState.Error(e.message ?: "Sign in again"))
            false
        } catch (e: Exception) {
            log("sync failed: $e")
            store.setSyncState(SyncState.Error(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName))
            false
        }
    }

    private suspend fun run(remote: RemoteFiles, account: String) {
        store.awaitLoaded()
        if (store.metaSnapshot().account != account) store.resetDriveLinks(account)

        // ---- pull
        val listing = remote.list()
        val byName = listing.associateBy { it.name }
        val meta = store.metaSnapshot()
        for (f in listing) {
            val known = meta.files[f.name]
            if (known != null && known.version == f.version && f.version.isNotEmpty()) continue
            when {
                f.name.startsWith("recipe-") && f.name.endsWith(".json") -> {
                    val r = decode { PantryJson.decodeFromString(Recipe.serializer(), remote.download(f.id).decodeToString()) } ?: continue
                    if ("recipe-${r.id}.json" != f.name) continue
                    store.mergeRemoteRecipe(r)
                }
                f.name == "categories.json" -> {
                    val l = decode { PantryJson.decodeFromString(CategoryList.serializer(), remote.download(f.id).decodeToString()) } ?: continue
                    store.mergeRemoteCategories(l.items)
                }
                f.name == "grocery.json" -> {
                    val l = decode { PantryJson.decodeFromString(GroceryList.serializer(), remote.download(f.id).decodeToString()) } ?: continue
                    store.mergeRemoteGrocery(l.items)
                }
                f.name == "pantry.json" -> {
                    val l = decode { PantryJson.decodeFromString(PantryList.serializer(), remote.download(f.id).decodeToString()) } ?: continue
                    store.mergeRemotePantry(l.items)
                }
                else -> continue
            }
            store.recordEntry(f.name, f.entry())
        }
        store.reconcileWithListing(byName.keys)

        // ---- web-queued imports
        val handler = pendingImportHandler
        if (handler != null) {
            for (r in store.allRecipes().filter { it.pendingImport && !it.deleted }) {
                try { handler(r) } catch (e: CancellationException) { throw e } catch (e: Exception) { log("pending import ${r.id}: $e") }
            }
        }

        // ---- photos: download missing, upload ones Drive lacks (before the recipe json that names them)
        val known = HashMap(byName)
        for (r in store.allRecipes()) {
            val photo = r.photo
            if (r.deleted || photo == null) continue
            val local = store.photoFile(photo)
            val remoteFile = known[photo]
            if (local == null && remoteFile != null) {
                store.writePhoto(photo, remote.download(remoteFile.id))
            } else if (local != null && remoteFile == null) {
                val created = remote.create(photo, "image/jpeg", local.readBytes())
                known[photo] = created
                store.recordEntry(photo, created.entry())
            }
        }

        // ---- push dirty objects
        val dirty = store.dirtySnapshot()
        for (r in dirty.recipes) {
            val name = "recipe-${r.id}.json"
            val bytes = PantryJson.encodeToString(Recipe.serializer(), r).toByteArray()
            val entry = upsert(remote, store.metaSnapshot().files[name], name, bytes)
            store.markRecipePushed(r, entry)
        }
        dirty.categories?.let {
            val bytes = PantryJson.encodeToString(CategoryList.serializer(), CategoryList(it)).toByteArray()
            store.markCategoriesPushed(dirty.categoriesRev, upsert(remote, store.metaSnapshot().files["categories.json"], "categories.json", bytes))
        }
        dirty.grocery?.let {
            val bytes = PantryJson.encodeToString(GroceryList.serializer(), GroceryList(it)).toByteArray()
            store.markGroceryPushed(dirty.groceryRev, upsert(remote, store.metaSnapshot().files["grocery.json"], "grocery.json", bytes))
        }

        dirty.pantry?.let {
            val bytes = PantryJson.encodeToString(PantryList.serializer(), PantryList(it)).toByteArray()
            store.markPantryPushed(dirty.pantryRev, upsert(remote, store.metaSnapshot().files["pantry.json"], "pantry.json", bytes))
        }

        // ---- housekeeping: superseded photos on Drive, expired tombstones
        val referenced = store.allRecipes().mapNotNull { it.photo }.toSet()
        val now = clock()
        for ((name, f) in known) {
            if (name.startsWith("photo-") && name !in referenced && ageMs(f.modifiedTime, now) > PHOTO_GRACE_MS) {
                remote.delete(f.id)
                store.forgetEntries(listOf(name))
            }
        }
        for (id in store.purgeExpiredRecipes()) {
            val name = "recipe-$id.json"
            (byName[name]?.id ?: store.metaSnapshot().files[name]?.id)?.let { remote.delete(it) }
            store.forgetEntries(listOf(name))
        }
        store.cleanupPhotos()
        store.setLastSync(clock())
    }

    private suspend fun upsert(remote: RemoteFiles, entry: RemoteEntry?, name: String, bytes: ByteArray): RemoteEntry {
        if (entry != null) {
            try { return remote.update(entry.id, JSON_MIME, bytes).entry() } catch (e: DriveHttpException) { if (e.code != 404) throw e }
        }
        return remote.create(name, JSON_MIME, bytes).entry()
    }

    private inline fun <T> decode(block: () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: java.io.IOException) { throw e } catch (e: Exception) { log("skipping unreadable remote file: $e"); null }

    private fun RemoteFile.entry() = RemoteEntry(id, version, modifiedTime)

    private fun ageMs(modified: String, now: Long): Long =
        runCatching { now - Instant.parse(modified).toEpochMilli() }.getOrDefault(Long.MAX_VALUE)

    companion object {
        private const val JSON_MIME = "application/json"
        /** A photo no recipe names yet may be one another device just uploaded before its recipe json. */
        const val PHOTO_GRACE_MS = 10 * 60 * 1000L
    }
}
