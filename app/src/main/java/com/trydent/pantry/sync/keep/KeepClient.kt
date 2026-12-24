package com.trydent.pantry.sync.keep

import android.accounts.Account
import android.accounts.AccountManager
import android.app.BroadcastOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** What the bridge inside Keep answered. */
sealed interface KeepAnswer {
    /** Nobody answered: Keep isn't installed, or the bridge isn't switched on in LSPosed. */
    data object NoBridge : KeepAnswer
    /** There is no list with that title (or it is in the archive or trash). */
    data object NoNote : KeepAnswer
    /** The note exists but is plain text without checkboxes. */
    data object NotAList : KeepAnswer
    /** This version of Keep works differently: the bridge needs an update. */
    data object Unsupported : KeepAnswer
    data object Failed : KeepAnswer
    /** [account] is the Google account the note is in. */
    data class Lines(val note: String, val title: String, val lines: List<KeepLine>, val account: String) : KeepAnswer
}

/**
 * Talks to Pantry Keep Bridge (keep-bridge/), an LSPosed module that runs inside Google Keep. Requests are
 * broadcasts to Keep's widget receiver, which start Keep when needed; without the bridge Keep ignores them.
 */
class KeepClient(private val context: Context) {
    fun keepInstalled() = runCatching { context.packageManager.getPackageInfo(KEEP, 0) }.isSuccess

    suspend fun read(title: String, note: String?): KeepAnswer = request(title, note, null)

    /** Makes the edits, and has Keep upload them. */
    suspend fun edit(title: String, list: KeepAnswer.Lines, plan: KeepPlan): KeepAnswer {
        val ask = canAsk(list.account)
        return request(title, list.note, plan, fetch = !ask).also { if (ask) askToSync(list.account) }
    }

    /**
     * Has Keep fetch the list from Google and waits for it. False when Keep didn't finish in time.
     *
     * Keep hears about a line added by Gemini or on another device, but may not get to fetch it: Android gives an app
     * that is rarely opened very little time and no network in the background. A sync asked for by the app on screen is
     * exempt from that, so Pantry asks Android itself instead of leaving it to the bridge inside Keep.
     */
    suspend fun fetch(title: String, list: KeepAnswer.Lines): Boolean {
        if (!canAsk(list.account)) {
            request(title, list.note, null, fetch = true)
            delay(BLIND_WAIT_MS)
            return true
        }
        askToSync(list.account)
        val account = Account(list.account, GOOGLE)
        val done = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            do delay(300) while (ContentResolver.isSyncPending(account, KEEP) || ContentResolver.isSyncActive(account, KEEP))
            // Keep saves what it fetched a moment later.
            delay(700)
        }
        return done != null
    }

    /** Android ignores sync requests for accounts Pantry can't see. It sees the one it is signed in with. */
    private fun canAsk(account: String) =
        runCatching { AccountManager.get(context).getAccountsByType(GOOGLE).any { it.name == account } }.getOrDefault(false)

    private fun askToSync(account: String) = ContentResolver.requestSync(Account(account, GOOGLE), KEEP, Bundle().apply {
        putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
        putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
    })

    private suspend fun request(title: String, note: String?, plan: KeepPlan?, fetch: Boolean = false): KeepAnswer {
        if (!keepInstalled()) return KeepAnswer.NoBridge
        val answer = CompletableDeferred<Bundle>()
        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(code: Int, data: Bundle?) { answer.complete(data ?: Bundle()) }
        }
        val intent = Intent(ACTION).setComponent(ComponentName(KEEP, WIDGET))
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            .putExtra("title", title).putExtra("note", note).putExtra("fetch", fetch)
            .putExtra("reply", receiver.plain())
            .putExtra("from", PendingIntent.getBroadcast(context, 0, Intent(context, KeepReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (plan == null) intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        else intent.putExtra("add", plan.add.toTypedArray()).putExtra("check", plan.check.toTypedArray())
            .putExtra("uncheck", plan.uncheck.toTypedArray())
        // The bridge only answers Pantry. Keep can't see Pantry, so Android has to be asked to say who is calling.
        if (Build.VERSION.SDK_INT >= 34)
            context.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
        else context.sendBroadcast(intent)
        val b = withTimeoutOrNull(if (plan == null) READ_TIMEOUT_MS else EDIT_TIMEOUT_MS) { answer.await() }
            ?: return if (plan == null) KeepAnswer.NoBridge else KeepAnswer.Failed
        return when {
            b.getString("error") == "unsupported_keep" -> KeepAnswer.Unsupported
            b.getString("error") == "not_a_list" -> KeepAnswer.NotAList
            b.getString("error") != null -> KeepAnswer.Failed
            !b.getBoolean("found") -> KeepAnswer.NoNote
            !b.getBoolean("checklist") -> KeepAnswer.NotAList
            else -> {
                val ids = b.getStringArray("ids").orEmpty(); val texts = b.getStringArray("texts").orEmpty()
                val checked = b.getBooleanArray("checked") ?: BooleanArray(0)
                if (ids.size != texts.size || ids.size != checked.size) KeepAnswer.Failed
                else KeepAnswer.Lines(b.getString("note").orEmpty(), b.getString("title").orEmpty(),
                    ids.indices.map { KeepLine(ids[it], texts[it], checked[it]) }, b.getString("account").orEmpty())
            }
        }
    }

    /** The receiver as the framework's own class: Keep can't load Pantry's subclass. */
    private fun ResultReceiver.plain(): ResultReceiver {
        val p = android.os.Parcel.obtain()
        return try {
            writeToParcel(p, 0); p.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(p)
        } finally { p.recycle() }
    }

    companion object {
        const val KEEP = "com.google.android.keep"
        private const val WIDGET = "com.google.android.apps.keep.ui.widgets.singlenote.SingleNoteWidgetProvider"
        private const val ACTION = "com.trydent.pantry.keep.REQUEST"
        private const val GOOGLE = "com.google"
        private const val FETCH_TIMEOUT_MS = 15_000L
        private const val BLIND_WAIT_MS = 4_000L
        private const val READ_TIMEOUT_MS = 12_000L
        private const val EDIT_TIMEOUT_MS = 45_000L
    }
}
