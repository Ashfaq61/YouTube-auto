package com.example.data.network

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.local.LogEntity
import com.example.data.secure.ApiKeyEntry
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiGenerationResult(
    val text: String,
    val providerId: String,
    val providerLabel: String,
    val modelUsed: String
)

class CouncilService(private val context: Context) {
    private val securePrefs = SecurePrefs(context)
    private val dao = AppDatabase.getDatabase(context).appDao()
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun consultCouncil(topic: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val cleanTopic = topic.trim()
        if (cleanTopic.isEmpty()) {
            return@withContext Pair(
                "موضوع خالی ہے",
                "براہِ کرم AI کونسل سے مشورہ لینے کے لیے کوئی موضوع درج کریں۔"
            )
        }

        val systemPrompt = """
            You are the AI Council for Toon Pilot (Urdu 2D-Cartoon YouTube Channel Manager).
            Respond clearly in Urdu (with helpful English technical terms where natural).
            Structure your response cleanly in two parts:
            VERDICT: One decisive 2-sentence strategic recommendation.
            DETAILS: Short bullet points from [Niche Scout], [Growth Hacker], [Monetization Specialist], and [Retention Specialist].
        """.trimIndent()

        val prompt = "Strategic question / topic:\n\"$cleanTopic\""

        val result = generateText(prompt = prompt, systemPrompt = systemPrompt)
        if (result.isSuccess) {
            val gen = result.getOrThrow()
            val raw = gen.text.trim()
            val verdictLine = raw.lines()
                .firstOrNull { it.trim().startsWith("VERDICT", ignoreCase = true) }
                ?.substringAfter(":", "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: raw.lines().firstOrNull { it.isNotBlank() }?.take(180)
                ?: "کونسل کا فیصلہ موصول ہوا"
            Pair(
                "Judge Verdict (${gen.providerLabel}): $verdictLine",
                raw
            )
        } else {
            val err = securePrefs.redactSecrets(
                result.exceptionOrNull()?.localizedMessage ?: "AI پرووائیڈر دستیاب نہیں"
            )
            Pair(
                "Not connected: کونسل API دستیاب نہیں",
                "کوئی مصنوعی یا فرضی جواب نہیں دیا گیا۔ وجہ: $err\n\nSettings & Keys اسکرین میں فعال AI Key (Gemini, Groq, OpenRouter, DeepSeek, Mistral یا Custom) شامل کریں۔"
            )
        }
    }

    suspend fun generateText(
        prompt: String,
        systemPrompt: String = "You are Toon Pilot's Urdu 2D-cartoon script and channel assistant."
    ): Result<AiGenerationResult> = withContext(Dispatchers.IO) {
        val providerOrder = securePrefs.getProviderOrder()
        val errors = mutableListOf<String>()

        for (providerId in providerOrder) {
            val usableKeys = securePrefs.getKeysForProvider(providerId).filter { it.isUsable() }
            if (usableKeys.isEmpty()) continue

            // Try up to usableKeys.size rotated keys for this provider
            val triedIds = mutableSetOf<String>()
            for (attempt in usableKeys.indices) {
                val entry = securePrefs.getNextActiveKey(providerId) ?: break
                if (!triedIds.add(entry.id)) {
                    // Fallback to any untried key in usableKeys
                    val alt = usableKeys.firstOrNull { it.id !in triedIds } ?: break
                    triedIds.add(alt.id)
                    val attemptRes = callProvider(alt, systemPrompt, prompt)
                    if (attemptRes.isSuccess) return@withContext attemptRes
                    errors.add("${alt.provider}/${alt.label}: ${attemptRes.exceptionOrNull()?.localizedMessage}")
                } else {
                    val attemptRes = callProvider(entry, systemPrompt, prompt)
                    if (attemptRes.isSuccess) return@withContext attemptRes
                    errors.add("${entry.provider}/${entry.label}: ${attemptRes.exceptionOrNull()?.localizedMessage}")
                }
            }
        }

        val summary = if (errors.isEmpty()) {
            "کوئی فعال AI کلید (Gemini/OpenRouter/Groq/DeepSeek/Mistral/Custom) موجود نہیں۔"
        } else {
            securePrefs.redactSecrets(errors.joinToString(" | ").take(450))
        }
        try {
            dao.insertLog(LogEntity(channelId = securePrefs.activeChannelId, level = "WARN", message = "AI call failed: $summary"))
        } catch (_: Exception) {}
        Result.failure(IllegalStateException(summary))
    }

    private fun callProvider(
        entry: ApiKeyEntry,
        systemPrompt: String,
        prompt: String
    ): Result<AiGenerationResult> {
        return try {
            val (request, modelUsed) = buildRequestForProvider(entry, systemPrompt, prompt)
            client.newCall(request).execute().use { resp ->
                val code = resp.code
                val rawBody = resp.body?.string().orEmpty()
                if (code in 200..299) {
                    val extracted = extractResponseText(entry.provider, rawBody)
                    if (extracted.isNotBlank()) {
                        securePrefs.reportKeyResult(entry.provider, entry.id, ApiKeyEntry.STATUS_OK, "HTTP $code")
                        val providerDisplay = ApiProvider.fromId(entry.provider)?.displayName ?: entry.provider
                        return Result.success(
                            AiGenerationResult(
                                text = extracted,
                                providerId = entry.provider,
                                providerLabel = "$providerDisplay (${entry.label})",
                                modelUsed = modelUsed
                            )
                        )
                    } else {
                        return Result.failure(IllegalStateException("Empty response body from ${entry.provider}"))
                    }
                } else {
                    val redactedSnippet = securePrefs.redactSecrets(rawBody.take(220))
                    val nextStatus = when {
                        code == 429 || code == 402 || (code == 403 && rawBody.contains("quota", ignoreCase = true)) ->
                            if (entry.provider == ApiProvider.GEMINI.id) ApiKeyEntry.STATUS_COOLDOWN else ApiKeyEntry.STATUS_QUOTA
                        code == 401 || code == 403 || code == 400 -> ApiKeyEntry.STATUS_INVALID
                        else -> ApiKeyEntry.STATUS_COOLDOWN
                    }
                    securePrefs.reportKeyResult(entry.provider, entry.id, nextStatus, "HTTP $code: $redactedSnippet")
                    Result.failure(IllegalStateException("HTTP $code: $redactedSnippet"))
                }
            }
        } catch (e: Exception) {
            val safeMsg = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            Result.failure(IllegalStateException(safeMsg))
        }
    }

    private fun buildRequestForProvider(
        entry: ApiKeyEntry,
        systemPrompt: String,
        prompt: String
    ): Pair<Request, String> {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        if (entry.provider == ApiProvider.GEMINI.id) {
            val model = entry.modelName.ifBlank { "gemini-2.0-flash" }
            val payload = JSONObject().apply {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                })
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                }))
            }.toString()
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${entry.key.trim()}"
            return Request.Builder().url(url).post(payload.toRequestBody(jsonMedia)).build() to model
        }

        val (endpointUrl, defaultModel) = when (entry.provider) {
            ApiProvider.OPENROUTER.id -> "https://openrouter.ai/api/v1/chat/completions" to "openai/gpt-4o-mini"
            ApiProvider.GROQ.id -> "https://api.groq.com/openai/v1/chat/completions" to "llama-3.3-70b-versatile"
            ApiProvider.DEEPSEEK.id -> "https://api.deepseek.com/chat/completions" to "deepseek-chat"
            ApiProvider.MISTRAL.id -> "https://api.mistral.ai/v1/chat/completions" to "mistral-small-latest"
            ApiProvider.CUSTOM.id -> {
                val base = entry.baseUrl.trim().trimEnd('/')
                require(base.startsWith("http://") || base.startsWith("https://")) {
                    "Invalid custom Base URL"
                }
                "$base/chat/completions" to entry.modelName.ifBlank { "gpt-4o-mini" }
            }
            else -> throw IllegalArgumentException("Unsupported AI provider: ${entry.provider}")
        }

        val model = entry.modelName.ifBlank { defaultModel }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .toString()

        val req = Request.Builder()
            .url(endpointUrl)
            .addHeader("Authorization", "Bearer ${entry.key.trim()}")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return req to model
    }

    private fun extractResponseText(providerId: String, rawBody: String): String {
        return try {
            val root = JSONObject(rawBody)
            if (providerId == ApiProvider.GEMINI.id) {
                val candidates = root.optJSONArray("candidates") ?: return ""
                val first = candidates.optJSONObject(0) ?: return ""
                val content = first.optJSONObject("content") ?: return ""
                val parts = content.optJSONArray("parts") ?: return ""
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotBlank()) sb.append(t)
                }
                sb.toString().trim()
            } else {
                val choices = root.optJSONArray("choices") ?: return ""
                val first = choices.optJSONObject(0) ?: return ""
                val message = first.optJSONObject("message")
                message?.optString("content", "")?.trim()
                    ?: first.optString("text", "").trim()
            }
        } catch (_: Exception) {
            ""
        }
    }
}
