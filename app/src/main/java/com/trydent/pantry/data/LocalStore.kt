package com.trydent.pantry.data

import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.model.Category
import com.trydent.pantry.model.CategoryKind
import com.trydent.pantry.model.CategoryList
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.model.GroceryList
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryList
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.sync.Merge
import com.trydent.pantry.sync.Winner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
private data class LocalState(val checked: Map<String, List<Int>> = emptyMap())

/**
 * The file-backed local source of truth (`<root>` = `filesDir/store/`):
 * `recipe-<id>.json`, `photos/photo-<id>-<hash8>.jpg`, `categories.json`, `grocery.json`, `pantry.json`,
 * `sync-state.json` (see [SyncMeta]) and `local-state.json` (device-only UI state, never synced).
 *
 * Everything loads once on a background thread; until then the flows are empty and writes wait.
 * All mutations are serialized by one mutex and written atomically (temp file + rename).
 * Pure JVM apart from [codec], so it is unit-tested directly.
 */
class LocalStore(
    private val root: File,
    private val scope: CoroutineScope,
    private val codec: PhotoCodec = PhotoCodec.Identity,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : PantryRepository {

    private val photosDir = File(root, "photos")
    private val mutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    // All three maps include tombstones; the flows below exclude them.
    @Volatile private var recipeMap: Map<String, Recipe> = emptyMap()
    private var categoryMap: Map<String, Category> = emptyMap()
    private var groceryMap: Map<String, GroceryItem> = emptyMap()
    private var pantryMap: Map<String, PantryItem> = emptyMap()
    private var meta = SyncMeta()
    private var catRev = 0
    private var groceryRev = 0
    private var pantryRev = 0

    private val _recipes = MutableStateFlow<List<Recipe>>(emptyList())
    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    private val _grocery = MutableStateFlow<List<GroceryItem>>(emptyList())
    private val _pantry = MutableStateFlow<List<PantryItem>>(emptyList())
    private val _syncState = MutableStateFlow<SyncState>(SyncState.SignedOut)
    private val _isLoaded = MutableStateFlow(false)

    override val recipes: StateFlow<List<Recipe>> = _recipes.asStateFlow()
    override val categories: StateFlow<List<Category>> = _categories.asStateFlow()
    override val grocery: StateFlow<List<GroceryItem>> = _grocery.asStateFlow()
    override val pantry: StateFlow<List<PantryItem>> = _pantry.asStateFlow()
    override val syncState: StateFlow<SyncState> = _syncState.asStateFlow()
    /** True once the files have been read. */
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    /** Called (on an IO thread) after every local write that should reach Drive; the repository debounces a sync. */
    @Volatile var onChanged: (() -> Unit)? = null
    @Volatile var syncRequester: (() -> Unit)? = null

    // Device-only state
    private val checked = ConcurrentHashMap<String, MutableStateFlow<Set<Int>>>()
    private val localStateMutex = Mutex()

    init {
        scope.launch(io) {
            try { load() } finally { loaded.complete(Unit); _isLoaded.value = true }
        }
    }

    suspend fun awaitLoaded() = loaded.await()

    // ---------------------------------------------------------------- loading

    private fun load() {
        root.mkdirs(); photosDir.mkdirs()
        val recipes = HashMap<String, Recipe>()
        root.listFiles()?.forEach { f ->
            if (f.name.startsWith("recipe-") && f.name.endsWith(".json")) {
                runCatching { PantryJson.decodeFromString(Recipe.serializer(), f.readText()) }
                    .onSuccess { recipes[it.id] = it }
                    .onFailure { f.renameTo(File(root, f.name + ".corrupt")) }
            }
        }
        recipeMap = recipes
        val catFile = File(root, "categories.json")
        categoryMap = if (catFile.exists()) {
            runCatching { PantryJson.decodeFromString(CategoryList.serializer(), catFile.readText()).items }
                .getOrDefault(emptyList()).associateBy { it.id }
        } else seedCategories().also { writeCategories(it) }.associateBy { it.id }
        val grFile = File(root, "grocery.json")
        groceryMap = if (grFile.exists()) {
            runCatching { PantryJson.decodeFromString(GroceryList.serializer(), grFile.readText()).items }
                .getOrDefault(emptyList()).associateBy { it.id }
        } else emptyMap()
        val paFile = File(root, "pantry.json")
        pantryMap = if (paFile.exists()) {
            runCatching { PantryJson.decodeFromString(PantryList.serializer(), paFile.readText()).items }
                .getOrDefault(emptyList()).associateBy { it.id }
        } else emptyMap()
        meta = File(root, "sync-state.json").takeIf { it.exists() }?.let {
            runCatching { PantryJson.decodeFromString(SyncMeta.serializer(), it.readText()) }.getOrNull()
        } ?: SyncMeta()
        File(root, "local-state.json").takeIf { it.exists() }?.let { f ->
            runCatching { PantryJson.decodeFromString(LocalState.serializer(), f.readText()) }.getOrNull()
        }?.checked?.forEach { (id, set) -> checkedFlow(id).value = set.toSet() }
        publishAll()
    }

    /**
     * Default categories. Ids are fixed (not random) and updatedAt = 0 so that two devices seeding
     * independently produce the same objects, and any real edit or tombstone (updatedAt > 0) wins.
     */
    private fun seedCategories(): List<Category> =
        listOf("Breakfast", "Lunch", "Dinner", "Dessert", "Snack", "Side").mapIndexed { i, n ->
            Category(id = "meal-${n.lowercase()}", name = n, kind = CategoryKind.MEAL, order = i, updatedAt = 0)
        }

    // ---------------------------------------------------------------- publishing / persistence

    private fun publishRecipes() {
        _recipes.value = recipeMap.values.filter { !it.deleted }.sortedByDescending { it.updatedAt }
    }
    private fun publishCategories() {
        _categories.value = categoryMap.values.filter { !it.deleted }.sortedWith(compareBy({ it.order }, { it.name.lowercase() }))
    }
    private fun publishGrocery() {
        _grocery.value = groceryMap.values.filter { !it.deleted }.sortedWith(compareBy({ it.order }, { it.text.lowercase() }))
    }
    private fun publishPantry() {
        _pantry.value = pantryMap.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }
    }
    private fun publishAll() { publishRecipes(); publishCategories(); publishGrocery(); publishPantry() }

    private fun writeAtomic(file: File, bytes: ByteArray) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }
    private fun recipeFile(id: String) = File(root, "recipe-$id.json")
    private fun writeRecipe(r: Recipe) = writeAtomic(recipeFile(r.id), PantryJson.encodeToString(Recipe.serializer(), r).toByteArray())
    private fun writeCategories(items: Collection<Category>) =
        writeAtomic(File(root, "categories.json"), PantryJson.encodeToString(CategoryList.serializer(), CategoryList(items.toList())).toByteArray())
    private fun writeGrocery(items: Collection<GroceryItem>) =
        writeAtomic(File(root, "grocery.json"), PantryJson.encodeToString(GroceryList.serializer(), GroceryList(items.toList())).toByteArray())
    private fun writePantry(items: Collection<PantryItem>) =
        writeAtomic(File(root, "pantry.json"), PantryJson.encodeToString(PantryList.serializer(), PantryList(items.toList())).toByteArray())
    private fun writeMeta() =
        writeAtomic(File(root, "sync-state.json"), PantryJson.encodeToString(SyncMeta.serializer(), meta).toByteArray())

    /** Runs [block] on the IO dispatcher under the store mutex, after loading. */
    private suspend fun <T> edit(block: () -> T): T {
        loaded.await()
        return withContext(io) { mutex.withLock { block() } }
    }
    private fun changed() { onChanged?.invoke() }

    private fun stamp(previous: Long?): Long = maxOf(clock(), (previous ?: 0L) + 1)

    private fun putRecipe(r: Recipe, dirty: Boolean) {
        recipeMap = recipeMap + (r.id to r)
        writeRecipe(r)
        meta = meta.copy(dirtyRecipes = if (dirty) meta.dirtyRecipes + r.id else meta.dirtyRecipes - r.id)
        writeMeta()
        publishRecipes()
    }

    private fun putCategories(map: Map<String, Category>, dirty: Boolean) {
        categoryMap = map
        writeCategories(map.values)
        catRev++
        meta = meta.copy(dirtyCategories = dirty); writeMeta()
        publishCategories()
    }

    private fun putGrocery(map: Map<String, GroceryItem>, dirty: Boolean) {
        groceryMap = map
        writeGrocery(map.values)
        groceryRev++
        meta = meta.copy(dirtyGrocery = dirty); writeMeta()
        publishGrocery()
    }

    private fun putPantry(map: Map<String, PantryItem>, dirty: Boolean) {
        pantryMap = map
        writePantry(map.values)
        pantryRev++
        meta = meta.copy(dirtyPantry = dirty); writeMeta()
        publishPantry()
    }

    // ---------------------------------------------------------------- PantryRepository

    override fun recipe(id: String): Recipe? = recipeMap[id]?.takeIf { !it.deleted }

    override suspend fun saveRecipe(recipe: Recipe) {
        edit { saveRecipeLocked(recipe) }
        changed()
    }

    private fun saveRecipeLocked(recipe: Recipe): Recipe {
        val old = recipeMap[recipe.id]
        val now = stamp(old?.updatedAt)
        val r = recipe.copy(
            updatedAt = now,
            createdAt = if (recipe.createdAt == 0L) (old?.createdAt?.takeIf { it != 0L } ?: now) else recipe.createdAt,
            deleted = false,
        )
        putRecipe(r, dirty = true)
        return r
    }

    override suspend fun deleteRecipe(id: String) {
        edit {
            val old = recipeMap[id] ?: return@edit
            if (old.deleted) return@edit
            putRecipe(old.copy(deleted = true, photo = null, updatedAt = stamp(old.updatedAt)), dirty = true)
            cleanupPhotosLocked()
        }
        changed()
    }

    override suspend fun setPhoto(recipeId: String, jpeg: ByteArray) {
        val processed = withContext(io) { codec.process(jpeg) }
        edit {
            val old = recipeMap[recipeId]?.takeIf { !it.deleted } ?: return@edit
            val name = "photo-$recipeId-${sha256Hex(processed).take(8)}.jpg"
            photosDir.mkdirs()
            writeAtomic(File(photosDir, name), processed)
            saveRecipeLocked(old.copy(photo = name))
            cleanupPhotosLocked()
        }
        changed()
    }

    override suspend fun clearPhoto(recipeId: String) {
        edit {
            val old = recipeMap[recipeId]?.takeIf { !it.deleted } ?: return@edit
            if (old.photo == null) return@edit
            saveRecipeLocked(old.copy(photo = null))
            cleanupPhotosLocked()
        }
        changed()
    }

    override fun photoFile(photo: String?): File? {
        if (photo.isNullOrBlank() || !SAFE_NAME.matches(photo)) return null
        return File(photosDir, photo).takeIf { it.isFile }
    }

    override suspend fun saveCategory(category: Category) {
        edit {
            val now = stamp(categoryMap[category.id]?.updatedAt)
            putCategories(categoryMap + (category.id to category.copy(updatedAt = now, deleted = false)), dirty = true)
        }
        changed()
    }

    override suspend fun deleteCategory(id: String) {
        edit {
            val old = categoryMap[id] ?: return@edit
            putCategories(categoryMap + (id to old.copy(deleted = true, updatedAt = stamp(old.updatedAt))), dirty = true)
        }
        changed()
    }

    override suspend fun saveGroceryItems(items: List<GroceryItem>) {
        if (items.isEmpty()) return
        edit {
            val m = groceryMap.toMutableMap()
            items.forEach { m[it.id] = it.copy(updatedAt = stamp(m[it.id]?.updatedAt), deleted = false) }
            putGrocery(m, dirty = true)
        }
        changed()
    }

    /**
     * Changes the grocery list in one step, so nothing the user does meanwhile is lost. [change] gets every item,
     * deleted ones included, and returns the items to save and the ids to delete.
     */
    suspend fun changeGrocery(change: (List<GroceryItem>) -> Pair<List<GroceryItem>, List<String>>) {
        var any = false
        edit {
            val (save, delete) = change(groceryMap.values.toList())
            any = save.isNotEmpty() || delete.isNotEmpty()
            if (!any) return@edit
            val m = groceryMap.toMutableMap()
            save.forEach { m[it.id] = it.copy(updatedAt = stamp(m[it.id]?.updatedAt), deleted = false) }
            delete.forEach { id -> m[id]?.let { m[id] = it.copy(deleted = true, updatedAt = stamp(it.updatedAt)) } }
            putGrocery(m, dirty = true)
        }
        if (any) changed()
    }

    override suspend fun deleteGroceryItems(ids: List<String>) {
        if (ids.isEmpty()) return
        edit {
            val m = groceryMap.toMutableMap()
            ids.forEach { id -> m[id]?.let { m[id] = it.copy(deleted = true, updatedAt = stamp(it.updatedAt)) } }
            putGrocery(m, dirty = true)
        }
        changed()
    }

    override suspend fun savePantryItems(items: List<PantryItem>) {
        if (items.isEmpty()) return
        edit {
            val m = pantryMap.toMutableMap()
            items.forEach {
                m[it.id] = it.copy(
                    key = it.key.ifBlank { PantryMatch.key(it.name) },
                    createdAt = if (it.createdAt == 0L) clock() else it.createdAt,
                    updatedAt = stamp(m[it.id]?.updatedAt), deleted = false,
                )
            }
            putPantry(m, dirty = true)
        }
        changed()
    }

    override suspend fun deletePantryItems(ids: List<String>) {
        if (ids.isEmpty()) return
        edit {
            val m = pantryMap.toMutableMap()
            ids.forEach { id -> m[id]?.let { m[id] = it.copy(deleted = true, updatedAt = stamp(it.updatedAt)) } }
            putPantry(m, dirty = true)
        }
        changed()
    }

    override fun requestSync() { syncRequester?.invoke() }

    // ---------------------------------------------------------------- extras for the UI

    /**
     * Saves imported recipes (Paprika etc). Each item is (recipe, optional JPEG bytes, category names).
     * Names map to existing categories case-insensitively; missing ones are created with a guessed kind.
     */
    suspend fun importRecipes(items: List<Triple<Recipe, ByteArray?, List<String>>>) {
        for ((recipe, photo, names) in items) {
            val ids = names.map { it.trim() }.filter { it.isNotEmpty() }.map { ensureCategory(it) }
            val id = recipe.id.ifBlank { UUID.randomUUID().toString() }
            saveRecipe(recipe.copy(id = id, categoryIds = (recipe.categoryIds + ids).distinct()))
            if (photo != null && photo.isNotEmpty()) setPhoto(id, photo)
        }
    }

    private suspend fun ensureCategory(name: String): String {
        val id = edit {
            categoryMap.values.firstOrNull { !it.deleted && it.name.equals(name, ignoreCase = true) }?.id
                ?: run {
                    val c = Category(
                        id = UUID.randomUUID().toString(), name = name, kind = guessKind(name),
                        order = (categoryMap.values.maxOfOrNull { it.order } ?: -1) + 1, updatedAt = stamp(null),
                    )
                    putCategories(categoryMap + (c.id to c), dirty = true)
                    c.id
                }
        }
        return id
    }

    /** Ingredient indices ticked off for a recipe. Device-local: never synced. */
    fun checkedIngredients(recipeId: String): StateFlow<Set<Int>> = checkedFlow(recipeId).asStateFlow()

    fun setChecked(recipeId: String, index: Int, isChecked: Boolean) {
        val f = checkedFlow(recipeId)
        f.value = if (isChecked) f.value + index else f.value - index
        persistLocalState()
    }

    fun clearChecked(recipeId: String) {
        checkedFlow(recipeId).value = emptySet()
        persistLocalState()
    }

    private fun checkedFlow(id: String) = checked.getOrPut(id) { MutableStateFlow(emptySet()) }

    private fun persistLocalState() {
        scope.launch(io) {
            loaded.await()
            localStateMutex.withLock {
                val snapshot = checked.mapNotNull { (k, v) -> v.value.takeIf { it.isNotEmpty() }?.let { k to it.sorted() } }.toMap()
                writeAtomic(File(root, "local-state.json"), PantryJson.encodeToString(LocalState.serializer(), LocalState(snapshot)).toByteArray())
            }
        }
    }

    // ---------------------------------------------------------------- backup

    /** Writes a zip of the sync-format files (live recipes, their photos, categories.json, grocery.json), flat names. */
    suspend fun exportBackup(out: OutputStream) {
        loaded.await()
        val (rs, cs, gs) = mutex.withLock { Triple(recipeMap.values.filter { !it.deleted }, categoryMap.values.toList(), groceryMap.values.toList()) }
        val ps = mutex.withLock { pantryMap.values.toList() }
        withContext(io) {
            val zip = ZipOutputStream(out)
            fun put(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            rs.forEach { put("recipe-${it.id}.json", PantryJson.encodeToString(Recipe.serializer(), it).toByteArray()) }
            rs.mapNotNull { it.photo }.distinct().forEach { p -> photoFile(p)?.let { put(p, it.readBytes()) } }
            put("categories.json", PantryJson.encodeToString(CategoryList.serializer(), CategoryList(cs)).toByteArray())
            put("grocery.json", PantryJson.encodeToString(GroceryList.serializer(), GroceryList(gs)).toByteArray())
            put("pantry.json", PantryJson.encodeToString(PantryList.serializer(), PantryList(ps)).toByteArray())
            zip.finish(); zip.flush()
        }
    }

    /** Merges a backup zip into the store (newer updatedAt wins per object). Returns the number of recipes taken from the backup. */
    suspend fun restoreBackup(input: InputStream): Int {
        loaded.await()
        val rs = ArrayList<Recipe>(); val photos = HashMap<String, ByteArray>()
        var cs: List<Category>? = null; var gs: List<GroceryItem>? = null; var ps: List<PantryItem>? = null
        withContext(io) {
            ZipInputStream(input).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    if (e.isDirectory || !SAFE_NAME.matches(name)) continue
                    val bytes = ByteArrayOutputStream().also { o -> zin.copyTo(o) }.toByteArray()
                    runCatching {
                        when {
                            name.startsWith("recipe-") && name.endsWith(".json") ->
                                rs += PantryJson.decodeFromString(Recipe.serializer(), bytes.decodeToString())
                            name.startsWith("photo-") && name.endsWith(".jpg") -> photos[name] = bytes
                            name == "categories.json" -> cs = PantryJson.decodeFromString(CategoryList.serializer(), bytes.decodeToString()).items
                            name == "pantry.json" -> ps = PantryJson.decodeFromString(PantryList.serializer(), bytes.decodeToString()).items
                            name == "grocery.json" -> gs = PantryJson.decodeFromString(GroceryList.serializer(), bytes.decodeToString()).items
                        }
                    }
                }
            }
        }
        var taken = 0
        edit {
            for (r in rs) {
                if (Merge.recipe(recipeMap[r.id], r) == Winner.REMOTE) {
                    r.photo?.let { p -> photos[p]?.let { writeAtomic(File(photosDir.also { d -> d.mkdirs() }, p), it) } }
                    putRecipe(r, dirty = true); taken++
                }
            }
            cs?.let { c ->
                val merged = Merge.categories(categoryMap.values.toList(), c)
                if (!Merge.sameSet(merged, categoryMap.values.toList())) putCategories(merged.associateBy { it.id }, dirty = true)
            }
            gs?.let { g ->
                val merged = Merge.grocery(groceryMap.values.toList(), g)
                if (!Merge.sameSet(merged, groceryMap.values.toList())) putGrocery(merged.associateBy { it.id }, dirty = true)
            }
            ps?.let { x ->
                val merged = Merge.pantry(pantryMap.values.toList(), x)
                if (!Merge.sameSet(merged, pantryMap.values.toList())) putPantry(merged.associateBy { it.id }, dirty = true)
            }
            cleanupPhotosLocked()
        }
        changed()
        return taken
    }

    // ---------------------------------------------------------------- sync-engine API (internal)

    internal fun setSyncState(s: SyncState) { _syncState.value = s }

    internal suspend fun metaSnapshot(): SyncMeta { loaded.await(); return mutex.withLock { meta } }

    internal suspend fun allRecipes(): List<Recipe> { loaded.await(); return recipeMap.values.toList() }

    /** Forget Drive ids (new/other account or sign-out) and mark everything dirty so it uploads to the next account. */
    internal suspend fun resetDriveLinks(account: String?) = edit {
        meta = meta.copy(
            files = emptyMap(), account = account,
            dirtyRecipes = recipeMap.values.filter { !it.deleted }.map { it.id }.toSet(),
            dirtyCategories = true, dirtyGrocery = groceryMap.isNotEmpty(), dirtyPantry = pantryMap.isNotEmpty(),
        )
        writeMeta()
    }

    internal suspend fun recordEntry(name: String, entry: RemoteEntry) = edit {
        meta = meta.copy(files = meta.files + (name to entry)); writeMeta()
    }

    internal suspend fun forgetEntries(names: Collection<String>) = edit {
        meta = meta.copy(files = meta.files - names.toSet()); writeMeta()
    }

    internal suspend fun setLastSync(at: Long) = edit { meta = meta.copy(lastSync = at); writeMeta() }

    /** Merges a recipe pulled from Drive. */
    internal suspend fun mergeRemoteRecipe(remote: Recipe) = edit {
        when (Merge.recipe(recipeMap[remote.id], remote)) {
            Winner.REMOTE -> { putRecipe(remote, dirty = false); cleanupPhotosLocked() }
            Winner.LOCAL -> { meta = meta.copy(dirtyRecipes = meta.dirtyRecipes + remote.id); writeMeta() }
            Winner.SAME -> if (remote.id in meta.dirtyRecipes) { meta = meta.copy(dirtyRecipes = meta.dirtyRecipes - remote.id); writeMeta() }
        }
    }

    internal suspend fun mergeRemoteCategories(remote: List<Category>) = edit {
        val merged = Merge.categories(categoryMap.values.toList(), remote, clock())
        putCategories(merged.associateBy { it.id }, dirty = !Merge.sameSet(merged, remote))
    }

    internal suspend fun mergeRemoteGrocery(remote: List<GroceryItem>) = edit {
        val merged = Merge.grocery(groceryMap.values.toList(), remote, clock())
        putGrocery(merged.associateBy { it.id }, dirty = !Merge.sameSet(merged, remote))
    }

    internal suspend fun mergeRemotePantry(remote: List<PantryItem>) = edit {
        val merged = Merge.pantry(pantryMap.values.toList(), remote, clock())
        putPantry(merged.associateBy { it.id }, dirty = !Merge.sameSet(merged, remote))
    }

    /** After listing Drive: anything we hold that Drive lacks must be pushed; entries for vanished files are dropped. */
    internal suspend fun reconcileWithListing(names: Set<String>) = edit {
        val missing = recipeMap.values.filter { !it.deleted && "recipe-${it.id}.json" !in names }.map { it.id }
        meta = meta.copy(
            files = meta.files.filterKeys { it in names },
            dirtyRecipes = meta.dirtyRecipes + missing,
            dirtyCategories = meta.dirtyCategories || "categories.json" !in names,
            dirtyGrocery = meta.dirtyGrocery || ("grocery.json" !in names && groceryMap.isNotEmpty()),
            dirtyPantry = meta.dirtyPantry || ("pantry.json" !in names && pantryMap.isNotEmpty()),
        )
        writeMeta()
    }

    internal suspend fun dirtySnapshot(): DirtySnapshot = edit {
        DirtySnapshot(
            recipes = meta.dirtyRecipes.mapNotNull { recipeMap[it] },
            categories = if (meta.dirtyCategories) categoryMap.values.toList() else null, categoriesRev = catRev,
            grocery = if (meta.dirtyGrocery) groceryMap.values.toList() else null, groceryRev = groceryRev,
            pantry = if (meta.dirtyPantry) pantryMap.values.toList() else null, pantryRev = pantryRev,
        )
    }

    internal suspend fun markRecipePushed(r: Recipe, entry: RemoteEntry) = edit {
        meta = meta.copy(files = meta.files + ("recipe-${r.id}.json" to entry))
        if (recipeMap[r.id]?.updatedAt == r.updatedAt) meta = meta.copy(dirtyRecipes = meta.dirtyRecipes - r.id)
        writeMeta()
    }

    internal suspend fun markCategoriesPushed(rev: Int, entry: RemoteEntry) = edit {
        meta = meta.copy(files = meta.files + ("categories.json" to entry), dirtyCategories = if (rev == catRev) false else meta.dirtyCategories)
        writeMeta()
    }

    internal suspend fun markGroceryPushed(rev: Int, entry: RemoteEntry) = edit {
        meta = meta.copy(files = meta.files + ("grocery.json" to entry), dirtyGrocery = if (rev == groceryRev) false else meta.dirtyGrocery)
        writeMeta()
    }

    internal suspend fun markPantryPushed(rev: Int, entry: RemoteEntry) = edit {
        meta = meta.copy(files = meta.files + ("pantry.json" to entry), dirtyPantry = if (rev == pantryRev) false else meta.dirtyPantry)
        writeMeta()
    }

    internal suspend fun writePhoto(name: String, bytes: ByteArray) = edit {
        if (SAFE_NAME.matches(name)) { photosDir.mkdirs(); writeAtomic(File(photosDir, name), bytes) }
    }

    /** Drops tombstoned recipes older than 90 days that are already on Drive; returns their ids. */
    internal suspend fun purgeExpiredRecipes(): List<String> = edit {
        val now = clock()
        val gone = recipeMap.values.filter { Merge.isExpired(it.deleted, it.updatedAt, now) && it.id !in meta.dirtyRecipes }.map { it.id }
        if (gone.isNotEmpty()) {
            recipeMap = recipeMap - gone.toSet()
            gone.forEach { recipeFile(it).delete() }
        }
        gone
    }

    /** Also used when sync finishes, to drop photos nothing references any more. */
    internal suspend fun cleanupPhotos() = edit { cleanupPhotosLocked() }

    private fun cleanupPhotosLocked() {
        val keep = recipeMap.values.mapNotNull { it.photo }.toSet()
        photosDir.listFiles()?.forEach { f -> if (f.name.endsWith(".jpg") && f.name !in keep) f.delete() }
    }

    companion object {
        private val SAFE_NAME = Regex("^[A-Za-z0-9._-]{1,200}$")
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
