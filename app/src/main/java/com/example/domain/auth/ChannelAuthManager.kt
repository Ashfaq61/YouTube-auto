package com.example.domain.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.IntentSenderRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import com.example.data.local.AppDao
import com.example.data.local.ChannelEntity
import com.example.data.secure.SecurePrefs
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class TokenHealthState(val labelUrdu: String) {
    ACTIVE("فعال (Active)"),
    NEEDS_RELOGIN("دوبارہ لاگ اِن درکار ہے (Re-login Required)"),
    EXPIRED("میعاد ختم (Expired)"),
    UNCONFIGURED("لاگ اِن نہیں ہوا (Not Connected)")
}

data class ChannelAuthInfo(
    val channelId: Long,
    val channelName: String,
    val accountEmail: String,
    val state: TokenHealthState,
    val scopes: List<String>,
    val expiryMillis: Long,
    val detailUrdu: String
)

sealed class ChannelAuthResult {
    data class Success(val channelId: Long, val email: String, val messageUrdu: String) : ChannelAuthResult()
    data class ResolutionRequired(val channelId: Long, val intentSenderRequest: IntentSenderRequest) : ChannelAuthResult()
    data class Failure(val channelId: Long, val errorUrdu: String) : ChannelAuthResult()
}

class ChannelAuthManager(
    private val context: Context,
    private val dao: AppDao,
    private val securePrefs: SecurePrefs = SecurePrefs(context)
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val TAG = "ChannelAuthManager"
        const val SCOPE_YOUTUBE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
        const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"
        val REQUIRED_SCOPE_STRINGS = listOf(
            SCOPE_YOUTUBE_UPLOAD,
            SCOPE_YOUTUBE_READONLY
        )
        val REQUIRED_SCOPES by lazy {
            REQUIRED_SCOPE_STRINGS.map { Scope(it) }
        }
    }

    /**
     * Checks per-channel token health without logging secrets.
     */
    fun getChannelAuthInfo(channel: ChannelEntity): ChannelAuthInfo {
        val email = securePrefs.getChannelOAuthEmail(channel.id)
        val token = securePrefs.getChannelOAuthToken(channel.id)
        val expiry = securePrefs.getChannelOAuthExpiry(channel.id)
        val scopesRaw = securePrefs.getChannelOAuthScopes(channel.id)
        val scopes = scopesRaw.split(" ").filter { it.isNotBlank() }
        val needsRelogin = securePrefs.isChannelReLoginRequired(channel.id)
        val now = System.currentTimeMillis()

        val state = when {
            token.isBlank() && channel.accessToken.isBlank() -> TokenHealthState.UNCONFIGURED
            needsRelogin -> TokenHealthState.NEEDS_RELOGIN
            expiry in 1..now -> TokenHealthState.EXPIRED
            else -> TokenHealthState.ACTIVE
        }

        val detail = when (state) {
            TokenHealthState.ACTIVE -> "OAuth ٹوکن محفوظ اور فعال ہے۔"
            TokenHealthState.NEEDS_RELOGIN -> "سیشن کی توثیق ختم ہو گئی ہے — براہِ کرم Re-login دبائیں۔"
            TokenHealthState.EXPIRED -> "ٹوکن کی میعاد ختم ہے — اگلی کال پر خودکار ریفریش یا Re-login ہوگا۔"
            TokenHealthState.UNCONFIGURED -> "اس چینل کے لیے Google اکاؤنٹ لاگ اِن نہیں ہے۔ 'Sign in with Google' دبائیں۔"
        }

        return ChannelAuthInfo(
            channelId = channel.id,
            channelName = channel.name,
            accountEmail = email,
            state = state,
            scopes = scopes,
            expiryMillis = expiry,
            detailUrdu = detail
        )
    }

    /**
     * One-tap Sign in with Google inside the app via Credential Manager + AuthorizationClient.
     * Never requires copying/pasting tokens in the UI.
     */
    suspend fun startSignInFlow(activity: Activity, channelId: Long): ChannelAuthResult = withContext(Dispatchers.IO) {
        val webClientId = securePrefs.googleWebClientId.trim()
        val authClient = Identity.getAuthorizationClient(activity)

        // 1. Try AuthorizationClient directly with required scopes
        try {
            val authRequestBuilder = AuthorizationRequest.builder()
                .setRequestedScopes(REQUIRED_SCOPES)

            val existingEmail = securePrefs.getChannelOAuthEmail(channelId)
            if (existingEmail.isNotBlank()) {
                authRequestBuilder.setAccount(android.accounts.Account(existingEmail, "com.google"))
            }

            val authResult = authClient.authorize(authRequestBuilder.build()).await()
            return@withContext handleAuthorizationResult(authResult, channelId, existingEmail)
        } catch (e: Exception) {
            Log.d(TAG, "Direct authorize needs resolution or fallback to CredentialManager: ${e.message}")
        }

        // 2. If Credential Manager is available and web client ID is configured, pick the Google Account
        if (webClientId.isNotBlank() && SecurePrefs.validateWebClientId(webClientId) == null) {
            try {
                val credentialManager = CredentialManager.create(activity)
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(false)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential
                if (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                    val email = googleId.id
                    val displayName = googleId.displayName.orEmpty()
                    securePrefs.setChannelOAuthAccount(channelId, email, displayName)

                    // Request OAuth scopes for this account
                    val authRequest = AuthorizationRequest.builder()
                        .setRequestedScopes(REQUIRED_SCOPES)
                        .setAccount(android.accounts.Account(email, "com.google"))
                        .build()

                    val authResult = authClient.authorize(authRequest).await()
                    return@withContext handleAuthorizationResult(authResult, channelId, email)
                }
            } catch (e: GetCredentialException) {
                val safeErr = securePrefs.redactSecrets(e.errorMessage?.toString() ?: e.localizedMessage ?: "Canceled")
                return@withContext ChannelAuthResult.Failure(channelId, "Google Sign-In منسوخ یا ناکام: $safeErr")
            } catch (e: Exception) {
                Log.d(TAG, "CredentialManager step error: ${e.message}")
            }
        }

        // 3. Fallback to generic authorization request with resolution IntentSender
        return@withContext try {
            val genericReq = AuthorizationRequest.builder()
                .setRequestedScopes(REQUIRED_SCOPES)
                .build()
            val res = authClient.authorize(genericReq).await()
            handleAuthorizationResult(res, channelId, "")
        } catch (e: Exception) {
            val safeErr = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            ChannelAuthResult.Failure(channelId, "Authorization ناکام: $safeErr")
        }
    }

    private fun handleAuthorizationResult(
        authResult: AuthorizationResult,
        channelId: Long,
        email: String
    ): ChannelAuthResult {
        if (authResult.hasResolution()) {
            val pendingIntent = authResult.pendingIntent
            if (pendingIntent != null) {
                val senderRequest = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                return ChannelAuthResult.ResolutionRequired(channelId, senderRequest)
            }
        }

        val accessToken = authResult.accessToken
        if (!accessToken.isNullOrBlank()) {
            val grantedScopes = authResult.grantedScopes.joinToString(" ")
            val expiry = System.currentTimeMillis() + 3500_000L // ~1 hour
            securePrefs.setChannelOAuthToken(channelId, accessToken, expiry, grantedScopes)
            if (email.isNotBlank()) {
                securePrefs.setChannelOAuthAccount(channelId, email)
            }
            return ChannelAuthResult.Success(
                channelId = channelId,
                email = email,
                messageUrdu = "کامیابی! Google Sign-in مکمل اور OAuth ٹوکن فعال ہو گیا۔"
            )
        }

        val serverAuthCode = authResult.serverAuthCode
        if (!serverAuthCode.isNullOrBlank()) {
            // Store code or exchange if backend/client ID available
            securePrefs.setChannelRefreshToken(channelId, serverAuthCode)
            return ChannelAuthResult.Success(
                channelId = channelId,
                email = email,
                messageUrdu = "کامیابی! Google Authorization حاصل ہو گئی۔"
            )
        }

        return ChannelAuthResult.Failure(channelId, "Google نے ٹوکن موصول نہیں کرایا — براہِ کرم دوبارہ کوشش کریں۔")
    }

    /**
     * Processes intent returned from ActivityResult resolution.
     */
    suspend fun handleResolutionResult(
        data: Intent?,
        channelId: Long
    ): ChannelAuthResult = withContext(Dispatchers.IO) {
        if (data == null) {
            return@withContext ChannelAuthResult.Failure(channelId, "لاگ اِن منسوخ کر دیا گیا۔")
        }
        try {
            val authClient = Identity.getAuthorizationClient(context)
            val authResult = authClient.getAuthorizationResultFromIntent(data)
            val email = securePrefs.getChannelOAuthEmail(channelId)
            return@withContext handleAuthorizationResult(authResult, channelId, email)
        } catch (e: Exception) {
            val safeErr = securePrefs.redactSecrets(e.localizedMessage ?: "Resolution failed")
            return@withContext ChannelAuthResult.Failure(channelId, "اجازت کی تصدیق ناکام: $safeErr")
        }
    }

    /**
     * Obtains a valid, unexpired OAuth access token for the channel.
     * Performs silent refresh if near expiry.
     * If refresh fails, sets re-login flag and returns Failure with Urdu prompt.
     */
    suspend fun getValidAccessToken(channelId: Long): Result<String> = withContext(Dispatchers.IO) {
        val token = securePrefs.getChannelOAuthToken(channelId)
        val expiry = securePrefs.getChannelOAuthExpiry(channelId)
        val now = System.currentTimeMillis()

        // If token has at least 5 minutes remaining and re-login is not forced, return it
        if (token.isNotBlank() && !securePrefs.isChannelReLoginRequired(channelId) && (expiry == 0L || expiry - now > 300_000L)) {
            return@withContext Result.success(token)
        }

        // Attempt silent refresh
        val refreshRes = silentRefreshChannelToken(channelId)
        if (refreshRes.isSuccess) {
            return@withContext refreshRes
        }

        // If silent refresh failed and old token is still somewhat valid (within expiry), fallback with warning
        if (token.isNotBlank() && expiry > now) {
            return@withContext Result.success(token)
        }

        securePrefs.setChannelReLoginRequired(channelId, true)
        val err = refreshRes.exceptionOrNull()?.localizedMessage ?: "Token expired"
        Result.failure(IllegalStateException("چینل کے لیے لاگ اِن ٹوکن کی میعاد ختم ہے ($err) — براہِ کرم 'Re-login' دبائیں۔"))
    }

    /**
     * Silent refresh for a channel token.
     */
    suspend fun silentRefreshChannelToken(channelId: Long): Result<String> = withContext(Dispatchers.IO) {
        val refreshToken = securePrefs.getChannelRefreshToken(channelId)
        val email = securePrefs.getChannelOAuthEmail(channelId)
        val webClientId = securePrefs.googleWebClientId.trim()

        // 1. If refresh token and web client ID exist, attempt standard OAuth2 token refresh
        if (refreshToken.isNotBlank() && webClientId.isNotBlank()) {
            try {
                val formBody = FormBody.Builder()
                    .add("client_id", webClientId)
                    .add("refresh_token", refreshToken)
                    .add("grant_type", "refresh_token")
                    .build()

                val req = Request.Builder()
                    .url("https://oauth2.googleapis.com/token")
                    .post(formBody)
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val obj = JSONObject(raw)
                        val newAccess = obj.optString("access_token", "")
                        val expiresIn = obj.optLong("expires_in", 3600L)
                        val scopes = obj.optString("scope", "")
                        if (newAccess.isNotBlank()) {
                            val exp = System.currentTimeMillis() + (expiresIn * 1000L) - 60_000L
                            securePrefs.setChannelOAuthToken(channelId, newAccess, exp, scopes)
                            securePrefs.setChannelReLoginRequired(channelId, false)
                            return@withContext Result.success(newAccess)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Refresh token exchange failed: ${e.message}")
            }
        }

        // 2. Try AuthorizationClient silent authorization with the account
        if (email.isNotBlank()) {
            try {
                val authClient = Identity.getAuthorizationClient(context)
                val authReq = AuthorizationRequest.builder()
                    .setRequestedScopes(REQUIRED_SCOPES)
                    .setAccount(android.accounts.Account(email, "com.google"))
                    .build()
                val res = authClient.authorize(authReq).await()
                val token = res.accessToken
                if (!token.isNullOrBlank()) {
                    val exp = System.currentTimeMillis() + 3500_000L
                    val scopes = res.grantedScopes.joinToString(" ")
                    securePrefs.setChannelOAuthToken(channelId, token, exp, scopes)
                    securePrefs.setChannelReLoginRequired(channelId, false)
                    return@withContext Result.success(token)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Silent authorization client error: ${e.message}")
            }
        }

        Result.failure(IllegalStateException("سائلنٹ ریفریش ممکن نہیں — براہِ کرم Re-login کریں"))
    }
}
