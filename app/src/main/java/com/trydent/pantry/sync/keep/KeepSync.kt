package com.trydent.pantry.sync.keep

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trydent.pantry.data.FileRepository
import com.trydent.pantry.data.LocalStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

private val Context.keepStore by preferencesDataStore("pantry_keep")

sealed interface KeepStatus {
    data object Off : KeepStatus
    data object Working : KeepStatus
    /** [behind]: both lists are the same, but Keep couldn't get the latest changes from Google. */
    data class Synced(val at: Long, val behind: Boolean = false) : KeepStatus
    data class Problem(val answer: KeepAnswer) : KeepStatus
}

/**
 * Keeps the grocery list and the Google Keep note titled [TITLE] the same, both ways. This is how Gemini reaches
 * Pantry: "add milk to my grocery list" lands in that note. Off by default; needs a rooted phone with LSPosed and
 * Pantry Keep Bridge (see [KeepClient]). What to change is decided by [KeepPlan].
 */
class KeepSync(private val context: Context, private val store: LocalStore, internal val scope: CoroutineScope) {
    private val client = KeepClient(context)
    private val file = File(context.filesDir, "keep-links.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var waiting: Job? = null
    /** The grocery list as the last sync left it: a change to anything else asks for a new sync. */
    private var settled: List<Any>? = null

    private val _status = MutableStateFlow<KeepStatus>(KeepStatus.Off)
    val status: StateFlow<KeepStatus> = _status.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private var refreshedAt = 0L
    /** The note as Keep last described it. */
    private var list: KeepAnswer.Lines? = null

    private val enabledKey = booleanPreferencesKey("enabled")
    val enabled = context.keepStore.data.map { it[enabledKey] ?: false }

    init {
        scope.launch {
            if (enabled.first()) sync()
            // own writes end here too, and are recognised by [settled]
            store.grocery.collect { if (_status.value != KeepStatus.Off && snapshot() != settled) request(CHANGE_DELAY_MS) }
        }
    }

    suspend fun setEnabled(on: Boolean) {
        context.keepStore.edit { it[enabledKey] = on }
        // Keep only gets a way to wake Pantry while the switch is on.
        context.packageManager.setComponentEnabledSetting(ComponentName(context, KeepReceiver::class.java),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP)
        val wm = WorkManager.getInstance(context)
        if (on) {
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<KeepWorker>(1, TimeUnit.HOURS).build())
            scope.launch { sync() }
        } else {
            wm.cancelUniqueWork(WORK)
            waiting?.cancel()
            // The links go, so switching on again starts by matching both lists by text.
            mutex.withLock { file.delete(); settled = null; _status.value = KeepStatus.Off }
        }
    }

    /** Sync soon. Does nothing while the switch is off. */
    fun request(delayMs: Long = 0) {
        waiting?.cancel()
        waiting = scope.launch { delay(delayMs); scope.launch { sync() } }
    }

    /** Pantry came on screen: fetch what was added through Gemini or in Keep meanwhile. */
    fun opened() {
        if (System.currentTimeMillis() - refreshedAt > REOPEN_MS) scope.launch { refresh() }
    }

    /** Has Keep fetch the note from Google, then syncs. To be called while Pantry is on screen, see [KeepClient.fetch]. */
    suspend fun refresh() {
        if (!enabled.first()) return
        // One is running already, say from opening the app: wait for that one.
        if (!_refreshing.compareAndSet(false, true)) { _refreshing.first { !it }; return }
        try {
            sync()
            val l = list.takeIf { _status.value is KeepStatus.Synced } ?: return
            val fetched = client.fetch(TITLE, l)
            sync()
            val s = _status.value
            if (!fetched && s is KeepStatus.Synced) _status.value = s.copy(behind = true)
            refreshedAt = System.currentTimeMillis()
        } finally { _refreshing.value = false }
    }

    suspend fun sync() = mutex.withLock {
        if (!enabled.first()) return@withLock
        store.awaitLoaded()
        if (_status.value !is KeepStatus.Synced) _status.value = KeepStatus.Working
        _status.value = withContext(Dispatchers.Default + NonCancellable) { run() }
    }

    private suspend fun run(): KeepStatus {
        val saved = runCatching { json.decodeFromString(KeepLinks.serializer(), file.readText()) }.getOrDefault(KeepLinks())
        var answer = client.read(TITLE, saved.note.ifEmpty { null })
        var links = saved
        // Second round: see how the edits of the first one arrived.
        for (round in 0..1) {
            val lines = answer as? KeepAnswer.Lines ?: return KeepStatus.Problem(answer)
            list = lines
            if (lines.note != links.note) links = KeepLinks(lines.note)
            lateinit var plan: KeepPlan
            store.changeGrocery { all ->
                plan = KeepPlan.make(all, lines.lines, links.links, System.currentTimeMillis())
                plan.save to plan.delete
            }
            // Written before the edits are sent: if Pantry is killed now, lines on their way aren't sent twice.
            links = KeepLinks(lines.note, plan.links)
            write(links)
            settled = snapshot()
            if (!plan.editsKeep || round == 1) break
            answer = client.edit(TITLE, lines, plan)
        }
        return KeepStatus.Synced(System.currentTimeMillis())
    }

    private fun write(links: KeepLinks) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(KeepLinks.serializer(), links))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun snapshot(): List<Any> = store.grocery.value.map { Triple(it.id, it.text, it.checked) }

    companion object {
        /** The note's title, in any mix of upper and lower case. Pantry never creates the note. */
        const val TITLE = "Grocery List"
        private const val WORK = "pantry-keep"
        private const val CHANGE_DELAY_MS = 1_500L
        private const val REOPEN_MS = 20_000L
    }
}

/** Woken by the bridge when the Keep list changed. Not exported: only a PendingIntent made by Pantry reaches it. */
class KeepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val keep = FileRepository.get(context).keep
        keep.scope.launch { try { keep.sync() } finally { pending.finish() } }
    }
}

class KeepWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result { FileRepository.get(applicationContext).keep.sync(); return Result.success() }
}
