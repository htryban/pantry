package com.trydent.pantry.ui.dev

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream
import java.io.OutputStream

/**
 * TEMPORARY placeholder. The lead connects this to the data agent's Google sign-in / sync / backup API.
 * Everything the Settings screen needs from accounts and backups goes through here.
 */
object AccountBridge {
    /** Signed-in Google account email, or null. */
    val email: MutableStateFlow<String?> = MutableStateFlow(null)
    val autoBackup: MutableStateFlow<Boolean> = MutableStateFlow(true)

    /** Starts the Google sign-in flow (may need an Activity for consent screens). Returns an error message or null. */
    suspend fun signIn(activity: Activity): String? = "Sign-in is not connected yet"
    suspend fun signOut(context: Context) { email.value = null }
    fun setAutoBackup(context: Context, on: Boolean) { autoBackup.value = on }

    /** Write a backup zip of all data. Returns an error message or null. */
    suspend fun exportBackup(context: Context, out: OutputStream): String? = "Backup is not connected yet"
    /** Restore from a backup zip. Returns an error message or null. */
    suspend fun restoreBackup(context: Context, input: InputStream): String? = "Restore is not connected yet"
}
