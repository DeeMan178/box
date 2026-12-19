package com.deeman.boxes.auth

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.deeman.boxes.BuildConfig
import com.deeman.boxes.data.prefs.AppPreferences
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.tasks.await

sealed interface SignInResult {
    data class Success(val email: String) : SignInResult
    data class Failed(val message: String) : SignInResult
    data object NotConfigured : SignInResult
}

sealed interface TokenResult {
    data class Token(val accessToken: String) : TokenResult
    data class ConsentRequired(val intentSender: IntentSender) : TokenResult
    data class Failed(val message: String) : TokenResult
    data object NotConfigured : TokenResult
}

/**
 * Google sign-in and authorization.
 *
 *  - Sign-in uses Credential Manager with a Google ID token (no passwords, no client secrets in the app).
 *  - Data access uses AuthorizationClient: it returns a short-lived OAuth access token for the
 *    `spreadsheets` scope only. The token is kept in memory; it is never written to disk or logs.
 *
 * Both flows need an Activity, therefore the synchronisation Worker never asks for a new token:
 * it uses the token the app obtained while it was in the foreground, and otherwise reports
 * "нужно войти" instead of faking a sync.
 */
class GoogleAuthClient(
    private val context: Context,
    private val prefs: AppPreferences,
) {
    private val credentialManager: CredentialManager = CredentialManager.create(context)

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedTokenExpiresAt: Long = 0L

    val isConfigured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    val webClientId: String get() = BuildConfig.GOOGLE_WEB_CLIENT_ID

    fun cachedAccessToken(): String? =
        cachedToken?.takeIf { System.currentTimeMillis() < cachedTokenExpiresAt }

    suspend fun signIn(activity: Activity): SignInResult {
        if (!isConfigured) return SignInResult.NotConfigured
        return try {
            val option = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val credential = response.credential
            if (credential is GoogleIdTokenCredential) {
                prefs.setAccountEmail(credential.id)
                SignInResult.Success(credential.id)
            } else {
                SignInResult.Failed("Не удалось получить Google-аккаунт")
            }
        } catch (error: Exception) {
            SignInResult.Failed(humanMessage(error))
        }
    }

    /**
     * Requests an access token. When Google needs the consent screen, [TokenResult.ConsentRequired]
     * is returned together with an IntentSender that the UI must launch; after a successful
     * result the call is repeated and normally returns a token.
     */
    suspend fun acquireAccessToken(activity: Activity): TokenResult {
        if (!isConfigured) return TokenResult.NotConfigured
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(SCOPES.map { Scope(it) })
                .build()
            val result = Identity.getAuthorizationClient(activity).authorize(request).await()
            val token: String? = result.accessToken
            val pendingIntent = result.pendingIntent
            if (!token.isNullOrBlank()) {
                remember(token)
                TokenResult.Token(token)
            } else if (pendingIntent != null) {
                TokenResult.ConsentRequired(pendingIntent.intentSender)
            } else {
                TokenResult.Failed("Google не выдал токен доступа. Проверьте настройки OAuth-клиента.")
            }
        } catch (error: Exception) {
            TokenResult.Failed(humanMessage(error))
        }
    }

    suspend fun signOut() {
        cachedToken = null
        cachedTokenExpiresAt = 0L
        runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
        prefs.setAccountEmail(null)
    }

    private fun remember(token: String) {
        cachedToken = token
        // Google access tokens live ~60 minutes; refresh a bit earlier to avoid edge cases.
        cachedTokenExpiresAt = System.currentTimeMillis() + TOKEN_LIFETIME_MS
    }

    private fun humanMessage(error: Throwable): String = when (error) {
        is GetCredentialCancellationException -> "Вход отменён"
        is NoCredentialException ->
            "На устройстве не найден Google-аккаунт. Добавьте аккаунт в настройках Android " +
                "и убедитесь, что в Google Cloud создан Android OAuth-клиент с вашим SHA-1."
        else -> error.message ?: "Неизвестная ошибка авторизации Google"
    }

    companion object {
        /** Only what the app really needs: read/write of spreadsheets the user opens. */
        val SCOPES = listOf("https://www.googleapis.com/auth/spreadsheets")

        private const val TOKEN_LIFETIME_MS = 50 * 60 * 1000L
    }
}
