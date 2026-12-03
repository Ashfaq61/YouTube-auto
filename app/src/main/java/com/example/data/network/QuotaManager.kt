package com.example.data.network

import android.content.Context

class QuotaManager(context: Context) {
    private val prefs = context.getSharedPreferences("yt_quota_prefs", Context.MODE_PRIVATE)

    fun getUsedUnits(): Int {
        val today = java.time.LocalDate.now().toString()
        val savedDate = prefs.getString("quota_date", "")
        if (savedDate != today) {
            prefs.edit().putString("quota_date", today).putInt("used_units", 0).apply()
            return 0
        }
        return prefs.getInt("used_units", 0)
    }

    fun consumeUnits(units: Int) {
        val current = getUsedUnits()
        prefs.edit().putInt("used_units", current + units).apply()
    }

    fun hasQuota(unitsNeeded: Int): Boolean {
        return (getUsedUnits() + unitsNeeded) <= 10000
    }
}
