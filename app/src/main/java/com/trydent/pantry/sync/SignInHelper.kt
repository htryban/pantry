package com.trydent.pantry.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.ActivityResultLauncher
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/** What the sign-in UI should show. */
sealed interface SignInStatus {
    data object Idle : SignInStatus
    data object Working : SignInStatus
    /** microG is installed: ask the user which Google account source to use, then call
     *  [SignInHelper.signInWithMicrog] with a provider or [SignInHelper.signInWithPlayServices]. */
    data class ChooseProvider(val providers: List<MicrogAuth.Provider>) : SignInStatus
    data class Error(val message: String) : SignInStatus
}

/**
 * Drives the interactive part of Google sign-in. UI usage:
 * 1. In `MainActivity.onCreate` (before `setContent`): `repo.signInHelper.attach(this)`.
 * 2. Settings "Sign in" button: `repo.signInHelper.signIn()`; observe [status] — show a provider dialog on
 *    [SignInStatus.ChooseProvider], a snackbar on [SignInStatus.Error] (then [clearStatus]).
 * 3. Success needs no callback: `repo.account` becomes the email and the first sync starts by itself.
 */
class SignInHelper internal constructor(private val auth: AuthManager, private val scope: CoroutineScope) {
    private val _status = MutableStateFlow<SignInStatus>(SignInStatus.Idle)
    val status: StateFlow<SignInStatus> = _status.asStateFlow()

    private var host = WeakReference<ComponentActivity>(null)
    private var playLauncher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var pickLauncher: ActivityResultLauncher<Intent>? = null

    /** Registers the result launchers; call from `onCreate` on every (re)creation of the activity. */
    fun attach(activity: ComponentActivity) {
        host = WeakReference(activity)
        playLauncher = activity.activityResultRegistry.register(
            "pantry.signin.play", activity, ActivityResultContracts.StartIntentSenderForResult(),
        ) { res ->
            scope.launch {
                if (res.resultCode != Activity.RESULT_OK) fail("Sign-in cancelled")
                else attempt { auth.completePlay(auth.play.finish(res.data)) }
            }
        }
        pickLauncher = activity.activityResultRegistry.register(
            "pantry.signin.pick", activity, ActivityResultContracts.StartActivityForResult(),
        ) { res ->
            val name = res.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            val type = res.data?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE)
            if (res.resultCode != Activity.RESULT_OK || name == null || type == null) _status.value = SignInStatus.Idle
            else microgToken(name, type)
        }
    }

    /** Entry point: with microG installed asks which source to use, otherwise goes straight to Play services. */
    fun signIn() {
        val providers = auth.microg.providers()
        if (providers.isEmpty()) signInWithPlayServices() else _status.value = SignInStatus.ChooseProvider(providers)
    }

    fun signInWithPlayServices() {
        _status.value = SignInStatus.Working
        scope.launch {
            try {
                val r = auth.play.begin(null)
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) {
                    val l = playLauncher ?: return@launch fail("Sign-in isn't ready (attach() was not called)")
                    l.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    attempt { auth.completePlay(r) }
                }
            } catch (e: PlayServicesBlind) {
                val microg = auth.microg.providers()
                if (microg.isNotEmpty()) _status.value = SignInStatus.ChooseProvider(microg) else fail(e.message)
            } catch (e: Exception) {
                fail(e.message)
            }
        }
    }

    fun signInWithMicrog(provider: MicrogAuth.Provider) {
        val l = pickLauncher ?: return fail("Sign-in isn't ready (attach() was not called)")
        _status.value = SignInStatus.Working
        l.launch(auth.microg.chooseAccountIntent(provider.type))
    }

    fun clearStatus() { _status.value = SignInStatus.Idle }

    private fun microgToken(name: String, type: String) {
        val activity = host.get() ?: return fail("Sign-in interrupted")
        scope.launch {
            attempt {
                val token = auth.microg.tokenInteractive(activity, Account(name, type))
                auth.completeMicrog(name, type, token)
            }
        }
    }

    private suspend fun attempt(block: suspend () -> Unit) {
        try { block(); _status.value = SignInStatus.Idle } catch (e: Exception) { fail(e.message) }
    }

    private fun fail(message: String?) { _status.value = SignInStatus.Error(message ?: "Couldn't sign in") }
}
