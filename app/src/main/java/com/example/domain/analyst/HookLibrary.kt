package com.example.domain.analyst

data class HookPattern(
    val id: String,
    val patternType: String, // Question, Cliffhanger, Curiosity, Shock
    val measuredRetentionRate: Double,
    val sampleTextUrdu: String
)

class HookLibrary {
    private val hooks = mutableListOf(
        HookPattern("h1", "Question", 0.78, "کیا آپ جانتے ہیں کہ اس غریب کسان کی زندگی کیسے بدلی؟"),
        HookPattern("h2", "Cliffhanger", 0.85, "جب اس نے صندوق کھولا تو اندر سے کیا نکلا؟ کوئی سوچ بھی نہیں سکتا تھا!"),
        HookPattern("h3", "Curiosity", 0.81, "یہ راز صرف 1 فیصد لوگ جانتے ہیں۔")
    )

    fun getTopHook(): HookPattern {
        return hooks.maxByOrNull { it.measuredRetentionRate } ?: hooks.first()
    }

    fun recordHookPerformance(patternType: String, retention: Double, sample: String) {
        hooks.add(HookPattern(System.currentTimeMillis().toString(), patternType, retention, sample))
    }
}
