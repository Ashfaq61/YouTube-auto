package com.example.data.secure

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecurePrefs(context: Context) {
    var isEncrypted: Boolean = false
        private set
    var initError: String? = null
        private set

    private val sharedPreferences: SharedPreferences = createPrefsSafely(context.applicationContext)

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
            Log.e("SecurePrefs", "EncryptedSharedPreferences init failed, falling back to standard SharedPreferences", e)
            isEncrypted = false
            initError = e.localizedMessage ?: "Keystore unavailable"
            context.getSharedPreferences("toon_pilot_fallback_prefs", Context.MODE_PRIVATE)
        }
    }

    var globalKillSwitch: Boolean
        get() = try { sharedPreferences.getBoolean("global_kill_switch", false) } catch (_: Exception) { false }
        set(value) {
            try { sharedPreferences.edit().putBoolean("global_kill_switch", value).apply() } catch (_: Exception) {}
        }

    var activeChannelId: Long
        get() = try { sharedPreferences.getLong("active_channel_id", 1L) } catch (_: Exception) { 1L }
        set(value) {
            try { sharedPreferences.edit().putLong("active_channel_id", value).apply() } catch (_: Exception) {}
        }

    fun getApiKey(provider: String): String {
        return try {
            sharedPreferences.getString("api_key_$provider", "") ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun setApiKey(provider: String, key: String) {
        try {
            sharedPreferences.edit().putString("api_key_$provider", key).apply()
        } catch (_: Exception) {}
    }
}
