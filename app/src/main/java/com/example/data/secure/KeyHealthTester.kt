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
    val detail: String,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val quotaHint: String = ""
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
                ApiKeyEntry.STATUS_INVALID, "Key missing",
                httpCode = 0, latencyMs = 0L, quotaHint = "Add key in Settings"
            )
        }

        val startMs = System.currentTimeMillis()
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
                ApiProvider.HUGGINGFACE.id -> {
                    Request.Builder()
                        .url("https://huggingface.co/api/whoami-v2")
                        .addHeader("Authorization", "Bearer $cleanKey")
                        .get()
                        .build()
                }
                ApiProvider.CUSTOM.id -> {
                    val base = entry.baseUrl.trim().trimEnd('/')
                    if (base.isEmpty() || (!base.startsWith("http://") && !base.startsWith("https://"))) {
                        return@withContext KeyTestResult(
                            entry.id, entry.provider, entry.label, masked,
                            ApiKeyEntry.STATUS_INVALID, "Invalid Base URL",
                            httpCode = 0, latencyMs = 0L, quotaHint = "Use https://... URL"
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
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val code = response.code
                val bodySnippet = SecurePrefs.redactRegexSecrets(
                    try { response.body?.string()?.take(250).orEmpty() } catch (_: Exception) { "" }
                ).replace(cleanKey, masked)
                val remaining = response.header("x-ratelimit-remaining-requests")
                    ?: response.header("x-ratelimit-remaining")
                    ?: ""
                val quotaHint = when {
                    remaining.isNotBlank() -> "Remaining rate limit: $remaining"
                    code == 429 -> "Rate limit / 15-min cooldown triggered"
                    code == 403 && bodySnippet.contains("quota", ignoreCase = true) -> "Daily quota exceeded — switch/rotate key"
                    code in 200..299 && entry.provider == ApiProvider.YOUTUBE.id -> "Active (Read/Search 10,000u/day quota)"
                    code in 200..299 -> "Active (${latency}ms)"
                    else -> bodySnippet.take(120)
                }

                val (status, detail) = when {
                    code in 200..299 -> ApiKeyEntry.STATUS_OK to "HTTP $code (${latency}ms)"
                    code == 429 || (code == 403 && bodySnippet.contains("quota", ignoreCase = true)) || code == 402 -> {
                        val nextStatus = if (entry.provider == ApiProvider.GEMINI.id) {
                            ApiKeyEntry.STATUS_COOLDOWN
                        } else {
                            ApiKeyEntry.STATUS_QUOTA
                        }
                        nextStatus to "HTTP $code Quota/Rate Limit (${latency}ms)"
                    }
                    code == 400 || code == 401 || code == 403 -> {
                        ApiKeyEntry.STATUS_INVALID to "HTTP $code Unauthorized/Invalid (${latency}ms)"
                    }
                    else -> {
                        ApiKeyEntry.STATUS_INVALID to "HTTP $code (${latency}ms)"
                    }
                }
                KeyTestResult(
                    keyId = entry.id,
                    provider = entry.provider,
                    label = entry.label,
                    maskedKey = masked,
                    status = status,
                    detail = detail,
                    httpCode = code,
                    latencyMs = latency,
                    quotaHint = quotaHint
                )
            }
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            KeyTestResult(
                keyId = entry.id,
                provider = entry.provider,
                label = entry.label,
                maskedKey = masked,
                status = ApiKeyEntry.STATUS_INVALID,
                detail = "Network Error (${latency}ms): ${e.javaClass.simpleName}",
                httpCode = 0,
                latencyMs = latency,
                quotaHint = SecurePrefs.redactRegexSecrets(e.localizedMessage ?: "Connection failed")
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
