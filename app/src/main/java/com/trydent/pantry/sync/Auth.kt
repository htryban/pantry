package com.trydent.pantry.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.accounts.AuthenticatorException
import android.accounts.OperationCanceledException
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Problems signing in or getting a token; [message] is fit to show the user. */
open class AuthException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Play services can't see this app (an app-hiding module hides root apps from it). */
class PlayServicesBlind : AuthException("Google Play services can't see this app. Sign in through microG instead, or let Play services see Pantry.")

/** A screen is needed before a token can be issued (first use, or the grant lapsed). */
class SignInRequired(val email: String) : AuthException("Sign in to Google again to keep syncing ($email)")

const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

enum class AuthRoute { PLAY, MICROG }

/** The persisted signed-in account. */
data class SignedInAccount(
    val email: String,
    val route: AuthRoute,
    /** microG: account type, and the account name microG knows it by (may differ from [email]). */
    val microgType: String? = null,
    val microgName: String? = null,
)

/** Google Play services route: Authorization API, no client id in the app (matched by package + signing key). */
class PlayAuth(context: Context) {
    private val app = context.applicationContext
    private val client get() = Identity.getAuthorizationClient(app)
    private val tokens = ConcurrentHashMap<String, Pair<String, Long>>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun request(email: String?, pickAccount: Boolean): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE), Scope("email"), Scope("profile")))
            .apply {
                if (email != null) setAccount(Account(email, "com.google"))
                if (pickAccount) setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
            }
            .build()

    /** Starts authorizing; the result either has a token or a PendingIntent the UI must launch. */
    suspend fun begin(email: String?): AuthorizationResult = try {
        client.authorize(request(email, pickAccount = email == null)).await()
    } catch (e: ApiException) {
        if (e.statusCode == CommonStatusCodes.API_NOT_CONNECTED) throw PlayServicesBlind()
        throw AuthException(explain(e), e)
    }

    /** Reads what the screen launched from [begin]'s PendingIntent returned. */
    fun finish(data: Intent?): AuthorizationResult = try {
        client.getAuthorizationResultFromIntent(data)
    } catch (e: ApiException) {
        throw AuthException(explain(e), e)
    }

    suspend fun token(email: String): String {
        cached(email)?.let { return it }
        return locks.getOrPut(email) { Mutex() }.withLock {
            cached(email) ?: run {
                val r = begin(email)
                val t = r.accessToken
                if (r.hasResolution() || t == null) throw SignInRequired(email)
                remember(email, t); t
            }
        }
    }

    private fun cached(email: String) = tokens[email]?.takeIf { System.currentTimeMillis() < it.second }?.first
    fun remember(email: String, token: String) { tokens[email] = token to System.currentTimeMillis() + 45 * 60_000L }

    suspend fun invalidate(email: String, token: String) {
        tokens[email]?.let { if (it.first == token) tokens.remove(email, it) }
        runCatching { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await() }
    }

    suspend fun revoke(email: String) {
        tokens.remove(email)?.let { (t, _) -> runCatching { client.clearToken(ClearTokenRequest.builder().setToken(t).build()).await() } }
        runCatching {
            client.revokeAccess(
                RevokeAccessRequest.builder().setAccount(Account(email, "com.google")).setScopes(listOf(Scope(DRIVE_APPDATA_SCOPE))).build(),
            ).await()
        }
    }

    private fun explain(e: ApiException): String = when (e.statusCode) {
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Google doesn't know this app yet. Its OAuth client (Android, package ${app.packageName}, this build's signing key) " +
                "has to be set up in a Google Cloud project with the Drive API enabled."
        CommonStatusCodes.NETWORK_ERROR -> "No connection to Google"
        CommonStatusCodes.CANCELED -> "Sign-in cancelled"
        else -> "Google sign-in failed (${CommonStatusCodes.getStatusCodeString(e.statusCode)})"
    }
}

/** microG route (also ReVanced GmsCore etc): accounts live in Android's AccountManager under microG's own type. */
class MicrogAuth(context: Context) {
    private val app = context.applicationContext
    private val am = AccountManager.get(app)
    private val tokens = ConcurrentHashMap<String, Pair<String, Long>>()

    data class Provider(val type: String, val packageName: String, val label: String)

    fun providers(): List<Provider> {
        val pm = app.packageManager
        return runCatching {
            pm.queryIntentServices(Intent(AccountManager.ACTION_AUTHENTICATOR_INTENT), PackageManager.GET_META_DATA)
                .mapNotNull { r ->
                    val s = r.serviceInfo ?: return@mapNotNull null
                    if (!s.name.endsWith(LOGIN_SERVICE)) return@mapNotNull null
                    val type = runCatching { s.loadXmlMetaData(pm, AccountManager.AUTHENTICATOR_META_DATA_NAME)?.use { accountType(pm, s.packageName, it) } }
                        .getOrNull() ?: return@mapNotNull null
                    val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(s.packageName, 0)).toString() }.getOrDefault(s.packageName)
                    Provider(type, s.packageName, label)
                }
                .distinctBy { it.type }
        }.getOrDefault(emptyList())
    }

    /** Android's account picker limited to [type]; launch with StartActivityForResult. */
    fun chooseAccountIntent(type: String): Intent =
        AccountManager.newChooseAccountIntent(null, null, arrayOf(type), null, null, null, null)

    suspend fun tokenInteractive(activity: Activity, account: Account): String = withContext(Dispatchers.IO) {
        val bundle = wrap { am.getAuthToken(account, TOKEN_TYPE, null, activity, null, null).result }
        val t = bundle.getString(AccountManager.KEY_AUTHTOKEN) ?: throw AuthException("microG didn't hand over access to Drive")
        remember(account.name, t); t
    }

    suspend fun token(account: Account): String {
        tokens[account.name]?.takeIf { System.currentTimeMillis() < it.second }?.let { return it.first }
        return withContext(Dispatchers.IO) {
            val bundle = wrap { am.getAuthToken(account, TOKEN_TYPE, null, false, null, null).result }
            if (bundle.containsKey(AccountManager.KEY_INTENT)) throw SignInRequired(account.name)
            val t = bundle.getString(AccountManager.KEY_AUTHTOKEN) ?: throw SignInRequired(account.name)
            remember(account.name, t); t
        }
    }

    fun invalidate(account: Account, token: String) {
        tokens[account.name]?.let { if (it.first == token) tokens.remove(account.name, it) }
        am.invalidateAuthToken(account.type, token)
    }

    fun forget(account: Account) { tokens.remove(account.name)?.let { am.invalidateAuthToken(account.type, it.first) } }

    private fun remember(name: String, t: String) { tokens[name] = t to System.currentTimeMillis() + 45 * 60_000L }

    private inline fun <T> wrap(block: () -> T): T = try {
        block()
    } catch (e: OperationCanceledException) {
        throw AuthException("Sign-in cancelled", e)
    } catch (e: AuthenticatorException) {
        throw AuthException(explain(e.message), e)
    } catch (e: IOException) {
        throw AuthException("No connection to Google", e)
    } catch (e: SecurityException) {
        throw AuthException("microG won't share this account with Pantry", e)
    }

    private fun explain(error: String?): String = when {
        error == null -> "microG couldn't sign in"
        error.contains("UNREGISTERED_ON_API_CONSOLE") || error.contains("INVALID_CLIENT") ->
            "Google doesn't know this app yet. Its OAuth client (Android, package ${app.packageName}, this build's signing key) " +
                "has to be set up in a Google Cloud project with the Drive API enabled."
        error.contains("BadAuthentication") || error.contains("NeedsBrowser") ->
            "microG's sign-in for this account has expired. Open microG and sign in again."
        else -> "microG couldn't sign in ($error)"
    }

    private fun accountType(pm: PackageManager, pkg: String, xml: XmlResourceParser): String? {
        while (xml.next() != XmlResourceParser.END_DOCUMENT) {
            if (xml.eventType != XmlResourceParser.START_TAG || xml.name != "account-authenticator") continue
            val res = xml.getAttributeResourceValue(ANDROID_NS, "accountType", 0)
            return if (res != 0) pm.getResourcesForApplication(pkg).getString(res) else xml.getAttributeValue(ANDROID_NS, "accountType")
        }
        return null
    }

    companion object {
        private const val LOGIN_SERVICE = ".gms.auth.loginservice.GoogleLoginService"
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val TOKEN_TYPE = "oauth2:$DRIVE_APPDATA_SCOPE"
    }
}

/** Owns both routes and the persisted account choice. */
class AuthManager(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("pantry_auth", Context.MODE_PRIVATE)
    val play = PlayAuth(app)
    val microg = MicrogAuth(app)

    private val _account = MutableStateFlow(load())
    val account: StateFlow<SignedInAccount?> = _account.asStateFlow()

    private fun load(): SignedInAccount? {
        val email = prefs.getString("email", null) ?: return null
        val route = runCatching { AuthRoute.valueOf(prefs.getString("route", "PLAY")!!) }.getOrDefault(AuthRoute.PLAY)
        return SignedInAccount(email, route, prefs.getString("microgType", null), prefs.getString("microgName", null))
    }

    fun setAccount(a: SignedInAccount) {
        prefs.edit().putString("email", a.email).putString("route", a.route.name)
            .putString("microgType", a.microgType).putString("microgName", a.microgName).apply()
        _account.value = a
    }

    /** Token source for the current account, or null when signed out. */
    fun tokenSource(): TokenSource? {
        val a = _account.value ?: return null
        return when (a.route) {
            AuthRoute.PLAY -> object : TokenSource {
                override suspend fun token() = play.token(a.email)
                override suspend fun invalidate(token: String) = play.invalidate(a.email, token)
            }
            AuthRoute.MICROG -> {
                val acct = Account(a.microgName ?: a.email, a.microgType ?: "")
                object : TokenSource {
                    override suspend fun token() = microg.token(acct)
                    override suspend fun invalidate(token: String) = microg.invalidate(acct, token)
                }
            }
        }
    }

    /** Finishes a Play services sign-in: learn the email and remember the account. */
    suspend fun completePlay(result: AuthorizationResult): SignedInAccount {
        val token = result.accessToken ?: throw AuthException("Google didn't hand over access")
        if (result.grantedScopes.none { it == DRIVE_APPDATA_SCOPE }) {
            throw AuthException("Drive access wasn't allowed. Sign in again and allow Pantry's app data in Drive.")
        }
        val email = emailFor(token) ?: runCatching { result.toGoogleSignInAccount()?.email }.getOrNull()
            ?: throw AuthException("Couldn't read which Google account this is")
        play.remember(email, token)
        return SignedInAccount(email, AuthRoute.PLAY).also(::setAccount)
    }

    suspend fun completeMicrog(accountName: String, type: String, token: String): SignedInAccount {
        val email = emailFor(token) ?: accountName
        return SignedInAccount(email, AuthRoute.MICROG, type, accountName).also(::setAccount)
    }

    private suspend fun emailFor(token: String): String? =
        DriveClient(object : TokenSource {
            override suspend fun token() = token
            override suspend fun invalidate(token: String) = throw DriveHttpException(401, "token rejected")
        }).accountEmail()

    suspend fun signOut() {
        val a = _account.value ?: return
        prefs.edit().clear().apply()
        _account.value = null
        when (a.route) {
            AuthRoute.PLAY -> play.revoke(a.email)
            AuthRoute.MICROG -> microg.forget(Account(a.microgName ?: a.email, a.microgType ?: ""))
        }
    }
}
