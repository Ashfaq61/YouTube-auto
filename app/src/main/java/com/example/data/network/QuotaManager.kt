package com.example.data.network

import android.content.Context

interface QuotaStore {
    fun getString(key: String, default: String): String
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun saveQuotaState(date: String, usedUnits: Int, updatedAt: Long)
}

private class SharedPrefsQuotaStore(context: Context) : QuotaStore {
    private val prefs = context.getSharedPreferences("yt_quota_prefs", Context.MODE_PRIVATE)

    override fun getString(key: String, default: String): String =
        prefs.getString(key, default) ?: default

    override fun getInt(key: String, default: Int): Int =
        prefs.getInt(key, default)

    override fun getLong(key: String, default: Long): Long =
        prefs.getLong(key, default)

    override fun saveQuotaState(date: String, usedUnits: Int, updatedAt: Long) {
        prefs.edit()
            .putString("quota_date", date)
            .putInt("used_units", usedUnits)
            .putLong("quota_updated_at", updatedAt)
            .apply()
    }
}

class QuotaManager(
    private val store: QuotaStore,
    private val todayProvider: () -> String = { java.time.LocalDate.now().toString() },
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(SharedPrefsQuotaStore(context))

    fun getUsedUnits(): Int {
        val today = todayProvider()
        val savedDate = store.getString("quota_date", "")
        if (savedDate != today) {
            store.saveQuotaState(date = today, usedUnits = 0, updatedAt = 0L)
            return 0
        }
        return store.getInt("used_units", 0)
    }

    fun getLastUpdatedAt(): Long {
        getUsedUnits() // ensures date rollover resets timestamp too
        return store.getLong("quota_updated_at", 0L)
    }

    fun consumeUnits(units: Int) {
        val current = getUsedUnits()
        store.saveQuotaState(
            date = todayProvider(),
            usedUnits = current + units,
            updatedAt = nowMillisProvider()
        )
    }

    fun hasQuota(unitsNeeded: Int): Boolean {
        return (getUsedUnits() + unitsNeeded) <= DAILY_LIMIT
    }

    companion object {
        const val DAILY_LIMIT = 10000
    }
}
