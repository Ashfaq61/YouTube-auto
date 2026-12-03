package com.example.data.secure

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecurePrefs(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val sharedPreferences = EncryptedSharedPreferences.create(
        context,
        "yt_autopilot_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var globalKillSwitch: Boolean
        get() = sharedPreferences.getBoolean("global_kill_switch", false)
        set(value) = sharedPreferences.edit().putBoolean("global_kill_switch", value).apply()

    var activeChannelId: Long
        get() = sharedPreferences.getLong("active_channel_id", 1L)
        set(value) = sharedPreferences.edit().putLong("active_channel_id", value).apply()

    fun getApiKey(provider: String): String {
        return sharedPreferences.getString("api_key_$provider", "") ?: ""
    }

    fun setApiKey(provider: String, key: String) {
        sharedPreferences.edit().putString("api_key_$provider", key).apply()
    }
}
