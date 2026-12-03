package com.example.data.secure

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class KeyTestResult(
    val keyId: String,
    val provider: String,
    val label: String,
    val maskedKey: String,
    val status: String,
    val detail: String
)

data class SignInTestResult(
    val success: Boolean,
    val message: String
)

object KeyHealthTester {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun testKey(entry: ApiKeyEntry): KeyTestResult = withContext(Dispatchers.IO) {
        val masked = SecurePrefs.maskKey(entry.key)
        val cleanKey = entry.key.trim()
        if (cleanKey.isEmpty()) {
            return@withContext KeyTestResult(
                entry.id, entry.provider, entry.label, masked,
                ApiKeyEntry.STATUS_INVALID, "Key missing"
            )
        }

        try {
            val request = when (entry.provider) {
                ApiProvider.GEMINI.id -> {
                    Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models?key=$cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.OPENROUTER.id -> {
                    Request.Builder()
                        .url("https://openrouter.ai/api/v1/auth/key")
                        .addHeader("Authorization", "Bearer $cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.GROQ.id -> {
                    Request.Builder()
                        .url("https://api.groq.com/openai/v1/models")
                        .addHeader("Authorization", "Bearer $cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.DEEPSEEK.id -> {
                    Request.Builder()
                        .url("https://api.deepseek.com/models")
                        .addHeader("Authorization", "Bearer $cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.MISTRAL.id -> {
                    Request.Builder()
                        .url("https://api.mistral.ai/v1/models")
                        .addHeader("Authorization", "Bearer $cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.YOUTUBE.id -> {
                    Request.Builder()
                        .url("https://www.googleapis.com/youtube/v3/videos?part=id&id=dQw4w9WgXcQ&key=$cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.CUSTOM.id -> {
                    val base = entry.baseUrl.trim().trimEnd('/')
                    if (base.isEmpty() || (!base.startsWith("http://") && !base.startsWith("https://"))) {
                        return@withContext KeyTestResult(
                            entry.id, entry.provider, entry.label, masked,
                            ApiKeyEntry.STATUS_INVALID, "Invalid Base URL"
                        )
                    }
                    Request.Builder()
                        .url("$base/models")
                        .addHeader("Authorization", "Bearer $cleanKey")
                        .get()
                        .build()
                }
                else -> {
                    return@withContext KeyTestResult(
                        entry.id, entry.provider, entry.label, masked,
                        ApiKeyEntry.STATUS_INVALID, "Unknown provider"
                    )
                }
            }

            client.newCall(request).execute().use { response ->
                val code = response.code
                val bodySnippet = try { response.body?.string()?.take(200).orEmpty() } catch (_: Exception) { "" }
                val (status, detail) = when {
                    code in 200..299 -> ApiKeyEntry.STATUS_OK to "HTTP $code (OK)"
                    code == 429 || (code == 403 && bodySnippet.contains("quota", ignoreCase = true)) || code == 402 -> {
                        val nextStatus = if (entry.provider == ApiProvider.GEMINI.id) {
                            ApiKeyEntry.STATUS_COOLDOWN
                        } else {
                            ApiKeyEntry.STATUS_QUOTA
                        }
                        nextStatus to "HTTP $code (Quota/Rate Limit)"
                    }
                    code == 400 || code == 401 || code == 403 -> {
                        ApiKeyEntry.STATUS_INVALID to "HTTP $code (Invalid/Unauthorized)"
                    }
                    else -> {
                        ApiKeyEntry.STATUS_INVALID to "HTTP $code"
                    }
                }
                KeyTestResult(entry.id, entry.provider, entry.label, masked, status, detail)
            }
        } catch (e: Exception) {
            KeyTestResult(
                entry.id,
                entry.provider,
                entry.label,
                masked,
                ApiKeyEntry.STATUS_INVALID,
                "Network Error: ${e.javaClass.simpleName}"
            )
        }
    }

    suspend fun testGoogleSignIn(context: Context, webClientId: String): SignInTestResult {
        val validation = SecurePrefs.validateWebClientId(webClientId)
        if (validation != null) {
            return SignInTestResult(false, "Validation Error: $validation")
        }

        return try {
            val credentialManager = CredentialManager.create(context)
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId.trim())
                .setAutoSelectEnabled(false)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val result = credentialManager.getCredential(
                request = request,
                context = context
            )
            val credential = result.credential
            if (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                SignInTestResult(true, "PASS: Signed in as ${googleId.displayName ?: googleId.id}")
            } else {
                SignInTestResult(true, "PASS: Credential received (${credential.type})")
            }
        } catch (e: GetCredentialException) {
            SignInTestResult(false, "FAIL (${e.type}): ${e.errorMessage ?: e.localizedMessage ?: "Sign-in cancelled or misconfigured"}")
        } catch (e: Exception) {
            SignInTestResult(false, "FAIL (${e.javaClass.simpleName}): ${e.localizedMessage ?: "Unknown error"}")
        }
    }
}
