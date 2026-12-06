package com.example.data.secure

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ApiProvider(
    val id: String,
    val displayName: String,
    val isAiProvider: Boolean = true
) {
    GEMINI("gemini", "Gemini"),
    OPENROUTER("openrouter", "OpenRouter"),
    GROQ("groq", "Groq"),
    DEEPSEEK("deepseek", "DeepSeek"),
    MISTRAL("mistral", "Mistral"),
    YOUTUBE("youtube", "YouTube Data API", isAiProvider = false),
    HUGGINGFACE("huggingface", "Hugging Face", isAiProvider = false),
    CUSTOM("custom", "Custom OpenAI-Compatible");

    companion object {
        fun fromId(id: String): ApiProvider? = entries.find { it.id == id }
    }
}

data class ApiKeyEntry(
    val id: String = UUID.randomUUID().toString(),
    val provider: String,
    val label: String,
    val key: String,
    val enabled: Boolean = true,
    val status: String = STATUS_UNTESTED,
    val cooldownUntilMillis: Long = 0L,
    val baseUrl: String = "",
    val modelName: String = "",
    val lastCheckedAt: Long = 0L,
    val lastError: String = ""
) {
    fun isInCooldown(now: Long = System.currentTimeMillis()): Boolean {
        return status == STATUS_COOLDOWN && cooldownUntilMillis > now
    }

    fun remainingCooldownMinutes(now: Long = System.currentTimeMillis()): Long {
        val diff = cooldownUntilMillis - now
        return if (diff > 0L) ((diff + 59_999L) / 60_000L) else 0L
    }

    fun isUsable(now: Long = System.currentTimeMillis()): Boolean {
        return enabled && key.isNotBlank() && status != STATUS_INVALID && !isInCooldown(now)
    }

    companion object {
        const val STATUS_UNTESTED = "Untested"
        const val STATUS_OK = "OK"
        const val STATUS_COOLDOWN = "Cooldown"
        const val STATUS_INVALID = "Invalid"
        const val STATUS_QUOTA = "Quota"
    }
}

data class WebsiteCredentialEntry(
    val domain: String,
    val username: String,
    val secretValue: String,
    val cookieSummary: String = "",
    val userAuthorizedAutoUse: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

interface WebOperatorConfigStore {
    val globalKillSwitch: Boolean
    val freeAiSpendingLimitUsd: Double
    val webOperatorAutonomyLevel: String
    fun getWebsiteCredential(domain: String): WebsiteCredentialEntry?
    fun saveWebsiteCredential(entry: WebsiteCredentialEntry)
}

class SecurePrefs(context: Context) : WebOperatorConfigStore {
    var isEncrypted: Boolean = false
        private set
    var initError: String? = null
        private set

    private val sharedPreferences: SharedPreferences = createPrefsSafely(context.applicationContext)

    init {
        migrateLegacyKeysIfNeeded()
    }

    private fun createPrefsSafely(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val encrypted = EncryptedSharedPreferences.create(
                context,
                "yt_autopilot_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            isEncrypted = true
            encrypted
        } catch (e: Exception) {
            Log.e(TAG, "EncryptedSharedPreferences init failed, falling back to standard SharedPreferences", e)
            isEncrypted = false
            initError = e.localizedMessage ?: "Keystore unavailable"
            context.getSharedPreferences("toon_pilot_fallback_prefs", Context.MODE_PRIVATE)
        }
    }

    private fun migrateLegacyKeysIfNeeded() {
        try {
            if (sharedPreferences.getBoolean(KEY_MIGRATED_MULTI_V1, false)) return

            ApiProvider.entries.forEach { provider ->
                val legacyKey = sharedPreferences.getString("api_key_${provider.id}", null)?.trim().orEmpty()
                if (legacyKey.isNotEmpty()) {
                    val existing = getKeysForProvider(provider.id)
                    if (existing.none { it.key == legacyKey }) {
                        addKey(
                            ApiKeyEntry(
                                provider = provider.id,
                                label = "Migrated Default",
                                key = legacyKey,
                                enabled = true,
                                status = ApiKeyEntry.STATUS_UNTESTED
                            )
                        )
                    }
                    sharedPreferences.edit().remove("api_key_${provider.id}").apply()
                }
            }
            sharedPreferences.edit().putBoolean(KEY_MIGRATED_MULTI_V1, true).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Legacy key migration failed safely", e)
        }
    }

    override var globalKillSwitch: Boolean
        get() = try { sharedPreferences.getBoolean("global_kill_switch", false) } catch (_: Exception) { false }
        set(value) {
            try { sharedPreferences.edit().putBoolean("global_kill_switch", value).apply() } catch (_: Exception) {}
        }

    var activeChannelId: Long
        get() = try { sharedPreferences.getLong("active_channel_id", 1L) } catch (_: Exception) { 1L }
        set(value) {
            try { sharedPreferences.edit().putLong("active_channel_id", value).apply() } catch (_: Exception) {}
        }

    var googleWebClientId: String
        get() = try { sharedPreferences.getString("google_web_client_id", "")?.trim().orEmpty() } catch (_: Exception) { "" }
        set(value) {
            try {
                sharedPreferences.edit().putString("google_web_client_id", value.trim()).apply()
            } catch (_: Exception) {}
        }

    var flagSecureEnabled: Boolean
        get() = try { sharedPreferences.getBoolean("flag_secure_enabled", true) } catch (_: Exception) { true }
        set(value) {
            try { sharedPreferences.edit().putBoolean("flag_secure_enabled", value).apply() } catch (_: Exception) {}
        }

    var excludeSecretsOnExport: Boolean
        get() = try { sharedPreferences.getBoolean("exclude_secrets_on_export", true) } catch (_: Exception) { true }
        set(value) {
            try { sharedPreferences.edit().putBoolean("exclude_secrets_on_export", value).apply() } catch (_: Exception) {}
        }

    var geminiRotationMode: String
        get() = try {
            sharedPreferences.getString("gemini_rotation_mode", ROTATION_ROUND_ROBIN) ?: ROTATION_ROUND_ROBIN
        } catch (_: Exception) {
            ROTATION_ROUND_ROBIN
        }
        set(value) {
            try { sharedPreferences.edit().putString("gemini_rotation_mode", value).apply() } catch (_: Exception) {}
        }

    var evergreenMixPercent: Int
        get() = try { sharedPreferences.getInt("evergreen_mix_percent", 70).coerceIn(0, 100) } catch (_: Exception) { 70 }
        set(value) {
            try { sharedPreferences.edit().putInt("evergreen_mix_percent", value.coerceIn(0, 100)).apply() } catch (_: Exception) {}
        }

    var telegramBotToken: String
        get() = try { sharedPreferences.getString("telegram_bot_token", "")?.trim().orEmpty() } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("telegram_bot_token", value.trim()).apply() } catch (_: Exception) {}
        }

    var telegramChatId: String
        get() = try { sharedPreferences.getString("telegram_chat_id", "")?.trim().orEmpty() } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("telegram_chat_id", value.trim()).apply() } catch (_: Exception) {}
        }

    var scheduledReportsEnabled: Boolean
        get() = try { sharedPreferences.getBoolean("scheduled_reports_enabled", false) } catch (_: Exception) { false }
        set(value) {
            try { sharedPreferences.edit().putBoolean("scheduled_reports_enabled", value).apply() } catch (_: Exception) {}
        }

    var reviewMode: String
        get() {
            return try {
                val saved = sharedPreferences.getString("review_mode_level", null)
                if (!saved.isNullOrBlank()) saved
                else if (reviewModeEnabled) REVIEW_SEMI_AUTO else REVIEW_FULL_AUTO
            } catch (_: Exception) {
                REVIEW_SEMI_AUTO
            }
        }
        set(value) {
            try {
                val normalized = when (value) {
                    REVIEW_DRY_RUN, REVIEW_SEMI_AUTO, REVIEW_FULL_AUTO -> value
                    else -> REVIEW_SEMI_AUTO
                }
                sharedPreferences.edit()
                    .putString("review_mode_level", normalized)
                    .putBoolean("review_mode_enabled", normalized != REVIEW_FULL_AUTO)
                    .apply()
            } catch (_: Exception) {}
        }

    var reviewModeEnabled: Boolean
        get() = try { sharedPreferences.getBoolean("review_mode_enabled", true) } catch (_: Exception) { true }
        set(value) {
            try {
                val level = if (value) {
                    if (reviewMode == REVIEW_DRY_RUN) REVIEW_DRY_RUN else REVIEW_SEMI_AUTO
                } else {
                    REVIEW_FULL_AUTO
                }
                sharedPreferences.edit()
                    .putBoolean("review_mode_enabled", value)
                    .putString("review_mode_level", level)
                    .apply()
            } catch (_: Exception) {}
        }

    var autoPostApprovedTemplates: Boolean
        get() = try { sharedPreferences.getBoolean("auto_post_approved_templates", false) } catch (_: Exception) { false }
        set(value) {
            try { sharedPreferences.edit().putBoolean("auto_post_approved_templates", value).apply() } catch (_: Exception) {}
        }

    var supoclipServerUrl: String
        get() = try {
            sharedPreferences.getString("supoclip_server_url", "")?.trim()?.trimEnd('/').orEmpty()
        } catch (_: Exception) {
            ""
        }
        set(value) {
            try {
                sharedPreferences.edit().putString("supoclip_server_url", value.trim().trimEnd('/')).apply()
            } catch (_: Exception) {}
        }

    var supoclipApiKey: String
        get() = try {
            sharedPreferences.getString("supoclip_api_key", "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
        set(value) {
            try {
                sharedPreferences.edit().putString("supoclip_api_key", value.trim()).apply()
            } catch (_: Exception) {}
        }

    fun isSupoClipConfigured(): Boolean = supoclipServerUrl.isNotBlank() && supoclipApiKey.isNotBlank()

    var silentComedyDefaultEnabled: Boolean
        get() = try { sharedPreferences.getBoolean("silent_comedy_default_enabled", true) } catch (_: Exception) { true }
        set(value) {
            try { sharedPreferences.edit().putBoolean("silent_comedy_default_enabled", value).apply() } catch (_: Exception) {}
        }

    fun isSilentComedyEnabledForChannel(channelId: Long): Boolean {
        return try {
            val key = "silent_comedy_channel_$channelId"
            if (sharedPreferences.contains(key)) {
                sharedPreferences.getBoolean(key, true)
            } else {
                silentComedyDefaultEnabled
            }
        } catch (_: Exception) {
            true
        }
    }

    fun setSilentComedyEnabledForChannel(channelId: Long, enabled: Boolean) {
        try {
            sharedPreferences.edit().putBoolean("silent_comedy_channel_$channelId", enabled).apply()
        } catch (_: Exception) {}
    }

    // Explicit Production Engine Mode: AI_ILLUSTRATED (default, no silent fallback), LEGACY_VECTOR_RIG, LEGACY_URDU_TTS
    var selectedProductionEngineMode: String
        get() = try {
            sharedPreferences.getString("selected_production_engine_mode", "AI_ILLUSTRATED")?.trim().orEmpty().ifBlank { "AI_ILLUSTRATED" }
        } catch (_: Exception) { "AI_ILLUSTRATED" }
        set(value) {
            try { sharedPreferences.edit().putString("selected_production_engine_mode", value.trim()).apply() } catch (_: Exception) {}
        }

    // Zero Paid API / Free AI Engine Mode preferences ($0 default spending limit)
    var freeAiModeEnabled: Boolean
        get() = try { sharedPreferences.getBoolean("free_ai_mode_enabled", true) } catch (_: Exception) { true }
        set(value) {
            try { sharedPreferences.edit().putBoolean("free_ai_mode_enabled", value).apply() } catch (_: Exception) {}
        }

    override var freeAiSpendingLimitUsd: Double
        get() = try {
            sharedPreferences.getString("free_ai_spending_limit_usd", "0.0")?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        } catch (_: Exception) { 0.0 }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_spending_limit_usd", value.coerceAtLeast(0.0).toString()).apply() } catch (_: Exception) {}
        }

    var preferredFreeImageModelId: String
        get() = try {
            sharedPreferences.getString("free_ai_image_model_id", "Tongyi-MAI/Z-Image-Turbo")?.trim().orEmpty().ifBlank { "Tongyi-MAI/Z-Image-Turbo" }
        } catch (_: Exception) { "Tongyi-MAI/Z-Image-Turbo" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_image_model_id", value.trim()).apply() } catch (_: Exception) {}
        }

    var preferredFreeVideoModelId: String
        get() = try {
            sharedPreferences.getString("free_ai_video_model_id", "Wan-AI/Wan2.2-TI2V-5B")?.trim().orEmpty().ifBlank { "Wan-AI/Wan2.2-TI2V-5B" }
        } catch (_: Exception) { "Wan-AI/Wan2.2-TI2V-5B" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_video_model_id", value.trim()).apply() } catch (_: Exception) {}
        }

    var hfZeroGpuSpaceUrl: String
        get() = try {
            sharedPreferences.getString("free_ai_hf_zerogpu_space_url", "")?.trim()?.trimEnd('/').orEmpty()
        } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_hf_zerogpu_space_url", value.trim().trimEnd('/')).apply() } catch (_: Exception) {}
        }

    var freeComfyUiUrl: String
        get() = try {
            sharedPreferences.getString("free_ai_comfyui_url", "")?.trim()?.trimEnd('/').orEmpty()
        } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_comfyui_url", value.trim().trimEnd('/')).apply() } catch (_: Exception) {}
        }

    var kaggleUsername: String
        get() = try {
            sharedPreferences.getString("free_ai_kaggle_username", "")?.trim().orEmpty()
        } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_kaggle_username", value.trim()).apply() } catch (_: Exception) {}
        }

    var kaggleApiKey: String
        get() = try {
            sharedPreferences.getString("free_ai_kaggle_api_key", "")?.trim().orEmpty()
        } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_kaggle_api_key", value.trim()).apply() } catch (_: Exception) {}
        }

    var colabBridgeUrl: String
        get() = try {
            sharedPreferences.getString("free_ai_colab_bridge_url", "")?.trim()?.trimEnd('/').orEmpty()
        } catch (_: Exception) { "" }
        set(value) {
            try { sharedPreferences.edit().putString("free_ai_colab_bridge_url", value.trim().trimEnd('/')).apply() } catch (_: Exception) {}
        }

    // AI Web Operator Autonomy & Encrypted Website Session Vault
    override var webOperatorAutonomyLevel: String
        get() = try {
            sharedPreferences.getString("web_operator_autonomy_level", "ASSISTED")?.trim().orEmpty().ifBlank { "ASSISTED" }
        } catch (_: Exception) { "ASSISTED" }
        set(value) {
            val normalized = when (value.uppercase()) {
                "OBSERVE", "ASSISTED", "AUTONOMOUS_FREE" -> value.uppercase()
                else -> "ASSISTED"
            }
            try { sharedPreferences.edit().putString("web_operator_autonomy_level", normalized).apply() } catch (_: Exception) {}
        }

    var webOperatorAccessibilityConsent: Boolean
        get() = try { sharedPreferences.getBoolean("web_operator_accessibility_consent", false) } catch (_: Exception) { false }
        set(value) {
            try { sharedPreferences.edit().putBoolean("web_operator_accessibility_consent", value).apply() } catch (_: Exception) {}
        }

    var webOperatorPreferredSearchEngine: String
        get() = try {
            sharedPreferences.getString("web_operator_search_engine", "https://duckduckgo.com/?q=")?.trim().orEmpty()
                .ifBlank { "https://duckduckgo.com/?q=" }
        } catch (_: Exception) { "https://duckduckgo.com/?q=" }
        set(value) {
            try { sharedPreferences.edit().putString("web_operator_search_engine", value.trim()).apply() } catch (_: Exception) {}
        }

    override fun saveWebsiteCredential(entry: WebsiteCredentialEntry) {
        val cleanDomain = entry.domain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (cleanDomain.isBlank()) return
        try {
            val obj = JSONObject().apply {
                put("domain", cleanDomain)
                put("username", entry.username.trim())
                put("secretValue", entry.secretValue)
                put("cookieSummary", entry.cookieSummary)
                put("userAuthorizedAutoUse", entry.userAuthorizedAutoUse)
                put("updatedAt", entry.updatedAt)
            }
            sharedPreferences.edit().putString("web_cred_$cleanDomain", obj.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save encrypted website credential for $cleanDomain", e)
        }
    }

    override fun getWebsiteCredential(domain: String): WebsiteCredentialEntry? {
        val cleanDomain = domain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (cleanDomain.isBlank()) return null
        return try {
            val raw = sharedPreferences.getString("web_cred_$cleanDomain", null) ?: return null
            val obj = JSONObject(raw)
            WebsiteCredentialEntry(
                domain = obj.optString("domain", cleanDomain),
                username = obj.optString("username", ""),
                secretValue = obj.optString("secretValue", ""),
                cookieSummary = obj.optString("cookieSummary", ""),
                userAuthorizedAutoUse = obj.optBoolean("userAuthorizedAutoUse", false),
                updatedAt = obj.optLong("updatedAt", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun listWebsiteCredentials(): List<WebsiteCredentialEntry> {
        return try {
            sharedPreferences.all.keys
                .filter { it.startsWith("web_cred_") }
                .mapNotNull { key ->
                    val domain = key.removePrefix("web_cred_")
                    getWebsiteCredential(domain)
                }
                .sortedByDescending { it.updatedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun deleteWebsiteCredential(domain: String) {
        val cleanDomain = domain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (cleanDomain.isBlank()) return
        try {
            sharedPreferences.edit().remove("web_cred_$cleanDomain").apply()
        } catch (_: Exception) {}
    }

    fun setChannelOAuthToken(channelId: Long, token: String, expiryMillis: Long = 0L, scopes: String = "") {
        try {
            val clean = token.trim()
            val editor = sharedPreferences.edit()
                .putString("oauth_token_$channelId", clean)
                .putLong("oauth_expiry_$channelId", expiryMillis)
            if (scopes.isNotBlank()) {
                editor.putString("oauth_scopes_$channelId", scopes.trim())
            }
            editor.putBoolean("oauth_relogin_needed_$channelId", false)
            editor.apply()
        } catch (_: Exception) {}
    }

    fun getChannelOAuthToken(channelId: Long): String {
        return try {
            sharedPreferences.getString("oauth_token_$channelId", "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun setChannelOAuthAccount(channelId: Long, email: String, displayName: String = "") {
        try {
            sharedPreferences.edit()
                .putString("oauth_account_email_$channelId", email.trim())
                .putString("oauth_account_name_$channelId", displayName.trim())
                .apply()
        } catch (_: Exception) {}
    }

    fun getChannelOAuthEmail(channelId: Long): String {
        return try {
            sharedPreferences.getString("oauth_account_email_$channelId", "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun getChannelOAuthDisplayName(channelId: Long): String {
        return try {
            sharedPreferences.getString("oauth_account_name_$channelId", "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun setChannelRefreshToken(channelId: Long, refreshToken: String) {
        try {
            sharedPreferences.edit()
                .putString("oauth_refresh_token_$channelId", refreshToken.trim())
                .apply()
        } catch (_: Exception) {}
    }

    fun getChannelRefreshToken(channelId: Long): String {
        return try {
            sharedPreferences.getString("oauth_refresh_token_$channelId", "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun setChannelReLoginRequired(channelId: Long, required: Boolean) {
        try {
            sharedPreferences.edit()
                .putBoolean("oauth_relogin_needed_$channelId", required)
                .apply()
        } catch (_: Exception) {}
    }

    fun isChannelReLoginRequired(channelId: Long): Boolean {
        return try {
            sharedPreferences.getBoolean("oauth_relogin_needed_$channelId", false)
        } catch (_: Exception) {
            false
        }
    }

    fun getChannelOAuthScopes(channelId: Long): String {
        return try {
            sharedPreferences.getString("oauth_scopes_$channelId", "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun setChannelOAuthScopes(channelId: Long, scopes: String) {
        try {
            sharedPreferences.edit().putString("oauth_scopes_$channelId", scopes.trim()).apply()
        } catch (_: Exception) {}
    }

    fun getChannelOAuthExpiry(channelId: Long): Long {
        return try {
            sharedPreferences.getLong("oauth_expiry_$channelId", 0L)
        } catch (_: Exception) {
            0L
        }
    }

    fun clearChannelOAuthToken(channelId: Long) {
        try {
            sharedPreferences.edit()
                .remove("oauth_token_$channelId")
                .remove("oauth_expiry_$channelId")
                .remove("oauth_scopes_$channelId")
                .remove("oauth_refresh_token_$channelId")
                .remove("oauth_account_email_$channelId")
                .remove("oauth_account_name_$channelId")
                .remove("oauth_relogin_needed_$channelId")
                .apply()
        } catch (_: Exception) {}
    }

    fun hasValidChannelOAuthToken(channelId: Long, legacyChannelToken: String = "", legacyExpiry: Long = 0L): Boolean {
        val encryptedToken = getChannelOAuthToken(channelId)
        if (encryptedToken.isNotBlank()) {
            val exp = getChannelOAuthExpiry(channelId)
            return exp == 0L || exp > System.currentTimeMillis()
        }
        if (legacyChannelToken.isNotBlank()) {
            return legacyExpiry == 0L || legacyExpiry > System.currentTimeMillis()
        }
        return false
    }

    fun isFeatureEnabled(flagKey: String, defaultValue: Boolean = true): Boolean {
        return try { sharedPreferences.getBoolean(flagKey, defaultValue) } catch (_: Exception) { defaultValue }
    }

    fun setFeatureEnabled(flagKey: String, enabled: Boolean) {
        try { sharedPreferences.edit().putBoolean(flagKey, enabled).apply() } catch (_: Exception) {}
    }

    fun getProviderOrder(): List<String> {
        val defaultOrder = ApiProvider.entries.filter { it.isAiProvider }.map { it.id }
        return try {
            val raw = sharedPreferences.getString("provider_fallback_order", null)
            if (raw.isNullOrBlank()) {
                defaultOrder
            } else {
                val parsed = raw.split(",").filter { it.isNotBlank() && ApiProvider.fromId(it)?.isAiProvider == true }
                val missing = defaultOrder.filter { it !in parsed }
                parsed + missing
            }
        } catch (_: Exception) {
            defaultOrder
        }
    }

    fun setProviderOrder(order: List<String>) {
        try {
            sharedPreferences.edit().putString("provider_fallback_order", order.joinToString(",")).apply()
        } catch (_: Exception) {}
    }

    fun getKeysForProvider(providerId: String): List<ApiKeyEntry> {
        return try {
            val rawJson = sharedPreferences.getString("keys_$providerId", null) ?: return emptyList()
            val array = JSONArray(rawJson)
            val now = System.currentTimeMillis()
            val list = mutableListOf<ApiKeyEntry>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val cooldownUntil = obj.optLong("cooldownUntilMillis", 0L)
                var status = obj.optString("status", ApiKeyEntry.STATUS_UNTESTED)
                if (status == ApiKeyEntry.STATUS_COOLDOWN && cooldownUntil <= now) {
                    status = ApiKeyEntry.STATUS_UNTESTED
                }
                list.add(
                    ApiKeyEntry(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        provider = obj.optString("provider", providerId),
                        label = obj.optString("label", "Key ${i + 1}"),
                        key = obj.optString("key", "").trim(),
                        enabled = obj.optBoolean("enabled", true),
                        status = status,
                        cooldownUntilMillis = cooldownUntil,
                        baseUrl = obj.optString("baseUrl", "").trim(),
                        modelName = obj.optString("modelName", "").trim(),
                        lastCheckedAt = obj.optLong("lastCheckedAt", 0L),
                        lastError = obj.optString("lastError", "")
                    )
                )
            }
            list
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read keys for $providerId", e)
            emptyList()
        }
    }

    private fun saveKeysForProvider(providerId: String, keys: List<ApiKeyEntry>) {
        try {
            val array = JSONArray()
            keys.forEach { entry ->
                val obj = JSONObject().apply {
                    put("id", entry.id)
                    put("provider", entry.provider)
                    put("label", entry.label.trim())
                    put("key", entry.key.trim())
                    put("enabled", entry.enabled)
                    put("status", entry.status)
                    put("cooldownUntilMillis", entry.cooldownUntilMillis)
                    put("baseUrl", entry.baseUrl.trim())
                    put("modelName", entry.modelName.trim())
                    put("lastCheckedAt", entry.lastCheckedAt)
                    put("lastError", entry.lastError)
                }
                array.put(obj)
            }
            sharedPreferences.edit().putString("keys_$providerId", array.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save keys for $providerId", e)
        }
    }

    fun addKey(entry: ApiKeyEntry) {
        val clean = entry.copy(
            label = entry.label.trim().ifBlank { "Key" },
            key = entry.key.trim(),
            baseUrl = entry.baseUrl.trim(),
            modelName = entry.modelName.trim()
        )
        val current = getKeysForProvider(clean.provider).toMutableList()
        current.add(clean)
        saveKeysForProvider(clean.provider, current)
    }

    fun updateKey(entry: ApiKeyEntry) {
        val current = getKeysForProvider(entry.provider).toMutableList()
        val idx = current.indexOfFirst { it.id == entry.id }
        if (idx != -1) {
            current[idx] = entry.copy(
                label = entry.label.trim(),
                key = entry.key.trim(),
                baseUrl = entry.baseUrl.trim(),
                modelName = entry.modelName.trim()
            )
            saveKeysForProvider(entry.provider, current)
        }
    }

    fun deleteKey(providerId: String, keyId: String) {
        val updated = getKeysForProvider(providerId).filterNot { it.id == keyId }
        saveKeysForProvider(providerId, updated)
    }

    fun getAllKeys(): List<ApiKeyEntry> {
        return ApiProvider.entries.flatMap { getKeysForProvider(it.id) }
    }

    fun getNextActiveKey(providerId: String): ApiKeyEntry? {
        val now = System.currentTimeMillis()
        val usable = getKeysForProvider(providerId).filter { it.isUsable(now) }
        if (usable.isEmpty()) return null

        if (providerId == ApiProvider.GEMINI.id && geminiRotationMode == ROTATION_FIRST_WORKING) {
            return usable.firstOrNull { it.status == ApiProvider.let { ApiKeyEntry.STATUS_OK } } ?: usable.first()
        }

        // Round-robin rotation across usable keys
        val idxKey = "rr_index_$providerId"
        val currentIndex = try { sharedPreferences.getInt(idxKey, 0) } catch (_: Exception) { 0 }
        val selected = usable[currentIndex % usable.size]
        try {
            sharedPreferences.edit().putInt(idxKey, (currentIndex + 1) % usable.size).apply()
        } catch (_: Exception) {}
        return selected
    }

    fun reportKeyResult(
        providerId: String,
        keyId: String,
        status: String,
        errorMessage: String = ""
    ) {
        val current = getKeysForProvider(providerId).toMutableList()
        val idx = current.indexOfFirst { it.id == keyId }
        if (idx != -1) {
            val now = System.currentTimeMillis()
            val cooldownUntil = if (status == ApiKeyEntry.STATUS_COOLDOWN || status == ApiKeyEntry.STATUS_QUOTA) {
                now + COOLDOWN_15_MIN_MS
            } else {
                0L
            }
            val effectiveStatus = if (status == ApiKeyEntry.STATUS_QUOTA && providerId == ApiProvider.GEMINI.id) {
                ApiKeyEntry.STATUS_COOLDOWN
            } else {
                status
            }
            current[idx] = current[idx].copy(
                status = effectiveStatus,
                cooldownUntilMillis = cooldownUntil,
                lastCheckedAt = now,
                lastError = errorMessage
            )
            saveKeysForProvider(providerId, current)
        }
    }

    /** Backwards-compatible accessor returning the next active rotated key for a provider. */
    fun getApiKey(provider: String): String {
        return getNextActiveKey(provider)?.key ?: ""
    }

    /** Backwards-compatible setter creating/updating a default key entry. */
    fun setApiKey(provider: String, key: String) {
        val trimmed = key.trim()
        val current = getKeysForProvider(provider)
        if (trimmed.isEmpty()) return
        if (current.isEmpty()) {
            addKey(ApiKeyEntry(provider = provider, label = "Default", key = trimmed))
        } else {
            updateKey(current.first().copy(key = trimmed))
        }
    }

    fun getBrokenProvidersWarning(): List<String> {
        val now = System.currentTimeMillis()
        val warnings = mutableListOf<String>()
        ApiProvider.entries.forEach { provider ->
            val keys = getKeysForProvider(provider.id)
            if (keys.isNotEmpty() && keys.none { it.isUsable(now) }) {
                warnings.add(provider.displayName)
            }
        }
        return warnings
    }

    fun redactSecrets(input: String): String {
        var result = input
        try {
            getAllKeys().forEach { entry ->
                if (entry.key.length > 6) {
                    result = result.replace(entry.key, maskKey(entry.key))
                }
            }
            sharedPreferences.all.forEach { (k, v) ->
                if ((k.startsWith("oauth_token_") ||
                        k.startsWith("oauth_refresh_token_") ||
                        k == "telegram_bot_token" ||
                        k == "supoclip_api_key" ||
                        k == "free_ai_kaggle_api_key") && v is String && v.length > 6
                ) {
                    result = result.replace(v, "••••REDACTED")
                } else if (k.startsWith("web_cred_") && v is String) {
                    val cred = getWebsiteCredential(k.removePrefix("web_cred_"))
                    if (cred != null && cred.secretValue.length >= 4) {
                        result = result.replace(cred.secretValue, "••••REDACTED")
                    }
                }
            }
            result = redactRegexSecrets(result)
        } catch (_: Exception) {}
        return result
    }

    companion object {
        private const val TAG = "SecurePrefs"
        private const val KEY_MIGRATED_MULTI_V1 = "migrated_multi_keys_v1"
        const val COOLDOWN_15_MIN_MS = 15 * 60 * 1000L
        const val ROTATION_ROUND_ROBIN = "round_robin"
        const val ROTATION_FIRST_WORKING = "first_working"
        const val REVIEW_DRY_RUN = "Dry-Run"
        const val REVIEW_SEMI_AUTO = "Semi-Auto"
        const val REVIEW_FULL_AUTO = "Full-Auto"

        fun redactRegexSecrets(input: String): String {
            return input
                .replace(Regex("AIza[0-9A-Za-z_-]{16,}"), "AIza••••REDACTED")
                .replace(Regex("ya29\\.[0-9A-Za-z._-]{12,}"), "ya29.••••REDACTED")
                .replace(Regex("1//[0-9A-Za-z._-]{12,}"), "1//••••REDACTED")
                .replace(Regex("sk[-_][0-9A-Za-z_-]{16,}"), "sk-••••REDACTED")
                .replace(Regex("gsk_[0-9A-Za-z_-]{16,}"), "gsk_••••REDACTED")
                .replace(Regex("hf_[0-9A-Za-z]{16,}"), "hf_••••REDACTED")
                .replace(Regex("Bearer\\s+[0-9A-Za-z._-]{12,}"), "Bearer ••••REDACTED")
        }

        fun validateWebClientId(clientId: String): String? {
            val trimmed = clientId.trim()
            return when {
                trimmed.isEmpty() -> "Client ID missing"
                !trimmed.endsWith(".apps.googleusercontent.com") -> "Format galat"
                else -> null
            }
        }

        fun maskKey(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.length <= 4) return "••••"
            val prefixLen = minOf(6, trimmed.length - 4)
            return "${trimmed.take(prefixLen)}••••${trimmed.takeLast(4)}"
        }
    }
}
