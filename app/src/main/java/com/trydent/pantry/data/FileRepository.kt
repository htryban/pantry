package com.trydent.pantry.data

import android.content.Context
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.sync.AuthManager
import com.trydent.pantry.sync.DriveClient
import com.trydent.pantry.sync.SignInHelper
import com.trydent.pantry.sync.SyncEngine
import com.trydent.pantry.sync.SyncScheduler
import com.trydent.pantry.sync.keep.KeepSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * The app's repository: [LocalStore] (files under `filesDir/store`) plus Google sign-in and Drive sync.
 * Everything the UI needs beyond [PantryRepository] is a public member here (see KDoc on each).
 */
class FileRepository private constructor(
    private val app: Context,
    private val scope: CoroutineScope,
    private val store: LocalStore,
) : PantryRepository by store {

    private val auth = AuthManager(app)
    private val engine = SyncEngine(store)

    /** UI: call `signInHelper.attach(activity)` in onCreate, then `signInHelper.signIn()`. */
    val signInHelper = SignInHelper(auth, scope)

    /** Two-way sync of the grocery list with a Google Keep note, for rooted phones. */
    val keep = KeepSync(app, store, scope)

    /** Signed-in Google account email, or null. */
    val account: StateFlow<String?> = auth.account.map { it?.email }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, auth.account.value?.email)

    /** True once the local files have been read (the flows are empty until then). */
    val isLoaded: StateFlow<Boolean> get() = store.isLoaded

    /** Wire to the importer: given a recipe with only `sourceUrl` set (queued by the web app), import the page and
     *  `saveRecipe` the result with `pendingImport = false`. */
    var pendingImportHandler: (suspend (Recipe) -> Unit)?
        get() = engine.pendingImportHandler
        set(v) { engine.pendingImportHandler = v }

    private var debounce: Job? = null

    init {
        store.onChanged = { scheduleSync() }
        scope.launch {
            account.collect { email ->
                if (email == null) {
                    store.setSyncState(SyncState.SignedOut)
                    store.awaitLoaded()
                    if (store.metaSnapshot().account != null) store.resetDriveLinks(null)
                } else {
                    if (store.syncState.value is SyncState.SignedOut) store.setSyncState(SyncState.Idle)
                    syncNow()
                }
            }
        }
        SyncScheduler.schedule(app)
    }

    /** Debounced (5 s) sync after local writes. */
    private fun scheduleSync() {
        if (account.value == null) return
        debounce?.cancel()
        // The sync itself runs in a separate coroutine so a later write cancels only the waiting, never a running sync.
        debounce = scope.launch { delay(DEBOUNCE_MS); scope.launch { syncNow() } }
    }

    override fun requestSync() { scope.launch { syncNow() } }

    /** Pull + push now; true on success (also true when signed out: nothing to do). Used by workers. */
    suspend fun syncNow(): Boolean {
        val email = account.value ?: return true
        val tokens = auth.tokenSource() ?: return true
        return engine.sync(DriveClient(tokens), email)
    }

    /** Signs out of Google and forgets Drive links; local data stays. */
    suspend fun signOut() {
        auth.signOut()
        store.setSyncState(SyncState.SignedOut)
        store.resetDriveLinks(null)
    }

    // --- extras that the UI should call (lift into PantryRepository if desired) ---

    /** Zip of recipes, photos, categories.json, grocery.json. Does not close [out]. */
    suspend fun exportBackup(out: OutputStream) = store.exportBackup(out)
    /** Merges a backup zip (newer updatedAt wins). Returns the number of recipes taken from it. */
    suspend fun restoreBackup(input: InputStream): Int = store.restoreBackup(input)
    /** Items are (recipe, optional JPEG bytes, category names). */
    suspend fun importRecipes(items: List<Triple<Recipe, ByteArray?, List<String>>>) = store.importRecipes(items)
    fun checkedIngredients(recipeId: String): StateFlow<Set<Int>> = store.checkedIngredients(recipeId)
    fun setChecked(recipeId: String, index: Int, checked: Boolean) = store.setChecked(recipeId, index, checked)
    fun clearChecked(recipeId: String) = store.clearChecked(recipeId)
    /** Settings toggle for the daily automatic backup. */
    fun autoBackup() = PantrySettings.autoBackup(app)
    suspend fun setAutoBackup(enabled: Boolean) = PantrySettings.setAutoBackup(app, enabled)

    internal suspend fun runAutoBackup(): Boolean = com.trydent.pantry.sync.AutoBackup.run(app, store)

    companion object {
        private const val DEBOUNCE_MS = 5_000L
        @Volatile private var instance: FileRepository? = null

        fun get(context: Context): FileRepository = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                FileRepository(app, scope, LocalStore(File(app.filesDir, "store"), scope, AndroidPhotoCodec()))
                    .also { instance = it }
            }
        }
    }
}
