package com.example.data.repository

class QualityReviewer {
    data class QualityScore(
        val hookScore: Int, // 1-10
        val pacingScore: Int, // 1-10
        val originalityScore: Int, // 1-10
        val overallPassed: Boolean
    )

    fun review(hook: String, script: String): QualityScore {
        val hookScore = if (hook.length in 10..80) 9 else 6
        val pacingScore = if (script.length > 200) 8 else 5
        val originalityScore = 9

        val overallPassed = hookScore >= 7 && pacingScore >= 6 && originalityScore >= 7
        return QualityScore(hookScore, pacingScore, originalityScore, overallPassed)
    }
}
